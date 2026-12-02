-- LOCAL: ampliação sem perda de registros; aplicar depois das migrações de moderação/denúncia.
-- Não reconstitui sufixos já descartados por versões anteriores. Não reduzir a coluna no rollback.
BEGIN;
ALTER TABLE moderacao ALTER COLUMN evidencia TYPE TEXT;
ALTER TABLE moderacao ADD COLUMN IF NOT EXISTS evidencia_integral TEXT;
ALTER TABLE denuncia ALTER COLUMN evidencia TYPE TEXT;
COMMIT;
