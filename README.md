# ARCH-ICOM 海能达版 1.0.18-HYTERA

ARCH ICOM 远程控制客户端。

## 发布信息

- Git 分支：`hytera`
- Application ID：`cn.arch.icom.hytera`
- 当前版本：`1.0.18-HYTERA / versionCode 19`
- 正式源码包 SHA-256：`ae91d2e1c0944ee002bb4179a1d2fcad12a3c77f918453303f56743d5207bb11`
- APK SHA-256：`a1a29532b0cbbdd71b0f2440b4869110249bc99ae09bd40cf4fbe82fd4a2272d`

## 本版更新

- 连接前释放上次异常会话。
- 本地电台刚开机时保持快速重试。
- 按实际 CI-V 地址自动校正机型和直连/网关路径。
- 保留 PDC760 外置 PTT、灯控、后台音频和顶屏适配。

## 构建

`./gradlew clean testDebugUnitTest lintDebug assembleRelease`

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-1.0.18-HYTERA.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。