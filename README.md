# ARCH ICOM高级版 3.0.14

ARCH ICOM 远程控制客户端。本版与 ARCH ICOM Gateway 1.0.8 的 16 个 ICOM 机型连接档案同步。

## 发布信息

- Git 分支：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.14-release-source\android-icom-advanced-full; Branch=advanced; Title=ARCH ICOM高级版 3.0.14; AppId=cn.arch.ic705remote; Version=3.0.14; Code=55; SourceHash=c1a0e0af4244efbdf4c88f448f5889fc6701196efe3af3aee53fc980c86897fe; SourceName=arch-icom-advanced-full-3.0.14.tar.gz; Notes=D:\CODEX\IC-705\android-icom-advanced-full\release-notes-3.0.14.md; Doc=RELEASE-3.0.14.md}.Branch)
- Application ID：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.14-release-source\android-icom-advanced-full; Branch=advanced; Title=ARCH ICOM高级版 3.0.14; AppId=cn.arch.ic705remote; Version=3.0.14; Code=55; SourceHash=c1a0e0af4244efbdf4c88f448f5889fc6701196efe3af3aee53fc980c86897fe; SourceName=arch-icom-advanced-full-3.0.14.tar.gz; Notes=D:\CODEX\IC-705\android-icom-advanced-full\release-notes-3.0.14.md; Doc=RELEASE-3.0.14.md}.AppId)
- 当前版本：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.14-release-source\android-icom-advanced-full; Branch=advanced; Title=ARCH ICOM高级版 3.0.14; AppId=cn.arch.ic705remote; Version=3.0.14; Code=55; SourceHash=c1a0e0af4244efbdf4c88f448f5889fc6701196efe3af3aee53fc980c86897fe; SourceName=arch-icom-advanced-full-3.0.14.tar.gz; Notes=D:\CODEX\IC-705\android-icom-advanced-full\release-notes-3.0.14.md; Doc=RELEASE-3.0.14.md}.Version) / versionCode 55
- 正式源码包：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.14-release-source\android-icom-advanced-full; Branch=advanced; Title=ARCH ICOM高级版 3.0.14; AppId=cn.arch.ic705remote; Version=3.0.14; Code=55; SourceHash=c1a0e0af4244efbdf4c88f448f5889fc6701196efe3af3aee53fc980c86897fe; SourceName=arch-icom-advanced-full-3.0.14.tar.gz; Notes=D:\CODEX\IC-705\android-icom-advanced-full\release-notes-3.0.14.md; Doc=RELEASE-3.0.14.md}.SourceName)
- 正式源码包 SHA-256：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.14-release-source\android-icom-advanced-full; Branch=advanced; Title=ARCH ICOM高级版 3.0.14; AppId=cn.arch.ic705remote; Version=3.0.14; Code=55; SourceHash=c1a0e0af4244efbdf4c88f448f5889fc6701196efe3af3aee53fc980c86897fe; SourceName=arch-icom-advanced-full-3.0.14.tar.gz; Notes=D:\CODEX\IC-705\android-icom-advanced-full\release-notes-3.0.14.md; Doc=RELEASE-3.0.14.md}.SourceHash)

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

正式签名材料不包含在仓库中。详细说明见 BUILD-INSTRUCTIONS.md 和 docs/RELEASE-3.0.14.md。

## 许可

GNU GPL v3.0。第三方声明见 THIRD_PARTY_NOTICES.md。