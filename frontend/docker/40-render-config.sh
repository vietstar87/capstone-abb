#!/bin/sh
set -eu
: "${OIDC_ISSUER:=http://localhost:8180/realms/loan}"
: "${OIDC_CLIENT_ID:=spa}"
: "${API_CUSTOMER:=http://localhost:8081}"
: "${API_LOAN:=http://localhost:8082}"
: "${API_SCORING:=http://localhost:8083}"
: "${API_APPROVAL:=http://localhost:8084}"
: "${API_DISBURSEMENT:=http://localhost:8085}"
: "${API_NOTIFICATION:=http://localhost:8086}"
: "${API_ADMIN:=http://localhost:8087}"
export OIDC_ISSUER OIDC_CLIENT_ID API_CUSTOMER API_LOAN API_SCORING API_APPROVAL API_DISBURSEMENT API_NOTIFICATION API_ADMIN
envsubst < /etc/frontend/config.json.template > /usr/share/nginx/html/config.json
