package com.fluveny.fluveny_backend.content.media;

import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * O bucket {@code [ASSUMPTION: Cloudflare R2]} pela API S3 (história 8.6): endpoint do R2, região
 * {@code auto}, path-style e checksums só quando exigidos, como a Cloudflare recomenda. Grava com
 * {@code If-None-Match: *}: um objeto que já existe (412) fica como está, e nada é sobrescrito nem
 * apagado. O cliente fecha com o contexto.
 */
final class R2MediaStorage implements MediaStorage, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(R2MediaStorage.class);

    private final S3Client client;

    private final String bucket;

    private final String baseUrl;

    R2MediaStorage(S3Client client, String bucket, String baseUrl) {
        this.client = client;
        this.bucket = bucket;
        this.baseUrl = baseUrl;
    }

    /** O cliente S3 do R2. */
    static S3Client client(MediaProperties.R2 r2) {
        return S3Client.builder()
                .endpointOverride(URI.create(r2.endpoint()))
                .region(Region.of("auto"))
                .forcePathStyle(true)
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .credentialsProvider(
                        StaticCredentialsProvider.create(
                                AwsBasicCredentials.create(r2.accessKeyId(), r2.secretAccessKey())))
                .build();
    }

    @Override
    public boolean enabled() {
        return true;
    }

    /**
     * @throws ApiException {@code 503 MEDIA_STORAGE_UNAVAILABLE} se o bucket falha
     */
    @Override
    public void put(String objectKey, byte[] bytes, String contentType) {
        try {
            this.client.putObject(
                    PutObjectRequest.builder()
                            .bucket(this.bucket)
                            .key(objectKey)
                            .contentType(contentType)
                            .cacheControl(CACHE_CONTROL)
                            .ifNoneMatch("*")
                            .build(),
                    RequestBody.fromBytes(bytes));
        } catch (S3Exception ex) {
            if (ex.statusCode() != 412) {
                throw unavailable(objectKey, ex);
            }
            // Já gravado: a chave leva o sha256 do conteúdo.
        } catch (SdkException ex) {
            throw unavailable(objectKey, ex);
        }
    }

    @Override
    public String url(String objectKey) {
        return this.baseUrl + "/" + objectKey;
    }

    @Override
    public void close() {
        this.client.close();
    }

    private static ApiException unavailable(String objectKey, SdkException ex) {
        log.error("Falha ao gravar {} no bucket.", objectKey, ex);
        return new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_UNAVAILABLE",
                "O bucket de imagens não respondeu; tente de novo.");
    }
}
