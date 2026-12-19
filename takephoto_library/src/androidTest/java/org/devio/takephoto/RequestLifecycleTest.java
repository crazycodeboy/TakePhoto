package org.devio.takephoto;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcel;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;

import androidx.fragment.app.FragmentActivity;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.devio.takephoto.app.TakePhotoFragment;
import org.devio.takephoto.app.TakePhotoImpl;
import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.compress.CompressImage;
import org.devio.takephoto.compress.CompressImageImpl;
import org.devio.takephoto.model.CropOptions;
import org.devio.takephoto.model.LubanOptions;
import org.devio.takephoto.model.MultipleCrop;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.model.TakePhotoOptions;
import org.devio.takephoto.model.TResult;
import org.devio.takephoto.uitl.TFileUtils;
import org.devio.takephoto.uitl.TUriParse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RequestLifecycleTest {
    private ActivityScenario<ImageFlowTest.Host> scenario;
    private ImageFlowTest.Host host;
    private File source, first, second;
    private boolean keepCheckpoint;
    private static final String PROCESS = java.util.UUID.randomUUID().toString();
    private final CropOptions crop = new CropOptions.Builder().setWithOwnCrop(true).create();

    @Before public void start() throws Exception {
        scenario = ActivityScenario.launch(ImageFlowTest.Host.class);
        scenario.onActivity(a -> host = a);
        source = TFileUtils.createPhotoFile(host);
        first = TFileUtils.createPhotoFile(host);
        second = TFileUtils.createPhotoFile(host);
        write(Uri.fromFile(source), Color.RED);
    }

    @After public void stop() {
        if (scenario != null) scenario.close();
        if (keepCheckpoint) return;
        for (File file : new File[]{source, first, second}) if (file != null) file.delete();
    }

    private void write(Uri uri, int color) throws Exception {
        Bitmap image = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888);
        image.eraseColor(color);
        try (OutputStream stream = host.getContentResolver().openOutputStream(uri)) {
            assertTrue(image.compress(Bitmap.CompressFormat.JPEG, 90, stream));
        } finally {
            image.recycle();
        }
    }

    private void result(int code, int status) {
        scenario.onActivity(a -> a.api.onActivityResult(code, status, null));
    }

    private void expect(String event) throws Exception {
        assertEquals(event, host.callbacks.poll(5, TimeUnit.SECONDS));
        assertNull("unexpected callback", host.callbacks.poll(200, TimeUnit.MILLISECONDS));
    }

    private void recreate() {
        ImageFlowTest.Host old = host;
        scenario.recreate();
        scenario.onActivity(a -> host = a);
        assertNotSame(old, host);
        assertTrue(old.callbacks.isEmpty());
    }

    private void batch() {
        ArrayList<Uri> inputs = new ArrayList<>(Arrays.asList(Uri.fromFile(source), Uri.fromFile(source)));
        ArrayList<Uri> outputs = new ArrayList<>(Arrays.asList(Uri.fromFile(first), Uri.fromFile(second)));
        MultipleCrop request = MultipleCrop.of(inputs, outputs, TImage.FromType.OTHER);
        request.gettImages().get(1).setFromType(TImage.FromType.CAMERA);
        scenario.onActivity(a -> {
            try {
                a.api.onCrop(request, crop);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test public void recreateBetweenBatchRowsRestoresProgressAndOptions() throws Exception {
        scenario.onActivity(a -> a.api.onEnableCompress(CompressConfig.ofDefaultConfig(), false));
        batch();
        int code = host.code;
        Uri stage = host.output;
        recreate();
        write(stage, Color.GREEN);
        result(code, Activity.RESULT_OK);
        assertTrue(first.length() > 0);
        assertTrue(host.callbacks.isEmpty());
        assertNotNull(host.output);
        code = host.code;
        stage = host.output;
        recreate();
        write(stage, Color.BLUE);
        result(code, Activity.RESULT_OK);
        expect("ok");
        assertEquals(2, host.result.getImages().size());
        for (int i = 0; i < 2; i++) {
            TImage image = host.result.getImages().get(i);
            assertEquals(i == 0 ? TImage.FromType.OTHER : TImage.FromType.CAMERA, image.getFromType());
            assertEquals((i == 0 ? first : second).getPath(), image.getOriginalPath());
            assertTrue(image.isCropped() && image.isCompressed());
            assertTrue(new File(image.getCompressPath()).delete());
        }
    }

    // The default test round-trips a parcel. Run save and restore separately to
    // prove that the second crop can complete without any in-memory owner.
    @Test public void batchCheckpoint() throws Exception {
        String mode = InstrumentationRegistry.getArguments().getString("checkpoint", "roundtrip");
        File checkpoint = new File(host.getCacheDir(), "test-batch-state.bin");
        Parcel parcel = Parcel.obtain();
        try {
            if (!"restore".equals(mode)) {
                batch();
                write(host.output, Color.GREEN);
                result(host.code, Activity.RESULT_OK);
                Bundle state = new Bundle();
                scenario.onActivity(a -> a.api.onSaveInstanceState(state));
                state.putString("process", PROCESS);
                state.putInt("request", host.code);
                state.putParcelable("stage", host.output);
                state.putString("input", source.getName());
                state.putString("first", first.getName());
                state.putString("second", second.getName());
                parcel.writeBundle(state);
                if ("save".equals(mode)) {
                    try (FileOutputStream output = new FileOutputStream(checkpoint)) {
                        output.write(parcel.marshall());
                    }
                    keepCheckpoint = true;
                    return;
                }
                scenario.close();
                scenario = ActivityScenario.launch(ImageFlowTest.Host.class);
                scenario.onActivity(a -> host = a);
            } else {
                byte[] bytes = new byte[(int) checkpoint.length()];
                try (java.io.DataInputStream stream = new java.io.DataInputStream(new FileInputStream(checkpoint))) {
                    stream.readFully(bytes);
                }
                parcel.unmarshall(bytes, 0, bytes.length);
            }
            parcel.setDataPosition(0);
            Bundle state = parcel.readBundle(getClass().getClassLoader());
            if ("restore".equals(mode)) {
                assertNotEquals(PROCESS, state.getString("process"));
                File directory = source.getParentFile();
                for (File file : new File[]{source, first, second}) assertTrue(file.delete());
                source = new File(directory, state.getString("input"));
                first = new File(directory, state.getString("first"));
                second = new File(directory, state.getString("second"));
            }
            scenario.onActivity(a -> a.api.onCreate(state));
            write(state.getParcelable("stage"), Color.BLUE);
            result(state.getInt("request"), Activity.RESULT_OK);
            expect("ok");
            assertEquals(2, host.result.getImages().size());
            assertEquals(first.getPath(), host.result.getImages().get(0).getOriginalPath());
            assertEquals(second.getPath(), host.result.getImages().get(1).getOriginalPath());
            assertTrue(first.length() > 0 && second.length() > 0 && source.length() > 0);
            if ("restore".equals(mode)) assertTrue(checkpoint.delete());
        } finally {
            parcel.recycle();
        }
    }

    @Test public void cancelRestoredBatchKeepsFinishedRowAndCleansStage() throws Exception {
        batch();
        write(host.output, Color.BLUE);
        result(host.code, Activity.RESULT_OK);
        int code = host.code;
        File stage = new File(TUriParse.parseOwnUri(host, host.output));
        recreate();
        result(code, Activity.RESULT_CANCELED);
        result(code, Activity.RESULT_OK);
        expect("cancel");
        assertTrue(first.length() > 0 && second.length() == 0);
        assertFalse(stage.exists());
    }

    @Test public void duplicateBatchRowCannotConsumeTheNextCrop() throws Exception {
        batch();
        int prior = host.code;
        write(host.output, Color.BLUE);
        result(prior, Activity.RESULT_OK);
        int next = host.code;
        write(host.output, Color.GREEN);
        result(prior, Activity.RESULT_CANCELED);
        assertTrue(host.callbacks.isEmpty());
        result(next, Activity.RESULT_OK);
        expect("ok");
        assertTrue(second.length() > 0);
    }

    @Test public void previousPickerCannotCancelReplacementAfterRecreation() throws Exception {
        scenario.onActivity(a -> a.api.onPickFromGalleryWithCrop(Uri.fromFile(first), crop));
        int old = host.code;
        scenario.onActivity(a -> a.api.onPickFromDocuments());
        int next = host.code;
        recreate();
        result(old, Activity.RESULT_CANCELED);
        assertTrue(host.callbacks.isEmpty());
        scenario.onActivity(a -> a.api.onActivityResult(next, Activity.RESULT_OK,
            new Intent().setData(TUriParse.getUriForFile(a, source))));
        expect("ok");
        assertFalse(host.result.getImage().isCropped());
        assertTrue(new File(host.result.getImage().getOriginalPath()).delete());
    }

    @Test public void duplicateCameraResultIsIgnored() throws Exception {
        scenario.onActivity(a -> a.api.onPickFromCapture(Uri.fromFile(first)));
        write(host.output, Color.GREEN);
        int code = host.code;
        result(code, Activity.RESULT_OK);
        result(code, Activity.RESULT_OK);
        result(code, Activity.RESULT_CANCELED);
        expect("ok");
        assertEquals(first.getCanonicalPath(), host.result.getImage().getOriginalPath());
    }

    @Test public void staleCompressionCannotDeleteRawOrNotifyNextRequest() throws Exception {
        Set<String> before = files();
        scenario.onActivity(a -> {
            a.api.onEnableCompress(new CompressConfig.Builder().enableReserveRaw(false).create(), false);
            a.api.onPickFromCapture(Uri.fromFile(first));
        });
        write(host.output, Color.GREEN);
        scenario.onActivity(a -> {
            a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
            a.api.onPickFromGallery();
            a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null);
        });
        expect("cancel");
        assertTrue(first.length() > 0);
        assertEquals(before, files());
    }

    // Check the real Android parcel boundary without racing the worker's main-thread post.
    // Finish the old owner before returning to its looper, then restore a completely new one.
    private void resumeWorker(Runnable startWorker) {
        Bundle[] saved = new Bundle[1];
        ImageFlowTest.Host previous = host;
        scenario.onActivity(a -> {
            startWorker.run();
            assertTrue(a.callbacks.isEmpty());
            Bundle state = new Bundle();
            a.api.onSaveInstanceState(state);
            Parcel parcel = Parcel.obtain();
            try {
                parcel.writeBundle(state);
                parcel.setDataPosition(0);
                saved[0] = parcel.readBundle(getClass().getClassLoader());
            } finally {
                parcel.recycle();
            }
            a.finish();
        });
        scenario.close();
        scenario = ActivityScenario.launch(ImageFlowTest.Host.class);
        scenario.onActivity(a -> {
            host = a;
            a.api.onCreate(saved[0]);
        });
        assertTrue(previous.callbacks.isEmpty());
    }

    @Test public void restorePickerCopyFromParcel() throws Exception {
        Set<String> before = files();
        resumeWorker(() -> {
            host.api.onPickFromGallery();
            host.api.onActivityResult(host.code, Activity.RESULT_OK,
                new Intent().setData(TUriParse.getUriForFile(host, source)));
        });
        expect("ok");
        File selected = new File(host.result.getImage().getOriginalPath());
        assertNotEquals(source, selected);
        assertTrue(selected.delete());
        assertEquals(before, files());
    }

    @Test public void restoreCompressionFromParcel() throws Exception {
        Set<String> before = files();
        scenario.onActivity(a -> {
            a.api.onEnableCompress(CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(16384).create()), true);
            a.api.onPickFromCapture(Uri.fromFile(first));
        });
        write(host.output, Color.GREEN);
        resumeWorker(() -> host.api.onActivityResult(host.code, Activity.RESULT_OK, null));
        expect("ok");
        TImage image = host.result.getImage();
        assertTrue(image.isCompressed());
        assertEquals(TImage.FromType.CAMERA, image.getFromType());
        assertTrue(new File(image.getCompressPath()).delete());
        assertEquals(before, files());
    }

    @Test public void restoreCameraCorrectionFromParcel() throws Exception {
        scenario.onActivity(a -> {
            a.api.setTakePhotoOptions(new TakePhotoOptions.Builder().setCorrectImage(true).create());
            a.api.onPickFromCapture(Uri.fromFile(first));
        });
        write(host.output, Color.GREEN);
        android.media.ExifInterface exif = new android.media.ExifInterface(first.getPath());
        exif.setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "6");
        exif.saveAttributes();
        Set<String> before = files();
        resumeWorker(() -> host.api.onActivityResult(host.code, Activity.RESULT_OK, null));
        expect("ok");
        File rotated = new File(host.result.getImage().getOriginalPath());
        assertNotEquals(first, rotated);
        assertTrue(rotated.delete());
        assertTrue(first.length() > 0);
        assertEquals(before, files());
    }

    @Test public void failedPickerBatchRemovesWorkingCopiesButNotProviderFiles() throws Exception {
        write(Uri.fromFile(first), Color.BLUE);
        Set<String> before = files();
        for (CompressConfig config : new CompressConfig[]{new CompressConfig.Builder().setMaxSize(1).create(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(1).create())}) {
            scenario.onActivity(a -> {
                a.api.onEnableCompress(config, false);
                a.api.onPickMultiple(2);
                ClipData selected = ClipData.newRawUri("one", TUriParse.getUriForFile(a, source));
                selected.addItem(new ClipData.Item(TUriParse.getUriForFile(a, first)));
                Intent data = new Intent();
                data.setClipData(selected);
                a.api.onActivityResult(a.code, Activity.RESULT_OK, data);
            });
            expect("fail");
            assertTrue(host.failure.getImages().isEmpty());
            assertTrue(source.length() > 0 && first.length() > 0);
            assertEquals(before, files());
        }
    }

    @Test public void replacementCameraIgnoresOldSuccessAndCancellation() throws Exception {
        scenario.onActivity(a -> a.api.onPickFromCapture(Uri.fromFile(first)));
        int old = host.code;
        write(host.output, Color.RED);
        scenario.onActivity(a -> a.api.onPickFromCapture(Uri.fromFile(second)));
        int current = host.code;
        result(old, Activity.RESULT_OK);
        result(old, Activity.RESULT_CANCELED);
        assertTrue(host.callbacks.isEmpty());
        write(host.output, Color.GREEN);
        result(current, Activity.RESULT_OK);
        expect("ok");
        assertEquals(second.getCanonicalPath(), host.result.getImage().getOriginalPath());
        assertTrue(first.length() > 0);
    }

    public static class FragmentHost extends FragmentActivity {
        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            if (state == null) getSupportFragmentManager().beginTransaction().add(new PickerFragment(), "picker").commitNow();
        }

        PickerFragment picker() {
            return (PickerFragment) getSupportFragmentManager().findFragmentByTag("picker");
        }
    }

    public static class PickerFragment extends TakePhotoFragment {
        int code;
        final LinkedBlockingQueue<String> callbacks = new LinkedBlockingQueue<>();

        Uri output;
        @Override public void startActivityForResult(Intent intent, int requestCode) {
            code = requestCode;
            output = intent.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT);
        }
        @Override public void takeSuccess(TResult result) { callbacks.add(result.getImage().getOriginalPath()); }
        @Override public void takeFail(TResult result, String message) { callbacks.add("fail"); }
        @Override public void takeCancel() { callbacks.add("cancel"); }
    }

    @Test public void removingFragmentDismissesLubanProgressBeforeHostExit() throws Exception {
        try (ActivityScenario<FragmentHost> fragments = ActivityScenario.launch(FragmentHost.class)) {
            PickerFragment[] owner = new PickerFragment[1];
            TakePhotoImpl[] api = new TakePhotoImpl[1];
            java.lang.reflect.Field progress = TakePhotoImpl.class.getDeclaredField("progress");
            progress.setAccessible(true);
            fragments.onActivity(a -> {
                owner[0] = a.picker();
                api[0] = new TakePhotoImpl(owner[0], owner[0]);
                api[0].onEnableCompress(
                    CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(8192).create()), true);
                try {
                    api[0].onCrop(Uri.fromFile(source), Uri.fromFile(first), crop);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            write(owner[0].output, Color.GREEN);
            fragments.onActivity(a -> {
                PickerFragment f = owner[0];
                api[0].onActivityResult(f.code, Activity.RESULT_OK, null);
                try {
                    android.app.ProgressDialog shown = (android.app.ProgressDialog) progress.get(api[0]);
                    assertTrue(shown.isShowing());
                    a.getSupportFragmentManager().beginTransaction().remove(f).commitNow();
                    assertFalse(shown.isShowing());
                    assertNull(progress.get(api[0]));
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
                assertFalse(a.isFinishing());
            });
            assertNull(owner[0].callbacks.poll(300, TimeUnit.MILLISECONDS));
            assertTrue(first.length() > 0);
        }
    }

    @Test public void fragmentRecreationDeliversOnlyToNewOwner() throws Exception {
        try (ActivityScenario<FragmentHost> fragments = ActivityScenario.launch(FragmentHost.class)) {
            PickerFragment[] owners = new PickerFragment[2];
            fragments.onActivity(a -> {
                owners[0] = a.picker();
                owners[0].getTakePhoto().onPickFromGallery();
                assertTrue(owners[0].code > 0);
            });
            fragments.recreate();
            fragments.onActivity(a -> {
                owners[1] = a.picker();
                assertNotSame(owners[0], owners[1]);
                owners[1].onActivityResult(owners[0].code, Activity.RESULT_OK,
                    new Intent().setData(TUriParse.getUriForFile(a, source)));
                owners[1].onActivityResult(owners[0].code, Activity.RESULT_CANCELED, null);
            });
            String path = owners[1].callbacks.poll(5, TimeUnit.SECONDS);
            assertNotNull(path);
            File selected = new File(path);
            assertNotEquals(source, selected);
            assertTrue(selected.isFile() && selected.delete());
            assertNull(owners[1].callbacks.poll(150, TimeUnit.MILLISECONDS));
            assertTrue(owners[0].callbacks.isEmpty());
        }
    }

    @Test public void lostCompletedRowCannotPromoteRemainingStage() throws Exception {
        batch();
        write(host.output, Color.GREEN);
        result(host.code, Activity.RESULT_OK);
        int code = host.code;
        File staged = new File(TUriParse.parseOwnUri(host, host.output));
        write(host.output, Color.BLUE);
        assertTrue(first.delete());
        recreate();
        result(code, Activity.RESULT_OK);
        expect("fail");
        assertFalse(staged.exists());
        assertEquals(0, second.length());
    }

    @Test public void staleOrUnrelatedResultWithNoRequestIsIgnored() throws Exception {
        result(org.devio.takephoto.uitl.TConstant.RC_CROP, Activity.RESULT_CANCELED);
        result(org.devio.takephoto.uitl.TConstant.RC_PICK_PICTURE_FROM_CAPTURE, Activity.RESULT_OK);
        result(1234, Activity.RESULT_OK);
        assertTrue(host.callbacks.isEmpty());
    }

    private Set<String> files() {
        return new HashSet<>(Arrays.asList(source.getParentFile().list()));
    }

    @Test public void directCompressionDoesNotRequireCallerLooper() throws Exception {
        assertNull(android.os.Looper.myLooper());
        for (CompressConfig config : new CompressConfig[]{CompressConfig.ofDefaultConfig(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(16384).create())}) {
            TImage input = TImage.of(source.getPath(), TImage.FromType.OTHER);
            LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
            CompressImageImpl.of(host, config, new ArrayList<>(Arrays.asList(input)), new CompressImage.CompressListener() {
                @Override public void onCompressSuccess(ArrayList<TImage> images) {
                    events.add(android.os.Looper.myLooper() == android.os.Looper.getMainLooper() ? "main" : "worker");
                }
                @Override public void onCompressFailed(ArrayList<TImage> images, String reason) {
                    events.add("failed");
                }
            }).compress();
            assertEquals("main", events.poll(5, TimeUnit.SECONDS));
            assertTrue(new File(input.getCompressPath()).delete());
        }
    }

    @Test public void failedBatchRollsBackOnlyItsOwnOutputs() throws Exception {
        for (CompressConfig config : new CompressConfig[]{CompressConfig.ofDefaultConfig(),
            CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(16384).create())}) {
            Set<String> before = files();
            TImage valid = TImage.of(source.getPath(), TImage.FromType.OTHER);
            TImage invalid = TImage.of(second.getPath(), TImage.FromType.OTHER);
            ArrayList<TImage> images = new ArrayList<>(Arrays.asList(valid, invalid));
            LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
            scenario.onActivity(a -> CompressImageImpl.of(a, config, images, new CompressImage.CompressListener() {
                public void onCompressSuccess(ArrayList<TImage> items) { events.add("success"); }
                public void onCompressFailed(ArrayList<TImage> items, String reason) { events.add("fail"); }
            }).compress());
            assertEquals("fail", events.poll(5, TimeUnit.SECONDS));
            assertNull(events.poll(100, TimeUnit.MILLISECONDS));
            assertEquals(before, files());
            assertFalse(valid.isCompressed());
            assertNull(valid.getCompressPath());
            assertTrue(source.length() > 0 && second.isFile());
        }
    }
}
