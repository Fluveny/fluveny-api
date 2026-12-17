package com.fluveny.fluveny_backend.learning.student;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;

/**
 * Um Badge do catálogo com o estado do Aluno (história 3.15, AD-9): ganho, com a data, ou por
 * ganhar. Texto em inglês: o do catálogo publicado; o de um Badge ganho que saiu do catálogo é o
 * copiado na concessão.
 *
 * @param mediaKey a arte: no App ({@code bundled}) ou em {@code media} ({@code remote}, história
 *     8.6)
 * @param criteria o critério, como o Aluno lê (o App anuncia "Locked: <critério>" no não ganho)
 * @param earned se o Aluno já ganhou
 * @param earnedAt quando foi concedido; ausente se não ganho
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "BadgeCatalogEntry")
public record BadgeCatalogEntry(
        @Schema(requiredMode = RequiredMode.REQUIRED) String badgeKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String mediaKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String criteria,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean earned,
        Instant earnedAt) {}
