# Contrato de tiempo real — VTT V2

**Versión del protocolo:** `1`
**Estado:** congelado para el MVP (Fase 1.5)
**Ámbito:** WebSocket/STOMP entre la SPA y el backend
**Documentos relacionados:** `PLAN-V2.md` §6, `docs/permissions.md`

> Este documento es normativo. Si el código y este contrato discrepan, el contrato manda hasta que se apruebe una revisión. Las palabras **DEBE**, **NO DEBE**, **DEBERÍA** y **PUEDE** se usan en sentido normativo.

---

## 1. Principios

1. **El servidor es la autoridad.** Permisos, dados, versiones, visibilidad y orden se deciden en servidor. El cliente solo oculta UI y optimiza.
2. **REST para mutaciones, WS para el hot path.** Crear/editar/borrar tokens, actores, escenas e iniciativa va por REST; el servidor difunde el resultado por STOMP. Solo el movimiento fino de tokens y las tiradas viajan por STOMP.
3. **Todo evento es identificable y deduplicable.** Cada evento lleva `eventId`; cada petición lleva `requestId`.
4. **El cliente nunca envía resultados de dados ni versiones.** Envía intención (expresión, posición); el servidor calcula y asigna.
5. **La evolución es aditiva.** Añadir campos o tipos nuevos no rompe clientes viejos; romper el contrato exige `protocolVersion: 2`.
6. **Sin SockJS.** WebSocket nativo + STOMP 1.2.
7. **Los tiempos son UTC en RFC 3339 con milisegundos.** Ejemplo: `2026-12-05T18:00:00.123Z`.
8. **Campos desconocidos se ignoran.** Tipos de evento desconocidos se descartan y se registran en métrica; nunca rompen la conexión.

---

## 2. Transporte

| Parámetro | Valor |
|---|---|
| URL | `wss://vtt.example.com/ws` |
| Protocolo | STOMP 1.2 sobre WebSocket nativo |
| Heartbeat | 10.000 ms entrante y saliente |
| Tamaño máximo de frame | 64 KB |
| Compresión | No en el MVP |
| Reconexión | Backoff exponencial 1, 2, 4, 8, 16, 30 s + jitter ±20 % |
| Cabecera de versión | `X-VTT-Protocol: 1` en `CONNECT` |

### 2.1. Frame `CONNECT`

```text
CONNECT
accept-version:1.2
heart-beat:10000,10000
Authorization:Bearer <accessToken>
X-VTT-Protocol:1

^@
```

Reglas:

- Sin `Authorization` o con token inválido → `ERROR` y cierre.
- Sin `X-VTT-Protocol` o con versión no soportada → `ERROR` con `UNSUPPORTED_PROTOCOL` y cierre.
- El servidor responde `CONNECTED` con `heart-beat:10000,10000` y `server: vtt/1`.
- El cliente DEBE enviar heartbeats aunque esté inactivo; si no, el servidor puede cerrar la sesión.

### 2.2. Reconexión

1. Antes de reconectar, si el access token caduca en <120 s, refrescar.
2. Abrir WebSocket y `CONNECT` con el token nuevo.
3. Suscribirse a los destinos de la partida.
4. Ejecutar el protocolo de sincronización (§8).
5. No enviar movimientos hasta estar en `LIVE`.

El cliente NO DEBE reconectar en bucle sin backoff. Tras 5 fallos consecutivos, pasa a `DEGRADED` y muestra acción manual.

---

## 3. Autenticación y autorización de sesión

### 3.1. `CONNECT`

El interceptor del servidor DEBE:

1. Leer `Authorization`.
2. Validar firma, `exp`, emisor, audiencia y `typ=access`.
3. Comprobar que el usuario existe y no está deshabilitado.
4. Guardar en atributos de sesión: `userId`, `displayName`, `expiresAt`, `authVersion`.
5. Asignar el `Principal` de la sesión.

Si falla: `ERROR` con `code=UNAUTHENTICATED` o `TOKEN_EXPIRED` y cierre inmediato.

### 3.2. `SUBSCRIBE`

El interceptor DEBE:

1. Extraer el `gameId` del destino según §4.3.
2. Verificar que el usuario es miembro de esa partida.
3. Si el destino es `/dm`, verificar rol `master`.
4. Rechazar con `ERROR` y cerrar la sesión si no procede.

La comprobación de membresía PUEDE cachearse por `(userId, gameId)` con TTL de 60 s. La caché DEBE invalidarse al expulsar a un miembro, cambiar su rol o borrar la partida.

### 3.3. `SEND`

El interceptor DEBE verificar en cada frame:

1. Sesión autenticada y no expirada.
2. `gameId` del destino válido.
3. Membresía vigente.
4. Permiso específico de la acción (ver `docs/permissions.md`).
5. Rate limit de §10.

### 3.4. Expiración del access token

Una WebSocket abierta no caduca sola. El servidor DEBE:

- Guardar `expiresAt` al conectar.
- Rechazar `SEND`/`SUBSCRIBE` después de `expiresAt`.
- Enviar `ERROR` con `code=TOKEN_EXPIRED` y cerrar la sesión.

El cliente DEBE refrescar de forma proactiva a los 12 minutos (token de 15) y reconectar. Si el servidor cierra por expiración, el cliente refresca y reconecta.

### 3.5. Cambios de rol o expulsión

- Expulsión: el servidor envía `MEMBER_REMOVED` (`reason: KICKED`) y cierra las sesiones de ese usuario en esa partida.
- Partida borrada: `MEMBER_REMOVED` (`reason: GAME_DELETED`) y cierre.
- Cambio de rol: el servidor invalida la caché, envía `MEMBER_UPDATED` y cierra las sesiones afectadas para forzar un snapshot con los permisos nuevos. El cliente reconecta automáticamente.

---

## 4. Destinos

### 4.1. Topics públicos (suscripción de miembros)

| Destino | Contenido | Quién |
|---|---|---|
| `/topic/games/{gameId}/tokens` | Tokens visibles: movimiento, creación, actualización, borrado | Todos los miembros |
| `/topic/games/{gameId}/initiative` | Entradas visibles, turno, ronda | Todos los miembros |
| `/topic/games/{gameId}/dice` | Tiradas públicas | Todos los miembros |
| `/topic/games/{gameId}/scene` | Escena activada | Todos los miembros |
| `/topic/games/{gameId}/actors` | Resúmenes de actores actualizados | Todos los miembros |
| `/topic/games/{gameId}/presence` | Altas y bajas de conexión | Todos los miembros |
| `/topic/games/{gameId}/pointers` | Ping y regla compartida, efímeros y sin `seq` (§6.5) | Todos los miembros |

### 4.2. Canal máster y colas de usuario

| Destino | Contenido | Quién |
|---|---|---|
| `/topic/games/{gameId}/dm` | Tokens ocultos, stat blocks completos, iniciativa oculta y variantes dm de escena/actores | Solo máster |
| `/user/queue/games/{gameId}/dice` | Tiradas privadas y `gm` del propio usuario | Solo el usuario |
| `/user/queue/errors` | Errores de aplicación correlacionados | Solo el usuario |

### 4.3. Destinos de envío

| Destino | Acción | Quién |
|---|---|---|
| `/app/games/{gameId}/tokens.move` | Movimiento intermedio | Máster o dueño del token |
| `/app/games/{gameId}/tokens.moveEnd` | Posición final | Máster o dueño del token |
| `/app/games/{gameId}/dice.roll` | Tirada | Miembros con permiso de dados |
| `/app/games/{gameId}/pointer.ping` | Señalar un punto del mapa (§6.5) | Máster y jugadores |
| `/app/games/{gameId}/pointer.ruler` | Regla compartida (§6.5) | Máster y jugadores |

No hay más destinos de envío. Cualquier otro se rechaza con `UNKNOWN_DESTINATION`.

### 4.4. Reglas de nombres

- Los destinos usan `/`, nunca `.` (compatibilidad futura con brokers reales).
- `gameId` es UUID en minúsculas.
- Los destinos son exactos; no se admiten comodines de cliente.
- El parser del servidor DEBE aceptar solo estos patrones:

```text
^/topic/games/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/(tokens|initiative|dice|scene|actors|presence|pointers|dm)$
^/app/games/[0-9a-f-]{36}/(tokens\.move|tokens\.moveEnd|dice\.roll|pointer\.ping|pointer\.ruler)$
```

Las colas `/user/**` no se autorizan por `gameId`; el servidor las direcciona por `Principal`.

### 4.5. Suscripción mínima del cliente

Al entrar al tablero, el cliente DEBE suscribirse a:

- `tokens`
- `initiative`
- `dice`
- `scene`
- `actors`
- `presence`
- `pointers` (opcional: sin él no se ven pings ni reglas ajenas, pero el estado no queda incompleto)
- `/dm` solo si su rol es `master`
- `/user/queue/games/{gameId}/dice`
- `/user/queue/errors`

Si falta una suscripción, el estado se considera incompleto y el cliente DEBE mostrar un aviso.

---

## 5. Envelope y DTOs

