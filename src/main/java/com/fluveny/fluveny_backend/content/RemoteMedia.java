package com.fluveny.fluveny_backend.content;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;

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

    /**
     * As entradas {@code remote} de um catálogo de mídia ({@code mediaKey → {kind, source, url?,
     * alt?}}), só com a URL, em ordem de chave; as {@code bundled}, as sem {@code url} e um
     * catálogo que não é objeto ficam de fora.
     */
    public static Map<String, RemoteMedia> remoteEntries(JsonNode catalog) {
        Map<String, RemoteMedia> remote = new TreeMap<>();
        if (catalog != null && catalog.isObject()) {
            for (var entry : catalog.properties()) {
                JsonNode media = entry.getValue();
                if ("remote".equals(media.path("source").asString(null))
                        && media.path("url").isString()) {
                    remote.put(entry.getKey(), new RemoteMedia(media.get("url").asString()));
                }
            }
        }
        return remote;
    }

    /** Todo {@code mediaKey} em qualquer profundidade (opção da Escolha, cartaz da Leitura...). */
    public static void collectMediaKeys(JsonNode node, Set<String> keys) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            node.forEach(child -> collectMediaKeys(child, keys));
        } else if (node.isObject()) {
            for (var property : node.properties()) {
                if ("mediaKey".equals(property.getKey()) && property.getValue().isString()) {
                    keys.add(property.getValue().asString());
                } else {
                    collectMediaKeys(property.getValue(), keys);
                }
            }
        }
    }

    /**
     * As imagens {@code remote} do catálogo que o pacote {@code {unit, stages, media}} usa, como na
     * visão do aluno: os {@code mediaKey} da Unidade e dos Estágios, escolhidos pelo {@link #pick}
     * entre as entradas {@code remote} do {@code media}.
     */
    public static Map<String, RemoteMedia> usedBy(JsonNode bundle) {
        Set<String> keys = new HashSet<>();
        collectMediaKeys(bundle.path("unit"), keys);
        collectMediaKeys(bundle.path("stages"), keys);
        return pick(keys, remoteEntries(bundle.path("media")));
    }
}
