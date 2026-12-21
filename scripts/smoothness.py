#!/usr/bin/env python3
"""Measures how smooth going back is in Clear Files, on a connected emulator or phone.

  smoothness.py prepare
      Copies the sample files onto the device, plus a camera folder with 84 photos and a
      subfolder, so the screens have something real to draw.

  smoothness.py measure --apk app.apk --label after --out DIR [--reps 5]
      Installs the APK, then for each case opens a screen, presses back and reads the frame
      timings Android keeps for the app (dumpsys gfxinfo framestats). The first round of each
      case is filmed with screenrecord and not counted. Writes DIR/<label>.json, the raw
      dumps and the films.

  smoothness.py report DIR/before.json DIR/after.json
      Prints a Markdown table comparing the two runs.

Frame time is the time from the frame's planned start (IntendedVsync) to the end of its
drawing (FrameCompleted). A frame is janky when it takes longer than one refresh (16.7 ms
at 60 Hz). Frames Android marks as special (Flags not 0) are left out, as Android's own
tools do.
"""
import argparse
import json
import math
import re
import statistics
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "io.github.claniel.clearfiles"
ACTIVITY = PKG + "/.MainActivity"
REFRESH_MS = 1000 / 60
SAMPLES = Path(__file__).resolve().parent.parent / "testdata" / "sample-storage"

# Anchored: the row's menu button is described as "More options for IMG_...", and a tap there
# opens the menu instead of the photo.
PHOTO = r"^IMG_\d{8}_\d{6}(_\d+)?\.jpg"
TMP = "/data/local/tmp"  # outside shared storage, so nothing shows up in Recent files


def log(*args):
    print(*args, flush=True)


def run(args, timeout=120, check=True):
    p = subprocess.run(args, capture_output=True, text=True, timeout=timeout)
    if check and p.returncode != 0:
        raise RuntimeError(f"{' '.join(args)} failed: {p.stdout[-400:]} {p.stderr[-400:]}")
    return p.stdout


def sh(cmd, timeout=120, check=True):
    return run(["adb", "shell", cmd], timeout=timeout, check=check)


def api_level():
    return int(sh("getprop ro.build.version.sdk").strip())


def screen_size():
    m = re.findall(r"(\d+)x(\d+)", sh("wm size"))
    w, h = m[-1]
    return int(w), int(h)


# Reading the screen

def nodes():
    """Everything on screen with text or a description, as (text, bounds)."""
    for _ in range(5):
        out = sh(f"uiautomator dump {TMP}/window.xml", timeout=60, check=False)
        if "dumped" in out:
            xml = run(["adb", "exec-out", "cat", f"{TMP}/window.xml"], check=False)
            try:
                root = ET.fromstring(xml)
            except ET.ParseError:
                time.sleep(1)
                continue
            found = []
            for n in root.iter("node"):
                b = re.findall(r"\d+", n.get("bounds", ""))
                if len(b) != 4:
                    continue
                x1, y1, x2, y2 = map(int, b)
                for label in (n.get("text") or "", n.get("content-desc") or ""):
                    if label:
                        found.append((label, (x1, y1, x2, y2)))
            return found
        time.sleep(1)
    return []


def find(pattern, timeout=20.0, scroll=False):
    """Center of the smallest element whose text matches, waiting (and scrolling) for it."""
    rx = re.compile(pattern)
    w, h = screen_size()
    end = time.time() + timeout
    while True:
        hits = [b for label, b in nodes() if rx.search(label)]
        if hits:
            x1, y1, x2, y2 = min(hits, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))
            return (x1 + x2) // 2, (y1 + y2) // 2
        if time.time() > end:
            return None
        if scroll:
            sh(f"input swipe {w // 2} {int(h * 0.7)} {w // 2} {int(h * 0.35)} 300")
        time.sleep(0.8)


def on_screen(must, must_not=(), timeout=15.0):
    """True once every pattern in must is on screen and none of must_not is."""
    end = time.time() + timeout
    while True:
        labels = [label for label, _ in nodes()]
        has = lambda rx: any(re.search(rx, label) for label in labels)
        if all(has(rx) for rx in must) and not any(has(rx) for rx in must_not):
            return True
        if time.time() > end:
            return False
        time.sleep(0.8)


def tap(pattern, **kw):
    at = find(pattern, **kw)
    if at is None:
        raise RuntimeError(f"not on screen: {pattern}")
    sh(f"input tap {at[0]} {at[1]}")


# Device setup

def prepare():
    for top in sorted(SAMPLES.iterdir()):
        run(["adb", "push", str(top), "/sdcard/"], timeout=300)
    # A camera folder the size of a real one (84 photos) and a subfolder to go back from.
    sh("cd /sdcard/DCIM/Camera && for r in 1 2 3 4 5 6 7 8 9 10 11; do "
       "for f in IMG_2026????_??????.jpg; do cp \"$f\" \"${f%.jpg}_$r.jpg\"; done; done", timeout=300)
    sh("mkdir -p /sdcard/DCIM/Camera/Edited && "
       "cp /sdcard/DCIM/Camera/IMG_20261214_103012.jpg /sdcard/DCIM/Camera/Edited/EDIT_1.jpg && "
       "cp /sdcard/DCIM/Camera/IMG_20261215_181544.jpg /sdcard/DCIM/Camera/Edited/EDIT_2.jpg")
    log(sh("ls /sdcard/DCIM/Camera | wc -l").strip(), "files in the camera folder")