### 5.1. Evento del servidor

```json
{
  "protocolVersion": 1,
  "eventId": "0193a5f0-7c2e-7c3a-9b1d-2f6a8e4c1d20",
  "type": "TOKEN_MOVED",
  "gameId": "7c2e8f10-3a4b-4c5d-8e9f-0a1b2c3d4e5f",
  "sceneId": "a91b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d",
  "by": "3f1d2c3b-4a59-4687-9b0a-1c2d3e4f5a6b",
  "version": 43,
  "seq": 1287,
  "ts": "2026-12-05T18:00:00.123Z"
}
```

| Campo | Obligatorio | Descripción |
|---|---|---|
| `protocolVersion` | Sí | Entero; `1` en el MVP |
| `eventId` | Sí | UUID único del evento; deduplicación |
| `type` | Sí | Tipo del evento (§7) |
| `gameId` | Sí | Partida |
| `sceneId` | No | Escena cuando aplica; `null` en eventos de partida |
| `by` | Sí | `userId` que originó el cambio; `system` para el servidor |
| `version` | No | Versión de la entidad cuando aplica |
| `seq` | Sí en topics; no en user queues | Contador monótono por partida (§5.1.1). Ordena y corta el snapshot |
| `audience` | Solo en eventos con variante dual | `public` o `dm` (§5.1.2) |
| `ts` | Sí | Hora del servidor. Solo informativo (latencia, depuración); NO se usa para ordenar ni para cortar el snapshot |

#### 5.1.1. `seq`: orden por partida

- Es un entero que crece estrictamente por partida y es **compartido** por todos los topics de esa partida (`tokens`, `initiative`, `scene`, `actors`, `presence`, `dm`). Así el orden entre el canal público y `/dm` es comparable.
- El servidor lo asigna **al publicar**, dentro de un lock por partida, y **después del commit** de la transacción que originó el cambio (p. ej. `@TransactionalEventListener(AFTER_COMMIT)`). Nunca se asigna antes de confirmar.
- Vive en memoria y se reinicia con el servidor; el cambio de `serverBootId` indica al cliente que debe descartar su `lastSeq`.
- Los eventos de user queue (`DICE_ROLLED` privado/gm, `ERROR`) no llevan `seq`: no forman parte del estado reconstruible por snapshot.
- Los eventos del topic `pointers` (`POINTER_PING`, `POINTER_RULER`) tampoco llevan `seq`: son efímeros (§6.5). El cliente no los bufferea durante la sincronización ni los usa para detectar huecos.
- El cliente NO DEBE asumir que `seq` es contiguo; solo que crece.

#### 5.1.2. `audience`: eventos con variante pública y dm

`SCENE_ACTIVATED`, `INITIATIVE_UPDATED`, `INITIATIVE_TURN_CHANGED` y `ACTOR_UPDATED` se emiten **dos veces**: una variante `audience: "public"` (filtrada) por su topic público y una variante `audience: "dm"` (completa) por `/dm`. El servidor DEBE emitir siempre la variante dm, aunque no difiera de la pública.

Regla del cliente máster: **aplica solo la variante `dm` y descarta la `public`** de estos cuatro tipos. Ambas son superconjunto/subconjunto del mismo estado y llegan por destinos distintos, cuyo orden relativo no está garantizado; por eso el máster nunca depende de cuál llega antes. Los jugadores y espectadores no están suscritos a `/dm` y solo ven la variante pública.

Los eventos de tokens (`TOKEN_*`) no tienen variante dual: cada token viaja por un único canal (§7.6) y el máster mantiene la unión.

### 5.2. Petición del cliente

```json
{
  "protocolVersion": 1,
  "requestId": "d4c3b2a1-0f9e-4d8c-9b7a-6f5e4d3c2b1a",
  "type": "TOKEN_MOVE_REQUEST",
  "gameId": "7c2e8f10-3a4b-4c5d-8e9f-0a1b2c3d4e5f",
  "sceneId": "a91b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d",
  "tokenId": "f30d1e2c-3b4a-4968-8d7c-6b5a4f3e2d1c",
  "x": 350.5,
  "y": 210.0,
  "rotation": 0
}
```

Reglas:

- `requestId` lo genera el cliente y es único por sesión.
- El cliente NO DEBE enviar `by`, `version` ni `ts`; si los envía, se ignoran.
- El servidor NO DEBE confiar en ningún dato derivable: usuario, rol, versión y resultado se calculan.
- Las peticiones no tienen respuesta directa; el éxito se observa en el topic y el error en `/user/queue/errors` con el mismo `requestId`.

### 5.3. `TokenDTO`

```json
{
  "id": "f30d1e2c-3b4a-4968-8d7c-6b5a4f3e2d1c",
  "sceneId": "a91b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d",
  "actorId": "b12c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e",
  "name": "Aria",
  "imageKey": "games/7c2e.../tokens/aria.webp",
  "x": 350.5,
  "y": 210.0,
  "width": 70,
  "height": 70,
  "rotation": 0,
  "color": "#c0392b",
  "visible": true,
  "locked": false,
  "zIndex": 10,
  "version": 43,
  "layer": "tokens",
  "ownerId": "3f1d2c3b-4a59-4687-9b0a-1c2d3e4f5a6b",
  "updatedAt": "2026-12-05T18:00:00.123Z",
  "conditions": ["poisoned", "prone"]
}
```

`conditions` (añadido en 2026-12): condiciones de 5e del token, sin duplicados y ordenadas. Valores: `blinded`, `charmed`, `deafened`, `exhaustion`, `frightened`, `grappled`, `incapacitated`, `invisible`, `paralyzed`, `petrified`, `poisoned`, `prone`, `restrained`, `stunned`, `unconscious`, `concentration`.

Convenciones: origen arriba-izquierda, píxeles de escena, rotación en grados sentido horario, `zIndex` mayor = encima.

### 5.4. `ActorSummaryDTO` y `ActorFullDTO`

Resumen (canal público):

```json
{
  "id": "b12c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e",
  "type": "pc",
  "name": "Aria",
  "imageKey": "games/7c2e.../tokens/aria.webp",
  "hp": { "current": 20, "max": 20, "temp": 0 },
  "ac": 13,
  "version": 7,
  "updatedAt": "2026-12-05T18:00:00.123Z"
}
```

Completo (solo propietario y máster; monstruos solo máster):

```json
{
  "...": "campos del resumen",
  "ownerId": "3f1d2c3b-4a59-4687-9b0a-1c2d3e4f5a6b",
  "dataSchemaVersion": 1,
  "data": { "schemaVersion": 1, "level": 3, "abilities": {} },
  "createdAt": "2026-12-01T10:00:00.000Z"
}
```

`hp` y `ac` pueden ser `null` según la configuración de la partida y el tipo (ver `docs/permissions.md` §5).

### 5.5. `SceneDTO`

```json
{
  "id": "a91b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d",
  "name": "Cripta",
  "mapKey": "games/7c2e.../maps/cripta.webp",
  "width": 2000,
  "height": 2000,
  "gridSize": 70,
  "gridType": "square",
  "gridConfig": {},
  "config": {},
  "sortOrder": 0
}
```

### 5.6. `InitiativeEntryDTO`

```json
{
  "id": "c23d4e5f-6a7b-4c8d-9e0f-1a2b3c4d5e6f",
  "actorId": "b12c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e",
  "tokenId": "f30d1e2c-3b4a-4968-8d7c-6b5a4f3e2d1c",
  "name": "Aria",
  "value": 15,
  "orderIndex": 0
}
```

### 5.7. `RollDTO`

```json
{
  "rollId": "e34f5a6b-7c8d-4e9f-8a1b-2c3d4e5f6a7b",
  "userId": "3f1d2c3b-4a59-4687-9b0a-1c2d3e4f5a6b",
  "userName": "Aria",
  "actorId": "b12c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e",
  "expression": "1d20+3",
  "result": {
    "terms": [{ "sides": 20, "values": [14] }],
    "modifier": 3,
    "total": 17
  },
  "visibility": "public",
  "requestId": "d4c3b2a1-0f9e-4d8c-9b7a-6f5e4d3c2b1a",
  "createdAt": "2026-12-05T18:00:00.123Z"
}
```

- `terms[]` contiene cada grupo de dados con sus valores individuales.
- `modifier` es la suma de modificadores planos.
- `total` = suma de `terms[].values[]` + `modifier`.
- `visibility`: `public | private | gm`.
- `requestId` permite al emisor correlacionar la tirada con su petición.

### 5.8. `PresenceMemberDTO`

```json
{
  "userId": "3f1d2c3b-4a59-4687-9b0a-1c2d3e4f5a6b",
  "displayName": "Ángel",
  "role": "master",
  "sessions": 2,
  "since": "2026-12-05T17:55:00.000Z"
}
```

### 5.9. `ErrorDTO`

