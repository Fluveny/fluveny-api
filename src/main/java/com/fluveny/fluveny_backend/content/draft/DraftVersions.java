package com.fluveny.fluveny_backend.content.draft;

import com.fluveny.fluveny_backend.content.publication.ContentKeys;
import com.fluveny.fluveny_backend.content.publication.ContentProblem;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.content.publication.UnitVersionApprovals;
import com.fluveny.fluveny_backend.content.publication.UnitVersionApprovals.VersionEntry;
import com.fluveny.fluveny_backend.content.publication.VersionActor;
import com.fluveny.fluveny_backend.content.publication.VersionApproval;
import com.fluveny.fluveny_backend.platform.security.SessionPrincipal;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * As Versões geradas do rascunho no Painel (AD-4, AD-12, história 8.9): gerar a versão do rascunho
 * sem pendências, listar as versões da Unidade, aprovar e publicar em homologação. Tudo atrás de
 * {@code fluveny.content.drafts-enabled} ({@code 404 DRAFTS_DISABLED} antes de tocar no banco).
 * Aprovar e publicar exigem a marca de Aprovador de conteúdo da sessão ({@link
 * SessionPrincipal#contentApprover()}), sem chamar {@code account}.
 */
@Service
public class DraftVersions {

    static final String DRAFT_HAS_PROBLEMS = "DRAFT_HAS_PROBLEMS";

    static final String CONTENT_APPROVER_REQUIRED = "CONTENT_APPROVER_REQUIRED";

    private final UnitDrafts drafts;

    private final PublishUnitVersion publisher;

    private final UnitVersionApprovals approvals;

    DraftVersions(UnitDrafts drafts, PublishUnitVersion publisher, UnitVersionApprovals approvals) {
        this.drafts = drafts;
        this.publisher = publisher;
        this.approvals = approvals;
    }

    /**
     * Gera a versão do rascunho: o mesmo pacote da prévia e da publicação, com a mesma validação
     * (schema, FR-29, compatibilidade de Tipo e de mídia com o {@code minAppVersion}). Grava como
     * candidata, sem mover o ponteiro, com o autor da sessão.
     *
     * @param draftRevision a revisão lida da parte Unidade
     * @param draftToken o {@code draftToken} lido do rascunho; diferente do atual (qualquer parte
     *     mudou), {@code 409 DRAFT_CONFLICT}
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 404
     *     DRAFT_NOT_FOUND}, {@code 409 DRAFT_CONFLICT} (revisão velha) ou {@code 422
     *     DRAFT_HAS_PROBLEMS} (com {@code problems}): nada é gravado
     */
    public PublishUnitVersion.Result generate(
            String unitKey, long draftRevision, String draftToken) {
        UnitDrafts.PreviewSnapshot snapshot = this.drafts.previewSnapshot(unitKey);
        if (snapshot.revision() != draftRevision) {
            throw this.drafts.unitConflict(unitKey, draftRevision);
        }
        if (!snapshot.draftToken().equals(draftToken)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "DRAFT_CONFLICT",
                    "O rascunho mudou depois da leitura (draftToken velho); releia e gere de"
                            + " novo. Nada foi gravado.");
        }
        List<ContentProblem> problems = new ArrayList<>(snapshot.problems());
        if (problems.isEmpty()) {
            // A mesma validação da importação e da publicação (schema, FR-29, Tipo e mídia).
            try {
                this.publisher.validate(unitKey, snapshot.bundle(), TypeCheck.ENFORCE);
            } catch (ApiException ex) {
                if (ex.getStatus() != HttpStatus.UNPROCESSABLE_CONTENT) {
                    throw ex;
                }
                problems.addAll(problemsOf(unitKey, ex));
            }
        }
        if (!problems.isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    DRAFT_HAS_PROBLEMS,
                    "O rascunho tem "
                            + problems.size()
                            + " pendência(s); nenhuma versão foi gerada.",
                    Map.of("problems", List.copyOf(problems)));
        }
        SessionPrincipal author = SessionPrincipal.current();
        return this.approvals.candidate(
                unitKey, snapshot.bundle(), new VersionActor(author.userId(), author.name()));
    }

    /**
     * As versões da Unidade, da mais recente para a mais antiga.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED} ou {@code 400 INVALID_ID}
     */
    public List<VersionEntry> list(String unitKey) {
        this.drafts.requireEnabled();
        ContentKeys.key(unitKey);
        return this.approvals.list(unitKey);
    }

    /**
     * Aprova a versão em nome da conta da sessão.
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 403 CONTENT_APPROVER_REQUIRED},
     *     {@code 400 INVALID_ID} ou {@code 404 UNIT_VERSION_NOT_FOUND}
     */
    public VersionApproval approve(String unitKey, String versionId) {
        this.drafts.requireEnabled();
        SessionPrincipal approver = requireApprover();
        return this.approvals.approve(
                unitKey, versionId, new VersionActor(approver.userId(), approver.name()));
    }

    /**
     * Publica a versão aprovada em homologação (move o ponteiro).
     *
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 403 CONTENT_APPROVER_REQUIRED},
     *     {@code 400 INVALID_ID}, {@code 404 UNIT_VERSION_NOT_FOUND}, {@code 409
     *     VERSION_NOT_APPROVED} ou {@code 422 UNSUPPORTED_ACTIVITY_TYPE}
     */
    public void publish(String unitKey, String versionId) {
        this.drafts.requireEnabled();
        SessionPrincipal actor = requireApprover();
        this.approvals.publish(unitKey, versionId, actor.userId());
    }

    /** Os erros de uma recusa da validação da publicação, no formato das pendências. */
    private static List<ContentProblem> problemsOf(String unitKey, ApiException ex) {
        List<ContentProblem> problems = new ArrayList<>();
        if (ex.getProperties().get("errors") instanceof List<?> errors) {
            for (Object error : errors) {
                if (error instanceof ContentProblem problem) {
                    problems.add(problem);
                }
            }
        }
        if (problems.isEmpty()) {
            problems.add(
                    new ContentProblem(
                            "units/" + unitKey + "/unit.json",
                            "",
                            unitKey,
                            ex.getCode(),
                            ex.getDetail()));
        }
        return problems;
    }

    private static SessionPrincipal requireApprover() {
        SessionPrincipal principal = SessionPrincipal.current();
        if (!principal.contentApprover()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    CONTENT_APPROVER_REQUIRED,
                    "Só quem é Aprovador de conteúdo aprova e publica versões.");
        }
        return principal;
    }
}