def install(apk, api):
    run(["adb", "uninstall", PKG], check=False)
    run(["adb", "install", "-r", "-g", apk], timeout=300)
    if api >= 30:
        sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow")
    # Compiled ahead of time, like an app that has been used for a while: no JIT noise.
    sh(f"cmd package compile -m speed -f {PKG}", timeout=600, check=False)


def start_app():
    sh(f"am force-stop {PKG}")
    sh(f"am start -W -n {ACTIVITY}", timeout=60)
    if find(r"^Storage$|^Internal storage", timeout=30) is None:
        raise RuntimeError("the home screen did not show")


# The cases. Each one opens a screen and returns what must be on screen after back, and what
# must not, so a back that lands on the wrong screen is caught.

BROWSER = r"^New folder$"  # the button only the folder screen has
HOME = r"^Storage$"
IN_CAMERA = ([r"^Camera$", PHOTO, BROWSER], [r"EDIT_1\.jpg", r"^\d+ of \d+$"])


def open_folder(label, then):
    start_app()
    tap(rf"^{label}$", timeout=30, scroll=True)
    if find(then, timeout=30) is None:
        raise RuntimeError(f"{label}: no {then}")


def case_image():
    open_folder("Camera", PHOTO)
    tap(PHOTO)
    if find(r"^\d+ of \d+$", timeout=20) is None:
        raise RuntimeError("the photo did not open")
    time.sleep(2.0)
    return IN_CAMERA


def case_folder():
    open_folder("Camera", r"^Edited")
    tap(r"^Edited")
    if find(r"EDIT_1\.jpg", timeout=20) is None:
        raise RuntimeError("Edited did not open")
    time.sleep(1.5)
    return IN_CAMERA


def case_home():
    open_folder("Camera", PHOTO)
    time.sleep(2.5)
    return [HOME], [BROWSER]


def case_video():
    open_folder("Movies", r"^Mountain morning\.mp4")
    tap(r"^Mountain morning\.mp4")
    time.sleep(3.0)
    return [r"^Mountain morning\.mp4", BROWSER], []


def case_document():
    open_folder("Documents", r"^Mountain weekend\.docx")
    tap(r"^Mountain weekend\.docx")
    time.sleep(3.0)
    return [r"^Mountain weekend\.docx", BROWSER], []


CASES = {
    "photo to folder": (case_image, "key"),
    "subfolder to folder": (case_folder, "key"),
    "folder to home": (case_home, "key"),
    "video to folder": (case_video, "key"),
    "document to folder": (case_document, "key"),
    # Android 14 and newer: the back gesture with its live preview (predictive back).
    "photo to folder, back gesture": (case_image, "gesture"),
}


# Frame timings

def parse_gfxinfo(text):
    frames = []
    spans = []
    for block in text.split("---PROFILEDATA---")[1::2]:
        lines = [ln.strip() for ln in block.strip().splitlines() if ln.strip()]
        if not lines or not lines[0].startswith("Flags"):
            continue
        cols = lines[0].rstrip(",").split(",")
        i_flags, i_start, i_done = cols.index("Flags"), cols.index("IntendedVsync"), cols.index("FrameCompleted")
        first = last = None
        for ln in lines[1:]:
            v = ln.rstrip(",").split(",")
            try:
                flags, start, done = int(v[i_flags]), int(v[i_start]), int(v[i_done])
            except (ValueError, IndexError):
                continue
            if flags != 0 or start <= 0 or done <= start:
                continue
            frames.append((done - start) / 1e6)
            first = start if first is None else min(first, start)
            last = done if last is None else max(last, done)
        if first is not None:
            spans.append((last - first) / 1e6)
    summary = {}
    for key, rx in (("total", r"Total frames rendered: (\d+)"),
                    ("janky", r"Janky frames: (\d+)"),
                    ("p50", r"50th percentile: (\d+)ms"),
                    ("p90", r"90th percentile: (\d+)ms"),
                    ("p99", r"99th percentile: (\d+)ms")):
        m = re.search(rx, text)
        if m:
            summary[key] = int(m.group(1))
    return frames, (max(spans) if spans else 0.0), summary


def back(method, w, h):
    if method == "gesture":
        # From the left edge, like a thumb: Android shows the back preview while it moves.
        sh(f"input swipe 1 {h // 2} {int(w * 0.65)} {h // 2} 350")
    else:
        sh("input keyevent 4")


