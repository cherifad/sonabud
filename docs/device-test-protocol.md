# On-device validation protocol — connection, battery, ANC, disconnect

Status: **draft, waiting for the phone to be plugged in**
Build under test: the current working tree (`feat/ble-race` + local fixes),
debug APK. No release/FOTA work.

This document is the runbook for the session. The agent drives `adb`, captures
evidence and reads the state; the user performs the physical actions (case,
earbuds, Bluetooth, taps) and confirms what is audible.

---

## 1. Why we test on device

The fixes in this branch cannot be proven by unit tests alone:

| Reported problem | Root cause fixed | On-device proof |
|---|---|---|
| Battery unreliable / stale | AB157x answers `0x0CD6` with a **`0x5D` indication**; the queue only completed on `0x5B` | levels appear without a status push, no battery read timeouts, `0x5D 0x0CD6` frames in the trace |
| Battery on wrong ears | home screen used the agent as “Left” instead of the audio-channel mapping | L/R match FlyCC and the charging-bit log |
| ANC sometimes does nothing | one lost frame switched the session to the unimplemented Airoha `0x0E06` opcode; read-back reverting the UI | each tap applies, rapid taps keep the last one, a forced lost ack is recovered |
| Disconnect leaves stale UI | only the repository was detached, UI fields were kept | after the link dies, no name/level/mode remains anywhere |

---

## 2. Roles, hardware and access

### 2.1 Hardware

- Phone: the device behind `adb` (model + Android version recorded in P0).
- Earbuds: the AB1571AM / YueHu pair (Airoha RACE over SPP/RFCOMM).
- A steady noise source (fan, traffic, AC) + audio playback for the audible ANC
  checks. A silent room makes Transparency vs ANC indistinguishable.
- The vendor app (`com.airoha.twshelper`, FlyCC) installed, for the L/R ground
  truth. **Only one app can hold the control channel at a time.**

### 2.2 Access

The phone is unplugged for now. When it is connected, first resolve how the
agent reaches adb. The known SSH entry is:

```
Host wsl-debian
    HostName 127.0.0.1
    Port 2223
    User adlen
    IdentityFile ~/.ssh/id_ed25519
    ProxyJump windows-dev
    RemoteForward 5037 127.0.0.1:5037
```

Discovery, in order:

```bash
# 1. Is an adb server already reachable? (RemoteForward in place)
adb devices -l

# 2. If not, is something listening on the forwarded port?
ss -ltnp | grep 5037

# 3. Point adb at that server explicitly
ADB_SERVER_SOCKET=tcp:127.0.0.1:5037 adb devices -l

# 4. If nothing listens, the SSH session carrying the RemoteForward is not up;
#    the user starts it, then step 1 is retried.
```

The device is usable when `adb devices -l` shows it as `device` (not
`unauthorized`/`offline`). Record:

```bash
adb shell getprop ro.product.model
adb shell getprop ro.build.version.sdk
adb shell getprop ro.build.version.release
adb shell settings get global bluetooth_name
```

### 2.3 Safety

- No FOTA, no factory reset, no `pm clear` of FlyCC.
- `pm clear com.airbuds.companion` is used once (P0.4) and only wipes Sonabud.
- Bluetooth toggles are fine; do not unpair the earbuds (needed for SPP).
- If a test needs the vendor app, Sonabud is force-stopped first (exclusive
  channel).

---

## 3. Test build and instrumentation

### 3.1 Already in the build

- Debug diagnostics screen (debug builds only).
- Logs: `BudsController`, `BudsSession`, `SppTransport`, `GattTransport`.
- `BudsController` logs `Ready`, `Snapshot … side=… battery=…`, YFY status
  events, `setAnc(...)`, `Read back … writing again`, link-loss lines.
- `BudsSession` logs battery/ANC read failures.

### 3.2 Proposed additions (debug-only, needs approval)

Two small additions make the failures objectively observable; both are
compiled into the debug APK only.

1. **`RaceIO` frame trace** — `TX`/`RX type=0x.. cmd=0x.... payload=..` for every
   frame in the live session (not the diagnostics screen). Needed to prove:
   - the battery answer is `RX 05 5D 05 00 D6 0C 00 <ch> <level>`;
   - ANC writes go out as `0x2100 0F 09 00 00 <v> 00` and never `0x0E06`;
   - a poll is one outstanding command at a time, every 5 s.
