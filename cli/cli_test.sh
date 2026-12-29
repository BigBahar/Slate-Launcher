#!/usr/bin/env bash
# Runs every slatectl command against a real Slate and puts the layout back afterwards.
#   cli/cli_test.sh emulator-5592
set -u; cd "$(dirname "$0")"; S=${1:?serial}; T=$(mktemp -d); bad=0; n=0
c() { ./slatectl "$@" -s "$S"; }
ok() { n=$((n+1)); local what=$1; shift; if "$@" >"$T/out" 2>"$T/err"; then :; else bad=$((bad+1)); echo "FAIL $what: $(head -c 300 "$T/err")"; fi; }
no() { n=$((n+1)); local what=$1; shift; if "$@" >"$T/out" 2>"$T/err" || [ ! -s "$T/err" ] || [ -s "$T/out" ]; then bad=$((bad+1)); echo "FAIL $what should fail with a message on stderr only"; fi; }
has() { n=$((n+1)); c layout get --json | python3 -c "import json,sys; l=json.load(sys.stdin); sys.exit(not ($2))" || { bad=$((bad+1)); echo "FAIL $1"; }; }
c backup "$T/keep.json" >/dev/null || exit 1
trap 'c restore "$T/keep.json" >/dev/null; rm -rf "$T"' EXIT
for k in $(./slatectl --help | grep -oE '^    [a-z-]+ ' ); do ok "$k --help" ./slatectl "$k" --help; grep -q Example "$T/out" || { bad=$((bad+1)); echo "FAIL $k --help has no example"; }; done
echo '{"items":{},"land":{},"port":{},"dock":[],"nextId":1}' > "$T/empty.json"
ok status c status --json; ok apps c apps --json; ok "layout set" c layout set "$T/empty.json"
ok place c place Maps 0 3 2; has "Maps at 3,2" "l['land'][next(iter(l['items']))]=={'page':0,'x':3,'y':2}"
ok "place Clock" c place Clock; ok move c move Maps 1 0 0; has "Maps on page 1" "l['land'][next(iter(l['items']))]['page']==1"
 ok folder-add c folder-add Maps Clock --name Tools; has folder "[i for i in l['items'].values() if i.get('name')=='Tools']"
ok folder-rename c folder-rename Tools Travel; has renamed "[i for i in l['items'].values() if i.get('name')=='Travel']"
ok "second app" c folder-add Clock Travel; ok folder-order c folder-order Travel Maps 0; ok folder-out c folder-out Travel Maps 0 2 2; has "a folder of one is an app again" "not [i for i in l['items'].values() if i['type']=='folder']"; ok close-gaps c close-gaps; has "no gap left" "sorted([p['page'],p['y'],p['x']] for p in l['land'].values())==[[0,0,0],[0,0,1]]"; ok dock-add c dock-add Maps --index 0; has "in the Dock" "len(l['dock'])==1"
ok dock-remove c dock-remove Maps; has "Dock empty" "not l['dock']"
ok "place Photos" c place Photos 2 0 0; ok page-move c page-move 2 0; ok page-hide c page-hide 1; ok "page-hide --show" c page-hide 1 --show; ok remove c remove Photos
ok library c library --json; ok search c search "12*(3+4)" --json; grep -q 84 "$T/out" || { bad=$((bad+1)); echo "FAIL sum"; }
for kv in look=dark tone=dark tintHue=120 tintSaturation=0.5 largeIcons=true dockRecents=false dockLibrary=false solidGlass=true appDock=false controlCenter=false statusBar=false newAppsHome=false autoUpdate=false; do
  ok "settings $kv" c settings set "${kv%=*}" "${kv#*=}"; c settings get --json | grep -q "\"${kv%=*}\"" || { bad=$((bad+1)); echo "FAIL ${kv%=*} not shown"; }; done
