package com.fluveny.fluveny_backend.content.media;

/**
 * O destino das imagens enviadas pelo editor (história 8.6): isola o SDK do bucket. Nunca apaga nem
 * sobrescreve um objeto: uma versão publicada continua apontando para ele.
 */
public interface MediaStorage {

    /** Se há destino; sem ele, o envio responde {@code 503 MEDIA_STORAGE_DISABLED}. */
    boolean enabled();

    /**
     * Grava o objeto com {@code Cache-Control: public, max-age=31536000, immutable}. Se o objeto já
     * existe, não muda nada (a chave leva o sha256 do conteúdo).
     *
     * @param objectKey o caminho no bucket, {@code media/<unitKey>/<mediaKey>-<sha>.<ext>}
     */
    void put(String objectKey, byte[] bytes, String contentType);

    /** A URL pública e absoluta do objeto, a que vai para o catálogo. */
    String url(String objectKey);

    /** O {@code Cache-Control} de todo objeto: o conteúdo de uma chave nunca muda. */
    String CACHE_CONTROL = "public, max-age=31536000, immutable";
}
