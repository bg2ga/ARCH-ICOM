# ARCH ICOM高级版 2.6.0

- 基于 ARCH-705 2.5.0 标准直连基线，合并 ARCH-ICOM 1.1.7 的多机型功能。
- 应用名改为 `ARCH ICOM高级版`。
- 保留原 ARCH-705 包名 `cn.arch.ic705remote`、旧签名和旧 OTA 清单，支持原地升级并保留已有配置。
- 增加 IC-7300MK2、IC-9700 直连能力，以及 IC-7300 RS-BA1 Server PC 网关支持。
- 增加 IC-9700 双 VFO A/B、Main/Sub、频谱源、双接收和特殊功能入口。
- 保留 IC-705 标准 12 模式、频谱、S 表、PTT、频道、日志、后台驻留和悬浮 PTT。
- 不包含手机端 SDR/DSP 数字解码器及 DMR/YSF/P25/NXDN/M17/dPMR 解码入口。
- Release 构建会拒绝 APK 中出现 DSD、mbelib、libsndfile、libhamdigital、libhamrade 等文件。