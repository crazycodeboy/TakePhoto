# TakePhoto 5.x 接入与迁移

[首页](../README.md) · [4.x 风险排查](migration.md) · [完整示例](../examples/quickstart/src/main/java/org/devio/takephoto/quickstart/MainActivity.java) · [发布页与校验文件](https://github.com/crazycodeboy/TakePhoto/releases/tag/v5.0.4)

**升级前先确认最低系统要求。** 5.0.4 需要 Android 5.0（API 21）及以上、AndroidX 和重新编译。仍支持 API 14–20 的应用可先保留旧版，按[原图保护清单](migration.md)隔离输入，评估提高最低版本的影响。为旧入口留好回滚开关。

## 先跑起来

下载[5.0.4 独立示例 ZIP](https://github.com/crazycodeboy/TakePhoto/releases/download/v5.0.4/takephoto-5.0.4-quickstart.zip)，核对发布页的 `SHA256SUMS.txt` 后解压。用 Android Studio 打开 `TakePhotoQuickstart`，选择 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。也可以设置 `JAVA_HOME` 与 `ANDROID_HOME`，连接测试设备后在这个目录执行 `./gradlew installDebug`。Windows 请用 `gradlew.bat`。

首次构建需要网络。打开 TakePhoto，应用会在本机生成一张插画。切换“JPEG 风景图”和“透明 PNG”检查透明度和 64 KiB 上限，或用“选择照片”和“拍照”测试回调。输入已经很小时，转换为 JPEG 可能增大文件。实际字节数与像素尺寸以设备为准。

## Add to an Android app

### 5.0.4 · Maven Central

Use AndroidX and minSdk 21+. Add the repositories to your existing settings and the dependency to your app module. No local ZIP is required. When upgrading from 5.0.0, replace the old dependency and remove its dedicated local repository. Java imports are unchanged.

**1.** 在 `settings.gradle.kts` 或 `settings.gradle` 中合并以下仓库配置。

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

**2.** 在 `gradle.properties` 启用 `android.useAndroidX=true`。将下面的依赖加入应用模块。升级时替换 `io.github.crazycodeboy:takephoto:5.0.0` 并移除专用于旧 ZIP 的仓库，避免两个版本同时进入 APK。

```kotlin
dependencies {
    implementation("com.geekailab:takephoto:5.0.4")
}
```

需要本地仓库时，可下载 [5.0.4 Maven ZIP](https://github.com/crazycodeboy/TakePhoto/releases/download/v5.0.4/takephoto-5.0.4-maven.zip)，核对 [SHA-256](https://github.com/crazycodeboy/TakePhoto/releases/download/v5.0.4/SHA256SUMS.txt) 后解压到项目根目录。参考[示例配置](../examples/quickstart/settings.gradle)将 `com.geekailab:takephoto` 限定到 `takephoto-repo`。继续使用 5.0.0 时请看[原版 ZIP 指南](https://github.com/crazycodeboy/TakePhoto/blob/v5.0.0/docs/android-build.md)。

**3.** 在继承 `org.devio.takephoto.app.TakePhotoActivity` 的页面，每次请求前配置压缩。下面的两个入口共用一套回调。原始包名保留了 `uitl` 的拼写。完整的状态保存、成功、取消和失败处理见 [MainActivity.java](../examples/quickstart/src/main/java/org/devio/takephoto/quickstart/MainActivity.java)。

```java
import android.net.Uri;
import java.io.File;
import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.uitl.TFileUtils;

// Inside a TakePhotoActivity
private void choosePhoto() {
    CompressConfig config = new CompressConfig.Builder()
        .setMaxPixel(1440).setMaxSize(64 * 1024).create();
    getTakePhoto().onEnableCompress(config, false);
    getTakePhoto().onPickFromGallery();
}

private void capturePhoto() {
    File output = TFileUtils.createPhotoFile(this);
    if (output == null) {
        takeFail(null, "Photo cache unavailable");
        return;
    }
    getTakePhoto().onPickFromCapture(Uri.fromFile(output));
}
```

`choosePhoto()` 在 `takeSuccess(TResult)` 中读取 `result.getImage().getCompressPath()`。上面的 `capturePhoto()` 没有启用压缩，成功时读取 `getOriginalPath()`。如果也需要压缩，请同样在启动相机前调用 `onEnableCompress`。等待上一次回调结束再发起下次请求。只在成功时消费结果，失败可能没有首图。取消、失败或输出文件不可读时不要上传。长时间保存前先转存，缓存可能被系统回收。

## 4.x 迁移检查

| 变化 | 应用侧操作 |
| --- | --- |
| 包名与 ABI | 4.0.3 的 `com.jph.takephoto` 改为 `org.devio.takephoto`，与 4.1.0 的主包名一致。将 Support Fragment 迁到 AndroidX。重新编译直接使用辅助类的代码。旧图库专用类型和转换方法已移除。 |
| 相册与文档 | 单选和多选使用 AndroidX [Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker)，不可用时由合约回退。`setWithOwnGallery` 已废弃且不再切换图库。文档入口使用 `ACTION_OPEN_DOCUMENT`。应用缓存保存选中项的副本，超量、无法读取或无法识别尺寸会失败。 |
| 权限与输出 | 本库不声明相机和整库读写权限。系统相机负责拍摄，若宿主声明了 `CAMERA`，仍需处理授权。检查合并清单中的其他库。使用 `TFileUtils.createPhotoFile` 分配新目标，相机直拍拒绝非空目标。调用方负责清理自己创建的空文件。 |
| FileProvider | 权限域为 `${applicationId}.takephoto.fileprovider`。[路径配置](../takephoto_library/src/main/res/xml/takephoto_file_paths.xml)仅涵盖 `cacheDir/takephoto_cache/` 与 `getExternalFilesDir(DIRECTORY_PICTURES)/TakePhoto/`。不支持任意第三方输出 URI。 |
| 裁剪 | `setWithOwnCrop(true)` 使用 CanHub。为每次裁剪分配新目标。完成后会替换该目标，取消不会把旧目标当结果。批量操作中已经写入的项目不会回滚。重建后可继续单张裁剪，无法恢复完整队列的批次会失败。集成了其他 CanHub 版本的应用应复核合并清单和 Provider 配置。 |
| 纠偏与清理 | `ImageRotateUtil.correctImage` 返回 `Uri` 并可能抛出 `TException`。旋转写入 JPEG 副本，元数据可能变化。默认保留原图。`enableReserveRaw(false)` 仍可能在成功压缩后删除单张相机输入。 |
| 体积控制 | `setMaxSize` 单位是字节。内置质量压缩开启时，达不到上限会失败。像素采样可能比上限更小。Luban 由新版适配器提供，宽高及字节上限应为正数。用测试图验证清晰度、大小和方向。 |

## 批量裁剪怎样保护原图

**5.0.0 使用建议**　直接调用 `onCrop(MultipleCrop, options)` 时，如果第一张的输出指向第二张的输入，完成第一张就会替换第二张原图。此时取消后续操作也无法恢复。只比较同一行的输入和输出会漏掉这种情况。

用 `MultipleCrop.of(inputs, activity, TImage.FromType.OTHER)` 让库为每项分配独立的临时路径。系统多选裁剪入口已使用自动分配。自行指定输出时，给每一项创建新文件，所有目标互不重复且避开整批输入。发起请求后不要再修改传入的列表。成功时从回调的 `TResult.getImages()` 读取结果。

**自 5.0.1 起的额外检查**　启动第一张裁剪前，库会复制列表并比较本地文件和 TakePhoto FileProvider URI 对应的规范路径。发现输入输出冲突或重复目标时整批回调一次 `takeFail`。同一张原图可以裁两次，只要输出各自独立。第三方内容 URI 可能无法映射到本地路径，仍应始终使用新目标。这项检查尚未包含在 5.0.0 下载包中。

用 [ImageFlowTest](../takephoto_library/src/androidTest/java/org/devio/takephoto/ImageFlowTest.java) 的 `batchCannotOverwriteTheNextInputThroughAProviderAlias` 可复现。测试用程序生成红、蓝两张 JPEG，把蓝图的 TakePhoto 内容 URI 设为红图的输出，用 SHA-256 核对原图。请勿用个人照片测试覆盖行为。

## 压缩与选图（5.0.4）

开启进度框后，结束 Activity 或移除 Fragment 会释放窗口。收到截断 JPEG 时请在失败回调中提示重新选择，避免沿用上一次的上传列表。详见[升级与复测](releases/5.0.4.md)。

## 拍摄和裁剪（5.0.3）

相机返回成功后请等待最终回调。把 `setCorrectImage(true)` 放在每次拍照或选图之前，纠正带 EXIF 方向的 JPEG 和 PNG。压缩时会按方向处理像素，显示或上传时无需重复旋转。内置裁剪可同时设置比例与输出尺寸上限，透明图请选择 PNG 目标。详见[升级清单](releases/5.0.3.md)。

## 重建页面和连续选图（5.0.2）

从 5.0.1 升级时，先看[格式、回调与恢复清单](releases/5.0.2.md)。

- 继承 `TakePhotoActivity` 或 `TakePhotoFragment` 时保留父类生命周期调用。自行集成时，把同一页面的 `onCreate`、`onSaveInstanceState`、`onActivityResult` 原样转发给同一个 TakePhoto 实例。每次重建页面创建新实例，传入保存的状态。
- 不要只转发固定的请求码。第一次启动各操作沿用原码，后续启动和批量裁剪下一张会使用 `0x4000` 至 `0x7fff` 范围内的码。宿主自行发起其他请求时应避开这个范围。库只消费当前等待的结果一次。
- 每次操作前单独配置压缩和方向校正。等待成功、失败或取消后再发起下一次操作。若提前启动新请求，旧的异步处理结果会被丢弃，已启动的批量裁剪会先报告一次失败。已完成的裁剪保留在原目标上。
- 页面重建后，裁剪会检查已完成的文件及当前目标，后台复制、校正和压缩可以从保存的输入重新执行。临时授权过期、缓存被清除或输入丢失都可能导致失败。请在成功回调后再持久化应用需要的结果。
- 多图压缩只有在整批成功后才返回新路径。失败会清理本次生成的压缩文件。直接多选后压缩失败时也会清理内部选图副本，失败结果的图片列表为空。不要从失败回调读取临时路径。

可在专用模拟器上复现[重建、跨进程恢复和缓存清理](../tests/photo-safety/lifecycle.md)。

## 从源码构建

维护者可另行[生成 Maven Central 签名包](maven-central.md)。普通构建无需签名密钥。

源码使用 Gradle 8.14.3、Android Gradle Plugin 8.10.1 和 JDK 17。依赖从 Google Maven 和 Maven Central 解析。运行下列命令会在项目构建目录生成 Maven 仓库和两份 ZIP，无需发布凭据，也不会推送到远端。

```sh
./gradlew :takephoto_library:quickstartBundle :simple:assembleDebug
./gradlew -p examples/quickstart assembleDebug assembleRelease
./gradlew :takephoto_library:lintDebug :simple:lintDebug
# With a connected test emulator
./gradlew :takephoto_library:connectedDebugAndroidTest
```

- `takephoto_library/build/distributions/` 存放 ZIP。`examples/quickstart` 只通过 Maven 坐标消费库，release 构建执行 R8 且未签名。
- `simple` 用于切换多选、裁剪、压缩和纠偏配置。`simple/build/outputs/apk/debug/simple-debug.apk` 仅供测试。
- [设备回归](../takephoto_library/src/androidTest/java/org/devio/takephoto/ImageFlowTest.java)使用真实 Android 文件、编解码器、EXIF 和回调，测试宿主控制外部 Activity 的返回。GitHub Actions 构建设备测试 APK，设备测试另行运行。
- 厂商相机、系统在任意时点杀进程、极端内存压力、云端 URI 断流仍需在目标设备上验证。请用合成图片[报告可复现的差异](https://github.com/crazycodeboy/TakePhoto/issues/new)，附 SDK、版本、调用顺序与回调结果，移除本地路径、照片与定位信息。
