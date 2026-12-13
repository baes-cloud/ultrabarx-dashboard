# Changelog

All notable changes to **UltraBar X Dashboard (BÆO Bar)**.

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