Va a `/user/queue/errors`, no a los topics:

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "ERROR",
  "code": "TOKEN_LOCKED",
  "message": "El token está bloqueado por el máster.",
  "requestId": "d4c3b2a1-0f9e-4d8c-9b7a-6f5e4d3c2b1a",
  "correlationId": "9f8e7d6c-5b4a-4392-8170-6f5e4d3c2b1a",
  "retryable": false,
  "retryAfterMs": null,
  "ts": "2026-12-05T18:00:00.123Z"
}
```

---

## 6. Peticiones cliente → servidor

### 6.1. `TOKEN_MOVE_REQUEST`

Destino: `/app/games/{gameId}/tokens.move`

```json
{
  "protocolVersion": 1,
  "requestId": "uuid",
  "type": "TOKEN_MOVE_REQUEST",
  "gameId": "uuid",
  "sceneId": "uuid",
  "tokenId": "uuid",
  "x": 350.5,
  "y": 210.0,
  "rotation": 0
}
```

Validaciones del servidor, en orden:

1. `protocolVersion = 1`.
2. `gameId` y `sceneId` existen y la escena pertenece a la partida.
3. El usuario es miembro.
4. La escena es la activa de la partida (error `SCENE_NOT_ACTIVE`). En el MVP no se mueven tokens de escenas inactivas.
5. El token existe, pertenece a la escena y no está borrado.
6. Permiso: máster, o dueño (`token.owner_id` / `actor.owner_id`) y `locked = false`.
7. `x`, `y`, `rotation` son finitos; `|x|` y `|y|` ≤ 1.000.000; `rotation` se normaliza a `[0, 360)`.
8. Rate limit.
9. El cliente DEBE limitar `tokens.move` a 20/s; el servidor acepta hasta 30/s y devuelve `RATE_LIMITED` por encima.

Efectos:

- Asigna `version = version_actual + 1` en memoria.
- Encola el movimiento para persistencia (flush batch 1–2 s).
- Difunde `TOKEN_MOVED` por `tokens` si `visible = true`; por `dm` si `visible = false`.
- No responde al emisor; el emisor ya movió localmente.

Errores: se envían a `/user/queue/errors` con `requestId`; no cierran la conexión salvo fallo de autenticación/autorización de suscripción.

### 6.2. `TOKEN_MOVE_END_REQUEST`

Destino: `/app/games/{gameId}/tokens.moveEnd`

Mismo payload que `TOKEN_MOVE_REQUEST`, con `type = TOKEN_MOVE_END_REQUEST`.

Efectos:

- Aplica el movimiento si es más nuevo que el último conocido.
- **Persiste de inmediato** (no espera al flush).
- Difunde `TOKEN_MOVE_END` por el canal correspondiente.
- Es idempotente: repetirlo con la misma posición no cambia el resultado.

La persistencia DEBE usar una condición de versión (`UPDATE ... WHERE version < :version`) para que un flush viejo no sobrescriba una posición final más nueva.

### 6.3. `DICE_ROLL_REQUEST`

Destino: `/app/games/{gameId}/dice.roll`

```json
{
  "protocolVersion": 1,
  "requestId": "uuid",
  "type": "DICE_ROLL_REQUEST",
  "gameId": "uuid",
  "expression": "1d20+3",
  "visibility": "public",
  "actorId": "uuid-o-null",
  "mode": "advantage"
}
```

`mode` es opcional (añadido en 2026-12): `advantage` o `disadvantage`, solo con una expresión de un único d20 (`d20`, `1d20+3`…); si no, `INVALID_EXPRESSION`. El servidor tira dos d20: `result.terms[0].values` lleva los dos, `result.terms[0].kept` el que cuenta, `result.mode` el modo y `total = kept + modifier`.

Validaciones:

1. Miembro de la partida.
2. Expresión válida según §10.
3. `visibility` ∈ `{public, private, gm}`; `private` y `gm` requieren rol distinto de `spectator`.
4. `actorId`, si viene, pertenece a la partida y el usuario puede verlo.
5. Rate limit.

Efectos:

- El servidor tira los dados.
- Persiste en `dice_rolls` **antes** de difundir.
- `public` → `/topic/games/{gameId}/dice`.
- `private` → `/user/queue/games/{gameId}/dice` del emisor.
- `gm` → user queue del emisor y del máster (si el emisor no es el máster).
- El evento incluye `requestId` para correlación.
- Si la persistencia falla, no se difunde y se devuelve `INTERNAL` (retryable).

### 6.4. Peticiones no soportadas (ver §6.5 para las añadidas después)

Cualquier otro `type` o destino de `/app` se rechaza con `UNKNOWN_DESTINATION` o `UNKNOWN_REQUEST_TYPE`. No se difunde nada.

### 6.5. `PING_REQUEST` y `RULER_REQUEST` (señales efímeras)

Señales sobre el mapa que no cambian el estado de la partida: **no se guardan en base**, no llevan `seq`, no van en el snapshot y quien no esté conectado en ese momento no las ve. Se difunden por `/topic/games/{gameId}/pointers`.

```json
{ "protocolVersion": 1, "requestId": "uuid", "type": "PING_REQUEST", "gameId": "uuid", "sceneId": "uuid", "x": 812.5, "y": 404 }
```

```json
{ "protocolVersion": 1, "requestId": "uuid", "type": "RULER_REQUEST", "gameId": "uuid", "sceneId": "uuid",
  "fromX": 35, "fromY": 35, "toX": 245, "toY": 105 }
```

Para borrar la regla: `{ ..., "type": "RULER_REQUEST", "sceneId": "uuid", "clear": true }`.

Validación, en este orden:

1. `type` correcto para el destino (`UNKNOWN_REQUEST_TYPE`), `protocolVersion` 1 y `sceneId` presente (`INVALID_PAYLOAD`).
2. Coordenadas finitas y con `|v| ≤ 1 000 000` (`INVALID_COORDINATES`). Con `clear: true` no se exigen.
3. Límite de frecuencia (§12, `RATE_LIMITED`).
4. Miembro (`NOT_MEMBER`) y no espectador (`FORBIDDEN`).
5. `sceneId` es la escena activa (`SCENE_NOT_ACTIVE`).

Eventos (envelope §5.1 sin `seq` ni `version`; `by` es el userId que señala):

```json
{ "type": "POINTER_PING", "sceneId": "uuid", "by": "uuid", "x": 812.5, "y": 404 }
{ "type": "POINTER_RULER", "sceneId": "uuid", "by": "uuid", "fromX": 35, "fromY": 35, "toX": 245, "toY": 105 }
{ "type": "POINTER_RULER", "sceneId": "uuid", "by": "uuid", "cleared": true }
```

Reglas del cliente:

- Ignora los eventos cuyo `sceneId` no es su escena activa, y los que lleguen fuera de `LIVE`.
- Dibuja el ping unos 2 s y lo retira solo.
- Guarda una regla por usuario. La borra al recibir `cleared` o si deja de actualizarse durante 6 s (su dueño se desconectó a mitad de medida).
- Envía los tramos de la regla como mucho a 20/s y siempre el último tramo y el borrado.
- La regla se mide en casillas de centro a centro con distancia de Chebyshev (la diagonal cuenta 1) y 5 pies por casilla. El servidor no calcula distancias.
- El máster empieza con la regla **sin compartir**, para no delatar la posición de tokens ocultos; puede activarla.

---

## 7. Eventos servidor → cliente

Resumen:

| Evento | Canal | Cuándo |
|---|---|---|
| `TOKEN_MOVED` | tokens / dm | Movimiento intermedio aceptado |
| `TOKEN_MOVE_END` | tokens / dm | Posición final persistida |
| `TOKEN_CREATED` | tokens / dm | Token creado o hecho visible |
| `TOKEN_UPDATED` | tokens / dm | Cambio estructural (visible, lock, z, color, tamaño) |
| `TOKEN_DELETED` | tokens / dm | Token borrado u ocultado |
| `SCENE_ACTIVATED` | scene / dm | Nueva escena activa (variante pública y dm) |
| `SCENES_CHANGED` | scene | Alta/baja/edición de escenas |
| `INITIATIVE_UPDATED` | initiative / dm | Lista, ronda o turno cambiados (variante pública y dm) |
| `INITIATIVE_TURN_CHANGED` | initiative / dm | Solo avance de turno/ronda |
| `DICE_ROLLED` | dice / user queue | Tirada resuelta |
| `ACTOR_UPDATED` | actors / dm | Ficha actualizada |
| `ACTOR_DELETED` | actors / dm | Ficha borrada |
| `GAME_UPDATED` | scene | Nombre o settings de la partida |
| `PRESENCE_STATE` | presence | Snapshot de presencia al suscribirse |
| `PRESENCE_JOINED` | presence | Sesión conectada |
| `PRESENCE_LEFT` | presence | Sesión desconectada |
| `MEMBER_UPDATED` | presence | Rol o datos de miembro |
| `MEMBER_REMOVED` | presence | Expulsión o partida borrada |
| `ERROR` | user queue | Error de aplicación |
| `FOG_UPDATED` | scene | Niebla de la escena cambiada (diferencia, §7.18) |
| `POINTER_PING` | pointers | Ping de un miembro (efímero, sin `seq`, §6.5) |
| `POINTER_RULER` | pointers | Regla compartida o su borrado (efímero, sin `seq`, §6.5) |

### 7.1. `TOKEN_MOVED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "TOKEN_MOVED",
  "gameId": "uuid",
  "sceneId": "uuid",
  "tokenId": "uuid",
  "x": 350.5,
  "y": 210.0,
  "rotation": 0,
  "version": 43,
  "by": "userId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- Se emite por cada movimiento aceptado.
