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

    /**
     * Which ANC dialect the connected firmware speaks. Null until the first
     * attempt: vendor (`0x2100`) is tried first because the current AB157x /
     * YueHu firmware does not implement the Airoha MMI ANC opcode.
     */
    @Volatile
    private var preferYfyAnc: Boolean? = null

    suspend fun handshake(): BudsSnapshot {
        val info = initializer.initialize()
        val yfy = runYfyHandshake(info)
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
                preferYfyAnc = true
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
        if (preferYfyAnc == true) {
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
     * Reads NVKEY `0xF2B5`: byte 1 == 2 means the agent is the right earbud.
     *
     * This mirrors the vendor SDK's `MmiStageGetAudioChannel`.
     */
    suspend fun readAgentSide(): Boolean? =
        try {
            val data = initializer.readNvkey(RaceIds.NVKEY_AUDIO_CHANNEL)
            if (data.size >= 2) data[1].toInt() == 2 else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Audio-channel read failed", error)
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
     * The vendor dialect is tried first and the choice is cached per session so
     * a legacy device only pays the probe once.
     */
    suspend fun readAncState(): AncState? {
        if (preferYfyAnc != false) {
            try {
                val state = yfyAncController.readState()
                if (state != null) {
                    preferYfyAnc = true
                    return state
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                preferYfyAnc = false
                Log.w(TAG, "Vendor ANC read failed, using Airoha MMI", error)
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

    /** Cheap liveness check: the firmware always answers the settings read. */
    suspend fun isLinkAlive(): Boolean =
        runCatching { yfySettingsController.read() }.getOrNull() != null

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
        preferYfyAnc = true
        yfySettingsController.setGameMode(enabled)
    }

    suspend fun setWindNoiseReduction(enabled: Boolean) {
        preferYfyAnc = true
        yfySettingsController.setWindNoiseReduction(enabled)
    }

    suspend fun setInEarDetection(enabled: Boolean) {
        preferYfyAnc = true
        yfySettingsController.setInEarDetection(enabled)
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

    /** Applies a listening mode; throws when the firmware rejects it. */
    suspend fun setAnc(mode: AncMode) {
        if (preferYfyAnc != false) {
            try {
                yfyAncController.setMode(mode)
                preferYfyAnc = true
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                preferYfyAnc = false
                Log.w(TAG, "Vendor ANC write failed, using Airoha MMI", error)
            }
        }
        ancController.setMode(mode)
    }

    private companion object {
        const val TAG = "BudsSession"

        /** Chip names whose firmware uses the vendor settings channel. */
        const val YFY_CHIP_PREFIX = "AB157"
    }
}
