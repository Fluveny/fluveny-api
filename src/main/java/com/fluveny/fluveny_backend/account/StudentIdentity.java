package com.fluveny.fluveny_backend.account;

import java.util.Map;
import java.util.UUID;

/**
 * O que {@code learning} lê da conta do Aluno (histórias 2.4 e 3.6): o identificador de métricas, o
 * pronome e as Variáveis de escolha do corretor. Sem e-mail, nome, país, data de nascimento nem o
 * id da conta.
 *
 * @param metricsId o identificador de {@code events}; não é o id da conta
 * @param pronounSet os pronomes; nulo vale como they/them
 * @param variables as Variáveis do Avatar e do Swipe, por placeholder sem as chaves: {@code
 *     avatar.<campo>} → o valor escolhido e {@code likes.<item>} → {@code like} ou {@code dislike}
 *     (história 3.6). Só os campos com valor; imutável e nunca nulo. O nome e o país ficam fora: o
 *     App os troca pelos tokens antes de enviar.
 */
public record StudentIdentity(
        UUID metricsId, PronounSet pronounSet, Map<String, String> variables) {

    public StudentIdentity {
        variables = (variables == null) ? Map.of() : Map.copyOf(variables);
    }

    /** Sem as Variáveis (dado pessoal). */
    @Override
    public String toString() {
        return "StudentIdentity[metricsId="
                + this.metricsId
                + ", pronounSet="
                + this.pronounSet
                + ", variables=***]";
    }
}