- El cliente aplica solo si `version > lastKnownVersion[tokenId]`.
- Si `by == self` y está arrastrando, se ignora.
- No se persiste de inmediato.

### 7.2. `TOKEN_MOVE_END`

Mismo payload que `TOKEN_MOVED`, con `type = TOKEN_MOVE_END`.

- Se emite tras persistir la posición final.
- El cliente lo trata como movimiento normal, pero puede usarlo para corregir deriva.

### 7.3. `TOKEN_CREATED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "TOKEN_CREATED",
  "gameId": "uuid",
  "sceneId": "uuid",
  "token": { "id": "uuid", "name": "Goblin", "visible": true, "version": 0, "x": 0, "y": 0 },
  "by": "userId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- `token` es un `TokenDTO` completo.
- Se envía al crear un token visible o al pasar de oculto a visible.

### 7.4. `TOKEN_UPDATED`

Mismo sobre con `type = TOKEN_UPDATED` y `token` completo.

- Cambios estructurales: `visible`, `locked`, `zIndex`, `color`, `width`, `height`, `name`, `imageKey`, `actorId`, `conditions`. Cada uno sube la `version` del token.
- No se usa para movimiento; para eso están `TOKEN_MOVED`/`TOKEN_MOVE_END`.

### 7.5. `TOKEN_DELETED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "TOKEN_DELETED",
  "gameId": "uuid",
  "sceneId": "uuid",
  "tokenId": "uuid",
  "by": "userId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- Se envía al borrar o al ocultar un token (en el canal público).

### 7.6. Reglas de visibilidad de tokens

| Transición | Canal público | Canal dm |
|---|---|---|
| Crear visible | `TOKEN_CREATED` | — |
| Crear oculto | — | `TOKEN_CREATED` |
| Visible → oculto | `TOKEN_DELETED` | `TOKEN_CREATED` (el máster conserva el token) |
| Oculto → visible | `TOKEN_CREATED` | `TOKEN_DELETED` (el máster lo quita del overlay oculto) |
| Mover visible | `TOKEN_MOVED` / `MOVE_END` | — |
| Mover oculto | — | `TOKEN_MOVED` / `MOVE_END` |
| Editar visible | `TOKEN_UPDATED` | — |
| Editar oculto | — | `TOKEN_UPDATED` |
| Borrar visible | `TOKEN_DELETED` | — |
| Borrar oculto | — | `TOKEN_DELETED` |

El cliente máster DEBE mantener dos colecciones: tokens visibles (topic público) y tokens ocultos (topic dm), y renderizar la unión.

### 7.7. `SCENE_ACTIVATED`

Variante pública (solo tokens visibles):

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "SCENE_ACTIVATED",
  "gameId": "uuid",
  "sceneId": "uuid",
  "scene": { "id": "uuid", "name": "Cripta", "mapKey": "...", "width": 2000, "height": 2000, "gridSize": 70, "gridType": "square" },
  "tokens": [{ "id": "uuid", "name": "Aria", "visible": true }],
  "initiative": { "round": 2, "turnId": "uuid-o-null", "turnHidden": false, "entries": [] },
  "fog": { "sceneId": "uuid", "enabled": true, "cells": [[3, 4], [4, 4]] },
  "by": "masterUserId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

Variante dm: mismo evento por `/dm`, con **todos** los tokens (incluidos ocultos) y todas las entradas de iniciativa.

- El cliente DEBE reemplazar su estado de escena, tokens, iniciativa y niebla (§7.18) con el payload, no fusionarlo.
- Si el cliente estaba arrastrando, cancela el drag.
- El máster aplica solo la variante `audience: "dm"` (§5.1.2); incluye todos los tokens y descarta la pública, sin depender del orden de llegada.

### 7.8. `SCENES_CHANGED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "SCENES_CHANGED",
  "gameId": "uuid",
  "scenes": [{ "id": "uuid", "name": "Cripta", "sortOrder": 0 }],
  "activeSceneId": "uuid-o-null",
  "by": "masterUserId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- Se emite al crear, editar, borrar o reordenar escenas.
- Si cambia el `mapKey` o el grid de la escena activa, el cliente DEBE recargar el mapa.
- `sceneId` del envelope es `null`; el contexto está en `activeSceneId`.

### 7.9. `INITIATIVE_UPDATED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "INITIATIVE_UPDATED",
  "gameId": "uuid",
  "round": 2,
  "turnId": "uuid-o-null",
  "turnHidden": false,
  "phase": "active",
  "entries": [
    { "id": "uuid", "actorId": "uuid", "tokenId": "uuid", "name": "Aria", "value": 15, "orderIndex": 0, "rollerId": "uuid-o-null" }
  ],
  "by": "masterUserId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- Variante pública: excluye entradas cuyo token sea oculto. Si el turno actual es de un token oculto, `turnId = null` y `turnHidden = true`. Se envía a `/topic/games/{gameId}/initiative`.
- Variante dm: incluye todas las entradas y el `turnId` real. Se envía a `/topic/games/{gameId}/dm`. El máster aplica solo esta y descarta la pública (§5.1.2).
- Se emite al añadir, editar, borrar o reordenar; también al cambiar ronda o turno.
- `orderIndex` es el orden dentro de la lista completa; los huecos por entradas ocultas son normales.
- `phase`: `null` sin combate; `rolling` mientras falten tiradas (entradas con `value = null`, que tira el jugador `rollerId` o el máster); `active` en turnos. Al no faltar nadie, el servidor ordena por valor (desc.), luego Destreza (desc.), luego azar, y pone ronda 1 con el turno en la primera entrada. `next` responde `409 WAITING_ROLLS` en `rolling`.
- En combate, las entradas nuevas (añadidas a mano o criaturas sacadas del bestiario) tiran y entran en su sitio.

### 7.10. `INITIATIVE_TURN_CHANGED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "INITIATIVE_TURN_CHANGED",
  "gameId": "uuid",
  "turnId": "uuid-o-null",
  "turnHidden": false,
  "round": 2,
  "orderIndex": 3,
  "by": "masterUserId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- Atajo para el avance de turno; si el cliente recibe ambos, `INITIATIVE_UPDATED` gana.
- Variante pública a `/initiative`; variante dm a `/dm`. El máster aplica solo la dm (§5.1.2).

### 7.11. `DICE_ROLLED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "DICE_ROLLED",
  "gameId": "uuid",
  "roll": { "rollId": "uuid", "userId": "uuid", "userName": "Aria", "expression": "1d20+3", "result": { "terms": [{ "sides": 20, "values": [14] }], "modifier": 3, "total": 17 }, "visibility": "public", "requestId": "uuid", "createdAt": "..." },
  "by": "userId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- `public`: topic `dice`.
- `private`: solo `/user/queue/games/{gameId}/dice` del emisor.
- `gm`: user queue del emisor y del máster.
- El cliente ordena por `createdAt`/`rollId`; no confía en el orden de llegada.

### 7.12. `ACTOR_UPDATED` y `ACTOR_DELETED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "ACTOR_UPDATED",
  "gameId": "uuid",
  "actorId": "uuid",
  "version": 7,
  "summary": { "id": "uuid", "type": "pc", "name": "Aria", "hp": { "current": 18, "max": 20, "temp": 0 }, "ac": 13, "version": 7 },
  "by": "userId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- Canal público: solo `summary` (sin `data`, sin notas, sin inventario).
- Canal dm (`audience: "dm"`): además incluye `full` con el actor completo. El máster aplica solo esta variante (§5.1.2).
- El propietario recibe el `ActorFullDTO` en la respuesta REST de su propia edición; otras pestañas del mismo propietario reciben el resumen y PUEDEN refetchear la ficha.
- `ACTOR_DELETED` lleva `actorId` y `by`; los tokens que lo referenciaban pasan a `actorId = null` y se emite `TOKEN_UPDATED` si son visibles.

### 7.13. `GAME_UPDATED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "GAME_UPDATED",
  "gameId": "uuid",
  "name": "La Cripta de X",
  "settings": { "showMonsterHp": true },
  "by": "masterUserId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- Se emite al cambiar nombre o settings.
- Los clientes DEBEN reevaluar la visibilidad de fichas (por ejemplo, `showMonsterHp`).

### 7.14. Presencia

`PRESENCE_STATE` (solo a la sesión que se suscribe):

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "PRESENCE_STATE",
  "gameId": "uuid",
  "members": [
    { "userId": "uuid", "displayName": "Ángel", "role": "master", "sessions": 1, "since": "..." }
  ],
  "ts": "2026-12-05T18:00:00.123Z"
}
```

`PRESENCE_JOINED` / `PRESENCE_LEFT`:

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "PRESENCE_JOINED",
  "gameId": "uuid",
  "member": { "userId": "uuid", "displayName": "Aria", "role": "player", "sessions": 2, "since": "..." },
  "ts": "2026-12-05T18:00:00.123Z"
}
```

