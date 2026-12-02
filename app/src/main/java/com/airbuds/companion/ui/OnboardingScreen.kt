package com.airbuds.companion.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.airbuds.companion.R
import com.airbuds.companion.data.ble.BlePermissions
import com.airbuds.companion.model.AncMode
import com.airbuds.companion.overlay.OverlayPermission
import com.airbuds.companion.ui.components.BudsIllustration
import com.airbuds.companion.ui.theme.InstrumentSerif
import com.airbuds.companion.ui.theme.Success

private enum class OnboardingStep { Welcome, Permissions, Overlay, Ready }

/** Tone of the one-line status under a step. */
private enum class StatusTone { Granted, Pending, Denied }

/**
 * First-launch flow: welcome, Bluetooth rationale/permission, the optional
 * overlay access, ready.
 *
 * Each step answers one question at a glance: a single illustration, a short
 * title and one line of body text, with the state shown as a pill instead of a
 * paragraph. Bluetooth is a runtime permission; the overlay is special app
 * access, so it opens a system screen and can be skipped.
 */
@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableStateOf(OnboardingStep.Welcome) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var granted by remember { mutableStateOf(BlePermissions.hasScanPermissions(context)) }
    var overlayGranted by remember {
        mutableStateOf(OverlayPermission.canDraw(context))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        granted = BlePermissions.hasScanPermissions(context)
        denied = !granted
        if (granted) {
            step = if (overlayGranted) OnboardingStep.Ready else OnboardingStep.Overlay
        }
    }

    LaunchedEffect(Unit) {
        granted = BlePermissions.hasScanPermissions(context)
    }

    // Coming back from the "Display over other apps" system screen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        overlayGranted = OverlayPermission.canDraw(context)
    }
    LaunchedEffect(overlayGranted) {
        if (overlayGranted && step == OnboardingStep.Overlay) step = OnboardingStep.Ready
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val compact = maxHeight < 480.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
            StepDots(step)
            // The step is centred while it fits and scrolls once it does not.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (step) {
                        OnboardingStep.Welcome -> WelcomeStep(compact = compact)
                        OnboardingStep.Permissions -> PermissionsStep(
                            granted = granted,
                            denied = denied,
                            compact = compact,
                        )

                        OnboardingStep.Overlay -> OverlayStep(
                            granted = overlayGranted,
                            compact = compact,
                        )

                        OnboardingStep.Ready -> ReadyStep(compact = compact)
                    }
                }
            }
            // Room for the pinned action bar.
            Spacer(Modifier.height(96.dp))
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 28.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                when (step) {
                    OnboardingStep.Welcome -> Button(
                        onClick = { step = OnboardingStep.Permissions },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(stringResource(R.string.onboarding_continue))
                    }

                    OnboardingStep.Permissions -> Column(Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                if (granted) {
                                    step = if (overlayGranted) {
                                        OnboardingStep.Ready
                                    } else {
                                        OnboardingStep.Overlay
                                    }
                                } else {
                                    permissionLauncher.launch(
                                        BlePermissions.scan + BlePermissions.notifications,
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            Text(
                                stringResource(
                                    if (granted) {
                                        R.string.onboarding_continue
                                    } else {
                                        R.string.onboarding_allow
                                    },
                                ),
                            )
                        }
                        TextButton(onClick = onFinished, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.onboarding_not_now))
                        }
                    }

                    OnboardingStep.Overlay -> Column(Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                if (overlayGranted) {
                                    step = OnboardingStep.Ready
                                } else {
                                    OverlayPermission.openSettings(context)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            Text(
                                stringResource(
                                    if (overlayGranted) {
                                        R.string.onboarding_continue
                                    } else {
                                        R.string.onboarding_overlay_allow
                                    },
                                ),
                            )
                        }
                        TextButton(
                            onClick = { step = OnboardingStep.Ready },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.onboarding_not_now))
                        }
                    }

                    OnboardingStep.Ready -> Button(
                        onClick = onFinished,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(stringResource(R.string.onboarding_start))
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeStep(compact: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 104.dp else 210.dp),
        contentAlignment = Alignment.Center,
    ) {
        BudsIllustration(
            modifier = Modifier
                .fillMaxHeight()
                .aspectRatio(1.25f),
        )
    }
    Spacer(Modifier.height(if (compact) 12.dp else 22.dp))
    StepHeader(
        eyebrow = stringResource(R.string.onboarding_eyebrow_welcome),
        title = stringResource(R.string.onboarding_welcome_title),
        body = stringResource(R.string.onboarding_welcome_body),
        compact = compact,
    )
}

