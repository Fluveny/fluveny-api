package com.fluveny.fluveny_backend.learning.student;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * Os Badges do Aluno (histórias 3.9 e 3.15).
 *
 * @param badges os ganhos, pela ordem da concessão, como foram concedidos (história 3.9)
 * @param catalog o catálogo das Unidades publicadas, pela ordem das Unidades e do catálogo, com o
 *     estado de cada Badge (ganho, com data, ou por ganhar); no fim, os ganhos que saíram do
 *     catálogo (história 3.15)
 */
@Schema(name = "StudentBadges")
public record StudentBadges(
        @Schema(requiredMode = RequiredMode.REQUIRED) List<StudentBadge> badges,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<BadgeCatalogEntry> catalog) {

    public StudentBadges {
        badges = List.copyOf(badges);
        catalog = List.copyOf(catalog);
    }
}
