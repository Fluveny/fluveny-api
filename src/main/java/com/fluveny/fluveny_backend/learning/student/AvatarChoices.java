package com.fluveny.fluveny_backend.learning.student;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * As escolhas do Aluno num Avatar (história 3.2, FR-21): o {@code value} da opção escolhida em cada
 * feature. Corpo fechado: campo desconhecido dá {@code 400}.
 *
 * @param versionId a Versão de Unidade exibida
 * @param activityKey o Avatar
 * @param skinTone o tom de pele escolhido, se a Atividade tem a feature
 * @param height a altura escolhida, se a Atividade tem a feature
 * @param hair o cabelo escolhido, se a Atividade tem a feature
 * @param eyes os olhos escolhidos, se a Atividade tem a feature
 */
@Schema(name = "AvatarChoices", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record AvatarChoices(
        @Schema(requiredMode = RequiredMode.REQUIRED, pattern = "^sha256:[0-9a-f]{64}$")
                @NotNull
                @Pattern(regexp = "^sha256:[0-9a-f]{64}$")
                String versionId,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        pattern = "^[a-z0-9]+(-[a-z0-9]+)*$",
                        maxLength = 200)
                @NotNull
                @Size(max = 200)
                @Pattern(regexp = "^[a-z0-9]+(-[a-z0-9]+)*$")
                String activityKey,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        pattern = "^[a-z]+( [a-z]+)*$",
                        maxLength = 30)
                @Size(max = 30)
                @Pattern(regexp = "^[a-z]+( [a-z]+)*$")
                String skinTone,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        pattern = "^[a-z]+( [a-z]+)*$",
                        maxLength = 30)
                @Size(max = 30)
                @Pattern(regexp = "^[a-z]+( [a-z]+)*$")
                String height,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        pattern = "^[a-z]+( [a-z]+)*$",
                        maxLength = 30)
                @Size(max = 30)
                @Pattern(regexp = "^[a-z]+( [a-z]+)*$")
                String hair,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        pattern = "^[a-z]+( [a-z]+)*$",
                        maxLength = 30)
                @Size(max = 30)
                @Pattern(regexp = "^[a-z]+( [a-z]+)*$")
                String eyes) {

    /** Campo desconhecido: a leitura falha, e a rota responde {@code 400 VALIDATION_FAILED}. */
    @JsonAnySetter
    void rejectUnknown(String field, Object value) {
        throw new IllegalArgumentException("Campo desconhecido.");
    }

    /** Sem as escolhas. */
    @Override
    public String toString() {
        return "AvatarChoices[versionId="
                + this.versionId
                + ", activityKey="
                + this.activityKey
                + "]";
    }
}
