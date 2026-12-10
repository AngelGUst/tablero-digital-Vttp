# Matriz de permisos — VTT V2

**Versión:** `1`
**Estado:** congelada para el MVP (Fase 1.5)
**Ámbito:** autorización de REST, STOMP, snapshot y filtrado de datos
**Documentos relacionados:** `PLAN-V2.md` §6–§8, `docs/contracts.md`

> Este documento es normativo. Cualquier endpoint o evento nuevo DEBE declarar aquí sus permisos antes de implementarse. Si el código y esta matriz discrepan, la matriz manda hasta que se apruebe un cambio.
>
> **Fases:** "fase N" se refiere siempre a las fases de **ejecución** del roadmap (`PLAN-V2.md` §12), no a las fases de producto de §2.

---

## 1. Roles y principios

### 1.1. Roles

| Rol | Descripción |
|---|---|
| `master` | Máster de la partida. Control total sobre escena, tokens, fichas, iniciativa e invitaciones. |
| `player` | Jugador. Controla sus propios personajes y tokens; puede tirar dados públicos y privados. |
| `spectator` | Observador. Solo lectura y dados públicos. |

- Una partida tiene **exactamente un máster** en el MVP: el creador. La transferencia de máster queda para fase 5.
- El máster también es miembro (`members.role = 'master'`).
- No hay co-máster ni roles personalizados en el MVP.
- Toda petición, REST o WS, exige autenticación y membresía salvo registro/login.

### 1.2. Principios

1. **Deny by default.** Lo que no está permitido explícitamente, se deniega.
2. **El servidor decide.** El cliente puede ocultar botones, pero nunca es la autoridad.
3. **Mínimo privilegio.** El jugador solo ve y edita lo que necesita para jugar.
4. **Máster con override, salvo dados privados.** El máster puede editar cualquier ficha, mover cualquier token y ver tokens ocultos; **no** puede leer tiradas `private` de los jugadores.
5. **No enumeración.** Un no miembro recibe `404`, no `403`, para no revelar que la partida existe.
6. **Filtrado en origen.** Los datos que un rol no puede ver no se envían; no se ocultan en el cliente.
7. **Cambios de permisos fuerzan reconexión.** Si cambia el rol o la membresía, se cierran las sesiones afectadas.

---

## 2. Definiciones

| Término | Definición |
|---|---|
| **Miembro** | Fila en `members` con `(game_id, user_id)` único. |
| **Máster** | Miembro con `role = 'master'`; coincide con `games.master_id`. |
| **Propietario de ficha** | `actors.owner_id`. |
| **Propietario de token** | `tokens.owner_id`, o si es `null`, el `owner_id` del `actor_id` asociado. Si ambos son `null`, no hay propietario jugador. |
| **Token propio** | Token cuyo propietario es el usuario. |
| **PC propio** | `actors.type = 'pc'` y `owner_id = userId`. |
| **Token visible** | `tokens.visible = true`. Los invisibles solo los ve el máster. |
| **Token bloqueado** | `tokens.locked = true`. Solo el máster lo mueve. |
| **Escena activa** | `games.active_scene_id`. Solo se juega en ella en el MVP. |
| **Resumen de ficha** | Campos públicos definidos en §4.2. |
| **Ficha completa** | Resumen + `data` (atributos, conjuros, inventario, notas) + `ownerId` + metadatos. |
| **URL de asset** | `https://files.dominio/{object_key}` con clave UUID no adivinable. |

### 2.1. Reglas de propiedad

- Un `pc` DEBE tener `owner_id` y el propietario DEBE ser miembro con rol `player` o `master`.
- Un `npc` o `monster` PUEDE no tener propietario; lo normal es que sea del máster.
- Un `spectator` NO DEBE poseer fichas ni tokens.
- Un jugador solo puede crear PCs propios; no puede asignar la propiedad a otro usuario.
- El máster PUEDE reasignar la propiedad de una ficha a cualquier miembro con rol `player` o `master` (vía `PATCH /actors/{id}`).
- Si un miembro es expulsado o abandona la partida, sus fichas y tokens pasan a `owner_id = null`; el máster puede reasignarlos. No se borran.
- Un token PUEDE tener `owner_id` propio distinto del `actor.owner_id`; el permiso de movimiento se calcula como la unión de ambos.
- El máster puede mover cualquier token, incluso bloqueado.
- `locked = true` no impide al máster editar el token; solo impide que el jugador lo mueva.

---

## 3. Matriz general

Columnas:

- **Máster**: rol `master`.
- **Propietario**: jugador dueño del recurso.
- **Jugador**: jugador que no es dueño del recurso.
- **Espectador**: rol `spectator`.

### 3.1. Partida y miembros

| Acción | Máster | Propietario | Jugador | Espectador |
|---|---|---|---|---|
| Ver nombre, settings y miembros | ✅ | ✅ | ✅ | ✅ |
| Ver código de invitación | ✅ | ✅ | ✅ | ✅ |
| Crear partida | ✅ | — | ✅ | ✅ |
| Editar nombre/settings | ✅ | ❌ | ❌ | ❌ |
| Borrar partida | ✅ | ❌ | ❌ | ❌ |
| Rotar código de invitación | ✅ | ❌ | ❌ | ❌ |
| Expulsar miembro | ✅ | ❌ | ❌ | ❌ |
| Abandonar partida | ❌ (debe borrar o transferir) | ✅ | ✅ | ✅ |
| Cambiar rol de miembro | ✅ | ❌ | ❌ | ❌ |
| Ver email de otros | ❌ | ❌ | ❌ | ❌ |
| Ver `userId` y `displayName` | ✅ | ✅ | ✅ | ✅ |

