# TakePhoto

<img align="right" src="docs/images/quickstart.png" width="210" alt="TakePhoto 在 Android 15 上将示例插画从 95.6 KiB 转为 51.1 KiB 的 JPEG">

**Android 拍照、系统选图、多选、裁剪和 JPEG 压缩。** 适合要把照片处理成上传文件，或正在迁移旧版 TakePhoto 的应用。

AndroidX photo picker, camera, crop and compression. Try the [standalone example](https://github.com/crazycodeboy/TakePhoto/releases/download/v5.0.0/takephoto-5.0.0-quickstart.zip) with a generated picture. [Install in your app](docs/android-build.md#add-to-an-android-app) · [Photo safety tests](tests/photo-safety/README.md)

**5.0.1 待发布 · [5.0.0 稳定版](https://github.com/crazycodeboy/TakePhoto/releases/tag/v5.0.0) · Android 5.0+（API 21）· AndroidX**

5.0.1 会在批量裁剪前检查所有输出路径，防止第一张照片的裁剪结果覆盖下一张原图。[中英文发布说明](docs/releases/5.0.1.md) · [运行 5.0.1 源码示例](examples/quickstart/README.md)

**5.0.1 is pending publication.** [Build from source](examples/quickstart/README.md) to try the batch crop fix. The downloads below are for 5.0.0.

由系统相册或文件选择器授权选中的照片，库无需整库读写权限。内置压缩写入独立文件，开启质量压缩后，无法达到字节上限会报告失败。

### 不用个人照片，先试一次（5.0.0）

1. 下载[可直接打开的 Android 工程](https://github.com/crazycodeboy/TakePhoto/releases/download/v5.0.0/takephoto-5.0.0-quickstart.zip)，解压后用 Android Studio 打开 `TakePhotoQuickstart`。
2. 使用 JDK 17 和 Android SDK 36 运行。首次构建需联网。示例会在设备上绘制一张插画，将它转成不超过 64 KiB 的 JPEG。
3. 查看实际大小与尺寸，再试选图、拍照和取消。右图是一次 Android 15 模拟器实测，压缩结果随图片与设备变化。

[下载 Maven ZIP](https://github.com/crazycodeboy/TakePhoto/releases/download/v5.0.0/takephoto-5.0.0-maven.zip) · [接入代码](docs/android-build.md) · [4.x 升级清单](docs/migration.md) · [变更与校验文件](https://github.com/crazycodeboy/TakePhoto/releases/tag/v5.0.0) · [Apache 2.0](LICENSE)

<br clear="right">

> 🤖 **用 AI 编程智能体（Claude Code / Codex / Cursor）维护 Android / Gradle / R8 项目？** 欢迎试用我开源的 **[awesome-mobile-agent-skills](https://github.com/crazycodeboy/awesome-mobile-agent-skills)** — 将 AndroidX 迁移、R8 混淆防崩与双商店提审经验沉淀为可一键安装的 Agent Skills 与零依赖检测脚本（`npx skills add crazycodeboy/awesome-mobile-agent-skills`）。

### 接入现有项目

**5.0.1 公开发布后**，在已配置 `google()` 和 `mavenCentral()` 的项目中添加以下依赖。当前仅通过 Central 验证，尚不能从公开仓库下载。升级时替换旧依赖，Java 导入路径不变。

```kotlin
implementation("com.geekailab:takephoto:5.0.1")
```

**现在接入 5.0.0**

把 [5.0.0 Maven ZIP](https://github.com/crazycodeboy/TakePhoto/releases/download/v5.0.0/takephoto-5.0.0-maven.zip) 解压到项目根目录，保留 `takephoto-repo` 文件夹。按[仓库配置](docs/android-build.md#add-to-an-android-app)添加本地 Maven 仓库，再在应用模块添加下方依赖。**此坐标由下载包提供，尚未发布到 Maven Central。**

```kotlin
implementation("io.github.crazycodeboy:takephoto:5.0.0")
```

从 [MainActivity](examples/quickstart/src/main/java/org/devio/takephoto/quickstart/MainActivity.java) 看完整回调。也可以运行 [simple](simple/) 比较裁剪、纠偏、多选和 Luban。4.x 用户请先核对最低系统版本、AndroidX 和输出目录变化，重新编译后再迁移。

## 取消拍照，再从相册选一张图，压缩成功后原图还在吗？

在 v4.0.3 和 v4.1.0 的对照实验里，**相册原图被删了**。复现时，我们复用同一个 TakePhoto 实例，直接调用 `onPickMultiple`，启用内置压缩并设置 `enableReserveRaw(false)`，且原文件可写。旧代码把上一次拍照的来源标记带到了这次多选。

维护旧应用时，先让压缩器处理**可丢弃的副本**。即使使用默认的保留原图配置，旧版遇到缓存目录不可用时，仍可能把压缩结果写回输入文件。

[读维护手记 01](docs/notes/01-original-photo.md)　用 AI 辅助追踪一次误删，为什么只测新实例发现不了问题？

[读维护手记 02](docs/notes/02-cancelled-crop.md)　用户已经取消裁剪，为什么成功回调里还有上一张照片？

[读维护手记 03](docs/notes/03-crop-ui.md)　自动化回调测试全绿，为什么用户看不到裁剪完成按钮？

### 用一条命令复现

准备 Node.js 20+、JDK 17 和包含两个旧版本的完整 Git 克隆。在仓库根目录运行以下命令。脚本自建临时 JPEG，无需手机、Android SDK 或私人照片。

```sh
node tests/photo-safety/run.mjs --compare
```

| 检查场景 | v4.0.3 和 v4.1.0 源码 | 当前源码 |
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

5.0.0 发布时，Android 5.0、15、16 模拟器各通过 18 项设备测试，覆盖相机输出防覆盖、取消、单张裁剪时页面重建、EXIF 旋转副本、选图数量和两种压缩器。Android 15 上另行操作了系统选图、拍照、裁剪保存与取消。尚未覆盖厂商真机、低内存大图、进程被杀和云端 URI 断流。

## 维护已有应用

**5.0.0 批量裁剪提醒**　自行指定输出时，第一张的目标可能覆盖下一张的原图。请为每项分配独立的新目标。参见[安全用法和回归测试](docs/android-build.md#批量裁剪怎样保护原图)。

- **排查风险**　按[迁移清单](docs/migration.md)检查调用顺序、输入归属、压缩配置和上传前校验。
- **查找旧 API**　[拍照与选图](docs/legacy-4.x.md#获取图片) · [裁剪](docs/legacy-4.x.md#裁剪图片) · [压缩](docs/legacy-4.x.md#压缩图片) · [示例工程](simple/)
- **反馈差异**　[提交合成图片能复现的案例](https://github.com/crazycodeboy/TakePhoto/issues/new)，附版本、机型、Android 版本和调用顺序。请隐去私人路径与照片。

如果这套检查能帮你做代码审查，可以用 **Star** 收藏。想继续看 AI 辅助维护老项目的实验和 Android 真机验证，欢迎在 GitHub 关注作者 [@crazycodeboy](https://github.com/crazycodeboy)。
