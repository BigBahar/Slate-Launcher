#!/usr/bin/env python3
"""Drives the real app on a tablet emulator with real touches and checks the result through slatectl.

  cli/e2e.py -s emulator-5590 [--shots DIR] [part ...]     parts: touch, find, look, sheets
It restores the layout and settings it found.
"""
import json, os, re, signal, subprocess, sys, time

signal.signal(signal.SIGTERM, lambda *_: sys.exit("stopped"))  # so a timeout still restores the layout

HERE = os.path.dirname(os.path.abspath(__file__))
argv = sys.argv[1:]
SER = argv[argv.index("-s") + 1] if "-s" in argv else None
SHOTS = argv[argv.index("--shots") + 1] if "--shots" in argv else None
PARTS = [a for a in argv if a in ("touch", "find", "look", "sheets")] or ["touch", "find", "look", "sheets"]
bad = 0


def adb(*a, raw=False):
    r = subprocess.run(["adb"] + (["-s", SER] if SER else []) + list(a), capture_output=True)
    return r.stdout if raw else r.stdout.decode()


def ctl(*a, data=None):
    r = subprocess.run([f"{HERE}/slatectl", *a, "--json"] + (["-s", SER] if SER else []), capture_output=True, text=True, input=data)
    if r.returncode:
        raise SystemExit(f"slatectl {a}: {r.stderr}")
    return json.loads(r.stdout)


def check(name, ok, more=""):
    global bad
    bad += not ok
    print(("ok   " if ok else "FAIL ") + name + ("" if ok else f"  {more}"), flush=True)


def shot(name):
    if SHOTS:
        os.makedirs(SHOTS, exist_ok=True)
        open(f"{SHOTS}/{name}.png", "wb").write(adb("exec-out", "screencap", "-p", raw=True))


def home():
    adb("shell", "input", "keyevent", "HOME"); time.sleep(0.9)


