#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
docker compose -f compose.yaml -f infra/tests.yaml run --rm -T api-test python replay.py "$@"
