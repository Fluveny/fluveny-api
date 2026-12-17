package com.fluveny.fluveny_backend.team;

import com.fluveny.fluveny_backend.account.StaffAccounts;
import com.fluveny.fluveny_backend.account.StaffRole;
import com.fluveny.fluveny_backend.account.TeamAccount;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.util.List;
import org.bson.types.ObjectId;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Os casos de uso do Administrador sobre as contas da equipe (história 4.3, FR-32, AD-3, AD-13):
 * listar, criar por convite, desativar e reativar, pela camada de aplicação de {@code account}. A
 * posse vem da sessão: o Administrador não desativa a própria conta.
 */
@Service
public class TeamAccounts {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(TeamAccounts.class);

    static final String SELF_DEACTIVATION = "SELF_DEACTIVATION";

    private final StaffAccounts accounts;

    TeamAccounts(StaffAccounts accounts) {
        this.accounts = accounts;
    }

    /** As contas da equipe, em qualquer status, por nome e depois e-mail. Sem Alunos. */
    public List<TeamAccount> list() {
        return this.accounts.list();
    }

    /**
     * Cria a conta convidada e manda o link de definição de senha.
     *
     * @throws ApiException {@code 409 EMAIL_TAKEN}
     */
    public TeamAccount create(String name, String email, StaffRole role) {
        return this.accounts.create(name, email, role);
    }

    /**
     * Desativa a conta {@code targetId}, pedida pelo Administrador {@code actorId} (da sessão).
     *
     * @throws ApiException {@code 409 SELF_DEACTIVATION} se é a própria conta; {@code 409
     *     LAST_ACTIVE_ADMIN}; {@code 404 NOT_FOUND}
     */
    public void deactivate(String actorId, String targetId) {
        // O id em outra grafia (hex maiúsculo) é a mesma conta: compara na forma canônica.
        String target = canonical(targetId);
        if (canonical(actorId).equals(target)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    SELF_DEACTIVATION,
                    "Você não pode desativar a própria conta.");
        }
        this.accounts.deactivate(actorId, target);
    }

    /** O id na forma canônica do Mongo (hex minúsculo); inválido, {@code 404}. */
    private static String canonical(String id) {
        if (id == null || !ObjectId.isValid(id)) {
            throw new ApiException(ErrorCode.NOT_FOUND, ErrorCode.NOT_FOUND.detail());
        }
        return new ObjectId(id).toHexString();
    }

    /**
     * Marca ou desmarca a conta da equipe como Aprovadora de conteúdo (história 8.9, AD-12).
     *
     * @throws ApiException {@code 404 NOT_FOUND} se ela não existe, é de Aluno ou está desativada
     */
    public void setContentApprover(String actorId, String targetId, boolean contentApprover) {
        String target = canonical(targetId);
        this.accounts.setContentApprover(target, contentApprover);
        log.info(
                "Aprovador de conteúdo: targetId={} contentApprover={} adminId={}",
                target,
                contentApprover,
                actorId);
    }

    /**
     * Reativa a conta desativada.
     *
     * @throws ApiException {@code 404 NOT_FOUND} se ela não está desativada
     */
    public void reactivate(String targetId) {
        this.accounts.reactivate(targetId);
    }
}
