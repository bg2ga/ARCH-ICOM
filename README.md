# ARCH-ICOM 1.2.13

ARCH ICOM 远程控制客户端。

## 发布信息

- Git 分支：`main`
- Application ID：`cn.arch.arch705.basic`
- 当前版本：`1.2.13 / versionCode 25`
- 正式源码包 SHA-256：`03b7bc394e17f5f07924916e173f036205c6fc9a30dceb8fc3e4b97d24676e18`
- APK SHA-256：`2a444dd57a00c4e76562a3837c6d9fe83fe2c7685e7dac80f26651ff0a1b7d8f`

## 本版更新

- 恢复使用 ARCH-705 Basic 专用证书，修复更新包签名错误。
- 可直接覆盖升级使用基础版证书的旧版本。
- 保留异常会话释放、冷开机快速重试和实际 CI-V 机型自动校正。

## 构建

`./gradlew clean testDebugUnitTest lintDebug assembleRelease`

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-1.2.13.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。