# Changelog

All notable changes to **UltraBar X Dashboard (BÆO Bar)**.

## v1.3.1

- **Status line** beside the BÆOHUB wordmark: one terminal-style line that says whether the house is alright, worst news first. Reads the optional `sensor.house_status` plus what the bar sees itself.
- **Key feedback** moved into that line; nothing pops up over the page any more.

## v1.3.0

### The whole bar redrawn
- Every page sits on one fixed grid, with one outlined icon set and five text styles. Alerts, work alarm, voice, PIN pad, library and Plex match.
- **TV:** the TVs and the TV speaker are drawn as themselves and light up when on. Plex posters show how far in you are.
- **Climate:** the set temperature fills the gauge, and the Climate tab shows the inside temperature.

## v1.2.4 to v1.2.11

- **Up next:** see the queue and tap a track to jump to it.
- **Lights:** scenes above larger lamp cards, with one tile per room to switch it off. Icon colour shows the state.
- **TV:** Club TV and Bed TV toggles, and app buttons underlined in their Astrion remote key colours.
- **Volume:** the group has its own dial over the cover.
- **Climate and Blinds** laid out as one grid, with dug-out buttons.

## v1.2.3

- **"Club isn't in Music Assistant" fixed:** rooms are now recognised by `mass_player_type`. Music Assistant 2.11 reports Sonos rooms as type `unknown`, and `app_id` holds the album name while a speaker plays from outside Music Assistant, so the old check missed them.

## v1.2.2

- **DotKey acts on the first press while the screensaver shows.** The knob and touchscreen still only wake the bar, and so does the DotKey when the screen was turned off on purpose.

## v1.2.1

- **Doorbell sound:** plays `res/raw/doorbell` if you add a clip, otherwise the chime. It rings even with alert sounds off, and more quietly at night and in quiet hours.

## v1.2.0

### Redesign with Day and Night
- **Day theme:** colours follow `binary_sensor.baeo_night`; turn **Day mode** off on the BÆOHUB page to stay dark.
- **Four tabs:** Climate and Blinds share one page, and Climate, Lights and TV use the full width.
- **Media:** a record-crate Library tile, a BÆOLINK switch and Unjoin all in their own colours, long-press a room for its volume, larger dials that stay up 6 seconds.
- **Lights:** larger icons, tinted scene pills, and a tall fader in the light popup.
- **TV:** six buttons beside Plex On Deck.
- **Edge swipe** from the left closes a popup or goes back.

## v1.1.9

### Key map tidy
- **Lights off outside the Club** now uses whole-room groups (`light.office_all`) and also catches two bathroom lights that sit outside `light.bathroom_all` in the reference house.
- **KnobKey hold** makes one call (`script.long_music` already unjoins the other rooms); the parallel `script.ungroup_sonos` call raced it.
- **DotKey big tap** falls back to the sheer blind's state when it reports no position, instead of always opening.
- **Night scene dot** is harbour blue, not caramel (Sea glass has no orange or brown).

## v1.1.8

### New DotKey / KnobKey map
- **DotKey small top:** tap toggles the aircon, double toggles the mirror ball, hold is push-to-talk Assist (or the aircon toggle when push-to-talk is off).
- **DotKey small bottom:** tap cycles scenes (White removed so no scene turns on the downlights), double turns off the lights outside the Club, hold turns everything off.
- **DotKey big pill:** tap toggles the sheer blind, double stops any moving blind, hold toggles the sofa blind.
- **KnobKey:** press / double / triple stay play-pause / next / previous; hold switches the Club speaker to the TV input and ungroups.
- Every DotKey now waits for a possible double tap (350 ms). Contextual holds still close an open popup or browser and stop a ringing work alarm.

## v1.1.7

