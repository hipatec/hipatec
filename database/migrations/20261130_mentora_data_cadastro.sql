-- Migração manual incremental PostgreSQL. Aplicar uma vez no schema confirmado.
-- NÃO é evidência de schema Neon/produção. Coluna preexistente exige reconciliação
-- explícita de tipo/default/valores antes de qualquer aplicação futura; não usar IF NOT EXISTS.
BEGIN;
-- Evita duplicação semântica se outro ambiente já tiver uma grafia diferente.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid = 'mentora'::regclass
               AND NOT attisdropped AND lower(attname) IN ('data_cadastro', 'datacadastro')) THEN
        RAISE EXCEPTION 'Data de cadastro preexistente: reconciliar coluna, tipo, default e valores antes de migrar';
    END IF;
END;
$$;
-- Sem DEFAULT no ADD: as linhas anteriores continuam NULL, sem backfill.
ALTER TABLE mentora ADD COLUMN data_cadastro TIMESTAMPTZ NULL;
ALTER TABLE mentora ALTER COLUMN data_cadastro SET DEFAULT CURRENT_TIMESTAMP;
-- Protege também bulk JPQL/Criteria, native UPDATE e ON CONFLICT UPDATE.
-- INSERT SQL explícito é uma fronteira privilegiada (importação de legado, por exemplo).
CREATE FUNCTION preservar_mentora_data_cadastro() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.data_cadastro IS DISTINCT FROM OLD.data_cadastro THEN
        RAISE EXCEPTION 'data_cadastro de mentora não pode ser alterada' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_mentora_data_cadastro
BEFORE UPDATE ON mentora FOR EACH ROW EXECUTE FUNCTION preservar_mentora_data_cadastro();
COMMIT;
