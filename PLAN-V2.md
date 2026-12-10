# Plan de Desarrollo V2 — VTT self-hosted

**Proyecto:** tablero virtual de rol (5e SRD) con control total sobre la infraestructura
**Stack:** React 19 + TypeScript + Konva · Spring Boot 4 / Java 25 · PostgreSQL 17 · Garage (S3) · Docker Compose · Caddy
**Modelo:** web responsive → PWA → desktop (Tauri)
**Última actualización:** 2026-12-05
**Estado:** plan consolidado tras la revisión técnica (`REVISION-PLAN.md`)

---

## 0. Qué cambia respecto a V1

V2 mantiene la visión y el alcance, pero corrige los puntos que habrían obligado a reescribir el núcleo en tiempo real:

| Área | V1 | V2 |
|---|---|---|
| WebSocket | STOMP sobre SockJS, un topic por dominio | WebSocket nativo (sin SockJS), destinos con `/`, canales público/máster, autorización de `SUBSCRIBE` |
| Sincronía | Reemitir movimientos, persistir cada 2 s | Versión por token, supresión de eco, `MOVE_END`, snapshot + resync al reconectar |
| Datos ocultos | `visible` + filtrado en cliente | Canal `/dm` solo para máster y `/user/queue` para privados |
| Escena activa | Solo evento en memoria | `games.active_scene_id` persistido |
| Iniciativa | `active` por fila | Turno y ronda en `games`, entradas ordenadas |
| Auth | Access 15 min + refresh stateless | Refresh opaco revocable con rotación, CSRF, expiración de WS |
| Archivos | `map_url` prefirmada | `map_key` + subdominio `files.` con cache inmutable; subida proxy con validación real |
| Backups | `pg_dump` al almacenamiento del mismo VPS | Copia off-site cifrada + prueba de restauración |
| Proceso | Fases 0–8 | Fase 1.5 de contratos congelados, DoD con sync/reconnect, 20–30 % de colchón |

Los cambios de producto que requieren una decisión tuya están en §17, con un valor por defecto ya elegido.

---

## 1. Resumen ejecutivo

MVP jugable con cuatro capacidades:

1. **Tablero** con mapas subidos, grid, tokens y sincronización en tiempo real.
2. **Iniciativa** compartida con turnos y rondas.
3. **Tiradas de dados** visibles para la mesa, con privadas reales.
4. **Fichas básicas** de PC, NPC y monstruo.

Filosofía: **no automatizar reglas en el MVP**. El sistema facilita; el máster y los jugadores resuelven. Presencial y online conviven: una pantalla puede proyectar el tablero mientras los jugadores usan fichas y dados físicos.

Restricción de escala: "sin límite de jugadores" significa **2–12 personas fluidas por partida** y una sola instancia de backend para decenas de partidas concurrentes. No se optimiza para 1.000 jugadores.

**Criterio de MVP:** 1 máster + 3 jugadores completan una sesión de 1 h sin bugs bloqueantes.

---

## 2. Alcance

> **Dos numeraciones de fases.** Las secciones 2.1–2.4 agrupan el alcance por **fase de producto** (1–4). El roadmap de §12 usa **fases de ejecución** (0–8). Equivalencias: producto 1 = ejecución 0–5; producto 2 = ejecución 6; producto 3 = ejecución 7; producto 4 = ejecución 8. En el resto de los documentos, "fase N" sin más se refiere a la **ejecución** (§12): p. ej. "chat: fase 6", "transferencia de máster: fase 5".

### 2.1. En el MVP (Fase 1)

- Registro/login con access token en memoria y refresh revocable.
- Crear partida con código de invitación; unirse, listar mis partidas.
- Escenas: crear, subir mapa, definir grid, activar escena (persistida).
- Tokens: crear, mover, ocultar, bloquear, apilar, eliminar.
- Sincronización en tiempo real con reconexión y re-sincronización.
- Iniciativa: entradas, reordenar, turno actual, ronda.
- Dados d4–d100 con parser acotado, log público y tiradas privadas.
- Fichas: nombre, tipo, atributos, HP, CA, velocidad, notas y campos 5e básicos.
- Permisos máster/jugador/espectador aplicados **en servidor**.
- Responsive usable en tablet; móvil limitado a consulta y dados.
- Presencia (quién está conectado).

### 2.2. Fase 2 (herramientas de máster)

- Capas (mapa, objetos, tokens, niebla).
- Niebla de guerra manual (pincel + polígonos) sobre el canal máster/público ya existente.
- Medición de distancia y plantillas de cono/círculo/línea.
- Chat de partida.
- Importación SRD 5.1/5.2 (monstruos, hechizos, equipo).
- Biblioteca de actores reutilizables por partida.

### 2.3. Fase 3 (editor y contenido)

- Editor de mapas con stamps y tiles.
- Inventario e items.
- Import/export de campaña.

### 2.4. Fase 4 (distribución)

- PWA instalable con offline básico (shell y assets).
- Desktop con Tauri.

### 2.5. Fuera de alcance

- Automatización completa de reglas.
- Visión dinámica y luces.
- Audio/video integrado.
- Múltiples sistemas de juego (solo 5e SRD).
- App móvil nativa separada.
- Escalado horizontal multi-instancia (se documenta cómo hacerlo, no se implementa).

---

## 3. Stack y decisiones técnicas

| Capa | Elección | Nota |
|---|---|---|
| Frontend | React 19 + TypeScript + Vite | Versiones pinneadas |
| Tablero | Konva 9 + react-konva | Capas, drag, zoom, touch |
| Estado | Zustand 5 | Slices + selectores; sin persistir tokens |
| UI | Tailwind 4 + shadcn/ui | Tailwind CSS-first |
| Formularios | React Hook Form + Zod | Schema compartido con contratos |
| Backend | Spring Boot 4.0 + Java 25 | Alternativa estable: Boot 3.5 + Java 21 |
| WebSocket | STOMP nativo sobre WebSocket | **Sin SockJS** (eliminado en Framework 7) |
| Seguridad | Spring Security 7 + JWT (Nimbus) | Access en memoria; refresh opaco rotativo |
| ORM | Spring Data JPA + Hibernate | `ddl-auto=validate` |
| Hot path | JDBC batch (`JdbcTemplate`) | Movimiento de tokens fuera de JPA |
| Migraciones | Flyway | `V1__init.sql`, inmutables |
| Base de datos | PostgreSQL 17 | JSONB, `pg_trgm`, `citext` |
| Archivos | Garage v2.x (un nodo) | AGPL-3.0; API S3; lectura pública por modo website. Sustituye a MinIO (ver §3.1) |
| Proxy | Caddy 2 | TLS automático; subdominio `files.` |
| Contenedores | Docker + Compose | Sin Kubernetes |
| CI/CD | GitHub Actions + GHCR | Build en CI, no en el VPS |
| Desktop | Tauri (fase 4) | Reutiliza el web build |

### 3.1. Decisiones clave y por qué

- **Una sola instancia de backend.** SimpleBroker, presencia y contadores de versión viven en memoria. Escalar exige broker relay + Redis + sticky sessions; fuera de alcance. Documentado como ADR.
- **WebSocket nativo.** SockJS está deprecado y no aporta en navegadores actuales; además complica el proxy.
- **Mutaciones por REST, tiempo real por WS.** Crear/editar/borrar tokens, actores, escenas e iniciativa va por REST (validación única, idempotencia, tests sencillos) y el servidor difunde el evento por WS. Solo el movimiento de tokens y las tiradas van por WS por latencia.
- **PostgreSQL 17.** `citext` para email/usuario case-insensitive, JSONB para fichas, `pg_trgm` para búsqueda futura. `gen_random_uuid()` es nativo desde PG13; no hace falta `pgcrypto`.
- **Garage con subdominio propio.** Evita firmas rotas por proxy y permite cache inmutable en mapas y tokens. Se eligió sobre MinIO porque no se localizó la imagen oficial de MinIO en Docker Hub ni en Quay (2026-12-06). Garage corre en modo de un solo nodo (`replication_factor = 1`): su guía lo desaconseja para producción por la falta de redundancia, así que el backup off-site de §10.5 es obligatorio, no opcional. La lectura pública usa el modo website del bucket (`infra/garage/init.sh`), servido por Caddy con `Host: <bucket>.web.garage`.
- **Backups off-site.** El backup en el mismo host no es un backup.

