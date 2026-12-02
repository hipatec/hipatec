# Validação local de funcionalidades — ambiente reconciliado em 26/11/2026

Escopo implementado: feed e interações persistidos no Firebase RTDB SDK; denúncias em fila JPA; criação/listagem de cursos e mentorias; perfil/configurações. Revisão e Git ficam com Hermes. Não executar estes comandos contra produção.

## Ambiente vigente para as suítes completas (bloco 1)

A revisão de 26/11 (`.hermes-local/revisao-claude-20261126/logs/java-env2.log` e adendo) executou 376 testes Java, com uma falha na fixture EventosLocalApplication e nenhum skip. A execução sem ambiente falhou também em integrações; não confundir os dois resultados. O emulador exigido por PostImagem/PostRespostas é **18924**, não 18900. EventosPostgres exige **PG 17.11 em 19838**, banco/usuário `hipatec037`; CredenciaisPostgres exige **PG 18.3**, banco `hipatec_test_N` ou `hipatec_attemptN`. Containers antigos não são pré-requisitos confiáveis.

Antes de criar serviços, conferir `ss -ltnp` e `docker ps -a`; recusar nomes/portas ocupados. Não parar processos alheios. Nunca usar API19011, emulador19012, prévia15017, CDP9222 ou banco ativo. A porta da API dos testes é aleatória (`server.port=0`). Somente dados sintéticos, sem `.env`, credenciais externas ou configuração principal.

Exemplo reproduzível a partir do repositório (nomes novos por tentativa; Docker e imagens já instaladas):

```sh
# No workspace /home/rosa/Documentos/hipatec. Criar uma pasta NOVA.
export HIPATEC_TEST_SCRATCH="$(mktemp -d "$HOME/.hermes/cache/scratch/hipatec-block1-XXXXXXXX")"
mkdir "$HIPATEC_TEST_SCRATCH/tmp"
export HIPATEC_FRONTEND_SOURCE="$PWD/hipatec-app"
export JAVA_HOME="$HOME/.sdkman/candidates/java/17.0.20.1-amzn"
export JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$HIPATEC_TEST_SCRATCH/tmp"
export FIREBASE_DATABASE_EMULATOR_HOST=127.0.0.1:18924
export HIPATEC_TEST_SMTP_PORT=18127
export HIPATEC_TEST_POSTGRES_HOST=127.0.0.1
export HIPATEC_TEST_POSTGRES_PORT=19839
export HIPATEC_TEST_POSTGRES_DATABASE=hipatec_test_261126
export HIPATEC_TEST_POSTGRES_JDBC_URL=jdbc:postgresql://127.0.0.1:19839/hipatec_test_261126
export HIPATEC_TEST_POSTGRES_USER=postgres
export HIPATEC_TEST_POSTGRES_PASSWORD=synthetic-block1
export HIPATEC_EVENTOS_TEST_JDBC=jdbc:postgresql://127.0.0.1:19838/hipatec037
```

Provisionar explicitamente PostgreSQL18.3 em loopback19839 com banco `hipatec_test_261126`, usuário postgres e trust **somente no container descartável**; PostgreSQL17.11 em loopback19838 com banco/usuário `hipatec037` e senha sintética `synthetic037`; Mailpit1.31.2 em loopback18127:1025. Usar `--pull=never`, nomes exclusivos, label de ownership e volumes descartáveis; não adotar containers pelo nome. Confirmar `pg_isready`, `current_database()` e `current_setting('server_version')` em ambos. Confirmar SMTP220 antes da suíte.

Em terminal próprio, iniciar o jar já instalado com JDK21 e `-Djava.io.tmpdir="$HIPATEC_TEST_SCRATCH/tmp"`, `--host 127.0.0.1 --port 18924`. Nesta máquina o jar fica em `~/.hermes/cache/scratch/hipatec-real-20261113-161513/emulators/firebase-database-emulator-v4.11.2.jar`. Não executar o comando legado `emulator` abaixo: ele fixa18900. Confirmar HTTP do namespace sintético e registrar PID/comando. Os testes usam namespaces `demo-hipatec-*`; nenhum provedor remoto.

```sh
cd hipatec/hipatec
# Focal, depois suite completa, sequencialmente com frontend:
bash gradlew --offline --no-daemon --max-workers=1 test --tests '*Capas*' --tests '*EventosLocalTests'
bash gradlew --offline --no-daemon --max-workers=1 build
```

