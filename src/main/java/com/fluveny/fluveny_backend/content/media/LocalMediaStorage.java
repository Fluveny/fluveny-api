package com.fluveny.fluveny_backend.content.media;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Grava numa pasta da máquina (perfil {@code local} e testes): o mesmo caminho do bucket, servido
 * por {@code GET /media-local/**} só no perfil local. Nunca sobrescreve.
 */
public final class LocalMediaStorage implements MediaStorage {

    private final Path root;

    private final String baseUrl;

    public LocalMediaStorage(Path root, String baseUrl) {
        this.root = root.toAbsolutePath().normalize();
        this.baseUrl = baseUrl;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public void put(String objectKey, byte[] bytes, String contentType) {
        Path target = resolve(objectKey);
        if (target == null) {
            throw new IllegalArgumentException("Caminho fora da pasta de mídia.");
        }
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException ex) {
            // Mesma chave, mesmo sha256: o conteúdo é o mesmo.
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Override
    public String url(String objectKey) {
        return this.baseUrl + "/" + objectKey;
    }

    /** O arquivo do objeto, ou {@code null} se o caminho sai da pasta. */
    Path resolve(String objectKey) {
        Path target = this.root.resolve(objectKey).normalize();
        return target.startsWith(this.root) && !target.equals(this.root) ? target : null;
    }
}