### 3.2. Versiones y pinneado

> **Verificado (2026-12-06):** Spring Boot 4.2.0 es estable, exige Java 17+ y funciona con Java 25; el proyecto usa Boot 4.2.0 + Java 25. **No se confirmó** que SockJS esté eliminado en Framework 7 (su documentación aún lo incluye); el plan usa WebSocket nativo igualmente. La imagen oficial de MinIO no se encontró; el almacenamiento es Garage `dxflrs/garage:v2.6.0`.

- Pinnea imágenes Docker por tag exacto (nunca `latest`): `postgres:17.5-alpine`, `dxflrs/garage:v2.6.0`, `caddy:2.10-alpine`.
- Pinnea dependencias del frontend con lockfile y Renovate/Dependabot.
- Spring Boot 4 y Java 25 son el default; si prefieres ecosistema más probado, Boot 3.5 + Java 21 funciona con este mismo plan salvo las APIs de Security 7.

---

## 4. Arquitectura

```text
┌─────────────────────────────────────────────────────────────┐
│                     Navegador (React SPA)                   │
│  Login · Lobby · Tablero (Konva) · Fichas · Dados           │
└───────────┬──────────────────────────────┬──────────────────┘
            │ HTTPS                        │ WSS (/ws)
            ▼                              ▼
┌─────────────────────────────────────────────────────────────┐
│                        Caddy 2                              │
│   vtt.dominio → frontend/backend     files.dominio → Garage │
└───────────┬──────────────────────────────┬──────────────────┘
            │                              │
            ▼                              ▼
┌──────────────────────┐        ┌──────────────────────┐
│  Frontend estático   │        │  Spring Boot 4       │
│  (build Vite)        │        │  REST + STOMP        │
└──────────────────────┘        └───────┬──────────────┘
                                        │
                 ┌──────────────────────┼──────────────────────┐
                 ▼                      ▼                      ▼
         ┌───────────────┐      ┌───────────────┐      ┌───────────────┐
         │ PostgreSQL 17 │      │    Garage     │      │  Disco host   │
         │  schema vtt   │      │  assets S3    │      │  logs/tmp     │
         └───────────────┘      └───────────────┘      └───────────────┘
                                        │
                                        ▼
                             ┌──────────────────────┐
                             │ Backup off-site      │
                             │ restic/Borg → B2     │
                             └──────────────────────┘
```

Flujo de datos en tiempo real:

1. El cliente mueve un token localmente (optimista).
2. Envía `tokens.move` por STOMP como máximo ~20 veces/s.
3. El servidor valida permisos, asigna `version`, difunde `TOKEN_MOVED` y encola la persistencia.
4. Al soltar, envía `tokens.moveEnd`; el servidor persiste inmediatamente.
5. Los demás clientes aplican el evento si `version` es mayor y no es su propio eco.
6. Si un cliente se reconecta, pide un snapshot REST y reemplaza su estado antes de aceptar deltas.

---

## 5. Modelo de datos

### 5.1. Principios

- Schema `vtt` separado de `public`; Flyway lo crea (`create-schemas: true`), no `V1`.
- IDs UUID; `gen_random_uuid()` nativo.
- `TIMESTAMPTZ` en todo.
- `updated_at` mantenido por trigger, no por convención.
- JSONB solo para lo que de verdad es flexible (ficha, settings, config de grid). Lo estructural va en columnas.
- Migraciones inmutables: `V1` no se edita nunca; cambios como `V2__...sql`.

### 5.2. `V1__init.sql`

```sql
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
```

Notas:

- `citext` da unicidad case-insensitive sin índices funcionales. Si el proveedor no permite extensiones, sustituir por `UNIQUE (lower(email))`.
- `games.master_id ON DELETE RESTRICT`: borrar una cuenta exige transferir o borrar sus partidas antes. Forma parte del flujo de baja de cuenta.
- El rol `master` en `members` se crea junto con la partida; el servicio lo garantiza.
- `tokens.visible = false` significa "oculto a jugadores y espectadores", no "no renderizado".
- `tokens.locked = true` solo lo mueve el máster (útil para puertas, trampas, objetos).
- `assets.game_id` cascadea la fila, pero **no** el objeto en Garage: un job de limpieza borra huérfanos.
- No se añade GIN sobre `actors.data` todavía; llega con el compendio (fase 2) cuando haya búsquedas reales.

### 5.3. Ficha `actors.data` (v1)

```json
{
  "schemaVersion": 1,
  "level": 3,
  "class": "Wizard",
  "race": "Elf",
  "background": "Sage",
  "alignment": "NG",
  "abilities": { "str": 8, "dex": 14, "con": 12, "int": 16, "wis": 11, "cha": 10 },
  "hp": { "current": 20, "max": 20, "temp": 0 },
  "deathSaves": { "successes": 0, "failures": 0 },
  "ac": 13,
  "speed": 30,
  "initiativeBonus": 2,
  "proficiencyBonus": 2,
  "saves": { "str": false, "dex": false, "con": false, "int": true, "wis": true, "cha": false },
  "skills": { "arcana": "proficient", "history": "proficient" },
  "spells": [
    { "name": "Magic Missile", "level": 1, "prepared": true },
    { "name": "Shield", "level": 1, "prepared": true }
  ],
  "inventory": [
    { "name": "Spellbook", "qty": 1 },
    { "name": "Dagger", "qty": 2 }
  ],
  "notes": "Aprendiz de la Torre de X"
}
```

- El backend valida el núcleo con un JSON Schema versionado (`contracts/schemas/actor-data.v1.json`). Campos desconocidos se conservan, pero el núcleo debe ser válido.
- `schemaVersion` permite migrar fichas sin romper clientes viejos.
- Límite de tamaño del JSON: 64 KB por actor.
- Si en Fase 4 necesitas ordenar por HP/CA en servidor, se añaden columnas `hp_current`, `hp_max`, `ac` y se rellenan desde el JSON; no se consulta JSONB en caliente.

### 5.4. Migraciones y arranque

```yaml
spring:
  flyway:
    schemas: vtt
    default-schema: vtt
    create-schemas: true
    validate-on-migrate: true
  jpa:
    hibernate:
      ddl-auto: validate
    properties:
      hibernate:
        default_schema: vtt
        jdbc.time_zone: UTC
```

Reglas:

- `V1` crea tablas, no el schema.
- Nunca editar una migración aplicada; añadir `V2__...`.
- En despliegue: backup antes de migrar y healthcheck después.
- Tests de migración con Testcontainers: aplicar todas las migraciones sobre una base limpia y validar que Hibernate arranca.

---

## 6. Contrato WebSocket (STOMP)

### 6.1. Conexión y autenticación

```text
URL:        wss://vtt.dominio/ws
Protocolo:  WebSocket nativo + STOMP 1.2
Auth:       header Authorization: Bearer <accessToken> en el frame CONNECT
Heartbeat:  servidor y cliente 10 s / 10 s
```

- **Sin SockJS.**
- Interceptor de `CONNECT`: valida firma, `exp`, `typ=access`, usuario activo y guarda `userId`, `role` y `expiresAt` en atributos de sesión.
- Interceptor de `SUBSCRIBE`: extrae `gameId` del destino y verifica membresía. Sin esto, cualquier autenticado puede espiar partidas ajenas.
- Interceptor de `SEND`: revalida membresía, expiración y rate limit.
- Al expirar el access token, el servidor envía `ERROR` y cierra la sesión; el cliente refresca y reconecta. Una WebSocket abierta **no** expira sola.

### 6.2. Destinos

Topics (suscripción):

```text
/topic/games/{gameId}/tokens      tokens visibles, creación, borrado, cambios
/topic/games/{gameId}/dm          tokens ocultos, stat blocks completos, dados gm
/topic/games/{gameId}/initiative  orden, turno, ronda
/topic/games/{gameId}/dice        tiradas públicas
/topic/games/{gameId}/scene       escena activada
/topic/games/{gameId}/actors      cambios de ficha visibles
/topic/games/{gameId}/presence    altas/bajas de conexión
/topic/games/{gameId}/pointers    ping y regla compartida (efímeros, sin seq; contracts.md §6.5)
```

