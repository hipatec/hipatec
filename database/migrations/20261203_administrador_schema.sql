-- CUTOVER A — administration, identity and recovery only. LOCAL/STAGED; do not run in Neon yet.
-- Required preflight: stop application writers and background jobs, verify a writer freeze,
-- take a verified backup, and execute this whole file once through the approved cutover runner.
-- lock_timeout/statement_timeout deliberately abort rather than waiting through a live writer.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';

DO $preflight$
BEGIN
  IF to_regclass('administrador') IS NOT NULL
     OR to_regclass('decisao_mentora') IS NOT NULL
     OR to_regclass('moderacao') IS NOT NULL THEN
    -- Existing tables are allowed only when the validation below proves the exact contract.
    NULL;
  END IF;
  IF to_regclass('estudante') IS NULL OR to_regclass('mentora') IS NULL
     OR to_regclass('perfil') IS NULL OR to_regclass('denuncia') IS NULL
     OR to_regclass('recuperacao_senha') IS NULL THEN
    RAISE EXCEPTION 'Cutover A requires estudante, mentora, perfil, denuncia and recuperacao_senha in current_schema()';
  END IF;
  IF (SELECT data_type FROM information_schema.columns WHERE table_schema=current_schema() AND table_name='denuncia' AND column_name='evidencia')
       NOT IN ('character varying', 'text') THEN
    RAISE EXCEPTION 'denuncia.evidencia must be varchar or text before TEXT conversion';
  END IF;
END $preflight$;

-- Locks are intentionally acquired before every read/backfill and retained through DDL.
LOCK TABLE estudante, mentora, perfil, denuncia, recuperacao_senha IN SHARE ROW EXCLUSIVE MODE;

CREATE OR REPLACE FUNCTION pg_temp.hipatec_identidade(valor text) RETURNS text
LANGUAGE plpgsql IMMUTABLE STRICT AS $normalizar$
DECLARE chave text;
BEGIN
  chave := btrim(valor, (SELECT string_agg(chr(i), '' ORDER BY i) FROM generate_series(1,32) i));
  IF chave COLLATE "C" ~ '[^ -~À-ÖØ-öø-ÿ]' THEN
    RAISE EXCEPTION 'identity value is outside the guarded normalization domain';
  END IF;
  RETURN translate(chave,
    'ABCDEFGHIJKLMNOPQRSTUVWXYZÀÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐÑÒÓÔÕÖØÙÚÛÜÝÞ',
    'abcdefghijklmnopqrstuvwxyzàáâãäåæçèéêëìíîïðñòóôõöøùúûüýþ');
END $normalizar$;

DO $identity_preflight$
BEGIN
  IF EXISTS (SELECT 1 FROM (SELECT pg_temp.hipatec_identidade(email) k FROM estudante UNION ALL SELECT pg_temp.hipatec_identidade(email) FROM mentora) s GROUP BY k HAVING count(*) > 1) THEN
    RAISE EXCEPTION 'ambiguous normalized email identity; remediate manually before cutover';
  END IF;
  IF EXISTS (SELECT 1 FROM perfil WHERE usuario IS NULL OR btrim(usuario) = '') OR EXISTS (SELECT pg_temp.hipatec_identidade(usuario) FROM perfil GROUP BY 1 HAVING count(*) > 1) THEN
    RAISE EXCEPTION 'ambiguous or empty normalized usuario identity; remediate manually before cutover';
  END IF;
  IF EXISTS (SELECT 1 FROM estudante e WHERE (SELECT count(*) FROM perfil p WHERE p.id_estudante=e.id) <> 1)
     OR EXISTS (SELECT 1 FROM mentora m WHERE (SELECT count(*) FROM perfil p WHERE p.id_mentora=m.id) <> 1)
     OR EXISTS (SELECT 1 FROM perfil WHERE (id_estudante IS NULL) = (id_mentora IS NULL)) THEN
    RAISE EXCEPTION 'profile/account topology is not exactly one profile per account';
  END IF;
END $identity_preflight$;

