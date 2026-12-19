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
    private static final String TAG = IntentUtils.class.getName();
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
    public void onCreate(Bundle savedInstanceState) {
        if (savedInstanceState != null) {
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
        }
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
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

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode == Activity.RESULT_OK) {
            switch (requestCode) {
                case TConstant.RC_PICK_PICTURE_FROM_GALLERY_ORIGINAL:
                case TConstant.RC_PICK_PICTURE_FROM_GALLERY_CROP:
                case TConstant.RC_PICK_PICTURE_FROM_DOCUMENTS_ORIGINAL:
                case TConstant.RC_PICK_PICTURE_FROM_DOCUMENTS_CROP:
                    if (data == null || data.getData() == null) {
                        failMissingImage();
                        return;
                    }
                    break;
                default:
                    break;
            }
        }
        switch (requestCode) {
            case SystemPicker.REQUEST:
                if (pickerLimit == 0) return;
                if (resultCode != Activity.RESULT_OK) {
                    cancelRequest();
                } else if (data == null) {
                    failMissingImage();
                } else {
                    int limit = pickerLimit;
                    pickerLimit = 0;
                    final int generation = selectionGeneration;
                    SystemPicker.read(contextWrap.getActivity(), data, limit, copies -> {
                        if (!isCurrent(generation)) {
                            if (copies != null) for (File copy : copies) copy.delete();
                            return;
                        }
                        deliverSelection(copies);
                    });
                }
                break;
            case TConstant.RC_PICK_PICTURE_FROM_GALLERY_CROP:
                if (resultCode == Activity.RESULT_OK && data != null) {//从相册选择照片并裁剪
                    try {
                        onCrop(data.getData(), outPutUri, cropOptions);
                    } catch (TException e) {
                        takeResult(TResult.of(TImage.of(outPutUri, fromType)), e.getDetailMessage());
                        e.printStackTrace();
                    }
                } else {
                    cancelRequest();
                }
                break;
            case TConstant.RC_PICK_PICTURE_FROM_GALLERY_ORIGINAL://从相册选择照片不裁剪
                if (resultCode == Activity.RESULT_OK) {
                    try {
                        takeResult(
                            TResult.of(TImage.of(TUriParse.getFilePathWithUri(data.getData(), contextWrap.getActivity()), fromType)));
                    } catch (TException e) {
                        takeResult(TResult.of(TImage.of(data.getData(), fromType)), e.getDetailMessage());
                        e.printStackTrace();
                    }
                } else {
                    cancelRequest();
                }
                break;
            case TConstant.RC_PICK_PICTURE_FROM_DOCUMENTS_ORIGINAL://从文件选择照片不裁剪
                if (resultCode == Activity.RESULT_OK) {
                    try {
                        takeResult(TResult.of(
                            TImage.of(TUriParse.getFilePathWithDocumentsUri(data.getData(), contextWrap.getActivity()), fromType)));
                    } catch (TException e) {
                        takeResult(TResult.of(TImage.of(data.getData(), fromType)), e.getDetailMessage());
                        e.printStackTrace();
                    }
                } else {
                    cancelRequest();
                }
                break;
            case TConstant.RC_PICK_PICTURE_FROM_DOCUMENTS_CROP://从文件选择照片，并裁剪
                if (resultCode == Activity.RESULT_OK) {
                    try {
                        onCrop(data.getData(), outPutUri, cropOptions);
                    } catch (TException e) {
                        takeResult(TResult.of(TImage.of(outPutUri, fromType)), e.getDetailMessage());
                        e.printStackTrace();
                    }
                } else {
                    cancelRequest();
                }
                break;
            case TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP:
            case TConstant.RC_PICK_PICTURE_FROM_CAPTURE:
                if (resultCode == Activity.RESULT_OK) {
                    handleCapture(requestCode == TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP);
                } else {
                    cancelRequest();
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
        this.fromType = TImage.FromType.OTHER;
        if (PermissionManager.TPermissionType.WAIT.equals(permissionType)) {
            return;
        }
        openSystemPicker(limit, false);
    }

    private void openSystemPicker(int limit, boolean document) {
        selectionGeneration++;
        pickerLimit = Math.max(1, limit);
        try {
            Intent intent = SystemPicker.create(contextWrap.getActivity(), pickerLimit, document);
            TUtils.startActivityForResult(contextWrap, new TIntentWap(intent, SystemPicker.REQUEST));
        } catch (RuntimeException unavailable) {
            failMissingImage();
        }
    }

    private void deliverSelection(ArrayList<File> copies) {
        if (copies == null || copies.isEmpty()) {
            failMissingImage();
            return;
        }
        if (cropOptions == null) {
            ArrayList<TImage> images = new ArrayList<>();
            for (File copy : copies) images.add(TImage.of(copy.getPath(), TImage.FromType.OTHER));
            takeResult(TResult.of(images));
            return;
        }
        // These are private stream copies and never the user's gallery files.
        pickerCropInputs.addAll(copies);
        try {
            if (copies.size() == 1 && outPutUri != null) {
                onCrop(Uri.fromFile(copies.get(0)), outPutUri, cropOptions);
            } else {
                ArrayList<Uri> inputs = new ArrayList<>();
                for (File copy : copies) inputs.add(Uri.fromFile(copy));
                onCrop(MultipleCrop.of(inputs, contextWrap.getActivity(), TImage.FromType.OTHER), cropOptions);
            }
        } catch (TException e) {
            failCrop();
        }
    }

    @Override
    public void onPickMultipleWithCrop(int limit, CropOptions options) {
        this.cropOptions = options;
        onPickMultiple(limit);
    }

    /**
     * -----crop------
     **/
    @Override
    public void onCrop(Uri imageUri, Uri outPutUri, CropOptions options) throws TException {
        if (PermissionManager.TPermissionType.WAIT.equals(permissionType)) {
            return;
        }
        selectionGeneration++;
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
        onCrop(this.multipleCrop.getUris().get(0), this.multipleCrop.getOutUris().get(0), options);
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
            && !activity.isDestroyed()
            && (contextWrap.getFragment() == null || contextWrap.getFragment().getActivity() == activity);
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
        if (takePhotoOptions == null || !takePhotoOptions.isCorrectImage()) {
            if (matchesFormat(file)) deliverCapture(source, crop);
            else failMissingImage();
            return;
        }
        int generation = ++selectionGeneration;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Uri corrected;
            try {
                corrected = matchesFormat(file) ? ImageRotateUtil.of().correctImage(app, source) : null;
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
                if (corrected == null) failMissingImage();
                else deliverCapture(corrected, crop);
            });
        }, "TakePhoto-orientation").start();
    }

    private void deliverCapture(Uri capture, boolean crop) {
        try {
            if (crop) {
                onCrop(capture, outPutUri, cropOptions);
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
                    || "image/gif".equals(imageType(new File(inputPath)))))) {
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
            // Same directory so rename never requires copying over a live output.
            String suffix = "image/png".equals(destinationType(destination)) ? ".png" : ".jpg";
            cropStage = File.createTempFile("takephoto-crop-", suffix, destination.getParentFile());
            Uri target = TUriParse.getUriForFile(activity, cropStage);
            if (options.isWithOwnCrop()) {
                TUtils.cropWithOwnApp(contextWrap, input, target, options);
            } else {
                TUtils.cropWithOtherAppBySafely(contextWrap, input, target, options);
            }
        } catch (IOException | RuntimeException e) {
            failCrop();
        }
    }

    // Copy external content and paths outside FileProvider on the same worker as picker results.
    private void stageCropInput(Uri source, Uri destination, CropOptions options) {
        int generation = selectionGeneration;
        SystemPicker.copyForCrop(contextWrap.getActivity(), source, copies -> {
            if (!isCurrent(generation)) {
                if (copies != null) for (File copy : copies) copy.delete();
            } else if (copies == null || copies.isEmpty()) {
                failCrop();
            } else {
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
        selectPicture(true);
    }

    @Override
    public void onPickFromGallery() {
        selectPicture(false);
    }

    private void selectPicture(boolean document) {
        this.fromType = TImage.FromType.OTHER;
        if (!PermissionManager.TPermissionType.WAIT.equals(permissionType)) {
            openSystemPicker(1, document);
        }
    }

    @Override
    public void onPickFromGalleryWithCrop(Uri outPutUri, CropOptions options) {
        this.cropOptions = options;
        this.outPutUri = outPutUri;
        selectPicture(false);
    }

    @Override
    public void onPickFromDocumentsWithCrop(Uri outPutUri, CropOptions options) {
        this.cropOptions = options;
        this.outPutUri = outPutUri;
        selectPicture(true);
    }

    @Override
    public void onPickFromCapture(Uri outPutUri) {
        selectionGeneration++;
        this.fromType = TImage.FromType.CAMERA;
        if (PermissionManager.TPermissionType.WAIT.equals(permissionType)) {
            return;
        }
        try {
            this.outPutUri = TUriParse.convertFileUriToFileProviderUri(contextWrap.getActivity(), outPutUri);
            String path = TUriParse.parseOwnUri(contextWrap.getActivity(), this.outPutUri);
            File target = path == null ? null : new File(path);
            // Never grant another app write access to an existing photo.
            if (target == null || (target.exists() && (!target.isFile() || target.length() != 0))) {
                failMissingImage();
                return;
            }
            TUtils.captureBySafely(contextWrap,
                new TIntentWap(IntentUtils.getCaptureIntent(this.outPutUri), TConstant.RC_PICK_PICTURE_FROM_CAPTURE));
        } catch (RuntimeException e) {
            failMissingImage();
        } catch (TException e) {
            takeResult(TResult.of(TImage.of("", fromType)), e.getDetailMessage());
            e.printStackTrace();
        }
    }

    @Override
    public void onPickFromCaptureWithCrop(Uri outPutUri, CropOptions options) {
        selectionGeneration++;
        this.fromType = TImage.FromType.CAMERA;
        if (PermissionManager.TPermissionType.WAIT.equals(permissionType)) {
            return;
        }
        this.cropOptions = options;
        this.outPutUri = outPutUri;
        // Never point the camera at the final crop destination.
        File raw = TFileUtils.createPhotoFile(contextWrap.getActivity());
        if (raw == null) {
            failMissingImage();
            return;
        }
        this.tempUri = TUriParse.getUriForFile(contextWrap.getActivity(), raw);

        try {
            TUtils.captureBySafely(contextWrap,
                new TIntentWap(IntentUtils.getCaptureIntent(this.tempUri), TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP));
        } catch (RuntimeException unavailable) {
            failMissingImage();
        } catch (TException e) {
            takeResult(TResult.of(TImage.of("", fromType)), e.getDetailMessage());
            e.printStackTrace();
        }
    }

    @Override
    public void onEnableCompress(CompressConfig config, boolean showCompressDialog) {
        this.compressConfig = config;
        this.showCompressDialog = showCompressDialog;
    }

    @Override
    public void setTakePhotoOptions(TakePhotoOptions options) {
        this.takePhotoOptions = options;
    }

    @Override
    public void permissionNotify(PermissionManager.TPermissionType type) {
        this.permissionType = type;
    }

    private void takeResult(final TResult result, final String... message) {
        // Keep asynchronous compression independent of the next picker request.
        final CompressConfig config = compressConfig;
        final boolean showDialog = showCompressDialog;
        boolean cropFailed = multipleCrop != null && multipleCrop.hasFailed;
        clearParams();

        if (message.length > 0) {
            listener.takeFail(result, message[0]);
            return;
        }
        if (cropFailed) {
            listener.takeFail(result, contextWrap.getActivity().getString(org.devio.takephoto.R.string.msg_crop_failed));
            return;
        }
        if (config == null) {
            listener.takeSuccess(result);
            return;
        }
        final boolean discardCapture = !config.isEnableReserveRaw();
        final ProgressDialog dialog = showDialog ? TUtils.showProgressDialog(contextWrap.getActivity(),
            contextWrap.getActivity().getString(org.devio.takephoto.R.string.tip_compress)) : null;
        CompressImageImpl.of(contextWrap.getActivity(), config, result.getImages(), new CompressImage.CompressListener() {
            @Override
            public void onCompressSuccess(ArrayList<TImage> images) {
                for (TImage image : images) {
                    if (image == null || !image.isCompressed()) {
                        onCompressFailed(images, contextWrap.getActivity().getString(org.devio.takephoto.R.string.msg_compress_failed));
                        return;
                    }
                }
                if (discardCapture && images.size() == 1) {
                    TImage image = images.get(0);
                    if (image.getFromType() == TImage.FromType.CAMERA
                        && TFileUtils.removeAfterSuccess(image.getOriginalPath(), image.getCompressPath())) {
                        image.setOriginalPath("");
                    }
                }
                dismissDialog();
                listener.takeSuccess(result);
            }

            @Override
            public void onCompressFailed(ArrayList<TImage> images, String msg) {
                dismissDialog();
                listener.takeFail(result, msg);
            }

            private void dismissDialog() {
                if (dialog != null && !contextWrap.getActivity().isFinishing()) {
                    dialog.dismiss();
                }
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

    private void clearParams() {
        selectionGeneration++;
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
