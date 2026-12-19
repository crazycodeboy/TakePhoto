package org.devio.takephoto.compress;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Bitmap.Config;
import android.graphics.BitmapFactory;
import android.os.Handler;

import org.devio.takephoto.uitl.TFileUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * 压缩照片
 *
 * @author JPH
 *         Date 2015-08-26 下午1:44:26
 *         Version:1.0.3
 */
public class CompressImageUtil {
    private final CompressConfig config;
    private final Context context;
    private final Handler mhHandler = new Handler();

    public CompressImageUtil(Context context, CompressConfig config) {
        this.context = context;
        this.config = config == null ? CompressConfig.ofDefaultConfig() : config;
    }

    public void compress(final String imagePath, final CompressListener listener) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                File output = null;
                Bitmap bitmap = null;
                boolean success = false;
                try {
                    bitmap = config.isEnablePixelCompress()
                        ? decodeSampled(imagePath) : BitmapFactory.decodeFile(imagePath);
                    if (bitmap == null) {
                        throw new IOException("Cannot decode photo");
                    }
                    output = TFileUtils.getPhotoCacheDir(context, new File(imagePath));
                    if (output == null) {
                        throw new IOException("Photo cache unavailable");
                    }
                    writeJpeg(bitmap, output);
                    success = true;
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    // Do not expose a partially written image to callers.
                    if (output != null) {
                        try {
                            output.delete();
                        } catch (SecurityException ignored) {
                            // The file is in our disposable cache.
                        }
                    }
                } finally {
                    // This worker owns the decode. Release it before starting the next photo.
                    if (bitmap != null) bitmap.recycle();
                }
                if (success) {
                    sendMsg(true, output.getPath(), null, listener);
                } else {
                    sendMsg(false, imagePath, context.getString(org.devio.takephoto.R.string.msg_compress_failed), listener);
                }
            }
        }).start();
    }

    void writeJpeg(Bitmap bitmap, File output) throws IOException {
        long limit = config.isEnableQualityCompress() ? config.getMaxSize() : Long.MAX_VALUE;
        if (limit <= 0) throw new IOException("Invalid byte limit");
        // Both callers own a disposable cache file and delete it on failure.
        for (int quality = 100; quality >= 5; quality -= 5) {
            long size;
            try (FileOutputStream file = new FileOutputStream(output)) {
                LimitedOutput stream = new LimitedOutput(file, limit);
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream) || stream.size == 0) {
                    throw new IOException("JPEG encoding failed");
                }
                size = stream.size;
            }
            if (size > limit) continue;
            if (output.length() != size) throw new IOException("Incomplete JPEG");
            return;
        }
        throw new IOException("JPEG exceeds maxSize");
    }

    // Discard the rest of an oversized attempt without buffering the JPEG in the heap.
    private static final class LimitedOutput extends OutputStream {
        private final OutputStream file;
        private final long limit;
        private long size;

        LimitedOutput(OutputStream file, long limit) {
            this.file = file;
            this.limit = limit;
        }

        @Override public void write(int value) throws IOException {
            if (++size <= limit) file.write(value);
        }

        @Override public void write(byte[] data, int offset, int length) throws IOException {
            size += length;
            if (size <= limit) file.write(data, offset, length);
        }
    }

    private Bitmap decodeSampled(String imgPath) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(imgPath, options);
        int limit = config.getMaxPixel();
        if (limit <= 0 || options.outWidth <= 0 || options.outHeight <= 0) return null;

        // Some Android decoders round a non-power-of-two sample down. A requested
        // sample of 3 can therefore return a bitmap twice as large as expected.
        int longest = Math.max(options.outWidth, options.outHeight);
        int sample = 1;
        while ((long) limit * sample < longest) {
            if (sample > Integer.MAX_VALUE / 2) return null;
            sample *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        options.inPreferredConfig = Config.ARGB_8888;
        return BitmapFactory.decodeFile(imgPath, options);
    }

    private void sendMsg(final boolean isSuccess, final String imagePath, final String message, final CompressListener listener) {
        mhHandler.post(new Runnable() {
            @Override
            public void run() {
                if (isSuccess) {
                    listener.onCompressSuccess(imagePath);
                } else {
                    listener.onCompressFailed(imagePath, message);
                }
            }
        });
    }

    /**
     * 压缩结果监听器
     */
    public interface CompressListener {
        /**
         * 压缩成功
         *
         * @param imgPath 压缩图片的路径
         */
        void onCompressSuccess(String imgPath);

        /**
         * 压缩失败
         *
         * @param imgPath 压缩失败的图片
         * @param msg     失败的原因
         */
        void onCompressFailed(String imgPath, String msg);
    }
}
