package com.fluveny.fluveny_backend.content.draft;

import com.fluveny.fluveny_backend.content.draft.DraftViews.ActivityDraft;
import com.fluveny.fluveny_backend.content.draft.DraftViews.ActivitySaved;
import com.fluveny.fluveny_backend.content.draft.DraftViews.Draft;
import com.fluveny.fluveny_backend.content.draft.DraftViews.StageDraft;
import com.fluveny.fluveny_backend.content.draft.DraftViews.Summary;
import com.fluveny.fluveny_backend.content.publication.ContentKeys;
import com.fluveny.fluveny_backend.content.publication.ContentProblem;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.content.validation.ContentError;
import com.fluveny.fluveny_backend.content.validation.ContentValidator;
import com.fluveny.fluveny_backend.platform.security.SessionPrincipal;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * O rascunho de Unidade no servidor (AD-4, história 8.1): importa o pacote do repositório uma vez,
 * lê o rascunho remontado com as pendências e grava uma Atividade com controle de revisão. O pacote
 * remontado é o mesmo {@code {unit, stages, media}} da publicação, com o mesmo JSON canônico e o
 * mesmo hash. Gravar aceita conteúdo inválido (as pendências vão na resposta) e nunca publica. Tudo
 * só funciona com {@code fluveny.content.drafts-enabled}; sem ela, {@code 404 DRAFTS_DISABLED}
 * depois da autenticação e do papel, antes de tocar no banco.
 */
@Service
@EnableConfigurationProperties(DraftProperties.class)
public class UnitDrafts {

    /**
     * O resultado da importação.
     *
     * @param created se o rascunho foi gravado agora ({@code false}: já existia, nada mudou)
     */
    public record ImportResult(boolean created) {}

    private static final Logger log = LoggerFactory.getLogger(UnitDrafts.class);

    private static final JsonMapper MAPPER =
            JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    private final UnitDraftStore store;

    private final ContentValidator validator;

    private final DraftProperties properties;

    UnitDrafts(UnitDraftStore store, ContentValidator validator, DraftProperties properties) {
        this.store = store;
        this.validator = validator;
        this.properties = properties;
    }

    /** Se as rotas de rascunho estão ligadas neste ambiente. */
    public boolean enabled() {
        return this.properties.draftsEnabled();
    }

