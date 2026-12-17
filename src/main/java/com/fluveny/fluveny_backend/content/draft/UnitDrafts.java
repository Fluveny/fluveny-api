package com.fluveny.fluveny_backend.content.draft;

import com.fluveny.fluveny_backend.content.draft.DraftViews.ActivityCreated;
import com.fluveny.fluveny_backend.content.draft.DraftViews.ActivityDraft;
import com.fluveny.fluveny_backend.content.draft.DraftViews.ActivityRemoved;
import com.fluveny.fluveny_backend.content.draft.DraftViews.ActivitySaved;
import com.fluveny.fluveny_backend.content.draft.DraftViews.Draft;
import com.fluveny.fluveny_backend.content.draft.DraftViews.EditorSchema;
import com.fluveny.fluveny_backend.content.draft.DraftViews.NewKey;
import com.fluveny.fluveny_backend.content.draft.DraftViews.StageDraft;
import com.fluveny.fluveny_backend.content.draft.DraftViews.StageRemoved;
import com.fluveny.fluveny_backend.content.draft.DraftViews.StageSaved;
import com.fluveny.fluveny_backend.content.draft.DraftViews.Summary;
import com.fluveny.fluveny_backend.content.draft.DraftViews.UnitContentSaved;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.ActivityRemoval;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore.StageRemoval;
import com.fluveny.fluveny_backend.content.publication.CanonicalJson;
import com.fluveny.fluveny_backend.content.publication.ContentKeys;
import com.fluveny.fluveny_backend.content.publication.ContentProblem;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.content.publication.UnitVersionMeta;
import com.fluveny.fluveny_backend.content.publication.UnitVersionStore;
import com.fluveny.fluveny_backend.content.validation.ContentError;
import com.fluveny.fluveny_backend.content.validation.ContentSchemas;
import com.fluveny.fluveny_backend.content.validation.ContentValidator;
import com.fluveny.fluveny_backend.platform.security.SessionPrincipal;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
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
 * O rascunho de Unidade no servidor (AD-4, histórias 8.1 a 8.4): importa o pacote do repositório
 * uma vez, lê o rascunho remontado com as pendências, grava uma Atividade com controle de revisão,
 * cria e edita Unidades, cria, edita, reordena e remove Estágios e cria, reordena e remove
 * Atividades, gera chaves novas de item e entrega o schema anotado do formulário. As chaves novas
 * vêm do {@link DraftKeys} (AD-5). O pacote remontado é o mesmo {@code {unit, stages, media}} da
 * publicação, com o mesmo JSON canônico e o mesmo hash. Gravar aceita conteúdo inválido (as
 * pendências vão na resposta) e nunca publica. Tudo só funciona com {@code
 * fluveny.content.drafts-enabled}; sem ela, {@code 404 DRAFTS_DISABLED} depois da autenticação e do
 * papel, antes de tocar no banco.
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

    private final DraftKeys keys;

    private final UnitVersionStore versions;

    private final PublishUnitVersion publisher;

    private final ContentSchemas schemas;

    UnitDrafts(
            UnitDraftStore store,
            ContentValidator validator,
            DraftProperties properties,
            DraftKeys keys,
            UnitVersionStore versions,
            PublishUnitVersion publisher,
            ContentSchemas schemas) {
        this.store = store;
        this.validator = validator;
        this.properties = properties;
        this.keys = keys;
        this.versions = versions;
        this.publisher = publisher;
        this.schemas = schemas;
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
        List<UnitDraftEntry> entries = this.store.findByUnit(unitKey);
        Assembled assembled = assemble(unitKey, entries);
        UnitDraftEntry unit = assembled.unit();
        return new Draft(
                unitKey,
                parse(unit.json()),
                unit.revision(),
                unit.updatedBy(),
                unit.updatedAt(),
                assembled.stages(),
                assembled.bundle().get("media"),
                catalog(unit),
                problems(unitKey, assembled.bundle()),
                draftToken(entries));
    }

    /**
     * O token do rascunho inteiro (história 8.9): o sha256 da lista ordenada {@code
     * <_id>:<revision>} de todas as partes. Muda quando qualquer parte é gravada, criada ou
     * removida; a geração de versão recusa um token velho.
     */
    static String draftToken(List<UnitDraftEntry> entries) {
        String joined =
                entries.stream()
                        .map(entry -> entry.id() + ":" + entry.revision())
                        .sorted()
                        .collect(java.util.stream.Collectors.joining("\n"));
        return CanonicalJson.sha256Id(joined).substring("sha256:".length());
    }

    /**
     * O catálogo de mídia inteiro do rascunho (história 8.6), inclusive o que ninguém usa. Sem
     * catálogo, ou com um que não é objeto, vale vazio.
     */
    static ObjectNode catalog(UnitDraftEntry unit) {
        JsonNode media = (unit.media() == null) ? null : parse(unit.media());
        return (media instanceof ObjectNode object) ? object : MAPPER.createObjectNode();
    }

    /** As pendências do rascunho remontado agora. */
    List<ContentProblem> problemsOf(String unitKey) {
        return problems(unitKey, assemble(unitKey, this.store.findByUnit(unitKey)).bundle());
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
     * O rascunho remontado para a prévia da equipe (história 8.8), lido de uma vez: o pacote, as
     * pendências dele, a revisão da parte Unidade, as partes Estágio e Atividade (com a revisão de
     * cada uma, na mesma ordem do pacote) e a hora da última gravação de qualquer parte. Só lê.
     *
     * @param revision a revisão da parte {@code UNIT}
     * @param updatedAt a gravação mais recente entre todas as partes
     * @param stages as partes, na ordem de {@code bundle.stages}
     * @param draftToken o {@link #draftToken} das partes lidas
     */
    public record PreviewSnapshot(
            long revision,
            Instant updatedAt,
            ObjectNode bundle,
            List<StageDraft> stages,
            List<ContentProblem> problems,
            String draftToken) {}

    /**
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID} ou {@code 404
     *     DRAFT_NOT_FOUND}
     */
    public PreviewSnapshot previewSnapshot(String unitKey) {
        requireEnabled();
        ContentKeys.key(unitKey);
        List<UnitDraftEntry> entries = this.store.findByUnit(unitKey);
        Assembled assembled = assemble(unitKey, entries);
        Instant updatedAt =
                entries.stream()
                        .map(UnitDraftEntry::updatedAt)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(assembled.unit().updatedAt());
        return new PreviewSnapshot(
                assembled.unit().revision(),
                updatedAt,
                assembled.bundle(),
                assembled.stages(),
                problems(unitKey, assembled.bundle()),
                draftToken(entries));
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

    /** O prefixo de uma chave nova ({@link DraftKeys#KEY_PREFIX}). */
    private static final Pattern KEY_PREFIX = Pattern.compile(DraftKeys.KEY_PREFIX);

    /**
     * {@code count} chaves novas e distintas {@code <prefix>-<sufixo>} para o Painel acrescentar
     * itens a uma Atividade (história 8.4, AD-5): fora de {@code avoid} (as chaves que o Painel
     * ainda não gravou), de toda chave do rascunho, inclusive as de item dentro das Atividades, e
     * de todas as versões da Unidade. Não grava nem reserva nada; a gravação da Atividade só
     * valida.
     *
     * @param count quantas chaves, de 1 a {@link DraftKeys#MAX_COUNT}; {@code null} vale 1
     * @param avoid até {@link DraftKeys#MAX_AVOID} chaves a evitar; {@code null} vale vazia
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 400
     *     VALIDATION_FAILED} (prefixo fora do kebab-case ou com mais de {@link DraftKeys#SLUG_MAX}
     *     caracteres, {@code count} fora da faixa, {@code avoid} grande demais ou com nulo) ou
     *     {@code 404 DRAFT_NOT_FOUND}
     */
    public NewKey newKeys(String unitKey, String prefix, Integer count, List<String> avoid) {
        requireEnabled();
        ContentKeys.key(unitKey);
        if (prefix == null
                || prefix.length() > DraftKeys.SLUG_MAX
                || !KEY_PREFIX.matcher(prefix).matches()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED,
                    "O prefixo precisa estar em kebab-case, com até "
                            + DraftKeys.SLUG_MAX
                            + " caracteres.");
        }
        int n = (count == null) ? 1 : count;
        if (n < 1 || n > DraftKeys.MAX_COUNT) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED, "count vai de 1 a " + DraftKeys.MAX_COUNT + ".");
        }
        List<String> skip = (avoid == null) ? List.of() : avoid;
        if (skip.size() > DraftKeys.MAX_AVOID || skip.stream().anyMatch(Objects::isNull)) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED,
                    "avoid tem até " + DraftKeys.MAX_AVOID + " chaves, sem nulo.");
        }
        List<UnitDraftEntry> entries = this.store.findByUnit(unitKey);
        if (entries.stream().noneMatch(entry -> entry.kind() == DraftKind.UNIT)) {
            throw draftNotFound();
        }
        List<String> keys = this.keys.freeKeys(unitKey, prefix, n, skip, entries);
        return new NewKey(keys.getFirst(), keys);
    }

    /**
     * Os arquivos do JSON Schema do conteúdo, pelo caminho relativo a {@code content/schema}, com
     * as anotações {@code x-fluveny-editor}, e os Tipos que têm formulário (história 8.4).
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}
     */
    public EditorSchema editorSchema() {
        requireEnabled();
        ObjectNode files = MAPPER.createObjectNode();
        this.schemas.documents().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry ->
                        files.set(
                                entry.getKey().substring(ContentSchemas.ID_PREFIX.length()),
                                entry.getValue()));
        return new EditorSchema(
                files,
                EditorForm.TYPES,
                EditorForm.WIDGETS.stream().sorted().toList(),
                EditorForm.UNIT_PARTS);
    }

    /** Quantas vezes uma escrita que só perdeu a corrida pela revisão da Unidade é refeita. */
    static final int WRITE_ATTEMPTS = 3;

    /**
     * Cria uma Unidade vazia (história 8.2): {@code unitKey} gerado do título, {@code stages} e
     * {@code usefulExpressions} vazios, sem mídia, revisão 1.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 VALIDATION_FAILED} ou {@code 409
     *     UNIT_ORDER_TAKEN}
     */
    public Draft createUnit(String title, Integer order) {
        requireEnabled();
        String author = SessionPrincipal.current().userId();
        String text = requireTitle(title);
        int position = requireOrder(order);
        requireOrderFree(position, null);
        for (int attempt = 1; attempt <= WRITE_ATTEMPTS; attempt++) {
            String unitKey = this.keys.unitKey(text);
            ObjectNode unit = MAPPER.createObjectNode();
            unit.put("unitKey", unitKey);
            unit.put("order", position);
            unit.put("schemaVersion", 1);
            unit.put("title", text);
            unit.set("stages", MAPPER.createArrayNode());
            unit.set("usefulExpressions", MAPPER.createArrayNode());
            UnitDraftEntry entry =
                    new UnitDraftEntry(
                            unitKey, DraftKind.UNIT, unitKey, write(unit), "{}", 1, author, now());
            if (this.store.insertAll(List.of(entry))) {
                log.info("Rascunho da Unidade {} criado pelo Painel.", unitKey);
                return draft(unitKey);
            }
        }
        throw new IllegalStateException("A Unidade nova não foi gravada.");
    }

    /**
     * Troca o título e a ordem da Unidade, se {@code revision} é a gravada; o {@code unitKey} não
     * muda.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 400
     *     VALIDATION_FAILED}, {@code 404 DRAFT_NOT_FOUND}, {@code 409 UNIT_ORDER_TAKEN} ou {@code
     *     409 DRAFT_CONFLICT} (com {@code current}, a Unidade gravada)
     */
    public Draft updateUnit(String unitKey, long revision, String title, Integer order) {
        requireEnabled();
        ContentKeys.key(unitKey);
        String author = SessionPrincipal.current().userId();
        String text = requireTitle(title);
        int position = requireOrder(order);
        String id = unitId(unitKey);
        UnitDraftEntry stored = this.store.findById(id).orElseThrow(UnitDrafts::draftNotFound);
        if (stored.revision() != revision) {
            throw unitConflict(unitKey, revision);
        }
        requireOrderFree(position, unitKey);
        ObjectNode unit = (ObjectNode) parse(stored.json());
        unit.put("title", text);
        unit.put("order", position);
        this.store
                .updateIfRevision(id, revision, write(unit), author, now())
                .orElseThrow(() -> unitConflict(unitKey, revision));
        log.info("Unidade {} do rascunho gravada.", unitKey);
        return draft(unitKey);
    }

    /**
     * Grava as Expressões Úteis e os Badges da Unidade (história 8.7), se {@code revision} é a
     * gravada: só esses dois campos mudam (título, ordem, {@code stages} e {@code schemaVersion}
     * ficam). Como na Atividade, conteúdo fora do schema é gravado e volta como pendência; as
     * pendências saem do estado que esta gravação deixou. As duas listas são obrigatórias (o
     * controller recusa corpo sem elas).
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 404
     *     DRAFT_NOT_FOUND} ou {@code 409 DRAFT_CONFLICT} (com {@code current}, a Unidade gravada)
     */
    public UnitContentSaved updateUnitContent(
            String unitKey,
            long revision,
            List<JsonNode> usefulExpressions,
            List<JsonNode> badges) {
        requireEnabled();
        ContentKeys.key(unitKey);
        String author = SessionPrincipal.current().userId();
        List<UnitDraftEntry> entries = new ArrayList<>(this.store.findByUnit(unitKey));
        UnitDraftEntry stored =
                entries.stream()
                        .filter(entry -> entry.kind() == DraftKind.UNIT)
                        .findFirst()
                        .orElseThrow(UnitDrafts::draftNotFound);
        if (stored.revision() != revision) {
            throw unitConflict(unitKey, revision);
        }
        ObjectNode unit = (ObjectNode) parse(stored.json());
        unit.set("usefulExpressions", list(usefulExpressions));
        unit.set("badges", list(badges));
        String id = unitId(unitKey);
        UnitDraftEntry saved =
                this.store
                        .updateIfRevision(id, revision, write(unit), author, now())
                        .orElseThrow(() -> unitConflict(unitKey, revision));
        log.info(
                "Expressões Úteis e Badges do rascunho de {} gravados na revisão {}.",
                unitKey,
                saved.revision());
        entries.replaceAll(entry -> entry.kind() == DraftKind.UNIT ? saved : entry);
        return new UnitContentSaved(
                new Summary(
                        unitKey,
                        parse(saved.json()),
                        saved.revision(),
                        saved.updatedBy(),
                        saved.updatedAt()),
                problems(unitKey, assemble(unitKey, entries).bundle()));
    }

    /**
     * Troca a ordem dos Estágios da Unidade, se {@code revision} é a gravada. A lista precisa ter
     * exatamente os mesmos {@code stageKey}.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 404
     *     DRAFT_NOT_FOUND}, {@code 422 STAGE_ORDER_MISMATCH} ou {@code 409 DRAFT_CONFLICT}
     */
    public Draft reorderStages(String unitKey, long revision, List<String> stageKeys) {
        requireEnabled();
        ContentKeys.key(unitKey);
        String author = SessionPrincipal.current().userId();
        String id = unitId(unitKey);
        UnitDraftEntry stored = this.store.findById(id).orElseThrow(UnitDrafts::draftNotFound);
        if (stored.revision() != revision) {
            throw unitConflict(unitKey, revision);
        }
        ObjectNode unit = (ObjectNode) parse(stored.json());
        List<String> current = new ArrayList<>();
        unit.path("stages").forEach(key -> current.add(key.asString()));
        List<String> wanted = (stageKeys == null) ? List.of() : new ArrayList<>(stageKeys);
        if (wanted.stream().anyMatch(Objects::isNull)
                || !current.stream().sorted().toList().equals(wanted.stream().sorted().toList())) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "STAGE_ORDER_MISMATCH",
                    "A lista precisa ter exatamente os Estágios da Unidade, cada um uma vez.");
        }
        ArrayNode stages = MAPPER.createArrayNode();
        wanted.forEach(stages::add);
        unit.set("stages", stages);
        this.store
                .updateIfRevision(id, revision, write(unit), author, now())
                .orElseThrow(() -> unitConflict(unitKey, revision));
        log.info("Ordem dos Estágios do rascunho de {} gravada.", unitKey);
        return draft(unitKey);
    }

    /**
     * Cria um Estágio vazio no fim de {@code unit.stages}, com {@code stageKey} gerado do título; a
     * revisão da Unidade sobe 1. Não pede a revisão da Unidade (só acrescenta no fim).
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 400
     *     VALIDATION_FAILED}, {@code 404 DRAFT_NOT_FOUND} ou {@code 409 DRAFT_CONFLICT} (a Unidade
     *     mudou em todas as tentativas, sem {@code current})
     */
    public StageSaved createStage(String unitKey, String title, String completion) {
        requireEnabled();
        ContentKeys.key(unitKey);
        String author = SessionPrincipal.current().userId();
        String text = requireTitle(title);
        for (int attempt = 1; attempt <= WRITE_ATTEMPTS; attempt++) {
            List<UnitDraftEntry> entries = this.store.findByUnit(unitKey);
            UnitDraftEntry unitEntry =
                    entries.stream()
                            .filter(entry -> entry.kind() == DraftKind.UNIT)
                            .findFirst()
                            .orElseThrow(UnitDrafts::draftNotFound);
            String stageKey = this.keys.stageKey(unitKey, text, entries);
            ObjectNode stage = MAPPER.createObjectNode();
            stage.put("stageKey", stageKey);
            stage.put("title", text);
            setCompletion(stage, completion);
            stage.set("activities", MAPPER.createArrayNode());
            ObjectNode unit = (ObjectNode) parse(unitEntry.json());
            ArrayNode stages = MAPPER.createArrayNode();
            unit.path("stages").forEach(stages::add);
            stages.add(stageKey);
            unit.set("stages", stages);
            Instant at = now();
            UnitDraftEntry stageEntry =
                    new UnitDraftEntry(
                            unitKey, DraftKind.STAGE, stageKey, write(stage), null, 1, author, at);
            if (this.store
                    .insertStage(stageEntry, unitEntry.revision(), write(unit), author, at)
                    .isPresent()) {
                log.info("Estágio {} criado no rascunho de {}.", stageKey, unitKey);
                return stageSaved(unitKey, stageKey);
            }
        }
        throw unitChanged();
    }

    /**
     * Troca o título e a frase de conclusão do Estágio, se {@code revision} é a gravada; o {@code
     * stageKey} e as Atividades não mudam. {@code completion} ausente mantém a frase gravada (que
     * pode ter as formas {@code {he, she, they}}); vazio tira a frase.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 400
     *     VALIDATION_FAILED}, {@code 404 DRAFT_NOT_FOUND}, {@code 404 STAGE_NOT_FOUND} ou {@code
     *     409 DRAFT_CONFLICT} (com {@code current}, o Estágio gravado)
     */
    public StageSaved updateStage(
            String unitKey, String stageKey, long revision, String title, String completion) {
        requireEnabled();
        ContentKeys.key(unitKey);
        ContentKeys.key(stageKey);
        String author = SessionPrincipal.current().userId();
        String text = requireTitle(title);
        UnitDraftEntry stored = findStage(unitKey, stageKey);
        if (stored.revision() != revision) {
            throw stageConflict(unitKey, stageKey, revision);
        }
        ObjectNode stage = (ObjectNode) parse(stored.json());
        stage.put("title", text);
        if (completion != null) {
            setCompletion(stage, completion);
        }
        this.store
                .updateIfRevision(stored.id(), revision, write(stage), author, now())
                .orElseThrow(() -> stageConflict(unitKey, stageKey, revision));
        log.info("Estágio {} do rascunho de {} gravado.", stageKey, unitKey);
        return stageSaved(unitKey, stageKey);
    }

    /**
     * Remove o Estágio, se {@code revision} é a gravada, com as Atividades dele, e tira o {@code
     * stageKey} de {@code unit.stages}; a revisão da Unidade sobe 1. Tudo numa transação.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 404
     *     DRAFT_NOT_FOUND}, {@code 404 STAGE_NOT_FOUND} ou {@code 409 DRAFT_CONFLICT}; nada é
     *     removido
     */
    public StageRemoved removeStage(String unitKey, String stageKey, long revision) {
        requireEnabled();
        ContentKeys.key(unitKey);
        ContentKeys.key(stageKey);
        String author = SessionPrincipal.current().userId();
        UnitDraftEntry stored = findStage(unitKey, stageKey);
        if (stored.revision() != revision) {
            throw stageConflict(unitKey, stageKey, revision);
        }
        List<String> activityKeys = new ArrayList<>(keys(parse(stored.json()).path("activities")));
        for (int attempt = 1; attempt <= WRITE_ATTEMPTS; attempt++) {
            UnitDraftEntry unitEntry =
                    this.store.findById(unitId(unitKey)).orElseThrow(UnitDrafts::draftNotFound);
            ObjectNode unit = (ObjectNode) parse(unitEntry.json());
            ArrayNode stages = MAPPER.createArrayNode();
            unit.path("stages")
                    .forEach(key -> {
                        if (!stageKey.equals(key.asString(null))) {
                            stages.add(key);
                        }
                    });
            unit.set("stages", stages);
            StageRemoval removal =
                    this.store.removeStage(
                            unitKey,
                            stageKey,
                            revision,
                            activityKeys,
                            unitEntry.revision(),
                            write(unit),
                            author,
                            now());
            switch (removal.outcome()) {
                case REMOVED -> {
                    log.info(
                            "Estágio {} removido do rascunho de {}, com {} Atividade(s).",
                            stageKey,
                            unitKey,
                            removal.removedActivities());
                    return new StageRemoved(
                            removal.removedActivities(),
                            removal.unit().revision(),
                            problems(
                                    unitKey,
                                    assemble(unitKey, this.store.findByUnit(unitKey)).bundle()));
                }
                case STAGE_CHANGED -> throw stageConflict(unitKey, stageKey, revision);
                case UNIT_CHANGED -> {
                    // Outra gravação subiu a revisão da Unidade: lê de novo e refaz.
                }
            }
        }
        throw unitChanged();
    }

    /**
     * Cria uma Atividade vazia do Tipo ({@code {type, activityKey}}) no fim do Estágio, com {@code
     * activityKey} gerado do Tipo; a revisão do Estágio sobe 1. Não pede a revisão do Estágio (só
     * acrescenta no fim). As pendências do Tipo vêm da validação do rascunho.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 422
     *     UNSUPPORTED_ACTIVITY_TYPE}, {@code 404 DRAFT_NOT_FOUND}, {@code 404 STAGE_NOT_FOUND} ou
     *     {@code 409 DRAFT_CONFLICT} (o Estágio mudou em todas as tentativas, sem {@code current})
     */
    public ActivityCreated createActivity(String unitKey, String stageKey, String type) {
        requireEnabled();
        ContentKeys.key(unitKey);
        ContentKeys.key(stageKey);
        String author = SessionPrincipal.current().userId();
        requireCreatableType(type);
        for (int attempt = 1; attempt <= WRITE_ATTEMPTS; attempt++) {
            List<UnitDraftEntry> entries = this.store.findByUnit(unitKey);
            UnitDraftEntry stageEntry = stageIn(entries, unitKey, stageKey);
            String activityKey = this.keys.activityKey(unitKey, type, entries);
            ObjectNode activity = MAPPER.createObjectNode();
            activity.put("type", type);
            activity.put("activityKey", activityKey);
            ObjectNode stage = (ObjectNode) parse(stageEntry.json());
            ArrayNode activities = MAPPER.createArrayNode();
            stage.path("activities").forEach(activities::add);
            activities.add(activityKey);
            stage.set("activities", activities);
            Instant at = now();
            UnitDraftEntry activityEntry =
                    new UnitDraftEntry(
                            unitKey,
                            DraftKind.ACTIVITY,
                            activityKey,
                            write(activity),
                            null,
                            1,
                            author,
                            at);
            Optional<UnitDraftEntry> saved =
                    this.store.insertActivity(
                            activityEntry,
                            stageKey,
                            stageEntry.revision(),
                            write(stage),
                            author,
                            at);
            if (saved.isPresent()) {
                log.info(
                        "Atividade {} ({}) criada no Estágio {} do rascunho de {}.",
                        activityKey,
                        type,
                        stageKey,
                        unitKey);
                return new ActivityCreated(
                        activityView(activityEntry),
                        saved.get().revision(),
                        problems(
                                unitKey,
                                assemble(unitKey, this.store.findByUnit(unitKey)).bundle()));
            }
        }
        throw stageChanged();
    }

    /**
     * Troca a ordem das Atividades do Estágio, se {@code revision} é a do Estágio. A lista precisa
     * ter exatamente os mesmos {@code activityKey}.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 404
     *     DRAFT_NOT_FOUND}, {@code 404 STAGE_NOT_FOUND}, {@code 422 ACTIVITY_ORDER_MISMATCH} ou
     *     {@code 409 DRAFT_CONFLICT} (com {@code current}, o Estágio gravado)
     */
    public StageSaved reorderActivities(
            String unitKey, String stageKey, long revision, List<String> activityKeys) {
        requireEnabled();
        ContentKeys.key(unitKey);
        ContentKeys.key(stageKey);
        String author = SessionPrincipal.current().userId();
        UnitDraftEntry stored = findStage(unitKey, stageKey);
        if (stored.revision() != revision) {
            throw stageConflict(unitKey, stageKey, revision);
        }
        ObjectNode stage = (ObjectNode) parse(stored.json());
        List<String> current = new ArrayList<>();
        stage.path("activities").forEach(key -> current.add(key.asString()));
        List<String> wanted = (activityKeys == null) ? List.of() : new ArrayList<>(activityKeys);
        if (wanted.stream().anyMatch(Objects::isNull)
                || !current.stream().sorted().toList().equals(wanted.stream().sorted().toList())) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "ACTIVITY_ORDER_MISMATCH",
                    "A lista precisa ter exatamente as Atividades do Estágio, cada uma uma vez.");
        }
        ArrayNode activities = MAPPER.createArrayNode();
        wanted.forEach(activities::add);
        stage.set("activities", activities);
        this.store
                .updateIfRevision(stored.id(), revision, write(stage), author, now())
                .orElseThrow(() -> stageConflict(unitKey, stageKey, revision));
        log.info(
                "Ordem das Atividades do Estágio {} do rascunho de {} gravada.", stageKey, unitKey);
        return stageSaved(unitKey, stageKey);
    }

    /**
     * Remove a Atividade do Estágio, se {@code revision} é a da Atividade, e tira o {@code
     * activityKey} de {@code stage.activities}; a revisão do Estágio sobe 1. Tudo numa transação.
     * Progresso e XP já ganhos ficam em {@code learning}, pelo {@code activityKey} (FR-29).
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 404
     *     DRAFT_NOT_FOUND}, {@code 404 STAGE_NOT_FOUND}, {@code 404 ACTIVITY_NOT_FOUND} (inclusive
     *     fora do Estágio) ou {@code 409 DRAFT_CONFLICT} (com {@code current}, a Atividade
     *     gravada); nada é removido
     */
    public ActivityRemoved removeActivity(
            String unitKey, String stageKey, String activityKey, long revision) {
        requireEnabled();
        ContentKeys.key(unitKey);
        ContentKeys.key(stageKey);
        ContentKeys.key(activityKey);
        String author = SessionPrincipal.current().userId();
        String activityId = UnitDraftEntry.id(unitKey, DraftKind.ACTIVITY, activityKey);
        for (int attempt = 1; attempt <= WRITE_ATTEMPTS; attempt++) {
            UnitDraftEntry stageEntry = findStage(unitKey, stageKey);
            ObjectNode stage = (ObjectNode) parse(stageEntry.json());
            if (!keys(stage.path("activities")).contains(activityKey)) {
                throw activityNotFound();
            }
            UnitDraftEntry activity =
                    this.store.findById(activityId).orElseThrow(UnitDrafts::activityNotFound);
            if (activity.revision() != revision) {
                throw conflict(activityId, revision);
            }
            ArrayNode activities = MAPPER.createArrayNode();
            stage.path("activities")
                    .forEach(key -> {
                        if (!activityKey.equals(key.asString(null))) {
                            activities.add(key);
                        }
                    });
            stage.set("activities", activities);
            ActivityRemoval removal =
                    this.store.removeActivity(
                            unitKey,
                            stageKey,
                            activityKey,
                            revision,
                            stageEntry.revision(),
                            write(stage),
                            author,
                            now());
            switch (removal.outcome()) {
                case REMOVED -> {
                    log.info(
                            "Atividade {} removida do Estágio {} do rascunho de {}.",
                            activityKey,
                            stageKey,
                            unitKey);
                    return new ActivityRemoved(
                            removal.stage().revision(),
                            problems(
                                    unitKey,
                                    assemble(unitKey, this.store.findByUnit(unitKey)).bundle()));
                }
                case ACTIVITY_CHANGED -> throw conflict(activityId, revision);
                case STAGE_CHANGED -> {
                    // Outra gravação subiu a revisão do Estágio: lê de novo e refaz.
                }
            }
        }
        throw stageChanged();
    }

    /**
     * Só um Tipo que a publicação deste ambiente aceita ({@link PublishUnitVersion#publishable}:
     * {@code sinceAppVersion} preenchido e ≤ {@code FLUVENY_MIN_APP_VERSION}); as entradas {@code
     * <tipo>:<variante>} de {@code GET /api/v1/meta} não são Tipos.
     */
    private void requireCreatableType(String type) {
        if (type == null || type.contains(":") || !this.publisher.publishable(type)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "UNSUPPORTED_ACTIVITY_TYPE",
                    "O Tipo não pode ser criado: não existe ou a versão mínima do App deste"
                            + " ambiente não o renderiza.");
        }
    }

    /** O Estágio entre as partes, ou {@code 404}. */
    private static UnitDraftEntry stageIn(
            List<UnitDraftEntry> entries, String unitKey, String stageKey) {
        if (entries.stream().noneMatch(entry -> entry.kind() == DraftKind.UNIT)) {
            throw draftNotFound();
        }
        return entries.stream()
                .filter(entry -> entry.kind() == DraftKind.STAGE && entry.key().equals(stageKey))
                .findFirst()
                .orElseThrow(UnitDrafts::stageNotFound);
    }

    /**
     * O 409 quando o Estágio mudou em todas as tentativas de uma escrita que não envia a revisão
     * dele.
     */
    private static ApiException stageChanged() {
        return new ApiException(
                HttpStatus.CONFLICT,
                "DRAFT_CONFLICT",
                "O Estágio mudou durante a gravação; tente de novo.");
    }

    private UnitDraftEntry findStage(String unitKey, String stageKey) {
        return this.store
                .findById(UnitDraftEntry.id(unitKey, DraftKind.STAGE, stageKey))
                .orElseThrow(() -> this.store.exists(unitKey) ? stageNotFound() : draftNotFound());
    }

    private StageSaved stageSaved(String unitKey, String stageKey) {
        List<UnitDraftEntry> entries = this.store.findByUnit(unitKey);
        Assembled assembled = assemble(unitKey, entries);
        StageDraft view =
                assembled.stages().stream()
                        .filter(stage -> stage.stageKey().equals(stageKey))
                        .findFirst()
                        .orElseGet(() -> {
                            UnitDraftEntry entry =
                                    entries.stream()
                                            .filter(e ->
                                                    e.kind() == DraftKind.STAGE
                                                            && e.key().equals(stageKey))
                                            .findFirst()
                                            .orElseThrow(UnitDrafts::stageNotFound);
                            return new StageDraft(
                                    stageKey,
                                    parse(entry.json()),
                                    entry.revision(),
                                    entry.updatedBy(),
                                    entry.updatedAt(),
                                    List.of());
                        });
        return new StageSaved(
                view, assembled.unit().revision(), problems(unitKey, assembled.bundle()));
    }

    /**
     * A ordem fica livre se nenhuma outra Unidade a usa: nem um rascunho, nem a versão mais recente
     * de uma Unidade publicada sem rascunho.
     */
    private void requireOrderFree(int order, String self) {
        Set<String> drafted = new HashSet<>();
        for (UnitDraftEntry entry : this.store.findUnits()) {
            drafted.add(entry.unitKey());
            if (!entry.unitKey().equals(self)
                    && parse(entry.json()).path("order").asInt(-1) == order) {
                throw orderTaken(order);
            }
        }
        Set<String> seen = new HashSet<>();
        for (UnitVersionMeta meta : this.versions.findAllMeta()) {
            // findAllMeta vem da mais recente para a mais antiga em cada Unidade.
            if (seen.add(meta.unitKey())
                    && !drafted.contains(meta.unitKey())
                    && !meta.unitKey().equals(self)
                    && meta.order() == order) {
                throw orderTaken(order);
            }
        }
    }

    private static ApiException orderTaken(int order) {
        return new ApiException(
                HttpStatus.CONFLICT,
                "UNIT_ORDER_TAKEN",
                "Outra Unidade já tem a ordem " + order + ".");
    }

    /**
     * O 409 quando a Unidade mudou em todas as tentativas de uma escrita que não envia a revisão
     * dela.
     */
    private static ApiException unitChanged() {
        return new ApiException(
                HttpStatus.CONFLICT,
                "DRAFT_CONFLICT",
                "A Unidade mudou durante a gravação; tente de novo.");
    }

    private static String requireTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "O título não pode ficar vazio.");
        }
        return title.strip();
    }

    private static int requireOrder(Integer order) {
        if (order == null || order < 1) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "A ordem da Unidade começa em 1.");
        }
        return order;
    }

    /** Põe a frase de conclusão, ou tira se vier vazia. */
    private static void setCompletion(ObjectNode stage, String completion) {
        if (completion == null || completion.isBlank()) {
            stage.remove("completion");
        } else {
            stage.put("completion", completion.strip());
        }
    }

    private static String unitId(String unitKey) {
        return UnitDraftEntry.id(unitKey, DraftKind.UNIT, unitKey);
    }

    ApiException unitConflict(String unitKey, long revision) {
        UnitDraftEntry current = this.store.findById(unitId(unitKey)).orElse(null);
        if (current == null) {
            return draftNotFound();
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("unitKey", unitKey);
        view.put("unit", parse(current.json()));
        view.put("revision", current.revision());
        view.put("updatedBy", current.updatedBy());
        view.put("updatedAt", current.updatedAt());
        return conflictOf(revision, current.revision(), view);
    }

    private ApiException stageConflict(String unitKey, String stageKey, long revision) {
        UnitDraftEntry current =
                this.store
                        .findById(UnitDraftEntry.id(unitKey, DraftKind.STAGE, stageKey))
                        .orElse(null);
        if (current == null) {
            return stageNotFound();
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("stageKey", stageKey);
        view.put("stage", parse(current.json()));
        view.put("revision", current.revision());
        view.put("updatedBy", current.updatedBy());
        view.put("updatedAt", current.updatedAt());
        return conflictOf(revision, current.revision(), view);
    }

    private static ApiException conflictOf(long sent, long current, Map<String, Object> view) {
        return new ApiException(
                HttpStatus.CONFLICT,
                "DRAFT_CONFLICT",
                "A revisão enviada ("
                        + sent
                        + ") não é a atual ("
                        + current
                        + "); nada foi gravado.",
                Map.of("current", view));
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
        return conflictOf(revision, current.revision(), view);
    }

    /**
     * As pendências de validação do pacote, no formato da publicação, e o {@code badgeKey} que já
     * existe em outra Unidade, no rascunho ou numa versão ({@code DUPLICATE_KEY}, história 8.7): o
     * pacote sozinho não vê as outras Unidades.
     */
    private List<ContentProblem> problems(String unitKey, JsonNode bundle) {
        List<ContentProblem> problems = new ArrayList<>();
        this.validator.validateBundle(unitKey, bundle).stream()
                .map(ContentProblem::of)
                .forEach(problems::add);
        JsonNode badges = bundle.path("unit").path("badges");
        if (badges.isArray() && !badges.isEmpty()) {
            Map<String, String> others = this.keys.otherUnitsBadgeKeys(unitKey);
            for (int i = 0; i < badges.size(); i++) {
                JsonNode key = badges.get(i).path("badgeKey");
                String owner = key.isString() ? others.get(key.asString()) : null;
                if (owner != null) {
                    problems.add(
                            new ContentProblem(
                                    "units/" + unitKey + "/unit.json",
                                    "/badges/" + i + "/badgeKey",
                                    key.asString(),
                                    "DUPLICATE_KEY",
                                    "O badgeKey "
                                            + key.asString()
                                            + " já existe na Unidade "
                                            + owner
                                            + "; badgeKey é único entre as Unidades."));
                }
            }
        }
        return problems;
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
     * fora (a validação aponta). A mídia é a do catálogo do rascunho (a da importação mais as
     * imagens enviadas, história 8.6), só com as entradas referenciadas.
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
        JsonNode catalog = catalog(unitEntry);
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

    /** A lista como {@code ArrayNode}; um item {@code null} vira o {@code null} do JSON. */
    private static ArrayNode list(List<JsonNode> items) {
        ArrayNode array = MAPPER.createArrayNode();
        for (JsonNode item : items) {
            if (item == null) {
                array.addNull();
            } else {
                array.add(item.deepCopy());
            }
        }
        return array;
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

    void requireEnabled() {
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

    private static ApiException stageNotFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "STAGE_NOT_FOUND",
                "O Estágio não existe no rascunho da Unidade.");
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