- Endpoints: abandonar = `DELETE /games/{id}/members/me`; expulsar = `DELETE /games/{id}/members/{userId}`; cambiar rol = `PATCH /games/{id}/members/{userId}` (fase 5). El máster recibe `409` al intentar abandonar o expulsarse.
- El código de invitación es visible para todos los miembros; solo el máster lo rota.
- Unirse con código crea un miembro con rol `player` por defecto; el cliente puede pedir `spectator` explícitamente.
- El máster no puede expulsarse a sí mismo ni abandonar sin borrar o transferir la partida (transferencia en fase 5).
- `DELETE /me` (fase 5) exige resolver antes las partidas donde el usuario es máster.

### 3.2. Escenas

| Acción | Máster | Propietario | Jugador | Espectador |
|---|---|---|---|---|
| Listar y ver escenas | ✅ | ✅ | ✅ | ✅ |
| Crear escena | ✅ | ❌ | ❌ | ❌ |
| Editar escena (nombre, grid, mapa) | ✅ | ❌ | ❌ | ❌ |
| Borrar escena | ✅ | ❌ | ❌ | ❌ |
| Reordenar escenas | ✅ | ❌ | ❌ | ❌ |
| Activar escena | ✅ | ❌ | ❌ | ❌ |
| Cambiar la niebla (`PATCH /scenes/{id}/fog`) | ✅ | ❌ | ❌ | ❌ |
| Subir mapa | ✅ | ❌ | ❌ | ❌ |

- Todas las escenas son visibles para todos los miembros en el MVP. No hay escenas ocultas.
- Borrar la escena activa exige activar otra o dejar `active_scene_id = null`; el servidor difunde el cambio.

### 3.3. Tokens

| Acción | Máster | Propietario | Jugador | Espectador |
|---|---|---|---|---|
| Ver tokens visibles | ✅ | ✅ | ✅ | ✅ |
| Ver tokens ocultos | ✅ | ❌ | ❌ | ❌ |
| Crear token | ✅ | ❌ | ❌ | ❌ |
| Borrar token (si su ficha es una copia hecha al duplicar y ya no la usa ningún token, se borra también, con `ACTOR_DELETED`) | ✅ | ❌ | ❌ | ❌ |
| Duplicar token (y su ficha de PNJ/monstruo) | ✅ | ❌ | ❌ | ❌ |
| Mover token propio | ✅ | ✅ (si no está bloqueado) | ❌ | ❌ |
| Mover token ajeno | ✅ | ❌ | ❌ | ❌ |
| Mover token bloqueado | ✅ | ❌ | ❌ | ❌ |
| Editar nombre, imagen, color, tamaño, condiciones | ✅ | ❌ | ❌ | ❌ |
| Cambiar `visible` | ✅ | ❌ | ❌ | ❌ |
| Cambiar `locked` | ✅ | ❌ | ❌ | ❌ |
| Cambiar `zIndex` | ✅ | ❌ | ❌ | ❌ |
| Asignar propietario | ✅ | ❌ | ❌ | ❌ |
| Ver token en escena inactiva | ✅ | ❌ | ❌ | ❌ |

- El movimiento fino va por WS; las ediciones estructurales por REST.
- Un jugador puede mover su token aunque su ficha esté siendo editada por el máster.
- Si el token está oculto, el propietario jugador **no** lo ve ni lo mueve (solo el máster).
- `visible = false` significa "oculto a jugadores y espectadores"; no significa "no renderizado para el máster".
- Crear tokens con `visible = false` es una herramienta de preparación del máster.
- Un jugador/espectador solo puede consultar tokens de la escena activa; `GET /scenes/{id}/tokens` de una escena inactiva devuelve `404` para esos roles. El máster puede consultar cualquiera.

### 3.4. Fichas (actores)

| Acción | Máster | Propietario | Jugador | Espectador |
|---|---|---|---|---|
| Listar resúmenes | ✅ | ✅ | ✅ | ✅ |
| Ver ficha completa propia | ✅ | ✅ | — | ❌ |
| Ver ficha completa ajena | ✅ | — | ❌ | ❌ |
| Ver stat block de monstruo | ✅ | ❌ | ❌ | ❌ |
| Crear PC propia | ✅ | ✅ | ✅ | ❌ |
| Crear NPC/monstruo | ✅ | ❌ | ❌ | ❌ |
| Editar PC propia | ✅ | ✅ | — | ❌ |
| Editar ficha ajena | ✅ | — | ❌ | ❌ |
| Borrar PC propia | ✅ | ✅ | — | ❌ |
| Borrar ficha ajena | ✅ | — | ❌ | ❌ |
| Reasignar propietario | ✅ | ❌ | ❌ | ❌ |
| Ver notas de otra ficha | ✅ | — | ❌ | ❌ |
| Ver conjuros/inventario ajenos | ✅ | — | ❌ | ❌ |
| Ver HP/CA de PCs del grupo | ✅ | ✅ | ✅ | ✅ |
| Ver HP de monstruos/NPCs | ✅ | ❌ | Según `settings.showMonsterHp` | Según `settings.showMonsterHp` |
| Daño/curación/temporales y salvación contra muerte | ✅ | ✅ (su PJ) | ❌ | ❌ |

