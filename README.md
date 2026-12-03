# ARCH-ICOM 海能达版 1.0.20-HYTERA

ARCH ICOM 远程控制客户端。

## 发布信息

- Git 分支：`hytera`
- Application ID：`cn.arch.icom.hytera`
- 当前版本：`1.0.20-HYTERA / versionCode 21`
- 正式源码包 SHA-256：`a460e2d82ab4e9450245c2b1e157567a788ff958e743e3f854bc2c007f95c5ad`
- APK SHA-256：`6782fb3e7ab48222dccf99ffd2be897ca899a32efe47e8da14dd9ced08cdf438`

## 本版更新

- 新增按住发射/点按发射两种发射方式。
- 修复 IC-7300 官方 RS-BA1 网关第二次 PTT 没有音频。
- 停止发射时显式清除 TX 音频流和 PTT 状态。
- 频谱顶部功能改为单行紧凑布局。

## 构建

`./gradlew clean testDebugUnitTest lintDebug assembleRelease`

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-1.0.20-HYTERA.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。