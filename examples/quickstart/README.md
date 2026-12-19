# TakePhoto 5.0.3-dev Quickstart

此开发版依赖随示例在本地构建，尚未发布到 Maven Central。
This development build uses the bundled local Maven repository.

Android 5.0+ · AndroidX · Java · JDK 17 · Android SDK 36 · Build Tools 35.0.0

## 检查拍照 / Test capture

连续拍两张，第三次按取消，再重新拍摄并确认。取消后应保留上次预览。确认后若提示取消或失败，请记录返回码和输出字节数（如有），无需上传照片。

Take two shots, cancel the third and confirm a fourth. The previous preview should survive cancellation. If confirmation fails, note the result code and byte count when shown. Keep personal photos private.

## 用示例图检查压缩 / Try a generated picture

在 TakePhoto 源码根目录执行以下命令。第一步生成本地 Maven 仓库，第二步编译独立示例。Windows 使用 `gradlew.bat`。

From a source checkout, build the local repository first. The sample consumes
`com.geekailab:takephoto:5.0.3-dev` as a Maven dependency, without a project link.

```sh
./gradlew :takephoto_library:releaseBundle
./gradlew -p examples/quickstart assembleDebug assembleRelease
```

如果已解压独立示例 ZIP，直接打开 `TakePhotoQuickstart`。在该目录连接测试设备后运行 `./gradlew installDebug`。ZIP 自带 TakePhoto，首次构建仍需联网下载 Gradle 和 AndroidX 等依赖。

From an extracted ZIP, run `./gradlew installDebug` inside `TakePhotoQuickstart`.
Launch the app to see the generated landscape, dimensions and measured JPEG size.
Tap **Transparent PNG** to generate a circular avatar with transparent corners and a translucent rim. Use **JPEG landscape** to switch back. The displayed format comes from the decoded output. GIF files within the limits retain the entire animation, while the preview shows the first frame.

Try the camera or picker with disposable photos. The app does not upload images.
The release build uses R8 and is unsigned.

启动应用会在本机绘制插画。对比输入和输出的尺寸、字节数，点“透明 PNG”生成带半透明边框的圆形头像，再点“JPEG 风景图”对比两种输出。64 KiB 是上限，小图转换成 JPEG 后可能增大。无法满足上限时会显示失败。

## 仅验证线上依赖 / Check Maven Central

在解压的示例目录执行下面的命令。此选项跳过本地仓库，即使 ZIP 自带 AAR，也不会用它代替线上版本。

Run this to disable the local TakePhoto repository.
For a source checkout, add `-p examples/quickstart` after `./gradlew`.

```sh
./gradlew -PtakePhotoFromCentral=true --refresh-dependencies assembleDebug assembleRelease
```

[MainActivity](src/main/java/org/devio/takephoto/quickstart/MainActivity.java) · [Integration and migration](https://github.com/crazycodeboy/TakePhoto/blob/v5.0.2/docs/android-build.md)
