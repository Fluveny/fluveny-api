package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.content.draft.UnitDraftEntry;
import com.fluveny.fluveny_backend.content.draft.UnitDraftStore;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.platform.DeployTokenTest;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.node.ObjectNode;

/**
 * 2º critério de aceite da 1.7: com uma Unidade em {@code units/} da pasta de conteúdo, a API no
 * perfil {@code local} a publica sozinha, e {@code GET /api/v1/units} a lista sem nenhuma ação
 * manual. Os Tipos têm {@code sinceAppVersion} de 0.1.0 a 0.3.0 no {@code learning}, acima do
 * mínimo 0.0.0, e passam mesmo assim: o perfil local pula só a compatibilidade de Tipo. O reset
 * apaga o banco e publica de novo. Com o editor ligado (padrão no {@code local}), cada Unidade
 * também vira rascunho (história 8.1), e rodar o carregador de novo não sobrescreve uma Atividade
 * editada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Import(LocalMongoContainer.class)
class ContentLocalSeederIT {

    static final String TOKEN = UUID.randomUUID().toString();

    @DynamicPropertySource
    static void contentDir(DynamicPropertyRegistry registry) {
        registry.add("FLUVENY_DEPLOY_TOKEN_SHA256", () -> DeployTokenTest.sha256Hex(TOKEN));
        registry.add(
                "fluveny.content.dir",
                () ->
                        Path.of(
                                        System.getProperty(
                                                "basedir", System.getProperty("user.dir")),
                                        "src/test/resources/content-fixtures/valid")
                                .toString());
    }

    @Autowired private MockMvc mvc;

    @Autowired private UnitDraftStore drafts;

    @Test
    void publishesTheUnitsOnStartupAndAfterReset() throws Exception {
        this.mvc
                .perform(get("/api/v1/units"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data[0].comingSoon").value(false));
        this.mvc
                .perform(get("/api/v1/units/unit-1/stages/s1-meet-alex"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activities[0].activityKey").value("s1-greetings"))
                // História 1.13: o Diálogo, acima do mínimo, sobe no perfil local.
                .andExpect(jsonPath("$.data.activities[1].type").value("dialogue"))
                .andExpect(jsonPath("$.data.activities[1].lines[2].ask").value("country"))
                // História 1.14: os Cartões e a Expressão, acima do mínimo, também.
                .andExpect(jsonPath("$.data.activities[2].type").value("cards"))
                .andExpect(jsonPath("$.data.activities[2].blocks.length()").value(2))
                .andExpect(jsonPath("$.data.activities[3].type").value("expression"))
                .andExpect(jsonPath("$.data.activities[3].speaker").value("Alex"))
                // História 1.15: a Fala, sem as alternativas.
                .andExpect(jsonPath("$.data.activities[4].type").value("speech"))
                .andExpect(jsonPath("$.data.activities[4].alternatives").doesNotExist())
                // História 1.16: o Associar, sem o gabarito.
                .andExpect(jsonPath("$.data.activities[5].type").value("match"))
                .andExpect(
                        jsonPath("$.data.activities[5].items[0].correctResponseKey").doesNotExist())
                // História 1.17: as Lacunas, sem as respostas aceitas.
                .andExpect(jsonPath("$.data.activities[6].type").value("gaps"))
                .andExpect(jsonPath("$.data.activities[6].items[0].accepted").doesNotExist())
                .andExpect(jsonPath("$.data.activities[7].type").value("gaps"))
                // História 1.18: a Resposta Livre, sem a resposta-modelo.
                .andExpect(jsonPath("$.data.activities[8].type").value("free"))
                .andExpect(jsonPath("$.data.activities[8].modelAnswer").doesNotExist())
                // História 1.19: o Grammar Time, igual ao conteúdo.
                .andExpect(jsonPath("$.data.activities[9].type").value("grammar"))
                .andExpect(
                        jsonPath("$.data.activities[9].used[0].sentence")
                                .value("My name **is** {name}."));

        this.mvc.perform(post("/local/reset")).andExpect(status().isOk());
        this.mvc
                .perform(get("/api/v1/units"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-1"));
    }

    /**
     * A virada (história 8.10): no perfil {@code local}, a publicação do pacote do repositório
     * continua ligada; uma versão nova, sem mover o ponteiro, dá {@code 201}.
     */
    @Test
    void theRepositoryBundlePublishStaysOnInTheLocalProfile() throws Exception {
        Path valid =
                Path.of(
                        System.getProperty("basedir", System.getProperty("user.dir")),
                        "src/test/resources/content-fixtures/valid");
        ObjectNode bundle =
                UnitBundle.fromDirectory(
                        valid.resolve("units/unit-1"), valid.resolve("media.json"));
        ((ObjectNode) bundle.get("unit")).put("title", "Local bundle publish");
        this.mvc
                .perform(
                        post("/api/v1/admin/content/units/unit-1/versions?publish=false")
                                .header("Authorization", "Bearer " + TOKEN)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bundle.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.created").value(true))
                .andExpect(jsonPath("$.data.published").value(false));
    }

    @Test
    void importsTheDraftsOnceAndNeverOverwritesAnEditedActivity() throws Exception {
        String id = "unit-1:activity:s1-greetings";
        UnitDraftEntry imported = this.drafts.findById(id).orElseThrow();
        assertThat(imported.updatedBy()).isEqualTo(UnitDraftEntry.IMPORT);
        long activities =
                this.drafts.findByUnit("unit-1").stream()
                        .filter(entry -> entry.kind().name().equals("ACTIVITY"))
                        .count();
        assertThat(activities).isEqualTo(11);

        String edited = imported.json().replace("\"Greetings\"", "\"Edited\"");
        assertThat(edited).isNotEqualTo(imported.json());
        this.drafts
                .updateIfRevision(id, imported.revision(), edited, "someone", Instant.now())
                .orElseThrow();

        this.mvc.perform(post("/local/seed")).andExpect(status().isOk());
        UnitDraftEntry after = this.drafts.findById(id).orElseThrow();
        assertThat(after.json()).isEqualTo(edited);
        assertThat(after.revision()).isEqualTo(imported.revision() + 1);
        assertThat(this.drafts.findByUnit("unit-1")).hasSize(14);

        this.mvc.perform(post("/local/reset")).andExpect(status().isOk());
        UnitDraftEntry reset = this.drafts.findById(id).orElseThrow();
        assertThat(reset.revision()).isEqualTo(1);
        assertThat(reset.updatedBy()).isEqualTo(UnitDraftEntry.IMPORT);
    }
}
