# Revisión técnica del plan — VTT self-hosted

> **Documento histórico.** Sus hallazgos están absorbidos en `PLAN-V2.md`. Donde difieren (p. ej. los destinos WS `/public` y `.private`, o la elección de Postgres 16 y `token.move`), manda `PLAN-V2.md` y `docs/contracts.md`.

**Fecha:** 2026-12-05
**Documento revisado:** Plan de Desarrollo VTT (React + Konva / Spring Boot 3 / PostgreSQL / MinIO / Docker)
**Veredicto:** plan sólido y ejecutable, con una arquitectura coherente y un MVP bien acotado. Antes de escribir el núcleo en tiempo real hay **6 correcciones P0** que evitan reescrituras costosas. Sin ellas, el tablero funcionará en la demo de 2 pestañas pero fallará en la primera sesión real con 4+ personas.

---

## 1. Lo que está bien (no tocar)

- **Stack adecuado al perfil**: React/Konva + Spring Boot/STOMP + PostgreSQL es una combinación probada y con documentación abundante.
- **Filosofía "no automatizar reglas en el MVP"**: es la decisión que más riesgo de proyecto elimina. Mantenerla.
- **JSONB para fichas**: correcto para el MVP; evita 40 migraciones durante el primer mes.
- **Fases con entregable y criterio de éxito**: mejor que la media de planes. La Fase 0 como validación de UX antes de backend es especialmente acertada.
- **Autohospedaje con Docker Compose**: para 2–50 partidas es la relación coste/control correcta; no necesitas Kubernetes.
- **"Sin límite de jugadores" reinterpretado como 2–12 fluidos**: expectativa bien gestionada.

---

## 2. Hallazgos críticos (P0) — corregir antes de Fase 3

### P0-1. Las suscripciones STOMP no están autorizadas → eavesdropping

El plan valida el JWT en el `CONNECT` y los permisos "en cada mensaje", pero **leer eventos no requiere enviar mensajes**. Cualquier usuario autenticado puede suscribirse a `/topic/game.<uuid>.tokens` de una partida ajena y ver todo. Lo mismo aplica a fichas y tiradas.

**Corrección:** un `ChannelInterceptor` que, en cada frame `SUBSCRIBE`, extraiga el `gameId` del destino y verifique membresía (con caché por sesión). Rechazar con `ERROR` y cerrar la conexión si no procede. No basta con validar en `SEND`.

```java
if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
    UUID gameId = DestinationParser.gameId(accessor.getDestination());
    if (!access.isMember(gameId, principal)) {
        throw new MessagingException("Forbidden subscription");
    }
}
```

### P0-2. Un `topic` por partida no permite filtrar por rol → datos ocultos y tiradas privadas se filtran

`/topic/game.{id}.tokens` se emite a todos los suscriptores. Si `tokens.visible = false` o una tirada es privada, el servidor no puede "no enviar a algunos" en un topic de SimpleBroker. Filtrar en el cliente es una fuga, no una solución (y con la niebla de guerra de Fase 6 será peor).

**Corrección desde el día 1:**

- Canal público: `/topic/games/{gameId}/public` (tokens visibles, escena activa, iniciativa, dados públicos).
- Canal máster: `/topic/games/{gameId}/dm` (tokens ocultos, datos completos de monstruos, tiradas privadas si el máster debe verlas). Suscripción solo para rol `master`.
- Tirada privada estricta (solo emisor): `/user/queue/games/{gameId}/dice`.
- Errores: `/user/queue/errors`.

Así la niebla y los traps de Fase 6 no obligan a rediseñar el transporte.

### P0-3. Movimiento sin versión, sin supresión de eco y sin `move.end` → jitter y pérdida de estado

El cliente hace drag local optimista y el servidor reemite el movimiento. Sin más, el eco del servidor compite con el drag local (el token "tiembla"), y dos movimientos simultáneos pueden aplicarse fuera de orden. Además, persistir "cada 2 s" sin un evento de fin puede perder la posición final si el usuario suelta y cierra la pestaña.

**Corrección:**

