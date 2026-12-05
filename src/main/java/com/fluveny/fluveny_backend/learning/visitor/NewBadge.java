package com.fluveny.fluveny_backend.learning.visitor;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * Um Badge que a gravação desta resposta concedeu ao Aluno (história 3.15, AD-9), ou que o
 * Visitante ganharia com a conta (história 3.16): nome, arte e critério do catálogo, em inglês. O
 * aviso "New badge!" do App sai daqui (história 3.16).
 *
 * @param mediaKey a arte, que vem no App
 * @param criteria o critério, como o Aluno lê
 */
@Schema(name = "NewBadge")
public record NewBadge(
        @Schema(requiredMode = RequiredMode.REQUIRED) String badgeKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String mediaKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String criteria) {}
