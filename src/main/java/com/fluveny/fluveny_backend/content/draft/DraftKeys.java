package com.fluveny.fluveny_backend.content.draft;

import com.fluveny.fluveny_backend.content.publication.UnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * As chaves que o servidor gera (AD-5, histórias 8.2 a 8.4): o slug ASCII do título, ou do Tipo na
 * Atividade (sem acento, em kebab-case, até {@link #SLUG_MAX} caracteres; vazio vira o padrão,
 * {@code unit}, {@code stage} ou {@code activity}), um hífen e {@link #SUFFIX_LENGTH} caracteres
 * {@code [a-z0-9]}. Antes de aceitar, confere que a chave não existe no rascunho nem em nenhuma
 * versão da Unidade, para uma chave que já existiu nunca voltar; tenta {@link #ATTEMPTS} vezes. A
 * chave nunca muda depois de criada.
 */
@Component
public class DraftKeys {

    /** Quantos sufixos são tentados antes de desistir. */
    public static final int ATTEMPTS = 5;

    /** O tamanho máximo do slug do título, sem o sufixo. */
    public static final int SLUG_MAX = 24;

    /** O tamanho do sufixo. */
    public static final int SUFFIX_LENGTH = 4;

    private static final Logger log = LoggerFactory.getLogger(DraftKeys.class);

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private static final Pattern NOT_KEY = Pattern.compile("[^a-z0-9]+");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final UnitDraftStore drafts;

    private final UnitVersionStore versions;

    private final KeySuffixes suffixes;

    DraftKeys(UnitDraftStore drafts, UnitVersionStore versions, KeySuffixes suffixes) {
        this.drafts = drafts;
        this.versions = versions;
        this.suffixes = suffixes;
    }

    /** Um {@code unitKey} novo: fora de todo rascunho e de toda versão. */
    public String unitKey(String title) {
        Set<String> published = new HashSet<>();
        this.versions.findAllMeta().forEach(meta -> published.add(meta.unitKey()));
        return generate(title, "unit", key -> published.contains(key) || this.drafts.exists(key));
    }

    /**
     * Um {@code stageKey} novo para a Unidade: fora de toda chave de Estágio ou de Atividade do
     * rascunho ({@code entries}) e de todas as versões da Unidade.
     */
    public String stageKey(String unitKey, String title, List<UnitDraftEntry> entries) {
        return generate(title, "stage", takenInUnit(unitKey, entries)::contains);
    }

    /**
     * Um {@code activityKey} novo para a Unidade (história 8.3): o slug do Tipo (a Atividade nova
     * não tem título) + sufixo, fora de toda chave de Estágio ou de Atividade do rascunho ({@code
     * entries}) e de todas as versões da Unidade.
     */
    public String activityKey(String unitKey, String type, List<UnitDraftEntry> entries) {
        return generate(type, "activity", takenInUnit(unitKey, entries)::contains);
    }

    /** O prefixo de uma chave pedida pelo Painel: kebab-case, como a chave (AD-5). */
    public static final String KEY_PREFIX = "^[a-z0-9]+(-[a-z0-9]+)*$";

    /** Quantas chaves um pedido gera de uma vez. */
    public static final int MAX_COUNT = 10;

    /** Quantas chaves o Painel pode mandar para evitar (as dos itens ainda não gravados). */
    public static final int MAX_AVOID = 200;

    /** O {@code expressionKey} da marcação {@code [[texto|expressionKey]]} de um texto. */
    private static final Pattern EXPRESSION_MARKUP =
            Pattern.compile("\\[\\[[^\\]|]*\\|([a-z0-9]+(?:-[a-z0-9]+)*)\\]\\]");

    /**
     * {@code count} chaves novas e distintas com o {@code prefix} (história 8.4), para o Painel
     * acrescentar itens a uma Atividade ({@code itemKey}, {@code optionKey}, {@code wordKey}…):
     * {@code <prefix>-<sufixo>}, fora de {@code avoid} (as chaves que o Painel ainda não gravou),
     * de toda chave do rascunho ({@code entries}, inclusive as de item dentro das Atividades, as da
     * marcação {@code [[texto|expressionKey]]} e as do catálogo de mídia) e de todas as versões da
     * Unidade. Nada é reservado: o Painel manda as chaves não gravadas em {@code avoid}. O {@code
     * prefix} já vem em kebab-case.
     */
    public List<String> freeKeys(
            String unitKey,
            String prefix,
            int count,
            Collection<String> avoid,
            List<UnitDraftEntry> entries) {
        Set<String> taken = takenInUnit(unitKey, entries);
        taken.addAll(avoid);
        // badgeKey é único entre as Unidades (o índice userId_badgeKey de learning).
        taken.addAll(otherUnitsBadgeKeys(unitKey).keySet());
        for (UnitDraftEntry entry : entries) {
            collectKeys(MAPPER.readTree(entry.json()), taken);
            if (entry.media() != null) {
                taken.addAll(MAPPER.readTree(entry.media()).propertyNames());
            }
        }
        for (UnitVersion version : this.versions.findByUnit(unitKey)) {
            collectKeys(MAPPER.readTree(version.canonicalJson()), taken);
        }
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String key = generate(prefix, prefix, taken::contains);
            taken.add(key);
            keys.add(key);
        }
        return keys;
    }

    /**
     * Toda chave em qualquer profundidade: o valor string de cada propriedade cujo nome termina em
     * {@code Key} ({@code itemKey}, {@code correctOptionKey}, {@code mediaKey}…), as listas de
     * chaves {@code stages} e {@code activities}, os nomes do catálogo {@code media} do pacote e o
     * {@code expressionKey} de cada marcação {@code [[texto|expressionKey]]} nos textos.
     */
    static void collectKeys(JsonNode node, Set<String> keys) {
        if (node.isString()) {
            Matcher markup = EXPRESSION_MARKUP.matcher(node.asString());
            while (markup.find()) {
                keys.add(markup.group(1));
            }
            return;
        }
        if (node.isArray()) {
            node.forEach(child -> collectKeys(child, keys));
            return;
        }
        if (!node.isObject()) {
            return;
        }
        for (var property : node.properties()) {
            String name = property.getKey();
            JsonNode value = property.getValue();
            if (value.isString() && name.endsWith("Key")) {
                keys.add(value.asString());
                continue;
            }
            if (value.isArray() && (name.equals("stages") || name.equals("activities"))) {
                value.forEach(child -> {
                    if (child.isString()) {
                        keys.add(child.asString());
                    }
                });
            } else if (value.isObject() && name.equals("media")) {
                keys.addAll(value.propertyNames());
            }
            collectKeys(value, keys);
        }
    }

    /**
     * O {@code badgeKey} de cada Badge das outras Unidades, no rascunho e em todas as versões, com
     * a Unidade dona (história 8.7): {@code badgeKey} é único entre todas as Unidades, porque
     * {@code learning} guarda o Badge ganho por {@code (userId, badgeKey)}.
     */
    public Map<String, String> otherUnitsBadgeKeys(String unitKey) {
        Map<String, String> keys = new LinkedHashMap<>();
        for (UnitDraftEntry entry : this.drafts.findUnits()) {
            if (!entry.unitKey().equals(unitKey)) {
                badgeKeys(MAPPER.readTree(entry.json()), entry.unitKey(), keys);
            }
        }
        Set<String> others = new HashSet<>();
        this.versions.findAllMeta().forEach(meta -> others.add(meta.unitKey()));
        others.remove(unitKey);
        for (String other : others) {
            for (UnitVersion version : this.versions.findByUnit(other)) {
                badgeKeys(MAPPER.readTree(version.canonicalJson()).path("unit"), other, keys);
            }
        }
        return keys;
    }

    private static void badgeKeys(JsonNode unit, String unitKey, Map<String, String> keys) {
        for (JsonNode badge : unit.path("badges")) {
            JsonNode key = badge.path("badgeKey");
            if (key.isString()) {
                keys.putIfAbsent(key.asString(), unitKey);
            }
        }
    }

    private Set<String> takenInUnit(String unitKey, List<UnitDraftEntry> entries) {
        Set<String> taken = usedKeys(unitKey);
        entries.stream()
                .filter(entry -> entry.kind() != DraftKind.UNIT)
                .forEach(entry -> taken.add(entry.key()));
        return taken;
    }

    /**
     * As chaves de Estágio e de Atividade de todas as versões da Unidade: {@code unit.stages}, cada
     * {@code stageKey} e cada {@code activityKey}.
     */
    Set<String> usedKeys(String unitKey) {
        Set<String> keys = new HashSet<>();
        for (UnitVersion version : this.versions.findByUnit(unitKey)) {
            JsonNode bundle = MAPPER.readTree(version.canonicalJson());
            bundle.path("unit").path("stages").forEach(key -> keys.add(key.asString()));
            for (JsonNode stage : bundle.path("stages")) {
                keys.add(stage.path("stageKey").asString());
                stage.path("activities")
                        .forEach(activity -> keys.add(activity.path("activityKey").asString()));
            }
        }
        return keys;
    }

    private String generate(String title, String fallback, Predicate<String> taken) {
        String slug = slug(title, fallback);
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            String key = slug + "-" + this.suffixes.next();
            if (!taken.test(key)) {
                return key;
            }
        }
        log.error("Nenhuma chave livre para o slug {} em {} tentativas.", slug, ATTEMPTS);
        throw new IllegalStateException("Nenhuma chave livre para " + slug);
    }

    /**
     * O slug ASCII do título: sem acento, em minúsculas, o resto vira hífen, até {@link #SLUG_MAX}
     * caracteres sem hífen nas pontas; vazio vira {@code fallback}.
     */
    public static String slug(String title, String fallback) {
        String plain =
                MARKS.matcher(Normalizer.normalize(title == null ? "" : title, Normalizer.Form.NFD))
                        .replaceAll("")
                        .toLowerCase(Locale.ROOT);
        String slug = trimHyphens(NOT_KEY.matcher(plain).replaceAll("-"));
        if (slug.length() > SLUG_MAX) {
            slug = trimHyphens(slug.substring(0, SLUG_MAX));
        }
        return slug.isEmpty() ? fallback : slug;
    }

    private static String trimHyphens(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && value.charAt(start) == '-') {
            start++;
        }
        while (end > start && value.charAt(end - 1) == '-') {
            end--;
        }
        return value.substring(start, end);
    }
}
