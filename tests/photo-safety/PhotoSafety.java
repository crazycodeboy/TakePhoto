import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import com.darsh.multipleimageselect.models.Image;
import org.devio.takephoto.app.TakePhoto;
import org.devio.takephoto.app.TakePhotoImpl;
import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.model.CropOptions;
import org.devio.takephoto.model.MultipleCrop;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.model.TResult;
import org.devio.takephoto.uitl.TImageFiles;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.devio.takephoto.uitl.TConstant.RC_PICK_MULTIPLE;
import static org.devio.takephoto.uitl.TConstant.RC_CROP;
import static org.devio.takephoto.uitl.TConstant.RC_PICK_PICTURE_FROM_CAPTURE;
import static org.devio.takephoto.uitl.TConstant.RC_PICK_PICTURE_FROM_DOCUMENTS_ORIGINAL;
import static org.devio.takephoto.uitl.TConstant.RC_PICK_PICTURE_FROM_GALLERY_ORIGINAL;

/** Black-box assertions shared by the legacy tag and the local source tree. */
public class PhotoSafety {
    private static final int LIMIT = 200_000;
    private final Path root = Files.createTempDirectory(Path.of("."), "fixtures-").toAbsolutePath();

    private PhotoSafety() throws IOException {}

    private static void check(String scenario, boolean safe) {
        System.out.println((safe ? "PASS " : "FAIL ") + scenario);
    }

    private Path jpeg(String fileName, long seed) throws IOException {
        Path path = root.resolve(fileName);
        Files.createDirectories(path.getParent());
        var image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
        var random = new Random(seed);
        for (int x = 0; x < 256; x++) {
            for (int y = 0; y < 256; y++) image.setRGB(x, y, random.nextInt());
        }
        if (!ImageIO.write(image, "jpg", path.toFile())) throw new IOException("No JPEG writer");
        return path;
    }

    private static boolean unchanged(Path path, byte[] original) throws IOException {
        return Files.isRegularFile(path) && Arrays.equals(original, Files.readAllBytes(path));
    }

    private record Event(String state, TResult result) {
        boolean ok() { return state.equals("success"); }
        boolean failed() { return state.equals("fail"); }
        TImage image() { return result.getImage(); }
    }

    private final class Host implements TakePhoto.TakeResultListener {
        final Activity activity = new Activity();
        final LinkedBlockingQueue<Event> events = new LinkedBlockingQueue<>();
        final TakePhoto api;

        Host() throws IOException {
            activity.cache = Files.createTempDirectory(root, "cache-").toFile();
            api = new TakePhotoImpl(activity, this);
        }

        public void takeSuccess(TResult result) { events.add(new Event("success", result)); }
        public void takeFail(TResult result, String msg) { events.add(new Event("fail", result)); }
        public void takeCancel() { events.add(new Event("cancel", null)); }

        void compress(boolean keep, int limit) {
            api.onEnableCompress(new CompressConfig.Builder().enableReserveRaw(keep)
                .setMaxSize(limit).create(), false);
        }

        void blockCache() throws IOException {
            activity.cache = Files.createTempDirectory(root, "blocked-").toFile();
            Files.writeString(activity.cache.toPath().resolve("takephoto_cache"), "not a directory");
        }

        Event await() throws InterruptedException {
            Event event = events.poll(10, TimeUnit.SECONDS);
            if (event == null || !events.isEmpty()) throw new AssertionError("Missing or duplicate callback");
            return event;
        }

        void startCamera(Path input) throws IOException {
            byte[] capture = Files.readAllBytes(input);
            Files.write(input, new byte[0]);
            api.onPickFromCapture(Uri.fromFile(input.toFile()));
            Files.write(input, capture);
        }

        Event camera(Path input, int resultCode) throws InterruptedException, IOException {
            startCamera(input);
            api.onActivityResult(activity.launchedCode, resultCode, null);
            return await();
        }

