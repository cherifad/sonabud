# Sonabud

<img src="docs/screenshots/logo.svg" width="96" align="right" alt="Sonabud mark" />

> **Language:** English. The app UI is also available in French.

[![Latest release](https://img.shields.io/github/v/release/cherifad/sonabud?style=flat-square&label=release)](https://github.com/cherifad/sonabud/releases/latest)
[![Android CI](https://github.com/cherifad/sonabud/actions/workflows/android.yml/badge.svg)](https://github.com/cherifad/sonabud/actions/workflows/android.yml)

Android companion app for Airoha/Flycc earbuds, built with **Jetpack Compose**.
The UI is warm and editorial — bone and charcoal canvases, an amber accent, and
Instrument Sans with serif accents — and every control drives the live BLE
session.

The RACE protocol core (frame model, codec, stream parser, serialized command
queue), the GATT/SPP transports and the vendor settings channel are
implemented. The protocol is documented in [`PROTOCOL.md`](PROTOCOL.md); the
roadmap is in [`plan.md`](plan.md).

| Light | Dark |
|---|---|
| ![Light home](docs/screenshots/home-light.png) | ![Dark home](docs/screenshots/home-dark.png) |

Captured with the earbuds connected: battery, the 24 h history and the
noise-control block.

## The card

| In the app | Over other apps |
|---|---|
| ![Popup card](docs/screenshots/overlay-inside.png) | ![System overlay](docs/screenshots/overlay-outside.png) |

The same card opens from the home screen and floats over other apps when the
earbuds connect or the case opens.

<p align="center">
  <img src="docs/screenshots/overlay-demo.gif" width="300" alt="The overlay sliding in over another app">
</p>
<p align="center"><sub>The overlay sliding in over another app — <a href="docs/screenshots/overlay-demo.mp4?raw=true">60 fps MP4</a></sub></p>

## Download

Get `Sonabud-vX.Y.Z.apk` from the
[latest release](https://github.com/cherifad/sonabud/releases/latest).

- Android 8.0+ (`minSdk 26`).
- **One universal APK**: it contains `arm64-v8a`, `armeabi-v7a`, `x86` and
  `x86_64`, so the same file runs on phones, tablets and emulators.
- Allow installs from this source once; the in-app updater uses the same
  signature, so later releases install over this one.
- The APK is minified with R8 and signed in CI; the version comes from the tag
  (`versionName = vX.Y.Z`, `versionCode = X * 10000 + Y * 100 + Z`) and the
  release notes come from [`CHANGELOG.md`](CHANGELOG.md).

## Features

**Session**

- Connect sheet with permissions, paired devices, scanning and up to eight
  remembered earbuds; reconnection is automatic.
- Live left/right/case levels, unknown-safe (`—` rather than a fake value) and a
  caption when the case level is only the last report.
- A rolling 24 h battery chart, sampled once a minute while connected.
- Bilingual UI (English default, French), per-app language on Android 13+.

**Noise control**

- Off, Noise Cancelling, Transparency and Adaptive, with the same icons in the
  app, the popup and the home-screen widget.
- Vendor settings: ANC filter, head tracking, conversation awareness, in-ear
  detection, wind-noise reduction, game mode and EQ presets.
- A hint when a mode is accepted but not applied (the buds are not worn).

**Everywhere**

- Bottom-anchored popup, a system overlay card, a rich foreground notification
  with ANC actions, a Quick Settings tile and launcher shortcuts.
- Home-screen widget (4×2, light and dark) that follows the app theme.
- Find my earbuds (rings both buds for up to a minute) and rename (the stored
  name is read back from the earbuds).
- Debug-only diagnostics: permissions, scan, connection, initialization and the
  raw TX/RX RACE log.

## Build

Requirements: JDK 17+ (tested with JDK 21), Android SDK 36 and build-tools 36.0.0.

```bash
echo "sdk.dir=/opt/android-sdk" > local.properties   # if missing
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Git workflow

- `main` is release-only; `develop` is the integration branch.
- Work happens on `feat/...`, `fix/...`, `chore/...` or `docs/...` branches cut
  from `develop`; pull requests target `develop`.
- Releases merge `develop` into `main` and are tagged `vX.Y.Z`.

See [`AGENTS.md`](AGENTS.md) for the details.

## CI and releases

`.github/workflows/android.yml` runs `testDebugUnitTest`, `lintDebug`,
`assembleDebug` and `assembleRelease` on every push and pull request. A `vX.Y.Z`
tag publishes a GitHub Release with `Sonabud-vX.Y.Z.apk`, using the matching
`CHANGELOG.md` section as its notes and checking that the APK carries every ABI.
Releases are signed consistently, so the in-app updater can install them over
each other.

## Structure

```
app/src/main/java/com/airbuds/companion/
├── data/          # BLE (RACE, GATT/SPP, vendor 0x2100), preferences, repository, updater
├── domain/model/  # battery, connection and error models
├── model/         # ANC modes
├── overlay/       # foreground service, overlay card, state holder
├── session/       # process-wide controller (attach, polling, actions, widget push)
├── tile/          # Quick Settings tile
├── ui/            # home, popup, connect sheet, settings, diagnostics, theme
└── widget/        # Glance home-screen card

app/src/main/res/
├── font/          # Instrument Sans + Instrument Serif italic
├── values/        # English
├── values-fr/     # French
└── xml/           # widget info, locales, shortcuts
```

## Notes

- The system overlay is a `TYPE_APPLICATION_OVERLAY` window hosted by a
  `connectedDevice` foreground service. Android hides non-system overlays on
  screens that call `Window.setHideOverlayWindows(true)` (Settings, some
  permission dialogs), so the card is not guaranteed everywhere.
- “Diagnostics (debug)” is present only in debug builds; the release build uses
  the production connect sheet.
- English is the project language; the UI also ships a French localization.