Colas de usuario:

```text
/user/queue/games/{gameId}/dice   tiradas privadas (solo emisor)
/user/queue/errors                errores de validación/permiso
```

Envío (solo lo que necesita latencia):

```text
/app/games/{gameId}/tokens.move
/app/games/{gameId}/tokens.moveEnd
/app/games/{gameId}/dice.roll
/app/games/{gameId}/pointer.ping
/app/games/{gameId}/pointer.ruler
```

Todo lo demás (crear/editar/borrar tokens, actores, escenas, iniciativa) va por **REST** y el servidor difunde el evento por STOMP. Regla: una sola ruta de validación por mutación.

### 6.3. Envelope común

Todo evento lleva:

```json
{
  "eventId": "uuid",
  "type": "TOKEN_MOVED",
  "gameId": "uuid",
  "sceneId": "uuid-o-null",
  "by": "userId",
  "version": 42,
  "ts": "2026-12-05T18:00:00Z"
}
```

- `eventId`: deduplicación en cliente.
- `version`: solo en entidades versionadas (tokens). Resuelve carreras y ecos.
- `ts`: latencia y depuración.
- `by`: supresión de eco.
- `seq`: contador monótono por partida, asignado tras el commit y común a todos los topics. Es el corte del snapshot (`ts` ya no se usa para eso). Detalle en `docs/contracts.md` §5.1.1.
- `audience`: `public` o `dm` en los eventos con variante dual (`SCENE_ACTIVATED`, `INITIATIVE_*`, `ACTOR_UPDATED`). El cliente máster aplica solo la variante `dm` (`docs/contracts.md` §5.1.2).

### 6.4. Eventos

| Tipo | Canal | Payload además del envelope |
|---|---|---|
| `TOKEN_MOVED` | tokens | `tokenId`, `x`, `y`, `rotation`, `version` |
| `TOKEN_MOVE_END` | tokens | `tokenId`, `x`, `y`, `rotation`, `version` |
| `TOKEN_CREATED` | tokens / dm | `token` completo |
| `TOKEN_UPDATED` | tokens / dm | `token` completo (incluye `version`) |
| `TOKEN_DELETED` | tokens / dm | `tokenId` |
| `SCENE_ACTIVATED` | scene | `sceneId`, `scene`, `tokens[]` visibles |
| `INITIATIVE_UPDATED` | initiative | `entries[]`, `round`, `turnId`, `phase` |
| `INITIATIVE_TURN_CHANGED` | initiative | `turnId`, `round`, `orderIndex` |
| `DICE_ROLLED` | dice / user | `roll` completo |
| `ACTOR_UPDATED` | actors / dm | `actorId`, `version`, `data`, `name` |
| `PRESENCE_STATE` | presence | `members[]` (al suscribirse) |
| `PRESENCE_JOINED` | presence | `userId`, `displayName`, `role`, `sessions` |
| `PRESENCE_LEFT` | presence | `userId`, `sessions` |
| `ERROR` | user/errors | `code`, `message`, `correlationId` |

Ejemplos:

```json
{
  "eventId": "8d1f...",
  "type": "TOKEN_MOVED",
  "gameId": "7c2e...",
  "sceneId": "a91b...",
  "tokenId": "f30d...",
  "x": 350.5,
  "y": 210.0,
  "rotation": 0,
  "version": 43,
  "by": "user-1",
  "ts": "2026-12-05T18:00:00Z"
}
```

```json
{
  "type": "DICE_ROLLED",
  "rollId": "uuid",
  "userId": "uuid",
  "userName": "Aria",
  "actorId": "uuid-o-null",
  "expression": "1d20+3",
  "result": {
    "terms": [{ "sides": 20, "values": [14] }],
    "modifier": 3,
    "total": 17
  },
  "visibility": "public",
  "ts": "2026-12-05T18:00:00Z"
}
```

### 6.5. Versiones y supresión de eco

- El servidor asigna `version` por token (contador en memoria, persistido en cada flush). El cliente nunca la envía.
- El cliente aplica un evento remoto solo si `version > lastKnownVersion[tokenId]`.
- Mientras arrastra, ignora eventos de ese token con `by == self`.
- Al soltar (`moveEnd`), el servidor persiste de inmediato y difunde la versión final; el cliente la acepta.
- Posiciones remotas se interpolan ~100 ms para evitar saltos.
- Si el servidor se reinicia, las conexiones caen; al reconectar se hace snapshot y se reinician los contadores locales. `serverBootId` en el snapshot permite detectar el caso.

### 6.6. Sincronización y reconexión

```text
1. Cliente abre WS y se suscribe (o resuscribe).
2. Bufferea eventos entrantes y recuerda eventIds.
3. GET /api/v1/games/{id}/state  → snapshot filtrado por rol.
4. Reemplaza el estado local y descarta eventos con seq <= snapshot.lastSeq.
5. Aplica los eventos buffereados con seq > lastSeq, en orden de seq (con chequeo de versión).
6. Pasa a LIVE.
```

Snapshot:

```json
{
  "serverBootId": "uuid",
  "snapshotAt": "2026-12-05T18:00:00Z",
  "lastSeq": 1286,
  "game": { "id": "...", "name": "...", "role": "player", "settings": {} },
  "members": [],
  "scenes": [],
  "activeSceneId": "...",
  "scene": { "id": "...", "mapKey": "...", "width": 2000, "height": 2000, "gridSize": 70, "gridType": "square" },
  "tokens": [],
  "actors": [],
  "actorsFull": [],
  "initiative": { "round": 2, "turnId": "...", "entries": [] },
  "presence": []
}
```

- El snapshot se filtra en servidor: un jugador no recibe tokens ocultos ni stat blocks de monstruos.
- Si el cliente está en `SYNCING`, bloquea el envío de movimientos.
- Backoff exponencial con jitter: 1 s, 2 s, 4 s… máximo 30 s.
- Tras reconectar, si el snapshot falla 3 veces, mostrar estado degradado y botón de recarga.

### 6.7. Presencia

- `SessionConnectedEvent`, `SessionSubscribeEvent` y `SessionDisconnectEvent` mantienen un registro `sessionId → {userId, games}`.
- Presencia por partida se calcula por suscripciones a los topics de esa partida.
- Soportar varias pestañas: contar sesiones por usuario, no un booleano.
- Al suscribirse, el servidor envía `PRESENCE_STATE` solo a esa sesión.
- Los heartbeats detectan conexiones muertas; al desconectar se emite `PRESENCE_LEFT`.
- En desconexión se hace flush de los movimientos pendientes de ese usuario.

### 6.8. Dados

- El cliente envía la expresión; **el servidor tira**. Nunca se acepta un resultado del cliente.
- Gramática MVP:

```text
expr := [N] ("d" | "D") S [ ("+" | "-") Z ]
N ∈ [1,100] (por defecto 1)
S ∈ {4,6,8,10,12,20,100}
Z ∈ [0,999] (opcional; el signo va en el operador)
```

- Se rechaza cualquier otra forma; máximo 100 dados por tirada.
- Límite: 10 tiradas / 10 s por sesión.
- `visibility`: `public` → topic; `private` → solo emisor; `gm` → emisor y máster (user queues).
- La tirada se persiste en `dice_rolls` antes de difundir. Si la persistencia falla, no se difunde.
- Ventaja/desventaja: campo `mode` de la petición, solo con un único d20 (`docs/contracts.md` §6.3).

### 6.9. Permisos (aplicados en servidor)

