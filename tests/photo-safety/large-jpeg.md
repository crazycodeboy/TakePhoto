# 大图内存回归测试

[LargePhotoTest](../../takephoto_library/src/androidTest/java/org/devio/takephoto/LargePhotoTest.java) 使用合成 JPEG，不需要图库权限。默认设备测试使用 2306 × 1538 的非整块尺寸检查方向、图像边界、原图摘要和缓存清理。较大的输入需要显式选择，建议在专用模拟器上运行。

`camera` 的 `mainMs` 只计入调用 `onActivityResult` 到该方法返回的时间，`totalMs` 一直计到收到结果。表盘精度为毫秒，0 表示未跨过计时刻度。用 `deferred=1` 和 `mainCallback=true` 检查异步交付。模拟器耗时随负载波动，不能据此推算真机帧率。

## 复现

先按[设备测试说明](README.md#android-verification)准备 Android SDK 与模拟器。以下命令假设只有一台测试设备在线。Windows 下用 gradlew.bat 替代 ./gradlew。

```sh
./gradlew :takephoto_library:assembleDebugAndroidTest
adb install -r -t takephoto_library/build/outputs/apk/androidTest/debug/takephoto_library-debug-androidTest.apk
```

先生成一次输入，再分别启动独立测试进程。不要把图片生成的内存开销算进被测操作。

```sh
adb shell am instrument -w -e class org.devio.takephoto.LargePhotoTest -e photoCase seed org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class org.devio.takephoto.LargePhotoTest -e photoCase camera org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class org.devio.takephoto.LargePhotoTest -e photoCase rotate org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class org.devio.takephoto.LargePhotoTest -e photoCase encode org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class org.devio.takephoto.LargePhotoTest -e photoCase sample org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class org.devio.takephoto.LargePhotoTest -e photoCase luban org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
```

默认尺寸为 6002 × 4002。要对 8002 × 6002 做全尺寸纠偏压力测试，在 seed 和 rotate 两条命令的 `-w` 后都加上 `-e megapixels 48`。合成图保存在测试应用的缓存目录中。不同 APK 对照时使用同一份测试代码、同一调试签名和 `adb install -r -t` 保留输入文件，并核对 input 摘要。切勿在个人设备上为此清除应用数据。

| 模式 | 检查内容 |
|---|---|
| camera | 在主线程重放拍照成功并开启方向校正。主线程应先返回，再在主线程单次交付校正副本。原文件摘要不变 |
| rotate | EXIF 方向 6，旋转后交换宽高、保持像素总数，检查亮暗区域及条带交界 |
| encode | 内置压缩关闭像素及质量限制，保留输入宽高 |
| sample | 内置压缩最长边 1600 像素，文件不超过 256 KiB |
| luban | 宽高分别最多 400 像素，文件不超过 128 KiB，检查纠偏方向 |

## 读取结果

先确认每次都返回 `OK (1 test)`。PHOTO 行中的 rssKiB 为处理前进程驻留内存，priorKiB 和 peakKiB 为处理前后的进程历史峰值，均来自 /proc/self/status。峰值包括应用、测试框架、原生编解码器等开销，不能当作单张位图的大小。ms 只计处理时间，不含生成输入和结果校验。每组至少交替运行三次，分别取峰值和耗时中位数，记录 Android 版本、输入摘要、输出尺寸和字节数。

大尺寸普通 JPEG 纠偏仍需要一张全尺寸输出位图。宽色域及其他格式可能使用整图解码。Luban 在同时设置宽高上限、输入 JPEG 至少 4 MiB、长边至少为目标框长边四倍且采样后不超过 2,097,152 像素时，先生成临时 PNG，再交给 Luban。缩小顺序变化可能改变纹理和输出字节，应另用业务测试图验收画质。
