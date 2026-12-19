package org.devio.takephoto.uitl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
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
        Bitmap input = null;
        Bitmap rotated = null;
        boolean complete = false;
        try {
            Matrix matrix = orientationTransform(imagePath);
            if (matrix.isIdentity()) return path;
            input = BitmapFactory.decodeFile(imagePath);
            if (input == null) throw new IOException("Cannot decode image");
            rotated = Bitmap.createBitmap(input, 0, 0, input.getWidth(), input.getHeight(), matrix, true);
            output = PhotoFiles.createOutput(context.getCacheDir());
            FileOutputStream stream = new FileOutputStream(output);
            try {
                if (!rotated.compress(Bitmap.CompressFormat.JPEG, 100, stream)) {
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
            if (rotated != null && rotated != input) rotated.recycle();
            if (input != null) input.recycle();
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
