-- LOCAL fase 2: aplicar após 20261114_moderacao_duravel.sql. Sem operação produtiva.
BEGIN;
ALTER TABLE denuncia
    ADD COLUMN remocao_moderacao_id BIGINT REFERENCES moderacao(id),
    ADD COLUMN remocao_solicitada_por INTEGER,
    ADD COLUMN remocao_solicitada_em TIMESTAMPTZ,
    ADD COLUMN remocao_justificativa VARCHAR(500);
-- Recupera apenas decisões cuja autoria já está registrada. Não inventa intenção
-- para outras denúncias do mesmo alvo (legado sem trilha requer nova decisão).
UPDATE denuncia d SET remocao_moderacao_id=m.id,
    remocao_solicitada_por=m.administrador_id, remocao_solicitada_em=m.criado_em,
    remocao_justificativa=m.motivo
FROM moderacao m WHERE m.denuncia_id=d.id;
ALTER TABLE denuncia ADD CONSTRAINT ck_denuncia_intencao_completa CHECK (
    (remocao_moderacao_id IS NULL AND remocao_solicitada_por IS NULL
        AND remocao_solicitada_em IS NULL AND remocao_justificativa IS NULL)
    OR (remocao_moderacao_id IS NOT NULL AND remocao_solicitada_por IS NOT NULL
        AND remocao_solicitada_em IS NOT NULL AND remocao_justificativa IS NOT NULL));
CREATE INDEX ix_denuncia_remocao ON denuncia(remocao_moderacao_id);
COMMIT;
-- Sem rollback destrutivo: preservar trilhas e evidências.
