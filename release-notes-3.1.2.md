# ARCH ICOM高级版 3.1.2

- 为 CW、FT8/FT4/FT2、WSPR、JS8、RTTY、JTTY、PSK31、Olivia、SSTV 和 APRS 等功能页补充 2m/70cm 频段入口。
- VHF/UHF 频段入口会按当前机型能力过滤：IC-705、IC-7100、IC-9100、IC-905、IC-9700 等支持对应频段的机型显示；IC-7300 等不支持 UV 的机型自动隐藏。
- 打开模式页时优先按当前电台所在频段选择该模式的常用频率，不再强制回到 20m。
- 新增“业余卫星”功能：内置常用 FM/线性业余卫星目录、SGP4/SDP4 过境预测、手机位置/网格定位、天空视图和上下行多普勒计算。
- 支持在线更新 CelesTrak 业余卫星 TLE；自动多普勒只在已连接、支持 2m/70cm、非发射状态下调谐双 VFO，不自动发射。
- 卫星模块使用 MIT 许可的 predict4java；TLE 数据来自 CelesTrak。
- 版本：3.1.2 / versionCode 63
- 修正自动多普勒跟踪的 VFO A/B 事务顺序和 Compose 状态捕获，避免第二个 VFO 更新被拒绝。

- 连接前保留并重放上次会话释放包，优先发送 token delete/断开再申请新连接；CI-V 握手强制识别实际机型并回写保存档案。
