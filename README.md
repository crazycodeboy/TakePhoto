# TakePhoto

Android 拍照、相册多选、裁剪与图片压缩库。正在维护 4.x 项目的开发者，可以在这里复现原图被改写的问题，并在示例里试用 AndroidX 和系统选图。

Android photo picker, camera, cropping and compression library. [Compare two legacy versions and the source fix using disposable JPEGs.](tests/photo-safety/README.md)

[原图保护与迁移清单](docs/migration.md) · [4.x API 与示例](docs/legacy-4.x.md) · [从源码构建](docs/android-build.md) · [维护手记 02](docs/notes/02-cancelled-crop.md) · [Apache 2.0](LICENSE)

> **维护状态**　[v4.0.3](https://github.com/crazycodeboy/TakePhoto/tree/v4.0.3) 和 [v4.1.0](https://github.com/crazycodeboy/TakePhoto/releases/tag/v4.1.0) 都不含下文修复。当前改动仅在本分支源码中，尚未发布新版 AAR。涉及 AndroidX、照片目录和纠偏接口变化，升级前请看[接入说明](docs/android-build.md)。新项目可从 [Android Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker) 开始。

## 取消拍照，再从相册选一张图，压缩成功后原图还在吗？

在 v4.0.3 和 v4.1.0 的对照实验里，**相册原图被删了**。复现时，我们复用同一个 TakePhoto 实例，直接调用 `onPickMultiple`，启用内置压缩并设置 `enableReserveRaw(false)`，且原文件可写。旧代码把上一次拍照的来源标记带到了这次多选。

维护旧应用时，先让压缩器处理**可丢弃的副本**。即使使用默认的保留原图配置，旧版遇到缓存目录不可用时，仍可能把压缩结果写回输入文件。

[读维护手记 01](docs/notes/01-original-photo.md)　用 AI 辅助追踪一次误删，为什么只测新实例发现不了问题？

[读维护手记 02](docs/notes/02-cancelled-crop.md)　用户已经取消裁剪，为什么成功回调里还有上一张照片？

### 用一条命令复现

准备 Node.js 20+、JDK 17 和包含两个旧版本的完整 Git 克隆。在仓库根目录运行以下命令。脚本自建临时 JPEG，无需手机、Android SDK 或私人照片。

```sh
node tests/photo-safety/run.mjs --compare
```

| 检查场景 | v4.0.3 和 v4.1.0 源码 | 本分支源码 |
| --- | --- | --- |
| 取消拍照后多选，关闭保留原图 | 可写相册输入被删除 | 原文件逐字节不变 |
| 缓存目录被普通文件占用 | 可能覆盖输入并报告成功 | 报告失败，保留输入 |
| 两个目录都有 `photo.jpg` | 两个结果指向同一路径 | 分别生成可读的 JPEG |
| 开启质量压缩，1 KiB 上限无法满足 | 返回超限文件 | 报告失败 |
| 取消裁剪，返回空 Intent，目标已有旧 JPEG | 可能压缩并返回旧图 | 只回调取消，保留旧目标 |
| [全部断言](tests/photo-safety/PhotoSafety.java) | 两版各 **8 / 27 通过** | **27 / 27 通过** |

断言会重复覆盖同一根因。实验在 JVM 上使用真实文件读写和 Java ImageIO 编解码，Android 平台接口使用[测试替身](tests/photo-safety/fixtures.mjs)。只想检查当前源码时可去掉 `--compare`。

### 在 Android 上验证

[运行示例和设备测试](docs/android-build.md) · [查看 Android 用例](takephoto_library/src/androidTest/java/org/devio/takephoto/ImageFlowTest.java)

Android 15 模拟器已通过 11 项设备测试，覆盖取消、空拍照结果、单张裁剪时重建页面、EXIF 旋转副本和选图数量限制。还在示例中操作了系统相册、裁剪、拍照取消及内置压缩，合成原图的 SHA-256 保持不变。厂商真机、进程被杀、低版本设备和 Luban 仍待验证。

## 维护已有应用

- **排查风险**　按[迁移清单](docs/migration.md)检查调用顺序、输入归属、压缩配置和上传前校验。
- **查找旧 API**　[拍照与选图](docs/legacy-4.x.md#获取图片) · [裁剪](docs/legacy-4.x.md#裁剪图片) · [压缩](docs/legacy-4.x.md#压缩图片) · [示例工程](simple/)
- **反馈差异**　[提交合成图片能复现的案例](https://github.com/crazycodeboy/TakePhoto/issues/new)，附版本、机型、Android 版本和调用顺序。请隐去私人路径与照片。

如果这套检查能帮你做代码审查，可以用 **Star** 收藏。想继续看 AI 辅助维护老项目的实验和 Android 真机验证，欢迎在 GitHub 关注作者 [@crazycodeboy](https://github.com/crazycodeboy)。
