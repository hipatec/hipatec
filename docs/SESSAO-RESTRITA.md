# Sessão restrita para exclusão própria — BLOCO4 / P01

Contrato local autorizado em 26/11/2026. Não altera schema, conta única ou papel; não ativa prévia nem produção.

`POST /auth/login` continua exigindo CSRF e as credenciais existentes. Credencial inválida retorna 401 genérico; 403 não indica situação de cadastro. Mentora aprovada, estudante e administrador conservam `{id, role}`. Mentora pendente, recusada ou revogada recebe apenas `{escopo: "EXCLUSAO_RESTRITA", situacao, expiraEm}`. A situação vem da mesma função que interpreta a trilha administrativa. Identidade/hash/trilha ficam no principal do servidor, nunca no DTO restrito.

A autenticação restrita contém somente a autoridade `EXCLUSAO_RESTRITA`, sem ROLE_MENTORA, ROLE_ESTUDANTE ou ROLE_ADMIN. A regra central anterior aos matchers públicos/authenticated nega qualquer rota fora desta lista exata de método/caminho:

- `GET /auth/restrita`: estado mínimo; não fornece perfil nem identificadores.
- `GET /auth/csrf`: token para operações permitidas.
- `POST /auth/restrita/excluir`: senha atual e confirmação literal `EXCLUIR`.
- `POST /auth/logout`: término idempotente, inclusive anônimo/revogado, com CSRF obrigatório.

`/auth/session` permanece exclusivo de sessão plena. `/auth/conta/excluir-sem-sessao` não possui controller nem autorização pública. `Acesso.atual`, `perfil` e `proprio` rejeitam o principal restrito, mesmo quando chamados diretamente por um serviço. As respostas de erro usam o dispatcher de erro já existente, sem conceder acesso a dados privados.

A sessão anterior é invalidada no login; o CSRF é removido e regenerado na consulta seguinte. Políticas de cookies Secure/HttpOnly/SameSite e CORS existentes não foram relaxadas. HTTP sem Secure é usado apenas no laboratório loopback. A revalidação ocorre no filtro anterior a CSRF/autorização: existência da conta, hash atual, situação, última decisão administrativa e prazo absoluto. O prazo é cinco minutos desde a emissão, sem renovação por atividade. A alteração da trilha invalida mesmo quando a conta volta ao estado anterior. Sessões antigas de mentora sem snapshot da trilha exigem novo login; aprovação nunca promove uma restrita. Sessão plena revogada precisa autenticar novamente.

A exclusão usa a identidade do principal e a transação existente de ContaService. Depois da trava pessimista compartilhada com AdminService, existência/hash/estado/prazo são novamente conferidos antes da senha atual e da confirmação. Corrida com aprovação ou troca de senha não autoriza exclusão por sessão obsoleta. Duas exclusões deixam uma única remoção/tombstone. São preservados anonimização, remoção de vínculos e rollback se faltar o trigger; esta alteração não promete apagamento físico de cópias externas ou backups. O endpoint retorna 204 somente após sucesso da transação, limpa CSRF e encerra sessão.

Limites existentes de 20 tentativas por 15 minutos são aplicados atomicamente por origem TCP, identificador normalizado e identidade canônica no login. E-mail e usuário da mesma conta compartilham a janela, inclusive quando a senha está errada; a chave interna não é devolvida à cliente. A exclusão restrita limita origem e conta do principal. Não confia em X-Forwarded-For da cliente. O contador continua local por instância, não distribuído: a operação em múltiplas instâncias exige um contador compartilhado antes de escalar. Limites não são desabilitados no runtime; testes que reutilizam fixtures reiniciam apenas a janela entre casos independentes.

Frontend: sucesso restrito descarta estado anterior e navega exclusivamente para `/conta-restrita`, ignorando retorno privado. Guard pleno recebe 403, consulta estado restrito e redireciona; guard de visitante evita loop de login. A rota restrita revalida no servidor e não possui navbar. Mostra a situação e apenas excluir/sair; confirmação pede senha e EXCLUIR, cancela limpando campos e bloqueia submissões duplicadas. Expiração/revogação limpa dados locais. Exclusão/logout confirmados limpam AuthService e recarregam a página de login, descartando caches em memória. Timeout/erro de rede não é tratado como exclusão confirmada. Não houve redesign de login ou Configurações.

## Prova e laboratório

`SessaoRestritaHttpTests` exige PostgreSQL18.3 descartável em loopback19839, banco `hipatec_test_4261126`. Falta de ambiente é falha, não skip. Cada execução cria e remove somente seu schema `block4_UUID`, aplica fixture e migrações do repositório e inicia Hibernate validate. Usa socket HTTP real, cookies/CSRF reais e persistência real, sem mock de repositórios/serviços. Inclui os três estados, senha errada, confirmação, CSRF/rotação, prazo absoluto, alteração de senha, decisões administrativas, concorrência e isolamento por famílias/verbos. A mudança de origem TCP real comprova limite da conta entre endereços. Testes legados continuam cobrindo sessões plenas e logout revogado.

`SessaoRestritaLocal` é bootstrap exclusivamente de teste, com banco/schema permitidos explicitamente e validação Hibernate. `--seed` cria um schema novo e atores sintéticos; falha se já existir. Sem esse argumento, apenas serve o schema informado. Não carrega application.properties nem .env. Não é substituto do runtime completo: seu escopo é auth, administração de mentoras e domínios JPA importados, sem feed/upload/provedores remotos. Instruções exatas, ownership, logs e resultados desta rodada ficam em `.hermes-local/correcoes-reconciliadas-20261126/block4/`. Revisão Claude e QA browser Hermes são gates independentes e não são declarados por estes testes.
