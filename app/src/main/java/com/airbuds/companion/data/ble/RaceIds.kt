package com.airbuds.companion.data.ble

/** RACE command and NVKEY identifiers used by Sonabud. */
object RaceIds {
    const val NVKEY_READ = 0x0A00
    const val GET_ROLE = 0x0CC4
    const val GET_AVAILABLE_DESTINATIONS = 0x0D00

    /** TWS battery read, local or wrapped in a relay for the partner. */
    const val TWS_GET_BATTERY = 0x0CD6

    /**
     * "Is the agent the right earbud" check.
     *
     * Answers `status, isRight` (`1` = agent is the right bud). Some firmware
     * does not expose the audio-channel NVKEY, so this is the fallback that
     * keeps the left/right labels correct.
     */
    const val IS_AGENT_RIGHT = 0x0CD4

    /** ANC/pass-through enable, disable and gain (`PROTOCOL.md` §5.2.1). */
    const val ANC_CONTROL = 0x0E06

    /** MMI status read; module 5 carries the ANC filter and gain. */
    const val MMI_GET_STATUS = 0x0901

    /** Host-audio enum used for the EQ preset: set one index, read it back. */
    const val EQ_SET_INDEX = 0x0900
    const val EQ_GET_INDEX = 0x0901

    /** NVKEY full write; also carries the classic device name. */
    const val NVKEY_WRITE = 0x0A01

    /** Find Me: start/stop the ring and LED alert (`[blink, ring, target]`). */
    const val FIND_ME = 0x2C01

    /** Find Me state query; not used yet, the UI tracks what it started. */
    const val FIND_ME_QUERY_STATE = 0x2C00

    /** Relay a frame to a TWS destination (peer or client). */
    const val RELAY_PASS_TO_DST = 0x0D01

    const val NVKEY_NVDM_VERSION = 0x1001
    const val NVKEY_CHIP_NAME = 0x1002
    const val NVKEY_DEVICE_TYPE_PRIMARY = 0x183D
    const val NVKEY_DEVICE_TYPE_FALLBACK = 0xF2B0

    /** Maximum number of bytes requested in one NVKEY read. */
    const val NVKEY_REQUESTED_BYTES = 1000

    /** NVKEY holding the audio-channel/agent-side configuration. */
    const val NVKEY_AUDIO_CHANNEL = 0xF2B5

    /** Destination type of the TWS peer in a `0x0D00` response. */
    const val DESTINATION_TYPE_AWSPEER = 5
}
