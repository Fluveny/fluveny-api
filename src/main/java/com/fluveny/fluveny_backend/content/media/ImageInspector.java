package com.fluveny.fluveny_backend.content.media;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Lê o tipo e as dimensões de uma imagem pelo conteúdo (história 8.6): a assinatura e o cabeçalho,
 * nunca a extensão nem o {@code Content-Type} enviados. Só PNG e JPEG; o resto, inclusive GIF, WebP
 * e arquivo truncado, fica vazio. O cabeçalho só barra o lado fora da faixa antes de decodificar:
 * {@link #decode} lê a imagem inteira e {@link #encode} a grava de novo, sem metadados (EXIF, GPS)
 * nem animação (só o primeiro quadro de um APNG).
 */
public final class ImageInspector {

    /**
     * O tipo e as dimensões, em pixels.
     *
     * @param format o formato lido da assinatura
     */
    public record ImageInfo(ImageFormat format, int width, int height) {}

    private ImageInspector() {}

    /**
     * O tipo e as dimensões do cabeçalho, ou vazio se não é PNG nem JPEG legível. Um lado 0 vem
     * como 0, para a recusa ser pela dimensão, não pelo tipo.
     */
    public static Optional<ImageInfo> inspect(byte[] bytes) {
        if (bytes == null) {
            return Optional.empty();
        }
        try {
            if (isPng(bytes)) {
                return png(bytes);
            }
            if (isJpeg(bytes)) {
                return jpeg(bytes);
            }
        } catch (IndexOutOfBoundsException ex) {
            // Cabeçalho truncado: não é uma imagem legível.
        }
        return Optional.empty();
    }

    /** A qualidade do JPEG regravado. */
    static final float JPEG_QUALITY = 0.9f;

    /**
     * A imagem inteira, decodificada, ou vazio se o corpo não decodifica (cabeçalho válido com
     * corpo corrompido, por exemplo). Num APNG, só o quadro padrão.
     */
    public static Optional<BufferedImage> decode(byte[] bytes) {
        if (bytes == null) {
            return Optional.empty();
        }
        try {
            // O ImageIO.read fecha o stream.
            return Optional.ofNullable(
                    ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))));
        } catch (IOException | RuntimeException ex) {
            return Optional.empty();
        }
    }

    /**
     * A imagem regravada no formato, sem metadados: PNG como PNG; JPEG como JPEG em RGB, com
     * qualidade {@value #JPEG_QUALITY}.
     */
    public static byte[] encode(BufferedImage image, ImageFormat format) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            if (format == ImageFormat.PNG) {
                if (!ImageIO.write(image, "png", out)) {
                    throw new IllegalStateException("Sem escritor de PNG.");
                }
            } else {
                BufferedImage rgb =
                        new BufferedImage(
                                image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = rgb.createGraphics();
                try {
                    graphics.drawImage(image, 0, 0, Color.WHITE, null);
                } finally {
                    graphics.dispose();
                }
                ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
                try {
                    ImageWriteParam param = writer.getDefaultWriteParam();
                    param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    param.setCompressionQuality(JPEG_QUALITY);
                    writer.setOutput(out);
                    writer.write(null, new IIOImage(rgb, null, null), param);
                } finally {
                    writer.dispose();
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Não foi possível regravar a imagem.", ex);
        }
        return bytes.toByteArray();
    }

    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'
    };

    private static boolean isPng(byte[] b) {
        return startsWith(b, 0, PNG_SIGNATURE);
    }

    /** O primeiro chunk do PNG é o IHDR: largura e altura em 32 bits big-endian. */
    private static Optional<ImageInfo> png(byte[] b) {
        if (!ascii(b, 12, "IHDR")) {
            return Optional.empty();
        }
        return sized(ImageFormat.PNG, be32(b, 16), be32(b, 20));
    }

    private static boolean isJpeg(byte[] b) {
        return b.length >= 3 && u8(b, 0) == 0xFF && u8(b, 1) == 0xD8 && u8(b, 2) == 0xFF;
    }

    /** Percorre os segmentos até um SOF (C0 a CF, menos C4, C8 e CC): altura e largura. */
    private static Optional<ImageInfo> jpeg(byte[] b) {
        int i = 2;
        while (i + 3 < b.length) {
            if (u8(b, i) != 0xFF) {
                return Optional.empty();
            }
            int marker = u8(b, i + 1);
            if (marker == 0xFF) {
                i++;
                continue;
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                i += 2;
                continue;
            }
            if (marker == 0xD9 || marker == 0xDA) {
                return Optional.empty();
            }
            int length = be16(b, i + 2);
            if (length < 2) {
                return Optional.empty();
            }
            if (marker >= 0xC0
                    && marker <= 0xCF
                    && marker != 0xC4
                    && marker != 0xC8
                    && marker != 0xCC) {
                return sized(ImageFormat.JPEG, be16(b, i + 7), be16(b, i + 5));
            }
            i += 2 + length;
        }
        return Optional.empty();
    }

    private static Optional<ImageInfo> sized(ImageFormat format, long width, long height) {
        if (width < 0 || height < 0 || width > Integer.MAX_VALUE || height > Integer.MAX_VALUE) {
            return Optional.empty();
        }
        return Optional.of(new ImageInfo(format, (int) width, (int) height));
    }

    private static boolean startsWith(byte[] b, int at, byte[] prefix) {
        if (b.length < at + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (b[at + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean ascii(byte[] b, int at, String text) {
        byte[] expected = new byte[text.length()];
        for (int i = 0; i < text.length(); i++) {
            expected[i] = (byte) text.charAt(i);
        }
        return startsWith(b, at, expected);
    }

    private static int u8(byte[] b, int at) {
        return b[at] & 0xFF;
    }

    private static int be16(byte[] b, int at) {
        return (u8(b, at) << 8) | u8(b, at + 1);
    }

    private static long be32(byte[] b, int at) {
        return ((long) u8(b, at) << 24)
                | (u8(b, at + 1) << 16)
                | (u8(b, at + 2) << 8)
                | u8(b, at + 3);
    }
}
