package com.fluveny.fluveny_backend.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fluveny.fluveny_backend.LocalMongoContainer;
import com.fluveny.fluveny_backend.content.infrastructure.ContentIndexes;
import com.fluveny.fluveny_backend.content.publication.UnitBundle;
import com.fluveny.fluveny_backend.platform.DeployTokenTest;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSource;
import com.fluveny.fluveny_backend.platform.meta.ActivityTypeSupport;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Publicação e rotas do aluno contra o Mongo 8 (história 1.7): a matriz de I/O da spec inteira e a
 * varredura de segredos de todas as respostas das rotas públicas de {@code content}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({LocalMongoContainer.class, ContentPublicationIT.Types.class})
class ContentPublicationIT {

    static final String TOKEN = UUID.randomUUID().toString();

    static final String UNIT = "/api/v1/admin/content/units/unit-1/versions";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @DynamicPropertySource
    static void tokenHash(DynamicPropertyRegistry registry) {
        registry.add("FLUVENY_DEPLOY_TOKEN_SHA256", () -> DeployTokenTest.sha256Hex(TOKEN));
    }

    @Autowired private MockMvc mvc;

    @Autowired private MongoTemplate mongo;

    @Autowired private ContentIndexes indexes;

    @BeforeEach
    void cleanDatabase() {
        this.mongo.dropCollection("unit_versions");
        this.mongo.dropCollection("unit_pointers");
        this.indexes.ensure();
        Types.SINCE.set("0.0.0");
        Types.DIALOGUE_SINCE.set("0.0.0");
        Types.EXPRESSIONS_SINCE.set("0.0.0");
        Types.SPEECH_SINCE.set("0.0.0");
        Types.MATCH_SINCE.set("0.0.0");
        Types.GAPS_SINCE.set("0.0.0");
        Types.FREE_SINCE.set("0.0.0");
        Types.GRAMMAR_SINCE.set("0.0.0");
        Types.BUILD_SINCE.set(null);
        Types.SWIPE_SINCE.set(null);
        Types.VENN_SINCE.set(null);
    }

    static ObjectNode validBundle() throws Exception {
        Path root =
                Path.of(ContentPublicationIT.class.getResource("/content-fixtures/valid").toURI());
        return UnitBundle.fromDirectory(root.resolve("units/unit-1"), root.resolve("media.json"));
    }

    static ObjectNode comingSoon(String unitKey, int order) {
        ObjectNode bundle = MAPPER.createObjectNode();
        bundle.putObject("unit")
                .put("unitKey", unitKey)
                .put("order", order)
                .put("schemaVersion", 1)
                .put("title", "Coming soon")
                .<ObjectNode>set("stages", MAPPER.createArrayNode())
                .set("usefulExpressions", MAPPER.createArrayNode());
        bundle.putArray("stages");
        bundle.putObject("media");
        return bundle;
    }

    private ResultActions publish(String path, JsonNode bundle) throws Exception {
        return this.mvc.perform(authorized(post(path), bundle));
    }

    private static MockHttpServletRequestBuilder authorized(
            MockHttpServletRequestBuilder request, JsonNode bundle) {
        return request.header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(bundle.toString());
    }

    /** A razão da recusa de um Tipo do source real (0.1.0) acima do mínimo 0.0.0 do teste. */
    private static String aboveTheMin(String type) {
        return "O Tipo " + type + " só é renderizado a partir do App 0.1.0, acima do mínimo 0.0.0.";
    }

    private long versions() {
        return this.mongo.getCollection("unit_versions").countDocuments();
    }

