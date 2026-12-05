package com.fluveny.fluveny_backend.survey.local;

import com.fluveny.fluveny_backend.platform.local.LocalDataSeeder;
import com.fluveny.fluveny_backend.survey.infrastructure.SurveyIndexes;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Carregador local de {@code survey} (AD-18, história 3.10). Não grava dados: o Aluno de seed nasce
 * sem resposta, para a pesquisa aparecer depois da Unit 1. Só recria o índice único, que o {@code
 * mise run reset} apaga com o banco.
 */
@Component
@Profile("local")
@Order(310)
class SurveyLocalSeeder implements LocalDataSeeder {

    private final SurveyIndexes indexes;

    SurveyLocalSeeder(SurveyIndexes indexes) {
        this.indexes = indexes;
    }

    @Override
    public String name() {
        return "survey";
    }

    @Override
    public void seed() {
        this.indexes.ensure();
    }
}
