# VTT self-hosted

Tablero virtual de rol (5e SRD) autohospedado: tablero con tokens en tiempo real, iniciativa, dados y fichas.

**Stack:** React 19 + TypeScript + Konva · Spring Boot / Java · PostgreSQL 17 · Garage (S3) · Docker Compose · Caddy.

## Documentación

| Documento | Contenido |
|---|---|
| [PLAN-V2.md](PLAN-V2.md) | Plan maestro: alcance, arquitectura, datos, API, roadmap |
| [docs/contracts.md](docs/contracts.md) | Protocolo WebSocket/STOMP (normativo) |
| [docs/permissions.md](docs/permissions.md) | Matriz de permisos (normativa) |
| [docs/adr/](docs/adr/) | Decisiones de arquitectura |
| [docs/runbook.md](docs/runbook.md) | Operaciones |
| [REVISION-PLAN.md](REVISION-PLAN.md) | Revisión técnica histórica del plan V1 |

## Estructura

```text
backend/            Spring Boot (paquetes por dominio) y migraciones Flyway
frontend/           SPA React + Vite
packages/contracts/ Tipos, schemas y fixtures compartidos
docs/               Contratos, permisos, ADRs, runbook
infra/              Scripts de despliegue y backup
```

## Desarrollo

Requisitos: JDK 25 (LTS), Docker, Node 24 y pnpm 11.

```bash
cp .env.example .env            # rellena DB_PASSWORD y claves; .env no se sube a git
docker compose up -d postgres garage   # Postgres en 127.0.0.1:5433 (evita chocar con uno local) y Garage

# Backend (carga las variables de .env en el shell)
cd backend
set -a && . ../.env && set +a
./gradlew bootRun               # http://localhost:8080/actuator/health

# Frontend (prototipo del tablero)
pnpm --filter @vtt/frontend dev # http://localhost:5173
```

Garage (almacenamiento S3) arranca con `docker compose up -d garage`. Tras el primer arranque ejecuta una vez `./infra/garage/init.sh` para habilitar la lectura pública del bucket.

## Convenciones

Conventional Commits, `main` desplegable, migraciones inmutables, código en inglés y UI/docs en español. Detalle en PLAN-V2.md §15.
