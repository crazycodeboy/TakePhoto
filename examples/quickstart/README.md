# TakePhoto 5.0.0 Quickstart

**Android 5.0+ · AndroidX · Java · JDK 17 · Android SDK 36 · Build Tools 35.0.0**

解压 GitHub Release 的示例包，打开 `TakePhotoQuickstart` 目录，连接测试设备后运行 `./gradlew installDebug`。Windows 使用 `gradlew.bat installDebug`。首次构建需联网。启动 TakePhoto 后会自动绘制一张插画，并展示输入文件、JPEG 输出的真实大小和像素尺寸。可以重新运行、选图或调用系统相机。仅保存在缓存中，示例没有上传功能。压缩上限为 64 KiB，无法满足时会显示失败。请用可丢弃的测试照片。

Open the extracted `TakePhotoQuickstart` folder in Android Studio, or set `ANDROID_HOME` and run `./gradlew installDebug`. Use `gradlew.bat` on Windows. Start TakePhoto on the device. It draws an original landscape and measures its JPEG conversion locally. No personal photo is needed. The size limit is a ceiling, so a small input can grow. A failed request never authorizes an upload.

The release ZIP contains the TakePhoto Maven repository. The initial build still downloads Gradle, AndroidX and other dependencies from their upstream repositories. To build this example from a Git clone, start at the root of TakePhoto.

```sh
./gradlew :takephoto_library:releaseBundle
./gradlew -p examples/quickstart assembleDebug assembleRelease
```

See [MainActivity](src/main/java/org/devio/takephoto/quickstart/MainActivity.java) for request setup and result handling. The release build runs R8 and is unsigned. See the [integration guide](https://github.com/crazycodeboy/TakePhoto/blob/v5.0.0/docs/android-build.md) for Gradle settings and 4.x migration.
