#!/usr/bin/env bash
R=com.spendza.app.test/androidx.test.runner.AndroidJUnitRunner
adb install -t app/build/outputs/apk/debug/app-debug.apk
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class com.spendza.app.DbEncryptionTest $R
adb shell am instrument -w -e class com.spendza.app.EmulatorTest $R
adb shell am force-stop com.spendza.app
adb logcat -c
for i in 1 2 3 4 5 6; do adb shell am instrument -w -e phase locked -e class com.spendza.app.RecoveryScreenTest $R; done
adb shell am instrument -w -e class com.spendza.app.DbEncryptionTest $R
echo "--- key files"; adb shell run-as com.spendza.app ls -l no_backup databases
echo "--- log"; adb logcat -d | grep -E "ComposeTimeout|FATAL EXCEPTION|DbVault|TestRunner|ActivityTaskManager.*spendza|ANR in" | head -60
