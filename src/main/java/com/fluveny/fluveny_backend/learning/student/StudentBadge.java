package com.fluveny.fluveny_backend.learning.student;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;

/**
 * Um Badge do Aluno (história 3.9, AD-9), como foi concedido: nome, arte e critério copiados do
 * catálogo na concessão, em inglês.
 *
 * @param mediaKey a arte: no App ({@code bundled}) ou em {@code media} ({@code remote}, história
 *     8.6)
 * @param criteria o critério, como o Aluno lê
 * @param earnedAt quando foi concedido
 */
@Schema(name = "StudentBadge")
public record StudentBadge(
        @Schema(requiredMode = RequiredMode.REQUIRED) String badgeKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String mediaKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String criteria,
        @Schema(requiredMode = RequiredMode.REQUIRED) Instant earnedAt) {

    static StudentBadge of(EarnedBadge badge) {
        return new StudentBadge(
                badge.badgeKey(),
                badge.unitKey(),
                badge.name(),
                badge.mediaKey(),
                badge.criteria(),
                badge.earnedAt());
    }
}
