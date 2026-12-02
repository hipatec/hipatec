# Catálogo estrutural observado, sem dados

DDL01–04 obtido somente de metadados PostgreSQL em 02/12/2026: 13 tabelas,108 colunas,34 índices. Nenhuma linha, credencial ou posição corrente de sequência. MD5 conferido com servidor; preservado byte a byte. Não é backup nem fixture de contas reais. Testes substituem somente o qualificador public pelo schema descartável próprio e inserem população sintética.

01-sequences.sql:49165ac02cddd7abf60f8266f5cdf4d9
02-tables.sql:3fed962254c1dae67d8b1a28a7221c33
03-constraints.sql:0d3ab642d5a0d0a7b7e5ee4556923fa8
04-indexes.sql:a92894638ca44bff71f946e7967b05bb

Não reaplicar as cinco migrações base anteriores a20261114: já representadas no catálogo. Aplicar pendentes desde20261114 em ordem lexical, incluindo20261202_onboarding_estudante_bigint.sql, depois sql/vaga-autoria.sql. O teste usa ddl-auto=validate, sem geração ORM da base.
