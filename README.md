# ARCH-ICOM 1.2.3

小体积纯远程控制版，支持 IC-705、IC-7300MK2、IC-9700 直连和 IC-7300 RS-BA1 Server 网关。

## 发布信息

- Git 分支：`main`
- Application ID：`cn.arch.arch705.basic`
- 当前版本：`1.2.3 / versionCode 15`
- APK SHA-256：`dc24becd6014720e35322d3fc48baaf910b10ce09824b9a5b9f4ef429e62f14f`
- 正式源码包 SHA-256：`77601b6727078f8ac742254a76144c0062152bcfac5443399cd61cb1fda94472`
- 发布清单源码树 SHA-256：`929bb4a1d9341664d636d869b3724d8e0e34f4f0a1c8445382918c528a8d54f1`

## 本版更新

- 修复 DUP 无法关闭：改用标准 CI-V `0x0F 0x10` 单工命令。
- 修复手动频差 BCD 编码与 `0x0C` 回读。
- DUP 写入期间过滤延迟旧回包，并执行多次回读确认。
- DUP 关闭后保留已设置频差，频道恢复和再次开启 DUP 均可复用。
- 频差输入限制为 100 Hz 至 9.9999 MHz，并量化到 100 Hz。

## 构建

```bash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
```

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-1.2.3.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。