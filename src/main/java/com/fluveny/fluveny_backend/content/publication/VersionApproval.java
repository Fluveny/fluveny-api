package com.fluveny.fluveny_backend.content.publication;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;

/**
 * O registro de aprovação de uma {@link UnitVersion} (AD-4, história 8.9): gravado uma vez, só
 * quando a versão ainda não tem, e nunca reescrito. Fica fora do JSON canônico, então o hash da
 * versão não muda. Na produção, é a cópia do registro da homologação.
 *
 * @param approvedBy quem aprovou (a conta Aprovadora de conteúdo da homologação)
 * @param approvedAt quando
 */
@Schema(name = "VersionApproval")
public record VersionApproval(
        @Schema(requiredMode = RequiredMode.REQUIRED) VersionActor approvedBy,
        @Schema(requiredMode = RequiredMode.REQUIRED) Instant approvedAt) {}
