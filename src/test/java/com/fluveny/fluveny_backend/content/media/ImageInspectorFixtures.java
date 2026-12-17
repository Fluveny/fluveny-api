package com.fluveny.fluveny_backend.content.media;

import java.nio.charset.StandardCharsets;

/** Cabeçalhos WebP mínimos para os testes (o JDK não grava WebP). */
public final class ImageInspectorFixtures {

    private ImageInspectorFixtures() {}

    /** Um WebP sem perda (VP8L) com o cabeçalho de {@code width}×{@code height}. */
    public static byte[] webpLossless(int width, int height) {
        byte[] b = riff("VP8L", 5);
        b[20] = 0x2F;
        long bits = (width - 1) | ((long) (height - 1) << 14);
        b[21] = (byte) bits;
        b[22] = (byte) (bits >> 8);
        b[23] = (byte) (bits >> 16);
        b[24] = (byte) (bits >> 24);
        return b;
    }

    /** Um WebP com perda (VP8) com o cabeçalho de {@code width}×{@code height}. */
    public static byte[] webpLossy(int width, int height) {
        byte[] b = riff("VP8 ", 10);
        b[23] = (byte) 0x9D;
        b[24] = 0x01;
        b[25] = 0x2A;
        b[26] = (byte) width;
        b[27] = (byte) (width >> 8);
        b[28] = (byte) height;
        b[29] = (byte) (height >> 8);
        return b;
    }

    /** Um WebP estendido (VP8X) com o cabeçalho de {@code width}×{@code height}. */
    public static byte[] webpExtended(int width, int height) {
        byte[] b = riff("VP8X", 10);
        int w = width - 1;
        int h = height - 1;
        b[24] = (byte) w;
        b[25] = (byte) (w >> 8);
        b[26] = (byte) (w >> 16);
        b[27] = (byte) h;
        b[28] = (byte) (h >> 8);
        b[29] = (byte) (h >> 16);
        return b;
    }

    private static byte[] riff(String chunk, int payload) {
        byte[] b = new byte[20 + payload];
        put(b, 0, "RIFF");
        int size = b.length - 8;
        b[4] = (byte) size;
        b[5] = (byte) (size >> 8);
        put(b, 8, "WEBP");
        put(b, 12, chunk);
        b[16] = (byte) payload;
        return b;
    }

    private static void put(byte[] b, int at, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, b, at, bytes.length);
    }
}
