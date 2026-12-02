-- Migração aditiva local: mantém estudante_id, IDs, datas e conclusões legadas.
BEGIN;
ALTER TABLE inscricao_curso ALTER COLUMN estudante_id DROP NOT NULL;
ALTER TABLE progresso_curso ALTER COLUMN estudante_id DROP NOT NULL;
ALTER TABLE inscricao_curso ADD COLUMN mentora_id integer REFERENCES mentora(id) ON DELETE CASCADE;
ALTER TABLE progresso_curso ADD COLUMN mentora_id integer REFERENCES mentora(id) ON DELETE CASCADE;
ALTER TABLE inscricao_curso ADD CONSTRAINT inscricao_curso_aprendiz CHECK ((estudante_id IS NOT NULL AND mentora_id IS NULL) OR (estudante_id IS NULL AND mentora_id IS NOT NULL));
ALTER TABLE progresso_curso ADD CONSTRAINT progresso_curso_aprendiz CHECK ((estudante_id IS NOT NULL AND mentora_id IS NULL) OR (estudante_id IS NULL AND mentora_id IS NOT NULL));
ALTER TABLE inscricao_curso ADD CONSTRAINT inscricao_curso_mentora UNIQUE(curso_id, mentora_id);
ALTER TABLE progresso_curso ADD CONSTRAINT progresso_curso_mentora UNIQUE(aula_id, mentora_id);
COMMIT;
