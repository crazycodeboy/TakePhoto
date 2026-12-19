# Camera and orientation checks for 5.0.3

The standalone sample uses a local Maven repository. See the [Quickstart](../../examples/quickstart/README.md) for build instructions.

## Check a camera on a phone

1. Open the Quickstart and take two photos without leaving the screen. Confirm each shot. Check that the JPEG preview and sizes update.
2. Take a third shot, cancel on the review screen and verify the previous preview stays visible. Confirm another shot. You should see the new photo once.
3. Repeat in portrait and landscape, then try the front camera with a sheet of paper marked **LEFT** at one end. Compare the final file with the camera's saved output. A mirror effect in the live preview alone does not establish a file orientation bug.
4. If confirmation acts like cancellation, record the phone model, Android version, camera app/version, action, result code and output byte count if available. The sample shows these last two values on a failed return or when cancellation leaves bytes. Do not share personal photos, paths or location metadata.

An empty result Intent is valid when the camera writes to the requested URI. After RESULT_OK the worker checks the file type, dimensions and stable nonzero length and an end marker. The retry delays total 1,000 ms at most, excluding I/O and scheduling. A file still missing or unreadable then fails. These checks cannot guarantee that a paused writer has finished or that every pixel is intact.

RESULT_CANCELED always calls takeCancel, even if a camera wrote bytes. Other camera error codes call takeFail. TakePhoto never promotes an unrelated URI or thumbnail from the result Intent to a full-size capture. Use a fresh output per request and clean up your own unused destinations. The Quickstart discards its cancelled temporary capture.

## Check rotation and mirroring

```java
takePhoto.setTakePhotoOptions(new TakePhotoOptions.Builder()
    .setCorrectImage(true)
    .create());
takePhoto.onPickFromGallery();
```

Set the option before each request. It also applies to camera captures, documents and multi-select. For JPEG and PNG it normalizes EXIF rotation and reflection on a private copy before delivery or cropping. The default keeps uncompressed pixels unchanged. A missing or undefined orientation does not establish which way is up.

Both compressors now apply orientation to the sampled pixels before writing JPEG or PNG. For tagged images requiring a transform, the Luban adapter uses the common encoder. Dimensions refer to the displayed orientation. Do not rotate the output a second time. Re-encoding can change metadata and JPEG quality. GIF handling and the explicit raw-file retention policy are unchanged.

## Run the regression tests

Use a dedicated Android emulator or test device. From the repository root run

```sh
node tests/photo-safety/run.mjs --compare
./gradlew :takephoto_library:connectedDebugAndroidTest
```

[ImageFlowTest](../../takephoto_library/src/androidTest/java/org/devio/takephoto/ImageFlowTest.java) controls external activity results. Its four EXIF tests use the same red, green, blue and yellow quadrants for all eight tags and check dimensions and corner colors. It also checks the original bytes, mixed selections, asymmetric bounds, duplicate results, delayed outputs, cancellation and retry. The JVM fixture independently simulates an empty camera query. Neither suite establishes how a particular manufacturer's camera returns results.
