# Sonabud

<img src="docs/screenshots/logo.svg" width="96" align="right" alt="Sonabud mark" />

> **Language:** English. The app UI is also available in French.

[![Latest release](https://img.shields.io/github/v/release/cherifad/sonabud?style=flat-square&label=release)](https://github.com/cherifad/sonabud/releases/latest)
[![Android CI](https://github.com/cherifad/sonabud/actions/workflows/android.yml/badge.svg)](https://github.com/cherifad/sonabud/actions/workflows/android.yml)

Android companion app built with **Jetpack Compose** for Airoha/Flycc earbuds,
with a warm editorial UI: bone and charcoal canvases, an amber accent,
Instrument Sans with serif accents, and battery and controls that carry the
live BLE session.

The RACE protocol core (frame model, codec, stream parser and serialized command
queue), the GATT transport, the initialization sequence and the battery/ANC
commands are implemented. A production bottom sheet handles Bluetooth
permissions, scanning and connection; the debug-only diagnostics screen keeps
the raw TX/RX log. The protocol is documented in [`PROTOCOL.md`](PROTOCOL.md),
and the full roadmap is in [`plan.md`](plan.md).

| Light | Dark |
|---|---|
| ![Light home](docs/screenshots/home-light.png) | ![Dark home](docs/screenshots/home-dark.png) |

Captured on a Pixel 7 emulator (API 35, 1080×2400) with the earbuds
disconnected; the connected state fills the battery numerals and the noise
control.

## Download

Get `app-release.apk` from the
[latest release](https://github.com/cherifad/sonabud/releases/latest).

- Android 8.0+ (`minSdk 26`).
- Allow installs from this source once; the in-app updater uses the same
  signature, so later releases install over this one.
- The APK is minified with R8 and signed in CI. Its version comes from the tag:
  `versionName = vX.Y.Z`, `versionCode = X * 10000 + Y * 100 + Z`.

## Features

- Warm, light-first design: bone canvas, cream surfaces, espresso ink and an amber accent split into a fill role and an accessible text role.
- Instrument Sans for the UI and Instrument Serif italic for the hero device name; large tabular battery figures.
- Adaptive `s.` app icon with a monochrome layer for Android 13+ themed icons.
- Bottom-anchored floating popup with spring entry and a fading scrim.
- Background blur via `Modifier.blur` on Android 12+; scrim-only fallback on API 26–30.
- Battery as large tabular numerals on the home screen and animated glyphs in the popup; amber fill, red only for critical levels.
- Segmented ANC control (Noise Cancelling / Transparency / Off), shared with the home screen.
- Popup shown automatically when the earbuds become ready; reopened from the hero card or the button.
- Dismissed with the close button, the system back gesture or a tap outside.
- Production connect sheet: Bluetooth rationale, permissions, paired-device list, scan and device picker.
- First-launch onboarding explaining the Bluetooth permission before the system request.
- Live connection, left/right/case battery and ANC state; unknown values stay “—” instead of a fake level.
- Bilingual UI: **English by default**, **French** through `values-fr`, with Android 13+
  per-app language support.
- Debug-only BLE diagnostics: runtime permissions, filtered scan, connection,
  initialization result and raw TX/RX RACE log.
- System overlay: the live session card in a `TYPE_APPLICATION_OVERLAY` window
  hosted by a `connectedDevice` foreground service. It appears when the app is
  not in front and the earbuds connect or the case opens, auto-hides, and its
  listening-mode buttons drive the session.
- In-app updates: checks GitHub Releases at launch, asks before downloading,
  shows progress and opens the system installer — the browser is never used.

## Build

Requirements: JDK 17+ (tested with JDK 21), Android SDK 36 and build-tools 36.0.0.

```bash
# Create this file if missing, using your local SDK path
echo "sdk.dir=/opt/android-sdk" > local.properties

./gradlew :app:assembleDebug
./gradlew :app:installDebug
```

Run the unit tests and lint:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`; the
HTML test report is at `app/build/reports/tests/testDebugUnitTest/index.html`.

## Git workflow

- `main` is **release-only** and must stay stable.
- `develop` is the integration branch.
- Work happens on short-lived `feat/...`, `fix/...`, `chore/...` or `docs/...`
  branches cut from `develop`; pull requests target `develop`.
- Releases merge `develop` into `main` and are tagged `vX.Y.Z`.

See [`AGENTS.md`](AGENTS.md) for the full conventions.

## CI and releases

`.github/workflows/android.yml` runs on pushes and pull requests:
`testDebugUnitTest`, `lintDebug`, `assembleDebug` and `assembleRelease`; both
APKs are uploaded as workflow artifacts.

A `vX.Y.Z` tag additionally publishes a GitHub Release with the tag as its name
and attaches `app-release.apk`. The workflow derives `versionName` from the tag
and `versionCode` as `major * 10000 + minor * 100 + patch`.

A stable signature is required for in-app updates: Android refuses an update
signed with a different key. Configure these repository secrets:

- `RELEASE_KEYSTORE_BASE64` (`base64 -w0 release.jks`)
- `RELEASE_KEYSTORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`

Without them the release falls back to the runner's ephemeral debug key: fine
for a one-off install, but updates across CI runs are rejected. No keystore is
committed. A `v*` tag build fails when the signing secrets are missing, so an
unsigned or debug-signed release is never published.

At launch the app reads `releases/latest`, compares the tag numerically with
`BuildConfig.VERSION_NAME`, asks whether to download, then downloads with
progress and opens the system installer. The browser is never used; the user
only has to allow installs from this source once (`REQUEST_INSTALL_PACKAGES`).

## Structure

```
app/src/main/java/com/airbuds/companion/
├── MainActivity.kt              # edge-to-edge + theme
├── data/
│   ├── ble/
│   │   ├── AirohaUuids.kt       # service, TX/RX, CCCD and MTU constants
│   │   ├── BlePermissions.kt    # runtime permission sets by API level
│   │   ├── BudsSession.kt       # init + battery snapshot for the product
│   │   ├── FrameChunker.kt      # split writes to the negotiated MTU
│   │   ├── GattState.kt         # connection state, errors, scan result
│   │   ├── GattTransport.kt     # scan/connect/CCCD/MTU/paired devices
│   │   ├── RaceAnc.kt           # 0x0E06 control + 0x0901 state read
│   │   ├── RaceBattery.kt       # 0x0CD6 agent + 0x0D01 partner battery
│   │   ├── RaceCommandQueue.kt  # one command at a time, timeout, retry
│   │   ├── RaceCodec.kt         # single-frame encode/decode
│   │   ├── RaceDeviceInfo.kt    # chip, form factor, role, peer
│   │   ├── RaceFrame.kt         # frame model and size limits
│   │   ├── RaceIds.kt           # command and NVKEY identifiers
│   │   ├── RaceInitializer.kt   # PROTOCOL.md §4 initialization sequence
│   │   ├── RaceParser.kt        # fragment/concatenation reassembly
│   │   ├── RaceTransport.kt     # raw write boundary (implemented by GATT)
│   │   └── YfyBattery.kt        # 0x2100/0x0D case + charging notification
│   ├── preferences/
│   │   └── OnboardingPreferences.kt # first-launch completion flag
│   ├── repository/
│   │   └── BudsRepository.kt    # connection/init/battery state, error mapping
│   └── update/
│       ├── AppRelease.kt        # GitHub release JSON + APK asset
│       ├── AppUpdateRepository.kt # latest release, download, install
│       └── AppVersion.kt        # numeric tag comparison
├── domain/
│   └── model/
│       ├── BudsBattery.kt       # left/right/case levels, unknown-safe
│       ├── BudsConnection.kt    # disconnected → connecting → ready
│       └── BudsError.kt         # product-level error model
├── model/
│   └── AncMode.kt               # Noise Cancelling / Transparency / Off
├── overlay/
│   ├── BudsOverlayService.kt    # FGS + live WindowManager overlay
│   ├── BudsStateHolder.kt       # state and commands between controller and service
│   ├── OverlayLifecycleOwner.kt # lifecycle owner for the ComposeView
│   └── OverlayPermission.kt     # SYSTEM_ALERT_WINDOW check and settings intent
├── session/
│   └── BudsController.kt        # process-wide session, link broadcasts, auto-attach
└── ui/
    ├── AncModeLabels.kt         # localized ANC label mapping
    ├── BudsApp.kt               # session, auto-show, blur, BackHandler
    ├── BudsErrorText.kt         # error model → localized message
    ├── BudsUiState.kt           # connection, scan, battery, ANC UI state
    ├── BudsViewModel.kt         # thin adapter to the process-wide controller
    ├── ConnectSheet.kt          # permissions, paired devices, scan and picker
    ├── DiagnosticsScreen.kt     # debug-only BLE diagnostics UI
    ├── DiagnosticsViewModel.kt  # permissions, scan, connect, init, logs
    ├── HomeScreen.kt            # header, hero card, controls, battery
    ├── BudsPopup.kt             # bottom popup + scrim + animations
    ├── OnboardingScreen.kt      # welcome, permission rationale, ready
    ├── OverlayPopupContent.kt   # compact card rendered in the system overlay
    ├── UpdateDialog.kt          # update prompt, progress, install dialog
    ├── UpdateViewModel.kt       # check, confirm, download, install state
    ├── components/
    │   ├── AncSelector.kt       # custom segmented control
    │   ├── Battery.kt           # BatteryPill + BatteryRow
    │   └── BudsIllustration.kt  # Canvas illustration, no image assets
    └── theme/                   # Color, Type, Theme

app/src/main/res/
├── font/                        # Instrument Sans (4 weights) + Instrument Serif italic
├── values/strings.xml           # English (default)
├── values-fr/strings.xml        # French
└── xml/locales_config.xml       # per-app language (Android 13+)

app/src/test/java/com/airbuds/companion/data/
├── ble/
│   ├── BudsSessionTest.kt       # init + agent/partner battery snapshot
│   ├── FrameChunkerTest.kt      # MTU-sized write splitting
│   ├── RaceAncTest.kt           # ANC payloads and state parsing
│   ├── RaceBatteryTest.kt       # agent level, relay request/response
│   ├── RaceCodecTest.kt         # encoding, limits, malformed frames
│   ├── RaceInitializerTest.kt   # init sequence, NVKEY routing, device info
│   ├── RaceParserTest.kt        # fragments, concatenation, resync
│   ├── RaceCommandQueueTest.kt  # matching, timeout, retry, serialization
│   └── YfyBatteryParserTest.kt  # 0x2100 battery/charging notification
├── repository/
│   └── BudsRepositoryTest.kt    # attach, refresh, detach, error mapping
└── update/
    ├── AppReleaseParserTest.kt  # release JSON and APK selection
    └── AppVersionTest.kt        # numeric version parsing/comparison
```

## Manual checks (earlier AVD API 30, 1080×2340)

- [x] Popup anchored at the bottom, above the navigation bar, entering from the bottom.
- [x] Popup shown automatically at launch, then dismissible with the close button,
      back or a scrim tap.
- [x] Reopened from the hero card and the button.
- [x] ANC change in the popup reflected immediately on the home screen.
- [x] State (battery, ANC, popup visibility) preserved across rotation.
- [x] Light and dark rendering.
- [x] Scrollable popup in landscape without clipping.
- [x] English UI by default and French UI through the system locale.
- [ ] Background blur to verify on an API 31+ device (not active on the API 30 AVD).

## Manual checks (emulator API 35, 1080×2400)

System overlay (debug):

- [x] Overlay permission requested and granted from the diagnostics screen.
- [x] Notification posted and the `connectedDevice` foreground service started.
- [x] Card visible above the launcher and above a third-party app, anchored to
      the bottom.
- [x] Light and dark rendering of the card.
- [x] Hidden on screens that call `Window.setHideOverlayWindows(true)` (for
      example Settings), which is expected platform behaviour.

## Next steps

1. Finish the UI refresh: popup sheet, settings and onboarding; preview the
   connected home state; polish dark mode.
2. Validate the refreshed screens against the real AB1571AM pair.
3. Study the FOTA package container on a sacrificial pair before attempting a
   flash.
4. Cut a `v0.5` tag once the UI lands. R8, signing and the notification
   permission are already in place.

See [`plan.md`](plan.md) for the complete milestone breakdown.

## Notes

- The product popup is **in-app**. The system-wide card is the same content in a
  `TYPE_APPLICATION_OVERLAY` window hosted by a `connectedDevice` foreground
  service, showing the live session. Android hides non-system overlays on
  sensitive screens that call `Window.setHideOverlayWindows(true)` — Settings
  and some permission dialogs, for example — so the card is not guaranteed
  everywhere.
- In **debug builds**, “Diagnostics (debug)” on the home screen requests the
  BLE permissions, scans (with or without the Airoha service filter), connects,
  runs the initialization and shows the raw RACE log. The release build uses the
  production connect sheet instead.
- UI screenshots were captured on the `jellyfin` AVD (Pixel 7, API 35,
  1080×2400). The phone is left free for hardware validation.
- English is the primary project language; the app UI also ships a French localization.
