package com.fluveny.fluveny_backend.content.web;

import com.fluveny.fluveny_backend.content.draft.DraftImages;
import com.fluveny.fluveny_backend.content.draft.DraftKeys;
import com.fluveny.fluveny_backend.content.draft.DraftViews;
import com.fluveny.fluveny_backend.content.draft.UnitDrafts;
import com.fluveny.fluveny_backend.platform.security.RequiresRole;
import com.fluveny.fluveny_backend.platform.security.Role;
import com.fluveny.fluveny_backend.platform.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;

/**
 * O rascunho de Unidade do editor de conteúdo (AD-4, histórias 8.1 a 8.4): só a equipe, Criador de
 * Conteúdo e Administrador (que herda). As respostas trazem os campos {@code x-fluveny-secret}, por
 * isso a rota fica em {@code /api/v1/admin/}. Só liga com {@code FLUVENY_CONTENT_DRAFTS=true}.
 */
@RestController
@Tag(name = "content-drafts")
@RequiresRole(Role.CONTENT_CREATOR)
@RequestMapping("/api/v1/admin/content/drafts")
class DraftController {

    /** O que vale para toda rota. */
    private static final String ACCESS =
            " Só CONTENT_CREATOR e ADMIN: sem sessão, 401; Aluno, 403. Com o editor desligado"
                    + " (produção), 404 DRAFTS_DISABLED.";

    /**
     * O tamanho máximo do título e da frase de conclusão. O {@code text.schema.json} não tem {@code
     * maxLength}; 200 é o mesmo teto do {@code criteria} do Badge.
     */
    static final int TEXT_MAX = 200;

    /** O que vale para toda rota que grava. */
    private static final String WRITE =
            " Nada é publicado; problems traz as pendências do rascunho inteiro. Corpo fora do"
                    + " formato, título vazio ou texto com mais de 200 caracteres: 400"
                    + " VALIDATION_FAILED. Com a sessão do navegador"
                    + " (cookie), exige X-Fluveny-Client.";

    private final UnitDrafts drafts;

    private final DraftImages images;

    DraftController(UnitDrafts drafts, DraftImages images) {
        this.drafts = drafts;
        this.images = images;
    }

    @Operation(
            operationId = "listUnitDrafts",
            description =
                    "As Unidades com rascunho, pela order, cada uma com o unit.json e a revisão."
                            + ACCESS)
    @GetMapping
    ApiResponse<List<DraftViews.Summary>> list() {
        return ApiResponse.of(this.drafts.list());
    }

    @Operation(
            operationId = "getUnitDraft",
            description =
                    "O rascunho inteiro: a Unidade, os Estágios na ordem de unit.stages e as"
                            + " Atividades na ordem de cada Estágio, cada parte com revision,"
                            + " updatedBy e updatedAt; a mídia referenciada; e as pendências de"
                            + " validação (problems), as mesmas da publicação. Unidade sem"
                            + " rascunho: 404 DRAFT_NOT_FOUND. Chave fora do formato: 400"
                            + " INVALID_ID."
                            + ACCESS)
    @GetMapping("/{unitKey}")
    ApiResponse<DraftViews.Draft> draft(@PathVariable String unitKey) {
        return ApiResponse.of(this.drafts.draft(unitKey));
    }

