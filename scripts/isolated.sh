#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export COMPOSE_PROJECT_NAME="cfptest$(date +%s)$$" PORT=0 DEMO=${TEST_DEMO:-true}
stack() { docker compose -f compose.yaml -f infra/tests.yaml "$@"; }
cleanup() {
  if [ "$?" != 0 ]; then stack ps; stack logs --tail 30 submission review mocks; fi
  stack down -v
}
trap cleanup EXIT
stack up -d --build --wait --wait-timeout 200
run_api() { stack run --rm -T api-test python "$@"; }
