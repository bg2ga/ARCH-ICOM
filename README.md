# ARCH-ICOM 1.2.6

ARCH ICOM 远程控制客户端，本版同步修复通过 ARCH ICOM Gateway 连接时的 48 kHz 分片音频卡顿。

## 发布信息

- Git 分支：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.6-release-source; Branch=main; Title=ARCH-ICOM 1.2.6; AppId=cn.arch.arch705.basic; Version=1.2.6; Code=18; SourceHash=8b5663eba2e4b1d6bd3119761ed549377354969734b705e6611b730bfbe3137c; SourceName=ARCH-ICOM-source-1.2.6.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-1.2.6\notes.md; Doc=RELEASE-1.2.6.md}.Branch)
- Application ID：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.6-release-source; Branch=main; Title=ARCH-ICOM 1.2.6; AppId=cn.arch.arch705.basic; Version=1.2.6; Code=18; SourceHash=8b5663eba2e4b1d6bd3119761ed549377354969734b705e6611b730bfbe3137c; SourceName=ARCH-ICOM-source-1.2.6.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-1.2.6\notes.md; Doc=RELEASE-1.2.6.md}.AppId)
- 当前版本：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.6-release-source; Branch=main; Title=ARCH-ICOM 1.2.6; AppId=cn.arch.arch705.basic; Version=1.2.6; Code=18; SourceHash=8b5663eba2e4b1d6bd3119761ed549377354969734b705e6611b730bfbe3137c; SourceName=ARCH-ICOM-source-1.2.6.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-1.2.6\notes.md; Doc=RELEASE-1.2.6.md}.Version) / versionCode 18
- 正式源码包：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.6-release-source; Branch=main; Title=ARCH-ICOM 1.2.6; AppId=cn.arch.arch705.basic; Version=1.2.6; Code=18; SourceHash=8b5663eba2e4b1d6bd3119761ed549377354969734b705e6611b730bfbe3137c; SourceName=ARCH-ICOM-source-1.2.6.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-1.2.6\notes.md; Doc=RELEASE-1.2.6.md}.SourceName)
- 正式源码包 SHA-256：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-1.2.6-release-source; Branch=main; Title=ARCH-ICOM 1.2.6; AppId=cn.arch.arch705.basic; Version=1.2.6; Code=18; SourceHash=8b5663eba2e4b1d6bd3119761ed549377354969734b705e6611b730bfbe3137c; SourceName=ARCH-ICOM-source-1.2.6.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-1.2.6\notes.md; Doc=RELEASE-1.2.6.md}.SourceHash)

## 本版更新

- 网关 48 kHz 音频按 UDP 序列号和分片长度重组，不再依赖 12 ms 到达间隔。
- 修复连续多帧突发、网络抖动或短时乱序造成的周期性卡顿。
- 增加连续多帧、单包音频、缺片/乱序和双声道分片测试。
- 海能达版继续保留 PDC760 实体 PTT、灯控、顶屏和后台音频能力。

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
`

正式签名材料不包含在仓库中。详细说明见 BUILD-INSTRUCTIONS.md 和 docs/RELEASE-1.2.6.md。

## 许可

GNU GPL v3.0。第三方声明见 THIRD_PARTY_NOTICES.md。