package com.fluveny.fluveny_backend.metrics;

/**
 * Os rótulos em pt-BR das linhas da planilha de indicadores de uso (história 5.1): os mesmos da
 * tela do Painel ({@code src/staff/usage.ts} no App). Mudou aqui, mude lá. [ASSUMPTION: copy]
 */
final class UsageLabels {

    static final String SM1 = "SM-1 Concluíram uma Unidade em até 30 dias (aproximação, %)";

    static final String SM2 = "SM-2 Conversão de Visitante (%)";

    static final String SM3 = "SM-3 Alcance (Alunos cadastrados)";

    static final String SM4 = "SM-4 Voltaram em 2 dias na primeira semana (%)";

    static final String SM5 = "SM-5 Falas respondidas (%)";

    static final String SM6 = "SM-6 Confiança 4 ou 5 (%)";

    static final String STUDENTS = "Alunos cadastrados";

    static final String FROM_VISITOR = "Cadastros vindos do Visitante";

    static final String VISITOR_SESSIONS = "Sessões de Visitante";

    static final String VISITOR_STAGE_1 = "Visitantes que concluíram o Estágio 1";

    static final String ACTIVE_STUDENTS = "Alunos ativos (7 dias até o fim do período)";

    static final String STAGES = "Estágios concluídos por Alunos";

    static final String UNITS = "Unidades concluídas";

    static final String ACTIVITY_DAYS = "Dias com Atividade concluída por Aluno (média)";

    static final String SPEECH_ANSWERED = "Falas respondidas";

    static final String SPEECH_SKIPPED = "Falas puladas";

    static final String SURVEY_RESPONSES = "Respostas da pesquisa";

    static final String CONFIDENCE_AVERAGE = "Confiança (média)";

    static final String OVERALL_AVERAGE = "Nota geral (média)";

    static String confidenceScore(int score) {
        return "Confiança: respostas com nota " + score;
    }

    static String overallScore(int score) {
        return "Nota geral: respostas com nota " + score;
    }

    private UsageLabels() {}
}
