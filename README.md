# ARCH-ICOM 海能达版 1.0.10-HYTERA

ARCH ICOM 远程控制客户端，本版同步修复通过 ARCH ICOM Gateway 连接时的 48 kHz 分片音频卡顿。

## 发布信息

- Git 分支：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Hytera-1.0.10-release-source; Branch=hytera; Title=ARCH-ICOM 海能达版 1.0.10-HYTERA; AppId=cn.arch.icom.hytera; Version=1.0.10-HYTERA; Code=11; SourceHash=eb154a0d89ea083c9fe01bed3c856c5e131c263b0dd59190666db6629ad9e445; SourceName=ARCH-ICOM-Hytera-source-1.0.10-HYTERA.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Hytera-1.0.10-HYTERA\notes.md; Doc=RELEASE-1.0.10-HYTERA.md}.Branch)
- Application ID：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Hytera-1.0.10-release-source; Branch=hytera; Title=ARCH-ICOM 海能达版 1.0.10-HYTERA; AppId=cn.arch.icom.hytera; Version=1.0.10-HYTERA; Code=11; SourceHash=eb154a0d89ea083c9fe01bed3c856c5e131c263b0dd59190666db6629ad9e445; SourceName=ARCH-ICOM-Hytera-source-1.0.10-HYTERA.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Hytera-1.0.10-HYTERA\notes.md; Doc=RELEASE-1.0.10-HYTERA.md}.AppId)
- 当前版本：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Hytera-1.0.10-release-source; Branch=hytera; Title=ARCH-ICOM 海能达版 1.0.10-HYTERA; AppId=cn.arch.icom.hytera; Version=1.0.10-HYTERA; Code=11; SourceHash=eb154a0d89ea083c9fe01bed3c856c5e131c263b0dd59190666db6629ad9e445; SourceName=ARCH-ICOM-Hytera-source-1.0.10-HYTERA.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Hytera-1.0.10-HYTERA\notes.md; Doc=RELEASE-1.0.10-HYTERA.md}.Version) / versionCode 11
- 正式源码包：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Hytera-1.0.10-release-source; Branch=hytera; Title=ARCH-ICOM 海能达版 1.0.10-HYTERA; AppId=cn.arch.icom.hytera; Version=1.0.10-HYTERA; Code=11; SourceHash=eb154a0d89ea083c9fe01bed3c856c5e131c263b0dd59190666db6629ad9e445; SourceName=ARCH-ICOM-Hytera-source-1.0.10-HYTERA.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Hytera-1.0.10-HYTERA\notes.md; Doc=RELEASE-1.0.10-HYTERA.md}.SourceName)
- 正式源码包 SHA-256：$(@{Root=D:\CODEX\GitHub发布工作区\ARCH-ICOM-Hytera-1.0.10-release-source; Branch=hytera; Title=ARCH-ICOM 海能达版 1.0.10-HYTERA; AppId=cn.arch.icom.hytera; Version=1.0.10-HYTERA; Code=11; SourceHash=eb154a0d89ea083c9fe01bed3c856c5e131c263b0dd59190666db6629ad9e445; SourceName=ARCH-ICOM-Hytera-source-1.0.10-HYTERA.tar.gz; Notes=D:\CODEX\IC-705\release\ARCH-ICOM-Hytera-1.0.10-HYTERA\notes.md; Doc=RELEASE-1.0.10-HYTERA.md}.SourceHash)

## 本版更新

- 网关 48 kHz 音频按 UDP 序列号和分片长度重组，不再依赖 12 ms 到达间隔。
- 修复连续多帧突发、网络抖动或短时乱序造成的周期性卡顿。
- 增加连续多帧、单包音频、缺片/乱序和双声道分片测试。
- 海能达版继续保留 PDC760 实体 PTT、灯控、顶屏和后台音频能力。

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
`

正式签名材料不包含在仓库中。详细说明见 BUILD-INSTRUCTIONS.md 和 docs/RELEASE-1.0.10-HYTERA.md。

## 许可

GNU GPL v3.0。第三方声明见 THIRD_PARTY_NOTICES.md。