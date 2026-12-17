package com.fluveny.fluveny_backend.content.draft;

import com.fluveny.fluveny_backend.content.draft.DraftViews.MediaUploaded;
import com.fluveny.fluveny_backend.content.media.ImageFormat;
import com.fluveny.fluveny_backend.content.media.ImageInspector;
import com.fluveny.fluveny_backend.content.media.ImageInspector.ImageInfo;
import com.fluveny.fluveny_backend.content.media.MediaStorage;
import com.fluveny.fluveny_backend.content.publication.ContentKeys;
import com.fluveny.fluveny_backend.platform.security.SessionPrincipal;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.awt.image.BufferedImage;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Imagem nova pelo Painel (história 8.6): valida o arquivo pelo conteúdo, decodifica e regrava (PNG
 * como PNG, JPEG como JPEG), o que tira metadados e animação, grava no bucket pelo {@link
 * MediaStorage}, gera o {@code mediaKey} pelo {@link DraftKeys} e acrescenta {@code {kind: image,
 * source: remote, url, alt}} ao catálogo de mídia do rascunho, com a revisão da parte Unidade.
 * Nunca apaga nem sobrescreve objeto: um envio que perde a corrida pela revisão deixa o objeto
 * órfão no bucket, sem catálogo.
 */
@Service
public class DraftImages {

    /** O tamanho máximo da imagem: 1 MiB. */
    public static final int MAX_BYTES = 1024 * 1024;

    /** O lado mínimo, em pixels. */
    public static final int MIN_SIDE = 64;

    /** O lado máximo, em pixels. */
    public static final int MAX_SIDE = 2048;

    /** O tamanho máximo do texto alternativo, em code points. */
    public static final int ALT_MAX = 200;

    /** O prefixo do {@code mediaKey} quando o Painel não manda um. */
    public static final String DEFAULT_PREFIX = "image";

    /** Quantos caracteres do sha256 vão no caminho do objeto. */
    static final int SHA_PREFIX = 12;

    private static final Logger log = LoggerFactory.getLogger(DraftImages.class);

    private static final Pattern KEY_PREFIX = Pattern.compile(DraftKeys.KEY_PREFIX);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final UnitDrafts drafts;

    private final UnitDraftStore store;

    private final DraftKeys keys;

    private final MediaStorage storage;

    DraftImages(UnitDrafts drafts, UnitDraftStore store, DraftKeys keys, MediaStorage storage) {
        this.drafts = drafts;
        this.store = store;
        this.keys = keys;
        this.storage = storage;
    }

