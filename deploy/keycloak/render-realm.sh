#!/usr/bin/env bash
# Renders realm-template.json: replaces every ${VAR} with its value.
# Usage: render-realm.sh [template] [output-dir]   (output file: <output-dir>/loan-realm.json)
# Values come from the environment; deploy/.env is loaded for variables not already set.
# Fails if a referenced variable is empty. Never prints values. Pure bash (no envsubst needed).
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TEMPLATE="${1:-$HERE/realm-template.json}"
OUTDIR="${2:-$HERE/out}"
ENV_FILE="${ENV_FILE:-$HERE/../.env}"
MODE="${RENDER_FILE_MODE:-600}"

if [ -f "$ENV_FILE" ]; then
  while IFS= read -r line || [ -n "$line" ]; do
    case "$line" in ''|\#*) continue ;; *=*) ;; *) continue ;; esac
    k="${line%%=*}"; v="${line#*=}"
    [[ "$k" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || continue
    [ -n "${!k:-}" ] || export "$k=$v"
  done < "$ENV_FILE"
fi

[ -f "$TEMPLATE" ] || { echo "render-realm: template not found: $TEMPLATE" >&2; exit 1; }
content="$(cat "$TEMPLATE")"

vars="$(grep -o '\${[A-Za-z_][A-Za-z0-9_]*}' "$TEMPLATE" | sort -u | sed 's/^\${//; s/}$//')"
missing=0
for name in $vars; do
  if [ -z "${!name:-}" ]; then
    echo "render-realm: variable $name is empty or unset" >&2
    missing=1
  fi
done
[ "$missing" -eq 0 ] || exit 1

for name in $vars; do
  content="${content//\$\{$name\}/${!name}}"
done

mkdir -p "$OUTDIR"
umask 077
out="$OUTDIR/loan-realm.json"
printf '%s\n' "$content" > "$out"
chmod "$MODE" "$out"
echo "render-realm: wrote $out ($(printf '%s\n' "$vars" | grep -c .) variables substituted)"
