package com.fluveny.fluveny_backend.content.publication;

import com.fluveny.fluveny_backend.content.RemoteMedia;
import com.fluveny.fluveny_backend.content.activity.ChoiceActivity;
import com.fluveny.fluveny_backend.content.activity.FreeActivity;
import com.fluveny.fluveny_backend.content.activity.GapsActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.content.validation.ContentError;
import com.fluveny.fluveny_backend.content.validation.ContentValidator;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSource;
import com.fluveny.fluveny_backend.platform.meta.MetaProperties;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Publica uma Versão de Unidade (AD-4, história 1.7): valida o pacote com as regras da CI (schema e
 * FR-29), confere que o {@code minAppVersion} renderiza cada Tipo usado (AD-11), calcula o id pelo
 * JSON canônico, grava a {@link UnitVersion} se ela ainda não existe e, com {@code publish}, move o
 * ponteiro {@code published}. Nada é gravado se alguma regra falhar.
 */
@Service
public class PublishUnitVersion {

    /** Se a compatibilidade de Tipo com o {@code minAppVersion} é conferida. */
    public enum TypeCheck {
        /** Toda publicação pela API. */
        ENFORCE,
        /** Só o carregador do perfil {@code local} (Decisão 5 da 1.7). */
        SKIP
    }

    /**
     * O resultado da publicação.
     *
     * @param versionId o id da versão
     * @param created se a versão foi gravada agora ({@code false}: já existia, nada novo)
     * @param published se o ponteiro aponta para ela depois desta chamada
     */
    public record Result(String versionId, boolean created, boolean published) {}

    private static final Logger log = LoggerFactory.getLogger(PublishUnitVersion.class);