- El jugador puede crear más de un PC; todos quedan a su nombre.
- El máster puede crear fichas de cualquier tipo y asignarlas a un jugador.
- Un jugador no puede cambiar `owner_id`; el servidor lo fuerza a él mismo al crear un PC.
- El máster puede editar cualquier ficha, incluidas las de los jugadores.
- Los monstruos no exponen `data` a los jugadores; solo resumen y, opcionalmente, HP.

### 3.5. Iniciativa

| Acción | Máster | Propietario | Jugador | Espectador |
|---|---|---|---|---|
| Ver iniciativa | ✅ | ✅ | ✅ | ✅ |
| Añadir entrada | ✅ | ❌ | ❌ | ❌ |
| Editar entrada | ✅ | ❌ | ❌ | ❌ |
| Borrar entrada | ✅ | ❌ | ❌ | ❌ |
| Reordenar | ✅ | ❌ | ❌ | ❌ |
| Avanzar turno | ✅ | ❌ | ❌ | ❌ |
| Cambiar ronda | ✅ | ❌ | ❌ | ❌ |
| Terminar combate | ✅ | ❌ | ❌ | ❌ |
| Iniciar combate (`/combat/start`) | ✅ | ❌ | ❌ | ❌ |
| Tirar una iniciativa pendiente | ✅ | ✅ (la suya: `rollerId`) | ❌ | ❌ |
| Tirar por los que faltan | ✅ | ❌ | ❌ | ❌ |

- Al iniciar el combate, cada entrada de un PJ (o de un token sin ficha) cuyo dueño es jugador queda pendiente con `rollerId` = ese jugador; el resto la tira el servidor al momento.
- Las entradas cuyo token es oculto se filtran del payload público.
- Si el turno actual es de un token oculto, el público recibe `turnId = null` y `turnHidden = true`.
- El máster puede añadir entradas sin token (nombre libre) para enemigos no representados.

### 3.6. Dados

| Acción | Máster | Propietario | Jugador | Espectador |
|---|---|---|---|---|
| Tirar dados públicos | ✅ | ✅ | ✅ | ✅ |
| Tirar dados privados | ✅ | ✅ | ✅ | ❌ |
| Tirar dados `gm` | ✅ | ✅ | ✅ | ❌ |
| Ver tiradas públicas | ✅ | ✅ | ✅ | ✅ |
| Ver tirada privada propia | ✅ | ✅ | ✅ | — |
| Ver tirada privada ajena | ❌ | — | ❌ | ❌ |
| Ver tirada `gm` | ✅ (si es el máster) | ✅ (si es el emisor) | — | ❌ |
| Borrar tiradas | ❌ | ❌ | ❌ | ❌ |

- `private`: solo el emisor.
- `gm`: emisor + máster.
- El máster **no** ve las tiradas `private` de los jugadores.
- Las tiradas son inmutables; no hay borrado en el MVP.
- El servidor tira y persiste; el cliente nunca aporta el resultado.
- En esta tabla, para dados, la columna **Propietario** significa **emisor** de la tirada.

### 3.7. Archivos y assets

| Acción | Máster | Propietario | Jugador | Espectador |
|---|---|---|---|---|
| Subir mapa | ✅ | ❌ | ❌ | ❌ |
| Subir imagen de token/NPC | ✅ | ❌ | ❌ | ❌ |
| Subir avatar propio | ✅ | ✅ | ✅ | ✅ |
| Borrar asset no usado | ✅ | ✅ (si es su avatar) | ✅ (si es su avatar) | ❌ |
| Ver asset público por URL | ✅ | ✅ | ✅ | ✅ |
| Subir attachment de chat | Fase 6 | — | — | — |

- Los assets de juego (`kind = map|token`) solo los sube el máster.
- El avatar solo lo sube y borra su dueño (o el máster).
- Borrar un asset referenciado por una escena, token o ficha devuelve `409`.
- Las URLs son públicas pero no adivinables; no se indexan ni se listan.

### 3.7.1. Bestiario

El bestiario es de cada **usuario**, no de la partida: nadie más lo ve, ni siquiera en partidas compartidas.

| Acción | Dueño del bestiario | Cualquier otro |
|---|---|---|
| Ver, crear, editar y borrar sus criaturas | ✅ | ❌ (`404`, como si no existiera) |
| Sacar criaturas a una partida | ✅ si es **máster** de esa partida (`403` si no) | ❌ (`404`) |

- Cada ejemplar sacado es una ficha de monstruo nueva de la partida (copia, `token_copy`) con su token. Desde ahí siguen las reglas de §3.3 y §3.4: los jugadores no ven su ficha completa.
- Borrar una criatura del bestiario no toca los ejemplares ya puestos en partidas.

### 3.8. Presencia y WebSocket

