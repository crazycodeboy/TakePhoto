package org.devio.takephoto.app;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.fragment.app.Fragment;
import android.widget.Toast;

import org.devio.takephoto.compress.CompressImage;
import org.devio.takephoto.compress.CompressImageImpl;
import org.devio.takephoto.model.MultipleCrop;
import org.devio.takephoto.model.TException;
import org.devio.takephoto.model.TExceptionType;
import org.devio.takephoto.model.TImage;
import org.devio.takephoto.model.TIntentWap;
import org.devio.takephoto.permission.PermissionManager;
import org.devio.takephoto.uitl.TUriParse;
import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.model.CropOptions;
import org.devio.takephoto.model.TContextWrap;
import org.devio.takephoto.model.TResult;
import org.devio.takephoto.model.TakePhotoOptions;
import org.devio.takephoto.uitl.ImageRotateUtil;
import org.devio.takephoto.uitl.IntentUtils;
import org.devio.takephoto.uitl.SystemPicker;
import org.devio.takephoto.uitl.TConstant;
import org.devio.takephoto.uitl.TFileUtils;
import org.devio.takephoto.uitl.TImageFiles;
import org.devio.takephoto.uitl.TUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;

/**
 * - 支持通过相机拍照获取图片
 * - 支持从相册选择图片
 * - 支持从文件选择图片
 * - 支持多图选择
 * - 支持批量图片裁切
 * - 支持批量图片压缩
 * - 支持对图片进行压缩
 * - 支持对图片进行裁剪
 * - 支持对裁剪及压缩参数自定义
 * - 提供自带裁剪工具(可选)
 * - 支持智能选取及裁剪异常处理
 * - 支持因拍照Activity被回收后的自动恢复
 * Date: 2016/9/21 0007 20:10
 * Version:4.0.0
 * 技术博文：http://www.devio.org
 * GitHub:https://github.com/crazycodeboy
 * Email:crazycodeboy@gmail.com
 */
public class TakePhotoImpl implements TakePhoto {
    private TContextWrap contextWrap;
    private TakeResultListener listener;
    private Uri outPutUri;
    private Uri tempUri;
    private CropOptions cropOptions;
    private TakePhotoOptions takePhotoOptions;
    private CompressConfig compressConfig;
    private MultipleCrop multipleCrop;
    private int batchIndex;
    // Only this request's fresh file may be promoted to the requested destination.
    private File cropStage;
    private boolean interruptedBatch;
    private int pendingCode, pendingAction, usedActions, launchCount;
    private int correctingCapture;
    private Uri copyingCrop;
    private ArrayList<Uri> copyingSelection;
    private ArrayList<TImage> compressing;
    private boolean ownsPickerBatch;
    private ProgressDialog progress;
    private ProgressCleanup progressCleanup;
    private CompressConfig nextConfig;
    private TakePhotoOptions nextOptions;
    private boolean nextDialog;
    private int pickerLimit;
    private final ArrayList<File> pickerCropInputs = new ArrayList<>();
    private int selectionGeneration;
    private PermissionManager.TPermissionType permissionType;
    private TImage.FromType fromType; //CAMERA图片来源相机，OTHER图片来源其他
    /**
     * 是否显示压缩对话框
     */
    private boolean showCompressDialog;

    public TakePhotoImpl(Activity activity, TakeResultListener listener) {
        contextWrap = TContextWrap.of(activity);
        this.listener = listener;
    }

