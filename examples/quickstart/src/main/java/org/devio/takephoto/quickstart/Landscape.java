package org.devio.takephoto.quickstart;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Random;

/** A repeatable input for a fresh emulator with no photos or network connection. */
final class Landscape {
    static File draw(File directory, boolean transparent) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(1800, 1080, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(3, 3);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gradient(canvas, paint, 0, 226, 0xff76bdc4, 0xffffdfad);
        paint.setColor(0xfffff0ad);
        canvas.drawCircle(403, 119, 56, paint);

        ridge(canvas, paint, 0xff87ab9f, 0, 139, 92, 86, 143, 143, 250, 74,
                275, 92, 289, 88, 397, 180, 468, 124, 525, 157, 600, 95);
        ridge(canvas, paint, 0xff49868a, 0, 160, 85, 140, 174, 166, 219, 146,
                314, 190, 382, 169, 450, 180, 600, 123);
        ridge(canvas, paint, 0xff216268, 0, 118, 95, 151, 116, 145, 200, 190,
                315, 216, 351, 209, 401, 218, 600, 161);
        gradient(canvas, paint, 220, 360, 0xfff6d9a6, 0xff3f9195);
        Random random = new Random(42);
        for (int i = 0; i < 140; i++) {
            int x = random.nextInt(600);
            int y = 222 + random.nextInt(138);
            paint.setColor(Math.abs(x - 403) < 45 ? 0x99fff1c2 : 0x4880bdb2);
            canvas.drawRect(x, y, x + 5 + random.nextInt(33), y + 1, paint);
        }
        ridge(canvas, paint, 0xff11454a, 0, 184, 184, 239, 261, 251, 0, 260);
        ridge(canvas, paint, 0xff123e43, 370, 360, 600, 258, 600, 360);
        for (int x = 0; x < 193; x += 6) {
            int height = (210 - x) * (4 + random.nextInt(9)) / 16;
            int y = 200 + x / 4;
            for (int tier = 0; tier < 3; tier++) {
                int top = y - height + tier * height / 5;
                int width = height / 10 + tier * 2;
                ridge(canvas, paint, 0xff11454a, x, top, x + width, top + height / 2,
                        x, top + height, x - width, top + height / 2);
            }
        }
        paint.setColor(0xff143f41);
        paint.setStrokeWidth(2);
        for (int i = 0; i < 3; i++) {
            int x = 296 + 20 * i;
            int y = i == 1 ? 58 : 66 + i * 3;
            canvas.drawLine(x - 6, y - 3, x, y, paint);
            canvas.drawLine(x, y, x + 6, y - 4, paint);
        }

        if (transparent) {
            // Generate an avatar from the same scene. Its transparent corners
            // and translucent ring make accidental JPEG conversion visible.
            Bitmap badge = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888);
            Canvas overlay = new Canvas(badge);
            Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            brush.setColor(0x80006856);
            overlay.drawCircle(240, 240, 239, brush);
            brush.setShader(new android.graphics.BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.setScale(0.4f, 0.4f);
            matrix.postTranslate(-180, 24);
            brush.getShader().setLocalMatrix(matrix);
            brush.setAlpha(255);
            overlay.drawCircle(240, 240, 215, brush);
            bitmap.recycle();
            bitmap = badge;
        }
        File file = File.createTempFile("landscape-", ".png", directory);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new IOException();
        } finally {
            bitmap.recycle();
        }
        return file;
    }

    private static void gradient(Canvas canvas, Paint paint, int y, int end, int from, int to) {
        paint.setShader(new LinearGradient(0, y, 0, end, from, to, Shader.TileMode.CLAMP));
        canvas.drawRect(0, y, 600, end, paint);
        paint.setShader(null);
    }

    private static void ridge(Canvas canvas, Paint paint, int color, int... points) {
        Path path = new Path();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        if (points[0] == 0 && points[points.length - 2] == 600) {
            path.lineTo(600, 220);
            path.lineTo(0, 220);
        }
        path.close();
        paint.setColor(color);
        canvas.drawPath(path, paint);
    }
}
