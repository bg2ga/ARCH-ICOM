# ARCH-ICOM 海能达版构建说明

## 环境

- JDK 17
- Android SDK 37
- Android Build Tools 36.0.0
- Gradle 9.8.0

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
```

正式签名密钥不包含在仓库中。发布脚本 `build-advanced.sh` 从构建服务器的外部签名环境读取凭据。