    @Operation(
            operationId = "saveActivityDraft",
            description =
                    "Grava a Atividade se revision é a gravada; a revisão sobe 1 e o autor é o da"
                            + " sessão. Conteúdo incompleto é gravado, e problems traz as"
                            + " pendências do rascunho inteiro. Nada é publicado. Revisão velha:"
                            + " 409 DRAFT_CONFLICT, com a Atividade atual em current. activityKey"
                            + " diferente do caminho: 422 ACTIVITY_KEY_MISMATCH; type diferente"
                            + " do gravado: 422 ACTIVITY_TYPE_CHANGED. Atividade inexistente: 404"
                            + " ACTIVITY_NOT_FOUND; Unidade sem rascunho: 404 DRAFT_NOT_FOUND."
                            + " Corpo fora do formato: 400 VALIDATION_FAILED. Com a sessão do"
                            + " navegador (cookie), exige X-Fluveny-Client."
                            + ACCESS)
    @PutMapping("/{unitKey}/activities/{activityKey}")
    ApiResponse<DraftViews.ActivitySaved> saveActivity(
            @PathVariable String unitKey,
            @PathVariable String activityKey,
            @Valid @RequestBody ActivityWrite body) {
        return ApiResponse.of(
                this.drafts.saveActivity(unitKey, activityKey, body.revision(), body.activity()));
    }

    @Operation(
            operationId = "createUnitDraft",
            description =
                    "Cria a Unidade vazia (stages e usefulExpressions vazios, sem mídia, revisão 1),"
                            + " com o unitKey gerado pelo servidor do título (slug + sufixo"
                            + " curto, nunca reaproveitado). Outra Unidade com a mesma order: 409"
                            + " UNIT_ORDER_TAKEN."
                            + WRITE
                            + ACCESS)
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<DraftViews.Draft> createUnit(@Valid @RequestBody UnitCreate body) {
        return ApiResponse.of(this.drafts.createUnit(body.title(), body.order()));
    }

    @Operation(
            operationId = "saveUnitDraft",
            description =
                    "Troca o título e a order da Unidade se revision é a da Unidade; a revisão"
                            + " sobe 1 e o unitKey não muda. Revisão velha: 409 DRAFT_CONFLICT,"
                            + " com a Unidade atual em current. Outra Unidade com a mesma order:"
                            + " 409 UNIT_ORDER_TAKEN. Unidade sem rascunho: 404 DRAFT_NOT_FOUND."
                            + WRITE
                            + ACCESS)
    @PutMapping("/{unitKey}/unit")
    ApiResponse<DraftViews.Draft> saveUnit(
            @PathVariable String unitKey, @Valid @RequestBody UnitWrite body) {
        return ApiResponse.of(
                this.drafts.updateUnit(unitKey, body.revision(), body.title(), body.order()));
    }

    @Operation(
            operationId = "saveUnitContentDraft",
            description =
                    "Grava as Expressões Úteis (usefulExpressions) e o catálogo de Badges (badges),"
                            + " as duas listas inteiras, da Unidade se revision é a da Unidade;"
                            + " a revisão sobe 1, e título, order, stages e schemaVersion não"
                            + " mudam. Como na Atividade, conteúdo fora do JSON Schema é gravado e"
                            + " volta em problems (regra de Badge desconhecida, campo faltando,"
                            + " stageKey fora de stages, dois Badges UNIT_COMPLETED, badgeKey ou"
                            + " expressionKey repetido, badgeKey de outra Unidade, arte fora do"
                            + " catálogo ou que não é imagem, marcação [[texto|expressionKey]] de"
                            + " uma Expressão que saiu). Revisão velha:"
                            + " 409 DRAFT_CONFLICT, com a Unidade atual em current. Unidade sem"
                            + " rascunho: 404 DRAFT_NOT_FOUND. Nada é publicado. Sem revision, sem"
                            + " uma das listas, ou lista nula ou que não é lista: 400"
                            + " VALIDATION_FAILED. Com a sessão do navegador (cookie), exige"
                            + " X-Fluveny-Client."
                            + ACCESS)
    @PutMapping("/{unitKey}/unit-content")
    ApiResponse<DraftViews.UnitContentSaved> saveUnitContent(
            @PathVariable String unitKey, @Valid @RequestBody UnitContentWrite body) {
        return ApiResponse.of(
                this.drafts.updateUnitContent(
                        unitKey, body.revision(), body.usefulExpressions(), body.badges()));
    }

