package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.account.ProfileChange;
import com.fluveny.fluveny_backend.account.StudentLikes;
import com.fluveny.fluveny_backend.account.StudentProfiles;
import com.fluveny.fluveny_backend.content.ContentActivities;
import com.fluveny.fluveny_backend.content.activity.SwipeActivity;
import com.fluveny.fluveny_backend.content.activity.SwipeItem;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * As escolhas do Aluno no Swipe (história 3.4, FR-21, AD-8): a escolha de cada cartão vira a
 * Variável {@code {likes.<itemKey>}}, gravada pela porta única de {@code account} ({@link
 * StudentProfiles#updateProfile}, merge por item). Aceita só exatamente os {@code itemKey} do Swipe
 * daquela Versão, cada um com {@code like} ou {@code dislike}. A gravação é separada da conclusão
 * ({@code VIEWED}, pela rota {@code completions}). Conta no limite de escritas do Aluno.
 */
@Service
class SwipeChoicesWriter {

    private final ContentActivities activities;

    private final StudentProfiles profiles;

    private final StudentWriteLimit limit;

    SwipeChoicesWriter(
            ContentActivities activities, StudentProfiles profiles, StudentWriteLimit limit) {
        this.activities = activities;
        this.profiles = profiles;
        this.limit = limit;
    }

    /**
     * @throws ApiException {@code 400 VALIDATION_FAILED} se a Atividade não existe na Versão, não é
     *     um Swipe, falta a escolha de um cartão dela, veio um {@code itemKey} que ela não tem, ou
     *     uma escolha é nula; nada é gravado
     */
    void choose(String userId, SwipeChoices choices) {
        this.limit.acquire(userId);
        SwipeActivity swipe = swipe(choices.versionId(), choices.activityKey());
        Set<String> itemKeys = swipe.itemKeys();
        Map<String, StudentLikes.Preference> sent = choices.choices();
        for (String itemKey : sent.keySet()) {
            if (!itemKeys.contains(itemKey)) {
                throw invalid("choices." + itemKey, "Este Swipe não tem o cartão " + itemKey + ".");
            }
        }
        // A ordem do mapa não tem significado no perfil ($set no Mongo): o App monta o menu pelos
        // cartões.
        Map<String, StudentLikes.Preference> ordered = new LinkedHashMap<>();
        for (SwipeItem item : swipe.items()) {
            StudentLikes.Preference preference = sent.get(item.itemKey());
            if (preference == null) {
                throw invalid(
                        "choices." + item.itemKey(),
                        "Envie like ou dislike para o cartão " + item.itemKey() + ".");
            }
            ordered.put(item.itemKey(), preference);
        }
        this.profiles.updateProfile(userId, ProfileChange.likes(new StudentLikes(ordered)));
    }

    private SwipeActivity swipe(String versionId, String activityKey) {
        ContentActivities.Found found;
        try {
            found = this.activities.find(versionId, activityKey);
        } catch (ApiException ex) {
            if (ex.getStatus() == HttpStatus.NOT_FOUND) {
                throw invalid("activityKey", "A Atividade não existe nesta versão.");
            }
            throw ex;
        }
        if (found.activity() instanceof SwipeActivity swipe) {
            return swipe;
        }
        throw invalid("activityKey", "A Atividade não é um Swipe.");
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_FAILED.status(),
                ErrorCode.VALIDATION_FAILED.name(),
                ErrorCode.VALIDATION_FAILED.detail(),
                Map.of("errors", List.of(Map.of("field", field, "message", message))));
    }
}
