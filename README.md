# ARCH-ICOM

ARCH-ICOM 是 ARCH-705 基础版的 1.1.x 升级版，继续使用 `cn.arch.arch705.basic` 和原有签名，因此会原地升级基础版并保留已保存的地址、账号、密码和频道。它不会覆盖或升级包名不同的原 ARCH-705（`cn.arch.ic705remote`）。

## 功能

- 手机直接连接 IC-705、IC-7300MK2 或 IC-9700 的内置网络接口，不使用第三方中转服务器。
- IC-705/IC-7300MK2/IC-9700 标准 CI-V 控制、音频、频谱、S 表、PTT、频率、模式和常用控制。
- IC-9700 双接收机型同时轮询并显示 VFO A/B 两路频率和模式，并提供双频接收开关。
- 主界面标题显示当前电台型号；后台常驻使用低功耗锁保持连接，息屏或切换 App 后可直接恢复控制页。
- IC-7300 原版没有内置 LAN/WiFi，不提供手机网络直连。
- 多电台档案、登录信息持久化、自动登录、频道、日志、后台驻留、悬浮 PTT 和在线更新。
- 不包含手机端 SDR/DSP 数字语音或数据模式解码器。

## 发布信息

- Application ID：`cn.arch.arch705.basic`
- 当前版本：`1.2.1 / versionCode 13`
- OTA 清单：`https://hljrsa.cn:50113/releases/ota/arch705-basic-version.json`
- 下载目录：`https://hljrsa.cn:50113/releases/apps/arch705-basic/`
- 签名证书 SHA-256：`7135df1c441a3c864865d6b8f085e7d40e7d6c4f71389a6500c76ee8ff6c3f6c`

## 构建

Android 构建只在 96 构建服务器的 Docker Android Builder 中完成：

```bash
tools/build-arch705-basic-release.sh
```

## 许可

GNU GPL v3.0。第三方组件和许可证见 `THIRD_PARTY_NOTICES.md`。
