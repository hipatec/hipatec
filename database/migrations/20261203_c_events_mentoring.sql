-- Cutover C_EVENTS_MENTORING: local candidate, not production authorization.
-- Requires writer-freeze and verified backup plus fresh catalogue review before authorized use.
-- Order: A, B, C, D, E, F. One transaction per file; ON_ERROR_STOP required.
-- No inferred FKs, UPDATE, DELETE or synthetic backfill. Required missing values abort.
-- Rollback: failed transaction rolls back; after commit revert application, retain additive
-- objects/data. If physical reversal is required, restore verified backup into a separate
-- target; never DROP populated objects or narrow bigint in place. Rollback not executed.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';
DO $$
BEGIN
 IF current_schema() IS NULL OR current_schema() LIKE 'pg_%' OR current_schema() = 'information_schema' THEN
  RAISE EXCEPTION 'Explicit application schema required';
 END IF;
 PERFORM set_config('search_path', format('%I, pg_catalog, pg_temp', current_schema()), true);
END $$;

-- Session-only metadata helpers. No persistent objects or application data.
CREATE FUNCTION pg_temp.domain_shape(t oid) RETURNS jsonb LANGUAGE sql STABLE AS $fn$
 SELECT jsonb_build_object(
 'columns', (SELECT jsonb_agg(jsonb_build_array(a.attname, format_type(a.atttypid,a.atttypmod),
    a.attnotnull,a.attidentity,a.attgenerated,co.collname,pg_get_expr(d.adbin,d.adrelid)) ORDER BY a.attname)
   FROM pg_attribute a LEFT JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum
   LEFT JOIN pg_collation co ON co.oid=a.attcollation
   WHERE a.attrelid=t AND a.attnum>0 AND NOT a.attisdropped),
 'constraints', (SELECT jsonb_agg(jsonb_build_array(pg_get_constraintdef(oid),convalidated,condeferrable,condeferred) ORDER BY pg_get_constraintdef(oid))
   FROM pg_constraint WHERE conrelid=t AND contype<>'f'),
 'indexes', (SELECT jsonb_agg(shape ORDER BY shape::text) FROM (
    SELECT jsonb_build_array(am.amname,i.indisunique,i.indisvalid,i.indisready,i.indnkeyatts,i.indnatts,
      pg_get_expr(i.indpred,i.indrelid),
      (SELECT jsonb_agg(pg_get_indexdef(i.indexrelid,k,true) ORDER BY k) FROM generate_series(1,i.indnatts) k)) shape
    FROM pg_index i JOIN pg_class c ON c.oid=i.indexrelid JOIN pg_am am ON am.oid=c.relam WHERE i.indrelid=t) q),
 'identity', (SELECT jsonb_agg(jsonb_build_array(a.attname,s.seqtypid,s.seqstart,s.seqincrement,s.seqmax,s.seqmin,s.seqcache,s.seqcycle) ORDER BY a.attname)
   FROM pg_attribute a JOIN pg_sequence s ON s.seqrelid=pg_get_serial_sequence(t::regclass::text,a.attname)::regclass
   WHERE a.attrelid=t AND a.attidentity<>''))
$fn$;
CREATE FUNCTION pg_temp.domain_assert(t oid, expected oid) RETURNS void LANGUAGE plpgsql AS $fn$
BEGIN
 IF pg_temp.domain_shape(t) IS DISTINCT FROM pg_temp.domain_shape(expected) THEN
  RAISE EXCEPTION 'Domain contract drift: %', t::regclass;
 END IF;
 IF EXISTS (SELECT FROM pg_class WHERE oid=t AND (relkind<>'r' OR relrowsecurity OR relforcerowsecurity OR relispartition))
 OR EXISTS (SELECT FROM pg_trigger WHERE tgrelid=t AND NOT tgisinternal)
 OR EXISTS (SELECT FROM pg_rewrite WHERE ev_class=t)
 OR EXISTS (SELECT FROM pg_inherits WHERE inhrelid=t OR inhparent=t) THEN
  RAISE EXCEPTION 'Unexpected policy/trigger/rule/inheritance: %',t::regclass;
 END IF;
