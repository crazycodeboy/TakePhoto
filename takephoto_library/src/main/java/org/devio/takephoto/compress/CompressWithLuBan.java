package org.devio.takephoto.compress;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.os.Handler;
import android.os.Looper;

import androidx.exifinterface.media.ExifInterface;

import org.devio.takephoto.model.LubanOptions;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.uitl.TFileUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import top.zibin.luban.Luban;

/** Luban adapter. Publish a batch only after all destinations are independently readable. */
public class CompressWithLuBan implements CompressImage {
    private final ArrayList<TImage> images;
    private final CompressListener listener;
    private final Context context;
    private final int width, height, maxBytes;
    private final CompressImageUtil encoder;
    private final Handler main = new Handler(Looper.getMainLooper());

    public CompressWithLuBan(Context context, CompressConfig config, ArrayList<TImage> images, CompressListener listener) {
        LubanOptions options = config.getLubanOptions();
        this.images = images == null ? null : new ArrayList<>(images);
        this.listener = listener;
        this.context = context.getApplicationContext();
        width = options.getMaxWidth();
        height = options.getMaxHeight();
        maxBytes = options.getMaxSize();
        encoder = new CompressImageUtil(this.context, new CompressConfig.Builder()
            .setMaxSize(maxBytes > 0 ? maxBytes : Integer.MAX_VALUE).create());
    }

    @Override public void compress() {
        new Thread(() -> {
            ArrayList<File> files = new ArrayList<>();
            try {
                if (images == null || images.isEmpty()) throw new IOException("No photos");
                if (new java.util.HashSet<>(images).size() != images.size()) throw new IOException("Duplicate image object");
                for (TImage image : images) {
                    if (image == null || image.getOriginalPath() == null) throw new IOException("Missing photo");
                    File input = new File(image.getOriginalPath());
                    if (!input.isFile() || input.length() == 0) throw new IOException("Empty photo");
                    File preserved = ImageEncoder.encode(context, input, width, height, maxBytes, encoder, true);
                    if (preserved != null) {
                        files.add(preserved);
                        continue;
                    }
                    File target = TFileUtils.createPhotoFile(context);
                    if (target == null) throw new IOException("Photo cache unavailable");
                    files.add(target);
                    File preview = sampledInput(input, target.getParentFile());
                    try {
                        List<File> results = Luban.with(context).load(preview == null ? input : preview).ignoreBy(0)
                            .setTargetDir(target.getParent()).setRenameListener(path -> target.getName()).get();
                        if (results.size() != 1 || !target.getCanonicalFile().equals(results.get(0).getCanonicalFile())) {
                            throw new IOException("Unexpected Luban output");
                        }
                    } finally {
                        if (preview != null) preview.delete();
                    }
                    applyLimits(target);
                }
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                for (File file : files) file.delete();
                main.post(() -> listener.onCompressFailed(images, "Luban compression failed"));
                return;
            }
            main.post(() -> {
                for (int i = 0; i < images.size(); i++) {
                    images.get(i).setCompressPath(files.get(i).getPath());
                    images.get(i).setCompressed(true);
                }
                listener.onCompressSuccess(images);
            });
        }, "TakePhoto-Luban").start();
    }

    // Luban 3.11.3 reads the entire compressed file into byte arrays for header checks.
    // Only pre-sample when the caller supplied a box much smaller than the input.
    private File sampledInput(File input, File directory) throws IOException {
        if (width <= 0 || height <= 0 || input.length() < 4L * 1024 * 1024) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(input.getPath(), opts);
        if (!"image/jpeg".equals(opts.outMimeType)) return null;
        int ratio = Math.max(opts.outWidth, opts.outHeight) / Math.max(width, height);
        if (ratio < 4) return null;
        opts.inSampleSize = Integer.highestOneBit(ratio);
        // Do not replace a large JPEG with an even larger intermediate for a high-res request.
        long sampledWidth = (opts.outWidth - 1L) / opts.inSampleSize + 1;
        long sampledHeight = (opts.outHeight - 1L) / opts.inSampleSize + 1;
        if (sampledWidth * sampledHeight > 2 * 1024 * 1024) return null;
        opts.inJustDecodeBounds = false;
        ExifInterface exif = new ExifInterface(input.getPath());
        Matrix transform = new Matrix();
        if (exif.isFlipped()) transform.setScale(-1f, 1f);
        transform.postRotate(exif.getRotationDegrees());
        Bitmap sampled = BitmapFactory.decodeFile(input.getPath(), opts);
        if (sampled == null) throw new IOException("Cannot sample JPEG");
        Bitmap upright = null;
        File preview = null;
        boolean complete = false;
        try {
            upright = Bitmap.createBitmap(sampled, 0, 0, sampled.getWidth(), sampled.getHeight(), transform, true);
            // PNG avoids another lossy JPEG pass and needs no EXIF orientation.
            preview = File.createTempFile("luban-input-", ".png", directory);
            try (FileOutputStream stream = new FileOutputStream(preview)) {
                if (!upright.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    throw new IOException("Cannot stage sampled JPEG");
                }
            }
            complete = true;
            return preview;
        } finally {
            if (upright != null && upright != sampled) upright.recycle();
            sampled.recycle();
            if (!complete && preview != null) preview.delete();
        }
    }

    private void applyLimits(File target) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(target.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Invalid photo");
        double scale = 1.0;
        if (width > 0) scale = Math.min(scale, (double) width / bounds.outWidth);
        if (height > 0) scale = Math.min(scale, (double) height / bounds.outHeight);
        // Luban may retain a PNG staging format even when its rename callback requests .jpg.
        if ("image/jpeg".equals(bounds.outMimeType) && scale >= 1
            && (maxBytes <= 0 || target.length() <= maxBytes)) return;
        int targetWidth = Math.max(1, (int) (bounds.outWidth * scale));
        int targetHeight = Math.max(1, (int) (bounds.outHeight * scale));
        // Sample before scaling, keeping at least the requested resolution on both axes.
        int ratio = Math.min(bounds.outWidth / targetWidth, bounds.outHeight / targetHeight);
        bounds.inSampleSize = Integer.highestOneBit(ratio);
        bounds.inJustDecodeBounds = false;
        Bitmap photo = BitmapFactory.decodeFile(target.getPath(), bounds);
        if (photo == null) throw new IOException("Cannot read Luban output");
        Bitmap scaled = null;
        try {
            scaled = Bitmap.createScaledBitmap(photo, targetWidth, targetHeight, true);
            if (scaled != photo) photo.recycle();
            encoder.writeJpeg(scaled, target);
        } finally {
            if (scaled != null && scaled != photo) scaled.recycle();
            if (!photo.isRecycled()) photo.recycle();
        }
    }
}
