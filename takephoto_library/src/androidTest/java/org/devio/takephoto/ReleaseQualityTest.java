package org.devio.takephoto;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.provider.MediaStore;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.model.LubanOptions;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.uitl.SystemPicker;
import org.devio.takephoto.uitl.TFileUtils;
import org.devio.takephoto.uitl.TUriParse;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Run the longer loop with -e qualityRounds 25 on a dedicated emulator. */
@RunWith(AndroidJUnit4.class)
public class ReleaseQualityTest {
    private static void log(String line) {
        Bundle status = new Bundle();
        status.putString("stream", "QUALITY api=" + Build.VERSION.SDK_INT + " " + line + "\n");
        InstrumentationRegistry.getInstrumentation().sendStatus(0, status);
    }

    @Test public void photoPickerAndDocumentsNeedNoBroadMediaAccess() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PackageManager pm = context.getPackageManager();
        String[] permissions = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
        if (permissions != null) {
            for (String permission : permissions) {
                assertFalse(permission, permission.startsWith("android.permission.READ_MEDIA_")
                    || permission.equals("android.permission.READ_EXTERNAL_STORAGE")
                    || permission.equals("android.permission.WRITE_EXTERNAL_STORAGE")
                    || permission.equals("android.permission.MANAGE_EXTERNAL_STORAGE")
                    || permission.equals("android.permission.CAMERA"));
            }
        }
        Intent single = SystemPicker.create(context, 1, false);
        Intent many = SystemPicker.create(context, Integer.MAX_VALUE, false);
        Intent document = SystemPicker.create(context, 1, true);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, document.getAction());
        assertTrue(document.hasCategory(Intent.CATEGORY_OPENABLE));
        assertEquals("image/*", document.getType());
        if (Build.VERSION.SDK_INT >= 33) {
            assertEquals(MediaStore.ACTION_PICK_IMAGES, single.getAction());
            assertEquals(MediaStore.ACTION_PICK_IMAGES, many.getAction());
            assertEquals(MediaStore.getPickImagesMaxLimit(), many.getIntExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, -1));
            assertEquals("image/*", single.getType());
            assertEquals("image/*", many.getType());
        }
        log("target=" + context.getApplicationInfo().targetSdkVersion + " picker=" + single.getAction()
            + " documents=" + document.getAction() + " broadMedia=false");
    }

    private static File fixture() throws Exception {
        File file = TFileUtils.createPhotoFile(InstrumentationRegistry.getInstrumentation().getTargetContext());
        assertNotNull(file);
        Bitmap bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            bitmap.eraseColor(Color.BLUE);
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream));
        } finally {
            bitmap.recycle();
        }
        return file;
    }

    private static Set<String> cache(File input) {
        return new HashSet<>(Arrays.asList(input.getParentFile().list()));
    }

    private static int retained(ArrayList<WeakReference<?>> refs) {
        int count = 0;
        for (WeakReference<?> ref : refs) if (ref.get() != null) count++;
        return count;
    }

    private static void retireOwner(File input, ArrayList<WeakReference<?>> refs) {
        try (ActivityScenario<ImageFlowTest.Host> scenario = ActivityScenario.launch(ImageFlowTest.Host.class)) {
            scenario.onActivity(a -> {
                refs.add(new WeakReference<>(a));
                refs.add(new WeakReference<>(a.api));
                a.api.onPickFromGallery();
                a.api.onActivityResult(a.code, Activity.RESULT_OK,
                    new Intent().setData(TUriParse.getUriForFile(a, input)));
                a.finish();
            });
        }
    }

    private static void exercise(File input, int rounds) throws Exception {
        try (ActivityScenario<ImageFlowTest.Host> scenario = ActivityScenario.launch(ImageFlowTest.Host.class)) {
            ImageFlowTest.Host[] owner = new ImageFlowTest.Host[1];
            scenario.onActivity(a -> owner[0] = a);
            for (int i = 0; i < rounds; i++) {
                CompressConfig config = (i & 1) == 0 ? CompressConfig.ofDefaultConfig()
                    : CompressConfig.ofLuban(new LubanOptions.Builder().setMaxSize(32768).create());
                scenario.onActivity(a -> {
                    a.api.onPickFromGallery();
                    int stale = a.code;
                    a.api.onPickFromDocuments();
                    assertNotEquals(stale, a.code);
                    a.api.onActivityResult(stale, Activity.RESULT_CANCELED, null);
                    a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null);
                    a.api.onPickFromGallery();
                    a.api.onActivityResult(a.code, Activity.RESULT_OK, null);
                    a.api.onEnableCompress(config, false);
                    a.api.onPickFromGallery();
                    a.api.onActivityResult(a.code, Activity.RESULT_OK,
                        new Intent().setData(TUriParse.getUriForFile(a, input)));
                    a.api.onActivityResult(a.code, Activity.RESULT_CANCELED, null);
                });
                ImageFlowTest.Host current = owner[0];
                for (String event : new String[]{"cancel", "fail", "ok"}) {
                    assertEquals("round " + i, event, current.callbacks.poll(10, TimeUnit.SECONDS));
                }
                assertTrue(current.callbackOnMain);
                assertTrue(current.callbacks.isEmpty());
                TImage result = current.result.getImage();
                assertTrue(result.isCompressed());
                assertTrue(new File(result.getOriginalPath()).delete());
                assertTrue(new File(result.getCompressPath()).delete());
                assertTrue(input.isFile());
                if ((i + 1) % 5 == 0) {
                    scenario.recreate();
                    scenario.onActivity(a -> owner[0] = a);
                }
            }
        }
    }

    @Test public void repeatedRequestsAndRetiredOwners() throws Exception {
        int rounds = Integer.parseInt(InstrumentationRegistry.getArguments().getString("qualityRounds", "1"));
        assertTrue(rounds > 0);
        File input = fixture();
        Set<String> before = cache(input);
        try {
            long initial = Debug.getPss();
            exercise(input, rounds);
            assertEquals(before, cache(input));
            if (rounds < 5) return;
            ArrayList<WeakReference<?>> refs = new ArrayList<>();
            for (int i = 0; i < 8; i++) retireOwner(input, refs);
            // Let the test framework replace its most recent activity reference.
            try (ActivityScenario<ImageFlowTest.Host> last = ActivityScenario.launch(ImageFlowTest.Host.class)) {
                for (int i = 0; i < 15 && (retained(refs) > 0 || !before.equals(cache(input))); i++) {
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    Runtime.getRuntime().gc();
                    System.runFinalization();
                    Thread.sleep(200);
                }
                int alive = retained(refs);
                log("launches=" + (4 * rounds) + " callbacks=" + (3 * rounds)
                    + " recreations=" + (rounds / 5) + " retained=" + alive + "/" + refs.size()
                    + " pssKiB=" + initial + "->" + Debug.getPss() + " cacheUnchanged=" + before.equals(cache(input)));
                assertEquals("Destroyed activity or API still reachable after GC", 0, alive);
                assertEquals(before, cache(input));
            }
        } finally {
            input.delete();
        }
    }
}
