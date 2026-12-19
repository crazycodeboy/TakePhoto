package org.devio.takephoto.compress;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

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
    private final Handler mhHandler = new Handler(Looper.getMainLooper());

    public CompressImageUtil(Context context, CompressConfig config) {
        this.context = context;
        this.config = config == null ? CompressConfig.ofDefaultConfig() : config;
    }

    public void compress(final String imagePath, final CompressListener listener) {
        new Thread(() -> {
            File output;
            try {
                int side = config.isEnablePixelCompress() ? config.getMaxPixel() : Integer.MAX_VALUE;
                int bytes = config.isEnableQualityCompress() ? config.getMaxSize() : Integer.MAX_VALUE;
                if (side <= 0 || bytes <= 0) throw new IOException("Invalid limits");
                output = ImageEncoder.encode(context, new File(imagePath), side, side, bytes, this, false);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                sendMsg(false, imagePath, context.getString(org.devio.takephoto.R.string.msg_compress_failed), listener);
                return;
            }
            sendMsg(true, output.getPath(), null, listener);
        }, "TakePhoto-compress").start();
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
