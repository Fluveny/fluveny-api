package com.fluveny.fluveny_backend.content.validation;

import com.fluveny.fluveny_backend.content.activity.AvatarActivity;
import com.fluveny.fluveny_backend.content.activity.AvatarFeature;
import com.fluveny.fluveny_backend.content.activity.BuildActivity;
import com.fluveny.fluveny_backend.content.activity.CardsActivity;
import com.fluveny.fluveny_backend.content.activity.ChoiceActivity;
import com.fluveny.fluveny_backend.content.activity.DialogueActivity;
import com.fluveny.fluveny_backend.content.activity.ExpressionActivity;
import com.fluveny.fluveny_backend.content.activity.FreeActivity;
import com.fluveny.fluveny_backend.content.activity.GapsActivity;
import com.fluveny.fluveny_backend.content.activity.GrammarActivity;
import com.fluveny.fluveny_backend.content.activity.MatchActivity;
import com.fluveny.fluveny_backend.content.activity.ReadingActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.content.activity.SwipeActivity;
import com.fluveny.fluveny_backend.content.activity.SwipeItem;
import com.fluveny.fluveny_backend.content.activity.VennActivity;
import com.networknt.schema.Error;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Valida o Conteúdo Estruturado (FR-29, AD-4, AD-5): o JSON Schema de {@code content/schema/} e as
 * regras que ele não expressa (resposta aceita, mídia no manifesto, variantes de pronome,
 * formatação, chaves únicas e arquivos de Estágio). Devolve todos os erros de uma vez, cada um com
 * arquivo, ponteiro JSON, chave e regra. Roda nos testes, portanto na CI ({@code
 * ContentUnitsTest}).
 */
public final class ContentValidator {

    static final String UNIT_FILE = "unit.json";

    static final String STAGES_DIR = "stages";

    static final String MEDIA_FILE = "media.json";

    static final String UNITS_DIR = "units";

    private static final String JSON = ".json";

    private static final JsonMapper MAPPER =
            JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    /**
     * Chaves únicas dentro da própria lista (a da opção, a das Expressões Úteis, a da fala, a do
     * bloco de cartões e do Build a Sentence, a da resposta do Associar, a da palavra do banco das
     * Lacunas, as das três abas do Grammar Time, as do cartaz e do verbete da Leitura e a do Badge
     * no catálogo da Unidade, história 3.9). O {@code itemKey}, inclusive o do cartão, já é único
     * na Unidade inteira, menos o do Swipe (veja {@link #UNIT_SCOPED_KEYS}).
     */
    private static final Set<String> LIST_SCOPED_KEYS =
            Set.of(
                    "optionKey",
                    "expressionKey",
                    "lineKey",
                    "blockKey",
                    "responseKey",
                    "wordKey",
                    "sentenceKey",
                    "ruleKey",
                    "exampleKey",
                    "posterKey",
                    "entryKey",
                    "badgeKey");

    /**
     * Chaves únicas na Unidade inteira (AD-5), cada uma no próprio espaço. O {@code itemKey} do
     * Swipe (história 3.4) fica de fora: ele é o nome da Variável {@code {likes.<itemKey>}}, e o
     * mesmo item em dois Swipes é o mesmo gosto. Ele é único só na Atividade ({@link
     * #checkSwipeShape}).
     */
    private static final Set<String> UNIT_SCOPED_KEYS = Set.of("activityKey", "itemKey");

    /**
     * A regra de resposta aceita de cada Tipo (FR-29). Todo {@code type} da união do schema precisa
     * de uma; o construtor falha se faltar.
     */
    private static final Map<String, ActivityRule> ACCEPTED_ANSWER_RULES =
            Map.of(
                    ChoiceActivity.TYPE,
                    ContentValidator::checkChoiceAnswer,
                    SpeechActivity.TYPE,
                    ContentValidator::checkSpeechAnswer,
                    MatchActivity.TYPE,
                    ContentValidator::checkMatchAnswer,
                    GapsActivity.TYPE,
                    ContentValidator::checkGapsAnswer,
                    FreeActivity.TYPE,
                    ContentValidator::checkFreeAnswer,
                    BuildActivity.TYPE,
                    ContentValidator::checkBuildAnswer,
                    VennActivity.TYPE,
                    ContentValidator::checkVennAnswer);

    /**
     * Os Tipos expositivos (histórias 1.13, 1.14, 1.19, 3.2, 3.3 e 3.4): sem Answer, sem regra de
     * resposta aceita e sem Tentativa; a conclusão é por {@code completions}. Ficam fora da
     * exigência de {@link #ACCEPTED_ANSWER_RULES}, e o {@code ActivityFidelityTest} dispensa o
     * Answer deles.
     */
    public static final Set<String> EXPOSITORY_TYPES =
            Set.of(
                    DialogueActivity.TYPE,
                    CardsActivity.TYPE,
                    ExpressionActivity.TYPE,
                    GrammarActivity.TYPE,
                    AvatarActivity.TYPE,
                    ReadingActivity.TYPE,
                    SwipeActivity.TYPE);

    /** Regras de um Tipo que o JSON Schema não expressa, além da resposta aceita. */
    private static final Map<String, ActivityRule> TYPE_RULES =
            Map.ofEntries(
                    Map.entry(ChoiceActivity.TYPE, ContentValidator::checkChoiceVariant),
                    Map.entry(DialogueActivity.TYPE, ContentValidator::checkDialogueAsks),
                    Map.entry(ExpressionActivity.TYPE, ContentValidator::checkExpressionTerm),
                    Map.entry(SpeechActivity.TYPE, ContentValidator::checkSpeechWords),
                    Map.entry(GapsActivity.TYPE, ContentValidator::checkGapsShape),
                    Map.entry(FreeActivity.TYPE, ContentValidator::checkFreeShape),
                    Map.entry(GrammarActivity.TYPE, ContentValidator::checkGrammarHighlight),
                    Map.entry(AvatarActivity.TYPE, ContentValidator::checkAvatarShape),
                    Map.entry(ReadingActivity.TYPE, ContentValidator::checkReadingShape),
                    Map.entry(SwipeActivity.TYPE, ContentValidator::checkSwipeShape),
                    Map.entry(BuildActivity.TYPE, ContentValidator::checkBuildShape),
                    Map.entry(VennActivity.TYPE, ContentValidator::checkVennShape));

    /** Regras de um Tipo que dependem do manifesto de mídia ({@code kind}, {@code source}). */
    private static final Map<String, MediaRule> MEDIA_RULES =
            Map.of(
                    ChoiceActivity.TYPE,
                    ContentValidator::checkChoiceMedia,
                    ReadingActivity.TYPE,
                    ContentValidator::checkReadingMedia);

    /** As três formas da Leitura, na ordem do schema (história 3.3). */
    private static final List<String> READING_SHAPES = List.of("paragraphs", "posters", "entries");

    /** A regra do Badge de conclusão da Unidade (história 3.9). */
    private static final String UNIT_COMPLETED_RULE = "UNIT_COMPLETED";

    /** As opções do V/F, nessa ordem (história 3.1). */
    private static final List<String> TRUE_FALSE_OPTIONS = List.of("true", "false");

    /**
     * Um termo {@code [[texto|expressionKey]]}. Marcação malformada (texto ou chave em branco) e
     * chave fora das {@code usefulExpressions} são do {@link MarkupChecker} ({@code
     * INVALID_MARKUP}).
     */
    private static final Pattern TERM = Pattern.compile("\\[\\[([^\\[\\]|]*)\\|([^\\[\\]|]*)]]");

