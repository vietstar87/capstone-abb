#!/usr/bin/env bash
# Generates random secrets into deploy/.env (gitignored) for every variable that is empty.
# Never overwrites a value that is already set. Run before `docker compose up`.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
EXAMPLE="$ROOT/deploy/.env.example"
TARGET="$ROOT/deploy/.env"

[ -f "$TARGET" ] || cp "$EXAMPLE" "$TARGET"

# tr is killed by SIGPIPE once head has enough bytes; that is expected, so pipefail is off here.
rand() { ( set +o pipefail; LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c "${1:-32}" ); }

tmp="$(mktemp)"
while IFS= read -r line || [ -n "$line" ]; do
  case "$line" in
    ''|\#*) printf '%s\n' "$line" ;;
    *=*)
      key="${line%%=*}"; val="${line#*=}"
      if [ -z "$val" ]; then
        case "$key" in
          KEYCLOAK_ADMIN) val="kcadmin" ;;
          *PASSWORD|*SECRET) val="$(rand 32)" ;;
        esac
      fi
      printf '%s=%s\n' "$key" "$val" ;;
    *) printf '%s\n' "$line" ;;
  esac
done < "$TARGET" > "$tmp"

# Add variables that exist in the example but not yet in .env
while IFS= read -r line; do
  case "$line" in ''|\#*) continue ;; esac
  key="${line%%=*}"
  grep -q "^${key}=" "$tmp" || {
    val="${line#*=}"
    [ -n "$val" ] || case "$key" in *PASSWORD|*SECRET) val="$(rand 32)" ;; KEYCLOAK_ADMIN) val="kcadmin" ;; esac
    printf '%s=%s\n' "$key" "$val" >> "$tmp"
  }
done < "$EXAMPLE"

mv "$tmp" "$TARGET"
chmod 600 "$TARGET"
echo "deploy/.env ready ($(grep -c '=' "$TARGET") variables)"
