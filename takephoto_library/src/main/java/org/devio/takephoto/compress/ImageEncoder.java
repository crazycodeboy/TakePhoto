package org.devio.takephoto.compress;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;

import androidx.exifinterface.media.ExifInterface;

import org.devio.takephoto.uitl.TFileUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/** Content-aware encoder shared by the built-in and Luban workers. */
final class ImageEncoder {
    private ImageEncoder() {}

    // In Luban mode delegate ordinary stills. Handle PNG here to avoid decoding it twice.
    static File encode(Context context, File input, int width, int height, int bytes,
                       CompressImageUtil jpeg, boolean luban) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(input.getPath(), options);
        boolean animated = TFileUtils.isAnimated(input, options.outMimeType);
        boolean webp = "image/webp".equals(options.outMimeType);
        boolean png = "image/png".equals(options.outMimeType);
        int rotation = 0;
        boolean mirror = false;
        if (!animated && (png || webp || "image/jpeg".equals(options.outMimeType))) {
            try {
                ExifInterface exif = new ExifInterface(input.getPath());
                rotation = exif.getRotationDegrees();
                mirror = exif.isFlipped();
            } catch (IOException ignored) {
                // No usable orientation. Keep the decoded pixels as supplied.
            }
        }
        // Re-encoding drops EXIF. Handle oriented images here because Luban skips reflections.
        if (luban && !animated && !webp && !png && rotation == 0 && !mirror) return null;
        if (rotation == 90 || rotation == 270) {
            int swap = width;
            width = height;
            height = swap;
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Invalid dimensions");
        long limit = bytes > 0 ? bytes : Long.MAX_VALUE;
        // Some Android decoders round a non-power-of-two sample down.
        int sample = 1;
        while ((width > 0 && (long) width * sample < options.outWidth)
            || (height > 0 && (long) height * sample < options.outHeight)) {
            if (sample > Integer.MAX_VALUE / 2) throw new IOException("Invalid sample");
            sample *= 2;
        }
        Bitmap bitmap = null;
        File output = null;
        boolean complete = false;
        try {
            if (animated) {
                if (sample != 1 || input.length() > limit) throw new IOException("Animation exceeds limits");
            } else {
                options.inJustDecodeBounds = false;
                options.inSampleSize = sample;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                bitmap = BitmapFactory.decodeFile(input.getPath(), options);
                if (bitmap == null) throw new IOException("Cannot decode photo");
                if (mirror || rotation != 0) {
                    Matrix transform = new Matrix();
                    if (mirror) transform.setScale(-1f, 1f);
                    transform.postRotate(rotation);
                    Bitmap upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), transform, true);
                    if (upright != bitmap) bitmap.recycle();
                    bitmap = upright;
                }
                if ((!png && !webp) || !hasTransparency(bitmap)) {
                    output = TFileUtils.createPhotoFile(context);
                    if (output == null) throw new IOException("Photo cache unavailable");
                    jpeg.writeJpeg(bitmap, output);
                    complete = true;
                    return output;
                }
            }

            String suffix = webp && animated ? ".webp" : png || webp ? ".png" : ".gif";
            output = TFileUtils.createPhotoFile(context, suffix);
            try (FileOutputStream stream = new FileOutputStream(output)) {
                if (animated) {
                    // Preserve every frame, delay, loop and disposal flag.
                    try (FileInputStream source = new FileInputStream(input)) {
                        byte[] buffer = new byte[16384];
                        int count;
                        while ((count = source.read(buffer)) != -1) stream.write(buffer, 0, count);
                    }
                } else if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    throw new IOException("Cannot encode PNG");
                }
            }
            if (output.length() == 0 || output.length() > limit || (animated && output.length() != input.length())) {
                throw new IOException("Incomplete or oversized image");
            }
            complete = true;
            return output;
        } finally {
            if (bitmap != null) bitmap.recycle();
            if (!complete && output != null) output.delete();
        }
    }

    private static boolean hasTransparency(Bitmap bitmap) {
        if (!bitmap.hasAlpha()) return false;
        // Many opaque screenshots are also stored as RGBA. Keep their JPEG behavior.
        int[] row = new int[bitmap.getWidth()];
        for (int y = 0; y < bitmap.getHeight(); y++) {
            bitmap.getPixels(row, 0, row.length, 0, y, row.length, 1);
            for (int pixel : row) if ((pixel >>> 24) != 255) return true;
        }
        return false;
    }
}
