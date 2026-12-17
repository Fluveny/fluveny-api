package com.fluveny.fluveny_backend.content;

import com.fluveny.fluveny_backend.content.activity.Activity;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.draft.DraftViews;
import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.content.publication.ContentProblem;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * O rascunho atual de uma Unidade como a prévia da equipe o mostra (história 8.8, FR-30, AD-7): a
 * porta de {@code learning} para o rascunho, como o {@link UnitVersions} é para as versões. Monta
 * os Estágios e as Atividades do rascunho remontado, com o JSON cru e a revisão de cada Atividade,
 * a Atividade tipada quando ela não tem pendência e as pendências separadas por Atividade e da
 * Unidade. Só lê: nada daqui grava no rascunho nem publica.
 *
 * <p>Atrás de {@code fluveny.content.drafts-enabled}, como as rotas do editor: desligada, {@code
 * 404 DRAFTS_DISABLED}.
 */
@Service
public class DraftPreviews {

    private static final Logger log = LoggerFactory.getLogger(DraftPreviews.class);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** O ponteiro de uma pendência dentro de uma Atividade do Estágio. */
    private static final Pattern ACTIVITY_POINTER = Pattern.compile("^/activities/(\\d+)(/.*)?$");

    /** A regra da pendência de uma Atividade que passou no schema mas não pôde ser lida. */
    public static final String UNREADABLE_ACTIVITY = "PREVIEW_UNREADABLE_ACTIVITY";

    /** A regra da pendência de uma {@code activityKey} que aparece mais de uma vez no rascunho. */
    public static final String DUPLICATE_ACTIVITY = "PREVIEW_DUPLICATE_ACTIVITY";

    private final UnitDrafts drafts;

    DraftPreviews(UnitDrafts drafts) {
        this.drafts = drafts;
    }