### Streaming volume control & draggable zone arcs
- **230 ms streaming volume throttle:** Turning the physical knob (group or single room) or dragging a volume arc now sends the latest desired volume level every `230 ms` while adjusting (with exact incremental `delta` for grouped zones), eliminating the sudden jump at the end of a turn while still sending the exact final level when you stop.
- **Left-right draggable volume arcs:** Every room's 270° volume arc in `VolumePopup` is now horizontally draggable left/right to adjust that zone's volume directly, regardless of whether the zone is grouped or ungrouped, and touching or dragging an ungrouped zone never joins it to the group.

## v1.1.6

### Header layout polish & persistent Wi-Fi stability
- **Media tab over Now Playing:** Moved the **Media** tab onto the right 1/3 directly above the Now Playing pane, giving **Climate**, **Blinds**, **Lights**, and **TV** generous even spacing across the left 2/3.
- **Larger Mic + vertical `|` divider:** Enlarged the circular push-to-talk **Mic** button to `44 dp` next to **BÆO HUB**, replaced the green status dot with a crisp vertical `|` hairline divider, and increased the tab bar height to `52 dp` so the page cards and Now Playing pane align in height.
- **High-performance `WifiLock`:** `PluginService` now acquires a `WIFI_MODE_FULL_HIGH_PERF` `WifiLock` (`WAKE_LOCK`) while running so wall-powered bars stay out of Wi-Fi power-save sleep across reboots.

## v1.1.5

### Full BÆO family redesign (Pixel widget + Astrion remote alignment)
- **Mineral graphite canvas & opaque tonal architecture:** Retired frosted green glass and clipped giant watermark glyphs (`TileGlyph`) across all pages in favour of crisp `#161B1F -> #22292E -> #2E373E` tonal stepping, `#476964` Gunmetal Grey active controls, and circular icon discs matching the BÆO phone widget and Astrion remotes.
- **Unified 2:1 grid-locked header `TabBar`:** Trackless left 2/3 tab row over a `1 dp` baseline hairline with a sliding top-lit Sea-glass pill, live yellow/dark-flipped **Lights** count badge, live **Climate** setpoint pill, and a right 1/3 hairline bridge leading to the circular **Mic** button and borderless wide-tracked `• B Æ O  H U B` nameplate.
- **TV & `BÆO HUB` page re-organisation:** Moved the front door lock, 1.5 s hold-to-unlock, and auto-lights toggle from the TV tab's second row onto the `BÆO HUB` tab alongside a `LineOS` home shortcut. The **TV** tab now renders 5 full-height aligned cards (`TV on`, `iview`, `Plex`, `BBC`, `TV off`) with `knob: Sonos` and `hold · library` right-justified in the top-right corner so all 5 main titles align on the exact same baseline.
- **Lights, Climate, Blinds, and Now Playing polish:** Warm olive-graphite lit-light tiles with yellow circular discs + Astrion `SCENES` hairline rule and colour-dotted pill buttons; 2-card grouped Climate layout with Gunmetal active modes and blush Balcony alert; Blinds recessed segmented rails; opaque `NowPlaying` card with `48 dp` circular Sea-glass Play/Pause disc and inline volume pill.
- **Overlays, OLED Screensaver, Browsers, Settings & VivoCube:** Pure OLED black `#080A0C` screensaver with warm blush clock, `BÆO HUB` signature, and blush progress bar; VivoCube-aligned dark alert cards with `6 dp` left severity stripes; Astrion circular colour swatches and 4 warmth preset pills (`Candle`, `Warm`, `Soft`, `Day`) in `LightPopup`; pill chips and opaque card footers in Plex and Media browsers; borderless tonal stepping in Settings; neutral Night graphite event tray on VivoCube.

## v1.1.4

