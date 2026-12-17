package com.fluveny.fluveny_backend.team.web;

import com.fluveny.fluveny_backend.account.TeamAccount;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.security.SessionPrincipal;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import com.fluveny.fluveny_backend.team.TeamAccounts;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contas da equipe (história 4.3, FR-32, AD-13, UX-DR156): só o Administrador lista, cria, desativa
 * e reativa contas {@code ADMIN} e {@code CONTENT_CREATOR}. Contas de Aluno não aparecem e dão
 * {@code 404}. Com o cookie, toda escrita exige o {@code X-Fluveny-Client}.
 */
@RestController
@Tag(name = "team")
@RequiresRole(Role.ADMIN)
@RequestMapping("/api/v1/team/accounts")
class TeamAccountsController {

    private final TeamAccounts accounts;

    TeamAccountsController(TeamAccounts accounts) {
        this.accounts = accounts;
    }

    @Operation(
            operationId = "listTeamAccounts",
            description =
                    "As contas da equipe (ADMIN e CONTENT_CREATOR) em qualquer status, por nome e"
                            + " depois e-mail, sem Alunos e sem paginação. Só ADMIN: sem sessão,"
                            + " 401; outro papel, 403; sessão de conta desativada, 401"
                            + " ACCOUNT_DEACTIVATED.")
    @GetMapping
    ApiResponse<List<TeamAccount>> list() {
        return ApiResponse.of(this.accounts.list());
    }

    @Operation(
            operationId = "createTeamAccount",
            description =
                    "Cria a conta da equipe como INVITED e manda por e-mail o link de definição de"
                            + " senha (7 dias, uso único); nenhuma senha é criada nem exibida."
                            + " Responde 201 com a conta. E-mail de qualquer conta, inclusive de"
                            + " Aluno: 409 EMAIL_TAKEN, e nada é criado. Campo desconhecido, nome"
                            + " vazio ou com mais de 60 caracteres (sem os espaços das pontas) e"
                            + " papel fora de ADMIN e"
                            + " CONTENT_CREATOR: 400 VALIDATION_FAILED.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<TeamAccount> create(@Valid @RequestBody CreateTeamAccountRequest body) {
        return ApiResponse.of(this.accounts.create(body.name(), body.email(), body.role()));
    }

    @Operation(
            operationId = "deactivateTeamAccount",
            description =
                    "Desativa a conta: DEACTIVATED, sem nenhum link de uso único e com todas"
                            + " as sessões encerradas na hora (a próxima requisição delas dá 401"
                            + " ACCOUNT_DEACTIVATED). Responde 204. A própria conta (o id em"
                            + " qualquer grafia): 409 SELF_DEACTIVATION. O último Administrador"
                            + " ativo: 409 LAST_ACTIVE_ADMIN, também com desativações simultâneas."
                            + " Quem pede foi desativado no meio: 401 ACCOUNT_DEACTIVATED, nada"
                            + " muda. Conta inexistente, de Aluno, já desativada ou id inválido:"
                            + " 404.")
    @PostMapping("/{id}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deactivate(@PathVariable String id) {
        this.accounts.deactivate(SessionPrincipal.current().userId(), id);
    }

    @Operation(
            operationId = "reactivateTeamAccount",
            description =
                    "Reativa a conta desativada e responde 204. Com senha, volta a ACTIVE e entra"
                            + " com a mesma senha; desativada antes de definir a senha, volta a"
                            + " INVITED com um link novo por e-mail. Conta que não está desativada"
                            + " ou inexistente: 404.")
    @PostMapping("/{id}/reactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reactivate(@PathVariable String id) {
        this.accounts.reactivate(id);
    }

    @Operation(
            operationId = "setTeamAccountContentApprover",
            description =
                    "Marca (true) ou desmarca (false) a conta como Aprovadora de conteúdo e"
                            + " responde 204. Vale na próxima requisição da pessoa, sem novo"
                            + " login: só quem tem a marca aprova e publica versões em"
                            + " homologação. Repetir o mesmo valor também dá 204. Só conta ADMIN"
                            + " ou CONTENT_CREATOR ativa ou convidada: desativada, de Aluno,"
                            + " inexistente ou id inválido, 404. Corpo sem contentApprover ou"
                            + " com campo desconhecido: 400 VALIDATION_FAILED.")
    @PutMapping("/{id}/content-approver")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setContentApprover(
            @PathVariable String id, @Valid @RequestBody ContentApproverRequest body) {
        this.accounts.setContentApprover(
                SessionPrincipal.current().userId(), id, body.contentApprover());
    }
}
