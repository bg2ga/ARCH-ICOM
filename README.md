# ARCH-ICOM 1.2.18

ARCH ICOM 远程控制客户端。

## 发布信息

- Git 分支：`main`
- Application ID：`cn.arch.arch705.basic`
- 当前版本：`1.2.18 / versionCode 30`
- 正式源码包 SHA-256：`02250896de025b91c8914a0a92ce479a46742323597cf6e7d810814f5f65a804`
- APK SHA-256：`3509d946f9c2e11bf324d273047ad440046060d643457a84cc215de5a8b6500e`

## 本版更新

- 新增按住发射/点按发射两种发射方式。
- 修复 IC-7300 官方 RS-BA1 网关第二句没有语音。
- 停止发射时显式清理 TX 流和 PTT 状态。
- 频谱顶部功能改为单行紧凑布局。

## 构建

`./gradlew clean testDebugUnitTest lintDebug assembleRelease`

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-1.2.18.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。