package com.fluveny.fluveny_backend.content.publication;

import com.fluveny.fluveny_backend.content.RemoteMedia;
import com.fluveny.fluveny_backend.content.UnitStructure;
import com.fluveny.fluveny_backend.content.activity.ActivityStudentView;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.projection.StudentViewProjector;
import com.fluveny.fluveny_backend.content.validation.ContentSchemas;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Leitura do aluno sobre a versão {@code published} de cada Unidade (história 1.7). Tudo passa pelo
 * {@link StudentViewProjector}: nenhum campo {@code x-fluveny-secret} sai daqui.
 *
 * <p>Estágios liberados: sem sessão, só o primeiro Estágio da Unidade de menor {@code order}; os
 * demais respondem {@code 401 UNAUTHENTICATED}. Com sessão de Aluno, todos os Estágios publicados
 * (AD-6, história 2.4). A sequência ({@code STAGE_LOCKED}, história 2.5) vale onde o Progresso é
 * gravado, em {@code learning}, e não aqui: {@code content} não lê o Progresso (AD-3) e a visão do
 * aluno não tem segredo. A regra fica aqui porque a rota é {@code @PublicRoute}.
 */
@Service
public class PublishedUnits {

    private static final int CACHE_SIZE = 64;

    private final UnitVersionStore versions;

    private final UnitPointerStore pointers;

    private final StudentViewProjector projector;

