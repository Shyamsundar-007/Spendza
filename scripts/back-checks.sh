#!/usr/bin/env bash
# Back with the keyboard open, using the Back key and then the gesture. Expects the debug and test APKs installed.
set -u
APP=com.spendza.app
RUNNER="$APP.test/androidx.test.runner.AndroidJUnitRunner"
NAV=com.android.internal.systemui.navbar
FAILED=0
original=$(adb shell settings get secure navigation_mode | tr -d '\r')
for nav in buttons gesture; do
  if [ "$nav" = "gesture" ]; then overlay=gestural; mode=2; else overlay=threebutton; mode=0; fi
  # The gesture is not recognised on the tiny default CI screen, so that pass uses a phone-sized one.
  if [ "$nav" = "gesture" ]; then adb shell wm size 1080x2400; adb shell wm density 420; fi
  adb shell cmd overlay enable-exclusive --category $NAV.$overlay
  sleep 10
  actual=$(adb shell settings get secure navigation_mode | tr -d '\r')
  adb shell am force-stop $APP
  out=$(adb shell am instrument -w -e nav $nav -e class $APP.BackKeyboardTest "$RUNNER" 2>&1 | tr -d '\r')
  echo "$out"
  if [ "$actual" = "$mode" ] && echo "$out" | grep -q "^OK (3 tests)"; then echo "PASS: Back keeps the form ($nav)"
  else echo "::error::FAIL: Back with keyboard open ($nav, navigation_mode=$actual)"; FAILED=1; fi
done
adb shell wm size reset; adb shell wm density reset
if [ "$original" = "2" ]; then adb shell cmd overlay enable-exclusive --category $NAV.gestural
else adb shell cmd overlay enable-exclusive --category $NAV.threebutton; fi
sleep 5
exit $FAILED
