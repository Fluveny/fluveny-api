package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.content.RemoteMedia;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Map;

/**
 * Os Badges do Aluno (histórias 3.9 e 3.15).
 *
 * @param badges os ganhos, pela ordem da concessão, como foram concedidos (história 3.9)
 * @param catalog o catálogo das Unidades publicadas, pela ordem das Unidades e do catálogo, com o
 *     estado de cada Badge (ganho, com data, ou por ganhar); no fim, os ganhos que saíram do
 *     catálogo (história 3.15)
 * @param media as artes enviadas pelo Painel ({@code source: remote}, história 8.6) dos Badges de
 *     {@code badges} e {@code catalog}, por {@code mediaKey}, procuradas nas versões da Unidade de
 *     cada Badge, da mais recente para a mais antiga; as que vêm no App não aparecem
 */
@Schema(name = "StudentBadges")
public record StudentBadges(
        @Schema(requiredMode = RequiredMode.REQUIRED) List<StudentBadge> badges,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<BadgeCatalogEntry> catalog,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description =
                                "As artes enviadas pelo Painel (source remote) dos Badges, por"
                                        + " mediaKey, com a URL. As que vêm no App (bundled) não"
                                        + " aparecem.")
                Map<String, RemoteMedia> media) {

    public StudentBadges {
        badges = List.copyOf(badges);
        catalog = List.copyOf(catalog);
        media = Map.copyOf(media);
    }
}
