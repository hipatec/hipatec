# Administrador — migração local e provisionamento seguro

## Manifesto da candidata local

| Artefato | SHA-256 |
| --- | --- |
| `database/migrations/20261203_administrador_schema.sql` | `da83ac12bcf4469d37e63dadde218e9c2aaf395bf9cbc6ccc445ae383f6504db` |
| `hipatec/src/test/java/com/solucao/hipatec/AdministradorSchemaMigrationPostgresTests.java` | `0bd9a7258b35213dee9a1c28d20e007ea8f9400de3bd252446397e9534ba093f` |

A migração é aditiva e transacional. Ela cria `administrador` se ainda não existir, valida o contrato de colunas/identity, exige e-mail não vazio, cria/valida unicidade por `lower(email)` e instala o trigger de proteção.

A tentativa de `DELETE` ou de transição `ativo=true` para `false` do último administrador ativo falha com `P0001`. Mudanças concorrentes usam advisory transaction lock; a concorrente que aguardou recebe `40001` e deve recomeçar a transação, reavaliando o estado confirmado. Para eliminar a anomalia de snapshot, a própria trigger recusa remoção/desativação sob isolamento diferente de `READ COMMITTED` com `40001`. Com zero administradores não há linha a excluir/inativar: a migração deliberadamente não fabrica um operador.

Não há rota de criação, desativação ou exclusão administrativa em `AdminController`; portanto não foi adicionada uma superfície de mutação na aplicação. A garantia está no banco para qualquer SQL/JPA futuro. As rotas existentes continuam protegidas por `ROLE_ADMIN` e a sessão revalida `ativo`.

## Ordem reconciliada para o catálogo observado

Para o catálogo observado de 13 tabelas, o único artefato administrativo é `20261203_administrador_schema.sql`. Executar seus bytes em uma transação no schema já confirmado cria `administrador`, `decisao_mentora`, `moderacao` e somente as colunas aditivas de `denuncia`; ele não cria FKs novas de administração. Não executar em produção os quatro artefatos locais supersedidos: `20261114_admin_moderacao_exclusao.sql`, `20261114_moderacao_duravel.sql`, `20261114_denuncia_intencao_remocao.sql` e `20261115_evidencia_integral.sql`. As demais migrações pendentes devem ser reconciliadas em plano separado contra o catálogo efetivo; esta decisão não autoriza seu DDL.

## Pré-requisito para o primeiro acesso

Produção hoje pode receber a tabela sem receber uma conta. O login administrativo permanece indisponível até o primeiro provisionamento, que exige uma pessoa operadora autorizada.

1. Concluir os gates separados de cutover: preflight somente leitura, backup/restauração isolada, bloqueio de escritores, autorização explícita de DDL e readback estrutural. Este artefato não autoriza nenhum desses passos.
2. A operadora escolhe o e-mail e gera a senha fora do chat e fora do repositório. A senha deve entrar apenas no gerenciador de senhas/cofre aprovado ou em um mecanismo de execução segura que entregue ao operador o hash bcrypt; nunca em `.env`, logs, ticket, terminal compartilhado ou histórico da conversa.
3. Após o hash ser produzido pelo mecanismo aprovado, a operadora executa uma única inserção parametrizada na conexão administrativa segura, com e-mail e hash fornecidos somente naquele mecanismo. A migração não contém e não deve ganhar valores de bootstrap.
4. Em seguida, verificar somente agregados/booleans permitidos: uma conta ativa existe, o formato do hash é aceito pelo login e um login via cofre chega a `ROLE_ADMIN`; não imprimir e-mail, hash ou senha. Registrar a execução no journal privado do cutover.
5. Criar ao menos um segundo administrador ativo antes de qualquer futuro fluxo de desativação/exclusão. O banco permite remover/desativar um entre vários, mas recusa o último ativo.

## Relações existentes

Não foram adicionadas FKs de `decisao_mentora` ou `moderacao` para `administrador`. A produção observada não possui essas tabelas/relações e adicionar FKs agora pode bloquear em dados órfãos ou alterar retenção de trilhas. Isso requer inventário de órfãos, decisão de retenção e autorização de cutover próprios; não é parte desta migração aditiva.
