package uk.hamdigital.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Chinese operating guide and legal notice for ARCH-ICOM on Hytera terminals. */
@Composable
fun ChineseGuideScreen(onBack: () -> Unit) {
    ModeFrame("使用说明", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Section("连接")
            Body("ARCH-ICOM 支持直接连接 ICOM 电台。\n\n" +
                "1. 支持 LAN 或 Wi-Fi 的机型可直接接入网络。仅支持 USB 的机型可通过运行 RS-BA1 Server 的电脑或 ARCH 树莓派网关接入。\n" +
                "2. 确认控制、串口、音频三个 UDP 端口。默认是 50001 / 50002 / 50003。\n" +
                "3. 在登录页填写电台地址、用户名和密码。地址可以是 IP 或域名。\n" +
                "4. 修改过端口时取消“使用默认端口”，填写实际端口后登录。")

            Section("内置 Tailscale")
            Body("在登录页或“设置 → 电台连接”中开启“内置 Tailscale”。切换连接方式前，请先选择“断开电台”或“取消连接”。已保存的电台档案和密码会保留。\n\n" +
                "按提示在浏览器中为 ARCH 授权。如本机没有浏览器，可选择“查看链接”，在其他受信任的设备上完成授权。ARCH 使用独立节点，不占用系统 VPN。\n\n" +
                "连接成功后，输入 Tailscale 设备名、Tailscale IPv4 地址或电台的内网 IPv4 地址。访问内网地址需要已获批准的子网路由和相应的访问权限。此设置适用于所有电台档案、后台连接和自动重连。连接失败时不会自动改用直连。\n\n" +
                "关闭内置 Tailscale 会保留授权。如需注销节点，请先选择“退出 Tailscale 账号”。")

            Section("多台电台")
            Body("设置页可以保存多台 ICOM 电台的名称、地址、账号和端口。选择“使用”后返回登录页，信息会自动填入。登录成功后地址、用户名和密码会保存在本机，升级或重新登录不会要求重复输入。")

            Section("首页操作")
            Body("点击主频率可直接输入数值，点击下方的副频率可切换 VFO。点击步进值选择调谐步进，使用两侧的加减键调频。点击仪表可切换读数，选择“更多”可查看其他功能。\n\n" +
                "在“设置 → 显示与频谱”中可分别关闭频谱和屏幕 PTT。关闭频谱后，屏幕空间足够时会显示接收快捷键。隐藏屏幕 PTT 后，发射锁移至顶栏。实体键和悬浮 PTT 仍由各自的设置控制。")

            Section("MEM 频道与旋钮")
            Body("在首页打开“MEM”，按编号、名称或频率搜索和排序。连接 IC-705 或 IC-9700 后，可选择“全部”“本机”或“电台”筛选频道来源。点“分组”选择 IC-705 记忆组，或点“波段”选择 IC-9700 波段。\n\n" +
                "IC-705 的组号和频道号均为 00 至 99。连接时只复查已知频道。点选组号可读取该组的 100 个位置；要发现所有组中的新增频道，点“全量扫描”并确认。电台记忆只读，按电台分别同步到本机。保存和删除仅影响本机频道，手动保存的频道供各电台档案共用。\n\n" +
                "轻点可用频道，将其参数应用到当前 VFO。选台后，即使关闭列表，屏幕加减键仍按当前列表顺序切换可用频道。轻点首页频道编号可返回频率调谐。\n\n" +
                "PDC690 旋钮默认调节音量。按下旋钮，待系统将频道键分配给 ARCH 后即可转动调频。在 MEM 中，每转一格切换一个可用频道，顺序与屏幕加减键相同。P60 保留原厂旋钮功能。\n\n" +
                "调频时，点击步进值可设置“旋钮自动步进”。高档下，同向连续转动从第三格起使用 2 倍步进，连续转动至少 5 格且累计约 0.65 秒后可达 5 倍。低档下，快速转动时最高为 2 倍。暂停或反向转动后的第一格使用基础步进。关闭自动步进后，旋钮每格使用基础步进。屏幕加减键始终不加速。")

            Section("频谱和音频")
            Body("IC-705 通过 WLAN 连接时，点击“静噪”可查看电台的实际静噪状态。若电台输出 IF（中频），应用会暂停播放。选择“将电台 WLAN 输出改为 AF”后可收听语音，此设置保存在电台上。")
            Body("连接成功后，音频和频谱来自当前电台的网络数据流。频谱中的蓝色为弱信号，黄色为中等信号，红色为强信号。\n\n" +
                "点击或拖动频谱可选频。频谱上方可以调整跨度、扫描速度和刷新率，也可以锁定触摸调谐。")

            Section("发射")
            Body("带有实体 PTT 键的海能达机型默认隐藏屏幕 PTT，可在“设置 → 显示与频谱”中开启。若按键后无法发射，请根据屏幕提示检查设置。IC-9700 的功率设定参考值和 PO 表估算值分别显示，两者均不能替代外部功率计。\n\n" +
                "发射前必须确认天线或假负载、功率和 SWR，并保持电台本机可控。应用内置发射看门狗和断链保护，但不能替代电台侧的超时与硬件保护。")

            Section("标准控制范围")
            Body("频率、模式、滤波器、增益、静噪、功率、前置放大、衰减、AGC、NB、NR、VFO A/B、频谱、音频和 PTT 使用 ICOM 标准 USB / RS-BA1 与 CI-V 接口。\n\n" +
                "本版本不包含手机端 SDR/DSP 数字语音或数据模式解码。局域网直连无需第三方控制服务器。使用内置 Tailscale 时须先授权节点。")

            Section("固件兼容性")
            Body("连接使用原版或改版 1.40 固件的电台时，ARCH 仅使用标准 RS-BA1 和 CI-V 功能，不调用改版固件的专有扩展。")

            Section("台站与设备设置")
            Body("在“设置 → 我的台站”填写呼号，在“设置 → 音频与发射”确认发射许可、授权麦克风、查看当前音频输出并配置实体键。")

            Section("版本更新")
            Body("在设置中选择“检查更新”。应用会校验更新包的版本、大小、SHA-256、包名及签名。")

            Section("免责声明与责任限制")
            Body("本软件按“现状”和“现有可用”状态提供，不附带任何明示或默示担保。作者、贡献者和分发者不保证软件、设备、网络、音频、频谱、PTT、更新或控制命令在任何情况下正常工作。\n\n" +
                "使用者必须自行遵守全部适用法律、业余无线电执照、频率、功率、呼号、电磁兼容和射频暴露要求，并对实际发射及全部后果承担全部责任。远程控制可能发生断网、丢包、命令丢失、PTT 卡住、误调谐、设备过热、意外发射、干扰、数据损坏或人身财产损失。远程发射前必须开启实际电台自身的 TX Time-out Timer，使用假负载或确认天线与 SWR，并保持有人值守。\n\n" +
                "在法律允许的最大范围内，作者、贡献者、分发者和维护者不对任何直接、间接、偶然、特殊、惩罚性或后果性损失承担责任，包括人身伤害、死亡、设备或财产损坏、数据丢失、通信中断、利润损失、行政或法律处罚及第三方索赔。安装、连接、发射或继续使用即表示接受本免责声明。")

        }
    }
}

@Composable private fun Section(t: String) = uk.hamdigital.ui.Text(t, color = Pal.Cyan, fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp))
@Composable private fun Body(t: String) = uk.hamdigital.ui.Text(t, color = Pal.Text2, fontSize = 14.sp, lineHeight = 20.sp)
