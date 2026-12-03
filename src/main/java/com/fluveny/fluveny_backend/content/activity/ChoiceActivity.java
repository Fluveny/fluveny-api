package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonTypeName;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.Objects;

/**
 * Escolha completa ({@code activities/choice.schema.json}, FR-18), com o gabarito e a justificativa
 * de cada item. O {@code variant} (história 3.1) diz como o App a mostra; ausente vale {@link
 * #VARIANT_VOCAB}.
 */
@JsonTypeName(ChoiceActivity.TYPE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(name = "ChoiceActivity")
public record ChoiceActivity(
        @Schema(requiredMode = RequiredMode.REQUIRED) String activityKey,
        @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = TYPE) String type,
        @Schema(
                        allowableValues = {
                            VARIANT_VOCAB,
                            VARIANT_QA,
                            VARIANT_TRUE_FALSE,
                            VARIANT_GUESS_WHO
                        })
                String variant,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
        ContentText prompt,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<ChoiceItem> items,
        @Schema(requiredMode = RequiredMode.REQUIRED) Integer xp)
        implements Activity {

    public ChoiceActivity {
        Objects.requireNonNull(activityKey, "activityKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(xp, "xp");
    }

    /** Slug do Tipo: o discriminador {@code type} do schema. */
    public static final String TYPE = "choice";

    /** Vocab Mode (história 1.11): o padrão quando o {@code variant} falta. */
    public static final String VARIANT_VOCAB = "vocab";

    /** Q&A (história 3.1). */
    public static final String VARIANT_QA = "qa";

    /** Verdadeiro ou Falso (história 3.1): opções {@code true} e {@code false}, nessa ordem. */
    public static final String VARIANT_TRUE_FALSE = "truefalse";

    /** Guess Who (história 3.1): toda opção tem imagem. */
    public static final String VARIANT_GUESS_WHO = "guesswho";

    /**
     * A entrada de {@code GET /api/v1/meta} que a publicação confere além de {@code choice} quando
     * um item tem {@code personalized} (história 3.8): o App que não a conhece não quebra, porque a
     * correção vem da API, mas a Escolha pelo gosto só faz sentido no App que mostra o Swipe.
     */
    public static final String PERSONALIZED_SUPPORT_TYPE = TYPE + ":personalized";

    /**
     * A entrada de {@code GET /api/v1/meta} que a publicação confere além de {@code choice} para o
     * {@code variant} (decisão de 30/11 da história 3.1): {@code choice:truefalse} e {@code
     * choice:guesswho}. {@code vocab}, {@code qa} e a falta de {@code variant} dependem só de
     * {@code choice}, porque o App 0.1.0 já os renderiza; para eles, {@code null}.
     */
    public static String variantSupportType(String variant) {
        return (VARIANT_TRUE_FALSE.equals(variant) || VARIANT_GUESS_WHO.equals(variant))
                ? TYPE + ":" + variant
                : null;
    }
}
