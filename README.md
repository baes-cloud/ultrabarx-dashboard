<div align="center">

# BæoHub

<img src="screenshots/hero.png" alt="BæoHub on the Sanytron UltraBar X: the Media page in Day colours above the Lights page in Night colours" width="100%">

**A fast, native Home Assistant dashboard for the Sanytron UltraBar X modular command strip.**<br>
Written from scratch in Kotlin and Jetpack Compose for the 1424 × 280 CoreBar, KnobKey, DotKey, SenseCube, and VivoCube.<br>
No cloud, no WebView, no vendor lock-in.

[![CI](https://github.com/baes-cloud/ultrabarx-dashboard/actions/workflows/ci.yml/badge.svg)](https://github.com/baes-cloud/ultrabarx-dashboard/actions/workflows/ci.yml)
[![Version](https://img.shields.io/badge/version-v1.3.1-8CBDB5)](CHANGELOG.md)
![Android 10](https://img.shields.io/badge/Android-10%20(API%2029)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Home Assistant](https://img.shields.io/badge/Home%20Assistant-WebSocket%20%2B%20MQTT-18BCF2?logo=homeassistant&logoColor=white)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

[Features](#features) · [Hardware controls](#hardware-controls) · [VivoCube](#vivocube-info-cube) · [Security](#security) · [Quick start](#quick-start) · [Under the hood](#under-the-hood) · [Docs](#documentation)

</div>

---

## Why this exists

The Sanytron UltraBar X is lovely tabletop hardware: a 7-inch 1424 × 280 Android 10 touch strip with magnetic snap-on modules (a detented rotary encoder, three mechanical macro keys, a 24 GHz radar/environment cube, and a 2-inch AMOLED satellite cube). Its stock software is still young and leaves big gaps for a smart home.

- The stock Home Assistant app requires an **admin token**, omits covers, locks, scripts, media players, and input booleans, and splits your rooms across disconnected mini-apps.
- It keeps **SenseCube** readings trapped on the bar instead of exposing them to Home Assistant, and has no way to drive **VivoCube** cards from live home alerts, alarms, or intercom rings.

**BæoHub** replaces the daily control surface with one cohesive, sofa-readable Sea glass interface, light by day and dark after sunset, that runs alongside LineOS (never replacing the HOME launcher, so the module bus stays healthy) and speaks directly to Home Assistant over one standard WebSocket plus local MQTT.

|  | Stock UltraBar X apps | BæoHub |
| --- | --- | --- |
| Home Assistant auth | Admin token required for stock HA app | Non-admin local-only user, runtime-only token |
| Media & multi-room | Separate Sonos / MA Mate apps | Pinned Now Playing, one-tap mixes, room volume dials, full in-app Media Browser |
| TV & Plex | Template switches only | Full TV-tab Plex Browser (On Deck, Movies/TV/MTV, shows/episodes, typed + voice search, cold-TV wake) + automatic 2:3 TV movie posters |
| Blinds & Locks | Not native in stock HA app | Multi-stop blind rails + lock-only hardware safety (1.5 s on-screen hold to unlock) |
| Voice assistant | Cloud assistant (DashScope) | Local Home Assistant Assist push-to-talk + STT-only music search |
| SenseCube to HA | On-bar widget only | MQTT auto-discovery (temp, humidity, lux, dB noise, radar presence, shock taps) |
| VivoCube | Static PC-deployed widgets | Live info cube (alarms, calendar, 60 s gated intercom let-in, washer/leak alerts) |
| Look | Flat dark cards | Day and Night themes that follow a Home Assistant sensor, contrast-tested in both |

## How it fits together

```mermaid
flowchart LR
    subgraph Bar["UltraBar X CoreBar (1424 × 280 · Android 10)"]
        Modules["KnobKey · DotKey<br/>SenseCube"] -->|"LineOS Plugin SDK<br/>+ logcat bridge"| App["BæoHub<br/>(Compose · Sea glass Day + Night)"]
        Touch["Touchscreen + Mic"] --> App
        App -->|"LVGL RGB565 .tgz<br/>:8080 upload / :7431 layers"| Cube["VivoCube<br/>(240 × 240 AMOLED)"]
    end
    App <-->|"WebSocket<br/>subscribe_entities · call_service · Assist"| HA["Home Assistant"]
    App -->|"MQTT 3.1.1<br/>HA Auto-Discovery"| Broker["MQTT Broker"]
    App -.->|"Optional LAN HTTP"| Sets["Bæo Sets<br/>(Local Library)"]
    HA --> Sonos["Sonos · Music Assistant"]
    HA --> TV["TV · Plex · Google TV"]
    HA --> Home["Lights · Blinds · Climate<br/>Lock · Intercom · Alerts"]
```

## Features

### Four pages, the BÆOHUB and a pinned player

Media, Climate, Lights and TV sit in one tab strip, with **BÆOHUB**, the status line and the mic to its right. Everything is drawn on one fixed 1424 × 280 grid with one outlined icon set and a handful of text styles. **Now Playing** stays pinned on the right of Media; Climate, Lights and TV use the full width. Tap **BÆOHUB** for the front door, auto lights, colours and LineOS; hold it for 2 seconds for PIN-protected Settings. A swipe in from the left edge closes a popup or goes back a page.

#### Day and Night
| Media, Day | Media, Night |
| :---: | :---: |
| <img src="screenshots/media.png" alt="Media page in Day colours" width="100%"> | <img src="screenshots/media-night.png" alt="Media page in Night colours" width="100%"> |

| Climate, Day | Climate, Night |
| :---: | :---: |
| <img src="screenshots/climate.png" alt="Climate and blinds in Day colours" width="100%"> | <img src="screenshots/climate-night.png" alt="Climate and blinds in Night colours" width="100%"> |

| Lights, Day | Lights, Night |
| :---: | :---: |
| <img src="screenshots/lights.png" alt="Lights page in Day colours" width="100%"> | <img src="screenshots/lights-night.png" alt="Lights page in Night colours" width="100%"> |

| TV, Day | TV, Night |
| :---: | :---: |
| <img src="screenshots/tv.png" alt="TV page in Day colours" width="100%"> | <img src="screenshots/tv-night.png" alt="TV page in Night colours" width="100%"> |

| BÆOHUB, Day | BÆOHUB, Night |
| :---: | :---: |
| <img src="screenshots/apps.png" alt="BÆOHUB page in Day colours" width="100%"> | <img src="screenshots/apps-night.png" alt="BÆOHUB page in Night colours" width="100%"> |

Colours follow one Home Assistant sensor (`binary_sensor.baeo_night`), so the bar can change with your other screens; without it the bar stays on Day. Prefer dark all day? Choose **Night only** on the BÆOHUB page.

#### Status line
<div align="center">
<img src="screenshots/status-line.png" alt="Four states of the status line: all systems ok, a warning, a fault in red, and key feedback" width="588">
</div>

- **One quiet terminal line** beside the wordmark says whether the house is alright. Several messages take turns every 8 seconds, worst first; tap for the next one.
- **What the bar sees itself:** Home Assistant, Zigbee2MQTT or the broker going offline, a leak, the door left unlocked, washing done.
- **What you feed it:** post backups, updates, dead services or anything else to `sensor.house_status` ([how](ha/README.md#status-line-sensor)).
- **Key feedback** uses the same line for a few seconds ("turning club tv off"), red if it didn't work, so nothing pops up over the page.

#### Media & pinned Now Playing
<img src="screenshots/media.png" alt="Media page with BÆOLINK, zones, the Library crate, album-art mixes and pinned Now Playing" width="100%">

- **Library and one-tap mixes:** A record crate opens the full library, next to six full-bleed mix covers.
- **Rooms:** Tap a zone to join or drop it, or long-press it for the volume dials. **BÆOLINK** makes the music follow you and **Unjoin** splits every room.
- **Pinned Now Playing:** Cover, progress, transport, the group volume (tap it for the room dials) and the queue.

| Up next (tap a track to jump to it) | Volume dials, whole group |
| :---: | :---: |
| <img src="screenshots/up-next.png" alt="Queue panel with nine tracks and the playing one highlighted" width="100%"> | <img src="screenshots/volume-club.png" alt="Room dials with the Club dial over the cover" width="100%"> |


#### In-app Media Browser & Voice Search
| Library root | Sets wall (knob focus & filters) |
| :---: | :---: |
| <img src="screenshots/library.png" alt="Media browser library root" width="100%"> | <img src="screenshots/sets.png" alt="Sets browser with filter chips and duration badges" width="100%"> |

| Set detail & enqueue actions | Play-in room selector |
| :---: | :---: |
| <img src="screenshots/set-page.png" alt="Set detail page with Play now, Play next, Add to queue" width="100%"> | <img src="screenshots/play-in.png" alt="Play in room selector" width="100%"> |

| Fresh finds | Voice search |
| :---: | :---: |
| <img src="screenshots/fresh.png" alt="New sets found for you" width="100%"> | <img src="screenshots/voice-search.png" alt="Voice search listening" width="100%"> |

- **Unified library:** Combines an optional LAN Sets server (Sets, Fresh, MOS, Albums, Shows) with Music Assistant (`media_player/browse_media` for Playlists, Artists, Albums, Radio) and Sonos Favourites.
- **5-step artwork chain:** Own cover -> parent album / 2×2 playlist mosaic -> bundled mix art -> artist/DJ photo -> deterministic Sea glass generated tile with Syne initial, decoded at tile size into an LRU + 30 MB disk cache.
- **Knob navigation & letter jump:** Turn the KnobKey to move focus; fast turns jump 3 tiles or step A–Z with an oversized letter bubble.
- **STT-only voice search:** Hold the mic button or DotKey small top key to search across your library by voice without firing HA intents.

#### Per-room Volume Dials
| Media: one room picked | TV: five dials |
| :---: | :---: |
| <img src="screenshots/volume-dials.png" alt="Per-room 270-degree dials with one room picked" width="100%"> | <img src="screenshots/tv-volume.png" alt="Five room dials across the TV page" width="100%"> |

- Turning the KnobKey on Media (or TV when routed to the speakers) opens 270-degree room dials over the page.
- By default the knob adjusts the whole group together; tap any joined room dial to isolate the knob to that room alone (`media_player.volume_set`, debounced), or tap an unjoined dial to join it. Hides 6 seconds after the last input.

#### Lights & adaptive Light Control Popup
<img src="screenshots/lights.png" alt="Lights page with scenes, lamps and rooms" width="100%">

| Long-press popup, colour lamp | Long-press popup, dimmer only |
| :---: | :---: |
| <img src="screenshots/light-popup.png" alt="Brightness fader, eight colours and four whites" width="100%"> | <img src="screenshots/light-popup-dimmer.png" alt="Brightness fader for a dimmable lamp" width="100%"> |

- **Instant sofa status:** A lit lamp's icon takes yellow or the lamp's own colour, so no state text is needed. **Club off** is a neutral grey so it stands apart. Scenes are pills tinted with their own colour.
- **Rooms:** One tile per room, dug into the panel: tap to switch that room off.
- **Adaptive long-press popup:** Long-press any lamp to inspect only what that fixture actually supports (`supported_color_modes`): a tall brightness fader, colour swatches, and Candle / Warm / Soft / Day whites, with live KnobKey dimming.

#### Climate & Blinds on one page
| Aircon off, balcony door open | Knob turning the Sheer blind |
| :---: | :---: |
| <img src="screenshots/climate-balcony.png" alt="Climate page with the aircon off and the balcony open" width="100%"> | <img src="screenshots/blinds-knob.png" alt="Climate page with a dot marking the Sheer blind as the one the knob turns" width="100%"> |

- **Climate:** 270-degree setpoint gauge (16–32 °C, knob-controlled with 600 ms debounce) with the inside temperature under it and on the tab, mode and fan rows, and a balcony door indicator.
- **Blinds:** Separate Blackout (inverted cover handling) and Sheer rows with Shut / 25 / 50 / 75 / Open stops and one-tap Open / Close for both. Tap a side of the page to choose what the knob turns; a dot shows which.

#### TV, Plex & lock safety
<img src="screenshots/tv.png" alt="TV page with two TVs, TV sound and three apps beside Plex On Deck" width="100%">

| Movies library (A to Z / Recent / Unwatched) | TV show seasons and episodes |
| :---: | :---: |
| <img src="screenshots/plex-movies.png" alt="Plex Movies poster strip with sort filters and watched badges" width="100%"> | <img src="screenshots/plex-show.png" alt="Plex show with a season chip and episode cards" width="100%"> |

| Typed and voice Plex search | BÆOHUB: lock, auto lights, colours |
| :---: | :---: |
| <img src="screenshots/plex-search.png" alt="Plex search grouped into Movies and Episodes" width="100%"> | <img src="screenshots/apps.png" alt="BÆOHUB page with the front door, auto lights, colours and LineOS" width="100%"> |

- **TVs at a glance:** Each TV and the TV speaker is drawn as itself and lights up when on; tap to switch it. App buttons carry the colour of their key on the Astrion remote.
- **Full in-bar Plex Browser:** **On Deck** is right there on the TV tab. Tap **Library** (or hold **Plex**) for your auto-discovered libraries, or **Search** to type or talk.
- **Cold-TV playback:** One tap on any film or episode wakes a sleeping Android TV / Google TV over `androidtv_remote`, fires CEC One Touch Play, and launches Plex's `VIEW` deep link straight into the item at its resume point (or falls back to HA `media_player.play_media`).
- **Automatic 2:3 video posters:** When the main speaker is playing TV audio and Plex or Cast reports an active film or episode, Now Playing (and the screensaver) automatically switches to the video player with a 2:3 poster, app/season-episode subtitle, and redirected play/pause/skip controls.
- **Lock-only quick tap, hold to unlock:** Tapping **Lock** locks the door immediately. **Unlock** requires a deliberate 1.5-second on-screen press-and-hold with deep crimson fill feedback, and is never bound to any hardware key.

#### Screensavers, Alerts, Voice & Settings
| Clock screensaver (music) | Clock screensaver (film poster) |
| :---: | :---: |
| <img src="screenshots/screensaver.png" alt="Night clock screensaver with album art" width="100%"> | <img src="screenshots/screensaver-poster.png" alt="Night clock screensaver with a 2:3 film poster" width="100%"> |

| Water leak | Washing's done |
| :---: | :---: |
| <img src="screenshots/alert-leak.png" alt="Water leak alert beside Now Playing" width="100%"> | <img src="screenshots/alert-washer.png" alt="Washing done alert beside Now Playing" width="100%"> |

| Front door left unlocked | Intercom doorbell |
| :---: | :---: |
| <img src="screenshots/alert-door.png" alt="Front door unlocked alert with Lock it and Keep unlocked" width="100%"> | <img src="screenshots/doorbell.png" alt="Doorbell card with camera view and hold to let in" width="100%"> |

| Work alarm (tap snoozes, hold stops) | Local Assist push-to-talk |
| :---: | :---: |
| <img src="screenshots/work-alarm.png" alt="Work alarm card with Snooze and Hold to stop" width="100%"> | <img src="screenshots/voice.png" alt="Push-to-talk local Assist reply card" width="100%"> |

| Settings | Settings PIN |
| :---: | :---: |
| <img src="screenshots/settings.png" alt="Tabbed Settings screen" width="100%"> | <img src="screenshots/settings-pin.png" alt="PIN pad in front of Settings" width="100%"> |

- **Screensaver:** Activates after 3 minutes idle (configurable) and resets the page back to Media. Uses Manrope 300 tabular numerals, date, outside temperature, door/washer status, and large Now Playing art. A waking touch, knob turn or knob push is swallowed so nothing underneath fires by accident; DotKey presses act straight away, because what they do doesn't depend on the screen.
- **Doorbell sound:** The bar rings even with other alert sounds off, and more quietly at night and in quiet hours. Add your own clip as `src/main/res/raw/doorbell.ogg` before building, or keep the built-in chime.
- **Prioritised alerts:** Water leak, intruder, intercom doorbell (refreshes camera proxy every 2 s, tap to toggle entrance/front-door camera, hold to let in), lock jammed, door left unlocked, and washer done.
- **Local Assist voice:** Streams 16 kHz PCM16 audio over the HA WebSocket strictly to your chosen local pipeline (refusing silent fallback to cloud pipelines).

---

## VivoCube info cube

<div align="center">
<img src="screenshots/cube-cards.png" alt="VivoCube 240x240 cards: Idle alarm and calendar, quiet Idle, Intercom Door, Work Alarm, Washing done, Water leak, Front door unlocked, Done" width="760">
</div>

The 2-inch 240 × 240 AMOLED **VivoCube** runs as a companion glanceable info cube rendered right on the CoreBar:

1. **Intercom Door (highest priority):** Appears when the building intercom rings within the last 60 seconds. **Hold = let in** (triple-gated: cube card check + app-side 60 s ring check + HA-side 60 s re-check and Logbook audit; never touches the apartment lock).
2. **Work Alarm:** Appears while the house wake alarm is ringing or snoozed (**tap = snooze 5 min, hold = stop for today**).
3. **Home Alerts & Laundry:** Water leak, intruder, jammed/unlocked door, and washing done (**tap = dismiss on cube** without clearing HA flags).
4. **Sofa-Readable Idle:** Full-width next alarm time, secondary phone alarm tag when different, and a full-bleed tinted event band with the next calendar event today or tomorrow.
5. **LineOS leak protection:** Supports `:7431` TLS pairing (TOFU certificate pinning) to upload all 6 cards once and switch via property 9 with zero extra uploads, plus a per-launcher-PID `LeakGuard` capping uploads well below LineOS 1.0.10's 100-callback limit.

---

## Hardware controls

| Input | Action |
| --- | --- |
| **KnobKey turn** | Contextual to the current page: group/room volume (Media/Apps/TV), AC setpoint 16–32 °C (Climate), blind stops 0/25/50/75/100% (Blinds), dim lit lamps (Lights), dim active lamp (Light popup), scroll/letter-jump (Media & Plex browsers) |
| **KnobKey press / ×2 / ×3** | Play-pause (or Playlists when idle) / Next / Previous (toggle lamp inside Light popup; open/play/back inside Media & Plex browsers; snooze when Work Alarm rings) |
| **KnobKey hold** | Club speaker to TV input, other rooms unjoined (`script.long_music`); closes an open popup or browser; stops a ringing Work Alarm |
| **DotKey big pill** | Toggle sheer blind · **Double:** stop any moving blind · **Hold:** toggle sofa blind (`button.ultrabar_blinds_toggle`) |
| **DotKey small top** | Toggle aircon (`script.long_aircon`) · **Double:** toggle mirror ball · **Hold:** push-to-talk local Assist (voice search inside Media & Plex browsers; toggles aircon when push-to-talk is off) |
| **DotKey small bottom** | Cycle lighting scenes (downlight-safe) · **Double:** lights off outside the Club · **Hold:** All lights off |
| **SenseCube tap / ×2** | Bind `baeo.wake` (single tap: wake to Media) and `baeo.screen_off` (double tap: black screen, modules stay live) in UltraWorkSpace |
| **BÆOHUB** | **Tap:** lock, auto lights, colours, LineOS · **Hold 2 s:** PIN-protected Settings |

---

## Security

Treat the UltraBar X CoreBar like an untrusted LAN appliance: LineOS runs an `eng` build with root Wi-Fi ADB (`5555`), an unauthenticated `:8080` VivoCube upload endpoint, and a shared TLS key on `:7431`.

- **Zero credentials in source or APK:** HA URL, HA token, Plex URL/token, MQTT host/user/password, and VivoCube serial are configured only at runtime (tabbed Settings screen or one-shot `import.json`, which the app consumes into private storage and immediately deletes). `android:allowBackup="false"`.
- **PIN-locked Settings & host-change secret wipe:** First Settings open prompts for a 4–8 digit PIN (stored only as a salted SHA-256 hash; 5 wrong attempts lock out for 60 s). Hardware keys are locked out while Settings or PIN is open. Changing the HA, Plex, or MQTT host automatically clears its saved secret.
- **LAN-only plaintext guard (`UrlPolicy`):** `http://` / `ws://` is allowed only to RFC 1918 and `.local`/`.lan`/`.home.arpa` hosts; external hosts require `https://` / `wss://`.
- **Least-privilege tokens:** Use a dedicated local-only non-admin HA user and a topic-scoped MQTT user (`ha/README.md`). Never use an owner/admin token or deploy debug builds with live credentials.
- **Firewall the bar:** Give the CoreBar a static DHCP lease and restrict LAN access to ports `5555`, `7431`, and `8080` to your workstation only.

---

## Quick start

### 1. Clone and test (runs offline against the demo house)

```bash
git clone https://github.com/baes-cloud/ultrabarx-dashboard.git
cd ultrabarx-dashboard
./gradlew testDebugUnitTest lintDebug assembleRelease
```

- Debug builds (`./gradlew assembleDebug`) boot directly into an offline **Demo House** with keyboard keys mapped to the physical modules (`1`/`2`/`3` = DotKey, `[`/`]` = KnobKey turn, `Space`/`Enter` = KnobKey press/hold).
- **Customize entities:** All Home Assistant entity IDs live in one file: [`src/main/java/cloud/baes/ultrabar/core/Entities.kt`](src/main/java/cloud/baes/ultrabar/core/Entities.kt). Optional companion HA packages are in [`ha/`](ha/README.md).

### 2. Sideload onto the CoreBar

```bash
adb connect YOUR_BAR_IP:5555
adb install -r build/outputs/apk/release/UltraBar-release.apk

# Required so LineOS's PluginService can bring the dashboard forward
adb shell appops set cloud.baes.ultrabar SYSTEM_ALERT_WINDOW allow

# Optional: push-to-talk mic, SenseCube/VivoCube log bridge, leak-guard dumpsys, persistent Wi-Fi ADB
adb shell pm grant cloud.baes.ultrabar android.permission.RECORD_AUDIO
adb shell pm grant cloud.baes.ultrabar android.permission.READ_LOGS
adb shell pm grant cloud.baes.ultrabar android.permission.DUMP
adb shell pm grant cloud.baes.ultrabar android.permission.WRITE_SECURE_SETTINGS
```

### 3. Provision credentials (without typing on the strip)

Copy [`import.json.example`](import.json.example) to `import.json` (gitignored), fill in your own HA URL, non-admin token, MQTT credentials, and VivoCube serial, then push it once:

```bash
adb push import.json /sdcard/Android/data/cloud.baes.ultrabar/files/import.json
adb shell am force-stop cloud.baes.ultrabar
adb shell am start -n cloud.baes.ultrabar/.MainActivity
rm import.json
```

Or use the included Python CLI helper in [`tools/`](tools/README.md) (`probe`, `backup`, `install`, `check`).

---

## Under the hood

<details>
<summary><b>Project structure</b></summary>

```text
src/main/java/cloud/baes/ultrabar/
├── UltraBarApp.kt          # AppGraph wiring (HA, browser, voice, MQTT, VivoCube, logcat)
├── MainActivity.kt         # Window host, backlight control, emulator keyboard bridge
├── BootReceiver.kt         # Boot hook + Wi-Fi ADB keeper
├── AdbKeeper.kt            # Keeps Wi-Fi ADB enabled across reboots (WRITE_SECURE_SETTINGS)
├── plugin/                 # LineOS PluginService (Qinkunex ultrabarx-integration-sdk:1.1.1)
├── input/                  # ModuleEventBus, SdkEventParser, FakeModuleEvents, KeyGestures, BarLog
├── core/                   # Controller, Entities, KeyMap, Alerts, Backlight, LightCaps, SettingsSecurity
├── ha/                     # Epoch-safe HaClient WebSocket, EntityCache, DemoHa
├── browser/                # MediaBrowser, SetsApi, MaBrowse, ArtChain, Thumbs
├── plex/                   # PlexBrowser, PlexModel, PlexSource (direct LAN + Astrion cold-TV wake)
├── cube/                   # InfoCube, CubeModel, CubeRenderer, CubePackage, CubeLink, CubeGestures
├── mqtt/                   # Zero-dependency MQTT 3.1.1 client, HaDiscovery, SenseFilters
├── voice/                  # Local HA Assist VoiceSession, AndroidMic, ToneAlertSounds
└── ui/                     # BarScreen, Pages, HouseLineView, NowPlaying, UpNextPanel, Components, BrowserUi, PlexUi, LightPopup, VolumeDial, SettingsScreen
```

</details>

<details>
<summary><b>Testing & screenshot verification</b></summary>

- **405 automated unit, Robolectric, Compose, and WCAG contrast tests** (`./gradlew testDebugUnitTest`):
  - `BackdropTest` and `ArtBlurTest` mathematically enforce >= 4.5:1 text contrast over the brightest pixel of every backdrop tint, >= 7.0:1 AAA on crimson/mist alert cards and the Apps BÆO halo dot, and warm-hue clamping so orange posters never blur caramel-brown.
  - `SettingsSecurityTest` verifies LAN-only HTTP policy for HA and Plex, host-change token/password wiping, and salted PIN hashing/lockout.
  - `PlexBrowserTest` verifies Astrion-compatible URL/deep-link generation, `/library/sections` / On Deck / `/hubs/search` parsing, show season auto-selection, cold-TV wake + CEC + Plex deep link, and `play_media` fallback.
  - `InfoCubeTest`, `CubeLogicTest`, `CubeLinkTest`, and `CubePackageTest` pin LVGL RGB565 packaging, triple-gated let-in, over-budget layer switching, 1-event diffing, and the LineOS upload-leak reserve.
  - `ScreenshotTest`, `B10ScreenshotTest`, `B12ScreenshotTest`, `B14ScreenshotTest`, and `CubeCardsTest` render every 1424 × 280 page and 240 × 240 cube card headlessly via Roborazzi.

</details>

## Documentation

| Doc | What's in it |
| --- | --- |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | LineOS plugin service, CAN/logcat bridge, zero-`RenderEffect` glass rendering, VivoCube protocol, and security model |
| [`docs/SETUP_GUIDE.md`](docs/SETUP_GUIDE.md) | UltraBar X first-boot sequence, firmware updates, and running UltraWorkSpace on Linux (Wine) and macOS |
| [`ha/README.md`](ha/README.md) | Companion Home Assistant packages (`ultrabar.yaml`, `ultrabar_cube.yaml`), MQTT discovery topics, and least-privilege credentials |
| [`tools/README.md`](tools/README.md) | `ultrabar_setup.py` CLI (`probe`, `backup`, `install`, `check`) + offline `fake_adb.py` shim |
| [`CHANGELOG.md`](CHANGELOG.md) | Feature and milestone history |

## Credits

- **Sanytron** for the UltraBar X hardware and the MIT-licensed [ultrabarx-integration-sdk](https://github.com/Qinkunex/ultrabarx-integration-sdk).
- **The UltraBar X developer community** ([UltraWorkspaceMac](https://github.com/DeNoronha/UltraWorkspaceMac), [UltraDAW](https://github.com/elionaz/ultradaw), and the Sanytron forum) for documenting the `:7431` / `:8080` protocols, AVD dimensions, and LineOS security findings.
- Sibling project: [baes-cloud/astrion-dashboard](https://github.com/baes-cloud/astrion-dashboard) for the Sanytron Astrion HA100 smart remote.

## Licence

MIT. See [`LICENSE`](LICENSE). The Manrope, Syne and JetBrains Mono fonts are bundled under the SIL Open Font License (see [`licenses/`](licenses/)).
