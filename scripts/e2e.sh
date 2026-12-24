#!/usr/bin/env bash
# One-command end-to-end run (NT-1): init env, start the full stack, run Cucumber in two passes.
#   pass 1: everything except @serial (parallel-safe scenarios)
#   pass 2: @serial scenarios (stop/start services, restart)
# Reports: e2e/target/cucumber-report; evidence on failure: e2e/target/evidence/.
set -euo pipefail
cd "$(dirname "$0")/.."

COMPOSE=(docker compose -f deploy/docker-compose.yml)

scripts/init-env.sh
"${COMPOSE[@]}" up -d --build --wait

rc=0
echo "== pass 1: not @serial =="
mvn -q -pl e2e verify -Dcucumber.filter.tags="not @serial" || rc=$?

echo "== pass 2: @serial =="
mvn -q -pl e2e verify -Dcucumber.filter.tags="@serial" -Dcucumber.report.suffix=serial || rc=$?

if [[ $rc -ne 0 ]]; then
  echo "E2E FAILED; evidence in e2e/target/evidence/ and e2e/target/cucumber-report/" >&2
fi
exit $rc
