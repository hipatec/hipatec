BEGIN;
-- Apply only in a separately authorized target. No modification of historical migrations.
CREATE TABLE comentario_midia (
    id varchar(302) PRIMARY KEY,
    post_id varchar(150) NOT NULL,
    comentario_id varchar(150) NOT NULL,
    autor_id integer NOT NULL,
    intencao_hash varchar(64) NOT NULL,
    imagem_hash varchar(64) NOT NULL,
    mime varchar(10) NOT NULL CHECK (mime IN ('image/png', 'image/jpeg')),
    bytes bytea,
    criado_em timestamptz NOT NULL,
    UNIQUE (post_id, comentario_id),
    CHECK (octet_length(bytes) <= 5242880)
);
CREATE INDEX comentario_midia_autor ON comentario_midia(autor_id);
CREATE INDEX comentario_midia_criado ON comentario_midia(criado_em);
COMMIT;
