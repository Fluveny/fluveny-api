package com.fluveny.fluveny_backend.content.draft;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/** Sufixos aleatórios ({@link SecureRandom}) para as chaves geradas pelo servidor (AD-5). */
@Component
class RandomKeySuffixes implements KeySuffixes {

    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";

    private final SecureRandom random = new SecureRandom();

    @Override
    public String next() {
        StringBuilder suffix = new StringBuilder(DraftKeys.SUFFIX_LENGTH);
        for (int i = 0; i < DraftKeys.SUFFIX_LENGTH; i++) {
            suffix.append(ALPHABET.charAt(this.random.nextInt(ALPHABET.length())));
        }
        return suffix.toString();
    }
}
