-- Somente aplicação local após backup/validação. Não cria nem converte contas.
BEGIN;
ALTER TABLE inscricao_mentoria ALTER COLUMN estudante_id DROP NOT NULL;
ALTER TABLE inscricao_mentoria ADD COLUMN mentora_id integer REFERENCES mentora(id) ON DELETE CASCADE;
ALTER TABLE inscricao_mentoria ADD CONSTRAINT ck_inscricao_mentoria_aprendiz
 CHECK ((estudante_id IS NULL) <> (mentora_id IS NULL));
ALTER TABLE inscricao_mentoria ADD CONSTRAINT uk_inscricao_mentoria_mentora_mentoria UNIQUE (mentora_id, mentoria_id);
COMMIT;
