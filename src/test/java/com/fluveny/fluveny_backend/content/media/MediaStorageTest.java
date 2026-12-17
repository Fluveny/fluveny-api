package com.fluveny.fluveny_backend.content.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.env.MockEnvironment;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Os destinos de mídia (história 8.6), sem rede: a escolha por {@code FLUVENY_MEDIA_STORAGE}, a
 * pasta local (e a rota que a serve no perfil local) e o R2 contra um cliente S3 falso (com cache
 * imutável, {@code If-None-Match: *} e falha como 503).
 */
class MediaStorageTest {

    private static final String KEY = "media/unit-1/image-a000-0123456789ab.png";

    private static MediaProperties properties(
            MediaProperties.Storage storage, MediaProperties.R2 r2, String base, Path dir) {
        return new MediaProperties(storage, r2, base, dir);
    }

    private static MockEnvironment profiles(String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return environment;
    }

    private static final MediaProperties.R2 R2 =
            new MediaProperties.R2(
                    "https://acc.r2.cloudflarestorage.com", "bucket", "id", "secret");

    @Test
    void withoutTheVariableThereIsNoStorage() {
        MediaProperties defaults = new MediaProperties(null, null, null, null);
        assertThat(defaults.storage()).isEqualTo(MediaProperties.Storage.DISABLED);
        assertThat(new MediaStorageConfig().mediaStorage(defaults, profiles("prod")).enabled())
                .isFalse();
    }

