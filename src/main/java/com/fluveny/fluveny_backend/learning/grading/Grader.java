package com.fluveny.fluveny_backend.learning.grading;

import com.fluveny.fluveny_backend.content.activity.Activity;
import com.fluveny.fluveny_backend.content.activity.Answer;
import com.fluveny.fluveny_backend.content.activity.AvatarActivity;
import com.fluveny.fluveny_backend.content.activity.BuildActivity;
import com.fluveny.fluveny_backend.content.activity.BuildAnswer;
import com.fluveny.fluveny_backend.content.activity.BuildBlock;
import com.fluveny.fluveny_backend.content.activity.CardsActivity;
import com.fluveny.fluveny_backend.content.activity.ChoiceActivity;
import com.fluveny.fluveny_backend.content.activity.ChoiceAnswer;
import com.fluveny.fluveny_backend.content.activity.ChoiceAnswerItem;
import com.fluveny.fluveny_backend.content.activity.ChoiceItem;
import com.fluveny.fluveny_backend.content.activity.ChoiceOption;
import com.fluveny.fluveny_backend.content.activity.ContentText;
import com.fluveny.fluveny_backend.content.activity.DialogueActivity;
import com.fluveny.fluveny_backend.content.activity.ExpressionActivity;
import com.fluveny.fluveny_backend.content.activity.FreeActivity;
import com.fluveny.fluveny_backend.content.activity.FreeAnswer;
import com.fluveny.fluveny_backend.content.activity.GapsActivity;
import com.fluveny.fluveny_backend.content.activity.GapsAnswer;
import com.fluveny.fluveny_backend.content.activity.GapsAnswerItem;
import com.fluveny.fluveny_backend.content.activity.GapsItem;
import com.fluveny.fluveny_backend.content.activity.GrammarActivity;
import com.fluveny.fluveny_backend.content.activity.MatchActivity;
import com.fluveny.fluveny_backend.content.activity.MatchAnswer;
import com.fluveny.fluveny_backend.content.activity.MatchAnswerItem;
import com.fluveny.fluveny_backend.content.activity.MatchItem;
import com.fluveny.fluveny_backend.content.activity.ReadingActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechActivity;
import com.fluveny.fluveny_backend.content.activity.SpeechAnswer;
import com.fluveny.fluveny_backend.content.activity.SwipeActivity;
import com.fluveny.fluveny_backend.content.activity.VennActivity;
import com.fluveny.fluveny_backend.content.activity.VennAnswer;
import com.fluveny.fluveny_backend.content.activity.VennArea;
import com.fluveny.fluveny_backend.content.activity.VennItem;
import com.fluveny.fluveny_backend.content.activity.VennPlacement;
import com.fluveny.fluveny_backend.content.render.ContentRenderer;
import com.fluveny.fluveny_backend.content.render.PronounSet;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;

/**
 * O corretor único (AD-7): função pura, sem estado nem I/O, que atende o Aluno, o Visitante e a
 * prévia. Um ramo por Tipo, no {@code switch} sobre a {@code sealed} {@link Activity}: Tipo novo
 * sem ramo não compila.
 */
public final class Grader {

    /** Código do {@code 400} para resposta que não cobre a Atividade. */
    public static final String INVALID_ANSWER = "INVALID_ANSWER";

    private Grader() {}

