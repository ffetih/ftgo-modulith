#!/bin/bash
# usage: ALICE=<token> BOB=<token> RITA=<token> scripts/identity-provider/try.sh
# Shows with real tokens who may do what. The application has to run with this issuer.
set -euo pipefail
: "${ALICE:?ALICE=\$(scripts/identity-provider/login.py)}" "${BOB:?a token of bob}" "${RITA:?a token of rita}"
API=${FTGO_URL:-http://localhost:8094}
body=$(mktemp); trap 'rm -f "$body"' EXIT
failed=0

# call <expected code> <what> <token> <method> <path> [json]
call() {
  local code
  code=$(curl -sS -o "$body" -w '%{http_code}' -X "$4" "$API$5" ${3:+-H "Authorization: Bearer $3"} \
    -H 'Content-Type: application/json' ${6:+-d "$6"})
  if [[ $code =~ ^($1)$ ]]; then echo "ok    $code  $2"; else echo "WRONG $code  $2 (expected $1)"; cat "$body"; echo; failed=1; fi
}

call 401 "nobody sees an order without a login" "" GET /orders/1
# the second time they are already consumers
call '201|409' "alice becomes a consumer" "$ALICE" POST /consumers '{"firstName":"Alice","lastName":"Doe"}'
call '201|409' "bob becomes a consumer" "$BOB" POST /consumers '{"firstName":"Bob","lastName":"Doe"}'
call 403 "alice cannot open a restaurant" "$ALICE" POST /restaurants '{"name":"x","address":{"street1":"x","city":"x","zip":"x"},"menu":[{"id":"1","name":"x","price":1}]}'
call 201 "rita opens a restaurant" "$RITA" POST /restaurants '{"name":"Ocakbasi","address":{"street1":"Istiklal 1","city":"Istanbul","zip":"34430"},"menu":[{"id":"1","name":"Lentil soup","price":4.50}]}'
restaurant=$(jq -r .id "$body")
call 201 "alice orders" "$ALICE" POST /orders "{\"restaurantId\":$restaurant,\"deliveryAddress\":{\"street1\":\"Bagdat 5\",\"city\":\"Istanbul\",\"zip\":\"34710\"},\"items\":[{\"menuItemId\":\"1\",\"quantity\":2}],\"cardToken\":\"pm_card_visa\"}"
order=$(jq -r .id "$body")
sleep 2 # the payment
call 200 "alice sees her order" "$ALICE" GET "/orders/$order"
call 404 "bob does not" "$BOB" GET "/orders/$order"
call 403 "alice cannot accept it" "$ALICE" POST "/orders/$order/accept" '{"readyBy":"2099-01-01T00:00:00Z"}'
call 200 "rita accepts it" "$RITA" POST "/orders/$order/accept" '{"readyBy":"2099-01-01T00:00:00Z"}'
exit $failed
