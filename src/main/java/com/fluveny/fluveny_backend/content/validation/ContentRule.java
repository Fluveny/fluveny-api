package com.fluveny.fluveny_backend.content.validation;

/** Regras do {@link ContentValidator} (FR-29). O nome é o {@code RULE_CODE} do relatório. */
public enum ContentRule {

    /** Arquivo obrigatório ausente ({@code unit.json}, {@code media.json}). */
    MISSING_FILE,

    /** O arquivo não é um JSON válido (ou repete uma chave de objeto). */
    INVALID_JSON,

    /** Violação do JSON Schema de {@code content/schema/}. */
    SCHEMA_VIOLATION,

    /** O nome do arquivo ou da pasta difere da chave ({@code unitKey}, {@code stageKey}). */
    FILE_NAME_MISMATCH,

    /**
     * Arquivo fora do lugar: em {@code stages/}, o que não for {@code <stageKey>.json} (outra
     * extensão, {@code .JSON}, subpasta); em {@code units/}, arquivo solto. Entradas que começam
     * com {@code .} são ignoradas.
     */
    UNEXPECTED_FILE,

    /** Estágio listado em {@code unit.json} sem arquivo, ou arquivo fora da lista. */
    STAGE_FILE_MISMATCH,

    /** Chave repetida onde deveria ser única (inclusive o {@code order} de duas Unidades). */
    DUPLICATE_KEY,

    /**
     * Atividade avaliada sem resposta aceita (na Escolha, {@code correctOptionKey} fora das opções,
     * inclusive o de uma entrada de {@code personalized}, história 3.8; no Associar, {@code
     * correctResponseKey} fora de {@code responses} ou repetido entre itens; nas Lacunas do {@code
     * bank} e no Extra Help da Resposta Livre, item sem resposta aceita no banco ou banco sem
     * palavras para todos os itens ao mesmo tempo, e resposta personalizada sem escolha fora do
     * banco, história 3.7; na Resposta Livre, sem {@code modelAnswer}).
     */
    MISSING_ACCEPTED_ANSWER,

    /**
     * Lacunas (ou Extra Help da Resposta Livre, história 1.18) cujo número de {@code ___} nas
     * {@code lines} difere do número de {@code items}, em alguma variante de pronome (história
     * 1.17).
     */
    GAP_COUNT_MISMATCH,

    /**
     * Lacunas com {@code bank} no {@code mode} {@code typed}, ou sem {@code bank} no {@code mode}
     * {@code bank} (história 1.17); ou a ficha do perfil ({@code profile: true}) no {@code mode}
     * {@code typed}, que é só de banco (história 3.7, ponteiro em {@code /profile}).
     */
    BANK_MODE_MISMATCH,

    /**
     * O mesmo {@code ask} ({@code name} ou {@code country}) em mais de uma fala do Diálogo: cada
     * pergunta aparece no máximo uma vez por Atividade (história 1.13).
     */
    DUPLICATE_ASK,

    /**
     * Frase da Expressão Útil destacada sem nenhum termo {@code [[texto|expressionKey]]} (história
     * 1.14). Com variantes de pronome, vale para cada uma.
     */
    MISSING_EXPRESSION_TERM,

    /**
     * Frase da aba "Você já usou" do Grammar Time sem nenhum trecho {@code **...**}, a forma
     * destacada (história 1.19). Com variantes de pronome, vale para cada uma.
     */
    MISSING_GRAMMAR_HIGHLIGHT,

    /**
     * Avatar (história 3.2) com placeholder do avatar fora do lugar: a {@code sentence} de uma
     * feature sem o próprio {@code {avatar.<field>}}, ou a {@code sentence} ou o {@code
     * paragraph.text} com {@code {avatar.<field>}} de um campo que a Atividade não tem. Com
     * variantes de pronome, vale para cada uma.
     */
    AVATAR_PLACEHOLDER_MISMATCH,

    /**
     * Leitura (história 3.3) fora da forma: nenhuma ou mais de uma das listas {@code paragraphs},
     * {@code posters} e {@code entries}, ou {@code signature} sem {@code paragraphs}.
     */
    READING_SHAPE_MISMATCH,

    /**
     * Frase-alvo, alternativa ou frase personalizada (história 3.6) da Fala sem nenhuma palavra
     * fora dos placeholders (história 1.15): os placeholders não contam no critério, então a frase
     * não teria o que conferir. Com variantes de pronome, vale para cada uma.
     */
    MISSING_SPEECH_WORD,

    /**
     * Texto exibido da Fala sem reserva com {@code {avatar.<campo>}} ou {@code {likes.<item>}}
     * (história 3.6): o {@code target} é a frase de reserva de quem não tem a Variável (Visitante,
     * Avatar ou Swipe pulado), e o {@code title}, o {@code prompt} e cada item de {@code
     * expressions} não têm reserva. As frases com escolhas vão em {@code personalized}. Nas Lacunas
     * e no Extra Help da Resposta Livre (história 3.7), o mesmo para os textos fora de {@code
     * items[].personalized}: {@code title}, {@code prompt}, {@code lines}, {@code bank[].text},
     * {@code items[].accepted} (a reserva) e {@code items[].justification}. Ponteiro no texto (ou
     * na variante de pronome); só conta placeholder da gramática.
     */
    CHOICE_PLACEHOLDER_IN_TARGET,

