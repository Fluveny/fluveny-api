package com.fluveny.fluveny_backend.content.draft;

import java.util.List;
import java.util.Set;

/**
 * O formulário de Atividade do Painel (história 8.4), guiado pelo JSON Schema: os Tipos que já têm
 * formulário e o registro único dos nomes de {@code widget} da anotação {@code x-fluveny-editor}
 * (README, seção {@code x-fluveny-editor}). Um {@code widget} fora do registro falha o build (o
 * {@code EditorAnnotationsTest}). A história 8.5 completou os 14 Tipos e acrescentou os componentes
 * dos Tipos ricos ({@code variableName}, {@code swipeItemRef}, {@code emoji} e {@code
 * exclusiveGroup}).
 */
public final class EditorForm {

    private EditorForm() {}

    /**
     * Os Tipos com formulário, na ordem do Painel: Diálogo, Expressão Útil, Grammar Time, Resposta
     * Livre, Lacunas, Escolha, Associar, Build a Sentence e Fala (história 8.4), e Avatar, Swipe,
     * Leitura, Cartões e Diagrama de Venn (história 8.5): os 14 Tipos.
     */
    public static final List<String> TYPES =
            List.of(
                    "dialogue",
                    "expression",
                    "grammar",
                    "free",
                    "gaps",
                    "choice",
                    "match",
                    "build",
                    "speech",
                    "avatar",
                    "swipe",
                    "reading",
                    "cards",
                    "venn");

    /** O registro dos nomes de {@code widget}. */
    public static final Set<String> WIDGETS =
            Set.of(
                    "hidden",
                    "generatedKey",
                    "keyRef",
                    "media",
                    "contentText",
                    "textarea",
                    "integer",
                    "enum",
                    "list",
                    "object",
                    "variableName",
                    "swipeItemRef",
                    "emoji",
                    "exclusiveGroup");
}
