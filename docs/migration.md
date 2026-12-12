# 维护 TakePhoto 4.x 应用时，先确认谁能改写原图

[首页](../README.md) · [5.0.0 接入与接口变更](android-build.md) · [4.x 接口](legacy-4.x.md) · [对照用例](../tests/photo-safety/PhotoSafety.java)

如果线上应用只能先改一处，**让旧版压缩器只接触应用可丢弃的副本**。若暂时做不到，可以先停用存在风险的压缩入口。将 `enableReserveRaw` 改回默认值 `true` 可以减少主动删除，仍需防范旧版在缓存目录不可用时写回输入。

## 1. 确认应用实际运行的代码

| 线索 | 要核对的内容 |
| --- | --- |
| [v4.0.3](https://github.com/crazycodeboy/TakePhoto/tree/v4.0.3/takephoto_library/src/main/java/com/jph/takephoto) | 源码包名 `com.jph.takephoto` |
| [v4.1.0](https://github.com/crazycodeboy/TakePhoto/tree/v4.1.0/takephoto_library/src/main/java/org/devio/takephoto) | 源码包名 `org.devio.takephoto` |
| 本地 AAR、内部镜像或复制的 Java 文件 | 比对实际依赖树、归档哈希、来源及本地修改。相同版本号或包名无法证明来源一致 |

先保留可以回滚的构建和缓存。搜索 `onEnableCompress`、`enableReserveRaw`、`onPickMultiple` 和 `setCorrectImage`，画出一次请求从输入到清理的顺序。区分内置压缩和 `CompressConfig.ofLuban`。只在主仓库更新代码不会改变已经打包的应用。

## 2. 用合成图片做回归

在完整仓库中运行 `node tests/photo-safety/run.mjs --compare`，用同一套断言检查两代源码与当前分支。再用测试专用目录在自己的应用里核对以下场景。每次都记录输入文件是否存在、字节内容、回调、输出路径与实际字节数。

| 操作 | 应当观察到的行为 |
| --- | --- |
| 先拍照并取消，复用实例直接多选，关闭保留原图 | 相册来源为 `OTHER`，输入不变。再把取消换成拍照成功重试 |
| 让内置压缩器处理内容损坏的相机副本 | 回调失败，即便显式关闭保留原图，也不能删除输入 |
| 在隔离的测试缓存中用普通文件占用 `takephoto_cache` 这个名字 | 失败时不写回输入。开启和关闭质量压缩各试一次 |
| 从两个目录分别选择内容不同的 `photo.jpg` | 输出可读、互不覆盖，逐一对应输入 |
| 开启质量压缩，设置难以满足的 `maxSize` | 成功时最终字节数不超限，无法满足时明确失败 |
| 让相机返回成功但空文件 | 明确回调失败，避免将空图片传入下一步 |
| 裁剪前放入一张旧图，再取消并返回空 Intent 或缩略图 | 仅回调取消，不交付旧图，输入与旧目标字节不变 |
| 在拍照后、结果返回前重建页面 | 请求 ID、输出 URI 和来源能关联，旧请求不会处置新请求的文件 |

5.0.0 保留默认的 `enableReserveRaw(true)`。显式设为 `false` 时，单张相机输入在压缩成功且产物为另一个非空文件后仍可能被删除。内置压缩器把结果写入独立的 `.jpg` 缓存文件。不要用原文件名推断输出路径。需要长期保存的结果应先转存到应用管理的位置。

**兼容性变化**　启用质量压缩时，超过字节上限的结果会进入失败回调。空选择结果可能没有 `TResult.getImage()`，失败处理要允许空值。直接调用 `TFileUtils.getPhotoCacheDir` 的代码需处理 `null`。该方法在成功时已创建独立的临时文件。

## 3. 按入口迁移到 AndroidX

如果继续使用 TakePhoto，请先阅读 [5.0.0 接入指南](android-build.md)，核对 API 21、AndroidX、输出目录与权限要求。下表也适用于希望自行接入平台组件的应用。

先选风险最高或使用最多的一个入口，保留回滚开关。新流程稳定后，检查合并后的清单，再移除不再需要的权限、Provider 与旧依赖。

| TakePhoto 旧入口 | 替换方式与验收重点 |
| --- | --- |
| `onPickFromGallery` | 用 [PickVisualMedia](https://developer.android.com/training/data-storage/shared/photo-picker) 接收选中的 URI。测试取消、远端照片与读取失败 |
| `onPickMultiple` | 用 [PickMultipleVisualMedia](https://developer.android.com/training/data-storage/shared/photo-picker) 并再次校验数量。回退到 `ACTION_OPEN_DOCUMENT` 时系统会忽略选择上限 |
| `onPickFromDocuments` | 用 [OpenDocument](https://developer.android.com/training/data-storage/shared/documents-files) 和流读取。跨重启任务应按授权能力持久化访问权限，或在授权有效时创建私有副本 |
| `onPickFromCapture` | 为每次拍照准备单独的内容 URI，交给 [TakePicture](https://developer.android.com/reference/androidx/activity/result/contract/ActivityResultContracts.TakePicture)。检查取消、零字节文件和方向 |
| `…WithCrop`、`onEnableCompress` | 把裁剪与压缩分开。先确认格式、方向、透明度和动画策略，再分配不同输出，上传前校验文件类型、字节数与可读性 |
| `TResult` 和字符串路径 | 以 URI 传递来源，另存请求 ID 和输出归属。[Activity Result API](https://developer.android.com/training/basics/intents/result) 之外还要保存恢复业务所需的状态 |

## 4. 反馈设备差异

JVM 实验不能覆盖相机应用差异、存储权限、真实进程重建或 Android 编解码器。开启自动纠偏时，[v4.1.0 的旋转逻辑](https://github.com/crazycodeboy/TakePhoto/blob/v4.1.0/takephoto_library/src/main/java/org/devio/takephoto/uitl/ImageRotateUtil.java) 可能修改输入。5.0.0 改为旋转副本。参见[模拟器验证和限制](android-build.md)。裁剪、Luban 与纠偏请分别用副本验证。

[报告问题](https://github.com/crazycodeboy/TakePhoto/issues/new)时，以下信息比一张私人照片更能帮助定位。

```text
源码版本或制品来源、设备和 Android 版本、应用 target SDK
拍照或选图顺序、是否复用实例、是否跨页面重建
压缩器、保留原图设置、大小上限、是否裁剪和纠偏
合成图片的生成方式、输入输出的大小与内容是否相同
预期回调和实际回调
```

请移除账号、私人路径、原始照片、位置元数据和访问凭据。
