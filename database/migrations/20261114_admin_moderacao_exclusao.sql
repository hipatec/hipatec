-- Fase 2 (LOCAL): administração mínima, trilha de decisões, moderação e exclusão de conta.
-- PostgreSQL 18. Aplicação manual revisada, uma vez, em transação. NÃO aplicada em produção.
-- Falha se algum objeto já existe: não mascara drift. Requer 20261113_create_denuncia.sql e _denuncia_evidencia.sql.
-- Contrato e decisões revisáveis: docs/ADMIN-EXCLUSAO-LOCAL.md.
BEGIN;

-- Administração é uma conta à parte: nenhuma mentora/estudante vira admin por nome, e-mail ou flag.
-- Sem cadastro pela API; provisionamento só por operador (local: fixture TEST fora do Git).
CREATE TABLE administrador (
    id INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email VARCHAR(254) NOT NULL,
    senha VARCHAR(100) NOT NULL,
    ativo BOOLEAN NOT NULL DEFAULT TRUE,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uk_administrador_email ON administrador (lower(email));

-- Trilha append-only de aprovação/recusa/revogação. Sem FK para mentora: a trilha sobrevive à exclusão da conta.
CREATE TABLE decisao_mentora (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    mentora_id INTEGER NOT NULL,
    administrador_id INTEGER NOT NULL REFERENCES administrador(id),
    acao VARCHAR(10) NOT NULL CHECK (acao IN ('APROVAR', 'RECUSAR', 'REVOGAR')),
    motivo VARCHAR(500),
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_decisao_mentora_motivo CHECK (acao = 'APROVAR' OR char_length(trim(motivo)) > 0)
);
CREATE INDEX ix_decisao_mentora ON decisao_mentora (mentora_id, id);

-- Decisão sobre denúncia: a linha e a evidência continuam; só ganha quem/quando/como.
ALTER TABLE denuncia ADD COLUMN decisao VARCHAR(10) CHECK (decisao IN ('MANTIDO', 'REMOVIDO'));
ALTER TABLE denuncia ADD COLUMN decidido_por INTEGER REFERENCES administrador(id);
ALTER TABLE denuncia ADD COLUMN decidido_em TIMESTAMPTZ;
ALTER TABLE denuncia ADD COLUMN justificativa VARCHAR(500);

-- Remoção moderadora de conteúdo de terceiros; evidência copiada antes da remoção. Um registro por alvo (idempotência).
CREATE TABLE moderacao (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    administrador_id INTEGER NOT NULL REFERENCES administrador(id),
    post_id VARCHAR(150) NOT NULL,
    comentario_id VARCHAR(150) NOT NULL DEFAULT '',
    denuncia_id BIGINT REFERENCES denuncia(id),
    motivo VARCHAR(500) NOT NULL CHECK (char_length(trim(motivo)) > 0),
    evidencia VARCHAR(5000),
    autor_perfil_id INTEGER,
    criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_moderacao_alvo UNIQUE (post_id, comentario_id)
);

-- Tombstone mínimo: tabela/id de origem e instante (timestamptz = UTC). Nada de senha, hash, token, e-mail, nome, foto ou payload.
CREATE TABLE conta_excluida (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    origem VARCHAR(20) NOT NULL CHECK (origem IN ('estudante', 'mentora')),
    origem_id INTEGER NOT NULL,
    excluido_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_conta_excluida_origem UNIQUE (origem, origem_id)
);

CREATE FUNCTION registrar_conta_excluida() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- Mesma transação do DELETE: rollback de um desfaz o outro.
    INSERT INTO conta_excluida (origem, origem_id) VALUES (TG_TABLE_NAME, OLD.id);
    RETURN OLD;
END $$;

CREATE FUNCTION impedir_id_reciclado() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM conta_excluida WHERE origem = TG_TABLE_NAME AND origem_id = NEW.id) THEN
        RAISE EXCEPTION 'id % de % pertence a conta excluída', NEW.id, TG_TABLE_NAME USING ERRCODE = 'unique_violation';
    END IF;
    RETURN NEW;
END $$;

CREATE FUNCTION conta_excluida_imutavel() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'conta_excluida é somente inclusão';
END $$;

CREATE TRIGGER trg_estudante_excluida AFTER DELETE ON estudante FOR EACH ROW EXECUTE FUNCTION registrar_conta_excluida();
CREATE TRIGGER trg_mentora_excluida AFTER DELETE ON mentora FOR EACH ROW EXECUTE FUNCTION registrar_conta_excluida();
CREATE TRIGGER trg_estudante_id_novo BEFORE INSERT OR UPDATE OF id ON estudante FOR EACH ROW EXECUTE FUNCTION impedir_id_reciclado();
CREATE TRIGGER trg_mentora_id_novo BEFORE INSERT OR UPDATE OF id ON mentora FOR EACH ROW EXECUTE FUNCTION impedir_id_reciclado();
CREATE TRIGGER trg_conta_excluida_imutavel BEFORE UPDATE OR DELETE ON conta_excluida FOR EACH ROW EXECUTE FUNCTION conta_excluida_imutavel();

COMMIT;
-- Reversão: voltar a versão anterior da aplicação, preservando tabelas, trilhas e tombstones. Não executar DROP.
