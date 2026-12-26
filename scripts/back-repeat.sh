#!/usr/bin/env bash
# Temporary: repeat BackKeyboardTest and capture the system Back log for every failure.
set -u
APP=com.spendza.app
RUNNER="$APP.test/androidx.test.runner.AndroidJUnitRunner"
adb install -t app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb logcat -G 16M
sleep 30
OK=0; BAD=0
for i in $(seq 1 40); do
  adb shell am force-stop $APP
  adb logcat -c
  out=$(adb shell am instrument -w -e nav buttons -e class $APP.BackKeyboardTest "$RUNNER" 2>&1 | tr -d '\r')
  if echo "$out" | grep -q "^OK (3 tests)"; then OK=$((OK+1)); else
    BAD=$((BAD+1)); echo "REPEAT $i FAILED"; echo "$out" | grep -E "^Error in|AssertionError|BackKeyboardTest.kt" | head -8
    adb logcat -d -v time | grep -E "TestRunner|CoreBackPreview|OnBackInvoked|WindowOnBackDispatcher|ImeBack|BackNavigation|ImeTracker|InputMethodManager|KeyEvent|KEYCODE_BACK" | tail -150 | sed 's/^/LOG /'
  fi
done
echo "REPEAT-SUMMARY passed=$OK failed=$BAD"
[ $BAD -eq 0 ]