2. **Fault injection** — a debug manifest receiver:
   ```bash
   adb shell am broadcast -a com.airbuds.companion.DEBUG_FAULT \
       -n com.airbuds.companion/.debug.DebugFaultReceiver \
       --es action drop_next_answer
   ```
   Actions: `drop_next_answer` (the next frame that would complete a request is
   swallowed, so that request times out and retries), `drop_next_battery`
   (only `0x0CD6`), `drop_next_anc_read` (only `0x2100/0x0A`), `clear`.
   This is the deterministic reproduction of the “ANC sometimes does nothing”
   bug. The receiver exists only in the debug source set and is documented as
   not shippable.

If the additions are declined, section 7.4 (A5) is exploratory only and the
battery `0x5D` proof is indirect (no timeout logs + UI values).

### 3.3 Evidence conventions

Session folder on the agent machine:
`/tmp/opencode/device-tests/<YYYYMMDD-HHMM>/`

Files:

- `logcat.txt` — full session, with phase markers.
- `NN-<testid>-<label>.png` — screenshots.
- `NN-<testid>-ui.xml` — `uiautomator` dumps.
- `notes.md` — user's audible/visual observations, time-stamped.
- optional `btsnoop_hci.log` (GATT only; the live channel is SPP, so this is
  not the primary evidence).

Phase markers are written into logcat and are the timeline:

```bash
adb shell log -t SONABUD-TEST "BEGIN T-B1"
# ... action ...
adb shell log -t SONABUD-TEST "END T-B1 result=pass"
```

Log capture (one for the whole session):

```bash
adb logcat -c
adb logcat -v threadtime \
  -s BudsController:V BudsSession:V SppTransport:V GattTransport:V \
     RaceIO:V DebugFaults:V AndroidRuntime:E SONABUD-TEST:V \
  > logcat.txt
```

Common captures:

```bash
adb exec-out screencap -p > shot.png
adb shell uiautomator dump /sdcard/ui.xml && adb pull /sdcard/ui.xml ui.xml
adb shell dumpsys activity services com.airbuds.companion
adb shell dumpsys notification --noredact | grep -i -A5 -E 'sonabud|buds_overlay'
adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity'
adb shell run-as com.airbuds.companion cat shared_prefs/sonabud.xml   # debug build
```

Pass criteria are checked against both the screenshot and the log; a UI-only
check is not enough and a log-only check is not enough.

---

## 4. Phase 0 — preflight (agent only unless noted)

| ID | Action | Pass |
|---|---|---|
| P0.1 | `adb devices -l`, record model/SDK/BT name | device `device`, identity recorded |
| P0.2 | `adb install -r app/build/outputs/apk/debug/app-debug.apk`; `sha256sum`; `dumpsys package … | grep versionName` | installs, version recorded |
| P0.3 | `adb shell am force-stop com.airoha.twshelper`; `adb shell am force-stop com.airbuds.companion` | neither app running |
| P0.4 | Fresh start: `adb shell pm clear com.airbuds.companion`; grant BT/notifications; overlay appop; battery whitelist (below) | permissions granted |
| P0.5 | User completes onboarding once; app shows “Connect earbuds” | home visible |
| P0.6 | Put the earbuds in the case, lid closed, Bluetooth on | no session, no `Ready` in the log |
| P0.7 | Start `logcat` capture, marker `BEGIN P0` | log file growing |

Commands for P0.4:

```bash
adb shell pm clear com.airbuds.companion
adb shell pm grant com.airbuds.companion android.permission.BLUETOOTH_SCAN
adb shell pm grant com.airbuds.companion android.permission.BLUETOOTH_CONNECT
adb shell pm grant com.airbuds.companion android.permission.POST_NOTIFICATIONS
adb shell appops set com.airbuds.companion SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +com.airbuds.companion
```

On Android < 12, `BLUETOOTH_*` grants fail harmlessly; `ACCESS_FINE_LOCATION`
is the runtime permission instead.

---

## 5. Phase 1 — transport and attachment

| ID | User action | Agent capture | Pass |
|---|---|---|---|
| C1 | Launch Sonabud with the buds in the case | screenshot, `dumpsys activity services`, log | home says “Connect earbuds”; no FGS/notification; no `AndroidRuntime` |
| C2 | Take both buds out / open the case and leave the app foreground | log + screenshot at +1 s and +10 s | `Connected via SPP` (or GATT fallback), `Ready` ≤ 15 s, UI “Connected”, one `Snapshot` line |
| C3 | Tap “Stop session”, then “Connect earbuds” → pick the device | log | second attach succeeds, same criteria |
| C4 | Send the app to background (`KEYCODE_HOME`), wait 2 s, open the case | screenshot; log `overlay request: uiVisible=false` | overlay card appears (overlay permission granted) |
| C5 | `am force-stop`, relaunch while the buds are out | log | auto-attach ≤ 10 s without touching the connect sheet |

