package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Item da Escolha: uma pergunta, de 2 a 4 opções (A–D) e uma única correta. {@code
 * correctOptionKey}, {@code justification} e {@code personalized} são {@code x-fluveny-secret}. Na
 * história 3.8, {@code personalized} corrige pelo gosto do aluno: vale a primeira entrada cujo item
 * do Swipe ele marcou I LIKE; sem nenhuma, o {@code correctOptionKey} (a reserva).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "ChoiceItem")
public record ChoiceItem(
        @Schema(requiredMode = RequiredMode.REQUIRED) String itemKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText question,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<ChoiceOption> options,
        @Schema(requiredMode = RequiredMode.REQUIRED) String correctOptionKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText justification,
        @ArraySchema(
                        minItems = 1,
                        maxItems = 10,
                        arraySchema =
                                @Schema(
                                        description =
                                                "A opção certa pelo gosto do aluno; vale a primeira"
                                                        + " entrada aplicável, senão o"
                                                        + " correctOptionKey."))
                List<ChoicePersonalized> personalized) {

    public ChoiceItem {
        Objects.requireNonNull(itemKey, "itemKey");
        Objects.requireNonNull(question, "question");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(correctOptionKey, "correctOptionKey");
        Objects.requireNonNull(justification, "justification");
    }
}
