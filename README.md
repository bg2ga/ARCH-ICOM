# ARCH-ICOM 海能达版 1.0.11-HYTERA

面向海能达 PDC760（Android 7.1.2 / API 25）的定制 ICOM 远程控制客户端，包含实体 PTT、顶屏、旋钮、灯控和后台音频支持。

## 发布信息

- Git 分支：`hytera`
- Application ID：`cn.arch.icom.hytera`
- 当前版本：`1.0.11-HYTERA / versionCode 12`
- 正式源码包：`ARCH-ICOM-Hytera-source-1.0.11-HYTERA.tar.gz`
- 正式源码包 SHA-256：`ef3bbb0f6517bbac501253f59b0eed255808bdd30281360c4653b54a685eff4a`
- APK SHA-256：`ad3f6dc3dbea7227ea46b7e4718b5c677c9024d6fa45deb46b68446e7fd92994`

## 本版更新

- 修复 PDC760 冷启动后首次登录困难、需要等待较长时间的问题。
- 移除强制等待 Wi-Fi 最多 10 秒的逻辑；网络不可用时立即回退默认网络或 4G。
- 本地电台优先 Wi-Fi，远程连接使用系统默认网络，VPN 使用 VPN 网络。
- 修正默认网络分支错误优先选择 4G、忽略当前默认网络的问题。

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
```

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-1.0.11-HYTERA.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。