    private JsonNode json(ResultActions result) throws Exception {
        return MAPPER.readTree(
                result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // --- versões da prévia (história 4.4) ---

    @Autowired private UnitVersions unitVersions;

    @Test
    void previewListsEveryStoredVersionNewestFirstWithThePublishedPointer() throws Exception {
        String published = json(publish(UNIT, validBundle())).at("/data/versionId").asString();
        Thread.sleep(5);
        ObjectNode candidate = validBundle();
        ((ObjectNode) candidate.get("unit")).put("title", "Unit 1, candidate");
        String candidateId =
                json(publish(UNIT + "?publish=false", candidate).andExpect(status().isCreated()))
                        .at("/data/versionId")
                        .asString();
        publish(
                        "/api/v1/admin/content/units/unit-2/versions?publish=false",
                        comingSoon("unit-2", 2))
                .andExpect(status().isCreated());

        List<UnitVersions.UnitHistory> units = this.unitVersions.units();
        assertThat(units)
                .extracting(UnitVersions.UnitHistory::unitKey)
                .containsExactly("unit-1", "unit-2");
        assertThat(units.get(0).publishedVersionId()).isEqualTo(published);
        assertThat(units.get(0).versions())
                .extracting(UnitVersions.VersionMeta::versionId)
                .containsExactly(candidateId, published);
        assertThat(units.get(1).publishedVersionId()).isNull();
        assertThat(units.get(1).versions()).hasSize(1);
        assertThat(this.unitVersions.content(candidateId).orElseThrow().stages()).hasSize(2);
    }

    // --- publicação ---

    @Test
    void publishingNewContentCreatesTheVersionAndMovesThePointer() throws Exception {
        String id =
                json(publish(UNIT, validBundle())
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.data.created").value(true))
                                .andExpect(jsonPath("$.data.published").value(true)))
                        .at("/data/versionId")
                        .asString();
        assertThat(id).matches("sha256:[0-9a-f]{64}");

        this.mvc
                .perform(get("/api/v1/units"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data[0].versionId").value(id))
                .andExpect(jsonPath("$.data[0].comingSoon").value(false));

        var stored = this.mongo.findById(id, org.bson.Document.class, "unit_versions");
        assertThat(stored).isNotNull();
        assertThat(stored.getString("unitKey")).isEqualTo("unit-1");
        assertThat(stored.getInteger("order")).isEqualTo(1);
        assertThat(stored.getInteger("schemaVersion")).isEqualTo(1);
        assertThat(stored.get("createdAt")).isNotNull();
        // O hash é sempre recalculável a partir do JSON canônico guardado.
        assertThat(
                        com.fluveny.fluveny_backend.content.publication.CanonicalJson.sha256Id(
                                stored.getString("canonicalJson")))
                .isEqualTo(id);
    }

    @Test
    void republishingTheSameContentCreatesNothing() throws Exception {
        publish(UNIT, validBundle()).andExpect(status().isCreated());
        ObjectNode reordered = validBundle();
        // Mesma semântica, outra ordem de chaves: mesmo JSON canônico.
        JsonNode unit = reordered.remove("unit");
        reordered.set("unit", unit);
        publish(UNIT, reordered)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.created").value(false))
                .andExpect(jsonPath("$.data.published").value(true));
        assertThat(versions()).isEqualTo(1);
    }

    @Test
    void aCandidateIsStoredWithoutMovingThePointer() throws Exception {
        String published = json(publish(UNIT, validBundle())).at("/data/versionId").asString();
        ObjectNode candidate = validBundle();
        ((ObjectNode) candidate.get("unit")).put("title", "Unit 1: candidate");

        String candidateId =
                json(publish(UNIT + "?publish=false", candidate)
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.data.created").value(true))
                                .andExpect(jsonPath("$.data.published").value(false)))
                        .at("/data/versionId")
                        .asString();

        assertThat(candidateId).isNotEqualTo(published);
        assertThat(versions()).isEqualTo(2);
        this.mvc
                .perform(get("/api/v1/units/unit-1"))
                .andExpect(jsonPath("$.data.versionId").value(published));
        this.mvc
                .perform(get(UNIT + "/" + candidateId).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.published").value(false));
    }

    @Test
    void invalidContentIs422WithTheErrorsAndNothingIsStored() throws Exception {
        ObjectNode bundle = validBundle();
        ((ObjectNode) bundle.at("/stages/0/activities/0/items/0")).remove("correctOptionKey");

        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_CONTENT"))
                .andExpect(
                        jsonPath("$.errors[0].file").value("units/unit-1/stages/s1-meet-alex.json"))
                .andExpect(
                        jsonPath("$.errors[0].pointer")
                                .value("/activities/0/items/0/correctOptionKey"))
                .andExpect(jsonPath("$.errors[0].key").value("s1-greetings-hello"))
                .andExpect(jsonPath("$.errors[0].rule").value("MISSING_ACCEPTED_ANSWER"));
        assertThat(versions()).isZero();
    }

    @Test
    void unsupportedTypesAre422AndNothingIsStored() throws Exception {
        // O source do teste vence o real: com nulo, a Escolha não tem sinceAppVersion.
        String[][] cases = {
            {
                null,
                "O Tipo choice ainda não tem sinceAppVersion: nenhuma versão do App o renderiza."
            },
            {
                "9.9.9",
                "O Tipo choice só é renderizado a partir do App 9.9.9, acima do mínimo 0.0.0."
            }
        };
        for (String[] c : cases) {
            Types.SINCE.set(c[0]);
            publish(UNIT, validBundle())
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                    .andExpect(jsonPath("$.errors[0].rule").value("UNSUPPORTED_ACTIVITY_TYPE"))
                    .andExpect(jsonPath("$.errors[0].pointer").value("/activities/0/type"))
                    .andExpect(jsonPath("$.errors[0].key").value("s1-greetings"))
                    .andExpect(jsonPath("$.errors[0].message").value(c[1]));
        }
        assertThat(versions()).isZero();
    }

    /**
     * História 1.13: o Diálogo com o {@code sinceAppVersion} 0.1.0 do source real do {@code
     * learning}, acima do mínimo 0.0.0 do teste, não é publicado fora do perfil local.
     */
    @Test
    void aDialogueAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        Types.DIALOGUE_SINCE.set(null);
        publish(UNIT, validBundle())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/1/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s1-hi-alex"))
                .andExpect(jsonPath("$.errors[0].message").value(aboveTheMin("dialogue")));
        assertThat(versions()).isZero();
    }

    /**
     * História 1.14: os Cartões de expressões e a Expressão Útil destacada com o {@code
     * sinceAppVersion} 0.1.0 do source real do {@code learning}, acima do mínimo 0.0.0 do teste,
     * não são publicados fora do perfil local.
     */
    @Test
    void cardsAndExpressionAboveTheMinAppVersionAre422AndNothingIsStored() throws Exception {
        Types.EXPRESSIONS_SINCE.set(null);
        publish(UNIT, validBundle())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/2/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s1-greeting-cards"))
                .andExpect(jsonPath("$.errors[0].message").value(aboveTheMin("cards")))
                .andExpect(jsonPath("$.errors[1].pointer").value("/activities/3/type"))
                .andExpect(jsonPath("$.errors[1].key").value("s1-nice-to-meet-you"))
                .andExpect(jsonPath("$.errors[1].message").value(aboveTheMin("expression")));
        assertThat(versions()).isZero();
    }

    /**
     * História 1.15: a Fala com o {@code sinceAppVersion} 0.1.0 do source real do {@code learning},
     * acima do mínimo 0.0.0 do teste, não é publicada fora do perfil local.
     */
    @Test
    void speechAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        Types.SPEECH_SINCE.set(null);
        publish(UNIT, validBundle())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/4/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s1-your-turn"))
                .andExpect(jsonPath("$.errors[0].message").value(aboveTheMin("speech")));
        assertThat(versions()).isZero();
    }

    /**
     * História 1.16: o Associar com o {@code sinceAppVersion} 0.1.0 do source real do {@code
     * learning}, acima do mínimo 0.0.0 do teste, não é publicado fora do perfil local.
     */
    @Test
    void matchAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        Types.MATCH_SINCE.set(null);
        publish(UNIT, validBundle())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/5/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s1-speech-bubbles"))
                .andExpect(jsonPath("$.errors[0].message").value(aboveTheMin("match")));
        assertThat(versions()).isZero();
    }

    /**
     * História 1.17: as Lacunas com o {@code sinceAppVersion} 0.1.0 do source real do {@code
     * learning}, acima do mínimo 0.0.0 do teste, não são publicadas fora do perfil local.
     */
    @Test
    void gapsAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        Types.GAPS_SINCE.set(null);
        publish(UNIT, validBundle())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/6/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s1-gaps-bank"))
                .andExpect(jsonPath("$.errors[0].message").value(aboveTheMin("gaps")))
                .andExpect(jsonPath("$.errors[1].pointer").value("/activities/7/type"))
                .andExpect(jsonPath("$.errors[1].key").value("s1-gaps-typed"))
                .andExpect(jsonPath("$.errors[1].message").value(aboveTheMin("gaps")));
        assertThat(versions()).isZero();
    }

    /**
     * História 1.18: a Resposta Livre com o {@code sinceAppVersion} 0.1.0 do source real do {@code
     * learning}, acima do mínimo 0.0.0 do teste, não é publicada fora do perfil local.
     */
    @Test
    void freeAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        Types.FREE_SINCE.set(null);
        publish(UNIT, validBundle())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/8/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s1-about-you"))
                .andExpect(jsonPath("$.errors[0].message").value(aboveTheMin("free")));
        assertThat(versions()).isZero();
    }

