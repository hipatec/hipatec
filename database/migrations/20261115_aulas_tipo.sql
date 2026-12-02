-- Aditiva: não infere PDF/vídeo a partir de URLs e não altera texto, link, IDs ou progresso.
ALTER TABLE aula_curso ADD COLUMN tipo VARCHAR(10) NOT NULL DEFAULT 'LEGADO';
UPDATE aula_curso SET tipo = 'TEXTO'
 WHERE texto IS NOT NULL AND TRIM(texto) <> '' AND (link IS NULL OR link = '');
ALTER TABLE aula_curso ADD CONSTRAINT aula_curso_tipo_check CHECK (tipo IN ('TEXTO','PDF','VIDEO','LEGADO'));
-- LEGADO preserva texto + link genérico; a autora escolhe explicitamente o novo tipo ao converter.