    /**
     * Corrige a resposta contra a Atividade completa.
     *
     * @param studentVars as Variáveis do Aluno; o Associar não usa, a Escolha usa os gostos
     *     (história 3.8) para a opção certa do item com {@code personalized}, o Diagrama de Venn
     *     usa os gostos (história 3.11) para a área certa de cada item, as Lacunas, o Extra Help e
     *     o Build a Sentence só usam o pronome para escolher a variante do {@code expected}, e a
     *     Fala usa também o avatar e os gostos (história 3.6) para escolher a frase e montar as
     *     formas aceitas
     * @throws ApiException {@code 400 INVALID_ANSWER} se a resposta é de outro Tipo, não cobre
     *     todos os itens, repete item ou usa chave que não existe, se o Associar liga duas falas à
     *     mesma resposta, se a transcrição da Fala está em branco ou passa de 500 caracteres, se o
     *     valor de uma lacuna (das Lacunas ou do Extra Help da Resposta Livre) está em branco ou
     *     passa de 100 caracteres, se o Build a Sentence não tem blocos, repete um bloco ou usa um
     *     que não existe, se o Diagrama de Venn repete um item, usa um que não existe ou uma área
     *     fora das três, ou se a Atividade é de Tipo expositivo (Diálogo, Cartões de expressões,
     *     Expressão Útil destacada, Grammar Time, Avatar, Leitura, Swipe)
     */
    public static GradeResult grade(Activity activity, Answer answer, StudentVars studentVars) {
        Objects.requireNonNull(activity, "activity");
        Objects.requireNonNull(studentVars, "studentVars");
        if (answer == null || !activity.type().equals(answer.type())) {
            throw invalid("A resposta não é do Tipo da Atividade.");
        }
        return switch (activity) {
            case ChoiceActivity choice -> choice(choice, (ChoiceAnswer) answer, studentVars);
            // Expositivo (história 1.13): não tem Answer nem correção, só conclusão.
            case DialogueActivity dialogue ->
                    throw invalid("O Diálogo não tem resposta: conclua pela rota de conclusão.");
            // Expositivos (história 1.14).
            case CardsActivity cards ->
                    throw invalid(
                            "Os Cartões de expressões não têm resposta: conclua pela rota de"
                                    + " conclusão.");
            case ExpressionActivity expression ->
                    throw invalid(
                            "A Expressão Útil destacada não tem resposta: conclua pela rota de"
                                    + " conclusão.");
            // Expositivo (história 1.19).
            case GrammarActivity grammar ->
                    throw invalid(
                            "O Grammar Time não tem resposta: conclua pela rota de conclusão.");
            // Expositivo (história 3.2): as escolhas vão pelo avatar-choices.
            case AvatarActivity avatar ->
                    throw invalid("O Avatar não tem resposta: conclua pela rota de conclusão.");
            // Expositivo (história 3.3).
            case ReadingActivity reading ->
                    throw invalid("A Leitura não tem resposta: conclua pela rota de conclusão.");
            // Expositivo (história 3.4): as escolhas vão pelo swipe-choices.
            case SwipeActivity swipe ->
                    throw invalid("O Swipe não tem resposta: conclua pela rota de conclusão.");
            case SpeechActivity speech -> speech(speech, (SpeechAnswer) answer, studentVars);
            case MatchActivity match -> match(match, (MatchAnswer) answer);
            case GapsActivity gaps -> gaps(gaps, (GapsAnswer) answer, studentVars);
            // História 1.18: só o Extra Help é corrigido; a Resposta Livre nunca vem ao servidor.
            case FreeActivity free -> free(free, (FreeAnswer) answer, studentVars);
            case BuildActivity build -> build(build, (BuildAnswer) answer, studentVars);
            case VennActivity venn -> venn(venn, (VennAnswer) answer, studentVars);
        };
    }

    /**
     * Escolha (histórias 1.11 e 3.8, FR-18): um Item por item, com a justificativa. A opção certa
     * de cada item é a do gosto do Aluno, quando o item tem {@code personalized} ({@link
     * ChoiceAnswers}), ou o {@code correctOptionKey}; o {@code expected} traz a mesma.
     */
    private static GradeResult choice(
            ChoiceActivity activity, ChoiceAnswer answer, StudentVars studentVars) {
        Map<String, ChoiceItem> items = new HashMap<>();
        activity.items().forEach(item -> items.put(item.itemKey(), item));
        Map<String, String> chosen = new HashMap<>();
        for (ChoiceAnswerItem given : answer.items()) {
            if (given == null) {
                throw invalid("A resposta tem um item vazio.");
            }
            ChoiceItem item = items.get(given.itemKey());
            if (item == null) {
                throw invalid("A resposta tem um item que não existe na Atividade.");
            }
            if (chosen.put(given.itemKey(), given.optionKey()) != null) {
                throw invalid("A resposta repete um item.");
            }
            boolean known =
                    item.options().stream()
                            .map(ChoiceOption::optionKey)
                            .anyMatch(given.optionKey()::equals);
            if (!known) {
                throw invalid("A resposta tem uma opção que não existe no item.");
            }
        }
        if (chosen.size() != items.size()) {
            throw invalid("A resposta precisa cobrir todos os itens da Atividade.");
        }
        List<GradeResult.Item> results = new ArrayList<>();
        List<ChoiceAnswerItem> expected = new ArrayList<>();
        int correct = 0;
        for (ChoiceItem item : activity.items()) {
            String correctOptionKey = ChoiceAnswers.correctOptionKey(item, studentVars);
            boolean right = correctOptionKey.equals(chosen.get(item.itemKey()));
            if (right) {
                correct++;
            }
            results.add(new GradeResult.Item(item.itemKey(), right, item.justification()));
            expected.add(new ChoiceAnswerItem(item.itemKey(), correctOptionKey));
        }
        int pct = percent(correct, activity.items().size());
        return new GradeResult(
                Outcome.GRADED,
                pct,
                results,
                (int) Math.round((long) activity.xp() * pct / 100.0),
                new ChoiceAnswer(ChoiceActivity.TYPE, expected));
    }