    @Operation(
            operationId = "addStageDraft",
            description =
                    "Cria o Estágio vazio (activities vazio, que aparece em problems) no fim de"
                            + " unit.stages, com o stageKey gerado pelo servidor do título (slug"
                            + " + sufixo curto; nunca uma chave do rascunho ou de uma versão da"
                            + " Unidade). Não pede a revisão da Unidade; ela sobe 1 e volta em"
                            + " unitRevision. Unidade sem rascunho: 404 DRAFT_NOT_FOUND."
                            + WRITE
                            + ACCESS)
    @PostMapping("/{unitKey}/stages")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<DraftViews.StageSaved> createStage(
            @PathVariable String unitKey, @Valid @RequestBody StageCreate body) {
        return ApiResponse.of(this.drafts.createStage(unitKey, body.title(), body.completion()));
    }

    @Operation(
            operationId = "saveStageDraft",
            description =
                    "Troca o título e a frase de conclusão (completion; ausente mantém a gravada,"
                            + " vazia tira a frase) do Estágio se revision é a do Estágio; a revisão sobe 1,"
                            + " stageKey e Atividades não mudam. Revisão velha: 409"
                            + " DRAFT_CONFLICT, com o Estágio atual em current. Estágio"
                            + " inexistente: 404 STAGE_NOT_FOUND."
                            + WRITE
                            + ACCESS)
    @PutMapping("/{unitKey}/stages/{stageKey}")
    ApiResponse<DraftViews.StageSaved> saveStage(
            @PathVariable String unitKey,
            @PathVariable String stageKey,
            @Valid @RequestBody StageWrite body) {
        return ApiResponse.of(
                this.drafts.updateStage(
                        unitKey, stageKey, body.revision(), body.title(), body.completion()));
    }

    @Operation(
            operationId = "reorderStageDrafts",
            description =
                    "Troca a ordem de unit.stages se revision é a da Unidade; a revisão sobe 1. A"
                            + " lista precisa ser uma permutação exata dos Estágios: senão, 422"
                            + " STAGE_ORDER_MISMATCH. Revisão velha: 409 DRAFT_CONFLICT, com a"
                            + " Unidade atual em current. Unidade sem rascunho: 404"
                            + " DRAFT_NOT_FOUND. Nada é publicado; problems traz as pendências do"
                            + " rascunho inteiro. Corpo fora do formato (sem revision ou sem"
                            + " stages): 400 VALIDATION_FAILED. Com a sessão do navegador"
                            + " (cookie), exige X-Fluveny-Client."
                            + ACCESS)
    @PutMapping("/{unitKey}/stage-order")
    ApiResponse<DraftViews.Draft> reorderStages(
            @PathVariable String unitKey, @Valid @RequestBody StageOrderWrite body) {
        return ApiResponse.of(this.drafts.reorderStages(unitKey, body.revision(), body.stages()));
    }

    @Operation(
            operationId = "removeStageDraft",
            description =
                    "Remove o Estágio, se revision é a do Estágio, com as Atividades dele, e o"
                            + " tira de unit.stages, numa transação; a revisão da Unidade sobe 1."
                            + " removedActivities diz quantas Atividades saíram. Revisão velha:"
                            + " 409 DRAFT_CONFLICT, com o Estágio atual em current, e nada é"
                            + " removido. Estágio inexistente: 404 STAGE_NOT_FOUND. Sem revision:"
                            + " 400 VALIDATION_FAILED. Nada é publicado; problems traz as"
                            + " pendências do rascunho inteiro. Com a sessão do navegador"
                            + " (cookie), exige X-Fluveny-Client."
                            + ACCESS)
    @DeleteMapping("/{unitKey}/stages/{stageKey}")
    ApiResponse<DraftViews.StageRemoved> removeStage(
            @PathVariable String unitKey,
            @PathVariable String stageKey,
            @RequestParam long revision) {
        return ApiResponse.of(this.drafts.removeStage(unitKey, stageKey, revision));
    }

