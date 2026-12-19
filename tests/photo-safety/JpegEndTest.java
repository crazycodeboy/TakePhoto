package org.devio.takephoto.uitl;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/** Exercise the picker parser without relying on Android decoder tolerance. */
public class JpegEndTest {
    private static byte[] encode(boolean progressive) throws Exception {
        BufferedImage image = new BufferedImage(75, 53, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) image.setRGB(x, y, (x * 85981) ^ (y * 87123));
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(stream);
            ImageWriteParam params = writer.getDefaultWriteParam();
            if (progressive) params.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            writer.write(null, new IIOImage(image, null, null), params);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        for (boolean progressive : new boolean[]{false, true}) {
            byte[] jpeg = encode(progressive);
            for (int size : new int[]{1, 2, 7, 16384}) {
                JpegEnd parser = new JpegEnd();
                for (int i = 0; i < jpeg.length - 1; i += size) {
                    byte[] chunk = Arrays.copyOfRange(jpeg, i, Math.min(i + size, jpeg.length - 1));
                    parser.accept(chunk, chunk.length);
                    if (parser.complete()) throw new AssertionError("Truncated JPEG accepted");
                }
                parser.accept(new byte[]{(byte) 0xd9, 1, 2, 3}, 4);
                if (!parser.complete()) throw new AssertionError("Rejected valid JPEG");
            }
        }
        System.out.println("PASS JPEG framing: baseline and progressive, four chunk sizes, split EOI and trailer");
    }
}