        Event pick(Path... paths) throws InterruptedException {
            api.onPickMultiple(4);
            Intent result = new Intent();
            var images = new ArrayList<Image>();
            for (Path path : paths) images.add(new Image(path.toString()));
            result.items = images;
            api.onActivityResult(activity.launchedCode, Activity.RESULT_OK, result);
            return await();
        }
    }

    private void cameraVisibility() throws Exception {
        Host host = new Host();
        android.content.pm.PackageManager.hidden = true;
        try {
            host.api.onPickFromCapture(Uri.fromFile(root.resolve("hidden-camera.jpg").toFile()));
            check("Camera launches when query is filtered", host.activity.launched != null && host.events.isEmpty());
        } finally {
            android.content.pm.PackageManager.hidden = false;
        }
    }

    private void cameraPolicy(boolean keep) throws Exception {
        var host = new Host();
        Path camera = jpeg("camera-" + keep + ".jpg", 1);
        byte[] original = Files.readAllBytes(camera);
        host.compress(keep, LIMIT);
        Event success = host.camera(camera, Activity.RESULT_OK);
        check("Valid capture respects keep=" + keep, success.ok()
            && (keep ? unchanged(camera, original) : !Files.exists(camera))
            && ImageIO.read(Path.of(success.image().getCompressPath()).toFile()) != null);

        Path corrupt = Files.writeString(root.resolve("corrupt-" + keep + ".jpg"), "broken");
        byte[] input = Files.readAllBytes(corrupt);
        host.compress(keep, LIMIT);
        Event failure = host.camera(corrupt, Activity.RESULT_OK);
        check("Decode failure preserves capture, keep=" + keep, failure.failed() && unchanged(corrupt, input));

        host.blockCache();
        Path denied = jpeg("denied-" + keep + ".jpg", 3);
        byte[] before = Files.readAllBytes(denied);
        host.compress(keep, LIMIT);
        Event blocked = host.camera(denied, Activity.RESULT_OK);
        check("Blocked cache preserves capture, keep=" + keep, blocked.failed() && unchanged(denied, before));
    }

    private void galleryAfter(String prior) throws Exception {
        var host = new Host();
        if (!prior.equals("fresh")) {
            Event event = host.camera(jpeg("previous-" + prior + ".jpg", 4),
                prior.equals("cancel") ? Activity.RESULT_CANCELED : Activity.RESULT_OK);
            if (!event.state().equals(prior)) throw new AssertionError("Unexpected initial state");
        }
        Path gallery = jpeg("gallery-" + prior + ".jpg", 5);
        byte[] before = Files.readAllBytes(gallery);
        host.compress(false, LIMIT);
        Event result = host.pick(gallery);
        TImage image = result.result() == null ? null : result.image();
        TImage.FromType source = image == null ? null : image.getFromType();
        boolean intact = unchanged(gallery, before);
        String status = intact ? "unchanged" : Files.notExists(gallery) ? "missing" : "changed";
        System.out.printf("OBS prior=%-7s callback=%-7s source=%-6s original=%s%n",
            prior, result.state(), source, status);
        check("Multi-select preserves gallery bytes (" + prior + ")", result.ok() && intact);
        check("Multi-select source is OTHER (" + prior + ")", result.ok() && source == TImage.FromType.OTHER);
    }

