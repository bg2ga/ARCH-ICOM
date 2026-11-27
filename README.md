# ARCH ICOM高级版 3.0.0

完整数据通信工具版，保留 FT8/FT4/FT2、WSPR、JS8、RTTY、CW、SSTV、FreeDV、WEFAX、APRS、FreeDATA 等功能。

## 发布信息

- Git 分支：`advanced`
- Application ID：`cn.arch.ic705remote`
- 当前版本：`3.0.0 / versionCode 41`
- APK SHA-256：`6585518600aeb9158a9558d637349e0bacb604a5c8368419f214f7fa41d2279c`
- 发布清单记录的原始源码树 SHA-256：`f831b74911a3a5a1586ad95af3536b3e39ecee5fd8965fa68425d91400c24da6`
- 说明：GitHub 分支在正式源码包基础上附带了发布说明、许可证说明和 `.gitignore`，因此 GitHub 自动生成的分支归档哈希会与上方原始源码树指纹不同。

## 构建

``ash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
`

正式签名材料不包含在仓库中。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。