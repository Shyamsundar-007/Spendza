#!/usr/bin/env bash
# Emulator checks run by CI (.github/workflows/emulator.yml). Every stage runs; the exit code is non-zero if any failed.
set -u
APP=com.spendza.app
RUNNER="$APP.test/androidx.test.runner.AndroidJUnitRunner"
DEBUG_APK=app/build/outputs/apk/debug/app-debug.apk
TEST_APK=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
REL_APK=app/build/outputs/apk/release/app-release.apk
FAILED=0
mkdir -p emulator-logs

fail() { echo "::error::FAIL: $1"; FAILED=1; }
pass() { echo "PASS: $1"; }

echo "Android SDK $(adb shell getprop ro.build.version.sdk | tr -d '\r'), $(adb shell getprop ro.product.model | tr -d '\r'), ABI $(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
adb logcat -c

if adb install -r -t "$DEBUG_APK" && adb install -r -t "$TEST_APK"; then pass "debug APK and test APK install"; else fail "APK install"; exit 1; fi

run_instrument() {
  local cls="$1" label="$2" out
  echo "::group::$label"
  out=$(adb shell am instrument -w -e class "$cls" "$RUNNER" 2>&1 | tr -d '\r')
  echo "$out"
  echo "::endgroup::"
  if echo "$out" | grep -q "^OK ("; then pass "$label"; else fail "$label"; fi
}

alarm_registered() { adb shell dumpsys alarm | tr -d '\r' | grep -Eq "Alarm\{[^}]*$APP"; }
check_alarm() {
  if alarm_registered; then pass "$1"; else
    fail "$1"; echo "--- dumpsys alarm lines mentioning the app ---"; adb shell dumpsys alarm | grep -n "$APP" | head -30
  fi
}

# The system permission dialog on a freshly booted emulator is timing-sensitive: allow one retry in a fresh process.
for attempt in 1 2; do
  echo "::group::System notification permission dialog (fresh install), attempt $attempt"
  out=$(adb shell am instrument -w -e class com.spendza.app.PermissionPromptTest "$RUNNER" 2>&1 | tr -d '\r')
  echo "$out"
  echo "::endgroup::"
  if echo "$out" | grep -q "^OK ("; then pass "System notification permission dialog (attempt $attempt)"; break; fi
  if [ "$attempt" = "2" ]; then fail "System notification permission dialog"; else adb shell am force-stop "$APP"; sleep 5; fi
done
run_instrument com.spendza.app.EmulatorTest "UI flows, form validation, notifications, backup/restore/CSV"
run_instrument com.spendza.app.CategoryFlowTest "Category Add tile: navigation, ordering, immediate refresh"
run_instrument com.spendza.app.HomeDashboardTest "Home dashboard: insight card, removed cards, section order, Analytics navigation parity"
run_instrument com.spendza.app.AssistantChatTest "Assistant chat: follow-ups, context across recreation, reset on clear"
run_instrument com.spendza.app.BackupDeviceTest "Backup formats on Android: older versions, encryption, rejected files"
run_instrument com.spendza.app.IconTest "Launcher icon: adaptive, opaque teal background, transparent foreground, no white tile"
run_instrument com.spendza.app.LockTest "App lock: lock screen, lock-out fallback, secure window flag"
adb shell locksettings set-pin 1234
out=$(adb shell am instrument -w -e pinSet true -e class com.spendza.app.LockContentTest "$RUNNER" 2>&1 | tr -d '\r')
echo "$out"
if echo "$out" | grep -q "^OK (2 tests)"; then pass "App lock hides all app content while locked"; else fail "App lock hides all app content while locked"; fi
adb shell rm -f '/sdcard/Download/spendza-backup*'
out=$(adb shell am instrument -w -e pinSet true -e class com.spendza.app.FilePickerLockTest "$RUNNER" 2>&1 | tr -d '\r')
echo "$out"
if echo "$out" | grep -q "^OK (1 test)"; then pass "Encrypted backup and restore through the file picker with app lock on"; else fail "File picker backup/restore with app lock"; fi

