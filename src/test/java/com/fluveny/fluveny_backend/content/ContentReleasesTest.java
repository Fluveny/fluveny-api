package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;

import com.fluveny.fluveny_backend.content.publication.CanonicalJson;
import com.fluveny.fluveny_backend.content.validation.ContentError;
import com.fluveny.fluveny_backend.content.validation.ContentValidator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Os registros de {@code content/releases/} (AD-4, histórias 8.9 e 8.10): cada {@code
 * <unitKey>/<hex>.json}, gravado pelo PR do job "Promover conteúdo", tem o {@code canonicalJson} na
 * forma canônica com sha256 igual ao nome do arquivo, o {@code versionId} e o {@code unitKey}
 * coerentes, o {@code approval} completo e um pacote que passa no schema e no FR-29 (o {@code
 * validateBundle} da publicação). A compatibilidade de Tipo com o {@code minAppVersion} fica de
 * fora: depende do ambiente, e a importação na produção já a confere. A pasta vazia (só o {@code
 * .gitkeep}) passa; arquivos que começam com {@code .} são ignorados. A falha nomeia o arquivo, e
 * um arquivo ilegível não interrompe os outros.
 *
 * <p>O registro chega pelo PR do job "Promover conteúdo", aberto pelo {@code GITHUB_TOKEN}, que não
 * dispara a CI: este teste roda na {@code main}, depois do merge manual. O job "Publicação (API
 * efêmera)" da CI grava um registro em {@code content/releases/} (só no runner) com o mesmo {@code
 * scripts/release-file.sh} do workflow e roda este teste contra ele.
 */
class ContentReleasesTest {

    static final Path RELEASES = ContentUnitsTest.CONTENT.resolve("releases");

    private static final Pattern KEY = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    private static final Pattern HEX = Pattern.compile("[0-9a-f]{64}");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final ContentValidator VALIDATOR =
            ContentValidator.forSchemaDir(ContentUnitsTest.CONTENT.resolve("schema"));

    /** Confere a pasta e falha listando cada arquivo com o problema. */
    static void assertValid(Path releases) throws IOException {
        List<String> errors = check(releases);
        assertThat(errors)
                .as(
                        "Os registros de %s têm %d erro(s):%s",
                        releases,
                        errors.size(),
                        errors.stream().collect(Collectors.joining("\n  ", "\n  ", "\n")))
                .isEmpty();
    }

