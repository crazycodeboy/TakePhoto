package org.devio.takephoto;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.canhub.cropper.CropImageActivity;

import org.devio.takephoto.app.TakePhoto;
import org.devio.takephoto.app.TakePhotoImpl;
import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.model.CropOptions;
import org.devio.takephoto.model.LubanOptions;
import org.devio.takephoto.model.MultipleCrop;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.model.TResult;
import org.devio.takephoto.model.TakePhotoOptions;
import org.devio.takephoto.uitl.TConstant;
import org.devio.takephoto.uitl.SystemPicker;
import org.devio.takephoto.uitl.TUriParse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Real Android storage, FileProvider, EXIF, codec and main looper. Only the external activity is controlled. */
@RunWith(AndroidJUnit4.class)
public class ImageFlowTest {
    public static class Host extends Activity implements TakePhoto.TakeResultListener {
        final LinkedBlockingQueue<String> callbacks = new LinkedBlockingQueue<>();
        TakePhoto api;
        Uri output;
        int code;
        TResult result;
        TResult failure;
        boolean callbackOnMain;
        boolean launchCropper;
        Intent launched;
        RuntimeException launchFailure;

        @Override public void onCreate(android.os.Bundle state) {
            super.onCreate(state);
            api = new TakePhotoImpl(this, this);
            api.onCreate(state);
        }

        @Override public void onSaveInstanceState(android.os.Bundle state) {
            api.onSaveInstanceState(state);
            super.onSaveInstanceState(state);
        }

        @Override public void startActivityForResult(Intent intent, int requestCode) {
            if (launchFailure != null) throw launchFailure;
            launched = intent;
            output = intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
            code = requestCode;
            if (launchCropper) super.startActivityForResult(intent, requestCode);
        }

        @Override protected void onActivityResult(int request, int result, Intent data) {
            super.onActivityResult(request, result, data);
            api.onActivityResult(request, result, data);
        }

        @Override public void takeSuccess(TResult value) {
            callbackOnMain = android.os.Looper.myLooper() == android.os.Looper.getMainLooper();
            result = value;
            callbacks.add("ok");
        }
        @Override public void takeFail(TResult value, String msg) {
            callbackOnMain = android.os.Looper.myLooper() == android.os.Looper.getMainLooper();
            failure = value;
            callbacks.add("fail");
        }
        @Override public void takeCancel() { callbacks.add("cancel"); }
    }

    private ActivityScenario<Host> scenario;
    private Host host;
    private File source;
    private File target;

    @Before public void start() throws Exception {
        scenario = ActivityScenario.launch(Host.class);
        scenario.onActivity(activity -> host = activity);
        source = org.devio.takephoto.uitl.TFileUtils.createPhotoFile(host);
        target = org.devio.takephoto.uitl.TFileUtils.createPhotoFile(host);
        writePhoto(Uri.fromFile(source), Color.RED);
        writePhoto(Uri.fromFile(target), Color.BLUE);
    }

    @After public void stop() {
        if (source != null) source.delete();
        if (target != null) target.delete();
        if (scenario != null) scenario.close();
    }

