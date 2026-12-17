package com.fluveny.fluveny_backend.content;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fluveny.fluveny_backend.content.activity.Activity;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.publication.UnitPointer;
import com.fluveny.fluveny_backend.content.publication.UnitPointerStore;
import com.fluveny.fluveny_backend.content.publication.UnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitVersionMeta;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * As Versões de Unidade gravadas, publicadas ou não, e o conteúdo completo de cada uma, com os
 * campos {@code x-fluveny-secret} (AD-4, AD-6): a porta da prévia da equipe (história 4.4, FR-30)
 * para o conteúdo. Quem chama decide o que a equipe pode ver; nada daqui vai para rota do aluno.
 *
 * <p>As versões lidas ficam num cache próprio, separado do cache projetado do {@code
 * PublishedUnits}: versões são imutáveis, então o cache nunca fica velho.
 */
@Service
public class UnitVersions {

    private static final int CACHE_SIZE = 32;

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final UnitVersionStore versions;

    private final UnitPointerStore pointers;

    private final Map<String, Content> parsed =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Content> eldest) {
                    return size() > CACHE_SIZE;
                }
            };

    UnitVersions(UnitVersionStore versions, UnitPointerStore pointers) {
        this.versions = versions;
        this.pointers = pointers;
    }

    /**
     * Uma Unidade com as versões gravadas dela.
     *
     * @param publishedVersionId a versão do ponteiro {@code published}; nulo se a Unidade nunca foi
     *     publicada neste ambiente
     * @param versions da mais recente para a mais antiga
     */
    public record UnitHistory(
            String unitKey, String publishedVersionId, List<VersionMeta> versions) {

        public UnitHistory {
            Objects.requireNonNull(unitKey, "unitKey");
            versions = List.copyOf(versions);
        }
    }

    /** Uma versão gravada, sem o conteúdo. */
    public record VersionMeta(String versionId, int order, Instant createdAt) {}

    /**
     * Toda Unidade que tem versão gravada ou ponteiro, por {@code unitKey}, com as versões da mais
     * recente para a mais antiga.
     */
    public List<UnitHistory> units() {
        Map<String, String> published =
                this.pointers.findAll().stream()
                        .collect(
                                Collectors.toMap(
                                        UnitPointer::unitKey,
                                        UnitPointer::publishedVersionId,
                                        (first, second) -> first));
        Map<String, List<VersionMeta>> byUnit = new LinkedHashMap<>();
        for (UnitVersionMeta meta : this.versions.findAllMeta()) {
            byUnit.computeIfAbsent(meta.unitKey(), key -> new ArrayList<>())
                    .add(new VersionMeta(meta.id(), meta.order(), meta.createdAt()));
        }
        published.keySet().forEach(unitKey -> byUnit.computeIfAbsent(unitKey, key -> List.of()));
        return byUnit.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry ->
                        new UnitHistory(
                                entry.getKey(), published.get(entry.getKey()), entry.getValue()))
                .toList();
    }

    /**
     * Se a versão é a do ponteiro {@code published} de alguma Unidade, sem carregar o documento
     * dela: a prévia de produção recusa as outras antes de ler (e de pôr no cache).
     */
    public boolean isPublished(String versionId) {
        return this.pointers.findAll().stream()
                .anyMatch(pointer -> versionId.equals(pointer.publishedVersionId()));
    }

    /** A versão do ponteiro {@code published} da Unidade; vazio se ela nunca foi publicada. */
    public Optional<String> publishedVersionId(String unitKey) {
        return this.pointers.findById(unitKey).map(UnitPointer::publishedVersionId);
    }

    /**
     * O conteúdo completo de uma versão, com o gabarito; vazio se ela não existe.
     *
     * @param versionId {@code sha256:<hex>}, já conferido por quem chama
     */
    public Optional<Content> content(String versionId) {
        synchronized (this.parsed) {
            Content cached = this.parsed.get(versionId);
            if (cached != null) {
                return Optional.of(cached);
            }
        }
        return this.versions.findById(versionId).map(this::parse);
    }

    private Content parse(UnitVersion version) {
        JsonNode bundle = MAPPER.readTree(version.canonicalJson());
        JsonNode unit = bundle.get("unit");
        List<Stage> stages = new ArrayList<>();
        for (JsonNode stage : bundle.get("stages")) {
            List<Activity> activities = new ArrayList<>();
            for (JsonNode node : stage.get("activities")) {
                activities.add(MAPPER.treeToValue(node, Activity.class));
            }
            JsonNode completion = stage.get("completion");
            stages.add(
                    new Stage(
                            stage.get("stageKey").asString(),
                            text(stage.get("title")),
                            activities,
                            (completion == null) ? null : text(completion)));
        }
        List<UsefulExpression> expressions = new ArrayList<>();
        for (JsonNode expression : unit.path("usefulExpressions")) {
            expressions.add(MAPPER.treeToValue(expression, UsefulExpression.class));
        }
        Content content =
                new Content(
                        version.id(),
                        version.unitKey(),
                        version.order(),
                        version.createdAt(),
                        text(unit.get("title")),
                        stages,
                        expressions,
                        RemoteMedia.usedBy(bundle));
        synchronized (this.parsed) {
            this.parsed.put(version.id(), content);
        }
        return content;
    }

    private static ContentText text(JsonNode node) {
        return MAPPER.treeToValue(node, ContentText.class);
    }

    /**
     * O conteúdo completo de uma Versão de Unidade.
     *
     * @param stages na ordem do conteúdo
     * @param media as imagens {@code remote} do catálogo de mídia da versão, só com a URL, por
     *     {@code mediaKey} (história 8.6); as {@code bundled} ficam de fora
     */
    public record Content(
            String versionId,
            String unitKey,
            int order,
            Instant createdAt,
            ContentText title,
            List<Stage> stages,
            List<UsefulExpression> usefulExpressions,
            Map<String, RemoteMedia> media) {

        public Content {
            stages = List.copyOf(stages);
            usefulExpressions = List.copyOf(usefulExpressions);
            media = Collections.unmodifiableMap(new TreeMap<>(media));
        }
    }

    /**
     * Um Estágio da versão, com as Atividades completas (AD-6: a família {@code Activity}, com os
     * campos {@code x-fluveny-secret}).
     *
     * @param completion a frase do resumo do fim do Estágio; fora da resposta quando o conteúdo não
     *     tem
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name = "PreviewStage")
    public record Stage(
            @Schema(requiredMode = RequiredMode.REQUIRED) String stageKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) ContentText title,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<Activity> activities,
            ContentText completion) {

        public Stage {
            activities = List.copyOf(activities);
        }
    }

    /** Expressão Útil da Unidade (FR-14), a mesma da visão do aluno: não tem campo secreto. */
    @Schema(name = "PreviewUsefulExpression")
    public record UsefulExpression(
            @Schema(requiredMode = RequiredMode.REQUIRED) String expressionKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) ContentText term,
            @Schema(requiredMode = RequiredMode.REQUIRED) ContentText meaning,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ContentText> examples) {}
}