Contabilizar `build/test-results/test/TEST-*.xml` (tests/failures/errors/skipped), copiando-os por tentativa antes de outra execução. `UP-TO-DATE` e exit0 não são uma nova execução: usar `--rerun-tasks` na completa se necessário. Variáveis ausentes podem provocar skips; eles devem aparecer no relatório. JDK17 executa Gradle/testes; JDK21 executa o emulador. `HIPATEC_TEST_SCRATCH` precisa estar sob `~/.hermes/cache/scratch`, e `HIPATEC_FRONTEND_SOURCE` deve apontar à raiz real do frontend.

### Instalação e upgrade das capas

O mecanismo continua sendo SQL manual, sem Flyway/Liquibase. A nova `database/migrations/20261126_catalogo_capas.sql` acrescenta `capa BYTEA` e `capa_revisao VARCHAR(255)` nullable em curso/mentoria. O mapping real usa `byte[]`, sem `@Lob`, com comprimento2097152; PostgreSQL usa BYTEA, H2 usa VARBINARY(2097152). Aplicar uma vez, em transação, somente após conferir schema e autorização do banco alvo. Não usar `IF NOT EXISTS` para esconder tipos incompatíveis. Reversão de aplicação conserva colunas/dados.

`CapasPostgresMigrationTests` parte de schema vazio exclusivo, aplica a fixture sintética `src/test/resources/integracao-real-legado.sql`, os SQL de `database/migrations` em ordem e **`hipatec/sql/vaga-autoria.sql`**. Esse último artefato já pertence ao repositório, mas está fora da pasta migrations; omiti-lo causa `Schema validation: missing column [autor_id] in table [vaga]`. Não depende de MIGRACAO.sql ou patches em `.hermes-local`. A fixture inicial é sintética, não baseline de produção.

Os cenários cobrem instalação do zero e upgrade de base anterior com registros preservados, seguidos de Hibernate `ddl-auto=validate`, upload PNG acima de1MiB, leitura byte a byte, revisão/versão, outro boot e nova sessão. O H2 também consome o novo SQL, adaptando somente BYTEA para VARBINARY(2097152). A API de teste inclui o parser multipart real. O teste PostgreSQL limpa apenas seu schema UUID criado na própria execução; a infraestrutura deve ser removida apenas após conferir label/ID do container ou PID/comando do processo criados pela tentativa.

### Frontend isolado

Rodar `ng lint`, `tsc -p tsconfig.app.json --noEmit`, build production com `--output-path` no scratch e Karma completo, sequencialmente ao backend. Não aumentar budgets. Para Karma, derivar `karma.conf.js` em arquivo temporário: launcher ChromeHeadless com `--remote-debugging-port=0`, `--no-sandbox`, perfil temporário criado pelo karma-chrome-launcher; hostname `localhost`, listenAddress `127.0.0.1` e porta livre. O hostname importa: AuthService normaliza a origem da API, e specs legados esperam localhost. Não apontar testes ao Chrome/CDP humano. Browser/QA integrado e aceite visual pertencem ao Hermes.

Resultados da execução do bloco1 e limitações estão registrados no relatório local `correcoes-reconciliadas-20261126/block1/block1-report.md`, com comandos e logs por tentativa; são evidência de testes locais, não homologação remota.

### Resultado local de 26/11 — bloco 1

- PASS: backend completo, `build --rerun-tasks`, 378 testes, zero failures/errors/skips nos XML; focal capas/EventosLocal, 15/15.
- PASS: frontend completo, 866/866 em duas ordens (seeds261126 e271126); focal, 89/89; production build, lint e TypeScript.
- PASS: migração PostgreSQL18.3 em schema vazio e upgrade sintético, Hibernate validate e upload/readback HTTP real de PNG1.441.619 bytes para curso e mentoria, incluindo novo boot/sessão.
- PASS: CSS mentorias minificado8.740 bytes; build sem warning9,5kB nem NG8107; budgets preservados.
- WARN: console da suíte frontend conserva erros Ionic de overlays/transições e NG0912 já presentes na revisão anterior; nenhum erro foi silenciado. Testes verdes não equivalem a console limpo.
- SKIP deliberado: QA visual/browser independente, reservado ao Hermes. Nenhuma candidata servida foi substituída.