c layout set "$T/empty.json" >/dev/null; adb -s "$S" exec-out screencap -p > "$T/pic.png"
ok widgets c widgets --json; ok widget-add c widget-add clock 0 0 0; ok "widget-add battery" c widget-add battery 0 3 0; ok "widget-add --today" c widget-add clock --today; ok "today weather" c widget-add weather --today --size M
has "clock at 0,0" "l['land']['i1']=={'page':0,'x':0,'y':0} and l['items']['i1']['widgets'][0]['kind']=='clock'"; has "two in Today View" "len(l['today'])==2"
ok widget-size c widget-size battery L; has "battery is L" "l['items']['i2']['size']=='L'"; no "stack of two sizes" c widget-stack battery i1; c widget-size battery S >/dev/null
ok widget-stack c widget-stack battery i1; has stack "len(l['items'])==1 and len(l['items']['i1']['widgets'])==2"; ok stack-order c stack-order i1 battery 0; has "battery first" "l['items']['i1']['widgets'][0]['kind']=='battery'"
ok widget-unstack c widget-unstack i1 battery; has unstacked "len(l['items']['i1']['widgets'])==1"; ok today-move c today-move weather 0; has "weather first" "l['today'][0]['widgets'][0]['kind']=='weather'"; ok "remove from Today" c remove weather; has "one in Today View" "len(l['today'])==1"
ok "allow widgets" c allow widgets; ok "another app's widget" c widget-add Digital --size M; has "it is connected" "[w for i in l['items'].values() for w in i.get('widgets',[]) if w['kind'].startswith('android:') and w['androidId']]"
W=$(c layout get --json | python3 -c "import json,sys; l=json.load(sys.stdin); print([i for i,v in l['items'].items() for w in v.get('widgets',[]) if w['kind'].startswith('android:')][0])")
c layout get | sed -E 's/("androidId": )[1-9][0-9]*/\1987654/' > "$T/lost.json"; ok "a lost widget" c layout set "$T/lost.json"; ok "setup page" c widget-setup "$W" --json; sleep 2; adb -s "$S" shell dumpsys window | grep mCurrentFocus | grep -q DigitalAppWidgetConfig; ok "the setup page is in front" test $? = 0; adb -s "$S" shell input keyevent BACK; sleep 1
c remove "$W" >/dev/null; ok "a widget without setup" c widget-add "Calendar schedule" --size L; W=$(c layout get --json | python3 -c "import json,sys; l=json.load(sys.stdin); print([i for i,v in l['items'].items() for w in v.get('widgets',[]) if w['kind'].startswith('android:')][0])")
c layout get | sed -E 's/("androidId": )[1-9][0-9]*/\1987654/' > "$T/lost.json"; c layout set "$T/lost.json" >/dev/null; ok "connect again" c widget-setup "$W"; sleep 1; has "connected again" "[w for i in l['items'].values() for w in i.get('widgets',[]) if w['kind'].startswith('android:') and w['androidId'] not in (0,987654)]"; c remove "$W" >/dev/null; no "set up a Slate widget" c widget-setup clock
ok "Clock the app" c place Clock; ok "remove Clock takes the app" c remove Clock; has "the clock widget stays" "[w for i in l['items'].values() for w in i.get('widgets',[]) if w['kind']=='clock']"; ok "allow updates" c allow updates; ok "allow contacts" c allow contacts; ok "contacts off" c allow contacts --remove
no "unknown widget" c widget-add nothing; no "XL in Today View" c widget-add clock --today --size XL; no "place in Today View" c widget-add clock 0 0 0 --today; no "widget-size of an app" c widget-size Chrome L
ok "weather --city" c weather --city Haifa --json; grep -q Haifa "$T/out" || { bad=$((bad+1)); echo "FAIL city"; }; no "unknown city" c weather --city Qqzzxxyy; ok "weather off" c weather --city ""
ok "photos clear" c photos clear; ok "photos add" c photos add "$T/pic.png" "$T/pic.png" --json; ok "photos list" c photos list; grep -q "^2 " "$T/out" || { bad=$((bad+1)); echo "FAIL two pictures"; }; no "photo that is not one" c photos add "$T/empty.json"; c photos clear >/dev/null
ok "calendar off" c allow calendar --remove; no "calendar without permission" c calendar; ok "allow calendar" c allow calendar; ok calendar c calendar --json
ok "allow badges" c allow badges; adb -s "$S" shell "cmd notification post -t Hello clitest one" >/dev/null; sleep 1; ok badges c badges --json; grep -q com.android.shell "$T/out" || { bad=$((bad+1)); echo "FAIL no badge counted"; }
for kv in badges=false fahrenheit=true; do ok "settings $kv" c settings set "${kv%=*}" "${kv#*=}"; done; for w in today library search edit widgets settings home; do ok "go $w" c go $w; done; no "go nowhere" c go moon
ok "library --az" c library --az; ok shortcuts c shortcuts Clock --json; no "check-update from a dead address" c check-update --url http://127.0.0.1:9/x; c check-update --url "" >/dev/null 2>&1
ok "search shortcuts" c search alarm --json; grep -qi '"shortcuts": \[$' "$T/out" || { bad=$((bad+1)); echo "FAIL search finds no app shortcut"; }
top() { n=$((n+1)); sleep 2; adb -s "$S" shell "dumpsys activity activities 2>/dev/null | grep -m1 topResumed" | grep -qi "$1" || { bad=$((bad+1)); echo "FAIL $1 is not on screen"; }; }
c settings set appDock true >/dev/null; ok "allow layer" c allow layer; c go home >/dev/null; sleep 2; no "app-dock show at home" c app-dock show; c open Clock >/dev/null; sleep 2; ok "app-dock show" c app-dock show; ok app-dock c app-dock --json; grep -q '"open": true' "$T/out" || { bad=$((bad+1)); echo "FAIL the Dock is not open"; }
ok "app-dock hide" c app-dock hide
ok "allow brightness" c allow brightness; ok "allow quiet" c allow quiet; c settings set controlCenter true >/dev/null; ok "control-center show" c control-center show; ok control-center c control-center --json; grep -q '"open": true' "$T/out" || { bad=$((bad+1)); echo "FAIL Control Center is not open"; }; ok "control-center hide" c control-center hide; ok "control-center power" c control-center power; sleep 1; adb -s "$S" shell input keyevent BACK
ok "control volume" c control volume 40; ok "control brightness" c control brightness 60 --json; grep -qE '"level": (59|60|61)' "$T/out" || { bad=$((bad+1)); echo "FAIL brightness is not 60"; }; for v in on off; do ok "control rotation $v" c control rotation $v; ok "control quiet $v" c control quiet $v; done; ok "control media" c control media pause
ok "controls --set" c controls --set wifi:1x1,volume,dark --json; grep -q '"arranged": "wifi:1x1,volume:1x2,dark:1x1"' "$T/out" || { bad=$((bad+1)); echo "FAIL controls not arranged"; }; ok "controls --set default" c controls --set default; ok "control more" c control wifi more; top settings
c settings get --json | grep -q '"controls": "wifi:' || { bad=$((bad+1)); echo "FAIL controls are not saved as text"; }; for v in on off; do ok "control media $v" c control media $v; done; no "root without root" c settings set root true
no "unknown control" c control lamp on; no "bad level" c control volume 140; no "bad size" c controls --set wifi:9x9; no "a slider has no switch" c control volume on; ok "allow brightness --remove" c allow brightness --remove; ok "allow quiet --remove" c allow quiet --remove; no "brightness without permission" c control brightness 50
ok "allow layer --remove" c allow layer --remove; sleep 1; no "app-dock show without permission" c app-dock show; adb -s "$S" shell input keyevent HOME
ok home-app c home-app; ok open c open Settings; top settings; ok "open from another app" c open Clock; top clock; ok app-info c app-info Clock; top settings
ok open-setting c open-setting Bluetooth; ok "shortcuts --open" c shortcuts Clock --open "New timer"; top clock; ok web c web slate; ok "home-app --choose" c home-app --choose; adb -s "$S" shell input keyevent HOME
ok "backup to stdout" c backup; ok "restore from stdin" bash -c "./slatectl restore - -s $S < $T/keep.json"
no "unknown app" c open "No Such App"; no "bad setting" c settings set look purple; c remove Maps >/dev/null 2>&1; no "same place twice" bash -c "./slatectl place Clock -s $S >/dev/null 2>&1; ./slatectl place Clock -s $S"; no "bad number" c settings set tintHue lots
no "uninstall a system app" c uninstall Settings; no "unknown shortcut" c shortcuts Clock --open Nothing; no "missing picture" c wallpaper /nothing.jpg; no "missing file" c restore /nothing.json; no "hide the last page" c page-hide 7; no "rename an app" c folder-rename Clock X; no "unknown folder" c folder-rename Nothing X; no "bad layout" bash -c "echo '{oops' | ./slatectl layout set - -s $S"; no "no device" ./slatectl status -s nothing-1
echo "$((n-bad)) of $n ok"; exit $((bad>0))
