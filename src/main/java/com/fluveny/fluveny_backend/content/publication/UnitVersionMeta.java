package com.fluveny.fluveny_backend.content.publication;

import java.time.Instant;

/**
 * Os metadados de uma {@link UnitVersion}, sem o JSON canônico: a lista de Versões da prévia
 * (história 4.4) não precisa do conteúdo de cada uma.
 *
 * @param id {@code sha256:<hex>}
 * @param createdAt quando a versão foi gravada pela primeira vez
 */
public record UnitVersionMeta(String id, String unitKey, int order, Instant createdAt) {}
