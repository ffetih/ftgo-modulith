#!/bin/bash
# usage: TENANT_SECRET=... scripts/identity-provider/setup.sh
# Adds this application to the tenant "ftgo" of https://github.com/ffetih/identity-provider
# It shares the users with ftgo-application, so it only adds something and changes nothing. Safe to run again.
set -euo pipefail
: "${TENANT_SECRET:?the secret of tenant-management, the operator gets it once when the tenant is created}"
BASE=${IDENTITY_PROVIDER_URL:-http://id.localtest.me:8080}
API=$BASE/v1/tenants/ftgo

TOKEN=$(curl -fsS "$BASE/realms/ftgo/protocol/openid-connect/token" -d grant_type=client_credentials \
  -d client_id=tenant-management --data-urlencode "client_secret=$TENANT_SECRET" | jq -r .access_token)
body=$(mktemp); trap 'rm -f "$body"' EXIT

# create <path> <json> <what>: "exists" (409) is fine, everything else stops the script
create() {
  local code
  code=$(curl -sS -o "$body" -w '%{http_code}' -X POST "$API/$1" -H "Authorization: Bearer $TOKEN" \
    -H 'Content-Type: application/json' -d "$2")
  case $code in
    201) echo "created  $3";;
    409) echo "exists   $3";;
    *) echo "HTTP $code for $3:" >&2; cat "$body" >&2; exit 1;;
  esac
}

create clients '{"clientId":"ftgo-modulith-cli","displayName":"FTGO modulith, for the terminal","type":"PUBLIC_PKCE","redirectUris":["http://localhost:8765/callback"]}' "client ftgo-modulith-cli"

# The login in the browser happens on the server, so this client has a secret. It goes only into .env, which git ignores.
ENV_FILE=$(cd "$(dirname "$0")/../.." && pwd)/.env
create clients '{"clientId":"ftgo-modulith","displayName":"FTGO modulith","type":"WEB_CONFIDENTIAL","redirectUris":["http://localhost:8094/login/oauth2/code/ftgo"],"postLogoutRedirectUris":["http://localhost:8094/"]}' "client ftgo-modulith"
secret=$(jq -r '.clientSecret // empty' "$body")
if [ -z "$secret" ] && ! grep -qs '^FTGO_CLIENT_SECRET=.' "$ENV_FILE"; then
  # it is shown only once, so when we do not have it any more we need a new one
  secret=$(curl -fsS -X POST "$API/clients/ftgo-modulith/credentials/rotate" -H "Authorization: Bearer $TOKEN" |
    jq -r .clientSecret)
fi
if [ -n "$secret" ]; then
  others=$(grep -vsE '^FTGO_(ISSUER|CLIENT_SECRET)=' "$ENV_FILE" || true)
  (umask 077; printf '%s\n' ${others:+"$others"} "FTGO_ISSUER=$BASE/realms/ftgo" "FTGO_CLIENT_SECRET=$secret" > "$ENV_FILE")
  echo "         its secret is in .env"
fi

create roles '{"name":"consumer","description":"Orders food"}' "role consumer"
create roles '{"name":"restaurant","description":"Runs a restaurant"}' "role restaurant"
create roles '{"name":"courier","description":"Brings the food"}' "role courier"
create roles '{"name":"admin","description":"Sees the reports"}' "role admin"

id_of() {
  curl -fsS "$API/users?search=$1" -H "Authorization: Bearer $TOKEN" |
    jq -r --arg u "$1" '.users[] | select(.username == $u) | .id'
}

# user <name> <first name> <role>
user() {
  local id
  id=$(id_of "$1")
  if [ -n "$id" ]; then
    echo "exists   user $1"
  else
    # only for the first login, then everybody has to choose a new one
    [ -n "${TEMPORARY_PASSWORD:-}" ] || { read -rsp "temporary password for the new users: " TEMPORARY_PASSWORD; echo; }
    create users "$(jq -n --arg u "$1" --arg f "$2" --arg p "$TEMPORARY_PASSWORD" \
      '{username:$u, email:($u+"@example.com"), firstName:$f, lastName:"Doe", temporaryPassword:$p}')" "user $1"
    id=$(id_of "$1")
  fi
  curl -fsS -o /dev/null -X PUT "$API/users/$id/roles/$3" -H "Authorization: Bearer $TOKEN"
  echo "         $1 is a $3"
}
user alice Alice consumer
user bob Bob consumer
user rita Rita restaurant
user ron Ron restaurant
user carl Carl courier
user amy Amy admin