    /** Versões já lidas, por id. São imutáveis, então o cache nunca fica velho. */
    private final Map<String, JsonNode> parsed =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, JsonNode> eldest) {
                    return size() > CACHE_SIZE;
                }
            };

    PublishedUnits(
            UnitVersionStore versions, UnitPointerStore pointers, StudentViewProjector projector) {
        this.versions = versions;
        this.pointers = pointers;
        this.projector = projector;
    }

    /** As Unidades publicadas, por {@code order}. */
    public List<StudentViews.UnitListItem> list() {
        return published().stream()
                .map(unit ->
                        new StudentViews.UnitListItem(
                                unit.unitKey(),
                                unit.order(),
                                title(unit.unit()),
                                unit.stages().isEmpty(),
                                unit.versionId()))
                .toList();
    }

    /** O resumo da Unidade publicada; {@code 404} se ela não tem versão publicada. */
    public StudentViews.Unit unit(String unitKey) {
        ContentKeys.key(unitKey);
        Published unit = find(unitKey);
        List<StudentViews.StageSummary> stages = new ArrayList<>();
        for (JsonNode stage : unit.stages()) {
            stages.add(
                    new StudentViews.StageSummary(
                            stage.get("stageKey").asString(),
                            title(stage),
                            stage.get("activities").size()));
        }
        List<StudentViews.UsefulExpression> expressions = new ArrayList<>();
        for (JsonNode expression : unit.unit().path("usefulExpressions")) {
            expressions.add(this.projector.read(expression, StudentViews.UsefulExpression.class));
        }
        return new StudentViews.Unit(
                unit.versionId(),
                unit.unitKey(),
                unit.order(),
                title(unit.unit()),
                stages.isEmpty(),
                stages,
                expressions);
    }

    /**
     * O Estágio com as Atividades na visão do aluno.
     *
     * @param student se a requisição tem sessão de Aluno (conta {@code ACTIVE}): libera todos os
     *     Estágios publicados
     * @throws ApiException {@code 404} se a Unidade ou o Estágio não existem na versão publicada;
     *     {@code 401 UNAUTHENTICATED} se o Estágio não está liberado
     */
    public StudentViews.Stage stage(String unitKey, String stageKey, boolean student) {
        ContentKeys.key(unitKey);
        ContentKeys.key(stageKey);
        Published unit = find(unitKey);
        JsonNode stage =
                unit.stages().stream()
                        .filter(candidate -> stageKey.equals(candidate.get("stageKey").asString()))
                        .findFirst()
                        .orElseThrow(() ->
                                new ApiException(
                                        HttpStatus.NOT_FOUND,
                                        "STAGE_NOT_FOUND",
                                        "O Estágio não existe na Unidade publicada."));
        if (!student && !isUnlocked(unit, stageKey)) {
            throw new ApiException(
                    ErrorCode.UNAUTHENTICATED,
                    "Entre na sua conta para acessar os próximos Estágios.");
        }
        List<ActivityStudentView> activities = new ArrayList<>();
        for (JsonNode activity : stage.get("activities")) {
            activities.add(this.projector.activity(activity));
        }
        JsonNode completion = stage.get("completion");
        Set<String> mediaKeys = new HashSet<>();
        collectMediaKeys(stage.get("activities"), mediaKeys);
        return new StudentViews.Stage(
                unit.versionId(),
                stageKey,
                title(stage),
                activities,
                completion == null ? null : this.projector.read(completion, ContentText.class),
                RemoteMedia.pick(mediaKeys, unit.remoteMedia()));
    }

    /** Todo {@code mediaKey} em qualquer profundidade (opção da Escolha, cartaz da Leitura...). */
    static void collectMediaKeys(JsonNode node, Set<String> keys) {
        if (node.isArray()) {
            node.forEach(child -> collectMediaKeys(child, keys));
        } else if (node.isObject()) {
            for (var property : node.properties()) {
                if ("mediaKey".equals(property.getKey()) && property.getValue().isString()) {
                    keys.add(property.getValue().asString());
                } else {
                    collectMediaKeys(property.getValue(), keys);
                }
            }
        }
    }

    /**
     * A Unidade publicada de menor {@code order}: a única com Estágio liberado sem sessão (a mesma
     * regra do {@link #stage}). Vazio se nada foi publicado.
     */
    public Optional<String> firstUnitKey() {
        return published().stream().findFirst().map(Published::unitKey);
    }

    /**
     * A estrutura ordenada das Unidades publicadas, por {@code order} (história 2.5): a mesma
     * versão e ordem do {@link #list()}, com as {@code activityKey}s de cada Estágio e o catálogo
     * de Badges da versão (história 3.9).
     */
    public List<UnitStructure> structures() {
        return published().stream().map(this::toStructure).toList();
    }

    /**
     * As imagens {@code remote} de todas as versões gravadas da Unidade, por {@code mediaKey}, da
     * versão mais recente para a mais antiga: a primeira URL de cada chave vale (história 8.6). Um
     * Badge ganho continua com a arte depois que ela sai da versão publicada.
     */
    public Map<String, RemoteMedia> remoteMediaOfAllVersions(String unitKey) {
        Map<String, RemoteMedia> all = new HashMap<>();
        this.versions.findByUnit(unitKey).stream()
                .sorted(
                        Comparator.comparing(UnitVersion::createdAt)
                                .thenComparing(UnitVersion::id)
                                .reversed())
                .forEach(version -> toPublished(version).remoteMedia().forEach(all::putIfAbsent));
        return all;
    }

    private UnitStructure toStructure(Published unit) {
        List<UnitStructure.Stage> stages = new ArrayList<>();
        for (JsonNode stage : unit.stages()) {
            List<String> activityKeys = new ArrayList<>();
            stage.get("activities")
                    .forEach(activity -> activityKeys.add(activity.get("activityKey").asString()));
            stages.add(
                    new UnitStructure.Stage(
                            stage.get("stageKey").asString(), title(stage), activityKeys));
        }
        List<UnitStructure.Badge> badges = new ArrayList<>();
        for (JsonNode badge : unit.unit().path("badges")) {
            JsonNode rule = badge.get("rule");
            badges.add(
                    new UnitStructure.Badge(
                            badge.get("badgeKey").asString(),
                            badge.get("name").asString(),
                            badge.get("mediaKey").asString(),
                            badge.get("criteria").asString(),
                            rule.get("type").asString(),
                            rule.path("stageKey").isString()
                                    ? rule.get("stageKey").asString()
                                    : null,
                            rule.path("n").isIntegralNumber() ? rule.get("n").asInt() : null));
        }
        return new UnitStructure(
                unit.unitKey(),
                unit.versionId(),
                unit.order(),
                title(unit.unit()),
                stages,
                badges,
                unit.remoteMedia());
    }

    /** Sem sessão: só o primeiro Estágio da Unidade publicada de menor {@code order}. */
    private boolean isUnlocked(Published unit, String stageKey) {
        Optional<Published> first = published().stream().findFirst();
        return first.isPresent()
                && first.get().unitKey().equals(unit.unitKey())
                && !unit.stages().isEmpty()
                && unit.stages().get(0).get("stageKey").asString().equals(stageKey);
    }

    private ContentText title(JsonNode document) {
        return this.projector.read(document.get("title"), ContentText.class);
    }

    private Published find(String unitKey) {
        UnitPointer pointer =
                this.pointers
                        .findById(unitKey)
                        .orElseThrow(() ->
                                new ApiException(
                                        HttpStatus.NOT_FOUND,
                                        "UNIT_NOT_FOUND",
                                        "A Unidade não existe ou ainda não foi publicada."));
        UnitVersion version =
                this.versions
                        .findById(pointer.publishedVersionId())
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Ponteiro de "
                                                + unitKey
                                                + " para versão inexistente "
                                                + pointer.publishedVersionId()));
        return toPublished(version);
    }

    private List<Published> published() {
        List<UnitPointer> all = this.pointers.findAll();
        Map<String, UnitVersion> byId =
                this.versions
                        .findAllById(all.stream().map(UnitPointer::publishedVersionId).toList())
                        .stream()
                        .collect(Collectors.toMap(UnitVersion::id, Function.identity()));
        return all.stream()
                .map(pointer -> byId.get(pointer.publishedVersionId()))
                .filter(version -> version != null)
                .map(this::toPublished)
                .sorted(Comparator.comparingInt(Published::order).thenComparing(Published::unitKey))
                .toList();
    }

    private Published toPublished(UnitVersion version) {
        JsonNode bundle;
        synchronized (this.parsed) {
            bundle = this.parsed.get(version.id());
        }
        if (bundle == null) {
            JsonNode raw = UnitBundle.MAPPER.readTree(version.canonicalJson());
            // Tudo o que fica no cache já passou pelo projetor, guiado pelo schema.
            ObjectNode projected = UnitBundle.MAPPER.createObjectNode();
            projected.set("unit", this.projector.project(raw.get("unit"), ContentSchemas.UNIT));
            ArrayNode stages = projected.putArray("stages");
            for (JsonNode stage : raw.get("stages")) {
                stages.add(this.projector.project(stage, ContentSchemas.STAGE));
            }
            // Do catálogo de mídia, só a URL das imagens remote (história 8.6): nada secreto.
            ObjectNode remote = projected.putObject("remoteMedia");
            for (var entry : raw.path("media").properties()) {
                JsonNode media = entry.getValue();
                if ("remote".equals(media.path("source").asString(null))
                        && media.path("url").isString()) {
                    remote.put(entry.getKey(), media.get("url").asString());
                }
            }
            bundle = projected;
            synchronized (this.parsed) {
                this.parsed.put(version.id(), bundle);
            }
        }
        List<JsonNode> stages = new ArrayList<>();
        bundle.get("stages").forEach(stages::add);
        Map<String, RemoteMedia> remoteMedia = new HashMap<>();
        for (var entry : bundle.get("remoteMedia").properties()) {
            remoteMedia.put(entry.getKey(), new RemoteMedia(entry.getValue().asString()));
        }
        return new Published(
                version.id(),
                version.unitKey(),
                version.order(),
                bundle.get("unit"),
                stages,
                remoteMedia);
    }

    private record Published(
            String versionId,
            String unitKey,
            int order,
            JsonNode unit,
            List<JsonNode> stages,
            Map<String, RemoteMedia> remoteMedia) {}
}
