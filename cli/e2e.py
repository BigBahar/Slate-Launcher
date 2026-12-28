#!/usr/bin/env python3
"""Drives the real app on a tablet emulator with real touches and checks the result through slatectl.

  cli/e2e.py -s emulator-5590 [--shots DIR] [part ...]     parts: touch, find, look, sheets, widgets, today, rotate, over
It restores the layout and settings it found.
"""
import json, os, re, signal, subprocess, sys, time

signal.signal(signal.SIGTERM, lambda *_: sys.exit("stopped"))  # so a timeout still restores the layout

HERE = os.path.dirname(os.path.abspath(__file__))
argv = sys.argv[1:]
SER = argv[argv.index("-s") + 1] if "-s" in argv else None
SHOTS = argv[argv.index("--shots") + 1] if "--shots" in argv else None
ALL = ["touch", "find", "look", "sheets", "widgets", "today", "rotate", "over"]
PARTS = [a for a in argv if a in ALL] or ALL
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
        # Removed first: when the dump fails, the old file would pass for the screen of now.
        x = adb("shell", "rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml >/dev/null; cat /data/local/tmp/ui.xml")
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
ctl("home-app")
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
    animations(False); time.sleep(1); hold((p[0] + cw, p[1] + ch * 3)); m = ui(); shot("edit-empty"); check("hold on empty space starts edit mode", "Done" in m, list(m)[:30])
    adb("shell", "input", "keyevent", "BACK"); time.sleep(0.5); check("Back ends edit mode", "Done" not in ui()); animations(True)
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
        ctl("settings", "set", "welcomed", "true"); ctl("settings", "set", "tone", "auto"); ctl("layout", "set", data=EMPTY); home(); home()
        hold((W // 2, H * 3 // 5)); edit = ui()["Edit"]; tap(edit); m = ui()
        for name, sheet in (("Customize", "customize"), ("Edit Pages", "pages"), ("Slate Settings", "settings")):
            check(f"Edit menu has {name}", name in m, list(m))
            for tone in ("dark", "light"):
                ctl("settings", "set", "tone", tone)
                tap(m[name]); time.sleep(0.6); s = ui(); shot(f"{sheet}-{tone}"); check(f"{name} opens ({tone})", "Close" in s, list(s))
                adb("shell", "input", "keyevent", "BACK"); time.sleep(0.5); tap(edit)
    finally:
        adb("shell", "settings", "put", "global", "animator_duration_scale", "1")



EMPTY = json.dumps({"items": {}, "land": {}, "port": {}, "dock": [], "nextId": 1})
def animations(on): adb("shell", "settings", "put", "global", "animator_duration_scale", "1" if on else "0")
def named(u, start): return next((v for k, v in u.items() if k.startswith(start)), None)


def part_widgets():
    """With animations off, so there is no second hand and the screen can be read."""
    animations(False)
    try:
        ctl("settings", "set", "welcomed", "true"); ctl("layout", "set", data=EMPTY); clock = ctl("widget-add", "clock", "0", "0", "0")["id"]; home(); home()
        hold((W * 3 // 5, H * 3 // 5)); tap(ui()["Edit"]); tap(ui()["Add Widget"]); time.sleep(1.5); m = ui(); shot("gallery")
        check("the gallery shows Slate's widgets and other apps", all(k in m for k in ("Slate", "Weather", "Photos", "Chrome", "Add to Today View")), list(m)[:40])
        tap(m["Battery"]); tap(ui()["Add to Home Screen"]); time.sleep(0.8); l = layout(); bat = next((k for k, v in l["items"].items() if v["widgets"][0]["kind"] == "battery"), None)
        check("a widget is added from the gallery", bat is not None, l); home(); home()

        hold(named(ui(), "Clock widget")); m = ui(); shot("widget-menu"); check("hold opens a widget's menu", "Edit Widget" in m and "Remove Widget" in m, list(m))
        tap(m["Edit Widget"]); m = ui(); shot("widget-edit"); check("Edit Widget opens", "Edit Clock" in m and "Medium" in m, list(m)); tap(m["Medium"])
        check("the size changes", layout()["items"][clock]["size"] == "M", layout()["items"][clock]); tap(ui()["Small"]); home(); home()

        u = ui(); a = named(u, "Clock widget"); z = named(u, "Battery widget"); r = a[2]; cell = (r[2] - r[0]) * 2 // 3
        drag(a, (a[0], a[1] + (r[3] - r[1]) + 20)); l = layout(); check("drag moves a widget", l["land"][clock]["y"] == 2, l["land"]); home(); home()
        u = ui(); drag(named(u, "Clock widget"), named(u, "Battery widget"), rest=0.6); l = layout(); check("a widget dropped on another makes a stack", [w["kind"] for w in l["items"].get(bat, {}).get("widgets", [])] == ["battery", "clock"] or len(l["items"]) == 1, l["items"]); home(); home()
        u = ui(); s = next((k for k in u if "in a stack" in k), None); check("the stack says so", s is not None, list(u))
        if s:
            q = u[s]; far = (q[2][3] - q[2][1]) // 3; swipe((q[0], q[1] + far), (q[0], q[1] - far)); s2 = next((k for k in ui() if "in a stack" in k), None); shot("stack"); check("swiping turns the stack", s2 != s and "2 of 2" in (s2 or ""), (s, s2))
            swipe((q[0], q[1] - far), (q[0], q[1] + far)); m = ui(); check("and back, without opening search", s in m, list(m))

        ctl("layout", "set", data=EMPTY); kind = next(w["kind"] for w in ctl("widgets")["widgets"] if w["label"] == "Digital"); app = ctl("widget-add", kind, "0", "0", "0", "--size", "M")["id"]; ctl("place", "Settings", "0", "0", "4"); home(); home(); time.sleep(1.5)
        u = ui(); q = named(u, "Digital widget"); shot("android-widget"); check("another app's widget is on the page", q is not None, list(u))
        if q:
            hold(q); m = ui(); check("holding it opens the menu", "Edit Widget" in m, list(m)[:20]); adb("shell", "input", "keyevent", "BACK"); time.sleep(0.5)
            drag(q, (q[0], q[1] + (q[2][3] - q[2][1]) + 20)); check("dragging moves it", layout()["land"][app]["y"] == 2, layout()["land"]); home(); home()
            q = named(ui(), "Digital widget"); swipe((q[0], q[1] - 40), (q[0], q[1] + 220)); check("pulling down on it opens search", "Suggestions" in ui()); home(); home()
            tap(named(ui(), "Digital widget")); time.sleep(1); check("tapping it reaches its app", "deskclock" in top(), top()); home()

        ctl("layout", "set", data=EMPTY); ctl("weather", "--city", ""); ctl("widget-add", "weather", "0", "0", "0", "--size", "M"); home(); home(); tap(named(ui(), "Weather widget")); m = ui(); check("tapping empty weather asks for a city", "Search for a city" in m, list(m))
        if "Search for a city" in m:
            tap(m["Search for a city"]); adb("shell", "input", "text", "Haifa"); time.sleep(3); m = ui(); c = next((v for k, v in m.items() if k.startswith("Haifa, ")), None); shot("city"); check("cities are found", c is not None, list(m))
            if c: tap(c); time.sleep(2.5); check("the city is set and has a forecast", ((ctl("weather")["weather"] or {}).get("place") or {}).get("name") == "Haifa")
    finally:
        animations(True)


def part_today():
    ctl("settings", "set", "welcomed", "true"); ctl("layout", "set", data=EMPTY); rtl = "he" in adb("shell", "cmd", "locale", "get-app-locales", "com.bigbahar.slate", "--user", "0").split("[")[-1]
    ids = [ctl("widget-add", k, "--today", "--size", s)["id"] for k, s in (("clock", "S"), ("battery", "S"), ("calendar", "M"))]
    home(); home(); animations(False)
    left, right = (W // 5, H // 2), (W * 4 // 5, H // 2); a, b = (right, left) if rtl else (left, right)
    try:
        swipe(a, b); m = ui(); shot("today"); check("swiping past the first page opens Today View", named(m, "Clock widget") and "Add Widget" in m, list(m))
        q = named(m, "Clock widget")
        if q:
            hold(q); m = ui(); check("its widgets have a menu", "Move Down" in m and "Move Up" not in m and "Edit Home Screen" not in m, list(m)); tap(m["Move Down"]); check("and can be moved", [w["id"] for w in layout()["today"]] == [ids[1], ids[0], ids[2]], layout()["today"])
        swipe(b, a); check("swiping back closes it", named(ui(), "Clock widget") is None)
        swipe(a, b); adb("shell", "input", "keyevent", "BACK"); time.sleep(0.6); check("Back closes it", named(ui(), "Clock widget") is None)
        swipe(a, b); m = ui(); shot("again"); check("and it opens again", "Add Widget" in m, list(m)); tap(m["Add Widget"]); time.sleep(1); tap(ui()["Weather"]); tap(ui()["Add to Today View"]); time.sleep(0.8); check("the gallery adds to Today View", layout()["today"][-1]["widgets"][0]["kind"] == "weather", layout()["today"])
        home(); home(); bad_turns = []
        for i in range(6):
            swipe(a, b); on = "Add Widget" in ui(); swipe(b, a); off = "Add Widget" not in ui()
            if not (on and off): bad_turns.append((i, on, off))
        check("six swipes in and out all work", not bad_turns, bad_turns); swipe(a, b)
        home(); check("Home closes it", named(ui(), "Battery widget") is None)
    finally:
        animations(True)


def part_rotate():
    """The Dock works right after the tablet is turned, without anything else moving first."""
    def turn(n):
        adb("shell", f"settings put system accelerometer_rotation 0; settings put system user_rotation {n}")
        for _ in range(40):  # Android drops touches until the turn is over
            if f"mCurrentRotation=ROTATION_{90 * n}\n" in adb("shell", "dumpsys window displays | grep -o 'mCurrentRotation=[A-Z_0-9]*'").replace("\r", ""): break
            time.sleep(0.1)
    try:
        at = {}
        for n in (1, 0):
            turn(n); time.sleep(2.5); home(); at[n] = ui()["App Library"]
        tap(at[0]); check("the App Library button works before turning", "A to Z" in ui()); home()
        for n, wait in ((1, 1), (0, 1), (1, 2), (0, 2)):
            turn(n); time.sleep(wait); tap(at[n]); check(f"and {wait} s after turning to {'portrait' if n else 'landscape'}", "A to Z" in ui()); home()
    finally:
        turn(0)


def part_over():
    """The Dock inside other apps, and the places where it must not be. Never calls ui(): uiautomator makes Android stop every accessibility service."""
    def pull(): adb("shell", "input", "swipe", str(W // 2), str(H - bar - 5), str(W // 2), str(H - bar - 200), "250"); time.sleep(0.9)
    def shown():
        r = ctl("app-dock")
        if not r["allowed"]: raise SystemExit("the layer is not running, so this check would prove nothing")
        return r["open"]
    app = next(x["app"] for x in ctl("apps")["apps"] if x["label"] == "Settings")
    l = json.loads(EMPTY); l["dock"] = [app]; ctl("layout", "set", data=json.dumps(l))
    for k, v in (("welcomed", "true"), ("appDock", "true"), ("dockRecents", "false")): ctl("settings", "set", k, v)
    ctl("allow", "layer"); time.sleep(2)
    m = re.search(r"type=mandatorySystemGestures frame=\[0,(\d+)\]\[\d+,%d\]" % H, adb("shell", "dumpsys", "window", "displays")); bar = H - int(m[1]); dp = int(re.findall(r"density: (\d+)", adb("shell", "wm", "density"))[-1]) / 160
    try:
        home(); pull(); check("not on the home screen", not shown()); home()
        ctl("open", "Clock"); time.sleep(2); pull(); check("swiping up in an app shows the Dock", shown()); shot("over")
        tap((W // 2, H // 4)); time.sleep(0.4); check("a tap beside it closes it and the app stays", not shown() and "deskclock" in top(), top())
        pull(); was = shown(); adb("shell", "input", "keyevent", "BACK"); time.sleep(0.8); check("Back closes only the Dock", was and not shown() and "deskclock" in top(), top())
        pull(); was = shown(); tap((W // 2, int(H - 72 * dp))); time.sleep(1.5); check("an app in it opens", was and "settings" in top() and not shown(), top())
        ctl("open", "Clock"); time.sleep(1.5); pull(); was = shown(); adb("shell", "input", "keyevent", "POWER"); time.sleep(1.5); check("turning the screen off closes it", was and not shown())
        adb("shell", "input", "keyevent", "WAKEUP"); time.sleep(1); locked = "isKeyguardShowing=true" in adb("shell", "dumpsys window | grep isKeyguardShowing")
        if locked: pull(); check("not on the lock screen", not shown())
        else: print("skip not on the lock screen: this emulator has none")
        adb("shell", "wm", "dismiss-keyguard"); time.sleep(1); pull(); check("and it is back after unlocking", shown()); adb("shell", "input", "keyevent", "BACK"); time.sleep(0.6)
        adb("shell", "settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(3)
        adb("shell", "input", "swipe", str(H // 2), str(W - bar - 5), str(H // 2), str(W - bar - 200), "250"); time.sleep(0.9); check("it works after turning the tablet", shown()); adb("shell", "input", "keyevent", "BACK"); adb("shell", "settings put system user_rotation 0"); time.sleep(2.5)
        have = adb("shell", "pm", "list", "packages"); other = next((x for x in ("com.bigbahar.kiosklauncher", "com.google.android.apps.nexuslauncher", "com.android.launcher3") if x in have), None)
        if other:
            adb("shell", "cmd", "role", "add-role-holder", "android.app.role.HOME", other); time.sleep(1); pull(); check("not when another home app is in charge", not shown())
            adb("shell", "cmd", "role", "add-role-holder", "android.app.role.HOME", "com.bigbahar.slate"); time.sleep(1)
        else: print("skip another home app: none installed")
    finally:
        adb("shell", "settings put system user_rotation 0"); ctl("allow", "layer", "--remove")


try:
    for part in PARTS:
        globals()["part_" + part]()
finally:
    ctl("restore", "-", data=keep)
crash = adb("shell", "logcat", "-d", "-b", "crash")
check("no crash", "com.bigbahar.slate" not in crash, crash[-1500:])
sys.exit(bad > 0)
