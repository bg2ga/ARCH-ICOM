# 构建说明

## 环境

- JDK 17
- Android SDK 34
- Android Build Tools 34.0.0
- Gradle Wrapper 9.8.0

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
```

输出目录：`app/build/outputs/apk/release/`。

## 签名

正式签名密钥不包含在仓库中。仅在本地提供 `keystore.properties` 或对应环境变量时启用正式签名。

不得提交 `*.jks`、`*.keystore`、`keystore.properties`、`local.properties`、APK、AAB 或构建缓存。