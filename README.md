# ARCH ICOM高级版 3.0.3

完整数据通信工具版，保留 FT8/FT4/FT2、WSPR、JS8、RTTY、CW、SSTV、FreeDV、WEFAX、APRS、FreeDATA 等功能。

## 发布信息

- Git 分支：`advanced`
- Application ID：`cn.arch.ic705remote`
- 当前版本：`3.0.3 / versionCode 44`
- APK SHA-256：`e4f8e1bfd4d7bf9fc2d11d7c413009071298708424ddfa37b45fd10983a626cf`
- 正式源码包 SHA-256：`b6ef01073d81ff73173c094d64e57d23788b6e313b11de2ad67906f182e3588c`
- 发布清单源码树 SHA-256：`0e3cfdb8b2eb7ddba60bd2742b5f408d845c25b6dbdd1bbb047c214fff18296c`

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

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-3.0.3.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。