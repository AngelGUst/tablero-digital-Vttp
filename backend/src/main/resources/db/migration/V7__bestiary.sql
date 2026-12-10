-- Bestiario: plantillas de criaturas de cada máster, reutilizables en todas sus partidas.
-- data usa el mismo formato que vtt.actors.data (v1) más el bloque "monster" (stat block).
CREATE TABLE vtt.bestiary (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  owner_id    UUID NOT NULL REFERENCES vtt.users(id) ON DELETE CASCADE,
  name        VARCHAR(200) NOT NULL,
  size        SMALLINT NOT NULL DEFAULT 1 CHECK (size BETWEEN 1 AND 4),
  data        JSONB NOT NULL DEFAULT '{}'::jsonb,
  version     BIGINT NOT NULL DEFAULT 0,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_bestiary_owner ON vtt.bestiary(owner_id, name);
