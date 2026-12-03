package com.fluveny.fluveny_backend.account;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Os gostos do Aluno marcados no Swipe (história 3.4, FR-21, AD-8): as Variáveis {@code
 * {likes.<itemKey>}}. Formato estável, lido pelas histórias 3.6, 3.7 e 3.11: um mapa {@code itemKey
 * → like | dislike}, com o {@code itemKey} no formato {@value #ITEM_KEY_PATTERN} (até {@value
 * #MAX_ITEM_KEY_LENGTH} caracteres, sem ponto nem {@code $}). Gostos são as chaves com {@code
 * like}. Em {@code users}, o subdocumento {@code likes}. Gravado só por {@link
 * StudentProfiles#updateProfile}, item a item: o mesmo {@code itemKey} em dois Swipes é o mesmo
 * item, e a escolha mais nova vale.
 *
 * <p>A ordem do mapa não tem significado (o {@code $set} no Mongo não a garante): o App monta o
 * menu pelos cartões do Swipe. O merge nunca apaga um gosto: item removido do conteúdo fica no
 * perfil até a exclusão da conta.
 *
 * @param items as escolhas; o mapa é imutável e nunca nulo
 */
public record StudentLikes(Map<String, Preference> items) {

    /** O formato do {@code itemKey}: o da gramática {@code likes.<item>} do {@code text.schema}. */
    public static final String ITEM_KEY_PATTERN = "^[a-z][a-zA-Z0-9]*$";

    /** O tamanho máximo do {@code itemKey}. */
    public static final int MAX_ITEM_KEY_LENGTH = 40;

    private static final Pattern ITEM_KEY = Pattern.compile(ITEM_KEY_PATTERN);

    public StudentLikes {
        Map<String, Preference> copy = new LinkedHashMap<>();
        if (items != null) {
            items.forEach((key, value) ->
                    copy.put(
                            Objects.requireNonNull(key, "itemKey"),
                            Objects.requireNonNull(value, "preference")));
        }
        items = Collections.unmodifiableMap(copy);
    }

    /** Se não há nenhuma escolha. */
    public boolean isEmpty() {
        return this.items.isEmpty();
    }

    /** As escolhas de {@code change} por cima destas (merge por item). */
    public StudentLikes merge(StudentLikes change) {
        if (change == null) {
            return this;
        }
        Map<String, Preference> merged = new LinkedHashMap<>(this.items);
        merged.putAll(change.items);
        return new StudentLikes(merged);
    }

    /** Se o {@code itemKey} segue o formato. */
    static boolean validItemKey(String itemKey) {
        return itemKey != null
                && itemKey.length() <= MAX_ITEM_KEY_LENGTH
                && ITEM_KEY.matcher(itemKey).matches();
    }

    /** Sem os valores (dado pessoal). */
    @Override
    public String toString() {
        return "StudentLikes[***]";
    }

    /** A escolha num cartão do Swipe: {@code like} (I LIKE) ou {@code dislike} (I DON'T LIKE). */
    @Schema(name = "LikePreference", description = "I LIKE (like) ou I DON'T LIKE (dislike).")
    public enum Preference {
        LIKE("like"),
        DISLIKE("dislike");

        private final String value;

        Preference(String value) {
            this.value = value;
        }

        /** O valor gravado e devolvido, em minúsculas. */
        @JsonValue
        public String value() {
            return this.value;
        }

        /** A escolha do valor em minúsculas; {@code null} fora dele. */
        public static Preference fromValue(String value) {
            for (Preference preference : values()) {
                if (preference.value.equals(value)) {
                    return preference;
                }
            }
            return null;
        }

        /** Leitura do JSON: valor fora de {@code like} e {@code dislike} falha. */
        @JsonCreator
        static Preference fromJson(String value) {
            Preference preference = fromValue(value);
            if (preference == null) {
                throw new IllegalArgumentException("Use like ou dislike.");
            }
            return preference;
        }
    }
}
