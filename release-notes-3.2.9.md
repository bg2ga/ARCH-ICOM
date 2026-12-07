# ARCH-ICOM高级版 3.2.9

## 蓝牙/外接设备发射兼容性

- 麦克风从固定 12 kHz 单档改为优先 48 kHz 采集（MIC、CAMCORDER、VOICE_RECOGNITION、VOICE_COMMUNICATION），再降采样到 ICOM 12 kHz PCM16。
- 保留 16 kHz/12 kHz 兜底，兼容不支持 48 kHz 的手机和音频路由。
- 只拦截真正的电话通话模式 `MODE_IN_CALL`；允许蓝牙控制盒/外部 PTT 常用的 `MODE_IN_COMMUNICATION`。
- 发射 CI-V PTT 和 ICOM 12 kHz 20 ms 音频包格式保持不变。
- 增加 48k→12k 降采样单元测试。

## 验证边界

- 需要现场蓝牙功放控制盒、手机和 IC-705 复测发射功率和调制。

## IC-7300 网关软关机

- 基础版和高级版控制页始终显示电源按钮；连接 IC-7300 RS-BA1/USB 网关时也可以执行软关机。
- 关机前必须经过二次确认；只有用户明确点击“关机”才会发送 CI-V `18 00`。
- 退出软件、断线、后台运行和自动重连不会发送软关机指令。
