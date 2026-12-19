package org.devio.takephoto.uitl;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.File;
import java.util.List;

import com.canhub.cropper.CropImageContract;
import com.canhub.cropper.CropImageContractOptions;
import com.canhub.cropper.CropImageOptions;
import com.canhub.cropper.CropImageView;
import org.devio.takephoto.model.CropOptions;
import org.devio.takephoto.model.TContextWrap;

/**
 * Intent工具类用于生成拍照、
 * 从相册选择照片，裁剪照片所需的Intent
 * Author: JPH
 * Date: 2016/6/7 0007 13:41
 */
public class IntentUtils {

    /**
     * 获取图片多选的Intent
     *
     * @param limit 最多选择图片张数的限制
     */
    public static Intent getPickMultipleIntent(TContextWrap contextWrap, int limit) {
        return SystemPicker.create(contextWrap.getActivity(), Math.max(1, limit), false);
    }

    private static Bitmap.CompressFormat cropFormat(Uri output) {
        return output.getPath().toLowerCase(java.util.Locale.ROOT).endsWith(".png")
            ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
    }

    static Intent getBuiltInCropIntent(Activity activity, Uri input, Uri target, CropOptions options) {
        CropImageOptions crop = new CropImageOptions();
        crop.customOutputUri = target;
        crop.outputCompressFormat = cropFormat(target);
        crop.outputCompressQuality = 95;
        if (options.getAspectX() > 0 && options.getAspectY() > 0) {
            crop.fixAspectRatio = true;
            crop.aspectRatioX = options.getAspectX();
            crop.aspectRatioY = options.getAspectY();
        }
        if (options.getOutputX() > 0 && options.getOutputY() > 0) {
            crop.outputRequestWidth = options.getOutputX();
            crop.outputRequestHeight = options.getOutputY();
            crop.outputRequestSizeOptions = CropImageView.RequestSizeOptions.RESIZE_INSIDE;
        } else if (!crop.fixAspectRatio) {
            crop.fixAspectRatio = true;
            crop.aspectRatioX = crop.aspectRatioY = 1;
        }
        Intent intent = new CropImageContract().createIntent(activity, new CropImageContractOptions(input, crop));
        return intent.putExtra(MediaStore.EXTRA_OUTPUT, target);
    }

    /**
     * 获取裁剪照片的Intent
     *
     * @param targetUri 要裁剪的照片
     * @param outPutUri 裁剪完成的照片
     * @param options   裁剪配置
     * @return
     */
    public static Intent getCropIntentWithOtherApp(Uri targetUri, Uri outPutUri, CropOptions options) {
        Intent intent = new Intent("com.android.camera.action.CROP");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setDataAndType(targetUri, "image/*");
        intent.putExtra("crop", "true");
        if (options.getAspectX() > 0 && options.getAspectY() > 0) {
            intent.putExtra("aspectX", options.getAspectX());
            intent.putExtra("aspectY", options.getAspectY());
        }
        if (options.getOutputX() > 0 && options.getOutputY() > 0) {
            intent.putExtra("outputX", options.getOutputX());
            intent.putExtra("outputY", options.getOutputY());
        }
        intent.putExtra("scale", true);
        intent.putExtra(MediaStore.EXTRA_OUTPUT, outPutUri);
        intent.putExtra("return-data", false);
        intent.putExtra("outputFormat", cropFormat(outPutUri).toString());
        intent.putExtra("noFaceDetection", true); // no face detection
        return intent;
    }

    static boolean grantCropOutput(Activity activity, Intent intent, Uri output) {
        List<ResolveInfo> matches = activity.getPackageManager()
            .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
        // The intent flag is read-only for the input. Grant just one app write access to the stage.
        if (matches.size() != 1 || matches.get(0).activityInfo == null) return false;
        String pkg = matches.get(0).activityInfo.packageName;
        intent.setPackage(pkg);
        activity.grantUriPermission(pkg, output, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        return true;
    }

    static void revokeCropGrant(Activity activity, Uri output) {
        try {
            activity.revokeUriPermission(output, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (IllegalArgumentException | SecurityException ignored) {
            // The provider may have refused the grant itself.
        }
    }

    public static void revokeCropOutput(Activity activity, File stage) {
        if (activity == null || stage == null) return;
        try {
            activity.revokeUriPermission(TUriParse.getUriForFile(activity, stage), Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (IllegalArgumentException | SecurityException ignored) {
            // A failed FileProvider lookup can precede any grant.
        }
    }

    /**
     * 获取拍照的Intent
     *
     * @return
     */
    public static Intent getCaptureIntent(Uri outPutUri) {
        Intent intent = new Intent();
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("capture", outPutUri));
        intent.setAction(MediaStore.ACTION_IMAGE_CAPTURE);//设置Action为拍照
        intent.putExtra(MediaStore.EXTRA_OUTPUT, outPutUri);//将拍取的照片保存到指定URI
        return intent;
    }

    /**
     * 获取选择照片的Intent
     *
     * @return
     */
    public static Intent getPickIntentWithGallery() {
        Intent intent = new Intent();
        intent.setAction(Intent.ACTION_PICK);//Pick an item from the data
        intent.setType("image/*");//从所有图片中进行选择
        return intent;
    }

    /**
     * 获取从文件中选择照片的Intent
     *
     * @return
     */
    public static Intent getPickIntentWithDocuments() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        return intent;
    }
}
