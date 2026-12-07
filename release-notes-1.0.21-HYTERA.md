# ARCH-ICOM海能达 1.0.21-HYTERA

## PDC680 / PDC690 屏幕与 PTT 适配

- 增加 PDC690、PTC690 识别，并兼容 `PDC680 A10`、`PDC690-V1` 等带后缀的 Build.MODEL。
- PDC680 主屏为 3.6 英寸 1280 × 720，PDC690 主屏为 4.0 英寸 800 × 480；两者不再误走普通手机的窄窗口整页缩放。
- 海能达机型固定 APP 字体比例，避免系统大字体导致控制页缩小或截断。
- 支持 PDC/DREAM 的 Android PTT KeyCode 284 和厂商键值 90。
- 增加 `com.dream.action.common_key_status`、`com.dream.action.common_physic_key_status`、`com.dream.side.key.action` 以及兼容 PTT 广播解析。
- 绑定 PDC/DREAM 管理服务后始终发送 `setRegisterStatus(true)`，满足 PDC690 实体 PTT 路由门禁。
- 保留 PDC760 原有 POC 回调、灯控、顶屏和录音规避逻辑。

## 验证边界

- 当前 Windows 未连接 PDC680/PDC690，本轮只能完成编译、单元测试、lint、签名和静态/广播解析验证。
- PDC680/PDC690 真机仍需验证主屏全屏、实体 PTT 按下/松开、后台 PTT、顶屏和接收灯。
