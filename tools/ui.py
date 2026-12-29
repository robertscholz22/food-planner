#!/usr/bin/env python3
"""Drives the app on an Android emulator (never a real phone). Steps run in order:
  tools/ui.py [-s emulator-5554] 'tap:Recipes' 'type:Curry' 'field:Name=Curry' 'desc:Edit' 'wait:Saved' 'shot:name' texts back swipe launch
'tap' matches text or description exactly first, then by substring; 'tap:Text#2' takes the second match."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET, os
ADB = os.path.expanduser("~/android-sdk/platform-tools/adb")
args = sys.argv[1:]
serial = "emulator-5554"
if args[:1] == ["-s"]: serial, args = args[1], args[2:]
assert serial.startswith("emulator-"), "emulators only"
PKG = os.environ.get("PKG", "io.github.robertscholz22.foodplanner")
SHOTS = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "build", "shots")

def adb(*a, **k): return subprocess.run([ADB, "-s", serial, *a], capture_output=True, **k).stdout
def nodes():
    for _ in range(4):
        out = adb("exec-out", "uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml").decode("utf8", "replace")
        try: return [n.attrib for n in ET.fromstring(out[out.index("<"):]).iter("node")]
        except (ValueError, ET.ParseError): time.sleep(0.4)
    raise SystemExit("no ui dump")
def center(n):
    a = list(map(int, re.findall(r"\d+", n["bounds"]))); return (a[0]+a[2])//2, (a[1]+a[3])//2
def find(t, tries=5):
    t, _, nth = t.partition("#"); nth = int(nth or 1) - 1
    for _ in range(tries):
        ns = nodes()
        for test in (lambda v: v == t, lambda v: t in v):
            hits = [n for n in ns if test(n.get("text", "")) or test(n.get("content-desc", ""))]
            if len(hits) > nth: return hits[nth]
        time.sleep(0.4)
    raise SystemExit(f"NOT FOUND: {t}\n" + " | ".join(texts()))
def texts(): return [v for n in nodes() for v in (n.get("text"), n.get("content-desc")) if v]
def tap(n): x, y = center(n); adb("shell", "input", "tap", str(x), str(y)); time.sleep(0.5)
def typ(s): adb("shell", "input", "text", "'" + s.replace(" ", "%s") + "'"); time.sleep(0.4)
for step in args:
    op, _, v = step.partition(":")
    if op == "tap": tap(find(v))
    elif op == "all":  # every match, bottom up, so that a shrinking list does not move the next one
        find(v)
        for n in reversed([n for n in nodes() if v in (n.get("text"), n.get("content-desc"))]): tap(n)
    elif op == "taps":  # several things on the same screen, from one look at it
        labels = v.split("|"); find(labels[0]); ns = nodes()
        for l in labels:
            hit = next((n for n in ns if l in (n.get("text"), n.get("content-desc"))), None)
            if hit is None: raise SystemExit("NOT FOUND: " + l)
            tap(hit)
    elif op == "field":
        k, _, val = v.partition("="); tap(find(k)); adb("shell", "input", "keyevent", "KEYCODE_MOVE_END"); typ(val)
    elif op == "type": typ(v)
    elif op == "at": x, y = v.split(","); adb("shell", "input", "tap", x, y); time.sleep(0.6)
    elif op == "wait": find(v, 12)
    elif op == "gone":
        for _ in range(8):
            if not any(v in t for t in texts()): break
            time.sleep(0.4)
        else: raise SystemExit("STILL THERE: " + v)
    elif op == "texts": print(" | ".join(texts()))
    elif op == "back": adb("shell", "input", "keyevent", "4"); time.sleep(0.5)
    elif op == "clear": adb("shell", "input", "keyevent", "KEYCODE_MOVE_END"); adb("shell", "input", "keyevent", *["67"]*60)
    elif op == "swipe": adb("shell", "input", "swipe", "540", "1700", "540", "700", "250"); time.sleep(0.6)
    elif op == "swipedown": adb("shell", "input", "swipe", "540", "700", "540", "1700", "250"); time.sleep(0.6)
    elif op == "launch": adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity"); find("Next shopping", 12); time.sleep(1)
    elif op == "stop": adb("shell", "am", "force-stop", PKG)
    elif op == "shot":
        os.makedirs(SHOTS, exist_ok=True); open(f"{SHOTS}/{v}.png", "wb").write(adb("exec-out", "screencap", "-p"))
    elif op == "crash": print(adb("logcat", "-d", "-b", "crash").decode()[-3000:] or "no crashes")
    else: raise SystemExit("unknown step " + step)
print("ok")