- `sessions` es el número de pestañas/conexiones activas del usuario en esa partida.
- `PRESENCE_LEFT` se emite cuando `sessions` llega a 0.
- Los heartbeats cubren conexiones medio abiertas; el servidor puede tardar hasta ~2 intervalos en detectar una caída.

### 7.15. `MEMBER_UPDATED` y `MEMBER_REMOVED`

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "MEMBER_UPDATED",
  "gameId": "uuid",
  "member": { "userId": "uuid", "displayName": "Aria", "role": "spectator", "sessions": 1, "since": "..." },
  "by": "masterUserId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

```json
{
  "protocolVersion": 1,
  "eventId": "uuid",
  "type": "MEMBER_REMOVED",
  "gameId": "uuid",
  "userId": "uuid",
  "reason": "KICKED",
  "by": "masterUserId",
  "ts": "2026-12-05T18:00:00.123Z"
}
```

`reason` ∈ `KICKED | GAME_DELETED | LEFT`. Tras `MEMBER_REMOVED`, el servidor cierra las sesiones del usuario en esa partida.

### 7.16. `ERROR`

Ver §5.9. Los errores de aplicación nunca se envían a un topic público; siempre a `/user/queue/errors`.

### 7.18. `FOG_UPDATED` (niebla de guerra)

La niebla de una escena es un conjunto de casillas reveladas: cuadrados del tamaño de `gridSize`, identificados como `[columna, fila]` desde la esquina superior izquierda. Con `enabled: false` no se dibuja.

Se cambia por REST, solo el máster:

```http
PATCH /api/v1/scenes/{id}/fog
{ "enabled": true, "reveal": [[3, 4], [4, 4]], "hide": [[9, 9]], "hideAll": false }
```

- Todos los campos son opcionales. Orden: `enabled`, después `hideAll` (vacía las reveladas), después `hide` y por último `reveal`. Si una casilla viene en `hide` y en `reveal`, queda revelada.
- Como mucho 4000 casillas entre `reveal` y `hide` (unos 40 KB, bajo el límite de 64 KB por mensaje). El cliente parte los trazos largos.
- Una casilla fuera del mapa o mal formada es `400 VALIDATION_ERROR`. Un jugador recibe `403`; un no miembro, `404`.
- Cambiar `gridSize` de la escena vuelve a cubrirlo todo (las casillas guardadas dejan de corresponder) y emite un `FOG_UPDATED` con `reset`.
- Respuesta: `{ "sceneId", "enabled", "cells" }` con el estado completo.

Evento por `scene` (con `seq`, después del commit), con la **diferencia**, no el estado completo:

```json
{ "type": "FOG_UPDATED", "sceneId": "uuid", "by": "masterUserId", "enabled": true, "reset": true,
  "reveal": [[3, 4]], "hide": [] }
```

- `reset` solo aparece con `hideAll`: el cliente vacía sus casillas antes de aplicar `hide` y `reveal`.
- El cliente ignora el evento si `sceneId` no es su escena activa.
- El estado completo viaja en el snapshot (`fog`, de la escena activa) y en `SCENE_ACTIVATED`.
- **Es una máscara visual**, no un secreto: todos los miembros reciben las casillas y el mapa entero (permissions.md §4.5). Los tokens que no deben verse se ocultan con `visible: false`.

### 7.17. Eventos desconocidos

El cliente DEBE ignorar tipos que no conozca, registrar una métrica y continuar. El servidor DEBE ignorar campos desconocidos en peticiones y no fallar por ello.

---

## 8. Sincronización

### 8.1. Estados del cliente

```text
IDLE → CONNECTING → SUBSCRIBING → SYNCING → LIVE
                                   ↘ DEGRADED → CONNECTING
LIVE → DEGRADED (pérdida de conexión)
LIVE/DEGRADED → CLOSED (logout, expulsión, salida)
```

| Estado | Qué puede hacer el cliente |
|---|---|
| `IDLE` | Nada; pantalla de carga |
| `CONNECTING` | Refrescar token, abrir WebSocket |
| `SUBSCRIBING` | Suscribirse; **bufferea** eventos |
| `SYNCING` | Pedir snapshot; sigue buffereando; no envía movimientos |
| `LIVE` | Aplica eventos y envía movimientos/dados |
| `DEGRADED` | Solo lectura; banner; reintenta con backoff |
| `CLOSED` | Desconectado; sin listeners |

### 8.2. Endpoint de snapshot

```text
GET /api/v1/games/{gameId}/state
Authorization: Bearer <access>
Cache-Control: no-store
```

Respuesta `200`:

```json
{
  "serverBootId": "0f1e2d3c-4b5a-4968-8776-6f5e4d3c2b1a",
  "snapshotAt": "2026-12-05T18:00:00.123Z",
  "lastSeq": 1286,
  "game": {
    "id": "uuid",
    "name": "La Cripta de X",
    "role": "player",
    "settings": { "showMonsterHp": true }
  },
  "members": [
    { "userId": "uuid", "displayName": "Ángel", "role": "master", "sessions": 1, "since": "..." }
  ],
  "scenes": [
    { "id": "uuid", "name": "Cripta", "mapKey": "...", "width": 2000, "height": 2000, "gridSize": 70, "gridType": "square", "sortOrder": 0 }
  ],
  "activeSceneId": "uuid",
  "scene": { "id": "uuid", "name": "Cripta", "mapKey": "...", "width": 2000, "height": 2000, "gridSize": 70, "gridType": "square" },
  "tokens": [
    { "id": "uuid", "name": "Aria", "visible": true, "x": 350.5, "y": 210.0, "version": 43 }
  ],
  "actors": [
    { "id": "uuid", "type": "pc", "name": "Aria", "imageKey": "...", "hp": { "current": 20, "max": 20, "temp": 0 }, "ac": 13, "version": 7, "updatedAt": "..." }
  ],
  "actorsFull": [
    { "id": "uuid", "type": "pc", "name": "Aria", "ownerId": "uuid", "dataSchemaVersion": 1, "data": { "schemaVersion": 1 }, "version": 7 }
  ],
  "initiative": {
    "round": 2,
    "turnId": "uuid-o-null",
    "turnHidden": false,
    "entries": [
      { "id": "uuid", "name": "Aria", "value": 15, "orderIndex": 0 }
    ]
  },
  "presence": [
    { "userId": "uuid", "displayName": "Ángel", "role": "master", "sessions": 1, "since": "..." }
  ],
  "fog": { "sceneId": "uuid", "enabled": false, "cells": [] }
}
```

Reglas del servidor:

1. **Flush previo.** Antes de leer, vaciar el buffer de movimientos de esa partida para que el snapshot incluya la posición más reciente. Si no, se puede devolver una posición anterior a eventos ya difundidos.
2. **Lectura consistente y `lastSeq`.** Primero leer `lastSeq` (el último `seq` asignado en la partida) y **después** abrir la transacción `REPEATABLE READ`; `snapshotAt` se calcula dentro de ella. Como `seq` se asigna después del commit (§5.1.1), todo evento con `seq <= lastSeq` ya está reflejado en el snapshot. Los eventos con `seq > lastSeq` pueden estar ya reflejados o no; aplicarlos es seguro porque son reemplazos de estado idempotentes (por `version` o por contenido completo).
3. **Filtrado por rol.** Aplicar `docs/permissions.md` §6: tokens ocultos, fichas completas, iniciativa oculta, tiradas privadas.
4. **`serverBootId`.** UUID generado al arrancar el backend. Cambia en cada reinicio.
5. **Sin caché HTTP.** `Cache-Control: no-store`.
6. **Sin `sceneId` de parámetro.** La escena activa es la persistida en `games.active_scene_id`. Si es `null`, `scene` y `tokens` van vacíos y el cliente muestra "sin escena".
7. **Dados.** El snapshot no incluye el historial de tiradas; el cliente usa `GET /api/v1/games/{id}/dice?limit=50`, filtrado por visibilidad.
8. **Fichas.** `actors` lleva el `ActorSummaryDTO` de todas las fichas de la partida (con `hp`/`ac` anulados según `docs/permissions.md` §4.2). `actorsFull` lleva los `ActorFullDTO` que el usuario puede ver: las PCs propias para un jugador, todas las fichas para el máster y lista vacía para un espectador. Es el único punto de carga inicial de fichas; después se mantienen con `ACTOR_UPDATED` y `ACTOR_DELETED`.

### 8.3. Algoritmo de sincronización

