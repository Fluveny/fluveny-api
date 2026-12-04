package com.fluveny.fluveny_backend.learning.preview;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.auth.InMemoryAccounts;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/**
 * A prévia da equipe em produção (história 4.4): sem {@code fluveny.preview.include-unpublished},
 * só a versão publicada aparece e abre; a candidata é {@code 404 UNIT_VERSION_NOT_FOUND}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({InMemoryAccounts.class, PreviewTestSupport.InMemoryContent.class})
@TestPropertySource(
        properties = {
            "SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/fluveny_unit_tests",
            "fluveny.mongo.indexes-on-startup=false",
            "fluveny.mail.dispatch.enabled=false"
        })
class PreviewProductionTest extends PreviewTestSupport {

    @Test
    void listsOnlyThePublished() throws Exception {
        this.mvc
                .perform(asStaff(get(UNITS), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].versions.length()").value(1))
                .andExpect(jsonPath("$.data[0].versions[0].versionId").value(this.publishedId))
                .andExpect(jsonPath("$.data[0].versions[0].published").value(true));
    }

    @Test
    void candidateIsNotFound() throws Exception {
        expectProblem(
                this.mvc.perform(asStaff(get(versionPath(this.candidateId)), this.creator)),
                404,
                "UNIT_VERSION_NOT_FOUND");
        expectProblem(attempt(this.candidateId, allRight()), 404, "UNIT_VERSION_NOT_FOUND");
    }

    /** A candidata é recusada pelo ponteiro, sem ler o documento (nem pôr no cache). */
    @Test
    void candidateIsRefusedWithoutLoadingIt() throws Exception {
        this.content.reads.clear();
        expectProblem(
                this.mvc.perform(asStaff(get(versionPath(this.candidateId)), this.creator)),
                404,
                "UNIT_VERSION_NOT_FOUND");
        expectProblem(attempt(this.candidateId, allRight()), 404, "UNIT_VERSION_NOT_FOUND");
        org.assertj.core.api.Assertions.assertThat(this.content.reads)
                .doesNotContain(this.candidateId);
    }

    @Test
    void thePublishedOpensAndGrades() throws Exception {
        this.mvc
                .perform(asStaff(get(versionPath(this.publishedId)), this.creator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.published").value(true));
        attempt(this.publishedId, allRight())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xpAwarded").value(0));
    }
}