    /**
     * Associar (história 1.16, FR-20): como a Escolha, um Item por par, com a justificativa do item
     * (que pode faltar). A resposta liga cada item a uma resposta da Atividade, sem repetir item
     * nem resposta (o par único da UI). O {@code expected} são os pares certos, na ordem dos itens.
     */
    private static GradeResult match(MatchActivity activity, MatchAnswer answer) {
        Map<String, MatchItem> items = new HashMap<>();
        activity.items().forEach(item -> items.put(item.itemKey(), item));
        Set<String> responses = new HashSet<>();
        activity.responses().forEach(response -> responses.add(response.responseKey()));
        Map<String, String> chosen = new HashMap<>();
        Set<String> used = new HashSet<>();
        for (MatchAnswerItem given : answer.items()) {
            if (given == null) {
                throw invalid("A resposta tem um par vazio.");
            }
            if (!items.containsKey(given.itemKey())) {
                throw invalid("A resposta tem um item que não existe na Atividade.");
            }
            if (chosen.put(given.itemKey(), given.responseKey()) != null) {
                throw invalid("A resposta repete um item.");
            }
            if (!responses.contains(given.responseKey())) {
                throw invalid("A resposta tem uma resposta que não existe na Atividade.");
            }
            if (!used.add(given.responseKey())) {
                throw invalid("A resposta liga duas falas à mesma resposta.");
            }
        }
        if (chosen.size() != items.size()) {
            throw invalid("A resposta precisa cobrir todos os itens da Atividade.");
        }
        List<GradeResult.Item> results = new ArrayList<>();
        List<MatchAnswerItem> expected = new ArrayList<>();
        int correct = 0;
        for (MatchItem item : activity.items()) {
            boolean right = item.correctResponseKey().equals(chosen.get(item.itemKey()));
            if (right) {
                correct++;
            }
            results.add(new GradeResult.Item(item.itemKey(), right, item.justification()));
            expected.add(new MatchAnswerItem(item.itemKey(), item.correctResponseKey()));
        }
        int pct = percent(correct, activity.items().size());
        return new GradeResult(
                Outcome.GRADED,
                pct,
                results,
                (int) Math.round((long) activity.xp() * pct / 100.0),
                new MatchAnswer(MatchActivity.TYPE, expected));
    }

    /**
     * Tamanho máximo da transcrição da Fala ({@code $defs.answer} de {@code speech.schema.json}),
     * em code points, como o {@code maxLength} do JSON Schema.
     */
    static final int MAX_TRANSCRIPT = 500;

    /**
     * Fala (histórias 1.15 e 3.6, FR-16): tudo ou nada (Decisão 2). Vale a melhor forma entre o
     * alvo, as alternativas, as personalizadas e as variantes de pronome de cada uma, com as
     * Variáveis do Aluno no lugar dos placeholders ({@link SpeechTargets#forms}, {@link
     * SpeechMatcher}). Um item, com a {@code activityKey} como {@code itemKey}. O {@code expected}
     * é a frase exibida ao aluno ({@link SpeechTargets#chosen}), crua, na variante do pronome dele.
     */
    private static GradeResult speech(
            SpeechActivity activity, SpeechAnswer answer, StudentVars studentVars) {
        String transcript = answer.transcript();
        if (transcript.isBlank()) {
            throw invalid("A transcrição está em branco.");
        }
        if (transcript.codePointCount(0, transcript.length()) > MAX_TRANSCRIPT) {
            throw invalid("A transcrição passa de " + MAX_TRANSCRIPT + " caracteres.");
        }
        boolean right =
                SpeechMatcher.matches(transcript, SpeechTargets.forms(activity, studentVars));
        String expected =
                ContentRenderer.render(
                        SpeechTargets.chosen(activity, studentVars),
                        Map.of(),
                        studentVars.pronounSet());
        return new GradeResult(
                Outcome.GRADED,
                right ? 100 : 0,
                List.of(new GradeResult.Item(activity.activityKey(), right, null)),
                right ? activity.xp() : 0,
                new SpeechAnswer(SpeechActivity.TYPE, expected));
    }