As tentativas anteriores com falhas foram mantidas: a primeira completa backend falhou por senha de ambiente vazia exigida pelo harness; a segunda passou com valor sintético. A hidratação frontend exigiu corrigir o scheduler Stencil standalone no spec, usar prontidão real e teardown, sem sleeps arbitrários. Containers/PID/volumes próprios foram conferidos e removidos; portas18924/19838/19839/18127/18128 encerradas. Serviços reservados permanecem com os mesmos PIDs. Detalhes e falhas intermediárias no relatório do bloco.

## Ambiente e repetição históricos (13/11; não usar como configuração atual)

Use três terminais, todos no repositório backend. Não há sudo, Docker privilegiado nem leitura de `.env`. Pré-requisitos disponíveis nesta máquina: Docker, JDK17, JDK21 (emulador), Python3 e Node22. Dependências/SDK existentes e lockfiles preservados. O jar oficial RTDB4.11.2 foi obtido por firebase-tools instalado apenas no scratch; não é substituído por mock.

```sh
export HIPATEC_TEST_SCRATCH=/home/rosa/.hermes/cache/scratch/hipatec-real-20261113-161513
bash scripts/integracao-real-local.sh init
# Só iniciar emulator/api se suas portas ainda não estiverem ocupadas pela execução entregue.
bash scripts/integracao-real-local.sh emulator
bash scripts/integracao-real-local.sh api
# Em outro terminal, após API pronta:
bash scripts/integracao-real-local.sh test
bash scripts/integracao-real-local.sh http
```

Portas exclusivamente loopback: PostgreSQL18432 (`hipatec-real-pg-161513`, postgres18.3), RTDB18900 (namespace `demo-hipatec-real`), API18086, SMTP18125/Mailpit18126. Banco de testes usa contas sintéticas geradas em runtime e trust apenas no container local, sem senha registrada. Não serve de configuração de produção. Limite vigente de login:20 tentativas/IP por15min; uma rodada HTTP usa menos que isso. Repetições de UI+HTTP podem receber429: aguardar a janela ou reiniciar **somente a API isolada identificada no manifesto**, sem remover o limitador.

`init` agora recusa containers existentes; na criação nova aplica SQL apenas se não houver tabelas, incluindo `sql/vaga-autoria.sql`. Não adota infraestrutura de outra tentativa. A fixture `integracao-real-legado.sql` é um schema anterior **sintético**, não baseline inferido de Neon. Migrações SQL manuais:20261110, evento20261113, curso/mentoria, denúncia e evidência. São aditivas; conferir schema e aplicar uma única vez, em transação, no mecanismo manual vigente. Reversão da aplicação preserva tabelas/colunas/dados. Nenhuma migração foi aplicada remotamente.

## Frontend e navegador

No frontend, com a mesma variável de scratch:

```sh
npm run build
npm run lint
npx ng build --configuration development --output-path="$HIPATEC_TEST_SCRATCH/ui"
# O bundle de teste deve apontar para18086, sem alterar environments/fontes:
node scripts/prepare-real-local.cjs
CHROME_BIN=/usr/bin/google-chrome npm test -- --watch=false --browsers=ChromeHeadless --karma-config="$HIPATEC_TEST_SCRATCH/karma.cjs"
node scripts/serve-real-local.cjs
# Em outro terminal, apenas se não houver Chrome isolado já iniciado:
google-chrome --headless=new --no-sandbox --disable-gpu --remote-debugging-port=0 --user-data-dir="$HIPATEC_TEST_SCRATCH/chrome" about:blank
node scripts/test-real-social.cjs
node scripts/test-real-profile.cjs
```

Prévia: http://localhost:14286. Os scripts usam CDP no perfil **próprio** do scratch, jamais9222, e bloqueiam hosts externos. `test.png` é uma imagem sintética1px. Fixtures criadas via API real; somente aprovação de mentora e foto propositalmente quebrada usam SQL local identificado. Falha503 é injetada explicitamente. Matriz de ações, respostas e capturas: `browser-results.json` e `browser-extra-results.json` no scratch. Teclado é CDP desktop; não equivale a dispositivo físico/teclado virtual/leitor de tela.

