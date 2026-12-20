#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
docker compose up -d --wait --wait-timeout 180
docker compose -f compose.yaml -f infra/tests.yaml run --rm -T api-test python - <<'PY'
from client import *
assert b'id="root"' in http.urlopen(base.split('/api')[0]).read()
assert api(0,'auth/jwks')['keys']
if not api(0,'auth/config')['demo']:
    api(0,'auth/demo',{'userId':uid(9)},expect=403)
PY
TEST_DEMO=false
. ./scripts/isolated.sh
run_api smoke.py
