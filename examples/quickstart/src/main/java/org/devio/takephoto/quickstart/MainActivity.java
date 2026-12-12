package org.devio.takephoto.quickstart;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ImageView;
import android.widget.TextView;

import org.devio.takephoto.app.TakePhotoActivity;
import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.compress.CompressImageUtil;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.model.TResult;
import org.devio.takephoto.uitl.TFileUtils;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

public final class MainActivity extends TakePhotoActivity {
    private final CompressConfig config = new CompressConfig.Builder()
            .setMaxSize(64 * 1024).setMaxPixel(1440).create();
    private TextView status;
    private File capture;
    private String lastOutput;
    private long lastInputBytes;
    private boolean illustration;
    private boolean waitingForResult;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        status = findViewById(R.id.status);
        findViewById(R.id.pick).setOnClickListener(v -> choose(false));
        findViewById(R.id.camera).setOnClickListener(v -> choose(true));
        findViewById(R.id.example).setOnClickListener(v -> runExample());
        if (state != null) {
            String target = state.getString("capture");
            if (target != null) capture = new File(target);
            waitingForResult = state.getBoolean("waiting");
            String output = state.getString("output");
            if (output != null && new File(output).isFile()) {
                show(state.getLong("bytes"), output, state.getBoolean("sample"));
            }
        }
        if (waitingForResult) busy(true);
        else if (lastOutput == null) runExample();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (capture != null) state.putString("capture", capture.getPath());
        state.putBoolean("waiting", waitingForResult);
        state.putString("output", lastOutput);
        state.putLong("bytes", lastInputBytes);
        state.putBoolean("sample", illustration);
    }

    private void choose(boolean camera) {
        busy(true);
        waitingForResult = true;
        getTakePhoto().onEnableCompress(config, false);
        if (camera) {
            capture = TFileUtils.createPhotoFile(this);
            if (capture == null) {
                finishWith(R.string.failed);
                return;
            }
            getTakePhoto().onPickFromCapture(Uri.fromFile(capture));
        } else {
            getTakePhoto().onPickFromGallery();
        }
    }

    @Override public void takeSuccess(TResult result) {
        TImage image = result == null ? null : result.getImage();
        if (image == null || image.getCompressPath() == null || image.getOriginalPath() == null) {
            finishWith(R.string.failed);
            return;
        }
        File input = new File(image.getOriginalPath());
        show(input.length(), image.getCompressPath(), false);
        // Discard only the disposable copy made for this demonstration.
        if (!isDestroyed() && image.getCompressPath().equals(lastOutput)) {
            TFileUtils.removeAfterSuccess(input.getPath(), lastOutput);
        }
        capture = null;
        waitingForResult = false;
    }

    @Override public void takeFail(TResult result, String message) {
        finishWith(R.string.failed);
    }

    @Override public void takeCancel() {
        finishWith(R.string.cancel);
    }

    private void finishWith(int message) {
        if (capture != null && capture.length() == 0) capture.delete();
        capture = null;
        waitingForResult = false;
        if (isDestroyed()) return;
        busy(false);
        status.setText(message);
    }

    private void runExample() {
        busy(true);
        new Thread(() -> {
            try {
                File input = Landscape.draw(getCacheDir());
                runOnUiThread(() -> compressExample(input));
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                runOnUiThread(() -> finishWith(R.string.failed));
            }
        }).start();
    }

    private void compressExample(File input) {
        if (isDestroyed()) {
            input.delete();
            return;
        }
        new CompressImageUtil(this, config).compress(input.getPath(), new CompressImageUtil.CompressListener() {
            @Override public void onCompressSuccess(String output) {
                long bytes = input.length();
                input.delete();
                show(bytes, output, true);
            }

            @Override public void onCompressFailed(String path, String message) {
                input.delete();
                finishWith(R.string.failed);
            }
        });
    }

    private void show(long bytes, String output, boolean sample) {
        if (isDestroyed()) return;
        Bitmap bitmap = BitmapFactory.decodeFile(output);
        if (bitmap == null) {
            finishWith(R.string.failed);
            return;
        }
        ((ImageView) findViewById(R.id.photo)).setImageBitmap(bitmap);
        setSize(R.id.inputBytes, bytes);
        setSize(R.id.outputBytes, new File(output).length());
        status.setText(getString(sample ? R.string.sample : R.string.ready, bitmap.getWidth(), bitmap.getHeight()));
        if (lastOutput != null && !lastOutput.equals(output)) new File(lastOutput).delete();
        lastOutput = output;
        lastInputBytes = bytes;
        illustration = sample;
        busy(false);
    }

    private void setSize(int id, long bytes) {
        TextView label = findViewById(id);
        label.setText(String.format(Locale.getDefault(), "%.1f KiB", bytes / 1024.0));
    }

    private void busy(boolean value) {
        findViewById(R.id.pick).setEnabled(!value);
        findViewById(R.id.camera).setEnabled(!value);
        findViewById(R.id.example).setEnabled(!value);
        if (value) status.setText(R.string.working);
    }
}