- `version BIGINT` por token, **asignada por el servidor** (no por el cliente). El cliente aplica un `TOKEN_MOVED` remoto solo si `version > lastKnownVersion` y **no** si `by == self` mientras está arrastrando.
- Evento `TOKEN_MOVE_END` al soltar: flush inmediato a BD.
- Flush periódico (1–2 s) solo como red de seguridad, no como mecanismo principal.
- Interpolación visual (lerp ~80–120 ms) de posiciones remotas para que no salten.

### P0-4. No hay protocolo de resincronización tras reconexión

El plan lo menciona como riesgo en Fase 5 ("resync"), pero es un requisito del núcleo. Un jugador que pierde Wi-Fi 10 s se pierde eventos y su tablero queda desincronizado para siempre.

**Corrección:** contrato explícito:

1. Cliente reconecta (backoff exponencial + jitter).
2. Estado `SYNCING`: `GET /api/v1/games/{id}/state` devuelve snapshot completo (partida, escena activa, escenas, tokens, iniciativa, miembros, `serverBootId`).
3. Cliente reemplaza el estado y pasa a `LIVE`.
4. Solo entonces acepta deltas. Los movimientos salientes se bloquean mientras está en `SYNCING`.

No necesitas CRDT ni OT: snapshot + versiones + last-write-wins es suficiente para 12 personas.

### P0-5. El backup en MinIO del mismo VPS no es un backup

`pg_dump → MinIO` en el mismo host protege contra un `DELETE` accidental, no contra perder el VPS, el disco o la cuenta. Para un proyecto que aspira a partidas reales, esto es el riesgo con peor impacto/probabilidad.

**Corrección:** copia **off-site** cifrada (Borg/restic/rsync a Hetzner Storage Box, Backblaze B2 o similar), retención 7 diarias + 4 semanales + 3 mensuales, y **prueba de restauración automatizada mensual**. Alerta si el job falla o si el dump pesa menos de lo esperado.

### P0-6. URLs de MinIO persistentes + proxy Caddy → mapas roados y firmas inválidas

Dos problemas combinados:

- Guardar `map_url` con una URL prefirmada caduca y rompe la escena al cabo de X horas.
- Si MinIO firma para `http://minio:9000` y Caddy sirve `https://vtt.dominio/files/...`, la firma no valida porque el host cambia.

**Corrección:**

- Guardar **`map_key`** (p. ej. `maps/{gameId}/{uuid}.webp`), nunca una URL firmada.
- Servir assets inmutables desde un subdominio propio (`files.tudominio.com`) con bucket de lectura pública y `Cache-Control: public, max-age=31536000, immutable`. Claves UUID no adivinables; no hace falta prefirmar para mapas/tokens.
- Configurar `MINIO_SERVER_URL=https://files.tudominio.com` y proxy con Host preservado si en algún momento usas prefirmadas.
- Subidas directas: prefirmado `PUT` con `content-length-range` y `Content-Type` restringido; validación real de MIME en backend (magic bytes) o cuarentena + escaneo asíncrono. **No puedes validar MIME real en una subida directa**, hay que elegir: proxy por backend (simple, más carga) o cuarentena (más complejo).

---

## 3. Hallazgos P1 (corregir en Fase 1–2)

### 3.1. La escena activa no está persistida

`games` no tiene `active_scene_id`; el evento `SCENE_CHANGED` solo vive en memoria. Un jugador que recarga o entra tarde no sabe qué escena mostrar.

```sql
ALTER TABLE vtt.games
  ADD COLUMN active_scene_id UUID REFERENCES vtt.scenes(id) ON DELETE SET NULL;
```

Además, al cambiar de escena el cliente debe pedir los tokens de la nueva escena (o recibirlos en el evento). Definirlo.

### 3.2. Iniciativa: `active BOOLEAN` por fila es ambiguo e inconsistente

Nada impide dos filas `active = true`. Además no hay ronda ni forma canónica de saber de quién es el turno.

**Recomendación:** el estado del turno vive en `games`, no en las filas:

```sql
ALTER TABLE vtt.games
  ADD COLUMN initiative_round INTEGER,
  ADD COLUMN initiative_turn_id UUID REFERENCES vtt.initiative(id) ON DELETE SET NULL;
-- initiative_round NULL = sin combate; active se deriva o se elimina
```

Alternativa mínima si no quieres tocar `games`: índice único parcial `UNIQUE (game_id) WHERE active`. Pero sigue faltando la ronda.

