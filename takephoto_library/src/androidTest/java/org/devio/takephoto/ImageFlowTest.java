package org.devio.takephoto;

import android.app.Activity;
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
            output = intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
            code = requestCode;
        }

        @Override public void takeSuccess(TResult value) { result = value; callbacks.add("ok"); }
        @Override public void takeFail(TResult value, String msg) { callbacks.add("fail"); }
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
            assertEquals(TConstant.RC_PICK_PICTURE_FROM_CAPTURE, activity.code);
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
        assertEquals(TConstant.RC_CROP, host.code);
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
                a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
                startCamera(a, source);
                a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
            });
            expect("ok");
            assertArrayEquals(before, digest(source));
            File output = new File(host.result.getImage().getOriginalPath());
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
