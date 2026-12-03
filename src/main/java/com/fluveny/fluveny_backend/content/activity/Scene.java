package com.fluveny.fluveny_backend.content.activity;

/**
 * Os cenários que o conteúdo escolhe no Diálogo e na Fala (história 3.8, campo {@code scene}):
 * ausente vale {@link #ROOM}. O App que não conhece o valor desenha o quarto. O {@code enum} fica
 * no schema do conteúdo (a CI recusa cenário inválido); na API o campo é string.
 */
public final class Scene {

    /** O quarto de Alex (Estágio 1). */
    public static final String ROOM = "room";

    /** O Admissions Office (Estágio 2). */
    public static final String OFFICE = "office";

    /** A cafeteria (Estágio 3). */
    public static final String CAFE = "cafe";

    /** O mural do campus (Estágio 4). */
    public static final String BOARD = "board";

    /**
     * A descrição do campo no OpenAPI. Na API o campo é string, não {@code enum}: um cenário novo
     * depois não quebra o contrato. O {@code enum} fica só no schema do conteúdo.
     */
    static final String DESCRIPTION =
            "O cenário desenhado atrás da Atividade (história 3.8): room, office, cafe ou board."
                    + " Ausente vale room; o App desenha room para valor que não conhece.";

    private Scene() {}
}