| Acción | Máster | Propietario | Jugador | Espectador |
|---|---|---|---|---|
| Ver presencia | ✅ | ✅ | ✅ | ✅ |
| Suscribirse a topics públicos | ✅ | ✅ | ✅ | ✅ |
| Suscribirse a `/dm` | ✅ | ❌ | ❌ | ❌ |
| Enviar `tokens.move` | ✅ | ✅ (token propio, no bloqueado) | ❌ | ❌ |
| Enviar `tokens.moveEnd` | ✅ | ✅ (token propio, no bloqueado) | ❌ | ❌ |
| Enviar `dice.roll` público | ✅ | ✅ | ✅ | ✅ |
| Enviar `dice.roll` privado/gm | ✅ | ✅ | ✅ | ❌ |
| Enviar `pointer.ping` / `pointer.ruler` (escena activa) | ✅ | ✅ | ✅ | ❌ |
| Recibir pings y reglas ajenas (`pointers`) | ✅ | ✅ | ✅ | ✅ |
| Pedir snapshot | ✅ | ✅ | ✅ | ✅ |
| Recibir tokens ocultos en snapshot | ✅ | ❌ | ❌ | ❌ |

### 3.9. Snapshot

| Dato | Máster | Jugador | Espectador |
|---|---|---|---|
| Partida, settings, miembros | ✅ | ✅ | ✅ |
| Escenas y escena activa | ✅ | ✅ | ✅ |
| Tokens visibles | ✅ | ✅ | ✅ |
| Tokens ocultos | ✅ | ❌ | ❌ |
| Iniciativa visible | ✅ | ✅ | ✅ |
| Iniciativa oculta | ✅ | ❌ | ❌ |
| Fichas: resumen | ✅ | ✅ | ✅ |
| Fichas: completas | ✅ | Solo propias | ❌ |
| Tiradas públicas | ✅ | ✅ | ✅ |
| Tiradas privadas propias | ✅ | ✅ | — |
| Tiradas `gm` | ✅ | Solo si es emisor | ❌ |
| Presencia | ✅ | ✅ | ✅ |

---

## 4. Visibilidad por campo

### 4.1. Token

| Campo | Público | Oculto |
|---|---|---|
| `id`, `sceneId`, `name`, `imageKey` | ✅ | Solo máster |
| `x`, `y`, `width`, `height`, `rotation` | ✅ | Solo máster |
| `color`, `zIndex`, `layer` | ✅ | Solo máster |
| `visible`, `locked` | ✅ | Solo máster |
| `actorId` | ✅ | Solo máster |
| `ownerId` | ✅ | Solo máster |
| `version`, `updatedAt` | ✅ | Solo máster |

No se envían tokens ocultos "con un flag": simplemente no existen para el jugador. Así no se filtra ni su posición ni su existencia.

### 4.2. Ficha

| Campo | Máster | Dueño | Otro jugador | Espectador |
|---|---|---|---|---|
| `id`, `type`, `name`, `imageKey` | ✅ | ✅ | ✅ | ✅ |
| `hp.current/max/temp` (PC) | ✅ | ✅ | ✅ | ✅ |
| `ac` (PC) | ✅ | ✅ | ✅ | ✅ |
| `hp` (NPC/monstruo) | ✅ | — | Según `showMonsterHp` | Según `showMonsterHp` |
| `ac` (NPC/monstruo) | ✅ | — | ❌ | ❌ |
| `data.level/class/race` | ✅ | ✅ | ❌ | ❌ |
| `data.abilities`, `saves`, `skills` | ✅ | ✅ | ❌ | ❌ |
| `data.spells`, `inventory` | ✅ | ✅ | ❌ | ❌ |
| `data.notes` | ✅ | ✅ | ❌ | ❌ |
| `ownerId`, `dataSchemaVersion`, `createdAt` | ✅ | ✅ | ❌ | ❌ |
| `version`, `updatedAt` | ✅ | ✅ | ✅ | ✅ |

- El resumen de otros PCs incluye HP y CA para la cohesión del grupo; el resto de la ficha es privado.
- El resumen de NPC/monstruo incluye nombre e imagen; HP solo si `settings.showMonsterHp = true`; CA nunca.
- `settings.showMonsterHp` por defecto es `true`; el máster puede desactivarlo.
- Las notas nunca se envían a otros jugadores.

### 4.3. Partida y miembros

| Campo | Visibilidad |
|---|---|
| `name`, `settings`, `system` | Todos los miembros |
| `invite_code` | Todos los miembros |
| `master_id` | Todos los miembros |
| `email` | Solo el propio usuario vía `/me` |
| `username` | Todos los miembros (display) |
| `avatar_key` | Todos los miembros |
| `last_seen_at` | Solo el propio usuario |
| Sesiones/presencia | Todos los miembros |

No hay settings secretos en el MVP. Si en el futuro hay DCs o notas del máster, se añade `settings.dm` con filtrado propio.

### 4.4. Dados

| Campo | Público | Emisor | Máster |
|---|---|---|---|
| Tirada `public` | ✅ | ✅ | ✅ |
| Tirada `private` | ❌ | ✅ | ❌ |
| Tirada `gm` | ❌ | ✅ | ✅ |
| `result` completo | Según visibilidad | ✅ | Según visibilidad |

La base de datos conserva todas las tiradas; la API filtra por visibilidad y usuario.

### 4.5. Niebla de guerra (excepción a la regla de oro)

La niebla es una **máscara visual**: todos los miembros reciben el mapa completo y la lista de casillas reveladas, y el cliente tapa el resto. Un jugador con las herramientas del navegador podría ver lo que hay debajo. Es una excepción consciente a §5.1 (decisión del 2026-12-09, `docs/plan-mejoras.md`):

