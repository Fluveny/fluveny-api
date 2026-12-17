package com.fluveny.fluveny_backend.learning.visitor;

import com.fluveny.fluveny_backend.content.RemoteMedia;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Map;

/**
 * Um Badge que a gravação desta resposta concedeu ao Aluno (história 3.15, AD-9), ou que o
 * Visitante ganharia com a conta (história 3.16): nome, arte e critério do catálogo, em inglês. O
 * aviso "New badge!" do App sai daqui (história 3.16).
 *
 * @param mediaKey a arte, que vem no App
 * @param criteria o critério, como o Aluno lê
 * @param media a arte enviada pelo Painel ({@code source: remote}, história 8.6), por {@code
 *     mediaKey}; vazio quando ela vem no App
 */
@Schema(name = "NewBadge")
public record NewBadge(
        @Schema(requiredMode = RequiredMode.REQUIRED) String badgeKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String unitKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String mediaKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) String criteria,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description =
                                "A arte enviada pelo Painel (source remote), por mediaKey, com a"
                                        + " URL; vazio quando a arte vem no App (bundled).")
                Map<String, RemoteMedia> media) {

    public NewBadge {
        media = Map.copyOf(media);
    }
}
