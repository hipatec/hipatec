-- Migração manual PostgreSQL; aplicar uma vez após as migrações anteriores.
-- Curso/Mentoria: byte[] sem @Lob, @Column(length=2097152); revisão String (255).
-- Nullable: registros anteriores continuam sem capa, com fallback da interface.
-- Conferir schema/backup antes de aplicação autorizada; rollback da aplicação mantém dados.
BEGIN;
ALTER TABLE curso ADD COLUMN capa BYTEA;
ALTER TABLE curso ADD COLUMN capa_revisao VARCHAR(255);
ALTER TABLE mentoria ADD COLUMN capa BYTEA;
ALTER TABLE mentoria ADD COLUMN capa_revisao VARCHAR(255);
COMMIT;
