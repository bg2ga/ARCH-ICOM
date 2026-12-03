# ARCH ICOM高级版 2.6.1

- 基于 ARCH-ICOM 1.1.8 最终发布基线和 ARCH ICOM高级版 2.6.0 合并。
- 保留原 ARCH-705 包名 `cn.arch.ic705remote`、原签名和原 OTA 清单 `ic705-remote-version.json`，支持原地升级并保留已有配置。
- 同步 1.1.8 全部修复：Icom `0x26` 的 DATA/FIL 分离、S 表同秒闪 FIL 修复、紧凑状态行和模式按钮间距。
- 删除“我的台站”示例提示；新增 RF/PWR/SQL 频谱头部按钮与 0–100% 滑杆。
- 同步外部实体键 PTT、独立松开键、后台实体键、无障碍 key filter 和进程级通话模式门禁。
- 厂商广播不再静态导出；仅前台、Android 17+、精确发送包名匹配时动态注册，丢 UP 15 秒停发。
- 接收音频固定为电台网络直连，历史 MIC/AUTO/USB 设置迁移为 WIFI。
- 保留 IC-705、IC-7300 RS-BA1 Server 网关、IC-7300MK2、IC-9700 多机型能力。
- IC-7300 网关固定端口 50001/50002/50003，退出不发送软关机和电台退出指令。
- 不包含手机端 SDR/DSP 解码器及 DMR/YSF/P25/NXDN/M17/dPMR 解码入口。