    @Operation(
            operationId = "addActivityDraft",
            description =
                    "Cria a Atividade vazia ({type, activityKey}, revisão 1) no fim de"
                            + " stage.activities, com o activityKey gerado pelo servidor do Tipo"
                            + " (slug + sufixo curto; nunca uma chave do rascunho ou de uma versão"
                            + " da Unidade). As pendências do Tipo (campos obrigatórios) vêm em"
                            + " problems. Não pede a revisão do Estágio; ela sobe 1 e volta em"
                            + " stageRevision; se o Estágio muda em todas as tentativas, 409"
                            + " DRAFT_CONFLICT sem current. Só Tipos de GET /api/v1/meta que a"
                            + " publicação deste ambiente aceita (sinceAppVersion preenchido e até"
                            + " a versão mínima do App; variante como choice:truefalse não é"
                            + " Tipo); senão, 422 UNSUPPORTED_ACTIVITY_TYPE. Estágio inexistente: 404"
                            + " STAGE_NOT_FOUND; Unidade sem rascunho: 404 DRAFT_NOT_FOUND. Nada é"
                            + " publicado. Corpo sem type: 400 VALIDATION_FAILED. Com a sessão do"
                            + " navegador (cookie), exige X-Fluveny-Client."
                            + ACCESS)
    @PostMapping("/{unitKey}/stages/{stageKey}/activities")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<DraftViews.ActivityCreated> createActivity(
            @PathVariable String unitKey,
            @PathVariable String stageKey,
            @Valid @RequestBody ActivityCreate body) {
        return ApiResponse.of(this.drafts.createActivity(unitKey, stageKey, body.type()));
    }

    @Operation(
            operationId = "reorderActivityDrafts",
            description =
                    "Troca a ordem de stage.activities se revision é a do Estágio; a revisão sobe"
                            + " 1 e as chaves não mudam. A lista precisa ser uma permutação exata"
                            + " das Atividades do Estágio: senão, 422 ACTIVITY_ORDER_MISMATCH."
                            + " Revisão velha: 409 DRAFT_CONFLICT, com o Estágio atual em"
                            + " current. Estágio inexistente: 404 STAGE_NOT_FOUND. Nada é"
                            + " publicado; problems traz as pendências do rascunho inteiro. Corpo"
                            + " fora do formato (sem revision ou sem activities): 400"
                            + " VALIDATION_FAILED. Com a sessão do navegador (cookie), exige"
                            + " X-Fluveny-Client."
                            + ACCESS)
    @PutMapping("/{unitKey}/stages/{stageKey}/activity-order")
    ApiResponse<DraftViews.StageSaved> reorderActivities(
            @PathVariable String unitKey,
            @PathVariable String stageKey,
            @Valid @RequestBody ActivityOrderWrite body) {
        return ApiResponse.of(
                this.drafts.reorderActivities(
                        unitKey, stageKey, body.revision(), body.activities()));
    }

    @Operation(
            operationId = "removeActivityDraft",
            description =
                    "Remove a Atividade, se revision é a da Atividade, e a tira de"
                            + " stage.activities, numa transação; a revisão do Estágio sobe 1 e"
                            + " volta em stageRevision. Progresso e XP já ganhos pelos alunos não"
                            + " mudam. Revisão velha: 409 DRAFT_CONFLICT, com a Atividade atual em"
                            + " current, e nada é removido; se o Estágio muda em todas as"
                            + " tentativas, 409 DRAFT_CONFLICT sem current. Atividade inexistente"
                            + " ou fora do"
                            + " Estágio: 404 ACTIVITY_NOT_FOUND; Estágio inexistente: 404"
                            + " STAGE_NOT_FOUND. Sem revision: 400 VALIDATION_FAILED. Nada é"
                            + " publicado; problems traz as pendências do rascunho inteiro. Com a"
                            + " sessão do navegador (cookie), exige X-Fluveny-Client."
                            + ACCESS)
    @DeleteMapping("/{unitKey}/stages/{stageKey}/activities/{activityKey}")
    ApiResponse<DraftViews.ActivityRemoved> removeActivity(
            @PathVariable String unitKey,
            @PathVariable String stageKey,
            @PathVariable String activityKey,
            @RequestParam long revision) {
        return ApiResponse.of(this.drafts.removeActivity(unitKey, stageKey, activityKey, revision));
    }

