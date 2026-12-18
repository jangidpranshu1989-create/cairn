#!/usr/bin/env bash
# Runs on a booted emulator (see .github/workflows/kairo-device.yml). Produces proof in $OUT:
# screenshots (light/dark at 100% and 130% font), cold-start time, frame stats and the crash buffer.
# Fails if Kairo crashes or is not in the foreground after launch. Waits by polling, never by fixed sleeps.
set -euo pipefail
OUT=${OUT:-proof}; PKG=app.kairo; ACT=$PKG/.MainActivity
mkdir -p "$OUT"; BAD=0
adb install -r "$1"
adb logcat -c
# Emulator boot noise (e.g. "Pixel Launcher isn't responding") must not cover the app.
adb shell settings put global hide_error_dialogs 1 || true

wait_for() { # wait_for <seconds> <command...>: poll until the command succeeds
  local end=$((SECONDS + $1)); shift
  until "$@"; do [ $SECONDS -ge $end ] && return 1; adb shell true; done
}
# Kairo must own the focused window (not just be the focused app): a system dialog on top would spoil the shot.
# Read "displays" only: plain `dumpsys window` starts with a stale "LAST ANR" snapshot of an older focus.
focused() {
  local f; f=$(adb shell dumpsys window displays | tr -d '\r' | awk '/mCurrentFocus/ && !n {print; n=1}')
  echo "$(date +%T) $f" >> "$OUT/focus-log.txt"
  case "$f" in
    *"$PKG"*) return 0 ;;
    *"Not Responding"*|*Application\ Error*) echo "Dismissing system dialog: $f"; adb shell input keyevent KEYCODE_BACK; return 1 ;;
    *) return 1 ;;
  esac
}
drawn() { adb shell dumpsys gfxinfo $PKG | grep -qE 'Total frames rendered: [1-9]'; }
# The window's system bar appearance as WindowManager sees it (dark icons = APPEARANCE_LIGHT_STATUS_BARS).
appearance() { adb shell dumpsys window windows | tr -d '\r' | awk -v p="$PKG" '/^  Window #/{w=($0 ~ p)} w'; }
light_icons() { appearance | grep -qiE 'LIGHT_STATUS_BAR'; }

shot() { # shot <name> <night yes|no> <font scale>
  adb shell am force-stop $PKG
  adb shell cmd uimode night "$2"
  adb shell settings put system font_scale "$3"
  adb shell dumpsys gfxinfo $PKG reset >/dev/null || true
  adb shell am start -W -S -n $ACT | tee "$OUT/start-$1.txt"
  if ! wait_for 30 focused; then echo "FAIL: $1 Kairo never got window focus. Last focus values:"; tail -5 "$OUT/focus-log.txt"
    adb shell dumpsys window > "$OUT/window-$1.txt"; adb exec-out screencap -p > "$OUT/$1-nofocus.png"; exit 1; fi
  wait_for 30 drawn
  # Light theme must ask for dark status bar icons; wait for WindowManager to have it, then the screenshot shows it.
  if [ "$2" = no ] && ! wait_for 15 light_icons; then appearance > "$OUT/appearance-$1.txt"; echo "FAIL: $1 has light status bar icons on a light background"; BAD=1; fi
  appearance > "$OUT/appearance-$1.txt"
  adb shell dumpsys window windows > "$OUT/window-$1.txt"
  adb exec-out screencap -p > "$OUT/$1.png"
  if [ "$2" = no ]; then
    # What the user sees: are the status bar icons actually dark? Poll real pixels (SystemUI tints icons after the
    # launch transition), up to 10 s. Records the darkest status bar pixel and how long it took.
    local t0=$SECONDS ok=0
    while [ $((SECONDS - t0)) -lt 10 ]; do
      adb exec-out screencap -p > "$OUT/$1-statusbar.png"
      if python3 -c "import sys; from PIL import Image; i=Image.open(sys.argv[1]).convert('L'); w=i.width; m=min(i.crop((0,0,w,int(w*0.11))).getdata()); print('darkest status bar pixel', m); sys.exit(0 if m < 110 else 1)" "$OUT/$1-statusbar.png" >> "$OUT/statusbar-$1.txt"; then ok=1; break; fi
    done
    echo "$1: dark status bar icons on screen: $([ $ok = 1 ] && echo "yes after $((SECONDS - t0)) s" || echo NO)" | tee -a "$OUT/statusbar-$1.txt"
    [ $ok = 1 ] || BAD=1
  fi
  adb shell dumpsys gfxinfo $PKG > "$OUT/gfxinfo-$1.txt"
}

shot light-100 no 1.0
shot dark-100 yes 1.0
shot light-130 no 1.3
shot dark-130 yes 1.3

adb logcat -d -b crash > "$OUT/crash-buffer.txt" || true
adb logcat -d > "$OUT/logcat.txt"
{
  echo "## Kairo device proof"
  for f in "$OUT"/start-*.txt; do echo "- $(basename "$f" .txt): $(grep -E 'TotalTime' "$f" | tr -d '\r')"; done
  for f in "$OUT"/gfxinfo-*.txt; do echo "- $(basename "$f" .txt): $(grep -E 'Total frames rendered|Janky frames' "$f" | tr -d '\r' | paste -sd ' ')"; done
} | tee "$OUT/summary.md"
if grep -q "$PKG" "$OUT/crash-buffer.txt" || grep -q "FATAL EXCEPTION.*$PKG\|Process: $PKG" "$OUT/logcat.txt"; then
  echo "Kairo crashed on the emulator:"; grep -A20 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -60; exit 1
fi
echo "No Kairo crash in logcat."
[ "$BAD" = 0 ] || exit 1