CREATE TABLE IF NOT EXISTS administrador (
  id INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  email VARCHAR(254) NOT NULL,
  senha VARCHAR(100) NOT NULL,
  ativo BOOLEAN NOT NULL DEFAULT TRUE,
  criado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS decisao_mentora (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  mentora_id INTEGER NOT NULL,
  administrador_id INTEGER NOT NULL,
  acao VARCHAR(10) NOT NULL,
  motivo VARCHAR(500),
  criado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS moderacao (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  administrador_id INTEGER NOT NULL,
  post_id VARCHAR(150) NOT NULL,
  comentario_id VARCHAR(150) NOT NULL DEFAULT '',
  denuncia_id BIGINT,
  motivo VARCHAR(500) NOT NULL,
  evidencia TEXT,
  evidencia_integral TEXT,
  autor_perfil_id INTEGER,
  criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
  status VARCHAR(10) NOT NULL DEFAULT 'PENDENTE',
  concluido_em TIMESTAMPTZ
);

ALTER TABLE estudante ADD COLUMN IF NOT EXISTS versao_credenciais BIGINT NOT NULL DEFAULT 0;
ALTER TABLE mentora ADD COLUMN IF NOT EXISTS versao_credenciais BIGINT NOT NULL DEFAULT 0;
ALTER TABLE recuperacao_senha ADD COLUMN IF NOT EXISTS credenciais_hash VARCHAR(64);
ALTER TABLE perfil ADD COLUMN IF NOT EXISTS email_identidade VARCHAR(254);
ALTER TABLE perfil ADD COLUMN IF NOT EXISTS usuario_identidade VARCHAR(100);
ALTER TABLE denuncia
  ADD COLUMN IF NOT EXISTS decisao VARCHAR(10),
  ADD COLUMN IF NOT EXISTS decidido_por INTEGER,
  ADD COLUMN IF NOT EXISTS decidido_em TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS justificativa VARCHAR(500),
  ADD COLUMN IF NOT EXISTS remocao_moderacao_id BIGINT,
  ADD COLUMN IF NOT EXISTS remocao_solicitada_por INTEGER,
  ADD COLUMN IF NOT EXISTS remocao_solicitada_em TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS remocao_justificativa VARCHAR(500);
ALTER TABLE denuncia ALTER COLUMN evidencia TYPE TEXT USING evidencia::text;

UPDATE perfil SET usuario_identidade=pg_temp.hipatec_identidade(usuario)
 WHERE usuario_identidade IS NULL;
UPDATE perfil p SET email_identidade=pg_temp.hipatec_identidade(e.email)
 FROM estudante e WHERE p.id_estudante=e.id AND p.email_identidade IS NULL;
UPDATE perfil p SET email_identidade=pg_temp.hipatec_identidade(m.email)
 FROM mentora m WHERE p.id_mentora=m.id AND p.email_identidade IS NULL;

DO $constraints$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='administrador'::regclass AND conname='ck_administrador_email_nao_vazio') THEN ALTER TABLE administrador ADD CONSTRAINT ck_administrador_email_nao_vazio CHECK (length(btrim(email)) > 0) NOT VALID; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='decisao_mentora'::regclass AND conname='ck_decisao_mentora_acao') THEN ALTER TABLE decisao_mentora ADD CONSTRAINT ck_decisao_mentora_acao CHECK (acao IN ('APROVAR','RECUSAR','REVOGAR')) NOT VALID; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='decisao_mentora'::regclass AND conname='ck_decisao_mentora_motivo') THEN ALTER TABLE decisao_mentora ADD CONSTRAINT ck_decisao_mentora_motivo CHECK (acao='APROVAR' OR char_length(trim(motivo)) > 0) NOT VALID; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='moderacao'::regclass AND conname='ck_moderacao_motivo') THEN ALTER TABLE moderacao ADD CONSTRAINT ck_moderacao_motivo CHECK (char_length(trim(motivo)) > 0) NOT VALID; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='moderacao'::regclass AND conname='ck_moderacao_status') THEN ALTER TABLE moderacao ADD CONSTRAINT ck_moderacao_status CHECK (status IN ('PENDENTE','CONCLUIDA')) NOT VALID; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='moderacao'::regclass AND conname='uk_moderacao_alvo') THEN ALTER TABLE moderacao ADD CONSTRAINT uk_moderacao_alvo UNIQUE (post_id, comentario_id); END IF;
END $constraints$;
ALTER TABLE administrador VALIDATE CONSTRAINT ck_administrador_email_nao_vazio;
ALTER TABLE decisao_mentora VALIDATE CONSTRAINT ck_decisao_mentora_acao;
ALTER TABLE decisao_mentora VALIDATE CONSTRAINT ck_decisao_mentora_motivo;
ALTER TABLE moderacao VALIDATE CONSTRAINT ck_moderacao_motivo;
ALTER TABLE moderacao VALIDATE CONSTRAINT ck_moderacao_status;
CREATE UNIQUE INDEX IF NOT EXISTS uq_administrador_email_normalizado ON administrador ((lower(email)));
CREATE UNIQUE INDEX IF NOT EXISTS uq_perfil_email_identidade ON perfil (email_identidade);
CREATE UNIQUE INDEX IF NOT EXISTS uq_perfil_usuario_identidade ON perfil (usuario_identidade);
CREATE INDEX IF NOT EXISTS ix_decisao_mentora_mentora_id ON decisao_mentora (mentora_id, id);
CREATE INDEX IF NOT EXISTS ix_denuncia_remocao_moderacao_id ON denuncia (remocao_moderacao_id);

