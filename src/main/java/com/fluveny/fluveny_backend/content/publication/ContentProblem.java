package com.fluveny.fluveny_backend.content.publication;

import com.fluveny.fluveny_backend.content.validation.ContentError;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

/**
 * Um erro da publicação, no membro {@code errors} do problema 422 (história 1.7). Os mesmos campos
 * do relatório da CI ({@code ContentUnitsTest}).
 *
 * @param file o arquivo, relativo a {@code content/} ({@code units/unit-1/stages/s1.json})
 * @param pointer o ponteiro JSON (RFC 6901) dentro do arquivo
 * @param key a chave mais próxima, ou {@code null}
 * @param rule a regra violada ({@code MISSING_ACCEPTED_ANSWER}, {@code UNSUPPORTED_ACTIVITY_TYPE}…)
 * @param message a explicação, em pt-BR
 */
public record ContentProblem(
        @Schema(requiredMode = RequiredMode.REQUIRED) String file,
        @Schema(requiredMode = RequiredMode.REQUIRED) String pointer,
        String key,
        @Schema(requiredMode = RequiredMode.REQUIRED) String rule,
        @Schema(requiredMode = RequiredMode.REQUIRED) String message) {

    public static ContentProblem of(ContentError error) {
        return new ContentProblem(
                error.file(), error.pointer(), error.key(), error.rule().name(), error.message());
    }
}
