package com.fluveny.fluveny_backend.content.media;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Onde o envio de imagem do rascunho grava (história 8.6). Tudo vem do ambiente ({@code
 * FLUVENY_MEDIA_*}); as chaves do bucket nunca ficam em arquivo.
 *
 * @param storage {@code disabled} (padrão), {@code r2} ou {@code local}
 * @param r2 o bucket {@code [ASSUMPTION: Cloudflare R2]}, só com {@code r2}
 * @param publicBaseUrl a base das URLs gravadas no catálogo, sem barra no fim
 * @param localDir a pasta do {@code local}; vazia, uma pasta {@code fluveny-media} no temporário
 */
@ConfigurationProperties("fluveny.media")
public record MediaProperties(Storage storage, R2 r2, String publicBaseUrl, Path localDir) {

    /** O destino das imagens. */
    public enum Storage {
        /** Sem destino: o envio responde {@code 503 MEDIA_STORAGE_DISABLED}. */
        DISABLED,
        /** O bucket, pela API S3. */
        R2,
        /** Uma pasta da máquina, servida por {@code GET /media-local/**} no perfil local. */
        LOCAL
    }

    /**
     * O bucket pela API S3.
     *
     * @param endpoint {@code https://<conta>.r2.cloudflarestorage.com}
     */
    public record R2(String endpoint, String bucket, String accessKeyId, String secretAccessKey) {}

    public MediaProperties {
        if (storage == null) {
            storage = Storage.DISABLED;
        }
        if (r2 == null) {
            r2 = new R2(null, null, null, null);
        }
        if (localDir == null) {
            localDir = Path.of(System.getProperty("java.io.tmpdir"), "fluveny-media");
        }
    }

    /** A base pública sem barra no fim, ou vazia. */
    String baseUrl() {
        String base = (this.publicBaseUrl == null) ? "" : this.publicBaseUrl.strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }
}