    @Test
    void r2WithoutItsVariablesRefusesToStartAndNamesThem() {
        MediaProperties r2 =
                properties(
                        MediaProperties.Storage.R2,
                        new MediaProperties.R2(
                                "https://acc.r2.cloudflarestorage.com", "", null, ""),
                        "",
                        null);
        assertThatThrownBy(() -> new MediaStorageConfig().mediaStorage(r2, profiles("prod")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FLUVENY_MEDIA_R2_BUCKET")
                .hasMessageContaining("FLUVENY_MEDIA_R2_ACCESS_KEY_ID")
                .hasMessageContaining("FLUVENY_MEDIA_R2_SECRET_ACCESS_KEY")
                .hasMessageContaining("FLUVENY_MEDIA_PUBLIC_BASE_URL")
                .message()
                .doesNotContain("FLUVENY_MEDIA_R2_ENDPOINT");
    }

    @Test
    void aPublicBaseThatIsNotAnAbsoluteHttpUrlIsRefused() {
        for (String base :
                new String[] {
                    "media.example.com", "/media", "ftp://media.example.com", "http://"
                }) {
            assertThatThrownBy(() ->
                            new MediaStorageConfig()
                                    .mediaStorage(
                                            properties(MediaProperties.Storage.R2, R2, base, null),
                                            profiles("prod")))
                    .as(base)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FLUVENY_MEDIA_PUBLIC_BASE_URL");
        }
    }

    @Test
    void theLocalFolderIsRefusedOutsideTheLocalAndTestProfiles(@TempDir Path dir) {
        MediaProperties local =
                properties(MediaProperties.Storage.LOCAL, null, "http://localhost:8080/m", dir);
        assertThatThrownBy(() -> new MediaStorageConfig().mediaStorage(local, profiles("prod")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("local");
        assertThatThrownBy(() -> new MediaStorageConfig().mediaStorage(local, profiles()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(new MediaStorageConfig().mediaStorage(local, profiles("test")))
                .isInstanceOf(LocalMediaStorage.class);
    }

    @Test
    void theR2ClientPointsToTheEndpointInRegionAuto() throws Exception {
        try (S3Client client = R2MediaStorage.client(R2)) {
            assertThat(client.serviceClientConfiguration().endpointOverride())
                    .hasValueSatisfying(uri ->
                            assertThat(uri.toString())
                                    .isEqualTo("https://acc.r2.cloudflarestorage.com"));
            assertThat(client.serviceClientConfiguration().region()).isEqualTo(Region.of("auto"));
        }
        MediaStorage storage =
                new MediaStorageConfig()
                        .mediaStorage(
                                properties(
                                        MediaProperties.Storage.R2,
                                        R2,
                                        "https://media.example.com/",
                                        null),
                                profiles("prod"));
        assertThat(storage).isInstanceOf(R2MediaStorage.class).isInstanceOf(AutoCloseable.class);
        assertThat(storage.url(KEY)).isEqualTo("https://media.example.com/" + KEY);
        ((AutoCloseable) storage).close();
    }

    @Test
    void r2WritesOnceWithAnImmutableCacheAndIfNoneMatch() {
        S3Client client = mock(S3Client.class);
        R2MediaStorage storage = new R2MediaStorage(client, "bucket", "https://media.example.com");
        storage.put(KEY, new byte[] {1, 2, 3}, "image/png");
        ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(client).putObject(request.capture(), any(RequestBody.class));
        assertThat(request.getValue().bucket()).isEqualTo("bucket");
        assertThat(request.getValue().key()).isEqualTo(KEY);
        assertThat(request.getValue().contentType()).isEqualTo("image/png");
        assertThat(request.getValue().cacheControl())
                .isEqualTo("public, max-age=31536000, immutable");
        assertThat(request.getValue().ifNoneMatch()).isEqualTo("*");
        storage.close();
        verify(client).close();
    }

    @Test
    void anObjectThatAlreadyExistsIsKept() {
        S3Client client = mock(S3Client.class);
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(S3Exception.builder().statusCode(412).build());
        new R2MediaStorage(client, "bucket", "https://media.example.com")
                .put(KEY, new byte[] {1}, "image/png");
    }

    @Test
    void aFailingBucketIs503() {
        for (RuntimeException failure :
                new RuntimeException[] {
                    S3Exception.builder().statusCode(500).build(),
                    SdkClientException.create("sem rede")
                }) {
            S3Client client = mock(S3Client.class);
            when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                    .thenThrow(failure);
            R2MediaStorage storage =
                    new R2MediaStorage(client, "bucket", "https://media.example.com");
            assertThatThrownBy(() -> storage.put(KEY, new byte[] {1}, "image/png"))
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            ex -> {
                                assertThat(ex.getStatus())
                                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                                assertThat(ex.getCode()).isEqualTo("MEDIA_STORAGE_UNAVAILABLE");
                            });
        }
    }

    @Test
    void theLocalFolderKeepsTheFirstWriteAndRefusesPathsOutside(@TempDir Path dir)
            throws Exception {
        MediaStorage storage =
                new MediaStorageConfig()
                        .mediaStorage(
                                properties(
                                        MediaProperties.Storage.LOCAL,
                                        null,
                                        "http://localhost:8080/media-local",
                                        dir),
                                profiles("local"));
        assertThat(storage).isInstanceOf(LocalMediaStorage.class);
        storage.put(KEY, "first".getBytes(StandardCharsets.UTF_8), "image/png");
        storage.put(KEY, "second".getBytes(StandardCharsets.UTF_8), "image/png");
        assertThat(Files.readString(dir.resolve(KEY))).isEqualTo("first");
        assertThat(storage.url(KEY)).isEqualTo("http://localhost:8080/media-local/" + KEY);
        LocalMediaStorage local = (LocalMediaStorage) storage;
        assertThat(local.resolve("../outside.png")).isNull();
        assertThat(local.resolve("")).isNull();
        assertThatThrownBy(() -> storage.put("../../etc/x.png", new byte[] {1}, "image/png"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** A rota do perfil local serve o arquivo com o cache do R2 e responde 404 fora dele. */
    @Test
    void theLocalRouteServesTheFileAndRefusesTheRest(@TempDir Path dir) throws Exception {
        assertThat(LocalMediaController.class.getAnnotation(Profile.class).value())
                .containsExactly("local");
        Path root = dir.resolve("root");
        Files.writeString(dir.resolve("outside.png"), "x");
        LocalMediaStorage storage =
                new LocalMediaStorage(root, "http://localhost:8080/media-local");
        storage.put(KEY, new byte[] {7, 8}, "image/png");
        Files.writeString(root.resolve("media/unit-1/notes.txt"), "x");
        LocalMediaController controller = new LocalMediaController(storage);

        ResponseEntity<byte[]> served = controller.get("/" + KEY);
        assertThat(served.getStatusCode().value()).isEqualTo(200);
        assertThat(served.getBody()).containsExactly(7, 8);
        assertThat(served.getHeaders().getContentType()).hasToString("image/png");
        assertThat(served.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL))
                .isEqualTo("public, max-age=31536000, immutable");

        for (String path :
                new String[] {
                    "/media/unit-1/../../../outside.png",
                    "/../outside.png",
                    "/media/unit-1/notes.txt",
                    "/media/unit-1/missing.png"
                }) {
            assertThatThrownBy(() -> controller.get(path))
                    .as(path)
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        }
    }
}