- Lo que de verdad debe ser secreto —enemigos, trampas como tokens— se oculta con `visible: false`, que sí se filtra en el servidor.
- El mapa no se recorta en el servidor. Si algún día hace falta, se cambiaría a imágenes por zona y sería otro contrato.

---

## 5. Filtrado en servidor

### 5.1. Regla de oro

Los datos que un rol no puede ver **no se serializan**. No se envía un token oculto con `visible: false` para que el cliente lo oculte. No se envía `data` de un monstruo para que la UI no lo muestre.

### 5.2. DTOs separados

Para evitar fugas accidentales, usar tipos distintos por audiencia:

```java
record TokenPublicDto(...) {}
record TokenDmDto(...) {}
record ActorSummaryDto(...) {}
record ActorFullDto(...) {}
record InitiativePublicDto(...) {}
record InitiativeDmDto(...) {}
```

- `TokenDmDto` solo se construye para el canal `/dm` y para el snapshot del máster.
- `ActorFullDto` solo para el propietario y el máster.
- Un mapper no debe decidir permisos; recibe el rol ya resuelto y devuelve el DTO correcto.
- Evitar `@JsonView` como única defensa: es fácil olvidar una anotación. Los DTOs separados son verificables por el compilador.

### 5.3. Consultas de referencia

Tokens para jugador/espectador:

```sql
SELECT id, scene_id, actor_id, name, image_key, x, y, width, height,
       rotation, color, visible, locked, z_index, version, layer, owner_id, updated_at
FROM vtt.tokens
WHERE scene_id = :sceneId
  AND visible = true;
```

Para jugador/espectador, `:sceneId` DEBE ser la escena activa; si no, `404`. El máster puede consultar cualquier escena.

Tokens para máster: sin filtro `visible`.

Iniciativa pública:

```sql
SELECT i.id, i.actor_id, i.token_id, i.name, i.value, i.order_index
FROM vtt.initiative i
LEFT JOIN vtt.tokens t ON t.id = i.token_id
WHERE i.game_id = :gameId
  AND (i.token_id IS NULL OR t.visible = true)
ORDER BY i.order_index;
```

Turno actual:

- Si `games.initiative_turn_id` apunta a una entrada cuyo token es oculto, el payload público lleva `turnId = null` y `turnHidden = true`.
- El payload dm lleva el `turnId` real.

Dados:

```sql
SELECT *
FROM vtt.dice_rolls
WHERE game_id = :gameId
  AND (
    visibility = 'public'
    OR (visibility = 'private' AND user_id = :userId)
    OR (visibility = 'gm' AND (:isMaster OR user_id = :userId))
  )
ORDER BY created_at DESC
LIMIT :limit;
```

Fichas:

- Resumen: proyección de `id, type, name, image_key, hp, ac, version, updated_at`; `hp`/`ac` se anulan según §4.2.
- Completa: solo si `userId == actor.owner_id || role == master`.
- Monstruos: `data` solo máster.

### 5.4. Snapshot

El snapshot aplica exactamente las mismas reglas que los eventos:

- Tokens: `visible = true` para jugador/espectador; todos para máster.
- Fichas: `actors` (resúmenes) para todos; `actorsFull` solo las PCs propias para un jugador, todas para el máster y vacío para un espectador.
- Iniciativa: filtrada por token oculto; `turnHidden` cuando aplica.
- Dados: no se incluyen en el snapshot; el cliente pide `GET /games/{id}/dice?limit=50`.
- Presencia y miembros: completos para todos los miembros.
- `game.role` permite al cliente renderizar sin adivinar.

### 5.5. Historial de dados

`GET /api/v1/games/{id}/dice?limit=50` (máximo 200) devuelve las tiradas visibles para el usuario según §5.3. No se pagina más allá de 200 en el MVP. El cliente las muestra en el log al cargar el tablero.

---

## 6. Puntos de enforcement

### 6.1. REST

Cadena obligatoria:

1. Filtro JWT → `userId`.
2. `GameAccessService.requireMember(gameId, userId)` → `Role`.
3. Comprobación específica:
   - `requireMaster(role)`.
   - `requireOwnerOrMaster(actor, userId, role)`.
   - `requireTokenControl(token, actor, userId, role)`.
4. Consulta acotada por `gameId` (nunca buscar por ID global sin comprobar pertenencia).
5. Mapper de DTO según rol.
6. Respuesta.

Reglas:

- No confiar en `gameId` del body si la ruta ya lo lleva; validar que coinciden.
- No devolver `403` a un no miembro: devolver `404`.
- Un miembro sin rol suficiente sí recibe `403`.
- Los listados se filtran en SQL/servicio, no en el controlador.
- Las operaciones de escritura validan pertenencia **antes** de mutar.

### 6.2. WebSocket

1. `CONNECT` → autenticación.
2. `SUBSCRIBE` → membresía y `/dm` solo máster.
3. `SEND` → membresía, permiso, rate limit y expiración.
4. Difusión → canal correcto según visibilidad.
5. Snapshot → filtros de §5.

Reglas:

- Un jugador suscrito a `/dm` es un error de autorización: `ERROR` y cierre.
- Un `SEND` no autorizado devuelve `ERROR` a `/user/queue/errors`; no cierra la conexión salvo que la sesión ya no sea válida.
- El servidor no confía en `sceneId`/`tokenId` del cliente sin comprobar que pertenecen a `gameId`.

### 6.3. Base de datos