| Acción | Máster | Jugador dueño | Otro jugador | Espectador |
|---|---|---|---|---|
| Suscribirse a topics públicos | ✅ | ✅ | ✅ | ✅ |
| Suscribirse a `/dm` | ✅ | ❌ | ❌ | ❌ |
| Ver tokens ocultos | ✅ | ❌ | ❌ | ❌ |
| Mover token | ✅ todos | ✅ propios | ❌ | ❌ |
| Crear/borrar token | ✅ | ❌ | ❌ | ❌ |
| Editar token (visible, lock, z, color) | ✅ | ❌ | ❌ | ❌ |
| Activar escena | ✅ | ❌ | ❌ | ❌ |
| Editar ficha | ✅ todas | ✅ propias PC | ❌ | ❌ |
| Ver ficha completa | ✅ todas | ✅ propia | ❌ (resumen) | ❌ (resumen) |
| Editar iniciativa / turno | ✅ | ❌ | ❌ | ❌ |
| Tirar dados públicos | ✅ | ✅ | ✅ | ✅ |
| Tirar dados privados | ✅ | ✅ | ✅ | ❌ |
| Ver tirada privada ajena | ❌ | ❌ | ❌ | ❌ |
| Subir mapa/token al juego | ✅ | ❌ | ❌ | ❌ |
| Subir avatar propio | ✅ | ✅ | ✅ | ✅ |

"Token propio" = `tokens.owner_id = userId` o `actors.owner_id = userId`, y `locked = false`. El máster ignora `locked`.

### 6.10. Límites y backpressure

- `setMessageSizeLimit(64 KB)`, `setSendBufferSizeLimit`, `setSendTimeLimit`.
- Rate limit por sesión: 30 movimientos/s, 10 dados/10 s, 30 suscripciones/min (la tabla completa está en `docs/contracts.md` §12, que prevalece).
- Máximo 12 clientes recomendados por partida; el servidor no lo impone, pero se documenta.
- Los errores de validación no cierran la conexión salvo violación de autenticación o autorización de suscripción.

---

## 7. API REST

Base: `/api/v1`. Errores con `ProblemDetail` (RFC 7807) + `code` estable + `correlationId`.

### 7.1. Endpoints

| Método | Ruta | Permiso | Nota |
|---|---|---|---|
| POST | `/auth/register` | público | Rate limit; modo abierto o invitación |
| POST | `/auth/login` | público | Devuelve access + set-cookie refresh |
| POST | `/auth/refresh` | cookie + CSRF | Rotación de refresh |
| POST | `/auth/logout` | cookie + CSRF | Revoca la familia de refresh y borra cookies (funciona aunque el access haya caducado) |
| GET | `/me` | autenticado | Usuario y membresías |
| GET | `/games` | autenticado | Mis partidas |
| POST | `/games` | autenticado | Crea partida + miembro máster |
| GET | `/games/{id}` | miembro | |
| PATCH | `/games/{id}` | máster | Nombre, settings |
| DELETE | `/games/{id}` | máster | Borrado en cascada |
| POST | `/games/join` | autenticado | `{ inviteCode, role? }`; `role` opcional `player`/`spectator` |
| GET | `/games/{id}/state` | miembro | Snapshot de sincronización |
| POST | `/games/{id}/invite/rotate` | máster | Nuevo código |
| DELETE | `/games/{id}/members/{userId}` | máster | Expulsar (no al máster) |
| DELETE | `/games/{id}/members/me` | miembro no máster | Abandonar; emite `MEMBER_REMOVED` (`LEFT`). El máster recibe `409` |
| PATCH | `/games/{id}/members/{userId}` | máster | Cambiar rol (`player`/`spectator`). Roadmap fase 5; cierra sesiones WS del afectado |
| GET | `/games/{id}/scenes` | miembro | |
| POST | `/games/{id}/scenes` | máster | |
| PUT | `/games/{id}/scenes/order` | máster | Reordenar escenas en bloque; emite `SCENES_CHANGED` |
| PATCH | `/scenes/{id}` | máster | Grid, nombre, config |
| DELETE | `/scenes/{id}` | máster | |
| POST | `/scenes/{id}/activate` | máster | Persiste y difunde |
| PATCH | `/scenes/{id}/fog` | máster | Niebla: activar, revelar/ocultar casillas, cubrir todo (contracts.md §7.18) |
| GET/POST | `/bestiary` | usuario | Bestiario propio (privado, común a todas sus partidas; máx. 1000) |
| GET/PUT/DELETE | `/bestiary/{id}` | dueño | PUT con `version` (409 si cambió); ajena = 404 |
| POST | `/games/{gameId}/bestiary/{id}/spawn` | máster + dueño de la entrada | `count` 1–20, `hp` average/roll, `hidden`, `x`/`y`: crea una ficha de monstruo (copia) y un token por ejemplar |
| GET | `/scenes/{id}/tokens` | miembro | Filtrado por rol |
| POST | `/scenes/{id}/tokens` | máster | |
| PATCH | `/tokens/{id}` | máster | Nombre, visible, lock, z, color, tamaño (`width`/`height`), imagen (`imageKey`, asset de la partida), `conditions`; el movimiento va por WS |
| DELETE | `/tokens/{id}` | máster | |
| POST | `/tokens/{id}/duplicate` | máster | Copia a su lado con nombre numerado; copia la ficha si es PNJ/monstruo (PG al máximo) |
| GET | `/games/{id}/actors` | miembro | Resumen o completo según rol |
| POST | `/games/{id}/actors` | máster / jugador (PC propia) | |
| GET | `/actors/{id}` | miembro | Filtrado |
| PATCH | `/actors/{id}` | máster / dueño | Merge Patch + `version` |
| DELETE | `/actors/{id}` | máster / dueño | |
| POST | `/actors/{id}/hp` | máster / dueño del PJ | `kind` damage/heal/temp, `amount` 0–9999, `critical`. Sobre el valor actual, sin `version`. El daño gasta primero los temporales; un PJ a 0 PG empieza salvaciones (`data.deathSaves`); daño a 0 PG suma 1 fallo (2 si crítico); daño sobrante ≥ máximo, muerte |
| POST | `/actors/{id}/death-save` | máster / dueño del PJ | `mode`. d20 público: 10+ éxito, 1 dos fallos, 20 recupera 1 PG. 409 `NOT_DYING` si no está a 0 PG, o ya estable o muerto |
| GET | `/games/{id}/initiative` | miembro | |
| POST | `/games/{id}/initiative` | máster | Añadir entrada; sin `value`, el servidor tira 1d20 + mod. de DES + `initiativeBonus` de la ficha |
| PATCH | `/initiative/{id}` | máster | Valor, nombre, orden |
| DELETE | `/initiative/{id}` | máster | |
| PUT | `/games/{id}/initiative/order` | máster | Reordenar en bloque |
| POST | `/games/{id}/initiative/next` | máster | Avanza turno/ronda |
| POST | `/games/{id}/initiative/end` | máster | Termina combate |
| POST | `/games/{id}/combat/start` | máster | `tokenIds` (opcional; por defecto, todos los de la escena activa). Los PJ de jugadores quedan pendientes; el resto tira ya. 409 `COMBAT_ACTIVE` si ya hay uno |
| POST | `/initiative/{id}/roll` | jugador que la tira (`rollerId`) o máster | `mode` normal/advantage/disadvantage; d20 + DES + bono, tirada pública. 409 `ALREADY_ROLLED`. Sin pendientes: ronda 1 |
| POST | `/games/{id}/combat/roll-pending` | máster | Tira por los que faltan y empieza la ronda 1 |
| POST | `/games/{id}/combat/end` | máster | Igual que `/initiative/end` |
| GET | `/games/{id}/dice?limit=50` | miembro | Log de tiradas filtrado por visibilidad |
| POST | `/files` | según tipo | Multipart; valida MIME real y dimensiones |
| DELETE | `/files/{assetId}` | máster / dueño | Borra objeto + fila |
| GET | `/actuator/health` | interno | Liveness/readiness |

### 7.2. Convenciones

- `201` + `Location` al crear; `204` al borrar.
- `409` en conflicto de versión o invitación inválida/expirada.
- `422` en validación de negocio; `400` en JSON malformado.
- `PATCH /actors/{id}` usa **JSON Merge Patch** y exige `version`; si no coincide → `409` con el actor actual.
- Listados con `?page=&size=` solo donde pueda crecer (actores, dados); el resto cabe en memoria.
- `Idempotency-Key` opcional en creación de partidas y subidas.
- OpenAPI generado con springdoc; cliente TS generado en CI (`openapi-typescript`).

### 7.3. Subida de archivos