Decisión pendiente: ¿la iniciativa referencia `actor_id` o `token_id`? Con 3 goblins que comparten un actor, `actor_id` no identifica el turno. Para el MVP, permitir entradas duplicadas con nombre propio ("Goblin 1") y enlazar a `token_id` es más directo; o aceptar que el resaltado de turno es por actor.

### 3.3. Refresh tokens sin revocación

JWT de refresco stateless de 7 días = no puedes cerrar sesión de verdad ni revocar un token robado. Añadir tabla:

```sql
CREATE TABLE vtt.refresh_tokens (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id     UUID NOT NULL REFERENCES vtt.users(id) ON DELETE CASCADE,
  token_hash  BYTEA NOT NULL UNIQUE,          -- SHA-256 del token, nunca en claro
  expires_at  TIMESTAMPTZ NOT NULL,
  revoked_at  TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  user_agent  TEXT,
  ip          INET
);
CREATE INDEX idx_refresh_user ON vtt.refresh_tokens(user_id);
```

Rotación en cada refresh (detectar reutilización = revocar familia) y endpoint `POST /api/v1/auth/logout`.

### 3.4. Token de acceso: la estrategia del plan es incompleta

"Access token 15 min + refresh en cookie HttpOnly, nunca localStorage" es correcto, pero falta el ciclo completo:

- El access token vive **solo en memoria** (Zustand no persistido).
- Al cargar la página: llamar a `/auth/refresh` para obtener uno nuevo.
- La cookie de refresh necesita `HttpOnly; Secure; SameSite=Lax; Path=/api/v1/auth` y **protección CSRF** en el endpoint de refresh (double-submit o `CookieCsrfTokenRepository`).
- CORS con `allowCredentials(true)` y origen explícito (nunca `*`).
- **La expiración del JWT no cierra la WebSocket**: una conexión STOMP abierta sigue viva. Define política: forzar reconexión cada ≤15 min, o validar `exp` en cada frame y cerrar al expirar.

### 3.5. Flyway + schema `vtt` + JPA

El plan crea el schema dentro de `V1__init.sql` y no define configuración. Si Flyway gestiona el schema, hay que ser explícito o el arranque falla:

```yaml
spring:
  flyway:
    schemas: vtt
    default-schema: vtt
    create-schemas: true
  jpa:
    hibernate:
      ddl-auto: validate
    properties:
      hibernate.default_schema: vtt
```

Reglas: `V1` sin `CREATE SCHEMA` (lo crea Flyway), migraciones inmutables, `ddl-auto=validate` siempre, y **backup antes de migrar** en despliegue.

### 3.6. Hot path de tokens: no uses JPA por movimiento

Con 12 personas arrastrando, JPA + Hibernate por evento genera decenas de updates/s con overhead innecesario. Patrón recomendado:

- Buffer en memoria (`ConcurrentHashMap<tokenId, PendingMove>`).
- Flush por scheduler cada 1–2 s con `JdbcTemplate` en **batch**.
- Flush inmediato en `TOKEN_MOVE_END` y en desconexión.
- `version` incrementada al aplicar el movimiento (atómica por token).

### 3.7. Timestamps que no se actualizan solos

`updated_at DEFAULT now()` no cambia en `UPDATE`. Añadir trigger o `@UpdateTimestamp`:

```sql
CREATE OR REPLACE FUNCTION vtt.touch_updated_at() RETURNS trigger AS $$
BEGIN NEW.updated_at = now(); RETURN NEW; END $$ LANGUAGE plpgsql;

CREATE TRIGGER trg_tokens_touch BEFORE UPDATE ON vtt.tokens
FOR EACH ROW EXECUTE FUNCTION vtt.touch_updated_at();
-- repetir en games y actors
```

### 3.8. Detalles del modelo

| Cambio | Motivo |
|---|---|
| `UNIQUE (lower(email))` | Evitar `A@x.com` y `a@x.com` como cuentas distintas |
| `tokens`: `z_index`, `locked`, `version` | Apilado, bloqueo por máster y sync |
| `scenes.map_key` en vez de `map_url` | Ver P0-6 |
| `chat_messages.id` UUID o `BIGINT GENERATED ALWAYS AS IDENTITY` | Consistencia; `BIGSERIAL` es legado |
| `games.invite_code` con expiración/rotación | Invitaciones que no viven para siempre |
| `actors.data.schemaVersion` | Validar JSONB y migrar fichas sin romper clientes |
| Validación JSON Schema en backend | Evitar que un cliente corrupto escriba cualquier cosa |
| `tokens.visible` con semántica explícita | ¿"oculto a jugadores" o "no renderizado"? Definirlo y aplicarlo en el servidor |
| Rol `spectator` en la matriz de permisos | Hoy no está claro si puede tirar dados o ver fichas |

