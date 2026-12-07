# ARCH ICOM高级版

ARCH ICOM高级版是原 ARCH-705 标准版 `2.5.0` 的原地升级产品。应用继续使用：

- Application ID：`cn.arch.ic705remote`
- 原 ARCH 签名证书：`f442665a4a9c89c36ba8027aaa85063e839932a2d5dd47e90d0d69c911d52a97`
- 原 OTA 清单：`https://hljrsa.cn:50113/releases/ota/ic705-remote-version.json`

因此原 ARCH-705 用户可保留本机已保存的地址、账号、密码、频道和设置。

## 功能

- 标准 IC-705 直连：UDP 50001/50002/50003、CI-V、音频、频谱、S 表、PTT、频率、12 个标准模式和常用控制。
- ARCH ICOM 多机型能力：IC-705、IC-7300MK2、IC-9700 直连；IC-7300 原版通过用户自有 RS-BA1 Server PC 网关。
- IC-9700 双 VFO、Main/Sub、频谱源、双接收和特殊功能矩阵。
- 多电台档案、自动连接、日志、频道、后台驻留、悬浮 PTT 和 OTA。
- 不包含手机端 SDR/DSP 数字语音或数据模式解码器；不包含 DSD-neo、mbelib、libsndfile、`libhamdigital`、`libhamrade`、`src/main/cpp` 或 `src/main/jniLibs`。

## 版本

- 当前版本：`1.0.4-HYTERA / versionCode 5`
- APK：由 96 构建服务器生成

## 构建

只在 96 的 Android Builder 容器中构建：

```bash
build-advanced.sh
```

## 许可

GNU GPL v3.0。第三方组件和许可证见 `THIRD_PARTY_NOTICES.md`。