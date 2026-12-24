#!/usr/bin/env bash
# Creates roles (passwords from env; .sql init files cannot read env) and the two databases.
# Schemas, ownership and grants live in 01-schemas-roles.sql. Runs only on an empty data volume.
set -euo pipefail

SERVICES="customer loan scoring approval disbursement notification admin"

# Fail early if any password is missing (names only, values never printed).
: "${KEYCLOAK_DB_PASSWORD:?KEYCLOAK_DB_PASSWORD is required}"
for s in $SERVICES; do
  u="$(printf '%s' "$s" | tr '[:lower:]' '[:upper:]')"
  for kind in MIGRATOR APP; do
    v="${u}_${kind}_PASSWORD"
    [ -n "${!v:-}" ] || { echo "00-roles.sh: $v is required" >&2; exit 1; }
  done
done

{
  echo "CREATE ROLE keycloak LOGIN PASSWORD :'pw_keycloak';"
  for s in $SERVICES; do
    echo "CREATE ROLE ${s}_migrator LOGIN PASSWORD :'pw_${s}_migrator' NOSUPERUSER NOCREATEDB NOCREATEROLE;"
    echo "CREATE ROLE ${s}_app LOGIN PASSWORD :'pw_${s}_app' NOSUPERUSER NOCREATEDB NOCREATEROLE;"
  done
  echo "CREATE DATABASE loan;"
  echo "CREATE DATABASE keycloak OWNER keycloak;"
} > /tmp/roles.sql.$$

args=(-v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres -v "pw_keycloak=$KEYCLOAK_DB_PASSWORD")
for s in $SERVICES; do
  u="$(printf '%s' "$s" | tr '[:lower:]' '[:upper:]')"
  m="${u}_MIGRATOR_PASSWORD"; a="${u}_APP_PASSWORD"
  args+=(-v "pw_${s}_migrator=${!m}" -v "pw_${s}_app=${!a}")
done

psql "${args[@]}" -q -f /tmp/roles.sql.$$
rm -f /tmp/roles.sql.$$
echo "00-roles.sh: roles and databases created"
