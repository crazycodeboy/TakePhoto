package org.devio.takephoto.model;

import android.app.Activity;
import android.net.Uri;

import org.devio.takephoto.uitl.TImageFiles;
import org.devio.takephoto.uitl.TUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Author: JPH
 * Date: 2016/8/11 17:01
 */
public class MultipleCrop {
    private ArrayList<Uri> uris;
    private ArrayList<Uri> outUris;
    private ArrayList<TImage> tImages;
    private TImage.FromType fromType;
    public boolean hasFailed;//是否有裁切失败的标识

    public static MultipleCrop of(ArrayList<Uri> uris, Activity activity, TImage.FromType fromType) throws TException {
        return new MultipleCrop(uris, activity, fromType);
    }

    public static MultipleCrop of(ArrayList<Uri> uris, ArrayList<Uri> outUris, TImage.FromType fromType) {
        return new MultipleCrop(uris, outUris, fromType);
    }

    private MultipleCrop(ArrayList<Uri> uris, Activity activity, TImage.FromType fromType) throws TException {
        this.uris = uris;
        ArrayList<Uri> outUris = new ArrayList<>();
        for (Uri uri : uris) {
            File target = TImageFiles.getTempFile(activity, uri);
            String name = target.getName();
            if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
                target = new File(target.getParentFile(), name.substring(0, name.lastIndexOf('.')) + ".jpg");
            }
            outUris.add(Uri.fromFile(target));
        }
        this.outUris = outUris;
        this.tImages = TUtils.getTImagesWithUris(outUris, fromType);
        this.fromType = fromType;
    }

    private MultipleCrop(ArrayList<Uri> uris, ArrayList<Uri> outUris, TImage.FromType fromType) {
        this.uris = uris;
        this.outUris = outUris;
        this.tImages = TUtils.getTImagesWithUris(outUris, fromType);
        this.fromType = fromType;
    }

    public ArrayList<Uri> getUris() {
        return uris;
    }

    public void setUris(ArrayList<Uri> uris) {
        this.uris = uris;
    }

    public ArrayList<Uri> getOutUris() {
        return outUris;
    }

    public void setOutUris(ArrayList<Uri> outUris) {
        this.outUris = outUris;
    }

    public ArrayList<TImage> gettImages() {
        return tImages;
    }

    public void settImages(ArrayList<TImage> tImages) {
        this.tImages = tImages;
    }

    /**
     * 为被裁切的图片设置已被裁切的标识
     *
     * @param uri 被裁切的图片
     * @return index 为输出位置，isLast 表示是否停止。未匹配到有效图片时
     *         index 为 -1，isLast 和 hasFailed 均为 true。
     */
    public Map setCropWithUri(Uri uri, boolean cropped) {
        int index = uri == null || outUris == null ? -1 : outUris.indexOf(uri);
        if (index < 0 || tImages == null || index >= tImages.size() || tImages.get(index) == null) {
            index = -1;
            hasFailed = true;
        } else {
            tImages.get(index).setCropped(cropped);
            if (!cropped) hasFailed = true;
        }
        Map<String, Object> result = new HashMap<>();
        result.put("index", index);
        result.put("isLast", index < 0 || index == outUris.size() - 1);
        return result;
    }
}
