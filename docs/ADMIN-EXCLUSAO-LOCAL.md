# Administração mínima, moderação e exclusão de conta — contrato LOCAL (2026-11-14)

Estado: implementado e testado só em ambiente local isolado. **Não aplicado em produção.** Decisões abaixo são locais e revisáveis por humano; nada aqui é parecer jurídico nem política de retenção definitiva.

## Administração
- Conta própria em `administrador` (e-mail, hash bcrypt, `ativo`). Login em `POST /auth/login` com `role=administradores`; sessão recebe `ROLE_ADMIN`. Nenhuma mentora/estudante vira admin por nome, e-mail ou flag; não existe endpoint de cadastro de admin.
- Provisionamento: somente operador, direto no banco. Local: fixture **TEST** gerada em runtime, senha aleatória em arquivo privado 0600 fora do Git. Nenhum hash/credencial de admin versionado.
- `/admin/**` exige `ROLE_ADMIN` (filtro) e o serviço revalida o papel; a sessão é revalidada a cada requisição (admin inativado ou com senha trocada perde a sessão). Contas de administração não têm perfil: não publicam, não comentam, não criam eventos/mentorias e não usam `/auth/conta/excluir`.
- Mentoras: `GET /admin/mentoras` (situação derivada: PENDENTE/APROVADA/RECUSADA/REVOGADA + trilha) e `POST /admin/mentoras/{id}/decisoes {acao, motivo}`. Transições: APROVAR de qualquer situação não aprovada; RECUSAR só de PENDENTE; REVOGAR só de APROVADA. Motivo obrigatório para recusar/revogar. Linha da mentora travada (`PESSIMISTIC_WRITE`); mesma decisão repetida é idempotente (sem nova linha); transição inválida → 409. Revogar derruba sessões abertas na próxima requisição. Trilha `decisao_mentora` é append-only pela aplicação e sem FK para mentora (sobrevive à exclusão da conta).
- Denúncias: `GET /admin/denuncias` (com evidência gravada pelo servidor no momento da denúncia) e `POST /admin/denuncias/{id}/decisao {decisao: MANTER|REMOVER, justificativa}`. Linha travada; repetir a mesma decisão é idempotente; decisão diferente depois → 409. A denúncia nunca é apagada; recebe `decisao`, `decidido_por`, `decidido_em`, `justificativa`.
- Moderação de conteúdo de terceiros: `POST /admin/moderacoes {postId, comentarioId?, motivo}` ou decisão REMOVER. A aba Conteúdos permite remover publicações/comentários sem denúncia, com motivo e confirmação, e retomar intenções pendentes.
- Remoção em três etapas: (1) transação SQL independente confirma intenção PENDENTE, ator, motivo e cópia da evidência; (2) RTDB remove idempotentemente; (3) outra transação SQL marca CONCLUIDA e conclui a denúncia, quando houver. `saveAndFlush` sozinho não é usado como garantia de commit. Se a etapa 1 falhar, o RTDB não é alterado. Falha/timeout verificado na etapa 2 ou falha no commit da etapa 3 deixa a intenção durável e pendente. Retry reutiliza a mesma evidência, ator e motivo, inclusive quando o conteúdo já não está publicado. Nenhum resultado incerto é anunciado como sucesso.
- Uma intenção por alvo (UNIQUE), com retomada concorrente idempotente. A denúncia é relida sob trava (refresh para evitar estado antigo do contexto JPA). MANTER é recusado se existe intenção de remoção para o mesmo alvo, inclusive criada diretamente ou por outra denúncia. Decisões anteriores MANTER continuam como histórico; uma remoção posterior por outra ação pode mudar a disponibilidade atual.
- `GET /admin/moderacoes` permite consultar pendências após restart; a retomada é manual pela tela/API, sem worker automático. Não há transação distribuída, mas a falha SQL após remoção não perde a cópia durável nem a trilha. A prova local injeta falha de conclusão SQL após remoção RTDB e verifica retry.

### Garantias adicionais de moderação
- Remoção de comentário grava `comentariosModerados/<id> = true` e apaga o comentário na mesma transação RTDB. O marcador não contém texto/nome/foto e não entra na contagem. Retry com o mesmo identificador, mesmo com texto diferente, recebe 409. O endpoint de criação também consulta a intenção SQL para cobrir registros anteriores ao marcador e remoções pendentes; a transação RTDB resolve a corrida entre criação e remoção novas.
- Repetir moderação já CONCLUIDA reaplica a remoção idempotente e reconcilia denúncia pendente, reparando estados históricos deixados pela versão anterior sem trocar a evidência/ator/motivo.
- Cada denúncia com decisão REMOVER registra `remocao_moderacao_id`, `remocao_solicitada_por`, `remocao_solicitada_em` e `remocao_justificativa` antes do efeito RTDB, inclusive quando reutiliza moderação direta ou de outra denúncia. Sua evidência permanece na própria denúncia; evidência/ator/motivo da moderação não são substituídos. Retry preserva os dados do primeiro pedido da decisão.
- Retomar pela aba Conteúdos conclui todas as denúncias com intenção associada na mesma transação da moderação, usando a autoria/motivo de cada decisão. Falha de commit reverte todas as conclusões, preservando as intenções previamente confirmadas. A ordem de travas é moderação → denúncias; novas associações usam a mesma trava de moderação, evitando conclusão concorrente parcial. Uma decisão nova reabre a pendência para que continue visível se falhar a conclusão.
- Migração do legado copia somente o vínculo já conhecido por `moderacao.denuncia_id` e sua trilha original. Pedidos que a versão antiga perdeu não têm autoria recuperável: nenhuma intenção é inventada para denúncias apenas por compartilharem o alvo. Essas denúncias exigem nova decisão explícita. O fallback de reconciliação conserva o vínculo legado conhecido.