END $fn$;
CREATE TEMP TABLE contract_before_mentoria (id integer GENERATED ALWAYS AS IDENTITY NOT NULL, titulo character varying(255) NOT NULL, descricao character varying(4000) DEFAULT NULL::character varying, progresso integer DEFAULT 0, id_mentora integer, area character varying(160), formato character varying(20), requisicao_id character varying(36)) ON COMMIT DROP;
ALTER TABLE contract_before_mentoria ADD CONSTRAINT contract_before_mentoria_c0 PRIMARY KEY (id);
ALTER TABLE contract_before_mentoria ADD CONSTRAINT contract_before_mentoria_c1 UNIQUE (id_mentora, requisicao_id);
CREATE TEMP TABLE contract_after_mentoria (id integer GENERATED ALWAYS AS IDENTITY NOT NULL, titulo character varying(255) NOT NULL, descricao character varying(4000) DEFAULT NULL::character varying, progresso integer DEFAULT 0, id_mentora integer, area character varying(160), formato character varying(20), requisicao_id character varying(36)) ON COMMIT DROP;
ALTER TABLE contract_after_mentoria ADD CONSTRAINT contract_after_mentoria_c0 PRIMARY KEY (id);
ALTER TABLE contract_after_mentoria ADD CONSTRAINT contract_after_mentoria_c1 UNIQUE (id_mentora, requisicao_id);
ALTER TABLE contract_after_mentoria ADD COLUMN capacidade integer NOT NULL;
ALTER TABLE contract_after_mentoria ADD COLUMN estado varchar(255) NOT NULL;
ALTER TABLE contract_after_mentoria ADD COLUMN versao bigint;
ALTER TABLE contract_after_mentoria ADD COLUMN encontro timestamp;
ALTER TABLE contract_after_mentoria ADD COLUMN link_encontro varchar(1000);
ALTER TABLE contract_after_mentoria ADD COLUMN link_gravacao varchar(1000);
ALTER TABLE contract_after_mentoria ADD COLUMN capa bytea;
ALTER TABLE contract_after_mentoria ADD COLUMN capa_revisao varchar(255);
DO $domain$
DECLARE target oid := to_regclass(format('%I.%I',current_schema(),'mentoria')); actual_fks text[];
BEGIN
 IF target IS NULL THEN RAISE EXCEPTION 'Observed table missing: mentoria'; END IF;
 LOCK TABLE mentoria IN ACCESS EXCLUSIVE MODE;
 SELECT coalesce(array_agg(replace(pg_get_constraintdef(oid),current_schema()||'.','') ORDER BY replace(pg_get_constraintdef(oid),current_schema()||'.','')),ARRAY[]::text[])
 INTO actual_fks FROM pg_constraint WHERE conrelid=target AND contype='f' AND convalidated AND NOT condeferrable;
 IF actual_fks IS DISTINCT FROM ARRAY['FOREIGN KEY (id_mentora) REFERENCES mentora(id)']::text[]
 OR (SELECT count(*) FROM pg_constraint WHERE conrelid=target AND contype='f') <> cardinality(actual_fks) THEN
  RAISE EXCEPTION 'Foreign-key contract drift: mentoria; do not infer or repair relationships';
 END IF;
 IF pg_temp.domain_shape(target) IS DISTINCT FROM pg_temp.domain_shape('pg_temp.contract_after_mentoria'::regclass) THEN
  PERFORM pg_temp.domain_assert(target,'pg_temp.contract_before_mentoria'::regclass);
  IF EXISTS(SELECT FROM mentoria) THEN RAISE EXCEPTION 'Existing mentoria rows require explicit business values; backfill forbidden'; END IF;
  ALTER TABLE mentoria ADD COLUMN capacidade integer NOT NULL;
  ALTER TABLE mentoria ADD COLUMN estado varchar(255) NOT NULL;
  ALTER TABLE mentoria ADD COLUMN versao bigint;
  ALTER TABLE mentoria ADD COLUMN encontro timestamp;
  ALTER TABLE mentoria ADD COLUMN link_encontro varchar(1000);
  ALTER TABLE mentoria ADD COLUMN link_gravacao varchar(1000);
  ALTER TABLE mentoria ADD COLUMN capa bytea;
  ALTER TABLE mentoria ADD COLUMN capa_revisao varchar(255);
 END IF;
 PERFORM pg_temp.domain_assert(target,'pg_temp.contract_after_mentoria'::regclass);