    /**
     * Envia a imagem e a acrescenta ao catálogo do rascunho, se {@code revision} é a da Unidade.
     *
     * @param prefix o começo do {@code mediaKey}, em kebab-case; vazio vale {@link #DEFAULT_PREFIX}
     * @throws ApiException {@code 404 DRAFTS_DISABLED}, {@code 400 INVALID_ID}, {@code 400
     *     VALIDATION_FAILED} ({@code alt} vazio ou longo, prefixo inválido), {@code 503
     *     MEDIA_STORAGE_DISABLED}, {@code 503 MEDIA_STORAGE_UNAVAILABLE} (o bucket falhou), {@code
     *     422 MEDIA_TOO_LARGE}, {@code 422 MEDIA_TYPE_UNSUPPORTED}, {@code 422 MEDIA_DIMENSIONS},
     *     {@code 404 DRAFT_NOT_FOUND} ou {@code 409 DRAFT_CONFLICT} (com {@code current}, a Unidade
     *     gravada)
     */
    public MediaUploaded upload(
            String unitKey, long revision, String alt, String prefix, byte[] bytes) {
        this.drafts.requireEnabled();
        ContentKeys.key(unitKey);
        String author = SessionPrincipal.current().userId();
        String text = requireAlt(alt);
        String keyPrefix = requirePrefix(prefix);
        if (!this.storage.enabled()) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "MEDIA_STORAGE_DISABLED",
                    "O envio de imagem não está configurado neste ambiente.");
        }
        Image image = requireImage(bytes);
        String id = UnitDraftEntry.id(unitKey, DraftKind.UNIT, unitKey);
        List<UnitDraftEntry> entries = this.store.findByUnit(unitKey);
        UnitDraftEntry unit =
                entries.stream()
                        .filter(entry -> entry.kind() == DraftKind.UNIT)
                        .findFirst()
                        .orElseThrow(() ->
                                new ApiException(
                                        HttpStatus.NOT_FOUND,
                                        "DRAFT_NOT_FOUND",
                                        "A Unidade não tem rascunho."));
        if (unit.revision() != revision) {
            throw this.drafts.unitConflict(unitKey, revision);
        }
        String mediaKey = this.keys.freeKeys(unitKey, keyPrefix, 1, List.of(), entries).getFirst();
        String objectKey =
                "media/"
                        + unitKey
                        + "/"
                        + mediaKey
                        + "-"
                        + sha256(image.bytes()).substring(0, SHA_PREFIX)
                        + "."
                        + image.format().extension();
        this.storage.put(objectKey, image.bytes(), image.format().contentType());
        ObjectNode entry = MAPPER.createObjectNode();
        entry.put("kind", "image");
        entry.put("source", "remote");
        entry.put("url", this.storage.url(objectKey));
        entry.put("alt", text);
        ObjectNode catalog = UnitDrafts.catalog(unit);
        catalog.set(mediaKey, entry);
        UnitDraftEntry saved =
                this.store
                        .updateMediaIfRevision(
                                id,
                                revision,
                                MAPPER.writeValueAsString(catalog),
                                author,
                                Instant.now().truncatedTo(ChronoUnit.MILLIS))
                        .orElseThrow(() -> this.drafts.unitConflict(unitKey, revision));
        log.info(
                "Imagem {} ({}, {}x{}, {} bytes) enviada ao rascunho de {}.",
                mediaKey,
                image.format(),
                image.width(),
                image.height(),
                image.bytes().length,
                unitKey);
        return new MediaUploaded(
                mediaKey,
                UnitDrafts.catalog(saved),
                saved.revision(),
                this.drafts.problemsOf(unitKey));
    }

    private static String requireAlt(String alt) {
        String text = (alt == null) ? "" : alt.strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > ALT_MAX) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED,
                    "O texto alternativo (alt) vai de 1 a " + ALT_MAX + " caracteres.");
        }
        return text;
    }

    private static String requirePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return DEFAULT_PREFIX;
        }
        if (prefix.length() > DraftKeys.SLUG_MAX || !KEY_PREFIX.matcher(prefix).matches()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED,
                    "O prefixo precisa estar em kebab-case, com até "
                            + DraftKeys.SLUG_MAX
                            + " caracteres.");
        }
        return prefix;
    }

    /** A imagem regravada (sem metadados nem animação), com o formato e o tamanho decodificado. */
    private record Image(ImageFormat format, int width, int height, byte[] bytes) {}

    /**
     * O formato vem da assinatura; o lado é barrado pelo cabeçalho antes de decodificar e conferido
     * de novo na imagem decodificada; o limite de 1 MiB vale para a imagem regravada.
     */
    private static Image requireImage(byte[] bytes) {
        ImageInfo header = ImageInspector.inspect(bytes).orElseThrow(DraftImages::unsupported);
        requireSides(header.width(), header.height());
        BufferedImage decoded = ImageInspector.decode(bytes).orElseThrow(DraftImages::unsupported);
        requireSides(decoded.getWidth(), decoded.getHeight());
        byte[] encoded = ImageInspector.encode(decoded, header.format());
        if (encoded.length > MAX_BYTES) {
            throw tooLarge();
        }
        return new Image(header.format(), decoded.getWidth(), decoded.getHeight(), encoded);
    }

    /** {@code 422 MEDIA_TOO_LARGE}: também o arquivo acima do limite do multipart. */
    public static ApiException tooLarge() {
        return new ApiException(
                HttpStatus.UNPROCESSABLE_CONTENT, "MEDIA_TOO_LARGE", "A imagem tem mais de 1 MiB.");
    }

    private static ApiException unsupported() {
        return new ApiException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "MEDIA_TYPE_UNSUPPORTED",
                "O arquivo não é uma imagem PNG ou JPEG legível.");
    }

    private static void requireSides(int width, int height) {
        if (width < MIN_SIDE || height < MIN_SIDE || width > MAX_SIDE || height > MAX_SIDE) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "MEDIA_DIMENSIONS",
                    "Cada lado da imagem vai de "
                            + MIN_SIDE
                            + " a "
                            + MAX_SIDE
                            + " pixels; esta tem "
                            + width
                            + "x"
                            + height
                            + ".");
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