    @Operation(
            operationId = "newDraftKey",
            description =
                    "count chaves novas (de 1 a 10; ausente, 1) <prefix>-<sufixo>, distintas entre"
                            + " si, para acrescentar itens a uma Atividade (itemKey, optionKey,"
                            + " wordKey…): fora de avoid (até 200 chaves que o Painel ainda não"
                            + " gravou), de toda chave do rascunho, inclusive as de item dentro"
                            + " das Atividades, e de todas as versões da Unidade, e nunca"
                            + " reaproveitadas (AD-5). Não grava nem reserva nada: o Painel põe as"
                            + " chaves nos itens e grava a Atividade; até lá, manda as não gravadas"
                            + " em avoid. key é a primeira de keys. Prefixo fora do kebab-case ou"
                            + " com mais de 24 caracteres, count fora da faixa ou avoid com mais de"
                            + " 200: 400 VALIDATION_FAILED. Chave fora do formato: 400 INVALID_ID."
                            + " Unidade sem rascunho: 404 DRAFT_NOT_FOUND. Sem sufixo livre em 5"
                            + " tentativas: 500. Com a sessão do navegador (cookie), exige"
                            + " X-Fluveny-Client."
                            + ACCESS)
    @PostMapping("/{unitKey}/keys")
    ApiResponse<DraftViews.NewKey> newKey(
            @PathVariable String unitKey, @Valid @RequestBody KeyCreate body) {
        return ApiResponse.of(
                this.drafts.newKeys(unitKey, body.prefix(), body.count(), body.avoid()));
    }

