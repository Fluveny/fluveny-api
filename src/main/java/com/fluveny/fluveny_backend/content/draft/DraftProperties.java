package com.fluveny.fluveny_backend.content.draft;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * O editor de conteúdo (Épico 8, história 8.1): as rotas de rascunho só ligam com {@code
 * FLUVENY_CONTENT_DRAFTS=true} (homologação e o perfil {@code local}). Sem a variável (produção),
 * todas respondem {@code 404 DRAFTS_DISABLED} depois da autenticação e do papel.
 *
 * @param draftsEnabled {@code fluveny.content.drafts-enabled}
 */
@ConfigurationProperties("fluveny.content")
public record DraftProperties(boolean draftsEnabled) {}