END $domain$;

CREATE TEMP TABLE contract_before_evento (id bigint GENERATED BY DEFAULT AS IDENTITY NOT NULL, proprietario_perfil_id integer NOT NULL, requisicao_id character varying(36) NOT NULL, titulo character varying(160) NOT NULL, data date NOT NULL, horario time without time zone, local character varying(1000) NOT NULL, descricao character varying(4000) NOT NULL, visibilidade character varying(10) NOT NULL, fuso character varying(40) NOT NULL) ON COMMIT DROP;
ALTER TABLE contract_before_evento ADD CONSTRAINT contract_before_evento_c0 CHECK (data >= '2000-01-01'::date AND data <= '2100-12-31'::date);
ALTER TABLE contract_before_evento ADD CONSTRAINT contract_before_evento_c1 CHECK (fuso::text = 'America/Sao_Paulo'::text);
ALTER TABLE contract_before_evento ADD CONSTRAINT contract_before_evento_c2 PRIMARY KEY (id);
ALTER TABLE contract_before_evento ADD CONSTRAINT contract_before_evento_c3 CHECK (char_length(TRIM(BOTH FROM titulo)) > 0);
ALTER TABLE contract_before_evento ADD CONSTRAINT contract_before_evento_c4 CHECK (visibilidade::text = ANY (ARRAY['PRIVADO'::character varying, 'PUBLICO'::character varying]::text[]));
ALTER TABLE contract_before_evento ADD CONSTRAINT contract_before_evento_c5 UNIQUE (proprietario_perfil_id, requisicao_id);
CREATE INDEX contract_before_evento_ix0 ON contract_before_evento USING btree (proprietario_perfil_id, data);
CREATE INDEX contract_before_evento_ix1 ON contract_before_evento USING btree (visibilidade, data);
CREATE TEMP TABLE contract_after_evento (id bigint GENERATED BY DEFAULT AS IDENTITY NOT NULL, proprietario_perfil_id integer NOT NULL, requisicao_id character varying(36) NOT NULL, titulo character varying(160) NOT NULL, data date NOT NULL, horario time without time zone, local character varying(1000) NOT NULL, descricao character varying(4000) NOT NULL, visibilidade character varying(10) NOT NULL, fuso character varying(40) NOT NULL) ON COMMIT DROP;
ALTER TABLE contract_after_evento ADD CONSTRAINT contract_after_evento_c0 CHECK (data >= '2000-01-01'::date AND data <= '2100-12-31'::date);
ALTER TABLE contract_after_evento ADD CONSTRAINT contract_after_evento_c1 CHECK (fuso::text = 'America/Sao_Paulo'::text);
ALTER TABLE contract_after_evento ADD CONSTRAINT contract_after_evento_c2 PRIMARY KEY (id);
ALTER TABLE contract_after_evento ADD CONSTRAINT contract_after_evento_c3 CHECK (char_length(TRIM(BOTH FROM titulo)) > 0);
ALTER TABLE contract_after_evento ADD CONSTRAINT contract_after_evento_c4 CHECK (visibilidade::text = ANY (ARRAY['PRIVADO'::character varying, 'PUBLICO'::character varying]::text[]));
ALTER TABLE contract_after_evento ADD CONSTRAINT contract_after_evento_c5 UNIQUE (proprietario_perfil_id, requisicao_id);
CREATE INDEX contract_after_evento_ix0 ON contract_after_evento USING btree (proprietario_perfil_id, data);
CREATE INDEX contract_after_evento_ix1 ON contract_after_evento USING btree (visibilidade, data);
ALTER TABLE contract_after_evento ADD COLUMN capacidade integer NOT NULL;
ALTER TABLE contract_after_evento ADD COLUMN estado varchar(255) NOT NULL;
ALTER TABLE contract_after_evento ADD COLUMN versao bigint;
ALTER TABLE contract_after_evento ADD COLUMN modo_capacidade varchar(12) NOT NULL;
DO $domain$
DECLARE target oid := to_regclass(format('%I.%I',current_schema(),'evento')); actual_fks text[];
BEGIN
 IF target IS NULL THEN RAISE EXCEPTION 'Observed table missing: evento'; END IF;
 LOCK TABLE evento IN ACCESS EXCLUSIVE MODE;
 SELECT coalesce(array_agg(replace(pg_get_constraintdef(oid),current_schema()||'.','') ORDER BY replace(pg_get_constraintdef(oid),current_schema()||'.','')),ARRAY[]::text[])
 INTO actual_fks FROM pg_constraint WHERE conrelid=target AND contype='f' AND convalidated AND NOT condeferrable;
 IF actual_fks IS DISTINCT FROM ARRAY['FOREIGN KEY (proprietario_perfil_id) REFERENCES perfil(id)']::text[]
 OR (SELECT count(*) FROM pg_constraint WHERE conrelid=target AND contype='f') <> cardinality(actual_fks) THEN
  RAISE EXCEPTION 'Foreign-key contract drift: evento; do not infer or repair relationships';
 END IF;
 IF pg_temp.domain_shape(target) IS DISTINCT FROM pg_temp.domain_shape('pg_temp.contract_after_evento'::regclass) THEN
  PERFORM pg_temp.domain_assert(target,'pg_temp.contract_before_evento'::regclass);
  IF EXISTS(SELECT FROM evento) THEN RAISE EXCEPTION 'Existing evento rows require explicit business values; backfill forbidden'; END IF;
  ALTER TABLE evento ADD COLUMN capacidade integer NOT NULL;
  ALTER TABLE evento ADD COLUMN estado varchar(255) NOT NULL;
  ALTER TABLE evento ADD COLUMN versao bigint;
  ALTER TABLE evento ADD COLUMN modo_capacidade varchar(12) NOT NULL;
 END IF;
 PERFORM pg_temp.domain_assert(target,'pg_temp.contract_after_evento'::regclass);
