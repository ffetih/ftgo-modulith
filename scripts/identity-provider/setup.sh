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
create roles '{"name":"consumer","description":"Orders food"}' "role consumer"
create roles '{"name":"restaurant","description":"Runs a restaurant"}' "role restaurant"
create roles '{"name":"courier","description":"Brings the food"}' "role courier"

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