Flujo elegido: **proxy por backend** (streaming a Garage por la API S3), no prefirmado directo.

1. `POST /api/v1/files` multipart: `file`, `kind`, `gameId?`.
2. Límites: 10 MB mapas, 2 MB tokens/avatares; `image/png`, `image/jpeg`, `image/webp`.
3. Validación real: magic bytes, dimensiones (máx. 8192×8192), MIME declarado vs detectado.
4. Hash SHA-256 y fila en `assets`.
5. Objeto en `vtt-assets/games/{gameId}/maps/{uuid}.webp` (o `avatars/{userId}/...`).
6. Respuesta: `{ assetId, key, url }`, con `url = https://files.dominio/{key}`.
7. Opcional P1: re-encodear a WebP y generar thumbnail; elimina EXIF y payloads.
8. Job de limpieza: assets sin referencia y objetos sin fila, con >30 días.

Ventaja frente a prefirmado: una sola ruta de validación y no hace falta CORS en Garage. Coste: el backend mueve los bytes; con 10 MB y pocas subidas es irrelevante.

### 7.4. Hot path de tokens

- `PATCH /tokens/{id}` para cambios estructurales (visible, lock, z, color, tamaño).
- Movimiento fino por WS.
- El servidor mantiene `ConcurrentHashMap<UUID, PendingMove>`.
- Cada movimiento aceptado incrementa `version` en memoria y se difunde.
- Flush batch cada 1–2 s con `JdbcTemplate`; flush inmediato en `moveEnd`, cambio de escena, borrado y desconexión.
- En arranque, las versiones se siembran de BD al cargar la escena.

---

## 8. Autenticación y seguridad

### 8.1. Ciclo de vida

```text
Login:
  → access JWT (15 min) en el body, solo en memoria
  → refresh opaco (32 bytes) en cookie HttpOnly

Petición:
  → Authorization: Bearer <access>

Al caducar (o a los 12 min):
  → POST /auth/refresh con cookie + CSRF
  → nuevo access y refresh rotado
  → reconectar WS con el nuevo access

Logout:
  → revoca refresh (familia completa) y borra cookie
```

- Refresh **opaco**, no JWT: 32 bytes aleatorios, hash SHA-256 en BD, 7 días.
- Rotación en cada refresh; si se reutiliza un token ya rotado, se revoca la familia entera (detección de robo).
- Cookie: `HttpOnly; Secure; SameSite=Lax; Path=/api/v1/auth`.
- CSRF en `refresh`/`logout`: cookie `XSRF-TOKEN` legible + header `X-XSRF-TOKEN`.
- Access token: HS256 con secreto de ≥256 bits desde entorno, emisor y audiencia fijos, `jti`.
- Contraseñas: Argon2id (o BCrypt coste 12). Longitud mínima 10.
- Rate limit: login 10/5 min por IP, registro 30/h por IP, refresh 60/h por sesión.
- Mismo error para usuario inexistente y contraseña incorrecta.
- No hay recuperación de contraseña por email en el MVP: script de admin documentado en el runbook. Si el registro es público, se añade verificación de email antes de la beta.

### 8.2. CORS y CSRF

- Producción: mismo origen (`vtt.dominio`), sin CORS.
- Desarrollo: Vite proxy `/api` y `/ws` hacia `localhost:8080`; tampoco hace falta CORS.
- Si se accede directo al backend: `allowCredentials(true)` + origen explícito, nunca `*`.

### 8.3. Cabeceras y hardening

- HSTS, `X-Content-Type-Options: nosniff`, `Referrer-Policy: same-origin`, `X-Frame-Options: DENY`.
- CSP: `default-src 'self'; img-src 'self' https://files.dominio data: blob:; connect-src 'self' wss://vtt.dominio; style-src 'self' 'unsafe-inline'; script-src 'self'`.
- Sanitizar notas/chat si algún día admiten HTML (DOMPurify); hoy React escapa.
- Nunca `dangerouslySetInnerHTML` con contenido de usuario.
- Dependabot + `npm audit` + Trivy opcional en CI.

### 8.4. Autorización

- Toda decisión en servidor; el cliente solo oculta UI.
- `GameAccessService.requireMember(gameId, userId)` y `requireMaster(...)` en REST.
- Caché Caffeine `(userId, gameId) → role` con TTL 60 s; invalidar al expulsar o cambiar rol.
- Filtrado de payloads por rol antes de difundir (tokens ocultos, stat blocks, tiradas privadas).
- Test explícito: usuario B no puede suscribirse ni enviar a la partida de A.

### 8.5. Secretos

- `.env` fuera de git, permisos 600; `.env.example` documentado.
- `JWT_SECRET` generado con `openssl rand -base64 48`.
- Rotación documentada: aceptar dos claves durante 24 h (`kid`) antes de retirar la vieja.
- Backups de secretos cifrados aparte.

### 8.6. Bajas y GDPR

- `DELETE /api/v1/me` (fase 5): transferir o borrar partidas como máster, anonimizar dados personales, revocar refresh tokens.
- Exportación de datos del usuario en JSON.
- Política de privacidad y TyC visibles antes de abrir registro.
- Retención: backups 7 diarias + 4 semanales + 3 mensuales.

---

## 9. Frontend

### 9.1. Estructura

```text
frontend/
  src/
    api/            cliente REST generado + fetch wrapper
    ws/             conexión STOMP, reconexión, buffer de sync
    features/
      auth/
      lobby/
      board/        Konva, capas, tokens, grid
      initiative/
      dice/
      sheet/
      presence/
    shared/
      components/   shadcn/ui
      hooks/
      i18n/         es.ts (estructura preparada)
      stores/       slices Zustand
      types/        re-export de contracts
```

`packages/contracts` (pnpm workspace) contiene tipos de eventos WS, schemas Zod de ficha y JSON Schema canónico para el backend.

### 9.2. Estado (Zustand)

Slices:

- `auth`: usuario, access token en memoria, estado de refresh.
- `connection`: `IDLE | CONNECTING | SYNCING | LIVE | DEGRADED`.
- `game`: partida, rol, miembros.
- `scene`: escena activa, escenas, tokens.
- `initiative`: entradas, turno, ronda.
- `dice`: últimas N tiradas (máx. 100 en memoria).
- `ui`: paneles, selección, modales.

Reglas:

- No persistir tokens ni escenas en `localStorage`.
- Selectores granulares (`useShallow`) para que mover un token no re-renderice los 50.
- `tokenVersion: Record<tokenId, number>` para descartar eventos viejos.
- El drag actualiza el nodo Konva de forma imperativa y el store a ~20 Hz; al soltar, sincroniza.

### 9.3. Konva

- Capas: `map` (`listening=false`), `grid` (`listening=false`), `tokens`, `overlay`.
- Pan/zoom transformando el `Stage`, no recalculando cada token.
- `perfectDrawEnabled={false}`, `cache()` en imágenes, `pixelRatio` ajustado.
- Token: imagen o círculo con inicial; borde por color; barra de HP opcional; icono de bloqueo.
- Drag: `onDragMove` con rAF + throttle 50 ms; `onDragEnd` envía `moveEnd`.
- Remotos: interpolar posición ~100 ms; nunca interpolar el token propio en drag.
- Touch: un dedo arrastra token, dos dedos pan/pinch; probar en tablet desde Fase 0.
- Grid: líneas para cuadrado; hexágonos con `grid_config.orientation` y `offset`; `none` para mapas sin grid.
- Escala: 30–60 tokens por escena es el objetivo realista del MVP.

### 9.4. Sincronización en cliente

- Al montar el tablero: conectar → suscribir → snapshot → replay buffer → LIVE.
- Los eventos se parsean con Zod; un evento inválido se descarta y se registra (no rompe la UI).
- Si llega un `TOKEN_CREATED` de un token que ya existe, se reemplaza por `version`.
- Si `version` es menor o igual, se ignora.
- En `DEGRADED`: banner, tablero de solo lectura, botón "reconectar".
- `moveEnd` también se envía en `visibilitychange` (pestaña oculta) como best-effort.

### 9.5. Fichas

