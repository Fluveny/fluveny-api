package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.draft.EditorForm;
import com.fluveny.fluveny_backend.content.validation.ContentSchemas;
import com.fluveny.fluveny_backend.content.validation.ContentSchemas.Resolved;
import com.fluveny.fluveny_backend.content.validation.ContentValidator;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * As anotações {@code x-fluveny-editor} do formulário de Atividade (história 8.4): toda propriedade
 * de conteúdo dos Tipos com formulário ({@link EditorForm#TYPES}), na raiz e em cada {@code $defs}
 * que o conteúdo usa (não o {@code answer} nem os {@code $defs} que ele referencia), tem {@code
 * label} e {@code order}; a ordem não se repete entre irmãos; o {@code widget} e o {@code
 * itemWidget} estão no registro ({@link EditorForm#WIDGETS}); o {@code refersTo} do {@code keyRef}
 * aponta para uma lista de objetos com chave gerada; todo {@code enum} tem {@code enumLabels} com
 * os mesmos valores; o {@code visibleWhen} aponta para um campo com {@code enum} e só usa valores
 * dele, ou pede a presença de um irmão opcional ({@code present}); as referências a item do Swipe
 * ({@code whenLikes}, {@code swipeItemKey}) são {@code swipeItemRef}, com o formato do {@code
 * itemKey} do Swipe; o {@code variableName} e o {@code emoji} só valem nos campos deles; e o {@code
 * exclusive} da raiz (história 8.5) agrupa listas opcionais da Atividade. Desde a história 8.7, as
 * partes da Unidade com formulário ({@link EditorForm#UNIT_PARTS}) seguem as mesmas regras, com o
 * {@code ruleByType} da regra do Badge e o {@code stageRef} do {@code stageKey} das regras.
 */
class EditorAnnotationsTest {

    private static final ContentSchemas SCHEMAS =
            ContentSchemas.load(
                    Path.of(
                            System.getProperty("basedir", System.getProperty("user.dir")),
                            "content",
                            "schema"));

    private static final String E = ContentSchemas.EDITOR;

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** O {@code itemKey} do Swipe: o único campo {@code variableName}, e o formato do gosto. */
    private static final JsonNode SWIPE_ITEM_KEY =
            SCHEMAS.document(typeId("swipe")).at("/$defs/item/properties/itemKey");

    /** O {@code emoji} do bloco dos Cartões: o único campo {@code emoji}. */
    private static final JsonNode CARDS_EMOJI =
            SCHEMAS.document(typeId("cards")).at("/$defs/block/properties/emoji");

    /** Os {@code widget} que não valem como {@code itemWidget}. */
    private static final Set<String> NOT_ITEM_WIDGETS =
            Set.of(
                    "exclusiveGroup",
                    "swipeItemRef",
                    "variableName",
                    "emoji",
                    "ruleByType",
                    "stageRef");

    /** As chaves que a anotação da raiz de um Tipo aceita. */
    private static final Set<String> ROOT_KEYS = Set.of("widget", "exclusive");

    /**
     * Os {@code $defs} que só a Answer usa: o {@code answer} e os que ele referencia, direta ou
     * indiretamente (o {@code answerItem}, o {@code placement} do Venn).
     */
    private static Set<String> answerDefs(JsonNode document) {
        Set<String> defs = new HashSet<>();
        Deque<String> pending = new ArrayDeque<>();
        if (document.path("$defs").has("answer")) {
            pending.add("answer");
        }
        while (!pending.isEmpty()) {
            String name = pending.pop();
            if (defs.add(name)) {
                localRefs(document.path("$defs").path(name), pending);
            }
        }
        return defs;
    }

    private static void localRefs(JsonNode node, Deque<String> out) {
        if (node.isObject()) {
            for (var property : node.properties()) {
                String ref = property.getValue().asString("");
                if (property.getKey().equals("$ref") && ref.startsWith("#/$defs/")) {
                    out.add(ref.substring("#/$defs/".length()));
                } else {
                    localRefs(property.getValue(), out);
                }
            }
        } else if (node.isArray()) {
            node.forEach(child -> localRefs(child, out));
        }
    }

    @Test
    void theEditorTypesAreActivityTypes() {
        assertThat(EditorForm.TYPES)
                .hasSize(14)
                .doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf(SCHEMAS.activityTypes());
    }

    /**
     * A anotação da raiz de um Tipo é só o {@code exclusiveGroup}: cada grupo de {@code exclusive}
     * tem ao menos duas propriedades opcionais da Atividade, e nenhuma está em dois grupos.
     */
    @TestFactory
    List<DynamicTest> theRootAnnotationIsAnExclusiveGroup() {
        return EditorForm.TYPES.stream()
                .map(type ->
                        DynamicTest.dynamicTest(
                                type,
                                () -> {
                                    JsonNode root = SCHEMAS.document(typeId(type));
                                    List<String> errors = new ArrayList<>();
                                    checkRoot(type, typeId(type), root, errors);
                                    assertThat(errors).isEmpty();
                                }))
                .toList();
    }

    /** A Leitura: só uma das três formas por vez, e a assinatura só com o texto corrido. */
    @Test
    void theReadingShowsOneShapeAtATime() {
        JsonNode reading = SCHEMAS.document(typeId("reading"));
        assertThat(reading.path(E).path("widget").asString()).isEqualTo("exclusiveGroup");
        assertThat(reading.path(E).path("exclusive").toString())
                .isEqualTo("[[\"paragraphs\",\"posters\",\"entries\"]]");
        JsonNode visibleWhen = reading.at("/properties/signature").path(E).path("visibleWhen");
        assertThat(visibleWhen.path("field").asString()).isEqualTo("paragraphs");
        assertThat(visibleWhen.path("present").asBoolean(false)).isTrue();
    }

    /** O {@code itemKey} do Swipe é digitado (camelCase), e quem o cita escolhe entre eles. */
    @Test
    void theSwipeItemKeyIsTypedAndReferencedBySwipeItemRef() {
        assertThat(
                        SCHEMAS.document(typeId("swipe"))
                                .at("/$defs/item/properties/itemKey")
                                .path(E)
                                .path("widget")
                                .asString())
                .isEqualTo("variableName");
        assertThat(
                        SCHEMAS.document(typeId("venn"))
                                .at("/$defs/item/properties/swipeItemKey")
                                .path(E)
                                .path("widget")
                                .asString())
                .isEqualTo("swipeItemRef");
        for (String[] where :
                new String[][] {
                    {"choice", "/$defs/personalized/properties/whenLikes"},
                    {"gaps", "/$defs/personalizedAnswer/properties/whenLikes"},
                    {"speech", "/$defs/personalized/properties/whenLikes"}
                }) {
            assertThat(
                            SCHEMAS.document(typeId(where[0]))
                                    .at(where[1])
                                    .path(E)
                                    .path("widget")
                                    .asString())
                    .as(where[0])
                    .isEqualTo("swipeItemRef");
        }
    }

    // --- As regras novas contra um schema quebrado (história 8.5) ---

    /**
     * Um objeto com {@code a} obrigatório, a lista {@code b}, o texto {@code c} e o enum {@code
     * kind}.
     */
    private static final String OWNER =
            "{\"type\":\"object\",\"required\":[\"a\"],\"properties\":{"
                    + "\"a\":{\"type\":\"array\"},\"b\":{\"type\":\"array\"},"
                    + "\"c\":{\"type\":\"string\"},\"kind\":{\"enum\":[\"x\",\"y\"]}}}";

    private static JsonNode json(String text) {
        return MAPPER.readTree(text);
    }

    private static List<String> visibleWhen(String name, String visibleWhen) {
        Deque<Resolved> ancestors = new ArrayDeque<>();
        ancestors.push(new Resolved("test", json(OWNER)));
        List<String> errors = new ArrayList<>();
        checkVisibleWhen(name, json(visibleWhen), ancestors, "test." + name, errors);
        return errors;
    }

    @Test
    void visibleWhenPresentOnAnOptionalSiblingPasses() {
        assertThat(visibleWhen("c", "{\"field\":\"b\",\"present\":true}")).isEmpty();
        assertThat(visibleWhen("c", "{\"field\":\"kind\",\"in\":[\"x\"]}")).isEmpty();
    }

    @Test
    void visibleWhenWithBothInAndPresentFails() {
        assertThat(visibleWhen("c", "{\"field\":\"kind\",\"in\":[\"x\"],\"present\":true}"))
                .isNotEmpty();
    }

    @Test
    void visibleWhenPresentFalseFails() {
        assertThat(visibleWhen("c", "{\"field\":\"b\",\"present\":false}")).isNotEmpty();
    }

    @Test
    void visibleWhenPresentOnARequiredFieldOrOnItselfFails() {
        assertThat(visibleWhen("c", "{\"field\":\"a\",\"present\":true}")).isNotEmpty();
        assertThat(visibleWhen("b", "{\"field\":\"b\",\"present\":true}")).isNotEmpty();
    }

    private static List<String> root(String exclusive, String extra) {
        JsonNode root =
                json(
                        "{\"required\":[\"a\"],\"properties\":{\"a\":{\"type\":\"array\"},"
                                + "\"b\":{\"type\":\"array\"},\"c\":{\"type\":\"string\"},"
                                + "\"d\":{\"type\":\"array\"}},\"x-fluveny-editor\":"
                                + "{\"widget\":\"exclusiveGroup\",\"exclusive\":"
                                + exclusive
                                + extra
                                + "}}");
        List<String> errors = new ArrayList<>();
        checkRoot("test", "test", root, errors);
        return errors;
    }

    @Test
    void anExclusiveGroupOfOptionalListsPasses() {
        assertThat(root("[[\"b\",\"d\"]]", "")).isEmpty();
    }

    @Test
    void anExclusiveWithARequiredMissingOrNonListPropertyFails() {
        assertThat(root("[[\"a\",\"b\"]]", "")).isNotEmpty();
        assertThat(root("[[\"b\",\"zz\"]]", "")).isNotEmpty();
        assertThat(root("[[\"b\",\"c\"]]", "")).isNotEmpty();
    }

    @Test
    void aStrayKeyInTheRootAnnotationFails() {
        assertThat(root("[[\"b\",\"d\"]]", ",\"label\":\"Leitura\"")).isNotEmpty();
    }

    @Test
    void anExclusiveGroupInsideTheActivityFails() {
        List<String> errors = new ArrayList<>();
        checkExclusiveOnlyAtRoot(
                new Resolved(
                        typeId("reading"),
                        json("{\"x-fluveny-editor\":{\"widget\":\"exclusiveGroup\"}}")),
                "test",
                errors);
        assertThat(errors).isNotEmpty();
    }

    @Test
    void aWhenLikesWithoutSwipeItemRefFails() {
        List<String> errors = new ArrayList<>();
        checkKeyWidget("whenLikes", null, "test", errors);
        checkKeyWidget("swipeItemKey", "textarea", "test", errors);
        checkKeyWidget("otherKey", "swipeItemRef", "test", errors);
        assertThat(errors).hasSize(3);
    }

    @Test
    void aSwipeItemRefWithoutTheSwipeFormatFails() {
        List<String> errors = new ArrayList<>();
        checkStringWidget(
                new Resolved("test", json("{\"type\":\"string\",\"maxLength\":40}")),
                "swipeItemRef",
                "test",
                errors);
        checkStringWidget(
                new Resolved(
                        "test",
                        json("{\"type\":\"string\",\"pattern\":\"^[a-z]+$\",\"maxLength\":40}")),
                "swipeItemRef",
                "test",
                errors);
        assertThat(errors).hasSize(2);
    }

    @Test
    void variableNameAndEmojiOnlyOnTheirFields() {
        List<String> errors = new ArrayList<>();
        JsonNode other = json("{\"type\":\"string\",\"pattern\":\"^[a-z]+$\"}");
        checkPlacedWidget(other, "variableName", "test", errors);
        checkPlacedWidget(other, "emoji", "test", errors);
        checkPlacedWidget(SWIPE_ITEM_KEY, null, "test", errors);
        checkPlacedWidget(CARDS_EMOJI, "textarea", "test", errors);
        assertThat(errors).hasSize(4);
        errors.clear();
        checkPlacedWidget(SWIPE_ITEM_KEY, "variableName", "test", errors);
        checkPlacedWidget(CARDS_EMOJI, "emoji", "test", errors);
        assertThat(errors).isEmpty();
    }

    @Test
    void theRichWidgetsAreNotItemWidgets() {
        Resolved list = new Resolved("test", json("{\"type\":\"array\",\"items\":{}}"));
        for (String widget : NOT_ITEM_WIDGETS) {
            List<String> errors = new ArrayList<>();
            checkItemWidget(list, json("{\"itemWidget\":\"" + widget + "\"}"), "test", errors);
            assertThat(errors).as(widget).isNotEmpty();
        }
    }

    // --- As partes da Unidade (história 8.7) ---

    private static final String UNIT = ContentSchemas.ID_PREFIX + "unit.schema.json";

    /**
     * As partes da Unidade com formulário ({@link EditorForm#UNIT_PARTS}) têm a anotação, com o
     * conteúdo delas (Expressão Útil, Badge, a regra e os quatro ramos), e nenhum {@code $defs} do
     * {@code unit.schema.json} fica sem conferir. As outras propriedades da raiz (título e ordem
     * têm o formulário curto da 8.2) não levam anotação.
     */
    @Test
    void theUnitEditorPartsAreAnnotated() {
        assertThat(EditorForm.UNIT_PARTS).containsExactly("usefulExpressions", "badges");
        JsonNode unit = SCHEMAS.document(UNIT);
        Resolved root = new Resolved(UNIT, unit);
        Deque<Resolved> ancestors = new ArrayDeque<>();
        ancestors.push(root);
        Set<JsonNode> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        visited.add(unit);
        Set<Integer> orders = new HashSet<>();
        List<String> errors = new ArrayList<>();
        for (String part : EditorForm.UNIT_PARTS) {
            JsonNode schema = unit.path("properties").path(part);
            assertThat(schema.isObject()).as(part).isTrue();
            checkProperty(root, part, schema, ancestors, "unit." + part, orders, visited, errors);
        }
        for (var def : unit.path("$defs").properties()) {
            if (!visited.contains(def.getValue())) {
                errors.add("unit#/$defs/" + def.getKey() + ": $defs fora do formulário");
            }
        }
        for (var property : unit.path("properties").properties()) {
            if (!EditorForm.UNIT_PARTS.contains(property.getKey()) && property.getValue().has(E)) {
                errors.add("unit." + property.getKey() + ": anotação fora das partes do editor");
            }
        }
        assertThat(errors).isEmpty();
    }

    /** A regra do Badge escolhe o tipo por {@code ruleByType}, com um rótulo por tipo. */
    @Test
    void theBadgeRuleIsChosenByType() {
        JsonNode rule = SCHEMAS.document(UNIT).at("/$defs/badge/properties/rule").path(E);
        assertThat(rule.path("widget").asString()).isEqualTo("ruleByType");
        assertThat(rule.path("typeLabels").propertyNames())
                .containsExactly(
                        "UNIT_COMPLETED",
                        "STAGE_COMPLETED",
                        "STAGE_WITHOUT_FIRST_TRY_ERROR",
                        "FIRST_TRY_CORRECT_COUNT",
                        "SPEECH_ANSWERED_COUNT",
                        "EXTRA_HELP_COUNT");
        assertThat(rule.path("typeLabels").path("UNIT_COMPLETED").asString())
                .isEqualTo("Concluir a Unidade");
        assertThat(
                        SCHEMAS.document(UNIT)
                                .at("/$defs/badge/properties/mediaKey")
                                .path(E)
                                .path("widget")
                                .asString())
                .isEqualTo("media");
        assertThat(
                        SCHEMAS.document(UNIT)
                                .at("/$defs/badge/properties/mediaKey")
                                .path(E)
                                .path("mediaKinds")
                                .toString())
                .isEqualTo("[\"image\"]");
    }

    @Test
    void mediaKindsOnlyOnAMediaWidgetWithKnownKinds() {
        List<String> errors = new ArrayList<>();
        checkMediaKinds(json("{\"mediaKinds\":[\"image\"]}"), "media", "test", errors);
        assertThat(errors).isEmpty();
        checkMediaKinds(json("{\"mediaKinds\":[\"image\"]}"), "textarea", "test", errors);
        checkMediaKinds(json("{\"mediaKinds\":[]}"), "media", "test", errors);
        checkMediaKinds(json("{\"mediaKinds\":[\"gif\"]}"), "media", "test", errors);
        checkMediaKinds(json("{\"mediaKinds\":[\"image\",\"image\"]}"), "media", "test", errors);
        assertThat(errors).hasSize(4);
    }

    @Test
    void aBranchEnumLabelThatDiffersFromTypeLabelsFails() {
        String rules =
                "{\"oneOf\":[{\"required\":[\"type\"],\"properties\":{\"type\":"
                        + "{\"enum\":[\"A\",\"B\"],\"x-fluveny-editor\":{\"enumLabels\":"
                        + "{\"A\":\"a\",\"B\":\"outro\"}}}}}]}";
        assertThat(ruleByType(rules, "{\"typeLabels\":{\"A\":\"a\",\"B\":\"b\"}}")).hasSize(1);
        assertThat(
                        ruleByType(
                                rules.replace("outro", "b"),
                                "{\"typeLabels\":{\"A\":\"a\",\"B\":\"b\"}}"))
                .isEmpty();
    }

    /** {@code stageRef} só no {@code stageKey} das regras de Badge, em todo o schema. */
    @Test
    void stageRefIsOnlyOnTheStageKeyOfARule() {
        List<String> found = new ArrayList<>();
        SCHEMAS.documents()
                .forEach((id, document) -> collectWidget(document, "stageRef", id + "#", found));
        assertThat(found)
                .containsExactlyInAnyOrder(
                        UNIT + "#/$defs/stageCompletedRule/properties/stageKey",
                        UNIT + "#/$defs/stageWithoutFirstTryErrorRule/properties/stageKey");
    }

    private static void collectWidget(
            JsonNode node, String widget, String pointer, List<String> out) {
        if (node.isObject()) {
            if (widget.equals(node.path(E).path("widget").asString(null))
                    || widget.equals(node.path(E).path("itemWidget").asString(null))) {
                out.add(pointer);
            }
            for (var property : node.properties()) {
                collectWidget(property.getValue(), widget, pointer + "/" + property.getKey(), out);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                collectWidget(node.get(i), widget, pointer + "/" + i, out);
            }
        }
    }

    private static List<String> ruleByType(String schema, String editor) {
        List<String> errors = new ArrayList<>();
        checkRuleByType(
                new Resolved("test", json(schema)), json(editor), "ruleByType", "test", errors);
        return errors;
    }

    private static final String RULES =
            "{\"oneOf\":[{\"type\":\"object\",\"required\":[\"type\"],\"properties\":"
                    + "{\"type\":{\"const\":\"A\"}}},{\"type\":\"object\",\"required\":"
                    + "[\"type\"],\"properties\":{\"type\":{\"enum\":[\"B\",\"C\"]}}}]}";

    @Test
    void aRuleByTypeWithALabelForEveryTypePasses() {
        assertThat(ruleByType(RULES, "{\"typeLabels\":{\"A\":\"a\",\"B\":\"b\",\"C\":\"c\"}}"))
                .isEmpty();
    }

    @Test
    void aRuleByTypeWithAMissingOrExtraLabelFails() {
        assertThat(ruleByType(RULES, "{\"typeLabels\":{\"A\":\"a\",\"B\":\"b\"}}")).isNotEmpty();
        assertThat(
                        ruleByType(
                                RULES,
                                "{\"typeLabels\":{\"A\":\"a\",\"B\":\"b\",\"C\":\"c\","
                                        + "\"D\":\"d\"}}"))
                .isNotEmpty();
        assertThat(ruleByType(RULES, "{}")).isNotEmpty();
    }

    @Test
    void aRuleByTypeOutsideADiscriminatedOneOfFails() {
        String labels = "{\"typeLabels\":{\"A\":\"a\"}}";
        assertThat(ruleByType("{\"type\":\"object\"}", labels)).isNotEmpty();
        assertThat(
                        ruleByType(
                                "{\"oneOf\":[{\"type\":\"object\",\"properties\":"
                                        + "{\"type\":{\"const\":\"A\"}}}]}",
                                labels))
                .as("type opcional")
                .isNotEmpty();
        assertThat(
                        ruleByType(
                                "{\"oneOf\":[{\"type\":\"object\",\"required\":[\"type\"],"
                                        + "\"properties\":{\"type\":{\"type\":\"string\"}}}]}",
                                labels))
                .as("type sem const nem enum")
                .isNotEmpty();
        assertThat(
                        ruleByType(
                                "{\"oneOf\":[{\"required\":[\"type\"],\"properties\":"
                                        + "{\"type\":{\"const\":\"A\"}}},{\"required\":"
                                        + "[\"type\"],\"properties\":{\"type\":"
                                        + "{\"const\":\"A\"}}}]}",
                                labels))
                .as("type repetido")
                .isNotEmpty();
    }

    @Test
    void typeLabelsWithoutRuleByTypeFails() {
        List<String> errors = new ArrayList<>();
        checkRuleByType(
                new Resolved("test", json(RULES)),
                json("{\"typeLabels\":{\"A\":\"a\"}}"),
                null,
                "test",
                errors);
        assertThat(errors).isNotEmpty();
    }

    @Test
    void aStageKeyWithoutStageRefOrAStageRefElsewhereFails() {
        List<String> errors = new ArrayList<>();
        checkKeyWidget("stageKey", "generatedKey", "test", errors);
        checkKeyWidget("badgeKey", "stageRef", "test", errors);
        assertThat(errors).hasSize(2);
        errors.clear();
        checkKeyWidget("stageKey", "stageRef", "test", errors);
        assertThat(errors).isEmpty();
    }

    private static String typeId(String type) {
        return ContentSchemas.ID_PREFIX + "activities/" + type + ".schema.json";
    }

    private static void checkRoot(String type, String baseId, JsonNode root, List<String> errors) {
        JsonNode editor = root.path(E);
        if (editor.isMissingNode()) {
            return;
        }
        if (!"exclusiveGroup".equals(editor.path("widget").asString(null))) {
            errors.add(type + ": a raiz só leva o widget exclusiveGroup");
        }
        for (String key : editor.propertyNames()) {
            if (!ROOT_KEYS.contains(key)) {
                errors.add(type + ": chave fora do lugar na anotação da raiz (" + key + ")");
            }
        }
        JsonNode groups = editor.path("exclusive");
        if (!groups.isArray() || groups.isEmpty()) {
            errors.add(type + ": exclusiveGroup sem exclusive");
            return;
        }
        Set<String> required = new HashSet<>();
        root.path("required").forEach(name -> required.add(name.asString()));
        Set<String> seen = new HashSet<>();
        for (JsonNode group : groups) {
            if (!group.isArray() || group.size() < 2) {
                errors.add(type + ": grupo de exclusive com menos de duas propriedades");
                continue;
            }
            for (JsonNode name : group) {
                String property = name.asString(null);
                if (property == null || !root.path("properties").has(property)) {
                    errors.add(type + ": exclusive com propriedade que não existe (" + name + ")");
                } else if (required.contains(property)) {
                    errors.add(type + ": exclusive com propriedade obrigatória (" + property + ")");
                } else if (!seen.add(property)) {
                    errors.add(type + ": " + property + " em dois grupos de exclusive");
                } else {
                    Resolved member =
                            follow(new Resolved(baseId, root.path("properties").get(property)));
                    if (member == null || !"array".equals(member.node().path("type").asString())) {
                        errors.add(
                                type
                                        + ": exclusive com propriedade que não é lista ("
                                        + property
                                        + ")");
                    }
                }
            }
        }
    }

    @TestFactory
    List<DynamicTest> everyContentPropertyIsAnnotated() {
        return EditorForm.TYPES.stream()
                .map(type ->
                        DynamicTest.dynamicTest(
                                type,
                                () -> {
                                    String id = typeId(type);
                                    Set<JsonNode> visited =
                                            Collections.newSetFromMap(new IdentityHashMap<>());
                                    List<String> errors = new ArrayList<>();
                                    walk(
                                            new Resolved(id, SCHEMAS.document(id)),
                                            new ArrayDeque<>(),
                                            type,
                                            visited,
                                            errors);
                                    // Todo $defs de conteúdo do arquivo foi alcançado (e
                                    // conferido).
                                    for (var def :
                                            SCHEMAS.document(id).path("$defs").properties()) {
                                        if (!answerDefs(SCHEMAS.document(id)).contains(def.getKey())
                                                && !visited.contains(def.getValue())) {
                                            errors.add(
                                                    type
                                                            + "#/$defs/"
                                                            + def.getKey()
                                                            + ": $defs fora do conteúdo");
                                        }
                                    }
                                    assertThat(errors).isEmpty();
                                }))
                .toList();
    }

    @Test
    void theTextSchemaIsAnnotated() {
        JsonNode text = SCHEMAS.document(ContentSchemas.TEXT);
        assertThat(text.path(E).path("widget").asString()).isEqualTo("contentText");
        List<String> errors = new ArrayList<>();
        Set<JsonNode> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        walk(
                new Resolved(ContentSchemas.TEXT, text.at("/$defs/pronounVariants")),
                new ArrayDeque<>(),
                "text",
                visited,
                errors);
        assertThat(errors).isEmpty();
        assertThat(text.at("/$defs/pronounVariants/properties").propertyNames())
                .containsExactly("he", "she", "they");
    }

    @Test
    void theAnswerIsNotAnnotated() {
        for (String type : EditorForm.TYPES) {
            JsonNode document = SCHEMAS.document(typeId(type));
            JsonNode defs = document.path("$defs");
            for (String name : answerDefs(document)) {
                assertThat(defs.path(name).toString()).as(type + " " + name).doesNotContain(E);
            }
        }
    }

    /** Confere as propriedades de um objeto do schema e desce nos objetos e listas de objetos. */
    private static void walk(
            Resolved object,
            Deque<Resolved> ancestors,
            String where,
            Set<JsonNode> visited,
            List<String> errors) {
        visited.add(object.node());
        checkExclusiveOnlyAtRoot(object, where, errors);
        ancestors.push(object);
        Set<Integer> orders = new HashSet<>();
        for (var property : object.node().path("properties").properties()) {
            checkProperty(
                    object,
                    property.getKey(),
                    property.getValue(),
                    ancestors,
                    where + "." + property.getKey(),
                    orders,
                    visited,
                    errors);
        }
        ancestors.pop();
        // Ramos de oneOf/anyOf/allOf com propriedades: o mesmo nível do objeto.
        for (String combinator : COMBINATORS) {
            int i = 0;
            for (JsonNode branch : object.node().path(combinator)) {
                Resolved resolved = follow(new Resolved(object.baseId(), branch));
                if (resolved != null
                        && resolved.node().has("properties")
                        && !visited.contains(resolved.node())) {
                    walk(resolved, ancestors, where + "/" + combinator + "/" + i, visited, errors);
                }
                i++;
            }
        }
    }

    /**
     * Confere a anotação de uma propriedade do objeto (o topo de {@code ancestors}) e desce no
     * conteúdo dela.
     */
    private static void checkProperty(
            Resolved object,
            String name,
            JsonNode schema,
            Deque<Resolved> ancestors,
            String at,
            Set<Integer> orders,
            Set<JsonNode> visited,
            List<String> errors) {
        JsonNode editor = schema.path(E);
        if (!editor.isObject()) {
            errors.add(at + ": sem " + E);
            return;
        }
        if (!editor.path("label").isString() || editor.path("label").asString().isBlank()) {
            errors.add(at + ": sem label");
        }
        if (!editor.path("order").isIntegralNumber()) {
            errors.add(at + ": sem order inteiro");
        } else if (!orders.add(editor.path("order").asInt())) {
            errors.add(at + ": order repetida entre irmãos");
        }
        if (editor.has("help")
                && (!editor.path("help").isString() || editor.path("help").asString().isBlank())) {
            errors.add(at + ": help vazio");
        }
        String widget = editor.path("widget").asString(null);
        if (editor.has("widget") && !EditorForm.WIDGETS.contains(widget)) {
            errors.add(at + ": widget fora do registro (" + editor.path("widget") + ")");
        }
        checkKeyWidget(name, widget, at, errors);
        checkPlacedWidget(schema, widget, at, errors);
        checkStringWidget(new Resolved(object.baseId(), schema), widget, at, errors);
        if ("exclusiveGroup".equals(widget)) {
            errors.add(at + ": exclusiveGroup só na raiz da Atividade");
        }
        if ("keyRef".equals(widget)) {
            checkRefersTo(editor.path("refersTo").asString(null), ancestors, at, errors);
        } else if (editor.has("refersTo")) {
            errors.add(at + ": refersTo sem widget keyRef");
        }
        checkEnumLabels(schema, editor, at, errors);
        checkMediaKinds(editor, widget, at, errors);
        checkRuleByType(new Resolved(object.baseId(), schema), editor, widget, at, errors);
        checkItemWidget(new Resolved(object.baseId(), schema), editor, at, errors);
        if (editor.has("visibleWhen")) {
            checkVisibleWhen(name, editor.path("visibleWhen"), ancestors, at, errors);
        }
        Resolved child = content(new Resolved(object.baseId(), schema));
        if (child != null && !visited.contains(child.node())) {
            walk(child, ancestors, at, visited, errors);
        }
    }

    /** Os {@code kind} do catálogo de mídia ({@code media.schema.json}). */
    private static final Set<String> MEDIA_KINDS = mediaKinds();

    private static Set<String> mediaKinds() {
        Set<String> kinds = new HashSet<>();
        SCHEMAS.document(ContentSchemas.ID_PREFIX + "media.schema.json")
                .at("/$defs/media/properties/kind/enum")
                .forEach(kind -> kinds.add(kind.asString()));
        return kinds;
    }

    /**
     * {@code mediaKinds} (história 8.7) só num {@code widget: media}: o filtro do seletor de mídia
     * do Painel, uma lista não vazia de {@code kind} do catálogo, sem repetição.
     */
    private static void checkMediaKinds(
            JsonNode editor, String widget, String at, List<String> errors) {
        if (!editor.has("mediaKinds")) {
            return;
        }
        if (!"media".equals(widget)) {
            errors.add(at + ": mediaKinds sem widget media");
        }
        JsonNode kinds = editor.path("mediaKinds");
        if (!kinds.isArray() || kinds.isEmpty()) {
            errors.add(at + ": mediaKinds precisa ser uma lista não vazia");
            return;
        }
        Set<String> seen = new HashSet<>();
        for (JsonNode kind : kinds) {
            if (!kind.isString() || !MEDIA_KINDS.contains(kind.asString())) {
                errors.add(at + ": mediaKinds com kind desconhecido (" + kind + ")");
            } else if (!seen.add(kind.asString())) {
                errors.add(at + ": mediaKinds com kind repetido (" + kind + ")");
            }
        }
    }

    /**
     * {@code ruleByType} (história 8.7) fica numa propriedade cujo schema é um {@code oneOf} em que
     * cada ramo é um objeto com {@code type} discriminante ({@code const} ou {@code enum}, sem
     * valor repetido entre ramos), com {@code typeLabels}: um rótulo pt-BR para cada valor, nem um
     * a mais. {@code typeLabels} sem {@code ruleByType} não vale.
     */
    private static void checkRuleByType(
            Resolved property, JsonNode editor, String widget, String at, List<String> errors) {
        if (!"ruleByType".equals(widget)) {
            if (editor.has("typeLabels")) {
                errors.add(at + ": typeLabels sem widget ruleByType");
            }
            return;
        }
        Resolved node = follow(property);
        JsonNode branches = (node == null) ? null : node.node().path("oneOf");
        if (branches == null || !branches.isArray() || branches.isEmpty()) {
            errors.add(at + ": ruleByType fora de um oneOf");
            return;
        }
        Set<String> values = new TreeSet<>();
        List<JsonNode> branchEnumLabels = new ArrayList<>();
        for (JsonNode branch : branches) {
            Resolved resolved = follow(new Resolved(node.baseId(), branch));
            JsonNode type =
                    (resolved == null) ? null : resolved.node().path("properties").path("type");
            List<String> own = new ArrayList<>();
            if (type != null && type.path("const").isString()) {
                own.add(type.path("const").asString());
            } else if (type != null && type.path("enum").isArray()) {
                type.path("enum").forEach(value -> own.add(value.asString()));
            }
            boolean required = false;
            if (resolved != null) {
                for (JsonNode name : resolved.node().path("required")) {
                    required |= name.asString().equals("type");
                }
            }
            if (own.isEmpty() || !required) {
                errors.add(at + ": ramo do oneOf sem type obrigatório com const ou enum");
            }
            for (String value : own) {
                if (!values.add(value)) {
                    errors.add(at + ": type " + value + " em dois ramos do oneOf");
                }
            }
            if (type != null) {
                branchEnumLabels.add(type.path(E).path("enumLabels"));
            }
        }
        JsonNode labels = editor.path("typeLabels");
        // O enumLabels do type de um ramo repete o rótulo do typeLabels, valor a valor.
        for (JsonNode enumLabels : branchEnumLabels) {
            for (var label : enumLabels.properties()) {
                if (!label.getValue().equals(labels.path(label.getKey()))) {
                    errors.add(
                            at
                                    + ": enumLabels."
                                    + label.getKey()
                                    + " do ramo difere de typeLabels");
                }
            }
        }
        if (!labels.isObject()) {
            errors.add(at + ": ruleByType sem typeLabels");
            return;
        }
        if (!new TreeSet<>(labels.propertyNames()).equals(values)) {
            errors.add(at + ": as chaves de typeLabels diferem dos tipos " + values);
        }
        for (var label : labels.properties()) {
            if (!label.getValue().isString() || label.getValue().asString().isBlank()) {
                errors.add(at + ": typeLabels." + label.getKey() + " vazio");
            }
        }
    }

    private static final List<String> COMBINATORS = List.of("oneOf", "anyOf", "allOf");

    /** Todo {@code enum} tem {@code enumLabels}, com as chaves iguais aos valores do enum. */
    private static void checkEnumLabels(
            JsonNode schema, JsonNode editor, String at, List<String> errors) {
        if (!schema.has("enum")) {
            if (editor.has("enumLabels")) {
                errors.add(at + ": enumLabels sem enum");
            }
            return;
        }
        Set<String> values = new TreeSet<>();
        schema.get("enum").forEach(value -> values.add(value.asString()));
        JsonNode labels = editor.path("enumLabels");
        if (!labels.isObject()) {
            errors.add(at + ": enum sem enumLabels");
            return;
        }
        if (!new TreeSet<>(labels.propertyNames()).equals(values)) {
            errors.add(at + ": as chaves de enumLabels diferem do enum " + values);
        }
        for (var label : labels.properties()) {
            if (!label.getValue().isString() || label.getValue().asString().isBlank()) {
                errors.add(at + ": enumLabels." + label.getKey() + " vazio");
            }
        }
    }

    /** {@code itemWidget} só numa lista, e no registro. */
    private static void checkItemWidget(
            Resolved property, JsonNode editor, String at, List<String> errors) {
        if (!editor.has("itemWidget")) {
            return;
        }
        Resolved node = follow(property);
        if (node == null || !"array".equals(node.node().path("type").asString())) {
            errors.add(at + ": itemWidget fora de uma lista");
        }
        String itemWidget = editor.path("itemWidget").asString(null);
        if (!EditorForm.WIDGETS.contains(itemWidget)) {
            errors.add(at + ": itemWidget fora do registro (" + editor.path("itemWidget") + ")");
        } else if (NOT_ITEM_WIDGETS.contains(itemWidget)) {
            errors.add(at + ": " + itemWidget + " não vale como itemWidget");
        }
    }

    /**
     * {@code visibleWhen: {field, in}}: {@code field} é o nome de uma propriedade com {@code enum}
     * no mesmo objeto ou, com {@code ../}, num objeto acima (como o {@code refersTo}); {@code in}
     * tem só valores desse enum. Ou {@code visibleWhen: {field, present: true}}: o campo aparece só
     * quando a chave {@code field} (qualquer propriedade opcional, no mesmo objeto ou acima, que
     * não seja a própria) está presente.
     */
    private static void checkVisibleWhen(
            String name,
            JsonNode visibleWhen,
            Deque<Resolved> ancestors,
            String at,
            List<String> errors) {
        String field = visibleWhen.path("field").asString(null);
        JsonNode in = visibleWhen.path("in");
        boolean hasPresent = visibleWhen.has("present");
        if (field == null || field.isBlank()) {
            errors.add(at + ": visibleWhen sem field");
            return;
        }
        if (hasPresent == visibleWhen.has("in")) {
            errors.add(at + ": visibleWhen precisa de in ou de present, um só");
            return;
        }
        Resolved owner = owner(field, ancestors, at, errors);
        if (owner == null) {
            return;
        }
        if (hasPresent) {
            if (!visibleWhen.path("present").isBoolean()
                    || !visibleWhen.path("present").asBoolean()) {
                errors.add(at + ": visibleWhen.present só vale true");
            }
            if (!owner.node().path("properties").has(lastPart(field))) {
                errors.add(at + ": visibleWhen.field não existe (" + field + ")");
            }
            if (field.equals(name)) {
                errors.add(at + ": visibleWhen.present na própria propriedade");
            }
            for (JsonNode required : owner.node().path("required")) {
                if (required.asString().equals(lastPart(field))) {
                    errors.add(at + ": visibleWhen.present num campo obrigatório (" + field + ")");
                }
            }
            return;
        }
        if (!in.isArray() || in.isEmpty()) {
            errors.add(at + ": visibleWhen.in vazio");
            return;
        }
        JsonNode target = owner.node().path("properties").path(lastPart(field));
        if (!target.has("enum")) {
            errors.add(at + ": visibleWhen.field não é uma propriedade com enum (" + field + ")");
            return;
        }
        Set<String> values = new HashSet<>();
        target.get("enum").forEach(value -> values.add(value.asString()));
        in.forEach(value -> {
            if (!values.contains(value.asString())) {
                errors.add(at + ": visibleWhen.in tem valor fora do enum (" + value + ")");
            }
        });
    }

    private static String lastPart(String path) {
        String[] parts = path.split("/");
        return parts[parts.length - 1];
    }

    /** O objeto em que o caminho relativo termina: cada {@code ..} sobe um objeto. */
    private static Resolved owner(
            String path, Deque<Resolved> ancestors, String at, List<String> errors) {
        List<Resolved> chain = new ArrayList<>(ancestors);
        String[] parts = path.split("/");
        int level = 0;
        for (int i = 0; i < parts.length - 1; i++) {
            if (!parts[i].equals("..")) {
                errors.add(at + ": caminho só sobe com .. antes do nome (" + path + ")");
                return null;
            }
            level++;
        }
        if (level >= chain.size()) {
            errors.add(at + ": caminho sobe além da Atividade (" + path + ")");
            return null;
        }
        return chain.get(level);
    }

    /**
     * {@code activityKey} e {@code type} escondidos; referência a item do Swipe é {@code
     * swipeItemRef}; toda outra chave é gerada, referência, nome de Variável (o {@code itemKey} do
     * Swipe) ou mídia.
     */
    private static void checkKeyWidget(String name, String widget, String at, List<String> errors) {
        if (name.equals("stageKey")) {
            if (!"stageRef".equals(widget)) {
                errors.add(at + ": stageKey sem widget stageRef");
            }
        } else if ("stageRef".equals(widget)) {
            errors.add(at + ": stageRef fora de stageKey");
        } else if (ContentValidator.SWIPE_ITEM_REFERENCES.contains(name)) {
            if (!"swipeItemRef".equals(widget)) {
                errors.add(at + ": referência a item do Swipe sem widget swipeItemRef");
            }
        } else if ("swipeItemRef".equals(widget)) {
            errors.add(at + ": swipeItemRef fora de whenLikes e swipeItemKey");
        } else if (name.equals("activityKey") || name.equals("type")) {
            if (!"hidden".equals(widget)) {
                errors.add(at + ": precisa de widget hidden");
            }
        } else if (name.equals("mediaKey")) {
            if (!"media".equals(widget)) {
                errors.add(at + ": precisa de widget media");
            }
        } else if (name.endsWith("Key")
                && !"generatedKey".equals(widget)
                && !"keyRef".equals(widget)
                && !"variableName".equals(widget)) {
            errors.add(at + ": chave sem widget generatedKey, keyRef ou variableName");
        }
    }

    /**
     * {@code variableName} e {@code swipeItemRef} são texto simples com o {@code pattern} do schema
     * (o Painel valida com ele); {@code emoji} é texto simples.
     */
    private static void checkStringWidget(
            Resolved property, String widget, String at, List<String> errors) {
        if (widget == null || !Set.of("variableName", "swipeItemRef", "emoji").contains(widget)) {
            return;
        }
        Resolved node = follow(property);
        if (node == null || !"string".equals(node.node().path("type").asString())) {
            errors.add(at + ": " + widget + " fora de um texto simples");
        } else if (!"emoji".equals(widget) && !node.node().path("pattern").isString()) {
            errors.add(at + ": " + widget + " sem pattern");
        } else if ("swipeItemRef".equals(widget)
                && (!node.node().path("pattern").equals(SWIPE_ITEM_KEY.path("pattern"))
                        || !node.node()
                                .path("maxLength")
                                .equals(SWIPE_ITEM_KEY.path("maxLength")))) {
            errors.add(at + ": swipeItemRef sem o pattern e o maxLength do itemKey do Swipe");
        }
    }

    /**
     * {@code variableName} só no {@code itemKey} do Swipe e {@code emoji} só no {@code emoji} dos
     * Cartões, e os dois são obrigatórios lá.
     */
    private static void checkPlacedWidget(
            JsonNode schema, String widget, String at, List<String> errors) {
        checkOnlyAt(schema, widget, "variableName", SWIPE_ITEM_KEY, at, errors);
        checkOnlyAt(schema, widget, "emoji", CARDS_EMOJI, at, errors);
    }

    private static void checkOnlyAt(
            JsonNode schema,
            String widget,
            String expected,
            JsonNode field,
            String at,
            List<String> errors) {
        boolean isField = schema == field;
        if (isField && !expected.equals(widget)) {
            errors.add(at + ": precisa de widget " + expected);
        } else if (!isField && expected.equals(widget)) {
            errors.add(at + ": " + expected + " fora do campo dele");
        }
    }

    /** {@code exclusiveGroup} só na raiz de um arquivo de Tipo, nunca num objeto de dentro. */
    private static void checkExclusiveOnlyAtRoot(
            Resolved object, String where, List<String> errors) {
        if ("exclusiveGroup".equals(object.node().path(E).path("widget").asString(null))
                && object.node() != SCHEMAS.document(object.baseId())) {
            errors.add(where + ": exclusiveGroup só na raiz da Atividade");
        }
    }

    /**
     * O {@code refersTo} é o caminho da lista a partir do objeto da propriedade: cada {@code ..}
     * sobe um objeto (a lista entre eles não conta). A lista é de objetos com uma chave gerada.
     */
    private static void checkRefersTo(
            String refersTo, Deque<Resolved> ancestors, String at, List<String> errors) {
        if (refersTo == null || refersTo.isBlank()) {
            errors.add(at + ": keyRef sem refersTo");
            return;
        }
        Resolved owner = owner(refersTo, ancestors, at, errors);
        if (owner == null) {
            return;
        }
        JsonNode list = owner.node().path("properties").path(lastPart(refersTo));
        Resolved array = list.isMissingNode() ? null : follow(new Resolved(owner.baseId(), list));
        if (array == null || !"array".equals(array.node().path("type").asString())) {
            errors.add(at + ": refersTo não aponta para uma lista (" + refersTo + ")");
            return;
        }
        Resolved item = follow(new Resolved(array.baseId(), array.node().path("items")));
        if (item == null || !item.node().path("properties").isObject()) {
            errors.add(at + ": os itens da lista de refersTo não são objetos (" + refersTo + ")");
            return;
        }
        boolean generated = false;
        for (var property : item.node().path("properties").properties()) {
            generated |=
                    "generatedKey".equals(property.getValue().path(E).path("widget").asString());
        }
        if (!generated) {
            errors.add(at + ": a lista de refersTo não tem chave gerada (" + refersTo + ")");
        }
    }

    /** O objeto de conteúdo dentro da propriedade (direto ou nos itens da lista), ou nada. */
    private static Resolved content(Resolved property) {
        Resolved node = follow(property);
        if (node == null) {
            return null;
        }
        if ("array".equals(node.node().path("type").asString())) {
            node = follow(new Resolved(node.baseId(), node.node().path("items")));
        }
        return (node != null
                        && (node.node().has("properties")
                                || COMBINATORS.stream().anyMatch(node.node()::has)))
                ? node
                : null;
    }

    /** Segue os {@code $ref}; o texto do conteúdo ({@code x-fluveny-text}) é folha. */
    private static Resolved follow(Resolved schema) {
        Resolved current = schema;
        while (current.node().has("$ref")) {
            current = SCHEMAS.resolve(current.baseId(), current.node().get("$ref").asString());
        }
        return current.node().path(ContentSchemas.TEXT_MARKER).asBoolean(false) ? null : current;
    }
}
