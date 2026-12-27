#!/usr/bin/env bash
# Upgrade from an earlier build to this commit, then reinstall, comparing every database row.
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
RUNNER=$APP.test/androidx.test.runner.AndroidJUnitRunner
# The new build encrypts the database, so rows are read through a readable copy made by the app's own key.
dump_encrypted() {
  adb shell am force-stop $APP
  if [ "$(adb exec-out run-as $APP head -c 15 databases/spendza.db)" = "SQLite format 3" ]; then echo "::error::database is not encrypted"; exit 1; fi
  adb shell am instrument -w -e export true -e class $APP.DbExportTest $RUNNER | tee export.txt
  grep -q "^OK (1 test)" export.txt
  rm -rf dbcopy; mkdir dbcopy
  adb exec-out run-as $APP cat files/export.db > dbcopy/spendza.db
  adb shell run-as $APP rm files/export.db
  python3 -c "import sqlite3;print('\\n'.join(sorted(sqlite3.connect('dbcopy/spendza.db').iterdump())))" > "$1"
}
adb install -t old/app-debug.apk
adb install -t old/app-debug-androidTest.apk
adb shell am instrument -w -e class $APP.EmulatorTest $APP.test/androidx.test.runner.AndroidJUnitRunner | tee seed.txt
grep -q "^OK (" seed.txt
RUNNER=$APP.test/androidx.test.runner.AndroidJUnitRunner
# Older bases are plain SQLite; a base that already encrypts is read through its own export test.
dump_any() {
  if [ "$(adb exec-out run-as $APP head -c 15 databases/spendza.db)" = "SQLite format 3" ]; then dump "$1"; else dump_encrypted "$1"; fi
}
dump_any before.sql
echo "rows: $(grep -c '^INSERT' before.sql)"; [ "$(grep -c '^INSERT' before.sql)" -gt 10 ]
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
launch; dump_encrypted upgraded.sql
diff before.sql upgraded.sql && echo "PASS: upgrade leaves the database encrypted and keeps every row"
# Builds from before encryption cannot read this database, so Android's downgrade refusal is what protects it.
if adb install -r -t old/app-debug.apk > dg.txt 2>&1; then echo "::error::Android allowed a downgrade"; exit 1; fi
grep -q VERSION_DOWNGRADE dg.txt && echo "PASS: Android refuses a normal downgrade"
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
launch; dump_encrypted again.sql
diff before.sql again.sql && echo "PASS: rows unchanged after reinstalling and restarting"
