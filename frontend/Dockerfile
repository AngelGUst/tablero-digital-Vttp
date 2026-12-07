# Contexto de build: la raíz del repo (workspace pnpm)
FROM node:24-alpine AS build
RUN corepack enable
WORKDIR /repo
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
COPY frontend/package.json frontend/
COPY packages/contracts/package.json packages/contracts/
RUN pnpm install --frozen-lockfile --filter @vtt/frontend...
COPY frontend frontend
RUN pnpm --filter @vtt/frontend build

FROM nginx:1.29-alpine
COPY infra/frontend/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /repo/frontend/dist /usr/share/nginx/html
EXPOSE 80
