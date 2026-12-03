# Hipatec — backend

**Sprint 2:** [contrato de sessão, migração e aprovação de mentoras](docs/SPRINT2.md). Backend e frontend devem ser atualizados juntos.

API em **Java 17 e Spring Boot 4.0.6**, com Gradle Wrapper 9.4.1. Repositório de origem: [hipatec/hipatec](https://github.com/hipatec/hipatec). Base original `27db9e96590c757464e916ebbabc977e9400e4dd`, com recuperação de senha adicionada nesta branch.

O projeto Gradle está na subpasta **`hipatec/`**. O frontend com integração existente é [hipatec-app](https://github.com/hipatec/hipatec-app), em Angular/Ionic. Os dois projetos são executados separadamente: frontend normalmente na porta 8100 e API na porta 8080.

## Arquitetura existente

| Tecnologia | Uso observado |
| --- | --- |
| Spring MVC | Controllers HTTP |
| Spring Data JPA + PostgreSQL | Estudantes, mentoras, perfis, mentorias e onboarding |
| Firebase Realtime Database | Posts, curtidas, comentários, reposts e referências de feed |
| Cloudinary | Upload de fotos e capas de perfil |
| Spring Security | Sessão HttpOnly, CSRF e regras de acesso por papel |
| Springdoc | Dependência de documentação OpenAPI |

H2 aparece para testes locais descartáveis e Redis permanece disponível como dependência, mas não é necessário para iniciar o ambiente local principal.

## Pré-requisitos e pendências para executar

1. Instalar **JDK 17**, selecionado pelo toolchain do build. Não é necessário instalar Gradle globalmente; o wrapper baixa a versão declarada. Precisa haver acesso à rede para obter as dependências.
2. Disponibilizar um PostgreSQL local ou uma branch de desenvolvimento do Neon e configurar URL JDBC, usuário e senha.
3. Usar uma base de desenvolvimento separada da produção. O perfil local descartável continua disponível para validar sessão, cadastro e perfis sem depender de serviços externos.
4. Disponibilizar uma conta de serviço Firebase e o Realtime Database de desenvolvimento. Configure `FIREBASE_CREDENTIALS_PATH` e `FIREBASE_DATABASE_URL` no `.env` e confirme que `FirebaseConfig.java` lê essas variáveis. O JSON da conta de serviço não está neste repositório.
5. Configurar as credenciais Cloudinary para a funcionalidade de upload.

Essas dependências impedem tratar um clone novo como ambiente pronto. Combine com Nathalia a preparação do banco e das integrações antes de validar cadastro/login e feed.

## Configuração local com `.env`

O arquivo de propriedades fica em `hipatec/src/main/resources/application.properties`. As credenciais podem ser fornecidas como variáveis de ambiente pelo terminal, pela configuração de execução da IDE ou pelo `envFile` do VS Code. O Spring não carrega um arquivo `.env` automaticamente. Use `.env.example` como modelo, mantenha o `.env` fora do Git e nunca versione o JSON privado do Firebase.

### 1. Crie o arquivo `.env`

Use este modelo e substitua os valores de exemplo pelos dados fornecidos pela equipe:

```dotenv
# PostgreSQL local ou branch de desenvolvimento do Neon
SPRING_DATASOURCE_URL=jdbc:postgresql://HOST:5432/DATABASE?sslmode=require
SPRING_DATASOURCE_USERNAME=SEU_USUARIO
SPRING_DATASOURCE_PASSWORD=SUA_SENHA

# Cloudinary
CLOUDINARY_CLOUD_NAME=SEU_CLOUD_NAME
CLOUDINARY_API_KEY=SUA_API_KEY
CLOUDINARY_API_SECRET=SUA_API_SECRET

# Firebase Admin SDK
FIREBASE_CREDENTIALS_PATH=C:/caminho/para/firebase-service-account.json
FIREBASE_DATABASE_URL=https://SEU_PROJETO-default-rtdb.firebaseio.com/

# Servidor
SERVER_PORT=8080

# E-mail local (Mailpit)
SMTP_HOST=localhost
SMTP_PORT=1025
SMTP_USERNAME=
SMTP_PASSWORD=
SMTP_AUTH=false
SMTP_STARTTLS=false
HIPATEC_MAIL_PROVIDER=smtp
HIPATEC_MAIL_FROM=nao-responda@hipatec.local
HIPATEC_FRONTEND_ORIGIN=http://localhost:8100
HIPATEC_RESET_URL=http://localhost:8100/redefinir-senha

# OneSignal (opcional; usar apenas se HIPATEC_MAIL_PROVIDER=onesignal)
ONESIGNAL_APP_ID=
ONESIGNAL_API_KEY=
```

A URL JDBC deve apontar para o PostgreSQL local ou para uma branch de desenvolvimento do Neon. O usuário e a senha devem ser informados separadamente nas variáveis correspondentes. Não reutilize os valores de exemplo.

### SMTP de produção sem domínio pago

O Cloudflare Pages hospeda apenas o frontend; o envio continua sendo feito pelo backend no Railway. Para o MVP, é possível usar o plano gratuito do Brevo com um remetente Gmail/Outlook verificado, sem comprar um domínio. O plano possui limite de 300 envios por dia.

No Brevo, crie e confirme o remetente e gere uma **SMTP key**. Depois, configure os valores diretamente no Railway (não os envie pelo chat):

```dotenv
HIPATEC_MAIL_PROVIDER=smtp
SMTP_HOST=smtp-relay.brevo.com
SMTP_PORT=587
SMTP_USERNAME=SEU_LOGIN_SMTP_BREVO
SMTP_PASSWORD=SUA_SMTP_KEY_BREVO
SMTP_AUTH=true
SMTP_STARTTLS=true
HIPATEC_MAIL_FROM=REMETENTE_VERIFICADO
HIPATEC_RESET_URL=https://hipatec.pages.dev/redefinir-senha
```

O código atual já usa `JavaMailSender` para SMTP e também aceita a API HTTP do Mailgun. Para Mailgun, use `HIPATEC_MAIL_PROVIDER=mailgun`, `MAILGUN_DOMAIN`, `MAILGUN_API_KEY` e `MAILGUN_BASE_URL`; a chave fica somente no Railway. A API HTTP evita depender da configuração SMTP do servidor e exige apenas o domínio de envio validado no Mailgun. Essa configuração não exige alteração no frontend nem no contrato de recuperação. A aceitação pelo provedor não garante que a mensagem chegará à caixa de entrada, então o fluxo deve ser testado com uma conta autorizada da equipe.

### Brevo HTTP API para recuperação de senha

A opção escolhida para o backend é a API HTTP da Brevo, ativada **somente** com `HIPATEC_MAIL_PROVIDER=brevo`. O padrão continua `smtp`; Mailgun, SMTP e OneSignal permanecem disponíveis. Esta integração usa o HTML personalizado já utilizado pelo Mailgun (logo, cores, botão, link visível e rodapé), além do texto original. Inclui a notificação de senha alterada já existente, sem adicionar confirmação de cadastro ou marketing.

O operador deve verificar o remetente e o domínio escolhido na Brevo antes da ativação. Configure no **runtime do backend no Railway**, nunca no frontend ou em arquivos versionados:

```dotenv
HIPATEC_MAIL_PROVIDER=brevo
BREVO_API_KEY=INSERIR_SOMENTE_NO_RUNTIME_RAILWAY
BREVO_BASE_URL=https://api.brevo.com/v3
HIPATEC_MAIL_FROM=Hipatec <sender@verified-domain.invalid>
HIPATEC_RESET_URL=https://frontend.invalid/redefinir-senha
```

Substitua os endereços `.invalid` pelos valores verificados. `HIPATEC_MAIL_FROM` também aceita endereço simples, usando `Hipatec` como nome. A chave é uma **API key**, diferente da SMTP key; não exige credenciais Mailgun, OneSignal ou SMTP. `BREVO_BASE_URL` é opcional e deve manter o endpoint oficial em operação; os testes usam exclusivamente um stub HTTP próprio em loopback.

O [contrato oficial de envio](https://developers.brevo.com/reference/send-transac-email) usa `POST /smtp/email`, header `api-key` e JSON com `sender`, `to`, `subject`, `htmlContent` e `textContent`. O backend exige HTTP **201 e `messageId` não vazio** para considerar o pedido aceito pelo provedor. Aceite não comprova entrega. Há limites de 5 segundos para conexão e 10 segundos para resposta; falhas são sanitizadas, sem corpo remoto, chave, endereço ou token nas exceções. Não há retry nem troca automática de provedor: timeout pode representar envio aceito sem resposta recebida.

O [plano Free anunciado pela Brevo](https://help.brevo.com/hc/en-us/articles/208580669-FAQs-What-are-the-limits-of-the-Free-plan) tem teto de 300 envios por dia. O operador deve confirmar no painel os limites efetivos, condições e eventuais mudanças de plano antes de ativar; esta integração não altera quotas da recuperação nem contrata upgrades. Tracking, aceite e entrega devem ser conferidos pelo operador no provedor. Para rollback, restaure o provider anterior e sua configuração de runtime. A verificação de domínio/DNS, publicação, configuração de chave e teste real de entrega ficam para a etapa operacional; os testes abaixo não realizam essas ações.

Teste isolado com JDK 17, a partir de `hipatec/` (não definir `HIPATEC_TEST_SMTP_PORT`):

```bash
bash gradlew test --tests '*BrevoEmailServiceTests' --tests '*EmailServiceTests' --tests '*RecuperacaoSenhaTests'
```

Os testes Brevo criam e encerram seu próprio servidor em `127.0.0.1` e porta efêmera. Usam chave, destinatário e link sintéticos, sem contas, tokens de recuperação persistidos ou conexão à Brevo. Verificam JSON/header, rejeições, resposta inválida, timeout, ausência de dados privados nas exceções/logs, escape e paridade HTML/texto com Mailgun. A suíte existente de recuperação usa apenas H2 isolado e envio simulado.

### 2. Confira `application.properties`

As configurações principais devem referenciar as variáveis, sem conter credenciais reais:

```properties
spring.datasource.url=${SPRING_DATASOURCE_URL}
spring.datasource.username=${SPRING_DATASOURCE_USERNAME}
spring.datasource.password=${SPRING_DATASOURCE_PASSWORD}

cloudinary.cloud_name=${CLOUDINARY_CLOUD_NAME}
cloudinary.api_key=${CLOUDINARY_API_KEY}
cloudinary.api_secret=${CLOUDINARY_API_SECRET}

server.port=${SERVER_PORT:8080}
```

Mantenha as demais configurações existentes do projeto, incluindo JPA, limites de upload e recuperação de senha. As configurações de e-mail podem continuar usando os padrões definidos no arquivo, como `SMTP_HOST`, `SMTP_PORT`, `HIPATEC_MAIL_PROVIDER` e `HIPATEC_RESET_URL`.

### 4. Configure o Firebase

O arquivo `src/main/java/com/solucao/hipatec/config/FirebaseConfig.java` precisa ler `FIREBASE_CREDENTIALS_PATH` e `FIREBASE_DATABASE_URL` do ambiente. Um caminho de exemplo não funciona até que o JSON exista naquele local. Obtenha a conta de serviço e a URL do Realtime Database com a equipe ou no Firebase Console, caso tenha autorização.

A variável no `.env` não substitui automaticamente um caminho que esteja escrito literalmente em `FirebaseConfig.java`; o código precisa ser adaptado para ler essas variáveis.

### 5. Proteja as credenciais

Adicione ao `.gitignore`:

```gitignore
.env
.env.*
!.env.example
*service-account*.json
firebase-service-account.json
```

Se credenciais reais já foram enviadas ao repositório, adicioná-las ao `.gitignore` não remove o histórico. Troque/rotacione as chaves expostas e atualize o `.env` local. Não compartilhe o conteúdo do `.env` nem de arquivos JSON de conta de serviço.

### Variáveis de recuperação de senha

| Variável | Finalidade / padrão local |
| --- | --- |
| `SMTP_HOST`, `SMTP_PORT` | `localhost`, `1025` para Mailpit |
| `SMTP_USERNAME`, `SMTP_PASSWORD` | Credenciais SMTP; vazias no ambiente local |
| `SMTP_AUTH` | `false` local |
| `SMTP_STARTTLS` | `false` local; configure conforme o provedor real |
| `HIPATEC_MAIL_PROVIDER` | `smtp` local ou `onesignal` para envio via OneSignal |
| `ONESIGNAL_APP_ID`, `ONESIGNAL_API_KEY` | Credenciais exigidas no modo `onesignal` |
| `HIPATEC_MAIL_FROM` | Remetente; use um remetente autorizado para envio real |
| `HIPATEC_FRONTEND_ORIGIN` | `http://localhost:8100` |
| `HIPATEC_RESET_URL` | `http://localhost:8100/redefinir-senha` |

Outros comportamentos atuais: `spring.jpa.hibernate.ddl-auto=update` pode alterar o esquema do banco; uploads têm limites configurados de 50 MB por arquivo/requisição. Use um banco de desenvolvimento apropriado para os testes.

## Comandos



Na raiz do repositório, depois de resolver os pré-requisitos:



```bash

cd hipatec

bash gradlew bootRun

```



No Windows, dentro da mesma subpasta:



```powershell

.\gradlew.bat bootRun

```



A API usa normalmente <http://localhost:8080/>. `GET /` retorna uma mensagem de funcionamento, inclusive no `sprint2Local`. Esse retorno confirma que o servidor está acessível, mas não valida login, feed ou integrações externas.

### Ambiente local descartável para sessão, perfis e feed

Para testar rapidamente pelo celular ou por outro dispositivo da rede, use a tarefa `sprint2Local` a partir da pasta que contém o Gradle Wrapper:

```bash
HIPATEC_FRONTEND_ORIGIN='http://localhost:4200,http://localhost:8100,http://100.81.159.20:4200' \\
SERVER_ADDRESS=0.0.0.0 \\
bash gradlew sprint2Local
```

Esse modo usa H2 em memória, cria as contas de demonstração `aluna`, `outra`, `mentora` e `pendente`, e não usa o Neon. Login, cadastro, sessão, perfis e seguimento usam o banco H2 durante a execução. Posts locais ficam disponíveis no feed e no perfil enquanto o processo permanece ligado; o banco e esses dados são descartados ao reiniciar.

A execução `sprint2Local` simula serviços externos. Ela não é uma validação completa da persistência de Firebase, Cloudinary ou Mailgun em produção. Para executar a aplicação principal com variáveis externas, use `bootRun` ou a configuração `.vscode/launch.json` no VS Code:

```json
{
  "type": "java",
  "name": "Hipatec",
  "request": "launch",
  "mainClass": "com.solucao.hipatec.HipatecApplication",
  "envFile": "${workspaceFolder}/.env",
  "console": "integratedTerminal"
}
```

O arquivo `.env` precisa existir localmente e conter valores válidos. O `launch.json` pode ser versionado; o `.env` e credenciais privadas não.



```bash
bash gradlew test

bash gradlew bootJar

```



O JAR é gerado em `hipatec/build/libs/`, considerando a raiz do repositório. O teste de contexto usa H2 e substitutos dos serviços externos; não depende de credenciais locais. Os testes novos de recuperação usam H2 isolado e não carregam Firebase, Cloudinary nem as credenciais do arquivo principal. Foram executados com JDK 17; não comprovam a integração com o SQL Server da equipe.



### Gate PostgreSQL 18: catálogo Neon → migração → validate → HTTP

O gate `AdministradorSchemaPostgresHttpGateTests` cria e remove seu próprio container local `postgres:18.3`, em porta efêmera de loopback. Ele instala os quatro artefatos do catálogo observado (13 tabelas/109 colunas), semeará somente 8 estudantes e 2 mentoras sintéticas com perfis não ambíguos, aplica **somente** `database/migrations/20261203_administrador_schema.sql`, inicia Spring com `spring.jpa.hibernate.ddl-auto=validate` e prova login/sessão de mentora, bloqueio `403` de `/admin/mentoras`, e login/autorização administrativa nessa rota. Não usa H2 nem dados/credenciais externos.

Pré-requisito: Docker disponível e a imagem local `postgres:18.3` (o teste não faz pull). A partir de `hipatec/`:

```bash
bash gradlew test --tests '*AdministradorSchemaMigrationPostgresTests' --tests '*AdministradorSchemaPostgresHttpGateTests' --rerun-tasks
```

A classe `AdministradorSchemaMigrationPostgresTests` só acrescenta seus casos opt-in quando `HIPATEC_ADMIN_MIGRATION_TEST_JDBC` aponta para o PostgreSQL descartável allowlisted; o novo gate é autônomo e obrigatório nessa invocação. O container do gate é removido no encerramento, inclusive após falha de asserção.

## Endpoints presentes



Caminhos relativos à URL da API. Esta tabela descreve o código, não certifica que as operações passaram em testes integrados.



| Métodos e caminhos | Finalidade |

| --- | --- |

| `GET /` | Mensagem de funcionamento |

| `POST /estudantes` | Cadastro público com CSRF; listagem e consulta direta de contas bloqueadas |

| `POST /auth/login` | Login por JSON, sessão HttpOnly e resposta `{id, role}` |

| `POST /mentoras` | Cadastro pendente de aprovação; listagem e consulta direta de contas bloqueadas |

| `GET /auth/session`, `GET /auth/csrf`, `POST /auth/logout` | Consulta de sessão, proteção CSRF e logout |

| `POST /auth/recuperacao-senha` | Solicita link por e-mail; corpo JSON apenas com `email`; retorna 202 sem informar existência da conta |

| `POST /auth/redefinir-senha` | Troca senha com token de uso único; corpo JSON com `token` e `senha`; retorna 204 |

| `GET /perfil` | Leitura pública para autoras do feed; criação ocorre junto com o cadastro |

| `GET /perfil/{role}/{id}` | Perfil, com `role` esperado como `estudantes` ou `mentoras` |

| `PUT /perfil/{role}/{id}` | Edição por parâmetros `nome`, `usuario`, `biografia` e arquivos opcionais `pfp`, `background` |

| `GET /perfil/{id}/seguindo` | Consulta se a sessão atual segue o perfil informado |

| `POST /perfil/{id}/seguir`, `DELETE /perfil/{id}/seguir` | Seguir ou deixar de seguir um perfil |

| `GET /mentorias`, `POST /mentorias` | Listagem e criação iniciais |

| `GET /posts`, `POST /posts` | Listagem e criação de posts |

| `GET /posts/autor/{autorId}` | Posts de uma autora |

| `POST /posts/{id}/like`, `DELETE /posts/{id}/like` | Curtir/descurtir, parâmetro `usuarioId` |

| `POST /posts/{id}/comment` | Comentário com corpo `ComentarioDTO` |

| `POST /posts/{id}/repost` | Repost, parâmetro `usuarioId` |



O CORS é centralizado, aceita credenciais apenas da origem `HIPATEC_FRONTEND_ORIGIN` (padrão **`http://localhost:8100`**) e não usa `*`. Execute o `hipatec-app` com `npm start -- --port 8100` para corresponder à origem configurada. CORS não substitui autorização.



## Recuperação de senha — teste local



O frontend usa a tela da equipe em `/forgot-password` e `/redefinir-senha`. Estudantes e mentoras solicitam recuperação apenas por e-mail; o backend identifica o perfil automaticamente. O token aleatório de 256 bits fica no fragmento do link (`#token=...`); apenas seu SHA-256 é persistido. O link vence em **30 minutos**, só pode ser usado uma vez e é substituído no próximo envio. Reenvios para a mesma conta têm intervalo mínimo de 60 segundos. A nova senha recebe BCrypt e a usuária retorna ao login, sem autenticação automática.



A tabela JPA `recuperacao_senha` é nova. O atual `ddl-auto=update` a cria no banco configurado; revise a alteração com Nathalia e use banco de desenvolvimento. A coluna `senha` de estudante e mentora precisa comportar **pelo menos 68 caracteres** (`{bcrypt}` + hash). O tamanho no SQL Server real e eventuais gatilhos precisam ser conferidos: seus scripts não estão no repositório. E-mails com mais de uma conta correspondente, no mesmo perfil ou entre estudante e mentora, não geram link. A resposta HTTP continua genérica; a unicidade global ainda precisa ser garantida no cadastro/banco.



O processamento do pedido é assíncrono: respostas 202 não comprovam entrega. Falhas de SMTP são registradas sem expor e-mail/token/senha e desfazem a substituição do link. O limite por IP é de 5 solicitações e 10 tentativas de redefinição por 15 minutos, separado por operação. Esse limite é local à instância e reinicia com a API; atrás de proxy, configure o limite compartilhado e a origem confiável antes de escalar. A fila de envio é limitada a 50 pedidos; indisponibilidade retorna 503.



### Caixa de e-mail local



Use [Mailpit](https://mailpit.axllent.org/docs/install/) para capturar as mensagens, sem entregá-las a destinatárias reais. Na raiz deste repositório, com Docker disponível:



```bash

docker compose -f compose.mailpit.yaml up -d

```



As portas ficam restritas ao computador local. Para encerrar: `docker compose -f compose.mailpit.yaml down` (a caixa é descartável). O backend roda no host; se for colocado em outro container, configure `SMTP_HOST` para o endereço acessível do Mailpit.



Como alternativa, com o binário instalado:



```bash

mailpit --listen 127.0.0.1:8025 --smtp 127.0.0.1:1025

```



Abra \<http://127.0.0.1:8025/>. O backend já usa SMTP `localhost:1025` por padrão, sem autenticação ou TLS, adequado apenas a essa caixa local. Não configure relay/encaminhamento. O envio suporta SMTP (Mailgun ou Mailpit) e as APIs HTTP de Brevo, Mailgun e OneSignal; o padrão local continua sendo Mailpit.



| Variável | Padrão local / finalidade |

| --- | --- |

| `HIPATEC_MAIL_PROVIDER` | `smtp` local; `brevo`, `mailgun` ou `onesignal` por seleção explícita |

| `ONESIGNAL_APP_ID`, `ONESIGNAL_API_KEY` | ID do app e App API Key, exigidos no modo `onesignal` |

| `SMTP_HOST`, `SMTP_PORT` | `localhost`, `1025` |

| `SMTP_USERNAME`, `SMTP_PASSWORD` | Vazios; credenciais somente no ambiente quando houver provedor |

| `SMTP_AUTH` | `false`; ajustar conforme o provedor |

| `SMTP_STARTTLS` | `false` local; `true` exige STARTTLS no SMTP real |

| `HIPATEC_MAIL_FROM` | `nao-responda@hipatec.local`; usar remetente autorizado no envio real |

| `HIPATEC_FRONTEND_ORIGIN` | `http://localhost:8100`; CORS dos endpoints de recuperação |

| `HIPATEC_RESET_URL` | `http://localhost:8100/redefinir-senha`; URL fixa confiável, sem fragmento ou parâmetros; usar HTTPS fora do ambiente local |



Execute os testes a partir de `hipatec/`:



```bash

\# H2 isolado e envio simulado: não requer SQL Server, Firebase ou Mailpit.

bash gradlew test --tests '*RecuperacaoSenhaTests'



\# Também envia uma mensagem fictícia à caixa SMTP local em execução.

HIPATEC_TEST_SMTP_PORT=1025 bash gradlew test --tests '*RecuperacaoSenhaTests' --rerun-tasks

```



No Windows/PowerShell, defina `$env:HIPATEC_TEST_SMTP_PORT="1025"` antes de executar `./gradlew\.bat test --tests '*RecuperacaoSenhaTests' --rerun-tasks`. O teste SMTP é opcional e ignorado quando a variável não está definida. Ele usa apenas `127.0.0.1`, uma conta fictícia `estudante@example.test` e banco H2 descartável; seu link não deve ser usado no banco real da aplicação.



Para testar no navegador, primeiro resolva os pré-requisitos do ambiente completo descritos acima, execute a API e o frontend na porta 8100, use uma conta de teste existente e abra **Esqueceu sua senha?**. Abra a mensagem no Mailpit, redefina a senha e confirme que a senha nova entra, a antiga falha e o mesmo link não funciona novamente. Não conecte os testes automatizados ao banco da equipe.



Validação em 16/09/2026: **14 testes passaram com Java 17**, incluindo HTTP, senhas de ambos os perfis, rejeição de links inválidos/expirados/reutilizados, concorrência, reversão em falha SMTP e captura real de um e-mail fictício no Mailpit local. A chamada ao procedimento legado foi verificada com simulação; o SQL Server e os procedimentos reais não foram executados.



Validação em 23/09/2026: **18 testes passaram com Java 17** (15 de recuperação e 3 de envio), incluindo captura do e-mail fictício no Mailpit 1.31.2. O contrato do OneSignal foi testado com HTTP simulado; nenhum e-mail real foi enviado pelo provedor.



### Ambiente visual isolado de recuperação



Para testar o fluxo no navegador sem SQL Server ou Firebase, inicie o Mailpit com o Compose acima e, na pasta `hipatec/` que contém o Gradle Wrapper, execute:



```bash

bash gradlew recuperacaoLocal

```



Em outro terminal, na raiz do frontend `hipatec-app`:



```bash

npm start -- --host localhost --port 8100

```



Abra \<http://localhost:8100/login>. Contas fictícias disponíveis: `estudante@example.test` (Estudantes) e `mentora@example.test` (Mentoras), ambas com senha inicial `TesteLocal123!`. Clique em **Esqueceu sua senha?**, solicite o link e abra a mensagem correspondente em \<http://localhost:8025>. Defina uma senha e teste o login com ela. A senha antiga e a reutilização do link devem falhar.



Esse comando executa os controllers e serviços reais de recuperação/login com H2 em memória e SMTP local. Os dados são descartados ao encerrar o backend. Não carrega Firebase, Cloudinary ou o banco da equipe, e não permite validar feed, uploads ou os procedimentos legados de login. O frontend completo fica disponível, mas funções fora desse fluxo não são atendidas por esse backend. As classes e contas de demonstração ficam em `src/test` e não entram no JAR de produção. Encerre cada processo com Ctrl+C.



### Teste real com Mailgun sandbox



Copie `hipatec/application-mailgun-local.properties.example` para `hipatec/application-mailgun-local.properties` e preencha o arquivo privado (ignorado pelo Git) com host, porta, usuário e senha SMTP, remetente do sandbox e `hipatec.local.test-email`. O destinatário precisa estar autorizado e confirmado no painel Mailgun.



Na pasta que contém `gradlew`, selecione explicitamente esse arquivo ao iniciar o ambiente descartável:



```bash

SPRING_CONFIG_IMPORT=file:./application-mailgun-local.properties SPRING_MAIL_TEST_CONNECTION=true bash gradlew recuperacaoLocal

```



Uma conta adicional de estudante usa o endereço informado em `hipatec.local.test-email`; as contas fictícias são preservadas. Solicite a recuperação em `http://localhost:8100/forgot-password` com esse endereço. A mensagem chega à caixa real; abra o link no computador que executa a aplicação. A resposta HTTP 202 indica aceitação do pedido, não entrega do e-mail. Sem a variável `SPRING_CONFIG_IMPORT`, o ambiente volta ao Mailpit e à conta fictícia padrão.



O fluxo real pelo Mailgun sandbox foi validado manualmente: recebimento do e-mail, redefinição e login com a nova senha.



### Envio real com OneSignal



A recuperação e o aviso de senha alterada passam pelo `EmailService`. Em desenvolvimento, `HIPATEC_MAIL_PROVIDER=smtp` usa o `JavaMailSender` existente; com `onesignal`, o backend chama `POST https://api.onesignal.com/notifications?c=email` com o cliente HTTP do Spring, sem SDK adicional. Não há fallback automático para SMTP em caso de erro do OneSignal.



Configure o canal de e-mail no painel do OneSignal, verifique o domínio no DNS e autorize o remetente. Defina estas variáveis **no processo do backend**, substituindo os exemplos:



```dotenv

HIPATEC_MAIL_PROVIDER=onesignal

ONESIGNAL_APP_ID=UUID-do-aplicativo

ONESIGNAL_API_KEY=chave-privada-do-aplicativo

HIPATEC_MAIL_FROM=nao-responda@seu-dominio.com

HIPATEC_FRONTEND_ORIGIN=https://app.seu-dominio.com

HIPATEC_RESET_URL=https://app.seu-dominio.com/redefinir-senha

```



O Spring não carrega um arquivo `.env` automaticamente: configure as variáveis na IDE, terminal ou serviço de hospedagem. Não coloque a chave no frontend nem em arquivos versionados. No modo OneSignal, não são necessárias credenciais SMTP. Valores ausentes de App ID/chave e provedor desconhecido impedem a inicialização.



O destinatário é o e-mail da conta encontrada no banco, enviado por `email_to`. O OneSignal cria uma assinatura de e-mail se ela ainda não existir. Usamos `include_unsubscribed=true` para estas mensagens de conta e `disable_email_click_tracking=true` para preservar o link com token. O link no HTML é clicável; o token continua com validade de 30 minutos e uso único.



Cada recuperação concluída envia **dois e-mails**: link e confirmação da alteração, ambos contam na cota. HTTP 200 sem ID de mensagem é tratado como falha; erros HTTP e de conexão também. A mensagem de erro não expõe o corpo devolvido pelo provedor. Aceitação pela API não garante chegada à caixa de entrada: a validação final precisa ser feita com domínio, chave e uma conta de teste autorizada da equipe.



Documentação: [API de e-mail](https://documentation.onesignal.com/reference/email), [configuração do canal](https://documentation.onesignal.com/docs/en/email-setup).



Para testar o contrato HTTP do OneSignal sem credenciais nem envio externo, além do fluxo de recuperação:



```bash

\# Dentro de hipatec/, a pasta que contém gradlew:

HIPATEC_TEST_SMTP_PORT=1025 bash gradlew test --tests '*RecuperacaoSenhaTests' --tests '*EmailServiceTests'

```



O teste com Mailpit usa H2 descartável e destinatário fictício; seu link não corresponde ao banco da API em execução. Para testar pelo navegador, siga o fluxo manual acima com uma conta no banco de desenvolvimento. O SQL Server e o Firebase continuam sendo pré-requisitos da aplicação completa.



## Arquivos alterados nesta funcionalidade



| Arquivos | Mudança |

| --- | --- |

| `build.gradle`, `application.properties` | Spring Mail, SMTP e URL de recuperação por variáveis de ambiente |

| `config/RecuperacaoSenhaConfig.java` | BCrypt e executor limitado para envio assíncrono |

| `controller/RecuperacaoSenhaController.java` | Dois endpoints, validação e limite de tentativas |

| `service/RecuperacaoSenhaService.java` | Geração, envio, expiração e consumo transacional do token |

| `model/RecuperacaoSenha.java`, `repository/RecuperacaoSenhaRepository.java` | Persistência do hash e bloqueio contra uso simultâneo |

| `repository/EstudanteRepository.java`, `repository/MentoraRepository.java` | Consulta de contas por e-mail |

| `service/EstudanteService.java`, `service/MentoraService.java` | Login das senhas redefinidas; caminho legado preservado |

| `model/Estudante.java`, `model/Mentora.java` | Senha omitida nas respostas JSON |

| `config/FirebaseConfig.java` | Usa `FirebaseOptions.builder()` em lugar do construtor descontinuado |

| `controller/PerfilController.java`, `service/PerfilService.java` | Remove injeção duplicada sem uso e import redundante apontados pelo editor |

| `src/test/java/com/solucao/hipatec/RecuperacaoSenhaTests.java` | Casos de segurança, concorrência, login, HTTP e SMTP local opcional |

| `README.md` | Contrato, configuração, testes e limites conhecidos |



Os caminhos de classes acima são relativos a `hipatec/src/main/java/com/solucao/hipatec/`. **A recuperação não autentica automaticamente:** a nova sessão é criada no login; a troca de senha revoga sessões anteriores na próxima requisição.



Referências técnicas: [recuperação de senha — OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html), [envio de e-mail — Spring Boot](https://docs.spring.io/spring-boot/reference/io/email.html) e [armazenamento de senhas — Spring Security](https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html).



## Limitações que afetam o piloto



\- Sessões e aprovação são verificadas pelo servidor; a aprovação é manual via acesso restrito ao banco. Aplicar a migração e revisar as contas existentes antes de publicar.

\- Senha não é serializada. Cadastros novos usam BCrypt; contas legadas são migradas após login validado ou recuperação de senha.

\- Login de contas legadas depende de procedimentos ausentes do repositório. Após a recuperação, o hash `{bcrypt}` é conferido no Java, sem passar a nova senha ao procedimento. O frontend usa `/auth/login` com credenciais no corpo JSON; os antigos endpoints por URL foram removidos.

\- A mentoria possui título, descrição, progresso e ID de mentora; ainda não modela agenda, vagas, inscrições, histórico e gravação. O campo atual `progresso` pertence à mentoria e não representa conclusão individual de uma estudante.

\- A criação de posts, comentários, curtidas e reposts aguarda a confirmação da transação no Firebase. O ambiente `sprint2Local` usa uma fixture volátil; somente os testes de integração com o emulador validam a persistência no RTDB local, sem comprovar a integração de produção.

\- Há endpoints de denúncias; a remoção administrativa de conteúdo ainda precisa ser validada antes do piloto.



Para **27/11/2026**, a meta é MVP funcional, testes com usuárias e Relatório Final. Foi restaurada a classificação original do MoSCoW de 31/07/2026:



\- **Must Have:** autenticação segura; mentorias com criação, visualização e inscrição; cursos básicos; perfis personalizáveis; feed básico; moderação básica.

\- **Should Have:** curtidas, comentários e compartilhamento; denúncias; painel básico de vagas afirmativas; exclusão de conta.

\- **Could Have:** onboarding, avaliações, habilidades no perfil, notificações e downloads offline.

\- **Won't Have:** currículo automático, temas/personalização da experiência, chat individual/em grupo em tempo real e recomendação avançada com ML.



O código ainda não implementa toda essa meta. O planejamento semanal está sendo revisto para a capacidade informada de 6 horas de equipe por semana e depende de validação coletiva de viabilidade.



## Organização e colaboração



Dentro de `hipatec/src/main/java/com/solucao/hipatec/`:



\- `controller/`: rotas HTTP e entrada/saída.

\- `service/`: lógica de aplicação e integrações.

\- `repository/`: acesso JPA ao SQL Server.

\- `model/`: entidades e estruturas armazenadas.

\- `dto/`: dados de perfil e comentários.

\- `config/`: segurança, Firebase e Cloudinary.



Nathalia é a representante do grupo e cuida do backend; Thiago do frontend; Lucca auxilia na organização, documentação, testes e apoio técnico, sem decidir sozinho o escopo ou as prioridades. As decisões finais devem ser validadas pelo grupo. Confirmar com a equipe a responsabilidade pelo banco e disponibilizar seus scripts versionados. Registre alterações pequenas em branches, explicando no PR pré-requisitos e resultados de teste. Não versione JSONs de conta de serviço, senhas, chaves privadas ou dados reais de participantes.