- FKs y `ON DELETE` para integridad, no para autorización.
- `CHECK` para enums (`role`, `type`, `visibility`, `grid_type`).
- `UNIQUE (game_id, user_id)` en miembros.
- `UNIQUE` en `invite_code`.
- Versiones para concurrencia optimista.
- No hay Row-Level Security en el MVP; se evalúa como defensa en profundidad en fase 5.

### 6.4. Cliente

- Ocultar botones no es seguridad.
- El cliente puede asumir que el servidor filtró, pero DEBE manejar `403`, `404` y `ERROR` sin romperse.
- Si el cliente recibe un dato que no esperaba, lo ignora y registra; no lo muestra.

### 6.5. Caché de permisos

- `(userId, gameId) → role` con TTL 60 s.
- Invalidar al expulsar, cambiar rol, borrar partida o transferir propiedad.
- Un cambio de rol cierra las sesiones WS afectadas para evitar ventanas de permisos viejos.

---

## 7. Invariantes

El servidor DEBE garantizar:

| # | Invariante | Dónde se aplica |
|---|---|---|
| 1 | Exactamente un `master` por partida, igual a `games.master_id` | Servicio de creación/miembros |
| 2 | El máster es miembro de la partida | Creación y transferencia |
| 3 | Toda escena, token, actor, entrada de iniciativa y tirada pertenece a la partida indicada | Servicios y consultas |
| 4 | Un token pertenece a una escena de la misma partida | Servicio de tokens |
| 5 | Si un token tiene actor, el actor pertenece a la misma partida | Servicio de tokens |
| 6 | Una entrada de iniciativa con actor/token usa recursos de la misma partida | Servicio de iniciativa |
| 7 | Una tirada con actor usa un actor de la misma partida | Servicio de dados |
| 8 | Todo `pc` tiene propietario miembro con rol `player` o `master` | Servicio de actores |
| 9 | Un `spectator` no posee fichas ni tokens | Servicios |
| 10 | Un token oculto solo se envía al máster | DTOs y canales |
| 11 | Un token bloqueado solo lo mueve el máster | Servicio de movimiento |
| 12 | La escena activa pertenece a la partida o es `null` | Servicio de escenas |
| 13 | Borrar la escena activa deja `active_scene_id = null` o activa otra | Servicio de escenas |
| 14 | El máster no puede ser expulsado ni abandonar sin borrar/transferir | Servicio de miembros |
| 15 | `invite_code` es único; si expira, no se puede unir | Servicio de partidas |
| 16 | Un asset solo se usa en la partida a la que pertenece (o es avatar global) | Servicio de archivos |
| 17 | `tokens.version` incrementa en cada mutación (movimiento o estructural) | Servicio de tokens |
| 18 | `actors.version` incrementa en cada edición | Servicio de actores |
| 19 | Las tiradas son inmutables | Servicio de dados |
| 20 | La activación de escena se persiste antes de difundir | Servicio de escenas |
| 21 | Al salir/expulsar un miembro, sus fichas y tokens quedan `owner_id = null` | Servicio de miembros |
| 22 | Transiciones de visibilidad de token emiten los eventos de §7.6 del contrato | Servicio de tokens |
| 23 | Un cambio de rol invalida caché y sesiones WS | Servicio de miembros |
| 24 | Un no miembro recibe `404`, no `403` | Filtros REST |

---

## 8. Casos límite

| Escenario | Comportamiento |
|---|---|
| Cambio de rol con sesión abierta | Invalidar caché, `MEMBER_UPDATED`, cerrar sesiones de esa partida; el cliente reconecta y recibe snapshot nuevo |
| Expulsión | `MEMBER_REMOVED` con `KICKED`, cerrar sesiones, presencia a 0 |
| Partida borrada | `MEMBER_REMOVED` con `GAME_DELETED`, cerrar sesiones; assets huérfanos se limpian por job |
| Jugador abandona | `MEMBER_REMOVED` con `LEFT`; `actors.owner_id` y `tokens.owner_id` a `null`; no se borran |
| Máster intenta abandonar | `409`; debe borrar la partida o transferir (fase 5) |
| Ficha borrada | Tokens con `actor_id = null`; iniciativa con `actor_id = null`; `ACTOR_DELETED` y `TOKEN_UPDATED` si aplica |
| Token borrado mientras se arrastra | El cliente cancela el drag al recibir `TOKEN_DELETED`; el servidor ignora movimientos posteriores |
| Escena activa borrada | Activar la siguiente por `sort_order` o `active_scene_id = null`; `SCENES_CHANGED` y `SCENE_ACTIVATED`/estado vacío |
| Token oculto en iniciativa | Filtrado del payload público; `turnHidden` si es el turno actual |
| Token oculto movido | Solo `/dm` recibe `TOKEN_MOVED`/`MOVE_END` |
| Dos pestañas del mismo jugador editan ficha | `version` + `409 STALE_VERSION`; la segunda debe recargar |
| Máster y jugador mueven el mismo token | Last-write-wins por `version`; el servidor acepta ambos si tienen permiso |
| Espectador intenta dados privados/gm | `403`/`FORBIDDEN` |
| Invitación expirada | `409 INVITE_EXPIRED`; el máster rota el código |
| Fuerza bruta de invitación | Rate limit por usuario/IP; código de 12 caracteres |
| Asset de otra partida referenciado | `422`/`FORBIDDEN`; validar `game_id` del asset |
| Asset referenciado se intenta borrar | `409 ASSET_IN_USE` |
| Imagen de token de otra partida | Rechazo; la imagen debe ser asset de la partida o avatar del propietario |
| Propietario de ficha no es miembro | `422`; el máster debe asignar a un miembro |
| `sceneId` de token no coincide con la ruta | `422`/`INVALID_PAYLOAD` |
| Token de escena inactiva | `409 SCENE_NOT_ACTIVE` |
| Sesión WS expirada | `TOKEN_EXPIRED`, cierre; el cliente refresca y reconecta |
| Máster edita ficha de jugador durante la partida | Permitido; el jugador recibe el cambio y un `409` si tenía una edición en curso |
| Jugador intenta asignar `owner_id` | Se ignora/fuerza a sí mismo al crear; `403` al editar |
| Jugador intenta crear monstruo/NPC | `403` |
| Jugador intenta suscribirse a `/dm` | `ERROR FORBIDDEN` y cierre |
| Jugador intenta mover token oculto | `404 TOKEN_NOT_FOUND` (no revelar existencia) |
| No miembro pide snapshot | `404` |
| No miembro pide dados | `404` |

