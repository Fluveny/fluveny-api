package com.fluveny.fluveny_backend.content;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Um catálogo de Badges com cada tipo de regra da AD-9 (história 3.15), para somar ao {@code
 * campus-explorer} da fixture {@code valid}. A arte é a do {@code campus-explorer}, que a fixture
 * já tem; os números são pequenos, para que uma Atividade baste.
 */
public final class BadgeCatalogFixture {

    /** {@code STAGE_COMPLETED} do Estágio 1 da fixture. */
    public static final String STAGE_ONE = "stage-one";

    /** {@code SPEECH_ANSWERED_COUNT} 1. */
    public static final String FIRST_WORDS = "first-words";

    /** {@code FIRST_TRY_CORRECT_COUNT} 1. */
    public static final String SHARP_MIND = "sharp-mind";

    /** {@code STAGE_WITHOUT_FIRST_TRY_ERROR} sem Estágio. */
    public static final String FLAWLESS = "flawless";

    /** {@code EXTRA_HELP_COUNT} 1. */
    public static final String HELP_SEEKER = "help-seeker";

    private BadgeCatalogFixture() {}

    /** Soma os cinco Badges ao catálogo do pacote {@code {unit, stages[], media{}}}. */
    public static ObjectNode withSpineCatalog(ObjectNode bundle) {
        ArrayNode badges = (ArrayNode) bundle.get("unit").get("badges");
        add(badges, STAGE_ONE, "Stage 1", "Finish stage 1.")
                .put("type", "STAGE_COMPLETED")
                .put("stageKey", "s1-meet-alex");
        add(badges, FIRST_WORDS, "First Words", "Answer your first speaking activity.")
                .put("type", "SPEECH_ANSWERED_COUNT")
                .put("n", 1);
        add(badges, SHARP_MIND, "Sharp Mind", "Get an activity right on the first try.")
                .put("type", "FIRST_TRY_CORRECT_COUNT")
                .put("n", 1);
        add(badges, FLAWLESS, "Flawless", "Finish a stage with no mistakes on the first try.")
                .put("type", "STAGE_WITHOUT_FIRST_TRY_ERROR");
        add(badges, HELP_SEEKER, "Help Seeker", "Use Extra Help for the first time.")
                .put("type", "EXTRA_HELP_COUNT")
                .put("n", 1);
        return bundle;
    }

    private static ObjectNode add(ArrayNode badges, String key, String name, String criteria) {
        return badges.addObject()
                .put("badgeKey", key)
                .put("name", name)
                .put("mediaKey", "badge-campus-explorer")
                .put("criteria", criteria)
                .putObject("rule");
    }
}