    private void files() throws Exception {
        var host = new Host();
        Path a = jpeg("one/photo.jpg", 10);
        Path b = jpeg("two/photo.jpg", 11);
        byte[] first = Files.readAllBytes(a), second = Files.readAllBytes(b);
        host.compress(true, LIMIT);
        Event pair = host.pick(a, b);
        if (!pair.ok()) throw new AssertionError("Unable to compress valid fixtures");
        var list = pair.result().getImages();
        Path x = Path.of(list.get(0).getCompressPath()), y = Path.of(list.get(1).getCompressPath());
        check("Same name gives independent JPEGs", !Files.isSameFile(x, y) && Files.mismatch(x, y) != -1
            && ImageIO.read(x.toFile()) != null && ImageIO.read(y.toFile()) != null);
        check("Batch keeps both originals", unchanged(a, first) && unchanged(b, second));

        host.compress(true, 1024);
        Event tiny = host.pick(b);
        check("No oversized success at 1 KiB", tiny.failed() || (tiny.ok()
            && Files.size(Path.of(tiny.image().getCompressPath())) <= 1024));
        check("Size limit preserves input", unchanged(b, second));

        host.blockCache();
        host.compress(true, LIMIT);
        Event denied = host.pick(a);
        check("No in-place fallback when cache fails", denied.failed() && unchanged(a, first));

        var pixel = new Host();
        pixel.blockCache();
        pixel.api.onEnableCompress(new CompressConfig.Builder().enableQualityCompress(false).create(), false);
        Event scaled = pixel.pick(b);
        check("Pixel-only compression also preserves input on failure", scaled.failed() && unchanged(b, second));
    }

    private void lifecycle() throws Exception {
        var empty = new Host();
        empty.compress(true, LIMIT);
        boolean handled;
        try {
            handled = empty.pick().failed();
            for (int code : new int[]{RC_PICK_MULTIPLE, RC_PICK_PICTURE_FROM_DOCUMENTS_ORIGINAL,
                    RC_PICK_PICTURE_FROM_GALLERY_ORIGINAL, RC_PICK_PICTURE_FROM_CAPTURE}) {
                var missing = new Host();
                missing.compress(false, LIMIT);
                if (code == RC_PICK_MULTIPLE) missing.api.onPickMultiple(4);
                if (code == RC_PICK_PICTURE_FROM_GALLERY_ORIGINAL) missing.api.onPickFromGallery();
                if (code == RC_PICK_PICTURE_FROM_DOCUMENTS_ORIGINAL) missing.api.onPickFromDocuments();
                if (code == RC_PICK_PICTURE_FROM_CAPTURE) {
                    missing.api.onPickFromCapture(Uri.fromFile(root.resolve("empty-camera.jpg").toFile()));
                }
                missing.api.onActivityResult(missing.activity.launchedCode, Activity.RESULT_OK, null);
                handled &= missing.await().failed();
            }
        } catch (NullPointerException | IndexOutOfBoundsException oldBehavior) {
            handled = false;
        }
        check("Empty or missing image returns one failure", handled);

        var first = new Host();
        first.startCamera(jpeg("restored.jpg", 8));
        Bundle saved = new Bundle();
        first.api.onSaveInstanceState(saved);
        var restored = new Host();
        restored.api.onCreate(saved);
        restored.api.onActivityResult(RC_PICK_PICTURE_FROM_CAPTURE, Activity.RESULT_OK, null);
        Event event = restored.await();
        check("Restored capture retains CAMERA source", event.ok()
            && event.image().getFromType() == TImage.FromType.CAMERA);
    }