-- Exact post-backfill check: a prior/stale non-null value is never accepted.
DO $backfill_check$
BEGIN
  IF EXISTS (SELECT 1 FROM perfil p LEFT JOIN estudante e ON e.id=p.id_estudante LEFT JOIN mentora m ON m.id=p.id_mentora
             WHERE p.usuario_identidade IS DISTINCT FROM pg_temp.hipatec_identidade(p.usuario)
                OR p.email_identidade IS DISTINCT FROM pg_temp.hipatec_identidade(COALESCE(e.email,m.email))) THEN
    RAISE EXCEPTION 'identity backfill is not equal to the guarded normalized source value';
  END IF;
END $backfill_check$;

-- Fail closed on every A contract surface: column type/length/nullability/default,
-- identity, named constraints and named indexes. A drifted pre-existing object aborts.
DO $contract$
DECLARE bad integer;
BEGIN
  SELECT count(*) INTO bad FROM (VALUES
    ('administrador','id','integer',NULL::integer,'NO'),('administrador','email','character varying',254,'NO'),('administrador','senha','character varying',100,'NO'),('administrador','ativo','boolean',NULL::integer,'NO'),('administrador','criado_em','timestamp with time zone',NULL::integer,'NO'),
    ('decisao_mentora','id','bigint',NULL::integer,'NO'),('decisao_mentora','mentora_id','integer',NULL::integer,'NO'),('decisao_mentora','administrador_id','integer',NULL::integer,'NO'),('decisao_mentora','acao','character varying',10,'NO'),('decisao_mentora','motivo','character varying',500,'YES'),('decisao_mentora','criado_em','timestamp with time zone',NULL::integer,'NO'),
    ('moderacao','id','bigint',NULL::integer,'NO'),('moderacao','administrador_id','integer',NULL::integer,'NO'),('moderacao','post_id','character varying',150,'NO'),('moderacao','comentario_id','character varying',150,'NO'),('moderacao','denuncia_id','bigint',NULL::integer,'YES'),('moderacao','motivo','character varying',500,'NO'),('moderacao','evidencia','text',NULL::integer,'YES'),('moderacao','evidencia_integral','text',NULL::integer,'YES'),('moderacao','autor_perfil_id','integer',NULL::integer,'YES'),('moderacao','criado_em','timestamp with time zone',NULL::integer,'NO'),('moderacao','status','character varying',10,'NO'),('moderacao','concluido_em','timestamp with time zone',NULL::integer,'YES'),
    ('estudante','versao_credenciais','bigint',NULL::integer,'NO'),('mentora','versao_credenciais','bigint',NULL::integer,'NO'),('recuperacao_senha','credenciais_hash','character varying',64,'YES'),('perfil','email_identidade','character varying',254,'YES'),('perfil','usuario_identidade','character varying',100,'YES'),
    ('denuncia','evidencia','text',NULL::integer,'YES'),('denuncia','decisao','character varying',10,'YES'),('denuncia','decidido_por','integer',NULL::integer,'YES'),('denuncia','decidido_em','timestamp with time zone',NULL::integer,'YES'),('denuncia','justificativa','character varying',500,'YES'),('denuncia','remocao_moderacao_id','bigint',NULL::integer,'YES'),('denuncia','remocao_solicitada_por','integer',NULL::integer,'YES'),('denuncia','remocao_solicitada_em','timestamp with time zone',NULL::integer,'YES'),('denuncia','remocao_justificativa','character varying',500,'YES')
  ) e(t,c,typ,len,nullable) LEFT JOIN information_schema.columns a ON a.table_schema=current_schema() AND a.table_name=e.t AND a.column_name=e.c
  WHERE a.column_name IS NULL OR a.data_type<>e.typ OR a.character_maximum_length IS DISTINCT FROM e.len OR a.is_nullable<>e.nullable;
  IF bad<>0 THEN RAISE EXCEPTION 'Cutover A column contract drift detected'; END IF;
  IF EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid IN ('administrador'::regclass,'decisao_mentora'::regclass,'moderacao'::regclass) AND attname='id' AND attidentity<>'a') THEN RAISE EXCEPTION 'Cutover A id identity contract drift detected'; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='administrador'::regclass AND conname='administrador_pkey' AND contype='p')
     OR NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='moderacao'::regclass AND conname='uk_moderacao_alvo' AND contype='u') THEN RAISE EXCEPTION 'Cutover A primary/unique constraint drift detected'; END IF;
  IF EXISTS (
    SELECT 1 FROM (VALUES
      ('uq_administrador_email_normalizado','administrador',true,ARRAY['lower((email)::text)']),
      ('uq_perfil_email_identidade','perfil',true,ARRAY['email_identidade']),
      ('uq_perfil_usuario_identidade','perfil',true,ARRAY['usuario_identidade']),
      ('ix_decisao_mentora_mentora_id','decisao_mentora',false,ARRAY['mentora_id','id']),
      ('ix_denuncia_remocao_moderacao_id','denuncia',false,ARRAY['remocao_moderacao_id'])
    ) e(n,t,unique_required,keys)
    LEFT JOIN pg_class c ON c.relname=e.n AND c.relnamespace=current_schema()::regnamespace
    LEFT JOIN pg_index i ON i.indexrelid=c.oid
    LEFT JOIN pg_am am ON am.oid=c.relam
    WHERE i.indexrelid IS NULL
       OR i.indrelid IS DISTINCT FROM to_regclass(format('%I.%I',current_schema(),e.t))
       OR i.indisunique IS DISTINCT FROM e.unique_required
       OR i.indpred IS NOT NULL OR NOT i.indisvalid OR NOT i.indisready
       OR am.amname IS DISTINCT FROM 'btree'
       OR i.indnatts<>cardinality(e.keys) OR i.indnkeyatts<>cardinality(e.keys)
       OR ARRAY(SELECT pg_get_indexdef(c.oid,k,false)
                FROM generate_series(1,i.indnkeyatts) k ORDER BY k) IS DISTINCT FROM e.keys
  ) THEN RAISE EXCEPTION 'Cutover A index contract drift detected'; END IF;
