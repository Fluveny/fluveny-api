package com.fluveny.fluveny_backend.survey.web;

import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.security.SessionPrincipal;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import com.fluveny.fluveny_backend.survey.SurveyAnswer;
import com.fluveny.fluveny_backend.survey.SurveyResponses;
import com.fluveny.fluveny_backend.survey.SurveyStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A pesquisa de satisfação do Aluno da sessão (história 3.10, FR-34). O dono e o {@code metricsId}
 * vêm só da sessão; não há id na rota nem no corpo.
 */
@RestController
@Tag(name = "students")
@RequiresRole(Role.STUDENT)
@RequestMapping("/api/v1/students/me/survey")
class SurveyController {

    private static final String SESSION =
            " Sem sessão, com sessão vencida ou de conta fora de ACTIVE: 401 com"
                    + " WWW-Authenticate.";

    private final SurveyResponses responses;

    SurveyController(SurveyResponses responses) {
        this.responses = responses;
    }

    @Operation(
            operationId = "getMySurvey",
            description =
                    "Se o Aluno já respondeu a pesquisa de satisfação: {answered: false} ou"
                            + " {answered: true, answeredAt}. O App oferece a pesquisa só depois"
                            + " de concluir a Unidade e enquanto answered for false."
                            + SESSION)
    @GetMapping
    ApiResponse<SurveyStatus> status() {
        return ApiResponse.of(this.responses.status(SessionPrincipal.current().userId()));
    }

    @Operation(
            operationId = "answerMySurvey",
            description =
                    "Grava a resposta da pesquisa: confidence e overall de 1 a 5 e comment"
                            + " opcional (texto puro, até 1000 caracteres; os espaços das pontas"
                            + " saem e vazio vale como ausente). Responde 201 com {answered: true,"
                            + " answeredAt}. Publica o SURVEY_ANSWERED só com as duas notas, na"
                            + " mesma transação: uma falha responde 500 sem gravar nada, e o App"
                            + " pode repetir. Uma resposta por Aluno: a segunda (inclusive"
                            + " simultânea) dá 409 SURVEY_ALREADY_ANSWERED, sem gravar nem"
                            + " publicar: a resposta já está gravada, e o App trata como sucesso"
                            + " (por exemplo, ao repetir depois de perder o 201). Nota fora de 1 a 5 ou ausente, comentário longo demais"
                            + " ou campo desconhecido: 400 VALIDATION_FAILED. Não confere a"
                            + " conclusão da Unidade."
                            + SESSION
                            + " Com a sessão do navegador (cookie), exige X-Fluveny-Client, senão"
                            + " 403 CLIENT_HEADER_REQUIRED.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<SurveyStatus> answer(@Valid @RequestBody SurveyAnswer answer) {
        SessionPrincipal principal = SessionPrincipal.current();
        return ApiResponse.of(
                this.responses.answer(principal.userId(), principal.metricsId(), answer));
    }
}
