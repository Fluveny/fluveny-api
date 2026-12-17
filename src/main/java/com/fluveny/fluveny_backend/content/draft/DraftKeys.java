package com.fluveny.fluveny_backend.content.draft;

import com.fluveny.fluveny_backend.content.publication.UnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * As chaves que o servidor gera (AD-5, histórias 8.2 e 8.3): o slug ASCII do título, ou do Tipo na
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