- RHF + Zod; formulario por pestañas (General, Atributos, HP/CA, Conjuros, Inventario, Notas).
- Autosave con debounce 800 ms + indicador; no en cada tecla.
- Conflicto 409: mostrar "otra pestaña cambió esta ficha" y permitir recargar o sobrescribir.
- Vista de solo lectura para el resto; resumen en panel lateral.
- Monstruos: el jugador ve nombre/imagen y HP solo si `settings.showMonsterHp`; stat block completo solo máster.

### 9.6. Accesibilidad y responsive

- Canvas no accesible: lista de tokens navegable con teclado, flechas para mover (si tiene permiso), Enter abre ficha.
- Log de dados con `aria-live="polite"`.
- No usar solo color para HP/estado; añadir texto/icono.
- Layout: barra superior, canvas central, panel derecho colapsable (iniciativa/fichas), bottom sheet en móvil.
- Tablet como objetivo real; móvil para consultar ficha y tirar dados, no para dirigir combate complejo.
- i18n: español en MVP, todas las cadenas en `es.ts`; no hardcodear en componentes.

### 9.7. Errores y UX

- Toasts para errores recuperables; modal para conflictos.
- Estado vacío del lobby con "crear partida" y "unirme con código".
- Código de invitación copiable y compartible.
- Confirmación al borrar tokens/escenas con contenido.
- Latencia visible en modo debug (RTT de eco), no en producción.

---

## 10. Infraestructura y operaciones

### 10.1. Desarrollo

Solo infraestructura en Docker; backend y frontend en local para hot reload:

El archivo real es [`docker-compose.yml`](docker-compose.yml) (fuente de verdad; no se duplica aquí para evitar desfases). Servicios: `postgres` (17.5-alpine, `127.0.0.1:5433`) y `garage`. Extracto del almacenamiento:

```yaml
  garage:
    image: dxflrs/garage:v2.6.0
    command: ["/garage", "server", "--single-node", "--default-bucket"]
    environment:
      GARAGE_RPC_SECRET: ${GARAGE_RPC_SECRET:?define GARAGE_RPC_SECRET en .env}
      GARAGE_ADMIN_TOKEN: ${GARAGE_ADMIN_TOKEN:?define GARAGE_ADMIN_TOKEN en .env}
      GARAGE_DEFAULT_ACCESS_KEY: ${S3_ACCESS_KEY:?define S3_ACCESS_KEY en .env}
      GARAGE_DEFAULT_SECRET_KEY: ${S3_SECRET_KEY:?define S3_SECRET_KEY en .env}
      GARAGE_DEFAULT_BUCKET: ${S3_BUCKET:-vtt-assets}
    ports:
      - "127.0.0.1:3900:3900"   # API S3
      - "127.0.0.1:3902:3902"   # lectura pública (modo website)
      - "127.0.0.1:3903:3903"   # API admin y GUI
    volumes:
      - ./infra/garage/garage.toml:/etc/garage.toml:ro
      - garage_meta:/var/lib/garage/meta
      - garage_data:/var/lib/garage/data
```

Frontend `vite.config.ts`:

```ts
server: {
  proxy: {
    '/api': 'http://localhost:8080',
    '/ws': { target: 'ws://localhost:8080', ws: true },
  },
}
```

Así no hay CORS ni cookies cross-site en desarrollo.

### 10.2. Producción

El archivo real es [`docker-compose.prod.yml`](docker-compose.prod.yml). Reglas: Postgres y Garage sin puertos publicados, `restart: unless-stopped`, `mem_limit` en el backend y solo Caddy expone 80/443. El `backend` recibe `S3_URL`, `S3_REGION`, `S3_ACCESS_KEY`, `S3_SECRET_KEY` y `S3_BUCKET`.

### 10.3. Caddyfile

```text
vtt.example.com {
  encode zstd gzip

  @ws path /ws /ws/*
  handle @ws {
    reverse_proxy backend:8080
  }

  handle /api/* {
    reverse_proxy backend:8080
  }

  handle {
    reverse_proxy frontend:80
  }

  header {
    Strict-Transport-Security "max-age=31536000; includeSubDomains"
    X-Content-Type-Options "nosniff"
    X-Frame-Options "DENY"
    Referrer-Policy "same-origin"
  }
}

files.example.com {
  encode zstd gzip
  reverse_proxy garage:3902 {
    header_up Host vtt-assets.web.garage
  }
  header Cache-Control "public, max-age=31536000, immutable"
}
```

- `files.` sirve objetos públicos inmutables. La subida va por el backend, nunca directa.
- El bucket `vtt-assets` permite lectura anónima de `*` y escritura solo con credenciales.
- Garage sirve la lectura pública por su modo website: tras el primer arranque hay que ejecutar `infra/garage/init.sh` (permite la lectura del bucket). La escritura exige las credenciales S3 y solo la usa el backend.

### 10.4. VPS y costes

| Recurso | Recomendación | Coste aprox. |
|---|---|---|
| VPS | Hetzner CX32 (4 vCPU, 8 GB, 80 GB) | ~€8–9/mes |
| Alternativa | CX22 (2 vCPU, 4 GB) con swap 2 GB y builds en CI | ~€4.5/mes |
| Backup off-site | Hetzner Storage Box 1 TB o Backblaze B2 | ~€4–6/mes |
| Dominio | .com/.dev | ~€10–15/año |

Total realista: **€13–16/mes**. CX22 funciona, pero 4 GB con Java + Postgres + Garage + build es justo; si eliges CX22, nunca construyas imágenes en el VPS.

### 10.5. Backups

- **PostgreSQL**: `pg_dump -Fc` diario + restic/Borg a almacenamiento externo.
- **Garage**: backup de los volúmenes `garage_meta` y `garage_data` (mapas y tokens) con restic. Con `replication_factor = 1` es la única copia: este backup es crítico.
- **Secretos**: `.env` y claves cifradas aparte.
- Retención: 7 diarias, 4 semanales, 3 mensuales.
- **Prueba de restauración mensual** en una base limpia; medir tiempo y documentarlo.
- Alerta si el job falla, si el dump pesa < 50 % de lo habitual o si pasan >26 h sin backup.
- El backup en el mismo VPS **no cuenta**.

Ejemplo de job:

```bash
pg_dump -Fc -U vtt -h 127.0.0.1 vtt | restic backup --stdin --stdin-filename vtt.dump
restic backup /var/lib/docker/volumes/vtt_garage_data /var/lib/docker/volumes/vtt_garage_meta
restic forget --keep-daily 7 --keep-weekly 4 --keep-monthly 3 --prune
```

### 10.6. CI/CD

```text
PR:
  backend  → ./gradlew test (Testcontainers)
  frontend → pnpm lint && pnpm test && pnpm build
  contracts→ validar schemas y tipos generados

main:
  → build imágenes backend/frontend
  → push a GHCR con tag = sha corto

deploy (tag o manual):
  → SSH al VPS
  → backup de BD
  → docker compose pull
  → docker compose up -d
  → esperar /actuator/health
  → si falla: volver al tag anterior
```

- No construir en el VPS.
- Migraciones al arrancar (Flyway); el backup previo es obligatorio.
- Staging opcional con `COMPOSE_PROJECT_NAME=vtt-staging` en el mismo host o en local.

### 10.7. Monitoreo

- `/actuator/health` con liveness/readiness; healthcheck de Compose.
- Uptime Kuma o healthchecks.io con alerta a Telegram/Discord.
- Métricas mínimas: sesiones WS, mensajes/s, latencia de flush p95, 5xx, uso de disco, backups.
- Logs JSON con `correlationId`; rotación Docker (`max-size: 10m`, `max-file: 3`).
- Sentry o GlitchTip self-hosted para errores frontend/backend (fase 5).
- Alerta de disco >80 % (Postgres + imágenes + backups).

### 10.8. Hardening del host

- Solo puertos 22/80/443; Postgres y Garage nunca publicados.
- SSH con claves, sin login de root, `PasswordAuthentication no`.
- `ufw` + `fail2ban` + `unattended-upgrades`.
- Docker daemon con log rotation por defecto.
- Usuario no root para el stack; `sudo` solo para operaciones concretas.
- Reloj NTP (los JWT y `ts` dependen de ello).