    /**
     * Frase personalizada da Fala (história 3.6) sem {@code whenLikes} e sem nenhum {@code
     * {avatar.<campo>}} ou {@code {likes.<item>}} em alguma variante de pronome: ela sempre se
     * aplicaria e esconderia o {@code target} de reserva. Ponteiro na variante do {@code target} da
     * entrada. Vale também para a resposta personalizada de um item das lacunas (história 3.7), que
     * esconderia o {@code accepted}, com o ponteiro na variante do {@code accepted} da entrada.
     */
    PERSONALIZED_WITHOUT_CHOICE,

    /**
     * Gosto que não existe (histórias 3.8 e 3.11): um {@code whenLikes} (Escolha, Fala, Lacunas,
     * Extra Help), um {@code swipeItemKey} (Diagrama de Venn) ou um placeholder {@code
     * {likes.<item>}} da gramática, em qualquer texto, com um item que não é {@code itemKey} de
     * nenhum Swipe da mesma Unidade: o gosto nunca teria valor. Ponteiro no {@code whenLikes}, no
     * {@code swipeItemKey} ou no texto (na variante de pronome).
     */
    UNKNOWN_SWIPE_ITEM,

    /**
     * Build a Sentence (história 3.5) com forma aceita que não se monta com os blocos: em alguma
     * variante de pronome, nenhuma sequência de blocos distintos forma a frase (ponteiro na forma),
     * ou ela só se monta com outro número de blocos que {@code blocks − leftOver} (ponteiro em
     * {@code /leftOver}). Também o {@code leftOver} igual ou maior que o número de blocos e o bloco
     * sem palavra (só pontuação), que nunca entraria na frase.
     */
    SENTENCE_NOT_ASSEMBLABLE,

    /** {@code mediaKey} fora do manifesto {@code content/media.json}. */
    MEDIA_NOT_FOUND,

    /**
     * Escolha fora da forma do seu {@code variant} (história 3.1): no {@code truefalse}, item sem
     * exatamente as opções {@code true} e {@code false}, nessa ordem; no {@code guesswho}, opção
     * sem {@code mediaKey}; no {@code vocab} (ou sem {@code variant}) e no {@code qa}, opção sem
     * {@code text}; e item com {@code personalized} fora do {@code vocab} e do {@code qa} (história
     * 3.8, ponteiro em {@code /items/<i>/personalized}).
     */
    CHOICE_VARIANT_MISMATCH,

    /** Opção da Escolha com {@code mediaKey} e sem {@code alt} (história 3.1, UX-DR140). */
    MISSING_ALT,

    /**
     * Mais de um Badge {@code UNIT_COMPLETED} no catálogo da Unidade (história 3.9): a Unidade
     * concede no máximo um. Ponteiro em cada {@code /badges/<i>/rule}.
     */
    DUPLICATE_BADGE_RULE,

    /**
     * O {@code stageKey} da regra de um Badge ({@code STAGE_COMPLETED} ou {@code
     * STAGE_WITHOUT_FIRST_TRY_ERROR}) que não está em {@code stages} da Unidade (história 3.15).
     * Ponteiro em {@code /badges/<i>/rule/stageKey}.
     */
    BADGE_STAGE_NOT_FOUND,

    /**
     * Mídia de opção da Escolha (história 3.1), de cartaz da Leitura (história 3.3) ou do Badge
     * (história 3.9) que não é imagem ({@code kind} diferente de {@code image}). Desde a história
     * 8.6 vale {@code source} {@code bundled} (vem no App) ou {@code remote} (enviada pelo Painel).
     */
    MEDIA_NOT_IMAGE,

    /** Texto com variantes de pronome sem uma das três ({@code he}, {@code she}, {@code they}). */
    PRONOUN_VARIANTS_MISSING,

    /**
     * Placeholder fora da gramática fechada ({@code {name}}, {@code {country}}, {@code {avatar.x}},
     * {@code {likes.x}}).
     */
    UNKNOWN_PLACEHOLDER,

    /**
     * Formatação fora da lista fechada, {@code **} sem par ou {@code [[texto|expressionKey]]}
     * malformado ou com chave inexistente.
     */
    INVALID_MARKUP,

    /**
     * Pacote de publicação fora do formato {@code {unit, stages[], media{}}}: campo a mais, {@code
     * stages} que não é lista, Estágio repetido ou fora da ordem de {@code unit.stages} (história
     * 1.7).
     */
    INVALID_BUNDLE,

    /** Entrada de {@code media} do pacote que a Unidade não referencia (história 1.7). */
    UNREFERENCED_MEDIA
}
