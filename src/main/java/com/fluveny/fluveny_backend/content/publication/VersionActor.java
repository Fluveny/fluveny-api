package com.fluveny.fluveny_backend.content.publication;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * Quem gerou ou aprovou uma versão (história 8.9): o id e o nome da conta da equipe no momento,
 * guardados como texto na {@link UnitVersion}, não como referência a {@code users} (o módulo {@code
 * content} não chama {@code account}, e a aprovação viaja da homologação para a produção).
 *
 * @param id o id da conta no ambiente em que gravou
 * @param name o nome da conta naquele momento; nulo se ela não tinha
 */
@Schema(name = "VersionActor")
public record VersionActor(
        @Schema(requiredMode = RequiredMode.REQUIRED) String id,
        @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String name) {

    /** Sem o nome. */
    @Override
    public String toString() {
        return "VersionActor[id=" + this.id + "]";
    }
}
