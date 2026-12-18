#!/usr/bin/env bash
# End-to-end behaviour proof on a booted emulator, against the real Kairo Cloud model and the real Cairn browser
# (web search goes through the browser's bridge, exactly as on a phone). Usage: e2e-proof.sh <browser.apk> <kairo.apk>
# Each case types one message into a fresh chat (debug-only intent extra), screenshots the live activity while Kairo
# works, waits for the reply by polling Kairo's own chat store (no fixed sleeps), then saves the reply JSON and a shot.
set -uo pipefail
OUT=${OUT:-e2e}; PKG=app.kairo; ACT=$PKG/.MainActivity
mkdir -p "$OUT"
adb install -r "$1" && adb install -r "$2" || exit 1
adb shell settings put global hide_error_dialogs 1 || true
adb shell cmd uimode night no; adb shell settings put system font_scale 1.0
chats() { adb exec-out run-as $PKG cat files/kairo/chats.json 2>/dev/null; }
# replied <ask>: newest chat's last user message is <ask> and a reply came after it.
replied() { chats | python3 -c '
import sys, json
try: c = json.load(sys.stdin)[0]["m"]
except Exception: sys.exit(1)
u = [i for i, m in enumerate(c) if m["r"] == "user"]
sys.exit(0 if u and c[u[-1]]["t"] == sys.argv[1] and len(c) > u[-1] + 1 else 1)' "$2"; }

# Emulator boot noise ("Pixel Launcher isn't responding") can sit on top of Kairo: close it before any shot or tap.
dismiss() { local f; f=$(adb shell dumpsys window displays | tr -d '\r' | awk '/mCurrentFocus/ && !n {print; n=1}')
  case "$f" in *"Not Responding"*|*Application\ Error*) echo "Dismissing system dialog: $f"; adb shell input keyevent KEYCODE_BACK ;; esac; }
# on_screen <word>: the reply is drawn (store write and the frame can be one frame apart).
on_screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb exec-out cat /sdcard/ui.xml | grep -qF "$1"; }

ask() { # ask <name> <text> <timeout seconds>
  local name=$1 text=$2 end=$((SECONDS + $3)) n=0
  echo "== $name: $text"
  adb shell am start -n $ACT --es kairo.debug.name Pranshu --es kairo.debug.ask "$(printf %q "$text")" >/dev/null
  local t0=$SECONDS
  until replied x "$text"; do
    if [ $SECONDS -ge $end ]; then echo "TIMEOUT: $name"; adb exec-out screencap -p > "$OUT/$name-timeout.png"; return 1; fi
    # Live activity while Kairo works: keep up to 6 frames.
    dismiss
    [ $n -lt 6 ] && adb exec-out screencap -p > "$OUT/$name-live-$n.png" && n=$((n + 1))
    adb shell true
  done
  echo "$name: reply after $((SECONDS - t0)) s" | tee -a "$OUT/timing.txt"
  chats | python3 -c 'import sys,json; json.dump(json.load(sys.stdin)[0], open(sys.argv[1],"w"), ensure_ascii=False, indent=1)' "$OUT/$name.json"
  # A distinctive word from the reply's first line, then wait (up to 20 s) until the screen shows it.
  local w; w=$(python3 -c 'import sys,json,re; t=json.load(open(sys.argv[1]))["m"][-1]["t"]; l=next(x for x in t.splitlines() if x.strip()); ws=re.findall(r"[A-Za-z]{4,}", l); print(max(ws, key=len) if ws else "")' "$OUT/$name.json")
  local e2=$((SECONDS + 20)); dismiss; until [ -z "$w" ] || on_screen "$w"; do [ $SECONDS -ge $e2 ] && { echo "$name: reply word '$w' not seen on screen"; break; }; dismiss; done
  adb exec-out screencap -p > "$OUT/$name.png"
}

# tap <text>: tap the on-screen element with this exact text (UI Automator dump), e.g. a daily-time chip.
tap() { dismiss; adb shell uiautomator dump /sdcard/ui.xml >/dev/null && adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" &&
  python3 - "$1" "$OUT/ui.xml" <<'E' | { read -r x y && adb shell input tap "$x" "$y"; }
import sys, re
t, xml = sys.argv[1], open(sys.argv[2], encoding="utf-8").read()
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    if f'text="{t}"' in n or f'content-desc="{t}"' in n:
        a, b, c, d = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups()); print((a + c) // 2, (b + d) // 2); break
E
}

adb logcat -c
ask lang_english "Give me three tips to wake up early" 120
ask lang_hinglish "Mujhe subah jaldi uthne ke 3 tips do yaar" 120
ask brief "Daily brief bhejna" 90
# One tap on a daily-time chip must save that time (settings.json bh/bm) — no follow-up question.
if tap "08:00"; then
  end=$((SECONDS + 20)); until adb exec-out run-as $PKG cat files/kairo/settings.json | grep -q '"bh":8'; do [ $SECONDS -ge $end ] && break; adb shell true; done
  adb exec-out run-as $PKG cat files/kairo/settings.json > "$OUT/settings-after-tap.json"; adb exec-out screencap -p > "$OUT/brief-after-tap.png"
else echo "FAIL: the 08:00 chip was not found on screen" | tee "$OUT/tap-failed.txt"
fi
ask research "Rajasthan me PM Surya Ghar rooftop solar subsidy kitni milti hai aur apply kaise kare? Deep research karo" 420
ask file "Photosynthesis pe class 10 ke liye 1 page ke short notes ki PDF bana do" 240
# The file in the reply card must exist on disk: pull it and check the PDF header.
python3 - "$OUT/file.json" > "$OUT/file-path.txt" <<'E' || true
import sys, json
for m in json.load(open(sys.argv[1]))["m"]:
    for f in m.get("f", []): print(f["p"])
E
if [ -s "$OUT/file-path.txt" ]; then p=$(tail -1 "$OUT/file-path.txt"); rel=${p#*/app.kairo/}
  adb exec-out run-as $PKG cat "$rel" > "$OUT/made-file.pdf"; head -c 5 "$OUT/made-file.pdf" | tee "$OUT/made-file-header.txt"; echo; fi

adb logcat -d > "$OUT/logcat.txt"
python3 "$(dirname "$0")/e2e-summary.py" "$OUT" | tee "$OUT/summary.md"
grep -q "FATAL EXCEPTION.*$PKG\|Process: $PKG" "$OUT/logcat.txt" && { echo "Kairo crashed"; exit 1; }
exit 0
