#!/usr/bin/env bash
# Temporary: install the exact uploaded debug APK and check it on an emulator.
set -u
APP=com.spendza.app
RUNNER="$APP.test/androidx.test.runner.AndroidJUnitRunner"
FAILED=0
(cd dist && sha256sum -c SHA256.txt) || exit 1
adb logcat -c
adb install dist/Spendza-debug-backfix.apk || exit 1
echo "CHECK install ok"
adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15
if [ -n "$(adb shell pidof $APP | tr -d '\r')" ]; then echo "CHECK launch ok"; else echo "CHECK launch FAILED"; FAILED=1; fi
adb shell am force-stop $APP
adb install -t test/app-debug-androidTest.apk || exit 1
out=$(adb shell am instrument -w -e class $APP.EmulatorTest "$RUNNER" 2>&1 | tr -d '\r'); echo "$out"
echo "$out" | grep -q "^OK (7 tests)" && echo "CHECK EmulatorTest ok" || { echo "CHECK EmulatorTest FAILED"; FAILED=1; }
bash scripts/back-checks.sh || FAILED=1
if adb logcat -d | grep -A6 "FATAL EXCEPTION" | grep -q "$APP"; then echo "CHECK crash FOUND"; FAILED=1; else echo "CHECK no crash"; fi
exit $FAILED
