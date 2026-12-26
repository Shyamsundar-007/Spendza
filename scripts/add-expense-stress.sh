#!/usr/bin/env bash
# Temporary stress run for the add-expense form. Debug build only, no signing secrets.
set -u
ANIM=$1
APP=com.spendza.app
RUNNER="$APP.test/androidx.test.runner.AndroidJUnitRunner"
FAILED=0
mkdir -p stress-logs

install_fresh() {
  adb uninstall "$APP.test" >/dev/null 2>&1
  adb uninstall "$APP" >/dev/null 2>&1
  adb install -t app/build/outputs/apk/debug/app-debug.apk >/dev/null || exit 1
  adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null || exit 1
}
instrument() { adb shell am instrument -w "$@" "$RUNNER" 2>&1 | tr -d '\r'; }

if [ "$ANIM" = "on" ]; then SCALE=1; else SCALE=0; fi
for s in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global $s $SCALE
  echo "SETTING $s=$(adb shell settings get global $s | tr -d '\r')"
done
adb logcat -G 16M
adb logcat -c

echo "=== STRESS (anim $ANIM) ==="
install_fresh
adb shell settings put secure show_ime_with_hard_keyboard 1
out=$(instrument -e anim "$ANIM" -e class $APP.AddExpenseStressTest)
echo "$out" | tee stress-logs/stress.txt
echo "$out" | grep -q "^OK (" || FAILED=1
adb shell am force-stop $APP
out=$(instrument -e class $APP.AddExpenseStressVerifyTest)
echo "$out" | tee stress-logs/verify.txt
echo "$out" | grep -q "^OK (" || FAILED=1
adb logcat -d -s STRESS:I | tee stress-logs/stress-results.txt
adb shell settings put secure show_ime_with_hard_keyboard 0

echo "=== EmulatorTest class x15, fresh install each ==="
CLASS_OK=0; CLASS_BAD=0; PERSIST_OK=0; PERSIST_BAD=0
for i in $(seq 1 15); do
  install_fresh
  adb logcat -c
  out=$(instrument -e class $APP.EmulatorTest)
  if echo "$out" | grep -q "^OK (7 tests)"; then CLASS_OK=$((CLASS_OK+1)); echo "CLASSRUN $i OK"
  else
    CLASS_BAD=$((CLASS_BAD+1)); FAILED=1; echo "CLASSRUN $i FAILED"; echo "$out"
    adb logcat -d > stress-logs/class-$i-logcat.txt
  fi
  adb shell am force-stop $APP
  out=$(instrument -e mode t3 -e class $APP.AddExpenseStressVerifyTest)
  if echo "$out" | grep -q "^OK ("; then PERSIST_OK=$((PERSIST_OK+1)); else PERSIST_BAD=$((PERSIST_BAD+1)); FAILED=1; echo "PERSIST $i FAILED"; echo "$out"; fi
done
echo "SUMMARY classRunsPassed=$CLASS_OK classRunsFailed=$CLASS_BAD t3PersistPassed=$PERSIST_OK t3PersistFailed=$PERSIST_BAD"
echo "=== STRESS RESULTS (repeated for the job log) ==="
cat stress-logs/stress-results.txt
exit $FAILED
