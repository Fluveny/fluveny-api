package com.fluveny.fluveny_backend.learning.preview;

import com.fluveny.fluveny_backend.content.ContentActivities;
import com.fluveny.fluveny_backend.content.DraftPreviews;
import com.fluveny.fluveny_backend.content.UnitVersions;
import com.fluveny.fluveny_backend.content.activity.Answer;
import com.fluveny.fluveny_backend.content.render.PronounSet;
import com.fluveny.fluveny_backend.learning.grading.GradeResult;
import com.fluveny.fluveny_backend.learning.grading.Grader;
import com.fluveny.fluveny_backend.learning.grading.StudentVars;
import com.fluveny.fluveny_backend.learning.visitor.AttemptGrading;
import com.fluveny.fluveny_backend.learning.visitor.AttemptResult;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A prévia da equipe (histórias 4.4 e 8.8, FR-30, AD-6, AD-7, AD-8): as Unidades e as Versões que a
 * equipe pode ver, a Versão completa, o rascunho atual com as pendências e a correção pelo mesmo
 * {@link Grader#grade}, com as Variáveis e o Conjunto de pronomes de exemplo. Só lê: nada aqui
 * grava Progresso, XP, recibo, evento, Badge nem conclusão, nada muda o rascunho e nada publica
 * evento de aplicação.
 *
 * <p>Com {@code fluveny.preview.include-unpublished=true} (homologação e o perfil {@code local}), a
 * equipe vê todas as versões gravadas; sem ela (produção, o padrão), só a publicada de cada
 * Unidade. Versão fora do que a lista mostraria é {@code 404 UNIT_VERSION_NOT_FOUND}.
 */
@Service
public class UnitPreview {

    /** Versão fora do que a lista da prévia mostra, ou inexistente. */
    public static final String UNIT_VERSION_NOT_FOUND = "UNIT_VERSION_NOT_FOUND";

    /** Atividade do rascunho com pendência: não há o que corrigir (história 8.8). */
    public static final String PREVIEW_ACTIVITY_HAS_PROBLEMS = "PREVIEW_ACTIVITY_HAS_PROBLEMS";

    /** A prévia do rascunho está velha: o mesmo código do editor (história 8.8). */
    public static final String DRAFT_CONFLICT = "DRAFT_CONFLICT";

    private static final Logger log = LoggerFactory.getLogger(UnitPreview.class);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** O formato do id da versão (AD-4). */
    private static final Pattern VERSION_ID = Pattern.compile("^sha256:[0-9a-f]{64}$");

    private final UnitVersions versions;

    private final ContentActivities activities;

    private final DraftPreviews drafts;

    private final boolean includeUnpublished;

    UnitPreview(
            UnitVersions versions,
            ContentActivities activities,
            DraftPreviews drafts,
            @Value("${fluveny.preview.include-unpublished:false}") boolean includeUnpublished) {
        this.versions = versions;
        this.activities = activities;
        this.drafts = drafts;
        this.includeUnpublished = includeUnpublished;
    }

    /**
     * As Unidades com ao menos uma versão visível, por {@code order} e depois {@code unitKey}, cada
     * uma com as versões visíveis da mais recente para a mais antiga.
     */
    public List<PreviewViews.Unit> units() {
        List<PreviewViews.Unit> units = new ArrayList<>();
        for (UnitVersions.UnitHistory history : this.versions.units()) {
            String published = history.publishedVersionId();
            List<UnitVersions.VersionMeta> visible =
                    history.versions().stream()
                            .filter(meta ->
                                    this.includeUnpublished || meta.versionId().equals(published))
                            .toList();
            if (visible.isEmpty()) {
                continue;
            }
            // O título e a ordem da publicada, se ela está na lista; senão, os da mais recente.
            UnitVersions.VersionMeta shown =
                    visible.stream()
                            .filter(meta -> meta.versionId().equals(published))
                            .findFirst()
                            .orElse(visible.get(0));
            // Uma versão ilegível (sem documento, ou JSON que não desserializa) tira só a Unidade
            // dela da lista, com o log: as outras seguem.
            UnitVersions.Content content;
            try {
                content = this.versions.content(shown.versionId()).orElse(null);
            } catch (RuntimeException failure) {
                log.error(
                        "Prévia: a versão {} da Unidade {} não pôde ser lida; a Unidade fica fora da lista.",
                        shown.versionId(),
                        history.unitKey(),
                        failure);
                continue;
            }
            if (content == null) {
                log.error(
                        "Prévia: a versão {} da Unidade {} está listada sem documento; a Unidade fica fora da lista.",
                        shown.versionId(),
                        history.unitKey());
                continue;
            }
            units.add(
                    new PreviewViews.Unit(
                            history.unitKey(),
                            shown.order(),
                            content.title(),
                            visible.stream()
                                    .map(meta ->
                                            new PreviewViews.VersionSummary(
                                                    meta.versionId(),
                                                    meta.createdAt(),
                                                    meta.versionId().equals(published)))
                                    .toList()));
        }
        units.sort(
                Comparator.comparingInt(PreviewViews.Unit::order)
                        .thenComparing(PreviewViews.Unit::unitKey));
        return units;
    }

    /**
     * A Versão completa, com os Estágios em ordem e as Atividades com todos os campos.
     *
     * @throws ApiException {@code 400 INVALID_ID} se o id está fora do formato; {@code 404
     *     UNIT_VERSION_NOT_FOUND} se a versão não existe ou está fora do que a lista mostra
     */
    public PreviewViews.Version version(String versionId) {
        Visible visible = visible(versionId);
        UnitVersions.Content content = visible.content();
        return new PreviewViews.Version(
                content.versionId(),
                content.unitKey(),
                content.order(),
                content.title(),
                content.createdAt(),
                visible.published(),
                content.stages(),
                content.usefulExpressions(),
                content.media());
    }

    /**
     * O rascunho atual da Unidade (história 8.8), na forma da {@link #version}: os Estágios na
     * ordem, as Atividades como estão no rascunho, cada uma com as próprias pendências, e as
     * pendências fora de Atividade. Não depende de {@code fluveny.preview.include-unpublished}: o
     * rascunho só existe onde o editor está ligado.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID} ou {@code 404
     *     DRAFT_NOT_FOUND}
     */
    public PreviewViews.Draft draft(String unitKey) {
        DraftPreviews.Draft draft = this.drafts.read(unitKey);
        return new PreviewViews.Draft(
                null,
                draft.revision(),
                draft.unitKey(),
                draft.order(),
                draft.title(),
                draft.updatedAt(),
                draft.updatedAt(),
                false,
                draft.stages().stream()
                        .map(stage ->
                                new PreviewViews.DraftStage(
                                        stage.stageKey(),
                                        stage.title(),
                                        stage.activities().stream()
                                                .<JsonNode>map(UnitPreview::draftActivity)
                                                .toList(),
                                        stage.completion()))
                        .toList(),
                draft.usefulExpressions(),
                draft.media(),
                draft.unitProblems());
    }

    /** A Atividade do rascunho com {@code draftRevision} e {@code problems}. */
    private static ObjectNode draftActivity(DraftPreviews.DraftActivity activity) {
        ObjectNode json = activity.json().deepCopy();
        json.put("draftRevision", activity.revision());
        json.set("problems", MAPPER.valueToTree(activity.problems()));
        return json;
    }

    /**
     * Corrige a resposta contra a Atividade do rascunho atual, pelo mesmo {@link Grader#grade} e
     * com as mesmas regras do {@link #attempt}. Não grava nada, nem no rascunho.
     *
     * <p>A ordem das recusas: a revisão da Unidade ({@code 409}), a Atividade fora do rascunho
     * ({@code 404}), a revisão da Atividade ({@code 409}) e a pendência ({@code 422}). Prévia velha
     * vence a Atividade desconhecida: abrir de novo é o que resolve as duas.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID} ou {@code 404
     *     DRAFT_NOT_FOUND} como em {@link #draft}; {@code 409 DRAFT_CONFLICT} (com {@code current})
     *     se {@code draftRevision} ou {@code activityRevision} não é a atual; {@code 404 NOT_FOUND}
     *     se a Atividade não está no rascunho; {@code 422 PREVIEW_ACTIVITY_HAS_PROBLEMS} se ela tem
     *     pendência (inclusive chave repetida); {@code 400 INVALID_ANSWER} pelo corretor
     */
    public AttemptResult draftAttempt(String unitKey, PreviewDraftAttempt attempt) {
        Objects.requireNonNull(attempt, "attempt");
        DraftPreviews.Draft draft = this.drafts.read(unitKey);
        if (attempt.draftRevision() != draft.revision()) {
            Map<String, Object> current = new LinkedHashMap<>();
            current.put("unitKey", unitKey);
            current.put("revision", draft.revision());
            throw draftConflict(attempt.draftRevision(), draft.revision(), current);
        }
        DraftPreviews.Located located = draft.find(attempt.activityKey());
        if (located == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "A Atividade não existe no rascunho.");
        }
        DraftPreviews.DraftActivity activity = located.activity();
        if (attempt.activityRevision() != activity.revision()) {
            Map<String, Object> current = new LinkedHashMap<>();
            current.put("activityKey", activity.activityKey());
            current.put("revision", activity.revision());
            throw draftConflict(attempt.activityRevision(), activity.revision(), current);
        }
        if (activity.activity() == null || !activity.problems().isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    PREVIEW_ACTIVITY_HAS_PROBLEMS,
                    "A Atividade tem pendências no rascunho; corrija antes de responder.");
        }
        return grade(
                new ContentActivities.Found(
                        null, unitKey, located.stageKey(), activity.activity(), false),
                attempt.answer(),
                attempt.vars(),
                attempt.pronounSet());
    }

    /**
     * A prévia velha: o mesmo {@code DRAFT_CONFLICT} do editor, com {@code current} só com a chave
     * e a revisão atual da parte (sem o conteúdo, que a prévia relê ao abrir de novo).
     */
    private static ApiException draftConflict(long sent, long current, Map<String, Object> view) {
        return new ApiException(
                HttpStatus.CONFLICT,
                DRAFT_CONFLICT,
                "O rascunho mudou depois que a prévia foi aberta (revisão "
                        + sent
                        + ", atual "
                        + current
                        + "); abra a prévia de novo.",
                Map.of("current", view));
    }

    /**
     * Corrige a resposta pelo {@link Grader#grade}, com as Variáveis (menos o nome e o país, que
     * chegam como tokens na resposta, {@link #graded}) e o pronome enviados, e devolve o Resultado
     * com {@code expected} e as justificativas e {@code xpAwarded} 0. Não grava nada.
     *
     * @throws ApiException {@code 400 INVALID_ID} e {@code 404 UNIT_VERSION_NOT_FOUND} como em
     *     {@link #version}; {@code 404 NOT_FOUND} se a Atividade não está na versão; {@code 400
     *     INVALID_ANSWER} pelo corretor (resposta fora do formato, de outro Tipo ou Tipo
     *     expositivo)
     */
    public AttemptResult attempt(String versionId, PreviewAttempt attempt) {
        Objects.requireNonNull(attempt, "attempt");
        visible(versionId);
        return grade(
                this.activities.find(versionId, attempt.activityKey()),
                attempt.answer(),
                attempt.vars(),
                attempt.pronounSet());
    }

    /**
     * A correção das duas prévias: o {@link Grader#grade} com as Variáveis de exemplo e o pronome
     * (ausente vale {@code THEY}), e o Resultado sempre com {@code expected} e as justificativas e
     * {@code xpAwarded} 0, sem recibo.
     */
    private static AttemptResult grade(
            ContentActivities.Found found,
            Answer answer,
            Map<String, String> vars,
            PronounSet pronounSet) {
        GradeResult result =
                Grader.grade(
                        found.activity(),
                        answer,
                        new StudentVars(
                                graded(vars), (pronounSet == null) ? PronounSet.THEY : pronounSet));
        return AttemptGrading.toResult(found, result, true, 0, null);
    }

    /**
     * As Variáveis que vão ao corretor: as enviadas, menos o nome e o país. Como na Tentativa do
     * Aluno, o App troca esses dois valores pelos tokens ({@code {name}}, {@code {country}}) antes
     * de enviar a resposta, e o corretor compara token com token (as Lacunas comparam o {@code
     * accepted} cru); com o valor no lugar do placeholder, a Fala deixaria de aceitar a transcrição
     * com o token.
     */
    static Map<String, String> graded(Map<String, String> vars) {
        Map<String, String> graded = new HashMap<>(vars);
        TOKENIZED.forEach(graded::remove);
        return graded;
    }

    /** As Variáveis que o App troca pelos tokens antes de enviar (o {@code SPOKEN_VARIABLES}). */
    private static final List<String> TOKENIZED = List.of("name", "country");

    private Visible visible(String versionId) {
        if (versionId == null || !VERSION_ID.matcher(versionId).matches()) {
            throw new ApiException(
                    ErrorCode.INVALID_ID, "O id da versão deve ser sha256:<64 dígitos hex>.");
        }
        // Sem a flag, só a publicada: a outra é recusada pelo ponteiro, antes de ler o documento.
        if (!this.includeUnpublished && !this.versions.isPublished(versionId)) {
            throw notFound();
        }
        UnitVersions.Content content =
                this.versions.content(versionId).orElseThrow(UnitPreview::notFound);
        boolean published =
                this.versions
                        .publishedVersionId(content.unitKey())
                        .map(versionId::equals)
                        .orElse(false);
        if (!published && !this.includeUnpublished) {
            throw notFound();
        }
        return new Visible(content, published);
    }

    private static ApiException notFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                UNIT_VERSION_NOT_FOUND,
                "A versão não existe ou não está disponível na prévia deste ambiente.");
    }

    private record Visible(UnitVersions.Content content, boolean published) {}
}
