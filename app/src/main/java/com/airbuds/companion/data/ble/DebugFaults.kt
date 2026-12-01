package com.airbuds.companion.data.ble

/**
 * Debug-only fault injection for on-device validation.
 *
 * The queue never drops a frame unless a fault has been armed, so this is inert
 * in normal use. The debug build exposes a broadcast receiver that arms it; the
 * release build never wires one.
 *
 * A dropped "answer" is forwarded to the indication handler instead of
 * completing the waiting request, so that request times out and retries. That
 * reproduces a lost firmware acknowledgement without touching the radio.
 */
object DebugFaults {

    private var commandId: Int? = null
    private var skip = 0
    private var remaining = 0

    /** True while at least one answer is still scheduled to be dropped. */
    @Synchronized
    fun isArmed(): Boolean = remaining > 0

    /**
     * Arms a drop for [count] answers of [commandId] (any command when null),
     * after letting [skip] matching answers through.
     */
    @Synchronized
    fun arm(commandId: Int? = null, skip: Int = 0, count: Int = 1) {
        this.commandId = commandId
        this.skip = skip.coerceAtLeast(0)
        this.remaining = count.coerceAtLeast(1)
    }

    @Synchronized
    fun clear() {
        commandId = null
        skip = 0
        remaining = 0
    }

    /** Consumes one matching answer and reports whether it must be dropped. */
    @Synchronized
    fun shouldDrop(frameCommandId: Int): Boolean {
        if (remaining <= 0) return false
        val target = commandId
        if (target != null && target != frameCommandId) return false
        if (skip > 0) {
            skip--
            return false
        }
        remaining--
        if (remaining <= 0) clear()
        return true
    }
}