Note: the app tries **SPP first for bonded classic devices** and falls back to
GATT. Record which path was used; a GATT failure alone is not a regression if
SPP succeeds.

---

## 6. Phase 2 — battery

| ID | User action | Agent capture | Pass |
|---|---|---|---|
| B1 | Fresh connect (P0.4 state) | screenshot at +1 s/+3 s, log | both earbud levels appear ≤ 3 s after `Ready`; not “—” |
| B2 | Leave in range, idle 90 s | log slice | **no** `left battery read failed` / `right battery read failed`; with `RaceIO`: `0x5D 0x0CD6` answers with `status=0, channel, level`; polls every ~5 s |
| B3 | Put **only the left** bud in the case, leave the right out | `RaceIO` log + screenshot | within 3 s a `0x0D`/`0x2100` push shows the charging bit on the left byte; no timeout logs; take it out again |
| B4 | Force-stop Sonabud, open FlyCC, compare L/R (screenshot), force-stop FlyCC, reopen Sonabud | FlyCC screenshot + Sonabud screenshot | Sonabud Left = FlyCC Left, Right = FlyCC Right (allow ±1 %); `Snapshot … side=…` matches |

B4 needs `am force-stop` on both sides: the RFCOMM channel is exclusive, so
merely backgrounding Sonabud can make FlyCC fail to attach and vice versa.
| B5 | Background 30 s, change the buds (one in case and back), foreground | screenshot + log | levels refresh ≤ 2 s after ON_START (`lastBatteryRefreshAt` path) |
| B6 | Play audio 10–15 min (optional, asks for patience) | screenshots before/after | at least one level change is reflected within 10 s |

B2/B3 are the core regression checks for the `0x5D` answer. On the old build the
90 s window produces a read-failure pair every poll; on this build it must be
silent.

B4 is the only way to prove the labels, because both earbuds usually report the
same percentage. Do not skip the FlyCC comparison.

---

## 7. Phase 3 — ANC

Set up a noise source and playing audio before A2/A3, otherwise the audible
check is meaningless.

| ID | User action | Agent capture | Pass |
|---|---|---|---|
| A1 | With the app disconnected, set Off via the earbud button; connect | log + screenshot | Off is selected; `ancAvailable` true; no `Vendor ANC read failed` |
| A2 | Cycle the earbud button Off → ANC → Transparency → Off | log + screenshots | UI follows each push (event 8) within ~2 s |
| A3 | From the home screen apply Noise Cancelling, Transparency, Off | log + screenshot after each | audible change; UI stays on the choice for 10 s; `RaceIO` shows `0x2100 0F 09 00 00 <v> 00` + ack `0F 09 01 00 00`, then `0A` read-back with the same value; **no** `trying Airoha MMI` |
| A4 | Four rapid taps (<2 s) ending on Transparency | log + screenshot at +2 s | final UI = Transparency and audible Transparency; no flicker back afterwards |
| A5 | Fault injection (debug harness): `drop_next_answer`, then apply ANC; then `drop_next_anc_read`, apply again | log | first write recovered by `Vendor ANC write failed, retrying once`; second change goes out as `0x2100/0x0F`; **never** `trying Airoha MMI`; UI not disabled |
| A6 | Change ANC from the popup and from the overlay (background) | screenshots | same result as A3 |
| A7 | Screen off/on, then `am force-stop` + relaunch, connected | log + screenshot | mode read correctly, no MMI fallback |

A5 is the deterministic reproduction of the reported bug. Without the harness,
the fallback is an exploratory test: move the phone ~8–10 m away or cover the
buds for a few seconds, tap a mode, come back, tap another; record it as
exploratory (not pass/fail).

Expected logs for the failure (must not appear on this device):
`Vendor ANC write failed, trying Airoha MMI` and `ANC command failed`.
`Vendor ANC read failed` may appear once on a real glitch but ANC must keep
working afterwards.

A7: after a link loss the session is torn down, so a full reconnect must
re-handshake; the mode is read from the firmware, not from the UI.

---

## 8. Phase 4 — disconnect and full refresh

Expected notification policy, so it is not mistaken for a failure:

- **Stop session**: the foreground service and its notification stop. The phone’s
  A2DP/HFP link is left alone; Android does not let a normal app drop it
  (`BluetoothA2dp.disconnect` is a privileged system API). Settings →
  “Disconnect from phone” opens the system Bluetooth page for that.
