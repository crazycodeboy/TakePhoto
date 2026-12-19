package org.devio.takephoto.uitl;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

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
        if (!".png".equals(suffix) && !".gif".equals(suffix) && !".webp".equals(suffix) && !".jpg".equals(suffix)) {
            throw new IOException("Unsupported output format");
        }
        return File.createTempFile("photo-", suffix, PhotoFiles.directory(context.getCacheDir()));
    }

    /** Detect animation before decoding a single frame. The type must come from the decoder. */
    public static boolean isAnimated(File file, String type) throws IOException {
        if ("image/gif".equals(type)) return true;
        boolean webp = "image/webp".equals(type);
        if (!webp && !"image/png".equals(type)) return false;
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            if (webp) {
                // The VP8X feature flags precede all WebP animation chunks.
                input.seek(12);
                if (input.readInt() != 0x56503858) return false;
                input.seek(20);
                return (input.readUnsignedByte() & 2) != 0;
            }
            // APNG requires acTL before the first IDAT. Skip payloads without allocating them.
            input.seek(8);
            long size = input.length();
            for (int i = 0; i < 512; i++) {
                long length = input.readInt() & 0xffffffffL;
                int chunk = input.readInt();
                long next = input.getFilePointer() + length + 4;
                if (next > size) throw new IOException("Invalid PNG chunk");
                if (chunk == 0x6163544c) return true; // acTL
                if (chunk == 0x49444154) return false; // IDAT
                input.seek(next);
            }
            throw new IOException("Too many PNG header chunks");
        }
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