---

## 9. Errores

### 9.1. REST

| Situación | Código |
|---|---|
| Sin token o inválido | `401 UNAUTHENTICATED` |
| Token expirado | `401 TOKEN_EXPIRED` |
| Miembro sin rol suficiente | `403 FORBIDDEN` / `NOT_MASTER` / `NOT_OWNER` |
| No miembro o recurso inexistente | `404 NOT_FOUND` |
| Conflicto de versión | `409 STALE_VERSION` |
| Invitación inválida/expirada | `409 INVITE_INVALID` / `INVITE_EXPIRED` |
| Asset en uso | `409 ASSET_IN_USE` |
| Escena no activa | `409 SCENE_NOT_ACTIVE` |
| Validación de negocio | `422` |
| Rate limit | `429 RATE_LIMITED` |
| Fallo interno | `500 INTERNAL` |

### 9.2. WebSocket

Se usan los códigos de `docs/contracts.md` §11. Diferencias clave:

- `SUBSCRIBE` a partida ajena → `ERROR` + cierre (`NOT_MEMBER`), no `404`.
- `SEND` sin permiso → evento `ERROR` en `/user/queue/errors` (`FORBIDDEN`, `NOT_OWNER`, `TOKEN_LOCKED`, `SCENE_NOT_ACTIVE`).
- Token oculto ajeno → `TOKEN_NOT_FOUND`, no `FORBIDDEN`, para no revelar existencia.
- Sesión expirada → `TOKEN_EXPIRED` + cierre.

### 9.3. No enumeración

- `GET /games/{id}` de una partida ajena → `404`.
- `GET /games/{id}/state` de una partida ajena → `404`.
- `GET /scenes/{id}/tokens` de otra partida → `404`.
- `GET /actors/{id}` de otra partida → `404`.
- Un miembro que pide un recurso inexistente dentro de su partida → `404`.
- Un miembro sin rol → `403` (la partida ya la conoce).

---

## 10. Casos de prueba

