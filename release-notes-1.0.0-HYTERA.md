# ARCH-ICOM海能达版 1.0.0

- 独立应用：`cn.arch.icom.hytera`，可与普通 ARCH-ICOM 和 ARCH ICOM高级版并存。
- 基于 ARCH ICOM高级版功能代码，针对 Hytera PDC760 / Android 7.1.2（API 25）适配。
- 窄屏 600×1024 UI：VFO A/B 紧凑显示、频率完整可读、频谱头部双行布局。
- RF、PWR、SQL 与频谱锁定同一行，按钮只显示名称，点击后打开数值调整弹窗。
- 支持 PDC760 实体 PTT：海能达保留键码 90/91/92，以及 `com.hytera.ptt.event` 系统广播。
- 物理 PTT 按住发射、松开停发；默认启用前台实体 PTT，后台实体 PTT作为可选项。
