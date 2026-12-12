package org.devio.takephoto.compress;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;

import org.devio.takephoto.model.LubanOptions;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.uitl.TFileUtils;

import java.io.File;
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
        this.images = images;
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
                for (TImage image : images) {
                    if (image == null || image.getOriginalPath() == null) throw new IOException("Missing photo");
                    File input = new File(image.getOriginalPath());
                    if (!input.isFile() || input.length() == 0) throw new IOException("Empty photo");
                    File target = TFileUtils.createPhotoFile(context);
                    if (target == null) throw new IOException("Photo cache unavailable");
                    files.add(target);
                    List<File> results = Luban.with(context).load(input).ignoreBy(0)
                        .setTargetDir(target.getParent()).setRenameListener(path -> target.getName()).get();
                    if (results.size() != 1 || !target.getCanonicalFile().equals(results.get(0).getCanonicalFile())) {
                        throw new IOException("Unexpected Luban output");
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

    private void applyLimits(File target) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(target.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Invalid photo");
        double scale = 1.0;
        if (width > 0) scale = Math.min(scale, (double) width / bounds.outWidth);
        if (height > 0) scale = Math.min(scale, (double) height / bounds.outHeight);
        if (scale >= 1 && (maxBytes <= 0 || target.length() <= maxBytes)) return;
        Bitmap photo = BitmapFactory.decodeFile(target.getPath());
        if (photo == null) throw new IOException("Cannot read Luban output");
        Bitmap scaled = null;
        try {
            scaled = Bitmap.createScaledBitmap(photo, Math.max(1, (int) (bounds.outWidth * scale)),
                Math.max(1, (int) (bounds.outHeight * scale)), true);
            encoder.writeJpeg(scaled, target);
        } finally {
            if (scaled != null && scaled != photo) scaled.recycle();
            photo.recycle();
        }
    }
}
