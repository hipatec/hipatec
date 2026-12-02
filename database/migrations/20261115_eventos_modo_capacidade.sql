-- Migração aditiva: zero legado permanece fechado. Não altera inscrições/IDs.
ALTER TABLE evento ADD COLUMN modo_capacidade VARCHAR(12) NOT NULL DEFAULT 'FECHADA';
UPDATE evento SET modo_capacidade = 'LIMITADA' WHERE capacidade > 0;
ALTER TABLE evento ADD CONSTRAINT evento_modo_capacidade_check CHECK (
 (modo_capacidade = 'LIMITADA' AND capacidade BETWEEN 1 AND 10000)
 OR (modo_capacidade IN ('FECHADA', 'SEM_LIMITE') AND capacidade = 0)
);
