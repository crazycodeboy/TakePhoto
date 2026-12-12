# 维护手记 02 · 用户取消裁剪，成功回调里为什么还有一张照片？

[首页](../../README.md) · [上篇，压缩后的原图去哪了](01-original-photo.md) · [运行 Android 示例](../android-build.md)

最容易漏掉的测试条件是**上一次输出还在**。把一张纯黑 JPEG 放到裁剪目标，准备一张内容不同的新照片。让模拟的裁剪页面返回 `RESULT_CANCELED` 和一个空的 `Intent`，既不写文件，也不附缩略图。

在 v4.0.3 和 v4.1.0 上，开启内置压缩后都收到了成功回调。把新生成的压缩文件解码，256 × 256 个像素全部与旧黑图相同，与新输入不同。这个实验只检查了本地文件和回调，没有上传步骤。

## 为什么先前的检查漏掉了它

[第一次排查](01-original-photo.md)把注意力放在压缩时谁能删除原图。那组检查已经通过，仍然没有覆盖裁剪页面怎样结束。这次让 AI 辅助查找哪些分支会把取消解释成成功，再用不同的返回值和旧文件状态逐项验证。把一个不带任何数据的 `Intent` 改为 `null`，旧版表现就变了。

| 返回状态 | 目标路径 | 两个旧版的结果 | 当前源码 |
| --- | --- | --- | --- |
| 取消，`Intent` 为 `null` | 不存在 | 取消 | 取消 |
| 取消，空 `Intent` | 不存在 | 可能把不存在的路径当成结果 | 取消 |
| 取消，空 `Intent` | 有旧 JPEG，开启压缩 | 成功，压缩的是旧照片 | 取消，不生成压缩结果 |
| 报告成功，本次未写入图片 | 不存在 | 成功 | 失败 |

在包含两个旧版本的完整克隆中，用 Node.js 20+ 和 JDK 17 运行以下命令。可直接检查[用例](../../tests/photo-safety/PhotoSafety.java)和[Android 接口替身](../../tests/photo-safety/fixtures.mjs)。

```sh
node tests/photo-safety/run.mjs --compare
```

把原来的 20 项检查扩为 27 项后，两个旧版各通过 8 项，第一次修复通过 22 项，当前源码通过 27 项。新增的七项也覆盖有效裁剪和批量中断。多项断言可以指向同一个错误，不能据此推算出错概率。

## 让本次写入可以被验证

[裁剪处理](../../takephoto_library/src/main/java/org/devio/takephoto/app/TakePhotoImpl.java)为每次操作分配独立临时文件。外部裁剪应用只能对指定的临时输出获得写入授权。用户取消时清理它，忽略附带的缩略图和临时内容。收到成功结果后，先检查本次输出是否有内容、能否读到图片尺寸，再在同一个目录中更名到目标。尺寸检查不能保证整张图片完整可解码。

[纠偏](../../takephoto_library/src/main/java/org/devio/takephoto/uitl/ImageRotateUtil.java)也改成生成独立副本。测试里给一张 80 × 40 的 JPEG 加上 90° EXIF 标记。处理后副本是 40 × 80，原图的 SHA-256 不变。

## 用 Android 验证回调之外的行为

> 本节记录的是 [AndroidX 预览版](https://github.com/crazycodeboy/TakePhoto/tree/d026008363f466f80210a1c3eac4374226f56558) 的旧裁剪控件。5.0.0 已更换内置组件，见[手记 03](03-crop-ui.md)。

Android 15 模拟器上的 [11 项测试](../../takephoto_library/src/androidTest/java/org/devio/takephoto/ImageFlowTest.java)使用受控的外部返回值，实际访问 FileProvider、编解码器和主线程。其中有一项让相机报告成功但交回零字节文件。第一次运行观察到 `ok`，修复后收到预期的 `fail`。另一项让页面在单张裁剪中重建，随后仍能正确交付新图。

另行操作示例应用，使用同一张合成 JPEG，检查以下路径。

1. 在系统相册选择照片，用外部裁剪工具保存，内置压缩后进入结果页。
2. 取消系统拍照，关闭裁剪和保留原图，再从多选入口选一张照片，压缩后进入结果页。
3. 选择内置裁剪工具，第一次点取消，第二次重新选图并点完成。确认前者返回选择页，后者进入结果页。

内置工具还暴露了一个回调测试看不到的问题。在 720 × 1280 的模拟器上，三键导航栏从第 1184 行像素开始，按钮原先占据 1180 至 1280 的区域。只剩 4 像素能点到。调整[裁剪布局](https://github.com/crazycodeboy/TakePhoto/blob/d026008363f466f80210a1c3eac4374226f56558/takephoto_library/src/main/res/layout/crop__activity_crop.xml)后，按钮区域移到 1084 至 1184，分别点击两个按钮的中心都得到预期结果。

每次操作后合成原图的 SHA-256 都与操作前一致。API 35 选图先创建私有副本。旧版直接处理可写文件的路径由 JVM 对照单独覆盖。这两种检查回答的问题不同。

这次尚未覆盖厂商真机、进程被杀和云端相册断流。如果你遇到相机或裁剪器返回了不同的数据，欢迎用合成图[报告版本、机型和回调顺序](https://github.com/crazycodeboy/TakePhoto/issues/new)。也可以关注 [@crazycodeboy](https://github.com/crazycodeboy)，继续看 AI 辅助维护中哪些推断经得起设备测试。
