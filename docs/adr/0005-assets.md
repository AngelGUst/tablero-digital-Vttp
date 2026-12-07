# ADR 0005 — Assets: Garage (S3) con subida por proxy y subdominio inmutable

- **Estado:** aceptada
- **Fecha:** 2026-12-06

## Contexto

Mapas, imágenes de token y avatares no caben en Postgres. El plan original usaba MinIO, pero no se localizó su imagen oficial en Docker Hub ni en Quay, así que se evaluaron alternativas: Garage, disco local, servicio externo y SeaweedFS.

## Decisión

- Almacenamiento: **Garage** (`dxflrs/garage:v2.6.0`), un solo nodo, `replication_factor = 1`.
- El backend sube por la API S3 tras validar la imagen (magic bytes, tamaño, dimensiones). No hay subida directa del navegador.
- Lectura pública por el modo *website* del bucket, servida por Caddy en `files.<dominio>` con `Host: <bucket>.web.garage` y caché inmutable. Las claves llevan UUID.
- La base de datos guarda `map_key` / `image_key`, nunca URLs.
- Garage es AGPL-3.0; se usa sin modificar.

## Consecuencias

- Un nodo sin replicación: el backup off-site de `garage_meta` y `garage_data` es obligatorio (ADR 0006).
- Si más adelante se prefiere otro almacenamiento, el backend accede solo por S3, así que el cambio queda acotado a configuración.
- Tras el primer arranque hay que ejecutar `infra/garage/init.sh` una vez.
