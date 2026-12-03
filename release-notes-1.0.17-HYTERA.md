# ARCH-ICOM海能达 1.0.17-HYTERA

- 全面修复 WiFi 内网 IP、域名、4G/5G、VPN 的首连竞态：网络回调可抢占未认证尝试，IP 字面量绕过 DNS，域名解析绑定目标网络并限制总时限。
- VPN 分隧道路由按实际路由匹配，私网地址优先 WiFi/VPN，不再因蜂窝默认路由或旧 activeNetwork 而误连。
- UDP socket 先绑定目标 Network 再绑定本地端口；绑定失败立即报告并切换线路，不再等待 watchdog。
- 优化旧会话释放、域名/IP 切换匹配和关闭竞态，避免旧连接关闭时影响新连接。
- 保留并强化 TONE/TSQL/DTCS 哑音表选中反馈和 CI-V 同步。
- 版本：1.0.17-HYTERA / versionCode 18
- 哑音频选择本地持久化：重开哑音弹窗会显示上次 TONE、TSQL 或 DTCS 数值，关闭后仍保留。
- 连接前保留并重放上次会话释放包，优先发送 token delete/断开再申请新连接；CI-V 握手强制识别实际机型并回写保存档案。
