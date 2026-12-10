-- Fichas creadas al duplicar un token: se borran con su último token (docs/plan-mejoras.md, lote 3).
ALTER TABLE vtt.actors ADD COLUMN token_copy BOOLEAN NOT NULL DEFAULT false;
