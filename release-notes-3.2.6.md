# ARCH ICOM高级版 3.2.6

## 自定义 PTT / Sonim XP8800 修复

- Sonim XP8800 的 PTT 键码为 Android KeyCode 228（KEYCODE_12）。
- 修复高级版无障碍配置缺少 flagRequestFilterKeyEvents / canRequestFilterKeyEvents 的问题。
- 移除厂商广播 PTT 仅限 Android SDK 37 的错误限制，恢复 Android 7 及以上支持。
- 增加 Sonim 静态广播接收：`com.sonim.intent.action.PTT_KEY_DOWN` / `PTT_KEY_UP`。
- 厂商广播动作可在后台响应，但仍受“后台实体键 PTT”和 15 秒丢松开保护约束。
- 厂商包名改为可选；留空时使用内置厂商动作白名单。
- 设置页增加 PTT/松开键码手动输入，捕获不到系统按键时可直接填写 228。
- 保留按住发射、点按切换、外置松开键和发射超时保护。

## 真机验收

- PDC/XP8800 系统“可编程按键”中把 PTT 键分配给 ARCH-ICOM。
- 首次测试建议关闭“按一下切换”，使用按住发射。
- 前台测试 KeyCode 228 的按下/松开。
- 开启“后台实体键 PTT”和“无障碍按键兼容”后测试息屏/后台。
- 测试内置 Sonim 广播路径时开启“厂商广播 PTT”，厂商包名先留空。
- 确认松开后停止发射，丢失松开事件时 15 秒内自动停发。
- 尚未在真机完成验收；编译窗口需补做单测、Lint、Release 和真机 PTT。