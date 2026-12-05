package com.fluveny.fluveny_backend.learning.preview;

import com.fluveny.fluveny_backend.content.ContentActivities;
import com.fluveny.fluveny_backend.content.UnitVersions;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * A prévia da equipe (história 4.4, FR-30, AD-6, AD-7, AD-8): as Unidades e as Versões que a equipe
 * pode ver, a Versão completa e a correção pelo mesmo {@link Grader#grade}, com as Variáveis e o
 * Conjunto de pronomes de exemplo. Só lê: nada aqui grava Progresso, XP, recibo, evento, Badge nem
 * conclusão, e nada publica evento de aplicação.
 *
 * <p>Com {@code fluveny.preview.include-unpublished=true} (homologação e o perfil {@code local}), a
 * equipe vê todas as versões gravadas; sem ela (produção, o padrão), só a publicada de cada
 * Unidade. Versão fora do que a lista mostraria é {@code 404 UNIT_VERSION_NOT_FOUND}.
 */
@Service
public class UnitPreview {

    /** Versão fora do que a lista da prévia mostra, ou inexistente. */
    public static final String UNIT_VERSION_NOT_FOUND = "UNIT_VERSION_NOT_FOUND";

    /** O formato do id da versão (AD-4). */
    private static final Logger log = LoggerFactory.getLogger(UnitPreview.class);

    private static final Pattern VERSION_ID = Pattern.compile("^sha256:[0-9a-f]{64}$");

    private final UnitVersions versions;

    private final ContentActivities activities;

    private final boolean includeUnpublished;

    UnitPreview(
            UnitVersions versions,
            ContentActivities activities,
            @Value("${fluveny.preview.include-unpublished:false}") boolean includeUnpublished) {
        this.versions = versions;
        this.activities = activities;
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
                content.usefulExpressions());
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
        ContentActivities.Found found = this.activities.find(versionId, attempt.activityKey());
        PronounSet pronounSet =
                (attempt.pronounSet() == null) ? PronounSet.THEY : attempt.pronounSet();
        GradeResult result =
                Grader.grade(
                        found.activity(),
                        attempt.answer(),
                        new StudentVars(graded(attempt.vars()), pronounSet));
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
