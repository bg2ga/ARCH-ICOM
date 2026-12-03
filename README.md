# ARCH ICOM高级版 3.2.0

ARCH ICOM 远程控制客户端。

## 发布信息

- Git 分支：`advanced`
- Application ID：`cn.arch.ic705remote`
- 当前版本：`3.2.0 / versionCode 64`
- 正式源码包 SHA-256：`ac0acbf738f3853b8c1403546868f63a309289038f1ba575a1af4fdfffb9293f`
- APK SHA-256：`c2855162fdd64347b5f1d7f13c1c73b4a0664f67a99c271ce281ebd48f8c58b2`

## 本版更新

- 连接前释放上次异常会话，减少断电、切网或异常退出后的等待。
- 冷开机保持快速重试，并按实际 CI-V 地址自动识别电台。
- 重建业余卫星功能，覆盖上行预置、下行恢复、多过境和云台控制。

## 构建

`./gradlew clean testDebugUnitTest lintDebug assembleRelease`

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-3.2.0.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。