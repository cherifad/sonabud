package com.airbuds.companion.data.ble

import com.airbuds.companion.domain.model.BudsBattery
import com.airbuds.companion.model.AncMode
import kotlinx.coroutines.CancellationException
import android.util.Log

/** Result of one initialization + battery read cycle. */
data class BudsSnapshot(
    val deviceInfo: RaceDeviceInfo,
    val battery: BudsBattery,
    val agentIsRight: Boolean? = null,
)

/**
 * Builds the product-level snapshot on top of the RACE executor.
 *
 * The session assumes the GATT link is already ready. Initialization is
 * mandatory; battery and side reads are best effort so one unsupported command
 * does not hide the device information.
 */
class BudsSession(private val executor: RaceCommandExecutor) {

    private val initializer = RaceInitializer(executor)
    private val batteryReader = RaceBatteryReader(executor)
    private val ancController = RaceAncController(executor)
    private val yfyAncController = YfyAncController(executor)
    private val yfySettingsController = YfySettingsController(executor)
    private val deviceActions = RaceDeviceActions(executor)

    /**
     * Which protocol the connected firmware uses for ANC.
     *
     * AB157x/YueHu firmware does not implement the Airoha MMI ANC opcode
     * `0x0E06`, so the vendor `0x2100` channel is the only one that works.
     * The dialect becomes [AncDialect.Vendor] as soon as the vendor channel
     * proves it answers, and is only switched to [AncDialect.Airoha] on
     * positive evidence. A timeout is not evidence: flipping the dialect on a
     * single lost frame silently disabled ANC for the rest of the session.
     */
    private enum class AncDialect { Unknown, Vendor, Airoha }

    @Volatile
    private var ancDialect = AncDialect.Unknown

    /**
     * True once the vendor channel answered, which also selects how the
     * battery is read. Kept separate from [ancDialect] so an ANC probe can
     * never silently change the battery protocol mid-session.
     */
    @Volatile
    private var vendorFirmware = false

    suspend fun handshake(): BudsSnapshot {
        val info = initializer.initialize()
        val yfy = runYfyHandshake(info)
        if (!yfy && !info.chipName.startsWith(YFY_CHIP_PREFIX)) {
            // Legacy firmware has no vendor channel; do not pay a timeout on
            // every ANC read to discover it again.
            ancDialect = AncDialect.Airoha
        }
        val agentIsRight = if (yfy) null else readAgentSide()
        return BudsSnapshot(
            deviceInfo = info,
            // YFY firmware pushes battery through the 0x0D stream instead of
            // answering 0x0CD6, so polling would only log timeouts.
            battery = if (yfy) BudsBattery.Unknown else readBattery(info, agentIsRight),
            agentIsRight = agentIsRight,
        )
    }

