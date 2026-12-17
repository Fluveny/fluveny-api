package com.fluveny.fluveny_backend.content.publication;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Coleção {@code unit_versions} (dona: {@code content}). Só insere; nunca apaga nem reescreve. */
public interface UnitVersionStore {

    /**
     * Grava a versão se o id ainda não existe.
     *
     * @return {@code true} se gravou; {@code false} se o id já existia (nada muda)
     */
    boolean insertIfAbsent(UnitVersion version);

    Optional<UnitVersion> findById(String id);

    /**
     * Grava o registro de aprovação da versão (história 8.9), só se ela ainda não tem um: a escrita
     * condicional nunca troca uma aprovação gravada, nem em duas aprovações simultâneas. O JSON
     * canônico e o resto do documento não mudam.
     *
     * @return {@code true} se gravou agora; {@code false} se a versão não existe ou já tinha
     *     aprovação
     */
    boolean approveIfAbsent(String id, VersionApproval approval);

    List<UnitVersion> findAllById(Collection<String> ids);

    /**
     * Todas as versões gravadas da Unidade, com o JSON canônico, em qualquer ordem (as chaves já
     * usadas, AD-5, história 8.2).
     */
    List<UnitVersion> findByUnit(String unitKey);

    /**
     * Os metadados de todas as versões gravadas, sem o JSON canônico, por {@code unitKey} e, em
     * cada Unidade, da mais recente para a mais antiga (o índice {@code unitKey_createdAt}; a
     * prévia, história 4.4). Empate no {@code createdAt} sai pelo id.
     */
    List<UnitVersionMeta> findAllMeta();
}
