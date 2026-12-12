# 维护手记 03 · 测试全绿，为什么用户没法完成裁剪？

[TakePhoto 首页](../../README.md) · [上一篇，取消后返回旧图](02-cancelled-crop.md) · [运行 Android 示例](../android-build.md)

给 TakePhoto 换掉旧裁剪器后，自动化测试能收到新图片，原图的 SHA-256 也没变。打开示例却发现，选完照片能拖动裁剪框，页面上没有完成按钮。

## 先看测试里的“成功”是谁发出的

这轮由 AI 辅助迁移依赖、编写回归用例和操作模拟器。排查时先看了[设备测试里的 Host](../../takephoto_library/src/androidTest/java/org/devio/takephoto/ImageFlowTest.java)。这个测试宿主截获了 `startActivityForResult`，以便向临时输出写入合成 JPEG，再把 `RESULT_OK` 或 `RESULT_CANCELED` 送给被测代码。

这种做法能稳定重现旧输出、空数据、重复回调和页面重建。一旦测试直接提供结果，用户能否按下“完成”就成了一个没有被检查的前提。

## 把这个前提单独跑一遍

1. 在 Android 15 模拟器上安装 `simple`，准备一张可丢弃的测试图，先计算输入的 SHA-256。
2. 通过系统选图进入内置裁剪。检查屏幕截图和无障碍节点，找到返回、旋转、翻转和完成。仅看到裁剪框还不能证明能保存。
3. 第一轮用完成按钮提交，检查结果页面和新文件。第二轮重新选同一张图，点击左上角返回。检查是否回到选择页，缓存中是否多出空白文件，并再次核对原图。

问题出在裁剪 Activity 使用的 `NoActionBar` 主题。新版控件将操作放进了操作栏。只给[裁剪 Activity](../../takephoto_library/src/main/AndroidManifest.xml)指定 `Theme.AppCompat.Light.DarkActionBar` 后，在这台 720 × 1280 模拟器上，完成操作的可点击区域为 `[615,56][720,152]`。点击中心附近后出现结果页。第二次取消后，缓存文件清单与取消前一致。两次操作均未改变合成原图的摘要。

[上一次](02-cancelled-crop.md)是系统导航栏挡住了按钮。这一次按钮甚至没有出现在控件树里。换组件时可以保留回调测试，再把“从用户入口开始，实际点一次保存和取消”写进发布检查。厂商相机、不同字体缩放、手势导航和后台被杀仍需另测。

如果你也在升级旧 Android 项目，可以用 **Star** 收藏这组[原图回归用例](../../tests/photo-safety/README.md)，或关注 [@crazycodeboy](https://github.com/crazycodeboy) 查看后续维护记录。