    private void writePhoto(Uri uri, int color) throws IOException {
        Bitmap photo = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888);
        photo.eraseColor(color);
        try (OutputStream out = host.getContentResolver().openOutputStream(uri)) {
            assertTrue(photo.compress(Bitmap.CompressFormat.JPEG, 95, out));
        } finally {
            photo.recycle();
        }
    }

    private static byte[] digest(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[4096];
            int n;
            while ((n = in.read(bytes)) != -1) digest.update(bytes, 0, n);
        }
        return digest.digest();
    }

    private void expect(String expected) throws Exception {
        assertEquals(expected, host.callbacks.poll(5, TimeUnit.SECONDS));
        assertNull("duplicate callback", host.callbacks.poll(150, TimeUnit.MILLISECONDS));
    }

    // Deliver the synthetic JPEG only after the camera receives an empty destination.
    private void startCamera(Host activity, File file) {
        File pending = new File(file.getPath() + ".pending");
        assertTrue(file.renameTo(pending));
        try {
            activity.api.onPickFromCapture(Uri.fromFile(file));
            assertTrue(activity.code == TConstant.RC_PICK_PICTURE_FROM_CAPTURE || activity.code >= 0x4000);
            assertEquals(TUriParse.getUriForFile(activity, file), activity.output);
        } finally {
            assertTrue(pending.renameTo(file));
        }
    }

    @Test public void refusesToHandAnExistingPhotoToTheCamera() throws Exception {
        byte[] before = digest(source);
        scenario.onActivity(a -> a.api.onPickFromCapture(Uri.fromFile(source)));
        expect("fail");
        assertNull(host.output);
        assertArrayEquals(before, digest(source));
    }

    @Test public void cameraGetsWritableDestinationEvenWhenParentIsMissing() throws Exception {
        File file = new File(new File(source.getParentFile(), source.getName() + "-dir"), "photo.jpg");
        try {
            scenario.onActivity(a -> a.api.onPickFromCapture(Uri.fromFile(file)));
            assertTrue(file.isFile());
            assertEquals(0, file.length());
            assertEquals("content", host.output.getScheme());
            assertEquals(host.output, host.launched.getClipData().getItemAt(0).getUri());
            int grants = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            assertEquals(grants, host.launched.getFlags() & grants);
            writePhoto(host.output, Color.BLUE);
            scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_OK, null));
            expect("ok");
            assertEquals(file.getCanonicalPath(), new File(host.result.getImage().getOriginalPath()).getCanonicalPath());
        } finally {
            file.delete();
            file.getParentFile().delete();
        }
    }

    @Test public void delayedCameraWriteSurvivesEmptyIntentAndDuplicateResult() throws Exception {
        assertTrue(target.delete());
        scenario.onActivity(a -> {
            a.api.onPickFromCapture(Uri.fromFile(target));
            a.api.onActivityResult(a.code, Activity.RESULT_OK, new Intent());
            a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null);
        });
        Thread.sleep(95);
        writePhoto(host.output, Color.BLUE);
        expect("ok");
        assertTrue(host.callbackOnMain);
        assertEquals(target.getCanonicalFile(), new File(host.result.getImage().getOriginalPath()).getCanonicalFile());
    }

    @Test public void cancelledCameraNeverReturnsPhotoEvenWithValidBytes() throws Exception {
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, new Intent().setData(Uri.fromFile(target)));
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("cancel");
        assertNull(host.result);
        assertArrayEquals(before, digest(source));
    }

    @Test public void delayedCaptureCanCropAndCancelWithoutChangingDestination() throws Exception {
        byte[] before = digest(target);
        scenario.onActivity(a -> {
            a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
            a.api.onPickFromCaptureWithCrop(Uri.fromFile(target), new CropOptions.Builder().setWithOwnCrop(true).create());
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        Uri capture = host.output;
        File raw = new File(TUriParse.parseOwnUri(host, capture));
        try {
            Thread.sleep(100);
            writePhoto(capture, Color.GREEN);
            for (int i = 0; i < 100 && capture.equals(host.output); i++) {
                Thread.sleep(30);
                scenario.onActivity(a -> host = a);
            }
            assertNotNull(host.output);
            assertNotEquals(capture, host.output);
            scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null));
            expect("cancel");
            assertArrayEquals(before, digest(target));
        } finally {
            raw.delete();
        }
    }

    @Test public void replacingDelayedCaptureSuppressesItsLateFailure() throws Exception {
        assertTrue(target.delete());
        scenario.onActivity(a -> {
            a.api.onPickFromCapture(Uri.fromFile(target));
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("ok");
        assertEquals(source.getCanonicalFile(), new File(host.result.getImage().getOriginalPath()).getCanonicalFile());
        assertNull(host.callbacks.poll(800, TimeUnit.MILLISECONDS));
    }

    @Test public void unrelatedReturnedUriCannotReplaceEmptyCameraOutput() throws Exception {
        assertTrue(target.delete());
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            a.api.onPickFromCapture(Uri.fromFile(target));
            a.api.onActivityResult(a.code, Activity.RESULT_OK, new Intent().setData(TUriParse.getUriForFile(a, source)));
        });
        expect("fail");
        assertTrue(host.failure.getImages().isEmpty());
        assertArrayEquals(before, digest(source));
    }

    @Test public void cameraErrorCodeIsNotUserCancellation() throws Exception {
        scenario.onActivity(a -> {
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_FIRST_USER, null);
        });
        expect("fail");
    }

    @Test public void unavailableCameraFailsOnceAndCanRetry() throws Exception {
        for (RuntimeException error : new RuntimeException[] {
            new android.content.ActivityNotFoundException(), new SecurityException() }) {
            assertTrue(target.delete() || !target.exists());
            scenario.onActivity(a -> {
                a.launchFailure = error;
                a.api.onPickFromCapture(Uri.fromFile(target));
            });
            expect("fail");
            assertFalse(target.exists());
        }
        scenario.onActivity(a -> {
            a.launchFailure = null;
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("ok");
    }

    private void truncate(File file, int missing) throws IOException {
        try (java.io.RandomAccessFile bytes = new java.io.RandomAccessFile(file, "rw")) {
            bytes.setLength(bytes.length() - missing);
        }
    }

    @Test public void truncatedGalleryJpegFailsBeforeCompressionOrCorrection() throws Exception {
        for (int missing : new int[]{1, 2, 5}) {
            writePhoto(Uri.fromFile(source), Color.RED);
            truncate(source, missing);
            byte[] before = digest(source);
            scenario.onActivity(a -> {
                if (missing == 1) a.api.setTakePhotoOptions(
                    new TakePhotoOptions.Builder().setCorrectImage(true).create());
                if (missing == 2) a.api.onEnableCompress(
                    CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(8192).create()), false);
                if (missing == 5) a.api.onEnableCompress(CompressConfig.ofDefaultConfig(), false);
                a.api.onPickFromGallery();
                a.api.onActivityResult(a.code, Activity.RESULT_OK,
                    new Intent().setData(TUriParse.getUriForFile(a, source)));
            });
            expect("fail");
            assertTrue(host.callbackOnMain);
            assertTrue(host.failure.getImages().isEmpty());
            assertArrayEquals(before, digest(source));
        }
    }

    @Test public void brokenBatchRollsBackCopiesAtEveryPosition() throws Exception {
        File third = org.devio.takephoto.uitl.TFileUtils.createPhotoFile(host);
        try {
            writePhoto(Uri.fromFile(third), Color.GREEN);
            truncate(source, 5);
            File[] files = {source, target, third};
            java.util.Set<String> before = new java.util.HashSet<>(Arrays.asList(source.getParentFile().list()));
            for (int offset = 0; offset < 3; offset++) {
                ClipData clip = ClipData.newRawUri("first", TUriParse.getUriForFile(host, files[offset]));
                for (int i = 1; i < 3; i++) {
                    clip.addItem(new ClipData.Item(TUriParse.getUriForFile(host, files[(i + offset) % 3])));
                }
                Intent data = new Intent();
                data.setClipData(clip);
                scenario.onActivity(a -> {
                    a.api.onPickMultiple(3);
                    a.api.onActivityResult(a.code, Activity.RESULT_OK, data);
                });
                expect("fail");
                assertTrue(host.failure.getImages().isEmpty());
                assertEquals(before, new java.util.HashSet<>(Arrays.asList(source.getParentFile().list())));
            }
        } finally {
            third.delete();
        }
    }

    @Test public void pickerIgnoresEmbeddedEndMarkerAndAllowsMotionTrailer() throws Exception {
        byte[] jpeg = new byte[(int) source.length()];
        try (java.io.DataInputStream in = new java.io.DataInputStream(new FileInputStream(source))) {
            in.readFully(jpeg);
        }
        for (boolean whole : new boolean[]{false, true}) {
            try (FileOutputStream out = new FileOutputStream(source)) {
                out.write(jpeg, 0, 2);
                out.write(new byte[]{(byte) 0xff, (byte) 0xef, 0, 6, (byte) 0xff, (byte) 0xd8,
                    (byte) 0xff, (byte) 0xd9}); // APP15 with an embedded JPEG
                out.write(jpeg, 2, jpeg.length - (whole ? 2 : 4));
                if (whole) out.write(new byte[]{0, 1, 2, 3});
            }
            scenario.onActivity(a -> {
                a.api.onPickFromDocuments();
                a.api.onActivityResult(a.code, Activity.RESULT_OK,
                    new Intent().setData(TUriParse.getUriForFile(a, source)));
            });
            expect(whole ? "ok" : "fail");
            if (whole) {
                File result = new File(host.result.getImage().getOriginalPath());
                assertArrayEquals(digest(source), digest(result));
                assertTrue(result.delete());
            }
        }
    }

    @Test public void finishWhileCompressingReleasesWindowWithoutCallback() throws Exception {
        scenario.onActivity(a -> a.api.onEnableCompress(CompressConfig.ofDefaultConfig(), true));
        writePhoto(startCrop(false), Color.GREEN);
        java.lang.reflect.Field progress = TakePhotoImpl.class.getDeclaredField("progress");
        progress.setAccessible(true);
        android.app.ProgressDialog[] shown = new android.app.ProgressDialog[1];
        scenario.onActivity(a -> {
            // The crop return shows the dialog synchronously. Finish before the worker can notify.
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
            try {
                shown[0] = (android.app.ProgressDialog) progress.get(a.api);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
            assertTrue(shown[0].isShowing());
            a.finish();
        });
        scenario.close();
        scenario = null;
        assertTrue(host.isDestroyed());
        assertFalse(shown[0].isShowing());
        assertNull(progress.get(host.api));
        assertNull(host.callbacks.poll(200, TimeUnit.MILLISECONDS));
        assertTrue(target.length() > 0);
    }

    private Uri startCrop(boolean compress) {
        scenario.onActivity(a -> {
            if (compress) a.api.onEnableCompress(CompressConfig.ofDefaultConfig(), false);
            try {
                a.api.onCrop(Uri.fromFile(source), Uri.fromFile(target),
                    new CropOptions.Builder().setWithOwnCrop(true).create());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        assertNotNull("crop output", host.output);
        assertEquals("content", host.output.getScheme());
        return host.output;
    }

    private void transparentPng(Uri destination) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0x8000ff00);
        bitmap.setPixel(0, 0, Color.TRANSPARENT);
        try (OutputStream stream = host.getContentResolver().openOutputStream(destination)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally {
            bitmap.recycle();
        }
    }

    private void checkPng(File file) {
        assertTrue(file.getName(), file.getName().endsWith(".png"));
        BitmapFactory.Options opts = new BitmapFactory.Options();
        Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), opts);
        assertNotNull(bitmap);
        try {
            assertEquals("image/png", opts.outMimeType);
            assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)));
            assertEquals(128, Color.alpha(bitmap.getPixel(20, 20)));
        } finally {
            bitmap.recycle();
        }
    }

    // Two 1x1 frames, black then white. Keep the input's misleading .jpg suffix.
    private void animatedGif() throws IOException {
        byte[] data = {71,73,70,56,57,97, 1,0,1,0,-128,0,0, 0,0,0,-1,-1,-1,
            33,-7,4,0,10,0,0,0, 44,0,0,0,0,1,0,1,0,0,2,2,68,1,0,
            33,-7,4,0,10,0,0,0, 44,0,0,0,0,1,0,1,0,0,2,2,76,1,0,59};
        try (OutputStream out = new FileOutputStream(source)) { out.write(data); }
    }

    private void pick(CompressConfig config) {
        Uri uri = TUriParse.getUriForFile(host, source);
        scenario.onActivity(a -> {
            a.api.onEnableCompress(config, false);
            a.api.onPickFromGallery();
            a.api.onActivityResult(a.code, Activity.RESULT_OK, new Intent().setData(uri));
        });
    }

    @Test public void transparentPickerAndBothCompressorsPreserveAlpha() throws Exception {
        transparentPng(Uri.fromFile(source));
        byte[] before = digest(source);
        for (CompressConfig config : new CompressConfig[]{CompressConfig.ofDefaultConfig(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(8192).create())}) {
            pick(config);
            expect("ok");
            TImage image = host.result.getImage();
            File copy = new File(image.getOriginalPath()), compressed = new File(image.getCompressPath());
            try {
                checkPng(copy);
                checkPng(compressed);
                assertNotEquals(copy, compressed);
                assertArrayEquals(before, digest(source));
            } finally {
                copy.delete();
                compressed.delete();
            }
        }
    }

    @Test public void gifKeepsBothFramesEvenWhenProviderClaimsJpeg() throws Exception {
        animatedGif();
        byte[] before = digest(source);
        for (CompressConfig config : new CompressConfig[]{CompressConfig.ofDefaultConfig(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(8192).create())}) {
            pick(config);
            expect("ok");
            TImage image = host.result.getImage();
            File copy = new File(image.getOriginalPath()), compressed = new File(image.getCompressPath());
            try {
                assertTrue(copy.getName().endsWith(".gif"));
                assertTrue(compressed.getName().endsWith(".gif"));
                assertNotEquals(copy, compressed);
                assertArrayEquals(before, digest(compressed));
                assertArrayEquals(before, digest(source));
            } finally {
                copy.delete();
                compressed.delete();
            }
        }
    }

    @Test public void realBuiltInCropRetainsPartialAlpha() throws Exception {
        target.delete();
        target = File.createTempFile("result-", ".PNG", source.getParentFile());
        transparentPng(Uri.fromFile(source));
        runCropper(new CropOptions.Builder().setWithOwnCrop(true).create(), false);
    }

    @Test public void builtInCropHonorsAspectAndOutputTogether() throws Exception {
        transparentPng(Uri.fromFile(source));
        target.delete();
        target = File.createTempFile("result-", ".png", source.getParentFile());
        runCropper(new CropOptions.Builder().setWithOwnCrop(true)
            .setAspectX(3).setAspectY(2).setOutputX(18).setOutputY(12).create(), true);
    }

    private void runCropper(CropOptions options, boolean bounded) throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(CropImageActivity.class.getName(), null, false);
        Activity crop = null;
        try {
            scenario.onActivity(a -> {
                a.launchCropper = true;
                try {
                    a.api.onCrop(Uri.fromFile(source), Uri.fromFile(target), options);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            crop = instrumentation.waitForMonitorWithTimeout(monitor, 10000);
            assertNotNull("built-in cropper", crop);
            Activity screen = crop;
            boolean[] clicked = {false};
            for (int i = 0; i < 100 && !clicked[0]; i++) {
                instrumentation.runOnMainSync(() -> {
                    android.widget.ImageView photo = screen.findViewById(com.canhub.cropper.R.id.ImageView_image);
                    android.view.View save = screen.findViewById(com.canhub.cropper.R.id.crop_image_menu_crop);
                    if (photo != null && photo.getDrawable() != null && save != null && save.isShown()) {
                        clicked[0] = save.performClick();
                    }
                });
                if (!clicked[0]) Thread.sleep(100);
            }
            assertTrue("crop action", clicked[0]);
            expect("ok");
            BitmapFactory.Options opts = new BitmapFactory.Options();
            Bitmap result = BitmapFactory.decodeFile(target.getPath(), opts);
            assertNotNull(result);
            try {
                assertEquals("image/png", opts.outMimeType);
                if (bounded) {
                    assertTrue(result.getWidth() <= 18 && result.getHeight() <= 12);
                    assertTrue(Math.abs(result.getWidth() * 2 - result.getHeight() * 3) <= 3);
                }
                assertEquals(128, Color.alpha(result.getPixel(result.getWidth() / 2, result.getHeight() / 2)));
            } finally {
                result.recycle();
            }
        } finally {
            instrumentation.removeMonitor(monitor);
            if (crop != null && !crop.isFinishing()) instrumentation.runOnMainSync(crop::finish);
        }
    }

    @Test public void cropCreatesMissingProviderSubdirectory() throws Exception {
        target.delete();
        target = new File(new File(source.getParentFile(), source.getName() + "-crop"), "result.jpg");
        try {
            Uri stage = startCrop(false);
            writePhoto(stage, Color.GREEN);
            scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_OK, null));
            expect("ok");
            assertTrue(target.length() > 0);
        } finally {
            target.delete();
            target.getParentFile().delete();
        }
    }

    @Test public void bothCompressorsKeepWebpAlphaAsPng() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0x8000ff00);
        bitmap.setPixel(0, 0, Color.TRANSPARENT);
        try (FileOutputStream stream = new FileOutputStream(source)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.WEBP, 95, stream));
        } finally {
            bitmap.recycle();
        }
        byte[] before = digest(source);
        for (CompressConfig config : new CompressConfig[]{CompressConfig.ofDefaultConfig(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(8192).create())}) {
            pick(config);
            expect("ok");
            TImage item = host.result.getImage();
            File compressed = new File(item.getCompressPath());
            try {
                checkPng(compressed);
                assertArrayEquals(before, digest(source));
            } finally {
                compressed.delete();
                new File(item.getOriginalPath()).delete();
            }
        }
    }

    // Synthetic 4x4 red and blue frames, 100 ms each.
    private static final String APNG =
        "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAYAAACp8Z5+AAAACGFjVEwAAAACAAAAAPONk3AAAAAaZmNUTAAAAAAAAAAEAAAABAAAAAAAAAAAAAEACgAAV3ID4QAAABVJREFUeJxj/M/A8J8BCTAhc4gTAACD0QIGBLwkRwAAABpmY1RMAAAAAQAAAAQAAAAEAAAAAAAAAAAAAQAKAADMAek1AAAAGWZkQVQAAAACeJxjZGD4/58BCTAhc4gTAACB0wIGSo/wYAAAAABJRU5ErkJggg==";
    private static final String ANIMATED_WEBP =
        "UklGRoQAAABXRUJQVlA4WAoAAAACAAAAAwAAAwAAQU5JTQYAAAAAAAAAAABBTk1GKAAAAAAAAAAAAAMAAAMAAGQAAAJWUDhMDwAAAC8DwAAABxD9j/4HIqL/AQBBTk1GKAAAAAAAAAAAAAMAAAMAAGQAAABWUDhMDwAAAC8DwAAABxDR//4HIqL/AQA=";

    private void checkAnimation(String encoded, String suffix) throws Exception {
        try (FileOutputStream stream = new FileOutputStream(source)) {
            stream.write(android.util.Base64.decode(encoded, android.util.Base64.DEFAULT));
        }
        byte[] before = digest(source);
        for (CompressConfig config : new CompressConfig[]{CompressConfig.ofDefaultConfig(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(8192).create())}) {
            pick(config);
            expect("ok");
            TImage item = host.result.getImage();
            File output = new File(item.getCompressPath());
            try {
                assertTrue(output.getName(), output.getName().endsWith(suffix));
                assertArrayEquals(before, digest(output));
            } finally {
                output.delete();
                new File(item.getOriginalPath()).delete();
            }
        }
        pick(new CompressConfig.Builder().setMaxSize(1).create());
        expect("fail");
        assertArrayEquals(before, digest(source));
        scenario.onActivity(a -> {
            a.output = null;
            try {
                a.api.onCrop(Uri.fromFile(source), Uri.fromFile(target),
                    new CropOptions.Builder().setWithOwnCrop(true).create());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        expect("fail");
        assertNull(host.output);
    }

    @Test public void apngRemainsAnimatedOrFailsSafely() throws Exception {
        checkAnimation(APNG, ".png");
    }

    @Test public void animatedWebpRemainsAnimatedOrFailsSafely() throws Exception {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 28);
        checkAnimation(ANIMATED_WEBP, ".webp");
    }

    @Test public void cameraJpegCanContainVendorTrailer() throws Exception {
        try (FileOutputStream stream = new FileOutputStream(source, true)) {
            stream.write(new byte[]{1, 2, 3, 4});
        }
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("ok");
        assertArrayEquals(before, digest(source));
    }

    @Test public void incompleteCameraJpegNeverSucceeds() throws Exception {
        try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(source, "rw")) {
            file.setLength(file.length() - 5);
        }
        scenario.onActivity(a -> {
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("fail");
        assertTrue(host.failure.getImages().isEmpty());
    }

    @Test public void slowCameraCannotDeliverPartialJpeg() throws Exception {
        assertTrue(target.delete());
        byte[] photo;
        try (FileInputStream input = new FileInputStream(source)) {
            photo = new byte[(int) source.length()];
            new java.io.DataInputStream(input).readFully(photo);
        }
        scenario.onActivity(a -> a.api.onPickFromCapture(Uri.fromFile(target)));
        try (FileOutputStream stream = new FileOutputStream(target)) {
            stream.write(photo, 0, photo.length - 5);
            scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_OK, null));
            assertNull(host.callbacks.poll(180, TimeUnit.MILLISECONDS));
            stream.write(photo, photo.length - 5, 5);
        }
        expect("ok");
        assertArrayEquals(digest(source), digest(target));
    }

    @Test public void neitherCompressorFlattensToMeetAnImpossibleLimit() throws Exception {
        for (boolean gif : new boolean[]{false, true}) {
            if (gif) animatedGif();
            else transparentPng(Uri.fromFile(source));
            byte[] before = digest(source);
            for (CompressConfig config : new CompressConfig[]{new CompressConfig.Builder().setMaxSize(1).create(),
                CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(1).create())}) {
                config.enableReserveRaw(false);
                pick(config);
                expect("fail");
                assertTrue(host.callbackOnMain);
                TImage image = host.failure.getImage();
                assertFalse(image.isCompressed());
                File copy = new File(image.getOriginalPath());
                try {
                    assertArrayEquals(before, digest(copy));
                    assertArrayEquals(before, digest(source));
                } finally {
                    copy.delete();
                }
            }
        }
    }

    @Test public void sampledPngKeepsTransparencyWithinBothPixelLimits() throws Exception {
        transparentPng(Uri.fromFile(source));
        for (CompressConfig config : new CompressConfig[]{new CompressConfig.Builder().setMaxPixel(25).create(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxWidth(25).setMaxHeight(20).create())}) {
            pick(config);
            expect("ok");
            TImage image = host.result.getImage();
            File output = new File(image.getCompressPath());
            Bitmap bitmap = BitmapFactory.decodeFile(output.getPath());
            try {
                assertTrue(output.getName().endsWith(".png"));
                assertTrue(bitmap.getWidth() <= 25 && bitmap.getHeight() <= 20);
                assertEquals(128, Color.alpha(bitmap.getPixel(2, 2)));
            } finally {
                bitmap.recycle();
                new File(image.getOriginalPath()).delete();
                output.delete();
            }
        }
    }

    @Test public void opaqueRgbaStillCompressesToJpeg() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.GREEN);
        try (FileOutputStream out = new FileOutputStream(source)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            bitmap.recycle();
        }
        for (CompressConfig config : new CompressConfig[]{CompressConfig.ofDefaultConfig(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(8192).create())}) {
            pick(config);
            expect("ok");
            TImage image = host.result.getImage();
            File output = new File(image.getCompressPath());
            try {
                assertTrue(image.getOriginalPath().endsWith(".png"));
                assertTrue(output.getName().endsWith(".jpg"));
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(output.getPath(), bounds);
                assertEquals("image/jpeg", bounds.outMimeType);
            } finally {
                new File(image.getOriginalPath()).delete();
                output.delete();
            }
        }
    }

    @Test public void bitmapWriterUsesDestinationFormatAndRejectsGif() throws Exception {
        File png = File.createTempFile("written-", ".png", source.getParentFile());
        File gif = File.createTempFile("original-", ".gif", source.getParentFile());
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0x8000ff00);
        bitmap.setPixel(0, 0, Color.TRANSPARENT);
        try {
            org.devio.takephoto.uitl.TImageFiles.writeToFile(bitmap, Uri.fromFile(png));
            checkPng(png);
            org.devio.takephoto.uitl.TImageFiles.writeToFile(bitmap, Uri.fromFile(gif));
            assertEquals(0, gif.length());
        } finally {
            bitmap.recycle();
            png.delete();
            gif.delete();
        }
    }

    @Test public void batchRejectsGifBeforeLaunchingAnyCropper() throws Exception {
        animatedGif();
        File one = File.createTempFile("first-", ".jpg", source.getParentFile());
        File two = File.createTempFile("second-", ".png", source.getParentFile());
        try {
            startBatch(pair(Uri.fromFile(target), Uri.fromFile(source)), pair(Uri.fromFile(one), Uri.fromFile(two)));
            expect("fail");
            assertNull(host.output);
        } finally {
            one.delete();
            two.delete();
        }
    }

    @Test public void cropRejectsJpegBytesForPngDestination() throws Exception {
        target.delete();
        target = File.createTempFile("result-", ".png", source.getParentFile());
        transparentPng(Uri.fromFile(target));
        byte[] original = digest(target);
        writePhoto(startCrop(false), Color.RED);
        scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_OK, null));
        expect("fail");
        assertArrayEquals(original, digest(target));
    }

    @Test public void pngCropUsesPngStageAndPreservesAlphaThroughCompression() throws Exception {
        target.delete();
        target = File.createTempFile("result-", ".png", source.getParentFile());
        Uri stage = startCrop(true);
        assertTrue(stage.getPath().endsWith(".png"));
        transparentPng(stage);
        scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_OK, null));
        expect("ok");
        File compressed = new File(host.result.getImage().getCompressPath());
        try {
            checkPng(target);
            checkPng(compressed);
        } finally {
            compressed.delete();
        }
    }

    @Test public void gifCropDoesNotFlattenOrReplaceDestination() throws Exception {
        animatedGif();
        byte[] before = digest(target);
        scenario.onActivity(a -> {
            try {
                a.api.onCrop(Uri.fromFile(source), Uri.fromFile(target), new CropOptions.Builder().create());
            } catch (Exception error) {
                throw new AssertionError(error);
            }
        });
        assertNull(host.output);
        expect("fail");
        assertArrayEquals(before, digest(target));
    }

    private void startBatch(ArrayList<Uri> inputs, ArrayList<Uri> outputs) {
        startBatch(MultipleCrop.of(inputs, outputs, TImage.FromType.OTHER));
    }

    private void startBatch(MultipleCrop batch) {
        scenario.onActivity(a -> {
            try {
                a.api.onCrop(batch, new CropOptions.Builder().setWithOwnCrop(true).create());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    private ArrayList<Uri> pair(Uri first, Uri second) {
        return new ArrayList<>(Arrays.asList(first, second));
    }

    private void finishBatchStep(int color) throws IOException {
        assertTrue(host.code == TConstant.RC_CROP || host.code >= 0x4000);
        writePhoto(host.output, color);
        scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_OK, null));
    }

    @Test public void lateBatchResultCannotReplaceAnotherRequestsPhoto() throws Exception {
        byte[] original = digest(source), other = digest(target);
        File first = new File(source.getPath() + ".first.jpg");
        File second = new File(source.getPath() + ".second.jpg");
        try {
            startBatch(pair(Uri.fromFile(source), Uri.fromFile(source)),
                pair(Uri.fromFile(first), Uri.fromFile(second)));
            assertEquals(TConstant.RC_CROP, host.code);
            Uri stage = host.output;
            writePhoto(stage, Color.GREEN);
            File staged = new File(TUriParse.parseOwnUri(host, stage));
            assertTrue(staged.exists());
            // A new selection changes the shared output before the first cropper returns.
            scenario.onActivity(a -> a.api.onPickFromGalleryWithCrop(Uri.fromFile(target),
                new CropOptions.Builder().create()));
            assertEquals(SystemPicker.REQUEST, host.code);
            scenario.onActivity(a -> a.api.onActivityResult(TConstant.RC_CROP, Activity.RESULT_OK, null));
            expect("fail");
            assertArrayEquals(original, digest(source));
            assertArrayEquals(other, digest(target));
            assertFalse(staged.exists());
            assertFalse(first.exists());
            assertFalse(second.exists());
            assertEquals("must not start another crop", SystemPicker.REQUEST, host.code);
        } finally {
            first.delete();
            second.delete();
        }
    }

    @Test public void batchCannotOverwriteTheNextInputThroughAProviderAlias() throws Exception {
        byte[] first = digest(source), second = digest(target);
        File other = new File(source.getParentFile(), source.getName() + ".other.jpg");
        try {
            startBatch(pair(Uri.fromFile(source), Uri.fromFile(target)),
                pair(TUriParse.getUriForFile(host, target), Uri.fromFile(other)));
            // Simulate one successful crop if the library incorrectly lets it start.
            if (host.output != null) {
                finishBatchStep(Color.GREEN);
                scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null));
            }
            assertArrayEquals("the second input was replaced", second, digest(target));
            assertArrayEquals(first, digest(source));
            assertFalse(other.exists());
            assertNull("must reject before launching a cropper", host.output);
            expect("fail");
        } finally {
            other.delete();
        }
    }

    @Test public void batchChecksTheLastOutputBeforeStartingTheFirstCrop() throws Exception {
        byte[] before = digest(source);
        File unused = new File(source.getParentFile(), source.getName() + ".unused.jpg");
        startBatch(pair(TUriParse.getUriForFile(host, source), Uri.fromFile(target)),
            pair(Uri.fromFile(unused), Uri.fromFile(source)));
        assertNull(host.output);
        expect("fail");
        assertFalse(unused.exists());
        assertArrayEquals(before, digest(source));
    }

    @Test public void batchRejectsTwoNamesForOneOutput() throws Exception {
        File duplicate = new File(source.getParentFile(), source.getName() + ".duplicate.jpg");
        startBatch(pair(Uri.fromFile(source), Uri.fromFile(target)),
            pair(Uri.fromFile(duplicate), TUriParse.getUriForFile(host, duplicate)));
        assertNull(host.output);
        expect("fail");
        assertFalse(duplicate.exists());
    }

    @Test public void batchKeepsDistinctOutputsInOrderWhenTheCallerReusesItsLists() throws Exception {
        byte[] first = digest(source), second = digest(target);
        File green = new File(source.getParentFile(), source.getName() + ".green.jpg");
        File yellow = new File(source.getParentFile(), source.getName() + ".yellow.jpg");
        try {
            ArrayList<Uri> in = pair(Uri.fromFile(source), Uri.fromFile(target));
            ArrayList<Uri> out = pair(Uri.fromFile(green), TUriParse.getUriForFile(host, yellow));
            MultipleCrop batch = MultipleCrop.of(in, out, TImage.FromType.OTHER);
            batch.gettImages().get(1).setFromType(TImage.FromType.CAMERA);
            startBatch(batch);
            // Changing a caller-owned list after validation must not redirect a later write.
            out.set(1, Uri.fromFile(source));
            finishBatchStep(Color.GREEN);
            assertTrue(host.callbacks.isEmpty());
            finishBatchStep(Color.YELLOW);
            expect("ok");
            assertArrayEquals(first, digest(source));
            assertArrayEquals(second, digest(target));
            assertEquals(2, host.result.getImages().size());
            for (int i = 0; i < 2; i++) {
                TImage item = host.result.getImages().get(i);
                assertTrue(item.isCropped());
                assertEquals(i == 0 ? TImage.FromType.OTHER : TImage.FromType.CAMERA, item.getFromType());
                File output = new File(item.getOriginalPath());
                assertEquals((i == 0 ? green : yellow).getCanonicalFile(), output.getCanonicalFile());
                Bitmap bitmap = BitmapFactory.decodeFile(output.getPath());
                assertNotNull(bitmap);
                int pixel = bitmap.getPixel(1, 1);
                assertTrue(Color.green(pixel) > 200);
                assertTrue(i == 0 ? Color.red(pixel) < 50 : Color.red(pixel) > 200);
            }
        } finally {
            green.delete();
            yellow.delete();
        }
    }

    @Test public void automaticBatchCanCropOneInputTwiceToDifferentOutputs() throws Exception {
        byte[] before = digest(source);
        Uri photo = Uri.fromFile(source);
        MultipleCrop batch = MultipleCrop.of(pair(photo, photo), host, TImage.FromType.OTHER);
        File a = new File(batch.getOutUris().get(0).getPath());
        File b = new File(batch.getOutUris().get(1).getPath());
        try {
            startBatch(batch);
            finishBatchStep(Color.GREEN);
            finishBatchStep(Color.YELLOW);
            expect("ok");
            assertNotEquals(a.getCanonicalFile(), b.getCanonicalFile());
            assertTrue(a.length() > 0 && b.length() > 0);
            assertArrayEquals(before, digest(source));
        } finally {
            a.delete();
            b.delete();
        }
    }

    @Test public void cancelledCropIgnoresThumbnailAndStagedBytes() throws Exception {
        byte[] oldInput = digest(source), oldOutput = digest(target);
        Uri stage = startCrop(true);
        writePhoto(stage, Color.YELLOW);
        Intent payload = new Intent().putExtra("data", BitmapFactory.decodeFile(source.getPath()));
        scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, payload));
        expect("cancel");
        assertNull(host.result);
        assertArrayEquals(oldInput, digest(source));
        assertArrayEquals(oldOutput, digest(target));
        try {
            host.getContentResolver().openInputStream(stage).close();
            fail("cancelled stage still readable");
        } catch (java.io.FileNotFoundException expected) {
            // Disposed without touching the previous file.
        }
    }

    @Test public void emptyIntentCannotReturnPreviousCrop() throws Exception {
        byte[] old = digest(target);
        startCrop(true);
        scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, new Intent()));
        expect("cancel");
        assertArrayEquals(old, digest(target));
    }

    @Test public void resultOkWithoutFreshImageFails() throws Exception {
        byte[] old = digest(target);
        startCrop(false);
        scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_OK, null));
        expect("fail");
        assertArrayEquals(old, digest(target));
    }

    @Test public void emptyCameraSuccessCannotBecomeAnImage() throws Exception {
        try (OutputStream ignored = host.getContentResolver().openOutputStream(Uri.fromFile(target), "wt")) {
            assertNotNull(ignored);
        }
        assertEquals(0, target.length());
        scenario.onActivity(a -> {
            startCamera(a, target);
            assertEquals(TConstant.RC_PICK_PICTURE_FROM_CAPTURE, a.code);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("fail");
        assertTrue(target.exists());
        assertEquals(0, target.length());
    }

    @Test public void cameraCancellationDiscardsOnlyTheEmptyStage() throws Exception {
        byte[] old = digest(target);
        scenario.onActivity(a -> a.api.onPickFromCaptureWithCrop(Uri.fromFile(target),
            new CropOptions.Builder().setWithOwnCrop(true).create()));
        assertEquals(TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP, host.code);
        File empty = new File(TUriParse.parseOwnUri(host, host.output));
        assertTrue(empty.exists());
        scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null));
        expect("cancel");
        assertFalse(empty.exists());
        assertArrayEquals(old, digest(target));
    }

    @Test public void privateCropInputIsCopiedAsynchronouslyAndCleanedUp() throws Exception {
        File other = File.createTempFile("private-", ".jpg", host.getCacheDir());
        try {
            writePhoto(Uri.fromFile(other), Color.GREEN);
            byte[] before = digest(other);
            java.util.Set<String> files = new java.util.HashSet<>(Arrays.asList(source.getParentFile().list()));
            scenario.onActivity(a -> {
                try {
                    a.api.onCrop(Uri.fromFile(other), Uri.fromFile(target),
                        new CropOptions.Builder().setWithOwnCrop(true).create());
                    assertNull("must yield before copying", a.output);
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
            for (int i = 0; i < 100 && host.output == null; i++) {
                Thread.sleep(30);
                scenario.onActivity(a -> host = a);
            }
            assertNotNull(host.output);
            scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null));
            expect("cancel");
            assertArrayEquals(before, digest(other));
            assertEquals(files, new java.util.HashSet<>(Arrays.asList(source.getParentFile().list())));
        } finally {
            other.delete();
        }
    }

    @Test public void providerRejectsFilesOutsidePhotoDirectories() throws Exception {
        File other = File.createTempFile("unrelated-", ".jpg", host.getCacheDir());
        try {
            TUriParse.getUriForFile(host, other);
            fail("Unrelated cache file was shared");
        } catch (IllegalArgumentException expected) {
            assertTrue(other.exists());
        } finally {
            other.delete();
        }
    }

    @Test public void completedCropSurvivesRecreation() throws Exception {
        byte[] before = digest(source);
        Uri stage = startCrop(false);
        int request = host.code;
        scenario.recreate();
        scenario.onActivity(activity -> host = activity);
        writePhoto(stage, Color.GREEN);
        scenario.onActivity(a -> a.api.onActivityResult(request, Activity.RESULT_OK, null));
        expect("ok");
        assertEquals(target.getCanonicalPath(), new File(host.result.getImage().getOriginalPath()).getCanonicalPath());
        assertTrue(host.result.getImage().isCropped());
        assertTrue(Color.green(BitmapFactory.decodeFile(target.getPath()).getPixel(1, 1)) > 240);
        assertArrayEquals(before, digest(source));
    }

    @Test public void staleCorrectionCannotCompleteANewerRequest() throws Exception {
        ExifInterface exif = new ExifInterface(source.getPath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, "6");
        exif.saveAttributes();
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
            assertTrue(a.callbacks.isEmpty());
            a.api.onPickFromGallery();
            a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null);
        });
        expect("cancel");
        assertArrayEquals(before, digest(source));
    }

    @Test public void cameraRejectsMislabeledBytes() throws Exception {
        transparentPng(Uri.fromFile(source));
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("fail");
        assertTrue(host.callbackOnMain);
        assertArrayEquals(before, digest(source));
    }

    @Test public void cameraRotationLeavesExifOriginalIntact() throws Exception {
        ExifInterface exif = new ExifInterface(source.getPath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(ExifInterface.ORIENTATION_ROTATE_90));
        exif.saveAttributes();
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
            startCamera(a, source);
            assertEquals(TConstant.RC_PICK_PICTURE_FROM_CAPTURE, a.code);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("ok");
        File copy = new File(host.result.getImage().getOriginalPath());
        assertNotEquals(source.getCanonicalFile(), copy.getCanonicalFile());
        Bitmap corrected = BitmapFactory.decodeFile(copy.getPath());
        assertEquals(40, corrected.getWidth());
        assertEquals(80, corrected.getHeight());
        assertArrayEquals(before, digest(source));
        copy.delete();
    }

    @Test public void cameraCorrectionHandlesAllEightExifOrientations() throws Exception {
        checkOrientations(false, null);
    }

    @Test public void galleryCorrectionHandlesAllEightExifOrientations() throws Exception {
        checkOrientations(true, null);
    }

    @Test public void compressionHandlesAllEightExifOrientations() throws Exception {
        checkOrientations(false, CompressConfig.ofDefaultConfig());
    }

    @Test public void lubanHandlesAllEightExifOrientations() throws Exception {
        checkOrientations(false, CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(8192).create()));
    }

    @Test public void pickerWithMixedOrientationsPreservesOrderAndAvoidsDoubleRotation() throws Exception {
        ExifInterface exif = new ExifInterface(source.getPath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, "6");
        exif.saveAttributes();
        byte[] red = digest(source), blue = digest(target);
        ClipData clips = ClipData.newRawUri("red", TUriParse.getUriForFile(host, source));
        clips.addItem(new ClipData.Item(TUriParse.getUriForFile(host, target)));
        Intent result = new Intent();
        result.setClipData(clips);
        scenario.onActivity(a -> {
            a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
            a.api.onEnableCompress(CompressConfig.ofDefaultConfig(), false);
            a.api.onPickMultiple(2);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, result);
        });
        expect("ok");
        assertEquals(2, host.result.getImages().size());
        for (int i = 0; i < 2; i++) {
            TImage item = host.result.getImages().get(i);
            for (String path : Arrays.asList(item.getOriginalPath(), item.getCompressPath())) {
                Bitmap photo = BitmapFactory.decodeFile(path);
                assertEquals(i == 0 ? 40 : 80, photo.getWidth());
                assertEquals(i == 0 ? 80 : 40, photo.getHeight());
                photo.recycle();
                new File(path).delete();
            }
        }
        assertArrayEquals(red, digest(source));
        assertArrayEquals(blue, digest(target));
    }

    @Test public void lubanLimitsApplyInDisplayedOrientation() throws Exception {
        ExifInterface exif = new ExifInterface(source.getPath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, "7");
        exif.saveAttributes();
        scenario.onActivity(a -> {
            a.api.onEnableCompress(CompressConfig.ofLuban(new LubanOptions.Builder()
                .setMaxWidth(20).setMaxHeight(40).setMaxSize(8192).create()), false);
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("ok");
        File result = new File(host.result.getImage().getCompressPath());
        Bitmap image = BitmapFactory.decodeFile(result.getPath());
        assertEquals(20, image.getWidth());
        assertEquals(40, image.getHeight());
        image.recycle();
        result.delete();
    }

    private void checkOrientations(boolean gallery, CompressConfig compression) throws Exception {
        int[] colors = { Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW };
        // Original corners read left to right, top to bottom. Rows correspond to EXIF 1..8.
        String[] expected = { "0123", "1032", "3210", "2301", "0213", "2031", "3120", "1302" };
        Bitmap pattern = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 40; y++) {
            for (int x = 0; x < 80; x++) {
                pattern.setPixel(x, y, colors[(y / 20) * 2 + x / 40]);
            }
        }
        try (OutputStream stream = host.getContentResolver().openOutputStream(Uri.fromFile(source))) {
            assertTrue(pattern.compress(Bitmap.CompressFormat.JPEG, 100, stream));
        } finally {
            pattern.recycle();
        }
        ArrayList<Integer> mismatches = new ArrayList<>();
        for (int tag = 1; tag <= 8; tag++) {
            ExifInterface exif = new ExifInterface(source.getPath());
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(tag));
            exif.saveAttributes();
            byte[] before = digest(source);
            scenario.onActivity(a -> {
                if (compression == null) {
                    a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
                } else {
                    a.api.onEnableCompress(compression, false);
                }
                if (gallery) {
                    a.api.onPickFromGallery();
                    a.api.onActivityResult(a.code, Activity.RESULT_OK, new Intent().setData(TUriParse.getUriForFile(a, source)));
                } else {
                    startCamera(a, source);
                    a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
                }
            });
            expect("ok");
            assertArrayEquals(before, digest(source));
            TImage result = host.result.getImage();
            File output = new File(compression == null ? result.getOriginalPath() : result.getCompressPath());
            Bitmap photo = BitmapFactory.decodeFile(output.getPath());
            try {
                int w = photo.getWidth(), h = photo.getHeight();
                boolean matches = w == (tag < 5 ? 80 : 40) && h == (tag < 5 ? 40 : 80);
                for (int i = 0; i < 4; i++) {
                    int pixel = photo.getPixel(w * (1 + 2 * (i % 2)) / 4, h * (1 + 2 * (i / 2)) / 4);
                    int color = colors[expected[tag - 1].charAt(i) - '0'];
                    // JPEG is lossy. Compare the dominant channels at each quadrant's center.
                    matches &= (pixel & 0x00808080) == (color & 0x00808080);
                }
                if (!matches) mismatches.add(tag);
            } finally {
                photo.recycle();
                if (!source.getCanonicalFile().equals(output.getCanonicalFile())) output.delete();
            }
        }
        assertTrue("Unexpected EXIF orientations " + mismatches, mismatches.isEmpty());
    }

    @Test public void compressionRunsWithAndroidCodecAndPreservesCapture() throws Exception {
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            a.api.onEnableCompress(CompressConfig.ofDefaultConfig(), false);
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("ok");
        File output = new File(host.result.getImage().getCompressPath());
        assertNotNull(BitmapFactory.decodeFile(output.getPath()));
        assertNotEquals(source.getCanonicalFile(), output.getCanonicalFile());
        assertArrayEquals(before, digest(source));
        output.delete();
    }

    @Test
    public void systemSelectionMakesSeparateCopiesInOrder() throws Exception {
        byte[] first = digest(source), second = digest(target);
        Uri red = TUriParse.getUriForFile(host, source);
        Uri blue = TUriParse.getUriForFile(host, target);
        ClipData data = ClipData.newRawUri("photo", red);
        data.addItem(new ClipData.Item(blue));
        Intent result = new Intent();
        result.setClipData(data);
        scenario.onActivity(a -> {
            a.api.onPickMultiple(2);
            assertEquals(SystemPicker.REQUEST, a.code);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, result);
        });
        expect("ok");
        assertEquals(2, host.result.getImages().size());
        File a = new File(host.result.getImages().get(0).getOriginalPath());
        File b = new File(host.result.getImages().get(1).getOriginalPath());
        assertNotEquals(source.getCanonicalFile(), a.getCanonicalFile());
        assertNotEquals(target.getCanonicalFile(), b.getCanonicalFile());
        assertArrayEquals(first, digest(a));
        assertArrayEquals(second, digest(b));
        assertArrayEquals(first, digest(source));
        assertArrayEquals(second, digest(target));
        a.delete();
        b.delete();
    }

    @Test
    public void documentFallbackCannotExceedSelectionLimit() throws Exception {
        ClipData data = ClipData.newRawUri("photo", TUriParse.getUriForFile(host, source));
        data.addItem(new ClipData.Item(TUriParse.getUriForFile(host, target)));
        Intent result = new Intent();
        result.setClipData(data);
        scenario.onActivity(a -> {
            a.api.onPickFromGallery();
            a.api.onActivityResult(a.code, Activity.RESULT_OK, result);
        });
        expect("fail");
        assertNull(host.result);
    }

    @Test public void builtInCompressionRespectsNonPowerOfTwoLimits() throws Exception {
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            a.api.onEnableCompress(new CompressConfig.Builder().setMaxPixel(30).create(), false);
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("ok");
        File out = new File(host.result.getImage().getCompressPath());
        try {
            Bitmap image = BitmapFactory.decodeFile(out.getPath());
            assertNotNull(image);
            assertTrue(image.getWidth() <= 30 && image.getHeight() <= 30);
            assertArrayEquals(before, digest(source));
        } finally {
            out.delete();
        }
    }

    @Test public void lubanCompressesTheCompletedCrop() throws Exception {
        byte[] before = digest(source);
        scenario.onActivity(a -> a.api.onEnableCompress(CompressConfig.ofLuban(new LubanOptions.Builder()
            .setMaxWidth(32).setMaxHeight(24).setMaxSize(8192).create()), false));
        writePhoto(startCrop(false), Color.GREEN);
        scenario.onActivity(a -> a.api.onActivityResult(a.code, Activity.RESULT_OK, null));
        expect("ok");
        assertTrue(host.result.getImage().isCropped());
        assertTrue(host.result.getImage().isCompressed());
        File out = new File(host.result.getImage().getCompressPath());
        try {
            Bitmap image = BitmapFactory.decodeFile(out.getPath());
            assertNotNull(image);
            assertTrue(Color.green(image.getPixel(1, 1)) > 200);
            assertTrue(image.getWidth() <= 32 && image.getHeight() <= 24);
            assertTrue(out.length() > 0 && out.length() <= 8192);
            assertNotEquals(target.getCanonicalPath(), out.getCanonicalPath());
            assertArrayEquals(before, digest(source));
        } finally {
            out.delete();
        }
    }

    @Test public void lubanMakesBoundedIndependentCopies() throws Exception {
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            a.api.onEnableCompress(CompressConfig.ofLuban(new LubanOptions.Builder()
                .setMaxWidth(32).setMaxHeight(24).setMaxSize(8192).create()), false);
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("ok");
        File out = new File(host.result.getImage().getCompressPath());
        try {
            assertNotEquals(source.getCanonicalFile(), out.getCanonicalFile());
            assertTrue(out.length() > 0 && out.length() <= 8192);
            Bitmap image = BitmapFactory.decodeFile(out.getPath());
            assertNotNull(image);
            assertTrue(image.getWidth() <= 32 && image.getHeight() <= 24);
            assertArrayEquals(before, digest(source));
        } finally {
            out.delete();
        }
    }

    @Test public void lubanImpossibleLimitDoesNotDeleteInput() throws Exception {
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            CompressConfig config = CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(1).create());
            config.enableReserveRaw(false);
            a.api.onEnableCompress(config, false);
            startCamera(a, source);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
        });
        expect("fail");
        assertArrayEquals(before, digest(source));
    }

    @Test public void singlePickerKeepsOnlyTheSelectedContent() throws Exception {
        Uri red = TUriParse.getUriForFile(host, source);
        scenario.onActivity(a -> {
            a.api.onPickFromGallery();
            assertEquals(SystemPicker.REQUEST, a.code);
            a.api.onActivityResult(a.code, Activity.RESULT_OK, new Intent().setData(red));
        });
        expect("ok");
        TImage image = host.result.getImage();
        File copy = new File(image.getOriginalPath());
        assertNotEquals(source.getCanonicalFile(), copy.getCanonicalFile());
        assertEquals(TImage.FromType.OTHER, image.getFromType());
        assertArrayEquals(digest(source), digest(copy));
        copy.delete();
    }

    @Test public void cancelledPickerCannotReuseAPreviousCameraResult() throws Exception {
        byte[] before = digest(source);
        scenario.onActivity(a -> {
            startCamera(a, target);
            a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null);
        });
        expect("cancel");
        scenario.onActivity(a -> {
            a.api.onEnableCompress(new CompressConfig.Builder().enableReserveRaw(false).create(), false);
            a.api.onPickMultiple(2);
            a.api.onActivityResult(a.code, Activity.RESULT_OK,
                new Intent().setData(TUriParse.getUriForFile(a, source)));
        });
        expect("ok");
        TImage image = host.result.getImage();
        assertEquals(TImage.FromType.OTHER, image.getFromType());
        assertArrayEquals(before, digest(source));
        File workingCopy = new File(image.getOriginalPath());
        assertTrue(workingCopy.isFile());
        assertNotEquals(source.getCanonicalFile(), workingCopy.getCanonicalFile());
        workingCopy.delete();
        new File(image.getCompressPath()).delete();
    }
}
