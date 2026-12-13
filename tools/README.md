# `tools/`: UltraBar X Setup & Health-Check CLI

`ultrabar_setup.py` is a zero-dependency Python 3 helper for provisioning and verifying an UltraBar X CoreBar over Wi-Fi ADB.

Every mode supports `--dry-run` (prints every command it would execute without modifying the device or writing files). It never factory-resets, uninstalls, or remounts `/system`.

## Modes

```bash
export ULTRABAR_TARGET=YOUR_BAR_IP   # port defaults to 5555

# 1. Read-only device facts -> golden/ultrabar-<serial>.json
tools/ultrabar_setup.py probe

# 2. Back up stock LineOS / CoreBridge APKs -> releases/device-<serial>/ + SHA256SUMS
tools/ultrabar_setup.py backup

# 3. Install APK, grant permissions, push one-shot import.json, launch app
tools/ultrabar_setup.py install --release --ha-config ~/.ultrabar-ha.env

# 4. Run live connectivity and hardware checks
tools/ultrabar_setup.py check --ha homeassistant.local:8123 --mqtt mqtt.local:1883
```

## Credential handling

- Pass `--ha-config FILE` (`chmod 600`, kept outside git) containing either JSON (`{"ha_url": "...", "ha_token": "..."}`) or `HA_URL=...` / `HA_TOKEN=...` lines.
- Tokens are never printed, logged, or passed on a shell command line. The script writes a `0600` temporary `import.json`, pushes it to the app's external files directory, deletes the local temp file, restarts the app, and verifies the app consumed and deleted `import.json` on the bar.
- Prefer `--release` for live tokens: debug builds are debuggable via `adb shell run-as`.

## Rehearsing without hardware

Test all modes locally against the included `fake_adb.py` shim:

```bash
export ADB=$PWD/tools/fake_adb.py
export FAKE_ADB_STATE=$(mktemp -d)
export ULTRABAR_OUT=$(mktemp -d)
tools/ultrabar_setup.py probe --target 192.0.2.150
tools/ultrabar_setup.py check --target 192.0.2.150 --ha 192.0.2.20:8123
```
