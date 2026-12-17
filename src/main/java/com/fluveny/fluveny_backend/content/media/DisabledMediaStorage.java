package com.fluveny.fluveny_backend.content.media;

/** Sem destino ({@code FLUVENY_MEDIA_STORAGE} ausente ou {@code disabled}): nada é gravado. */
final class DisabledMediaStorage implements MediaStorage {

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public void put(String objectKey, byte[] bytes, String contentType) {
        throw new IllegalStateException("Sem destino de mídia configurado.");
    }

    @Override
    public String url(String objectKey) {
        throw new IllegalStateException("Sem destino de mídia configurado.");
    }
}
