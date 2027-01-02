#!/usr/bin/env bash
# Runs on the CI emulator: installs the APK, taps ▶ and watches the agent work on the real sites.
# Fails when the app crashes or the agent never opens a page. A slow or refusing site does not fail it.
#
# What it proves: the APK installs and starts on Android 15, the ▶ button is where a finger can reach it,
# the agent loads its site list, opens pages in the visible browser and survives about four minutes of work.
# What it does not prove: behaviour on a particular phone, or that a site will answer the same way tomorrow.
# It spends real calls of the free AI allocation (about 25 to 35 per run), so do not run it in a loop.
# Exit code 0 lets the workflow publish the APK; anything else keeps the previous release in place.
set -u
PKG=lab.emillion.job
OUT=/tmp/smoke; mkdir -p "$OUT"
adb() { timeout 60 "$(type -P adb)" "$@"; }          # no single command may hang the job
step() { echo "$(date -u +%T) $*" | tee -a "$OUT/progress.log"; }
trap 'step "exit code $?"' EXIT
step "emulator is up: $(adb shell getprop ro.build.version.release)"
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
adb install -r android-app/app/build/outputs/apk/debug/app-debug.apk || exit 1
step installed
adb shell settings put global hide_error_dialogs 1   # the emulator's own launcher may hang and cover our buttons
# Streamed from the start: "logcat -d" at the end hangs on this image.
command adb logcat -v time -s JOBAgent:V > "$OUT/agent.log" 2>/dev/null < /dev/null & LOG1=$!
command adb logcat -v time -b crash > "$OUT/crash.log" 2>/dev/null < /dev/null & LOG2=$!
command adb logcat -v time -s ActivityManager:I chromium:W cr_:W DEBUG:F libc:F lowmemorykiller:I AndroidRuntime:E > "$OUT/system.log" 2>/dev/null < /dev/null & LOG3=$!
command adb logcat -v time -b events -s am_proc_died:I am_kill:I am_crash:I am_anr:I > "$OUT/events.log" 2>/dev/null < /dev/null & LOG4=$!
adb shell am start -W -n "$PKG/.MainActivity"
step launched
sleep 15; shot 00-start
adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell input swipe 540 1900 540 500 300; sleep 3; shot 02-icon   # the icon among the apps
adb shell am start -n "$PKG/.MainActivity"; sleep 3
tap() { # by content description, so a moved button is noticed
  local xy=""
  for try in 1 2 3 4; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
    xy=$(python3 - "$OUT/ui.xml" "$1" <<'PY'
import re, sys
s = open(sys.argv[1], encoding='utf-8').read()
import xml.etree.ElementTree as ET
try:                    # our own buttons first: the page behind an open menu may carry the same words
    top = ET.fromstring(s[s.index('<hierarchy'):])
    for up in list(top.iter()):
        for n in list(up):
            if n.get('class') == 'android.webkit.WebView': up.remove(n)
    own = ET.tostring(top, encoding='unicode')
except (ValueError, SyntaxError): own = ''
want = '(?:content-desc|text)="' + re.escape(sys.argv[2]) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'
m = re.search(want, own, re.I) or re.search(want, s, re.I)
print((int(m[1]) + int(m[3])) // 2, (int(m[2]) + int(m[4])) // 2) if m else None
PY
)
    [ -n "$xy" ] && [ "$xy" != None ] && break
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1
    sleep 4
  done
  step "tap $1 at: $xy"
  [ -n "$xy" ] && [ "$xy" != None ] && adb shell input tap $xy
}
# The menu is longer than its window: seen from the top and, after a swipe, from the bottom. It ends scrolled back up.
menu_dump() {
  rm -f "$1" "$OUT/part1.xml" "$OUT/part2.xml"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/part1.xml" >/dev/null 2>&1
  adb shell input swipe 540 1700 540 700 400; sleep 2
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/part2.xml" >/dev/null 2>&1
  [ "${2:-}" = stay ] || { adb shell input swipe 540 700 540 1700 400; sleep 2; }
  cat "$OUT/part1.xml" "$OUT/part2.xml" > "$1" 2>/dev/null
}
# The emulator speaks English, so the app starts in English: not one Bulgarian word in the bar and the menu.
# Then the switch in the menu turns it to Bulgarian, and everything below looks for the Bulgarian texts.
ENGLISH=no
for try in 1 2 3; do
tap "Panel"; sleep 2
menu_dump "$OUT/english.xml" stay     # the language stands near the end
ENGLISH=$(python3 - "$OUT/english.xml" <<'PY'
import re, sys
try:
    s = open(sys.argv[1], encoding='utf-8').read()
    import xml.etree.ElementTree as ET
    def own(part):      # without the page itself: only our bar and menu
        top = ET.fromstring(part[part.index('<hierarchy'):])
        for up in list(top.iter()):
            for n in list(up):
                if n.get('class') == 'android.webkit.WebView': up.remove(n)
        return ET.tostring(top, encoding='unicode')
    s = ''.join(own(part) for part in s.split('<?xml') if '<hierarchy' in part)
except (OSError, SyntaxError): s = ''
texts = [t.replace('ИИ + ITSM', '') for t in re.findall(r'(?:text|content-desc)="([^"]+)"', s)]
left = [t for t in texts if re.search('[А-Яа-я]', t) and 'Език / Language' not in t and 'Натисни за' not in t]
names = ['Profiles', 'My CV', 'My AI', 'Rate the open job', 'Search everywhere', 'Results', 'Old manual tools']
print('ok' if not left and all(n in texts for n in names) else 'left %s texts %s' % (left, len(texts)))
PY
)
[ "$ENGLISH" = ok ] && break; tap "Panel"; sleep 3      # closed again, or never open: once more
done
step "English menu: $ENGLISH"
[ "$ENGLISH" = ok ] || { tap "Panel"; sleep 3; shot 03-menu; step "the menu cannot be read, the rest would only wait"; exit 1; }
shot 03-english
tap "Език / Language"; sleep 2; tap "Български"; sleep 6
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/bg.xml" >/dev/null 2>&1
grep -q "Търси навсякъде" "$OUT/bg.xml" || { shot 03-language; step "the language did not change, the rest would only wait"; exit 1; }
# The quick search: all sources, the page with the list, then the morning check by force.
tap "Търси навсякъде"
for i in $(seq 130); do sleep 6; grep -q "found done" "$OUT/agent.log" && break; done
step "quick search: $(grep -o "found: Източници.*" "$OUT/agent.log" | tail -1) / $(grep -o "found done.*" "$OUT/agent.log" | tail -1)"
sleep 4; shot 01
tap "Да, всяка сутрин"; sleep 3; tap "Allow"; sleep 3
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/found.xml" >/dev/null 2>&1
FOUND=no; grep -q "Последна проверка" "$OUT/found.xml" && grep -q "Отвори" "$OUT/found.xml" && FOUND=yes
step "quick results shown: $FOUND"
# "Not for me" asks why and offers the filters. Reported only: what stands on the first screen depends on the day's jobs.
for i in 1 2 3; do grep -q 'text="Не е за мен"' "$OUT/found.xml" && break; adb shell input swipe 540 1700 540 1200 400; sleep 2; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/found.xml" >/dev/null 2>&1; done
tap "Не е за мен"; sleep 2; shot 01-why
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/why.xml" >/dev/null 2>&1
step "reason asked: $(grep -c "Само тази обява" "$OUT/why.xml"), filters offered: $(grep -o 'text="[^"]*(−[0-9]*)"' "$OUT/why.xml" | wc -l)"
# A job list read from the screen while a finger scrolls, and the same list as a shared picture. Reported, not required: it needs our page on the web.
adb shell am start -n "$PKG/.MainActivity" -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://emillion-lab.github.io/JOB/smoke-list.html" >/dev/null 2>&1; sleep 12
tap "Четене на списъка"; sleep 3
for i in $(seq 12); do adb shell input swipe 540 1600 540 1000 500; sleep 2; done; shot 01-scan
tap "Четене на списъка"
sleep 2; adb shell input keyevent KEYCODE_HOME      # the person goes to another app: the work must go on (Android 15 cuts the network otherwise)
sleep 8; step "works in the background: $(adb shell dumpsys activity services $PKG 2>/dev/null | grep -c "isForeground=true")"
for i in $(seq 150); do sleep 3; grep -q "screen done" "$OUT/agent.log" && break; done
step "list read while scrolling (12 on the page): $(grep -o "screen done.*" "$OUT/agent.log" | head -1), without network: $(grep -c "UnknownHost\|Няма интернет" "$OUT/agent.log")"
CHROME=$(command -v google-chrome chromium chromium-browser | head -1)
timeout 60 "$CHROME" --headless=new --no-sandbox --hide-scrollbars --force-device-scale-factor=2.625 --window-size=411,2300 --screenshot="$OUT/list.png" "file://$PWD/docs/smoke-list.html" >/dev/null 2>&1
adb push "$OUT/list.png" /data/local/tmp/list.png >/dev/null 2>&1; adb shell run-as $PKG cp /data/local/tmp/list.png files/list.png
adb shell am start -n "$PKG/.MainActivity" -a android.intent.action.SEND -t image/png --eu android.intent.extra.STREAM "file:///data/data/$PKG/files/list.png" >/dev/null 2>&1
for i in $(seq 100); do sleep 3; [ "$(grep -c "screen done" "$OUT/agent.log")" -ge 2 ] && break; done
step "list read from a shared picture: $(grep -o "screen done.*" "$OUT/agent.log" | sed -n 2p)"; sleep 4
step "morning check: $(adb shell cmd jobscheduler run -f $PKG 700 2>&1 | tr -d "\r\n")"
for i in $(seq 80); do sleep 5; grep -q "daily check" "$OUT/agent.log" && break; done
step "morning check result: $(grep -o "daily check.*" "$OUT/agent.log" | tail -1)"
tap "Старт на ИИ агента"; sleep 3
tap "Скорост"; tap "Скорост"          # 3×: the AI reads in the background while pages go on
for i in $(seq -w 2 11); do sleep 9; shot "$i"; done
step "watched the first run at 3x: verdicts $(grep -c "verdict {" "$OUT/agent.log")"
adb shell echo yes >/dev/null 2>&1 || { step "the emulator died before the test could start"; exit 1; }
tap "Стоп"; sleep 3
tap "Резултати"
RESULTS=no; : > "$OUT/results.xml"
for i in 1 2 3 4 5 6; do         # only what stands on the screen is in the dump: a long first card hides the buttons, so look further down
  sleep 4; rm -f "$OUT/part.xml"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/part.xml" >/dev/null 2>&1
  cat "$OUT/part.xml" >> "$OUT/results.xml" 2>/dev/null
  grep -q "Какво намери ИИ" "$OUT/results.xml" && grep -q "Отвори обявата\|Отхвърлени" "$OUT/results.xml" && { RESULTS=yes; break; }
  [ "$i" -ge 2 ] && adb shell input swipe 540 1900 540 900 400
done
step "results page parts: title $(grep -c "Какво намери ИИ" "$OUT/results.xml"), open $(grep -c "Отвори обявата" "$OUT/results.xml"), rejected $(grep -c "Отхвърлени" "$OUT/results.xml"), texts $(grep -o 'text="[^"]' "$OUT/results.xml" | wc -l)"
# With the shared free allowance used up there is nothing to judge: then the page has to open and the agent has to say why.
[ "$RESULTS" = no ] && grep -q "Какво намери ИИ" "$OUT/results.xml" && grep -q "лимит за днес е изчерпан" "$OUT/agent.log" && RESULTS=yes && step "no free AI left today: verdicts NOT tested in this run"
step "results page shown: $RESULTS"
tap "Панел"; sleep 2
# Every button of the bar and of the menu is there and at least 48dp high: a finger must hit it.
MENU=no
for try in 1 2 3 4; do
menu_dump "$OUT/menu.xml"
MENU=$(python3 - "$OUT/menu.xml" "$(adb shell wm density | grep -o '[0-9]*' | tail -1)" <<'PY'
import re, sys
try:
    s = open(sys.argv[1], encoding='utf-8').read()
    import xml.etree.ElementTree as ET
    def own(part):      # without the page itself: only our bar and menu
        top = ET.fromstring(part[part.index('<hierarchy'):])
        for up in list(top.iter()):
            for n in list(up):
                if n.get('class') == 'android.webkit.WebView': up.remove(n)
        return ET.tostring(top, encoding='unicode')
    s = ''.join(own(part) for part in s.split('<?xml') if '<hierarchy' in part)
except (OSError, SyntaxError): s = ''
names = ['Профили', 'Моето CV', 'Моят ИИ', 'LinkedIn и други', 'Оцени отворената обява', 'Добави този сайт', 'Провери сайтовете', 'Workday', 'Настолен изглед', 'Език / Language', 'Стари ръчни инструменти', 'Търси навсякъде', 'Резултати', 'Старт на ИИ агента', 'Панел']
bad = [n for n in names if '"' + n + '"' not in s and not (n.startswith('Старт') and '"Продължи"' in s)]
window = re.search(r'class="android.widget.ScrollView"[^>]*bounds="\[\d+,(\d+)\]\[\d+,(\d+)\]"', s)
top, bottom = (int(window[1]), int(window[2])) if window else (0, 99999)
spans = {(int(a), int(b), int(x)) for x, a, b in re.findall(r'<node[^>]*clickable="true"[^>]*bounds="\[(\d+),(\d+)\]\[\d+,(\d+)\]"', s)}
spans = {(a, b, x) for a, b, x in spans if a != top and b != bottom}        # cut by the edge of the window
sizes = [round((b - a) * 160 / int(sys.argv[2])) for a, b, x in sorted(spans)][1:]   # the first is the status line, not a button
print('ok' if not bad and len(sizes) >= 9 and min(sizes) >= 48 else 'missing %s sizes %s' % (bad, sizes))
PY
)
[ "$MENU" = ok ] && break; sleep 4
done
step "menu buttons: $MENU"; shot 03-menu
tap "LinkedIn и други"; sleep 3; shot 03-sites
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/sites.xml" >/dev/null 2>&1
step "sites as buttons: $(grep -c "jobup.ch" "$OUT/sites.xml"), last list on top: $(grep -c "Последният прочетен списък" "$OUT/sites.xml")"
tap "jobup.ch"; sleep 2; shot 03-words; tap "Затвори"; sleep 2
tap "Профили"; sleep 2; tap "● ИИ + ITSM"; sleep 2; tap "Промени"; sleep 3
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/profile.xml" >/dev/null 2>&1
PROFILE=no; grep -q "Име на профила" "$OUT/profile.xml" && grep -q "Попълни от CV" "$OUT/profile.xml" && PROFILE=yes
step "profile editor shown: $PROFILE"
tap "Откажи"; sleep 2
tap "Моето CV"; sleep 2; tap "Затвори"; sleep 1
tap "Моят ИИ"; sleep 3               # the person's own key: the question opens and closes; no key is typed here
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ownkey.xml" >/dev/null 2>&1
OWNKEY=no; grep -q "API ключ" "$OUT/ownkey.xml" && grep -q "Чий е ключът" "$OUT/ownkey.xml" && grep -q "Провери и запази\|ПРОВЕРИ И ЗАПАЗИ" "$OUT/ownkey.xml" && OWNKEY=yes
step "own key screen shown: $OWNKEY"
tap "Затвори"; sleep 2
tap "Провери сайтовете"           # no AI calls: which of the sites really give advertisements
for i in $(seq 34); do sleep 6; grep -q "Работят .* сайта" "$OUT/agent.log" && break; done
step "sites checked: $(grep -o "Работят .* сайта" "$OUT/agent.log" | head -1)"
# The Workday round: opens search pages of employers one by one. A refusal by Workday must not fail the build,
# but the round has to end by itself or go from page to page: a round that hangs is our fault.
tap "Панел"; sleep 2; tap "Workday"
for i in $(seq 20); do sleep 6; [ "$(grep -c 'landed https://[^ ]*myworkday' "$OUT/agent.log")" -ge 3 ] && break; done
sleep 8; shot 12-workday; tap "Стоп"; sleep 3
WD_OPENED=$(grep -c 'landed https://[^ ]*myworkday' "$OUT/agent.log"); WD_REFUSED=$(grep -c 'skip [^ ]*myworkday' "$OUT/agent.log")
WORKDAY=no; [ $((WD_OPENED + WD_REFUSED)) -ge 3 ] && WORKDAY=yes
step "workday pages opened: $WD_OPENED, refused: $WD_REFUSED, goes on: $WORKDAY"
# Slow mobile network from here on: the agent must wait for the new page, never reread the old one.
step "slow network: $(adb emu network delay 2000:3000 | tr -d "\r\n") $(adb emu network speed umts | tr -d "\r\n")"
tap "Старт на ИИ агента"          # must go on with waiting jobs or new lists, not repeat the walked ones
for i in $(seq 5); do sleep 10; adb shell echo yes >/dev/null 2>&1 || { step "adb lost the emulator"; break; }; done
step "watched the agent"
kill $LOG3 $LOG4 2>/dev/null
kill $LOG1 $LOG2 2>/dev/null
tail -n 300 "$OUT/crash.log" | grep -q "Process: $PKG" && { echo "the app crashed"; grep -A12 "Process: $PKG" "$OUT/crash.log" | head -30; exit 1; }
step "devices: $(adb devices | tail -n +2 | tr "\n" " ") emulator processes: $(pgrep -c qemu) free on the runner: $(free -m | awk '/Mem/{print $7}') MB"
# The emulator itself sometimes dies on heavy pages (its process is gone, adb says offline). That says nothing
# about the app, so it passes if the app had already done its whole job by then: read, stop, results, restart.
if ! adb shell echo yes >/dev/null 2>&1; then
  READ=$(grep -c "verdict {" "$OUT/agent.log"); STARTS=$(grep -c "Зареждам сайтовете" "$OUT/agent.log")
  step "the emulator died; read $READ, starts $STARTS, results $RESULTS"
  grep -q "Process: $PKG" "$OUT/crash.log" && exit 1
  [ "$READ" -ge 3 ] && [ "$STARTS" -ge 2 ] && [ "$RESULTS" = yes ] && [ "$PROFILE" = yes ] && [ "$MENU" = ok ] && [ "$ENGLISH" = ok ] && exit 0
  exit 1
fi
[ "$RESULTS" = yes ] && [ "$PROFILE" = yes ] && [ "$FOUND" = yes ] && [ "$MENU" = ok ] && [ "$ENGLISH" = ok ] && [ "$OWNKEY" = yes ] || exit 1
[ "$WORKDAY" = yes ] || grep -q "лимит за днес е изчерпан" "$OUT/agent.log" || exit 1
grep -q "daily check: new" "$OUT/agent.log" || { echo "the morning check did not run"; exit 1; }
step "alive: $(adb shell echo yes 2>&1) pid: $(adb shell pidof "$PKG" 2>&1)"
adb shell pidof "$PKG" >/dev/null || { echo "the app is not running"; exit 1; }
echo "agent log lines: $(wc -l < "$OUT/agent.log")"
grep -q "Отварям\|лимит за днес е изчерпан" "$OUT/agent.log" || { echo "the agent opened nothing"; exit 1; }