| ID | Dado | Cuando | Entonces |
|---|---|---|---|
| P-01 | Usuario B no miembro | `SUBSCRIBE` a tokens de A | `ERROR NOT_MEMBER` + cierre |
| P-02 | Usuario B no miembro | `GET /games/{A}` | `404` |
| P-03 | Jugador de A | `SUBSCRIBE` a `/dm` de A | `ERROR FORBIDDEN` + cierre |
| P-04 | Jugador dueño | Mueve su token | `TOKEN_MOVED` con versión nueva |
| P-05 | Jugador no dueño | Mueve token ajeno | `ERROR NOT_OWNER`, sin difusión |
| P-06 | Máster | Mueve token ajeno | Permitido |
| P-07 | Jugador dueño | Mueve token bloqueado | `ERROR TOKEN_LOCKED` |
| P-08 | Máster | Mueve token bloqueado | Permitido |
| P-09 | Jugador | Pide snapshot con token oculto | Token ausente |
| P-10 | Jugador | Escucha tokens mientras el máster mueve uno oculto | No recibe evento |
| P-11 | Jugador | Intenta crear token | `403` |
| P-12 | Máster | Crea token | `TOKEN_CREATED` |
| P-13 | Jugador dueño | Edita su PC | `200` + `ACTOR_UPDATED` |
| P-14 | Jugador | Edita PC ajeno | `403` |
| P-15 | Jugador | Pide ficha completa ajena | Resumen, sin `data` |
| P-16 | Máster | Pide ficha de monstruo | Completa |
| P-17 | Jugador | Pide ficha de monstruo | Resumen, sin `data` |
| P-18 | Jugador dueño | Borra su PC | `204`; tokens quedan sin actor |
| P-19 | Jugador | Borra PC ajeno | `403` |
| P-20 | Jugador | Reordena iniciativa | `403` |
| P-21 | Máster | Reordena iniciativa | `INITIATIVE_UPDATED` |
| P-22 | Jugador | Tira `private` | Solo su user queue recibe `DICE_ROLLED` |
| P-23 | Jugador | Tira `gm` | Emisor y máster reciben |
| P-24 | Espectador | Tira `private` | `403` |
| P-25 | Espectador | Tira `public` | Permitido |
| P-26 | Máster | Expulsa a un jugador | `MEMBER_REMOVED` + cierre de sesiones |
| P-27 | Máster | Cambia rol de jugador | Sesiones cerradas; reconexión con snapshot nuevo |
| P-28 | Invitación expirada | `POST /games/join` | `409 INVITE_EXPIRED` |
| P-29 | Dos pestañas | Editan la misma ficha | La segunda recibe `409 STALE_VERSION` |
| P-30 | Cliente | Envía token de otra escena | `INVALID_PAYLOAD`/`SCENE_NOT_ACTIVE` |
| P-31 | Jugador abandona | — | `owner_id = null`; no se borran fichas/tokens |
| P-32 | Ficha con tokens | Se borra | Tokens con `actor_id = null` |
| P-33 | Iniciativa con token oculto | Jugador pide snapshot | Entrada filtrada; `turnHidden` si es turno |
| P-34 | No miembro | `GET /games/{id}/dice` | `404` |
| P-35 | Jugador | `GET /games/{id}/dice` | Solo públicas + sus privadas + sus `gm` |
| P-36 | Máster | `GET /games/{id}/dice` | Públicas + sus privadas + `gm` de todos |
| P-37 | Jugador | Sube mapa | `403` |
| P-38 | Jugador | Sube avatar | Permitido |
| P-39 | Asset referenciado | `DELETE /files/{id}` | `409 ASSET_IN_USE` |
| P-40 | Jugador | Mueve token oculto | `TOKEN_NOT_FOUND` |
| P-41 | Jugador | Duplica un token | `403` |
| P-42 | Jugador | Envía `pointer.ping` en la escena activa | Todos reciben `POINTER_PING` sin `seq`; `lastSeq` no cambia |
| P-43 | Espectador | Envía `pointer.ping` | `ERROR FORBIDDEN`, sin difusión |
| P-44 | Jugador | Envía `pointer.ping` de otra escena | `ERROR SCENE_NOT_ACTIVE` |
| P-45 | Jugador | `PATCH /scenes/{id}/fog` | `403` |
| P-46 | Máster | Revela casillas | `FOG_UPDATED` a todos; el snapshot trae las casillas |
| P-47 | Otro usuario | `GET /bestiary/{id}` ajeno | `404` |
| P-48 | Jugador | Saca criaturas de su bestiario a una partida | `403` |
| P-49 | Jugador | `POST /games/{id}/combat/start` | `403` |
| P-50 | Jugador | `POST /initiative/{id}/roll` de su personaje | `200`; tirada pública en el registro; si no falta nadie, `phase = active` y ronda 1 |
| P-51 | Jugador | Tira otra vez la misma entrada | `409 ALREADY_ROLLED` |
| P-52 | No miembro | `POST /initiative/{id}/roll` | `404` |
| P-53 | Jugador | `POST /games/{id}/combat/roll-pending` | `403` |
| P-54 | Jugador | `POST /actors/{id}/hp` de su PJ | `200`; temporales primero |
| P-55 | Jugador | `POST /actors/{id}/hp` de otro PJ o de un monstruo | `403` |
| P-56 | Dueño | `POST /actors/{id}/death-save` con su PJ a 0 PG | `200`; tirada pública; 409 `NOT_DYING` si tiene PG |

Estos casos DEBEN existir como tests de integración (REST + STOMP) antes de cerrar la Fase 3.

---

## 11. Proceso de cambio

1. Cualquier endpoint, evento o campo nuevo DEBE añadir su fila en §3 y su caso en §10.
2. Los cambios de permisos se revisan contra `docs/contracts.md` y los DTOs.
3. Si el cambio altera una decisión estructural (por ejemplo, permitir que el máster vea tiradas privadas), se documenta en `docs/adr/`.
4. El PR DEBE incluir tests que fallen sin el cambio y pasen con él.
5. No se acepta "el cliente lo oculta" como mitigación.
6. Revisión trimestral de la matriz al cerrar cada fase.

---

## 12. Decisiones de producto (defaults V2)

| Tema | Default | Nota |
|---|---|---|
| Código de invitación | Visible para todos los miembros; solo el máster lo rota | Si se filtra, rotar |
| Rol al unirse | `player` por defecto; `spectator` opcional | El máster puede cambiarlo (fase 5) |
| HP de monstruos | Visible si `settings.showMonsterHp = true` (default `true`) | El máster puede ocultarlo |
| HP/CA de PCs | Visibles para todo el grupo | Cohesión de mesa |
| Notas/conjuros/inventario | Solo dueño y máster | Privacidad del jugador |
| Tiradas privadas | Solo el emisor; el máster no las ve | Decisión explícita |
| Tiradas `gm` | Emisor + máster | Para compartir con el máster |
| Escenas | Todas visibles para todos los miembros | Sin escenas ocultas en MVP |
| Settings | Públicos para miembros | Sin secretos en `settings` en MVP |
| Assets | URLs públicas no adivinables | Cache inmutable; sin listado |
| Reasignar propiedad | Solo máster | Útil al expulsar o reorganizar |
| Cambio de rol | Cierra sesiones WS | Evita permisos obsoletos |
| Chat | Fase 6; no incluido | La tabla existe |
| Transferencia de máster | Fase 5 | En MVP, el máster no abandona |

---

## 13. Registro de cambios

| Versión | Fecha | Cambio |
|---|---|---|
| `1` | 2026-12-05 | Matriz inicial congelada para el MVP |