    @Operation(
            operationId = "uploadDraftImage",
            description =
                    "Envia uma imagem nova (história 8.6), em multipart: file, alt (texto"
                            + " alternativo padrão, em inglês, de 1 a 200 caracteres), prefix"
                            + " (opcional, o começo do mediaKey em kebab-case; ausente, image) e"
                            + " revision (a revisão lida da Unidade). O arquivo é validado pelo"
                            + " conteúdo, não pela extensão nem pelo Content-Type: PNG, JPEG ou"
                            + " WebP, até 1 MiB, cada lado de 64 a 2048 px. Grava no bucket com"
                            + " cache imutável, gera o mediaKey e acrescenta {kind: image, source:"
                            + " remote, url, alt} ao catálogo do rascunho; a revisão da Unidade"
                            + " sobe 1. Nada é apagado nem sobrescrito no bucket. Outro formato:"
                            + " 422 MEDIA_TYPE_UNSUPPORTED; mais de 1 MiB: 422 MEDIA_TOO_LARGE;"
                            + " lado fora da faixa: 422 MEDIA_DIMENSIONS; alt vazio ou longo,"
                            + " prefix inválido ou sem file ou revision: 400 VALIDATION_FAILED."
                            + " Sem bucket configurado: 503 MEDIA_STORAGE_DISABLED. Revisão velha:"
                            + " 409 DRAFT_CONFLICT, com a Unidade atual em current (um objeto já"
                            + " enviado fica órfão no bucket). Unidade sem rascunho: 404"
                            + " DRAFT_NOT_FOUND. Com a sessão do navegador (cookie), exige"
                            + " X-Fluveny-Client."
                            + ACCESS,
            requestBody =
                    @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = true,
                            content =
                                    @Content(
                                            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                                            schema = @Schema(implementation = ImageUpload.class))))
    @PostMapping(path = "/{unitKey}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<DraftViews.MediaUploaded> uploadImage(
            @PathVariable String unitKey,
            @Parameter(hidden = true) @RequestPart("file") MultipartFile file,
            @Parameter(hidden = true) @RequestParam long revision,
            @Parameter(hidden = true) @RequestParam(required = false) String alt,
            @Parameter(hidden = true) @RequestParam(required = false) String prefix)
            throws IOException {
        return ApiResponse.of(this.images.upload(unitKey, revision, alt, prefix, file.getBytes()));
    }

    /**
     * O formulário multipart do envio de imagem, só para o contrato: a rota lê cada campo.
     *
     * @param file a imagem
     * @param revision a revisão lida da Unidade
     * @param alt o texto alternativo padrão, em inglês
     * @param prefix o começo do {@code mediaKey}
     */
    @Schema(name = "DraftImageUpload")
    record ImageUpload(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            type = "string",
                            format = "binary",
                            description = "PNG, JPEG ou WebP, até 1 MiB, lados de 64 a 2048 px.")
                    String file,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description = "A revisão lida da Unidade.")
                    long revision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            minLength = 1,
                            maxLength = DraftImages.ALT_MAX,
                            description =
                                    "O texto alternativo padrão, em inglês; o conteúdo continua"
                                            + " com o próprio alt onde usa a imagem.")
                    String alt,
            @Schema(
                            maxLength = DraftKeys.SLUG_MAX,
                            pattern = DraftKeys.KEY_PREFIX,
                            description = "O começo do mediaKey, em kebab-case; ausente, image.")
                    String prefix) {}

    /**
     * @param prefix o começo da chave, em kebab-case (ex. {@code item}, {@code option})
     * @param count quantas chaves, de 1 a 10; ausente, 1
     * @param avoid as chaves que o Painel ainda não gravou, até 200
     */
    @Schema(name = "DraftKeyCreate")
    record KeyCreate(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            maxLength = DraftKeys.SLUG_MAX,
                            pattern = DraftKeys.KEY_PREFIX,
                            description = "O começo da chave, em kebab-case (ex. item, option).")
                    @NotNull
                    @Size(max = DraftKeys.SLUG_MAX)
                    @Pattern(regexp = DraftKeys.KEY_PREFIX)
                    String prefix,
            @Schema(
                            minimum = "1",
                            maximum = "10",
                            description = "Quantas chaves, de 1 a 10; ausente, 1.")
                    @Min(1)
                    @Max(DraftKeys.MAX_COUNT)
                    Integer count,
            @ArraySchema(
                            maxItems = DraftKeys.MAX_AVOID,
                            arraySchema =
                                    @Schema(
                                            description =
                                                    "As chaves que o Painel já pôs em itens ainda"
                                                            + " não gravados; nenhuma chave nova"
                                                            + " sai daqui."))
                    @Size(max = DraftKeys.MAX_AVOID)
                    List<@NotNull String> avoid) {}

    /**
     * @param title o título da Unidade (inglês, o Aluno vê)
     * @param order a posição da Unidade no curso, única entre os rascunhos
     */
    @Schema(name = "UnitDraftCreate")
    record UnitCreate(
            @Schema(requiredMode = RequiredMode.REQUIRED, maxLength = TEXT_MAX)
                    @NotBlank
                    @Size(max = TEXT_MAX)
                    String title,
            @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "1") @NotNull @Min(1)
                    Integer order) {}

    /**
     * @param revision a revisão lida da Unidade
     * @param title o título novo
     * @param order a ordem nova
     */
    @Schema(name = "UnitDraftWrite")
    record UnitWrite(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Long revision,
            @Schema(requiredMode = RequiredMode.REQUIRED, maxLength = TEXT_MAX)
                    @NotBlank
                    @Size(max = TEXT_MAX)
                    String title,
            @Schema(requiredMode = RequiredMode.REQUIRED, minimum = "1") @NotNull @Min(1)
                    Integer order) {}

    /**
     * @param revision a revisão lida da Unidade
     * @param usefulExpressions a lista inteira de Expressões Úteis, no formato do JSON Schema
     * @param badges o catálogo inteiro de Badges
     */
    @Schema(name = "UnitContentDraftWrite")
    record UnitContentWrite(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Long revision,
            @ArraySchema(
                            arraySchema =
                                    @Schema(
                                            requiredMode = RequiredMode.REQUIRED,
                                            description =
                                                    "As Expressões Úteis da Unidade, cada uma"
                                                            + " {expressionKey, term, meaning,"
                                                            + " examples}, no formato do"
                                                            + " unit.schema.json."),
                            schema = @Schema(implementation = Object.class))
                    @NotNull
                    List<JsonNode> usefulExpressions,
            @ArraySchema(
                            arraySchema =
                                    @Schema(
                                            requiredMode = RequiredMode.REQUIRED,
                                            description =
                                                    "O catálogo de Badges da Unidade, cada um"
                                                            + " {badgeKey, name, mediaKey,"
                                                            + " criteria, rule}; [] esvazia."),
                            schema = @Schema(implementation = Object.class))
                    @NotNull
                    List<JsonNode> badges) {}

    /**
     * @param title o título do Estágio
     * @param completion a frase opcional do fim do Estágio
     */
    @Schema(name = "StageDraftCreate")
    record StageCreate(
            @Schema(requiredMode = RequiredMode.REQUIRED, maxLength = TEXT_MAX)
                    @NotBlank
                    @Size(max = TEXT_MAX)
                    String title,
            @Schema(
                            maxLength = TEXT_MAX,
                            description =
                                    "Opcional: a frase do que o aluno aprendeu, no fim do Estágio.")
                    @Size(max = TEXT_MAX)
                    String completion) {}

    /**
     * @param revision a revisão lida do Estágio
     * @param title o título novo
     * @param completion a frase nova; ausente mantém a gravada, vazia tira a frase
     */
    @Schema(name = "StageDraftWrite")
    record StageWrite(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Long revision,
            @Schema(requiredMode = RequiredMode.REQUIRED, maxLength = TEXT_MAX)
                    @NotBlank
                    @Size(max = TEXT_MAX)
                    String title,
            @Schema(
                            maxLength = TEXT_MAX,
                            description =
                                    "A frase do fim do Estágio; vazia ou ausente tira a frase.")
                    @Size(max = TEXT_MAX)
                    String completion) {}

    /**
     * @param revision a revisão lida da Unidade
     * @param stages os {@code stageKey} na ordem nova, todos os da Unidade
     */
    @Schema(name = "StageOrderWrite")
    record StageOrderWrite(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Long revision,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull List<String> stages) {}

    /**
     * @param type o Tipo da Atividade nova, um {@code type} de {@code GET /api/v1/meta}
     */
    @Schema(name = "ActivityDraftCreate")
    record ActivityCreate(
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            description =
                                    "O Tipo, como em GET /api/v1/meta (com sinceAppVersion, sem"
                                            + " variante).")
                    @NotBlank
                    String type) {}

    /**
     * @param revision a revisão lida do Estágio
     * @param activities os {@code activityKey} na ordem nova, todos os do Estágio
     */
    @Schema(name = "ActivityOrderWrite")
    record ActivityOrderWrite(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Long revision,
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull List<String> activities) {}

    /**
     * @param revision a revisão lida da Atividade
     * @param activity a Atividade inteira, com o mesmo {@code activityKey} e {@code type}
     */
    @Schema(name = "ActivityDraftWrite")
    record ActivityWrite(
            @Schema(requiredMode = RequiredMode.REQUIRED) @NotNull Long revision,
            @Schema(
                            requiredMode = RequiredMode.REQUIRED,
                            implementation = Object.class,
                            description = "A Atividade inteira, no formato do JSON Schema.")
                    @NotNull
                    JsonNode activity) {}
}
