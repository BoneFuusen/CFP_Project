#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
if [ "${1:-}" != "--delete-demo" ] || [ "${DEMO:-false}" != true ]; then
  echo 'Для удаления всех данных локального демостенда укажите --delete-demo при DEMO=true.' >&2
  exit 2
fi
docker compose config --format json | grep -Eq '"DEMO":[[:space:]]*"true"' || exit 2
docker compose --profile https down --volumes
docker compose up -d --build --wait
