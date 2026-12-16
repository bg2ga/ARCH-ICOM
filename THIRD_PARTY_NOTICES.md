# ARCH ICOM高级版 第三方声明

ARCH ICOM高级版 使用并改编了以下开源项目。各项目原始许可证文件保留在对应源码目录；本文件随 APK、源码包和发布说明分发。

| 组件 | 用途 | 许可证 | 来源 |
|---|---|---|---|
| hamdigital-android | Android UI、音频框架与直接控制基础 | GPL-3.0 | https://github.com/Mark9099/hamdigital-android |
| FT8CN Icom Wi-Fi 协议实现 | IC-705 LAN/UDP 协议参考与适配 | MIT | BGY70Z / FT8CN |
| kappanhang / rsba1-core | Icom RS-BA1 协议研究参考 | MIT | 上游项目 |
| tailscale.com/tsnet | 内置 Tailscale 节点 | BSD-3-Clause | [Tailscale](https://github.com/tailscale/tailscale) |

## 分发说明

安装包在 `assets/TSNET_NOTICES.txt` 中提供 Go 运行时及所用模块的许可证和声明。

- 本 App 整体按 GNU GPL v3.0 分发。
- 不得移除本文件和原始许可证。
- 修改后的源码与对应二进制应一起提供。
- 本基础版不包含 DSD-neo、mbelib-neo、libsndfile、FT8、WSPR、JS8、fldigi、SSTV、FreeDV、Dire Wolf 等本地 SDR/DSP 解码器。
- 本项目与 Icom Inc. 或其他设备厂商无隶属、授权或认可关系。
