package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Visão do aluno da Fala: a {@link SpeechActivity} sem as alternativas aceitas. O App escolhe a
 * frase exibida entre as personalizadas e o {@code target}, pela mesma regra do corretor.
 */
@JsonTypeName(SpeechActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "SpeechActivityStudentView")
public record SpeechActivityStudentView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = SpeechActivity.TYPE)
                String type,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText prompt,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description =
                                "A frase-alvo genérica, exibida quando nenhuma personalizada se"
                                        + " aplica ao aluno.")
                ContentText target,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 10,
                        arraySchema =
                                @Schema(
                                        description =
                                                "As frases montadas com as escolhas do aluno; vale"
                                                        + " a primeira que se aplica."))
                List<SpeechPersonalized> personalized,
        @Schema(
                        description = "Quem ouve a Fala (ex. receptionist); ausente, Alex ouve.",
                        pattern = SpeechActivity.LISTENER_PATTERN,
                        maxLength = SpeechActivity.MAX_LISTENER_LENGTH)
                String listener,
        @Schema(
                        description = Scene.DESCRIPTION,
                        allowableValues = {Scene.ROOM, Scene.OFFICE, Scene.CAFE, Scene.BOARD})
                String scene,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 6,
                        arraySchema = @Schema(description = "O painel de expressões de apoio."))
                List<ContentText> expressions,
        @Schema(requiredMode = RequiredMode.REQUIRED) Integer xp)
        implements ActivityStudentView {

    public SpeechActivityStudentView {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(prompt, "prompt");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(xp, "xp");
    }
}