## Contratos e limites

- Identidade de posts/comments/reposts/curso/mentoria vem da sessão, nunca do browser. CSRF nas mutações; dono para editar/excluir; MENTORA aprovada para criar conteúdos. GET de feed/perfis preserva a visibilidade pública já vigente; não declarar esses endpoints privados. Endpoints novos de conteúdo/denúncia exigem sessão.
- `requisicaoId` UUID estabiliza retries. Cursos/mentorias: lock JPA por perfil+unique dona/UUID; posts/comments: transação SDK. Edição exige `versao`; conflito409 preserva rascunho. Reposts locais legados são histórico identificado, não migração automática.
- RTDB: transações no nó existente `posts` tornam exclusão e interações atômicas; tombstone impede recriação por retry. Primeira mutação incorpora likes/comments/reposts legados e marca `interacoesMigradas`. **Interromper escritores antigos antes do rollout**, sem escrita simultânea no formato anterior. Ramos antigos são preservados, ignorados após migração; limpeza futura não faz parte desta entrega. Transação global é adequada ao volume do piloto, mas serializa escritores e lê o conjunto; sem benchmark de carga/múltiplas instâncias. Leituras do SDK podem refletir brevemente cache antes de propagação de uma escrita externa.
- `database/firebase.rules.json` nega acesso direto de clientes; testado no emulador, AdminSDK mantém acesso. Regras remotas não foram inspecionadas/deployadas: confirmar/aplicar por operação autorizada antes de expor a aplicação. Não confiar em autoria de localStorage.
- Upload nesta integração é **adapter de teste local**, com a validação real de PNG/JPEG/5MB/dimensões. Cloudinary remoto não foi acionado. Não há transação distribuída entre upload e RTDB/JPA: falha após upload pode deixar arquivo sem referência; retry de conteúdo não duplica publicação, mas uploads simultâneos podem deixar imagem extra no provedor. Limitação operacional explícita.
- Denúncias: `denuncia` mantém protocolo, alvo, pessoa denunciante, motivo, statusPENDENTE e evidência/autoria do servidor. Encaminhamento é à fila manual de moderação vigente, sem inventar admin/mentora moderadora. Consulta restrita do operador: `SELECT id,post_id,comentario_id,motivo,evidencia,autor_perfil_id,criado_em FROM denuncia WHERE status='PENDENTE' ORDER BY criado_em,id;`. Não expor essa consulta à UI comum. Painel/admin/remoção moderadora não implementados neste recorte.
- Criação de cursos/mentorias não homologa inscrição, aulas, avaliações, certificados ou progresso individual. Permanecem fora deste recorte, identificados como indisponíveis na UI quando expostos.

## Evidência

Scratch acima contém logs finais, hashes/snapshot inicial, diffs exclusivos e manifesto de processos. Testes HTTP reais: `conteudos-http.py`, `social-http.py`, `perfil-http.py`, `rtdb-migration-http.py` e `rtdb-outage-http.py` em `hipatec/src/test/resources`. Migração foi repetida em `hipatec_migration_check` com registro anterior preservado; PostgreSQL foi reiniciado e dump de dados normalizado teve SHA256 idêntico. Sessões novas e restart da API consultaram dados persistidos. SMTP da suíte usa receptor sintético local, sem envio externo. Não há evidência de Neon/Firebase/Cloudinary/SMTP remoto.

Rastreio: [frontend21](https://github.com/hipatec/hipatec-app/issues/21), [feedback36](https://github.com/hipatec/hipatec-app/issues/36), [settings backend10](https://github.com/hipatec/hipatec/issues/10), [eventos backend17](https://github.com/hipatec/hipatec/issues/17). Hermes fará associação/criação das issues faltantes e revisão; nenhuma issue foi encerrada.

Falha real do provedor também exercitada: `HIPATEC_RTDB_TEST_PID=<PID isolado18900> python3 hipatec/src/test/resources/rtdb-outage-http.py`. O harness valida o comando/porta do PID, pausa o emulador e sempre o retoma em `finally`; HTTP não anuncia sucesso sem ACK, timeout é seguido de retry com mesmo UUID e nova sessão sem duplicação. Não executar simultaneamente com outras suítes. Identificador atual no manifesto scratch. Log: `rtdb-outage.log`.