**Sobre `actors.data`:** el JSONB libre está bien para el MVP, pero valida al menos el núcleo (`schemaVersion`, `abilities`, `hp`, `ac`) con un JSON Schema versionado. Si en Fase 4 necesitas ordenar/filtrar por HP o CA en servidor, considera columnas para esos campos y dejar el resto en JSONB (modelo híbrido).

---

## 4. Contratos WebSocket: versión corregida

### 4.1. Destinos con `/`, no con `.`

Los destinos con puntos funcionan con `SimpleBroker`, pero si algún día añades un broker real (RabbitMQ) los puntos son separadores de routing key y te obligan a escapar. Usa desde el principio:

```text
/topic/games/{gameId}/public
/topic/games/{gameId}/dm
/topic/games/{gameId}/initiative
/topic/games/{gameId}/dice
/topic/games/{gameId}/actors
/topic/games/{gameId}/presence
/user/queue/games/{gameId}/dice.private
/user/queue/errors

/app/games/{gameId}/token.move
/app/games/{gameId}/token.move.end
/app/games/{gameId}/token.create
/app/games/{gameId}/token.delete
/app/games/{gameId}/initiative.update
/app/games/{gameId}/dice.roll
/app/games/{gameId}/scene.activate
/app/games/{gameId}/actor.update
```

### 4.2. Envelope común

Todo evento lleva:

```json
{
  "eventId": "uuid",
  "type": "TOKEN_MOVED",
  "gameId": "uuid",
  "sceneId": "uuid",
  "by": "userId",
  "version": 42,
  "ts": "2026-12-05T18:00:00Z"
}
```

`eventId` permite deduplicar; `version` resolver carreras; `ts` medir latencia en desarrollo.

### 4.3. Eventos que faltan

| Evento | Cuándo | Payload mínimo |
|---|---|---|
| `TOKEN_MOVE_END` | Al soltar el token | `tokenId`, `version`, `x`, `y` |
| `SCENE_ACTIVATED` | Cambio de escena persistido | `sceneId`, `scene`, `tokens[]` |
| `STATE_SYNCED` | Respuesta a reconexión | snapshot o `serverBootId` + `snapshotAt` |
| `INITIATIVE_TURN_CHANGED` | Avanzar turno | `entryId`, `round` |
| `MEMBER_JOINED` / `MEMBER_LEFT` | Presencia | `userId`, `role`, `sessions` |
| `ERROR` | Fallo de validación/permiso | `code`, `message`, `correlationId` |

### 4.4. Dados: servidor autoritativo y límites

- El cliente envía la **expresión**, nunca el resultado.
- Gramática MVP: `NdS(+/-Z)` con N opcional, N≤100, S∈{4,6,8,10,12,20,100}, Z∈[-999,999]. Rechazar cualquier otra cosa.
- Límite de tiradas por sesión (p. ej. 10/10 s) y por partida.
- Usa `SecureRandom` o `ThreadLocalRandom` (suficiente para un juego; `SecureRandom` evita discusiones de "el servidor hace trampas").
- Tirada privada: se persiste y se envía solo a `/user/queue/...`; si el máster debe verla, se envía también por su user queue. **Nunca al topic público.**

### 4.5. Presencia

SimpleBroker no da presencia por sí solo. Hay que escuchar `SessionConnectedEvent` / `SessionDisconnectEvent`, mapear `sessionId → (userId, gameId, role)` y emitir JOIN/LEAVE. Soportar **múltiples pestañas del mismo usuario** (contador de sesiones, no booleano). Los heartbeats cubren conexiones TCP medio abiertas.

### 4.6. Drop SockJS

