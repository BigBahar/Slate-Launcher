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
ok "second app" c folder-add Clock Travel; ok folder-order c folder-order Travel Maps 0; ok folder-out c folder-out Travel Maps 0 2 2; ok dock-add c dock-add Maps --index 0; has "in the Dock" "len(l['dock'])==1"
ok dock-remove c dock-remove Maps; has "Dock empty" "not l['dock']"
ok "place Photos" c place Photos 2 0 0; ok page-move c page-move 2 0; ok page-hide c page-hide 1; ok "page-hide --show" c page-hide 1 --show; ok remove c remove Photos
ok library c library --json; ok search c search "12*(3+4)" --json; grep -q 84 "$T/out" || { bad=$((bad+1)); echo "FAIL sum"; }
for kv in look=dark tone=dark tintHue=120 tintSaturation=0.5 largeIcons=true dockRecents=false dockLibrary=false solidGlass=true newAppsHome=false autoUpdate=false; do
  ok "settings $kv" c settings set "${kv%=*}" "${kv#*=}"; c settings get --json | grep -q "\"${kv%=*}\"" || { bad=$((bad+1)); echo "FAIL ${kv%=*} not shown"; }; done
ok "library --az" c library --az; ok shortcuts c shortcuts Clock --json; no "check-update from a dead address" c check-update --url http://127.0.0.1:9/x; c check-update --url "" >/dev/null 2>&1
ok "search shortcuts" c search alarm --json; grep -qi '"shortcuts": \[$' "$T/out" || { bad=$((bad+1)); echo "FAIL search finds no app shortcut"; }
top() { n=$((n+1)); sleep 2; adb -s "$S" shell "dumpsys activity activities 2>/dev/null | grep -m1 topResumed" | grep -qi "$1" || { bad=$((bad+1)); echo "FAIL $1 is not on screen"; }; }
ok home-app c home-app; ok open c open Settings; top settings; ok "open from another app" c open Clock; top clock; ok app-info c app-info Clock; top settings
ok open-setting c open-setting Bluetooth; ok "shortcuts --open" c shortcuts Clock --open "New timer"; top clock; ok web c web slate; ok "home-app --choose" c home-app --choose; adb -s "$S" shell input keyevent HOME
ok "backup to stdout" c backup; ok "restore from stdin" bash -c "./slatectl restore - -s $S < $T/keep.json"
no "unknown app" c open "No Such App"; no "bad setting" c settings set look purple; c remove Maps >/dev/null 2>&1; no "same place twice" bash -c "./slatectl place Clock -s $S >/dev/null 2>&1; ./slatectl place Clock -s $S"; no "bad number" c settings set tintHue lots
no "uninstall a system app" c uninstall Settings; no "unknown shortcut" c shortcuts Clock --open Nothing; no "missing picture" c wallpaper /nothing.jpg; no "missing file" c restore /nothing.json; no "hide the last page" c page-hide 7; no "rename an app" c folder-rename Clock X; no "unknown folder" c folder-rename Nothing X; no "bad layout" bash -c "echo '{oops' | ./slatectl layout set - -s $S"; no "no device" ./slatectl status -s nothing-1
echo "$((n-bad)) of $n ok"; exit $((bad>0))
