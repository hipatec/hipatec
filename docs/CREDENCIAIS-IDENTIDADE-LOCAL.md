# Credenciais e identidade — candidato local 012/013 + 015/016/017

Contrato definido pela decisão humana de identidade. Evidência da continuação 016 em `../../.hermes-local/codex-bug-hunt-20261115/new-loop/attempt-016-evidence/`; as evidências 012/013/015 permanecem preservadas; este documento não autoriza aplicação de migração nem operação em dados reais.

## Conta e papéis

Uma conta por e-mail normalizado: cadastros e alterações removem espaços nas extremidades e usam minúsculas com `Locale.ROOT`. O nome de usuário também tem unicidade global, sem distinção de caixa e espaços nas extremidades; a apresentação mantém a caixa digitada. Não se deduz identidade civil de e-mails diferentes.

Estudantes e mentoras continuam com seus papéis originais. Mentora pode se matricular e progredir com sua própria conta, sem criar estudante. IDs numéricos iguais em tabelas diferentes não identificam a mesma conta: papel e ID compõem a identidade. Estudante não pode executar ações de mentora; não há troca de papel nem conversão administrativa.

Cadastro/edição verificam colisões entre papéis e persistem chaves normalizadas únicas em `Perfil` na mesma transação. A restrição no banco decide disputas concorrentes, além da verificação antecipada. Login por usuário exige correspondência única; e-mail ambíguo entre papéis também é recusado. Não se escolhe a primeira conta encontrada.

## Recuperação e concorrência

Tokens aleatórios expiram em 30 minutos, são armazenados como hash e têm consumo único. O snapshot das credenciais inclui e-mail, hash de senha e versão da conta. Trocar e-mail ou senha invalida links anteriores; tokens legados sem snapshot são recusados. Outras gravações que incrementem a versão da conta também invalidam esse snapshot.

A validação consulta sem lock de escrita e não consome o token. O resgate usa lock pessimista do token; troca da senha e consumo pertencem à mesma transação. `@Version` em estudante/mentora protege contra sobrescrita por uma transação que leu credenciais antigas. Objetos destacados reutilizados após `save` precisam usar o retorno atual ou ser recarregados.

Rejeição comprovada antes do aceite de e-mail desfaz a substituição do token e preserva o link anterior. Timeout/resultado incerto conserva o novo token e não provoca reenvio automático. SMTP diferencia autenticação/parse rejeitados de falhas incertas; HTTP diferencia 4xx (exceto 408) de transporte, 5xx ou resposta incompleta. Isso não comprova entrega externa. Solicitação de recuperação continua respondendo 202 sem revelar existência ou ambiguidade da conta.

## Duplicados legados e migração

Duplicados existentes não são excluídos, mesclados ou convertidos. Fluxos ambíguos são recusados; a recuperação não escolhe conta nem envia mensagem nesse caso. A migração aborta se detectar duplicidade normalizada de e-mail/usuário ou vínculo conta/perfil ausente ou ambíguo. Saneamento exige decisão humana fora desta execução; preservar os registros até lá.

`database/migrations/20261116_credenciais_identidade.sql` é aditiva e foi executada **somente em schemas de teste do PostgreSQL 18.3 descartável `hipatec_attempt015` (015) e `hipatec_attempt016` (016)**, fornecido pela coordenação. Não foi aplicada a banco existente ou produção. Em transação e com lock de tabelas, verifica ambiguidades antes de adicionar versões de conta, snapshot de recuperação e chaves normalizadas com índices únicos. Preenche as chaves dos perfis existentes e inicializa versões com zero, sem remover contas. Antes de eventual aplicação autorizada: backup verificado, resolução humana de ambiguidades, coordenação dos escritores antigos e validação específica do conjunto de dados autorizado. A prova descartável desta tentativa não substitui esses requisitos. Não executar escritores antigos que deixem de preencher as chaves novas.

## Fixtures e SQL direto