    private void cropCancel(boolean hasIntent, boolean staleFile, boolean compress) throws Exception {
        var host = new Host();
        Path input = jpeg("crop-input.jpg", 15);
        byte[] before = Files.readAllBytes(input);
        Path output = root.resolve("crop-" + hasIntent + "-" + staleFile + "-" + compress + ".jpg");
        if (staleFile) ImageIO.write(new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB), "jpg", output.toFile());
        byte[] old = staleFile ? Files.readAllBytes(output) : null;
        if (compress) host.compress(true, LIMIT);
        host.api.onCrop(Uri.fromFile(input.toFile()), Uri.fromFile(output.toFile()), new CropOptions.Builder().create());
        host.api.onActivityResult(RC_CROP, Activity.RESULT_CANCELED, hasIntent ? new Intent() : null);
        Event event = host.await();
        check("Cancel crop: intent=" + (hasIntent ? "empty" : "null") + ", old=" + staleFile + ", compress=" + compress,
            event.state().equals("cancel") && event.result() == null && unchanged(input, before)
            && (staleFile ? unchanged(output, old) : !Files.exists(output)));
    }

    private void blockedExternalCrop() throws Exception {
        Host host = new Host();
        Path input = jpeg("vendor.jpg", 4);
        Path dest = root.resolve("vendor-output.jpg");
        host.activity.rejectExternalCrop = true;
        try {
            host.api.onCrop(Uri.fromFile(input.toFile()), Uri.fromFile(dest.toFile()), new CropOptions.Builder().create());
        } catch (SecurityException ignored) {
            // Historical implementations propagate a vendor's refusal.
        }
        boolean launched = host.activity.launched != null && host.activity.launched.internal;
        check("Blocked external crop falls back to the built-in activity", launched && host.events.isEmpty());
        if (launched) host.api.onActivityResult(host.activity.launchedCode, Activity.RESULT_CANCELED, null);
    }

    private void cropResults() throws Exception {
        cropCancel(false, false, false);
        cropCancel(true, false, false);
        cropCancel(true, true, false);
        cropCancel(true, true, true);

        var options = new CropOptions.Builder().create();
        Uri input = Uri.fromFile(jpeg("crop-source.jpg", 17).toFile());
        Path fresh = root.resolve("new-crop.jpg");
        var host = new Host();
        host.api.onCrop(input, Uri.fromFile(fresh.toFile()), options);
        host.api.onActivityResult(RC_CROP, Activity.RESULT_OK, null);
        check("Missing crop output cannot succeed", host.await().failed());

        host.api.onCrop(input, Uri.fromFile(fresh.toFile()), options);
        jpeg(host.activity.launched.output.getPath(), 18);
        host.api.onActivityResult(host.activity.launchedCode, Activity.RESULT_OK, null);
        Event good = host.await();
        check("Valid crop is still delivered", good.ok() && good.image().isCropped()
            && Files.isSameFile(fresh, Path.of(good.image().getOriginalPath())));

        var batch = new Host();
        ArrayList<Uri> inputs = new ArrayList<>(), outputs = new ArrayList<>();
        inputs.add(input);
        outputs.add(Uri.fromFile(jpeg("previous-batch.jpg", 19).toFile()));
        batch.api.onCrop(MultipleCrop.of(inputs, outputs, TImage.FromType.OTHER), options);
        batch.api.onActivityResult(RC_CROP, Activity.RESULT_CANCELED, new Intent());
        check("Cancel a batch without returning a stale item", batch.await().state().equals("cancel"));
    }

    private void batchOutputLookup() throws Exception {
        Uri input = Uri.fromFile(jpeg("batch-input.jpg", 21).toFile());
        Uri first = Uri.fromFile(root.resolve("first.jpg").toFile());
        Uri last = Uri.fromFile(root.resolve("last.jpg").toFile());
        var inputs = new ArrayList<>(Arrays.asList(input, input));
        var outputs = new ArrayList<>(Arrays.asList(first, last));
        MultipleCrop valid = MultipleCrop.of(inputs, outputs, TImage.FromType.OTHER);
        var start = valid.setCropWithUri(first, true);
        var end = valid.setCropWithUri(last, true);
        check("Known batch outputs retain their index and completion flag",
            start.get("index").equals(0) && Boolean.FALSE.equals(start.get("isLast"))
            && end.get("index").equals(1) && Boolean.TRUE.equals(end.get("isLast"))
            && !valid.hasFailed && valid.gettImages().get(1).isCropped());

        MultipleCrop batch = MultipleCrop.of(inputs, outputs, TImage.FromType.OTHER);
        check("Unknown batch output stops without marking either image",
            rejectedOutput(batch, input) && !batch.gettImages().get(0).isCropped()
            && !batch.gettImages().get(1).isCropped());
        MultipleCrop incomplete = MultipleCrop.of(inputs, outputs, TImage.FromType.OTHER);
        incomplete.gettImages().remove(1);
        check("Missing batch image stops without indexing past the list",
            rejectedOutput(incomplete, last));
    }

    private static boolean rejectedOutput(MultipleCrop batch, Uri output) {
        try {
            var result = batch.setCropWithUri(output, true);
            return batch.hasFailed && Integer.valueOf(-1).equals(result.get("index"))
                && Boolean.TRUE.equals(result.get("isLast"));
        } catch (IndexOutOfBoundsException legacy) {
            return false;
        }
    }

    private void lateBatchResult(boolean laterRow) throws Exception {
        var host = new Host();
        var options = new CropOptions.Builder().create();
        Uri source = Uri.fromFile(jpeg("late-source.jpg", 22).toFile());
        Path first = root.resolve("late-first.jpg");
        Path second = root.resolve("late-second.jpg");
        Path other = laterRow ? second : root.resolve("unrelated.jpg");
        var inputs = new ArrayList<>(Arrays.asList(source, source));
        var outputs = new ArrayList<>(Arrays.asList(Uri.fromFile(first.toFile()), Uri.fromFile(second.toFile())));
        host.api.onCrop(MultipleCrop.of(inputs, outputs, TImage.FromType.OTHER), options);
        Path stage = Path.of(host.activity.launched.output.getPath());
        jpeg(stage.toString(), 23);
        host.api.onPickFromGalleryWithCrop(Uri.fromFile(other.toFile()), options);
        boolean safe;
        try {
            host.api.onActivityResult(RC_CROP, Activity.RESULT_OK, null);
            Event event = host.events.poll();
            safe = event != null && event.failed() && host.events.isEmpty()
                && !Files.exists(stage) && !Files.exists(first) && !Files.exists(other);
        } catch (IndexOutOfBoundsException legacy) {
            safe = false;
        }
        check("Late batch result cannot write to " + (laterRow ? "a later row" : "another request"), safe);
    }

    private void tempFileExtensions() throws Exception {
        Path image = jpeg("camera/photo.jpg", 20);
        // A provider can expose an opaque URI with no MIME type but a usable local filename.
        Uri opaque = new Uri("/images/123") {
            @Override public String getScheme() { return "content"; }
            @Override public String getAuthority() { return "test.provider"; }
        };
        ContentResolver resolver = new ContentResolver() {
            @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
                return new Cursor() {
                    public boolean moveToFirst() { return true; }
                    public int getColumnIndex(String name) { return 0; }
                    public String getString(int index) { return image.toString(); }
                    public void close() {}
                };
            }
        };
        Activity activity = new Activity() {
            @Override public ContentResolver getContentResolver() { return resolver; }
        };
        activity.cache = root.toFile();
        Uri file = Uri.fromFile(image.toFile());
        check("Plain extension gives a single .jpg suffix",
            TImageFiles.getTempFile(activity, file).getName().matches("[^.]+[.]jpg"));
        check("Provider filename fallback gives a single .jpg suffix",
            TImageFiles.getTempFile(activity, opaque).getName().matches("[^.]+[.]jpg"));
        check("Filename helper preserves the dot for File.createTempFile",
            ".jpg".equals(TImageFiles.getMimeTypeByFileName("photo.jpg")));
    }

    public static void main(String[] args) throws Exception {
        var test = new PhotoSafety();
        test.cameraVisibility();
        test.cameraPolicy(true);
        test.cameraPolicy(false);
        test.galleryAfter("fresh");
        test.galleryAfter("cancel");
        test.galleryAfter("success");
        test.files();
        test.lifecycle();
        test.blockedExternalCrop();
        test.cropResults();
        test.tempFileExtensions();
        test.batchOutputLookup();
        test.lateBatchResult(false);
        test.lateBatchResult(true);
    }
}
