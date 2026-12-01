# ARCH-ICOM海能达 1.0.10-HYTERA

- 同步 ARCH ICOM高级版 3.0.15 的网关音频分片修复。
- 48 kHz 网关音频改为按 UDP 序列号和分片长度重组，不再依赖 12 ms 到达间隔。
- 修复连续多帧突发、网络抖动或短时乱序时音频一顿一顿的问题。
- 增加连续多帧、单包音频、缺片/乱序和双声道分片测试。
- PDC760 实体 PTT、灯控、顶屏和后台音频能力保持不变。
- 版本：1.0.10-HYTERA / versionCode 11

## 验证

- 96 Android Builder：`clean testDebugUnitTest lintDebug assembleRelease` 通过。
- 音频分片序列测试通过：连续 20 ms 帧突发、单包音频、缺片/乱序和 48 kHz 双声道分片。
- APK v2 签名、包名、版本、证书和禁止原生库检查通过。
- 本轮与高级版 3.0.15 同步网关音频修复，尚未执行真实无线链路听感验收。
