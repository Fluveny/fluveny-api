package com.fluveny.fluveny_backend.content;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Uma imagem enviada pelo Painel ({@code source: remote}, história 8.6), como o aluno a recebe: só
 * a URL. As imagens {@code bundled} não aparecem; o App as resolve pelo registro local.
 *
 * @param url a URL absoluta e imutável no bucket
 */
@Schema(name = "RemoteMediaStudentView")
public record RemoteMedia(@Schema(requiredMode = RequiredMode.REQUIRED) String url) {

    /**
     * A entrada de {@code GET /api/v1/meta} da imagem {@code remote}: a publicação recusa uma
     * versão que a usa enquanto o {@code sinceAppVersion} dela passa do App mínimo.
     */
    public static final String SUPPORT_TYPE = "media:remote";

    public RemoteMedia {
        Objects.requireNonNull(url, "url");
    }

    /**
     * As entradas de {@code catalog} cujas chaves estão em {@code mediaKeys}, em ordem de chave;
     * chave fora do catálogo (imagem {@code bundled} ou ausente) fica de fora.
     */
    public static Map<String, RemoteMedia> pick(
            Collection<String> mediaKeys, Map<String, RemoteMedia> catalog) {
        Map<String, RemoteMedia> picked = new TreeMap<>();
        for (String mediaKey : mediaKeys) {
            RemoteMedia media = (mediaKey == null) ? null : catalog.get(mediaKey);
            if (media != null) {
                picked.put(mediaKey, media);
            }
        }
        return picked;
    }
}
