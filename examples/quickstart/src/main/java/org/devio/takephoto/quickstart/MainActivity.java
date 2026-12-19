package org.devio.takephoto.quickstart;

import android.content.Intent;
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
    private Integer cameraResult;
    private String lastOutput;
    private long lastInputBytes;
    private boolean illustration;
    private boolean waitingForResult;
    private int previewRequest;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        status = findViewById(R.id.status);
        findViewById(R.id.pick).setOnClickListener(v -> choose(false));
        findViewById(R.id.camera).setOnClickListener(v -> choose(true));
        findViewById(R.id.example).setOnClickListener(v -> runExample(false));
        findViewById(R.id.alpha).setOnClickListener(v -> runExample(true));
        if (state != null) {
            String target = state.getString("capture");
            if (target != null) capture = new File(target);
            if (state.containsKey("cameraResult")) cameraResult = state.getInt("cameraResult");
            waitingForResult = state.getBoolean("waiting");
            String output = state.getString("output");
            if (output != null && new File(output).isFile()) {
                show(state.getLong("bytes"), output, state.getBoolean("sample"), null);
                return;
            }
        }
        if (waitingForResult) busy(true);
        else if (lastOutput == null) runExample(false);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (capture != null) state.putString("capture", capture.getPath());
        if (capture != null && cameraResult != null) state.putInt("cameraResult", cameraResult);
        state.putBoolean("waiting", waitingForResult);
        state.putString("output", lastOutput);
        state.putLong("bytes", lastInputBytes);
        state.putBoolean("sample", illustration);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        // This sample has only one outstanding external request. Keep diagnostics local.
        if (waitingForResult && capture != null) cameraResult = resultCode;
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void choose(boolean camera) {
        cameraResult = null;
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
        show(input.length(), image.getCompressPath(), false, input);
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
        String detail = null;
        if (capture != null) {
            long bytes = capture.length();
            if (cameraResult == null) {
                detail = getString(R.string.camera_unavailable);
            } else if (message != R.string.cancel || bytes > 0) {
                detail = getString(message == R.string.cancel ? R.string.camera_cancelled : R.string.camera_failed,
                    cameraResult, bytes);
            }
            // This path belongs exclusively to the sample. Never preview a cancelled shot.
            if (bytes == 0 || message == R.string.cancel) capture.delete();
        }
        capture = null;
        waitingForResult = false;
        if (isDestroyed()) return;
        busy(false);
        status.setText(detail == null ? getString(message) : detail);
    }

    private void runExample(boolean transparent) {
        busy(true);
        new Thread(() -> {
            try {
                File input = Landscape.draw(getCacheDir(), transparent);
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
                show(bytes, output, true, null);
            }

            @Override public void onCompressFailed(String path, String message) {
                input.delete();
                finishWith(R.string.failed);
            }
        });
    }

    private void show(long bytes, String output, boolean sample, File disposable) {
        if (isDestroyed()) return;
        busy(true);
        int request = ++previewRequest;
        new Thread(() -> {
            BitmapFactory.Options options = new BitmapFactory.Options();
            // The preview displays a GIF's first frame. The output keeps the full animation.
            Bitmap bitmap = BitmapFactory.decodeFile(output, options);
            String format = options.outMimeType == null ? "" :
                options.outMimeType.substring(options.outMimeType.lastIndexOf('/') + 1).toUpperCase(Locale.ROOT);
            runOnUiThread(() -> {
                if (isDestroyed() || request != previewRequest) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                display(bytes, output, sample, bitmap, format, disposable);
            });
        }, "TakePhoto-preview").start();
    }

    private void display(long bytes, String output, boolean sample, Bitmap bitmap, String format, File disposable) {
        if (bitmap == null) {
            finishWith(R.string.failed);
            return;
        }
        ((ImageView) findViewById(R.id.photo)).setImageBitmap(bitmap);
        setSize(R.id.inputBytes, bytes);
        setSize(R.id.outputBytes, new File(output).length());
        status.setText(sample ? getString(R.string.sample, bitmap.getWidth(), bitmap.getHeight(), format)
            : getString(R.string.ready, bitmap.getWidth(), bitmap.getHeight(), format));
        if (disposable != null) TFileUtils.removeAfterSuccess(disposable.getPath(), output);
        if (lastOutput != null && !lastOutput.equals(output)) new File(lastOutput).delete();
        lastOutput = output;
        lastInputBytes = bytes;
        illustration = sample;
        busy(waitingForResult);
    }

    private void setSize(int id, long bytes) {
        TextView label = findViewById(id);
        label.setText(String.format(Locale.getDefault(), "%.1f KiB", bytes / 1024.0));
    }

    private void busy(boolean value) {
        findViewById(R.id.pick).setEnabled(!value);
        findViewById(R.id.camera).setEnabled(!value);
        findViewById(R.id.example).setEnabled(!value);
        findViewById(R.id.alpha).setEnabled(!value);
        if (value) status.setText(R.string.working);
    }
}
