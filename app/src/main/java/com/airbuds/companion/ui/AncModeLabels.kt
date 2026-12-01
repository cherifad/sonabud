package com.airbuds.companion.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.airbuds.companion.R
import com.airbuds.companion.model.AncMode

/**
 * Keeps the domain enum free of Android resource details while giving both the
 * home screen and the popup a single localized label mapping.
 */
@StringRes
internal fun AncMode.labelRes(): Int = when (this) {
    AncMode.NoiseCancelling -> R.string.anc_noise_cancelling
    AncMode.Transparency -> R.string.anc_transparency
    AncMode.Adaptive -> R.string.anc_adaptive
    AncMode.Off -> R.string.anc_off
}

/** Same glyphs as the home-screen widget. */
@DrawableRes
internal fun AncMode.iconRes(): Int = when (this) {
    AncMode.NoiseCancelling -> R.drawable.ic_mode_anc
    AncMode.Transparency -> R.drawable.ic_mode_transparency
    AncMode.Adaptive -> R.drawable.ic_mode_adaptive
    AncMode.Off -> R.drawable.ic_mode_off
}
