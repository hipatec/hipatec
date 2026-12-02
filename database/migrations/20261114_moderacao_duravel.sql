-- Continuação LOCAL da fase 2. Aplicar após 20261114_admin_moderacao_exclusao.sql.
-- Registros antigos são pendentes: não inferir sucesso de remoção de um registro legado.
BEGIN;
ALTER TABLE moderacao ADD COLUMN status VARCHAR(10) NOT NULL DEFAULT 'PENDENTE'
    CHECK (status IN ('PENDENTE', 'CONCLUIDA'));
ALTER TABLE moderacao ADD COLUMN concluido_em TIMESTAMPTZ;
COMMIT;
-- Sem DROP no rollback: preservar intenções, evidências e trilhas.
