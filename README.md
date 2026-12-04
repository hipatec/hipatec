# Hipatec - backend

API da [Hipatec](https://hipatec.app/) em Java 17 e Spring Boot 4.0.6. O [frontend Angular/Ionic](https://github.com/hipatec/hipatec-app) roda no Cloudflare Pages e usa a [API no Railway](https://hipatec-production-15819412.up.railway.app/).

## Onde os dados ficam

| Serviço | Uso |
| --- | --- |
| PostgreSQL (Neon em produção) | Contas, perfis, recuperação, administração, denúncias, cursos, mentorias, eventos, inscrições, onboarding, vagas e anexos de comentários |
| Firebase Realtime Database (RTDB) | Publicações, comentários, curtidas, reposts e referências do feed |
| Cloudinary | Fotos e capas de perfil e imagens de publicações; não armazena todas as mídias |
| Spring Security | Sessão por cookie `HttpOnly`, proteção contra falsificação de requisições (CSRF) e acesso por papel e titularidade |

## Configurar e iniciar a API local

Instale o JDK 17 e use o Gradle Wrapper 9.4.1, sem instalar Gradle globalmente. Para rodar a aplicação principal, prepare um PostgreSQL com esquema compatível, um RTDB e uma conta Cloudinary de desenvolvimento. Não use dados, bancos ou credenciais de produção.

Use [`.env.example`](.env.example) como referência para os nomes, não para os endereços de produção nos comentários. Forneça as variáveis no processo ou na IDE. A [configuração Spring](hipatec/src/main/resources/application.properties) também importa opcionalmente `.env` como propriedades do diretório de execução. Para `bootRun`, coloque o arquivo na subpasta `hipatec/`, ao lado do wrapper. Não versione o arquivo preenchido nem o JSON privado do Firebase.

| Variáveis | Configuração local |
| --- | --- |
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | URL JDBC PostgreSQL, usuário e senha de desenvolvimento |
| `FIREBASE_DATABASE_URL`, `FIREBASE_CREDENTIALS_PATH` | URL do RTDB e caminho do JSON da conta de serviço. `FIREBASE_CREDENTIALS_JSON` aceita o conteúdo JSON e tem prioridade quando preenchido |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Credenciais Cloudinary do backend |
| `SPRING_PROFILES_ACTIVE`, `SERVER_PORT` | `local` e `8080` por padrão; `PORT`, se definido, tem prioridade sobre `SERVER_PORT` |
| `HIPATEC_FRONTEND_ORIGIN`, `HIPATEC_RESET_URL` | `http://localhost:8100` e `http://localhost:8100/redefinir-senha` |

Na raiz do repositório, entre na pasta do wrapper e inicie a API:

```bash
cd hipatec
bash gradlew bootRun
```

No PowerShell, use `./gradlew.bat bootRun` na mesma subpasta. Abra [a raiz da API local](http://localhost:8080/): `GET /` confirma que o serviço responde, não que as integrações funcionam. O perfil `local` ajusta o cookie para HTTP local. Rode o frontend em `http://localhost:8100` para corresponder à origem permitida pelo backend.

## Preparar o esquema PostgreSQL

O runtime usa `ddl-auto=none`: iniciar a API não cria nem atualiza tabelas. Os arquivos em [database/migrations/](database/migrations/) são SQL de aplicação manual. Não execute todos em sequência arbitrária nem presuma que instalem um banco vazio.

O [roteiro de reconciliação A e B a F](https://github.com/hipatec/hipatec/blob/06dffce/docs/20261203-BPLUS-DOMAIN-SCHEMA-CANDIDATES.md) descreve a ordem para o catálogo legado específico: administração e identidade; cursos; eventos e mentorias; mídias da comunidade; onboarding; vagas. Clones anteriores a `06dffce` não contêm esses artefatos de 03/12. Para testar migrações, use PostgreSQL descartável com a base de ensaio compatível e valide os mapeamentos com `ddl-auto=validate`. Não use a fixture sintética como baseline de produção.

Após B a F, a inspeção do catálogo Neon registrou 23 tabelas, incluindo `conta_excluida`. Essa observação do esquema não equivale à contagem de entidades Java nem à validação das jornadas de produção.

## Testar sessão e recuperação

`POST /auth/login`, `GET /auth/session` e `POST /auth/logout` estabelecem, consultam e encerram a sessão. O frontend consulta `GET /auth/csrf` para escritas que exigem CSRF. A área `/admin` exige papel administrativo; no frontend, a entrada é `/login?retorno=%2Fadmin`.

Para capturar e-mail sem entrega externa, inicie o Mailpit na raiz do repositório:

```bash
docker compose -f compose.mailpit.yaml up -d
```

Abra [o Mailpit local](http://127.0.0.1:8025/). O modo `HIPATEC_MAIL_PROVIDER=smtp` usa `SMTP_HOST=localhost` e `SMTP_PORT=1025` por padrão. O backend também aceita `brevo`, `mailgun` e `onesignal`, conforme as propriedades Spring. Use remetentes autorizados e segredos apenas no runtime. Uma resposta `202` na recuperação não confirma a existência da conta ou a entrega. O token tem uso único e a redefinição não inicia sessão.

Para testar a recuperação isolada, mantenha o Mailpit ativo e rode `bash gradlew recuperacaoLocal` na pasta do wrapper. A tarefa usa H2 em memória e não valida feed, uploads ou serviços externos. Encerre a caixa com `docker compose -f compose.mailpit.yaml down` na raiz.

## Compilar e verificar

Na pasta do wrapper, gere o JAR e rode os testes focais de recuperação e e-mail. Deixe `HIPATEC_TEST_SMTP_PORT` sem definir para não acionar o cenário SMTP opcional.

```bash
bash gradlew bootJar
bash gradlew test --tests '*RecuperacaoSenhaTests' \
  --tests '*BrevoEmailServiceTests'
```

O JAR fica em `hipatec/build/libs/`, a partir da raiz do repositório. Para `bash gradlew test`, confira os pré-requisitos em [Integração real local](docs/INTEGRACAO-REAL-LOCAL.md): algumas classes precisam de PostgreSQL e RTDB descartáveis em loopback. Confira falhas, erros e testes ignorados em `hipatec/build/test-results/test/`. Uma execução sem as dependências obrigatórias não qualifica a suíte completa.

Para verificar a migração administrativa A e o contrato HTTP em PostgreSQL descartável, use Docker e a imagem local `postgres:18.3`. O teste HTTP cria seu próprio contêiner em loopback:

```bash
bash gradlew test --tests '*AdministradorSchemaMigrationPostgresTests' \
  --tests '*AdministradorSchemaPostgresHttpGateTests' --rerun-tasks
```

Os casos opcionais de `AdministradorSchemaMigrationPostgresTests` exigem que `HIPATEC_ADMIN_MIGRATION_TEST_JDBC` aponte para um PostgreSQL descartável aceito pelo teste. Esse recorte de administração não cobre os domínios B a F.

Separe teste isolado, integração local e smoke em produção. Registre ambiente, versão, papel e resultado por jornada. Disponibilidade da API, smoke de sessão e leitura do catálogo Neon não comprovam moderação, inscrição, uploads, entrega de e-mail ou exclusão de conta de ponta a ponta. Use dados sintéticos autorizados e não divulgue credenciais de QA.
