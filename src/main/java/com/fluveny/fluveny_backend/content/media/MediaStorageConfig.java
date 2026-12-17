package com.fluveny.fluveny_backend.content.media;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * O {@link MediaStorage} de {@code FLUVENY_MEDIA_STORAGE} (história 8.6). Com {@code r2}, a partida
 * falha sem o endpoint, o bucket, as chaves ou a base pública, citando as variáveis que faltam;
 * {@code local} só vale nos perfis {@code local} e {@code test}; a base pública precisa ser uma URL
 * absoluta http(s).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MediaProperties.class)
class MediaStorageConfig {

    private static final Logger log = LoggerFactory.getLogger(MediaStorageConfig.class);

    @Bean
    MediaStorage mediaStorage(MediaProperties properties, Environment environment) {
        return switch (properties.storage()) {
            case DISABLED -> {
                log.info("Sem destino de mídia: o envio de imagem responde 503.");
                yield new DisabledMediaStorage();
            }
            case LOCAL -> {
                if (!environment.matchesProfiles("local | test")) {
                    throw new IllegalStateException(
                            "FLUVENY_MEDIA_STORAGE=local só vale nos perfis local e test.");
                }
                log.info("Mídia do editor na pasta {}.", properties.localDir());
                yield new LocalMediaStorage(properties.localDir(), requireBase(properties));
            }
            case R2 -> {
                MediaProperties.R2 r2 = properties.r2();
                List<String> missing = new ArrayList<>();
                if (blank(r2.endpoint())) {
                    missing.add("FLUVENY_MEDIA_R2_ENDPOINT");
                }
                if (blank(r2.bucket())) {
                    missing.add("FLUVENY_MEDIA_R2_BUCKET");
                }
                if (blank(r2.accessKeyId())) {
                    missing.add("FLUVENY_MEDIA_R2_ACCESS_KEY_ID");
                }
                if (blank(r2.secretAccessKey())) {
                    missing.add("FLUVENY_MEDIA_R2_SECRET_ACCESS_KEY");
                }
                if (properties.baseUrl().isEmpty()) {
                    missing.add("FLUVENY_MEDIA_PUBLIC_BASE_URL");
                } else {
                    requireHttp(properties.baseUrl());
                }
                if (!missing.isEmpty()) {
                    throw new IllegalStateException(
                            "FLUVENY_MEDIA_STORAGE=r2 exige " + String.join(", ", missing) + ".");
                }
                log.info("Mídia do editor no bucket {}.", r2.bucket());
                yield new R2MediaStorage(
                        R2MediaStorage.client(r2), r2.bucket(), properties.baseUrl());
            }
        };
    }

    private static String requireBase(MediaProperties properties) {
        if (properties.baseUrl().isEmpty()) {
            throw new IllegalStateException(
                    "FLUVENY_MEDIA_STORAGE=local exige FLUVENY_MEDIA_PUBLIC_BASE_URL.");
        }
        return requireHttp(properties.baseUrl());
    }

    /** A base pública precisa ser uma URI absoluta http(s) com host. */
    private static String requireHttp(String baseUrl) {
        URI uri;
        try {
            uri = new URI(baseUrl);
        } catch (URISyntaxException ex) {
            uri = null;
        }
        if (uri == null
                || uri.getHost() == null
                || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalStateException(
                    "FLUVENY_MEDIA_PUBLIC_BASE_URL precisa ser uma URL absoluta http(s).");
        }
        return baseUrl;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
