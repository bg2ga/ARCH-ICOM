# ARCH-ICOM 海能达版 1.0.6-HYTERA

面向海能达 PDC760（Android 7.1.2 / API 25）的定制直连客户端，包含实体 PTT、顶屏、旋钮和接收灯定制。

## 发布信息

- Git 分支：`hytera`
- Application ID：`cn.arch.icom.hytera`
- 当前版本：`1.0.6-HYTERA / versionCode 7`
- APK SHA-256：`ea787aa5ba2b03ad17ed4185c3cfdf4c3035dab3bcc5da592a93460193e54de3`
- 正式源码包 SHA-256：`496b52f2182f839165fe6a6ef65286aa56f147f627534473bd18e62f7264af7e`
- 发布清单源码树 SHA-256：`fc3c20c6708fce222ae59ce164256f6ee9f74f6dc58c0f8a7dc142741eaddb4c`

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

正式签名材料不包含在仓库中。详细说明见 `BUILD-INSTRUCTIONS.md` 和 `docs/RELEASE-1.0.6-HYTERA.md`。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。