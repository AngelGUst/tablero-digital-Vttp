# VTT self-hosted

Tablero virtual de rol (5e SRD) autohospedado: tablero con tokens en tiempo real, iniciativa, dados y fichas.

**Stack:** React 19 + TypeScript + Konva · Spring Boot / Java · PostgreSQL 17 · MinIO · Docker Compose · Caddy.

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

```bash
cp .env.example .env     # rellena DB_PASSWORD, MINIO_IMAGE (tag exacta), MINIO_USER, MINIO_PASSWORD
docker compose up -d     # Postgres 17 + MinIO en 127.0.0.1
```

Backend y frontend aún no están creados (ver Roadmap, PLAN-V2.md §12). Orden previsto: Fase 0 (prototipo Konva) → Fase 1 (base + auth).

## Convenciones

Conventional Commits, `main` desplegable, migraciones inmutables, código en inglés y UI/docs en español. Detalle en PLAN-V2.md §15.
