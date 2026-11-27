#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
set -a
source /private/arch705-basic-sign.env
set +a
IC705_KEYSTORE_PASSWORD=${IC705_KEYSTORE_PASSWORD//$'\r'/}
IC705_KEY_PASSWORD=${IC705_KEY_PASSWORD//$'\r'/}
export IC705_KEYSTORE_PASSWORD IC705_KEY_PASSWORD
export ANDROID_HOME=/work/android-sdk
export ANDROID_SDK_ROOT=/work/android-sdk
export GRADLE_USER_HOME=/work/gradle-home
export ANDROID_USER_HOME=/work/project/.android-home
cd /work/project
VERSION_NAME=$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts | head -1)
VERSION_CODE=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
test -n "$VERSION_NAME"
test -n "$VERSION_CODE"
python3 tools/check-external-ptt.py
mkdir -p "$ANDROID_USER_HOME" /artifacts
/opt/gradle-9.8.0/bin/gradle --no-daemon --stacktrace testDebugUnitTest lintDebug assembleRelease
APK=/artifacts/ARCH-ICOM-$VERSION_NAME-rc.apk
cp app/build/outputs/apk/release/app-release.apk "$APK"
BT=/work/android-sdk/build-tools/36.0.0
"$BT/apksigner" verify --verbose --print-certs "$APK" | tee /artifacts/ARCH-ICOM-$VERSION_NAME-rc-apksigner.txt
"$BT/aapt2" dump badging "$APK" | tee /artifacts/ARCH-ICOM-$VERSION_NAME-rc-badging.txt
"$BT/zipalign" -c -P 16 -v 4 "$APK" | tee /artifacts/ARCH-ICOM-$VERSION_NAME-rc-zipalign.txt
grep -Fq "versionCode='$VERSION_CODE' versionName='$VERSION_NAME'" /artifacts/ARCH-ICOM-$VERSION_NAME-rc-badging.txt
! grep -Fq "application-debuggable" /artifacts/ARCH-ICOM-$VERSION_NAME-rc-badging.txt
sha256sum "$APK" | tee /artifacts/ARCH-ICOM-$VERSION_NAME-rc-SHA256SUMS.txt
SOURCE_HASH="$(python3 tools/source_tree_hash.py)"
TEST_HASH="$(find app/build/test-results/testDebugUnitTest -name 'TEST-*.xml' -print0 | sort -z | xargs -0 sha256sum | sha256sum | cut -d' ' -f1)"
LINT_HASH="$(sha256sum app/build/reports/lint-results-debug.html | cut -d' ' -f1)"
SRC=/artifacts/ARCH-ICOM-source-$VERSION_NAME-rc.tar.gz
tar --exclude='.git' --exclude='build' --exclude='.gradle' -czf "$SRC" app/src app/build.gradle.kts gradle tools build.gradle.kts settings.gradle.kts gradle.properties build-118.sh README.md LICENSE THIRD_PARTY_NOTICES.md release-notes-$VERSION_NAME.md
SRC_HASH="$(sha256sum "$SRC" | cut -d' ' -f1)"
APK_HASH="$(sha256sum "$APK" | cut -d' ' -f1)"
cat > /artifacts/ARCH-ICOM-$VERSION_NAME-rc-build-manifest.json <<EOF
{"versionCode":$VERSION_CODE,"versionName":"$VERSION_NAME","package":"cn.arch.arch705.basic","apkSha256":"$APK_HASH","sourceTarSha256":"$SRC_HASH","sourceTreeSha256":"$SOURCE_HASH","unitTestReportSha256":"$TEST_HASH","lintReportSha256":"$LINT_HASH","gradle":"9.8.0","builtAt":"$(date -Iseconds)"}
EOF
printf 'SOURCE_HASH=%s\nAPK_HASH=%s\n' "$SOURCE_HASH" "$APK_HASH" | tee /artifacts/ARCH-ICOM-$VERSION_NAME-rc-build-verify.txt

