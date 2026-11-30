package com.airbuds.companion.overlay

import com.airbuds.companion.model.AncMode
import com.airbuds.companion.ui.BudsUiState
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Process-wide view of the session for the overlay.
 *
 * The overlay runs in a service, outside the activity's ViewModel scope, so the
 * current state is published here by the ViewModel and consumed by the service.
 * Commands travel the other way through the lambdas, keeping the service free of
 * any knowledge about transports or the repository.
 */
object BudsStateHolder {

    val state = MutableStateFlow(BudsUiState())

    /** Set by the ViewModel: applies a listening mode chosen in the overlay. */
    @Volatile
    var onAncSelected: ((AncMode) -> Unit)? = null

    /** Set by the ViewModel: hides the overlay (the service stops itself too). */
    @Volatile
    var onDismissRequested: (() -> Unit)? = null
}