Spring Framework 7 (Boot 4) eliminó SockJS, y en Boot 3 ya estaba deprecado. Los fallbacks XHR de SockJS no aportan nada en navegadores actuales y complican Caddy. Usa **WebSocket nativo** con `@stomp/stompjs` y `connectHeaders: { Authorization: 'Bearer ' + token }`.

### 4.7. Límites y backpressure

- `setMessageSizeLimit(64 * 1024)`.
- `setSendBufferSizeLimit` y `setSendTimeLimit`.
- Rate limit por sesión (Bucket4j o contador propio) en `preSend`: p. ej. 25 movimientos/s, 5 dados/10 s, 1 cambio de escena/2 s.
- Heartbeats 10 s/10 s con `TaskScheduler`.

---

## 5. Backend: ajustes concretos

- **Spring Boot 4 / Java 25** (o Boot 3.5 / Java 21 si prefieres estabilidad): Boot 4 es el estándar en 2026; Boot 3 sigue soportado. Si eliges Boot 3, no uses SockJS igualmente.
- **`/api/v1`** desde el principio (el plan no versiona).
- **Errores RFC 7807** (`ProblemDetail`) + `@ControllerAdvice` + `correlationId`.
- **OpenAPI** con springdoc y generación del cliente TS (`openapi-typescript`). Evita drift entre DTOs y frontend.
- **Contraseñas Argon2id** (o BCrypt coste 12) y límites de login por IP+cuenta.
- **Enumeración de usuarios**: mismo error para email inexistente y contraseña incorrecta.
- **Validación de DTOs** con Bean Validation; validación JSON Schema para `actors.data`.
- **Actor update** con JSON Merge Patch (RFC 7396) + `version`/`updatedAt` para evitar lost updates entre dos pestañas del mismo jugador.
- **Tests**:
  - Testcontainers (PostgreSQL real) para repos y migraciones.
  - Integración STOMP con `WebSocketStompClient`: auth, permisos, suscripción denegada, eco, reconexión.
  - Playwright con **dos contextos de navegador** para el criterio "2 pestañas mueven tokens en sincronía". Es el test que de verdad valida la Fase 3.
- **Observabilidad** desde Fase 1: Actuator, logs JSON, Micrometer y un Sentry/GlitchTip self-hosted. Sin esto, depurar WebSockets en producción es a ciegas.
- **MinIO**: pinnea versión (no `latest`) y ten en cuenta su licencia AGPL y los recortes de la consola community. Alternativas si molesta: Garage o SeaweedFS. Para uso interno no modificado no hay obligación de publicar tu código, pero conviene saberlo.

---

## 6. Frontend: ajustes concretos

- **Konva**:
  - Capas separadas: fondo (con `listening={false}`), grid, tokens, UI/overlays.
  - Un componente `Token` memoizado por token; selectores Zustand granulares para no re-renderizar los 50 tokens cuando se mueve uno.
  - `perfectDrawEnabled={false}` y `cache()` en imágenes.
  - Pan/zoom transformando el `Stage`, no recalculando coordenadas de cada token.
  - Touch: pinch zoom y drag con `Konva.Transformer`/gestos; probar en tablet temprano.
- **Interpolación remota**: al recibir `TOKEN_MOVED` de otro usuario, animar 80–120 ms; nunca interpolar el token que tú estás arrastrando.
- **Estado**: slices (`auth`, `game`, `scene`, `tokens`, `initiative`, `dice`, `connection`); no persistir tokens ni escenas en `localStorage`; el access token en memoria.
- **Contratos compartidos**: genera tipos TS desde OpenAPI y define los eventos WS en un único archivo de tipos versionado. Evita que frontend y backend se desincronicen.
- **Formularios**: RHF + Zod; comparte el schema Zod y genéralo a JSON Schema para que el backend valide lo mismo. Una sola fuente de verdad.
- **Accesibilidad**: el canvas no es accesible. Añade movimiento de token con teclado (flechas), log de dados con `aria-live`, y foco visible. Barato ahora, imposible de retrofitear.
- **Versiones**: React 19, Tailwind 4 (config CSS-first), Vite actual. Pinnea versiones y revisa compatibilidad de shadcn/ui antes de empezar.
- **PWA (Fase 8)**: cuidado con cachear respuestas de API/WS; cachea solo el shell y assets estáticos.

---

## 7. Infraestructura: ajustes concretos