# Low memory: the system kills the backgrounded process while the lock is on.
lockstate() { adb shell am instrument -w -e lock "$1" -e class com.spendza.app.LockStateTest "$RUNNER" 2>&1 | tr -d '\r'; }
lockstate on | grep -q "^OK (" || fail "could not switch app lock on"
adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
adb shell input keyevent KEYCODE_HOME; sleep 2
old_pid=$(adb shell pidof "$APP" | tr -d '\r')
adb shell am send-trim-memory "$APP" COMPLETE >/dev/null 2>&1
adb shell am kill "$APP"; sleep 3
if [ -z "$(adb shell pidof "$APP" | tr -d '\r')" ]; then pass "background process $old_pid was killed"; else fail "process was not killed"; fi
adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
adb shell uiautomator dump /sdcard/locked.xml >/dev/null 2>&1
ui=$(adb shell cat /sdcard/locked.xml)
if [ -n "$ui" ] && ! echo "$ui" | grep -qE 'content-desc="(Settings|Add transaction)"'; then pass "after process death the app relaunches locked"; else fail "app content visible after process death with lock on"; fi
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell am force-stop "$APP"
lockstate off | grep -q "^OK (" || fail "could not switch app lock off"
adb shell locksettings clear --old 1234
check_alarm "daily reminder alarm is registered"

adb shell am force-stop "$APP"
run_instrument com.spendza.app.PersistenceTest "Data and settings persist after process restart"
check_alarm "reminder alarm registered after relaunch"

run_instrument com.spendza.app.StorageFailureTest "Full disk and encryption setup failures lose nothing"
run_instrument com.spendza.app.DbEncryptionTest "Database encryption: migration, large history, failures, missing key"
if [ "$(adb exec-out run-as $APP head -c 15 databases/spendza.db)" != "SQLite format 3" ]; then pass "database file on disk is encrypted"; else fail "database file is plaintext"; fi
adb shell am instrument -w -e phase kill -e class com.spendza.app.DbEncryptionTest "$RUNNER" 2>&1 | tr -d '\r'
out=$(adb shell am instrument -w -e phase verify -e class com.spendza.app.DbEncryptionTest "$RUNNER" 2>&1 | tr -d '\r')
echo "$out"
if echo "$out" | grep -q "^OK ("; then pass "process killed mid-encryption loses nothing"; else fail "data after interrupted encryption"; fi
adb shell am force-stop "$APP"
out=$(adb shell am instrument -w -e phase locked -e class com.spendza.app.RecoveryScreenTest "$RUNNER" 2>&1 | tr -d '\r')
echo "$out"
if echo "$out" | grep -q "^OK (1 test)"; then pass "unreadable database shows the recovery screen"; else fail "recovery screen"; fi

if bash scripts/back-checks.sh buttons; then pass "Back closes only the keyboard (Back key)"; else fail "Back with keyboard open"; fi

# Low memory: activities are destroyed as soon as they are left.
adb shell settings put global always_finish_activities 1
adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
for i in 1 2 3; do adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 4; done
adb shell uiautomator dump /sdcard/ui2.xml >/dev/null 2>&1
if adb shell cat /sdcard/ui2.xml | grep -q 'content-desc="Settings"'; then pass "survives repeated activity destruction"; else fail "app did not come back after activity destruction"; fi
adb shell settings put global always_finish_activities 0
adb shell am force-stop "$APP"

run_instrument com.spendza.app.LargeHistoryUiTest "100,000 transactions: restore, backup and every tab"
adb logcat -d -s SpendzaPerf

adb shell am instrument -w -e phase kill -e class com.spendza.app.InterruptedRestoreTest "$RUNNER" 2>&1 | tr -d '\r'
out=$(adb shell am instrument -w -e phase verify -e class com.spendza.app.InterruptedRestoreTest "$RUNNER" 2>&1 | tr -d '\r')
echo "$out"
if echo "$out" | grep -q "^OK ("; then pass "process killed mid-restore leaves the data unchanged"; else fail "data changed after interrupted restore"; fi

echo "::group::Reboot"
adb reboot
adb wait-for-device
for i in $(seq 1 100); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
  sleep 3
done
sleep 40
echo "::endgroup::"
check_alarm "reminder alarm re-registered by BootReceiver after reboot (app not opened)"

echo "::group::Minified release build smoke test"
if adb install -r "$REL_APK"; then
  adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 15
  if [ -n "$(adb shell pidof "$APP" | tr -d '\r')" ]; then pass "release build is running"; else fail "release build is not running"; fi
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  if adb shell cat /sdcard/ui.xml | grep -q 'content-desc="Settings"'; then pass "release build shows Home with persisted data"; else fail "release build did not reach Home"; fi
  if adb shell dumpsys package "$APP" | grep -q "DEBUGGABLE"; then fail "release build is flagged DEBUGGABLE"; else pass "release build is not debuggable"; fi
else
  fail "release APK install"
fi
echo "::endgroup::"

adb logcat -d > emulator-logs/logcat.txt
if grep -A6 "FATAL EXCEPTION" emulator-logs/logcat.txt | grep -q "$APP"; then
  fail "app crash found in logcat"; grep -B2 -A14 "FATAL EXCEPTION" emulator-logs/logcat.txt | head -80
else
  pass "no app crash in logcat"
fi
exit $FAILED
