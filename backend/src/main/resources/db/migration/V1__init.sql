CREATE EXTENSION IF NOT EXISTS citext;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Usuarios
CREATE TABLE vtt.users (
  id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  username      CITEXT UNIQUE NOT NULL,
  email         CITEXT UNIQUE NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  display_name  VARCHAR(100),
  avatar_key    TEXT,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_seen_at  TIMESTAMPTZ
);

-- Partidas
CREATE TABLE vtt.games (
  id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name               VARCHAR(200) NOT NULL,
  master_id          UUID NOT NULL REFERENCES vtt.users(id) ON DELETE RESTRICT,
  invite_code        VARCHAR(12) UNIQUE NOT NULL,
  invite_expires_at  TIMESTAMPTZ,
  system             VARCHAR(30) NOT NULL DEFAULT '5e-srd',
  settings           JSONB NOT NULL DEFAULT '{}'::jsonb,
  active_scene_id    UUID,   -- FK al final (dependencia circular)
  initiative_round   INTEGER,
  initiative_turn_id UUID,   -- FK al final
  created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_games_master ON vtt.games(master_id);

-- Miembros
CREATE TABLE vtt.members (
  id        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  game_id   UUID NOT NULL REFERENCES vtt.games(id) ON DELETE CASCADE,
  user_id   UUID NOT NULL REFERENCES vtt.users(id) ON DELETE CASCADE,
  role      VARCHAR(20) NOT NULL CHECK (role IN ('master','player','spectator')),
  joined_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (game_id, user_id)
);
CREATE INDEX idx_members_game ON vtt.members(game_id);
CREATE INDEX idx_members_user ON vtt.members(user_id);

-- Escenas
CREATE TABLE vtt.scenes (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  game_id     UUID NOT NULL REFERENCES vtt.games(id) ON DELETE CASCADE,
  name        VARCHAR(200) NOT NULL,
  map_key     TEXT,
  width       INTEGER NOT NULL DEFAULT 2000 CHECK (width > 0),
  height      INTEGER NOT NULL DEFAULT 2000 CHECK (height > 0),
  grid_size   INTEGER NOT NULL DEFAULT 70 CHECK (grid_size > 0),
  grid_type   VARCHAR(10) NOT NULL DEFAULT 'square'
              CHECK (grid_type IN ('square','hex','none')),
  grid_config JSONB NOT NULL DEFAULT '{}'::jsonb,
  config      JSONB NOT NULL DEFAULT '{}'::jsonb,
  sort_order  INTEGER NOT NULL DEFAULT 0,
  created_by  UUID REFERENCES vtt.users(id) ON DELETE SET NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_scenes_game ON vtt.scenes(game_id, sort_order);

-- Actores (fichas)
CREATE TABLE vtt.actors (
  id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  game_id             UUID NOT NULL REFERENCES vtt.games(id) ON DELETE CASCADE,
  owner_id            UUID REFERENCES vtt.users(id) ON DELETE SET NULL,
  type                VARCHAR(20) NOT NULL CHECK (type IN ('pc','npc','monster')),
  name                VARCHAR(200) NOT NULL,
  image_key           TEXT,
  data                JSONB NOT NULL DEFAULT '{}'::jsonb,
  data_schema_version INTEGER NOT NULL DEFAULT 1,
  version             BIGINT NOT NULL DEFAULT 0,
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_actors_game ON vtt.actors(game_id);
CREATE INDEX idx_actors_name_trgm ON vtt.actors USING gin (name gin_trgm_ops);

-- Tokens en escena
CREATE TABLE vtt.tokens (
  id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  scene_id   UUID NOT NULL REFERENCES vtt.scenes(id) ON DELETE CASCADE,
  actor_id   UUID REFERENCES vtt.actors(id) ON DELETE SET NULL,
  name       VARCHAR(200) NOT NULL,
  image_key  TEXT,
  x          DOUBLE PRECISION NOT NULL DEFAULT 0,
  y          DOUBLE PRECISION NOT NULL DEFAULT 0,
  width      DOUBLE PRECISION NOT NULL DEFAULT 70 CHECK (width > 0),
  height     DOUBLE PRECISION NOT NULL DEFAULT 70 CHECK (height > 0),
  rotation   DOUBLE PRECISION NOT NULL DEFAULT 0,
  color      VARCHAR(20),
  visible    BOOLEAN NOT NULL DEFAULT true,   -- false = solo máster
  locked     BOOLEAN NOT NULL DEFAULT false,  -- solo máster lo mueve
  z_index    INTEGER NOT NULL DEFAULT 0,
  version    BIGINT NOT NULL DEFAULT 0,
  layer      VARCHAR(20) NOT NULL DEFAULT 'tokens',
  owner_id   UUID REFERENCES vtt.users(id) ON DELETE SET NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_tokens_scene ON vtt.tokens(scene_id, z_index);
CREATE INDEX idx_tokens_actor ON vtt.tokens(actor_id);

-- Iniciativa (el turno activo vive en games)
CREATE TABLE vtt.initiative (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  game_id     UUID NOT NULL REFERENCES vtt.games(id) ON DELETE CASCADE,
  actor_id    UUID REFERENCES vtt.actors(id) ON DELETE SET NULL,
  token_id    UUID REFERENCES vtt.tokens(id) ON DELETE SET NULL,
  name        VARCHAR(200) NOT NULL,
  value       INTEGER NOT NULL,
  order_index INTEGER NOT NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_initiative_game ON vtt.initiative(game_id, order_index);

-- Tiradas
CREATE TABLE vtt.dice_rolls (
  id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  game_id    UUID NOT NULL REFERENCES vtt.games(id) ON DELETE CASCADE,
  user_id    UUID NOT NULL REFERENCES vtt.users(id) ON DELETE CASCADE,
  actor_id   UUID REFERENCES vtt.actors(id) ON DELETE SET NULL,
  expression VARCHAR(100) NOT NULL,
  result     JSONB NOT NULL,
  visibility VARCHAR(10) NOT NULL DEFAULT 'public'
             CHECK (visibility IN ('public','private','gm')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_rolls_game_time ON vtt.dice_rolls(game_id, created_at DESC);

-- Chat (fase 2; tabla lista)
CREATE TABLE vtt.chat_messages (
  id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  game_id    UUID NOT NULL REFERENCES vtt.games(id) ON DELETE CASCADE,
  user_id    UUID REFERENCES vtt.users(id) ON DELETE SET NULL,
  content    TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_chat_game_time ON vtt.chat_messages(game_id, created_at DESC);

-- Refresh tokens opacos, hasheados y revocables
CREATE TABLE vtt.refresh_tokens (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id     UUID NOT NULL REFERENCES vtt.users(id) ON DELETE CASCADE,
  token_hash  BYTEA NOT NULL UNIQUE,      -- SHA-256 del token; nunca en claro
  expires_at  TIMESTAMPTZ NOT NULL,
  revoked_at  TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  user_agent  TEXT,
  ip          INET
);
CREATE INDEX idx_refresh_user ON vtt.refresh_tokens(user_id);

-- Metadatos de archivos (limpieza de huérfanos, validación, auditoría)
CREATE TABLE vtt.assets (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  game_id     UUID REFERENCES vtt.games(id) ON DELETE CASCADE,
  uploaded_by UUID REFERENCES vtt.users(id) ON DELETE SET NULL,
  object_key  TEXT UNIQUE NOT NULL,
  kind        VARCHAR(20) NOT NULL
              CHECK (kind IN ('map','token','avatar','attachment')),
  mime        VARCHAR(100) NOT NULL,
  size_bytes  BIGINT NOT NULL CHECK (size_bytes > 0),
  sha256      CHAR(64) NOT NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_assets_game ON vtt.assets(game_id);

-- FKs circulares, después de crear las tablas
ALTER TABLE vtt.games
  ADD CONSTRAINT fk_games_active_scene
  FOREIGN KEY (active_scene_id) REFERENCES vtt.scenes(id) ON DELETE SET NULL;

ALTER TABLE vtt.games
  ADD CONSTRAINT fk_games_initiative_turn
  FOREIGN KEY (initiative_turn_id) REFERENCES vtt.initiative(id) ON DELETE SET NULL;

-- updated_at automático
CREATE OR REPLACE FUNCTION vtt.touch_updated_at() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  NEW.updated_at = now();
  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_users_touch  BEFORE UPDATE ON vtt.users
  FOR EACH ROW EXECUTE FUNCTION vtt.touch_updated_at();
CREATE TRIGGER trg_games_touch  BEFORE UPDATE ON vtt.games
  FOR EACH ROW EXECUTE FUNCTION vtt.touch_updated_at();
CREATE TRIGGER trg_scenes_touch BEFORE UPDATE ON vtt.scenes
  FOR EACH ROW EXECUTE FUNCTION vtt.touch_updated_at();
CREATE TRIGGER trg_actors_touch BEFORE UPDATE ON vtt.actors
  FOR EACH ROW EXECUTE FUNCTION vtt.touch_updated_at();
CREATE TRIGGER trg_tokens_touch BEFORE UPDATE ON vtt.tokens
  FOR EACH ROW EXECUTE FUNCTION vtt.touch_updated_at();