```ts
async function sync(gameId: string) {
  const seen = new Set<string>();
  const buffer: ServerEvent[] = [];
  let state: ConnState = 'SUBSCRIBING';

  subscribeAll(gameId, (ev) => {
    if (seen.has(ev.eventId)) return;
    seen.add(ev.eventId);
    if (state === 'SYNCING' || state === 'SUBSCRIBING') {
      buffer.push(ev);
    } else if (state === 'LIVE') {
      applyEvent(ev);
    }
  });

  state = 'SYNCING';
  let snapshot: Snapshot;
  try {
    snapshot = await api.getState(gameId);
  } catch (e) {
    retryWithBackoff();
    return;
  }

  resetStore(snapshot);

  buffer.sort((a, b) => a.seq - b.seq);
  for (const ev of buffer) {
    if (ev.seq > snapshot.lastSeq) applyEvent(ev);
  }
  buffer.length = 0;
  state = 'LIVE';
}
```

Reglas:

- Suscribirse **antes** del snapshot para no perder eventos en la ventana.
- Descartar eventos con `seq <= snapshot.lastSeq` y aplicar el resto en orden de `seq`. El chequeo de `version` evita además aplicar estados viejos de tokens y fichas. `ts` no interviene: depende de relojes y no es fiable como corte.
- Un cliente máster que aplica la variante `dm` de un evento dual (§5.1.2) sigue las mismas reglas de `seq`.
- Tras `LIVE`, el cliente guarda el mayor `seq` visto; si recibe un `seq` menor o igual, es un duplicado y lo ignora.
- Si el buffer supera 1.000 eventos, abortar y repetir el snapshot.
- `applyEvent` DEBE ser idempotente por `eventId` y por `version`.
- Si el snapshot falla 3 veces, pasar a `DEGRADED`; no dejar la UI en carga infinita.
- Al cambiar `serverBootId` respecto al anterior, limpiar `lastKnownVersion` y el `seq` máximo visto, y confiar en el snapshot (el contador de `seq` se reinició).

### 8.4. Movimientos durante la sincronización

- El cliente NO DEBE enviar `tokens.move` si no está en `LIVE`.
- Si el usuario suelta un token mientras está `DEGRADED`, la posición local se descarta y se recupera con el snapshot; no se inventa una cola offline en el MVP.
- `moveEnd` se envía también en `visibilitychange` (pestaña oculta) como best-effort.
- El servidor hace flush al desconectar y cada 1–2 s; una pestaña que se cierra no pierde más que el último intervalo.

### 8.5. Cambio de escena

- La activación es REST (`POST /scenes/{id}/activate`).
- El servidor persiste `games.active_scene_id` y emite `SCENE_ACTIVATED` (público y dm).
- El cliente reemplaza escena, tokens e iniciativa; cancela drags en curso y limpia versiones de tokens de la escena anterior.
- No se hace snapshot completo al cambiar de escena: el evento ya trae el estado necesario.

---

## 9. Presencia

- Una sesión se considera presente en una partida cuando se suscribe a cualquiera de sus topics.
- El servidor mantiene `sessionId → { userId, games }` y `(gameId, userId) → sesiones`.
- El estado inicial viaja en el campo `presence` del snapshot (el cliente se suscribe antes de pedirlo, así que no se pierden altas ni bajas). `PRESENCE_STATE` no se emite en la v1.
- `PRESENCE_JOINED` se emite cuando el contador del usuario pasa de 0 a 1; `PRESENCE_LEFT` cuando vuelve a 0.
- `sessions` refleja pestañas/dispositivos; no es un booleano.
- Al expulsar o borrar la partida, se eliminan las sesiones y se emite `PRESENCE_LEFT` si corresponde.
- Los heartbeats de STOMP detectan conexiones muertas; el servidor puede tardar hasta ~20–30 s en declarar una sesión caída.
- La presencia no se persiste en base de datos.

---

## 10. Reglas de dados

### 10.1. Gramática

```text
expr   := [N] ("d" | "D") S [ ("+" | "-") Z ]
N      := entero 1..100; si se omite, 1
S      := 4 | 6 | 8 | 10 | 12 | 20 | 100
Z      := entero 0..999
```

- Sin espacios internos; se permite recortar espacios al inicio/fin.
- Longitud máxima de la expresión: 100 caracteres.
- Solo un término de dados en el MVP. `2d6+1d8+3` se rechaza (`INVALID_EXPRESSION`).
- Ventaja y desventaja se piden con `mode` (§6.3), no en la expresión. No se soportan keep/drop, explosiones ni rerolls.

### 10.2. Resolución

1. Validar la expresión.
2. Tirar `N` dados de `S` caras con un `SecureRandom` compartido.
3. `terms = [{ sides: S, values: [...] }]`.
4. `modifier = ±Z`.
5. `total = suma(values) + modifier`.
6. Persistir `dice_rolls` con `result` y `visibility`.
7. Difundir según visibilidad.

### 10.3. Visibilidad

| Visibilidad | Topic `dice` | User queue emisor | User queue máster |
|---|---|---|---|
| `public` | ✅ | — | — |
| `private` | ❌ | ✅ | ❌ |
| `gm` | ❌ | ✅ | ✅ (si el emisor no es máster) |

- Espectador: solo `public`.
- El máster no ve tiradas `private` de los jugadores.
- Si el máster tira `private`, solo la ve él.
- La tirada se guarda aunque sea privada; solo el emisor (y el máster para `gm`) puede consultarla vía REST.

### 10.4. Errores de dados

- `INVALID_EXPRESSION`: gramática o límites.
- `INVALID_VISIBILITY`: valor fuera de `{public,private,gm}`.
- `FORBIDDEN`: espectador intentando `private`/`gm`.
- `ACTOR_NOT_FOUND`: `actorId` ajeno a la partida.
- `RATE_LIMITED`: demasiadas tiradas.
- `INTERNAL`: fallo de persistencia; no se difunde.

---

## 11. Errores

### 11.1. Códigos

| Código | Cuándo | ¿Cierra? | ¿Retryable? |
|---|---|---|---|
| `UNAUTHENTICATED` | Sin token o inválido en `CONNECT` | Sí | No |
| `TOKEN_EXPIRED` | Access token caducado | Sí | Sí (tras refresh) |
| `UNSUPPORTED_PROTOCOL` | `X-VTT-Protocol` distinto | Sí | No |
| `FORBIDDEN` | Sin permiso para la acción | No | No |
| `NOT_MEMBER` | No pertenece a la partida | Sí en `SUBSCRIBE`; No en `SEND` | No |
| `NOT_MASTER` | Acción de máster | No | No |
| `NOT_OWNER` | Token/ficha ajena | No | No |
| `TOKEN_LOCKED` | Token bloqueado | No | No |
| `SCENE_NOT_ACTIVE` | Token de escena inactiva | No | No |
| `TOKEN_NOT_FOUND` | Token inexistente, borrado u oculto para el usuario | No | No |
| `ACTOR_NOT_FOUND` | Actor inexistente o ajeno | No | No |
| `INVALID_PAYLOAD` | JSON malformado o campos faltantes | No | No |
| `INVALID_COORDINATES` | No finitos o fuera de rango | No | No |
| `INVALID_EXPRESSION` | Expresión de dados inválida | No | No |
| `INVALID_VISIBILITY` | Visibilidad inválida | No | No |
| `RATE_LIMITED` | Límite superado | No | Sí (`retryAfterMs`) |
| `UNKNOWN_DESTINATION` | Destino no permitido | No | No |
| `UNKNOWN_REQUEST_TYPE` | Tipo no permitido | No | No |
| `STALE_VERSION` | Versión antigua en edición REST | No | Sí (refetch) |
| `INTERNAL` | Fallo inesperado | No | Sí |

### 11.2. Diferencia entre `ERROR` de STOMP y evento `ERROR`

- **Fallo de protocolo, autenticación o autorización de suscripción** → frame `ERROR` de STOMP y cierre. El cliente no puede seguir usando esa conexión.
- **Error de aplicación en una petición** → evento `ERROR` en `/user/queue/errors`, con `requestId`; la conexión sigue viva.

### 11.3. Correlación

- Todo error de aplicación incluye `requestId` si la petición lo traía.
- Todo error incluye `correlationId` para buscarlo en logs.
- El cliente muestra el `message` al usuario y registra `code`/`correlationId` para soporte.

---

## 12. Rate limits

| Acción | Límite | Ámbito | Respuesta |
|---|---|---|---|
| `CONNECT` | 10/min | IP | `ERROR` + cierre |
| `SUBSCRIBE` | 30/min | Sesión | `ERROR` + cierre |
| `tokens.move` | 30/s | Sesión | `RATE_LIMITED` |
| `tokens.move` | 60/s | Usuario (todas las pestañas) | `RATE_LIMITED` |
| `tokens.moveEnd` | 10/s | Sesión | `RATE_LIMITED` |
| `dice.roll` | 10/10 s | Usuario | `RATE_LIMITED` |
| `pointer.ping` | 5/5 s | Usuario | `RATE_LIMITED` |
| `pointer.ruler` | 30/s | Usuario | `RATE_LIMITED` |
| `GET /state` | 30/min | Usuario | `429` |
| `POST /auth/login` | 10/5 min | IP | `429` |
| `POST /auth/register` | 30/h | IP | `429` |
| `POST /auth/refresh` | 60/h | Sesión | `429` |
| `POST /games` | 20/día | Usuario | `429` |
| `POST /games/join` | 10/min | Usuario | `429` |
| `POST /files` | 30/h | Usuario | `429` |
| `PATCH /actors/{id}` | 60/min | Usuario | `429` |

