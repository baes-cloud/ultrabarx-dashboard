# UltraBar X Setup Guide (Including Linux & macOS)

Practical first-day setup steps for the Sanytron UltraBar X CoreBar and its magnetic modules (KnobKey, DotKey, SenseCube, VivoCube), including running UltraWorkSpace without Windows.

## CoreBar first boot & updates

1. **Power from the 12 V adapter (or USB-C PD on USB-OTG), never PC-LINK.**
   PC-LINK is 5 V data only; a fast charger on PC-LINK can damage the mainboard, and on some Linux hosts plugging PC-LINK causes USB errors. Everything below works over Wi-Fi.
2. **Join a 2.4 GHz Wi-Fi network.**
   Swipe right on the Start screen and connect to your 2.4 GHz SSID.
3. **Set the date and time manually first.**
   Open Settings and set the clock by hand. If the system clock is wrong, TLS checks fail and OTA updates will not appear.
4. **Update CoreBridge and LineOS before attaching modules.**
   Swipe down from the top > Settings > **About** (press, hold, and drag to scroll the icon row).
   - **Tap** (do not hold) **CoreBridge** and let it update and restart (tested on `1.0.5`).
   - **Tap** **LineOS** and let it update and restart (tested on `1.0.10`).
   - Holding a tile opens a factory upgrade-code prompt; just go back.
5. **Pair with UltraWorkSpace and attach modules one at a time.**
   Snap on KnobKey, DotKey, SenseCube, and VivoCube one by one, confirming each appears in the sub-device list, then run **Check for Updates** on each module (e.g. KnobKey V3).
6. **VivoCube power.**
   Any standard 5 V USB charger works. Keep it within reach of the CoreBar's hotspot/module link.
7. **Enable Wi-Fi ADB and lock down network access.**
   Tap Build number 7 times in Android Settings, enable ADB over network (port `5555`), give the CoreBar a static DHCP reservation, and restrict LAN access to ports `5555`, `7431`, and `8080` to your workstation only.

## Running UltraWorkSpace on Linux (Wine)

No Windows machine is required for pairing, module OTA updates, or installing apps from Sanytron's store:

1. Install Wine (`sudo apt install wine`; tested with Wine 10).
2. Extract the Windows UltraWorkSpace zip into its own folder (e.g. `~/UltraWorkSpace`), outside `Program Files`.
3. Launch inside its own prefix from inside that directory:
   ```bash
   cd ~/UltraWorkSpace
   WINEPREFIX=~/.wine-uws wine ./UltraWorkSpace.exe
   ```
4. **If Qt fails to find its platform plugin:** ensure you start it from inside its folder and that the folder is mapped to a Wine drive.
5. **If `python.exe` crashes on startup:** that is the optional Python Extension Engine (uses `PssCaptureSnapshot`, unimplemented in Wine 10). Dismiss it (or disable Wine's crash dialog): pairing, module updates, and app installation all keep working.
6. **Discovery firewall rule:** allow `5319/udp` while pairing, then remove it once paired.
7. **HiDPI scaling:** prefix with `QT_SCALE_FACTOR=1.5` on 4K displays.

## macOS notes

- If the official macOS build is blocked as an unidentified developer, right-click > **Open** (or System Settings > Privacy & Security > **Open Anyway**).
- Community alternative: [UltraWorkspaceMac](https://github.com/DeNoronha/UltraWorkspaceMac) (native macOS client for discovery, pairing, modules, VivoCube, and app installation over Wi-Fi).
- CrossOver / Whisky can also run the Windows release using the Wine notes above.

## Installing BÆO Bar

1. Build the release APK:
   ```bash
   ./gradlew assembleRelease
   ```
2. Sideload and grant permissions over Wi-Fi ADB:
   ```bash
   adb connect YOUR_BAR_IP:5555
   adb install -r build/outputs/apk/release/UltraBar-release.apk
   adb shell appops set cloud.baes.ultrabar SYSTEM_ALERT_WINDOW allow
   adb shell pm grant cloud.baes.ultrabar android.permission.RECORD_AUDIO
   adb shell pm grant cloud.baes.ultrabar android.permission.READ_LOGS
   adb shell pm grant cloud.baes.ultrabar android.permission.DUMP
   adb shell pm grant cloud.baes.ultrabar android.permission.WRITE_SECURE_SETTINGS
   ```
3. Configure Home Assistant, MQTT, and VivoCube either on-screen (hold **BÆO** for 2 s, set a PIN) or once via `import.json` (copy [`import.json.example`](../import.json.example), fill in your values, push to `/sdcard/Android/data/cloud.baes.ultrabar/files/import.json`, restart the app, and delete your local copy).
4. **Optional SenseCube tap actions:** in UltraWorkSpace, bind SenseCube single tap to plugin action `baeo.wake` and double tap to `baeo.screen_off`.
