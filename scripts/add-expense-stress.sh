#!/usr/bin/env bash
# Temporary diagnostics for the add-expense form. Debug build only, no signing secrets.
set -u
ANIM=$1
APP=com.spendza.app
RUNNER="$APP.test/androidx.test.runner.AndroidJUnitRunner"
T=$APP.AddExpenseDiagTest
mkdir -p stress-logs
instrument() { adb shell am instrument -w "$@" "$RUNNER" 2>&1 | tr -d '\r'; }
if [ "$ANIM" = "on" ]; then SCALE=1; else SCALE=0; fi
for s in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $s $SCALE; done
adb install -t app/build/outputs/apk/debug/app-debug.apk >/dev/null || exit 1
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null || exit 1
adb logcat -G 16M
adb logcat -c
run() {
  adb shell am force-stop $APP
  out=$(instrument -e anim "$ANIM" -e class "$T#$1")
  echo "RUN $1 $(echo "$out" | grep -E '^OK \(|^Tests run' | head -1)"
  echo "$out" > "stress-logs/$1-$2.txt"
}
for n in 1 2 3 4 5; do for m in firstTapImmediate firstTapSettled firstTapRealTouch; do run $m $n; done; done
echo "=== RESULTS ==="
adb logcat -d -s STRESS:I | tee stress-logs/results.txt