- **Dimensionado**: CX22 (2 vCPU/4 GB) es justo si además construyes imágenes en el VPS. Construye en GitHub Actions y publica en GHCR; el VPS solo hace `pull` + `up`. Si no, CX32 (4/8) o 2 GB de swap.
- **Pinnea imágenes** (`postgres:16.4-alpine`, `minio:RELEASE.2025-...`, `caddy:2.10-alpine`), nunca `latest`.
- **Compose de producción**:
  - `restart: unless-stopped` en todos los servicios.
  - Healthchecks en backend (`/actuator/health`) y frontend.
  - Postgres y MinIO **sin puertos publicados**; solo red interna. En dev, `127.0.0.1:5432`.
  - Límites de memoria (`deploy.resources.limits`) para evitar que MinIO o Java se coman el host.
- **Caddy**:
  - Subdominio `files.` separado para MinIO (ver P0-6); el proxy de presigned URLs en el mismo host es fuente de bugs.
  - WebSocket: Caddy lo soporta nativamente; revisa timeouts.
  - `/ws` con `handle /ws*` o `path /ws /ws/*`.
- **Host**: firewall (ufw), solo 22/80/443, SSH con claves y sin root, fail2ban, `unattended-upgrades`, rotación de logs de Docker.
- **Backups**: off-site (P0-5). Si necesitas RPO < 24 h, añade WAL archiving con pgBackRest; para este proyecto, dump diario + prueba mensual es razonable.
- **Staging**: un segundo proyecto Compose (`COMPOSE_PROJECT_NAME=vtt-staging`) en el mismo VPS o en local. Probar migraciones ahí antes de producción.
- **CI/CD**: build → test → push GHCR → SSH `docker compose pull && up -d` → healthcheck → rollback a tag anterior si falla. Backup antes de migrar.
- **Secretos**: `.env` con permisos 600, fuera de git; opcional SOPS/age. `JWT_SECRET` de ≥256 bits y rotación documentada.
- **Monitoreo**: Uptime Kuma o healthchecks.io + alerta a Telegram/Discord. Revisar espacio en disco (Postgres + imágenes + backups).
- **PostgreSQL**: valora 17/18 en lugar de 16 (mejoras de vacuum y JSONB); 16 sigue soportada, así que no es bloqueante.

---

## 8. Seguridad y legal

Además de P0-1/P0-2 y §3.3/§3.4:

- **Registro**: si es público, email verification + rate limit + captcha o invitación. Recomendación: beta cerrada por invitación durante los primeros meses.
- **Invitaciones**: 12 caracteres de alfabeto sin ambigüedad, rate limit por IP/usuario, expiración y rotación.
- **Uploads**: límite 10 MB, `Content-Type` permitido, magic bytes, nombres generados (nunca el nombre del usuario), bucket separado por tipo.
- **XSS**: React escapa por defecto; el riesgo real es `dangerouslySetInnerHTML` en notas/chat. Sanitiza con DOMPurify si permites HTML.
- **Rate limiting REST** en `/auth/*`, creación de partidas y subidas.
- **GDPR** si abres en la UE: política de privacidad, exportación y borrado de cuenta, base legal, cookies solo si añades analítica. Hetzner ofrece DPA.
- **SRD**: la atribución de CC-BY-4.0 debe ser visible y exacta. El SRD 5.2 (2024) también es CC-BY-4.0; Open5e mezcla licencias (OGL y CC) — verifica por dataset. Evita marcas y nombres protegidos; no uses "D&D" ni el logo.
- **Mapas/tokens de terceros**: 2-Minute Tabletop restringe uso comercial; Forgotten Adventures tiene packs gratuitos con licencia; Dyson Logos es CC-BY. Revisa cada uno antes de permitir uso público. Los uploads de usuarios son responsabilidad suya: dilo en los TyC.

---

## 9. Roadmap ajustado

