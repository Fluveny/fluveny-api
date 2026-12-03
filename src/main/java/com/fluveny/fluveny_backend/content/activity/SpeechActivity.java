package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Fala completa ({@code activities/speech.schema.json}, FR-16), "It's your turn": o aluno diz a
 * frase-alvo. Tem as alternativas aceitas, que são {@code x-fluveny-secret}. Pular conclui com
 * {@code SKIPPED}. Na história 3.6 ganha as frases personalizadas (a primeira que se aplica ao
 * aluno é a exibida; o {@code target} é a reserva, sem escolhas), quem ouve e o painel de
 * expressões.
 */
@JsonTypeName(SpeechActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "SpeechActivity")
public record SpeechActivity(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = TYPE) String type,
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
                        arraySchema = @Schema(description = "Outras formas aceitas da frase-alvo."))
                List<ContentText> alternatives,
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
                        pattern = LISTENER_PATTERN,
                        maxLength = MAX_LISTENER_LENGTH)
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
        implements Activity {

    public SpeechActivity {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(prompt, "prompt");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(xp, "xp");
    }

    /** Slug do Tipo: o discriminador {@code type} do schema. */
    public static final String TYPE = "speech";

    /**
     * A entrada de {@code GET /api/v1/meta} que a publicação confere além de {@code speech} quando
     * a Fala usa um campo da história 3.6 ({@link #PERSONALIZED_FIELDS}), no molde de {@code
     * choice:<variant>} da 3.1: o App 0.1.0 não renderiza a frase personalizada, o ouvinte nem o
     * painel de expressões.
     */
    public static final String PERSONALIZED_SUPPORT_TYPE = TYPE + ":personalized";

    /** Os campos da história 3.6 que dependem de {@link #PERSONALIZED_SUPPORT_TYPE}. */
    public static final List<String> PERSONALIZED_FIELDS =
            List.of("personalized", "listener", "expressions");

    /** O formato do {@code listener}: substantivo em inglês, em minúsculas. */
    public static final String LISTENER_PATTERN = "^[a-z]+( [a-z]+)*$";

    /** O tamanho máximo do {@code listener}. */
    public static final int MAX_LISTENER_LENGTH = 30;
}