    /** Um placeholder, com o mesmo padrão do {@code ContentRenderer}. */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}\\s]+)}");

    /** O prefixo dos placeholders do avatar ({@code {avatar.<field>}}, história 3.2). */
    private static final String AVATAR_PREFIX = "avatar.";

    /** O prefixo dos placeholders dos gostos ({@code {likes.<item>}}, história 3.4). */
    private static final String LIKES_PREFIX = "likes.";

    /** O formato do {@code itemKey} do Swipe, o de {@code {likes.<item>}}. */
    private static final Pattern SWIPE_ITEM_KEY = Pattern.compile(SwipeItem.ITEM_KEY_PATTERN);

    /** Uma lacuna das Lacunas: três ou mais {@code _}. */
    private static final Pattern GAP = Pattern.compile("_{3,}");

    /** As variantes de pronome, na ordem do texto. */
    private static final List<String> PRONOUNS = List.of("he", "she", "they");

    /** Uma letra ou um número: o que faz uma palavra contar no critério da Fala. */
    private static final Pattern WORD_CHAR = Pattern.compile("[\\p{L}\\p{N}]");

    private final ContentSchemas schemas;

    private final SchemaWalker walker;

    private final MarkupChecker markup;

    private final Set<String> activityTypes;

    public ContentValidator(ContentSchemas schemas) {
        this.schemas = schemas;
        this.walker = new SchemaWalker(schemas);
        this.markup = new MarkupChecker(schemas.placeholderGrammar());
        this.activityTypes = schemas.activityTypes();
        Set<String> missing = new HashSet<>(this.activityTypes);
        missing.removeAll(ACCEPTED_ANSWER_RULES.keySet());
        missing.removeAll(EXPOSITORY_TYPES);
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Tipo sem regra de resposta aceita no ContentValidator: " + missing);
        }
        Set<String> both = new HashSet<>(EXPOSITORY_TYPES);
        both.retainAll(ACCEPTED_ANSWER_RULES.keySet());
        if (!both.isEmpty()) {
            throw new IllegalStateException(
                    "Tipo expositivo com regra de resposta aceita no ContentValidator: " + both);
        }
    }

    /** Validador com os schemas de {@code schemaDir} ({@code content/schema/}). */
    public static ContentValidator forSchemaDir(Path schemaDir) {
        return new ContentValidator(ContentSchemas.load(schemaDir));
    }

    /** Os Tipos que têm regra de resposta aceita. */
    static Set<String> acceptedAnswerTypes() {
        return ACCEPTED_ANSWER_RULES.keySet();
    }

    /**
     * Valida uma pasta de conteúdo inteira: {@code media.json} e cada {@code units/<unitKey>/}. Os
     * arquivos do relatório são relativos a {@code contentRoot}.
     */
    public List<ContentError> validate(Path contentRoot) {
        Report report = new Report(contentRoot);
        Map<String, JsonNode> media = readManifest(contentRoot.resolve(MEDIA_FILE), report);
        Path units = contentRoot.resolve(UNITS_DIR);
        Map<Long, List<Located>> orders = new TreeMap<>();
        Map<String, List<Located>> badgeKeys = new TreeMap<>();
        if (Files.isDirectory(units)) {
            for (Path entry : list(units)) {
                if (!Files.isDirectory(entry)) {
                    report.add(
                            entry,
                            "",
                            null,
                            ContentRule.UNEXPECTED_FILE,
                            "Arquivo solto em "
                                    + UNITS_DIR
                                    + "/: cada Unidade é uma pasta "
                                    + UNITS_DIR
                                    + "/<unitKey>/.");
                    continue;
                }
                JsonNode unit = checkUnitDir(entry, new Scope(media), report);
                JsonNode badges = (unit == null) ? null : unit.path("badges");
                if (badges != null && badges.isArray()) {
                    for (int i = 0; i < badges.size(); i++) {
                        JsonNode badgeKey = badges.get(i).path("badgeKey");
                        if (badgeKey.isString()) {
                            badgeKeys
                                    .computeIfAbsent(badgeKey.asString(), key -> new ArrayList<>())
                                    .add(
                                            new Located(
                                                    report.name(entry.resolve(UNIT_FILE)),
                                                    "/badges/" + i + "/badgeKey",
                                                    unit.path("unitKey").asString(null)));
                        }
                    }
                }
                if (unit != null && unit.path("order").isIntegralNumber()) {
                    orders.computeIfAbsent(unit.get("order").asLong(), order -> new ArrayList<>())
                            .add(
                                    new Located(
                                            report.name(entry.resolve(UNIT_FILE)),
                                            "/order",
                                            unit.path("unitKey").asString(null)));
                }
            }
        }
        orders.forEach((order, places) -> {
            if (places.size() > 1) {
                for (Located place : places) {
                    report.add(
                            place.file(),
                            place.pointer(),
                            place.name(),
                            ContentRule.DUPLICATE_KEY,
                            "O order "
                                    + order
                                    + " se repete em "
                                    + places.size()
                                    + " Unidades; ele precisa ser único.");
                }
            }
        });
        // O índice de badges é único por (userId, badgeKey): a chave é única entre Unidades (3.15).
        badgeKeys.forEach((badgeKey, places) -> {
            Set<String> files = new HashSet<>();
            places.forEach(place -> files.add(place.file()));
            if (files.size() > 1) {
                for (Located place : places) {
                    report.add(
                            place.file(),
                            place.pointer(),
                            badgeKey,
                            ContentRule.DUPLICATE_KEY,
                            "O badgeKey "
                                    + badgeKey
                                    + " se repete em "
                                    + files.size()
                                    + " Unidades; ele precisa ser único entre as Unidades.");
                }
            }
        });
        return report.errors();
    }

    /**
     * Valida uma pasta de Unidade contra o manifesto de mídia. Os arquivos do relatório são
     * relativos à pasta pai da Unidade.
     */
    public List<ContentError> validateUnit(Path unitDir, Path mediaManifest) {
        Report report = new Report(unitDir.toAbsolutePath().getParent());
        Map<String, JsonNode> media = readManifest(mediaManifest, report);
        checkUnitDir(unitDir, new Scope(media), report);
        return report.errors();
    }

    /**
     * Valida o pacote de publicação {@code {unit, stages[], media{}}} em memória (história 1.7),
     * com as mesmas regras da pasta. Os arquivos do relatório são os do repositório, relativos a
     * {@code content/}: {@code units/<unitKey>/unit.json}, {@code
     * units/<unitKey>/stages/<stageKey>.json} e {@code media.json}. Além das regras da pasta, o
     * pacote precisa trazer os Estágios na ordem de {@code unit.stages} e, em {@code media}, só as
     * entradas que a Unidade referencia.
     *
     * @param unitKey a Unidade do caminho da publicação; nomeia a pasta dos arquivos
     */
    public List<ContentError> validateBundle(String unitKey, JsonNode bundle) {
        Report report = new Report(Path.of(""));
        String unitDir = UNITS_DIR + "/" + unitKey + "/";
        String unitFile = unitDir + UNIT_FILE;
        if (bundle == null || !bundle.isObject()) {
            report.add(
                    "",
                    "",
                    null,
                    ContentRule.INVALID_BUNDLE,
                    "O pacote precisa ser um objeto {unit, stages, media}.");
            return report.errors();
        }
        for (String name : bundle.propertyNames()) {
            if (!BUNDLE_FIELDS.contains(name)) {
                report.add(
                        "",
                        "/" + JsonPointers.escape(name),
                        null,
                        ContentRule.INVALID_BUNDLE,
                        "Campo fora do pacote: só valem unit, stages e media.");
            }
        }

        Map<String, JsonNode> mediaEntries = new LinkedHashMap<>();
        JsonNode media = bundle.get("media");
        if (media == null) {
            report.add(
                    MEDIA_FILE, "", null, ContentRule.MISSING_FILE, "O pacote não traz o media.");
        } else {
            checkSchema(media, ContentSchemas.MEDIA, MEDIA_FILE, report);
            if (media.isObject()) {
                for (var entry : media.properties()) {
                    mediaEntries.put(entry.getKey(), entry.getValue());
                }
            }
        }

        JsonNode unit = bundle.get("unit");
        if (unit == null) {
            report.add(unitFile, "", null, ContentRule.MISSING_FILE, "O pacote não traz o unit.");
        }

        Map<String, StageDoc> stageDocs = new LinkedHashMap<>();
        List<String> bundleOrder = new ArrayList<>();
        JsonNode stages = bundle.get("stages");
        if (stages == null || !stages.isArray()) {
            report.add(
                    "",
                    "/stages",
                    null,
                    ContentRule.INVALID_BUNDLE,
                    "O pacote precisa de stages: a lista dos Estágios, na ordem de unit.stages.");
        } else {
            for (int i = 0; i < stages.size(); i++) {
                JsonNode stage = stages.get(i);
                String key = stage.path("stageKey").asString(null);
                String file =
                        unitDir + STAGES_DIR + "/" + ((key != null) ? key + JSON : "[" + i + "]");
                if (key == null) {
                    // Sem stageKey: o schema aponta a falta, e o Estágio não casa com a lista.
                    key = "[" + i + "]";
                }
                if (stageDocs.containsKey(key)) {
                    report.add(
                            file,
                            "/stageKey",
                            key,
                            ContentRule.INVALID_BUNDLE,
                            "O Estágio " + key + " aparece mais de uma vez em stages do pacote.");
                    continue;
                }
                stageDocs.put(key, new StageDoc(file, key, stage));
                bundleOrder.add(key);
            }
        }

        Scope scope = new Scope(mediaEntries);
        checkUnit(unitKey, unitFile, unit, stageDocs, scope, report);

        if (unit != null) {
            List<String> listed = new ArrayList<>();
            for (JsonNode stageKey : unit.path("stages")) {
                if (stageKey.isString() && !listed.contains(stageKey.asString())) {
                    listed.add(stageKey.asString());
                }
            }
            List<String> present = bundleOrder.stream().filter(listed::contains).toList();
            List<String> expected = listed.stream().filter(stageDocs::containsKey).toList();
            if (!present.equals(expected)) {
                report.add(
                        "",
                        "/stages",
                        null,
                        ContentRule.INVALID_BUNDLE,
                        "Os Estágios do pacote precisam vir na ordem de unit.stages: "
                                + String.join(", ", expected)
                                + ".");
            }
        }
        if (media != null && media.isObject()) {
            for (String key : new TreeSet<>(media.propertyNames())) {
                if (!scope.referencedMedia.contains(key)) {
                    report.add(
                            MEDIA_FILE,
                            "/" + JsonPointers.escape(key),
                            key,
                            ContentRule.UNREFERENCED_MEDIA,
                            "O mediaKey "
                                    + key
                                    + " não é usado pela Unidade; o pacote só traz a mídia que ela"
                                    + " referencia.");
                }
            }
        }
        return report.errors();
    }

    private static final Set<String> BUNDLE_FIELDS = Set.of("unit", "stages", "media");

    /**
     * As entradas do manifesto por {@code mediaKey} ({@code kind}, {@code source}, {@code url}).
     */
    private Map<String, JsonNode> readManifest(Path manifest, Report report) {
        JsonNode node = read(manifest, report);
        if (node == null) {
            return Map.of();
        }
        checkSchema(node, ContentSchemas.MEDIA, report.name(manifest), report);
        Map<String, JsonNode> entries = new LinkedHashMap<>();
        if (node.isObject()) {
            for (var entry : node.properties()) {
                entries.put(entry.getKey(), entry.getValue());
            }
        }
        return entries;
    }

    /** Lê a pasta da Unidade e aplica as regras. */
    private JsonNode checkUnitDir(Path unitDir, Scope scope, Report report) {
        Path unitFile = unitDir.resolve(UNIT_FILE);
        JsonNode unit = read(unitFile, report);

        Map<String, StageDoc> stageDocs = new TreeMap<>();
        Path stagesDir = unitDir.resolve(STAGES_DIR);
        if (Files.isDirectory(stagesDir)) {
            for (Path file : list(stagesDir)) {
                String name = file.getFileName().toString();
                if (Files.isRegularFile(file) && name.endsWith(JSON)) {
                    String fileKey = name.substring(0, name.length() - JSON.length());
                    stageDocs.put(
                            fileKey, new StageDoc(report.name(file), fileKey, read(file, report)));
                } else {
                    report.add(
                            file,
                            "",
                            null,
                            ContentRule.UNEXPECTED_FILE,
                            "Em "
                                    + STAGES_DIR
                                    + "/ só ficam os arquivos <stageKey>"
                                    + JSON
                                    + " (extensão em minúsculas, sem subpastas).");
                }
            }
        }
        return checkUnit(
                unitDir.getFileName().toString(),
                report.name(unitFile),
                unit,
                stageDocs,
                scope,
                report);
    }

    /**
     * As regras da Unidade sobre documentos já lidos. {@code unit} é {@code null} quando não deu
     * para ler (o erro já está no relatório); um Estágio com {@code node} nulo idem.
     *
     * @param dirName o nome da pasta da Unidade, que tem de ser o {@code unitKey}
     * @param stageDocs os Estágios por nome de arquivo (sem {@code .json})
     * @return o {@code unit.json}, ou {@code null}
     */
    private JsonNode checkUnit(
            String dirName,
            String unitFile,
            JsonNode unit,
            Map<String, StageDoc> stageDocs,
            Scope scope,
            Report report) {
        List<StageDoc> stageOrder = new ArrayList<>();

        if (unit != null) {
            scope.expressionKeys = new HashSet<>();
            checkSchema(unit, ContentSchemas.UNIT, unitFile, report);
            if (unit.path("unitKey").isString()
                    && !unit.get("unitKey").asString().equals(dirName)) {
                report.add(
                        unitFile,
                        "/unitKey",
                        unit.get("unitKey").asString(),
                        ContentRule.FILE_NAME_MISMATCH,
                        "O unitKey "
                                + unit.get("unitKey").asString()
                                + " difere do nome da pasta "
                                + dirName
                                + ".");
            }
            for (JsonNode expression : unit.path("usefulExpressions")) {
                if (expression.path("expressionKey").isString()) {
                    scope.expressionKeys.add(expression.get("expressionKey").asString());
                }
            }

            Map<String, List<Integer>> listed = new LinkedHashMap<>();
            JsonNode stages = unit.path("stages");
            for (int i = 0; i < stages.size(); i++) {
                if (stages.get(i).isString()) {
                    listed.computeIfAbsent(stages.get(i).asString(), key -> new ArrayList<>())
                            .add(i);
                }
            }
            listed.forEach((stageKey, positions) -> {
                if (positions.size() > 1) {
                    for (int position : positions) {
                        report.add(
                                unitFile,
                                "/stages/" + position,
                                stageKey,
                                ContentRule.DUPLICATE_KEY,
                                "O stageKey "
                                        + stageKey
                                        + " aparece "
                                        + positions.size()
                                        + " vezes em stages.");
                    }
                }
                StageDoc doc = stageDocs.get(stageKey);
                if (doc == null) {
                    report.add(
                            unitFile,
                            "/stages/" + positions.get(0),
                            stageKey,
                            ContentRule.STAGE_FILE_MISMATCH,
                            "O Estágio "
                                    + stageKey
                                    + " está em stages, mas falta o arquivo "
                                    + STAGES_DIR
                                    + "/"
                                    + stageKey
                                    + JSON
                                    + ".");
                } else {
                    stageOrder.add(doc);
                }
            });
            stageDocs.forEach((stageKey, doc) -> {
                if (!listed.containsKey(stageKey)) {
                    report.add(
                            doc.file(),
                            "",
                            stageKey,
                            ContentRule.STAGE_FILE_MISMATCH,
                            "O arquivo do Estágio "
                                    + stageKey
                                    + " não está em stages do "
                                    + UNIT_FILE
                                    + ".");
                    stageOrder.add(doc);
                }
            });
            checkDocument(unit, ContentSchemas.UNIT, unitFile, scope, report);
            checkBadges(unit, unitFile, scope.media, listed.keySet(), report);
        } else {
            stageOrder.addAll(stageDocs.values());
        }

        for (StageDoc doc : stageOrder) {
            JsonNode stage = doc.node();
            if (stage == null) {
                continue;
            }
            String file = doc.file();
            checkSchema(stage, ContentSchemas.STAGE, file, report);
            String fileKey = doc.fileKey();
            if (stage.path("stageKey").isString()
                    && !stage.get("stageKey").asString().equals(fileKey)) {
                report.add(
                        file,
                        "/stageKey",
                        stage.get("stageKey").asString(),
                        ContentRule.FILE_NAME_MISMATCH,
                        "O stageKey "
                                + stage.get("stageKey").asString()
                                + " difere do nome do arquivo "
                                + fileKey
                                + JSON
                                + ".");
            }
            checkDocument(stage, ContentSchemas.STAGE, file, scope, report);
            JsonNode activities = stage.path("activities");
            for (int i = 0; i < activities.size(); i++) {
                String type = activities.get(i).path("type").asString(null);
                // Tipo fora da união já é erro de schema.
                if (type != null && this.activityTypes.contains(type)) {
                    for (Map<String, ActivityRule> rules :
                            List.of(ACCEPTED_ANSWER_RULES, TYPE_RULES)) {
                        ActivityRule rule = rules.get(type);
                        if (rule != null) {
                            rule.check(activities.get(i), "/activities/" + i, file, report);
                        }
                    }
                    MediaRule mediaRule = MEDIA_RULES.get(type);
                    if (mediaRule != null) {
                        mediaRule.check(
                                activities.get(i), "/activities/" + i, file, scope.media, report);
                    }
                }
            }
        }

        checkSwipeItemReferences(unitFile, unit, stageOrder, report);

        scope.unitKeys.forEach((name, values) ->
                values.forEach((key, places) -> {
                    if (places.size() > 1) {
                        for (Located place : places) {
                            report.add(
                                    place.file(),
                                    place.pointer(),
                                    key,
                                    ContentRule.DUPLICATE_KEY,
                                    "O "
                                            + name
                                            + " "
                                            + key
                                            + " se repete na Unidade ("
                                            + places.size()
                                            + " vezes); ele precisa ser único.");
                        }
                    }
                }));
        return unit;
    }

    /**
     * O catálogo de Badges do {@code unit.json} (história 3.9, AD-9): no máximo um Badge {@code
     * UNIT_COMPLETED} ({@code DUPLICATE_BADGE_RULE}, ponteiro em cada {@code rule} repetida), e a
     * arte é imagem que vem no App ({@code MEDIA_NOT_BUNDLED_IMAGE}). {@code badgeKey} repetido é
     * {@code DUPLICATE_KEY} ({@link #LIST_SCOPED_KEYS}); {@code mediaKey} fora do manifesto, {@code
     * MEDIA_NOT_FOUND}; {@code rule} desconhecida, erro de schema. O {@code stageKey} da regra
     * precisa estar em {@code stages} da Unidade ({@code BADGE_STAGE_NOT_FOUND}, história 3.15).
     */
    private static void checkBadges(
            JsonNode unit,
            String unitFile,
            Map<String, JsonNode> media,
            Set<String> stageKeys,
            Report report) {
        JsonNode badges = unit.path("badges");
        if (!badges.isArray()) {
            // badges fora do formato já é erro de schema.
            return;
        }
        List<Integer> unitCompleted = new ArrayList<>();
        for (int i = 0; i < badges.size(); i++) {
            JsonNode badge = badges.get(i);
            if (UNIT_COMPLETED_RULE.equals(badge.path("rule").path("type").asString(null))) {
                unitCompleted.add(i);
            }
            JsonNode stageKey = badge.path("rule").path("stageKey");
            if (stageKey.isString() && !stageKeys.contains(stageKey.asString())) {
                report.add(
                        unitFile,
                        "/badges/" + i + "/rule/stageKey",
                        stageKey.asString(),
                        ContentRule.BADGE_STAGE_NOT_FOUND,
                        "O Estágio "
                                + stageKey.asString()
                                + " da regra do Badge não está em stages da Unidade.");
            }
            JsonNode mediaKey = badge.path("mediaKey");
            JsonNode entry = mediaKey.isString() ? media.get(mediaKey.asString()) : null;
            if (entry != null
                    && (!"image".equals(entry.path("kind").asString(null))
                            || !"bundled".equals(entry.path("source").asString(null)))) {
                report.add(
                        unitFile,
                        "/badges/" + i + "/mediaKey",
                        mediaKey.asString(),
                        ContentRule.MEDIA_NOT_BUNDLED_IMAGE,
                        "A arte do Badge precisa ser kind image e source bundled.");
            }
        }
        if (unitCompleted.size() > 1) {
            for (int i : unitCompleted) {
                report.add(
                        unitFile,
                        "/badges/" + i + "/rule",
                        badges.get(i).path("badgeKey").asString(null),
                        ContentRule.DUPLICATE_BADGE_RULE,
                        "A Unidade tem "
                                + unitCompleted.size()
                                + " Badges UNIT_COMPLETED; ela concede no máximo um.");
            }
        }
    }

    /**
     * Gosto que não existe (histórias 3.8 e 3.11): todo {@code whenLikes} (Escolha, Fala, Lacunas,
     * Extra Help), todo {@code swipeItemKey} (Diagrama de Venn) e todo placeholder {@code
     * {likes.<item>}} da gramática, em qualquer texto da Unidade, aponta para o {@code itemKey} de
     * um cartão de algum Swipe da mesma Unidade; senão o gosto nunca teria valor e a entrada nunca
     * se aplicaria ({@code UNKNOWN_SWIPE_ITEM}). Valor fora do formato do {@code itemKey} fica só
     * no erro de schema ou no {@code UNKNOWN_PLACEHOLDER}.
     */
    private static void checkSwipeItemReferences(
            String unitFile, JsonNode unit, List<StageDoc> stages, Report report) {
        Set<String> items = new HashSet<>();
        for (StageDoc doc : stages) {
            if (doc.node() == null) {
                continue;
            }
            for (JsonNode activity : doc.node().path("activities")) {
                if (SwipeActivity.TYPE.equals(activity.path("type").asString(null))) {
                    for (JsonNode item : activity.path("items")) {
                        if (item.path("itemKey").isString()) {
                            items.add(item.get("itemKey").asString());
                        }
                    }
                }
            }
        }
        if (unit != null) {
            findSwipeItemReferences(unit, unit, "", unitFile, items, report);
        }
        for (StageDoc doc : stages) {
            if (doc.node() != null) {
                findSwipeItemReferences(doc.node(), doc.node(), "", doc.file(), items, report);
            }
        }
    }

    private static void findSwipeItemReferences(
            JsonNode document,
            JsonNode node,
            String pointer,
            String file,
            Set<String> items,
            Report report) {
        if (node.isObject()) {
            for (var property : node.properties()) {
                String child = pointer + "/" + JsonPointers.escape(property.getKey());
                JsonNode value = property.getValue();
                if (SWIPE_ITEM_REFERENCES.contains(property.getKey()) && value.isString()) {
                    String itemKey = value.asString();
                    if (isSwipeItemKey(itemKey) && !items.contains(itemKey)) {
                        report.add(
                                file,
                                child,
                                JsonPointers.nearestKey(document, child),
                                ContentRule.UNKNOWN_SWIPE_ITEM,
                                "O "
                                        + property.getKey()
                                        + " "
                                        + itemKey
                                        + " não é itemKey de nenhum Swipe da Unidade.");
                    }
                    continue;
                }
                findSwipeItemReferences(document, value, child, file, items, report);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                findSwipeItemReferences(
                        document, node.get(i), pointer + "/" + i, file, items, report);
            }
        } else if (node.isString()) {
            Matcher matcher = PLACEHOLDER.matcher(node.asString());
            while (matcher.find()) {
                String name = matcher.group(1);
                if (name.startsWith(LIKES_PREFIX) && isChoicePlaceholder(name)) {
                    String itemKey = name.substring(LIKES_PREFIX.length());
                    if (!items.contains(itemKey)) {
                        report.add(
                                file,
                                pointer,
                                JsonPointers.nearestKey(document, pointer),
                                ContentRule.UNKNOWN_SWIPE_ITEM,
                                "O placeholder {"
                                        + name
                                        + "} não aponta para itemKey de nenhum Swipe da Unidade.");
                    }
                }
            }
        }
    }

    /**
     * Os campos que apontam para o {@code itemKey} de um cartão do Swipe: o {@code whenLikes} das
     * entradas {@code personalized} (história 3.8) e o {@code swipeItemKey} do item do Diagrama de
     * Venn (história 3.11). O {@code EditorAnnotationsTest} exige o widget {@code swipeItemRef}
     * neles (história 8.5).
     */
    public static final Set<String> SWIPE_ITEM_REFERENCES = Set.of("whenLikes", "swipeItemKey");

    /** Se o valor tem o formato do {@code itemKey} do Swipe (o de {@code {likes.<item>}}). */
    private static boolean isSwipeItemKey(String itemKey) {
        return itemKey.length() <= SwipeItem.MAX_ITEM_KEY_LENGTH
                && SWIPE_ITEM_KEY.matcher(itemKey).matches();
    }

    /** Regras que valem para qualquer arquivo da Unidade: textos, mídia e chaves. */
    private void checkDocument(
            JsonNode document, String schemaId, String file, Scope scope, Report report) {
        this.walker.walkTexts(
                document,
                schemaId,
                (pointer, text) ->
                        checkText(document, pointer, text, file, scope.expressionKeys, report));
        scan(document, "", file, scope, false, report);
    }

    private void checkText(
            JsonNode document,
            String pointer,
            JsonNode text,
            String file,
            Set<String> expressionKeys,
            Report report) {
        if (text.isString()) {
            checkMarkup(document, pointer, text.asString(), file, expressionKeys, report);
            return;
        }
        if (!text.isObject()) {
            return;
        }
        // Variante presente com tipo errado é erro de schema, não variante ausente.
        List<String> missing =
                Stream.of("he", "she", "they").filter(variant -> !text.has(variant)).toList();
        if (!missing.isEmpty()) {
            report.add(
                    file,
                    pointer,
                    JsonPointers.nearestKey(document, pointer),
                    ContentRule.PRONOUN_VARIANTS_MISSING,
                    "Texto com pronome precisa das três variantes (he, she, they); falta "
                            + String.join(", ", missing)
                            + ".");
        }
        for (var variant : text.properties()) {
            if (variant.getValue().isString()) {
                checkMarkup(
                        document,
                        pointer + "/" + JsonPointers.escape(variant.getKey()),
                        variant.getValue().asString(),
                        file,
                        expressionKeys,
                        report);
            }
        }
    }

    private void checkMarkup(
            JsonNode document,
            String pointer,
            String text,
            String file,
            Set<String> expressionKeys,
            Report report) {
        for (MarkupChecker.Problem problem : this.markup.check(text, expressionKeys)) {
            report.add(
                    file,
                    pointer,
                    JsonPointers.nearestKey(document, pointer),
                    problem.rule(),
                    problem.message());
        }
    }

    /**
     * Mídia no manifesto e chaves únicas, em qualquer profundidade. Dentro de um Swipe ({@code
     * inSwipe}), o {@code itemKey} não entra nas chaves da Unidade.
     */
    private void scan(
            JsonNode node,
            String pointer,
            String file,
            Scope scope,
            boolean inSwipe,
            Report report) {
        if (node.isObject()) {
            boolean swipe = inSwipe || SwipeActivity.TYPE.equals(node.path("type").asString(null));
            for (var property : node.properties()) {
                String name = property.getKey();
                JsonNode value = property.getValue();
                String child = pointer + "/" + JsonPointers.escape(name);
                if (value.isString() && "mediaKey".equals(name)) {
                    scope.referencedMedia.add(value.asString());
                }
                if (value.isString()
                        && "mediaKey".equals(name)
                        && !scope.media.containsKey(value.asString())) {
                    report.add(
                            file,
                            child,
                            value.asString(),
                            ContentRule.MEDIA_NOT_FOUND,
                            "O mediaKey "
                                    + value.asString()
                                    + " não existe em content/"
                                    + MEDIA_FILE
                                    + ".");
                }
                if (value.isString()
                        && UNIT_SCOPED_KEYS.contains(name)
                        && !(swipe && "itemKey".equals(name))) {
                    scope.unitKeys
                            .computeIfAbsent(name, key -> new LinkedHashMap<>())
                            .computeIfAbsent(value.asString(), key -> new ArrayList<>())
                            .add(new Located(file, child, name));
                }
                scan(value, child, file, scope, swipe, report);
            }
        } else if (node.isArray()) {
            for (String name : LIST_SCOPED_KEYS) {
                Map<String, List<Integer>> positions = new LinkedHashMap<>();
                for (int i = 0; i < node.size(); i++) {
                    if (node.get(i).path(name).isString()) {
                        positions
                                .computeIfAbsent(
                                        node.get(i).get(name).asString(), key -> new ArrayList<>())
                                .add(i);
                    }
                }
                positions.forEach((key, indexes) -> {
                    if (indexes.size() > 1) {
                        for (int i : indexes) {
                            report.add(
                                    file,
                                    pointer + "/" + i + "/" + name,
                                    key,
                                    ContentRule.DUPLICATE_KEY,
                                    "O "
                                            + name
                                            + " "
                                            + key
                                            + " se repete na mesma lista; ele precisa ser único.");
                        }
                    }
                });
            }
            for (int i = 0; i < node.size(); i++) {
                scan(node.get(i), pointer + "/" + i, file, scope, inSwipe, report);
            }
        }
    }

    /**
     * Resposta aceita da Escolha: {@code correctOptionKey} existe e está entre as opções do item, e
     * o {@code correctOptionKey} de cada entrada de {@code personalized} (história 3.8) também.
     */
    private static void checkChoiceAnswer(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode items = activity.path("items");
        if (!items.isArray()) {
            // items fora do formato já é erro de schema.
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            String at = pointer + "/items/" + i + "/correctOptionKey";
            String itemKey = item.path("itemKey").asString(null);
            JsonNode correct = item.path("correctOptionKey");
            if (!correct.isString()) {
                report.add(
                        file,
                        at,
                        itemKey,
                        ContentRule.MISSING_ACCEPTED_ANSWER,
                        "O item não tem correctOptionKey (a resposta aceita).");
                continue;
            }
            if (!hasOption(item, correct.asString())) {
                report.add(
                        file,
                        at,
                        itemKey,
                        ContentRule.MISSING_ACCEPTED_ANSWER,
                        "O correctOptionKey "
                                + correct.asString()
                                + " não está entre as opções do item.");
            }
        }
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            JsonNode personalized = item.path("personalized");
            for (int j = 0; j < personalized.size(); j++) {
                JsonNode entryKey = personalized.get(j).path("correctOptionKey");
                // Sem correctOptionKey na entrada já é erro de schema.
                if (entryKey.isString() && !hasOption(item, entryKey.asString())) {
                    report.add(
                            file,
                            pointer + "/items/" + i + "/personalized/" + j + "/correctOptionKey",
                            item.path("itemKey").asString(null),
                            ContentRule.MISSING_ACCEPTED_ANSWER,
                            "O correctOptionKey "
                                    + entryKey.asString()
                                    + " da resposta personalizada não está entre as opções do"
                                    + " item.");
                }
            }
        }
    }

    /** Se o item da Escolha tem a opção {@code optionKey}. */
    private static boolean hasOption(JsonNode item, String optionKey) {
        for (JsonNode option : item.path("options")) {
            if (optionKey.equals(option.path("optionKey").asString(null))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Forma da Escolha por {@code variant} (história 3.1; ausente vale {@code vocab}): no {@code
     * truefalse}, cada item tem exatamente as opções {@code true} e {@code false}, nessa ordem; no
     * {@code guesswho}, toda opção tem {@code mediaKey}; no {@code vocab} e no {@code qa}, toda
     * opção tem {@code text}. Em qualquer variante, opção com {@code mediaKey} tem {@code alt}. O
     * {@code personalized} do item (história 3.8) só vale no {@code vocab} e no {@code qa}. {@code
     * variant} fora do {@code enum} já é erro de schema.
     */
    private static void checkChoiceVariant(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode declared = activity.path("variant");
        String variant =
                declared.isMissingNode() ? ChoiceActivity.VARIANT_VOCAB : declared.asString(null);
        JsonNode items = activity.path("items");
        if (!items.isArray()) {
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            if (item.has("personalized")
                    && !ChoiceActivity.VARIANT_VOCAB.equals(variant)
                    && !ChoiceActivity.VARIANT_QA.equals(variant)) {
                report.add(
                        file,
                        pointer + "/items/" + i + "/personalized",
                        item.path("itemKey").asString(null),
                        ContentRule.CHOICE_VARIANT_MISMATCH,
                        "A resposta pelo gosto (personalized) só vale no variant vocab ou qa.");
            }
            JsonNode options = item.path("options");
            if (!options.isArray()) {
                continue;
            }
            String at = pointer + "/items/" + i + "/options";
            if (ChoiceActivity.VARIANT_TRUE_FALSE.equals(variant)) {
                List<String> keys = new ArrayList<>();
                options.forEach(option -> keys.add(option.path("optionKey").asString(null)));
                if (!keys.equals(TRUE_FALSE_OPTIONS)) {
                    report.add(
                            file,
                            at,
                            item.path("itemKey").asString(null),
                            ContentRule.CHOICE_VARIANT_MISMATCH,
                            "No variant truefalse, o item tem exatamente as opções true e false,"
                                    + " nessa ordem.");
                }
            }
            for (int j = 0; j < options.size(); j++) {
                JsonNode option = options.get(j);
                String optionAt = at + "/" + j;
                String optionKey = option.path("optionKey").asString(null);
                if (ChoiceActivity.VARIANT_GUESS_WHO.equals(variant) && !option.has("mediaKey")) {
                    report.add(
                            file,
                            optionAt,
                            optionKey,
                            ContentRule.CHOICE_VARIANT_MISMATCH,
                            "No variant guesswho, toda opção tem mediaKey (a imagem).");
                }
                if ((ChoiceActivity.VARIANT_VOCAB.equals(variant)
                                || ChoiceActivity.VARIANT_QA.equals(variant))
                        && !option.has("text")) {
                    report.add(
                            file,
                            optionAt,
                            optionKey,
                            ContentRule.CHOICE_VARIANT_MISMATCH,
                            "No variant " + variant + ", toda opção tem text.");
                }
                if (option.has("mediaKey") && !option.has("alt")) {
                    report.add(
                            file,
                            optionAt,
                            optionKey,
                            ContentRule.MISSING_ALT,
                            "Opção com mediaKey precisa de alt, o texto alternativo da imagem.");
                }
            }
        }
    }

    /**
     * Mídia da opção da Escolha (história 3.1): o {@code mediaKey} aponta para uma imagem que vem
     * no App ({@code kind: image}, {@code source: bundled}). {@code mediaKey} fora do manifesto já
     * é {@code MEDIA_NOT_FOUND}.
     */
    private static void checkChoiceMedia(
            JsonNode activity,
            String pointer,
            String file,
            Map<String, JsonNode> media,
            Report report) {
        JsonNode items = activity.path("items");
        if (!items.isArray()) {
            // items fora do formato já é erro de schema.
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            JsonNode options = items.get(i).path("options");
            if (!options.isArray()) {
                continue;
            }
            for (int j = 0; j < options.size(); j++) {
                JsonNode mediaKey = options.get(j).path("mediaKey");
                if (!mediaKey.isString()) {
                    continue;
                }
                JsonNode entry = media.get(mediaKey.asString());
                if (entry == null) {
                    continue;
                }
                if (!"image".equals(entry.path("kind").asString(null))
                        || !"bundled".equals(entry.path("source").asString(null))) {
                    report.add(
                            file,
                            pointer + "/items/" + i + "/options/" + j + "/mediaKey",
                            mediaKey.asString(),
                            ContentRule.MEDIA_NOT_BUNDLED_IMAGE,
                            "A mídia da opção da Escolha precisa ser kind image e source bundled.");
                }
            }
        }
    }

    /**
     * Mídia do cartaz da Leitura (história 3.3): o {@code mediaKey} aponta para uma imagem que vem
     * no App ({@code kind: image}, {@code source: bundled}). {@code mediaKey} fora do manifesto já
     * é {@code MEDIA_NOT_FOUND}.
     */
    private static void checkReadingMedia(
            JsonNode activity,
            String pointer,
            String file,
            Map<String, JsonNode> media,
            Report report) {
        JsonNode posters = activity.path("posters");
        if (!posters.isArray()) {
            // posters ausente (outra forma) ou fora do formato, que já é erro de schema.
            return;
        }
        for (int i = 0; i < posters.size(); i++) {
            JsonNode mediaKey = posters.get(i).path("mediaKey");
            if (!mediaKey.isString()) {
                continue;
            }
            JsonNode entry = media.get(mediaKey.asString());
            if (entry == null) {
                continue;
            }
            if (!"image".equals(entry.path("kind").asString(null))
                    || !"bundled".equals(entry.path("source").asString(null))) {
                report.add(
                        file,
                        pointer + "/posters/" + i + "/mediaKey",
                        mediaKey.asString(),
                        ContentRule.MEDIA_NOT_BUNDLED_IMAGE,
                        "A mídia do cartaz da Leitura precisa ser kind image e source bundled.");
            }
        }
    }

    /**
     * Forma da Leitura (história 3.3): exatamente uma das listas {@code paragraphs}, {@code
     * posters} e {@code entries}, e {@code signature} só com {@code paragraphs} ({@code
     * READING_SHAPE_MISMATCH}). Lista fora do formato já é erro de schema, mas conta como forma
     * presente.
     */
    private static void checkReadingShape(
            JsonNode activity, String pointer, String file, Report report) {
        String activityKey = activity.path("activityKey").asString(null);
        List<String> present = READING_SHAPES.stream().filter(activity::has).toList();
        if (present.size() != 1) {
            report.add(
                    file,
                    pointer,
                    activityKey,
                    ContentRule.READING_SHAPE_MISMATCH,
                    present.isEmpty()
                            ? "A Leitura precisa de uma das formas paragraphs, posters ou entries."
                            : "A Leitura precisa ter exatamente uma forma, mas traz "
                                    + String.join(", ", present)
                                    + ".");
        }
        if (activity.has("signature") && !activity.has("paragraphs")) {
            report.add(
                    file,
                    pointer + "/signature",
                    activityKey,
                    ContentRule.READING_SHAPE_MISMATCH,
                    "A signature da Leitura só vale com paragraphs.");
        }
    }

    /**
     * Swipe (história 3.4): {@code itemKey} único na Atividade ({@code DUPLICATE_KEY}), porque ele
     * é a Variável {@code {likes.<itemKey>}} que a escolha grava. Lista ou chave fora do formato já
     * é erro de schema.
     */
    private static void checkSwipeShape(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode items = activity.path("items");
        if (!items.isArray()) {
            return;
        }
        Map<String, List<Integer>> keys = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            JsonNode itemKey = items.get(i).path("itemKey");
            if (itemKey.isString()) {
                keys.computeIfAbsent(itemKey.asString(), key -> new ArrayList<>()).add(i);
            }
        }
        keys.forEach((itemKey, positions) -> {
            if (positions.size() > 1) {
                for (int i : positions) {
                    report.add(
                            file,
                            pointer + "/items/" + i + "/itemKey",
                            itemKey,
                            ContentRule.DUPLICATE_KEY,
                            "O itemKey "
                                    + itemKey
                                    + " se repete em "
                                    + positions.size()
                                    + " cartões do Swipe; ele precisa ser único.");
                }
            }
        });
    }

    /**
     * Diagrama de Venn (história 3.11): {@code swipeItemKey} único na Atividade ({@code
     * DUPLICATE_KEY}), porque cada item lê um gosto do Swipe e dois itens com o mesmo gosto teriam
     * sempre a mesma área. Que ele aponte para um Swipe da Unidade é de {@link
     * #checkSwipeItemReferences}; o {@code itemKey} único na Unidade, de {@link #UNIT_SCOPED_KEYS}.
     * Lista ou chave fora do formato já é erro de schema.
     */
    private static void checkVennShape(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode items = activity.path("items");
        if (!items.isArray()) {
            return;
        }
        Map<String, List<Integer>> keys = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            JsonNode swipeItemKey = items.get(i).path("swipeItemKey");
            if (swipeItemKey.isString()) {
                keys.computeIfAbsent(swipeItemKey.asString(), key -> new ArrayList<>()).add(i);
            }
        }
        keys.forEach((swipeItemKey, positions) -> {
            if (positions.size() > 1) {
                for (int i : positions) {
                    report.add(
                            file,
                            pointer + "/items/" + i + "/swipeItemKey",
                            items.get(i).path("itemKey").asString(null),
                            ContentRule.DUPLICATE_KEY,
                            "O swipeItemKey "
                                    + swipeItemKey
                                    + " se repete em "
                                    + positions.size()
                                    + " itens do Diagrama de Venn; ele precisa ser único.");
                }
            }
        });
    }

    /**
     * Resposta aceita do Diagrama de Venn (história 3.11): a área certa de cada item sai do {@code
     * alexLikes} do conteúdo e do gosto do aluno no Swipe, então basta que cada item tenha o {@code
     * alexLikes} (o schema já o exige). Sem conferência extra.
     */
    private static void checkVennAnswer(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode items = activity.path("items");
        if (!items.isArray()) {
            // items fora do formato já é erro de schema.
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            if (!items.get(i).path("alexLikes").isBoolean()) {
                report.add(
                        file,
                        pointer + "/items/" + i + "/alexLikes",
                        items.get(i).path("itemKey").asString(null),
                        ContentRule.MISSING_ACCEPTED_ANSWER,
                        "O item do Diagrama de Venn não tem alexLikes (o gosto de Alex).");
            }
        }
    }

    /**
     * Forma do Build a Sentence (história 3.5): {@code leftOver} menor que o número de blocos
     * ({@code SENTENCE_NOT_ASSEMBLABLE} em {@code /leftOver}). O {@code blockKey} único na
     * Atividade ({@code DUPLICATE_KEY}) é das chaves únicas na lista ({@link #LIST_SCOPED_KEYS}).
     * Lista ou número fora do formato já é erro de schema.
     */
    private static void checkBuildShape(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode blocks = activity.path("blocks");
        JsonNode leftOver = activity.path("leftOver");
        if (blocks.isArray() && leftOver.isInt() && leftOver.asInt() >= blocks.size()) {
            report.add(
                    file,
                    pointer + "/leftOver",
                    activity.path("activityKey").asString(null),
                    ContentRule.SENTENCE_NOT_ASSEMBLABLE,
                    "O leftOver "
                            + leftOver.asInt()
                            + " precisa ser menor que o número de blocos ("
                            + blocks.size()
                            + ").");
        }
    }

    /** O máximo de blocos do Build a Sentence ({@code maxItems} do schema). */
    private static final int MAX_BUILD_BLOCKS = 12;

    /**
     * Resposta aceita do Build a Sentence (história 3.5): cada forma aceita, em cada variante de
     * pronome, se monta com uma sequência de blocos distintos (na mesma variante) cujas palavras
     * formam a frase, usando exatamente {@code blocks − leftOver} blocos. Sem montagem, {@code
     * SENTENCE_NOT_ASSEMBLABLE} na forma; montada com outro número de blocos, em {@code /leftOver};
     * bloco sem palavra (só pontuação), no {@code text} dele. A comparação aqui é mais estrita que
     * a do corretor (caixa, pontuação e apóstrofos curvos, sem expandir contrações): o que monta
     * aqui, o corretor aceita. Lista fora do formato já é erro de schema.
     */
    private static void checkBuildAnswer(
            JsonNode activity, String pointer, String file, Report report) {
        String activityKey = activity.path("activityKey").asString(null);
        JsonNode accepted = activity.path("accepted");
        if (!accepted.isArray() || accepted.isEmpty()) {
            report.add(
                    file,
                    pointer + "/accepted",
                    activityKey,
                    ContentRule.MISSING_ACCEPTED_ANSWER,
                    "O Build a Sentence não tem accepted (as formas aceitas).");
            return;
        }
        JsonNode blocks = activity.path("blocks");
        if (!blocks.isArray() || blocks.isEmpty() || blocks.size() > MAX_BUILD_BLOCKS) {
            return;
        }
        JsonNode leftOver = activity.path("leftOver");
        int used =
                (leftOver.isInt() && leftOver.asInt() >= 0 && leftOver.asInt() < blocks.size())
                        ? blocks.size() - leftOver.asInt()
                        : -1;
        boolean variants = false;
        for (JsonNode block : blocks) {
            variants |= block.path("text").isObject();
        }
        // Bloco sem palavra (só pontuação) nunca entra na montagem: o leftOver ficaria errado.
        for (int b = 0; b < blocks.size(); b++) {
            List<String> empty = new ArrayList<>();
            for (String pronoun : PRONOUNS) {
                String text = variant(blocks.get(b).path("text"), pronoun);
                if (text != null && buildWords(text).isEmpty()) {
                    empty.add(pronoun);
                }
            }
            if (!empty.isEmpty()) {
                report.add(
                        file,
                        pointer + "/blocks/" + b + "/text",
                        activityKey,
                        ContentRule.SENTENCE_NOT_ASSEMBLABLE,
                        "O bloco não tem palavra"
                                + inVariants(variants, empty)
                                + "; ele nunca entraria na frase.");
            }
        }
        for (JsonNode form : accepted) {
            variants |= form.isObject();
        }
        Set<String> otherCounts = new LinkedHashSet<>();
        for (int i = 0; i < accepted.size(); i++) {
            List<String> notAssemblable = new ArrayList<>();
            for (String pronoun : PRONOUNS) {
                String form = variant(accepted.get(i), pronoun);
                if (form == null) {
                    continue;
                }
                List<List<String>> blockWords = new ArrayList<>();
                for (JsonNode block : blocks) {
                    String text = variant(block.path("text"), pronoun);
                    blockWords.add((text == null) ? List.of() : buildWords(text));
                }
                Set<Integer> counts = assemblies(buildWords(form), blockWords);
                if (counts.isEmpty()) {
                    notAssemblable.add(pronoun);
                } else if (used >= 0 && !counts.contains(used)) {
                    otherCounts.add(
                            "a forma "
                                    + (i + 1)
                                    + " monta com "
                                    + new TreeSet<>(counts)
                                    + " blocos"
                                    + inVariants(variants, List.of(pronoun)));
                }
            }
            if (!notAssemblable.isEmpty()) {
                report.add(
                        file,
                        pointer + "/accepted/" + i,
                        activityKey,
                        ContentRule.SENTENCE_NOT_ASSEMBLABLE,
                        "A forma aceita não se monta com os blocos"
                                + inVariants(variants, notAssemblable)
                                + ".");
            }
        }
        if (!otherCounts.isEmpty()) {
            report.add(
                    file,
                    pointer + "/leftOver",
                    activityKey,
                    ContentRule.SENTENCE_NOT_ASSEMBLABLE,
                    "O leftOver "
                            + leftOver.asInt()
                            + " deixa "
                            + used
                            + " blocos na resposta, mas "
                            + String.join("; ", otherCounts)
                            + ".");
        }
    }

    /**
     * Os números de blocos distintos com que as palavras da frase se montam, na ordem (busca com
     * memória sobre a posição na frase e os blocos usados; são até 12 blocos). Bloco sem palavra
     * nunca entra. Frase sem palavra não se monta.
     */
    private static Set<Integer> assemblies(List<String> target, List<List<String>> blocks) {
        Set<Integer> counts = new TreeSet<>();
        if (!target.isEmpty()) {
            assemble(target, blocks, 0, 0, new HashSet<>(), counts);
        }
        return counts;
    }

    private static void assemble(
            List<String> target,
            List<List<String>> blocks,
            int position,
            int usedMask,
            Set<Long> seen,
            Set<Integer> counts) {
        if (position == target.size()) {
            counts.add(Integer.bitCount(usedMask));
            return;
        }
        if (!seen.add(((long) position << 32) | usedMask)) {
            return;
        }
        for (int b = 0; b < blocks.size(); b++) {
            List<String> words = blocks.get(b);
            if ((usedMask & (1 << b)) == 0
                    && !words.isEmpty()
                    && position + words.size() <= target.size()
                    && target.subList(position, position + words.size()).equals(words)) {
                assemble(
                        target, blocks, position + words.size(), usedMask | (1 << b), seen, counts);
            }
        }
    }

    /** Apóstrofos tipográficos e acentos usados como apóstrofo, como no corretor. */
    private static final Pattern CURLY_APOSTROPHES = Pattern.compile("[‘’ʼ`´]");

    /** Tudo o que não é letra, número ou apóstrofo separa palavras. */
    private static final Pattern NOT_BUILD_WORD = Pattern.compile("[^\\p{L}\\p{N}']+");

    /**
     * As palavras do Build a Sentence na comparação do validador: a marcação vira o texto, os
     * placeholders ficam como uma palavra cada ({@code {name}}), sem caixa, apóstrofos curvos viram
     * retos e o resto da pontuação separa palavras. Sem expandir contrações: é mais estrita que a
     * normalização das Lacunas do corretor, que leva cada uma destas palavras a uma só forma.
     */
    static List<String> buildWords(String text) {
        String plain =
                TERM.matcher(text)
                        .replaceAll(match -> Matcher.quoteReplacement(" " + match.group(1) + " "));
        List<String> words = new ArrayList<>();
        Matcher placeholder = PLACEHOLDER.matcher(plain);
        int start = 0;
        while (placeholder.find()) {
            addBuildWords(plain.substring(start, placeholder.start()), words);
            words.add("{" + placeholder.group(1).toLowerCase(Locale.ROOT) + "}");
            start = placeholder.end();
        }
        addBuildWords(plain.substring(start), words);
        return words;
    }

    private static void addBuildWords(String segment, List<String> words) {
        String plain = CURLY_APOSTROPHES.matcher(segment.toLowerCase(Locale.ROOT)).replaceAll("'");
        for (String token : NOT_BUILD_WORD.matcher(plain).replaceAll(" ").trim().split(" +")) {
            if (!token.isEmpty()) {
                words.add(token);
            }
        }
    }

    /**
     * Perguntas do Diálogo: cada {@code ask} ({@code name}, {@code country}) aparece no máximo uma
     * vez na Atividade. Valor fora do {@code enum} já é erro de schema.
     */
    private static void checkDialogueAsks(
            JsonNode activity, String pointer, String file, Report report) {
        Map<String, List<Integer>> asks = new LinkedHashMap<>();
        JsonNode lines = activity.path("lines");
        if (!lines.isArray()) {
            // lines fora do formato já é erro de schema.
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            JsonNode ask = lines.get(i).path("ask");
            if (ask.isString()) {
                asks.computeIfAbsent(ask.asString(), key -> new ArrayList<>()).add(i);
            }
        }
        asks.forEach((ask, positions) -> {
            if (positions.size() > 1) {
                for (int i : positions) {
                    report.add(
                            file,
                            pointer + "/lines/" + i + "/ask",
                            lines.get(i).path("lineKey").asString(null),
                            ContentRule.DUPLICATE_ASK,
                            "A pergunta "
                                    + ask
                                    + " aparece em "
                                    + positions.size()
                                    + " falas do Diálogo; ela pode aparecer no máximo uma vez.");
                }
            }
        });
    }

    /**
     * Frase da Expressão Útil destacada (história 1.14): ao menos um termo {@code
     * [[texto|expressionKey]]}, em cada variante de pronome. Frase fora do formato já é erro de
     * schema.
     */
    private static void checkExpressionTerm(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode sentence = activity.path("sentence");
        Map<String, JsonNode> texts = new LinkedHashMap<>();
        if (sentence.isString()) {
            texts.put("", sentence);
        } else if (sentence.isObject()) {
            for (var variant : sentence.properties()) {
                texts.put("/" + JsonPointers.escape(variant.getKey()), variant.getValue());
            }
        }
        texts.forEach((at, text) -> {
            if (text.isString() && !TERM.matcher(text.asString()).find()) {
                report.add(
                        file,
                        pointer + "/sentence" + at,
                        activity.path("activityKey").asString(null),
                        ContentRule.MISSING_EXPRESSION_TERM,
                        "A frase da Expressão Útil destacada precisa de ao menos um termo"
                                + " [[texto|expressionKey]].");
            }
        });
    }

    /**
     * Frases da aba "Você já usou" do Grammar Time (história 1.19): cada uma tem ao menos um trecho
     * {@code **...**}, a forma destacada, em cada variante de pronome. O destaque vem do conteúdo;
     * o código não o calcula. Lista ou frase fora do formato já é erro de schema.
     */
    private static void checkGrammarHighlight(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode used = activity.path("used");
        if (!used.isArray()) {
            return;
        }
        for (int i = 0; i < used.size(); i++) {
            JsonNode sentence = used.get(i).path("sentence");
            String at = pointer + "/used/" + i + "/sentence";
            String key = used.get(i).path("sentenceKey").asString(null);
            Map<String, JsonNode> texts = new LinkedHashMap<>();
            if (sentence.isString()) {
                texts.put("", sentence);
            } else if (sentence.isObject()) {
                for (var variant : sentence.properties()) {
                    texts.put(variant.getKey(), variant.getValue());
                }
            }
            texts.forEach((variant, text) -> {
                if (text.isString() && MarkupChecker.lacksBold(text.asString())) {
                    report.add(
                            file,
                            variant.isEmpty() ? at : at + "/" + JsonPointers.escape(variant),
                            key,
                            ContentRule.MISSING_GRAMMAR_HIGHLIGHT,
                            "A frase do Grammar Time precisa destacar a forma em **negrito**"
                                    + (variant.isEmpty() ? "." : ", na variante " + variant + "."));
                }
            });
        }
    }

    /**
     * Avatar (história 3.2): {@code field} único na Atividade e {@code value} único na feature
     * ({@code DUPLICATE_KEY}); a {@code sentence} de cada feature traz o próprio {@code
     * {avatar.<field>}} e nenhum outro (o App mostra a frase com a escolha da feature, antes das
     * outras), e o {@code title}, os {@code label} e o {@code paragraph} só usam {@code
     * {avatar.<field>}} das features da Atividade ({@code AVATAR_PLACEHOLDER_MISMATCH}), em cada
     * variante de pronome. Placeholder fora da gramática é do {@link MarkupChecker}; lista ou texto
     * fora do formato já é erro de schema.
     */
    private static void checkAvatarShape(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode features = activity.path("features");
        if (!features.isArray()) {
            return;
        }
        String activityKey = activity.path("activityKey").asString(null);
        Map<String, List<Integer>> fields = new LinkedHashMap<>();
        for (int i = 0; i < features.size(); i++) {
            JsonNode field = features.get(i).path("field");
            if (field.isString()) {
                fields.computeIfAbsent(field.asString(), key -> new ArrayList<>()).add(i);
            }
        }
        fields.forEach((field, positions) -> {
            if (positions.size() > 1) {
                for (int i : positions) {
                    report.add(
                            file,
                            pointer + "/features/" + i + "/field",
                            field,
                            ContentRule.DUPLICATE_KEY,
                            "O field "
                                    + field
                                    + " se repete em "
                                    + positions.size()
                                    + " features do Avatar; ele precisa ser único.");
                }
            }
        });
        for (int i = 0; i < features.size(); i++) {
            JsonNode feature = features.get(i);
            String at = pointer + "/features/" + i;
            String field = feature.path("field").asString(null);
            JsonNode options = feature.path("options");
            Map<String, List<Integer>> values = new LinkedHashMap<>();
            for (int j = 0; j < options.size(); j++) {
                JsonNode value = options.get(j).path("value");
                if (value.isString()) {
                    values.computeIfAbsent(value.asString(), key -> new ArrayList<>()).add(j);
                }
            }
            values.forEach((value, positions) -> {
                if (positions.size() > 1) {
                    for (int j : positions) {
                        report.add(
                                file,
                                at + "/options/" + j + "/value",
                                value,
                                ContentRule.DUPLICATE_KEY,
                                "O value "
                                        + value
                                        + " se repete em "
                                        + positions.size()
                                        + " opções da feature; ele precisa ser único.");
                    }
                }
            });
            avatarTexts(feature.path("sentence"))
                    .forEach((variant, text) -> {
                        Set<String> used = avatarFields(text);
                        String where = variant.isEmpty() ? "." : ", na variante " + variant + ".";
                        if (field != null && !used.contains(field)) {
                            report.add(
                                    file,
                                    at + "/sentence" + variantPointer(variant),
                                    field,
                                    ContentRule.AVATAR_PLACEHOLDER_MISMATCH,
                                    "A frase da feature "
                                            + field
                                            + " precisa trazer {"
                                            + AVATAR_PREFIX
                                            + field
                                            + "}"
                                            + where);
                        }
                        for (String other : used) {
                            if (field != null && !other.equals(field)) {
                                report.add(
                                        file,
                                        at + "/sentence" + variantPointer(variant),
                                        field,
                                        ContentRule.AVATAR_PLACEHOLDER_MISMATCH,
                                        "A frase da feature "
                                                + field
                                                + " só pode usar {"
                                                + AVATAR_PREFIX
                                                + field
                                                + "}; {"
                                                + AVATAR_PREFIX
                                                + other
                                                + "} é de outra feature"
                                                + where);
                            }
                        }
                    });
            reportForeignAvatarFields(
                    feature.path("label"), fields.keySet(), file, at + "/label", field, report);
        }
        reportForeignAvatarFields(
                activity.path("title"),
                fields.keySet(),
                file,
                pointer + "/title",
                activityKey,
                report);
        reportForeignAvatarFields(
                activity.path("paragraph").path("title"),
                fields.keySet(),
                file,
                pointer + "/paragraph/title",
                activityKey,
                report);
        reportForeignAvatarFields(
                activity.path("paragraph").path("text"),
                fields.keySet(),
                file,
                pointer + "/paragraph/text",
                activityKey,
                report);
    }

    /** Os {@code {avatar.<field>}} de campos que a Atividade não tem, em cada variante do texto. */
    private static void reportForeignAvatarFields(
            JsonNode text,
            Set<String> fields,
            String file,
            String pointer,
            String key,
            Report report) {
        avatarTexts(text)
                .forEach((variant, value) ->
                        reportForeignAvatarFields(
                                avatarFields(value),
                                fields,
                                file,
                                pointer + variantPointer(variant),
                                key,
                                variant.isEmpty() ? "." : ", na variante " + variant + ".",
                                report));
    }

    /** Os {@code {avatar.<field>}} de campos que a Atividade não tem. */
    private static void reportForeignAvatarFields(
            Set<String> used,
            Set<String> fields,
            String file,
            String pointer,
            String key,
            String where,
            Report report) {
        for (String field : used) {
            if (!fields.contains(field)) {
                report.add(
                        file,
                        pointer,
                        key,
                        ContentRule.AVATAR_PLACEHOLDER_MISMATCH,
                        "O placeholder {"
                                + AVATAR_PREFIX
                                + field
                                + "} é de um campo que este Avatar não tem"
                                + where);
            }
        }
    }

    /** As variantes de um texto ({@code ""} para a string simples), na ordem do conteúdo. */
    private static Map<String, String> avatarTexts(JsonNode text) {
        Map<String, String> texts = new LinkedHashMap<>();
        if (text.isString()) {
            texts.put("", text.asString());
        } else if (text.isObject()) {
            for (var variant : text.properties()) {
                if (variant.getValue().isString()) {
                    texts.put(variant.getKey(), variant.getValue().asString());
                }
            }
        }
        return texts;
    }

    /** O sufixo do ponteiro de uma variante ({@code ""} para a string simples). */
    private static String variantPointer(String variant) {
        return variant.isEmpty() ? "" : "/" + JsonPointers.escape(variant);
    }

    /**
     * Os campos dos placeholders {@code {avatar.<field>}} do texto, na ordem. Campo fora da
     * gramática é do {@link MarkupChecker} ({@code UNKNOWN_PLACEHOLDER}) e fica de fora.
     */
    private static Set<String> avatarFields(String text) {
        Set<String> fields = new LinkedHashSet<>();
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (name.startsWith(AVATAR_PREFIX)
                    && AvatarFeature.FIELDS.contains(name.substring(AVATAR_PREFIX.length()))) {
                fields.add(name.substring(AVATAR_PREFIX.length()));
            }
        }
        return fields;
    }

    /** Resposta aceita da Fala (história 1.15): a frase-alvo existe. */
    private static void checkSpeechAnswer(
            JsonNode activity, String pointer, String file, Report report) {
        if (!activity.has("target")) {
            report.add(
                    file,
                    pointer + "/target",
                    activity.path("activityKey").asString(null),
                    ContentRule.MISSING_ACCEPTED_ANSWER,
                    "A Fala não tem target (a frase-alvo, que é a resposta aceita).");
        }
    }

    /**
     * Resposta aceita do Associar (história 1.16): cada {@code correctResponseKey} existe e está em
     * {@code responses}, e dois itens não usam a mesma resposta. Sem isso, o par único da UI
     * deixaria a Atividade sem solução. Lista fora do formato já é erro de schema.
     */
    private static void checkMatchAnswer(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode items = activity.path("items");
        if (!items.isArray()) {
            return;
        }
        JsonNode responses = activity.path("responses");
        Set<String> responseKeys = new HashSet<>();
        for (JsonNode response : responses) {
            if (response.path("responseKey").isString()) {
                responseKeys.add(response.get("responseKey").asString());
            }
        }
        Map<String, List<Integer>> uses = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            String at = pointer + "/items/" + i + "/correctResponseKey";
            String itemKey = item.path("itemKey").asString(null);
            JsonNode correct = item.path("correctResponseKey");
            if (!correct.isString()) {
                report.add(
                        file,
                        at,
                        itemKey,
                        ContentRule.MISSING_ACCEPTED_ANSWER,
                        "O item não tem um correctResponseKey válido (a resposta aceita).");
                continue;
            }
            uses.computeIfAbsent(correct.asString(), key -> new ArrayList<>()).add(i);
            // responses fora de lista já é erro de schema; não repete o erro em cada item.
            if (responses.isArray() && !responseKeys.contains(correct.asString())) {
                report.add(
                        file,
                        at,
                        itemKey,
                        ContentRule.MISSING_ACCEPTED_ANSWER,
                        "O correctResponseKey "
                                + correct.asString()
                                + " não está entre as respostas (responses).");
            }
        }
        uses.forEach((key, positions) -> {
            if (positions.size() > 1) {
                for (int i : positions) {
                    report.add(
                            file,
                            pointer + "/items/" + i + "/correctResponseKey",
                            items.get(i).path("itemKey").asString(null),
                            ContentRule.MISSING_ACCEPTED_ANSWER,
                            "O correctResponseKey "
                                    + key
                                    + " se repete em "
                                    + positions.size()
                                    + " itens; cada item precisa de uma resposta própria.");
                }
            }
        });
    }

    /**
     * Resposta aceita das Lacunas (história 1.17): cada item tem {@code accepted}, e no {@code
     * bank} ao menos uma resposta aceita de cada item está no banco, com palavras para todos os
     * itens ao mesmo tempo (um emparelhamento item a palavra), em cada variante de pronome. A
     * comparação aqui é mais estrita que a do corretor (só caixa e espaços): o que passa aqui, o
     * corretor aceita. Lista fora do formato já é erro de schema.
     */
    private static void checkGapsAnswer(
            JsonNode activity, String pointer, String file, Report report) {
        checkGapItemsAnswer(
                activity,
                pointer,
                activity.path("activityKey").asString(null),
                GapsActivity.MODE_BANK.equals(activity.path("mode").asString(null)),
                file,
                report);
    }

    /**
     * Resposta aceita da Resposta Livre (história 1.18): a resposta-modelo existe, e o Extra Help
     * segue a regra das Lacunas do {@code bank} ({@link #checkGapsAnswer}). Extra Help fora do
     * formato já é erro de schema.
     */
    private static void checkFreeAnswer(
            JsonNode activity, String pointer, String file, Report report) {
        String activityKey = activity.path("activityKey").asString(null);
        if (!activity.has("modelAnswer")) {
            report.add(
                    file,
                    pointer + "/modelAnswer",
                    activityKey,
                    ContentRule.MISSING_ACCEPTED_ANSWER,
                    "A Resposta Livre não tem modelAnswer (a resposta-modelo).");
        }
        JsonNode extraHelp = activity.path("extraHelp");
        if (extraHelp.isObject()) {
            checkGapItemsAnswer(extraHelp, pointer + "/extraHelp", activityKey, true, file, report);
        }
    }

    /**
     * A regra de resposta aceita das lacunas sobre um nó com {@code items} e {@code bank} (a
     * Atividade das Lacunas ou o Extra Help da Resposta Livre), em {@code pointer}.
     */
    private static void checkGapItemsAnswer(
            JsonNode activity,
            String pointer,
            String activityKey,
            boolean bankMode,
            String file,
            Report report) {
        JsonNode items = activity.path("items");
        if (!items.isArray()) {
            return;
        }
        boolean complete = true;
        for (int i = 0; i < items.size(); i++) {
            JsonNode accepted = items.get(i).path("accepted");
            if (!accepted.isArray() || accepted.isEmpty()) {
                complete = false;
                report.add(
                        file,
                        pointer + "/items/" + i + "/accepted",
                        items.get(i).path("itemKey").asString(null),
                        ContentRule.MISSING_ACCEPTED_ANSWER,
                        "O item não tem accepted (as respostas aceitas).");
            }
        }
        JsonNode bank = activity.path("bank");
        if (!bankMode || !bank.isArray()) {
            // Sem banco no bank é BANK_MODE_MISMATCH; banco fora de lista é erro de schema.
            return;
        }
        checkPersonalizedInBank(items, bank, pointer, file, report);
        if (!complete) {
            return;
        }
        // Só o banco muda por pronome aqui (a resposta aceita vale em qualquer variante).
        boolean variants = false;
        for (JsonNode word : bank) {
            variants |= word.path("text").isObject();
        }
        Map<Integer, List<String>> uncovered = new TreeMap<>();
        List<String> notEnough = new ArrayList<>();
        for (String pronoun : PRONOUNS) {
            List<Set<Integer>> candidates = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                Set<String> forms = new HashSet<>();
                for (JsonNode accepted : items.get(i).path("accepted")) {
                    for (String pronounForm : PRONOUNS) {
                        String form = variant(accepted, pronounForm);
                        if (form != null) {
                            forms.add(bankForm(form));
                        }
                    }
                }
                Set<Integer> words = new HashSet<>();
                for (int w = 0; w < bank.size(); w++) {
                    String text = variant(bank.get(w).path("text"), pronoun);
                    if (text != null && forms.contains(bankForm(text))) {
                        words.add(w);
                    }
                }
                if (words.isEmpty()) {
                    uncovered.computeIfAbsent(i, key -> new ArrayList<>()).add(pronoun);
                }
                candidates.add(words);
            }
            if (maxMatching(candidates, bank.size()) < items.size()) {
                notEnough.add(pronoun);
            }
        }
        boolean withVariants = variants;
        uncovered.forEach((i, pronouns) ->
                report.add(
                        file,
                        pointer + "/items/" + i + "/accepted",
                        items.get(i).path("itemKey").asString(null),
                        ContentRule.MISSING_ACCEPTED_ANSWER,
                        "Nenhuma resposta aceita do item está no banco (bank)"
                                + inVariants(withVariants, pronouns)
                                + "."));
        if (uncovered.isEmpty() && !notEnough.isEmpty()) {
            report.add(
                    file,
                    pointer + "/bank",
                    activityKey,
                    ContentRule.MISSING_ACCEPTED_ANSWER,
                    "O banco (bank) não tem palavras para todos os itens ao mesmo tempo"
                            + inVariants(variants, notEnough)
                            + ".");
        }
    }

    /**
     * As respostas personalizadas sem escolha no banco (história 3.7), variante a variante: em cada
     * variante de pronome, a entrada de {@code personalized} sem {@code {avatar.<campo>}} nem
     * {@code {likes.<item>}} nessa variante (a de {@code whenLikes}, como "coffee") está no banco,
     * como texto de alguma palavra na mesma variante, com a comparação das respostas aceitas. A
     * variante com escolha não é conferida (o valor depende do Aluno; o conteúdo põe no banco as
     * opções do Avatar), mas não dispensa as outras variantes da mesma entrada.
     */
    private static void checkPersonalizedInBank(
            JsonNode items, JsonNode bank, String pointer, String file, Report report) {
        boolean bankVariants = false;
        for (JsonNode word : bank) {
            bankVariants |= word.path("text").isObject();
        }
        for (int i = 0; i < items.size(); i++) {
            JsonNode personalized = items.get(i).path("personalized");
            if (!personalized.isArray()) {
                continue;
            }
            for (int j = 0; j < personalized.size(); j++) {
                JsonNode accepted = personalized.get(j).path("accepted");
                List<String> missing = new ArrayList<>();
                for (String pronoun : PRONOUNS) {
                    String form = variant(accepted, pronoun);
                    if (form == null || firstChoicePlaceholder(form) != null) {
                        continue;
                    }
                    boolean found = false;
                    for (JsonNode word : bank) {
                        String text = variant(word.path("text"), pronoun);
                        found |= text != null && bankForm(text).equals(bankForm(form));
                    }
                    if (!found) {
                        missing.add(pronoun);
                    }
                }
                if (!missing.isEmpty()) {
                    report.add(
                            file,
                            pointer + "/items/" + i + "/personalized/" + j + "/accepted",
                            items.get(i).path("itemKey").asString(null),
                            ContentRule.MISSING_ACCEPTED_ANSWER,
                            "A resposta personalizada não está no banco (bank)"
                                    + inVariants(bankVariants || accepted.isObject(), missing)
                                    + ".");
                }
            }
        }
    }

    /** ", na variante she" (ou "nas variantes he, she") quando o conteúdo tem variantes. */
    private static String inVariants(boolean variants, List<String> pronouns) {
        if (!variants) {
            return "";
        }
        return (pronouns.size() == 1 ? ", na variante " : ", nas variantes ")
                + String.join(", ", pronouns);
    }

    /**
     * Forma e banco das Lacunas (história 1.17): o número de lacunas ({@code ___}) nas linhas é
     * igual ao de itens em cada variante de pronome, e o {@code bank} existe só no {@code mode}
     * {@code bank}, como a ficha do perfil ({@code profile: true}, história 3.7). Lista fora do
     * formato já é erro de schema.
     */
    private static void checkGapsShape(
            JsonNode activity, String pointer, String file, Report report) {
        String activityKey = activity.path("activityKey").asString(null);
        checkGapCount(activity, pointer, activityKey, file, report);
        checkGapChoices(activity, pointer, activityKey, file, report);
        String mode = activity.path("mode").asString(null);
        boolean hasBank = activity.has("bank");
        if (GapsActivity.MODE_TYPED.equals(mode) && hasBank) {
            report.add(
                    file,
                    pointer + "/bank",
                    activityKey,
                    ContentRule.BANK_MODE_MISMATCH,
                    "O banco (bank) existe só no mode bank.");
        } else if (GapsActivity.MODE_BANK.equals(mode) && !hasBank) {
            report.add(
                    file,
                    pointer + "/bank",
                    activityKey,
                    ContentRule.BANK_MODE_MISMATCH,
                    "O mode bank precisa do banco (bank).");
        }
        if (GapsActivity.MODE_TYPED.equals(mode) && activity.path("profile").asBoolean(false)) {
            report.add(
                    file,
                    pointer + "/profile",
                    activityKey,
                    ContentRule.BANK_MODE_MISMATCH,
                    "A ficha do perfil (profile) é só do mode bank.");
        }
    }

    /**
     * Forma do Extra Help da Resposta Livre (história 1.18): o número de lacunas nas linhas é igual
     * ao de itens, como nas Lacunas. O banco é obrigatório no schema.
     */
    private static void checkFreeShape(
            JsonNode activity, String pointer, String file, Report report) {
        JsonNode extraHelp = activity.path("extraHelp");
        if (extraHelp.isObject()) {
            String activityKey = activity.path("activityKey").asString(null);
            checkGapCount(extraHelp, pointer + "/extraHelp", activityKey, file, report);
            checkGapChoices(extraHelp, pointer + "/extraHelp", activityKey, file, report);
        }
    }

    /**
     * O número de lacunas ({@code ___}) nas {@code lines} do nó é igual ao de {@code items} em cada
     * variante de pronome. Lista fora do formato já é erro de schema.
     */
    private static void checkGapCount(
            JsonNode activity, String pointer, String activityKey, String file, Report report) {
        JsonNode lines = activity.path("lines");
        JsonNode items = activity.path("items");
        if (lines.isArray() && items.isArray()) {
            Set<String> mismatches = new LinkedHashSet<>();
            for (String pronoun : PRONOUNS) {
                int gaps = 0;
                for (JsonNode line : lines) {
                    String text = variant(line, pronoun);
                    if (text != null) {
                        Matcher gap = GAP.matcher(text);
                        while (gap.find()) {
                            gaps++;
                        }
                    }
                }
                if (gaps != items.size()) {
                    mismatches.add(
                            gaps + " lacuna" + ((gaps == 1) ? "" : "s") + " (" + pronoun + ")");
                }
            }
            if (!mismatches.isEmpty()) {
                report.add(
                        file,
                        pointer + "/lines",
                        activityKey,
                        ContentRule.GAP_COUNT_MISMATCH,
                        "As linhas têm "
                                + String.join(", ", mismatches)
                                + " para "
                                + items.size()
                                + " itens; cada ___ precisa de um item, na ordem.");
            }
        }
    }

    /** A variante de pronome do texto; a string vale para todas. {@code null} fora do formato. */
    private static String variant(JsonNode text, String pronoun) {
        if (text.isString()) {
            return text.asString();
        }
        JsonNode variant = text.path(pronoun);
        return variant.isString() ? variant.asString() : null;
    }

    /** O texto comparado entre o banco e as respostas aceitas: sem caixa e espaços colapsados. */
    private static String bankForm(String text) {
        return text.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** O maior emparelhamento item a palavra (caminhos aumentantes; são poucos itens). */
    private static int maxMatching(List<Set<Integer>> candidates, int words) {
        int[] owner = new int[words];
        Arrays.fill(owner, -1);
        int matched = 0;
        for (int i = 0; i < candidates.size(); i++) {
            if (augment(i, candidates, owner, new boolean[words])) {
                matched++;
            }
        }
        return matched;
    }

    private static boolean augment(
            int item, List<Set<Integer>> candidates, int[] owner, boolean[] seen) {
        for (int word : candidates.get(item)) {
            if (!seen[word]) {
                seen[word] = true;
                if (owner[word] < 0 || augment(owner[word], candidates, owner, seen)) {
                    owner[word] = item;
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Frase-alvo, alternativas e frases personalizadas da Fala (histórias 1.15 e 3.6): cada uma, em
     * cada variante de pronome, tem ao menos uma palavra fora dos placeholders ({@code
     * MISSING_SPEECH_WORD}). Os textos exibidos sem reserva ({@code title}, {@code prompt}, {@code
     * target}, {@code expressions}) não usam {@code {avatar.<campo>}} nem {@code {likes.<item>}}
     * ({@code CHOICE_PLACEHOLDER_IN_TARGET}), e a personalizada sem {@code whenLikes} usa ao menos
     * um ({@code PERSONALIZED_WITHOUT_CHOICE}). Texto fora do formato já é erro de schema.
     */
    private static void checkSpeechWords(
            JsonNode activity, String pointer, String file, Report report) {
        checkSpeechShownWithoutChoices(activity, pointer, file, report);
        checkPersonalizedChoices(activity, pointer, file, report);
        Map<String, JsonNode> texts = new LinkedHashMap<>();
        texts.put("/target", activity.path("target"));
        JsonNode alternatives = activity.path("alternatives");
        // As regras rodam mesmo com erro de schema: alternatives fora de lista já é erro de lá.
        if (alternatives.isArray()) {
            for (int i = 0; i < alternatives.size(); i++) {
                texts.put("/alternatives/" + i, alternatives.get(i));
            }
        }
        JsonNode personalized = activity.path("personalized");
        if (personalized.isArray()) {
            for (int i = 0; i < personalized.size(); i++) {
                texts.put("/personalized/" + i + "/target", personalized.get(i).path("target"));
            }
        }
        texts.forEach((at, text) -> {
            Map<String, JsonNode> variants = new LinkedHashMap<>();
            if (text == null) {
                return;
            }
            if (text.isString()) {
                variants.put(at, text);
            } else if (text.isObject()) {
                for (var variant : text.properties()) {
                    variants.put(
                            at + "/" + JsonPointers.escape(variant.getKey()), variant.getValue());
                }
            }
            variants.forEach((where, variant) -> {
                if (variant.isString() && !hasSpeechWord(variant.asString())) {
                    report.add(
                            file,
                            pointer + where,
                            activity.path("activityKey").asString(null),
                            ContentRule.MISSING_SPEECH_WORD,
                            "A frase da Fala precisa de ao menos uma palavra fora dos"
                                    + " placeholders.");
                }
            });
        });
    }

    /**
     * Os textos exibidos da Fala sem placeholder de escolha (história 3.6): o {@code title}, o
     * {@code prompt}, o {@code target} (a reserva de quem não tem a Variável) e cada item de {@code
     * expressions} não têm reserva, então não usam {@code {avatar.<campo>}} nem {@code
     * {likes.<item>}}. Um erro por variante, no ponteiro do texto. Só conta placeholder da
     * gramática; o resto já é {@code UNKNOWN_PLACEHOLDER}.
     */
    private static void checkSpeechShownWithoutChoices(
            JsonNode activity, String pointer, String file, Report report) {
        Map<String, JsonNode> texts = new LinkedHashMap<>();
        texts.put("/title", activity.path("title"));
        texts.put("/prompt", activity.path("prompt"));
        texts.put("/target", activity.path("target"));
        JsonNode expressions = activity.path("expressions");
        if (expressions.isArray()) {
            for (int i = 0; i < expressions.size(); i++) {
                texts.put("/expressions/" + i, expressions.get(i));
            }
        }
        String key = activity.path("activityKey").asString(null);
        texts.forEach((at, node) ->
                avatarTexts(node)
                        .forEach((variant, text) -> {
                            String choice = firstChoicePlaceholder(text);
                            if (choice != null) {
                                report.add(
                                        file,
                                        pointer + at + variantPointer(variant),
                                        key,
                                        ContentRule.CHOICE_PLACEHOLDER_IN_TARGET,
                                        "O placeholder {"
                                                + choice
                                                + "} não tem reserva neste texto da Fala: as"
                                                + " escolhas do aluno vão numa frase de"
                                                + " personalized.");
                            }
                        }));
    }

    /**
     * Frase personalizada da Fala que sempre se aplica (história 3.6): sem {@code whenLikes} e sem
     * nenhum {@code {avatar.<campo>}} ou {@code {likes.<item>}} em alguma variante, ela esconderia
     * o {@code target} de reserva ({@code PERSONALIZED_WITHOUT_CHOICE}, no ponteiro da variante).
     */
    private static void checkPersonalizedChoices(
            JsonNode activity, String pointer, String file, Report report) {
        checkPersonalizedWithChoice(
                activity.path("personalized"),
                pointer + "/personalized",
                "target",
                activity.path("activityKey").asString(null),
                "A frase personalizada sem whenLikes precisa de um {avatar.<campo>} ou"
                        + " {likes.<item>}: sem eles, ela sempre se aplica e esconde o target.",
                file,
                report);
    }

    /**
     * A regra de {@code PERSONALIZED_WITHOUT_CHOICE} sobre uma lista {@code personalized} em {@code
     * at} (a da Fala, história 3.6, ou a de um item das lacunas, história 3.7): cada entrada sem
     * {@code whenLikes} tem um {@code {avatar.<campo>}} ou {@code {likes.<item>}} em cada variante
     * do texto {@code textField}, senão sempre se aplica e esconde a reserva. Um erro por variante.
     */
    private static void checkPersonalizedWithChoice(
            JsonNode personalized,
            String at,
            String textField,
            String key,
            String message,
            String file,
            Report report) {
        if (!personalized.isArray()) {
            return;
        }
        for (int i = 0; i < personalized.size(); i++) {
            JsonNode entry = personalized.get(i);
            if (entry.path("whenLikes").isString()) {
                continue;
            }
            String where = at + "/" + i + "/" + textField;
            avatarTexts(entry.path(textField))
                    .forEach((variant, text) -> {
                        if (firstChoicePlaceholder(text) == null) {
                            report.add(
                                    file,
                                    where + variantPointer(variant),
                                    key,
                                    ContentRule.PERSONALIZED_WITHOUT_CHOICE,
                                    message);
                        }
                    });
        }
    }

    /**
     * As escolhas nas lacunas (história 3.7), sobre um nó com {@code lines}, {@code items} e {@code
     * bank} (as Lacunas ou o Extra Help da Resposta Livre), em {@code pointer}: os textos dele
     * ({@code title} e {@code prompt} quando há, {@code lines}, {@code bank[].text}, {@code
     * items[].accepted} e {@code items[].justification}) não têm reserva e não usam {@code
     * {avatar.<campo>}} nem {@code {likes.<item>}} ({@code CHOICE_PLACEHOLDER_IN_TARGET}); só
     * {@code items[].personalized[].accepted} pode, e a entrada sem {@code whenLikes} usa ao menos
     * um ({@code PERSONALIZED_WITHOUT_CHOICE}). Lista fora do formato já é erro de schema.
     */
    private static void checkGapChoices(
            JsonNode node, String pointer, String key, String file, Report report) {
        Map<String, JsonNode> texts = new LinkedHashMap<>();
        texts.put("/title", node.path("title"));
        texts.put("/prompt", node.path("prompt"));
        JsonNode lines = node.path("lines");
        if (lines.isArray()) {
            for (int i = 0; i < lines.size(); i++) {
                texts.put("/lines/" + i, lines.get(i));
            }
        }
        JsonNode bank = node.path("bank");
        if (bank.isArray()) {
            for (int i = 0; i < bank.size(); i++) {
                texts.put("/bank/" + i + "/text", bank.get(i).path("text"));
            }
        }
        JsonNode items = node.path("items");
        if (items.isArray()) {
            for (int i = 0; i < items.size(); i++) {
                JsonNode item = items.get(i);
                JsonNode accepted = item.path("accepted");
                if (accepted.isArray()) {
                    for (int a = 0; a < accepted.size(); a++) {
                        texts.put("/items/" + i + "/accepted/" + a, accepted.get(a));
                    }
                }
                texts.put("/items/" + i + "/justification", item.path("justification"));
            }
        }
        texts.forEach((at, text) ->
                avatarTexts(text)
                        .forEach((variant, value) -> {
                            String choice = firstChoicePlaceholder(value);
                            if (choice != null) {
                                report.add(
                                        file,
                                        pointer + at + variantPointer(variant),
                                        key,
                                        ContentRule.CHOICE_PLACEHOLDER_IN_TARGET,
                                        "O placeholder {"
                                                + choice
                                                + "} não tem reserva neste texto das lacunas: as"
                                                + " respostas com as escolhas do aluno vão no"
                                                + " personalized do item.");
                            }
                        }));
        if (items.isArray()) {
            for (int i = 0; i < items.size(); i++) {
                checkPersonalizedWithChoice(
                        items.get(i).path("personalized"),
                        pointer + "/items/" + i + "/personalized",
                        "accepted",
                        items.get(i).path("itemKey").asString(null),
                        "A resposta personalizada sem whenLikes precisa de um {avatar.<campo>} ou"
                                + " {likes.<item>}: sem eles, ela sempre se aplica e esconde o"
                                + " accepted.",
                        file,
                        report);
            }
        }
    }

    /**
     * O primeiro placeholder de escolha da gramática no texto ({@code avatar.<campo>} de {@link
     * AvatarFeature#FIELDS} ou {@code likes.<itemKey>} no formato do Swipe), ou {@code null}.
     */
    private static String firstChoicePlaceholder(String text) {
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (isChoicePlaceholder(name)) {
                return name;
            }
        }
        return null;
    }

    /** Se o placeholder é de escolha e está na gramática do {@code text.schema}. */
    private static boolean isChoicePlaceholder(String name) {
        if (name.startsWith(AVATAR_PREFIX)) {
            return AvatarFeature.FIELDS.contains(name.substring(AVATAR_PREFIX.length()));
        }
        if (name.startsWith(LIKES_PREFIX)) {
            String itemKey = name.substring(LIKES_PREFIX.length());
            return itemKey.length() <= SwipeItem.MAX_ITEM_KEY_LENGTH
                    && SWIPE_ITEM_KEY.matcher(itemKey).matches();
        }
        return false;
    }

    /** Se o texto tem uma palavra fora dos placeholders; de um termo, conta só o texto. */
    private static boolean hasSpeechWord(String text) {
        String plain =
                TERM.matcher(text)
                        .replaceAll(match -> Matcher.quoteReplacement(" " + match.group(1) + " "));
        plain = PLACEHOLDER.matcher(plain).replaceAll(" ");
        return WORD_CHAR.matcher(plain).find();
    }

    private void checkSchema(JsonNode document, String schemaId, String file, Report report) {
        for (Error error : this.schemas.schema(schemaId).validate(document)) {
            String pointer = JsonPointers.of(error.getInstanceLocation());
            if ("required".equals(error.getKeyword()) && error.getProperty() != null) {
                pointer = pointer + "/" + JsonPointers.escape(error.getProperty());
            }
            report.addSchema(
                    file,
                    pointer,
                    JsonPointers.nearestKey(document, pointer),
                    error.getKeyword(),
                    error.getMessage());
        }
    }

    private static JsonNode read(Path file, Report report) {
        if (!Files.isRegularFile(file)) {
            report.add(file, "", null, ContentRule.MISSING_FILE, "Arquivo obrigatório ausente.");
            return null;
        }
        try {
            JsonNode node = (Files.size(file) == 0) ? null : MAPPER.readTree(file.toFile());
            if (node == null || node.isMissingNode()) {
                report.add(file, "", null, ContentRule.INVALID_JSON, "Arquivo vazio.");
                return null;
            }
            return node;
        } catch (JacksonException ex) {
            TokenStreamLocation location = ex.getLocation();
            String where =
                    (location != null)
                            ? " (linha "
                                    + location.getLineNr()
                                    + ", coluna "
                                    + location.getColumnNr()
                                    + ")"
                            : "";
            report.add(
                    file,
                    "",
                    null,
                    ContentRule.INVALID_JSON,
                    "JSON inválido" + where + ": " + ex.getOriginalMessage());
            return null;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /** As entradas da pasta, sem as ocultas ({@code .gitkeep}, {@code .DS_Store}). */
    private static List<Path> list(Path dir) {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.filter(entry -> !entry.getFileName().toString().startsWith("."))
                    .sorted()
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @FunctionalInterface
    private interface ActivityRule {

        void check(JsonNode activity, String pointer, String file, Report report);
    }

    @FunctionalInterface
    private interface MediaRule {

        void check(
                JsonNode activity,
                String pointer,
                String file,
                Map<String, JsonNode> media,
                Report report);
    }

    private record Located(String file, String pointer, String name) {}

    /** Um Estágio já lido: o arquivo do relatório, a chave do nome do arquivo e o documento. */
    private record StageDoc(String file, String fileKey, JsonNode node) {}

    /** O que as regras acumulam ao percorrer uma Unidade. */
    private static final class Scope {

        /** O manifesto de mídia: as entradas por {@code mediaKey}. */
        final Map<String, JsonNode> media;

        /** Os {@code mediaKey} que a Unidade usa. */
        final Set<String> referencedMedia = new HashSet<>();

        /**
         * As chaves de {@code usefulExpressions}; {@code null} sem a Unidade, e aí a existência da
         * chave não é conferida.
         */
        Set<String> expressionKeys;

        final Map<String, Map<String, List<Located>>> unitKeys = new LinkedHashMap<>();

        Scope(Map<String, JsonNode> media) {
            this.media = media;
        }
    }

    /** Ordena ponteiros pelos segmentos, com os índices em ordem numérica. */
    static final Comparator<String> POINTER_ORDER =
            (left, right) -> {
                String[] a = left.split("/", -1);
                String[] b = right.split("/", -1);
                for (int i = 0; i < Math.min(a.length, b.length); i++) {
                    int compared =
                            (a[i].matches("\\d+") && b[i].matches("\\d+"))
                                    ? Long.compare(Long.parseLong(a[i]), Long.parseLong(b[i]))
                                    : a[i].compareTo(b[i]);
                    if (compared != 0) {
                        return compared;
                    }
                }
                return Integer.compare(a.length, b.length);
            };

    /**
     * Junta os erros. Um erro de schema que só repete uma regra própria sai do relatório: o {@code
     * required} de {@code correctOptionKey} e de {@code correctResponseKey} (coberto por {@code
     * MISSING_ACCEPTED_ANSWER}) e o {@code oneOf}, o {@code type} da alternativa string e o {@code
     * required} da variante faltando (cobertos por {@code PRONOUN_VARIANTS_MISSING}). Qualquer
     * outro erro de schema fica.
     */
    private static final class Report {

        private final Path base;

        private final List<ContentError> rules = new ArrayList<>();

        private final List<SchemaError> schema = new ArrayList<>();

        Report(Path base) {
            this.base = base.toAbsolutePath();
        }

        void add(Path file, String pointer, String key, ContentRule rule, String message) {
            add(name(file), pointer, key, rule, message);
        }

        void add(String file, String pointer, String key, ContentRule rule, String message) {
            this.rules.add(new ContentError(file, pointer, key, rule, message));
        }

        void addSchema(String file, String pointer, String key, String keyword, String message) {
            this.schema.add(
                    new SchemaError(
                            new ContentError(
                                    file, pointer, key, ContentRule.SCHEMA_VIOLATION, message),
                            keyword));
        }

        List<ContentError> errors() {
            List<ContentError> all = new ArrayList<>(this.rules);
            for (SchemaError error : this.schema) {
                boolean covered = this.rules.stream().anyMatch(rule -> covers(rule, error));
                if (!covered && !all.contains(error.error())) {
                    all.add(error.error());
                }
            }
            all.sort(
                    Comparator.comparing(ContentError::file)
                            .thenComparing(ContentError::pointer, POINTER_ORDER)
                            .thenComparing(ContentError::rule)
                            .thenComparing(ContentError::message));
            return List.copyOf(all);
        }

        private static boolean covers(ContentError rule, SchemaError schema) {
            if (!rule.file().equals(schema.error().file())) {
                return false;
            }
            String at = rule.pointer();
            String pointer = schema.error().pointer();
            return switch (rule.rule()) {
                case MISSING_ACCEPTED_ANSWER ->
                        pointer.equals(at) && "required".equals(schema.keyword());
                case PRONOUN_VARIANTS_MISSING ->
                        (pointer.equals(at)
                                        && ("oneOf".equals(schema.keyword())
                                                || "type".equals(schema.keyword())))
                                || ("required".equals(schema.keyword())
                                        && pointer.startsWith(at + "/")
                                        && pointer.indexOf('/', at.length() + 1) < 0);
                default -> false;
            };
        }

        String name(Path file) {
            Path absolute = file.toAbsolutePath();
            Path relative =
                    absolute.startsWith(this.base) ? this.base.relativize(absolute) : absolute;
            return relative.toString().replace('\\', '/');
        }

        private record SchemaError(ContentError error, String keyword) {}
    }
}