    /**
     * História 1.19: o Grammar Time com o {@code sinceAppVersion} 0.1.0 do source real do {@code
     * learning}, acima do mínimo 0.0.0 do teste, não é publicado fora do perfil local.
     */
    @Test
    void grammarAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        Types.GRAMMAR_SINCE.set(null);
        publish(UNIT, validBundle())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/9/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s1-grammar-time"))
                .andExpect(jsonPath("$.errors[0].message").value(aboveTheMin("grammar")));
        assertThat(versions()).isZero();
    }

    /**
     * História 3.1: a Escolha {@code s2-flags} da fixture com o {@code variant} pedido. No V/F, as
     * opções viram {@code true} e {@code false} e as bandeiras saem do pacote.
     */
    private static ObjectNode withVariant(String variant) throws Exception {
        ObjectNode bundle = validBundle();
        ObjectNode flags = (ObjectNode) bundle.get("stages").get(1).get("activities").get(0);
        flags.put("variant", variant);
        if ("truefalse".equals(variant)) {
            ObjectNode item = (ObjectNode) flags.get("items").get(0);
            ArrayNode options = item.putArray("options");
            options.addObject().put("optionKey", "true").put("text", "True");
            options.addObject().put("optionKey", "false").put("text", "False");
            item.put("correctOptionKey", "true");
            ((ObjectNode) bundle.get("media")).remove(List.of("flag-brazil", "flag-japan"));
        }
        return bundle;
    }

    /**
     * História 8.6: a imagem enviada pelo Painel ({@code source: remote}) depende de {@code
     * media:remote} (tag v0.4.0 no source real), acima do mínimo 0.0.0 do teste: a publicação a
     * recusa, com um erro por {@code mediaKey} em {@code media.json}.
     */
    @Test
    void aRemoteImageAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        ObjectNode bundle = validBundle();
        ((ObjectNode) bundle.get("media"))
                .putObject("flag-brazil")
                .put("kind", "image")
                .put("source", "remote")
                .put("url", "https://media.example.com/media/unit-1/flag-brazil-abc.png")
                .put("alt", "The flag of Brazil.");
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].file").value("media.json"))
                .andExpect(jsonPath("$.errors[0].pointer").value("/flag-brazil"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "A imagem enviada pelo Painel só é renderizada a partir do"
                                                + " App 0.4.0, acima do mínimo 0.0.0."));
        assertThat(versions()).isZero();
    }

    /**
     * História 3.1: V/F e Guess Who dependem de {@code choice:<variant>} em {@code /api/v1/meta},
     * sem {@code sinceAppVersion} na fonte de teste (o caminho nulo do portão; em produção têm a
     * tag v0.2.0), então a publicação os recusa com o App mínimo; Q&A depende só de {@code choice}.
     */
    @Test
    void trueFalseAndGuessWhoWithoutAppVersionAre422AndQaIsPublished() throws Exception {
        for (String variant : List.of("truefalse", "guesswho")) {
            publish(UNIT, withVariant(variant))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                    .andExpect(jsonPath("$.errors.length()").value(1))
                    .andExpect(
                            jsonPath("$.errors[0].file")
                                    .value("units/unit-1/stages/s2-where-from.json"))
                    .andExpect(jsonPath("$.errors[0].pointer").value("/activities/0/variant"))
                    .andExpect(jsonPath("$.errors[0].key").value("s2-flags"))
                    .andExpect(jsonPath("$.errors[0].rule").value("UNSUPPORTED_ACTIVITY_TYPE"))
                    .andExpect(
                            jsonPath("$.errors[0].message")
                                    .value(
                                            "A variante "
                                                    + variant
                                                    + " da Escolha ainda não tem sinceAppVersion:"
                                                    + " nenhuma versão do App a renderiza."));
        }
        assertThat(versions()).isZero();
        publish(UNIT, withVariant("qa")).andExpect(status().isCreated());
    }

    /**
     * História 3.2: o Avatar fica no source real do {@code learning} com a tag v0.3.0 do App, acima
     * do mínimo 0.0.0 do teste, então a publicação o recusa com o App mínimo.
     */
    @Test
    void anAvatarAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        ObjectNode bundle = validBundle();
        ArrayNode activities = (ArrayNode) bundle.get("stages").get(1).get("activities");
        try (var in =
                ContentPublicationIT.class.getResourceAsStream(
                        "/content-fixtures/activities/avatar-activity-full.json")) {
            activities.add(JsonMapper.builder().build().readTree(in));
        }
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(
                        jsonPath("$.errors[0].file")
                                .value("units/unit-1/stages/s2-where-from.json"))
                .andExpect(
                        jsonPath("$.errors[0].pointer")
                                .value("/activities/" + (activities.size() - 1) + "/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s2-avatar"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "O Tipo avatar só é renderizado a partir do App"
                                                + " 0.3.0, acima do mínimo 0.0.0."));
        assertThat(versions()).isZero();
    }

    /**
     * História 3.3: a Leitura fica no source real do {@code learning} com a tag v0.3.0 do App,
     * acima do mínimo 0.0.0 do teste, então a publicação a recusa com o App mínimo.
     */
    @Test
    void aReadingAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        ObjectNode bundle = validBundle();
        ArrayNode activities = (ArrayNode) bundle.get("stages").get(1).get("activities");
        try (var in =
                ContentPublicationIT.class.getResourceAsStream(
                        "/content-fixtures/activities/reading-activity-full.json")) {
            activities.add(JsonMapper.builder().build().readTree(in));
        }
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(
                        jsonPath("$.errors[0].file")
                                .value("units/unit-1/stages/s2-where-from.json"))
                .andExpect(
                        jsonPath("$.errors[0].pointer")
                                .value("/activities/" + (activities.size() - 1) + "/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s2-diary"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "O Tipo reading só é renderizado a partir do App"
                                                + " 0.3.0, acima do mínimo 0.0.0."));
        assertThat(versions()).isZero();
    }

    /**
     * História 3.4: o Swipe fica no source real do {@code learning} com a tag v0.3.0 do App, acima
     * do mínimo 0.0.0 do teste, então a publicação o recusa com o App mínimo.
     */
    @Test
    void aSwipeAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        ObjectNode bundle = validBundle();
        ArrayNode activities = (ArrayNode) bundle.get("stages").get(1).get("activities");
        try (var in =
                ContentPublicationIT.class.getResourceAsStream(
                        "/content-fixtures/activities/swipe-activity-full.json")) {
            activities.add(JsonMapper.builder().build().readTree(in));
        }
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(
                        jsonPath("$.errors[0].file")
                                .value("units/unit-1/stages/s2-where-from.json"))
                .andExpect(
                        jsonPath("$.errors[0].pointer")
                                .value("/activities/" + (activities.size() - 1) + "/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s3-swipe"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "O Tipo swipe só é renderizado a partir do App"
                                                + " 0.3.0, acima do mínimo 0.0.0."));
        assertThat(versions()).isZero();
    }

    /**
     * História 3.5: o Build a Sentence fica no source real do {@code learning} com a tag v0.3.0 do
     * App, acima do mínimo 0.0.0 do teste, então a publicação o recusa com o App mínimo.
     */
    @Test
    void aBuildAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        ObjectNode bundle = validBundle();
        ArrayNode activities = (ArrayNode) bundle.get("stages").get(1).get("activities");
        activities.add(buildFixture());
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(
                        jsonPath("$.errors[0].pointer")
                                .value("/activities/" + (activities.size() - 1) + "/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s3-build-cake"));
        assertThat(versions()).isZero();
    }

    /**
     * História 3.5: com a tag do App, o Build a Sentence publica, e a visão do aluno traz os blocos
     * e o {@code leftOver}, sem as formas aceitas nem a justificativa.
     */
    @Test
    void theBuildStudentViewHasNoAcceptedNorJustification() throws Exception {
        Types.BUILD_SINCE.set("0.0.0");
        ObjectNode bundle = validBundle();
        ArrayNode activities = (ArrayNode) bundle.get("stages").get(0).get("activities");
        activities.add(buildFixture());
        publish(UNIT, bundle).andExpect(status().isCreated());
        String at = "$.data.activities[" + (activities.size() - 1) + "]";
        this.mvc
                .perform(get("/api/v1/units/unit-1/stages/s1-meet-alex"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(at + ".type").value("build"))
                .andExpect(jsonPath(at + ".blocks.length()").value(6))
                .andExpect(jsonPath(at + ".blocks[1].text").value("don't"))
                .andExpect(jsonPath(at + ".leftOver").value(2))
                .andExpect(jsonPath(at + ".accepted").doesNotExist())
                .andExpect(jsonPath(at + ".justification").doesNotExist());
    }

    /**
     * História 3.6: a Fala com {@code personalized}, {@code listener} ou {@code expressions}
     * depende de {@code speech:personalized} em {@code /api/v1/meta}, com a tag v0.3.0 do App,
     * acima do mínimo 0.0.0 do teste, então a publicação a recusa com um erro por campo; a Fala sem
     * eles publica.
     */
    @Test
    void aPersonalizedSpeechAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        ObjectNode bundle = validBundle();
        ObjectNode speech = (ObjectNode) bundle.at("/stages/0/activities/4");
        assertThat(speech.get("type").asString()).isEqualTo("speech");
        speech.putArray("personalized").addObject().put("target", "My hair is {avatar.hair}.");
        speech.put("listener", "receptionist");
        speech.putArray("expressions").add("[[Nice to meet you|nice-to-meet-you]]");
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/4/personalized"))
                .andExpect(jsonPath("$.errors[1].pointer").value("/activities/4/listener"))
                .andExpect(jsonPath("$.errors[2].pointer").value("/activities/4/expressions"))
                .andExpect(jsonPath("$.errors[0].key").value(speech.get("activityKey").asString()))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "A variante personalized da Fala só é renderizada"
                                                + " a partir do App 0.3.0, acima do mínimo"
                                                + " 0.0.0."));
        assertThat(versions()).isZero();
        publish(UNIT, validBundle()).andExpect(status().isCreated());
    }

    /**
     * História 3.7: a Lacuna com {@code profile: true} ou item com {@code personalized}, e a
     * Resposta Livre com item do Extra Help com {@code personalized}, dependem de {@code
     * gaps:profile} em {@code /api/v1/meta}, com a tag v0.3.0 do App, acima do mínimo 0.0.0 do
     * teste, então a publicação as recusa com um erro por campo; sem eles, publica.
     */
    @Test
    void aProfileGapsAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        ObjectNode bundle = validBundle();
        // O gosto do Extra Help aponta para um Swipe da Unidade (3.8); o Swipe, sem
        // tag v0.3.0 acima do mínimo, também é recusado, no fim.
        SwipeFixtures.addSwipe(bundle);
        ObjectNode gaps = (ObjectNode) bundle.at("/stages/0/activities/6");
        assertThat(gaps.get("type").asString()).isEqualTo("gaps");
        gaps.put("profile", true);
        ((ObjectNode) gaps.at("/items/1"))
                .putArray("personalized")
                .addObject()
                .put("accepted", "{avatar.hair}");
        ObjectNode free = (ObjectNode) bundle.at("/stages/0/activities/8");
        assertThat(free.get("type").asString()).isEqualTo("free");
        ((ObjectNode) free.at("/extraHelp/items/0"))
                .putArray("personalized")
                .addObject()
                .put("accepted", "I'm")
                .put("whenLikes", "coffee");
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(4))
                .andExpect(jsonPath("$.errors[3].pointer").value("/activities/10/type"))
                .andExpect(jsonPath("$.errors[0].pointer").value("/activities/6/profile"))
                .andExpect(
                        jsonPath("$.errors[1].pointer").value("/activities/6/items/1/personalized"))
                .andExpect(
                        jsonPath("$.errors[2].pointer")
                                .value("/activities/8/extraHelp/items/0/personalized"))
                .andExpect(jsonPath("$.errors[0].key").value(gaps.get("activityKey").asString()))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "O campo profile das Lacunas só é renderizado a"
                                                + " partir do App 0.3.0, acima do mínimo 0.0.0."))
                .andExpect(
                        jsonPath("$.errors[1].message")
                                .value(
                                        "O campo personalized dos itens das Lacunas só é"
                                                + " renderizado a partir do App 0.3.0, acima do"
                                                + " mínimo 0.0.0."))
                .andExpect(
                        jsonPath("$.errors[2].message")
                                .value(
                                        "O campo personalized dos itens do Extra Help da"
                                                + " Resposta Livre só é renderizado a partir do"
                                                + " App 0.3.0, acima do mínimo 0.0.0."));
        assertThat(versions()).isZero();
        ObjectNode withoutProfile = validBundle();
        ((ObjectNode) withoutProfile.at("/stages/0/activities/6")).put("profile", false);
        publish(UNIT, withoutProfile).andExpect(status().isCreated());
    }

    /**
     * História 3.8: a Escolha com item {@code personalized} (corrigida pelo gosto) depende de
     * {@code choice:personalized} em {@code /api/v1/meta}, com a tag v0.3.0 do App, acima do mínimo
     * 0.0.0 do teste, então a publicação a recusa com um erro por item; o {@code scene} do Diálogo
     * não tem portão e publica.
     */
    @Test
    void aPersonalizedChoiceAboveTheMinAppVersionIs422AndASceneIsNot() throws Exception {
        ObjectNode bundle = validBundle();
        SwipeFixtures.addSwipe(bundle);
        ObjectNode choice = (ObjectNode) bundle.at("/stages/0/activities/0");
        assertThat(choice.get("type").asString()).isEqualTo("choice");
        ((ObjectNode) choice.at("/items/1"))
                .putArray("personalized")
                .addObject()
                .put("whenLikes", "coffee")
                .put("correctOptionKey", "no");
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                // O Swipe dos gostos também tem a tag v0.3.0, acima do mínimo.
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[1].pointer").value("/activities/10/type"))
                .andExpect(
                        jsonPath("$.errors[0].pointer").value("/activities/0/items/1/personalized"))
                .andExpect(jsonPath("$.errors[0].key").value(choice.get("activityKey").asString()))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "A variante personalized da Escolha só é"
                                                + " renderizada a partir do App 0.3.0, acima do"
                                                + " mínimo 0.0.0."));
        assertThat(versions()).isZero();
        ObjectNode withScene = validBundle();
        ObjectNode dialogue = (ObjectNode) withScene.at("/stages/0/activities/1");
        assertThat(dialogue.get("type").asString()).isEqualTo("dialogue");
        dialogue.put("scene", "office");
        publish(UNIT, withScene).andExpect(status().isCreated());
    }

    /**
     * História 3.11: o Diagrama de Venn fica no source real do {@code learning} com a tag v0.3.0 do
     * App, acima do mínimo 0.0.0 do teste, então a publicação o recusa com o App mínimo (o Swipe
     * dos gostos aqui tem a tag de teste, para o erro ser só o do Venn).
     */
    @Test
    void aVennAboveTheMinAppVersionIs422AndNothingIsStored() throws Exception {
        Types.SWIPE_SINCE.set("0.0.0");
        ObjectNode bundle = validBundle();
        SwipeFixtures.addSwipe(bundle);
        ArrayNode activities = (ArrayNode) bundle.get("stages").get(1).get("activities");
        activities.add(vennFixture());
        publish(UNIT, bundle)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_ACTIVITY_TYPE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(
                        jsonPath("$.errors[0].pointer")
                                .value("/activities/" + (activities.size() - 1) + "/type"))
                .andExpect(jsonPath("$.errors[0].key").value("s3-compare"));
        assertThat(versions()).isZero();
    }

    /**
     * História 3.11: com a tag do App, o Diagrama de Venn publica, e a visão do aluno traz os itens
     * com o {@code swipeItemKey} e as quatro frases, sem o gosto de Alex nem a justificativa.
     */
    @Test
    void theVennStudentViewHasNoAlexLikesNorJustification() throws Exception {
        Types.SWIPE_SINCE.set("0.0.0");
        Types.VENN_SINCE.set("0.0.0");
        ObjectNode bundle = validBundle();
        SwipeFixtures.addSwipe(bundle);
        ArrayNode activities = (ArrayNode) bundle.get("stages").get(0).get("activities");
        activities.add(vennFixture());
        publish(UNIT, bundle).andExpect(status().isCreated());
        String at = "$.data.activities[" + (activities.size() - 1) + "]";
        this.mvc
                .perform(get("/api/v1/units/unit-1/stages/s1-meet-alex"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(at + ".type").value("venn"))
                .andExpect(jsonPath(at + ".items.length()").value(4))
                .andExpect(jsonPath(at + ".items[0].swipeItemKey").value("coffee"))
                .andExpect(jsonPath(at + ".items[0].sentences.both").value("We both like coffee."))
                .andExpect(jsonPath(at + ".items[0].alexLikes").doesNotExist())
                .andExpect(jsonPath(at + ".items[0].justification").doesNotExist());
    }

    private static JsonNode vennFixture() throws Exception {
        try (var in =
                ContentPublicationIT.class.getResourceAsStream(
                        "/content-fixtures/activities/venn-activity-full.json")) {
            return JsonMapper.builder().build().readTree(in);
        }
    }

    private static JsonNode buildFixture() throws Exception {
        try (var in =
                ContentPublicationIT.class.getResourceAsStream(
                        "/content-fixtures/activities/build-activity-full.json")) {
            return JsonMapper.builder().build().readTree(in);
        }
    }

    @Test
    void theUnitKeyOfThePathMustMatchTheBundle() throws Exception {
        publish("/api/v1/admin/content/units/unit-9/versions", validBundle())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNIT_KEY_MISMATCH"));
        publish("/api/v1/admin/content/units/Unit_9/versions", validBundle())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ID"));
        assertThat(versions()).isZero();
    }

    @Test
    void withoutTokenOrWithAWrongTokenIs401() throws Exception {
        this.mvc
                .perform(
                        post(UNIT)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validBundle().toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
        this.mvc
                .perform(
                        post(UNIT)
                                .header("Authorization", "Bearer " + TOKEN + "0")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validBundle().toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        this.mvc
                .perform(get(UNIT + "/sha256:" + "0".repeat(64)))
                .andExpect(status().isUnauthorized());
        assertThat(versions()).isZero();
    }

    @Test
    void versionMetadataIs200Or404() throws Exception {
        String id = json(publish(UNIT, validBundle())).at("/data/versionId").asString();
        this.mvc
                .perform(get(UNIT + "/" + id).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionId").value(id))
                .andExpect(jsonPath("$.data.unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data.published").value(true))
                .andExpect(jsonPath("$.data.canonicalJson").doesNotExist());
        this.mvc
                .perform(
                        get(UNIT + "/sha256:" + "0".repeat(64))
                                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("UNIT_VERSION_NOT_FOUND"));
        this.mvc
                .perform(
                        get("/api/v1/admin/content/units/unit-2/versions/" + id)
                                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());
        this.mvc
                .perform(get(UNIT + "/md5:abc").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ID"));
    }

    // --- rotas do aluno ---

    @Test
    void comingSoonUnitIsListedAfterTheFirstByOrder() throws Exception {
        publish("/api/v1/admin/content/units/unit-2/versions", comingSoon("unit-2", 2))
                .andExpect(status().isCreated());
        publish(UNIT, validBundle()).andExpect(status().isCreated());

        this.mvc
                .perform(get("/api/v1/units"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].unitKey").value("unit-1"))
                .andExpect(jsonPath("$.data[0].order").value(1))
                .andExpect(jsonPath("$.data[1].unitKey").value("unit-2"))
                .andExpect(jsonPath("$.data[1].comingSoon").value(true));
        this.mvc
                .perform(get("/api/v1/units/unit-2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.comingSoon").value(true))
                .andExpect(jsonPath("$.data.stages").isEmpty());
    }

    @Test
    void unitDetailHasTheStagesAndUsefulExpressions() throws Exception {
        publish(UNIT, validBundle());
        this.mvc
                .perform(get("/api/v1/units/unit-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Unit 1: Hello!"))
                .andExpect(jsonPath("$.data.stages[0].stageKey").value("s1-meet-alex"))
                .andExpect(jsonPath("$.data.stages[0].title").value("Meet Alex"))
                .andExpect(jsonPath("$.data.stages[0].activityCount").value(10))
                .andExpect(jsonPath("$.data.stages[1].stageKey").value("s2-where-from"))
                .andExpect(
                        jsonPath("$.data.usefulExpressions[0].expressionKey")
                                .value("nice-to-meet-you"))
                .andExpect(jsonPath("$.data.usefulExpressions[1].examples[0]").exists());
    }

    @Test
    void onlyTheFirstStageIsOpenToVisitors() throws Exception {
        String id = json(publish(UNIT, validBundle())).at("/data/versionId").asString();
        this.mvc
                .perform(get("/api/v1/units/unit-1/stages/s1-meet-alex"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionId").value(id))
                // História 1.20: a frase do fim do Estágio, crua como no conteúdo.
                .andExpect(
                        jsonPath("$.data.completion")
                                .value("Você já sabe se apresentar e cumprimentar, {name}."))
                .andExpect(jsonPath("$.data.activities[0].type").value("choice"))
                .andExpect(
                        jsonPath("$.data.activities[0].items[0].correctOptionKey").doesNotExist())
                .andExpect(jsonPath("$.data.activities[0].items[0].justification").doesNotExist())
                .andExpect(jsonPath("$.data.activities[1].type").value("dialogue"))
                .andExpect(jsonPath("$.data.activities[1].lines[1].ask").value("name"))
                // História 1.14: iguais ao conteúdo, com o [[...]] cru.
                .andExpect(jsonPath("$.data.activities[2].type").value("cards"))
                .andExpect(jsonPath("$.data.activities[2].blocks[0].emoji").value("👋"))
                .andExpect(
                        jsonPath("$.data.activities[2].blocks[0].items[1].text")
                                .value("[[Nice to meet you|nice-to-meet-you]], {name}!"))
                .andExpect(jsonPath("$.data.activities[2].blocks[1].emoji").doesNotExist())
                .andExpect(jsonPath("$.data.activities[3].type").value("expression"))
                .andExpect(jsonPath("$.data.activities[3].speaker").value("Alex"))
                .andExpect(
                        jsonPath("$.data.activities[3].sentence.they")
                                .value(
                                        "Hi, {name}! They are Alex. [[Nice to meet"
                                                + " you|nice-to-meet-you]]! They [[are"
                                                + " from|be-from]] **Canada**."))
                // História 1.15: a Fala, sem as alternativas.
                .andExpect(jsonPath("$.data.activities[4].type").value("speech"))
                .andExpect(jsonPath("$.data.activities[4].target").value("Hi Alex, I'm {name}."))
                .andExpect(jsonPath("$.data.activities[4].alternatives").doesNotExist())
                // História 1.16: o Associar, sem gabarito nem justificativa, com as respostas
                // na ordem do conteúdo e o {name} cru.
                .andExpect(jsonPath("$.data.activities[5].type").value("match"))
                .andExpect(
                        jsonPath("$.data.activities[5].items[0].correctResponseKey").doesNotExist())
                .andExpect(jsonPath("$.data.activities[5].items[0].justification").doesNotExist())
                .andExpect(jsonPath("$.data.activities[5].responses.length()").value(4))
                .andExpect(
                        jsonPath("$.data.activities[5].responses[0].text")
                                .value("Hi Alex! I'm {name}."))
                .andExpect(
                        jsonPath("$.data.activities[5].responses[3].responseKey").value("goodbye"))
                // História 1.17: as Lacunas, sem as respostas aceitas nem a justificativa.
                .andExpect(jsonPath("$.data.activities[6].type").value("gaps"))
                .andExpect(jsonPath("$.data.activities[6].mode").value("bank"))
                .andExpect(jsonPath("$.data.activities[6].bank.length()").value(3))
                .andExpect(jsonPath("$.data.activities[6].items[0].accepted").doesNotExist())
                .andExpect(jsonPath("$.data.activities[6].items[0].justification").doesNotExist())
                .andExpect(jsonPath("$.data.activities[7].mode").value("typed"))
                .andExpect(jsonPath("$.data.activities[7].bank").doesNotExist())
                .andExpect(jsonPath("$.data.activities[7].lines[0]").value("Hi Alex! ___ {name}."))
                // História 1.18: a Resposta Livre, sem a resposta-modelo nem o gabarito do Extra
                // Help.
                .andExpect(jsonPath("$.data.activities[8].type").value("free"))
                .andExpect(jsonPath("$.data.activities[8].modelAnswer").doesNotExist())
                .andExpect(jsonPath("$.data.activities[8].extraHelp.bank.length()").value(3))
                .andExpect(
                        jsonPath("$.data.activities[8].extraHelp.items[0].accepted").doesNotExist())
                .andExpect(
                        jsonPath("$.data.activities[8].extraHelp.items[0].justification")
                                .doesNotExist())
                // História 1.19: o Grammar Time, igual ao conteúdo, com o **negrito** cru.
                .andExpect(jsonPath("$.data.activities[9].type").value("grammar"))
                .andExpect(
                        jsonPath("$.data.activities[9].used[1].sentence.they")
                                .value("They **are** from Canada."))
                .andExpect(jsonPath("$.data.activities[9].rules.length()").value(3))
                .andExpect(jsonPath("$.data.activities[9].examples[1].text.she").exists())
                .andExpect(jsonPath("$.data.activities[9].xp").doesNotExist());
        this.mvc
                .perform(get("/api/v1/units/unit-1/stages/s2-where-from"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"fluveny\""));
    }

    @Test
    void aStageWithoutCompletionHasNoCompletionField() throws Exception {
        ObjectNode bundle = validBundle();
        ((ObjectNode) bundle.at("/stages/0")).remove("completion");
        publish(UNIT, bundle).andExpect(status().isCreated());
        this.mvc
                .perform(get("/api/v1/units/unit-1/stages/s1-meet-alex"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Meet Alex"))
                .andExpect(jsonPath("$.data.completion").doesNotExist());
    }

    @Test
    void theFirstStageOfAnotherUnitIsLocked() throws Exception {
        publish(UNIT, validBundle());
        ObjectNode second = validBundle();
        ((ObjectNode) second.get("unit")).put("unitKey", "unit-2").put("order", 2);
        // Chaves únicas na Unidade (AD-5); outra Unidade pode repetir, mas não a mesma.
        publish("/api/v1/admin/content/units/unit-2/versions", second)
                .andExpect(status().isCreated());
        this.mvc
                .perform(get("/api/v1/units/unit-2/stages/s1-meet-alex"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unpublishedUnitsAreHidden() throws Exception {
        publish(
                        "/api/v1/admin/content/units/unit-2/versions?publish=false",
                        comingSoon("unit-2", 2))
                .andExpect(status().isCreated());
        this.mvc.perform(get("/api/v1/units")).andExpect(jsonPath("$.data").isEmpty());
        this.mvc
                .perform(get("/api/v1/units/unit-2"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("UNIT_NOT_FOUND"));
        this.mvc.perform(get("/api/v1/units/unit-2/stages/s1")).andExpect(status().isNotFound());
    }

    @Test
    void invalidAndUnknownKeys() throws Exception {
        publish(UNIT, validBundle());
        this.mvc
                .perform(get("/api/v1/units/Unit_1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ID"));
        this.mvc
                .perform(get("/api/v1/units/unit-1/stages/S1!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ID"));
        this.mvc
                .perform(get("/api/v1/units/unit-1/stages/s9-none"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STAGE_NOT_FOUND"));
    }

    /**
     * Uma Unidade com todas as Atividades da fixture (cheias de segredo) no Estágio liberado:
     * nenhuma resposta das rotas públicas de {@code content} leva uma propriedade {@code
     * x-fluveny-secret}.
     */
    @Test
    void noPublicContentResponseHasASecretProperty() throws Exception {
        ObjectNode bundle = validBundle();
        ArrayNode stages = (ArrayNode) bundle.get("stages");
        ArrayNode first = (ArrayNode) stages.get(0).get("activities");
        for (int i = 1; i < stages.size(); i++) {
            stages.get(i).get("activities").forEach(first::add);
        }
        while (stages.size() > 1) {
            stages.remove(1);
        }
        ((ObjectNode) bundle.get("unit")).putArray("stages").add("s1-meet-alex");
        publish(UNIT, bundle).andExpect(status().isCreated());

        Set<String> secrets = StudentRoutesOpenApiTest.secretNames();
        assertThat(secrets).isNotEmpty();
        Set<String> scanned = new TreeSet<>();
        for (String path :
                List.of(
                        "/api/v1/units",
                        "/api/v1/units/unit-1",
                        "/api/v1/units/unit-1/stages/s1-meet-alex")) {
            JsonNode body = json(this.mvc.perform(get(path)).andExpect(status().isOk()));
            scanned.addAll(keys(body, new TreeSet<>()));
            assertThat(keys(body, new TreeSet<>())).as(path).doesNotContainAnyElementsOf(secrets);
        }
        assertThat(scanned).contains("activities", "items", "options", "mediaKey");
        JsonNode stage = json(this.mvc.perform(get("/api/v1/units/unit-1/stages/s1-meet-alex")));
        assertThat(stage.at("/data/activities").size()).isEqualTo(11);
    }

    static Set<String> keys(JsonNode node, Set<String> keys) {
        if (node.isObject()) {
            for (var property : node.properties()) {
                keys.add(property.getKey());
                keys(property.getValue(), keys);
            }
        } else if (node.isArray()) {
            node.forEach(element -> keys(element, keys));
        }
        return keys;
    }

    /**
     * Os Tipos {@code choice}, {@code dialogue}, {@code cards}, {@code expression}, {@code speech},
     * {@code match}, {@code gaps}, {@code free} e {@code grammar} com o {@code sinceAppVersion} que
     * cada teste quiser. Vêm antes do source real do {@code learning} (0.1.0, acima do mínimo 0.0.0
     * do teste): na publicação, o primeiro source vence. Com {@code DIALOGUE_SINCE}, {@code
     * EXPRESSIONS_SINCE}, {@code SPEECH_SINCE}, {@code MATCH_SINCE}, {@code GAPS_SINCE}, {@code
     * FREE_SINCE} ou {@code GRAMMAR_SINCE} nulo, o Tipo fica de fora e vale o source real.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Types {

        static final AtomicReference<String> SINCE = new AtomicReference<>("0.0.0");

        static final AtomicReference<String> DIALOGUE_SINCE = new AtomicReference<>("0.0.0");

        /** O dos Cartões de expressões e da Expressão Útil destacada (história 1.14). */
        static final AtomicReference<String> EXPRESSIONS_SINCE = new AtomicReference<>("0.0.0");

        /** O da Fala (história 1.15). */
        static final AtomicReference<String> SPEECH_SINCE = new AtomicReference<>("0.0.0");

        /** O do Associar (história 1.16). */
        static final AtomicReference<String> MATCH_SINCE = new AtomicReference<>("0.0.0");

        /** O das Lacunas (história 1.17). */
        static final AtomicReference<String> GAPS_SINCE = new AtomicReference<>("0.0.0");

        /** O da Resposta Livre (história 1.18). */
        static final AtomicReference<String> FREE_SINCE = new AtomicReference<>("0.0.0");

        /** O do Grammar Time (história 1.19). */
        static final AtomicReference<String> GRAMMAR_SINCE = new AtomicReference<>("0.0.0");

        /**
         * O do Build a Sentence (história 3.5); nulo vale o source real (tag v0.3.0, acima do
         * mínimo).
         */
        static final AtomicReference<String> BUILD_SINCE = new AtomicReference<>(null);

        /** O do Swipe (história 3.4); nulo vale o source real (tag v0.3.0, acima do mínimo). */
        static final AtomicReference<String> SWIPE_SINCE = new AtomicReference<>(null);

        /**
         * O do Diagrama de Venn (história 3.11); nulo vale o source real (tag v0.3.0, acima do
         * mínimo).
         */
        static final AtomicReference<String> VENN_SINCE = new AtomicReference<>(null);

        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE)
        ActivityTypeSource testTypes() {
            return () -> {
                List<ActivityTypeSupport> types = new ArrayList<>();
                types.add(new ActivityTypeSupport("choice", SINCE.get()));
                // História 3.1: as variantes sem tag do App, independentes do valor de produção.
                types.add(new ActivityTypeSupport("choice:truefalse", null));
                types.add(new ActivityTypeSupport("choice:guesswho", null));
                if (DIALOGUE_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("dialogue", DIALOGUE_SINCE.get()));
                }
                if (EXPRESSIONS_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("cards", EXPRESSIONS_SINCE.get()));
                    types.add(new ActivityTypeSupport("expression", EXPRESSIONS_SINCE.get()));
                }
                if (SPEECH_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("speech", SPEECH_SINCE.get()));
                }
                if (MATCH_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("match", MATCH_SINCE.get()));
                }
                if (GAPS_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("gaps", GAPS_SINCE.get()));
                }
                if (FREE_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("free", FREE_SINCE.get()));
                }
                if (GRAMMAR_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("grammar", GRAMMAR_SINCE.get()));
                }
                if (BUILD_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("build", BUILD_SINCE.get()));
                }
                if (SWIPE_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("swipe", SWIPE_SINCE.get()));
                }
                if (VENN_SINCE.get() != null) {
                    types.add(new ActivityTypeSupport("venn", VENN_SINCE.get()));
                }
                return types;
            };
        }
    }
}