### 10.9. Runbook (`docs/runbook.md`)

Debe cubrir, con comandos copiables:

1. Desplegar una versión y verificar health.
2. Rollback a la versión anterior.
3. Restaurar un backup de Postgres y de Garage.
4. Rotar `JWT_SECRET` sin cerrar sesiones (ventana de dos claves).
5. Rotar el código de invitación de una partida.
6. Diagnóstico: WS no conecta, mapas no cargan, 502 de Caddy, disco lleno.
7. Reset de contraseña por CLI.
8. Borrado de cuenta y partidas.

---

## 11. Testing y calidad

### 11.1. Backend

- **Unitarios**: servicios de auth, permisos, parser de dados, buffer de movimientos.
- **Repositorios y migraciones**: Testcontainers PostgreSQL; aplicar Flyway desde cero.
- **WebSocket**: `WebSocketStompClient` contra el servidor real en Testcontainers:
  - CONNECT sin token → rechazo.
  - SUBSCRIBE a partida ajena → rechazo.
  - `tokens.move` de token ajeno → `ERROR` y sin difusión.
  - `tokens.move` válido → evento con versión creciente.
  - Tirada privada → solo llega a la user queue del emisor.
- **REST**: MockMvc para validación, permisos y códigos de error.
- **Hot path**: 100 movimientos → posición final y versión correctas; flush en `moveEnd`.

### 11.2. Frontend

- **Vitest**: stores, parser de expresiones, reducción de eventos, lógica de sync.
- **Playwright** (el test que valida el MVP):
  1. Dos contextos de navegador, dos usuarios.
  2. Máster crea partida, escena, token; jugador se une.
  3. El jugador mueve su token; el máster lo ve en <1 s.
  4. El máster oculta un token; el jugador deja de verlo.
  5. Recarga del jugador → misma escena y posiciones.
  6. Simular caída de red (offline) → recuperación con snapshot.
- **Contratos**: validar eventos de ejemplo contra los schemas; fallar CI si divergen.

### 11.3. Carga mínima

- Script (k6 o Playwright) con 12 clientes simulados moviendo tokens 10 min.
- Criterios: sin errores 5xx, memoria estable, p95 de eco <150 ms en LAN, flush sin backlog.

### 11.4. Calidad

- Backend: Checkstyle/Spotless + SpotBugs opcional.
- Frontend: ESLint + Prettier + TypeScript strict.
- Cobertura orientativa: auth/permisos/sync >80 %; UI no se persigue.
- Revisión manual de la checklist de seguridad antes de abrir registro.

### 11.5. Playtest

Al cerrar cada fase, una sesión corta con personas reales. Feedback en un documento; los bugs bloqueantes entran antes de la siguiente fase.

---

## 12. Roadmap

Asume 10–15 h/semana. Añade 20–30 % de colchón; las fechas son relativas.

| Fase | Semanas | Objetivo | Entregable / DoD |
|---|---|---|---|
| **0. Prototipo** | 1 | Validar UX sin backend | Vite + Konva + Zustand: mapa, grid, 2 tokens, zoom, d20. 5 min divertidos; touch en tablet; 60 fps con 30 tokens |
| **1. Base + auth** | 2–3 | Infra y cuentas | Compose dev, Flyway V1, registro/login/refresh/logout, Argon2id, subida de archivos, OpenAPI, Testcontainers |
| **1.5. Contratos** | 4 (2–4 días) | Congelar protocolo | `docs/contracts.md`: destinos, envelope, eventos, snapshot, permisos, errores, versiones. Sin TBD |
| **2. Partidas y escenas** | 4–5 | Estructura de juego | Lobby, crear/unirse por código, CRUD escenas, subir mapa, activar escena persistida, recarga correcta |
| **3. Tablero realtime** | 6–8 | Núcleo del MVP | WS nativo, auth de CONNECT/SUBSCRIBE, canales público/dm, move + moveEnd, versiones, presence, snapshot/resync. Playwright de dos contextos |
| **4. Iniciativa, dados, fichas** | 9–11 | MVP jugable | Reorder con dnd-kit, turno/ronda, parser de dados, log, fichas RHF+Zod, permisos. Sesión de 1 h con 4 personas |
| **5. Pulido y despliegue** | 12–14 | Uso público | Responsive, reconexión, rate limits, staging, prod, backups off-site + restauración, CI/CD, dominio, legal. Primera partida externa |
| **6. Herramientas máster** | 15–19 | Fase 2 del producto | Capas, niebla manual, medición/plantillas, chat, import SRD, biblioteca de actores |
| **7. Editor de mapas** | 20–27 | Fase 3 | Stamps, tiles, formas, escenas editables sin editor externo |
| **8. Distribución** | 28–31 | PWA + desktop | Instalable, offline shell, Tauri |

**MVP público:** semana ~14–16 con colchón.
**VTT completo:** ~7–8 meses a este ritmo.

Regla de fases: no se empieza la siguiente sin el DoD de la anterior y sin haber jugado una sesión con ella.

---

## 13. Riesgos y mitigaciones

| Riesgo | Prob. | Impacto | Mitigación |
|---|---|---|---|
| Fuga de datos por suscripción WS | Media | Muy alto | Autorizar `SUBSCRIBE`; test de usuario B contra partida A |
| Datos ocultos/tiradas privadas filtrados | Media | Alto | Canales público/dm y user queues desde el día 1 |
| Sincronía con jitter o eventos perdidos | Alta | Alto | Versiones, supresión de eco, `moveEnd`, snapshot + buffer |
| Backup falla o no restaura | Media | Muy alto | Off-site, alertas, restauración mensual medida |
| Mapas rotos por URLs caducadas | Media | Medio | `map_key` + subdominio inmutable |
| Editor de mapas se come el proyecto | Alta | Alto | Mapas subidos en MVP; editor en Fase 7 |
| Automatizar reglas 5e se vuelve monstruoso | Alta | Alto | No automatizar en MVP; JSONB validado |
| Móvil inutilizable | Media | Medio | Tablet como objetivo; PWA en Fase 8 |
| Cansancio a los 2 meses | Alta | Muy alto | Fases cortas, sesión jugada al cerrar cada fase, alcance congelado |
| VPS sin memoria (OOM) | Media | Alto | CX32 o builds en CI + swap; límites de memoria |
| Garage de un solo nodo sin redundancia | Media | Alto | Backup off-site de sus volúmenes con restauración probada; AGPL sin modificar |
| Registro público con spam | Media | Medio | Rate limit, verificación email o modo invitación |
| GDPR si se abre en la UE | Media | Medio | Privacidad, exportación/borrado, DPA del proveedor |

---

## 14. Métricas de éxito

| Momento | Métrica |
|---|---|
| Fase 0 | 5 minutos de uso sin aburrirse; 60 fps con 30 tokens; drag fluido en tablet |
| Fase 1 | Registro/login/refresh/logout funcionan; health verde; tests de auth en CI |
| Fase 1.5 | Protocolo sin TBD; eventos de ejemplo validan contra schemas |
| Fase 2 | Crear → invitar → unirse → ver escena sin recargar; recarga mantiene escena |
| Fase 3 | Dos navegadores sincronizan en <1 s; sin jitter; caída de red de 10 s se recupera en <3 s; suscripción ajena rechazada |
| Fase 4 | Sesión de 1 h con 1 máster + 3 jugadores sin bugs bloqueantes |
| Fase 5 | URL pública; backup restaurado en prueba real; primera partida externa |
| Fase 6 | Sesión completa usando niebla y medición |
| Fase 7 | Un mapa jugable creado sin herramientas externas |
| Fase 8 | Alguien instala PWA/desktop y juega sin incidencias raras |

Métricas técnicas continuas: p95 de eco <150 ms en LAN, 0 errores 5xx, memoria estable con 12 clientes, backup <26 h de antigüedad.

---

## 15. Repositorio y convenciones

