# ARCH ICOM高级版 3.2.5

ARCH ICOM 远程控制客户端。

## 发布信息

- Git 分支：`advanced`
- Application ID：`cn.arch.ic705remote`
- 当前版本：`3.2.5 / versionCode 69`
- 正式源码包 SHA-256：`d633184e4d1da8f139edcd1c2dbedf85ffaabfe6142eb1a338523209b2240ae4`
- APK SHA-256：`1e97345bd53d8542474dba12f43330cca78d12560dde0b402266ad2f83d1d6be`

## 本版更新

- 新增按住发射/点按发射两种发射方式。
- 修复 IC-7300 官方 RS-BA1 网关第二句没有语音。
- 停止发射时显式清理 TX 流和 PTT 状态。
- 频谱顶部功能改为单行紧凑布局。

## 构建

`./gradlew clean testDebugUnitTest lintDebug assembleRelease`

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-3.2.5.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。