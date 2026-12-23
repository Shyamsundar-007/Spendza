#!/usr/bin/env bash
# Upgrade from main's build to this commit, then downgrade, comparing every database row.
set -eu
APP=com.spendza.app
dump() {
  adb shell am force-stop $APP
  rm -rf dbcopy; mkdir dbcopy
  for f in spendza.db spendza.db-wal spendza.db-shm; do adb exec-out run-as $APP cat databases/$f > dbcopy/$f 2>/dev/null || rm -f dbcopy/$f; done
  python3 -c "import sqlite3;print('\\n'.join(sorted(sqlite3.connect('dbcopy/spendza.db').iterdump())))" > "$1"
}
launch() {
  adb logcat -c
  adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15
  [ -n "$(adb shell pidof $APP | tr -d '\r')" ] || { echo "::error::app not running"; adb logcat -d | tail -60; exit 1; }
}
adb install -t old/app-debug.apk
adb install -t old/app-debug-androidTest.apk
adb shell am instrument -w -e class $APP.EmulatorTest $APP.test/androidx.test.runner.AndroidJUnitRunner | tee seed.txt
grep -q "^OK (" seed.txt
dump before.sql
echo "rows: $(grep -c '^INSERT' before.sql)"; [ "$(grep -c '^INSERT' before.sql)" -gt 10 ]
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
launch; dump upgraded.sql
diff before.sql upgraded.sql && echo "PASS: upgrade keeps every row"
if adb install -r -t old/app-debug.apk > dg.txt 2>&1; then echo "::error::Android allowed a downgrade"; exit 1; fi
grep -q VERSION_DOWNGRADE dg.txt && echo "PASS: Android refuses a normal downgrade"
adb install -r -d -t old/app-debug.apk
launch; dump downgraded.sql
diff before.sql downgraded.sql && echo "PASS: forced downgrade opens the same database unchanged"
