#!/usr/bin/env bash
# Constitution I/IX: no secret values in the repository or in image build contexts.
# Fails on: tracked deploy/.env, non-empty secret-looking assignments in tracked files, private keys.
set -euo pipefail
cd "$(dirname "$0")/.."
fail=0

if git ls-files --error-unmatch deploy/.env >/dev/null 2>&1; then
  echo "FAIL: deploy/.env is tracked" >&2; fail=1
fi

# KEY=VALUE where KEY looks secret and VALUE is non-empty, outside .env.example placeholders
pattern='(PASSWORD|SECRET|TOKEN|API_KEY)[A-Z_]*[[:space:]]*[=:][[:space:]]*["'\'']?[A-Za-z0-9+/_-]{6,}'
hits=$(git ls-files -z -- ':!frontend/package-lock.json' ':!*.png' ':!*.ico' ':!docs/compliance.md' ':!scripts/check-no-secrets.sh' \
  | xargs -0 grep -I -n -E "$pattern" 2>/dev/null \
  | grep -v -E '\$\{[A-Z_0-9]+(:[?-][^}]*)?\}|:\?|\$[A-Z_]+|process\.env|System\.getenv|<[a-z-]+>|test-[a-z-]*(secret|pass)|-pass-1|example|placeholder|changeme|Pw-|password: ?(\$|"\$)|password\(|Password\(|PASSWORD=$|:.pw_|-pw"' || true)
if [[ -n "$hits" ]]; then
  echo "FAIL: possible secret values:" >&2; echo "$hits" | head -20 >&2; fail=1
fi

# case-insensitive pass over config-style files only (yaml/json/properties/env/xml/sh)
cfg=$(git ls-files -z -- '*.yml' '*.yaml' '*.json' '*.properties' '*.env' '*.sh' '*.xml' ':!frontend/package-lock.json' ':!deploy/keycloak/realm-template.json' \
  | xargs -0 grep -I -i -n -E "$pattern" 2>/dev/null \
  | grep -v -E '\$\{[A-Z_0-9]+(:[?-][^}]*)?\}|:\?|\$[A-Z_]+|<[a-z-]+>|test-|example|placeholder|changeme|PASSWORD=$|:.pw_|-pw"|password: ?\$|secret: ?\$|client-secret: ?\$|SECRET: \$' || true)
if [[ -n "$cfg" ]]; then
  echo "FAIL: possible secret values in config files:" >&2; echo "$cfg" | head -20 >&2; fail=1
fi

if git ls-files -z | xargs -0 grep -I -l -E -- '-----BEGIN (RSA |EC )?PRIVATE KEY-----' 2>/dev/null | grep -q .; then
  echo "FAIL: private key committed" >&2; fail=1
fi

[[ $fail -eq 0 ]] && echo "OK: no secrets found in tracked files"
exit $fail