def measure(args):
    out = Path(args.out)
    (out / "raw").mkdir(parents=True, exist_ok=True)
    (out / "films").mkdir(parents=True, exist_ok=True)
    api = api_level()
    w, h = screen_size()
    install(args.apk, api)
    result = {"label": args.label, "api": api, "cases": {}}
    for name, (open_screen, method) in CASES.items():
        if method == "gesture" and api < 34:
            continue
        slug = re.sub(r"[^a-z0-9]+", "-", name).strip("-")
        reps = []
        for rep in range(args.reps + 1):
            film = rep == 0
            try:
                expect = open_screen()
                sh(f"dumpsys gfxinfo {PKG} reset")
                rec = None
                if film:
                    rec = subprocess.Popen(
                        ["adb", "shell", f"screenrecord --time-limit 5 --size {w // 2}x{h // 2} "
                                         f"--bit-rate 4000000 {TMP}/back.mp4"],
                        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                    time.sleep(1.2)
                back(method, w, h)
                time.sleep(3.0)
                text = sh(f"dumpsys gfxinfo {PKG} framestats")
                if rec is not None:
                    try:
                        rec.wait(timeout=30)
                    except subprocess.TimeoutExpired:
                        rec.kill()
                    run(["adb", "pull", f"{TMP}/back.mp4", str(out / "films" / f"{args.label}-{slug}.mp4")],
                        check=False)
                (out / "raw" / f"{args.label}-{slug}-{rep}.txt").write_text(text)
                ok = on_screen(*expect)
                frames, span, summary = parse_gfxinfo(text)
                log(f"{args.label} | {name} | round {rep}{' (filmed)' if film else ''} | "
                    f"{len(frames)} frames over {span:.0f} ms | back landed: {ok}")
                if not film:
                    reps.append({"frames": frames, "span_ms": span, "summary": summary, "ok": ok})
            except Exception as e:  # one bad round must not stop the rest
                log(f"{args.label} | {name} | round {rep} failed: {e}")
                run(["adb", "shell", f"screencap -p {TMP}/fail.png"], check=False)
                run(["adb", "pull", f"{TMP}/fail.png", str(out / "raw" / f"{args.label}-{slug}-{rep}-fail.png")],
                    check=False)
                if not film:
                    reps.append({"frames": [], "span_ms": 0, "summary": {}, "ok": False, "error": str(e)})
        result["cases"][name] = reps
    (out / f"{args.label}.json").write_text(json.dumps(result, indent=1))


# Report

def pct(values, p):
    if not values:
        return 0.0
    s = sorted(values)
    k = max(0, min(len(s) - 1, math.ceil(p / 100 * len(s)) - 1))  # nearest rank
    return s[k]


def stats(reps):
    frames = [f for r in reps for f in r["frames"]]
    janky = sum(1 for f in frames if f > REFRESH_MS)
    totals = sum(r["summary"].get("total", 0) for r in reps)
    gjanky = sum(r["summary"].get("janky", 0) for r in reps)
    return {
        "rounds": len(reps),
        "landed": sum(1 for r in reps if r["ok"]),
        "frames": len(frames),
        "janky_pct": 100 * janky / len(frames) if frames else 0.0,
        "gfx_janky_pct": 100 * gjanky / totals if totals else 0.0,
        "p50": pct(frames, 50),
        "p90": pct(frames, 90),
        "p99": pct(frames, 99),
        "worst": max(frames) if frames else 0.0,
        "busy_ms": statistics.median([r["span_ms"] for r in reps]) if reps else 0.0,
    }


def report(args):
    before = json.loads(Path(args.before).read_text())
    after = json.loads(Path(args.after).read_text())
    lines = [f"### Going back, Android {after['api']}", "",
             "| Case | Build | Back landed | Frames | Janky | Janky (Android's count) | p50 | p90 | p99 | Worst | Animating |",
             "|---|---|---|---|---|---|---|---|---|---|---|"]
    failed = []
    for name in after["cases"]:
        for run_ in (before, after):
            reps = run_["cases"].get(name)
            if reps is None:
                continue
            s = stats(reps)
            if run_ is after and s["landed"] < s["rounds"]:
                failed.append(name)
            lines.append(
                f"| {name} | {run_['label']} | {s['landed']}/{s['rounds']} | {s['frames']} | {s['janky_pct']:.0f}% | "
                f"{s['gfx_janky_pct']:.0f}% | {s['p50']:.0f} ms | {s['p90']:.0f} ms | {s['p99']:.0f} ms | "
                f"{s['worst']:.0f} ms | {s['busy_ms']:.0f} ms |")
    lines += ["", "Frames from all measured rounds together. Animating: from the first to the last frame "
                  "drawn after back (median of the rounds)."]
    print("\n".join(lines))
    if args.strict and failed:
        print(f"\nBack did not land on the right screen every time: {', '.join(failed)}", file=sys.stderr)
        sys.exit(1)


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("prepare")
    m = sub.add_parser("measure")
    m.add_argument("--apk", required=True)
    m.add_argument("--label", required=True)
    m.add_argument("--out", required=True)
    m.add_argument("--reps", type=int, default=5)
    r = sub.add_parser("report")
    r.add_argument("before")
    r.add_argument("after")
    r.add_argument("--strict", action="store_true", help="fail when back landed on the wrong screen")
    args = ap.parse_args()
    if args.cmd == "prepare":
        prepare()
    elif args.cmd == "measure":
        measure(args)
    else:
        report(args)


if __name__ == "__main__":
    main()