@Composable
private fun PermissionsStep(granted: Boolean, denied: Boolean, compact: Boolean) {
    PermissionsHero(compact = compact)
    Spacer(Modifier.height(if (compact) 6.dp else 16.dp))
    StepHeader(
        eyebrow = stringResource(R.string.onboarding_eyebrow_permissions),
        title = stringResource(R.string.onboarding_permissions_title),
        body = stringResource(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                R.string.onboarding_permissions_body
            } else {
                R.string.onboarding_permissions_body_legacy
            },
        ),
        compact = compact,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.onboarding_permissions_notifications),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
    OnboardingStatus(
        text = stringResource(
            when {
                granted -> R.string.onboarding_permissions_granted
                denied -> R.string.onboarding_permissions_denied
                else -> R.string.onboarding_permissions_pending
            },
        ),
        tone = when {
            granted -> StatusTone.Granted
            denied -> StatusTone.Denied
            else -> StatusTone.Pending
        },
    )
}

@Composable
private fun OverlayStep(granted: Boolean, compact: Boolean) {
    OverlayHero(compact = compact)
    Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
    StepHeader(
        eyebrow = stringResource(R.string.onboarding_eyebrow_overlay),
        title = stringResource(R.string.onboarding_overlay_title),
        body = stringResource(R.string.onboarding_overlay_body),
        compact = compact,
    )
    Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
    OnboardingStatus(
        text = stringResource(
            if (granted) {
                R.string.onboarding_overlay_granted
            } else {
                R.string.onboarding_overlay_pending
            },
        ),
        tone = if (granted) StatusTone.Granted else StatusTone.Pending,
    )
}

@Composable
private fun ReadyStep(compact: Boolean) {
    ReadyHero(compact = compact)
    Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
    StepHeader(
        eyebrow = stringResource(R.string.onboarding_eyebrow_ready),
        title = stringResource(R.string.onboarding_ready_title),
        body = stringResource(R.string.onboarding_ready_body),
        compact = compact,
    )
}