END $domain$;

CREATE TEMP TABLE contract_before_evento_mentoria (id bigint DEFAULT nextval('evento_mentoria_id_seq'::regclass) NOT NULL, mentoria_id integer NOT NULL, titulo character varying(255) NOT NULL, descricao text, tipo character varying(30) DEFAULT 'MENTORIA'::character varying NOT NULL, inicio timestamp without time zone NOT NULL, fim timestamp without time zone, localizacao character varying(255), link character varying(1000)) ON COMMIT DROP;
ALTER TABLE contract_before_evento_mentoria ADD CONSTRAINT contract_before_evento_mentoria_c0 CHECK (fim IS NULL OR fim >= inicio);
ALTER TABLE contract_before_evento_mentoria ADD CONSTRAINT contract_before_evento_mentoria_c1 PRIMARY KEY (id);
CREATE INDEX contract_before_evento_mentoria_ix0 ON contract_before_evento_mentoria USING btree (inicio);
CREATE INDEX contract_before_evento_mentoria_ix1 ON contract_before_evento_mentoria USING btree (mentoria_id, inicio);
CREATE TEMP TABLE contract_after_evento_mentoria (id bigint DEFAULT nextval('evento_mentoria_id_seq'::regclass) NOT NULL, mentoria_id integer NOT NULL, titulo character varying(255) NOT NULL, descricao text, tipo character varying(30) DEFAULT 'MENTORIA'::character varying NOT NULL, inicio timestamp without time zone NOT NULL, fim timestamp without time zone, localizacao character varying(255), link character varying(1000)) ON COMMIT DROP;
ALTER TABLE contract_after_evento_mentoria ADD CONSTRAINT contract_after_evento_mentoria_c0 CHECK (fim IS NULL OR fim >= inicio);
ALTER TABLE contract_after_evento_mentoria ADD CONSTRAINT contract_after_evento_mentoria_c1 PRIMARY KEY (id);
CREATE INDEX contract_after_evento_mentoria_ix0 ON contract_after_evento_mentoria USING btree (inicio);
CREATE INDEX contract_after_evento_mentoria_ix1 ON contract_after_evento_mentoria USING btree (mentoria_id, inicio);
DO $domain$
DECLARE target oid := to_regclass(format('%I.%I',current_schema(),'evento_mentoria')); actual_fks text[];
BEGIN
 IF target IS NULL THEN RAISE EXCEPTION 'Observed table missing: evento_mentoria'; END IF;
 LOCK TABLE evento_mentoria IN ACCESS EXCLUSIVE MODE;
 SELECT coalesce(array_agg(replace(pg_get_constraintdef(oid),current_schema()||'.','') ORDER BY replace(pg_get_constraintdef(oid),current_schema()||'.','')),ARRAY[]::text[])
 INTO actual_fks FROM pg_constraint WHERE conrelid=target AND contype='f' AND convalidated AND NOT condeferrable;
 IF actual_fks IS DISTINCT FROM ARRAY['FOREIGN KEY (mentoria_id) REFERENCES mentoria(id)']::text[]
 OR (SELECT count(*) FROM pg_constraint WHERE conrelid=target AND contype='f') <> cardinality(actual_fks) THEN
  RAISE EXCEPTION 'Foreign-key contract drift: evento_mentoria; do not infer or repair relationships';
 END IF;
 IF NOT EXISTS(SELECT FROM pg_sequence s JOIN pg_class c ON c.oid=s.seqrelid WHERE c.relnamespace=current_schema()::regnamespace AND c.relname='evento_mentoria_id_seq' AND s.seqtypid='bigint'::regtype AND s.seqstart=1 AND s.seqincrement=1 AND s.seqmin=1 AND s.seqmax=9223372036854775807 AND s.seqcache=1 AND NOT s.seqcycle) THEN RAISE EXCEPTION 'Serial sequence contract drift: evento_mentoria'; END IF;
 PERFORM pg_temp.domain_assert(target,'pg_temp.contract_after_evento_mentoria'::regclass);