| Fase | Cambio propuesto |
|---|---|
| 0 | Añadir prueba en tablet desde el primer día (touch/pinch) y medir FPS con 30 tokens. |
| 1 | Incluir `/api/v1`, OpenAPI, refresh tokens, Argon2id, Flyway bien configurado y Testcontainers. |
| **1.5 (nueva, 2–4 días)** | **Congelar contratos**: esquema de eventos WS, snapshot de estado, matriz de permisos (incluida SUSCRIBE), canales público/máster, plan de assets. Evita reescribir la Fase 3. |
| 3 | Meter en el DoD: supresión de eco, `version`, `move.end`, reconexión + snapshot, y test Playwright de dos contextos. No dejarlo para Fase 5. |
| 4 | Validación JSON Schema de fichas; Merge Patch; vista de ficha con permisos por rol. |
| 5 | Backup off-site y restauración probada; rate limiting; alertas; staging. |
| 6 | Diseñar la niebla sobre el canal máster/público ya existente (por eso P0-2). |
| 8 | PWA/desktop solo si las fases anteriores se usan de verdad. |

Estimación: añade un **20–30 % de colchón**. El MVP realista a 10–15 h/semana es **14–16 semanas**, no 13, y eso sin imprevistos. La Fase 3 (tablero) suele ser la que más se estira.

---

## 10. Métricas y criterios de aceptación añadidos

- Dos navegadores mueven tokens: consola sin errores, sin jitter, posición final correcta tras 60 s de drag caótico.
- Matar la red 10 s y recuperar: el tablero converge al estado del servidor en <3 s.
- 12 clientes simulados durante 10 min: sin fugas de memoria en servidor, p95 de latencia de eco <150 ms en LAN.
- Test de autorización: usuario B no puede suscribirse ni enviar a la partida de A (debe fallar explícitamente).
- Restauración de backup medida y documentada (tiempo y pasos).
- Sesión real de 1 h con 1 máster + 3 jugadores (el criterio actual, mantenido).

---

## 11. Preguntas abiertas (decidir antes de Fase 1.5)

1. **Registro**: ¿público con verificación o beta por invitación? Afecta a captcha, moderación y GDPR.
2. **Idioma de UI**: ¿solo español en el MVP o i18n desde el inicio? Si es solo español, estructura las cadenas igualmente.
3. **Visibilidad de fichas**: ¿los jugadores ven las fichas de los demás? ¿Los monstruos muestran stat block o solo nombre/HP?
4. **Tiradas privadas**: ¿solo el emisor, o emisor + máster? Definirlo ahora cambia el contrato WS.
5. **Escala objetivo**: ¿cuántas partidas concurrentes en el primer año? Determina si una instancia basta (probablemente sí).
6. **Monorepo**: ¿pnpm workspaces con `packages/contracts`, o dos carpetas y codegen? Recomiendo lo primero aunque sea un repo pequeño, para compartir tipos.
7. **Presupuesto**: ¿CX22 estricto o margen para CX32? Influye en si puedes construir en el VPS.

---

## 12. Plan de los próximos 7 días (revisado)

**Día 1**
- Crear repo, `.gitignore`, `.env.example`, README con el plan v2 y las decisiones de §11.
- Congelar el esquema de eventos WS y la matriz de permisos en `docs/contracts.md`.

**Día 2**
- `docker-compose.yml` con Postgres + MinIO + Caddy, healthchecks, puertos solo en `127.0.0.1`.
- Migración `V1__init.sql` con las tablas corregidas (sin `CREATE SCHEMA`).

**Día 3**
- Vite + React + TS + Konva + Zustand + Tailwind.
- Tablero local: mapa, grid, 2 tokens, drag con interpolación, zoom con rueda y pinch.

**Día 4**
- Spring Boot con Web, Security, JPA, WebSocket (sin SockJS), Validation, Flyway, Actuator, Testcontainers.
- `/actuator/health` verde contra Postgres del compose.

**Día 5**
- Auth: registro, login, refresh con cookie, logout, `/api/v1/me`. Tests de auth.

**Día 6**
- Esqueleto WS: `/ws`, interceptor de CONNECT, interceptor de SUBSCRIBE, canal público/máster, `TOKEN_MOVED` con versión.

**Día 7**
- Prueba de dos pestañas moviendo un token + reconexión con snapshot. Documentar resultados y ajustar la Fase 3.

Si el Día 7 funciona, la Fase 3 es ejecución, no investigación.

---

## Resumen en una frase

El plan es bueno; el riesgo no está en el stack sino en **el contrato de sincronización y en la autorización de lectura**. Arregla el modelo de canales/versiones/snapshot y el backup off-site antes de escribir el tablero, y el resto del roadmap se mantiene.
