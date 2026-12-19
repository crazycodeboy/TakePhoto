package org.devio.takephoto.uitl;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import org.devio.takephoto.model.TException;
import org.devio.takephoto.model.TExceptionType;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * ImageFiles工具类
 *
 * @author JPH
 *         Date 2016/6/7 0007 9:39
 */
public class TImageFiles {
    private static final String TAG = IntentUtils.class.getName();

    /**
     * 将bitmap写入到文件
     *
     * @param bitmap
     */
    public static void writeToFile(Bitmap bitmap, Uri imageUri) {
        if (bitmap == null || imageUri == null || imageUri.getPath() == null) return;
        File file = new File(imageUri.getPath()).getAbsoluteFile();
        String name = file.getName().toLowerCase(java.util.Locale.ROOT);
        Bitmap.CompressFormat format;
        if (name.endsWith(".png")) format = Bitmap.CompressFormat.PNG;
        else if (name.endsWith(".jpg") || name.endsWith(".jpeg")) format = Bitmap.CompressFormat.JPEG;
        else return;
        File stage = null;
        try {
            stage = File.createTempFile("takephoto-write-", ".tmp", file.getParentFile());
            try (FileOutputStream stream = new FileOutputStream(stage)) {
                if (!bitmap.compress(format, 100, stream)) throw new IOException("Encoding failed");
            }
            if (stage.length() == 0 || !stage.renameTo(file)) throw new IOException("Cannot save photo");
            stage = null;
        } catch (IOException e) {
            Log.e(TAG, "Cannot write photo");
        } finally {
            if (stage != null) stage.delete();
        }
    }

    /**
     * InputStream 转File
     */
    public static void inputStreamToFile(InputStream is, File file) throws TException {
        try (InputStream input = is) {
            if (input == null || file == null) throw new IOException("Missing image stream");
            try (FileOutputStream output = new FileOutputStream(file)) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            }
        } catch (IOException e) {
            throw new TException(TExceptionType.TYPE_WRITE_FAIL);
        }
    }

    /**
     * 获取临时文件
     *
     * @param context
     * @param photoUri
     * @return
     */
    public static File getTempFile(Activity context, Uri photoUri) throws TException {
        String minType = getMimeType(context, photoUri);
        if (!checkMimeType(context, minType)) {
            throw new TException(TExceptionType.TYPE_NOT_IMAGE);
        }
        try {
            return new File(PhotoFiles.directory(context.getCacheDir()), UUID.randomUUID() + (minType.startsWith(".") ? minType : "." + minType));
        } catch (IOException e) {
            throw new TException(TExceptionType.TYPE_WRITE_FAIL);
        }
    }

    /**
     * 检查文件类型是否是图片
     *
     * @param minType
     * @return
     */
    public static boolean checkMimeType(Context context, String minType) {
        boolean isPicture = minType != null &&
            minType.toLowerCase(java.util.Locale.ROOT).matches("[.]?(jpe?g|gif|png|bmp|webp|heic|heif|avif)");
        if (!isPicture) {
            Toast.makeText(context, context.getResources().getText(org.devio.takephoto.R.string.tip_type_not_image), Toast.LENGTH_SHORT).show();
        }
        return isPicture;
    }

    /**
     * To find out the extension of required object in given uri
     * Solution by http://stackoverflow.com/a/36514823/1171484
     */
    public static String getMimeType(Activity context, Uri uri) {
        String extension;
        //Check uri format to avoid null
        if (ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            //If scheme is a content
            extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(context.getContentResolver().getType(uri));
            if (TextUtils.isEmpty(extension)) {
                extension = MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(new File(uri.getPath())).toString());
            }
        } else {
            //If scheme is a File
            //This will replace white spaces with %20 and also other special characters. This will avoid returning null values on file
            // name with spaces and special characters.
            extension = MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(new File(uri.getPath())).toString());
            if (TextUtils.isEmpty(extension)) {
                extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(context.getContentResolver().getType(uri));
            }
        }
        if (TextUtils.isEmpty(extension)) {
            File local = TUriParse.getFileWithUri(uri, context);
            if (local != null) extension = getMimeTypeByFileName(local.getName());
        }
        return extension;
    }

    public static String getMimeTypeByFileName(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot);
    }
}
