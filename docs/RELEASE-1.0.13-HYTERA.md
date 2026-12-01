# ARCH-ICOM海能达 1.0.13-HYTERA

- 修复 PDC760 控制页只显示在上半屏、底部大面积留黑的问题。
- PDC760 的 600×1024@320dpi 屏幕按 1:1 布局，不再触发通用小窗整页缩放。
- 保留 1.0.12 的 4G/5G 音频分片容错和网络重传修复。
- 版本：1.0.13-HYTERA / versionCode 14

## 验证

- 真机 PDC760：600×1024@320dpi，Android 7.1.2；此前宽度按 dp 计算为 300dp，触发 AppSurface 整页缩放。
- 已在 PDC760 真机确认旧版控制页只占屏幕上方约 70%。
- 本版按海能达平台保持 1:1 布局，保留 1.0.12 的 4G 音频分片容错与重传修复。
- 96 Android Builder：testDebugUnitTest、lintDebug、assembleRelease 通过，APK v2 签名和 zipalign 校验通过。
- APK SHA-256：`2fdfcbc2d151c960347f8c52fcecad7d76fd13e1db0f35736ecedf7d0fbc3453`。
