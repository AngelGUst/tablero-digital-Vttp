# Plan de mejoras

Selección y orden de las ideas de [ideas-tablero-virtual.md](ideas-tablero-virtual.md), [propuesta_diseno_evolucion_vtt.md](propuesta_diseno_evolucion_vtt.md) y [propuesta_diseno_funcionalidades_vtt.md](propuesta_diseno_funcionalidades_vtt.md).

[PLAN-V2.md](../PLAN-V2.md), [contracts.md](contracts.md) y [permissions.md](permissions.md) siguen mandando: todo evento o endpoint nuevo se declara ahí antes de programarlo.

**Ya existe** y no entra en el plan: historial de tiradas compartido, reconexión, presencia, diseño para pantallas pequeñas con zoom de dos dedos, confirmación al borrar tokens y deseleccionar con clic en el mapa.

## Lote 1: arreglos rápidos (solo frontend)

Programado y probado con el servidor real y dos navegadores (máster y jugador).

- [x] Copiar el código de invitación y un enlace `/?codigo=XXXX` que rellena el formulario de unirse.
- [x] Barra de PG en los tokens con ficha. Respeta `showMonsterHp`: si el servidor no manda los PG, no hay barra.
- [x] Aro de color del dueño.
- [x] Borde dorado en el token del turno actual.
- [x] "Simular caída", latencias y `seq` solo con `?dev` en la URL.

## Lote 2: tema visual "taberna a la luz de las velas"

- [x] Paleta de [ideas-tablero-virtual.md](ideas-tablero-virtual.md) como variables de Tailwind en `frontend/src/index.css`.
- [x] Sustituir los colores `slate` y `sky` sueltos por esas variables.
- [x] Tipografías Cinzel (títulos), Inter (interfaz) y JetBrains Mono (dados), **incluidas en el proyecto** con `@fontsource-variable`: la CSP prevista (PLAN-V2 §8.3) bloquea Google Fonts.
- [x] Destacar el 20 y el 1 naturales en el registro de dados.

Reglas: el oro solo marca lo importante; el morado es de lo que solo ve el máster.

## Lote 3: tokens y combate

| Tarea | Qué hay que tocar |
|---|---|
| ✅ Tamaños 2x2 a 4x4 | `width`/`height` ya están en la base: añadirlos a `PATCH /tokens/{id}` y dibujarlos |
| ✅ Imagen en el token | `image_key` y la subida de tipo `token` ya existen: añadirlo al `PATCH` y dibujarlo |
| ✅ Duplicar token | `POST /tokens/{id}/duplicate`: copia la ficha de PNJ/monstruo con PG al máximo; un PJ no se copia |
| ✅ Condiciones como iconos | Migración nueva en `tokens`, `PATCH` y dibujo; lista fija de condiciones 5e |
| ✅ Tirar iniciativa al añadir | El servidor tira `1d20 + initiativeBonus` |
| ✅ Ventaja y desventaja | Campo opcional en la petición de tirada; el servidor tira dos d20 |

## Lote 4: regla y ping

- [x] Regla local, sin backend: arrastrar y ver casillas y pies (5 pies por casilla, la diagonal cuenta 1).
- [x] Compartir la regla y añadir ping: mensajes efímeros nuevos en `contracts.md`, sin guardar en base.
  Hecho: topic `pointers` y destinos `pointer.ping`/`pointer.ruler` (contracts.md §6.5). Herramientas Mover, Regla (R) y Señalar (P o Alt+clic). El máster empieza con la regla sin compartir para no delatar tokens ocultos.

## Lote 5: niebla de guerra manual

- [x] El máster revela u oculta casillas con un pincel (herramienta Niebla, tecla F; Mayús invierte; pincel 1×1, 3×3 o 5×5).
- [x] Casillas reveladas guardadas por escena (migración V6), con `PATCH /scenes/{id}/fog` y `FOG_UPDATED`; van en el snapshot y en `SCENE_ACTIVATED`.
- [x] Los cambios se envían como diferencias (máximo 4000 casillas por petición, unos 40 KB).

## Bestiario (2026-12-09)

- [x] Bestiario por usuario (opción A: común a todas sus partidas), tabla `vtt.bestiary` (migración V7).
- [x] Editor con bloque de estadísticas (tipo, CA, PG y fórmula, VD, características, sentidos, idiomas, rasgos y acciones con ataque y daño) y vista previa.
- [x] "Añadir al mapa": cantidad (1–20), PG medios o tirados, ocultos o visibles. Cada ejemplar con ficha propia, numerado y borrado con su token.
- [x] La ficha de un monstruo muestra el bloque con botones de dado (ataque, daño, características), en secreto por defecto.
- [ ] Imagen de la criatura (los archivos hoy son de cada partida).
- [ ] Importar y exportar el bestiario en un archivo.

## Combate guiado (2026-12-09)

- [x] Botón ⚔ Combate del máster: elige participantes (por defecto, todos los tokens de la escena; los ocultos entran sin que los vean los jugadores). Migración V8.
- [x] Aviso "¡Combate! Tira iniciativa" a cada jugador, una tirada por personaje, con ventaja o desventaja; tirada pública en el registro.
- [x] Monstruos y PNJ tiran solos; el máster ve quién falta y puede "Tirar por los que faltan".
- [x] Orden automático (valor, Destreza, azar), ronda 1 y cartel "Es tu turno". Los refuerzos del bestiario entran solos.
- [x] Daño, curación y PG temporales rápidos en la ficha rápida y en el panel del token (los temporales primero; sin conflictos de versión).
- [x] Salvaciones contra muerte: tirada pública, éxitos y fallos, crítico a 0 PG, muerte por daño masivo, 20 natural, estable.

## Después

Chat (la tabla ya existe), espacios de conjuro, descanso corto y largo, tiradas de muerte, handouts.

## Descartado por ahora

- Iluminación dinámica, audio y otros sistemas como Pathfinder: fuera de alcance en PLAN-V2 §2.5.
- Constructor de mapas (fase 7 del plan maestro), dados 3D e importar desde D&D Beyond.
- Socket.IO, PixiJS, Fabric.js y Howler: ya hay STOMP y Konva.

## Decisiones pendientes

1. ~~**PG de enemigos repetidos.**~~ Decidido (2026-12-09): duplicar un token copia también su ficha. Al borrar el último token que usa una ficha copiada, la ficha se borra también (migración V5, `actors.token_copy`); las fichas hechas a mano se conservan.
2. ~~**Secreto de la niebla.**~~ Decidido (2026-12-09): máscara visual (opción A), anotada como excepción en `permissions.md` §4.5. Propuesta original: máscara visual, y los enemigos se ocultan con "Visible para los jugadores". Un jugador podría ver lo tapado con las herramientas del navegador; habría que anotar la excepción en `permissions.md`, que pide filtrar en el servidor.
3. **Sesión de prueba.** PLAN-V2 §12 pide jugar una sesión real antes de las herramientas de máster (lotes 4 y 5).
