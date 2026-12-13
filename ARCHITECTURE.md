# Architecture & Hardware Notes

This document explains how **BÆO Bar** runs on the Sanytron UltraBar X CoreBar, how it bridges gaps in the LineOS plugin SDK, how it achieves glass-style rendering on Android 10 without `RenderEffect`, and how the security model keeps credentials and physical entry safe.

## Why a standalone plugin app (and NOT a HOME launcher)

The UltraBar X CoreBar runs **Android 10 (API 29)** under Sanytron's LineOS launcher on a 7-inch **1424 x 280 px (160 dpi, 1 px = 1 dp)** horizontal touch strip.

Two hardware realities shape the entire architecture:

1. **Never replace the Android HOME launcher.** The QuantumLink module CAN bus only starts from LineOS's own `HomeActivity`. Making a third-party app the default launcher leaves the magnetic modules unresponsive after boot or updates. Instead, BÆO Bar declares an exported LineOS plugin service (`plugin/PluginService.kt`, using `com.github.Qinkunex:ultrabarx-integration-sdk:1.1.1`). LineOS auto-starts the service at boot, and the service brings `MainActivity` forward (requiring `SYSTEM_ALERT_WINDOW`).
2. **Touch is slow and the strip is 280 dp tall.** Every interactive target is sized for a finger at coffee-table distance (48 dp tabs and transport controls, 77 to 107 dp tiles, no ripples that add perceived lag), with all navigation designed around horizontal layouts and physical KnobKey/DotKey muscle memory.

## Module event pipeline & LineOS log bridge

```text
KnobKey / DotKey / SenseCube (SDK) ──► PluginService ──► SdkEventParser ──┐
Keyboard (debug / AVD emulator)    ────────────────────► FakeModuleEvents ├─► ModuleEventBus ──► Controller
LineOS logcat (READ_LOGS)          ──► LogcatReader  ──► BarLog ──────────┴─► InfoCube / BarStatusReporter
```

- **SDK events (`plugin/PluginService.kt` + `input/SdkEventParser.kt`):** Receives DotKey edges (`keyCode` by physical position: `0` = big pill, `1` = small bottom, `2` = small top), KnobKey rotary detents (`±1`) and push clicks, plus SenseCube lux, temperature, humidity, and undocumented sound-level (`noise` dB) events. `KeyGestures` turns raw down/up edges into tap, double-tap, triple-tap, and hold gestures.
- **What the SDK does not forward (`input/LogcatReader.kt` + `input/BarLog.kt`):**
  - On LineOS 1.0.10, SenseCube radar presence triggers (`QLinkSenseCube onProximityTriggerSignalReport`, CAN ID `0x012`, sub-device `13`, `0201`) and shock taps (`onShockWakeStateReport`) never reach plugins directly; LineOS consumes shock taps as internal scenes (`SCENE default:6:sense_cube:N`). Granting `READ_LOGS` lets the app read radar triggers (converting triggers within 15 s into occupancy plus triggers/min telemetry), shock tap events, VivoCube button frames, and the launcher PID.
  - Because SenseCube taps are intercepted by LineOS, the app exposes two plugin actions (`baeo.wake` and `baeo.screen_off`) that can be bound to SenseCube tap slots in UltraWorkSpace.
  - SenseCube's front status light is driven by the cube's own firmware and has no Android SDK API.

## Zero-`RenderEffect` Glass UI on Android 10

Android 10 lacks `RenderEffect` for real-time GPU backdrop blur. Running software Gaussian blur per frame on a wide 1424 x 280 strip would drop frames and heat up the bar. Instead, the B12/B13 visual system uses two cheap pre-rendered bitmap tricks:

1. **Quarter-scale colour field (`ui/Backdrop.kt`):** Renders a smooth mesh of deep Sea glass greens (`#214739`, `#1E3F33`), teal (`#1E4842`), dusky rose on the right (`#52253A`), and a softer album-art-derived glow into a **356 x 70** bitmap once per tint change, stretched bilinearly and crossfaded over 900 ms in the draw phase only (zero recompositions).
2. **Instant frosted overlays (`Modifier.frost`):** Any popup covering a page (Light control, Volume dials, Voice Assist, Settings, PIN pad) draws its exact root-aligned slice of that pre-rendered colour-field bitmap under a semi-transparent tint. It reads like frosted glass for the cost of one bitmap draw.
3. **Blurred album art (`ui/ArtBlur.kt`):** Shrinks artwork to 48 px, runs a 3-pass sliding-window box blur, saturates, darkens, and blends 70/30 into the Night well. Both `BackdropTest` and `ArtBlurTest` enforce WCAG contrast bounds (>= 4.5:1 for ink and muted text over the brightest possible pixel of every tint and pure-white/yellow/cyan artwork) as unit tests.

