# ARCH-ICOM 1.1.7 构建说明

## 环境

- JDK 17
- Android SDK 37
- Android Build Tools 36.0.0
- Gradle 9.8.0

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
```

正式发布构建需要外部签名环境。仓库不包含 keystore、签名密码、`local.properties` 或 APK/AAB 文件。