## Exclusão de conta
- `POST /auth/conta/excluir {senha, confirmacao:"EXCLUIR"}`: somente a titular logada, CSRF obrigatório, senha atual (bcrypt), confirmação digitada. Limite de tentativas por IP igual ao login. Linha da conta travada.
- `POST /auth/conta/excluir-sem-sessao {role,email,senha,confirmacao}`: caminho para titulares sem sessão, inclusive mentoras pendentes, recusadas e revogadas. CSRF e limite de tentativas continuam obrigatórios; autenticação por senha resolve o id no servidor e a senha é novamente conferida sob trava antes do DELETE. Não concede acesso de mentora. Disponível na tela de login.
- Resultado incerto (rede/5xx) permanece incerto: sessão ausente ou login recusado não comprova exclusão. Sucesso é anunciado somente após resposta de exclusão confirmada.
- Remove: linha de `estudante`/`mentora` (nome, e-mail, hash, nascimento), `seguimento` nos dois sentidos, `evento` da pessoa, `inscricao_mentoria` e `onboarding_respostas` (estudante), `recuperacao_senha`. A sessão atual é invalidada; outras sessões caem porque a conta não existe mais.
- Mantém (decisão revisável): `perfil` com o mesmo id, anonimizado (`usuario = conta-excluida-<id>`, sem bio/foto/fundo, sem vínculo com a conta), porque publicações/comentários no RTDB, denúncias e vagas apontam para ele. Publicações públicas continuam visíveis como conta excluída; curtidas/republicações feitas pela pessoa continuam contadas. Denúncias feitas ou recebidas e trilhas de moderação são preservadas como evidência.
- As respostas públicas de posts (feed, por autora, republicados, originais aninhados) e comentários projetam foto/nome a partir do perfil SQL atual, em consulta em lote; não confiam nas cópias antigas do RTDB. Perfil ausente não expõe a cópia; falha SQL falha a leitura, sem fallback com identidade antiga. Exclusão confirmada torna leituras seguintes anônimas. Cópias históricas no armazenamento RTDB e evidências administrativas não são expurgadas por este fluxo: acesso direto ao RTDB deve permanecer fechado ao público; expurgo físico e retenção continuam decisões pendentes, sem alegação jurídica.
- Mentora com conteúdos vinculados: remove cursos, mentorias, encontros vinculados e inscrições dessas mentorias na mesma transação. As contas das estudantes inscritas permanecem. Esta remoção é explicitada na confirmação UI; decisão local revisável, sem transferência implícita.
- Tombstone: trigger `AFTER DELETE` em `estudante` e `mentora` grava em `conta_excluida` somente `origem`, `origem_id`, `excluido_em` (timestamptz/UTC). Nada de senha, hash, token, e-mail, nome, foto ou payload. Mesma transação: rollback desfaz ambos. A aplicação confere o tombstone antes do commit; sem ele (trigger ausente) a exclusão é desfeita. `conta_excluida` é somente inclusão (UPDATE/DELETE bloqueados). IDs de contas excluídas não são reutilizados: além da sequência não voltar, trigger `BEFORE INSERT/UPDATE OF id` rejeita id já registrado.
- Não há restauração de conta excluída. Política de retenção do tombstone e das evidências **não definida**: nada é expurgado automaticamente.

## Migração
`database/migrations/20261114_admin_moderacao_exclusao.sql`, seguida de `20261114_moderacao_duravel.sql` e `20261114_denuncia_intencao_remocao.sql` — manual, uma vez, em transação; falha se objetos já existem. Reversão = voltar a versão da aplicação preservando tabelas/trilhas/tombstones (sem DROP).

## Como verificar localmente
Testes `AdminContaTests` (H2, trigger H2 equivalente). Prova em PostgreSQL 18 real e HTTP ponta a ponta: scripts `pg18-tombstone-test.sql` e `fase2-http.py` na pasta de evidências da fase 2 (fora do Git), contra container e API isolados (`127.0.0.1:18532`, `127.0.0.1:18596`).


### BLOCO4-FIX — autoridade, limites e evidência

A tela restrita não invalida a sessão pelo relógio do dispositivo: a validade absoluta continua
sendo aplicada pelo servidor, inclusive no envio da exclusão. Abertura e cancelamento movem
foco depois da renderização dos controles, sem atraso arbitrário.

Login reserva origem e identificador antes da conta canônica. Esgotar a chave canônica retorna
401 com o mesmo contrato de credencial inválida, tanto para email quanto para usuário, mesmo
com senha correta. Origem/identificador mantêm 429 e sua própria janela de 20 tentativas;
requisições negadas pela chave canônica também contam na origem. Exclusão mantém os limites
por origem e conta e exige principal restrito revalidado. Contadores continuam locais à instância.

O bootstrap SessaoRestritaLocal é parcial: PostController, VagaController, PerfilController e
onboarding não estão registrados. Os 403 dessas famílias demonstram deny-default no middleware,
não integração dos controllers ausentes. As defesas Acesso têm testes diretos separados. Feed
não está integrado neste laboratório.

Testes adicionais inspecionam preflight permitido/negado com sessão restrita e Set-Cookie real
Secure/HttpOnly/SameSite=None num servidor descartável separado. A inspeção HTTP de Set-Cookie
não prova aceitação de cookies cross-site por um browser HTTPS; esse gate permanece explícito.
Evidências, tentativas RED/GREEN, limites e handoff: `.hermes-local/correcoes-reconciliadas-20261126/block4-fix/`.
