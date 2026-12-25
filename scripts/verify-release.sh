#!/usr/bin/env bash
# Verifies a signed release APK and AAB. Used by the Release workflow and by the throwaway-key self-test in CI.
# usage: verify-release.sh APK AAB CERT_SHA256 VERSION_CODE
set -euo pipefail
APK=$1 AAB=$2 VC=$4
want=$(echo "$3" | tr -d ':' | tr 'A-Z' 'a-z')
die() { echo "::error::$1"; exit 1; }
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
badging=$("$BT/aapt2" dump badging "$APK")
echo "$badging" | grep -E "^package:|^sdkVersion|^targetSdkVersion"
grep -q "name='com.spendza.app'" <<<"$badging" || die "wrong package id"
grep -q "versionCode='$VC'" <<<"$badging" || die "versionCode is not $VC"
grep -q "versionName='1.0.0'" <<<"$badging" || die "unexpected versionName"
grep -q "targetSdkVersion:'36'" <<<"$badging" || die "targetSdk is not 36"
if grep -q application-debuggable <<<"$badging"; then die "release is debuggable"; fi
perms=$("$BT/aapt2" dump permissions "$APK")
echo "$perms"
if grep -q "android.permission.INTERNET" <<<"$perms"; then die "INTERNET permission present"; fi
sig=$("$BT/apksigner" verify --verbose --print-certs "$APK")
grep -E "Verified using|certificate SHA-256" <<<"$sig"
got=$(grep -m1 "certificate SHA-256 digest" <<<"$sig" | sed 's/.*: *//' | tr 'A-Z' 'a-z')
[ "$got" = "$want" ] || die "APK is not signed with the expected key"
"$BT/zipalign" -c -P 16 4 "$APK" || die "APK is not 16 KB zip aligned"
jarsigner -verify "$AAB" | grep -q "jar verified" || die "AAB signature does not verify"
aab=$(keytool -printcert -jarfile "$AAB" | grep -m1 'SHA256:' | sed 's/.*SHA256: *//' | tr -d ':' | tr 'A-Z' 'a-z')
[ "$aab" = "$want" ] || die "AAB is not signed with the expected key"
python3 "$(dirname "$0")/check-release.py" "$APK" "$AAB"
echo "Release APK and AAB verified."