### Visual polish & Lights update
- **Retro-tech filing-cabinet hanging tabs:** Replaces the frosted glass pill track in `TabBar` with upside-down hanging folder tabs welded to a top rail (`01`..`05` index codes, tapered shoulders, solid Sea-glass active tab dropping lower than matte slate inactive tabs, plus matching hanging Mic and `BÆO HUB` nameplate tabs).
- **Muted mineral colour-field wallpaper:** Softened the Sea glass Night colour field (`Backdrop.kt`) to a calmer slate-graphite base with dusty sage-green on the left, subtle harbour-slate through the middle, and muted dusky rose/pink on the right, keeping full >= 4.5:1 WCAG AA contrast across all art tints.
- **BÆO HUB wordmark:** Updated the top-right nameplate to **BÆO** `H U B` matching the Astrion remote nameplate (`Syne` ExtraBold prefix + spaced `Syne` Regular suffix).
- **Expanded Lights page:** Replaced `Bars` with `XMAS` (Xmas + bars group) and added `Ceiling`, `Kitchen` (group), and `Bar` with dedicated Material Rounded icons.

## v1.1.3

### KnobKey reliability & VolumePopup fix
- **VolumePopup always shows on knob turn while BÆO Bar is visible:** LineOS occasionally tags `ModuleEventPayload.appState` as `"background"` even when `MainActivity` is resumed (for example after a `showNewModule` popup or boot auto-launch), which previously routed knob turns to background `volumeStep()` without opening `VolumePopup`. `PluginService` now trusts `MainActivity`'s resumed visibility (`SdkEventParser.effectiveAppState`) so foreground knob UI always triggers.
- **Automatic LineOS module re-subscription:** `PluginService` re-sends `subscribeModuleEvents(DOT_KEY, KNOB_KEY, SENSE_CUBE)` on `MainActivity.onResume()` and every 5 minutes so hot-replugging or resetting KnobKey never leaves the subscription dropped, and logs KnobKey events with `sdkState` and `visible` for live hardware diagnostics.

## v1.1.2

### Reliability, launcher icon & reconnect fixes
- **Unmistakable `• BÆO` launcher icon (192 dp):** Replaces the small 48 dp mint circle with a high-resolution 192 dp deep harbour rounded badge, sea-glass rim, and crisp geometric `• BÆO` wordmark; bumps `versionCode` to `2` (`1.1.2`) so LineOS caches the sharp new launcher icon cleanly.
- **Wi-Fi auto-reconnect watchdog (`WifiKeeper`):** Checks Wi-Fi transport every 60 s whenever Wi-Fi is enabled by the user, nudging `WifiManager.reconnect()` if Android's STA client gets stuck after an access-point reboot or firmware update, and escalating every 3rd consecutive disconnected minute to `reassociate()` + `startScan()`.
- **Instant MQTT wake on network return:** Adds `onNetworkAvailable()` to `BarStatusReporter` and `MqttPublisher` (using a conflated wake channel) alongside Home Assistant reconnect so MQTT wakes immediately and resets backoff the moment Wi-Fi returns.
- **Tap-to-open foreground notification:** Adds a `PendingIntent` to `PluginService`'s persistent `"BÆO Bar"` notification (`"Listening to the knob and keys · tap to open"`) so swiping down the status bar gives an instant one-tap shortcut back into the dashboard.

## v1.1.1

### Bug fixes & live-hardware polish
- **Plex On Deck badge & WatchedMark spacing:** Uses a compact play-arrow + episode badge (`▶ S1E6`) with right-side clearance on narrow 2:3 posters so resuming a previously watched episode never overlaps the top-right watched checkmark, and removes duplicate `S1E6` text under the title.
- **TV audio input fallback tile:** Replaces the music-note monogram tile on `NowPlaying` and `Screensaver` with a dark Sea-glass harbour TV icon tile whenever the speaker is playing HDMI/optical `TV` input without video poster art.
- **Plex `New TV` & `Added TV` shelves + season drill-down:** Uses 2:3 show poster style across all four shelves (not just On Deck) and supports opening grouped `season` items directly into the matching season inside `PlexLevel.Show`.
- **Zero-allocation `PlexApi` reuse:** Moves `PlexApi`'s `OkHttpClient` and `Json` instances to companion singletons and reuses a single `PlexApi` instance per `PlexBrowser`, eliminating per-poster client allocations during scrolling.
- **Empty `Unwatched` loop, show error recovery & stale cache fixes:** Prevents repeated fetches on empty `Unwatched` libraries (`total == 0`), surfaces transient `Show`/`Season` fetch errors with tap-to-retry instead of caching empty lists, stale-while-revalidates shelves on reopen, and invalidates cached Plex metadata when URL, token, or demo mode changes.
- **Scroll, voice & overlay hygiene:** Resets horizontal `LazyRow` scroll offset when switching shelves/sorts/seasons or running a new search; prevents duplicate search requests and stacked search levels on voice results; stops active Whisper mic recording on `back()`/`close()`/`hide()`; dismisses an open volume popup when entering Settings or the PIN pad; and tightens header pill padding for servers with 4+ video libraries.

