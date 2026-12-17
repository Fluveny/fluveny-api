package com.fluveny.fluveny_backend.content.media;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.media.ImageInspector.ImageInfo;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** O tipo e as dimensões pelo conteúdo (história 8.6), nunca pela extensão; só PNG e JPEG. */
class ImageInspectorTest {

    static byte[] image(int width, int height, String format) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, out)).isTrue();
        return out.toByteArray();
    }

    @Test
    void aPngGivesItsSides() throws Exception {
        assertThat(ImageInspector.inspect(image(800, 600, "png")))
                .contains(new ImageInfo(ImageFormat.PNG, 800, 600));
    }

    @Test
    void aJpegGivesItsSides() throws Exception {
        assertThat(ImageInspector.inspect(image(321, 123, "jpg")))
                .contains(new ImageInfo(ImageFormat.JPEG, 321, 123));
    }

    @Test
    void aWebpIsNotAccepted() {
        assertThat(ImageInspector.inspect(ImageInspectorFixtures.webpLossy(640, 480))).isEmpty();
        assertThat(ImageInspector.inspect(ImageInspectorFixtures.webpLossless(300, 2048)))
                .isEmpty();
        assertThat(ImageInspector.inspect(ImageInspectorFixtures.webpExtended(4000, 64))).isEmpty();
    }

    @Test
    void aSideZeroComesAsZeroNotAsAnotherType() throws Exception {
        byte[] png = image(100, 100, "png");
        png[20] = 0;
        png[21] = 0;
        png[22] = 0;
        png[23] = 0;
        assertThat(ImageInspector.inspect(png)).contains(new ImageInfo(ImageFormat.PNG, 100, 0));
    }

    @Test
    void aJpegIsReencodedAsJpegAndAPngAsPng() throws Exception {
        BufferedImage decoded = ImageInspector.decode(image(120, 80, "png")).orElseThrow();
        assertThat(ImageInspector.inspect(ImageInspector.encode(decoded, ImageFormat.PNG)))
                .contains(new ImageInfo(ImageFormat.PNG, 120, 80));
        assertThat(ImageInspector.inspect(ImageInspector.encode(decoded, ImageFormat.JPEG)))
                .contains(new ImageInfo(ImageFormat.JPEG, 120, 80));
        assertThat(ImageInspector.decode("hello".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(ImageInspector.decode(null)).isEmpty();
    }

    @Test
    void aGifTextOrTruncatedFileIsNotAnImage() throws Exception {
        assertThat(ImageInspector.inspect(image(100, 100, "gif"))).isEmpty();
        assertThat(ImageInspector.inspect("hello".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(ImageInspector.inspect(new byte[0])).isEmpty();
        assertThat(ImageInspector.inspect(null)).isEmpty();
        byte[] png = image(800, 600, "png");
        assertThat(ImageInspector.inspect(Arrays.copyOf(png, 18))).isEmpty();
        byte[] jpeg = image(100, 100, "jpg");
        assertThat(ImageInspector.inspect(Arrays.copyOf(jpeg, 30))).isEmpty();
    }

    @Test
    void aBmpIsNotAccepted() throws Exception {
        assertThat(ImageInspector.inspect(image(100, 100, "bmp"))).isEmpty();
    }
}
