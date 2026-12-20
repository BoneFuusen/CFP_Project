FROM node:22-alpine AS web
WORKDIR /web
COPY apps/web/package*.json .
RUN npm ci --no-audit
COPY apps/web .
RUN npm run build
FROM nginx:1.28-alpine
RUN apk add --no-cache openssl
COPY infra/default.conf /etc/nginx/conf.d/
COPY --chmod=755 infra/key.sh /docker-entrypoint.d/40-key.sh
COPY --from=web /web/dist /usr/share/nginx/html
