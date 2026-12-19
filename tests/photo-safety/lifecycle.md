# 页面重建、连续操作和多图失败回归

[RequestLifecycleTest](../../takephoto_library/src/androidTest/java/org/devio/takephoto/RequestLifecycleTest.java) 用临时图片测试 Android 的实际状态序列化、FileProvider、系统编解码器以及两种压缩模式。测试控制外部相机、选图器和裁剪器的返回值。无需私人照片或外部存储权限。

## 在专用模拟器上运行

沿用[设备测试环境](README.md#android-verification)。以下命令假设只连接一台模拟器。Windows 使用 `gradlew.bat`。安装前确认是测试设备，避免覆盖其他应用的测试包。

```sh
./gradlew :takephoto_library:assembleDebugAndroidTest
adb install -r -t takephoto_library/build/outputs/apk/androidTest/debug/takephoto_library-debug-androidTest.apk
adb shell am instrument -w -e class org.devio.takephoto.RequestLifecycleTest org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
```

| 操作 | 主要断言 |
|---|---|
| 第一张和第二张裁剪期间分别重建 Activity | 进度、来源、顺序、压缩选项正确，最终只成功一次 |
| 重建 Fragment 后交付选图结果 | 旧实例不收结果，新实例只收一次 |
| 旧相机、选图器或上一张裁剪迟到 | 不消耗新结果，不覆盖目标，不删除原图 |
| 在复制、校正或压缩回调前保存状态并结束页面 | 新实例从 Parcel 读回输入，恢复处理，无多余副本 |
| 完成第一张后丢失文件，或用户取消第二张 | 缺失时失败，取消时保留已完成文件，未完成目标不被替换 |
| 第二张解码失败或多选结果无法满足字节限制 | 调用前后缓存文件集合相同，原图仍在，没有部分成功路径 |

## 分两个进程继续批量裁剪

在同一台模拟器、同一 APK 上按顺序执行以下两条命令。中间不要重装或清空应用数据。

```sh
adb shell am instrument -w -e class org.devio.takephoto.RequestLifecycleTest#batchCheckpoint -e checkpoint save org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class org.devio.takephoto.RequestLifecycleTest#batchCheckpoint -e checkpoint restore org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
```

两个进程都应返回 `OK (1 test)`。第一个进程完成第一张，并把等待第二张结果时的 Bundle 序列化到测试缓存。第二个进程校验进程标识已变化，恢复队列并验证两张图片的路径和顺序，最后移除测试状态。测试使用同版本临时 Parcel 模拟状态交接，应用无需自行保存 Parcel。该测试没有触发系统低内存回收，也没有验证厂商相机保留 URI 授权的行为。
