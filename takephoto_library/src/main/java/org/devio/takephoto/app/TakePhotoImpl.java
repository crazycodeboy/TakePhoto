package org.devio.takephoto.app;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import androidx.fragment.app.Fragment;
import android.widget.Toast;

import com.darsh.multipleimageselect.helpers.Constants;
import com.darsh.multipleimageselect.models.Image;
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
import com.soundcloud.android.crop.Crop;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Map;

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
    // Only this request's fresh file may be promoted to the requested destination.
    private File cropStage;
    private boolean interruptedBatch;
    private int pickerLimit;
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
                case TConstant.RC_PICK_PICTURE_FROM_CAPTURE:
                case TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP:
                    Uri captureOutput = requestCode == TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP ? tempUri : outPutUri;
                    String capturePath = TUriParse.parseOwnUri(contextWrap.getActivity(), captureOutput);
                    if (outPutUri == null || capturePath == null || !hasImageBounds(new File(capturePath))) {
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
                        Activity activity = contextWrap.getActivity();
                        if (generation != selectionGeneration || activity == null || activity.isFinishing()
                            || (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed())) {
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
            case TConstant.RC_PICK_PICTURE_FROM_CAPTURE_CROP://拍取照片,并裁剪
                if (resultCode == Activity.RESULT_OK) {
                    try {
                        onCrop(correctedCapture(tempUri), outPutUri, cropOptions);
                    } catch (TException e) {
                        takeResult(TResult.of(TImage.of(outPutUri, fromType)), e.getDetailMessage());
                        e.printStackTrace();
                    }
                } else {
                    cancelRequest();
                }
                break;
            case TConstant.RC_PICK_PICTURE_FROM_CAPTURE://拍取照片
                if (resultCode == Activity.RESULT_OK) {
                    try {
                        Uri capture = correctedCapture(outPutUri);
                        takeResult(TResult.of(TImage.of(TUriParse.getFilePathWithUri(capture, contextWrap.getActivity()), fromType)));
                    } catch (TException e) {
                        takeResult(TResult.of(TImage.of(outPutUri, fromType)), e.getDetailMessage());
                        e.printStackTrace();
                    }
                } else {
                    cancelRequest();
                }
                break;
            case TConstant.RC_CROP://裁剪照片返回结果
            case Crop.REQUEST_CROP://裁剪照片返回结果
                // Some croppers send an empty Intent or an old thumbnail on cancel.
                // Cancellation wins even if a file or a bitmap happens to exist.
                if (resultCode == Activity.RESULT_CANCELED) {
                    cancelRequest();
                } else if (resultCode != Activity.RESULT_OK || interruptedBatch || !finishCrop()) {
                    failCrop();
                } else if (multipleCrop != null) {
                    cropContinue(true);
                } else {
                    TImage image = TImage.of(TUriParse.parseOwnUri(contextWrap.getActivity(), outPutUri), fromType);
                    image.setCropped(true);
                    takeResult(TResult.of(image));
                }
                break;
            case TConstant.RC_PICK_MULTIPLE://多选图片返回结果
                if (resultCode == Activity.RESULT_OK) {
                    ArrayList<Image> images = data == null ? null : data.<Image>getParcelableArrayListExtra(Constants.INTENT_EXTRA_IMAGES);
                    if (images == null || images.isEmpty()) {
                        failMissingImage();
                        break;
                    }
                    fromType = TImage.FromType.OTHER;
                    if (cropOptions != null) {
                        try {
                            onCrop(MultipleCrop.of(TUtils.convertImageToUri(contextWrap.getActivity(), images), contextWrap.getActivity(),
                                fromType), cropOptions);
                        } catch (TException e) {
                            if (multipleCrop == null) {
                                takeResult(TResult.of(new ArrayList<TImage>()), e.getDetailMessage());
                            } else {
                                cropContinue(false);
                            }
                            e.printStackTrace();
                        }
                    } else {
                        takeResult(TResult.of(TUtils.getTImagesWithImages(images, fromType)));
                    }

                } else {
                    cancelRequest();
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
        if (Build.VERSION.SDK_INT >= 29) {
            openSystemPicker(limit, false);
            return;
        }
        TUtils.startActivityForResult(contextWrap,
            new TIntentWap(IntentUtils.getPickMultipleIntent(contextWrap, limit), TConstant.RC_PICK_MULTIPLE));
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
        this.outPutUri = outPutUri;
        if (imageUri == null || outPutUri == null) {
            throw new TException(TExceptionType.TYPE_URI_NULL);
        }
        if (!TImageFiles.checkMimeType(contextWrap.getActivity(), TImageFiles.getMimeType(contextWrap.getActivity(), imageUri))) {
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
        this.multipleCrop = multipleCrop;
        onCrop(multipleCrop.getUris().get(0), multipleCrop.getOutUris().get(0), options);
    }

    private Uri correctedCapture(Uri source) throws TException {
        if (takePhotoOptions == null || !takePhotoOptions.isCorrectImage()) {
            return source;
        }
        return ImageRotateUtil.of().correctImage(contextWrap.getActivity(), source);
    }

    private void cropWithNonException(Uri imageUri, Uri outPutUri, CropOptions options) {
        this.outPutUri = outPutUri;
        this.cropOptions = options;
        Activity activity = contextWrap.getActivity();
        try {
            File destination = cropDestination();
            String inputPath = TUriParse.parseOwnUri(activity, imageUri);
            if (imageUri == null || options == null || destination == null
                || (inputPath != null && destination.getCanonicalFile().equals(new File(inputPath).getCanonicalFile()))) {
                failCrop();
                return;
            }
            // Same directory so rename never requires copying over a live output.
            cropStage = File.createTempFile("takephoto-crop-", ".jpg", destination.getParentFile());
            Uri target = TUriParse.getUriForFile(activity, cropStage);
            Uri input = TUriParse.cropInput(activity, imageUri);
            if (options.isWithOwnCrop()) {
                TUtils.cropWithOwnApp(contextWrap, input, target, options);
            } else {
                TUtils.cropWithOtherAppBySafely(contextWrap, input, target, options);
            }
        } catch (IOException | RuntimeException e) {
            failCrop();
        }
    }

    private File cropDestination() {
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
    private static boolean hasImageBounds(File file) {
        try {
            if (!file.isFile() || file.length() == 0) return false;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), bounds);
            return bounds.outWidth > 0 && bounds.outHeight > 0;
        } catch (RuntimeException unreadable) {
            return false;
        }
    }

    private boolean finishCrop() {
        if (cropStage == null) return false;
        try {
            IntentUtils.revokeCropOutput(contextWrap.getActivity(), cropStage);
            File destination = cropDestination();
            if (destination == null || !cropStage.getParentFile().equals(destination.getParentFile())) return false;
            if (!hasImageBounds(cropStage) || !cropStage.renameTo(destination)) return false;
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

    private void cropContinue(boolean preSuccess) {
        Map result = multipleCrop.setCropWithUri(outPutUri, preSuccess);
        int index = (int) result.get("index");
        boolean isLast = (boolean) result.get("isLast");

        if (isLast) {
            if (preSuccess) {
                takeResult(TResult.of(multipleCrop.gettImages()));
            } else {
                takeResult(TResult.of(multipleCrop.gettImages()),
                    outPutUri.getPath() + contextWrap.getActivity().getResources().getString(org.devio.takephoto.R.string.msg_crop_canceled));
            }
        } else {
            cropWithNonException(multipleCrop.getUris().get(index + 1), multipleCrop.getOutUris().get(index + 1), cropOptions);
        }
    }

    @Override
    public void onPickFromDocuments() {
        selectPicture(0, false);
    }

    @Override
    public void onPickFromGallery() {
        selectPicture(1, false);
    }

    private void selectPicture(int defaultIndex, boolean isCrop) {
        this.fromType = TImage.FromType.OTHER;
        if (Build.VERSION.SDK_INT >= 29) {
            if (!PermissionManager.TPermissionType.WAIT.equals(permissionType)) {
                openSystemPicker(1, defaultIndex == 0);
            }
            return;
        }
        if (takePhotoOptions != null && takePhotoOptions.isWithOwnGallery()) {
            onPickMultiple(1);
            return;
        }
        if (PermissionManager.TPermissionType.WAIT.equals(permissionType)) {
            return;
        }
        ArrayList<TIntentWap> intentWapList = new ArrayList<>();
        intentWapList.add(new TIntentWap(IntentUtils.getPickIntentWithDocuments(),
            isCrop ? TConstant.RC_PICK_PICTURE_FROM_DOCUMENTS_CROP : TConstant.RC_PICK_PICTURE_FROM_DOCUMENTS_ORIGINAL));
        intentWapList.add(new TIntentWap(IntentUtils.getPickIntentWithGallery(),
            isCrop ? TConstant.RC_PICK_PICTURE_FROM_GALLERY_CROP : TConstant.RC_PICK_PICTURE_FROM_GALLERY_ORIGINAL));
        try {
            TUtils.sendIntentBySafely(contextWrap, intentWapList, defaultIndex, isCrop);
        } catch (TException e) {
            takeResult(TResult.of(TImage.of("", fromType)), e.getDetailMessage());
            e.printStackTrace();
        }
    }

    @Override
    public void onPickFromGalleryWithCrop(Uri outPutUri, CropOptions options) {
        this.cropOptions = options;
        this.outPutUri = outPutUri;
        selectPicture(1, true);
    }

    @Override
    public void onPickFromDocumentsWithCrop(Uri outPutUri, CropOptions options) {
        this.cropOptions = options;
        this.outPutUri = outPutUri;
        selectPicture(0, true);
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
            if (this.outPutUri == null) {
                failMissingImage();
                return;
            }
            TUtils.captureBySafely(contextWrap,
                new TIntentWap(IntentUtils.getCaptureIntent(this.outPutUri), TConstant.RC_PICK_PICTURE_FROM_CAPTURE));
        } catch (IllegalArgumentException e) {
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
