package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.draft.EditorForm;
import com.fluveny.fluveny_backend.content.validation.ContentSchemas;
import com.fluveny.fluveny_backend.content.validation.ContentSchemas.Resolved;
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

/**
 * As anotações {@code x-fluveny-editor} do formulário de Atividade (história 8.4): toda propriedade
 * de conteúdo dos Tipos com formulário ({@link EditorForm#TYPES}), na raiz e em cada {@code $defs}
 * que o conteúdo usa (não o {@code answer}), tem {@code label} e {@code order}; a ordem não se
 * repete entre irmãos; o {@code widget} e o {@code itemWidget} estão no registro ({@link
 * EditorForm#WIDGETS}); o {@code refersTo} do {@code keyRef} aponta para uma lista de objetos com
 * chave gerada; todo {@code enum} tem {@code enumLabels} com os mesmos valores; e o {@code
 * visibleWhen} aponta para um campo com {@code enum} e só usa valores dele.
 */
class EditorAnnotationsTest {

    private static final ContentSchemas SCHEMAS =
            ContentSchemas.load(
                    Path.of(
                            System.getProperty("basedir", System.getProperty("user.dir")),
                            "content",
                            "schema"));

    private static final String E = ContentSchemas.EDITOR;

    /** Os {@code $defs} que só a Answer usa. */
    private static final Set<String> ANSWER_DEFS = Set.of("answer", "answerItem");

    @Test
    void theEditorTypesAreActivityTypes() {
        assertThat(SCHEMAS.activityTypes()).containsAll(EditorForm.TYPES);
        assertThat(EditorForm.TYPES).hasSize(9).doesNotHaveDuplicates();
    }

    @TestFactory
    List<DynamicTest> everyContentPropertyIsAnnotated() {
        return EditorForm.TYPES.stream()
                .map(type ->
                        DynamicTest.dynamicTest(
                                type,
                                () -> {
                                    String id =
                                            ContentSchemas.ID_PREFIX
                                                    + "activities/"
                                                    + type
                                                    + ".schema.json";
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
                                        if (!ANSWER_DEFS.contains(def.getKey())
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
            JsonNode defs =
                    SCHEMAS.document(
                                    ContentSchemas.ID_PREFIX
                                            + "activities/"
                                            + type
                                            + ".schema.json")
                            .path("$defs");
            for (String name : ANSWER_DEFS) {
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
        ancestors.push(object);
        Set<Integer> orders = new HashSet<>();
        for (var property : object.node().path("properties").properties()) {
            String name = property.getKey();
            String at = where + "." + name;
            JsonNode schema = property.getValue();
            JsonNode editor = schema.path(E);
            if (!editor.isObject()) {
                errors.add(at + ": sem " + E);
                continue;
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
                    && (!editor.path("help").isString()
                            || editor.path("help").asString().isBlank())) {
                errors.add(at + ": help vazio");
            }
            String widget = editor.path("widget").asString(null);
            if (editor.has("widget") && !EditorForm.WIDGETS.contains(widget)) {
                errors.add(at + ": widget fora do registro (" + editor.path("widget") + ")");
            }
            checkKeyWidget(name, widget, at, errors);
            if ("keyRef".equals(widget)) {
                checkRefersTo(editor.path("refersTo").asString(null), ancestors, at, errors);
            } else if (editor.has("refersTo")) {
                errors.add(at + ": refersTo sem widget keyRef");
            }
            checkEnumLabels(schema, editor, at, errors);
            checkItemWidget(new Resolved(object.baseId(), schema), editor, at, errors);
            if (editor.has("visibleWhen")) {
                checkVisibleWhen(editor.path("visibleWhen"), ancestors, at, errors);
            }
            Resolved child = content(new Resolved(object.baseId(), schema));
            if (child != null && !visited.contains(child.node())) {
                walk(child, ancestors, at, visited, errors);
            }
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
        if (!EditorForm.WIDGETS.contains(editor.path("itemWidget").asString(null))) {
            errors.add(at + ": itemWidget fora do registro (" + editor.path("itemWidget") + ")");
        }
    }

    /**
     * {@code visibleWhen: {field, in}}: {@code field} é o nome de uma propriedade com {@code enum}
     * no mesmo objeto ou, com {@code ../}, num objeto acima (como o {@code refersTo}); {@code in}
     * tem só valores desse enum.
     */
    private static void checkVisibleWhen(
            JsonNode visibleWhen, Deque<Resolved> ancestors, String at, List<String> errors) {
        String field = visibleWhen.path("field").asString(null);
        JsonNode in = visibleWhen.path("in");
        if (field == null || field.isBlank() || !in.isArray() || in.isEmpty()) {
            errors.add(at + ": visibleWhen precisa de field e de in não vazio");
            return;
        }
        Resolved owner = owner(field, ancestors, at, errors);
        if (owner == null) {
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
     * {@code activityKey} e {@code type} escondidos; toda outra chave é gerada, referência ou
     * mídia.
     */
    private static void checkKeyWidget(String name, String widget, String at, List<String> errors) {
        if (name.equals("activityKey") || name.equals("type")) {
            if (!"hidden".equals(widget)) {
                errors.add(at + ": precisa de widget hidden");
            }
        } else if (name.equals("mediaKey")) {
            if (!"media".equals(widget)) {
                errors.add(at + ": precisa de widget media");
            }
        } else if (name.endsWith("Key")
                && !"generatedKey".equals(widget)
                && !"keyRef".equals(widget)) {
            errors.add(at + ": chave sem widget generatedKey ou keyRef");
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
