# ARCH ICOM高级版 3.0.15

- 修复通过 ARCH ICOM Gateway 连接 IC-7300 时接收音频一顿一顿、周期性卡顿的问题。
- 网关 48 kHz 音频会被拆成 1364 + 556 字节两个 UDP 分片；旧逻辑依赖 12 ms 到达间隔判断帧边界，网络抖动或连续到达时会误丢整帧。
- 新逻辑按 UDP 传输序列号和分片长度重组音频，不再依赖到达时间。
- 增加连续多帧到达、分片丢失/乱序、单包音频和 48 kHz 双声道分片测试。
- 版本：3.0.15 / versionCode 56

## 验证

- 96 Android Builder：`clean testDebugUnitTest lintDebug assembleRelease` 通过。
- 新增音频分片序列测试通过：连续 20 ms 帧突发、单包音频、乱序/缺片恢复、48 kHz 双声道分片。
- APK v2 签名、包名、版本、证书及禁止原生库检查通过。
- 本轮修复针对 ARCH ICOM Gateway 48 kHz 分片音频路径；真实无线链路仍需手机现场复测。
