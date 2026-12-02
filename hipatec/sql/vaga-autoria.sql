-- Revisão/backup antes de aplicação por Hermes. Não executado pelo Codex.
-- Legados continuam NULL, sem atribuição arbitrária de dono.
ALTER TABLE vaga ADD COLUMN autor_id INTEGER;
ALTER TABLE vaga ADD COLUMN autor_role VARCHAR(30);
