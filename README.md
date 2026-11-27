# ARCH-ICOM 1.2.0

小体积纯远程控制版，支持 IC-705、IC-7300MK2、IC-9700 直连和 IC-7300 RS-BA1 Server 网关。

## 发布信息

- Git 分支：`main`
- Application ID：`cn.arch.arch705.basic`
- 当前版本：`1.2.0 / versionCode 12`
- APK SHA-256：`04c4236c4326b9279d1d37f14ddb3496c7ce4ff4cab5681a9a2f53f1a7640ecb`
- 发布清单记录的原始源码树 SHA-256：`aa87b318739701c40f03678666027d40142baf1b599d4b3e5351f24eb2eb636b`
- 说明：GitHub 分支在正式源码包基础上附带了发布说明、许可证说明和 `.gitignore`，因此 GitHub 自动生成的分支归档哈希会与上方原始源码树指纹不同。

## 构建

``ash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
`

正式签名材料不包含在仓库中。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。