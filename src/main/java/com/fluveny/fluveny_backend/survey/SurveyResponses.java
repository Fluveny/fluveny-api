package com.fluveny.fluveny_backend.survey;

import com.fluveny.fluveny_backend.metrics.MetricsPublisher;
import com.fluveny.fluveny_backend.platform.events.TransientTransactions;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.survey.infrastructure.SurveyResponse;
import com.fluveny.fluveny_backend.survey.infrastructure.SurveyResponseStore;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A pesquisa de satisfação do fim da Unidade (história 3.10, FR-34, AD-14): uma resposta por Aluno
 * em {@code survey_responses}, da qual {@code survey} é o único dono e escritor. A resposta e o
 * {@code SURVEY_ANSWERED} (só as notas) são gravados na mesma transação Mongo, com a retentativa do
 * {@code TransientTransactionError}: uma falha não grava nada, e o App pode repetir.
 *
 * <p>Não confere se a Unidade foi concluída: isso exigiria {@code survey -> learning}, fora do
 * grafo da AD-3. Quem oferece a pesquisa é o App; uma resposta antes da conclusão é inofensiva.
 */
@Service
public class SurveyResponses {

    /** O {@code code} da segunda resposta do mesmo Aluno. */
    public static final String ALREADY_ANSWERED = "SURVEY_ALREADY_ANSWERED";

    private final SurveyResponseStore store;

    private final MetricsPublisher metrics;

    private final TransactionTemplate transaction;

    private final Clock clock;

    SurveyResponses(
            SurveyResponseStore store,
            MetricsPublisher metrics,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.store = store;
        this.metrics = metrics;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** Se o Aluno já respondeu, e quando. */
    public SurveyStatus status(String userId) {
        return this.store
                .find(userId)
                .map(response -> new SurveyStatus(true, response.answeredAt()))
                .orElseGet(SurveyStatus::notAnswered);
    }

    /**
     * Grava a resposta do Aluno e publica o {@code SURVEY_ANSWERED}, juntos.
     *
     * @param metricsId o identificador de {@code events} da sessão
     * @throws ApiException {@code 409 SURVEY_ALREADY_ANSWERED} se o Aluno já respondeu (inclusive
     *     numa requisição simultânea, mesmo que ela vença por {@code WriteConflict} depois das
     *     retentativas), sem gravar nem publicar nada
     */
    public SurveyStatus answer(String userId, UUID metricsId, SurveyAnswer answer) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(metricsId, "metricsId");
        Instant answeredAt = this.clock.instant().truncatedTo(ChronoUnit.MILLIS);
        SurveyResponse response =
                new SurveyResponse(
                        userId,
                        answer.confidence(),
                        answer.overall(),
                        comment(answer.comment()),
                        answeredAt);
        boolean wrote;
        try {
            wrote =
                    TransientTransactions.run(
                            "Resposta da pesquisa",
                            () ->
                                    Boolean.TRUE.equals(
                                            this.transaction.execute(status -> {
                                                if (!this.store.insert(response)) {
                                                    // Já respondida: desfaz, sem evento.
                                                    status.setRollbackOnly();
                                                    return false;
                                                }
                                                this.metrics.surveyAnswered(
                                                        metricsId,
                                                        response.confidence(),
                                                        response.overall());
                                                return true;
                                            })));
        } catch (RuntimeException ex) {
            if (this.store.find(userId).isPresent()) {
                // A corrida perdida por WriteConflict, depois das retentativas: a outra gravou.
                throw alreadyAnswered();
            }
            throw ex;
        }
        if (!wrote) {
            throw alreadyAnswered();
        }
        return new SurveyStatus(true, answeredAt);
    }

    private static ApiException alreadyAnswered() {
        return new ApiException(
                HttpStatus.CONFLICT, ALREADY_ANSWERED, "A pesquisa já foi respondida.");
    }

    /** Sem espaços nas pontas; vazio vira ausente. */
    static String comment(String comment) {
        if (comment == null) {
            return null;
        }
        String stripped = comment.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
