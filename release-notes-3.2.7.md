# ARCH ICOM高级版 3.2.7

## SSTV 发送闪退修复

- 修复进入 SSTV 发送页时 `FileProvider` 无法映射 `cacheDir/sstv_photo.jpg` 导致的主线程 `IllegalArgumentException` 闪退。
- 相机临时图片改用专用 `cache/sstv-photos/` 目录，并在启动相机前检查 URI 是否可用。
- 图片预览合成移到后台线程，避免大图在 Compose 主线程合成造成卡顿或 OOM。
- 图片解码、预览合成、SSTV 音频编码和发送启动均增加失败兜底；内存不足时返回可读错误，不再让界面进程闪退。
- 保留 SSTV 原有模式、文字叠加、发射前确认、PTT 安全锁和 Halt 逻辑。

## 验证

- 96 Docker Android Builder：`testDebugUnitTest`、`lintDebug`、`assembleRelease` 通过。
- 模拟器：安装 3.2.7，进入 SSTV 发送页、选择测试图片、发起 Robot 36 发送，进程保持运行，crash buffer 无应用异常。
- 相机入口验证了 FileProvider URI 可正常生成；模拟器自带相机应用因无摄像头崩溃，不属于 ARCH-ICOM 进程。

## 真机边界

- 本轮未连接真实电台进行 SSTV 射频发射验收；发射仍需使用假负载、最低功率、电台本机 TX Time-out Timer，并保持人工值守。
