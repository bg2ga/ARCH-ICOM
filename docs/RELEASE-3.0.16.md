# ARCH ICOM高级版 3.0.16

- 修复移动网络下网关 48 kHz 音频因单个 UDP 分片序号跳变而整帧丢失的问题。
- 网关音频改为优先按载荷结构完成帧组装；序列号只辅助区分连续两片段与下一帧。
- 直接音频接收缓冲从约 100 ms 提高到约 200 ms，并每 80 ms 重发一次缺失分片请求。
- 保留现有 WiFi、4G、VPN 路由和自动重连逻辑。
- 版本：3.0.16 / versionCode 57

## 验证

- 96 Android Builder：testDebugUnitTest、lintDebug、assembleRelease 通过；APK v2 签名和 zipalign 回验通过。新增网关音频序号跳变容错测试、4G 分片重传与 200 ms 乱序缓冲逻辑。
- APK SHA-256：`daa9c0b4a3139e13911ce7a7f18351e5449a5052395fbd32ee508ca800770078`。
- 本轮尚未在手机 4G/5G 现场完成收发音频验收；用户安装后需测试冷启动、WiFi 切 4G、连续频谱和音频。
