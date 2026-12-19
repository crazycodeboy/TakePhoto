package org.devio.takephoto.uitl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import androidx.exifinterface.media.ExifInterface;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import org.devio.takephoto.model.TException;
import org.devio.takephoto.model.TExceptionType;

/**
 * 图片旋转角度修正工具类
 * Author: crazycodeboy
 * Date: 2016/9/21 0007 20:10
 * Version:3.0.0
 * 技术博文：http://www.devio.org
 * GitHub:https://github.com/crazycodeboy
 * Email:crazycodeboy@gmail.com
 */
public class ImageRotateUtil {

    public static ImageRotateUtil of() {
        return new ImageRotateUtil();
    }

    private ImageRotateUtil() {
    }

    /**
     * 纠正照片的旋转角度
     *
     * @return The original URI when no transform is needed, otherwise a new cache URI.
     */
    public Uri correctImage(Context context, Uri path) throws TException {
        String imagePath = TUriParse.parseOwnUri(context, path);
        if (imagePath == null) throw new TException(TExceptionType.TYPE_URI_NULL);
        File output = null;
        Bitmap rotated = null;
        boolean complete = false;
        try {
            Matrix matrix = orientationTransform(imagePath);
            if (matrix.isIdentity()) return path;
            rotated = transform(imagePath, matrix);
            boolean png = imagePath.toLowerCase(java.util.Locale.ROOT).endsWith(".png");
            output = TFileUtils.createPhotoFile(context, png ? ".png" : ".jpg");
            FileOutputStream stream = new FileOutputStream(output);
            try {
                if (!rotated.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 100, stream)) {
                    throw new IOException("Rotation encoding failed");
                }
            } finally {
                stream.close();
            }
            if (output.length() == 0) throw new IOException("Empty rotated photo");
            Uri result = TUriParse.getUriForFile(context, output);
            complete = true;
            return result;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            throw new TException(TExceptionType.TYPE_WRITE_FAIL);
        } finally {
            if (!complete && output != null) output.delete();
            if (rotated != null) rotated.recycle();
        }
    }

    private static final int MAX_STRIP_PIXELS = 8 * 1024 * 1024;

    private static Bitmap transform(String path, Matrix matrix) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        // Keep the platform's color conversion for wide-gamut images and other codecs.
        if ("image/jpeg".equals(bounds.outMimeType)
            && (long) bounds.outWidth * bounds.outHeight > 2 * 1024 * 1024
            && (Build.VERSION.SDK_INT < 26 || bounds.outColorSpace == null || bounds.outColorSpace.isSrgb())) {
            return transformJpeg(path, matrix);
        }
        Bitmap source = BitmapFactory.decodeFile(path);
        if (source == null) throw new IOException("Cannot decode image");
        Bitmap result = null;
        try {
            result = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
            return result;
        } finally {
            if (source != result) source.recycle();
        }
    }

    // Keep one full-resolution destination and a single strip of source pixels.
    private static Bitmap transformJpeg(String path, Matrix matrix) throws IOException {
        BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(path, false);
        if (decoder == null) throw new IOException("Cannot open JPEG");
        Bitmap result = null;
        boolean complete = false;
        try {
            int width = decoder.getWidth(), height = decoder.getHeight();
            RectF frame = new RectF(0, 0, width, height);
            matrix.mapRect(frame);
            result = Bitmap.createBitmap(Math.round(frame.width()), Math.round(frame.height()), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            canvas.translate(-frame.left, -frame.top);
            canvas.concat(matrix);
            // Target three strips, capped at 32 MiB of ARGB pixels. Align to JPEG blocks.
            int rows = Math.max(16, Math.min(MAX_STRIP_PIXELS / width, (height + 47) / 3) / 16 * 16);
            for (int top = 0; top < height; top += rows) {
                Rect area = new Rect(0, top, width, Math.min(height, top + rows));
                Bitmap strip = decoder.decodeRegion(area, null);
                if (strip == null) throw new IOException("Cannot decode JPEG strip");
                try {
                    canvas.drawBitmap(strip, null, area, null);
                } finally {
                    strip.recycle();
                }
            }
            complete = true;
            return result;
        } finally {
            decoder.recycle();
            if (!complete && result != null) result.recycle();
        }
    }

    private Matrix orientationTransform(String path) {
        Matrix matrix = new Matrix();
        try {
            ExifInterface exif = new ExifInterface(path);
            // AndroidX expresses mirrored orientations as a horizontal flip followed by rotation.
            if (exif.isFlipped()) matrix.setScale(-1f, 1f);
            matrix.postRotate(exif.getRotationDegrees());
        } catch (IOException ignored) {
            // Preserve the original URI if the orientation cannot be read.
        }
        return matrix;
    }
}