No candidato 013, o único insert SQL de conta nos arquivos permitidos estava no helper `JornadasTests.mentora`, herdado por `TiposAulaTests`. A tentativa 015 acrescenta fixtures SQL legadas em `CredenciaisPostgresTests`, restritas a schemas descartáveis da integração. O helper `JornadasTests.mentora` fixa o ID para provar isolamento entre papéis e insere `versao_credenciais=0`. Sem isso, o valor nulo faz o JPA tratar a entidade como nova, a limpeza herdada não remove as mentoras e os e-mails colidem na classe seguinte. Os e-mails fixos foram mantidos; uma assertion verifica a limpeza antes de cada jornada. O teste verifica ainda que estudar não acrescenta conta estudante.

`SessaoTests` usa o retorno de `save` na aprovação/revogação e identidades distintas no teste de hash/autoaprovação. Seu helper de edição usa usuário distinto por papel/ID, preservando as assertions de colisão de e-mail e concorrência. Nenhuma unicidade ou proteção de versão foi retirada.

A busca ampliada também encontrou SQL em `AprendizMigrationTests` (esquema mínimo próprio, sem mapeamento JPA), que permanece intacto. Na 017, `EventosLocalApplication` recebeu as colunas atuais de conta/perfil, mentoria e evento na preparação de banco novo. Seu boot com `ddl-auto=none`, login e gravação/leitura de evento são testados em arquivo sintético exclusivo; isso não é aceite visual nem modifica a prévia existente. SQL externo que grave contas/perfis precisa respeitar versões e chaves de identidade; a suíte JPA não valida todos esses consumidores externos.

## Algoritmo e limites do backfill

A aplicação conserva `String.trim().toLowerCase(Locale.ROOT)`. `trim()` remove caracteres até U+0020 nas extremidades, não todos os espaços Unicode. O SQL antigo usava `lower(btrim(...))`: os testes reais reproduziram duplicados não detectados com tab/quebra de linha e falha de backfill por controles que continuavam na chave.

O SQL atual usa uma função temporária, dentro da transação: remove U+0001..U+0020 nas extremidades e faz `translate` de ASCII A–Z e maiúsculas Latin-1 para suas minúsculas. A validação do domínio usa `COLLATE "C"`; não depende do `lower()` da instalação. O domínio permitido após trim é ASCII imprimível U+0020..U+007E e letras U+00C0..U+00D6, U+00D8..U+00F6, U+00F8..U+00FF. Os testes com colunas `COLLATE "C"` comparam todos esses caracteres com Java/Locale.ROOT, além de username/e-mail acentuados e todos os controles representáveis nas extremidades. Acentos não são removidos; não há normalização NFC/NFD.

Qualquer outro caractere, inclusive controles internos, espaço não separável, marcas combinantes, `İ` ou letras gregas, aborta o backfill e exige análise humana. Isso é um limite seguro da **migração**, não uma nova restrição de cadastro da aplicação: não se presume equivalência de todo Unicode entre PostgreSQL e Java. U+0000 não é representável em `text` PostgreSQL; não há alegação de teste desse valor. Dados fora do domínio não são descartados nem transliterados. Extensões futuras exigem prova de equivalência antes de ampliar o domínio.

Os testes executam o arquivo SQL completo sobre esquema legado mínimo, separado do esquema JPA. Verificam os dois índices com duplicatas diretas (SQLSTATE 23505), duplicados de username/e-mail normalizados, preservação dos valores legados após aborto e rollback também quando a falha ocorre depois do DDL. O esquema legado mínimo não equivale a uma cópia de dados reais.

## Evidência de concorrência e entrega

`RecuperacaoSenhaTests` grava diretamente perfis em colisão de usuário e e-mail e exige `DataIntegrityViolationException`. O teste de edição coloca uma barreira depois de duas consultas reais que retornaram o usuário ou e-mail disponível; somente então ambas as transações avançam. Exige duas pré-checagens vazias, um commit, uma violação de unicidade e a conservação do perfil perdedor. Na disputa de e-mail, também confere os e-mails das contas e suas chaves em Perfil após o rollback do perdedor. Executa em H2 e, por herança, em PostgreSQL. Não depende da janela do bcrypt nem aceita conflito de pré-checagem como prova da disputa.