- Los límites son por instancia (single-instance en el MVP).
- `RATE_LIMITED` incluye `retryAfterMs`.
- El cliente DEBE respetar `retryAfterMs` y no reintentar en bucle.

---

## 13. Máquina de estados del cliente

```text
                 ┌──────────┐
                 │   IDLE   │
                 └────┬─────┘
                      │ open()
                      ▼
                 ┌──────────┐   fallo    ┌───────────┐
                 │CONNECTING│───────────▶│ DEGRADED  │
                 └────┬─────┘            └─────┬─────┘
                      │ CONNECTED            │ retry
                      ▼                      │
                 ┌──────────┐                │
                 │SUBSCRIBING│───────────────┘
                 └────┬─────┘
                      │ suscripciones OK
                      ▼
                 ┌──────────┐   snapshot falla (x3)
                 │ SYNCING  │───────────────▶ DEGRADED
                 └────┬─────┘
                      │ snapshot aplicado
                      ▼
                 ┌──────────┐   pérdida de red
                 │   LIVE   │───────────────▶ DEGRADED
                 └────┬─────┘
                      │ logout / expulsión
                      ▼
                 ┌──────────┐
                 │  CLOSED  │
                 └──────────┘
```

Reglas:

- `DEGRADED` es **solo lectura**: no se envía nada y el drag se deshabilita.
- Reintentos: 1, 2, 4, 8, 16, 30 s + jitter; máximo 5 automáticos.
- Tras 5 fallos, botón "Reconectar" y mensaje claro.
- Al volver a `LIVE`, el snapshot reemplaza el estado; no se fusionan estados viejos.
- `CLOSED` limpia listeners, timers y buffer.

---

## 14. Notas de implementación (Spring)

### 14.1. Configuración

```java
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry.addEndpoint("/ws")
        .setAllowedOriginPatterns("https://vtt.example.com");
    // Sin .withSockJS()
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry.setApplicationDestinationPrefixes("/app");
    registry.setUserDestinationPrefix("/user");
    registry.enableSimpleBroker("/topic", "/queue")
        .setHeartbeatValue(new long[]{10_000, 10_000})
        .setTaskScheduler(taskScheduler());
    registry.setPreservePublishOrder(true);
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(
        webSocketAuthInterceptor,      // CONNECT
        subscriptionAuthInterceptor,   // SUBSCRIBE
        rateLimitInterceptor           // SEND
    );
  }

  @Bean
  public TaskScheduler taskScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(2);
    scheduler.setThreadNamePrefix("ws-heartbeat-");
    scheduler.initialize();
    return scheduler;
  }
}
```

- `setPreservePublishOrder(true)` mantiene el orden por sesión; no sustituye a `version`, pero evita reordenaciones evitables.
- El broker es en memoria: una sola instancia. Escalar exige broker relay (RabbitMQ/ActiveMQ) y Redis para presencia.
- `setAllowedOriginPatterns` con el dominio real; en dev, `http://localhost:5173`.

### 14.2. Interceptores

```java
public class WebSocketAuthInterceptor implements ChannelInterceptor {
  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
    if (StompCommand.CONNECT.equals(accessor.getCommand())) {
      String token = bearer(accessor);
      AuthenticatedUser user = jwtService.validateAccess(token);
      accessor.setUser(user);
      accessor.getSessionAttributes().put("expiresAt", user.expiresAt());
      accessor.getSessionAttributes().put("userId", user.id());
    }
    return message;
  }
}
```

`SubscriptionAuthInterceptor`:

```java
if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
  String destination = accessor.getDestination();
  UUID gameId = DestinationParser.gameId(destination);
  if (destination.endsWith("/dm")) {
    access.requireMaster(gameId, userId);
  } else {
    access.requireMember(gameId, userId);
  }
}
```

- Si el destino no encaja con §4.4 → `UNKNOWN_DESTINATION`.
- Si no es miembro → `ERROR` con `NOT_MEMBER` y cierre.
- Cachear membresía 60 s; invalidar en cambios.

`RateLimitInterceptor` aplica §12 antes de resolver el `@MessageMapping`.

### 14.3. Handlers

```java
@MessageMapping("/games/{gameId}/tokens.move")
public void move(@DestinationVariable UUID gameId,
                 @Payload TokenMoveRequest request,
                 Principal principal) {
  tokenService.move(gameId, request, principal.getName());
}
```

- El handler no devuelve nada; difunde con `SimpMessagingTemplate`.
- Los errores se capturan en un `@MessageExceptionHandler` que envía a `/user/queue/errors`.
- `@MessageExceptionHandler` no debe filtrar stack traces ni datos internos.

### 14.4. Difusión

- Toda difusión pasa por un `EventPublisher` único que, bajo un lock por partida, asigna `seq` (§5.1.1) y publica. Los servicios REST lo invocan **después del commit** (`@TransactionalEventListener(phase = AFTER_COMMIT)`), nunca dentro de la transacción.
- Los eventos con variante dual (§5.1.2) se publican siempre en pareja (pública con `audience=public` y dm con `audience=dm`), con `seq` distintos y consecutivos.

```java
// Token visible
messaging.convertAndSend("/topic/games/" + gameId + "/tokens", event);

// Token oculto
messaging.convertAndSend("/topic/games/" + gameId + "/dm", event);

// Tirada privada
messaging.convertAndSendToUser(userId.toString(),
    "/queue/games/" + gameId + "/dice", event);
```

### 14.5. Presencia

- Escuchar `SessionSubscribeEvent` y `SessionDisconnectEvent`.
- Parsear el `gameId` del destino para registrar la presencia.
- `PRESENCE_STATE` se envía con `convertAndSendToUser` solo a la sesión que se suscribe.
- `SessionDisconnectEvent` debe hacer flush de los movimientos pendientes del usuario antes de emitir `PRESENCE_LEFT`.

### 14.6. Hot path

```java
@Component
public class TokenMoveBuffer {
  private final ConcurrentHashMap<UUID, PendingMove> pending = new ConcurrentHashMap<>();

  public void enqueue(PendingMove move) {
    pending.merge(move.tokenId(), move, (a, b) ->
        b.version() > a.version() ? b : a);
  }

  @Scheduled(fixedDelay = 1000)
  public void flush() {
    // UPDATE vtt.tokens
    // SET x=?, y=?, rotation=?, version=?, updated_at=now()
    // WHERE id=? AND version < ?
  }
}
```

- `moveEnd` llama a `flushToken(tokenId)` de forma síncrona.
- La condición `version < ?` evita que un batch viejo pise una posición final.
- En arranque, sembrar versiones desde BD al cargar la escena.
- Al borrar un token, eliminar su entrada pendiente.

### 14.7. Snapshot

- `GameStateService.snapshot(gameId, userId)`:
  1. `tokenMoveBuffer.flushGame(gameId)`.
  2. Leer `lastSeq` de la partida y, después, abrir la transacción `REPEATABLE READ`.
  3. Aplicar filtros de rol (incluidas `actors` y `actorsFull`).
  4. Devolver `serverBootId`, `snapshotAt`, `lastSeq`, estado.
- No reutilizar el snapshot para permisos de escritura; cada petición revalida.

### 14.8. Tests de referencia

- `WebSocketStompClient` + `MappingJackson2MessageConverter`.
- Casos de §16 automatizados en `src/test/java/.../ws/`.
- Fixtures JSON compartidos con frontend en `packages/contracts/fixtures/`.

---

## 15. Compatibilidad y evolución

- `protocolVersion` viaja en el envelope y en la cabecera `X-VTT-Protocol` del `CONNECT`.
- El servidor del MVP solo acepta `1`; una versión distinta se rechaza.
- **Cambios aditivos** (campos nuevos opcionales, eventos nuevos) no cambian la versión. El cliente ignora lo que no conoce.
- **Cambios incompatibles** (renombrar/eliminar campos, cambiar semántica, quitar eventos) exigen `protocolVersion: 2` y un periodo de convivencia.
- El servidor DEBE mantener la versión anterior durante al menos 4 semanas tras anunciar el corte.
- Toda modificación de este documento requiere:
  1. PR con el cambio.
  2. Actualización de fixtures y tests.
  3. Actualización del cliente en el mismo PR o en uno coordinado.
  4. Nota en `docs/adr/` si cambia una decisión estructural.

---

## 16. Checklist de aceptación

### Transporte y auth

- [ ] `CONNECT` sin `Authorization` → `ERROR` + cierre.
- [ ] `CONNECT` con token expirado → `TOKEN_EXPIRED` + cierre.
- [ ] `CONNECT` con `X-VTT-Protocol: 2` → `UNSUPPORTED_PROTOCOL` + cierre.
- [ ] Heartbeats configurados a 10 s/10 s.
- [ ] Sin SockJS en el servidor ni en el cliente.

### Autorización