    /**
     * Uma pendência de validação do rascunho, no formato das pendências do editor.
     *
     * @param file o arquivo, relativo a {@code content/} ({@code units/unit-1/stages/s1.json})
     * @param pointer o ponteiro JSON (RFC 6901) dentro do arquivo
     * @param key a chave mais próxima, ou {@code null}
     * @param rule a regra violada
     * @param message a explicação, em pt-BR
     */
    @Schema(name = "PreviewDraftProblem")
    public record Problem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String file,
            @Schema(requiredMode = RequiredMode.REQUIRED) String pointer,
            String key,
            @Schema(requiredMode = RequiredMode.REQUIRED) String rule,
            @Schema(requiredMode = RequiredMode.REQUIRED) String message) {

        static Problem of(ContentProblem problem) {
            return new Problem(
                    problem.file(),
                    problem.pointer(),
                    problem.key(),
                    problem.rule(),
                    problem.message());
        }
    }

    /**
     * O rascunho montado para a prévia.
     *
     * @param revision a revisão da parte Unidade do rascunho
     * @param updatedAt a gravação mais recente de qualquer parte
     * @param title o título da Unidade; o {@code unitKey} se o título está fora do formato
     * @param stages na ordem de {@code unit.stages}; Estágio que falta fica de fora (a pendência
     *     aponta)
     * @param usefulExpressions só as que estão no formato (as outras têm pendência)
     * @param media as imagens {@code remote} que o rascunho usa, por {@code mediaKey}
     * @param unitProblems as pendências fora de Atividade
     */
    public record Draft(
            String unitKey,
            long revision,
            Instant updatedAt,
            int order,
            ContentText title,
            List<Stage> stages,
            List<UnitVersions.UsefulExpression> usefulExpressions,
            Map<String, RemoteMedia> media,
            List<Problem> unitProblems) {

        public Draft {
            stages = List.copyOf(stages);
            usefulExpressions = List.copyOf(usefulExpressions);
            media = Collections.unmodifiableMap(new TreeMap<>(media));
            unitProblems = List.copyOf(unitProblems);
        }

        /**
         * A primeira ocorrência da Atividade no rascunho, em qualquer Estágio; {@code null} se não
         * está nele. Uma chave repetida tem pendência em todas as ocorrências.
         */
        public Located find(String activityKey) {
            for (Stage stage : this.stages) {
                for (DraftActivity activity : stage.activities()) {
                    if (activity.activityKey().equals(activityKey)) {
                        return new Located(stage.stageKey(), activity);
                    }
                }
            }
            return null;
        }
    }

    /** Uma Atividade e o Estágio dela. */
    public record Located(String stageKey, DraftActivity activity) {}

    /**
     * Um Estágio do rascunho.
     *
     * @param title o título; o {@code stageKey} se está fora do formato
     * @param completion a frase do fim do Estágio; nula sem ela ou fora do formato
     */
    public record Stage(
            String stageKey,
            ContentText title,
            ContentText completion,
            List<DraftActivity> activities) {

        public Stage {
            activities = List.copyOf(activities);
        }
    }

    /**
     * Uma Atividade do rascunho.
     *
     * @param activityKey a chave da parte no rascunho
     * @param revision a revisão da parte Atividade no rascunho
     * @param json a Atividade como está gravada, com os campos {@code x-fluveny-secret}
     * @param activity a Atividade tipada; nula quando ela tem pendência
     * @param problems as pendências desta Atividade; vazia quando ela pode ser respondida
     */
    public record DraftActivity(
            String activityKey,
            long revision,
            ObjectNode json,
            Activity activity,
            List<Problem> problems) {

        public DraftActivity {
            Objects.requireNonNull(activityKey, "activityKey");
            problems = List.copyOf(problems);
        }
    }

    /**
     * O rascunho atual da Unidade.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID} ou {@code 404
     *     DRAFT_NOT_FOUND}
     */
    public Draft read(String unitKey) {
        UnitDrafts.PreviewSnapshot snapshot = this.drafts.previewSnapshot(unitKey);
        JsonNode bundle = snapshot.bundle();
        JsonNode unit = bundle.path("unit");
        String stagesDir = "units/" + unitKey + "/stages/";

        // As pendências de cada Atividade, pelo arquivo do Estágio e pelo índice no ponteiro.
        Map<String, Map<Integer, List<Problem>>> byActivity = new HashMap<>();
        List<Problem> unitProblems = new ArrayList<>();
        for (ContentProblem problem : snapshot.problems()) {
            Problem converted = Problem.of(problem);
            String file = problem.file();
            Matcher pointer =
                    ACTIVITY_POINTER.matcher((problem.pointer() == null) ? "" : problem.pointer());
            Integer index = pointer.matches() ? parseIndex(pointer.group(1)) : null;
            if (file != null
                    && file.startsWith(stagesDir)
                    && file.endsWith(".json")
                    && index != null) {
                String stageKey =
                        file.substring(stagesDir.length(), file.length() - ".json".length());
                byActivity
                        .computeIfAbsent(stageKey, key -> new HashMap<>())
                        .computeIfAbsent(index, key -> new ArrayList<>())
                        .add(converted);
                continue;
            }
            unitProblems.add(converted);
        }

        // Quantas vezes cada activityKey aparece: a repetida não é corrigida (qual seria?).
        Map<String, Integer> occurrences = new HashMap<>();
        snapshot.stages()
                .forEach(stage ->
                        stage.activities()
                                .forEach(activity ->
                                        occurrences.merge(
                                                activity.activityKey(), 1, Integer::sum)));

        List<Stage> stages = new ArrayList<>();
        JsonNode stageNodes = bundle.path("stages");
        for (int s = 0; s < snapshot.stages().size(); s++) {
            DraftViews.StageDraft part = snapshot.stages().get(s);
            JsonNode stage = stageNodes.get(s);
            String stageKey = part.stageKey();
            String file = stagesDir + stageKey + ".json";
            Map<Integer, List<Problem>> stageProblems = byActivity.getOrDefault(stageKey, Map.of());
            List<DraftActivity> activities = new ArrayList<>();
            JsonNode nodes = stage.path("activities");
            for (int i = 0; i < part.activities().size(); i++) {
                DraftViews.ActivityDraft activityPart = part.activities().get(i);
                List<Problem> problems = new ArrayList<>(stageProblems.getOrDefault(i, List.of()));
                if (occurrences.get(activityPart.activityKey()) > 1) {
                    problems.add(
                            new Problem(
                                    file,
                                    "/activities/" + i,
                                    activityPart.activityKey(),
                                    DUPLICATE_ACTIVITY,
                                    "A Atividade "
                                            + activityPart.activityKey()
                                            + " aparece mais de uma vez no rascunho."));
                }
                activities.add(
                        activity(
                                unitKey,
                                activityPart,
                                nodes.get(i),
                                problems,
                                file,
                                "/activities/" + i));
            }
            // Pendência com índice fora da lista (não acontece com o pacote remontado) vai para a
            // Unidade, para não sumir.
            int size = part.activities().size();
            stageProblems.entrySet().stream()
                    .filter(entry -> entry.getKey() >= size)
                    .forEach(entry -> unitProblems.addAll(entry.getValue()));
            ContentText title = textOr(stage.get("title"), null);
            if (title == null) {
                log.warn(
                        "Prévia do rascunho de {}: o título do Estágio {} está fora do formato; vale a chave.",
                        unitKey,
                        stageKey);
                title = ContentText.plain(stageKey);
            }
            stages.add(
                    new Stage(stageKey, title, textOr(stage.get("completion"), null), activities));
        }
        // Pendência de Atividade de um Estágio que não entrou no pacote vai para a Unidade.
        byActivity.forEach((stageKey, problems) -> {
            if (stages.stream().noneMatch(stage -> stage.stageKey().equals(stageKey))) {
                problems.values().forEach(unitProblems::addAll);
            }
        });

        List<UnitVersions.UsefulExpression> expressions = new ArrayList<>();
        JsonNode expressionNodes = unit.path("usefulExpressions");
        for (int i = 0; i < expressionNodes.size(); i++) {
            try {
                expressions.add(
                        MAPPER.treeToValue(
                                expressionNodes.get(i), UnitVersions.UsefulExpression.class));
            } catch (RuntimeException invalid) {
                // A pendência já está em unitProblems.
                log.warn(
                        "Prévia do rascunho de {}: a Expressão Útil {} está fora do formato e fica de fora.",
                        unitKey,
                        i);
            }
        }

        ContentText title = textOr(unit.get("title"), null);
        if (title == null) {
            log.warn(
                    "Prévia do rascunho de {}: o título da Unidade está fora do formato; vale a chave.",
                    unitKey);
            title = ContentText.plain(unitKey);
        }
        JsonNode order = unit.get("order");
        if (order == null || !order.isInt()) {
            log.warn(
                    "Prévia do rascunho de {}: a ordem da Unidade está fora do formato; vale 0.",
                    unitKey);
        }

        return new Draft(
                unitKey,
                snapshot.revision(),
                snapshot.updatedAt(),
                (order != null && order.isInt()) ? order.asInt() : 0,
                title,
                stages,
                expressions,
                RemoteMedia.usedBy(bundle),
                unitProblems);
    }

    private static DraftActivity activity(
            String unitKey,
            DraftViews.ActivityDraft part,
            JsonNode node,
            List<Problem> problems,
            String file,
            String pointer) {
        ObjectNode json =
                (node instanceof ObjectNode object) ? object.deepCopy() : MAPPER.createObjectNode();
        String activityKey = part.activityKey();
        if (!problems.isEmpty()) {
            return new DraftActivity(activityKey, part.revision(), json, null, problems);
        }
        try {
            return new DraftActivity(
                    activityKey,
                    part.revision(),
                    json,
                    MAPPER.treeToValue(json, Activity.class),
                    List.of());
        } catch (RuntimeException unreadable) {
            // Passou no schema e não desserializa: não deveria acontecer (o ActivityFidelityTest
            // trava schema e records), mas a prévia mostra a Atividade com a pendência em vez de
            // falhar a rota inteira.
            log.warn(
                    "Prévia do rascunho de {}: a Atividade {} passou no schema e não pôde ser lida ({}).",
                    unitKey,
                    activityKey,
                    unreadable.getClass().getSimpleName());
            return new DraftActivity(
                    activityKey,
                    part.revision(),
                    json,
                    null,
                    List.of(
                            new Problem(
                                    file,
                                    pointer,
                                    activityKey,
                                    UNREADABLE_ACTIVITY,
                                    "A Atividade não pôde ser montada para a prévia.")));
        }
    }

    private static ContentText textOr(JsonNode node, ContentText fallback) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return fallback;
        }
        try {
            ContentText text = MAPPER.treeToValue(node, ContentText.class);
            return (text == null) ? fallback : text;
        } catch (RuntimeException invalid) {
            return fallback;
        }
    }

    private static Integer parseIndex(String digits) {
        try {
            return Integer.valueOf(digits);
        } catch (NumberFormatException tooLarge) {
            return null;
        }
    }
}
