-- Niebla de guerra manual (docs/plan-mejoras.md, lote 5): casillas reveladas por escena.
-- Cada casilla se guarda como fila * 65536 + columna.
ALTER TABLE vtt.scenes
  ADD COLUMN fog_enabled  BOOLEAN   NOT NULL DEFAULT false,
  ADD COLUMN fog_revealed INTEGER[] NOT NULL DEFAULT '{}';
