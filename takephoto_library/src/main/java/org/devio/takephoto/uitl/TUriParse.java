package org.devio.takephoto.uitl;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import androidx.core.content.FileProvider;
import android.text.TextUtils;
import android.util.Log;

import org.devio.takephoto.model.TException;
import org.devio.takephoto.model.TExceptionType;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileInputStream;
import java.io.IOException;


/**
 * Uri解析工具类
 * Author: JPH
 * Date: 2015/8/26 0026 16:23
 */
public class TUriParse {
    private static final String TAG = IntentUtils.class.getName();

    /** Legacy galleries can return a path outside the provider. Only share an app-owned copy. */
    public static Uri cropInput(Context context, Uri source) throws IOException {
        try {
            return convertFileUriToFileProviderUri(context, source);
        } catch (IllegalArgumentException outsideProvider) {
            if (!ContentResolver.SCHEME_FILE.equals(source.getScheme())) throw outsideProvider;
            File input = new File(source.getPath());
            String extension = TImageFiles.getMimeTypeByFileName(input.getName());
            if (!TImageFiles.checkMimeType(context, extension)) throw new IOException("Unsupported image");
            File copy = File.createTempFile("crop-input-", extension, PhotoFiles.directory(context.getCacheDir()));
            boolean complete = false;
            try {
                TImageFiles.inputStreamToFile(new FileInputStream(input), copy);
                Uri result = getUriForFile(context, copy);
                complete = true;
                return result;
            } catch (TException e) {
                throw new IOException(e);
            } finally {
                if (!complete) copy.delete();
            }
        }
    }

    /**
     * 将scheme为file的uri转成FileProvider 提供的content uri
     *
     * @param context
     * @param uri
     * @return
     */
    public static Uri convertFileUriToFileProviderUri(Context context, Uri uri) {
        if (uri == null) {
            return null;
        }
        if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) {
            return getUriForFile(context, new File(uri.getPath()));
        }
        return uri;

    }

    /**
     * 获取一个临时的Uri, 文件名随机生成
     *
     * @param context
     * @return
     */
    public static Uri getTempUri(Context context) {
        File file = TFileUtils.createPhotoFile(context);
        return file == null ? null : getUriForFile(context, file);
    }

    /**
     * 获取一个临时的Uri, 通过传入字符串路径
     *
     * @param context
     * @param path
     * @return
     */
    public static Uri getTempUri(Context context, String path) {
        File file = new File(path);
        return getTempUri(context, file);
    }

    /**
     * 获取一个临时的Uri, 通过传入File对象
     *
     * @param context
     * @return
     */
    public static Uri getTempUri(Context context, File file) {
        if (!file.getParentFile().exists()) {
            file.getParentFile().mkdirs();
        }
        return getUriForFile(context, file);
    }

    /**
     * 创建一个用于拍照图片输出路径的Uri (FileProvider)
     *
     * @param context
     * @return
     */
    public static Uri getUriForFile(Context context, File file) {
        return FileProvider.getUriForFile(context, TConstant.getFileProviderName(context), file);
    }

    /**
     * 将TakePhoto 提供的Uri 解析出文件绝对路径
     *
     * @param uri
     * @return
     */
    public static String parseOwnUri(Context context, Uri uri) {
        if (uri == null) {
            return null;
        }
        if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) return uri.getPath();
        if (!TextUtils.equals(uri.getAuthority(), TConstant.getFileProviderName(context))) return null;
        String path = uri.getPath();
        if (path == null) return null;
        File dir;
        String suffix;
        if (path.startsWith("/photos/") && context.getCacheDir() != null) {
            dir = new File(context.getCacheDir(), "takephoto_cache");
            suffix = path.substring("/photos/".length());
        } else if (path.startsWith("/pictures/")) {
            File pictures = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (pictures == null) return null;
            dir = new File(pictures, "TakePhoto");
            suffix = path.substring("/pictures/".length());
        } else {
            return null;
        }
        try {
            File file = new File(dir, suffix).getCanonicalFile();
            return file.getPath().startsWith(dir.getCanonicalPath() + File.separator) ? file.getPath() : null;
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    /**
     * 通过URI获取文件的路径
     *
     * @param uri
     * @param activity
     * @return Author JPH
     * Date 2016/6/6 0006 20:01
     */
    public static String getFilePathWithUri(Uri uri, Activity activity) throws TException {
        if (uri == null) {
            Log.w(TAG, "uri is null,activity may have been recovered?");
            throw new TException(TExceptionType.TYPE_URI_NULL);
        }
        File picture = getFileWithUri(uri, activity);
        String picturePath = picture == null ? null : picture.getPath();
        if (TextUtils.isEmpty(picturePath)) {
            throw new TException(TExceptionType.TYPE_URI_PARSE_FAIL);
        }
        if (!TImageFiles.checkMimeType(activity, TImageFiles.getMimeType(activity, uri))) {
            throw new TException(TExceptionType.TYPE_NOT_IMAGE);
        }
        return picturePath;
    }

    /**
     * 通过URI获取文件
     *
     * @param uri
     * @param activity
     * @return Author JPH
     * Date 2016/10/25
     */
    public static File getFileWithUri(Uri uri, Activity activity) {
        String picturePath = null;
        String scheme = uri.getScheme();
        if (ContentResolver.SCHEME_CONTENT.equals(scheme)
            && TextUtils.equals(uri.getAuthority(), TConstant.getFileProviderName(activity))) {
            picturePath = parseOwnUri(activity, uri);
        } else if (ContentResolver.SCHEME_CONTENT.equals(scheme)) {
            String[] filePathColumn = {MediaStore.Images.Media.DATA};
            Cursor cursor = activity.getContentResolver().query(uri, filePathColumn, null, null, null);//从系统表中查询指定Uri对应的照片
            if (cursor == null) return null;
            try {
                int columnIndex = cursor.getColumnIndex(filePathColumn[0]);
                if (columnIndex >= 0 && cursor.moveToFirst()) {
                    picturePath = cursor.getString(columnIndex);
                }
            } finally {
                cursor.close();
            }
        } else if (ContentResolver.SCHEME_FILE.equals(scheme)) {
            picturePath = uri.getPath();
        }
        return TextUtils.isEmpty(picturePath) ? null : new File(picturePath);
    }

    /**
     * 通过从文件中得到的URI获取文件的路径
     *
     * @param uri
     * @param activity
     * @return Author JPH
     * Date 2016/6/6 0006 20:01
     */
    public static String getFilePathWithDocumentsUri(Uri uri, Activity activity) throws TException {
        if (uri == null) {
            Log.e(TAG, "uri is null,activity may have been recovered?");
            return null;
        }
        if (ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) && uri.getPath().contains("document")) {
            File tempFile = TImageFiles.getTempFile(activity, uri);
            try {
                TImageFiles.inputStreamToFile(activity.getContentResolver().openInputStream(uri), tempFile);
                return tempFile.getPath();
            } catch (FileNotFoundException e) {
                e.printStackTrace();
                throw new TException(TExceptionType.TYPE_NO_FIND);
            }
        } else {
            return getFilePathWithUri(uri, activity);
        }
    }
}
