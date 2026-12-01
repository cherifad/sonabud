package com.airbuds.companion.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsBatteryTest {

    @Test
    fun `the role-mapped levels win over the agent and partner values`() {
        // The agent is the right earbud: the UI must not paint it as "left".
        val battery = BudsBattery(
            leftPercent = 79,
            rightPercent = 82,
            agentPercent = 82,
            partnerPercent = 79,
        )

        assertTrue(battery.sidesKnown)
        assertEquals(79, battery.displayLeftPercent)
        assertEquals(82, battery.displayRightPercent)
    }

    @Test
    fun `the agent and partner fallback when the side is unknown`() {
        val battery = BudsBattery(agentPercent = 82, partnerPercent = 79)

        assertFalse(battery.sidesKnown)
        assertEquals(82, battery.displayLeftPercent)
        assertEquals(79, battery.displayRightPercent)
    }

    @Test
    fun `an unknown side still exposes the levels that were read`() {
        val battery = BudsBattery(leftPercent = 55)

        assertEquals(55, battery.displayLeftPercent)
        assertNull(battery.displayRightPercent)
    }
}
