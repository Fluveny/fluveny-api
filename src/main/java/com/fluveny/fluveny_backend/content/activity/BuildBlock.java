package com.fluveny.fluveny_backend.content.activity;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.Objects;

/**
 * Bloco do banco do Build a Sentence (história 3.5). O texto pode ter variantes de pronome e
 * placeholders ({@code {name}}); o Answer leva só o {@code blockKey}. Não tem segredo.
 */
@Schema(name = "BuildBlock")
public record BuildBlock(
        @Schema(requiredMode = RequiredMode.REQUIRED) String blockKey,
        @Schema(requiredMode = RequiredMode.REQUIRED) ContentText text) {

    public BuildBlock {
        Objects.requireNonNull(blockKey, "blockKey");
        Objects.requireNonNull(text, "text");
    }
}
