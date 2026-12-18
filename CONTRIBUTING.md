# Contribuindo com a API do Fluveny

As decisões de arquitetura ficam no repositório de planejamento ([Fluveny/fluveny-planejamento](https://github.com/Fluveny/fluveny-planejamento)), e a gestão no [GitHub Projects](https://github.com/orgs/Fluveny/projects/12). Cada história do `epics.md` tem um card lá.

## Primeira vez

Precisa de [mise](https://mise.jdx.dev) (`brew install mise`) e do Docker ligado. Nada de JDK, Maven ou Mongo instalados à mão.

```bash
git clone https://github.com/Fluveny/fluveny-api.git && cd fluveny-api
mise trust && mise install   # JDK 25 e lefthook
mise run setup               # hooks do git
mise run up                  # API em http://localhost:8080, perfil local
```

Abra http://localhost:8080/swagger-ui/index.html. Se o `mise run up` falhar com "Container exited with code 1", o kernel do Docker está na faixa 6.19 a 7.0.13, em que o `mongo:8` não sobe (SERVER-121912): confira com `docker info --format '{{.KernelVersion}}'` e atualize o Docker Desktop.

O `.env.local` é opcional. Quando algum carregador criar usuários, copie o `.env.local.example` para `.env.local` e preencha a `LOCAL_SEED_PASSWORD`. O resto do ambiente local está no [README](README.md#ambiente-local).

## Publicar conteúdo

O formato e o fluxo estão no [README](README.md#publicação). Desde a virada (história 8.10), o repositório não é a fonte do conteúdo: Letras edita no Painel de homologação, gera a versão, aprova e publica, e a produção recebe a versão aprovada pelo workflow "Promover conteúdo". Na prática:

- **Local:** `mise run up` publica a Unit 1 e a Unit 2 congeladas em `src/test/resources/content-fixtures/` (só fixture de teste; mudar ali não chega a nenhum ambiente) e cria os rascunhos delas, e `GET /api/v1/units` já as lista. Para testar outra pasta de conteúdo, aponte `FLUVENY_CONTENT_DIR` para ela (com `units/` e `media.json`). Com a API no ar, `mise run seed` publica de novo (o mesmo conteúdo não cria versão nova) e `mise run reset` recomeça do zero. Unidade inválida aparece no log com os erros, e o `./mvnw test -Dtest=ContentUnitsTest` mostra o mesmo relatório. No local, a compatibilidade de Tipo com o `minAppVersion` não é conferida.
- **Homologação:** no Painel (área Conteúdo): editar, zerar as pendências, conferir na prévia, gerar a versão, aprovar (conta com a marca de Aprovador) e publicar.
- **Produção:** Actions → Promover conteúdo → Run workflow, com o `unitKey` e o `versionId` aprovado. O job abre o PR de registro em `content/releases/`; mescle à mão.
- **Importação única do repositório:** Actions → Importar rascunho, com o `unitKey`. Lê `content/units/` do commit anterior à virada e não sobrescreve rascunho existente.
- **Segredo de proxy:** no perfil `prod`, a API recusa com 403 quem não manda o `X-Fluveny-Proxy` (história 1.6). O `scripts/content-bundle.mjs` o envia quando `FLUVENY_PROXY_SECRET` está no ambiente, e os workflows o leem do secret de mesmo nome do Environment. Para conferir à mão contra a homologação, exporte as variáveis só na sessão do terminal (`read -rs FLUVENY_DEPLOY_TOKEN && export FLUVENY_DEPLOY_TOKEN`, idem para `FLUVENY_PROXY_SECRET`), nunca em arquivo.
- **Token de deploy:** um por ambiente. O token fica só no secret `FLUVENY_DEPLOY_TOKEN` do GitHub Environment (`homolog` ou `prod`), junto da variável `FLUVENY_API_URL`; a API recebe só o sha256, em `FLUVENY_DEPLOY_TOKEN_SHA256`. Para trocar, gere outro (`openssl rand -hex 32`), atualize os dois lados e nunca grave o token em arquivo.

## Fluxo: trunk-based com squash

- A `main` é o tronco e está sempre pronta para deploy. Nunca dê push direto nela.
- Cada história (ou parte dela) vira uma branch curta a partir da `main`, um PR e um squash na `main`. Rebaseie na `main` em vez de fazer merge dela na branch.
- O merge exige a CI verde e 1 aprovação humana (AD-2).
- Depois do merge, apague a branch, mude o status da história no `sprint-status.yaml` do planejamento e mova o card no Project.

### Nome das branches

`<tipo>/<história>-<resumo-curto>`, em minúsculas e kebab-case, com a história no formato da chave do `sprint-status.yaml` (`1-4`, não `1.4`):

| Tipo | Quando | Exemplo |
| --- | --- | --- |
| `feat` | funcionalidade de uma história | `feat/1-4-ambiente-local` |
| `fix` | correção de bug | `fix/2-3-sessao-expirada` |
| `chore` | build, CI, dependências, ferramentas | `chore/1-1-base-nova` |
| `docs` | só documentação | `docs/readme-ambiente-local` |
| `refactor` | mudança interna sem mudar comportamento | `refactor/platform-problems` |

Trabalho fora de uma história fica sem o número.

### Commits e título do PR

- O título do PR vira a mensagem do squash: `<tipo>: <o que muda> (história X.Y)`, em português, por exemplo `feat: ambiente local em um comando (história 1.4)`.
- Dentro da branch, os commits são livres. Formatação em massa vai num commit só de formatação, separado do resto.
- O lefthook formata os arquivos Java staged a cada commit. A CI roda `mise run check`, que falha se algum arquivo estiver fora do formato (`mise run format` corrige).

### Template de PR

O [`.github/pull_request_template.md`](.github/pull_request_template.md) já vem no corpo de todo PR. Preencha:

- **História:** a chave do `sprint-status.yaml` e o link do card.
- **O que muda:** duas ou três frases.
- **Critérios de aceite:** copiados do `epics.md`, com o estado de cada um e o que ficou de fora.
- **Como testar:** os passos para quem revisa.
- **Checklist:** CI verde, `bmad-code-review` num contexto novo, nada contra as AD-1 a AD-19, nenhum segredo, README atualizado.

## Antes de abrir o PR

```bash
mise run check
```

É exatamente o que a CI roda (NFR13). Se mudou rota ou DTO, gere o contrato de novo (`./mvnw -B -ntp test -Dtest=OpenApiContractTest -Dopenapi.write=true`) e commite junto; nunca edite o `openapi/openapi.json` à mão.