END $domain$;

CREATE TEMP TABLE contract_before_inscricao_mentoria (id bigint DEFAULT nextval('inscricao_mentoria_id_seq'::regclass) NOT NULL, estudante_id integer NOT NULL, mentoria_id integer NOT NULL, progresso integer DEFAULT 0 NOT NULL, status character varying(30) DEFAULT 'ATIVA'::character varying NOT NULL, data_inscricao timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL, data_conclusao timestamp without time zone) ON COMMIT DROP;
ALTER TABLE contract_before_inscricao_mentoria ADD CONSTRAINT contract_before_inscricao_mentoria_c0 CHECK (progresso >= 0 AND progresso <= 100);
ALTER TABLE contract_before_inscricao_mentoria ADD CONSTRAINT contract_before_inscricao_mentoria_c1 CHECK (status::text = ANY (ARRAY['ATIVA'::character varying, 'CONCLUIDA'::character varying, 'CANCELADA'::character varying]::text[]));
ALTER TABLE contract_before_inscricao_mentoria ADD CONSTRAINT contract_before_inscricao_mentoria_c2 PRIMARY KEY (id);
ALTER TABLE contract_before_inscricao_mentoria ADD CONSTRAINT contract_before_inscricao_mentoria_c3 UNIQUE (estudante_id, mentoria_id);
CREATE INDEX contract_before_inscricao_mentoria_ix0 ON contract_before_inscricao_mentoria USING btree (estudante_id);
CREATE INDEX contract_before_inscricao_mentoria_ix1 ON contract_before_inscricao_mentoria USING btree (mentoria_id);
CREATE TEMP TABLE contract_after_inscricao_mentoria (id bigint DEFAULT nextval('inscricao_mentoria_id_seq'::regclass) NOT NULL, estudante_id integer NOT NULL, mentoria_id integer NOT NULL, progresso integer DEFAULT 0 NOT NULL, status character varying(30) DEFAULT 'ATIVA'::character varying NOT NULL, data_inscricao timestamp without time zone DEFAULT CURRENT_TIMESTAMP NOT NULL, data_conclusao timestamp without time zone) ON COMMIT DROP;
ALTER TABLE contract_after_inscricao_mentoria ADD CONSTRAINT contract_after_inscricao_mentoria_c0 CHECK (progresso >= 0 AND progresso <= 100);
ALTER TABLE contract_after_inscricao_mentoria ADD CONSTRAINT contract_after_inscricao_mentoria_c1 CHECK (status::text = ANY (ARRAY['ATIVA'::character varying, 'CONCLUIDA'::character varying, 'CANCELADA'::character varying]::text[]));
ALTER TABLE contract_after_inscricao_mentoria ADD CONSTRAINT contract_after_inscricao_mentoria_c2 PRIMARY KEY (id);
ALTER TABLE contract_after_inscricao_mentoria ADD CONSTRAINT contract_after_inscricao_mentoria_c3 UNIQUE (estudante_id, mentoria_id);
CREATE INDEX contract_after_inscricao_mentoria_ix0 ON contract_after_inscricao_mentoria USING btree (estudante_id);
CREATE INDEX contract_after_inscricao_mentoria_ix1 ON contract_after_inscricao_mentoria USING btree (mentoria_id);
ALTER TABLE contract_after_inscricao_mentoria ALTER COLUMN estudante_id DROP NOT NULL;
ALTER TABLE contract_after_inscricao_mentoria ADD COLUMN mentora_id integer;
ALTER TABLE contract_after_inscricao_mentoria ADD CONSTRAINT ck_inscricao_mentoria_aprendiz CHECK((estudante_id IS NULL) <> (mentora_id IS NULL));
ALTER TABLE contract_after_inscricao_mentoria ADD CONSTRAINT uk_inscricao_mentoria_mentora_mentoria UNIQUE(mentora_id,mentoria_id);
DO $domain$
DECLARE target oid := to_regclass(format('%I.%I',current_schema(),'inscricao_mentoria')); actual_fks text[];
BEGIN
 IF target IS NULL THEN RAISE EXCEPTION 'Observed table missing: inscricao_mentoria'; END IF;
 LOCK TABLE inscricao_mentoria IN ACCESS EXCLUSIVE MODE;
 SELECT coalesce(array_agg(replace(pg_get_constraintdef(oid),current_schema()||'.','') ORDER BY replace(pg_get_constraintdef(oid),current_schema()||'.','')),ARRAY[]::text[])
 INTO actual_fks FROM pg_constraint WHERE conrelid=target AND contype='f' AND convalidated AND NOT condeferrable;
 IF actual_fks IS DISTINCT FROM ARRAY['FOREIGN KEY (estudante_id) REFERENCES estudante(id)','FOREIGN KEY (mentoria_id) REFERENCES mentoria(id)']::text[]
 OR (SELECT count(*) FROM pg_constraint WHERE conrelid=target AND contype='f') <> cardinality(actual_fks) THEN
  RAISE EXCEPTION 'Foreign-key contract drift: inscricao_mentoria; do not infer or repair relationships';
 END IF;
 IF pg_temp.domain_shape(target) IS DISTINCT FROM pg_temp.domain_shape('pg_temp.contract_after_inscricao_mentoria'::regclass) THEN
  PERFORM pg_temp.domain_assert(target,'pg_temp.contract_before_inscricao_mentoria'::regclass);
  ALTER TABLE inscricao_mentoria ALTER COLUMN estudante_id DROP NOT NULL;
  ALTER TABLE inscricao_mentoria ADD COLUMN mentora_id integer;
  ALTER TABLE inscricao_mentoria ADD CONSTRAINT ck_inscricao_mentoria_aprendiz CHECK((estudante_id IS NULL) <> (mentora_id IS NULL));
  ALTER TABLE inscricao_mentoria ADD CONSTRAINT uk_inscricao_mentoria_mentora_mentoria UNIQUE(mentora_id,mentoria_id);
 END IF;
 IF NOT EXISTS(SELECT FROM pg_sequence s JOIN pg_class c ON c.oid=s.seqrelid WHERE c.relnamespace=current_schema()::regnamespace AND c.relname='inscricao_mentoria_id_seq' AND s.seqtypid='bigint'::regtype AND s.seqstart=1 AND s.seqincrement=1 AND s.seqmin=1 AND s.seqmax=9223372036854775807 AND s.seqcache=1 AND NOT s.seqcycle) THEN RAISE EXCEPTION 'Serial sequence contract drift: inscricao_mentoria'; END IF;
 PERFORM pg_temp.domain_assert(target,'pg_temp.contract_after_inscricao_mentoria'::regclass);