@Composable
private fun StepHeader(eyebrow: String, title: String, body: String, compact: Boolean) {
    Text(
        text = eyebrow.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
    Text(
        text = title,
        style = if (compact) {
            MaterialTheme.typography.headlineSmall
        } else {
            MaterialTheme.typography.headlineMedium
        },
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
    Text(
        text = body,
        style = if (compact) {
            MaterialTheme.typography.bodyMedium
        } else {
            MaterialTheme.typography.bodyLarge
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun OnboardingStatus(text: String, tone: StatusTone) {
    val scheme = MaterialTheme.colorScheme
    val dot = when (tone) {
        StatusTone.Granted -> Success
        StatusTone.Pending -> scheme.onSurfaceVariant
        StatusTone.Denied -> scheme.error
    }
    val background = when (tone) {
        StatusTone.Granted -> Success.copy(alpha = 0.12f)
        StatusTone.Pending -> scheme.surfaceVariant.copy(alpha = 0.6f)
        StatusTone.Denied -> scheme.error.copy(alpha = 0.10f)
    }
    Surface(shape = CircleShape, color = background) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Bluetooth badge inside expanding rings, with a couple of nearby devices.
 * The pulse is the only animation in the flow: it reads as "searching".
 */
@Composable
private fun PermissionsHero(compact: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val diameter = if (compact) 132.dp else 200.dp
    val pulse by rememberInfiniteTransition(label = "radar").animateFloat(
        initialValue = 0.55f,
        targetValue = 0.98f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "radarPulse",
    )
    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f
            listOf(0.9f, 0.68f, 0.46f).forEachIndexed { index, fraction ->
                drawCircle(
                    color = scheme.outlineVariant.copy(alpha = 0.5f + index * 0.12f),
                    radius = maxRadius * fraction,
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
            drawCircle(
                color = scheme.primary.copy(alpha = 0.4f * (1f - pulse)),
                radius = maxRadius * pulse,
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = scheme.secondary,
                radius = 3.dp.toPx(),
                center = Offset(
                    center.x + maxRadius * 0.4f,
                    center.y - maxRadius * 0.72f,
                ),
            )
            drawCircle(
                color = scheme.tertiary,
                radius = 2.5.dp.toPx(),
                center = Offset(
                    center.x - maxRadius * 0.8f,
                    center.y + maxRadius * 0.2f,
                ),
            )
            drawCircle(
                color = scheme.primary.copy(alpha = 0.7f),
                radius = 2.dp.toPx(),
                center = Offset(
                    center.x + maxRadius * 0.7f,
                    center.y + maxRadius * 0.45f,
                ),
            )
        }
        Box(
            modifier = Modifier
                .size(if (compact) 62.dp else 94.dp)
                .clip(CircleShape)
                .background(scheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_onboarding_bluetooth),
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(if (compact) 28.dp else 42.dp),
            )
        }
    }
}

/**
 * A phone with the live card sitting where the overlay appears: bottom of the
 * screen, over the app the user is in. The card keeps only what is read at a
 * glance — name, status, the three levels and the mode row.
 */
@Composable
private fun OverlayHero(compact: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val phoneHeight = if (compact) 196.dp else 264.dp
    val phoneWidth = phoneHeight * 0.52f
    val phoneShape = RoundedCornerShape(if (compact) 20.dp else 28.dp)

    Box(
        modifier = Modifier.height(phoneHeight),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(phoneWidth)
                .height(phoneHeight)
                .clip(phoneShape)
                .background(scheme.surfaceVariant.copy(alpha = 0.35f))
                .border(1.5.dp, scheme.outline.copy(alpha = 0.55f), phoneShape),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (compact) 10.dp else 13.dp),
            ) {
                Box(
                    Modifier
                        .width(18.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(scheme.outlineVariant),
                )
                Spacer(Modifier.height(if (compact) 8.dp else 11.dp))
                SkeletonLine(fraction = 0.55f)
                Spacer(Modifier.height(7.dp))
                SkeletonLine(fraction = 0.9f)
                Spacer(Modifier.height(7.dp))
                SkeletonLine(fraction = 0.72f)
                Spacer(Modifier.height(if (compact) 8.dp else 11.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(if (compact) 40.dp else 54.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.outlineVariant.copy(alpha = 0.45f)),
                )
                Spacer(Modifier.height(8.dp))
                SkeletonLine(fraction = 0.6f)
            }

            OverlayPreviewCard(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(8.dp)
                    .fillMaxWidth(),
                compact = compact,
            )
        }
    }
}

@Composable
private fun SkeletonLine(fraction: Float) {
    Box(
        Modifier
            .fillMaxWidth(fraction)
            .height(6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
    )
}

/**
 * The card itself, at phone scale: name and status, the three levels, and the
 * mode row with the selected mode raised, exactly like the overlay.
 */
@Composable
private fun OverlayPreviewCard(modifier: Modifier = Modifier, compact: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(if (compact) 12.dp else 14.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f)),
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = if (compact) 6.dp else 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.app_name),
                    fontFamily = InstrumentSerif,
                    fontStyle = FontStyle.Italic,
                    fontSize = if (compact) 9.sp else 11.sp,
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(Success),
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = stringResource(R.string.status_connected),
                    fontSize = if (compact) 5.sp else 6.sp,
                    color = Success,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(if (compact) 5.dp else 7.dp))
            Row(Modifier.fillMaxWidth()) {
                PreviewLevel("LEFT", 82, Modifier.weight(1f), compact)
                PreviewLevel("RIGHT", 79, Modifier.weight(1f), compact)
                PreviewLevel("CASE", 64, Modifier.weight(1f), compact)
            }
            Spacer(Modifier.height(if (compact) 5.dp else 7.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(scheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(2.dp),
            ) {
                PreviewModeIcon(AncMode.NoiseCancelling, selected = false, compact)
                PreviewModeIcon(AncMode.Transparency, selected = false, compact)
                PreviewModeIcon(AncMode.Adaptive, selected = false, compact)
                PreviewModeIcon(AncMode.Off, selected = true, compact)
            }
        }
    }
}

@Composable
private fun PreviewLevel(
    label: String,
    level: Int,
    modifier: Modifier,
    compact: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            fontSize = if (compact) 4.sp else 5.sp,
            letterSpacing = 0.4.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = "$level%",
            fontSize = if (compact) 8.sp else 9.sp,
            fontWeight = FontWeight.SemiBold,
            color = Success,
        )
    }
}

@Composable
private fun RowScope.PreviewModeIcon(mode: AncMode, selected: Boolean, compact: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .weight(1f)
            .height(if (compact) 14.dp else 16.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) scheme.surface else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(mode.iconRes()),
            contentDescription = null,
            tint = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            modifier = Modifier.size(if (compact) 7.dp else 8.dp),
        )
    }
}

@Composable
private fun ReadyHero(compact: Boolean) {
    Box(
        modifier = Modifier.size(if (compact) 128.dp else 176.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 108.dp else 150.dp)
                .border(1.dp, Success.copy(alpha = 0.25f), CircleShape),
        )
        Box(
            modifier = Modifier
                .size(if (compact) 78.dp else 110.dp)
                .clip(CircleShape)
                .background(Success.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = Success,
                modifier = Modifier.size(if (compact) 38.dp else 52.dp),
            )
        }
    }
}

@Composable
private fun StepDots(step: OnboardingStep) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OnboardingStep.entries.forEach { entry ->
            Box(
                modifier = Modifier
                    .size(if (entry == step) 9.dp else 6.dp)
                    .background(
                        color = if (entry == step) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = CircleShape,
                    ),
            )
        }
    }
}