    public TakePhotoImpl(Fragment fragment, TakeResultListener listener) {
        contextWrap = TContextWrap.of(fragment);
        this.listener = listener;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void onCreate(Bundle state) {
        if (state == null) return;
        Bundle savedInstanceState = state.getBundle("org.devio.takephoto.request");
        if (savedInstanceState != null) {
            pendingCode = savedInstanceState.getInt("code");
            pendingAction = savedInstanceState.getInt("action");
            usedActions = savedInstanceState.getInt("used");
            launchCount = savedInstanceState.getInt("launches");
            nextConfig = (CompressConfig) savedInstanceState.getSerializable("nextConfig");
            nextOptions = (TakePhotoOptions) savedInstanceState.getSerializable("nextOptions");
            nextDialog = savedInstanceState.getBoolean("nextDialog");
            fromType = (TImage.FromType) savedInstanceState.getSerializable("takePhoto.fromType");
            cropStage = (File) savedInstanceState.getSerializable("takePhoto.cropStage");
            interruptedBatch = savedInstanceState.getBoolean("takePhoto.croppingBatch");
            pickerLimit = savedInstanceState.getInt("takePhoto.pickerLimit");
            File[] inputs = (File[]) savedInstanceState.getSerializable("takePhoto.pickerCropInputs");
            if (inputs != null) java.util.Collections.addAll(pickerCropInputs, inputs);
            cropOptions = (CropOptions) savedInstanceState.getSerializable("cropOptions");
            takePhotoOptions = (TakePhotoOptions) savedInstanceState.getSerializable("takePhotoOptions");
            showCompressDialog = savedInstanceState.getBoolean("showCompressDialog");
            outPutUri = savedInstanceState.getParcelable("outPutUri");
            tempUri = savedInstanceState.getParcelable("tempUri");
            compressConfig = (CompressConfig) savedInstanceState.getSerializable("compressConfig");
            if (interruptedBatch) restoreBatch(savedInstanceState);
            copyingSelection = savedInstanceState.getParcelableArrayList("selection");
            copyingCrop = savedInstanceState.getParcelable("copyingCrop");
            correctingCapture = savedInstanceState.getInt("correcting");
            compressing = (ArrayList<TImage>) savedInstanceState.getSerializable("compressing");
            ownsPickerBatch = savedInstanceState.getBoolean("ownsPickerBatch");
            if (copyingSelection != null || copyingCrop != null || correctingCapture != 0 || compressing != null) {
                // Hosts can forward onCreate before super.onCreate. Wait for their UI to be ready.
                int generation = selectionGeneration;
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (!isCurrent(generation)) return;
                    if (interruptedBatch) failCrop();
                    else if (copyingSelection != null) copySelection(copyingSelection);
                    else if (copyingCrop != null) stageCropInput(copyingCrop, outPutUri, cropOptions);
                    else if (correctingCapture != 0) handleCapture(correctingCapture == TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP);
                    else if (compressing != null) compressResult(TResult.of(compressing));
                });
            }
        }
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        Bundle outState = new Bundle();
        state.putBundle("org.devio.takephoto.request", outState);
        outState.putInt("code", pendingCode);
        outState.putInt("action", pendingAction);
        outState.putInt("used", usedActions);
        outState.putInt("launches", launchCount);
        outState.putSerializable("nextConfig", nextConfig);
        outState.putSerializable("nextOptions", nextOptions);
        outState.putBoolean("nextDialog", nextDialog);
        outState.putParcelableArrayList("selection", copyingSelection);
        outState.putParcelable("copyingCrop", copyingCrop);
        outState.putInt("correcting", correctingCapture);
        if (compressing != null) {
            // A Bundle may keep live references during a configuration change. Do not
            // share mutable output paths between the original worker and its retry.
            ArrayList<TImage> inputs = new ArrayList<>();
            for (TImage image : compressing) {
                TImage input = TImage.of(image.getOriginalPath(), image.getFromType());
                input.setCropped(image.isCropped());
                inputs.add(input);
            }
            outState.putSerializable("compressing", inputs);
            outState.putBoolean("ownsPickerBatch", ownsPickerBatch);
            dismissProgress();
        }
        if (multipleCrop != null) {
            outState.putParcelableArrayList("sources", multipleCrop.getUris());
            outState.putParcelableArrayList("targets", multipleCrop.getOutUris());
            outState.putInt("row", batchIndex);
            TImage.FromType[] types = new TImage.FromType[multipleCrop.gettImages().size()];
            for (int i = 0; i < types.length; i++) types[i] = multipleCrop.gettImages().get(i).getFromType();
            outState.putSerializable("types", types);
            outState.putBoolean("failed", multipleCrop.hasFailed);
        }
        outState.putSerializable("takePhoto.fromType", fromType);
        outState.putSerializable("takePhoto.cropStage", cropStage);
        outState.putBoolean("takePhoto.croppingBatch", multipleCrop != null || interruptedBatch);
        outState.putInt("takePhoto.pickerLimit", pickerLimit);
        outState.putSerializable("takePhoto.pickerCropInputs", pickerCropInputs.toArray(new File[0]));
        outState.putSerializable("cropOptions", cropOptions);
        outState.putSerializable("takePhotoOptions", takePhotoOptions);
        outState.putBoolean("showCompressDialog", showCompressDialog);
        outState.putParcelable("outPutUri", outPutUri);
        outState.putParcelable("tempUri", tempUri);
        outState.putSerializable("compressConfig", compressConfig);
    }

    private void restoreBatch(Bundle state) {
        ArrayList<Uri> sources = state.getParcelableArrayList("sources");
        ArrayList<Uri> targets = state.getParcelableArrayList("targets");
        TImage.FromType[] types = (TImage.FromType[]) state.getSerializable("types");
        int row = state.getInt("row");
        if (sources == null || targets == null || types == null || sources.size() != types.length
            || targets.size() != types.length || row < 0 || row >= types.length || outPutUri == null
            || !outPutUri.equals(targets.get(row))) return;
        try {
            MultipleCrop restored = prepareBatch(MultipleCrop.of(sources, targets, TImage.FromType.OTHER));
            if (restored == null) return;
            for (int i = 0; i < types.length; i++) {
                TImage image = restored.gettImages().get(i);
                image.setFromType(types[i]);
                if (i < row) {
                    if (!matchesFormat(new File(image.getOriginalPath()))) return;
                    image.setCropped(true);
                }
            }
            restored.hasFailed = state.getBoolean("failed");
            batchIndex = row;
            multipleCrop = restored;
            interruptedBatch = false;
        } catch (IOException | RuntimeException invalid) {
            // Leave interruptedBatch set. Never promote a stage for an unverified row.
        }
    }

    // Preserve the first legacy code for each action. Subsequent launches need a
    // distinct 16-bit code, including two rows sent to the very same cropper.
    private int launch(int action) {
        int bit = 1 << (action - TConstant.RC_CROP);
        pendingAction = action;
        pendingCode = (usedActions & bit) == 0 ? action : 0x4000 + (launchCount++ & 0x3fff);
        usedActions |= bit;
        return pendingCode;
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        // Consume a matching launch before dispatch, including reentrant and duplicate callbacks.
        if (pendingCode == 0 || requestCode != pendingCode) return;
        int action = pendingAction;
        pendingCode = pendingAction = 0;
        switch (action) {
            case SystemPicker.REQUEST:
                if (pickerLimit == 0) return;
                if (resultCode != Activity.RESULT_OK) {
                    cancelRequest();
                } else if (data == null) {
                    failMissingImage();
                } else {
                    ArrayList<Uri> items = SystemPicker.selection(data, pickerLimit);
                    pickerLimit = 0;
                    if (items == null) failMissingImage();
                    else copySelection(items);
                }
                break;
            case TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP:
            case TConstant.RC_PICK_PICTURE_FROM_CAPTURE:
                if (resultCode == Activity.RESULT_OK) {
                    handleCapture(action == TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP);
                } else if (resultCode == Activity.RESULT_CANCELED) {
                    cancelRequest();
                } else {
                    failMissingImage();
                }
                break;
            case TConstant.RC_CROP://裁剪照片返回结果
                // Some croppers send an empty Intent or an old thumbnail on cancel.
                // Cancellation wins even if a file or a bitmap happens to exist.
                if (resultCode == Activity.RESULT_CANCELED) {
                    cancelRequest();
                } else if (resultCode != Activity.RESULT_OK || interruptedBatch || !finishCrop()) {
                    failCrop();
                } else if (multipleCrop != null) {
                    completeBatchStep();
                } else {
                    TImage image = TImage.of(TUriParse.parseOwnUri(contextWrap.getActivity(), outPutUri), fromType);
                    image.setCropped(true);
                    takeResult(TResult.of(image));
                }
                break;
            default:
                break;
        }
    }

    @Override
    public void onPickMultiple(int limit) {
        openSystemPicker(limit, false, null, null);
    }

    private boolean beginRequest(TImage.FromType type) {
        if (PermissionManager.TPermissionType.WAIT.equals(permissionType)) return false;
        boolean interrupted = multipleCrop != null;
        clearParams();
        fromType = type;
        compressConfig = nextConfig;
        takePhotoOptions = nextOptions;
        showCompressDialog = nextDialog;
        nextConfig = null;
        nextOptions = null;
        nextDialog = false;
        if (interrupted) {
            // Report the interrupted batch once, before dispatching its replacement.
            int generation = selectionGeneration;
            listener.takeFail(TResult.of(new ArrayList<TImage>()),
                contextWrap.getActivity().getString(org.devio.takephoto.R.string.msg_crop_failed));
            if (generation != selectionGeneration) return false;
        }
        return true;
    }

    private void openSystemPicker(int limit, boolean document, Uri destination, CropOptions options) {
        if (!beginRequest(TImage.FromType.OTHER)) return;
        cropOptions = options;
        outPutUri = destination;
        pickerLimit = Math.max(1, limit);
        try {
            Intent intent = SystemPicker.create(contextWrap.getActivity(), pickerLimit, document);
            TUtils.startActivityForResult(contextWrap, new TIntentWap(intent, launch(SystemPicker.REQUEST)));
        } catch (RuntimeException unavailable) {
            failMissingImage();
        }
    }

    private void copySelection(ArrayList<Uri> items) {
        copyingSelection = items;
        int generation = selectionGeneration;
        boolean correct = takePhotoOptions != null && takePhotoOptions.isCorrectImage();
        SystemPicker.copySelection(contextWrap.getActivity(), items, correct, copies -> {
            if (!isCurrent(generation)) {
                if (copies != null) for (File copy : copies) copy.delete();
                return;
            }
            copyingSelection = null;
            deliverSelection(copies);
        });
    }

    private void deliverSelection(ArrayList<File> copies) {
        if (copies == null || copies.isEmpty()) {
            failMissingImage();
            return;
        }
        if (cropOptions == null) {
            ArrayList<TImage> images = new ArrayList<>();
            for (File copy : copies) images.add(TImage.of(copy.getPath(), TImage.FromType.OTHER));
            if (compressConfig != null && copies.size() > 1) {
                startCompression(TResult.of(images), true);
            } else {
                takeResult(TResult.of(images));
            }
            return;
        }
        // These are private stream copies and never the user's gallery files.
        pickerCropInputs.addAll(copies);
        try {
            if (copies.size() == 1 && outPutUri != null) {
                startCrop(Uri.fromFile(copies.get(0)), outPutUri, cropOptions);
            } else {
                ArrayList<Uri> inputs = new ArrayList<>();
                for (File copy : copies) inputs.add(Uri.fromFile(copy));
                startBatch(MultipleCrop.of(inputs, contextWrap.getActivity(), TImage.FromType.OTHER), cropOptions);
            }
        } catch (TException e) {
            failCrop();
        }
    }

    @Override
    public void onPickMultipleWithCrop(int limit, CropOptions options) {
        openSystemPicker(limit, false, null, options);
    }

    /**
     * -----crop------
     **/
    @Override
    public void onCrop(Uri imageUri, Uri outPutUri, CropOptions options) throws TException {
        if (beginRequest(TImage.FromType.OTHER)) startCrop(imageUri, outPutUri, options);
    }

    private void startCrop(Uri imageUri, Uri outPutUri, CropOptions options) throws TException {
        this.outPutUri = outPutUri;
        if (imageUri == null || outPutUri == null) {
            throw new TException(TExceptionType.TYPE_URI_NULL);
        }
        if ("file".equals(imageUri.getScheme())
            && !TImageFiles.checkMimeType(contextWrap.getActivity(), TImageFiles.getMimeType(contextWrap.getActivity(), imageUri))) {
            Toast.makeText(contextWrap.getActivity(), contextWrap.getActivity().getResources().getText(org.devio.takephoto.R.string.tip_type_not_image),
                Toast.LENGTH_SHORT).show();
            throw new TException(TExceptionType.TYPE_NOT_IMAGE);
        }
        cropWithNonException(imageUri, outPutUri, options);
    }

    @Override
    public void onCrop(MultipleCrop multipleCrop, CropOptions options) throws TException {
        if (beginRequest(TImage.FromType.OTHER)) startBatch(multipleCrop, options);
    }

    private void startBatch(MultipleCrop multipleCrop, CropOptions options) throws TException {
        if (multipleCrop == null || multipleCrop.getUris() == null || multipleCrop.getOutUris() == null
            || multipleCrop.getUris().isEmpty() || multipleCrop.getUris().size() != multipleCrop.getOutUris().size()) {
            throw new TException(TExceptionType.TYPE_URI_NULL);
        }
        try {
            this.multipleCrop = prepareBatch(multipleCrop);
        } catch (IOException | SecurityException error) {
            failCrop();
            return;
        }
        if (this.multipleCrop == null) {
            failCrop();
            return;
        }
        batchIndex = 0;
        startCrop(this.multipleCrop.getUris().get(0), this.multipleCrop.getOutUris().get(0), options);
    }

    // A successful crop replaces its destination. Check the entire batch before
    // launching the first cropper, including paths shared across different rows.
    private MultipleCrop prepareBatch(MultipleCrop request) throws IOException {
        Activity activity = contextWrap.getActivity();
        ArrayList<Uri> inputs = new ArrayList<>(request.getUris());
        ArrayList<Uri> outputs = new ArrayList<>(request.getOutUris());
        HashSet<File> reserved = new HashSet<>();
        for (Uri input : inputs) {
            if (input == null) return null;
            String path = TUriParse.parseOwnUri(activity, input);
            // External content URIs are opaque. Do not query a provider for its filesystem path.
            if (path != null) {
                if ("image/gif".equals(imageType(new File(path)))) return null;
                reserved.add(new File(path).getCanonicalFile());
            } else if ("file".equals(input.getScheme())
                || TConstant.getFileProviderName(activity).equals(input.getAuthority())) {
                return null;
            }
        }
        for (int i = 0; i < outputs.size(); i++) {
            File output = cropDestination(outputs.get(i));
            if (output == null || destinationType(output) == null || !reserved.add(output.getCanonicalFile())) return null;
            // TImage needs a filesystem path even when given a TakePhoto content URI.
            outputs.set(i, Uri.fromFile(output));
        }

        // The caller may reuse either list while the external activity is open.
        ArrayList<TImage> images = request.gettImages();
        if (images == null || images.size() != inputs.size()) return null;
        MultipleCrop batch = MultipleCrop.of(inputs, outputs, TImage.FromType.OTHER);
        for (int i = 0; i < images.size(); i++) {
            if (images.get(i) == null) return null;
            batch.gettImages().get(i).setFromType(images.get(i).getFromType());
        }
        batch.hasFailed = request.hasFailed;
        return batch;
    }

    private boolean isCurrent(int generation) {
        Activity activity = contextWrap.getActivity();
        return generation == selectionGeneration && activity != null && !activity.isFinishing()
            && !activity.isDestroyed() && !activity.isChangingConfigurations()
            && (contextWrap.getFragment() == null || contextWrap.getFragment().getActivity() == activity);
    }

    // A camera may finish its Activity before closing EXTRA_OUTPUT. Wait off the UI
    // thread for two equal non-empty lengths, with a bounded retry for slow writers.
    private static boolean awaitCapture(File file) throws InterruptedException {
        long previous = file.length();
        int[] delays = {40, 80, 160, 240, 320, 160};
        for (int index = 0; index < delays.length; index++) {
            Thread.sleep(delays[index]);
            long current = file.length();
            if (current > 0 && current == previous && matchesFormat(file)
                && completeCapture(file, index == delays.length - 1) && current == file.length()) return true;
            previous = current;
        }
        return false;
    }

    private static boolean completeCapture(File file, boolean lastAttempt) {
        try (java.io.RandomAccessFile input = new java.io.RandomAccessFile(file, "r")) {
            if ("image/png".equals(destinationType(file))) {
                input.seek(input.length() - 8);
                return input.readInt() == 0x49454e44; // IEND
            }
            // BitmapFactory can read dimensions long before the camera finishes the scan.
            input.seek(input.length() - 2);
            if (input.readUnsignedShort() == 0xffd9) return true;
            if (!lastAttempt) return false;
            // Motion photos and vendor trailers may follow EOI. Skip APP segments,
            // including any EXIF thumbnail, before looking for the main image's EOI.
            input.seek(2);
            for (int i = 0; i < 1024; i++) {
                int marker = input.readUnsignedShort();
                if ((marker & 0xff00) != 0xff00) return false;
                int length = input.readUnsignedShort();
                if (length < 2) return false;
                input.seek(input.getFilePointer() + length - 2);
                if (marker != 0xffda) continue;
                byte[] buffer = new byte[16384];
                boolean prefix = false;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    for (int j = 0; j < count; j++) {
                        if (prefix && buffer[j] == (byte) 0xd9) return true;
                        prefix = buffer[j] == (byte) 0xff;
                    }
                }
                return false;
            }
        } catch (IOException ignored) {
            // The camera may still be creating or replacing the file.
        }
        return false;
    }

    private void handleCapture(boolean crop) {
        Uri source = crop ? tempUri : outPutUri;
        Context app = contextWrap.getActivity().getApplicationContext();
        String path = TUriParse.parseOwnUri(app, source);
        if (outPutUri == null || path == null) {
            failMissingImage();
            return;
        }
        File file = new File(path);
        boolean correct = takePhotoOptions != null && takePhotoOptions.isCorrectImage();
        correctingCapture = crop ? TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP : TConstant.RC_PICK_PICTURE_FROM_CAPTURE;
        int generation = ++selectionGeneration;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Uri corrected;
            try {
                corrected = !awaitCapture(file) ? null
                    : correct ? ImageRotateUtil.of().correctImage(app, source) : source;
            } catch (InterruptedException | RuntimeException | OutOfMemoryError error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
                main.post(() -> {
                    if (isCurrent(generation)) failMissingImage();
                });
                return;
            } catch (TException error) {
                main.post(() -> {
                    if (isCurrent(generation)) {
                        takeResult(TResult.of(TImage.of(outPutUri, fromType)), error.getDetailMessage());
                    }
                });
                return;
            }
            main.post(() -> {
                if (!isCurrent(generation)) {
                    if (corrected != null && !source.equals(corrected)) {
                        String copy = TUriParse.parseOwnUri(app, corrected);
                        if (copy != null) new File(copy).delete();
                    }
                    return;
                }
                correctingCapture = 0;
                if (corrected == null) failMissingImage();
                else {
                    if (crop && !source.equals(corrected)) {
                        String copy = TUriParse.parseOwnUri(app, corrected);
                        if (copy != null) pickerCropInputs.add(new File(copy));
                    }
                    deliverCapture(corrected, crop);
                }
            });
        }, "TakePhoto-orientation").start();
    }

    private void deliverCapture(Uri capture, boolean crop) {
        try {
            if (crop) {
                startCrop(capture, outPutUri, cropOptions);
            } else {
                takeResult(TResult.of(TImage.of(TUriParse.getFilePathWithUri(capture, contextWrap.getActivity()), fromType)));
            }
        } catch (TException error) {
            takeResult(TResult.of(TImage.of(outPutUri, fromType)), error.getDetailMessage());
        }
    }

    private void cropWithNonException(Uri imageUri, Uri outPutUri, CropOptions options) {
        this.outPutUri = outPutUri;
        this.cropOptions = options;
        Activity activity = contextWrap.getActivity();
        try {
            File destination = cropDestination(outPutUri);
            String inputPath = TUriParse.parseOwnUri(activity, imageUri);
            if (imageUri == null || options == null || destination == null || destinationType(destination) == null
                || (inputPath != null && (destination.getCanonicalFile().equals(new File(inputPath).getCanonicalFile())
                    || TFileUtils.isAnimated(new File(inputPath), imageType(new File(inputPath)))))) {
                failCrop();
                return;
            }
            if (inputPath == null) {
                // Check the stream even if an external provider reports image/jpeg.
                stageCropInput(imageUri, outPutUri, options);
                return;
            }
            Uri input;
            try {
                input = TUriParse.convertFileUriToFileProviderUri(activity, imageUri);
            } catch (IllegalArgumentException outsideProvider) {
                stageCropInput(imageUri, outPutUri, options);
                return;
            }
            // Validate provider scope before creating a missing caller subdirectory.
            File parent = destination.getParentFile();
            if (parent == null) throw new IOException("Missing crop directory");
            if (!parent.isDirectory()) {
                TUriParse.getUriForFile(activity, destination);
                if (!parent.mkdirs() && !parent.isDirectory()) throw new IOException("Cannot create crop directory");
            }
            // Same directory so rename never requires copying over a live output.
            String suffix = "image/png".equals(destinationType(destination)) ? ".png" : ".jpg";
            cropStage = File.createTempFile("takephoto-crop-", suffix, destination.getParentFile());
            Uri target = TUriParse.getUriForFile(activity, cropStage);
            int code = launch(TConstant.RC_CROP);
            if (options.isWithOwnCrop()) {
                TUtils.cropWithOwnApp(contextWrap, input, target, options, code);
            } else {
                TUtils.cropWithOtherAppBySafely(contextWrap, input, target, options, code);
            }
        } catch (IOException | RuntimeException e) {
            failCrop();
        }
    }

    // Copy external content and paths outside FileProvider on the same worker as picker results.
    private void stageCropInput(Uri source, Uri destination, CropOptions options) {
        int generation = selectionGeneration;
        copyingCrop = source;
        SystemPicker.copyForCrop(contextWrap.getActivity(), source, copies -> {
            if (!isCurrent(generation)) {
                if (copies != null) for (File copy : copies) copy.delete();
            } else if (copies == null || copies.isEmpty()) {
                failCrop();
            } else {
                copyingCrop = null;
                pickerCropInputs.addAll(copies);
                cropWithNonException(Uri.fromFile(copies.get(0)), destination, options);
            }
        });
    }

    private File cropDestination(Uri outPutUri) {
        if (outPutUri == null) return null;
        Activity activity = contextWrap.getActivity();
        if (!"file".equals(outPutUri.getScheme())
            && !TConstant.getFileProviderName(activity).equals(outPutUri.getAuthority())) {
            return null;
        }
        String path = TUriParse.parseOwnUri(activity, outPutUri);
        return path == null ? null : new File(path).getAbsoluteFile();
    }

    // RESULT_OK alone does not guarantee that the other app wrote an image.
    private static String imageType(File file) {
        try {
            if (!file.isFile() || file.length() == 0) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), bounds);
            return bounds.outWidth > 0 && bounds.outHeight > 0 ? bounds.outMimeType : null;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static String destinationType(File file) {
        String name = file.getName().toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        return null;
    }

    private static boolean matchesFormat(File file) {
        String type = destinationType(file);
        return type != null && type.equals(imageType(file));
    }

    private boolean finishCrop() {
        if (cropStage == null) return false;
        // Another picker request can change outPutUri while the cropper is away.
        // Check the expected row before promoting the staged file to that path.
        if (multipleCrop != null && !multipleCrop.getOutUris().get(batchIndex).equals(outPutUri)) {
            return false;
        }
        try {
            IntentUtils.revokeCropOutput(contextWrap.getActivity(), cropStage);
            File destination = cropDestination(outPutUri);
            if (destination == null || !cropStage.getParentFile().equals(destination.getParentFile())) return false;
            if (!matchesFormat(cropStage) || !destinationType(cropStage).equals(destinationType(destination))
                || !cropStage.renameTo(destination)) return false;
            cropStage = null;
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void failCrop() {
        takeResult(TResult.of(new ArrayList<TImage>()),
            contextWrap.getActivity().getString(org.devio.takephoto.R.string.msg_crop_failed));
    }

    private void completeBatchStep() {
        multipleCrop.gettImages().get(batchIndex).setCropped(true);
        if (batchIndex == multipleCrop.getOutUris().size() - 1) {
            takeResult(TResult.of(multipleCrop.gettImages()));
        } else {
            batchIndex++;
            cropWithNonException(multipleCrop.getUris().get(batchIndex),
                multipleCrop.getOutUris().get(batchIndex), cropOptions);
        }
    }

    @Override
    public void onPickFromDocuments() {
        openSystemPicker(1, true, null, null);
    }

    @Override
    public void onPickFromGallery() {
        openSystemPicker(1, false, null, null);
    }

    @Override
    public void onPickFromGalleryWithCrop(Uri outPutUri, CropOptions options) {
        openSystemPicker(1, false, outPutUri, options);
    }

    @Override
    public void onPickFromDocumentsWithCrop(Uri outPutUri, CropOptions options) {
        openSystemPicker(1, true, outPutUri, options);
    }

    @Override
    public void onPickFromCapture(Uri outPutUri) {
        if (!beginRequest(TImage.FromType.CAMERA)) return;
        try {
            this.outPutUri = TUriParse.convertFileUriToFileProviderUri(contextWrap.getActivity(), outPutUri);
            String path = TUriParse.parseOwnUri(contextWrap.getActivity(), this.outPutUri);
            File target = path == null ? null : new File(path);
            // Never grant another app write access to an existing photo.
            if (target == null || destinationType(target) == null) {
                failMissingImage();
                return;
            }
            if (!target.exists()) {
                File parent = target.getParentFile();
                if (parent == null || (!parent.mkdirs() && !parent.isDirectory()) || !target.createNewFile()) {
                    failMissingImage();
                    return;
                }
                // Only remove empty placeholders created by this request.
                tempUri = this.outPutUri;
            }
            if (!target.isFile() || !target.canWrite() || target.length() != 0) {
                failMissingImage();
                return;
            }
            TUtils.captureBySafely(contextWrap,
                new TIntentWap(IntentUtils.getCaptureIntent(this.outPutUri), launch(TConstant.RC_PICK_PICTURE_FROM_CAPTURE)));
            // Once handed off, even an empty file at this caller-owned path may be a replacement.
            tempUri = null;
        } catch (IOException | RuntimeException e) {
            failMissingImage();
        } catch (TException e) {
            takeResult(TResult.of(new ArrayList<TImage>()), e.getDetailMessage());
        }
    }

    @Override
    public void onPickFromCaptureWithCrop(Uri outPutUri, CropOptions options) {
        if (!beginRequest(TImage.FromType.CAMERA)) return;
        this.cropOptions = options;
        this.outPutUri = outPutUri;
        // Never point the camera at the final crop destination.
        try {
            File raw = TFileUtils.createPhotoFile(contextWrap.getActivity());
            if (raw == null) {
                failMissingImage();
                return;
            }
            this.tempUri = TUriParse.getUriForFile(contextWrap.getActivity(), raw);
            TUtils.captureBySafely(contextWrap,
                new TIntentWap(IntentUtils.getCaptureIntent(this.tempUri), launch(TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP)));
        } catch (RuntimeException unavailable) {
            failMissingImage();
        } catch (TException e) {
            takeResult(TResult.of(new ArrayList<TImage>()), e.getDetailMessage());
        }
    }

    @Override
    public void onEnableCompress(CompressConfig config, boolean showCompressDialog) {
        nextConfig = config;
        nextDialog = showCompressDialog;
    }

    @Override
    public void setTakePhotoOptions(TakePhotoOptions options) {
        nextOptions = options;
    }

    @Override
    public void permissionNotify(PermissionManager.TPermissionType type) {
        this.permissionType = type;
    }

    private void takeResult(final TResult result, final String... message) {
        if (message.length > 0 || (multipleCrop != null && multipleCrop.hasFailed)) {
            clearParams();
            listener.takeFail(result, message.length > 0 ? message[0] :
                contextWrap.getActivity().getString(org.devio.takephoto.R.string.msg_crop_failed));
            return;
        }
        if (compressConfig == null) {
            clearParams();
            listener.takeSuccess(result);
            return;
        }
        startCompression(result, false);
    }

    private void startCompression(TResult result, boolean pickerBatch) {
        // No further external results belong to this batch. Keep only the
        // compression inputs and options so recreation can restart the worker.
        CompressConfig config = compressConfig;
        boolean show = showCompressDialog;
        clearParams();
        compressConfig = config;
        showCompressDialog = show;
        ownsPickerBatch = pickerBatch;
        compressing = result.getImages();
        compressResult(result);
    }

    private void compressResult(TResult result) {
        int generation = selectionGeneration;
        Activity activity = contextWrap.getActivity();
        boolean discardCapture = !compressConfig.isEnableReserveRaw();
        if (showCompressDialog) {
            progress = TUtils.showProgressDialog(activity, activity.getString(org.devio.takephoto.R.string.tip_compress));
            if (progress != null) {
                progressCleanup = new ProgressCleanup(activity, contextWrap.getFragment(), () -> {
                    // A stale observer must never cancel the next request or its dialog.
                    if (generation == selectionGeneration) clearParams();
                });
            }
        }
        CompressImageImpl.of(activity, compressConfig, result.getImages(), new CompressImage.CompressListener() {
            @Override public void onCompressSuccess(ArrayList<TImage> images) {
                if (!isCurrent(generation)) {
                    // This worker created independent outputs. A newer request owns the UI.
                    for (TImage image : images) {
                        if (image.isCompressed() && image.getCompressPath() != null) new File(image.getCompressPath()).delete();
                    }
                    return;
                }
                if (discardCapture && images.size() == 1) {
                    TImage image = images.get(0);
                    if (image.getFromType() == TImage.FromType.CAMERA
                        && TFileUtils.removeAfterSuccess(image.getOriginalPath(), image.getCompressPath())) {
                        image.setOriginalPath("");
                    }
                }
                ownsPickerBatch = false; // Successful selection copies now belong to the caller.
                clearParams();
                listener.takeSuccess(result);
            }

            @Override public void onCompressFailed(ArrayList<TImage> images, String msg) {
                if (!isCurrent(generation)) return;
                TResult failure = ownsPickerBatch ? TResult.of(new ArrayList<TImage>()) : result;
                clearParams();
                listener.takeFail(failure, msg);
            }
        }).compress();
    }

    private void failMissingImage() {
        takeResult(TResult.of(new ArrayList<TImage>()),
            contextWrap.getActivity().getString(org.devio.takephoto.R.string.msg_missing_image));
    }

    private void cancelRequest() {
        clearParams();
        listener.takeCancel();
    }

    private void dismissProgress() {
        if (progressCleanup != null) {
            progressCleanup.unregister();
            progressCleanup = null;
        }
        if (progress != null) {
            ProgressDialog dialog = progress;
            progress = null;
            dialog.dismiss();
        }
    }

    private void clearParams() {
        selectionGeneration++;
        pendingCode = pendingAction = 0;
        copyingSelection = null;
        copyingCrop = null;
        correctingCapture = 0;
        if (ownsPickerBatch && compressing != null) {
            // These are SystemPicker's disposable stream copies, never caller-supplied crop paths.
            Activity activity = contextWrap.getActivity();
            File cache = activity == null ? null : new File(activity.getCacheDir(), "takephoto_cache");
            for (TImage image : compressing) {
                File input = new File(image.getOriginalPath());
                if (cache != null && cache.equals(input.getParentFile()) && input.getName().startsWith("picked-")) {
                    input.delete();
                }
            }
        }
        ownsPickerBatch = false;
        compressing = null;
        dismissProgress();
        pickerLimit = 0;
        if (tempUri != null && contextWrap.getActivity() != null) {
            String path = TUriParse.parseOwnUri(contextWrap.getActivity(), tempUri);
            if (path != null) {
                File cameraStage = new File(path);
                if (cameraStage.isFile() && cameraStage.length() == 0) cameraStage.delete();
            }
        }
        if (cropStage != null) {
            IntentUtils.revokeCropOutput(contextWrap.getActivity(), cropStage);
            cropStage.delete();
            cropStage = null;
        }
        for (File input : pickerCropInputs) input.delete();
        pickerCropInputs.clear();
        interruptedBatch = false;
        compressConfig = null;
        takePhotoOptions = null;
        cropOptions = null;
        multipleCrop = null;
        fromType = null;
        tempUri = null;
        outPutUri = null;
        showCompressDialog = false;
    }
}
