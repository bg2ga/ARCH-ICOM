# ARCH-ICOM 1.2.5

ARCH ICOM 远程控制客户端。本版与 ARCH ICOM Gateway 1.0.8 的 16 个 ICOM 机型连接档案同步。

## 发布信息

- Git 分支：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.5-release-source\android-arch-icom; Branch=main; Title=ARCH-ICOM 1.2.5; AppId=cn.arch.arch705.basic; Version=1.2.5; Code=17; SourceHash=1f43ee4efac2045cbd85d2f873ec4c396c33d581718f314aca1b84e79524f5cf; SourceName=arch-icom-ordinary-1.2.5.tar.gz; Notes=D:\CODEX\IC-705\android-arch-icom\release-notes-1.2.5.md; Doc=RELEASE-1.2.5.md}.Branch)
- Application ID：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.5-release-source\android-arch-icom; Branch=main; Title=ARCH-ICOM 1.2.5; AppId=cn.arch.arch705.basic; Version=1.2.5; Code=17; SourceHash=1f43ee4efac2045cbd85d2f873ec4c396c33d581718f314aca1b84e79524f5cf; SourceName=arch-icom-ordinary-1.2.5.tar.gz; Notes=D:\CODEX\IC-705\android-arch-icom\release-notes-1.2.5.md; Doc=RELEASE-1.2.5.md}.AppId)
- 当前版本：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.5-release-source\android-arch-icom; Branch=main; Title=ARCH-ICOM 1.2.5; AppId=cn.arch.arch705.basic; Version=1.2.5; Code=17; SourceHash=1f43ee4efac2045cbd85d2f873ec4c396c33d581718f314aca1b84e79524f5cf; SourceName=arch-icom-ordinary-1.2.5.tar.gz; Notes=D:\CODEX\IC-705\android-arch-icom\release-notes-1.2.5.md; Doc=RELEASE-1.2.5.md}.Version) / versionCode 17
- 正式源码包：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.5-release-source\android-arch-icom; Branch=main; Title=ARCH-ICOM 1.2.5; AppId=cn.arch.arch705.basic; Version=1.2.5; Code=17; SourceHash=1f43ee4efac2045cbd85d2f873ec4c396c33d581718f314aca1b84e79524f5cf; SourceName=arch-icom-ordinary-1.2.5.tar.gz; Notes=D:\CODEX\IC-705\android-arch-icom\release-notes-1.2.5.md; Doc=RELEASE-1.2.5.md}.SourceName)
- 正式源码包 SHA-256：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.5-release-source\android-arch-icom; Branch=main; Title=ARCH-ICOM 1.2.5; AppId=cn.arch.arch705.basic; Version=1.2.5; Code=17; SourceHash=1f43ee4efac2045cbd85d2f873ec4c396c33d581718f314aca1b84e79524f5cf; SourceName=arch-icom-ordinary-1.2.5.tar.gz; Notes=D:\CODEX\IC-705\android-arch-icom\release-notes-1.2.5.md; Doc=RELEASE-1.2.5.md}.SourceHash)

## 本版更新

- 增加 IC-7100、IC-7200、IC-7410、IC-7600、IC-7610、IC-7700、IC-7760、IC-7800、IC-7850、IC-7851、IC-905、IC-9100 等型号档案。
- 无内置 LAN 的 USB 机型自动使用网关端口 50001 / 50002 / 50003。
- 带 LAN 的型号保留 ICOM 直连端口配置。
- IC-905 增加 2.4G、5.6G、10G 频段预设。
- 按机型加载接收范围、发射范围、模式、功率、天调和卫星/双接收能力。
- 海能达版保留 PDC760 实体 PTT、灯控、顶屏和后台音频能力。

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
`

正式签名材料不包含在仓库中。详细说明见 BUILD-INSTRUCTIONS.md 和 docs/RELEASE-1.2.5.md。

## 许可

GNU GPL v3.0。第三方声明见 THIRD_PARTY_NOTICES.md。