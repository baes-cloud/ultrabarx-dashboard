#!/usr/bin/env python3
"""Setup and health-check helper for the UltraBar X CoreBar over Wi-Fi adb. Python 3, stdlib only.

  ultrabar_setup.py probe    record what the bar is -> golden/ultrabar-<serial>.json   (read-only on the bar)
  ultrabar_setup.py backup   pull LineOS / CoreBridge / Sanytron APKs -> releases/device-<serial>/ + SHA256SUMS (read-only)
  ultrabar_setup.py install  install our APK, grant appops/permissions, push a one-time import.json, restart the app
  ultrabar_setup.py check    app installed + running, plugin bound, HA connected, MQTT online, 8 hardware checks

Common options (before or after the mode):
  --target HOST[:PORT]   bar address, default env ULTRABAR_TARGET, port defaults to 5555
  --dry-run              touch nothing: print every adb/mosquitto command that WOULD run, write no files
  --adb PATH             adb binary, default env ADB or "adb" (point it at tools/fake_adb.py to rehearse)

Safe by default: never reboots, factory-resets, uninstalls or root-remounts. The only reboot is
`check --reboot-test`; there is no reset at all. The HA token is read from a local file you name
(`install --ha-config FILE`) and is never printed, logged or placed on a command line.
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
OUT = Path(os.environ.get("ULTRABAR_OUT", ROOT))   # tests point this at a temp dir
GOLDEN = OUT / "golden"
RELEASES = OUT / "releases"
APK_DEBUG = ROOT / "build/outputs/apk/debug/UltraBar-debug.apk"
APK_RELEASE = ROOT / "build/outputs/apk/release/UltraBar-release.apk"

APP = "cloud.baes.ultrabar"
IMPORT_PATH = f"/sdcard/Android/data/{APP}/files/import.json"
# Packages that are the bar's own software: LineOS launcher, CoreBridge (hub), Sanytron apps.
VENDOR_RE = re.compile(r"lineos|corebar|corebridge|sanytron|ultrabar|ultraworks|\.hub\b|sensecube|knobkey|dotkey", re.I)
DEFAULT_HA = ("homeassistant.local", 8123)
DEFAULT_MQTT = ("mqtt.local", 1883)
MQTT_STATUS_TOPIC = "ultrabar/status"
PLUGIN_TAG = "UltraBarPlugin"

PASS, FAIL, UNKNOWN, SKIP = "PASS", "FAIL", "UNKNOWN", "SKIP"


def say(msg=""):
    print(msg, flush=True)


def now():
    return datetime.datetime.now().astimezone().isoformat(timespec="seconds")


class Fatal(Exception):
    pass


class Adb:
    def __init__(self, adb, target, dry):
        self.adb, self.target, self.dry = adb, target, dry

    def raw(self, *args, timeout=30, mutating=False):
        """Run adb with args. Returns (rc, stdout, stderr). Dry-run prints and returns empty success."""
        cmd = [self.adb, *args]
        if self.dry:
            say(f"  [dry-run] {'WOULD RUN' if mutating else 'would read'}: {' '.join(cmd)}")
            return 0, "", ""
        try:
            r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
        except FileNotFoundError:
            raise Fatal(f"adb not found ({self.adb}). Install android-tools-adb or pass --adb PATH")
        except subprocess.TimeoutExpired:
            return 124, "", "timed out"
        return r.returncode, r.stdout, r.stderr

    def dev(self, *args, timeout=30, mutating=False):
        return self.raw("-s", self.target, *args, timeout=timeout, mutating=mutating)

    def sh(self, cmd, timeout=30, mutating=False):
        rc, out, err = self.dev("shell", cmd, timeout=timeout, mutating=mutating)
        return out.strip() if rc == 0 else ""

    def sh_rc(self, cmd, timeout=30, mutating=False):
        rc, out, err = self.dev("shell", cmd, timeout=timeout, mutating=mutating)
        return rc, (out + err).strip()

    def connect(self):
        say(f"Connecting to {self.target} ...")
        rc, out, err = self.raw("connect", self.target, timeout=20)
        text = (out + err).strip()
        if self.dry:
            return
        if rc != 0 or re.search(r"cannot|failed|unable|refused|timed out", text, re.I):
            raise Fatal(f"adb connect {self.target} failed: {text or 'no output'}\n"
                        "  Check: bar awake and on Wi-Fi, Developer options > Wi-Fi ADB (or USB debugging over network) is on,\n"
                        "  and this host may reach TCP 5555 (UniFi rules in infra.md).")
        say(f"  {text}")
        rc, out, err = self.dev("get-state", timeout=10)
        if out.strip() != "device":
            raise Fatal(f"{self.target} is not in 'device' state ({(out + err).strip()}). "
                        "Accept the RSA prompt on the bar if it is showing one.")


def parse_getprop(text):
    props = {}
    for m in re.finditer(r"^\[([^\]]+)\]: \[(.*)\]$", text, re.M):
        props[m.group(1)] = m.group(2)
    return props


def parse_packages(text):
    """`pm list packages -f` lines: package:/path/base.apk=com.pkg -> {pkg: path}."""
    pk = {}
    for line in text.splitlines():
        line = line.strip()
        if line.startswith("package:"):
            body = line[len("package:"):]
            path, _, name = body.rpartition("=")
            if name:
                pk[name] = path
    return pk


def pkg_version(adb, pkg):
    out = adb.sh(f"dumpsys package {pkg} | grep -E 'versionName|versionCode'")
    vn = re.search(r"versionName=(\S+)", out)
    vc = re.search(r"versionCode=(\d+)", out)
    return {"versionName": vn.group(1) if vn else None, "versionCode": vc.group(1) if vc else None}


def safe_name(s):
    return re.sub(r"[^A-Za-z0-9._-]", "_", s) or "unknown"


def get_serial(adb, props=None):
    if adb.dry:
        return "DRYRUN"
    s = (props or {}).get("ro.serialno") or adb.sh("getprop ro.serialno") or adb.sh("getprop ro.boot.serialno")
    return safe_name(s or adb.target)


def vendor_packages(pk):
    return {n: p for n, p in pk.items() if VENDOR_RE.search(n) and n != APP}


# ---------------------------------------------------------------- probe
def cmd_probe(adb, a):
    adb.connect()
    props = parse_getprop(adb.sh("getprop"))
    serial = get_serial(adb, props)
    ident = adb.sh("id")
    pk_all = parse_packages(adb.sh("pm list packages -f", timeout=60))
    pk_3p = set(parse_packages(adb.sh("pm list packages -f -3", timeout=60)))
    vendor = vendor_packages(pk_all)
    vendor_info = {n: {"path": p, **pkg_version(adb, n)} for n, p in sorted(vendor.items())}
    wlan_mac = adb.sh("cat /sys/class/net/wlan0/address")
    ipout = adb.sh("ip -f inet addr show wlan0")
    m = re.search(r"inet (\d+\.\d+\.\d+\.\d+)", ipout)
    size = adb.sh("wm size")
    dens = adb.sh("wm density")
    ms = re.search(r"Physical size: (\d+)x(\d+)", size)
    md = re.search(r"Physical density: (\d+)", dens)
    ovs = re.search(r"Override size: (\d+)x(\d+)", size)
    mo = re.search(r"Override density: (\d+)", dens)
    w, h = (int(ovs.group(1)), int(ovs.group(2))) if ovs else ((int(ms.group(1)), int(ms.group(2))) if ms else (None, None))
    d = int(mo.group(1)) if mo else (int(md.group(1)) if md else None)
    keys = ("ro.build.version.release", "ro.build.version.sdk", "ro.build.type", "ro.build.tags",
            "ro.build.display.id", "ro.build.fingerprint", "ro.product.manufacturer", "ro.product.model",
            "ro.product.device", "ro.product.cpu.abi", "ro.product.cpu.abilist", "ro.serialno")
    extra = {k: v for k, v in props.items() if re.search(r"lineos|corebar|corebridge|sanytron|ultrabar", k + v, re.I)}
    doc = {
        "probed_at": now(),
        "target": adb.target,
        "serial": serial,
        "id": ident,
        "is_root_shell": ident.startswith("uid=0"),
        "props": {k: props.get(k) for k in keys},
        "vendor_props": extra,
        "vendor_packages": vendor_info,
        "display": {"width_px": w, "height_px": h, "density_dpi": d,
                    "height_dp": round(h * 160 / d, 1) if h and d else None,
                    "width_dp": round(w * 160 / d, 1) if w and d else None,
                    "wm_size_raw": size, "wm_density_raw": dens},
        "wifi": {"mac": wlan_mac or None, "ip": m.group(1) if m else None},
        "packages": {"count": len(pk_all), "third_party": sorted(pk_3p), "all": sorted(pk_all)},
    }
    say(f"\nSerial {serial}; Android {props.get('ro.build.version.release', '?')} "
        f"(sdk {props.get('ro.build.version.sdk', '?')}), ro.build.type={props.get('ro.build.type', '?')}, "
        f"ABI {props.get('ro.product.cpu.abi', '?')}")
    say(f"Shell: {ident or '?'}  -> root shell: {'YES' if doc['is_root_shell'] else 'no'}")
    say(f"Display: {w}x{h} @ {d} dpi" + (f" = {doc['display']['height_dp']} dp tall" if doc['display']['height_dp'] else ""))
    say(f"Wi-Fi MAC {wlan_mac or '?'}  IP {doc['wifi']['ip'] or '?'}  (reserve the IP in DHCP and restrict access to your LAN)")
    say("Vendor packages:" if vendor_info else "Vendor packages: none matched")
    for n, i in vendor_info.items():
        say(f"  {n}  {i['versionName']} ({i['versionCode']})")
    say(f"Packages: {len(pk_all)} total, {len(pk_3p)} third-party")
    out = GOLDEN / f"ultrabar-{serial}.json"
    if adb.dry:
        say(f"\n[dry-run] would write {out}")
    else:
        GOLDEN.mkdir(parents=True, exist_ok=True)
        out.write_text(json.dumps(doc, indent=2) + "\n")
        say(f"\nWrote {out}")
    return 0


# ---------------------------------------------------------------- backup
def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def cmd_backup(adb, a):
    adb.connect()
    serial = get_serial(adb)
    dest = RELEASES / f"device-{serial}"
    pk = parse_packages(adb.sh("pm list packages -f", timeout=60))
    want = vendor_packages(pk)
    for extra in a.pkg or []:
        if extra in pk:
            want[extra] = pk[extra]
        else:
            say(f"  note: --pkg {extra} is not installed, skipped")
    if not want and not adb.dry:
        say("No LineOS / CoreBridge / Sanytron packages matched. Run `probe` and look at packages.all, "
            "then re-run with --pkg <name> for each one.")
        return 1
    if adb.dry and not want:
        say("  [dry-run] package list is empty here; a real run pulls every package matching "
            f"/{VENDOR_RE.pattern}/ plus any --pkg")
    say(f"\nBacking up {len(want)} package(s) to {dest} (read-only on the bar)")
    pulled = []
    for name in sorted(want):
        rc, out, _ = adb.dev("shell", f"pm path {name}")
        paths = [l.strip()[len("package:"):] for l in out.splitlines() if l.strip().startswith("package:")] or [want[name]]
        for p in paths:
            local = dest / name / os.path.basename(p)
            if adb.dry:
                say(f"  [dry-run] would pull {p} -> {local}")
                continue
            local.parent.mkdir(parents=True, exist_ok=True)
            rc, o, e = adb.dev("pull", p, str(local), timeout=180)
            if rc != 0 or not local.exists():
                say(f"  FAILED {name}: {p}: {(o + e).strip()}")
                continue
            pulled.append(local)
            say(f"  {name}: {local.name} ({local.stat().st_size} bytes)")
    if adb.dry:
        say(f"[dry-run] would write {dest}/SHA256SUMS and versions.json")
        return 0
    if not pulled:
        say("Nothing was pulled.")
        return 1
    versions = {n: pkg_version(adb, n) for n in sorted(want)}
    (dest / "versions.json").write_text(json.dumps(versions, indent=2) + "\n")
    sums = "".join(f"{sha256(p)}  {p.relative_to(dest)}\n" for p in sorted(pulled))
    (dest / "SHA256SUMS").write_text(sums)
    say(f"Wrote {dest}/SHA256SUMS ({len(pulled)} files). Verify with: cd {dest} && sha256sum -c SHA256SUMS")
    return 0


# ---------------------------------------------------------------- install
def read_ha_config(path, url_override=None):
    """Return (url, token). Accepts JSON {ha_url, ha_token}, KEY=VALUE lines, or a bare token file + --ha-url."""
    p = Path(path).expanduser()
    if not p.is_file():
        raise Fatal(f"--ha-config {p}: no such file")
    mode = p.stat().st_mode & 0o077
    if mode:
        say(f"  warning: {p} is readable by group/others (chmod 600 it)")
    text = p.read_text().strip()
    url = token = None
    try:
        o = json.loads(text)
        if isinstance(o, dict):
            url = o.get("ha_url") or o.get("url")
            token = o.get("ha_token") or o.get("token")
    except ValueError:
        kv = {}
        for line in text.splitlines():
            m = re.match(r"\s*(?:export\s+)?([A-Za-z_]+)\s*=\s*['\"]?(.*?)['\"]?\s*$", line)
            if m:
                kv[m.group(1).lower()] = m.group(2)
        url = kv.get("ha_url") or kv.get("url")
        token = kv.get("ha_token") or kv.get("token")
        if not token and "\n" not in text and "=" not in text:
            token = text
    url = url_override or url
    if not url or not token:
        raise Fatal(f"{p}: need both a URL and a token (JSON ha_url/ha_token, or HA_URL=/HA_TOKEN= lines, "
                    "or a bare-token file plus --ha-url). Values are never printed.")
    if not re.match(r"^https?://", url):
        raise Fatal(f"HA URL must start with http:// or https:// (got {url!r})")
    return url.strip(), token.strip()


def cmd_install(adb, a):
    apk = Path(a.apk) if a.apk else (APK_RELEASE if a.release else APK_DEBUG)
    if not apk.is_file():
        if adb.dry:
            say(f"  note: {apk} does not exist here (dry-run continues)")
        else:
            raise Fatal(f"APK not found: {apk}. Build it first with ./gradlew assembleDebug (or assembleRelease).")
    else:
        say(f"APK: {apk} ({apk.stat().st_size} bytes, sha256 {sha256(apk)[:12]}...)")
    cfg = None
    if a.ha_config:
        cfg = read_ha_config(a.ha_config, a.ha_url)
        say(f"HA config: url {cfg[0]}, token present ({len(cfg[1])} chars, not shown)")
    else:
        say("No --ha-config: the app starts in demo mode (type URL + token in its Settings later).")
    adb.connect()
    serial = get_serial(adb)
    say(f"\n1. install -r (keeps data and permissions; never uninstalls) on {serial}")
    rc, out, err = adb.dev("install", "-r", str(apk), timeout=240, mutating=True)
    if rc != 0 or (not adb.dry and "Success" not in out):
        raise Fatal(f"install failed: {(out + err).strip()}")
    say("  installed" if not adb.dry else "  (dry-run)")
    say("\n2. permissions")
    grants = [
        (f"appops set {APP} SYSTEM_ALERT_WINDOW allow", "SYSTEM_ALERT_WINDOW (lets the plugin service bring the app forward)"),
        (f"pm grant {APP} android.permission.RECORD_AUDIO", "RECORD_AUDIO runtime permission"),
        (f"appops set {APP} RECORD_AUDIO allow", "RECORD_AUDIO appop"),
    ]
    for cmd, why in grants:
        rc, out = adb.sh_rc(cmd, mutating=True)
        if not adb.dry and (rc != 0 or "Exception" in out or "Unknown" in out):
            say(f"  could not: {why}: {out.splitlines()[0] if out else 'failed'}")
            if "RECORD_AUDIO" in cmd:
                say("    (expected until the app declares RECORD_AUDIO in its manifest, B1 voice work)")
        else:
            say(f"  {'(dry-run) would grant' if adb.dry else 'ok'}: {why}")
    if cfg or a.app:
        say("\n3. one-time import.json")
        doc = {}
        if cfg:
            doc["ha_url"], doc["ha_token"] = cfg
        if a.app:
            apps = {}
            for item in a.app:
                lab, sep, pkg = item.partition("=")
                if not sep or not pkg:
                    raise Fatal(f"--app wants LABEL=package, got {item!r}")
                apps[lab] = pkg
            doc["apps"] = apps
        push_import(adb, doc)
    say("\n4. restart the app so it reads the import")
    adb.sh(f"am force-stop {APP}", mutating=True)
    adb.sh(f"am start -n {APP}/.MainActivity", mutating=True)
    if cfg and not adb.dry:
        time.sleep(4)
        left = adb.sh(f"ls {IMPORT_PATH} 2>/dev/null")
        if left:
            say("  import.json is still on the bar (the app did not consume it); removing it")
            adb.sh(f"rm -f {IMPORT_PATH}", mutating=True)
            say("  WARNING: app may not have read it; check logcat and Settings")
        else:
            say("  import.json consumed and deleted by the app")
    say("\nDone. Next: `ultrabar_setup.py check`")
    return 0


def push_import(adb, doc):
    d = f"/sdcard/Android/data/{APP}/files"
    adb.sh(f"mkdir -p {d}", mutating=True)
    if adb.dry:
        say(f"  [dry-run] would push import.json (keys: {', '.join(doc)}) to {IMPORT_PATH}; token never shown")
        return
    with tempfile.TemporaryDirectory(prefix="ubx-") as td:
        f = Path(td) / "import.json"
        fd = os.open(f, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "w") as fh:
            json.dump(doc, fh)
        rc, out, err = adb.dev("push", str(f), IMPORT_PATH, mutating=True)
        # local temp dir is removed on exit
    if rc != 0:
        raise Fatal(f"push import.json failed: {(out + err).strip()}")
    say(f"  pushed import.json (keys: {', '.join(doc)}); local temp copy deleted")


# ---------------------------------------------------------------- check
class Report:
    def __init__(self):
        self.rows = []

    def add(self, status, name, detail=""):
        self.rows.append((status, name, detail))
        say(f"  [{status:<7}] {name}" + (f": {detail}" if detail else ""))


def hex_ip_port(ip, port):
    b = socket.inet_aton(ip)
    return f"{b[3]:02X}{b[2]:02X}{b[1]:02X}{b[0]:02X}:{port:04X}"


def ha_established(adb, host, port):
    want = hex_ip_port(host, port)
    tcp = adb.sh("cat /proc/net/tcp")
    for line in tcp.splitlines()[1:]:
        f = line.split()
        if len(f) > 3 and f[2].upper() == want and f[3] == "01":
            return True
    return False


def host_port(s, default):
    if not s:
        return default
    h, _, p = s.partition(":")
    return h, int(p) if p else default[1]


def mqtt_status(a, rep):
    host, port = host_port(a.mqtt, DEFAULT_MQTT)
    exe = shutil.which("mosquitto_sub")
    name = f"MQTT {MQTT_STATUS_TOPIC} online ({host}:{port})"
    if not exe:
        rep.add(UNKNOWN, name, "mosquitto_sub not installed (apt install mosquitto-clients); "
                "or see sensor binary_sensor.ultrabar_online in HA")
        return
    cmd = [exe, "-h", host, "-p", str(port), "-t", MQTT_STATUS_TOPIC, "-C", "1", "-W", "6"]
    pw = None
    if a.mqtt_user:
        cmd += ["-u", a.mqtt_user]
    if a.mqtt_pass_file:
        pw = Path(a.mqtt_pass_file).expanduser().read_text().strip()
        cmd += ["-P", pw]
    if a.dry_run:
        say(f"  [dry-run] would run: {' '.join(c if c != pw else '***' for c in cmd)}")
        rep.add(UNKNOWN, name, "dry-run")
        return
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=12)
    except subprocess.TimeoutExpired:
        r = None
    msg = r.stdout.strip() if r and r.returncode == 0 else ""
    if msg == "online":
        rep.add(PASS, name, "retained status is online")
    elif msg == "offline":
        rep.add(FAIL, name, "status is offline (LWT fired or the app is stopped)")
    else:
        why = (r.stderr.strip()[:120] if r and r.stderr.strip() else "no retained message in 6 s")
        rep.add(UNKNOWN, name, f"{why}; the app's MQTT publisher is B1 work, may not exist yet")


def cmd_check(adb, a):
    adb.connect()
    rep = Report()
    say("\nApp and services")
    pk = adb.sh(f"pm list packages {APP}")
    installed = f"package:{APP}" in pk
    rep.add(PASS if installed else (UNKNOWN if adb.dry else FAIL), f"{APP} installed",
            "" if installed else ("dry-run" if adb.dry else "run `install`"))
    pid = adb.sh(f"pidof {APP}")
    rep.add(PASS if pid else (UNKNOWN if adb.dry else FAIL), "app process running", f"pid {pid}" if pid else "not running")
    svc = adb.sh(f"dumpsys activity services {APP}")
    pluginsvc = "PluginService" in svc
    log = adb.sh(f"logcat -d -v time -t 500 {PLUGIN_TAG}:V *:S")
    registered = "registered with LineOS" in log
    failed = re.search(r"register failed.*", log)
    if registered:
        rep.add(PASS, f"plugin service bound (logcat {PLUGIN_TAG})", "registered with LineOS")
    elif failed:
        rep.add(FAIL, f"plugin service bound (logcat {PLUGIN_TAG})", failed.group(0)[:100])
    elif pluginsvc:
        rep.add(UNKNOWN, f"plugin service bound (logcat {PLUGIN_TAG})", "service is up but no 'registered' line in the last 500 lines")
    else:
        rep.add(UNKNOWN if adb.dry else FAIL, f"plugin service bound (logcat {PLUGIN_TAG})", "dry-run" if adb.dry else "no service, no log line")
    ha_host, ha_port = host_port(a.ha, DEFAULT_HA)
    hlog = adb.sh("logcat -d -v time -t 500 HaClient:V *:S")
    if "auth_invalid" in hlog:
        rep.add(FAIL, f"HA connected ({ha_host}:{ha_port})", "auth_invalid in logcat: token rejected")
    elif ha_established(adb, ha_host, ha_port):
        rep.add(PASS, f"HA connected ({ha_host}:{ha_port})", "established TCP socket from the bar")
    else:
        rep.add(UNKNOWN if adb.dry else FAIL, f"HA connected ({ha_host}:{ha_port})",
                "dry-run" if adb.dry else "no established socket (demo mode, no token, or HA down)")
    mqtt_status(a, rep)

    booted = None
    if a.reboot_test:
        say("\nReboot test (explicit --reboot-test): rebooting the bar and waiting")
        adb.dev("reboot", mutating=True)
        if not adb.dry:
            time.sleep(25)
            for _ in range(24):
                time.sleep(5)
                try:
                    adb.connect()
                    break
                except Fatal:
                    continue
            else:
                raise Fatal("bar did not come back within ~2.5 min; check it by hand")
            time.sleep(40)
            log = adb.sh(f"logcat -d -v time -t 500 {PLUGIN_TAG}:V *:S")
            booted = bool(adb.sh(f"pidof {APP}")) and "registered with LineOS" in log

    say("\nHardware checks (app/README.md stubs and open items, report section (b) step 7)")
    size = adb.sh("wm size")
    dens = adb.sh("wm density")
    ms = re.search(r"(?:Override|Physical) size: (\d+)x(\d+)", size)
    md = re.search(r"(?:Override|Physical) density: (\d+)", dens)
    dp = f"{round(int(ms.group(2)) * 160 / int(md.group(1)))} dp tall ({ms.group(1)}x{ms.group(2)} @ {md.group(1)})" if ms and md else "size unknown"
    perm = adb.sh(f"dumpsys package {APP} | grep -E 'RECORD_AUDIO'")
    audio = "granted=true" in perm
    hw = [
        (PASS if registered else UNKNOWN, "1 Plugin registers with LineOS", "auto: logcat 'registered with LineOS'" if registered else "launch from LineOS home; SDK handshake not seen"),
        (UNKNOWN, "2 KnobKey turn/press reach the app in the foreground", "manual: turn and press, watch the page change (or `adb logcat -s UltraBarPlugin`)"),
        (UNKNOWN, "3 DotKey 1/2/3 reach the app; key-down action polarity (README default 1 = down)", "manual: press each key; Settings shows 'key down = action N (learned)'"),
        (PASS if booted else UNKNOWN, "4 LineOS auto-starts the plugin service after a reboot",
         "auto: " + ("process + registered after reboot" if booted else "run `check --reboot-test` (the only reboot this tool does)")),
        (UNKNOWN, "5 Mic records (for Assist)", f"RECORD_AUDIO {'granted' if audio else 'not granted/declared yet'}; manual: record with a voice-recorder app"),
        (UNKNOWN, "6 232 dp layout reads from the sofa", f"measured {dp}; judge by eye at sofa distance"),
        (UNKNOWN, "7 Night dimming / bar's own backlight schedule", "manual: set binary_sensor.baeo_night on, watch the screensaver brightness"),
        (UNKNOWN, "8 SenseCube events arrive (if one is in the box)", "manual: wave at it; MQTT publish is B1, events are parsed and dropped today"),
    ]
    for st, n, d in hw:
        rep.add(st, n, d)
    fails = [r for r in rep.rows if r[0] == FAIL]
    say(f"\n{sum(r[0] == PASS for r in rep.rows)} pass, {len(fails)} fail, {sum(r[0] == UNKNOWN for r in rep.rows)} unknown (unknown = needs your eyes/hands)")
    return 1 if fails else 0


# ---------------------------------------------------------------- main
def build_parser():
    p = argparse.ArgumentParser(description="UltraBar X CoreBar setup over Wi-Fi adb", epilog=__doc__,
                                formatter_class=argparse.RawDescriptionHelpFormatter)
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--target", default=os.environ.get("ULTRABAR_TARGET"), help="HOST[:PORT] of the bar (default env ULTRABAR_TARGET)")
    common.add_argument("--dry-run", action="store_true", help="print what would run, change nothing")
    common.add_argument("--adb", default=os.environ.get("ADB", "adb"), help="adb binary (default env ADB or 'adb')")
    sub = p.add_subparsers(dest="mode", required=True)
    sub.add_parser("probe", parents=[common], help="record device facts to golden/")
    b = sub.add_parser("backup", parents=[common], help="pull vendor APKs to releases/device-<serial>/")
    b.add_argument("--pkg", action="append", help="extra package to pull (repeatable)")
    i = sub.add_parser("install", parents=[common], help="install our APK, grant, push import.json")
    i.add_argument("--apk", help="APK path (default: debug build)")
    i.add_argument("--release", action="store_true", help="use the release build")
    i.add_argument("--ha-config", help="local file with the HA URL + token (never printed)")
    i.add_argument("--ha-url", help="override/supply the URL (for a bare-token file)")
    i.add_argument("--app", action="append", help="Apps page mapping LABEL=package (repeatable)")
    c = sub.add_parser("check", parents=[common], help="verify the setup + hardware checklist")
    c.add_argument("--ha", help="HA host[:port] to look for (default homeassistant.local:8123)")
    c.add_argument("--mqtt", help="broker host[:port] (default mqtt.local:1883)")
    c.add_argument("--mqtt-user")
    c.add_argument("--mqtt-pass-file", help="file holding the MQTT password")
    c.add_argument("--reboot-test", action="store_true", help="REBOOTS the bar once to test auto-start (explicit opt-in)")
    return p


def main():
    a = build_parser().parse_args()
    if not a.target:
        sys.exit("No bar address: pass --target HOST[:PORT] or set ULTRABAR_TARGET")
    target = a.target if ":" in a.target else a.target + ":5555"
    adb = Adb(a.adb, target, a.dry_run)
    if a.dry_run:
        say("DRY RUN: nothing is executed, nothing is written.\n")
    try:
        return {"probe": cmd_probe, "backup": cmd_backup, "install": cmd_install, "check": cmd_check}[a.mode](adb, a)
    except Fatal as e:
        say(f"ERROR: {e}")
        return 2


if __name__ == "__main__":
    sys.exit(main())
