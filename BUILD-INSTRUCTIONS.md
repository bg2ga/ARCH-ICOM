# ARCH-ICOM 1.1.0 构建说明

## 环境

- JDK 17
- Android SDK 37
- Android Build Tools 36.0.0
- Gradle 9.8.0

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
```

正式构建使用外部签名环境，签名密钥、密码和 `local.properties` 均不包含在仓库中。

发布脚本：`tools/build-arch705-basic-release.sh`。