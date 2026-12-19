package org.devio.takephoto.uitl;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;

/**
 * Author: crazycodeboy
 * Date: 2016/11/5 0007 20:10
 * Version:4.0.0
 * 技术博文：http://www.devio.org/
 * GitHub:https://github.com/crazycodeboy
 * Email:crazycodeboy@gmail.com
 */
public class TFileUtils {
    private static final String TAG = "TFileUtils";
    /** Returns a new JPEG target or null. Never fall back to the caller's file. */
    public static File getPhotoCacheDir(Context context, File file) {
        return createPhotoFile(context);
    }

    /** Allocate a separate target for a format that must survive compression. */
    public static File createPhotoFile(Context context, String suffix) throws IOException {
        if (!".png".equals(suffix) && !".gif".equals(suffix) && !".jpg".equals(suffix)) {
            throw new IOException("Unsupported output format");
        }
        return File.createTempFile("photo-", suffix, PhotoFiles.directory(context.getCacheDir()));
    }

    /** Allocate an empty app-owned JPEG destination inside the FileProvider scope. */
    public static File createPhotoFile(Context context) {
        try {
            return PhotoFiles.createOutput(context.getCacheDir());
        } catch (IOException | SecurityException e) {
            Log.e(TAG, "Cannot create a separate photo output");
            return null;
        }
    }

    public static boolean removeAfterSuccess(String source, String output) {
        return source != null && output != null
            && PhotoFiles.removeAfterSuccess(new File(source), new File(output));
    }

    public static void delete(String path) {
        try {
            if (path == null) {
                return;
            }
            File file = new File(path);
            if (!file.delete()) {
                file.deleteOnExit();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