    /**
     * Tamanho máximo do valor de uma lacuna ({@code $defs.answerItem} de {@code gaps.schema.json}),
     * em code points.
     */
    static final int MAX_GAP_VALUE = 100;

    /**
     * Lacunas (história 1.17, FR-19): um Item por lacuna, com a justificativa do item (que pode
     * faltar). A lacuna está certa quando o valor é igual a uma resposta aceita, ou a uma variante
     * de pronome dela, depois da normalização da Fala; os tokens ({@code {name}}) ficam e contam
     * como palavras ({@link SpeechMatcher#wordsKeepingPlaceholders}). O {@code expected} é a
     * primeira resposta aceita de cada item, crua, na variante do pronome do aluno. Na história
     * 3.7, as respostas aceitas de um item com {@code personalized} seguem {@link GapAnswers}.
     */
    private static GradeResult gaps(
            GapsActivity activity, GapsAnswer answer, StudentVars studentVars) {
        GradeResult result = gapItems(activity.items(), answer.items(), activity.xp(), studentVars);
        return withExpected(result, new GapsAnswer(GapsActivity.TYPE, expectedItems(result)));
    }

    /**
     * Extra Help da Resposta Livre (história 1.18, FR-17): as lacunas do banco, corrigidas como as
     * Lacunas ({@link #gapItems}), com o {@code xp} da Atividade e o {@code expected} como {@link
     * FreeAnswer}.
     */
    private static GradeResult free(
            FreeActivity activity, FreeAnswer answer, StudentVars studentVars) {
        GradeResult result =
                gapItems(activity.extraHelp().items(), answer.items(), activity.xp(), studentVars);
        return withExpected(result, new FreeAnswer(FreeActivity.TYPE, expectedItems(result)));
    }

    /** Os itens do {@code expected} provisório de {@link #gapItems}. */
    private static List<GapsAnswerItem> expectedItems(GradeResult result) {
        return ((GapsAnswer) result.expected()).items();
    }

    private static GradeResult withExpected(GradeResult result, Answer expected) {
        return new GradeResult(
                result.outcome(), result.resultPct(), result.items(), result.xpAwarded(), expected);
    }

    /**
     * A regra das lacunas, comum às Lacunas e ao Extra Help. O {@code expected} sai como {@link
     * GapsAnswer}; quem chama troca pelo Answer do próprio Tipo.
     */
    private static GradeResult gapItems(
            List<GapsItem> activityItems,
            List<GapsAnswerItem> answerItems,
            int xp,
            StudentVars studentVars) {
        Map<String, GapsItem> items = new HashMap<>();
        activityItems.forEach(item -> items.put(item.itemKey(), item));
        Map<String, String> given = new HashMap<>();
        for (GapsAnswerItem value : answerItems) {
            if (value == null) {
                throw invalid("A resposta tem uma lacuna vazia.");
            }
            if (!items.containsKey(value.itemKey())) {
                throw invalid("A resposta tem um item que não existe na Atividade.");
            }
            if (given.put(value.itemKey(), value.value()) != null) {
                throw invalid("A resposta repete um item.");
            }
            if (value.value().isBlank()) {
                throw invalid("A resposta tem uma lacuna em branco.");
            }
            if (value.value().codePointCount(0, value.value().length()) > MAX_GAP_VALUE) {
                throw invalid("O valor de uma lacuna passa de " + MAX_GAP_VALUE + " caracteres.");
            }
        }
        if (given.size() != items.size()) {
            throw invalid("A resposta precisa cobrir todos os itens da Atividade.");
        }
        List<GradeResult.Item> results = new ArrayList<>();
        List<GapsAnswerItem> expected = new ArrayList<>();
        int correct = 0;
        for (GapsItem item : activityItems) {
            List<String> value = SpeechMatcher.wordsKeepingPlaceholders(given.get(item.itemKey()));
            List<String> forms = GapAnswers.forms(item, studentVars);
            boolean right =
                    !value.isEmpty()
                            && forms.stream()
                                    .anyMatch(form ->
                                            value.equals(
                                                    SpeechMatcher.wordsKeepingPlaceholders(form)));
            if (right) {
                correct++;
            }
            results.add(new GradeResult.Item(item.itemKey(), right, item.justification()));
            expected.add(
                    new GapsAnswerItem(
                            item.itemKey(),
                            ContentRenderer.render(
                                    GapAnswers.expected(item, studentVars),
                                    Map.of(),
                                    studentVars.pronounSet())));
        }
        int pct = percent(correct, activityItems.size());
        return new GradeResult(
                Outcome.GRADED,
                pct,
                results,
                (int) Math.round((long) xp * pct / 100.0),
                new GapsAnswer(GapsActivity.TYPE, expected));
    }

