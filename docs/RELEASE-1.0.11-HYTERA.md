# ARCH-ICOM海能达 1.0.11-HYTERA

- 修复 PDC760 冷启动后首次登录困难、需要等待较长时间的问题。
- 移除“强制等待 Wi-Fi 最多 10 秒”的逻辑，网络不可用时立即回退到默认网络或 4G。
- 网络路由恢复为与基础版一致：本地电台优先 Wi-Fi，远程序列使用系统默认网络，VPN 使用 VPN 网络；同时保留 4G 回调支持。
- 修正默认网络分支错误优先选择 4G、忽略当前默认网络的问题。
- 版本：1.0.11-HYTERA / versionCode 12

## 验证

- 96 Android Builder：`clean testDebugUnitTest lintDebug assembleRelease` 全部通过。
- 新增并更新网络路由测试：本地电台优先 WiFi，远端使用默认网络，无 WiFi 时立即回退默认网络/4G，VPN 使用 VPN。
- APK v2 签名、zipalign、包名、版本号和海能达证书校验通过。
- APK 权限确认包含 `WAKE_LOCK`、`ACCESS_WIFI_STATE`、`CHANGE_NETWORK_STATE` 和前台服务权限。
- 禁止原生解码库检查：`FORBIDDEN=NONE`。
- APK SHA-256：`ad3f6dc3dbea7227ea46b7e4718b5c677c9024d6fa45deb46b68446e7fd92994`。
- 本轮未执行真实射频发射。
