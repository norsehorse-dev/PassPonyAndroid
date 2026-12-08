#!/usr/bin/env python3
"""Capture PassPony store screenshots on an emulator, in every app language.

Run from the repo root. With nothing connected it boots the first AVD on API
33 or newer; otherwise exactly one device must be connected (an emulator is
best: no screen lock, so the app's lock screen passes by itself).

    python3 tools/play_screenshots.py

What it does, in order:
  1. Builds and installs the foss debug build (skip with --no-install).
  2. Sets the display to 1080x1920 @ 420 dpi, light theme and SystemUI demo
     mode (09:41, full battery and signal, no notifications). A finally
     block resets all of it, even on failure.
  3. Clears the app, drops the debug build's screenshot-mode marker (the
     entry, backup and generator screens block screenshots otherwise, see
     SecureWindow.kt) and skips the tour, which leaves the debug build's
     demo store (DemoSeed.kt: made-up names and passwords only).
  4. For each language: sets the per-app locale, then captures the store,
     an entry with a one-time code, Sync, Keys backup and the generator.

--no-seed keeps the demo store already on the emulator, and --only=de,fr
and --shots=sync,backup redo part of the set.

Raw captures land in fastlane/metadata/android/<locale>/images/phoneScreenshots/
(the tree F-Droid reads). On any failure the current screen and UI dump are
saved to build/play-screenshots/debug/ so the step can be fixed and rerun.

No test code is involved: everything goes through adb, uiautomator dumps and
the string resources in app/src/main/res.
"""

import argparse
import os
import re
import shlex
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.passpony.android"
ACTIVITY = f"{PKG}/.MainActivity"
REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
RES = os.path.join(REPO, "app", "src", "main", "res")
META = os.path.join(REPO, "fastlane", "metadata", "android")
DEBUG_DIR = os.path.join(REPO, "build", "play-screenshots", "debug")

# app language tag -> (values folder, Play locale folder)
LANGS = [
    ("en", "values", "en-US"),
    ("de", "values-de", "de-DE"),
    ("es", "values-es", "es-ES"),
    ("fr", "values-fr", "fr-FR"),
    ("pt-BR", "values-b+pt+BR", "pt-BR"),
    ("ru", "values-ru", "ru-RU"),
    ("zh-Hans", "values-b+zh+Hans", "zh-CN"),
]

SHOTS = ["1_store", "2_entry", "3_sync", "4_backup", "5_generator"]

# Typed into the Sync screen's address field; never published.
DEMO_REMOTE = "git@git.example.com:pony/passwords.git"


# ── adb ─────────────────────────────────────────────────────────────────

ADB = shutil.which("adb") or os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")


def adb(*args, check=True, capture=True):
    r = subprocess.run([ADB, *args], capture_output=capture, text=True)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)}: {r.stderr.strip()}")
    return r.stdout if capture else ""


def sh(cmd, check=True):
    return adb("shell", cmd, check=check)


def screencap(path):
    with open(path, "wb") as f:
        subprocess.run([ADB, "exec-out", "screencap", "-p"], stdout=f, check=True)
    if os.path.getsize(path) < 40_000:
        raise RuntimeError(f"{path} is under 40 KB, probably a blank frame")


# ── UI dump helpers ─────────────────────────────────────────────────────

