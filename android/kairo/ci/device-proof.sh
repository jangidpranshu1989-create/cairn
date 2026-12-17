#!/usr/bin/env bash
# Runs on a booted emulator (see .github/workflows/kairo-device.yml). Produces proof in $OUT:
# screenshots (light/dark at 100% and 130% font), cold-start time, frame stats and the crash buffer.
# Fails if Kairo crashes or is not in the foreground after launch. Waits by polling, never by fixed sleeps.
set -euo pipefail
OUT=${OUT:-proof}; PKG=app.kairo; ACT=$PKG/.MainActivity
mkdir -p "$OUT"
adb install -r "$1"
adb logcat -c

wait_for() { # wait_for <seconds> <command...>: poll until the command succeeds
  local end=$((SECONDS + $1)); shift
  until "$@"; do [ $SECONDS -ge $end ] && return 1; adb shell true; done
}
focused() { adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' | grep -q "$PKG"; }
drawn() { adb shell dumpsys gfxinfo $PKG | grep -qE 'Total frames rendered: [1-9]'; }

shot() { # shot <name> <night yes|no> <font scale>
  adb shell am force-stop $PKG
  adb shell cmd uimode night "$2"
  adb shell settings put system font_scale "$3"
  adb shell dumpsys gfxinfo $PKG reset >/dev/null || true
  adb shell am start -W -S -n $ACT | tee "$OUT/start-$1.txt"
  wait_for 30 focused
  wait_for 30 drawn
  adb exec-out screencap -p > "$OUT/$1.png"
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
