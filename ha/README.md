# Home Assistant companion packages

These two optional Home Assistant packages (`ultrabar.yaml` and `ultrabar_cube.yaml`) drop into `/config/packages/` (loaded via `!include_dir_named`) and give the UltraBar X clean, bounded entities to call.

> Edit the entity IDs in both files and in [`Entities.kt`](../src/main/java/cloud/baes/ultrabar/core/Entities.kt) to match your own Home Assistant setup before deploying.

## What's included

### `ultrabar.yaml`
- **Template buttons (`button.ultrabar_*`):** Wraps TV power/app launches, blinds open/close/toggle scripts (avoiding raw inverted covers), Sonos multi-room join/ungroup/stop, work alarm snooze/stop, lighting scenes (with downlight preservation), music mix shortcuts, and a **lock-only** door button (unlocking intentionally has no button entity).
- **Template switches (`switch.ultrabar_*`):** Mirrors light automations and per-room Sonos group membership.
- **Binary sensor (`binary_sensor.ultrabar_night_mode`):** Mirrors your night-mode sensor for dim screensaver/backlight scheduling.
- **Scripts:** `script.ultrabar_scene` (recalls a scene without turning ceiling downlights back on if they were off) and both-blinds open/close helpers.

### `ultrabar_cube.yaml`
- **`script.ultrabar_cube_let_in`:** Re-verifies on the Home Assistant side that the intercom rang within the last 60 seconds, writes every allowed or refused request to the HA Logbook and `system_log`, and only then runs `script.intercom_let_in`. Never touches the apartment door lock.
- **`script.ultrabar_cube_alarm_stop`:** Stops the house work alarm only while ringing or snoozed, logging the stop in the Logbook.

## MQTT discovery (no YAML `mqtt:` block needed)

The bar publishes Home Assistant MQTT Discovery automatically to `homeassistant/device/ultrabar_x_club/config` (retained), creating a single device **"UltraBar X (Club)"** with:

| Topic | Entity | Notes |
| --- | --- | --- |
| `ultrabar/status` | `binary_sensor.ultrabar_online` | `online` / LWT `offline` (QoS 1, retained); gates availability |
| `ultrabar/page` | `sensor.ultrabar_page` | Active tab (`media`, `climate`, `blinds`, `lights`, `tv`, `apps`) |
| `ultrabar/last_used` | `sensor.ultrabar_last_used` | ISO 8601 timestamp (rate-limited to 10 s) |
| `ultrabar/sensecube/presence` | `binary_sensor.ultrabar_sensecube_presence` | Occupancy from radar triggers (15 s window) |
| `ultrabar/sensecube/lux`, `temperature`, `humidity`, `noise` | `sensor.ultrabar_sensecube_*` | Rate- and delta-filtered telemetry |
| `ultrabar/sensecube/proximity_raw`, `proximity_rate` | Diagnostic sensors | Raw CAN value and triggers/min |
| `ultrabar/sensecube/tap` | `event.ultrabar_sensecube_tap` | Shock-sensor tap events |
| `ultrabar/vivocube/press` | `event.ultrabar_vivocube_press` | Button tap/double/hold gesture events |
| `ultrabar/vivocube/card` | Diagnostic sensor | Currently displayed VivoCube card |

## Status line sensor

The line beside the wordmark reads an optional `sensor.house_status`. Post it from any script or automation you already have for backups, updates or service checks (`POST /api/states/sensor.house_status` with an admin token kept off the bar):

```json
{
  "state": "warn",
  "attributes": {
    "checked": "2026-12-18T09:10:02+00:00",
    "items": [
      {"level": "warn", "text": "ha backup 3d old"},
      {"level": "info", "text": "pi400: 9 updates"}
    ]
  }
}
```

- `level` is `bad`, `warn` or `info`; an empty `items` list shows "all systems ok". About 28 characters fit.
- Repost at least every 5 minutes with a fresh `checked`. After 20 minutes the bar says the status is stale rather than trust an old "ok". Leave `checked` out to switch that off.
- Home Assistant forgets posted states when it restarts, so post again when it comes back.

## Recommended credentials & ACLs

1. **Create a dedicated non-admin HA user** (Settings > People > Users > Add: e.g. `ultrabar`, Administrator **off**, "Can only log in from the local network" **on**). Sign in as that user once to mint a long-lived access token.
2. **Create a dedicated MQTT broker user** restricted to the bar's topics so the bar cannot read or publish to Zigbee2MQTT or other sensitive broker topics:
   ```text
   user ultrabar
   topic write ultrabar/#
   topic write homeassistant/device/ultrabar_x_club/config
   ```
3. **Deploy safely:**
   - Copy `ultrabar.yaml` and `ultrabar_cube.yaml` to `/config/packages/`.
   - Run `ha core check`.
   - Reload **Template entities**, **Scripts**, and **MQTT** from Developer tools > YAML (no full restart required).
