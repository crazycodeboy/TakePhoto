package org.devio.takephoto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.compress.CompressImage;
import org.devio.takephoto.compress.CompressImageImpl;
import org.devio.takephoto.model.LubanOptions;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.model.TakePhotoOptions;
import org.devio.takephoto.uitl.TConstant;
import org.devio.takephoto.uitl.TFileUtils;
import org.devio.takephoto.uitl.ImageRotateUtil;
import org.devio.takephoto.uitl.TUriParse;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LargePhotoTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    // A bright top half and dark bottom half with deterministic texture for JPEG retries.
    private static void generate(File file, int width, int height) throws IOException {
        int pixels = width * height;
        byte[] data = new byte[pixels + pixels / 2];
        int state = 17;
        for (int i = 0; i < pixels; i++) {
            state = state * 1664525 + 1013904223;
            data[i] = (byte) ((i < pixels / 2 ? 160 : 32) + (state >>> 26));
        }
        Arrays.fill(data, pixels, data.length, (byte) 128);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            assertTrue(new YuvImage(data, ImageFormat.NV21, width, height, null)
                .compressToJpeg(new Rect(0, 0, width, height), 92, stream));
        }
        ExifInterface exif = new ExifInterface(file.getPath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, "6");
        exif.saveAttributes();
    }

    private static byte[] digest(File file) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[16384];
        try (FileInputStream stream = new FileInputStream(file)) {
            int n;
            while ((n = stream.read(buf)) != -1) hash.update(buf, 0, n);
        }
        return hash.digest();
    }

    private static int memoryKiB(String key) throws IOException {
        try (BufferedReader status = new BufferedReader(new FileReader("/proc/self/status"))) {
            for (String line; (line = status.readLine()) != null; ) {
                if (line.startsWith(key + ":")) return Integer.parseInt(line.trim().split("\\s+")[1]);
            }
        }
        throw new IOException("Missing memory counter " + key);
    }

    private File compress(File source, CompressConfig config) throws Exception {
        ArrayList<TImage> images = new ArrayList<>();
        images.add(TImage.of(source.getPath(), TImage.FromType.OTHER));
        LinkedBlockingQueue<Boolean> results = new LinkedBlockingQueue<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
            CompressImageImpl.of(context, config, images, new CompressImage.CompressListener() {
                public void onCompressSuccess(ArrayList<TImage> items) { results.add(true); }
                public void onCompressFailed(ArrayList<TImage> items, String msg) { results.add(false); }
            }).compress());
        assertEquals(Boolean.TRUE, results.poll(90, TimeUnit.SECONDS));
        assertTrue(results.isEmpty());
        return new File(images.get(0).getCompressPath());
    }

    private Set<String> stagedFiles() {
        String[] files = new File(context.getCacheDir(), "takephoto_cache").list();
        return files == null ? new HashSet<>() : new HashSet<>(Arrays.asList(files));
    }

    // Measure the synchronous part of the camera callback, including the time until it
    // yields the main looper. File preparation and test image generation are excluded.
    private void camera(File input) throws Exception {
        File capture = TFileUtils.createPhotoFile(context);
        byte[] original = digest(input);
        long[] timing = new long[3];
        ImageFlowTest.Host[] current = new ImageFlowTest.Host[1];
        try (ActivityScenario<ImageFlowTest.Host> scenario = ActivityScenario.launch(ImageFlowTest.Host.class)) {
            scenario.onActivity(a -> {
                current[0] = a;
                a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
                a.api.onPickFromCapture(Uri.fromFile(capture));
            });
            try (FileInputStream in = new FileInputStream(input);
                 FileOutputStream out = new FileOutputStream(capture)) {
                byte[] buffer = new byte[32768];
                for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
            }
            scenario.onActivity(a -> {
                timing[0] = SystemClock.elapsedRealtime();
                a.api.onActivityResult(TConstant.RC_PICK_PICTURE_FROM_CAPTURE, android.app.Activity.RESULT_OK, null);
                timing[1] = SystemClock.elapsedRealtime() - timing[0];
                timing[2] = a.callbacks.isEmpty() ? 1 : 0;
            });
            ImageFlowTest.Host host = current[0];
            assertEquals("ok", host.callbacks.poll(60, TimeUnit.SECONDS));
            long total = SystemClock.elapsedRealtime() - timing[0];
            Bundle status = new Bundle();
            status.putString("stream", "CAMERA mainMs=" + timing[1] + " totalMs=" + total
                + " deferred=" + timing[2] + " mainCallback=" + host.callbackOnMain + "\n");
            InstrumentationRegistry.getInstrumentation().sendStatus(0, status);
            File corrected = new File(host.result.getImage().getOriginalPath());
            try {
                assertTrue(host.callbackOnMain);
                assertArrayEquals(original, digest(capture));
                assertNotEquals(capture.getCanonicalFile(), corrected.getCanonicalFile());
                assertEquals("correction must yield the main thread", 1, timing[2]);
            } finally {
                corrected.delete();
            }
        } finally {
            capture.delete();
        }
    }

    // Run seed and each measured case in separate instrumentation processes.
    @Test public void largeJpeg() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        String mode = args.getString("photoCase", "smoke");
        boolean smoke = "smoke".equals(mode);
        boolean stress = "48".equals(args.getString("megapixels"));
        int width = smoke ? 2306 : stress ? 8002 : 6002;
        int height = smoke ? 1538 : stress ? 6002 : 4002;
        File input = new File(context.getCacheDir(), smoke ? "smoke.jpg" : stress ? "stress.jpg" : "large-test.jpg");
        if ("seed".equals(mode)) {
            generate(input, width, height);
            return;
        }
        if ("camera".equals(mode)) {
            camera(input);
            return;
        }
        if (smoke) generate(input, width, height);
        byte[] original = digest(input);
        Set<String> files = stagedFiles();
        File output = null;
        try {
            int start = smoke ? 0 : memoryKiB("VmRSS");
            int prior = smoke ? 0 : memoryKiB("VmHWM");
            long then = SystemClock.elapsedRealtime();
            boolean rotate = smoke || "rotate".equals(mode);
            if (rotate) {
                Uri result = ImageRotateUtil.of().correctImage(context, Uri.fromFile(input));
                output = new File(TUriParse.parseOwnUri(context, result));
            } else if ("luban".equals(mode)) {
                output = compress(input, CompressConfig.ofLuban(new LubanOptions.Builder()
                    .setMaxWidth(400).setMaxHeight(400).setMaxSize(128 * 1024).create()));
            } else if ("encode".equals(mode)) {
                output = compress(input, new CompressConfig.Builder()
                    .enablePixelCompress(false).enableQualityCompress(false).create());
            } else {
                assertEquals("sample", mode);
                output = compress(input, new CompressConfig.Builder()
                    .setMaxPixel(1600).setMaxSize(256 * 1024).create());
            }
            long elapsed = SystemClock.elapsedRealtime() - then;
            int peak = smoke ? 0 : memoryKiB("VmHWM");
            assertNotEquals(input.getCanonicalPath(), output.getCanonicalPath());
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(output.getPath(), bounds);
            assertTrue(bounds.outWidth > 0 && bounds.outHeight > 0);
            if (!smoke) {
                Bundle status = new Bundle();
                status.putString("stream", "PHOTO " + mode + " rssKiB=" + start + " priorKiB=" + prior
                    + " peakKiB=" + peak + " ms=" + elapsed + " bytes=" + output.length()
                    + " size=" + bounds.outWidth + "x" + bounds.outHeight
                    + " input=" + new java.math.BigInteger(1, original).toString(16)
                    + " sha256=" + new java.math.BigInteger(1, digest(output)).toString(16) + "\n");
                InstrumentationRegistry.getInstrumentation().sendStatus(0, status);
            }
            assertEquals("image/jpeg", bounds.outMimeType);
            assertTrue(output.getName().endsWith(".jpg"));
            if (rotate || "encode".equals(mode)) {
                assertEquals(rotate ? height : width, bounds.outWidth);
                assertEquals(rotate ? width : height, bounds.outHeight);
            } else {
                int limit = "luban".equals(mode) ? 400 : 1600;
                assertTrue(bounds.outWidth <= limit && bounds.outHeight <= limit);
                assertTrue(output.length() <= ("luban".equals(mode) ? 128 : 256) * 1024);
            }
            if (rotate || "luban".equals(mode)) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = !smoke && rotate ? 8 : 1;
                Bitmap photo = BitmapFactory.decodeFile(output.getPath(), opts);
                try {
                    int w = photo.getWidth(), h = photo.getHeight();
                    assertTrue(h > w);
                    for (int y = 0; y < h; y++) {
                        assertTrue((photo.getPixel(w / 4, y) & 255) < 128);
                        assertTrue((photo.getPixel(w * 3 / 4, y) & 255) > 128);
                    }
                    for (int x = 0; x < w; x++) {
                        if (Math.abs(x - w / 2) < 4) continue;
                        assertEquals(x > w / 2, (photo.getPixel(x, h / 2) & 255) > 128);
                    }
                } finally {
                    photo.recycle();
                }
            }
        } finally {
            if (output != null && !input.equals(output)) output.delete();
            assertArrayEquals(original, digest(input));
            assertEquals("unexpected cache artifacts", files, stagedFiles());
            if (smoke) input.delete();
        }
    }
}
