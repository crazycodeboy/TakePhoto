package org.devio.simple;

import android.net.Uri;
import android.view.View;
import android.widget.EditText;
import android.widget.RadioGroup;

import org.devio.takephoto.app.TakePhoto;
import org.devio.takephoto.compress.CompressConfig;
import org.devio.takephoto.model.CropOptions;
import org.devio.takephoto.model.LubanOptions;
import org.devio.takephoto.model.TakePhotoOptions;

import java.io.File;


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
 * Author: crazycodeboy
 * Date: 2016/9/21 0007 20:10
 * Version:4.0.0
 * 技术博文：http://www.devio.org
 * GitHub:https://github.com/crazycodeboy
 * Email:crazycodeboy@gmail.com
 */
public class CustomHelper {
    private View rootView;
    private RadioGroup rgCrop, rgCompress, rgFrom, rgCropSize, rgCropTool, rgShowProgressBar, rgCompressTool, rgCorrectTool,
        rgRawFile;
    private EditText etCropHeight, etCropWidth, etLimit, etSize, etHeightPx, etWidthPx;

    public static CustomHelper of(View rootView) {
        return new CustomHelper(rootView);
    }

    private CustomHelper(View rootView) {
        this.rootView = rootView;
        init();
    }

    private void init() {
        rgCrop = (RadioGroup) rootView.findViewById(R.id.rgCrop);
        rgCompress = (RadioGroup) rootView.findViewById(R.id.rgCompress);
        rgCompressTool = (RadioGroup) rootView.findViewById(R.id.rgCompressTool);
        rgCropSize = (RadioGroup) rootView.findViewById(R.id.rgCropSize);
        rgFrom = (RadioGroup) rootView.findViewById(R.id.rgFrom);
        rgRawFile = (RadioGroup) rootView.findViewById(R.id.rgRawFile);
        rgCorrectTool = (RadioGroup) rootView.findViewById(R.id.rgCorrectTool);
        rgShowProgressBar = (RadioGroup) rootView.findViewById(R.id.rgShowProgressBar);
        rgCropTool = (RadioGroup) rootView.findViewById(R.id.rgCropTool);
        etCropHeight = (EditText) rootView.findViewById(R.id.etCropHeight);
        etCropWidth = (EditText) rootView.findViewById(R.id.etCropWidth);
        etLimit = (EditText) rootView.findViewById(R.id.etLimit);
        etSize = (EditText) rootView.findViewById(R.id.etSize);
        etHeightPx = (EditText) rootView.findViewById(R.id.etHeightPx);
        etWidthPx = (EditText) rootView.findViewById(R.id.etWidthPx);



    }

    public void onClick(View view, TakePhoto takePhoto) {
        try {
            dispatch(view, takePhoto);
        } catch (NumberFormatException invalid) {
            android.widget.Toast.makeText(view.getContext(), "请输入有效的正整数", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private static int positive(EditText input) {
        int value = Integer.parseInt(input.getText().toString().trim());
        if (value <= 0) throw new NumberFormatException();
        return value;
    }

    private void dispatch(View view, TakePhoto takePhoto) {
        File dir = new File(view.getContext().getCacheDir(), "takephoto_cache");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            android.widget.Toast.makeText(view.getContext(), "无法创建照片缓存", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        File file = new File(dir, "takephoto-" + java.util.UUID.randomUUID() + ".jpg");
        Uri imageUri = Uri.fromFile(file);

        configCompress(takePhoto);
        configTakePhotoOption(takePhoto);
        CropOptions crop = getCropOptions();
        if (view.getId() == R.id.btnPickBySelect) {
            int limit = positive(etLimit);
            if (limit > 1) {
                if (crop != null) takePhoto.onPickMultipleWithCrop(limit, crop);
                else takePhoto.onPickMultiple(limit);
            } else if (rgFrom.getCheckedRadioButtonId() == R.id.rbFile) {
                if (crop != null) takePhoto.onPickFromDocumentsWithCrop(imageUri, crop);
                else takePhoto.onPickFromDocuments();
            } else {
                if (crop != null) takePhoto.onPickFromGalleryWithCrop(imageUri, crop);
                else takePhoto.onPickFromGallery();
            }
        } else if (view.getId() == R.id.btnPickByTake) {
            if (crop != null) takePhoto.onPickFromCaptureWithCrop(imageUri, crop);
            else takePhoto.onPickFromCapture(imageUri);
        }
    }

    private void configTakePhotoOption(TakePhoto takePhoto) {
        TakePhotoOptions.Builder builder = new TakePhotoOptions.Builder();
        if (rgCorrectTool.getCheckedRadioButtonId() == R.id.rbCorrectYes) {
            builder.setCorrectImage(true);
        }
        takePhoto.setTakePhotoOptions(builder.create());

    }

    private void configCompress(TakePhoto takePhoto) {
        if (rgCompress.getCheckedRadioButtonId() != R.id.rbCompressYes) {
            takePhoto.onEnableCompress(null, false);
            return;
        }
        int maxSize = positive(etSize);
        int width = positive(etWidthPx);
        int height = positive(etHeightPx);
        boolean showProgressBar = rgShowProgressBar.getCheckedRadioButtonId() == R.id.rbShowYes ? true : false;
        boolean enableRawFile = rgRawFile.getCheckedRadioButtonId() == R.id.rbRawYes ? true : false;
        CompressConfig config;
        if (rgCompressTool.getCheckedRadioButtonId() == R.id.rbCompressWithOwn) {
            config = new CompressConfig.Builder().setMaxSize(maxSize)
                .setMaxPixel(width >= height ? width : height)
                .enableReserveRaw(enableRawFile)
                .create();
        } else {
            LubanOptions option = new LubanOptions.Builder().setMaxHeight(height).setMaxWidth(width).setMaxSize(maxSize).create();
            config = CompressConfig.ofLuban(option);
            config.enableReserveRaw(enableRawFile);
        }
        takePhoto.onEnableCompress(config, showProgressBar);


    }

    private CropOptions getCropOptions() {
        if (rgCrop.getCheckedRadioButtonId() != R.id.rbCropYes) {
            return null;
        }
        int height = positive(etCropHeight);
        int width = positive(etCropWidth);
        boolean withWonCrop = rgCropTool.getCheckedRadioButtonId() == R.id.rbCropOwn ? true : false;

        CropOptions.Builder builder = new CropOptions.Builder();

        if (rgCropSize.getCheckedRadioButtonId() == R.id.rbAspect) {
            builder.setAspectX(width).setAspectY(height);
        } else {
            builder.setOutputX(width).setOutputY(height);
        }
        builder.setWithOwnCrop(withWonCrop);
        return builder.create();
    }

}
