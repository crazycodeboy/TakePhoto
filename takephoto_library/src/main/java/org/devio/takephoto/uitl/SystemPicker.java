package org.devio.takephoto.uitl;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia;
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Bridge AndroidX picker results to TakePhoto's path-based API without querying the DATA column. */
public final class SystemPicker {
    public static final int REQUEST = 1009;

    private SystemPicker() {
    }

    public interface Listener {
        void ready(ArrayList<File> copies);
    }

    public static Intent create(Context context, int limit, boolean document) {
        if (Build.VERSION.SDK_INT < 29) throw new IllegalStateException("System picker requires API 29+");
        if (document) {
            return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        }
        PickVisualMediaRequest request = new PickVisualMediaRequest.Builder()
            .setMediaType(PickVisualMedia.ImageOnly.INSTANCE).build();
        if (limit <= 1) return new PickVisualMedia().createIntent(context, request);
        if (Build.VERSION.SDK_INT >= 33) limit = Math.min(limit, MediaStore.getPickImagesMaxLimit());
        return new PickMultipleVisualMedia(limit).createIntent(context, request);
    }

    public static void read(Context context, Intent data, int limit, Listener listener) {
        if (Build.VERSION.SDK_INT < 29) throw new IllegalStateException("System picker requires API 29+");
        List<Uri> items = new PickMultipleVisualMedia().parseResult(Activity.RESULT_OK, data);
        // ACTION_OPEN_DOCUMENT can ignore the requested maximum.
        if (items.isEmpty() || items.size() > limit) {
            listener.ready(null);
            return;
        }
        ContentResolver resolver = context.getContentResolver();
        File cache = context.getCacheDir();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            ArrayList<File> copies = new ArrayList<>();
            try {
                for (Uri item : items) {
                    if (!ContentResolver.SCHEME_CONTENT.equals(item.getScheme()) || cache == null) {
                        throw new IOException("Missing content URI or cache");
                    }
                    String mime = resolver.getType(item);
                    String suffix = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
                    if (mime == null || !mime.startsWith("image/") || suffix == null || !suffix.matches("[a-zA-Z0-9]+")) {
                        throw new IOException("Unsupported photo type");
                    }
                    File copy = File.createTempFile("picked-", "." + suffix, PhotoFiles.directory(cache));
                    copies.add(copy);
                    try (InputStream input = resolver.openInputStream(item);
                         FileOutputStream output = new FileOutputStream(copy)) {
                        if (input == null) throw new IOException("Missing image stream");
                        byte[] bytes = new byte[16384];
                        int count;
                        while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
                    }
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(copy.getPath(), bounds);
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Invalid image");
                }
            } catch (IOException | RuntimeException error) {
                for (File copy : copies) copy.delete();
                main.post(() -> listener.ready(null));
                return;
            }
            main.post(() -> listener.ready(copies));
        }, "TakePhoto-picker").start();
    }
}
