# ARCH-ICOM 1.2.7

ARCH ICOM 远程控制客户端。本版针对移动网络的 UDP 音频分片、乱序和重传逻辑进行了修复。

## 发布信息

- Git 分支：`main`
- Application ID：`cn.arch.arch705.basic`
- 当前版本：`1.2.7 / versionCode 19`
- 正式源码包 SHA-256：`541c9c8ed471928a97c78602bc1165b3a663e0c63ea9bd253bab218adf9b1896`
- APK SHA-256：`0e2e753e584c3653da1cc7f50555d5d5e6aae775fbffcbbcbe7cc0e5add51d9b`

## 本版更新

- 修复移动网络下网关 48 kHz 音频因单个 UDP 分片序号跳变而整帧丢失。
- 网关音频优先按载荷结构完成帧组装，序列号只辅助区分相邻分片和下一帧。
- 直接音频接收缓冲从约 100 ms 提高到约 200 ms。
- 缺失分片请求每 80 ms 重发一次，提高 4G/5G 抖动和丢包下的恢复概率。
- 海能达版同时修复 PDC760 控制页只显示上半屏的问题。

## 构建

`./gradlew clean testDebugUnitTest lintDebug assembleRelease`

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-1.2.7.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。