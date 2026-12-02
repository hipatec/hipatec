-- Ampliação PostgreSQL comprovada pelo catálogo observado em 02/12/2026.
-- Executar no schema explicitamente selecionado (produção: public), após backup
-- qualificado. Não altera IDs, nulabilidade, FK ou índices; nunca faz narrowing.
BEGIN;
DO $$
DECLARE
    alvo_schema text := current_schema();
    alvo regclass;
    tipo oid;
    modificador integer;
BEGIN
    IF alvo_schema IS NULL OR alvo_schema = 'information_schema' OR alvo_schema LIKE 'pg_%' THEN
        RAISE EXCEPTION 'Schema de aplicação inválido para onboarding_respostas';
    END IF;
    alvo := to_regclass(format('%I.onboarding_respostas', alvo_schema));
    IF alvo IS NULL OR NOT EXISTS (SELECT 1 FROM pg_class WHERE oid = alvo AND relkind = 'r') THEN
        RAISE EXCEPTION 'Tabela onboarding_respostas ausente ou inesperada no schema %', alvo_schema;
    END IF;
    -- Mantém a inspeção e a alteração sob o mesmo lock; não resolve via fallback do search_path.
    EXECUTE format('LOCK TABLE %I.onboarding_respostas IN ACCESS EXCLUSIVE MODE', alvo_schema);
    SELECT atttypid, atttypmod INTO tipo, modificador FROM pg_attribute
      WHERE attrelid = alvo AND attname = 'estudante_id' AND attnum > 0 AND NOT attisdropped;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Coluna estudante_id ausente no schema %', alvo_schema;
    END IF;
    IF modificador <> -1 OR tipo NOT IN ('pg_catalog.int4'::regtype, 'pg_catalog.int8'::regtype) THEN
        RAISE EXCEPTION 'Tipo inesperado para onboarding_respostas.estudante_id: %', format_type(tipo, modificador);
    END IF;
    IF tipo = 'pg_catalog.int4'::regtype THEN
        EXECUTE format('ALTER TABLE %I.onboarding_respostas ALTER COLUMN estudante_id TYPE bigint', alvo_schema);
    END IF;
    -- bigint já existente é NOOP após validação. Nenhum UPDATE/backfill.
END;
$$;
COMMIT;