    private static final Pattern SEMVER = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)");

    private final ContentValidator validator;

    private final UnitVersionStore versions;

    private final UnitPointerStore pointers;

    private final ObjectProvider<ActivityTypeSource> typeSources;

    private final MetaProperties meta;

    PublishUnitVersion(
            ContentValidator validator,
            UnitVersionStore versions,
            UnitPointerStore pointers,
            ObjectProvider<ActivityTypeSource> typeSources,
            MetaProperties meta) {
        this.validator = validator;
        this.versions = versions;
        this.pointers = pointers;
        this.typeSources = typeSources;
        this.meta = meta;
    }

    /**
     * @throws ApiException {@code 400 INVALID_ID} (chave fora do formato), {@code 422
     *     UNIT_KEY_MISMATCH}, {@code 422 INVALID_CONTENT} ou {@code 422 UNSUPPORTED_ACTIVITY_TYPE},
     *     os dois últimos com {@code errors}
     */
    public Result publish(String unitKey, JsonNode bundle, boolean publish, TypeCheck typeCheck) {
        validate(unitKey, bundle, typeCheck);
        String canonical = CanonicalJson.of(bundle);
        String id = CanonicalJson.sha256Id(canonical);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        JsonNode unit = bundle.get("unit");
        boolean created =
                this.versions.insertIfAbsent(
                        new UnitVersion(
                                id,
                                unitKey,
                                unit.get("schemaVersion").asInt(),
                                unit.get("order").asInt(),
                                canonical,
                                now));
        String previous =
                this.pointers.findById(unitKey).map(UnitPointer::publishedVersionId).orElse(null);
        if (publish) {
            this.pointers.move(unitKey, id, now);
        }
        boolean published = publish || id.equals(previous);
        log.info(
                "Publicação de {}: versionId={} created={} published={} publishedVersionId"
                        + " anterior={}",
                unitKey,
                id,
                created,
                published,
                previous);
        return new Result(id, created, published);
    }

    /**
     * A validação da publicação, sem gravar nada: o {@code unitKey} do pacote, o schema e o FR-29
     * e, com {@link TypeCheck#ENFORCE}, a compatibilidade de Tipo e de mídia com o {@code
     * minAppVersion}. A importação da versão aprovada (história 8.9) usa a mesma.
     *
     * @throws ApiException {@code 400 INVALID_ID}, {@code 422 UNIT_KEY_MISMATCH}, {@code 422
     *     INVALID_CONTENT} ou {@code 422 UNSUPPORTED_ACTIVITY_TYPE}, os dois últimos com {@code
     *     errors}
     */
    public void validate(String unitKey, JsonNode bundle, TypeCheck typeCheck) {
        ContentKeys.key(unitKey);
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
        if (typeCheck == TypeCheck.ENFORCE) {
            checkTypes(unitKey, bundle);
        }
    }

    /** A versão, se existe e é da Unidade. */
    public Optional<VersionInfo> version(String unitKey, String versionId) {
        ContentKeys.key(unitKey);
        ContentKeys.versionId(versionId);
        return this.versions
                .findById(versionId)
                .filter(version -> version.unitKey().equals(unitKey))
                .map(version ->
                        new VersionInfo(
                                version.id(),
                                version.unitKey(),
                                version.schemaVersion(),
                                version.order(),
                                version.createdAt(),
                                this.pointers
                                        .findById(unitKey)
                                        .map(pointer ->
                                                version.id().equals(pointer.publishedVersionId()))
                                        .orElse(false)));
    }

    /** Metadados de uma versão, sem o conteúdo. */
    public record VersionInfo(
            String versionId,
            String unitKey,
            int schemaVersion,
            int order,
            Instant createdAt,
            boolean published) {}

    /**
     * Se a publicação neste ambiente aceita uma Atividade do Tipo (história 8.3): a entrada de
     * {@code GET /api/v1/meta} tem {@code sinceAppVersion} não nulo e ≤ {@code minAppVersion}, a
     * mesma regra de {@link #checkTypes}.
     */
    public boolean publishable(String type) {
        String version = sinceVersions().get(type);
        return version != null && atMost(version, this.meta.minVersion());
    }

    /** O {@code sinceAppVersion} de cada entrada de {@code GET /api/v1/meta}. */
    private Map<String, String> sinceVersions() {
        Map<String, String> since = new HashMap<>();
        this.typeSources
                .orderedStream()
                .flatMap(source -> source.activityTypes().stream())
                .forEach(support -> {
                    // O primeiro source vence, inclusive com sinceAppVersion nulo (putIfAbsent
                    // deixaria um source posterior trocar o nulo).
                    if (!since.containsKey(support.type())) {
                        since.put(support.type(), support.sinceAppVersion());
                    }
                });
        return since;
    }

    /**
     * Cada Tipo usado precisa de {@code sinceAppVersion} não nulo e ≤ {@code minAppVersion}; a
     * Escolha {@code truefalse} ou {@code guesswho}, também a entrada {@code choice:<variant>}
     * (história 3.1); a Fala com {@code personalized}, {@code listener} ou {@code expressions},
     * também a entrada {@code speech:personalized} (história 3.6), com um erro por campo; a Lacuna
     * com {@code profile: true} ou item com {@code personalized} e a Resposta Livre com item do
     * Extra Help com {@code personalized}, também a entrada {@code gaps:profile} (história 3.7),
     * com um erro por campo; a Escolha com item com {@code personalized}, também a entrada {@code
     * choice:personalized} (história 3.8), com um erro por item; cada imagem {@code remote} do
     * catálogo do pacote, também a entrada {@code media:remote} (história 8.6), com um erro por
     * {@code mediaKey} em {@code media.json}.
     */
    public void checkTypes(String unitKey, JsonNode bundle) {
        List<ContentProblem> problems = typeProblems(unitKey, bundle);
        if (!problems.isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "UNSUPPORTED_ACTIVITY_TYPE",
                    "O conteúdo usa Tipo de Atividade que o App mínimo ("
                            + this.meta.minVersion()
                            + ") não renderiza; nada foi gravado.",
                    Map.of("errors", List.copyOf(problems)));
        }
    }

    /** Os erros de {@link #checkTypes}, sem lançar. O pacote precisa ter passado pelo schema. */
    private List<ContentProblem> typeProblems(String unitKey, JsonNode bundle) {
        Map<String, String> since = sinceVersions();
        String min = this.meta.minVersion();
        List<ContentProblem> problems = new ArrayList<>();
        JsonNode stages = bundle.get("stages");
        for (JsonNode stage : stages) {
            String file =
                    "units/" + unitKey + "/stages/" + stage.get("stageKey").asString() + ".json";
            JsonNode activities = stage.get("activities");
            for (int i = 0; i < activities.size(); i++) {
                JsonNode activity = activities.get(i);
                String type = activity.get("type").asString();
                String key = activity.path("activityKey").asString(null);
                String at = "/activities/" + i;
                checkType(type, since, min, file, at + "/type", key, problems);
                if (ChoiceActivity.TYPE.equals(type)) {
                    String variant =
                            ChoiceActivity.variantSupportType(
                                    activity.path("variant").asString(null));
                    if (variant != null) {
                        checkType(variant, since, min, file, at + "/variant", key, problems);
                    }
                    JsonNode items = activity.path("items");
                    for (int j = 0; j < items.size(); j++) {
                        if (items.get(j).has("personalized")) {
                            checkType(
                                    ChoiceActivity.PERSONALIZED_SUPPORT_TYPE,
                                    since,
                                    min,
                                    file,
                                    at + "/items/" + j + "/personalized",
                                    key,
                                    problems);
                        }
                    }
                }
                if (SpeechActivity.TYPE.equals(type)) {
                    for (String field : SpeechActivity.PERSONALIZED_FIELDS) {
                        if (activity.has(field)) {
                            checkType(
                                    SpeechActivity.PERSONALIZED_SUPPORT_TYPE,
                                    since,
                                    min,
                                    file,
                                    at + "/" + field,
                                    key,
                                    problems);
                        }
                    }
                }
                for (String field : profileFields(type, activity)) {
                    String version = since.get(GapsActivity.PROFILE_SUPPORT_TYPE);
                    if (version == null || !atMost(version, min)) {
                        problems.add(
                                new ContentProblem(
                                        file,
                                        at + field,
                                        key,
                                        "UNSUPPORTED_ACTIVITY_TYPE",
                                        profileMessage(field, version, min)));
                    }
                }
            }
        }
        // História 8.6: a imagem enviada pelo Painel (source remote) só a partir do App que a
        // renderiza.
        for (var entry : bundle.path("media").properties()) {
            if ("remote".equals(entry.getValue().path("source").asString(null))) {
                String version = since.get(RemoteMedia.SUPPORT_TYPE);
                if (version == null || !atMost(version, min)) {
                    problems.add(
                            new ContentProblem(
                                    "media.json",
                                    "/" + entry.getKey(),
                                    null,
                                    "UNSUPPORTED_ACTIVITY_TYPE",
                                    remoteMessage(version, min)));
                }
            }
        }
        return problems;
    }

    /**
     * Confere uma entrada de {@code GET /api/v1/meta}: o Tipo, ou {@code choice:<variant>} na
     * Escolha (história 3.1), com {@code sinceAppVersion} não nulo e ≤ {@code min}.
     */
    private static void checkType(
            String type,
            Map<String, String> since,
            String min,
            String file,
            String pointer,
            String activityKey,
            List<ContentProblem> problems) {
        String version = since.get(type);
        if (version == null || !atMost(version, min)) {
            problems.add(
                    new ContentProblem(
                            file,
                            pointer,
                            activityKey,
                            "UNSUPPORTED_ACTIVITY_TYPE",
                            message(type, version, min)));
        }
    }

    /**
     * Os ponteiros (relativos à Atividade) dos campos da história 3.7 que dependem de {@link
     * GapsActivity#PROFILE_SUPPORT_TYPE}: {@code /profile} com {@code true} e cada {@code
     * /items/<i>/personalized} das Lacunas, e cada {@code /extraHelp/items/<i>/personalized} da
     * Resposta Livre.
     */
    private static List<String> profileFields(String type, JsonNode activity) {
        List<String> fields = new ArrayList<>();
        JsonNode items;
        String prefix;
        if (GapsActivity.TYPE.equals(type)) {
            if (activity.path("profile").asBoolean(false)) {
                fields.add("/profile");
            }
            items = activity.path("items");
            prefix = "/items/";
        } else if (FreeActivity.TYPE.equals(type)) {
            items = activity.path("extraHelp").path("items");
            prefix = "/extraHelp/items/";
        } else {
            return fields;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).has("personalized")) {
                fields.add(prefix + i + "/personalized");
            }
        }
        return fields;
    }

    /**
     * O detalhe da recusa de um campo da história 3.7 ({@link #profileFields}), pelo campo real: o
     * {@code profile} das Lacunas ou o {@code personalized} de um item das Lacunas ou do Extra Help
     * da Resposta Livre.
     */
    private static String profileMessage(String field, String version, String min) {
        String subject;
        if (field.equals("/profile")) {
            subject = "O campo profile das Lacunas";
        } else if (field.startsWith("/extraHelp/")) {
            subject = "O campo personalized dos itens do Extra Help da Resposta Livre";
        } else {
            subject = "O campo personalized dos itens das Lacunas";
        }
        return (version == null)
                ? subject
                        + " ainda não tem sinceAppVersion ("
                        + GapsActivity.PROFILE_SUPPORT_TYPE
                        + "): nenhuma versão do App o renderiza."
                : subject
                        + " só é renderizado a partir do App "
                        + version
                        + ", acima do mínimo "
                        + min
                        + ".";
    }

    /** O detalhe da recusa de uma imagem {@code remote} (história 8.6). */
    private static String remoteMessage(String version, String min) {
        return (version == null)
                ? "A imagem enviada pelo Painel ainda não tem sinceAppVersion ("
                        + RemoteMedia.SUPPORT_TYPE
                        + "): nenhuma versão do App a renderiza."
                : "A imagem enviada pelo Painel só é renderizada a partir do App "
                        + version
                        + ", acima do mínimo "
                        + min
                        + ".";
    }

    /**
     * O detalhe da recusa: o Tipo, ou a variante da Escolha na entrada {@code choice:<variant>}
     * (história 3.1) ou da Fala em {@code speech:personalized} (história 3.6), que não é Tipo. Os
     * campos de {@code gaps:profile} (história 3.7) têm {@link #profileMessage}.
     */
    private static String message(String type, String version, String min) {
        int colon = type.indexOf(':');
        if (colon >= 0) {
            String owner =
                    SpeechActivity.TYPE.equals(type.substring(0, colon))
                            ? " da Fala"
                            : " da Escolha";
            String variant = "A variante " + type.substring(colon + 1) + owner;
            return (version == null)
                    ? variant + " ainda não tem sinceAppVersion: nenhuma versão do App a renderiza."
                    : variant
                            + " só é renderizada a partir do App "
                            + version
                            + ", acima do mínimo "
                            + min
                            + ".";
        }
        return (version == null)
                ? "O Tipo "
                        + type
                        + " ainda não tem sinceAppVersion: nenhuma versão do App o renderiza."
                : "O Tipo "
                        + type
                        + " só é renderizado a partir do App "
                        + version
                        + ", acima do mínimo "
                        + min
                        + ".";
    }

    /** {@code a ≤ b} em X.Y.Z; fora do formato, {@code false}. */
    static boolean atMost(String a, String b) {
        int[] left = parse(a);
        int[] right = parse(b);
        if (left == null || right == null) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            if (left[i] != right[i]) {
                return left[i] < right[i];
            }
        }
        return true;
    }

    private static int[] parse(String version) {
        Matcher matcher = SEMVER.matcher(version);
        if (!matcher.matches()) {
            return null;
        }
        try {
            return new int[] {
                Integer.parseInt(matcher.group(1)),
                Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3))
            };
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