Controles negativos em cópias temporárias das fontes removem os índices e classificam 4xx como incerto: os testes novos falham. Não houve reversão do candidato vivo. Esses REDs demonstram capacidade de detectar regressão; não são alegados como defeitos de produção existentes. O RED da migração foi obtido contra o SQL herdado real.

OneSignal, Mailgun e Brevo têm assertions de tipo exato: 4xx exceto 408 resulta em `MailSendException` simples; 408, 5xx, timeout e sucesso sem ID resultam em `EntregaIncerta`. Os testes conservam verificações de ausência de dados privados sintéticos na exceção, de causa remota e de retry. Brevo usa também servidor HTTP loopback real e timeout real. A implementação Java já correspondia ao contrato; somente seu comentário sobre OneSignal estava desatualizado.

## Limites de validação

A execução viável inicial expôs uma corrida no helper assíncrono herdado: consultar apenas threads ativas/fila pode observar zero entre a submissão e o início da tarefa. O harness agora conta tarefas no `TaskDecorator`, desde a submissão até o término, incluindo o commit. A falha original ficou preservada; assertions de envio e de tokens foram mantidas.

O contexto JPA de recuperação varre também entidades fora deste bloco. No PostgreSQL, a geração da tabela não utilizada `onboarding_respostas` emite aviso por `nvarchar(max)`, incompatível com PostgreSQL. Esse modelo não foi alterado: não é necessário aos testes de credenciais nem à migração executada. Portanto a evidência **não** declara compatibilidade de todo o esquema backend com PostgreSQL; o aviso integral está nos XML. A suíte ampla dos demais domínios continua usando seus ambientes de teste existentes.

BH-003/004/005/006 foram reexecutados em H2 e PostgreSQL nesta tentativa. A identidade entre papéis, invalidação por credenciais, unicidade, consumo concorrente e entrega incerta permanecem candidatos locais; não se declara entrega externa ou produção.

**BH-009: verificado localmente em PostgreSQL 18.3.** O teste prova `transaction_read_only=on` e que `FOR UPDATE` falha nesse modo. Emissão pelo serviço/adaptador local, validação MVC 204 repetida sem consumo e resgate único, inclusive concorrente, passam no banco real. O código herdado já separa a consulta de validação do bloqueio de resgate; não exigiu alteração fora dos caminhos permitidos. Isso substitui VERIFY_FIRST somente para o ambiente local testado.

`CredenciaisPostgresTests` usa exclusivamente `HIPATEC_TEST_POSTGRES_*`, exige URL coerente com host/porta/banco loopback e não usa fallback H2. Ausência do host torna a integração opcional em outros ambientes; com o host presente, variáveis restantes ausentes, conexão inválida ou versão diferente falham. Seus testes de migração/PostgreSQL não foram pulados. O teste SMTP herdado pode ser pulado independentemente do banco.

`RtdbSdkTests` exige `FIREBASE_DATABASE_EMULATOR_HOST`; sua ausência continua pré-requisito separado. A suíte viável é seleção explícita das demais classes, sem editar/desativar/mockar esse teste. Skips SMTP e RTDB são discriminados no relatório e nos XML. BH-007 e BH-008 ficam fora deste bloco; frontend e navegador não foram usados. Nenhuma revisão Claude/Hermes, aprovação visual ou produção é declarada nesta continuação.

## Continuação 016: fronteira SQL e lifecycle

Os casos `migracaoInstalaAmbosIndicesERejeitaDuplicataDireta` e `migracaoFalhaDepoisDoDdlTambemReverteColunasEDados` são **caracterização**, acrescentados depois do RED original da 015. Não se atribui RED retroativo a eles. Os novos casos de vínculo e backfill também caracterizam o SQL herdado correto; o controle negativo de e-mail retira somente a unicidade de `Perfil.emailIdentidade` em cópia temporária para provar a sensibilidade da disputa.

