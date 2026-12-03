-- Cutover D_COMMUNITY_MEDIA: local candidate, not production authorization.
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
CREATE TEMP TABLE contract_after_comentario_midia (id varchar(302) PRIMARY KEY, post_id varchar(150) NOT NULL, comentario_id varchar(150) NOT NULL, autor_id integer NOT NULL, intencao_hash varchar(64) NOT NULL, imagem_hash varchar(64) NOT NULL, mime varchar(10) NOT NULL CHECK(mime IN ('image/png','image/jpeg')), bytes bytea CHECK(octet_length(bytes)<=5242880), criado_em timestamptz NOT NULL, UNIQUE(post_id,comentario_id)) ON COMMIT DROP;
DO $domain$
DECLARE target oid := to_regclass(format('%I.%I',current_schema(),'comentario_midia')); actual_fks text[];
BEGIN
 IF target IS NULL THEN
  CREATE TABLE comentario_midia (id varchar(302) PRIMARY KEY, post_id varchar(150) NOT NULL, comentario_id varchar(150) NOT NULL, autor_id integer NOT NULL, intencao_hash varchar(64) NOT NULL, imagem_hash varchar(64) NOT NULL, mime varchar(10) NOT NULL CHECK(mime IN ('image/png','image/jpeg')), bytes bytea CHECK(octet_length(bytes)<=5242880), criado_em timestamptz NOT NULL, UNIQUE(post_id,comentario_id));
  target := 'comentario_midia'::regclass;
 END IF;
 LOCK TABLE comentario_midia IN ACCESS EXCLUSIVE MODE;
 SELECT coalesce(array_agg(replace(pg_get_constraintdef(oid),current_schema()||'.','') ORDER BY replace(pg_get_constraintdef(oid),current_schema()||'.','')),ARRAY[]::text[])
 INTO actual_fks FROM pg_constraint WHERE conrelid=target AND contype='f' AND convalidated AND NOT condeferrable;
 IF actual_fks IS DISTINCT FROM ARRAY[]::text[]
 OR (SELECT count(*) FROM pg_constraint WHERE conrelid=target AND contype='f') <> cardinality(actual_fks) THEN
  RAISE EXCEPTION 'Foreign-key contract drift: comentario_midia; do not infer or repair relationships';
 END IF;
 PERFORM pg_temp.domain_assert(target,'pg_temp.contract_after_comentario_midia'::regclass);
END $domain$;

DROP FUNCTION pg_temp.domain_assert(oid,oid);
DROP FUNCTION pg_temp.domain_shape(oid);
COMMIT;
