#!/usr/bin/env python3
"""Fake adb for rehearsing ultrabar_setup.py with no bar. Use:
    ADB=tools/fake_adb.py tools/ultrabar_setup.py probe --target 192.0.2.150
State and a command log live in $FAKE_ADB_STATE (default /tmp/fake_adb). FAKE_ROOT=1 gives a root shell.
Writes (install, push, appops) are only recorded; nothing real is touched."""
import os
import sys
from pathlib import Path

ST = Path(os.environ.get("FAKE_ADB_STATE", "/tmp/fake_adb"))
ST.mkdir(parents=True, exist_ok=True)
APP = "cloud.baes.ultrabar"
args = sys.argv[1:]
with open(ST / "commands.log", "a") as f:
    f.write(" ".join(args) + "\n")

if args[:1] == ["-s"]:
    args = args[2:]
cmd = args[0] if args else ""

PKGS = {
    "com.sanytron.lineos": ("/system/priv-app/LineOS/LineOS.apk", "1.0.10", "10010"),
    "com.sanytron.corebridge": ("/system/app/CoreBridge/CoreBridge.apk", "1.0.5", "10005"),
    "com.android.settings": ("/system/priv-app/Settings/Settings.apk", "10", "29"),
}
installed = (ST / "installed").exists()


def packages(third_only=False):
    out = []
    for n, (p, _, _) in PKGS.items():
        if third_only and p.startswith("/system"):
            continue
        out.append(f"package:{p}={n}")
    if installed:
        out.append(f"package:/data/app/{APP}-1/base.apk={APP}")
    return "\n".join(out)


def shell(c):
    if c == "getprop":
        return "\n".join(f"[{k}]: [{v}]" for k, v in {
            "ro.build.version.release": "10", "ro.build.version.sdk": "29", "ro.build.type": "userdebug",
            "ro.build.tags": "test-keys", "ro.product.cpu.abi": "arm64-v8a", "ro.product.cpu.abilist": "arm64-v8a,armeabi-v7a,armeabi",
            "ro.product.manufacturer": "Sanytron", "ro.product.model": "UltraBar X", "ro.serialno": "FAKE0001",
            "ro.build.display.id": "LineOS 1.0.10",
        }.items())
    if c.startswith("getprop "):
        return {"ro.serialno": "FAKE0001"}.get(c.split()[1], "")
    if c == "id":
        return "uid=0(root) gid=0(root)" if os.environ.get("FAKE_ROOT") else "uid=2000(shell) gid=2000(shell)"
    if c.startswith("pm list packages"):
        if "-3" in c:
            return packages(True)
        if "-f" in c:
            return packages()
        want = c.split()[-1]
        return "\n".join(l.replace("=", "").split(":")[0] + ":" + l.rpartition("=")[2] for l in packages().splitlines() if want in l)
    if c.startswith("pm path "):
        n = c.split()[-1]
        return f"package:{PKGS[n][0]}" if n in PKGS else ""
    if c.startswith("dumpsys package"):
        n = c.split()[2]
        if n in PKGS:
            return f"    versionCode={PKGS[n][2]} minSdk=29\n    versionName={PKGS[n][1]}"
        return "    granted=true android.permission.RECORD_AUDIO" if installed else ""
    if c.startswith("dumpsys activity services"):
        return "ServiceRecord{x cloud.baes.ultrabar/.plugin.PluginService}" if installed else ""
    if c == "wm size":
        return "Physical size: 1424x280"
    if c == "wm density":
        return "Physical density: 160"
    if "net/wlan0/address" in c:
        return "aa:bb:cc:dd:ee:ff"
    if c.startswith("ip -f inet"):
        return "    inet 192.0.2.150/24 brd 192.0.2.255 scope global wlan0"
    if c.startswith("pidof"):
        return "4242" if installed else ""
    if c.startswith("logcat"):
        if "UltraBarPlugin" in c and installed:
            return "12-10 18:00:01.000 I/UltraBarPlugin( 4242): registered with LineOS"
        return ""
    if c == "cat /proc/net/tcp":
        return ("  sl  local_address rem_address   st\n"
                "   0: 960200C0:C0DE 140200C0:1FBB 01 00000000:00000000\n") if installed else "  sl\n"
    if c.startswith("ls ") and "import.json" in c:
        return ""
    return ""


if cmd == "connect":
    print(f"connected to {args[1]}")
elif cmd == "get-state":
    print("device")
elif cmd == "devices":
    print("List of devices attached")
elif cmd == "shell":
    c = " ".join(args[1:])
    if c.startswith("am start") or c.startswith("appops") or c.startswith("pm grant"):
        (ST / "shell-writes.log").open("a").write(c + "\n")
    print(shell(c))
elif cmd == "install":
    (ST / "installed").write_text("1")
    print("Performing Streamed Install\nSuccess")
elif cmd == "push":
    (ST / "pushed.log").open("a").write(args[2] + "\n")
    print("1 file pushed")
elif cmd == "pull":
    Path(args[2]).write_bytes(b"fake apk " + args[1].encode())
    print("1 file pulled")
elif cmd == "reboot":
    (ST / "rebooted").write_text("1")
else:
    sys.stderr.write(f"fake_adb: unsupported {args}\n")
    sys.exit(1)
