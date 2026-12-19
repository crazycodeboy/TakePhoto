package org.devio.takephoto.model;

import java.io.Serializable;

/**
 * Author: crazycodeboy
 * Date: 2016/11/5 0007 20:10
 * Version:4.0.0
 * 技术博文：http://www.devio.org/
 * GitHub:https://github.com/crazycodeboy
 * Email:crazycodeboy@gmail.com
 */
public class TakePhotoOptions implements Serializable {
    /**
     * 保留旧配置字段用于兼容。所有版本均通过系统选择器选图。
     */
    private boolean withOwnGallery;
    /**
     * 按 EXIF 方向纠正拍照和系统选图的 JPEG、PNG，包含镜像。默认关闭，保留原始文件。
     */
    private boolean correctImage;

    private TakePhotoOptions() {
    }

    /** @deprecated All supported devices now use the system picker. */
    @Deprecated
    public boolean isWithOwnGallery() {
        return withOwnGallery;
    }

    /** @deprecated All supported devices now use the system picker. */
    @Deprecated
    public void setWithOwnGallery(boolean withOwnGallery) {
        this.withOwnGallery = withOwnGallery;
    }

    public boolean isCorrectImage() {
        return correctImage;
    }

    public void setCorrectImage(boolean correctImage) {
        this.correctImage = correctImage;
    }

    public static class Builder {
        private TakePhotoOptions options;

        public Builder() {
            this.options = new TakePhotoOptions();
        }

        /** @deprecated All supported devices now use the system picker. */
        @Deprecated
        public Builder setWithOwnGallery(boolean withOwnGallery) {
            options.setWithOwnGallery(withOwnGallery);
            return this;
        }

        public Builder setCorrectImage(boolean isCorrectImage) {
            options.setCorrectImage(isCorrectImage);
            return this;
        }

        public TakePhotoOptions create() {
            return options;
        }
    }
}