- **System link loss** (buds off / Bluetooth off): the card clears and the
  overlay hides; the foreground service is kept so the app can reattach in the
  background, so its notification may remain. This is intentional.

| ID | User action | Agent capture | Pass |
|---|---|---|---|
| D1 | While foreground and connected, put both buds in the case and close it (or power them off) | screenshots at +2 s/+6 s; UI dump; log | `Session link lost`/`System link down`; device name, both levels, ANC availability and feature rows cleared; “Connect earbuds”; popup closed; UI dump contains no `%`; overlay hidden |
| D2 | Reopen the case / take them out, app foreground | screenshots; log | auto re-attach, levels and ANC return |
| D3 | Tap “Stop session”, then open the case | screenshot; `dumpsys activity services`; notification dump | full clear; **no** auto-reconnect; service/notification gone. The phone audio link is managed from Settings → “Disconnect from phone”. |
| D4 | Toggle Bluetooth off, wait 5 s, on | log + screenshot | D1 clear, then auto re-attach when the OS restores the link |
| D5 | Settings → Forget device, then relaunch, open the case | `run-as … shared_prefs/sonabud.xml`; screenshot | no `last_device_address`, no battery keys; no auto-connect; the connect sheet lists it as paired only |
| D6 | Rapid open/close the case 5× while connected | log + screenshots | no stale name/level after the final clear; no crash; no values reappear from a late read |
| D7 | Kill the app, reopen, then close the case | log | clean attach then clean clear |

D1 checks the whole home + popup + overlay in one action; D6 targets the
late-read race that the repository generation guard fixes.

---

## 9. Phase 5 — regression checks

| ID | Check | Pass |
|---|---|---|
| R1 | Popup battery = home battery (same moment) | identical values/labels |
| R2 | Game mode, wind noise, in-ear detection, EQ preset: toggle, reconnect, reopen | value survives, read-back matches |
| R3 | Overlay: appears on case open in background, ANC from it works, hides on disconnect | as described |
| R4 | Revoke `BLUETOOTH_CONNECT` while connected (optional) | no crash; permission error surfaced |
| R5 | Whole session | no `E/AndroidRuntime`, no ANR, no `0x0E06` frames on this device |

R2 matters because the ANC dialect change touches the shared vendor settings
channel.

---

## 10. Acceptance

A build is validated when:

- **C1–C5, B1–B5, A1–A4, A7, D1–D5, R1–R3, R5** pass.
- A5 passes if the harness is approved; otherwise it is reported as “not
  exercised deterministically”.
- B6 is informational.
- No failure whose log lacks a saved slice + screenshot + reproduction steps.

Severity:

- **Blocker**: no attach, no battery at all, ANC button holds an old mode, stale
  UI after disconnect, crash/ANR.
- **Major**: one read times out, popup/home mismatch, mode flicker.
- **Minor**: cosmetic/notification wording.

---

## 11. Session order and duration

Minimum viable session (~35–45 min):

1. P0 (5 min) → C1–C2 (5) → B1–B4 (10) → A1–A4 (10) → D1–D3 (8) → R1 (2).

Full session (~75–90 min): everything, plus D4–D7, A5–A7, B5–B6, R2–R4.

Run the minimum session first. If all P0 checks pass, schedule the rest. Do not
mix the battery drain test (B6) with the rest; it is a separate run.

---

## 12. Report template

Per test:

```
T-xx  PASS/FAIL
Action: what the user did, at what marker
Expected: ...
Observed: screenshot file + log lines (copy the exact lines)
Notes: audible result, timing, anomalies
```

The final report lists: build sha256, phone, earbuds, transport used (SPP/GATT),
test results, and the three things that still need a follow-up.

---

## 13. Open questions before the session

1. **Access**: is the agent running on the host that owns the SSH config, or
   should it connect to `wsl-debian` first? The RemoteForward must be up; the
   device is unplugged now, so we will verify at P0.1.
2. **FlyCC**: installed and usable for the L/R ground truth (B4)?
3. **Debug instrumentation**: approve `RaceIO` + the fault-injection receiver?
   Without them, B2's `0x5D` proof and A5's deterministic regression test are
   weaker.
4. **Fresh install**: is `pm clear` + one onboarding acceptable, or should we
   keep the current app data?
5. **Notification policy** on a system link loss (D1) as described in section 8
   — keep the FGS alive for background reattach, or stop it every time?
