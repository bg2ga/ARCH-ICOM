#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
set -a
source /private/android-sign.env
set +a
IC705_KEYSTORE_PASSWORD=${IC705_KEYSTORE_PASSWORD//$'\r'/}
IC705_KEY_PASSWORD=${IC705_KEY_PASSWORD//$'\r'/}
export IC705_KEYSTORE_PASSWORD IC705_KEY_PASSWORD
export ANDROID_HOME=/work/android-sdk
export ANDROID_SDK_ROOT=/work/android-sdk
export GRADLE_USER_HOME=/work/gradle-home
export ANDROID_USER_HOME=/work/project/.android-home
cd /work/project
mkdir -p "$ANDROID_USER_HOME" /artifacts

VERSION_NAME=$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts | head -1)
VERSION_CODE=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
test -n "$VERSION_NAME"
test -n "$VERSION_CODE"
python3 tools/check-external-ptt.py

SOURCE_HASH="$(python3 tools/source_tree_hash.py)"
/opt/gradle-9.8.0/bin/gradle --no-daemon --stacktrace clean testDebugUnitTest lintDebug assembleRelease

APK="/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME.apk"
cp app/build/outputs/apk/release/app-release.apk "$APK"
BT=/work/android-sdk/build-tools/36.0.0
"$BT/apksigner" verify --verbose --print-certs "$APK" | tee "/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME-apksigner.txt"
"$BT/aapt2" dump badging "$APK" | tee "/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME-badging.txt"
"$BT/zipalign" -c -P 16 -v 4 "$APK" | tee "/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME-zipalign.txt"
grep -Fq "package: name='cn.arch.icom.hytera' versionCode='$VERSION_CODE' versionName='$VERSION_NAME'" "/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME-badging.txt"
! grep -Fq "application-debuggable" "/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME-badging.txt"
grep -Fq "Signer #1 certificate SHA-256 digest: f442665a4a9c89c36ba8027aaa85063e839932a2d5dd47e90d0d69c911d52a97" "/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME-apksigner.txt"
python3 - "$APK" <<'PY'
import os, sys, zipfile
apk = sys.argv[1]
with zipfile.ZipFile(apk) as z:
    names = z.namelist()
    forbidden = [n for n in names if any(x in n.lower() for x in ('dsd', 'mbelib', 'sndfile', 'libhamdigital', 'libhamrade', 'world.bin'))]
    if forbidden:
        print('FORBIDDEN=' + ','.join(forbidden))
        raise SystemExit(2)
    for abi in ('arm64-v8a', 'armeabi-v7a'):
        path = f'lib/{abi}/libarchts.so'
        if path not in names or not z.getinfo(path).file_size:
            raise SystemExit(f'Missing Tailscale library: {path}')
    notices = z.read('assets/TSNET_NOTICES.txt')
    if b'=== Go runtime ===' not in notices or b'=== tailscale.com@' not in notices:
        raise SystemExit('Incomplete Tailscale license notices')
print('APK_BYTES=' + str(os.path.getsize(apk)))
print('FORBIDDEN=NONE')
PY
(cd /artifacts && sha256sum "ARCH-ICOM-Hytera-$VERSION_NAME.apk") | tee "/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME-SHA256SUMS.txt"
TEST_HASH=$(find app/build/test-results/testDebugUnitTest -name 'TEST-*.xml' -print0 | sort -z | xargs -0 sha256sum | sha256sum | cut -d' ' -f1)
LINT_HASH=$(sha256sum app/build/reports/lint-results-debug.html | cut -d' ' -f1)
NOTES_HASH=$(sha256sum "release-notes-$VERSION_NAME.md" | cut -d' ' -f1)
SOURCE_TGZ="/artifacts/ARCH-ICOM-Hytera-source-$VERSION_NAME.tar.gz"
tar --exclude=build --exclude=app/build -czf "$SOURCE_TGZ" app/src app/build.gradle.kts gradle tools build.gradle.kts settings.gradle.kts gradle.properties README.md BUILD-INSTRUCTIONS.md docs/Hytera.md LICENSE THIRD_PARTY_NOTICES.md "release-notes-$VERSION_NAME.md" build-advanced.sh
SOURCE_TAR_HASH=$(sha256sum "$SOURCE_TGZ" | cut -d' ' -f1)
APK_HASH=$(sha256sum "$APK" | cut -d' ' -f1)
cat > "/artifacts/ARCH-ICOM-Hytera-$VERSION_NAME-build-manifest.json" <<EOF
{"versionCode":$VERSION_CODE,"versionName":"$VERSION_NAME","package":"cn.arch.icom.hytera","appName":"ARCH-ICOM海能达版","apkSha256":"$APK_HASH","certificateSha256":"f442665a4a9c89c36ba8027aaa85063e839932a2d5dd47e90d0d69c911d52a97","sourceTreeSha256":"$SOURCE_HASH","sourceTarSha256":"$SOURCE_TAR_HASH","unitTestReportSha256":"$TEST_HASH","lintReportSha256":"$LINT_HASH","releaseNotesSha256":"$NOTES_HASH","gradle":"9.8.0","builtAt":"$(date -Iseconds)"}
EOF