```text
vtt/
├── backend/
│   ├── src/main/java/com/tuorg/vtt/
│   │   ├── auth/          usuarios, JWT, refresh, CSRF
│   │   ├── game/          partidas, miembros, invitaciones
│   │   ├── scene/         escenas, activación
│   │   ├── actor/         fichas y validación JSON Schema
│   │   ├── token/         CRUD + buffer de movimiento
│   │   ├── initiative/    entradas, turno, ronda
│   │   ├── dice/          parser y persistencia
│   │   ├── ws/            configuración STOMP, interceptores, presencia
│   │   ├── files/         Garage (S3), validación, assets
│   │   └── common/        errores, DTOs, seguridad, auditoría
│   └── src/main/resources/
│       ├── application.yml
│       └── db/migration/  V1__init.sql, V2__...
├── frontend/
├── packages/
│   └── contracts/         tipos WS, Zod, JSON Schema
├── docs/
│   ├── adr/               0001-stack.md, 0002-auth.md...
│   ├── contracts.md       protocolo WS congelado
│   ├── permissions.md     matriz de permisos
│   └── runbook.md         operaciones
├── infra/
├── docker-compose.yml
├── docker-compose.prod.yml
├── Caddyfile
├── .env.example
└── README.md
```

Convenciones:

- **Commits**: Conventional Commits (`feat:`, `fix:`, `chore:`, `docs:`).
- **Ramas**: `main` desplegable; `feat/...`, `fix/...`; PRs pequeños.
- **Migraciones**: inmutables; una migración por cambio; nunca editar aplicadas.
- **ADRs**: cada decisión estructural (auth, protocolo, storage, backups, instancia única) en `docs/adr/`.
- **Contratos**: `packages/contracts` es la fuente de verdad de eventos; CI valida ejemplos.
- **API**: `/api/v1`, `ProblemDetail`, códigos de error estables.
- **Idioma**: código y nombres técnicos en inglés; UI y docs de producto en español.
- **Secretos**: nunca en git; `.env.example` con placeholders.

ADRs iniciales:

1. `0001-stack.md` — React/Spring/Postgres/Garage.
2. `0002-auth-tokens.md` — access en memoria + refresh opaco rotativo.
3. `0003-ws-protocol.md` — destinos, canales, versiones, snapshot.
4. `0004-hot-path.md` — JPA para CRUD, JDBC batch para movimiento.
5. `0005-assets.md` — proxy de subida + subdominio inmutable.
6. `0006-backups.md` — off-site + restauración mensual.
7. `0007-single-instance.md` — límites y camino a escalar.

---

## 16. Próximos 7 días

**Día 1 — Repo y decisiones**
- Crear estructura, `.gitignore`, `.env.example`, README con este plan.
- Cerrar las decisiones de §17 (o marcar las que quieras cambiar).
- Crear `docs/contracts.md` esqueleto y `docs/permissions.md`.

**Día 2 — Infra dev y esquema**
- `docker-compose.yml` con Postgres 17 + Garage, puertos en `127.0.0.1`.
- `V1__init.sql` completo; aplicar con Flyway y verificar con `psql`.
- Script de arranque/parada y README de desarrollo.

**Día 3 — Prototipo de tablero**
- Vite + React + TS + Konva + Zustand + Tailwind.
- Mapa de prueba, grid, dos tokens arrastrables, zoom con rueda y pinch.
- 30 tokens de prueba para medir FPS.

**Día 4 — Backend base**
- Spring Boot con Web, Security, JPA, WebSocket, Validation, Flyway, Actuator, Testcontainers.
- `/actuator/health` verde contra el Postgres del compose.
- Configuración Flyway/Hibernate de §5.4.

**Día 5 — Auth**
- Registro, login, refresh con cookie + CSRF, logout, `/me`.
- Argon2id, rate limit básico, tests de auth.
- Pantallas de login/registro en el frontend.

**Día 6 — Esqueleto WS**
- `/ws`, interceptor de CONNECT, interceptor de SUBSCRIBE, canales público/dm.
- `TOKEN_MOVED` con versión y supresión de eco en cliente.
- `GET /state` con snapshot mínimo.

**Día 7 — Prueba de dos pestañas**
- Dos pestañas mueven un token; medir latencia.
- Simular reconexión y comprobar snapshot.
- Documentar resultados y ajustar la Fase 3.

Si el Día 7 funciona, la Fase 3 es ejecución, no investigación.

---

## 17. Decisiones abiertas (con default V2)

| Decisión | Default V2 | Si cambias... |
|---|---|---|
| Registro | Abierto con rate limit; flag `REGISTRATION_MODE=invite` | Invitación cerrada añade código de alta y moderación |
| Idioma UI | Español, cadenas en `es.ts` | i18n completo multiplica trabajo de UI |
| Fichas ajenas | Jugador ve su ficha completa; ajenas resumen (nombre, imagen); HP/CA de monstruos según `settings.showMonsterHp` | Más visibilidad = menos secretos, más simple |
| Tiradas privadas | Solo emisor; `gm` opcional para máster | Si el máster debe verlas siempre, cambia el contrato |
| Escala | Una instancia; objetivo 50 partidas concurrentes | Multi-instancia exige broker relay + Redis + sticky |
| Monorepo | pnpm workspaces + `packages/contracts` | Dos carpetas sin contratos compartidos = drift |
| VPS | CX32 (4/8) | CX22 con builds en CI y swap |
| Iniciativa | Enlace preferente a `token_id`, fallback `actor_id` | Enlazar solo a actor simplifica pero pierde goblins múltiples |
| Chat | Fase 6; tabla ya creada | MVP sin chat |
| Email | Sin verificación ni reset en MVP; script admin | Registro público serio exige SMTP + verificación |
| Mapas | Original validado; re-encode WebP en P1 | Re-encode desde el día 1 es más seguro pero más código |

---

## 18. Legal y licencias

- **SRD 5.1** bajo CC-BY-4.0. Atribución visible sugerida:

```text
This work includes material taken from the System Reference Document 5.1 ("SRD 5.1")
by Wizards of the Coast LLC and available at
https://dnd.wizards.com/resources/systems-reference-document.
The SRD 5.1 is licensed under the Creative Commons Attribution 4.0 International
License available at https://creativecommons.org/licenses/by/4.0/legalcode.
```

- SRD 5.2 (2024) también es CC-BY-4.0; si lo usas, atribución equivalente.
- No uses la marca "D&D", el logo ni nombres protegidos. Nombra el proyecto de forma propia.
- Open5e agrega contenido con licencias mixtas (OGL y CC): verifica cada dataset antes de importarlo.
- Mapas/tokens: 2-Minute Tabletop restringe uso comercial; Forgotten Adventures tiene packs gratuitos con licencia; Dyson Logos es CC-BY. Revisa cada asset.
- Contenido subido por usuarios: responsabilidad suya; dilo en los TyC y ofrece un canal de retirada.
- Garage es AGPL-3.0: uso interno sin modificar es aceptable; si lo modificas y lo ofreces como servicio de red, debes publicar tus cambios.
- Si abres registro en la UE: política de privacidad, base legal, exportación/borrado, DPA del proveedor y consentimiento de cookies solo si añades analítica.

---

## 19. Recursos

- SRD 5.1: https://dnd.wizards.com/resources/systems-reference-document
- SRD 5.2 / CC-BY: https://creativecommons.org/licenses/by/4.0/
- Open5e API: https://api.open5e.com/
- Konva + React: https://konvajs.org/docs/react/
- Spring WebSocket/STOMP: https://spring.io/guides/gs/messaging-stomp-websocket/
- Spring Security: https://docs.spring.io/spring-security/reference/
- Flyway: https://documentation.red-gate.com/flyway
- Garage: https://garagehq.deuxfleurs.fr/documentation/quick-start/
- Caddy: https://caddyserver.com/docs/
- restic: https://restic.readthedocs.io/
- dnd-kit: https://dndkit.com/

---

## Cierre

El plan V2 mantiene el MVP en cuatro capacidades y añade lo que V1 daba por supuesto: **autorización de lectura, contrato de sincronización, assets inmutables y backups reales**. Con eso, la Fase 3 deja de ser un riesgo de arquitectura y pasa a ser trabajo de implementación.

**Siguiente hito:** cerrar §17 y ejecutar los 7 días de §16. Si el Día 7 funciona con dos pestañas sincronizadas, el resto es disciplina de fases.