## v1.1.0

### New features
- **TV-tab Plex Browser (Astrion remote parity):** Full horizontal Plex browser inside the TV tab leaving Now Playing pinned on the right. Includes **On Deck**, **New TV**, **Added TV**, and **Added Movies** shelves; auto-discovered **Movies / TV / MTV** libraries with **A-Z**, **Recently added**, and **Unwatched** filters plus automatic pagination; watched checkmarks and Resume pills; TV show drill-down auto-selecting the first unwatched season with 16:9 episode still cards; live typed **and** Whisper voice STT search grouped by Movies, TV shows, Episodes, and MTV; and cold-TV wake + CEC One Touch Play + Plex Android TV deep-link playback (with HA `media_player.play_media` fallback).

### Visual & UX upgrades
- **Smoked frosted Light Control Popup:** Deep smoked glass modal with specular rim, tappable lamp tile to turn lights on/off inside the popup, dark recessed brightness track, active colour label + toned domed-glass colour orbs with double-ring + centered checkmark badge, Warm/4000K/Cool labels on the white Kelvin strip, and high-contrast dark-core slider thumbs.
- **Tabbed horizontal Settings:** Replaces the narrow 6-column vertical scroll with a 7-tab pill bar (`Home Assistant`, `Bar & Display`, `Voice & TV`, `Plex`, `MQTT`, `VivoCube`, `Apps`), full-width 2-column canvas with zero clipping, split-row `✓ ON` / `OFF` toggles, readable `1m | 3m | 5m | 10m | Off` screensaver pills, and a Hardware Status card.
- **AAA Alert Cards (left 2/3, leaving Now Playing pinned):** High-contrast deep Sea-glass crimson gradient (`8.78:1` AAA) for Water leak / Intruder alerts and Mist gradient (`8.09:1` AAA) for Washing's done with leading vector icon badges, visually differentiated secondary `"Keep unlocked"` button, and passive INFO alerts stacked below Volume/Light popups so laundry never blocks volume or dimming.
- **Redesigned VivoCube 240 x 240 cards:** Colour-coded full-width alert banners (crimson `ALERT · LEAK` with water drop, gold `SECURITY` with padlock, accent `LAUNDRY` with washer), radial washes, `16 px` `"Tap to dismiss"` footers, lifted `#C6D0CD` mute tone, and a rounded top-corner event band with a luminous sea-glass lip on the Idle card.

### Reliability, contrast & safety fixes
- **Live VolumePopup recomposition:** Passes `EntityMap` into `VolumePopup` so room dials stay live as Home Assistant updates volume and group membership; removes double-dimming alpha on unjoined dials and highlights `"knob: this room"` in a high-contrast accent pill.
- **Hardware input lockout behind Settings & PIN:** Blocks KnobKey/DotKey actions from firing live HA calls while Settings or the PIN pad is open; maps KnobKey push inside LightPopup to toggle lamp power and hold to close; context-aware multi-tap caps eliminate multi-tap delay in single-tap popups.
- **VivoCube over-budget layer switching & leak reserve:** Ensures paired `:7431` zero-upload layer switches (`Door`, `Alarm`, `Washer`, `Done`, `Idle`) continue working even when upload budget is paused, diffs Idle uploads against only the 1 rendered calendar event, and reserves the final 5 uploads for urgent alerts.
- **Safety & palette polish:** Converts Work Alarm `Stop` to a 1.2 s hold button matching `"hold stops"`; adds a dark `#161A1C` halo ring around the BÆO status dot on Apps (`8.94:1`) plus an offline cloud icon; fixes `HoldButton` mid-hold contrast with deep crimson fill; clamps warm orange movie posters out of caramel-brown in `ArtBlur`; adds a semantic dark harbour video fallback poster.

