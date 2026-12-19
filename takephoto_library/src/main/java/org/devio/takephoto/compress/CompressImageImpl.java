package org.devio.takephoto.compress;

import android.content.Context;
import android.text.TextUtils;

import org.devio.takephoto.model.TImage;

import java.io.File;
import java.util.ArrayList;

/**
 * 压缩照片
 * <p>
 * Date: 2016/9/21 0007 20:10
 * Version:3.0.0
 * 技术博文：http://www.devio.org
 * GitHub:https://github.com/crazycodeboy
 * Email:crazycodeboy@gmail.com
 */
public class CompressImageImpl implements CompressImage {
    private final CompressImageUtil compressImageUtil;
    private final ArrayList<TImage> images;
    private final CompressImage.CompressListener listener;

    public static CompressImage of(Context context, CompressConfig config, ArrayList<TImage> images,
        CompressImage.CompressListener listener) {
        if (config.getLubanOptions() != null) {
            return new CompressWithLuBan(context, config, images, listener);
        } else {
            return new CompressImageImpl(context, config, images, listener);
        }
    }

    private CompressImageImpl(Context context, CompressConfig config, ArrayList<TImage> images, CompressImage.CompressListener listener) {
        compressImageUtil = new CompressImageUtil(context.getApplicationContext(), config);
        this.images = images == null ? null : new ArrayList<>(images);
        this.listener = listener;
    }

    @Override
    public void compress() {
        if (images == null || images.isEmpty()) {
            listener.onCompressFailed(images, "No images to compress");
            return;
        }
        if (new java.util.HashSet<>(images).size() != images.size()) {
            listener.onCompressFailed(images, "Duplicate image object");
            return;
        }
        compressNext(new ArrayList<>());
    }

    // Keep new paths private until the whole batch succeeds. A caller may already
    // have a valid compressPath from a previous run, which we must never delete.
    private void compressNext(ArrayList<File> outputs) {
        if (outputs.size() == images.size()) {
            for (int i = 0; i < images.size(); i++) {
                images.get(i).setCompressPath(outputs.get(i).getPath());
                images.get(i).setCompressed(true);
            }
            listener.onCompressSuccess(images);
            return;
        }
        TImage image = images.get(outputs.size());
        if (image == null || TextUtils.isEmpty(image.getOriginalPath()) || !new File(image.getOriginalPath()).isFile()) {
            fail(outputs, "Missing image");
            return;
        }
        compressImageUtil.compress(image.getOriginalPath(), new CompressImageUtil.CompressListener() {
            @Override public void onCompressSuccess(String path) {
                outputs.add(new File(path));
                compressNext(outputs);
            }

            @Override public void onCompressFailed(String path, String message) {
                fail(outputs, message);
            }
        });
    }

    private void fail(ArrayList<File> outputs, String message) {
        for (File output : outputs) output.delete();
        outputs.clear();
        listener.onCompressFailed(images, message);
    }
}