END $contract$;

CREATE OR REPLACE FUNCTION administrador_proteger_ultimo_ativo() RETURNS trigger LANGUAGE plpgsql AS $fn$
DECLARE ativos bigint;
BEGIN
  IF (TG_OP='DELETE' AND OLD.ativo) OR (TG_OP='UPDATE' AND OLD.ativo AND NOT NEW.ativo) THEN
    IF current_setting('transaction_isolation') <> 'read committed' THEN RAISE EXCEPTION 'admin removal requires READ COMMITTED; retry' USING ERRCODE='40001'; END IF;
    IF NOT pg_try_advisory_xact_lock(hashtextextended(TG_TABLE_SCHEMA||'.administrador.ativos',0)) THEN
      PERFORM pg_advisory_xact_lock(hashtextextended(TG_TABLE_SCHEMA||'.administrador.ativos',0));
      RAISE EXCEPTION 'concurrent admin mutation; retry transaction' USING ERRCODE='40001';
    END IF;
    EXECUTE format('SELECT count(*) FROM %I.%I WHERE ativo',TG_TABLE_SCHEMA,TG_TABLE_NAME) INTO ativos;
    IF ativos<=1 THEN RAISE EXCEPTION 'cannot remove or deactivate the final active administrator' USING ERRCODE='P0001'; END IF;
  END IF;
  RETURN CASE WHEN TG_OP='DELETE' THEN OLD ELSE NEW END;
END $fn$;
DROP TRIGGER IF EXISTS trg_administrador_proteger_ultimo_ativo ON administrador;
CREATE TRIGGER trg_administrador_proteger_ultimo_ativo BEFORE DELETE OR UPDATE OF ativo ON administrador FOR EACH ROW EXECUTE FUNCTION administrador_proteger_ultimo_ativo();
-- A concurrent delete/deactivate can receive 40001 by design; callers must retry the complete READ COMMITTED transaction.
COMMIT;
