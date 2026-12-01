# ARCH ICOM高级版 3.0.16

ARCH ICOM 远程控制客户端。本版针对移动网络的 UDP 音频分片、乱序和重传逻辑进行了修复。

## 发布信息

- Git 分支：`advanced`
- Application ID：`cn.arch.ic705remote`
- 当前版本：`3.0.16 / versionCode 57`
- 正式源码包 SHA-256：`79636ac575d0437bed113556cb2315005786208ce828d9ca7373d2b0adc36062`
- APK SHA-256：`daa9c0b4a3139e13911ce7a7f18351e5449a5052395fbd32ee508ca800770078`

## 本版更新

- 修复移动网络下网关 48 kHz 音频因单个 UDP 分片序号跳变而整帧丢失。
- 网关音频优先按载荷结构完成帧组装，序列号只辅助区分相邻分片和下一帧。
- 直接音频接收缓冲从约 100 ms 提高到约 200 ms。
- 缺失分片请求每 80 ms 重发一次，提高 4G/5G 抖动和丢包下的恢复概率。
- 海能达版同时修复 PDC760 控制页只显示上半屏的问题。

## 构建

`./gradlew clean testDebugUnitTest lintDebug assembleRelease`

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-3.0.16.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。