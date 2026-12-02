-- Somente artefato local: aplicar apenas com escritores antigos parados e backup verificado.
-- Não decide qual conta legada conservar. Qualquer ambiguidade aborta a transação inteira.
BEGIN;
LOCK TABLE estudante, mentora, perfil, recuperacao_senha IN SHARE ROW EXCLUSIVE MODE;
-- Backfill independente de collation. Equivalente a trim().toLowerCase(Locale.ROOT)
-- apenas para ASCII imprimível e letras Latin-1 abaixo. Não presume equivalência Unicode:
-- outros caracteres (inclusive marcas combinantes) abortam, sem alterar dados.
-- PostgreSQL text não representa U+0000; Java trim remove U+0001..U+0020 nas pontas.
CREATE OR REPLACE FUNCTION pg_temp.hipatec_identidade(valor text) RETURNS text
LANGUAGE plpgsql IMMUTABLE STRICT AS $normalizar$
DECLARE
    chave text;
BEGIN
    chave := btrim(valor, (SELECT string_agg(chr(i), '' ORDER BY i) FROM generate_series(1,32) i));
    IF chave COLLATE "C" ~ '[^ -~À-ÖØ-öø-ÿ]' THEN
        RAISE EXCEPTION 'Identidade fora do dominio seguro do backfill; revisao humana necessaria.';
    END IF;
    RETURN translate(chave,
        'ABCDEFGHIJKLMNOPQRSTUVWXYZÀÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐÑÒÓÔÕÖØÙÚÛÜÝÞ',
        'abcdefghijklmnopqrstuvwxyzàáâãäåæçèéêëìíîïðñòóôõöøùúûüýþ');
END $normalizar$;
DO $$
BEGIN
    IF EXISTS (
        SELECT pg_temp.hipatec_identidade(email) FROM (
            SELECT email FROM estudante UNION ALL SELECT email FROM mentora
        ) contas GROUP BY pg_temp.hipatec_identidade(email) HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'Identidade ambigua: emails duplicados. Saneamento humano necessario; nenhum registro alterado.';
    END IF;
    IF EXISTS (SELECT pg_temp.hipatec_identidade(usuario) FROM perfil WHERE usuario IS NOT NULL
               GROUP BY pg_temp.hipatec_identidade(usuario) HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'Identidade ambigua: usuarios duplicados. Saneamento humano necessario.';
    END IF;
    IF EXISTS (SELECT 1 FROM estudante e WHERE
               (SELECT count(*) FROM perfil p WHERE p.id_estudante = e.id) <> 1)
       OR EXISTS (SELECT 1 FROM mentora m WHERE
               (SELECT count(*) FROM perfil p WHERE p.id_mentora = m.id) <> 1)
       OR EXISTS (SELECT 1 FROM perfil WHERE id_estudante IS NOT NULL AND id_mentora IS NOT NULL) THEN
        RAISE EXCEPTION 'Vinculo conta/perfil ausente ou ambiguo: revisar dados sem criar segunda identidade.';
    END IF;
END $$;

ALTER TABLE estudante ADD COLUMN IF NOT EXISTS versao_credenciais bigint NOT NULL DEFAULT 0;
ALTER TABLE mentora ADD COLUMN IF NOT EXISTS versao_credenciais bigint NOT NULL DEFAULT 0;
ALTER TABLE recuperacao_senha ADD COLUMN IF NOT EXISTS credenciais_hash varchar(64);
ALTER TABLE perfil ADD COLUMN IF NOT EXISTS email_identidade varchar(254);
ALTER TABLE perfil ADD COLUMN IF NOT EXISTS usuario_identidade varchar(100);

UPDATE perfil SET usuario_identidade = pg_temp.hipatec_identidade(usuario);
UPDATE perfil p SET email_identidade = pg_temp.hipatec_identidade(e.email) FROM estudante e WHERE p.id_estudante = e.id;
UPDATE perfil p SET email_identidade = pg_temp.hipatec_identidade(m.email) FROM mentora m WHERE p.id_mentora = m.id;
CREATE UNIQUE INDEX IF NOT EXISTS uq_perfil_email_identidade ON perfil(email_identidade);
CREATE UNIQUE INDEX IF NOT EXISTS uq_perfil_usuario_identidade ON perfil(usuario_identidade);
COMMIT;