    static List<String> check(Path releases) throws IOException {
        List<String> errors = new ArrayList<>();
        if (!Files.isDirectory(releases)) {
            errors.add(releases + ": a pasta não existe (mantenha o .gitkeep).");
            return errors;
        }
        for (Path entry : list(releases)) {
            String name = releases.relativize(entry).toString();
            if (name.startsWith(".")) {
                continue;
            }
            if (!Files.isDirectory(entry) || !KEY.matcher(name).matches()) {
                errors.add(name + ": cada registro fica em <unitKey>/<hex>.json.");
                continue;
            }
            for (Path file : list(entry)) {
                if (file.getFileName().toString().startsWith(".")) {
                    continue;
                }
                String fileName = releases.relativize(file).toString();
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    errors.add(fileName + ": não é um arquivo comum.");
                    continue;
                }
                try {
                    checkFile(entry.getFileName().toString(), file, releases, errors);
                } catch (IOException ex) {
                    // Inclui o UTF-8 malformado (MalformedInputException): o arquivo entra no
                    // relatório e os outros continuam.
                    errors.add(
                            fileName
                                    + ": não deu para ler ("
                                    + ex.getClass().getSimpleName()
                                    + ").");
                }
            }
        }
        return errors;
    }

    private static void checkFile(String unitKey, Path file, Path releases, List<String> errors)
            throws IOException {
        String name = releases.relativize(file).toString();
        String fileName = file.getFileName().toString();
        // Leitura estrita: UTF-8 malformado lança MalformedInputException.
        if (!fileName.endsWith(".json")
                || !HEX.matcher(fileName.substring(0, fileName.length() - 5)).matches()) {
            errors.add(name + ": o nome precisa ser <sha256 em hex>.json.");
            return;
        }
        String hex = fileName.substring(0, fileName.length() - 5);
        JsonNode release;
        try {
            release = MAPPER.readTree(Files.readString(file));
        } catch (JacksonException ex) {
            errors.add(name + ": JSON inválido.");
            return;
        }
        if (!unitKey.equals(release.path("unitKey").asString(null))) {
            errors.add(name + ": unitKey diferente da pasta.");
        }
        if (!("sha256:" + hex).equals(release.path("versionId").asString(null))) {
            errors.add(name + ": versionId diferente do nome do arquivo.");
        }
        checkApproval(release.path("approval"), name, errors);
        JsonNode canonical = release.path("canonicalJson");
        if (!canonical.isString()) {
            errors.add(name + ": sem canonicalJson.");
            return;
        }
        String canonicalJson = canonical.asString();
        if (!CanonicalJson.sha256Id(canonicalJson).equals("sha256:" + hex)) {
            errors.add(name + ": o sha256 do canonicalJson não é o nome do arquivo.");
            return;
        }
        JsonNode bundle;
        try {
            bundle = MAPPER.readTree(canonicalJson);
        } catch (JacksonException ex) {
            errors.add(name + ": o canonicalJson não é JSON.");
            return;
        }
        if (!CanonicalJson.of(bundle).equals(canonicalJson)) {
            errors.add(name + ": o canonicalJson não está na forma canônica.");
        }
        if (!unitKey.equals(bundle.path("unit").path("unitKey").asString(null))) {
            errors.add(name + ": o unitKey do pacote difere da pasta.");
        }
        for (ContentError error : VALIDATOR.validateBundle(unitKey, bundle)) {
            errors.add(name + ": " + error.format());
        }
    }

    private static void checkApproval(JsonNode approval, String name, List<String> errors) {
        boolean complete =
                approval.isObject()
                        && !approval.path("approvedBy").path("id").asString("").isBlank()
                        && !approval.path("approvedBy").path("name").asString("").isBlank()
                        && approval.path("approvedAt").isString();
        if (complete) {
            try {
                Instant.parse(approval.path("approvedAt").asString());
            } catch (DateTimeParseException ex) {
                complete = false;
            }
        }
        if (!complete) {
            errors.add(
                    name + ": approval incompleto (approvedBy.id, approvedBy.name, approvedAt).");
        }
    }

    private static List<Path> list(Path dir) throws IOException {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.sorted().toList();
        }
    }

    @Test
    void theRepositoryReleasesAreValid() throws IOException {
        assertValid(RELEASES);
    }

    @Test
    void anEmptyFolderPasses(@TempDir Path releases) throws IOException {
        Files.createFile(releases.resolve(".gitkeep"));
        assertThat(check(releases)).isEmpty();
    }

    @Test
    void aPromotedReleasePasses(@TempDir Path releases) throws Exception {
        String hex = writeRelease(releases, DraftRoutesTest.validBundle());
        assertThat(Files.exists(releases.resolve("unit-1/" + hex + ".json"))).isTrue();
        assertThat(check(releases)).isEmpty();
    }

    @Test
    void aHashThatIsNotTheFileNameFailsNamingTheFile(@TempDir Path releases) throws Exception {
        String hex = writeRelease(releases, DraftRoutesTest.validBundle());
        String other = "0".repeat(64);
        Files.move(
                releases.resolve("unit-1/" + hex + ".json"),
                releases.resolve("unit-1/" + other + ".json"));
        assertThat(check(releases))
                .contains(
                        "unit-1/" + other + ".json: versionId diferente do nome do arquivo.",
                        "unit-1/"
                                + other
                                + ".json: o sha256 do canonicalJson não é o nome do arquivo.");
    }

    @Test
    void anIncompleteApprovalOrInvalidContentFails(@TempDir Path releases) throws Exception {
        String hex = writeRelease(releases, DraftRoutesTest.validBundle());
        Path file = releases.resolve("unit-1/" + hex + ".json");
        ObjectNode release = (ObjectNode) MAPPER.readTree(Files.readString(file));
        release.putNull("approval");
        Files.writeString(file, release.toString());

        ObjectNode broken = DraftRoutesTest.validBundle();
        ((ObjectNode) broken.path("unit")).remove("title");
        String brokenHex = writeRelease(releases, broken);

        List<String> errors = check(releases);
        assertThat(errors)
                .contains(
                        "unit-1/"
                                + hex
                                + ".json: approval incompleto (approvedBy.id, approvedBy.name,"
                                + " approvedAt).");
        assertThat(errors)
                .anySatisfy(error ->
                        assertThat(error)
                                .startsWith(
                                        "unit-1/" + brokenHex + ".json: units/unit-1/unit.json#"));
    }

    @Test
    void dotfilesAreSkippedAndUnreadableFilesAreReportedWithoutStopping(@TempDir Path releases)
            throws Exception {
        String hex = writeRelease(releases, DraftRoutesTest.validBundle());
        Files.createFile(releases.resolve("unit-1/.DS_Store"));
        String badUtf8 = "a".repeat(64);
        Files.write(
                releases.resolve("unit-1/" + badUtf8 + ".json"),
                new byte[] {'{', (byte) 0xC3, (byte) 0x28, '}'});
        String dir = "b".repeat(64);
        Files.createDirectories(releases.resolve("unit-1/" + dir + ".json"));

        List<String> errors = check(releases);
        assertThat(errors)
                .containsExactlyInAnyOrder(
                        "unit-1/" + badUtf8 + ".json: não deu para ler (MalformedInputException).",
                        "unit-1/" + dir + ".json: não é um arquivo comum.");
        assertThat(errors).noneMatch(error -> error.contains(hex) || error.contains(".DS_Store"));
    }

    /** Grava o registro como o job "Promover conteúdo" grava; devolve o hex do nome. */
    private static String writeRelease(Path releases, JsonNode bundle) throws IOException {
        String canonical = CanonicalJson.of(bundle);
        String versionId = CanonicalJson.sha256Id(canonical);
        String hex = versionId.substring("sha256:".length());
        ObjectNode release = MAPPER.createObjectNode();
        release.put("unitKey", "unit-1");
        release.put("versionId", versionId);
        ObjectNode approval = release.putObject("approval");
        approval.putObject("approvedBy").put("id", "665f00000000000000000001").put("name", "Ana");
        approval.put("approvedAt", "2026-12-18T12:00:00Z");
        release.put("canonicalJson", canonical);
        Files.createDirectories(releases.resolve("unit-1"));
        Files.writeString(releases.resolve("unit-1/" + hex + ".json"), release.toString());
        return hex;
    }
}
