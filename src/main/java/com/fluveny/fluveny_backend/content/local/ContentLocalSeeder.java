package com.fluveny.fluveny_backend.content.local;

import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.content.infrastructure.ContentIndexes;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion;
import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.content.validation.ContentError;
import com.fluveny.fluveny_backend.content.validation.ContentValidator;
import com.fluveny.fluveny_backend.platform.local.LocalDataSeeder;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ObjectNode;

/**
 * Carregador local de {@code content} (AD-18, Decisão 5 da história 1.7): publica cada pasta de
 * {@code units/} de {@code fluveny.content.dir} (a fixture congelada da Unit 1 e da Unit 2,
 * história 8.10) com {@code publish=true}, pelo mesmo {@link PublishUnitVersion} da publicação.
 * Pula só a compatibilidade de Tipo com o {@code minAppVersion}, com um aviso no log; as outras
 * validações valem. Unidade inválida fica de fora, com os erros no log. Idempotente: o id é o hash,
 * e republicar o mesmo conteúdo não cria nada.
 *
 * <p>Com o editor ligado ({@code fluveny.content.drafts-enabled}, padrão no {@code local}), cada
 * Unidade publicada também vira rascunho (história 8.1), só se ela ainda não tem um: rodar de novo
 * não sobrescreve o que foi editado.
 */
@Component
@Profile("local")
@Order(100)
class ContentLocalSeeder implements LocalDataSeeder {

    private static final Logger log = LoggerFactory.getLogger(ContentLocalSeeder.class);

    private final PublishUnitVersion publisher;

    private final ContentValidator validator;

    private final ContentIndexes indexes;

    private final UnitDrafts drafts;

    private final Path contentDir;

    ContentLocalSeeder(
            PublishUnitVersion publisher,
            ContentValidator validator,
            ContentIndexes indexes,
            UnitDrafts drafts,
            @Value("${fluveny.content.dir:src/test/resources/content-fixtures}")
                    String contentDir) {
        this.publisher = publisher;
        this.validator = validator;
        this.indexes = indexes;
        this.drafts = drafts;
        this.contentDir = Path.of(contentDir);
    }

    @Override
    public String name() {
        return "content";
    }

    @Override
    public void seed() {
        // O reset apaga o banco com os índices; recria antes de gravar.
        this.indexes.ensure();
        Path units = this.contentDir.resolve("units");
        Path media = this.contentDir.resolve("media.json");
        if (!Files.isDirectory(units)) {
            log.warn(
                    "Sem {}: nenhuma Unidade publicada (FLUVENY_CONTENT_DIR aponta a pasta com units/).",
                    units.toAbsolutePath());
            return;
        }
        log.warn(
                "Perfil local: a compatibilidade de Tipo com o minAppVersion não é conferida na"
                        + " publicação das Unidades de {}.",
                units.toAbsolutePath());
        for (Path unitDir : unitDirs(units)) {
            String unitKey = unitDir.getFileName().toString();
            List<ContentError> errors = this.validator.validateUnit(unitDir, media);
            if (!errors.isEmpty()) {
                log.error(
                        "Unidade {} não publicada: {} erro(s) de conteúdo.\n  {}",
                        unitKey,
                        errors.size(),
                        String.join("\n  ", errors.stream().map(ContentError::format).toList()));
                continue;
            }
            try {
                ObjectNode bundle = UnitBundle.fromDirectory(unitDir, media);
                PublishUnitVersion.Result result =
                        this.publisher.publish(unitKey, bundle, true, TypeCheck.SKIP);
                log.info(
                        "Unidade {} publicada: {} ({}).",
                        unitKey,
                        result.versionId(),
                        result.created() ? "versão nova" : "versão já existia");
                importDraft(unitKey, bundle);
            } catch (ApiException ex) {
                log.error("Unidade {} não publicada: {} {}", unitKey, ex.getCode(), ex.getDetail());
            } catch (RuntimeException ex) {
                // Mongo, JSON ou disco: a Unidade fica de fora, e as outras e os próximos
                // carregadores seguem.
                log.error("Unidade {} não publicada: erro inesperado.", unitKey, ex);
            }
        }
    }

    /** O rascunho da Unidade (história 8.1), só com o editor ligado e se ainda não existe. */
    private void importDraft(String unitKey, ObjectNode bundle) {
        if (!this.drafts.enabled()) {
            return;
        }
        try {
            boolean created = this.drafts.importBundle(unitKey, bundle).created();
            log.info("Rascunho de {} {}.", unitKey, created ? "importado" : "já existia, mantido");
        } catch (ApiException ex) {
            log.error("Rascunho de {} não importado: {} {}", unitKey, ex.getCode(), ex.getDetail());
        } catch (RuntimeException ex) {
            log.error("Rascunho de {} não importado: erro inesperado.", unitKey, ex);
        }
    }

    private static List<Path> unitDirs(Path units) {
        try (Stream<Path> entries = Files.list(units)) {
            return entries.filter(Files::isDirectory)
                    .filter(entry -> !entry.getFileName().toString().startsWith("."))
                    .sorted()
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
