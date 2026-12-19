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
        ArrayList<Uri> items = selection(data, limit);
        if (items == null) {
            listener.ready(null);
            return;
        }
        copySelection(context, items, listener);
    }

    /** Keep only URIs for a retry after recreation. Never save an external Intent's extras. */
    public static ArrayList<Uri> selection(Intent data, int limit) {
        List<Uri> items = new PickMultipleVisualMedia().parseResult(Activity.RESULT_OK, data);
        // ACTION_OPEN_DOCUMENT can ignore the requested maximum.
        return items.isEmpty() || items.size() > limit ? null : new ArrayList<>(items);
    }

    public static void copySelection(Context context, ArrayList<Uri> items, Listener listener) {
        copySelection(context, items, false, listener);
    }

    public static void copySelection(Context context, ArrayList<Uri> items, boolean correct, Listener listener) {
        copy(context, items, false, correct, listener);
    }

    /** Only explicit crop callers can supply local files. Never open file: results from a picker. */
    public static void copyForCrop(Context context, Uri source, Listener listener) {
        copy(context, java.util.Collections.singletonList(source), true, false, listener);
    }

    private static void copy(Context context, List<Uri> items, boolean allowFile, boolean correct, Listener listener) {
        Context app = context.getApplicationContext();
        ContentResolver resolver = context.getContentResolver();
        File cache = context.getCacheDir();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            ArrayList<File> copies = new ArrayList<>();
            try {
                for (Uri item : items) {
                    boolean file = allowFile && ContentResolver.SCHEME_FILE.equals(item.getScheme());
                    if ((!file && !ContentResolver.SCHEME_CONTENT.equals(item.getScheme())) || cache == null) {
                        throw new IOException("Missing content URI or cache");
                    }
                    File copy = File.createTempFile("picked-", ".tmp", PhotoFiles.directory(cache));
                    copies.add(copy);
                    JpegEnd jpeg = new JpegEnd();
                    try (InputStream input = resolver.openInputStream(item);
                         FileOutputStream output = new FileOutputStream(copy)) {
                        if (input == null) throw new IOException("Missing image stream");
                        byte[] bytes = new byte[16384];
                        int count;
                        while ((count = input.read(bytes)) != -1) {
                            jpeg.accept(bytes, count);
                            output.write(bytes, 0, count);
                        }
                    }
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(copy.getPath(), bounds);
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outMimeType == null) {
                        throw new IOException("Invalid image");
                    }
                    if ("image/jpeg".equals(bounds.outMimeType) && !jpeg.complete()) {
                        throw new IOException("Incomplete JPEG");
                    }
                    // Providers may report the original filename even after transcoding.
                    String suffix = "image/jpeg".equals(bounds.outMimeType) ? "jpg"
                        : MimeTypeMap.getSingleton().getExtensionFromMimeType(bounds.outMimeType);
                    if (suffix == null || !suffix.matches("[a-zA-Z0-9]+")) throw new IOException("Unknown format");
                    File named = new File(copy.getParentFile(), copy.getName().replace(".tmp", "." + suffix));
                    if (named.exists() || !copy.renameTo(named)) throw new IOException("Cannot name copy");
                    copies.set(copies.size() - 1, named);
                    if (correct && ("jpg".equals(suffix) || "png".equals(suffix))
                        && !TFileUtils.isAnimated(named, bounds.outMimeType)) {
                        // Work on our stream copy only. The provider's original is never writable here.
                        Uri local = Uri.fromFile(named);
                        Uri upright = ImageRotateUtil.of().correctImage(app, local);
                        if (!local.equals(upright)) {
                            String path = TUriParse.parseOwnUri(app, upright);
                            if (path == null) throw new IOException("Missing corrected copy");
                            copies.set(copies.size() - 1, new File(path));
                            named.delete();
                        }
                    }
                }
            } catch (IOException | org.devio.takephoto.model.TException | RuntimeException | OutOfMemoryError error) {
                for (File copy : copies) copy.delete();
                main.post(() -> listener.ready(null));
                return;
            }
            main.post(() -> listener.ready(copies));
        }, "TakePhoto-picker").start();
    }
}