class Node:
    def __init__(self, el):
        self.text = el.get("text", "")
        self.desc = el.get("content-desc", "")
        self.cls = el.get("class", "")
        self.clickable = el.get("clickable") == "true"
        self.checked = el.get("checked") == "true"
        m = re.findall(r"\d+", el.get("bounds", "[0,0][0,0]"))
        self.x1, self.y1, self.x2, self.y2 = map(int, m)

    @property
    def center(self):
        return ((self.x1 + self.x2) // 2, (self.y1 + self.y2) // 2)

    def __repr__(self):
        return f"<{self.cls.split('.')[-1]} '{self.text or self.desc}' {self.x1},{self.y1}-{self.x2},{self.y2}>"


def dump():
    for _ in range(4):
        out = sh("uiautomator dump /sdcard/passpony_ui.xml >/dev/null 2>&1; cat /sdcard/passpony_ui.xml", check=False)
        if "<hierarchy" in out:
            xml = out[out.index("<?xml") if "<?xml" in out else out.index("<hierarchy"):]
            root = ET.fromstring(xml)
            return [Node(e) for e in root.iter("node")], xml
        time.sleep(1)
    raise RuntimeError("uiautomator dump failed")


def find(nodes, text=None, contains=None, desc=None, cls=None, max_y=None, min_y=None):
    hits = []
    for n in nodes:
        if text is not None and n.text != text and n.desc != text:
            continue
        if contains is not None and contains not in n.text and contains not in n.desc:
            continue
        if desc is not None and n.desc != desc:
            continue
        if cls is not None and not n.cls.endswith(cls):
            continue
        if max_y is not None and n.center[1] > max_y:
            continue
        if min_y is not None and n.center[1] < min_y:
            continue
        hits.append(n)
    return hits


def wait_for(timeout=15, **kw):
    end = time.time() + timeout
    while time.time() < end:
        nodes, _ = dump()
        hits = find(nodes, **kw)
        if hits:
            return hits[0]
        time.sleep(0.8)
    return None


def tap(node_or_xy):
    x, y = node_or_xy.center if isinstance(node_or_xy, Node) else node_or_xy
    sh(f"input tap {x} {y}")
    time.sleep(0.9)


def swipe_up(dist=700):
    sh(f"input swipe 540 1400 540 {1400 - dist} 400")
    time.sleep(0.8)


def swipe_down(dist=700):
    sh(f"input swipe 540 500 540 {500 + dist} 400")
    time.sleep(0.8)


def scroll_to(timeout_swipes=8, **kw):
    for _ in range(timeout_swipes):
        nodes, _ = dump()
        hits = find(nodes, **kw)
        if hits:
            return hits[0]
        swipe_up(500)
    return None


def type_text(s):
    sh("input text " + shlex.quote(s.replace(" ", "%s")))
    time.sleep(0.5)


def hide_keyboard():
    if "mInputShown=true" in sh("dumpsys input_method", check=False):
        back()


def back():
    sh("input keyevent KEYCODE_BACK")
    time.sleep(0.9)


def save_debug(tag):
    os.makedirs(DEBUG_DIR, exist_ok=True)
    try:
        screencap(os.path.join(DEBUG_DIR, f"{tag}.png"))
    except Exception:
        pass
    try:
        _, xml = dump()
        with open(os.path.join(DEBUG_DIR, f"{tag}.xml"), "w") as f:
            f.write(xml)
    except Exception:
        pass
    print(f"  saved debug state as build/play-screenshots/debug/{tag}.png/.xml")


def must(node, tag):
    if node is None:
        save_debug(tag)
        raise RuntimeError(f"step failed: {tag}")
    return node


def launch():
    sh(f"am start -n {ACTIVITY} -f 0x10008000")
    time.sleep(3)


# ── strings.xml ─────────────────────────────────────────────────────────

def load_strings(folder):
    path = os.path.join(RES, folder, "strings.xml")
    out = {}
    for el in ET.parse(path).getroot().findall("string"):
        v = "".join(el.itertext())
        v = v.replace("\\'", "'").replace('\\"', '"').replace("\\n", "\n")
        out[el.get("name")] = v
    return out


EN = load_strings("values")


def S(strings, name):
    return strings.get(name) or EN[name]



# ── device setup ────────────────────────────────────────────────────────

def avd_api(name):
    ini = os.path.expanduser(f"~/.android/avd/{name}.avd/config.ini")
    try:
        txt = open(ini).read()
    except OSError:
        return 0
    m = re.search(r"system-images/android-(\d+)", txt)
    return int(m.group(1)) if m else 0


def ensure_emulator():
    devs = [l for l in adb("devices").splitlines()[1:] if l.strip().endswith("device")]
    if devs:
        return
    emu = os.path.expanduser("~/Library/Android/sdk/emulator/emulator")
    if not os.path.exists(emu):
        sys.exit("no device connected and no emulator binary at ~/Library/Android/sdk/emulator")
    avds = subprocess.run([emu, "-list-avds"], capture_output=True, text=True).stdout.split()
    avds = [a for a in avds if avd_api(a) >= 33]
    if not avds:
        sys.exit("no AVD with API 33+. Create one in Android Studio (Device Manager, Pixel, API 34).")
    print(f"  starting emulator {avds[0]} (API {avd_api(avds[0])})")
    subprocess.Popen([emu, "-avd", avds[0], "-no-snapshot-save", "-no-boot-anim"],
                     stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    adb("wait-for-device")
    for _ in range(180):
        if sh("getprop sys.boot_completed", check=False).strip() == "1":
            time.sleep(5)
            return
        time.sleep(2)
    sys.exit("emulator did not finish booting")


ORIG_NIGHT = "auto"


def device_setup():
    devs = [l for l in adb("devices").splitlines()[1:] if l.strip().endswith("device")]
    if len(devs) != 1:
        sys.exit(f"need exactly one device, found {len(devs)}. Start one emulator (API 33+) and unplug phones.")
    sdk = int(sh("getprop ro.build.version.sdk").strip())
    if sdk < 33:
        sys.exit(f"emulator is API {sdk}; per-app languages need API 33 or newer")
    sh("wm size 1080x1920")
    sh("wm density 420")
    sh("svc power stayon true")
    sh("input keyevent KEYCODE_WAKEUP")
    sh("wm dismiss-keyguard", check=False)
    global ORIG_NIGHT
    ORIG_NIGHT = sh("cmd uimode night", check=False).strip().split(":")[-1].strip() or "no"
    sh("cmd uimode night no", check=False)
    sh("settings put global sysui_demo_allowed 1")
    for cmd in [
        "enter",
        "clock -e hhmm 0941",
        "battery -e level 100 -e plugged false",
        "network -e wifi show -e level 4 -e mobile hide",
        "notifications -e visible false",
    ]:
        parts = cmd.split()
        extras = " ".join(parts[1:])
        sh(f"am broadcast -a com.android.systemui.demo -e command {parts[0]} {extras}", check=False)
    for perm in ["android.permission.POST_NOTIFICATIONS"]:
        sh(f"pm grant {PKG} {perm}", check=False)


def device_reset():
    sh("am broadcast -a com.android.systemui.demo -e command exit", check=False)
    sh("wm size reset", check=False)
    sh("wm density reset", check=False)
    sh("svc power stayon false", check=False)
    sh(f"cmd uimode night {ORIG_NIGHT}", check=False)
    sh(f"cmd locale set-app-locales {PKG} --locales en", check=False)


def set_lang(tag):
    sh(f"am force-stop {PKG}")
    sh(f"cmd locale set-app-locales {PKG} --locales {tag}")
    time.sleep(1)



# ── seeding ─────────────────────────────────────────────────────────────

def run_as(cmd):
    return sh(f"run-as {PKG} sh -c {shlex.quote(cmd)}", check=False)


def unlock_if_locked():
    """An emulator with no screen lock unlocks by itself; with one, the
    Unlock button stays up and the system prompt has to be answered by hand."""
    nodes, _ = dump()
    if find(nodes, text=EN["lock_screen_unlock_button"]):
        tap(find(nodes, text=EN["lock_screen_unlock_button"])[0])
        time.sleep(1.5)


def open_app():
    launch()
    for _ in range(3):
        nodes, _ = dump()
        if find(nodes, text="web"):
            return
        unlock_if_locked()
        time.sleep(1)


def seed():
    sh(f"pm clear {PKG}")
    sh(f"cmd locale set-app-locales {PKG} --locales en")
    run_as("mkdir -p files && touch files/screenshot-mode")
    launch()
    skip = wait_for(timeout=10, text=EN["xc_skip"])
    if skip:
        tap(skip)
        time.sleep(2)
    # The demo store is written when the store opens after the tour.
    for _ in range(3):
        if wait_for(timeout=8, text="web"):
            return
        open_app()
    save_debug("seed")
    raise RuntimeError("step failed: seed (no demo store; is this the debug build?)")


# ── capture (per language) ──────────────────────────────────────────────

def shot_store(L, tag, path):
    open_app()
    must(wait_for(text="web"), f"{tag}_store")
    time.sleep(1.2)
    screencap(path)


def shot_entry(L, tag, path):
    open_app()
    tap(must(wait_for(text="web"), f"{tag}_entry_folder"))
    tap(must(wait_for(text="github.com"), f"{tag}_entry_row"))
    must(wait_for(timeout=20, text="pony"), f"{tag}_entry_open")
    time.sleep(1.5)
    screencap(path)


def shot_sync(L, tag, path):
    open_app()
    tap(must(wait_for(text=S(L, "store_list_sync")), f"{tag}_sync_button"))
    must(wait_for(text=S(L, "sync_status_header")), f"{tag}_sync_open")
    nodes, _ = dump()
    fields = find(nodes, cls="EditText")
    # Not in Chinese: the keyboard there turns the typed punctuation into
    # full-width characters.
    if fields and not tag.startswith("zh"):
        tap(fields[0])
        type_text(DEMO_REMOTE)
        hide_keyboard()
    time.sleep(1)
    screencap(path)


def shot_backup(L, tag, path):
    open_app()
    tap(must(wait_for(text=S(L, "store_list_more")), f"{tag}_backup_more"))
    tap(must(wait_for(text=S(L, "store_list_back_up_keys")), f"{tag}_backup_item"))
    must(wait_for(text=S(L, "backup_encrypted_header")), f"{tag}_backup_open")
    create = scroll_to(timeout_swipes=3, text=S(L, "backup_create"))
    if create:
        tap(create)
        time.sleep(1.5)
        swipe_down(500)
    time.sleep(1)
    screencap(path)


def shot_generator(L, tag, path):
    open_app()
    tap(must(wait_for(text=S(L, "store_list_add")), f"{tag}_generator_add"))
    must(wait_for(text=S(L, "add_entry_generate")), f"{tag}_generator_form")
    hide_keyboard()
    opened = None
    for _ in range(3):
        tap(must(scroll_to(timeout_swipes=3, text=S(L, "generator_tune")), f"{tag}_generator_tune"))
        opened = wait_for(timeout=5, text=S(L, "generator_sheet_title"))
        if opened:
            break
    must(opened, f"{tag}_generator_sheet")
    time.sleep(1.5)
    screencap(path)


STEPS = [shot_store, shot_entry, shot_sync, shot_backup, shot_generator]
FAILED = []


def capture_lang(tag, folder, locale, only_shots=None):
    L = load_strings(folder)
    out = os.path.join(META, locale, "images", "phoneScreenshots")
    os.makedirs(out, exist_ok=True)
    set_lang(tag)
    ok = 0
    for name, step in zip(SHOTS, STEPS):
        if only_shots and name.split("_", 1)[1] not in only_shots:
            continue
        try:
            step(L, tag, os.path.join(out, name + ".png"))
            ok += 1
        except Exception as e:
            save_debug(f"{tag}_{name}")
            FAILED.append(f"{locale}/{name}: {e}")
    print(f"  {locale}: {ok}/{len(SHOTS)} shots")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--no-install", action="store_true")
    ap.add_argument("--no-seed", action="store_true", help="reuse the demo store already on the emulator")
    ap.add_argument("--only", help="comma-separated app language tags, e.g. en,de")
    ap.add_argument("--shots", help="comma-separated screens to redo, e.g. sync,backup")
    args = ap.parse_args()

    ensure_emulator()
    if not args.no_install:
        r = subprocess.run(["./gradlew", ":app:installFossDebug"], cwd=REPO)
        if r.returncode != 0:
            print("  install failed (a release-signed PassPony is probably installed); uninstalling it and retrying")
            adb("uninstall", PKG, check=False)
            subprocess.run(["./gradlew", ":app:installFossDebug"], cwd=REPO, check=True)

    device_setup()
    try:
        if not args.no_seed:
            seed()
        only = set(args.only.split(",")) if args.only else None
        for tag, folder, locale in LANGS:
            if only and tag not in only:
                continue
            capture_lang(tag, folder, locale, set(args.shots.split(",")) if args.shots else None)
    finally:
        device_reset()
    print("done:", os.path.join(META, "<locale>", "images", "phoneScreenshots"))
    if FAILED:
        print(f"{len(FAILED)} shots missing (debug saved in build/play-screenshots/debug):")
        for f in FAILED:
            print("  ", f)


if __name__ == "__main__":
    main()
