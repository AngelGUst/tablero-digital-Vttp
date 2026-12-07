# Día 7 — Prueba de dos clientes (tiempo real)

Objetivo (PLAN-V2 §12): comprobar que el protocolo de `docs/contracts.md` funciona de extremo a extremo antes de la Fase 3.

## Cómo se midió

`frontend/scripts/spike-day7.mjs` abre dos clientes STOMP reales (máster y jugador) contra el backend
y ejecuta, a 20 movimientos/s (el máximo que el contrato permite al cliente):

1. **Latencia:** 200 movimientos de A; B mide el tiempo desde que A publica hasta que B recibe el evento.
2. **Resincronización:** B se desconecta a la fuerza, A hace 40 movimientos que B no ve, B reconecta y aplica
   el algoritmo de §8.3 (suscribir primero, snapshot después, descartar `seq <= lastSeq`). Mientras
   sincroniza, A sigue moviendo (10 movimientos más). Al final se compara el estado de B con el del servidor.

Entorno: backend local (JDK 25), Postgres en Docker, mismo equipo, sin red real. Es un **mejor caso**: la latencia
en producción sumará el RTT de red del usuario (típicamente 20–80 ms más).

## Resultados (backend caliente)

| Medida | Resultado |
|---|---|
| Latencia A → servidor → B | p50 6,5 ms · p95 22,7 ms · p99 99,8 ms · máx 114,6 ms |
| Eventos perdidos | 0 de 200 |
| Eventos fuera de orden | 0 |
| Versiones consecutivas | Sí (1…200) |
| Snapshot tras reconexión | 23–30 ms |
| Convergencia tras caída | **OK**: B termina en la misma posición y versión que el servidor |

En la primera ejecución (backend frío) el p95 fue de 54,7 ms por el calentamiento de la JVM.

## Conclusiones

- El protocolo (STOMP nativo, `seq` por partida, `version` por token, snapshot con `lastSeq`) se comporta como
  diseñó el contrato. **La Fase 3 es ejecución, no investigación.**
- El objetivo de latencia del plan (<150 ms de extremo a extremo) se cumple con mucho margen en local.
- Los picos del p99 (~100 ms) parecen pausas de GC o del planificador del sistema; conviene medirlos de nuevo
  con carga real antes de optimizar nada.

## Lo que esta prueba NO cubre

- **Navegador real:** el cliente de `frontend/src/shared/realtime/gameClient.ts` (con reconexión y backoff) se
  verifica a mano con dos pestañas; el script usa la misma lógica de sincronización pero no el código del cliente.
- **Red real, Caddy y TLS:** la prueba va directa al backend. Falta medir a través de `wss://` en staging (Fase 5).
- **Carga:** un solo token y dos usuarios. Falta probar 4 jugadores y 30 tokens a la vez (Fase 3).
- **Presencia, dados e iniciativa:** aún no implementados.

## Cómo repetirla

```powershell
# con el backend arrancado (.\dev.ps1)
cd frontend
node scripts/spike-day7.mjs http://localhost:8080
```