END $domain$;

CREATE TEMP TABLE contract_after_inscricao_evento (id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, evento_id bigint NOT NULL, perfil_id integer NOT NULL, status varchar(30) NOT NULL CHECK(status IN ('ATIVA','CANCELADA')), criada_em timestamptz NOT NULL, UNIQUE(evento_id,perfil_id)) ON COMMIT DROP;
DO $domain$
DECLARE target oid := to_regclass(format('%I.%I',current_schema(),'inscricao_evento')); actual_fks text[];
BEGIN
 IF target IS NULL THEN
  CREATE TABLE inscricao_evento (id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, evento_id bigint NOT NULL, perfil_id integer NOT NULL, status varchar(30) NOT NULL CHECK(status IN ('ATIVA','CANCELADA')), criada_em timestamptz NOT NULL, UNIQUE(evento_id,perfil_id));
  target := 'inscricao_evento'::regclass;
 END IF;
 LOCK TABLE inscricao_evento IN ACCESS EXCLUSIVE MODE;
 SELECT coalesce(array_agg(replace(pg_get_constraintdef(oid),current_schema()||'.','') ORDER BY replace(pg_get_constraintdef(oid),current_schema()||'.','')),ARRAY[]::text[])
 INTO actual_fks FROM pg_constraint WHERE conrelid=target AND contype='f' AND convalidated AND NOT condeferrable;
 IF actual_fks IS DISTINCT FROM ARRAY[]::text[]
 OR (SELECT count(*) FROM pg_constraint WHERE conrelid=target AND contype='f') <> cardinality(actual_fks) THEN
  RAISE EXCEPTION 'Foreign-key contract drift: inscricao_evento; do not infer or repair relationships';
 END IF;
 PERFORM pg_temp.domain_assert(target,'pg_temp.contract_after_inscricao_evento'::regclass);
END $domain$;

DROP FUNCTION pg_temp.domain_assert(oid,oid);
DROP FUNCTION pg_temp.domain_shape(oid);
COMMIT;
