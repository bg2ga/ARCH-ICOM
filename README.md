# ARCH-ICOM 海能达版

ARCH-ICOM 海能达版是面向海能达 PDC760（Android 7.1.2 / API 25）的定制 Android 直连客户端。

## 版本

- Application ID：`cn.arch.icom.hytera`
- 当前版本：`1.0.1-HYTERA / versionCode 2`
- Git 分支：`hytera`
- APK SHA-256：`3cd05423eeecc1b16153a11d4bd64548460700cbb7a4935247df4ab5b422e98e`
- 发布源码树 SHA-256：`50f5a18aa70c428d302fa1c99d07f2ba338a3eec9d45f8d42d2cc36f6946aca6`

## PDC760 定制

- 支持海能达保留键码 90/91/92 与 `com.hytera.ptt.event` 实体 PTT 广播。
- PDC760 顶屏显示当前 IC-705 频率、模式和状态。
- APP 安全门禁通过后才点亮系统 POC 发射状态；拒绝发射时立即熄灭。
- 实体 PTT 松开事件丢失时使用 15 秒安全超时发送 Icom OFF。
- PDC760 单页卡片布局、CH/BAND 快捷选择、固定黑色状态栏。
- 保留普通 ARCH-ICOM 多机型控制、音频、频谱、频道、日志、后台驻留和 OTA 能力。

## 连接

- 支持 IC-705、IC-7300MK2、IC-9700 直连。
- IC-7300 原版需通过用户自有 RS-BA1 Server PC 网关。
- 直连 UDP 协议不提供 TLS/DTLS 加密，不应直接暴露到公网。

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
```

正式发布使用外部签名环境。仓库不包含 keystore、密码、`local.properties` 或 APK/AAB 文件。

## 许可

GNU GPL v3.0。第三方组件见 `THIRD_PARTY_NOTICES.md`。