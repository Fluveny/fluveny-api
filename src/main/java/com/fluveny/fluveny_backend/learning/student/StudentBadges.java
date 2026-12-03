package com.fluveny.fluveny_backend.learning.student;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * Os Badges do Aluno (história 3.9), pela ordem da concessão. O catálogo com os Badges ainda não
 * ganhos ("Locked") é da história 3.16, que poderá estender esta resposta.
 */
@Schema(name = "StudentBadges")
public record StudentBadges(
        @Schema(requiredMode = RequiredMode.REQUIRED) List<StudentBadge> badges) {

    public StudentBadges {
        badges = List.copyOf(badges);
    }
}
