# Changelog

Release notes for Sonabud. The section matching the pushed tag is published as
the GitHub release body by CI.

## v0.7.0 — Setup

One universal APK for every device: **`Sonabud-v0.7.0.apk`**
(`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`). Android 8.0+ (`minSdk 26`).

### Highlights

- **New onboarding**: every step now leads with one illustration — a pulsing
  Bluetooth radar, a miniature of the live card inside a phone for the overlay,
  and a green check when everything is ready. Shorter copy, status pills and a
  vertically centred layout instead of paragraphs.
- **Overlay access in first-run**: the optional "display over other apps" step
  opens Android's screen once, can be skipped, and advances by itself once the
  permission is granted.
- **In-app language**: Settings → Language offers System / English / Français
  and applies immediately. Android 13+ shares the choice with the system
  per-app language; older releases wrap the activity, overlay, tile and widget.
- The README now shows the card in the app, over another app, and a 60 fps clip
  of the overlay sliding in.

### Install

1. Download `Sonabud-v0.7.0.apk` below.
2. Allow installs from this source when Android asks.
3. Open the app, grant Bluetooth access and pick the earbuds in the connect
   sheet.

The APK is minified with R8 and signed with the project key, so later releases
install over this one and the in-app updater keeps working.

### Known limitations

- FOTA is documented but not implemented; flashing is not supported.
- The case level is only as fresh as the last status report; the app labels it
  as “last seen” after ten minutes.
- Android hides non-system overlays on screens that call
  `Window.setHideOverlayWindows(true)` (Settings and some permission dialogs).
- A normal app cannot drop A2DP/HFP itself; “Disconnect from phone” opens the
  system Bluetooth page.
- Validated with AB1571AM earbuds and FlyCC 2.0.35 only.

**Full changelog:** https://github.com/cherifad/sonabud/compare/v0.6.0...v0.7.0

## v0.6.0 — Companion

One universal APK for every device: **`Sonabud-v0.6.0.apk`**
(`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`). Android 8.0+ (`minSdk 26`).

### Highlights

- **Adaptive noise control**: Off, Noise Cancelling, Transparency and Adaptive
  are first-class modes with matching icons in the app, the popup and the
  widget.
- **Battery history**: levels are sampled once a minute and charted over the
  last 24 hours, per device.
- **More vendor settings**: ANC filter, head tracking and conversation
  awareness next to game mode, wind-noise reduction, in-ear detection and the
  FlyCC EQ preset names.
- **Theme**: System / Light / Dark, applied live to the app, the overlay card
  and the home-screen widget.
- **Remembered devices**: up to eight earbuds, most recent first, with Forget.
- **Find my earbuds** and **rename**: recovered the vendor payloads
  (`0x2C01`, `0x0A01` on NVKEY `0xF203`) and read the stored name back from the
  earbuds.
- **Home-screen widget**: live battery and noise control in a 4×2 card that
  follows the app theme; a Quick Settings tile and launcher shortcuts sit next
  to it.
- **Notifications**: a rich foreground notification with live levels and ANC
  actions, plus a low-battery alert.

### Install

1. Download `Sonabud-v0.6.0.apk` below.
2. Allow installs from this source when Android asks.
3. Open the app, grant Bluetooth access and pick the earbuds in the connect
   sheet.

The APK is minified with R8 and signed with the project key, so later releases
install over this one and the in-app updater keeps working.

### Known limitations

- FOTA is documented but not implemented; flashing is not supported.
- The case level is only as fresh as the last status report; the app labels it
  as “last seen” after ten minutes.
- Android hides non-system overlays on screens that call
  `Window.setHideOverlayWindows(true)` (Settings and some permission dialogs).
- A normal app cannot drop A2DP/HFP itself; “Disconnect from phone” opens the
  system Bluetooth page.
- Validated with AB1571AM earbuds and FlyCC 2.0.35 only.

**Full changelog:** https://github.com/cherifad/sonabud/compare/v0.5.0...v0.6.0

## v0.5.0 — Warm

- Warm editorial UI, `s.` brand mark, fast auto-connect and instant disconnect.
- Live system overlay with working listening-mode controls.
- Battery per channel, vendor settings, R8/resource shrinking and CI signing.

## v0.4.2 and earlier

See the [releases page](https://github.com/cherifad/sonabud/releases).
