package com.fluveny.fluveny_backend.content.publication;

import com.fluveny.fluveny_backend.content.publication.PublishUnitVersion.TypeCheck;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gerar, aprovar, publicar e promover Versões de Unidade (AD-4, história 8.9). A versão gerada do
 * rascunho é gravada como candidata, sem mover o ponteiro; a aprovação é um registro append-only no
 * documento da versão, fora do JSON canônico (o hash não muda); o ponteiro {@code published} só vai
 * para versão aprovada; e a produção recebe a versão aprovada da homologação com o mesmo hash e a
 * cópia do registro de aprovação. Nada aqui apaga nem reescreve uma {@link UnitVersion}.
 *
 * <p>O job de publicação do repositório (história 1.7, {@link PublishUnitVersion#publish}) segue
 * sem exigir aprovação até a 8.10 (AD-4).
 */
@Service
public class UnitVersionApprovals {

    static final String VERSION_NOT_APPROVED = "VERSION_NOT_APPROVED";

    static final String VERSION_HASH_MISMATCH = "VERSION_HASH_MISMATCH";

    /** Quanto o {@code approvedAt} importado pode estar no futuro (relógios fora de sincronia). */
    static final java.time.Duration MAX_CLOCK_SKEW = java.time.Duration.ofMinutes(5);

    private static final Logger log = LoggerFactory.getLogger(UnitVersionApprovals.class);

    private static final JsonMapper MAPPER =
            JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    /** Da mais recente para a mais antiga (sem {@code createdAt}, por último), e o id no empate. */
    private static final Comparator<UnitVersion> NEWEST_FIRST =
            Comparator.comparing(
                            UnitVersion::createdAt,
                            Comparator.nullsLast(Comparator.<Instant>reverseOrder()))
                    .thenComparing(UnitVersion::id);

    private final UnitVersionStore versions;

    private final UnitPointerStore pointers;

    private final PublishUnitVersion publisher;

    UnitVersionApprovals(
            UnitVersionStore versions, UnitPointerStore pointers, PublishUnitVersion publisher) {
        this.versions = versions;
        this.pointers = pointers;
        this.publisher = publisher;
    }

    /**
     * Uma versão na lista da Unidade.
     *
     * @param createdBy quem gerou; nulo nas versões do job de publicação e nas importadas
     * @param approval o registro de aprovação; nulo se a versão não foi aprovada
     * @param published se o ponteiro {@code published} do ambiente aponta para ela
     */
    @Schema(name = "UnitVersionEntry")
    public record VersionEntry(
            @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true) Instant createdAt,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true)
                    VersionActor createdBy,
            @Schema(requiredMode = RequiredMode.NOT_REQUIRED, nullable = true)
                    VersionApproval approval,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean published) {}

    /**
     * A versão aprovada como sai da homologação e entra na produção.
     *
     * @param canonicalJson o pacote em JSON canônico, cujo sha256 é o {@code versionId}
     * @param approval o registro de aprovação da homologação
     */
    @Schema(name = "UnitVersionExport")
    public record Export(
            @Schema(requiredMode = RequiredMode.REQUIRED) String canonicalJson,
            @Schema(requiredMode = RequiredMode.REQUIRED) String versionId,
            @Schema(requiredMode = RequiredMode.REQUIRED) VersionApproval approval) {}

    /**
     * Grava o pacote já validado como versão candidata, sem mover o ponteiro. Se o mesmo conteúdo
     * já é uma versão, nada muda (nem o autor).
     *
     * @return o id e se a versão foi gravada agora
     */
    public PublishUnitVersion.Result candidate(
            String unitKey, JsonNode bundle, VersionActor createdBy) {
        String canonical = CanonicalJson.of(bundle);
        String id = CanonicalJson.sha256Id(canonical);
        JsonNode unit = bundle.get("unit");
        boolean created =
                this.versions.insertIfAbsent(
                        new UnitVersion(
                                id,
                                unitKey,
                                unit.get("schemaVersion").asInt(),
                                unit.get("order").asInt(),
                                canonical,
                                now(),
                                createdBy,
                                null));
        boolean published =
                this.pointers
                        .findById(unitKey)
                        .map(pointer -> id.equals(pointer.publishedVersionId()))
                        .orElse(false);
        log.info("Versão gerada do rascunho de {}: versionId={} created={}", unitKey, id, created);
        return new PublishUnitVersion.Result(id, created, published);
    }

    /** As versões da Unidade, da mais recente para a mais antiga. */
    public List<VersionEntry> list(String unitKey) {
        ContentKeys.key(unitKey);
        String published =
                this.pointers.findById(unitKey).map(UnitPointer::publishedVersionId).orElse(null);
        return this.versions.findByUnit(unitKey).stream()
                .sorted(NEWEST_FIRST)
                .map(version ->
                        new VersionEntry(
                                version.id(),
                                version.createdAt(),
                                version.createdBy(),
                                version.approval(),
                                version.id().equals(published)))
                .toList();
    }

    /**
     * Aprova a versão: grava {@code {approvedBy, approvedAt}} se ela ainda não tem aprovação. Já
     * aprovada, devolve a aprovação gravada, sem mudar nada.
     *
     * @throws ApiException {@code 400 INVALID_ID}; {@code 404 UNIT_VERSION_NOT_FOUND} se a versão
     *     não existe ou é de outra Unidade
     */
    public VersionApproval approve(String unitKey, String versionId, VersionActor approver) {
        UnitVersion version = find(unitKey, versionId);
        if (version.approval() != null) {
            return version.approval();
        }
        VersionApproval approval = new VersionApproval(approver, now());
        if (this.versions.approveIfAbsent(version.id(), approval)) {
            log.info(
                    "Aprovação: unitKey={} versionId={} approverId={}",
                    unitKey,
                    version.id(),
                    approver.id());
            return approval;
        }
        // Outra aprovação gravou primeiro: vale a dela.
        VersionApproval stored = find(unitKey, versionId).approval();
        if (stored == null) {
            // O campo approval existe, mas não se lê (sem approvedBy.id ou approvedAt).
            throw new IllegalStateException(
                    "A aprovação gravada da versão " + version.id() + " não pode ser lida.");
        }
        return stored;
    }

    /**
     * Move o ponteiro {@code published} deste ambiente para a versão aprovada, depois de conferir
     * de novo a compatibilidade com o {@code minAppVersion} (o mínimo pode ter subido desde a
     * geração).
     *
     * @param actorId quem publica (só para o log de auditoria)
     * @throws ApiException {@code 400 INVALID_ID}; {@code 404 UNIT_VERSION_NOT_FOUND}; {@code 409
     *     VERSION_NOT_APPROVED}; {@code 422 INVALID_CONTENT}, {@code UNIT_KEY_MISMATCH} ou {@code
     *     UNSUPPORTED_ACTIVITY_TYPE} (a validação inteira da publicação): o ponteiro não se move
     */
    public void publish(String unitKey, String versionId, String actorId) {
        UnitVersion version = find(unitKey, versionId);
        if (version.approval() == null) {
            throw notApproved(HttpStatus.CONFLICT);
        }
        JsonNode bundle;
        try {
            bundle = MAPPER.readTree(version.canonicalJson());
        } catch (JacksonException ex) {
            log.error("O JSON canônico gravado da versão {} não se lê.", version.id(), ex);
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "INVALID_CONTENT",
                    "O conteúdo gravado da versão não se lê; nada mudou.");
        }
        this.publisher.validate(unitKey, bundle, TypeCheck.ENFORCE);
        this.pointers.move(unitKey, version.id(), now());
        log.info(
                "Publicação em homologação: unitKey={} versionId={} actorId={}",
                unitKey,
                version.id(),
                actorId);
    }

    /**
     * A versão aprovada para a promoção (a leitura da homologação pelo job).
     *
     * @throws ApiException {@code 400 INVALID_ID}; {@code 404 UNIT_VERSION_NOT_FOUND}; {@code 409
     *     VERSION_NOT_APPROVED}
     */
    public Export export(String unitKey, String versionId) {
        UnitVersion version = find(unitKey, versionId);
        if (version.approval() == null) {
            throw notApproved(HttpStatus.CONFLICT);
        }
        return new Export(version.canonicalJson(), version.id(), version.approval());
    }

    /**
     * Recebe a versão aprovada da homologação (a escrita da produção pelo job): confere o hash e a
     * aprovação, valida como a publicação, grava a versão com a cópia da aprovação (ou reaproveita
     * a que já existe com o mesmo hash, gravando a aprovação se ela ainda não tem) e move o
     * ponteiro.
     *
     * @throws ApiException {@code 400 INVALID_ID}; {@code 422 VERSION_HASH_MISMATCH} se o sha256 do
     *     {@code canonicalJson} não é o {@code versionId} ou se ele não está na forma canônica;
     *     {@code 422 VERSION_NOT_APPROVED} sem aprovação completa ({@code approvedBy.id}, {@code
     *     approvedBy.name} e {@code approvedAt} até 5 minutos no futuro); {@code 422
     *     UNIT_KEY_MISMATCH}, {@code 422 INVALID_CONTENT} ou {@code 422 UNSUPPORTED_ACTIVITY_TYPE}:
     *     nada é gravado; {@code 404 UNIT_VERSION_NOT_FOUND} se o hash já existe noutra Unidade;
     *     {@code 409 VERSION_NOT_APPROVED} se a versão já gravada tem uma aprovação que não se lê.
     *     Não é atômico: uma falha depois da gravação pode deixar a versão aprovada gravada sem o
     *     ponteiro movido; rodar de novo converge
     */
    public void importApproved(
            String unitKey, String canonicalJson, String versionId, VersionApproval approval) {
        ContentKeys.key(unitKey);
        ContentKeys.versionId(versionId);
        if (canonicalJson == null || !CanonicalJson.sha256Id(canonicalJson).equals(versionId)) {
            throw hashMismatch();
        }
        JsonNode bundle;
        try {
            bundle = MAPPER.readTree(canonicalJson);
        } catch (JacksonException ex) {
            throw hashMismatch();
        }
        if (bundle == null || !CanonicalJson.of(bundle).equals(canonicalJson)) {
            throw hashMismatch();
        }
        if (approval == null
                || approval.approvedAt() == null
                || approval.approvedAt().isAfter(Instant.now().plus(MAX_CLOCK_SKEW))
                || approval.approvedBy() == null
                || isBlank(approval.approvedBy().id())
                || isBlank(approval.approvedBy().name())) {
            throw notApproved(HttpStatus.UNPROCESSABLE_CONTENT);
        }
        this.publisher.validate(unitKey, bundle, TypeCheck.ENFORCE);
        VersionApproval copy =
                new VersionApproval(
                        approval.approvedBy(),
                        approval.approvedAt().truncatedTo(ChronoUnit.MILLIS));
        JsonNode unit = bundle.get("unit");
        Instant now = now();
        boolean created =
                this.versions.insertIfAbsent(
                        new UnitVersion(
                                versionId,
                                unitKey,
                                unit.get("schemaVersion").asInt(),
                                unit.get("order").asInt(),
                                canonicalJson,
                                now,
                                null,
                                copy));
        if (!created) {
            UnitVersion existing =
                    this.versions
                            .findById(versionId)
                            .orElseThrow(() -> new IllegalStateException("Versão sumiu."));
            if (!existing.unitKey().equals(unitKey)) {
                // O mesmo conteúdo com o unitKey de outra Unidade não passa na validação; aqui,
                // só um documento corrompido.
                throw notFound();
            }
            if (existing.approval() == null
                    && !this.versions.approveIfAbsent(versionId, copy)
                    && this.versions.findById(versionId).map(UnitVersion::approval).isEmpty()) {
                // O campo approval existe, mas não se lê: não publica sem aprovação legível.
                log.error("A aprovação gravada da versão {} não pode ser lida.", versionId);
                throw notApproved(HttpStatus.CONFLICT);
            }
        }
        this.pointers.move(unitKey, versionId, now);
        log.info("Importação: unitKey={} versionId={} created={}", unitKey, versionId, created);
    }

    private UnitVersion find(String unitKey, String versionId) {
        ContentKeys.key(unitKey);
        ContentKeys.versionId(versionId);
        return this.versions
                .findById(versionId)
                .filter(version -> version.unitKey().equals(unitKey))
                .orElseThrow(UnitVersionApprovals::notFound);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static ApiException notFound() {
        return new ApiException(
                HttpStatus.NOT_FOUND,
                "UNIT_VERSION_NOT_FOUND",
                "A versão não existe nesta Unidade.");
    }

    private static ApiException notApproved(HttpStatus status) {
        return new ApiException(
                status, VERSION_NOT_APPROVED, "A versão não foi aprovada; nada mudou.");
    }

    private static ApiException hashMismatch() {
        return new ApiException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                VERSION_HASH_MISMATCH,
                "O sha256 do canonicalJson não é o versionId, ou o JSON não está na forma"
                        + " canônica; nada foi gravado.");
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
