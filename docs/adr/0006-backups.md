# ADR 0006 — Backups off-site y restauración mensual

- **Estado:** aceptado
- **Fecha:** 2026-12-06

## Contexto
Con `replication_factor = 1` en Garage y una sola base Postgres, el VPS guarda la única copia de las partidas y los mapas. Un backup en el mismo host no protege contra la pérdida del host.

## Decisión
- `pg_dump -Fc` diario y los volúmenes de Garage, enviados con **restic** a almacenamiento externo cifrado (Storage Box o B2). Script: `infra/backup/backup.sh`.
- Retención 7 diarias, 4 semanales, 3 mensuales.
- Aviso por healthchecks.io: falla del job, dump anormalmente pequeño (el script aborta bajo `MIN_DUMP_BYTES`) o más de 26 h sin ping.
- El despliegue hace backup antes de migrar; si falla el health, vuelve al tag anterior.
- Prueba de restauración mensual documentada en `docs/runbook.md`.

## Consecuencias
- Coste ~€4–6/mes de almacenamiento externo.
- Las credenciales del destino y `RESTIC_PASSWORD` viven fuera del repo y deben guardarse además en un gestor de contraseñas: sin ellas el backup no se puede abrir.