    /**
     * Performs the vendor handshake that unlocks the `0x0D` status stream.
     *
     * Only attempted for families that are known to speak it: on legacy
     * firmware each command would cost a timeout and a retry.
     */
    private suspend fun runYfyHandshake(info: RaceDeviceInfo): Boolean {
        if (!info.chipName.startsWith(YFY_CHIP_PREFIX)) return false
        return try {
            executor.execute(YfyProtocol.checkDeviceFrame())
            val settings = executor.execute(YfyProtocol.getSettingsFrame())
            if (!YfyProtocol.isSettingsPayload(settings.payload)) {
                Log.w(TAG, "Vendor handshake answered without a settings array")
                false
            } else {
                ancDialect = AncDialect.Vendor
                vendorFirmware = true
                true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Vendor handshake failed", error)
            false
        }
    }

    suspend fun initialize(): RaceDeviceInfo = initializer.initialize()

    /**
     * Reads the agent and, when a peer exists, the partner level, then maps
     * them to left/right with the audio-channel NVKEY.
     *
     * Failures are isolated per earbud: a failed partner read keeps the agent
     * value, and vice versa.
     */
    suspend fun readBattery(
        info: RaceDeviceInfo,
        agentIsRight: Boolean? = null,
    ): BudsBattery {
        // YFY firmware streams levels, but it also answers 0x0CD6 per audio
        // channel; polling keeps the card usable while the buds are idle.
        if (vendorFirmware) {
            val left = readPercent("left") { batteryReader.readChannel(0) }
            val right = readPercent("right") { batteryReader.readChannel(1) }
            return BudsBattery(leftPercent = left, rightPercent = right)
        }
        val agent = readPercent("agent") { batteryReader.readLocal() }
        val partner = info.peerId?.let { peerId ->
            readPercent("partner") { batteryReader.readPartner(peerId) }
        }
        return when (agentIsRight) {
            true -> BudsBattery(
                leftPercent = partner,
                rightPercent = agent,
                agentPercent = agent,
                partnerPercent = partner,
            )

            false -> BudsBattery(
                leftPercent = agent,
                rightPercent = partner,
                agentPercent = agent,
                partnerPercent = partner,
            )

            null -> BudsBattery(
                agentPercent = agent,
                partnerPercent = partner,
            )
        }
    }

    /**
     * Reads which earbud the agent is.
     *
     * NVKEY `0xF2B5` is the primary source (`data[0] == 0`, `data[1] == 2`
     * means right, mirroring the vendor SDK's `MmiStageGetAudioChannel`). Some
     * firmware leaves that NVKEY unset and answers `0x0CD4` instead, which is
     * what FlyCC falls back to, so the left/right labels stay correct.
     */
    suspend fun readAgentSide(): Boolean? {
        val fromNvkey = try {
            val data = initializer.readNvkey(RaceIds.NVKEY_AUDIO_CHANNEL)
            if (data.size >= 2 && (data[0].toInt() and 0xFF) == 0) {
                (data[1].toInt() and 0xFF) == 2
            } else {
                null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Audio-channel read failed", error)
            null
        }
        return fromNvkey ?: readAgentSideFromCommand()
    }

    /** Fallback `0x0CD4`: payload `status, isRight`. */
    private suspend fun readAgentSideFromCommand(): Boolean? =
        try {
            val response = executor.execute(
                RaceFrame(type = RaceType.Request, commandId = RaceIds.IS_AGENT_RIGHT),
            )
            val payload = response.payload
            if (payload.size < 2 || (payload[0].toInt() and 0xFF) != 0) {
                null
            } else {
                (payload[1].toInt() and 0xFF) != 0
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Agent-side check failed", error)
            null
        }

    private suspend fun readPercent(
        label: String,
        read: suspend () -> EarbudBattery,
    ): Int? =
        try {
            read().percent
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "$label battery read failed", error)
            null
        }

    /**
     * Reads the ANC mode/filter; null when the firmware does not answer.
     *
     * A failed vendor read keeps the dialect: a timeout means the link
     * hiccuped, not that the firmware speaks another protocol. Only an answer
     * that is not a settings array switches to the Airoha MMI path.
     */
    suspend fun readAncState(): AncState? {
        if (ancDialect != AncDialect.Airoha) {
            try {
                val state = yfyAncController.readState()
                if (state != null) {
                    markVendorChannel()
                    return state
                }
                if (ancDialect != AncDialect.Vendor) {
                    Log.w(TAG, "Vendor ANC read answered without a settings array")
                    ancDialect = AncDialect.Airoha
                } else {
                    // The vendor channel is known to work here: an unexpected
                    // answer is a transient glitch, not a protocol change.
                    Log.w(TAG, "Vendor ANC read returned no mode")
                    return null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Vendor ANC read failed", error)
                if (ancDialect == AncDialect.Vendor) {
                    // The channel is known to work here: keep it, a dropped
                    // frame must not downgrade ANC for the whole session.
                    return null
                }
                // Never probed: this firmware likely has no vendor channel.
                ancDialect = AncDialect.Airoha
            }
        }
        return try {
            ancController.readState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "ANC state read failed", error)
            null
        }
    }

    /** Reads the vendor settings snapshot; null when the firmware has none. */
    suspend fun readSettings(): YfySettingsSnapshot? =
        try {
            yfySettingsController.read()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Settings read failed", error)
            null
        }

    suspend fun setGameMode(enabled: Boolean) {
        yfySettingsController.setGameMode(enabled)
        markVendorChannel()
    }

    suspend fun setWindNoiseReduction(enabled: Boolean) {
        yfySettingsController.setWindNoiseReduction(enabled)
        markVendorChannel()
    }

    suspend fun setInEarDetection(enabled: Boolean) {
        yfySettingsController.setInEarDetection(enabled)
        markVendorChannel()
    }

    suspend fun setAncFilter(filter: Int) {
        yfySettingsController.setAncFilter(filter)
        markVendorChannel()
    }

    suspend fun setHeadTracking(mode: Int) {
        yfySettingsController.setHeadTracking(mode)
        markVendorChannel()
    }

    suspend fun setConversationAwareness(enabled: Boolean) {
        yfySettingsController.setConversationAwareness(enabled)
        markVendorChannel()
    }

    /** Current EQ preset position, or null when the firmware does not answer. */
    suspend fun readEqIndex(): Int? =
        try {
            yfySettingsController.readEqIndex()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "EQ index read failed", error)
            null
        }

    suspend fun setEqIndex(index: Int) {
        yfySettingsController.setEqIndex(index)
    }

    /**
     * Stores a new classic Bluetooth name.
     *
     * [peerId] renames the partner through the relay as well; the agent is
     * written first because it is the earbud that advertises.
     */
    suspend fun renameDevice(name: String, peerId: Int?) = deviceActions.rename(name, peerId)

    /** Name stored in the earbuds, or null when the read-back is unusable. */
    suspend fun readDeviceName(): String? = deviceActions.readName()

    /** Rings both earbuds, or silences them when [ring] is false. */
    suspend fun setFindMe(ring: Boolean) {
        if (ring) deviceActions.findMe(FindMeTarget.Both) else deviceActions.stopFindMe()
    }

    /**
     * Applies a listening mode; throws when the firmware rejects it.
     *
     * Once the vendor channel is known to work, a lost acknowledgement is
     * retried on the same channel: falling back to the Airoha opcode would
     * guarantee a second, permanent failure on this firmware.
     */
    suspend fun setAnc(mode: AncMode) {
        if (ancDialect == AncDialect.Airoha) {
            ancController.setMode(mode)
            return
        }

        try {
            yfyAncController.setMode(mode)
            markVendorChannel()
            return
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (ancDialect == AncDialect.Vendor) {
                Log.w(TAG, "Vendor ANC write failed, retrying once", error)
                yfyAncController.setMode(mode)
                return
            }
            Log.w(TAG, "Vendor ANC write failed, trying Airoha MMI", error)
        }

        // Unknown dialect: the vendor channel did not answer at all. Give the
        // Airoha opcode a chance and remember the choice only if it works.
        ancController.setMode(mode)
        ancDialect = AncDialect.Airoha
    }

    /** The vendor channel just answered, so it is the one this firmware speaks. */
    private fun markVendorChannel() {
        ancDialect = AncDialect.Vendor
        vendorFirmware = true
    }

    private companion object {
        const val TAG = "BudsSession"

        /** Chip names whose firmware uses the vendor settings channel. */
        const val YFY_CHIP_PREFIX = "AB157"
    }
}
