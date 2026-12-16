# ARCH-ICOM 海能达版构建说明

## 构建环境

调试包和发布包均内置 Tailscale。构建前请准备以下工具。

- JDK 17、Android SDK 37 和仓库内的 Gradle Wrapper。最低支持 Android API 25，目标 API 为 35。
- Android NDK `29.0.14206865`。将 `ANDROID_HOME` 指向 SDK 目录，原生构建脚本会从 `ndk/29.0.14206865` 加载工具链。若仅通过 `local.properties` 配置 SDK，请另设 `ANDROID_NDK_HOME` 指向 NDK 目录。
- Go 1.27.5 和 Python 3.9 或更高版本。将 `go` 加入 `PATH`。Gradle 在 Windows 上调用 `python`，在其他平台调用 `python3`，也可以通过 `PYTHON` 指定解释器路径。

首次构建需要下载 Gradle 和 Go 依赖。离线构建的缓存要求见[传输模块说明](app/src/main/go/tailnet/README.md)。

## 构建应用

```bash
./gradlew :app:assembleDebug
```

Windows 上使用 `.\gradlew.bat` 代替 `./gradlew`。调试包位于 `app/build/outputs/apk/debug/`。

Gradle 自动编译并打包 `arm64-v8a` 和 `armeabi-v7a` 的 `libarchts.so`，同时生成 `assets/TSNET_NOTICES.txt`。构建时无需 Tailscale 账号。用户可在连接页或“设置 → 电台连接”中启用并授权内置节点。

## 发布签名

发布构建从环境变量读取签名凭据。

| 变量 | 用途 |
| --- | --- |
| `IC705_KEYSTORE` | 密钥库路径 |
| `IC705_KEYSTORE_PASSWORD` | 密钥库密码 |
| `IC705_KEY_ALIAS` | 密钥别名 |
| `IC705_KEY_PASSWORD` | 密钥密码 |

配置签名后运行 `./gradlew :app:assembleRelease`。发布包位于 `app/build/outputs/apk/release/`。发布服务器使用 Android Builder 容器中的 `build-advanced.sh` 校验包名、版本、签名、两个 ARM 架构的 Tailscale 动态库和许可证声明。

请勿提交签名密钥、密码、本机配置、安装包或构建缓存。
