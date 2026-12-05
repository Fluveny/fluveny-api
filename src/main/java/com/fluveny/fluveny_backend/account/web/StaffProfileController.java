package com.fluveny.fluveny_backend.account.web;

import com.fluveny.fluveny_backend.account.StaffProfile;
import com.fluveny.fluveny_backend.account.StaffProfiles;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.security.SessionPrincipal;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Quem sou eu" da equipe (história 4.2, FR-3): o Painel lê o nome e o papel da sessão para montar
 * a navegação. O dono vem só da sessão; não há id na rota.
 */
@RestController
@Tag(name = "staff")
@RequiresRole(Role.CONTENT_CREATOR)
@RequestMapping("/api/v1/staff/me")
class StaffProfileController {

    private final StaffProfiles profiles;

    StaffProfileController(StaffProfiles profiles) {
        this.profiles = profiles;
    }

    @Operation(
            operationId = "getMyStaffProfile",
            description =
                    "O perfil da conta da equipe da sessão (CONTENT_CREATOR ou ADMIN): nome,"
                            + " e-mail e papel. Sem sessão ou com a sessão vencida (12 horas), 401;"
                            + " com a sessão de um Aluno, 403.")
    @GetMapping
    ApiResponse<StaffProfile> get() {
        return ApiResponse.of(this.profiles.get(SessionPrincipal.current().userId()));
    }
}