- [ ] Usuario B no puede `SUBSCRIBE` a `/topic/games/{A}/tokens`.
- [ ] Usuario B no puede `SEND` a `/app/games/{A}/tokens.move`.
- [ ] Jugador no máster no puede `SUBSCRIBE` a `/dm`.
- [ ] Tras expulsión, las sesiones del usuario se cierran y recibe `MEMBER_REMOVED`.

### Tokens y versiones

- [ ] Dos clientes mueven tokens y convergen sin jitter.
- [ ] El eco propio se ignora durante el drag.
- [ ] Un evento con `version` menor se descarta.
- [ ] `moveEnd` persiste de inmediato.
- [ ] Un flush viejo no pisa una posición final más nueva.
- [ ] Token oculto no aparece en snapshot ni en el topic público.
- [ ] Ocultar un token emite `TOKEN_DELETED` público y `TOKEN_CREATED` dm.
- [ ] Mostrar un token emite `TOKEN_CREATED` público y `TOKEN_DELETED` dm.

### Sincronización

- [ ] Suscribir antes del snapshot no pierde eventos.
- [ ] Eventos con `seq <= lastSeq` se descartan; el resto se aplica ordenado por `seq`.
- [ ] `seq` se asigna después del commit y es común a todos los topics de la partida.
- [ ] El máster aplica solo la variante `dm` de `SCENE_ACTIVATED`, `INITIATIVE_*` y `ACTOR_UPDATED`.
- [ ] El snapshot incluye `actors` (resúmenes) y `actorsFull` filtrado por rol.
- [ ] Buffer >1.000 fuerza re-sync.
- [ ] Caída de red de 10 s se recupera en <3 s.
- [ ] Cambio de `serverBootId` limpia versiones locales.
- [ ] Cambio de escena reemplaza tokens e iniciativa.

### Dados

- [ ] `1d20+3` produce un resultado del servidor.
- [ ] `d20` se interpreta como `1d20`.
- [ ] `2d6+1d8+3` se rechaza.
- [ ] `101d6` se rechaza.
- [ ] `1d7` se rechaza.
- [ ] Tirada `private` solo llega al emisor.
- [ ] Tirada `gm` llega al emisor y al máster.
- [ ] Espectador no puede tirar `private`/`gm`.
- [ ] Se persiste antes de difundir.

### Presencia

- [ ] Dos pestañas del mismo usuario → `sessions: 2`.
- [ ] Cerrar una pestaña no emite `PRESENCE_LEFT`.
- [ ] Cerrar la última sí lo emite.
- [ ] `PRESENCE_STATE` solo llega a la sesión que se suscribe.

### Errores y límites

- [ ] Error de aplicación va a `/user/queue/errors` con `requestId`.
- [ ] Violación de suscripción cierra la conexión.
- [ ] `RATE_LIMITED` incluye `retryAfterMs`.
- [ ] El cliente respeta `retryAfterMs`.

---

## 17. Anexo: tipos TypeScript de referencia

> Los ejemplos de este documento pueden omitir campos por brevedad. Los tipos de este anexo son la referencia completa; si un ejemplo y un tipo discrepan, manda el tipo.

```ts
export type Role = 'master' | 'player' | 'spectator';
export type RollVisibility = 'public' | 'private' | 'gm';

export interface BaseEvent {
  protocolVersion: 1;
  eventId: string;
  type: string;
  gameId: string;
  sceneId?: string | null;
  by: string;
  version?: number;
  /** Contador por partida; ausente en eventos de user queue. */
  seq?: number;
  /** Solo en SCENE_ACTIVATED, INITIATIVE_*, ACTOR_UPDATED. */
  audience?: 'public' | 'dm';
  ts: string;
}

export interface TokenDTO {
  id: string;
  sceneId: string;
  actorId: string | null;
  name: string;
  imageKey: string | null;
  x: number;
  y: number;
  width: number;
  height: number;
  rotation: number;
  color: string | null;
  visible: boolean;
  locked: boolean;
  zIndex: number;
  version: number;
  layer: string;
  ownerId: string | null;
  updatedAt: string;
}

export interface ActorSummaryDTO {
  id: string;
  type: 'pc' | 'npc' | 'monster';
  name: string;
  imageKey: string | null;
  hp: { current: number; max: number; temp: number } | null;
  ac: number | null;
  version: number;
  updatedAt: string;
}

export interface InitiativeEntryDTO {
  id: string;
  actorId: string | null;
  tokenId: string | null;
  name: string;
  value: number;
  orderIndex: number;
}

export interface RollDTO {
  rollId: string;
  userId: string;
  userName: string;
  actorId: string | null;
  expression: string;
  result: {
    terms: Array<{ sides: number; values: number[] }>;
    modifier: number;
    total: number;
  };
  visibility: RollVisibility;
  requestId: string;
  createdAt: string;
}

export type ServerEvent =
  | (BaseEvent & { type: 'TOKEN_MOVED'; tokenId: string; x: number; y: number; rotation: number; version: number })
  | (BaseEvent & { type: 'TOKEN_MOVE_END'; tokenId: string; x: number; y: number; rotation: number; version: number })
  | (BaseEvent & { type: 'TOKEN_CREATED'; token: TokenDTO })
  | (BaseEvent & { type: 'TOKEN_UPDATED'; token: TokenDTO })
  | (BaseEvent & { type: 'TOKEN_DELETED'; tokenId: string })
  | (BaseEvent & { type: 'SCENE_ACTIVATED'; scene: SceneDTO; tokens: TokenDTO[]; initiative: InitiativeStateDTO })
  | (BaseEvent & { type: 'SCENES_CHANGED'; scenes: SceneDTO[]; activeSceneId: string | null })
  | (BaseEvent & { type: 'INITIATIVE_UPDATED'; round: number | null; turnId: string | null; turnHidden: boolean; entries: InitiativeEntryDTO[] })
  | (BaseEvent & { type: 'INITIATIVE_TURN_CHANGED'; round: number | null; turnId: string | null; turnHidden: boolean; orderIndex: number | null })
  | (BaseEvent & { type: 'DICE_ROLLED'; roll: RollDTO })
  | (BaseEvent & { type: 'ACTOR_UPDATED'; actorId: string; version: number; summary: ActorSummaryDTO; full?: unknown })
  | (BaseEvent & { type: 'ACTOR_DELETED'; actorId: string })
  | (BaseEvent & { type: 'GAME_UPDATED'; name: string; settings: Record<string, unknown> })
  | (BaseEvent & { type: 'PRESENCE_STATE'; members: PresenceMemberDTO[] })
  | (BaseEvent & { type: 'PRESENCE_JOINED'; member: PresenceMemberDTO })
  | (BaseEvent & { type: 'PRESENCE_LEFT'; userId: string; sessions: number })
  | (BaseEvent & { type: 'MEMBER_UPDATED'; member: PresenceMemberDTO })
  | (BaseEvent & { type: 'MEMBER_REMOVED'; userId: string; reason: 'KICKED' | 'GAME_DELETED' | 'LEFT' })
  | ErrorEvent;

export interface SceneDTO {
  id: string;
  name: string;
  mapKey: string | null;
  width: number;
  height: number;
  gridSize: number;
  gridType: 'square' | 'hex' | 'none';
  gridConfig: Record<string, unknown>;
  config: Record<string, unknown>;
  sortOrder: number;
}

export interface InitiativeStateDTO {
  round: number | null;
  turnId: string | null;
  turnHidden: boolean;
  entries: InitiativeEntryDTO[];
}

export interface PresenceMemberDTO {
  userId: string;
  displayName: string;
  role: Role;
  sessions: number;
  since: string;
}

export interface Snapshot {
  serverBootId: string;
  snapshotAt: string;
  lastSeq: number;
  game: { id: string; name: string; role: Role; settings: Record<string, unknown> };
  members: PresenceMemberDTO[];
  scenes: SceneDTO[];
  activeSceneId: string | null;
  scene: SceneDTO | null;
  tokens: TokenDTO[];
  actors: ActorSummaryDTO[];
  actorsFull: ActorFullDTO[];
  initiative: InitiativeStateDTO;
  presence: PresenceMemberDTO[];
}

export interface ActorFullDTO extends ActorSummaryDTO {
  ownerId: string | null;
  dataSchemaVersion: number;
  data: Record<string, unknown>;
  createdAt: string;
}

export interface ErrorEvent {
  protocolVersion: 1;
  eventId: string;
  type: 'ERROR';
  code: string;
  message: string;
  requestId?: string;
  correlationId: string;
  retryable: boolean;
  retryAfterMs?: number | null;
  ts: string;
}
```

---

## 18. Registro de cambios

| Versión | Fecha | Cambio |
|---|---|---|
| `1` | 2026-12-05 | Versión inicial congelada para el MVP |
| `1` (rev. 2) | 2026-12-05 | Cambios aditivos, sin subir `protocolVersion`: `seq` por partida y corte del snapshot por `lastSeq` en lugar de `ts`; `audience` y regla del máster para eventos duales; `actors` y `actorsFull` en el snapshot |

