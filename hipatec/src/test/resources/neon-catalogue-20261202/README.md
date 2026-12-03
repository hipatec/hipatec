# Catálogo estrutural observado, sem dados

DDL01–04 obtido somente de metadados PostgreSQL em 02/12/2026, com correção confirmada posteriormente: `mentora.data_cadastro` existe como `timestamptz` anulável com `DEFAULT CURRENT_TIMESTAMP`; o catálogo local ainda não registra a definição da trigger de imutabilidade. 13 tabelas,109 colunas. Nenhuma linha, credencial ou posição corrente de sequência. Não é backup nem fixture de contas reais. Testes substituem somente o qualificador public pelo schema descartável próprio e inserem população sintética.

01-sequences.sql:49165ac02cddd7abf60f8266f5cdf4d9
02-tables.sql:83b377e2af8a794603971b40d72b0059
03-constraints.sql:0d3ab642d5a0d0a7b7e5ee4556923fa8
04-indexes.sql:a92894638ca44bff71f946e7967b05bb

Não reaplicar as cinco migrações base anteriores a20261114: já representadas no catálogo. Para administração no catálogo observado, aplicar somente `20261203_administrador_schema.sql`; não executar os quatro artefatos locais supersedidos `20261114_admin_moderacao_exclusao.sql`, `20261114_moderacao_duravel.sql`, `20261114_denuncia_intencao_remocao.sql` e `20261115_evidencia_integral.sql`. As demais pendências exigem plano reconciliado próprio. O teste usa ddl-auto=validate, sem geração ORM da base.