    /**
     * Importa o pacote de publicação como rascunho, só se a Unidade ainda não tem um: com rascunho,
     * devolve {@code created: false} sem olhar o pacote. Senão valida (as mesmas regras da
     * publicação, sem a compatibilidade de Tipo), separa em partes e grava todas numa transação,
     * com {@code updatedBy: import}.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 422
     *     UNIT_KEY_MISMATCH} ou {@code 422 INVALID_CONTENT} (com {@code errors}); nada é gravado
     */
    public ImportResult importBundle(String unitKey, JsonNode bundle) {
        requireEnabled();
        ContentKeys.key(unitKey);
        if (this.store.exists(unitKey)) {
            log.info("Rascunho de {} já existe: a importação não muda nada.", unitKey);
            return new ImportResult(false);
        }
        JsonNode declared = (bundle == null) ? null : bundle.path("unit").path("unitKey");
        if (declared != null && declared.isString() && !declared.asString().equals(unitKey)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "UNIT_KEY_MISMATCH",
                    "O unitKey do pacote ("
                            + declared.asString()
                            + ") difere do unitKey do caminho ("
                            + unitKey
                            + ").");
        }
        List<ContentError> errors = this.validator.validateBundle(unitKey, bundle);
        if (!errors.isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "INVALID_CONTENT",
                    "O conteúdo tem " + errors.size() + " erro(s); nada foi gravado.",
                    Map.of("errors", errors.stream().map(ContentProblem::of).toList()));
        }
        boolean created = this.store.insertAll(decompose(unitKey, bundle, now()));
        log.info(
                "Importação do rascunho de {}: {}.",
                unitKey,
                created ? "gravado" : "já existia, nada mudou");
        return new ImportResult(created);
    }

    /** A parte {@code UNIT} de cada rascunho, pela {@code order} da Unidade e pela chave. */
    public List<Summary> list() {
        requireEnabled();
        return this.store.findUnits().stream()
                .map(entry ->
                        new Summary(
                                entry.unitKey(),
                                parse(entry.json()),
                                entry.revision(),
                                entry.updatedBy(),
                                entry.updatedAt()))
                .sorted(
                        Comparator.comparingInt((Summary summary) ->
                                        summary.unit().path("order").asInt(Integer.MAX_VALUE))
                                .thenComparing(Summary::unitKey))
                .toList();
    }

    /**
     * O rascunho remontado: a Unidade, os Estágios na ordem de {@code unit.stages}, as Atividades
     * na ordem de cada Estágio, a mídia referenciada e as pendências.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID} ou {@code 404
     *     DRAFT_NOT_FOUND}
     */
    public Draft draft(String unitKey) {
        requireEnabled();
        ContentKeys.key(unitKey);
        Assembled assembled = assemble(unitKey, this.store.findByUnit(unitKey));
        UnitDraftEntry unit = assembled.unit();
        return new Draft(
                unitKey,
                parse(unit.json()),
                unit.revision(),
                unit.updatedBy(),
                unit.updatedAt(),
                assembled.stages(),
                assembled.bundle().get("media"),
                problems(unitKey, assembled.bundle()));
    }

    /**
     * O pacote {@code {unit, stages, media}} do rascunho, igual ao da publicação.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID} ou {@code 404
     *     DRAFT_NOT_FOUND}
     */
    public ObjectNode bundle(String unitKey) {
        requireEnabled();
        ContentKeys.key(unitKey);
        return assemble(unitKey, this.store.findByUnit(unitKey)).bundle();
    }

    /**
     * Grava uma Atividade do rascunho, se {@code revision} é a gravada. Conteúdo incompleto é
     * gravado; as pendências do rascunho inteiro vão na resposta.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 400
     *     VALIDATION_FAILED} (Atividade que não é objeto), {@code 404 DRAFT_NOT_FOUND}, {@code 404
     *     ACTIVITY_NOT_FOUND}, {@code 422 ACTIVITY_KEY_MISMATCH}, {@code 422 ACTIVITY_TYPE_CHANGED}
     *     ou {@code 409 DRAFT_CONFLICT} (com {@code current}, a Atividade gravada)
     */
    public ActivitySaved saveActivity(
            String unitKey, String activityKey, long revision, JsonNode activity) {
        requireEnabled();
        ContentKeys.key(unitKey);
        ContentKeys.key(activityKey);
        String author = SessionPrincipal.current().userId();
        if (activity == null || !activity.isObject()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED, "A Atividade precisa ser um objeto JSON.");
        }
        String id = UnitDraftEntry.id(unitKey, DraftKind.ACTIVITY, activityKey);
        UnitDraftEntry stored =
                this.store
                        .findById(id)
                        .orElseThrow(() ->
                                this.store.exists(unitKey) ? activityNotFound() : draftNotFound());
        if (!activityKey.equals(activity.path("activityKey").asString(null))) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "ACTIVITY_KEY_MISMATCH",
                    "O activityKey da Atividade difere do activityKey do caminho ("
                            + activityKey
                            + "); a chave não muda.");
        }
        String type = parse(stored.json()).path("type").asString(null);
        if (!Objects.equals(type, activity.path("type").asString(null))) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "ACTIVITY_TYPE_CHANGED",
                    "O Tipo da Atividade (" + type + ") não muda na gravação.");
        }
        UnitDraftEntry saved =
                this.store
                        .updateIfRevision(id, revision, write(activity), author, now())
                        .orElseThrow(() -> conflict(id, revision));
        log.info(
                "Atividade {} do rascunho de {} gravada na revisão {}.",
                activityKey,
                unitKey,
                saved.revision());
        return new ActivitySaved(
                activityView(saved),
                problems(unitKey, assemble(unitKey, this.store.findByUnit(unitKey)).bundle()));
    }

    private ApiException conflict(String id, long revision) {
        UnitDraftEntry current = this.store.findById(id).orElse(null);
        if (current == null) {
            return activityNotFound();
        }
        Map<String, Object> view = new LinkedHashMap<>();
        ActivityDraft draft = activityView(current);
        view.put("activityKey", draft.activityKey());
        view.put("type", draft.type());
        view.put("activity", draft.activity());
        view.put("revision", draft.revision());
        view.put("updatedBy", draft.updatedBy());
        view.put("updatedAt", draft.updatedAt());
        return new ApiException(
                HttpStatus.CONFLICT,
                "DRAFT_CONFLICT",
                "A revisão enviada ("
                        + revision
                        + ") não é a atual ("
                        + current.revision()
                        + "); nada foi gravado.",
                Map.of("current", view));
    }

    /** As pendências de validação do pacote, no formato da publicação. */
    private List<ContentProblem> problems(String unitKey, JsonNode bundle) {
        return this.validator.validateBundle(unitKey, bundle).stream()
                .map(ContentProblem::of)
                .toList();
    }

    /** As partes do pacote: a Unidade com a mídia, cada Estágio e cada Atividade. */
    static List<UnitDraftEntry> decompose(String unitKey, JsonNode bundle, Instant now) {
        List<UnitDraftEntry> entries = new ArrayList<>();
        entries.add(
                new UnitDraftEntry(
                        unitKey,
                        DraftKind.UNIT,
                        unitKey,
                        write(bundle.get("unit")),
                        write(bundle.get("media")),
                        1,
                        UnitDraftEntry.IMPORT,
                        now));
        for (JsonNode stage : bundle.get("stages")) {
            ObjectNode copy = (ObjectNode) stage.deepCopy();
            ArrayNode keys = MAPPER.createArrayNode();
            for (JsonNode activity : stage.path("activities")) {
                String activityKey = activity.get("activityKey").asString();
                keys.add(activityKey);
                entries.add(
                        new UnitDraftEntry(
                                unitKey,
                                DraftKind.ACTIVITY,
                                activityKey,
                                write(activity),
                                null,
                                1,
                                UnitDraftEntry.IMPORT,
                                now));
            }
            copy.set("activities", keys);
            entries.add(
                    new UnitDraftEntry(
                            unitKey,
                            DraftKind.STAGE,
                            stage.get("stageKey").asString(),
                            write(copy),
                            null,
                            1,
                            UnitDraftEntry.IMPORT,
                            now));
        }
        return entries;
    }

    /** O rascunho remontado e as vistas dos Estágios. */
    private record Assembled(UnitDraftEntry unit, ObjectNode bundle, List<StageDraft> stages) {}

    /**
     * Remonta o pacote pela ordem de {@code unit.stages} e de cada {@code stage.activities}, como o
     * {@link UnitBundle#fromDirectory}: chave repetida conta uma vez, e parte que falta fica de
     * fora (a validação aponta). A mídia é a da importação, só com as entradas referenciadas.
     */
    private static Assembled assemble(String unitKey, List<UnitDraftEntry> entries) {
        UnitDraftEntry unitEntry = null;
        Map<String, UnitDraftEntry> stageEntries = new HashMap<>();
        Map<String, UnitDraftEntry> activityEntries = new HashMap<>();
        for (UnitDraftEntry entry : entries) {
            switch (entry.kind()) {
                case UNIT -> unitEntry = entry;
                case STAGE -> stageEntries.put(entry.key(), entry);
                case ACTIVITY -> activityEntries.put(entry.key(), entry);
            }
        }
        if (unitEntry == null) {
            throw draftNotFound();
        }
        JsonNode unit = parse(unitEntry.json());
        ArrayNode stages = MAPPER.createArrayNode();
        List<StageDraft> stageViews = new ArrayList<>();
        for (String stageKey : keys(unit.path("stages"))) {
            UnitDraftEntry stageEntry = stageEntries.get(stageKey);
            if (stageEntry == null) {
                continue;
            }
            JsonNode stageJson = parse(stageEntry.json());
            ObjectNode stage = (ObjectNode) stageJson.deepCopy();
            ArrayNode activities = MAPPER.createArrayNode();
            List<ActivityDraft> activityViews = new ArrayList<>();
            for (String activityKey : keys(stageJson.path("activities"))) {
                UnitDraftEntry activityEntry = activityEntries.get(activityKey);
                if (activityEntry == null) {
                    continue;
                }
                ActivityDraft view = activityView(activityEntry);
                activities.add(view.activity());
                activityViews.add(view);
            }
            stage.set("activities", activities);
            stages.add(stage);
            stageViews.add(
                    new StageDraft(
                            stageKey,
                            stageJson,
                            stageEntry.revision(),
                            stageEntry.updatedBy(),
                            stageEntry.updatedAt(),
                            activityViews));
        }
        JsonNode catalog =
                (unitEntry.media() == null) ? MAPPER.createObjectNode() : parse(unitEntry.media());
        List<JsonNode> documents = new ArrayList<>();
        documents.add(unit);
        stages.forEach(documents::add);
        ObjectNode media = MAPPER.createObjectNode();
        for (String mediaKey : UnitBundle.referencedMedia(documents)) {
            if (catalog.has(mediaKey)) {
                media.set(mediaKey, catalog.get(mediaKey));
            }
        }
        ObjectNode bundle = MAPPER.createObjectNode();
        bundle.set("unit", unit);
        bundle.set("stages", stages);
        bundle.set("media", media);
        return new Assembled(unitEntry, bundle, stageViews);
    }

    private static Set<String> keys(JsonNode list) {
        Set<String> keys = new LinkedHashSet<>();
        list.forEach(key -> {
            if (key.isString()) {
                keys.add(key.asString());
            }
        });
        return keys;
    }

    private static ActivityDraft activityView(UnitDraftEntry entry) {
        JsonNode activity = parse(entry.json());
        return new ActivityDraft(
                entry.key(),
                activity.path("type").asString(null),
                activity,
                entry.revision(),
                entry.updatedBy(),
                entry.updatedAt());
    }

    private void requireEnabled() {
        if (!enabled()) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "DRAFTS_DISABLED",
                    "O editor de conteúdo não está ligado neste ambiente.");
        }
    }

    private static ApiException draftNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND, "DRAFT_NOT_FOUND", "A Unidade não tem rascunho.");
    }

    private static ApiException activityNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "ACTIVITY_NOT_FOUND",
                "A Atividade não existe no rascunho da Unidade.");
    }

    private static JsonNode parse(String json) {
        return MAPPER.readTree(json);
    }

    private static String write(JsonNode node) {
        return MAPPER.writeValueAsString(node);
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
