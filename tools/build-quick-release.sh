#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
set -a
source <(tr -d '\r' < /private/android-sign.env)
set +a
export ANDROID_HOME=/work/android-sdk
export ANDROID_SDK_ROOT=/work/android-sdk
export GRADLE_USER_HOME=/work/gradle-home
export ANDROID_USER_HOME=/work/project/.android-home
cd /work/project
mkdir -p /artifacts
/opt/gradle-9.8.0/bin/gradle --no-daemon assembleRelease
APK=/artifacts/ARCH-ICOM-Advanced-3.0.0.apk
cp app/build/outputs/apk/release/app-release.apk "$APK"
BT=/work/android-sdk/build-tools/36.0.0
"$BT/apksigner" verify --verbose --print-certs "$APK" > /artifacts/ARCH-ICOM-Advanced-3.0.0-apksigner.txt
"$BT/aapt2" dump badging "$APK" > /artifacts/ARCH-ICOM-Advanced-3.0.0-badging.txt
"$BT/zipalign" -c -P 16 -v 4 "$APK" > /artifacts/ARCH-ICOM-Advanced-3.0.0-zipalign.txt
sha256sum "$APK" | tee /artifacts/ARCH-ICOM-Advanced-3.0.0-SHA256SUMS.txt