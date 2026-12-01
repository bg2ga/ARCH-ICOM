# ARCH-ICOM 1.2.7

- 修复移动网络下网关 48 kHz 音频因单个 UDP 分片序号跳变而整帧丢失的问题。
- 网关音频改为优先按载荷结构完成帧组装；序列号只辅助区分连续两片段与下一帧。
- 直接音频接收缓冲从约 100 ms 提高到约 200 ms，并每 80 ms 重发一次缺失分片请求。
- 保留现有 WiFi、4G、VPN 路由和自动重连逻辑。
- 版本：1.2.7 / versionCode 19

## 验证

- 96 Android Builder：testDebugUnitTest、lintDebug、assembleRelease 通过；APK v2 签名和 zipalign 回验通过。同步高级版网关音频序号容错和移动网络重传逻辑。
- APK SHA-256：`0e2e753e584c3653da1cc7f50555d5d5e6aae775fbffcbbcbe7cc0e5add51d9b`。
- 本轮尚未在手机 4G/5G 现场完成收发音频验收；用户安装后需测试冷启动、WiFi 切 4G、连续频谱和音频。
