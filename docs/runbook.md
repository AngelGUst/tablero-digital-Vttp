# Runbook

Todos los comandos se ejecutan en el VPS, en `/opt/vtt`, como el usuario del stack.
Atajo: `DC="docker compose -f docker-compose.prod.yml --env-file .env"`.

## 1. Desplegar una versión y verificar health
Desde GitHub: *Actions → Deploy → Run workflow* con el sha corto de la imagen. Hace backup, `pull`, `up -d` y espera health; si falla, vuelve al tag anterior.
A mano:
```bash
./infra/backup/backup.sh
sed -i "s/^TAG=.*/TAG=<sha>/" .env
$DC pull && $DC up -d
$DC ps                      # backend debe salir "healthy"
```
Primer arranque de Garage (una sola vez): `./infra/garage/init.sh`.

## 2. Rollback
```bash
sed -i "s/^TAG=.*/TAG=<sha-anterior>/" .env && $DC up -d
```
Las migraciones Flyway solo avanzan: si la versión nueva migró la BD, restaura antes el backup (punto 3).

## 3. Restaurar un backup
```bash
export RESTIC_REPOSITORY=... RESTIC_PASSWORD=...
restic snapshots
# Postgres
restic dump latest vtt.dump > /tmp/vtt.dump
$DC stop backend
$DC exec -T postgres dropdb -U vtt vtt && $DC exec -T postgres createdb -U vtt vtt
$DC exec -T postgres pg_restore -U vtt -d vtt --no-owner < /tmp/vtt.dump
# Garage (con el stack parado)
$DC stop garage
restic restore latest --target / --include /var/lib/docker/volumes/vtt_garage_meta --include /var/lib/docker/volumes/vtt_garage_data
$DC up -d
```
**Prueba mensual:** restaura en una máquina/base limpia, cronometra y anota aquí la fecha y el tiempo.

## 4. Rotar `JWT_SECRET`
Hoy hay una sola clave: al cambiarla se invalidan los access tokens (duran 15 min) y los clientes renuevan solos con su refresh cookie, así que el efecto es un parpadeo, no un cierre de sesión.
```bash
sed -i "s/^JWT_SECRET=.*/JWT_SECRET=$(openssl rand -base64 48)/" .env && $DC up -d backend
```

## 5. Rotar el código de invitación de una partida
```bash
$DC exec -T postgres psql -U vtt -d vtt -c \
 "UPDATE vtt.games SET invite_code = upper(substr(translate(encode(gen_random_bytes(12),'base64'),'0O1Il+/=',''),1,10)) WHERE id = '<game-id>' RETURNING invite_code;"
```
(Los miembros actuales no se ven afectados.)

## 6. Diagnóstico
| Síntoma | Qué mirar |
|---|---|
| WS no conecta | `$DC logs backend \| tail`; Caddy debe enrutar `/ws` a `backend:8080`; el cliente debe mandar `X-VTT-Protocol: 1` y un access token válido |
| Mapas no cargan | `./infra/garage/init.sh` (lectura pública); `$DC logs garage`; revisar `PUBLIC_FILES_BASE_URL` y el DNS de `FILES_DOMAIN` |
| 502 de Caddy | `$DC ps` (¿backend healthy?); `$DC logs caddy backend` |
| Disco lleno | `docker system df`; `docker image prune -a`; `journalctl --vacuum-size=200M` |
| Reloj desfasado | `timedatectl` (NTP activo; los JWT dependen de la hora) |

## 7. Reset de contraseña por CLI
Genera el hash Argon2id con la misma app no es trivial por CLI; el camino soportado es: pedir al usuario que se registre de nuevo con otro correo, o (emergencia) borrar su fila de `refresh_tokens` y fijar una contraseña temporal desde un endpoint de administración **todavía no implementado**. Pendiente de la Fase 5 final.

## 8. Borrado de cuenta y partidas
```bash
# Partida (cascada: miembros, escenas, tokens, fichas, iniciativa, tiradas, assets)
$DC exec -T postgres psql -U vtt -d vtt -c "DELETE FROM vtt.games WHERE id = '<game-id>';"
# Cuenta (falla si es máster de alguna partida: bórrala o transfiérela antes)
$DC exec -T postgres psql -U vtt -d vtt -c "DELETE FROM vtt.users WHERE username = '<usuario>';"
```
Los archivos en Garage quedan huérfanos hasta que exista la limpieza de assets.

## Backups
`infra/backup/backup.sh` (restic: dump de Postgres + volúmenes de Garage; retención 7d/4s/3m). Cron diario:
```
15 3 * * * cd /opt/vtt && set -a && . ./.env.backup && set +a && ./infra/backup/backup.sh >> /var/log/vtt-backup.log 2>&1
```
`.env.backup` (fuera de git) define `RESTIC_REPOSITORY`, `RESTIC_PASSWORD`, credenciales del destino y `HEALTHCHECK_URL` (healthchecks.io avisa si pasan >26 h sin ping).