## v1.0.0

First public release of the custom Kotlin + Jetpack Compose dashboard for the Sanytron UltraBar X CoreBar, KnobKey, DotKey, SenseCube, and VivoCube.

### Visual design & rendering
- **Colour-field glass UI:** Pre-rendered quarter-scale (356 x 70) bilinear Sea glass Night colour field transitioning from deep sea-glass green on the left to dusky rose on the right, with a softer album-art-driven accent glow and 900 ms crossfade. Built with pure bitmap/alpha math so it stays fast on Android 10 without `RenderEffect`.
- **Frosted overlays:** Popups (Light control, Volume dials, Voice Assist, Settings, PIN pad) sample their own slice of the live colour field via `Modifier.frost`.
- **Single pill tab track:** 48 dp full-width glass track with Material Rounded icons and a sliding 320 ms accent bead whose labels smoothly crossfade to dark ink as it passes.
- **TV movie & show poster mode:** When the speaker plays TV audio, Now Playing and the screensaver automatically switch to the active TV/Plex player with a crisp 2:3 vertical poster, episode/app subtitle, and redirected playback controls.
- **Unified tile grammar:** Large low-opacity bleed-corner Material Rounded glyphs with bottom-left sofa-sized Manrope labels, yellow lit lamps with brightness level bars, deep rose glass for All Off, and zero visual clutter.
- **Redesigned VivoCube cards:** Sofa-readable 240 x 240 cards featuring a full-width alarm time, full-bleed tinted event band, and dedicated action/alert cards.

### Smart home, media & hardware features
- **Five core pages + Apps drawer:** Media, Climate, Blinds, Lights, and TV, plus a BÆO wordmark pill (tap for installed native apps, 2 s hold for PIN-locked Settings).
- **In-app Media Browser:** Browse local DJ sets / albums / shows, Music Assistant playlists / artists / albums / radio, Sonos favourites, and a weekly Fresh feed, with 5-step art fallback (own -> parent -> embedded -> artist -> generated Sea glass tile), knob letter-jump, per-room "Play in" targeting, and STT-only voice search.
- **Per-room volume dials:** Turning the KnobKey on Media or TV opens 270-degree room dials for group or solo speaker volume control with tap-to-join.
- **Long-press light popup:** Adaptive brightness slider, colour swatches, and warm-to-cool white Kelvin strip based on each light's `supported_color_modes`, with knob dimming.
- **Push-to-talk local Assist voice:** Streams 16 kHz PCM16 over the Home Assistant WebSocket to a strictly local Assist pipeline (with optional wake word and spoken replies).
- **Alerts & Work Alarm overlays:** Prioritised overlays for water leak, intruder, intercom doorbell (with live camera toggle and hold-to-let-in), jammed/unlocked door, washing done, and work alarm snooze/stop.
- **MQTT Home Assistant discovery:** Publish-only zero-dependency MQTT 3.1.1 client announcing a single Home Assistant device with LWT online status, active page, last-used timestamp, SenseCube telemetry (temp, humidity, lux, dB noise, radar presence/rate, shock taps), and VivoCube press/card state.
- **VivoCube info cube engine:** On-bar LVGL RGB565 card renderer, tarball packager, `:7431` TLS pairing with certificate pinning and 6-layer switching, upload-leak guard against the LineOS callback leak, and triple-gated 60-second door let-in with audit logging.
- **Security & provisioning:** Runtime-only credentials (never baked into APKs), salted SHA-256 Settings PIN with 5-try lockout, LAN-only plaintext HTTP policy, automatic token/password wipe on host change, one-shot `import.json` provisioning, and lock-only hardware safety (unlock is on-screen 1.5 s hold only).
