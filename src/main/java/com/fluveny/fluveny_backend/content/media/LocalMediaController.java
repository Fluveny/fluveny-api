package com.fluveny.fluveny_backend.content.media;

import com.fluveny.fluveny_backend.platform.security.PublicRoute;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import com.fluveny.fluveny_backend.platform.web.ErrorCode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serve as imagens do {@link LocalMediaStorage} (história 8.6), só no perfil {@code local}: o
 * "bucket" da máquina do dev. Fora de {@code /api/v1}, portanto fora do contrato.
 */
@RestController
@Profile("local")
@PublicRoute
@RequestMapping("/media-local")
class LocalMediaController {

    private final MediaStorage storage;

    LocalMediaController(MediaStorage storage) {
        this.storage = storage;
    }

    @GetMapping("/{*path}")
    ResponseEntity<byte[]> get(@PathVariable String path) throws IOException {
        if (!(this.storage instanceof LocalMediaStorage local)) {
            throw notFound();
        }
        String key = path.startsWith("/") ? path.substring(1) : path;
        Path file = local.resolve(key);
        if (file == null || !Files.isRegularFile(file)) {
            throw notFound();
        }
        ImageFormat format =
                ImageFormat.byExtension(key.substring(key.lastIndexOf('.') + 1))
                        .orElseThrow(LocalMediaController::notFound);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(format.contentType()))
                .header(HttpHeaders.CACHE_CONTROL, MediaStorage.CACHE_CONTROL)
                .body(Files.readAllBytes(file));
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "A imagem não existe.");
    }
}
