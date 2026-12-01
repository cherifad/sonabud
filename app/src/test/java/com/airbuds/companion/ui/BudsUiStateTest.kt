package com.airbuds.companion.ui

import com.airbuds.companion.domain.model.BudsBattery
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsUiStateTest {

    @Test
    fun `a fresh case report is not stale`() {
        val state = BudsUiState(
            battery = BudsBattery(casePercent = 50),
            caseUpdatedAt = 1_000L,
        )

        assertFalse(state.caseIsStale(now = 1_000L + 9 * 60_000L))
    }

    @Test
    fun `an old case report is stale`() {
        val state = BudsUiState(
            battery = BudsBattery(casePercent = 50),
            caseUpdatedAt = 1_000L,
        )

        assertTrue(state.caseIsStale(now = 1_000L + 11 * 60_000L))
    }

    @Test
    fun `a missing case is never stale`() {
        assertFalse(BudsUiState().caseIsStale(now = 10_000_000L))
    }

    @Test
    fun `a known case without a timestamp is not stale`() {
        val state = BudsUiState(battery = BudsBattery(casePercent = 50))

        assertFalse(state.caseIsStale(now = 10_000_000L))
    }
}
