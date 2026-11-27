# ARCH-ICOM 海能达版 1.0.3-HYTERA

面向海能达 PDC760（Android 7.1.2 / API 25）的定制直连客户端，包含实体 PTT、顶屏、旋钮和接收灯定制。

## 发布信息

- Git 分支：`hytera`
- Application ID：`cn.arch.icom.hytera`
- 当前版本：`1.0.3-HYTERA / versionCode 4`
- APK SHA-256：`12f5826221f013dd845e776b6479f595d1bf481c34cf88816a7cfc5802a8bbee`
- 发布清单记录的原始源码树 SHA-256：`675dc896182a6ad4ee027aeccd456b77022cc1222bcc683076aa3bae1cd43cf0`
- 说明：GitHub 分支在正式源码包基础上附带了发布说明、许可证说明和 `.gitignore`，因此 GitHub 自动生成的分支归档哈希会与上方原始源码树指纹不同。

## 构建

``ash
./gradlew clean testDebugUnitTest lintDebug assembleRelease
`

正式签名材料不包含在仓库中。

## 许可

GNU GPL v3.0。第三方声明见 `THIRD_PARTY_NOTICES.md`。