## Home Assistant client & resilience (`ha/`)

`HaClient` talks directly to Home Assistant over a single standard WebSocket (`/api/websocket`) using `subscribe_entities` scoped strictly to `E.WATCH` (preventing noisy unrelated sensors from causing recompositions). Two failure modes learned from earlier embedded HA dashboards are designed out:

- **Epoch-matched callbacks:** An inline OkHttp `onFailure` before `newWebSocket` returns cannot wedge the connection state in `CONNECTING` forever, and stale socket callbacks are ignored.
- **Seed-wins cache:** The disk entity cache fills initial gaps before HA responds, and never overwrites live state once seeded.
- **No silent replay:** Calls made while offline fail immediately with a toast rather than firing unexpectedly later when Wi-Fi returns.

## Media browser & 5-step artwork chain (`browser/`)

The media browser lives inside the Media page panel and combines:
- An optional LAN Sets server (`SetsApi`, configurable URL, cached on disk for instant cold opens)
- Home Assistant's `media_player/browse_media` and `media_player/search_media` over the Music Assistant player
- Sonos favourites when available
- STT-only local voice search (`start_stage: stt, end_stage: stt`, so no HA intent executes)

Every browsed item passes through `ArtChain` (own art -> parent album / 2x2 playlist mosaic -> bundled mix cover -> artist/DJ image -> deterministic Sea glass generated tile with Syne initial), decoded at tile dimensions in RGB_565 with a bounded memory LRU + 30 MB disk cache.

## VivoCube info cube & upload-leak mitigation (`cube/`)

The 2-inch 240 x 240 VivoCube receives cards packaged in Sanytron's LVGL RGB565 `.tgz` format (`CubePackage.kt`) posted to `127.0.0.1:8080/upload?serialNo=<serial>`.

- **LineOS callback leak guard (`LeakGuard`):** On LineOS 1.0.10, every `/upload` leaks a UID 1000 Android `ConnectivityManager` network callback (system cap: 100). `InfoCube` tracks uploads per launcher PID (and optionally reads exact counts from `dumpsys connectivity` when `DUMP` is granted), caps uploads at 40 per launcher run (or 80 system callbacks), and backs off 5 s to 5 min on errors.
- **Layer switching over `:7431` (`CubeLink.kt`):** Pairing with the CoreBar's local TLS hub on port 7431 (user taps Approve on the bar; self-signed cert is TOFU-pinned) lets the app upload all 6 cards as 6 layers in a single package and switch active cards via property 9 writes with zero further uploads until idle/alert text changes.
- **Triple-gated door let-in:** Holding the Door card checks (1) the cube is showing Door, (2) HA's intercom event was a `ring` within the last 60 s at the moment of the hold, and (3) HA's `script.ultrabar_cube_let_in` re-verifies the 60 s window and writes to the logbook before releasing the building door (never the apartment lock).

## Security model (`core/SettingsSecurity.kt`)

Because the CoreBar runs an `eng` build with root Wi-Fi ADB and exposes local ports (`5555`, `7431`, `8080`), treat it as an untrusted LAN device:

- **Zero secrets in code or APK:** HA URL, HA token, MQTT host/user/password, and VivoCube serial are entered only at runtime or pushed once via `import.json` (which is deleted immediately after parsing). `allowBackup` is disabled.
- **Non-admin HA user + dedicated MQTT user:** Create a local-only non-admin HA user for the bar and a topic-scoped Mosquitto user (`topic write ultrabar/#` + `homeassistant/device/ultrabar_x_club/config`).
- **Settings PIN & host-change token wipe:** Settings requires a 2 s wordmark hold + salted SHA-256 PIN (5 wrong tries = 60 s lockout). Changing the HA host automatically wipes the stored token; changing the MQTT host/user wipes the stored password.
- **LAN-only plaintext policy:** `UrlPolicy` allows `http://` only for RFC 1918 / `.local` / `.lan` / `.home.arpa` / single-label LAN hosts; anything else requires `https://`.
- **Hardware lock safety:** No physical key can unlock the front door. Unlocking requires a deliberate 1.5 s on-screen press-and-hold.
- **Network isolation:** Put the bar on a reserved DHCP IP and restrict inbound traffic to ports `5555`, `7431`, and `8080` to your workstation only.