Além do esquema mínimo `text COLLATE "C"`, mantido para os testes de domínio e falha tardia, os novos testes executam integralmente `hipatec/src/test/resources/integracao-real-legado.sql`. Essa fixture local já versionada no candidato define `estudante.email` e `mentora.email` como `varchar(255) UNIQUE`, `perfil.usuario` como `varchar(255)`, IDs/vínculos inteiros com FKs e `recuperacao_senha` com ID varchar(40), papel varchar(10), token varchar(64), timestamps e versão bigint. Não foi alterada nem apresentada como baseline de produção. Os casos de estudante e mentora usam o mesmo ID numérico em tabelas distintas. Conferem aborto por e-mail cruzado, ausência/duplicação de vínculo por papel e perfil ligado aos dois papéis, com comparação integral das linhas antes/depois do rollback. O caminho válido confere o UPDATE de mentora, e-mail original preservado, versão inicial zero e tamanhos das chaves novas no catálogo.

**VERIFY_FIRST — DDL canônico insuficiente:** `database/migrations` referencia as tabelas base de conta/perfil, mas não contém sua criação completa. `hipatec/sql/sprint2-autenticacao.sql` é alteração para SQL Server, não baseline PostgreSQL. A fixture sintética e os modelos JPA são fronteiras locais distintas; não provam collation, constraints, tamanhos, dados ou equivalência do schema real. Antes de aplicação autorizada, obter o DDL completo do alvo e verificar as quatro tabelas, vínculos, índices existentes, larguras 100/254/64, nulabilidade, collation e o domínio dos dados. A execução 016 não fecha esse VERIFY_FIRST de produção.

Antes de qualquer DDL do harness, a conexão exige host loopback literal, URL coerente sem parâmetros adicionais, nome de banco no formato estrito `hipatec_attempt[0-9]+` ou `hipatec_test_[0-9]+` e versão exatamente 18.3 (sufixo de distribuição permitido; 18.30 recusado). Os testes negativos da guarda usam argumentos em memória, sem conectar a alvos inadequados. HOST presente continua exigindo execução real ou falha, nunca fallback/skip do PostgreSQL.

O lifecycle registra somente nomes UUID que a execução criou. Após fechar o contexto JPA, remove esses schemas e consulta `pg_namespace` para confirmar ausência; o mesmo ocorre em `finally` nos testes SQL, inclusive na falha sintética do callback. Um shutdown hook tenta novamente os schemas ainda registrados se o lifecycle falhar. Interrupção forçada do processo (SIGKILL), indisponibilidade do banco ou perda de permissão podem impedir limpeza: não se promete garantia nesses casos. Não há remoção por prefixo nem limpeza de schemas alheios. O vazamento herdado foi reproduzido e o único schema dessa reprodução foi removido pelo UUID registrado na evidência.


## Continuação 017 — provas locais e pendências adjudicadas

Evidência: `../../.hermes-local/codex-bug-hunt-20261115/new-loop/attempt-017-evidence/`.
A guarda de vínculo duplo agora recebe exatamente um perfil por conta, ligado simultaneamente à estudante e mentora. O controle negativo retira somente esse predicado do SQL em memória de uma cópia temporária do teste: o aborto deixa de ocorrer. O arquivo de migração permanece intacto; não se atribui RED retroativo ao SQL correto.

A comparação executável usa o mesmo PostgreSQL descartável para ler os catálogos do schema migrado e do schema criado pelo Hibernate. Compara tipos/larguras, nulabilidade e defaults de email/senha/versão das duas contas, usuario/usuario_identidade/email_identidade de perfil e credenciais_hash. `usuarioIdentidade` é o nome atual da chave de usuário (não há coluna `usuario_chave`). Confere os dois índices únicos, válidos, prontos, simples e sem predicado. Há uma diferença explícita: versões migradas são `bigint NOT NULL DEFAULT 0`; no DDL Hibernate são `bigint` anuláveis sem default, inicializadas pelo JPA ao persistir. O teste exige essa diferença, não declara igualdade total. O controle negativo de largura do hash deve falhar. VERIFY_FIRST do DDL e dos dados reais continua obrigatório.

A auditoria automática pós-classe consulta todos os UUIDs efetivamente criados, depois do fechamento JPA e do cleanup, antes do shutdown hook. Retirar o cleanup reprova a classe. O hook é somente recuperação adicional; a auditoria JDBC final externa permanece independente. Não há DROP por prefixo.

Pendências com destino explícito, sem decisão de produto inventada:

- **DECISAO_HUMANA — administrador:** o cadastro público ainda permite email igual ao de uma conta administrativa separada. Caracterização em H2/PostgreSQL preserva esse fato. O responsável pelo contrato de identidade deve decidir se o namespace administrativo entra na regra global e como tratar colisões existentes; não fechar antes disso.
- **DECISAO_HUMANA — versão:** mudança somente de nome incrementa `@Version` e invalida o link, mesmo sem mudar email/senha. A caracterização confirma. O responsável por identidade/recuperação deve decidir se amplia a validade; conservamos o comportamento seguro documentado e a proteção contra escrita concorrente.
- **Risco seguro aberto — janela de emissão:** edição de senha comitada enquanto o envio está bloqueado produz token persistido já inválido. Reprodução determinística com latch; senha nova permanece. Destino: contrato de recuperação decidir tolerância/reemissão antes de alterar a ordem transacional ou envio. Solicitar novo link é a recuperação disponível; não há reenvio automático.
- **SMTP conservador, não fechado:** `MailSendException` com causa de conexão recusada, DNS ou destinatário rejeitado continua `EntregaIncerta`, com tipo exato testado e sem propagar detalhes. Uma rejeição de destinatário pode coexistir com destinatário aceito; causas genéricas não provam a etapa de entrega. Autenticação/parse continuam rejeição comprovada. Destino: prova do transporte SMTP real, incluindo falha antes de DATA e aceite parcial, antes de estreitar a classificação. Não descartar um token possivelmente entregue com base somente em causas genéricas. Entrega externa continua não provada.

Os métodos mortos `buscarEstudantePorUsuario`/`buscarMentoraPorUsuario` foram removidos após busca sem consumidores. Nenhuma regra de identidade ou envio em produção mudou nesta continuação.


## Continuação 018 — limites explícitos do harness

A comparação de catálogos é **parcialmente sintética**: `estudante.email/senha`, `mentora.email/senha` e `perfil.usuario` vêm da fixture base, não da migração. A migração cria `versao_credenciais` nas duas contas, `recuperacao_senha.credenciais_hash`, `perfil.usuario_identidade` e `perfil.email_identidade`, além dos dois índices de identidade. Igualdade nas colunas base prova fixture versus JPA, não equivalência com produção; VERIFY_FIRST permanece.

Correção da redação do relatório 017: a guarda de vínculo duplo usa a mensagem SQL compartilhada `Vinculo conta/perfil ausente ou ambiguo`. O isolamento do predicado é demonstrado pelos dados (um perfil por conta) e pela mutação, não por uma “mensagem específica”. O relatório anterior permanece imutável.

O harness PostgreSQL aceita somente o host literal `127.0.0.1`; `localhost` é recusado em memória, antes de conexão. Eventos usa diretório temporário JUnit por teste, removido após o fechamento dos contextos; o caminho autorizado é passado explicitamente ao harness e validado antes de abrir H2. Não abre prévia. Evidências: `../../.hermes-local/codex-bug-hunt-20261115/new-loop/attempt-018-evidence/`.


## Continuação 019 — diretório descartável e renderer

`hipatec.eventos.test-directory` representa um diretório descartável criado para a execução, nunca um diretório de prévia ou banco existente. A CLI cria esse diretório com `createDirectory` (recusa se já existe). No JUnit, `@TempDir` cria o diretório, registrado ainda vazio antes de abrir H2. A autorização fica somente na memória da execução: `servir`/`verificar` podem reabrir a fixture durante essa execução, mas outra invocação da CLI não adota um diretório anterior. Permanecem a recusa de sobrescrita, symlink e caminho externo. Essa restrição é intencional; não use o harness para reabrir bancos de prévias. JUnit remove seus diretórios após fechar os contextos.

O renderer entrega documento HTML completo e poderia alojar metas `color-scheme`/`supported-color-schemes`. Nesta rodada elas não foram adicionadas: seriam indicações ao cliente, sem comprovação local de suporte ou de contraste sob inversão forçada. Fundo branco e cores inline permanecem; `bgcolor` se restringe a tabela/células. Homologação Gmail/Outlook e aceite visual humano seguem pendentes. Não foi produzido preview nem alegado bloqueio de inversão de cores.