    /**
     * Build a Sentence (história 3.5, FR-20): tudo ou nada, um Item com a {@code activityKey} como
     * {@code itemKey} (como a Fala) e a justificativa da Atividade. Certo quando o texto dos blocos
     * numa variante de pronome, juntos por espaço, bate com uma forma aceita na mesma variante (a
     * do Aluno; sem pronome, o Visitante, qualquer uma das três), pela normalização das Lacunas
     * ({@link SpeechMatcher#wordsKeepingPlaceholders}, que expande contrações): mais branda que a
     * do {@code ContentValidator}, que monta cada forma palavra por palavra sem expandir
     * contrações. Blocos de texto igual são intercambiáveis. O {@code expected} é uma montagem da
     * primeira forma aceita, na variante do pronome do aluno.
     */
    private static GradeResult build(BuildActivity activity, BuildAnswer answer, StudentVars vars) {
        Map<String, BuildBlock> blocks = new HashMap<>();
        activity.blocks().forEach(block -> blocks.put(block.blockKey(), block));
        if (answer.blocks().isEmpty()) {
            throw invalid("A resposta não tem blocos.");
        }
        Set<String> seen = new HashSet<>();
        List<BuildBlock> given = new ArrayList<>();
        for (String blockKey : answer.blocks()) {
            BuildBlock block = (blockKey == null) ? null : blocks.get(blockKey);
            if (block == null) {
                throw invalid("A resposta tem um bloco que não existe na Atividade.");
            }
            if (!seen.add(blockKey)) {
                throw invalid("A resposta repete um bloco.");
            }
            given.add(block);
        }
        // A frase numa variante só vale contra as formas aceitas na mesma variante. Com o pronome
        // do Aluno, só a dele; o Visitante não manda pronome, então valem as três.
        List<PronounSet> pronouns =
                (vars.pronounSet() != null)
                        ? List.of(vars.pronounSet())
                        : List.of(PronounSet.values());
        boolean right = false;
        for (PronounSet pronoun : pronouns) {
            StringBuilder sentence = new StringBuilder();
            for (BuildBlock block : given) {
                sentence.append(ContentRenderer.render(block.text(), Map.of(), pronoun))
                        .append(' ');
            }
            List<String> words = SpeechMatcher.wordsKeepingPlaceholders(sentence.toString());
            for (ContentText accepted : activity.accepted()) {
                right |=
                        !words.isEmpty()
                                && words.equals(
                                        SpeechMatcher.wordsKeepingPlaceholders(
                                                ContentRenderer.render(
                                                        accepted, Map.of(), pronoun)));
            }
        }
        return new GradeResult(
                Outcome.GRADED,
                right ? 100 : 0,
                List.of(
                        new GradeResult.Item(
                                activity.activityKey(), right, activity.justification())),
                right ? activity.xp() : 0,
                new BuildAnswer(BuildActivity.TYPE, expectedBlocks(activity, vars)));
    }

    /**
     * Uma montagem da primeira forma aceita com os blocos, na variante do pronome do aluno, com
     * exatamente {@code blocks − leftOver} blocos (o número que o aviso do App promete) e, se não
     * houver, com qualquer número. Se ela não se monta (o {@code ContentValidator} recusa esse
     * conteúdo), tenta as outras formas e, por fim, devolve a lista vazia.
     */
    private static List<String> expectedBlocks(BuildActivity activity, StudentVars vars) {
        List<List<String>> words = new ArrayList<>();
        activity.blocks()
                .forEach(block ->
                        words.add(
                                SpeechMatcher.wordsKeepingPlaceholders(
                                        ContentRenderer.render(
                                                block.text(), Map.of(), vars.pronounSet()))));
        int used = activity.blocks().size() - activity.leftOver();
        for (int count : new int[] {used, -1}) {
            for (ContentText accepted : activity.accepted()) {
                List<String> target =
                        SpeechMatcher.wordsKeepingPlaceholders(
                                ContentRenderer.render(accepted, Map.of(), vars.pronounSet()));
                List<Integer> path = new ArrayList<>();
                if (!target.isEmpty()
                        && assemble(target, 0, words, 0, count, new HashSet<>(), path)) {
                    return path.stream().map(i -> activity.blocks().get(i).blockKey()).toList();
                }
            }
        }
        return List.of();
    }

