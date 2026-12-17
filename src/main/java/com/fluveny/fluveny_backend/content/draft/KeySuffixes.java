package com.fluveny.fluveny_backend.content.draft;

/**
 * O sufixo curto das chaves geradas pelo servidor (AD-5, história 8.2): 4 caracteres {@code
 * [a-z0-9]}. A implementação de produção é aleatória ({@link RandomKeySuffixes}); os testes trocam
 * por uma sequência fixa para provar que uma chave já usada nunca volta.
 */
public interface KeySuffixes {

    /** Um sufixo novo, com {@link DraftKeys#SUFFIX_LENGTH} caracteres {@code [a-z0-9]}. */
    String next();
}
