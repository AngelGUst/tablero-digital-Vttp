-- Condiciones de 5e que se muestran sobre el token (docs/plan-mejoras.md, lote 3).
ALTER TABLE vtt.tokens ADD COLUMN conditions TEXT[] NOT NULL DEFAULT '{}';