    /**
     * Busca em profundidade de uma montagem com blocos distintos; {@code count} negativo aceita
     * qualquer número de blocos. Os estados (posição, blocos usados) que já falharam ficam em
     * {@code failed}, como no {@code ContentValidator}: são até 12 blocos.
     */
    private static boolean assemble(
            List<String> target,
            int position,
            List<List<String>> blocks,
            int usedMask,
            int count,
            Set<Long> failed,
            List<Integer> path) {
        if (position == target.size()) {
            return count < 0 || Integer.bitCount(usedMask) == count;
        }
        long state = ((long) position << 32) | usedMask;
        if (failed.contains(state)) {
            return false;
        }
        for (int b = 0; b < blocks.size(); b++) {
            List<String> words = blocks.get(b);
            if ((usedMask & (1 << b)) == 0
                    && !words.isEmpty()
                    && position + words.size() <= target.size()
                    && target.subList(position, position + words.size()).equals(words)) {
                path.add(b);
                if (assemble(
                        target,
                        position + words.size(),
                        blocks,
                        usedMask | (1 << b),
                        count,
                        failed,
                        path)) {
                    return true;
                }
                path.removeLast();
            }
        }
        failed.add(state);
        return false;
    }

    /**
     * Diagrama de Venn (história 3.11, FR-20): um Item por item, na ordem do conteúdo, com a
     * justificativa. A área certa sai do gosto do Aluno ({@link StudentChoices#likes} no {@code
     * swipeItemKey}: só {@code like} conta; {@code dislike}, sem valor e Visitante contam como não
     * gosta) e do {@code alexLikes}: {@code both}, {@code student}, {@code alex} ou fora das áreas
     * quando nenhum dos dois gosta. Item fora de {@code placements} está fora. O {@code expected}
     * traz as áreas certas, sem os itens que ficam fora. XP proporcional, como na Escolha.
     */
    private static GradeResult venn(
            VennActivity activity, VennAnswer answer, StudentVars studentVars) {
        Set<String> items = new HashSet<>();
        activity.items().forEach(item -> items.add(item.itemKey()));
        Map<String, VennArea> placed = new HashMap<>();
        for (VennPlacement given : answer.placements()) {
            if (given == null) {
                throw invalid("A resposta tem um item vazio.");
            }
            if (!items.contains(given.itemKey())) {
                throw invalid("A resposta tem um item que não existe na Atividade.");
            }
            VennArea area = VennArea.of(given.area());
            if (area == null) {
                throw invalid("A resposta tem uma área que não existe (student, both ou alex).");
            }
            if (placed.put(given.itemKey(), area) != null) {
                throw invalid("A resposta repete um item.");
            }
        }
        List<GradeResult.Item> results = new ArrayList<>();
        List<VennPlacement> expected = new ArrayList<>();
        int correct = 0;
        for (VennItem item : activity.items()) {
            VennArea right =
                    VennArea.of(
                            StudentChoices.likes(item.swipeItemKey(), studentVars),
                            item.alexLikes());
            boolean ok = right == placed.get(item.itemKey());
            if (ok) {
                correct++;
            }
            results.add(new GradeResult.Item(item.itemKey(), ok, item.justification()));
            if (right != null) {
                expected.add(new VennPlacement(item.itemKey(), right.value()));
            }
        }
        int pct = percent(correct, activity.items().size());
        return new GradeResult(
                Outcome.GRADED,
                pct,
                results,
                (int) Math.round((long) activity.xp() * pct / 100.0),
                new VennAnswer(VennActivity.TYPE, expected));
    }

    private static int percent(int correct, int total) {
        return (total == 0) ? 100 : (int) Math.round(100.0 * correct / total);
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, INVALID_ANSWER, detail);
    }
}
