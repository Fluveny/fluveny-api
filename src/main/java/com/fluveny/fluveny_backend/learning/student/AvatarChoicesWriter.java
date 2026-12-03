package com.fluveny.fluveny_backend.learning.student;

import com.fluveny.fluveny_backend.account.ProfileChange;
import com.fluveny.fluveny_backend.account.StudentAvatar;
import com.fluveny.fluveny_backend.account.StudentProfiles;
import com.fluveny.fluveny_backend.content.ContentActivities;
import com.fluveny.fluveny_backend.content.activity.AvatarActivity;
import com.fluveny.fluveny_backend.content.activity.AvatarFeature;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * As escolhas do Aluno no Avatar (história 3.2, FR-21, AD-8): o valor de cada feature vira a
 * Variável {@code {avatar.<field>}}, gravada pela porta única de {@code account} ({@link
 * StudentProfiles#updateProfile}, merge por campo). Aceita só os campos das features do Avatar
 * daquela Versão, todos eles, cada um com o valor de uma opção da feature. A gravação é separada da
 * conclusão ({@code VIEWED}, pela rota {@code completions}). Conta no limite de escritas do Aluno.
 */
@Service
class AvatarChoicesWriter {

    private final ContentActivities activities;

    private final StudentProfiles profiles;

    private final StudentWriteLimit limit;

    AvatarChoicesWriter(
            ContentActivities activities, StudentProfiles profiles, StudentWriteLimit limit) {
        this.activities = activities;
        this.profiles = profiles;
        this.limit = limit;
    }

    /**
     * @throws ApiException {@code 400 VALIDATION_FAILED} se a Atividade não existe na Versão, não é
     *     um Avatar, falta o campo de uma feature dela, veio um campo que ela não tem, ou um valor
     *     não é opção da feature; nada é gravado
     */
    void choose(String userId, AvatarChoices choices) {
        this.limit.acquire(userId);
        AvatarActivity avatar = avatar(choices.versionId(), choices.activityKey());
        Map<String, String> sent = new LinkedHashMap<>();
        sent.put(AvatarFeature.FIELD_SKIN_TONE, choices.skinTone());
        sent.put(AvatarFeature.FIELD_HEIGHT, choices.height());
        sent.put(AvatarFeature.FIELD_HAIR, choices.hair());
        sent.put(AvatarFeature.FIELD_EYES, choices.eyes());
        for (Map.Entry<String, String> entry : sent.entrySet()) {
            String field = entry.getKey();
            String value = entry.getValue();
            Optional<AvatarFeature> feature = avatar.feature(field);
            if (feature.isEmpty()) {
                if (value != null) {
                    throw invalid(field, "Este Avatar não tem a escolha " + field + ".");
                }
                continue;
            }
            if (value == null) {
                throw invalid(field, "Envie a escolha de " + field + ".");
            }
            if (!feature.get().offers(value)) {
                throw invalid(field, "Escolha uma opção da lista.");
            }
        }
        this.profiles.updateProfile(
                userId,
                new ProfileChange(
                        null,
                        null,
                        null,
                        new StudentAvatar(
                                choices.skinTone(),
                                choices.height(),
                                choices.hair(),
                                choices.eyes())));
    }

    private AvatarActivity avatar(String versionId, String activityKey) {
        ContentActivities.Found found;
        try {
            found = this.activities.find(versionId, activityKey);
        } catch (ApiException ex) {
            if (ex.getStatus() == HttpStatus.NOT_FOUND) {
                throw invalid("activityKey", "A Atividade não existe nesta versão.");
            }
            throw ex;
        }
        if (found.activity() instanceof AvatarActivity avatar) {
            return avatar;
        }
        throw invalid("activityKey", "A Atividade não é um Avatar.");
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_FAILED.status(),
                ErrorCode.VALIDATION_FAILED.name(),
                ErrorCode.VALIDATION_FAILED.detail(),
                Map.of("errors", List.of(Map.of("field", field, "message", message))));
    }
}
