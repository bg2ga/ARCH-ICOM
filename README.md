# ARCH ICOM高级版 3.0.15

ARCH ICOM 远程控制客户端，本版同步修复通过 ARCH ICOM Gateway 连接时的 48 kHz 分片音频卡顿。

## 发布信息

- Git 分支：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.15-release-source; Branch=advanced; Title=ARCH ICOM高级版 3.0.15; AppId=cn.arch.ic705remote; Version=3.0.15; Code=56; SourceHash=6ed83d1922ed73a53567b3393d1ce6b363eafb921930b2343594753f456e355a; SourceName=ARCH-705-source-3.0.15.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Advanced-3.0.15\notes.md; Doc=RELEASE-3.0.15.md}.Branch)
- Application ID：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.15-release-source; Branch=advanced; Title=ARCH ICOM高级版 3.0.15; AppId=cn.arch.ic705remote; Version=3.0.15; Code=56; SourceHash=6ed83d1922ed73a53567b3393d1ce6b363eafb921930b2343594753f456e355a; SourceName=ARCH-705-source-3.0.15.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Advanced-3.0.15\notes.md; Doc=RELEASE-3.0.15.md}.AppId)
- 当前版本：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.15-release-source; Branch=advanced; Title=ARCH ICOM高级版 3.0.15; AppId=cn.arch.ic705remote; Version=3.0.15; Code=56; SourceHash=6ed83d1922ed73a53567b3393d1ce6b363eafb921930b2343594753f456e355a; SourceName=ARCH-705-source-3.0.15.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Advanced-3.0.15\notes.md; Doc=RELEASE-3.0.15.md}.Version) / versionCode 56
- 正式源码包：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.15-release-source; Branch=advanced; Title=ARCH ICOM高级版 3.0.15; AppId=cn.arch.ic705remote; Version=3.0.15; Code=56; SourceHash=6ed83d1922ed73a53567b3393d1ce6b363eafb921930b2343594753f456e355a; SourceName=ARCH-705-source-3.0.15.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Advanced-3.0.15\notes.md; Doc=RELEASE-3.0.15.md}.SourceName)
- 正式源码包 SHA-256：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Advanced-3.0.15-release-source; Branch=advanced; Title=ARCH ICOM高级版 3.0.15; AppId=cn.arch.ic705remote; Version=3.0.15; Code=56; SourceHash=6ed83d1922ed73a53567b3393d1ce6b363eafb921930b2343594753f456e355a; SourceName=ARCH-705-source-3.0.15.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Advanced-3.0.15\notes.md; Doc=RELEASE-3.0.15.md}.SourceHash)

## 本版更新

- 网关 48 kHz 音频按 UDP 序列号和分片长度重组，不再依赖 12 ms 到达间隔。
- 修复连续多帧突发、网络抖动或短时乱序造成的周期性卡顿。
- 增加连续多帧、单包音频、缺片/乱序和双声道分片测试。
- 海能达版继续保留 PDC760 实体 PTT、灯控、顶屏和后台音频能力。

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
`

正式签名材料不包含在仓库中。详细说明见 BUILD-INSTRUCTIONS.md 和 docs/RELEASE-3.0.15.md。

## 许可

GNU GPL v3.0。第三方声明见 THIRD_PARTY_NOTICES.md。