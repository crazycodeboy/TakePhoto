# 从源码运行 TakePhoto AndroidX 分支

[首页](../README.md) · [旧项目迁移清单](migration.md) · [Android 测试](../takephoto_library/src/androidTest/java/org/devio/takephoto/ImageFlowTest.java) · [JVM 快速检查](../tests/photo-safety/README.md)

这里的示例和库一起从源码构建。旧版 Maven 坐标没有更新。首次尝试请使用测试工程和合成图片，保留原应用的依赖与回滚开关。

## 构建和验证

使用 JDK 17，安装 Android SDK Platform 36、Build Tools 35.0.0 和 Platform Tools。配置 `JAVA_HOME` 与 `ANDROID_HOME`，或在本地 `local.properties` 指定 `sdk.dir`。仓库自带 Gradle 8.14.3 Wrapper，使用 [Android Gradle Plugin 8.10.1](https://developer.android.com/build/releases/past-releases/agp-8-10-0-release-notes)。首次解析依赖需要网络。

在仓库根目录执行。Windows PowerShell 将 `./gradlew` 换成 `.\gradlew.bat`。

```sh
./gradlew :takephoto_library:assembleRelease :simple:assembleDebug
./gradlew :takephoto_library:lintDebug :simple:lintDebug
```

- 示例 APK 位于 `simple/build/outputs/apk/debug/simple-debug.apk`。连接一台测试设备后运行 `./gradlew :simple:installDebug`。
- 库 AAR 位于 `takephoto_library/build/outputs/aar/takephoto_library-release.aar`。它不包含所有第三方依赖。试集成时参考[示例的模块依赖](../simple/build.gradle)和[库依赖](../takephoto_library/build.gradle)，保留传递依赖和仓库配置。
- 在 Android 15 / API 35 模拟器上运行以下测试。测试宿主接管外部 Activity 的返回，实际使用 Android 的 FileProvider、图片编解码器、EXIF、主线程及页面重建。真实应用交互需另测。

```sh
./gradlew :takephoto_library:connectedDebugAndroidTest
```

也可以构建和安装独立测试 APK，直接使用系统测试运行器。

```sh
./gradlew :takephoto_library:assembleDebugAndroidTest
adb install -r -t takephoto_library/build/outputs/apk/androidTest/debug/takephoto_library-debug-androidTest.apk
adb shell am instrument -w org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
```

## 迁移时要调整什么

1. **依赖和 Fragment**　库声明 minSdk 14，示例 minSdk 21、targetSdk 35。这些值描述构建配置。实际设备覆盖见[维护手记 02](notes/02-cancelled-crop.md)。旧 Support Fragment 和 FragmentActivity 调用方需迁移到 [AndroidX](https://developer.android.com/jetpack/androidx/migrate) 并重新编译。旧图库、裁剪和 Luban 依赖仍使用 Jetifier。
2. **相册和文档**　API 29 起相册走 AndroidX [Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker) 合约，系统不可用时可回退到文档选择器。旧的自带相册开关只影响低版本分支。文档入口使用 `ACTION_OPEN_DOCUMENT`。返回的内容 URI 按顺序复制到应用缓存，超过数量限制或读取失败时整次报错。缓存路径随时可能失效，长期使用前请自行转存。
3. **拍照与裁剪**　每次都分配新目标。内置 [FileProvider 配置](../takephoto_library/src/main/res/xml/file_paths.xml)只分享 `cacheDir/takephoto_cache/` 和 `getExternalFilesDir(DIRECTORY_PICTURES)/TakePhoto/`。请将旧的共享存储绝对路径换成应用目录。当前不支持任意第三方内容 URI 作为输出。相机直拍使用调用方指定的输出，请勿传已有照片。检查图片尺寸可拒绝空文件，无法识别预先放在该路径的有效旧图。
4. **取消与失败**　取消裁剪只触发 `takeCancel()`，即使返回缩略图。批量中途取消不交付部分结果，已经完成的文件不做事务回滚。重建后可以继续单张裁剪，无法恢复完整队列的批次会失败。失败结果可能没有首图。应用应处理失败、取消和缓存清理。
5. **纠偏与清理**　`ImageRotateUtil.correctImage` 现返回 `Uri`，可抛出 `TException`。直接调用该方法的代码需要处理返回值与异常，旧二进制需重编译。旋转 90°、180° 或 270° 时写入新的 JPEG，`getOriginalPath()` 可能指向纠偏副本。纠偏不保证保留所有元数据。`enableReserveRaw(false)` 仍可能在成功压缩后删除单张相机输入。需要留存时保持默认值并另行保存。

集成后请检查应用的合并清单。示例的 `READ_EXTERNAL_STORAGE` 和 `WRITE_EXTERNAL_STORAGE` 均限定到 API 28，拍照仍需相机权限。其他模块也可能声明存储权限，单看库清单无法确认最终权限范围。

### 为拍照分配独立输出

以下代码放在已接好 TakePhoto 回调和权限处理的 Activity 中。`createPhotoFile` 成功时会创建一个空 JPEG 目标。相机取消后由调用方处理自己创建的空目标。

```java
File output = TFileUtils.createPhotoFile(this);
if (output == null) {
    Toast.makeText(this, "无法创建照片缓存", Toast.LENGTH_SHORT).show();
    return;
}
getTakePhoto().onPickFromCapture(Uri.fromFile(output));
```

`TFileUtils` 位于 `org.devio.takephoto.uitl`。传入的文件 URI 会在发送系统相机 Intent 前转换为内容 URI。更多接线见[示例](../simple/src/main/java/org/devio/simple/CustomHelper.java)。

## 依赖与发布边界

[仓库配置](../settings.gradle)仅允许三个固定版本从历史镜像解析。它们是 `lib_crop:1.0.0`、`multipleimageselect:1.0.5` 和 `advancedluban` 的 `library:1.3.2`。[校验清单](../gradle/verification-metadata.xml)固定这三组 AAR 和 POM 的 SHA-256，其他依赖未纳入该清单。摘要用于发现内容变化，无法证明历史来源或镜像未来可用。校验异常时先核对来源。

发布前仍需验证旧设备、厂商相机、低内存大图、云端 URI、进程被杀后的恢复、Luban 以及更多机型上的内置裁剪器。