def ui():
    """Name -> centre of everything on screen, from the accessibility tree."""
    for _ in range(4):
        adb("shell", "uiautomator", "dump", "/data/local/tmp/ui.xml")
        x = adb("shell", "cat", "/data/local/tmp/ui.xml")
        if "<node" in x:
            break
    out = {}
    for m in re.finditer(r"<node [^>]*>", x):
        n = m[0]; b = list(map(int, re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', n).groups()))
        for k in ("text", "content-desc"):
            v = re.search(rf' {k}="([^"]*)"', n)[1]
            if v and b[2] > b[0]:
                out.setdefault(v, ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2, b))
    return out


def tap(p): adb("shell", "input", "tap", str(p[0]), str(p[1])); time.sleep(0.7)
def hold(p): adb("shell", "input", "swipe", *map(str, (p[0], p[1], p[0], p[1], 700))); time.sleep(0.8)
def swipe(a, b, ms=250): adb("shell", "input", "swipe", *map(str, (*a, *b, ms))); time.sleep(0.9)


def drag(a, b, rest=0.4):
    """Hold, move in steps, rest, let go. `input` starts slowly, so one shell runs the whole thing."""
    steps = 8
    pts = [(a[0] + (b[0] - a[0]) * i // steps, a[1] + (b[1] - a[1]) * i // steps) for i in range(1, steps + 1)]
    s = f"input motionevent DOWN {a[0]} {a[1]}; sleep 0.6; " + "".join(f"input motionevent MOVE {x} {y}; " for x, y in pts) + f"sleep {rest}; input motionevent MOVE {b[0]} {b[1]}; input motionevent UP {b[0]} {b[1]}"
    adb("shell", s); time.sleep(0.7)


def top(): return adb("shell", "dumpsys activity activities | grep -m1 topResumed")
def layout(): return ctl("layout", "get")
def item(l, app): return next((i for i, v in l["items"].items() if v.get("app") == app), None)


keep = json.dumps(ctl("backup"))
W, H = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])


def start():
    keys = [a["app"] for a in ctl("apps")["apps"]]
    ctl("settings", "set", "welcomed", "true"); ctl("settings", "set", "look", "default"); ctl("settings", "set", "largeIcons", "false")
    n = {f"i{i+1}": {"type": "app", "id": f"i{i+1}", "app": k} for i, k in enumerate(keys[:8])}
    pos = {k: {"page": 0, "x": i % 5, "y": i // 5} for i, k in enumerate(n)}
    ctl("layout", "set", data=json.dumps({"items": n, "land": pos, "port": pos, "dock": keys[8:11], "nextId": 9}))
    names = {a["app"]: a["label"] for a in ctl("apps")["apps"]}
    home(); home(); u = ui()
    a, b, c = (names[k] for k in keys[:3])
    p = pic(u, a); return keys, names, u, a, b, c, p, u[b][0] - u[a][0], u[names[keys[5]]][1] - u[a][1]


def pic(u, n): return u[n][0], u[n][2][1] + (u[n][2][3] - u[n][2][1]) * 2 // 5


def part_touch():
    keys, names, u, a, b, c, p, cw, ch = start(); shot("home")
    check("every app has a name for TalkBack", all(names[k] in u for k in keys[:11]), [names[k] for k in keys[:11] if names[k] not in u])

    tap(u[a]); time.sleep(1); check("tap opens the app", "slate" not in top(), top()); home()
    check("Home comes back", "slate" in top(), top())

    hold(pic(u, a)); m = ui(); shot("menu"); check("hold opens the menu", "Edit Home Screen" in m and "App Info" in m, list(m)[:20])
    adb("shell", "input", "keyevent", "BACK"); time.sleep(0.6); check("Back closes the menu", "App Info" not in ui())

    drag(p, (p[0] + cw * 4, p[1] + ch * 3))
    l = layout(); check("drag moves an app and keeps the gap", l["land"]["i1"] == {"page": 0, "x": 4, "y": 3}, l["land"]["i1"])
    m = ui(); shot("edit"); check("dragging starts edit mode", "Done" in m and f"Remove {b}" in m, list(m)[:20])
    drag((p[0] + cw * 4, p[1] + ch * 3), p); check("and it goes back", layout()["land"]["i1"] == {"page": 0, "x": 0, "y": 0}, layout()["land"]["i1"])
    if "Done" in m: tap(m["Done"])
    check("Done ends edit mode", "Done" not in ui())

    drag(pic(u, b), pic(u, a)); l = layout(); f = l["items"].get("i1", {})
    check("app on app makes a folder", f.get("type") == "folder" and f["apps"] == [keys[0], keys[1]], f)
    home(); home(); u2 = ui()
    if f.get("type") == "folder":
        tap(u2[f["name"]]); m = ui(); shot("folder"); check("folder opens with its apps", a in m and b in m and c not in m, list(m)[:20])
        if b in m:
            drag(pic(m, b), (p[0], p[1] + ch * 3)); l = layout()
            check("drag out of the folder", l["items"]["i1"]["apps"] == [keys[0]] and l["land"][item(l, keys[1])] == {"page": 0, "x": 0, "y": 3}, (l["items"]["i1"], l["land"]))
        home(); home()
    d = names[keys[8]]; dock = ui()[d]
    drag(pic(u, c), (dock[0] - 40, dock[1])); l = layout(); check("drag into the Dock", keys[2] in l["dock"] and item(l, keys[2]) is None, l["dock"])
    home(); home()
    e = names[keys[3]]; drag(pic(u, e), (W - 12 if cw > 0 else 12, p[1] + ch * 2), rest=1.6); l = layout(); check("hold at the side turns the page", l["land"]["i4"]["page"] == 1, l["land"]["i4"])


def part_find():
    keys, names, u, a, b, c, p, cw, ch = start()
    swipe((W * 4 // 5, H // 2), (W // 5, H // 2)); m = ui(); shot("library")
    check("swipe past the last page opens App Library", "A to Z" in m and "Suggestions" in m, list(m)[:20])
    home(); check("Home goes to the first page", b in ui())
    swipe((W // 2, H // 3), (W // 2, H * 2 // 3)); m = ui(); check("pull down opens search", "Suggestions" in m and "Edit" not in m, list(m)[:20])
    adb("shell", "input", "text", "12*7"); time.sleep(1.2); m = ui(); shot("search"); check("search works out a sum", "84" in m, list(m)[:20])
    home(); check("Home closes search", "84" not in ui())
    hold((p[0] + cw, p[1] + ch * 3)); check("hold on empty space starts edit mode", "Done" in ui())
    adb("shell", "input", "keyevent", "BACK"); time.sleep(0.5); check("Back ends edit mode", "Done" not in ui())
    swipe((W * 4 // 5, H // 2), (W // 5, H // 2)); m = ui(); k = next(k for k in keys[:8] if names[k] in m)
    drag(m[names[k]], u[names[keys[9]]]); l = layout(); check("an app dragged from App Library to the Dock leaves its page", k in l["dock"] and item(l, k) is None, l["dock"])


def part_look():
    ctl("settings", "set", "welcomed", "true"); ctl("settings", "set", "tone", "auto"); home(); home()
    for look in ("default", "dark", "clear", "tinted"):
        ctl("settings", "set", "look", look); time.sleep(1.2); shot(f"look-{look}")
    ctl("settings", "set", "look", "default"); ctl("settings", "set", "largeIcons", "true"); time.sleep(1); shot("large"); ctl("settings", "set", "largeIcons", "false")
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0"); adb("shell", "settings", "put", "system", "user_rotation", "1"); time.sleep(2.5)
    shot("portrait"); check("portrait keeps the Dock and apps", ctl("status")["apps"] > 0 and "App Library" in ui()); adb("shell", "settings", "put", "system", "user_rotation", "0"); time.sleep(2)


def part_sheets():
    """Runs with animations off: icons that wiggle forever make every look at the screen take ten seconds."""
    adb("shell", "settings", "put", "global", "animator_duration_scale", "0")
    try:
        ctl("settings", "set", "welcomed", "true"); ctl("settings", "set", "tone", "auto"); home(); home()
        hold((W // 2, H * 3 // 5)); edit = ui()["Edit"]; tap(edit); m = ui()
        for name, sheet in (("Customize", "customize"), ("Edit Pages", "pages"), ("Slate Settings", "settings")):
            check(f"Edit menu has {name}", name in m, list(m))
            for tone in ("dark", "light"):
                ctl("settings", "set", "tone", tone)
                tap(m[name]); time.sleep(0.6); s = ui(); shot(f"{sheet}-{tone}"); check(f"{name} opens ({tone})", "Close" in s, list(s))
                adb("shell", "input", "keyevent", "BACK"); time.sleep(0.5); tap(edit)
    finally:
        adb("shell", "settings", "put", "global", "animator_duration_scale", "1")


try:
    for part in PARTS:
        globals()["part_" + part]()
finally:
    ctl("restore", "-", data=keep)
crash = adb("shell", "logcat", "-d", "-b", "crash")
check("no crash", "com.bigbahar.slate" not in crash, crash[-1500:])
sys.exit(bad > 0)
