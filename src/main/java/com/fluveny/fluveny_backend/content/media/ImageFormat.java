package com.fluveny.fluveny_backend.content.media;

import java.util.Arrays;
import java.util.Optional;

/** Os formatos de imagem que o editor aceita (história 8.6). */
public enum ImageFormat {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg");

    private final String extension;

    private final String contentType;

    ImageFormat(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    /** A extensão do objeto no bucket, sem ponto. */
    public String extension() {
        return this.extension;
    }

    public String contentType() {
        return this.contentType;
    }

    /** O formato da extensão do objeto. */
    static Optional<ImageFormat> byExtension(String extension) {
        return Arrays.stream(values()).filter(f -> f.extension.equals(extension)).findFirst();
    }
}
