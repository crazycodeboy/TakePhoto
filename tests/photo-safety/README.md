# Does the original photo survive compression?

TakePhoto is an Android library for taking, picking, cropping and compressing photos. This small regression suite runs its Java callback and file handling code against disposable JPEGs. You can check your checkout without an Android SDK, sample app or personal photos.

[中文说明](../../README.md) · [Test cases](PhotoSafety.java) · [Android stand-ins](fixtures.mjs) · [Migration notes in Chinese](../../docs/migration.md)

## Run from the repository root

Use Node.js 20 or later and JDK 17. Set `JAVA_HOME` to the JDK or put both `java` and `javac` on your path. No npm install is needed.

```sh
node tests/photo-safety/run.mjs --compare
```

The comparison reads the [v4.0.3](https://github.com/crazycodeboy/TakePhoto/tree/1159b02ab65029bb6af1b7adc90279ba79bfa95d) and [v4.1.0](https://github.com/crazycodeboy/TakePhoto/tree/d0141dde21b2e3b5fd1f7e52bfc7330f6d399757) sources with `git show`. Use a full clone containing both commits. The runner adjusts the test imports and stand-ins to match the older package name. The historical library files stay unchanged.

For a source archive or shallow checkout, run `node tests/photo-safety/run.mjs` to check just your code. Neither command switches branches. All input and output images live in a new temporary directory.

## Read the result

Start with the gallery observations. Each run picks one writable synthetic JPEG with the built-in compressor and `enableReserveRaw(false)`. Only the preceding camera operation changes. These three lines are from the comparison output.

```text
v4.1.0   prior=fresh   callback=success source=null   original=unchanged
v4.1.0   prior=cancel  callback=success source=CAMERA original=missing
Local    prior=cancel  callback=success source=OTHER  original=unchanged
```

The callback succeeds in each case. The earlier camera request left a stale source flag in the historical version. The second line shows a gallery file that was treated as a capture and deleted. The runner also tries a successful capture first, so fixing just the cancellation path cannot make the suite pass.

A row passes when the behavior matches the assertion. Failures in the historical columns are expected. A failure in the checkout column or an error running the suite sets a nonzero exit code.

```text
v4.0.3   v4.1.0   Local    Scenario
FAIL     FAIL     PASS     Multi-select preserves gallery bytes (cancel)
FAIL     FAIL     PASS     Same name gives independent JPEGs
FAIL     FAIL     PASS     No in-place fallback when cache fails
```

The results measure individual assertions. Several rows can share one root cause. The suite also covers corrupt input, a blocked cache directory, an unattainable byte limit, an empty selection and saving the source type across a simulated activity recreation.

The suite also checks temporary filename extensions and batch results. For [#507](https://github.com/crazycodeboy/TakePhoto/issues/507), an unknown output URI or missing image must stop the batch without marking an unrelated image as cropped. The final line reports the pass count for each revision.

## Android verification

For camera retries, cancellation and EXIF orientation, see the [camera test guide](camera.md).

For activity and fragment recreation, stale callbacks, compression cleanup and a two-process checkpoint, see [the lifecycle test guide](lifecycle.md).

For peak process memory, output dimensions and byte limits, run the [large JPEG tests](large-jpeg.md) in separate instrumentation processes.

The suite uses Java ImageIO for JPEG I/O. It substitutes Android collaborators, runs posted callbacks immediately and uses file URIs plus a simulated content provider. It does not exercise Android codecs or sampling, real providers, permissions, the real main thread, process death, UI, external crop applications, EXIF correction or Luban. A green run cannot certify an APK, AAR or target SDK.

To exercise Android APIs, install JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Use a dedicated emulator. The [5.0.4 checks](../../docs/releases/5.0.4.md) include dialog teardown and truncated JPEGs. The test matrix covers API 33, 34, 35 and 36. Run the following from the repository root. Use `gradlew.bat` on Windows.

```sh
./gradlew :takephoto_library:assembleRelease :simple:assembleDebug
./gradlew :takephoto_library:connectedDebugAndroidTest
```

The [instrumentation suite](../../takephoto_library/src/androidTest/java/org/devio/takephoto/ImageFlowTest.java) controls external results while exercising Android file grants, JPEG codecs, EXIF and callback delivery. It delivers a late batch result after a new selection changes the destination. The library must discard the staged file, leave the other photo intact and report a single failure. In your app, wait for a terminal callback before reusing a TakePhoto instance.

See the [build and migration guide](../../docs/android-build.md) for device coverage and the [standalone sample](../../examples/quickstart/README.md) to try the release package. The transparent PNG test launches the built-in cropper and presses its save action. The suite controls external camera and cropper results. Test vendor apps separately.

### Stress, lifecycle and API checks

Install the instrumentation APK on a dedicated emulator as described in the
[lifecycle guide](lifecycle.md). With only that emulator connected, run

```sh
adb shell am instrument -w -e class org.devio.takephoto.ReleaseQualityTest -e qualityRounds 25 org.devio.takephoto.test/androidx.test.runner.AndroidJUnitRunner
```

Each round starts four requests. A superseded request should produce no callback.
Check the terminal results, cache contents and weak references to retired owners.
Set `qualityRounds` to 250 for 1,000 launches. PSS includes runtime warm-up.
GC timing varies. Investigate retained objects with a heap dump on repeated failure.
The probe does not rule out other leaks. See [process restoration](lifecycle.md)
and [large JPEG tests](large-jpeg.md) for separate checks.

With JDK 17 and Node.js 20+, compare two AARs in release order.

```sh
node tests/photo-safety/check-api.mjs takephoto-5.0.3.aar takephoto-5.0.4.aar
```

Review added declarations and investigate any missing public or protected declarations,
JVM descriptors or resource symbols. This comparison cannot detect changes in behavior.

### Format checks in this checkout

Run `ImageFlowTest` on Android. The JPEG-only JVM fixtures do not establish format compatibility.

| Generated input | Expected result |
|---|---|
| Transparent PNG named `.jpg` | Picker returns `.png`. Built-in and Luban compression preserve alpha even when sampled. An opaque PNG still produces JPEG. |
| Two-frame GIF named `.jpg` | Both paths return a separate `.gif` with identical bytes if it fits. A size or dimension violation fails. No animation transcoding is attempted. |
| Transparent still WebP | Both compressors produce PNG and retain partial alpha. |
| Animated WebP or APNG | When the device can read the bounds and limits permit, both compressors copy all bytes. Cropping fails to avoid flattening frames. |
| Crop request | Use a `.png` destination to preserve alpha. Explicit `.jpg` and `.jpeg` select JPEG. GIF cropping and unsupported destination extensions fail. |
| JPEG bytes written to a PNG crop stage | Failure leaves the existing destination intact. |
| Impossible PNG or GIF byte limit | Failure preserves the input. PNG quality is lossless. Change the pixel limit or byte budget to retry. |

Inspect the returned path and actual format before upload. A successful GIF result can have exactly the input size. The sample shows a static preview of the first frame.

For an app that still ships an older copy, process a **disposable copy** of each image, keep the original and validate the actual output before upload. The source changes here do not update installed apps. If you [report a case](https://github.com/crazycodeboy/TakePhoto/issues/new), include the source version, device/API level, request sequence and compression settings. Use generated fixtures and remove private paths and metadata.

Read the [first maintenance note in Chinese](../../docs/notes/01-original-photo.md) for the AI-assisted investigation and the original source links. Follow [@crazycodeboy](https://github.com/crazycodeboy) on GitHub for further experiments with Android photo handling.
