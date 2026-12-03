package com.fluveny.fluveny_backend.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Map;

/**
 * O perfil mínimo do Aluno (história 2.1): o que o App mostra e usa nas Falas. Montado só pelo
 * {@link StudentProfiles}.
 *
 * @param name o nome, se o Aluno informou
 * @param email o e-mail da conta, normalizado
 * @param country o país, se o Aluno informou no cadastro (história 2.6): o {@code name} em inglês
 *     de {@code countries.json}
 * @param pronounSet os pronomes; nulo vale como {@code THEY}
 * @param emailConfirmed se o Aluno já confirmou o e-mail (história 2.2)
 * @param emailConfirmationOverdue se o e-mail segue sem confirmar 7 dias depois do cadastro: o App
 *     mostra a faixa "Confirme seu e-mail para poder recuperar a senha." (história 2.8)
 * @param pendingEmail o e-mail novo da troca ainda não confirmada (história 2.9); nulo sem troca
 * @param avatar as escolhas do Avatar (história 3.2); nulo (ausente no JSON) sem nenhuma escolha
 * @param likes os gostos do Swipe (história 3.4), {@code itemKey → like | dislike}; nulo (ausente
 *     no JSON) sem nenhuma escolha
 */
@Schema(name = "StudentProfile")
public record StudentProfile(
        @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) String name,
        @Schema(requiredMode = RequiredMode.REQUIRED) String email,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        nullable = true,
                        description =
                                "O país informado no cadastro: o name em inglês de um país de"
                                        + " countries.json. Nulo se o Aluno não informou.")
                String country,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        nullable = true,
                        description = "Nulo vale como THEY (they/them).")
                PronounSet pronounSet,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description = "Se o e-mail já foi confirmado.")
                boolean emailConfirmed,
        @Schema(
                        requiredMode = RequiredMode.REQUIRED,
                        description =
                                "Se o e-mail segue sem confirmar 7 dias ou mais depois do"
                                        + " cadastro (relógio do servidor). Com true, o App"
                                        + " mostra a faixa \"Confirme seu e-mail para poder"
                                        + " recuperar a senha.\" com o Reenviar; até confirmar,"
                                        + " a recuperação de senha não envia nada.")
                boolean emailConfirmationOverdue,
        @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        nullable = true,
                        description =
                                "O e-mail novo pedido na troca de e-mail, até o Aluno abrir o"
                                        + " link enviado a ele. Nulo sem troca pendente.")
                String pendingEmail,
        // Ausente sem escolha: um $ref nulável sai no OpenAPI 3.1 como "type": "null" junto do
        // $ref, que o App não consegue tipar.
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        description =
                                "As escolhas do Avatar (Variáveis {avatar.<campo>}), gravadas"
                                        + " pelo PUT /students/me/avatar-choices. Ausente sem"
                                        + " nenhuma escolha.")
                StudentAvatar avatar,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        requiredMode = RequiredMode.NOT_REQUIRED,
                        description =
                                "Os gostos do Swipe (Variáveis {likes.<itemKey>}): itemKey →"
                                        + " like ou dislike, gravados pelo PUT"
                                        + " /students/me/swipe-choices. Gostos são as chaves com"
                                        + " like. Ausente sem nenhuma escolha.")
                Map<String, StudentLikes.Preference> likes) {

    /** Sem os gostos (antes da história 3.4). */
    public StudentProfile(
            String name,
            String email,
            String country,
            PronounSet pronounSet,
            boolean emailConfirmed,
            boolean emailConfirmationOverdue,
            String pendingEmail,
            StudentAvatar avatar) {
        this(
                name,
                email,
                country,
                pronounSet,
                emailConfirmed,
                emailConfirmationOverdue,
                pendingEmail,
                avatar,
                null);
    }

    /** Sem o e-mail, o nome, o país, o avatar nem os gostos. */
    @Override
    public String toString() {
        return "StudentProfile[emailConfirmed="
                + this.emailConfirmed
                + ", emailConfirmationOverdue="
                + this.emailConfirmationOverdue
                + "]";
    }
}
