# 取消拍照后再选图，为什么压缩成功了，原图却没了？

TakePhoto 维护手记 01 · [项目首页](../../README.md) · [Run this experiment in English](../../tests/photo-safety/README.md)

同样的相册图片，同样的压缩配置，仅在选图前多做一步“打开相机再取消”，结果就变了。

```text
v4.1.0   prior=fresh   callback=success source=null   original=unchanged
v4.1.0   prior=cancel  callback=success source=CAMERA original=missing
Local    prior=cancel  callback=success source=OTHER  original=unchanged
```

这三行来自仓库里的[回归实验](../../tests/photo-safety/PhotoSafety.java)。三次选图都成功了。第二行里，已经取消的相机请求留下了一个 `CAMERA` 标记，随后选中的可写相册文件被当成相机输入删除了。

**还在用 4.x 的应用，先让旧压缩器处理可丢弃的副本。** 这个删除场景要求显式关闭保留原图。默认保留原图时，另有缓存失败可能导致写回输入的风险。[查看排查清单](../migration.md)

## 改变一个条件，保留一个对照

TakePhoto 的[第一次提交](https://github.com/crazycodeboy/TakePhoto/commit/31b19483a328e71b8468b21f5b8bc0da5fe8c39f)在 2015 年。这次让 AI 辅助阅读旧代码、追踪文件删除路径、编写测试和准备补丁。最有用的一步，是把“上一次拍照会影响下一次选图”这个猜想变成可以推翻的实验。

用同一份生成规则准备测试图片。每组都在一个实例里执行，最后调用 `onPickMultiple`，实际只选一张可写的合成 JPEG，不裁剪，开启内置压缩并设置 `enableReserveRaw(false)`。三组的区别只有选图之前发生过什么。

| 选图前的操作 | v4.0.3 和 v4.1.0 | 修复分支 |
| --- | --- | --- |
| 新实例直接多选 | 来源为空，原图不变 | `OTHER`，原图不变 |
| 拍照取消后多选 | `CAMERA`，原图消失 | `OTHER`，原图不变 |
| 拍照成功后多选 | `CAMERA`，原图消失 | `OTHER`，原图不变 |

第一行很容易被忽略。只用一个新实例测一次，检查文件还在，测试就通过了。再查来源，才会发现它根本没被设置。**如果只在取消回调里重置状态，第三行仍然会失败。**

## 跟着一个字段读源码

1. v4.1.0 的[拍照入口](https://github.com/crazycodeboy/TakePhoto/blob/d0141dde21b2e3b5fd1f7e52bfc7330f6d399757/takephoto_library/src/main/java/org/devio/takephoto/app/TakePhotoImpl.java#L373-L378)把实例字段 `fromType` 设为 `CAMERA`。
2. [直接多选入口](https://github.com/crazycodeboy/TakePhoto/blob/d0141dde21b2e3b5fd1f7e52bfc7330f6d399757/takephoto_library/src/main/java/org/devio/takephoto/app/TakePhotoImpl.java#L261-L275)没有给这个字段赋值。[构造结果](https://github.com/crazycodeboy/TakePhoto/blob/d0141dde21b2e3b5fd1f7e52bfc7330f6d399757/takephoto_library/src/main/java/org/devio/takephoto/app/TakePhotoImpl.java#L237-L250)时沿用了旧值。
3. [压缩后的清理代码](https://github.com/crazycodeboy/TakePhoto/blob/d0141dde21b2e3b5fd1f7e52bfc7330f6d399757/takephoto_library/src/main/java/org/devio/takephoto/app/TakePhotoImpl.java#L439-L476)读取的也是实例状态。设置了不保留原图时，成功和失败分支都可能走到删除。

[修复后的请求处理](../../takephoto_library/src/main/java/org/devio/takephoto/app/TakePhotoImpl.java)让多选明确标记来源，在请求结束时清理状态。只有明确允许删除、压缩成功、结果为单张相机输入，并且[输出是另一个非空文件](../../takephoto_library/src/main/java/org/devio/takephoto/uitl/PhotoFiles.java)时，才尝试清理拍照输入。应用仍需确保传入的是自己有权处置的文件。

## 在另一个老项目里复用这个方法

可以给辅助审查的 AI 这样一个任务，每条推断都要能用文件状态复核。

> 找出写入、改名或删除输入文件的路径。列出每处判断文件归属的依据和状态的生命周期。以新实例为对照，再分别复用成功、失败和取消后的实例。仅使用临时目录里的合成数据。记录回调、输入字节是否变化、输出能否读取和路径是否独立。先让旧版和修复版运行相同断言，再解释差异。哪些平台行为无法模拟，也要列清楚。

本次 TakePhoto 实验的三个前置条件是新实例、拍照取消和拍照成功。压缩失败另有独立用例。运行时请用包含两个旧版提交的完整克隆、Node.js 20+ 和 JDK 17。

```sh
node tests/photo-safety/run.mjs --compare
```

脚本真实读写临时文件，使用 Java ImageIO 处理 JPEG。Android 接口使用测试替身，不能据此判断某款设备对相册文件的写权限，也没有验证真实相机、进程被杀、裁剪或 EXIF 纠偏。

[维护手记 02](02-cancelled-crop.md) 继续验证取消裁剪会不会返回旧图，并在 Android 模拟器上检查单张裁剪时的页面重建。欢迎带着[可复现案例](https://github.com/crazycodeboy/TakePhoto/issues/new)参与，或在 GitHub 关注 [@crazycodeboy](https://github.com/crazycodeboy) 的后续维护手记。
