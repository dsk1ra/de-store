#!/usr/bin/env bash
# End-to-end check against a running stack (docker/docker-compose.yml).
#
#   ./scripts/smoke-test.sh              happy path: an order that completes
#   ./scripts/smoke-test.sh --fail-path  an order that fails before anything is held
#   ./scripts/smoke-test.sh --compensate an order that fails at the last step, after
#                                        stock was confirmed and points awarded
#
# Exits non-zero on the first failed assertion.
set -uo pipefail

GATEWAY="${GATEWAY_URL:-http://localhost:8080}"
GRAPH="${GRAPH_URL:-http://localhost:4000}"
# 0 when the stack is behind one ingress rather than published port by port:
#   GATEWAY_URL=http://localhost:8080 GRAPH_URL=http://localhost:8080 DIRECT_HEALTH=0
DIRECT_HEALTH="${DIRECT_HEALTH:-1}"
MODE="${1:-}"
RUN_ID="$(date +%s)"
SKU="SMOKE-${RUN_ID}"
CUSTOMER="cust-${RUN_ID}"
STORE="EDI-01"
FAILURES=0

say()  { printf '\n\033[1m%s\033[0m\n' "$*"; }
pass() { printf '  \033[32mok\033[0m   %s\n' "$*"; }
fail() { printf '  \033[31mFAIL\033[0m %s\n' "$*"; FAILURES=$((FAILURES + 1)); }

assert_eq() {
  if [ "$2" = "$3" ]; then pass "$1 = $2"; else fail "$1: expected '$3', got '$2'"; fi
}

# json "['data']['x']" — path is passed as an argument so quoting survives the shell
json() {
  python3 -c '
import sys, json
try:
    d = json.load(sys.stdin)
    value = eval("d" + sys.argv[1])
    print("" if value is None else value)
except Exception:
    print("")
' "$1" 2>/dev/null
}

wait_for() {
  local url="$1" name="$2" tries="${3:-60}"
  for _ in $(seq 1 "$tries"); do
    if curl -sf -o /dev/null "$url"; then pass "$name is up"; return 0; fi
    sleep 2
  done
  fail "$name never became ready at $url"
  return 1
}

# ---------------------------------------------------------------- readiness

say "Waiting for the stack"
wait_for "$GATEWAY/auth/health" "api-gateway -> auth-service" || exit 1
# Compose publishes every service on its own port; behind an ingress only the gateway
# is reachable, and a pod that is Ready has already passed the same actuator check.
if [ "$DIRECT_HEALTH" = 1 ]; then
  wait_for "http://localhost:8082/actuator/health" "pricing-service" || exit 1
  wait_for "http://localhost:8083/actuator/health" "inventory-service" || exit 1
  wait_for "http://localhost:8086/actuator/health" "order-service" || exit 1
  wait_for "http://localhost:8088/actuator/health" "client-service" || exit 1
fi

# ---------------------------------------------------------------- auth

say "Authenticating"
TOKEN=$(curl -s -X POST "$GATEWAY/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin123!"}' | json "['data']['accessToken']")

if [ -z "${TOKEN:-}" ] || [ "$TOKEN" = "None" ]; then
  fail "could not obtain a JWT"
  exit 1
fi
pass "got a JWT for admin"
AUTH=(-H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json')

# ---------------------------------------------------------------- seed

say "Seeding a product, stock and a customer"
curl -s -X POST "$GATEWAY/api/pricing/products" "${AUTH[@]}" \
  -d "{\"productCode\":\"$SKU\",\"productName\":\"Smoke test widget\",\"basePrice\":12.50}" > /dev/null
PRICE=$(curl -s "$GATEWAY/api/pricing/products/$SKU" "${AUTH[@]}" | json "['data']['basePrice']")
assert_eq "product price" "$PRICE" "12.5"

STOCK_QTY=10
curl -s -X POST "$GATEWAY/api/inventory" "${AUTH[@]}" \
  -d "{\"productCode\":\"$SKU\",\"quantity\":$STOCK_QTY,\"lowStockThreshold\":2,\"storeId\":\"$STORE\"}" > /dev/null
QTY=$(curl -s "$GATEWAY/api/inventory/$SKU" "${AUTH[@]}" | json "['data']['quantity']")
assert_eq "opening stock" "$QTY" "$STOCK_QTY"

curl -s -X POST "$GATEWAY/api/clients" "${AUTH[@]}" \
  -d "{\"customerId\":\"$CUSTOMER\",\"name\":\"Smoke Tester\",\"email\":\"smoke@destore.test\"}" > /dev/null
TIER=$(curl -s "$GATEWAY/api/clients/$CUSTOMER" "${AUTH[@]}" | json "['data']['tier']")
assert_eq "opening tier" "$TIER" "BRONZE"

# ---------------------------------------------------------------- the order

ADDRESS="1 Test Street, Edinburgh"

if [ "$MODE" = "--fail-path" ]; then
  ORDER_QTY=$((STOCK_QTY + 5))
  EXPECTED_STATUS="CANCELLED"
  say "Placing an order for $ORDER_QTY units against $STOCK_QTY in stock (expecting an early failure)"
elif [ "$MODE" = "--compensate" ]; then
  ORDER_QTY=3
  EXPECTED_STATUS="CANCELLED"
  # no address: the saga gets all the way to CREATE_SHIPMENT before it can fail,
  # so stock is already confirmed and points already awarded when it does
  ADDRESS=""
  say "Placing an order with no delivery address (expecting a late failure and full compensation)"
else
  ORDER_QTY=3
  EXPECTED_STATUS="CONFIRMED"
  say "Placing an order for $ORDER_QTY units (expecting it to complete)"
fi

ORDER_ID=$(curl -s -X POST "$GATEWAY/api/orders" "${AUTH[@]}" -d "{
  \"customerId\":\"$CUSTOMER\",
  \"storeId\":\"$STORE\",
  \"paymentMethod\":\"CARD\",
  \"deliveryAddress\":\"$ADDRESS\",
  \"items\":[{\"productCode\":\"$SKU\",\"quantity\":$ORDER_QTY}]
}" | json "['data']['orderId']")

if [ -z "${ORDER_ID:-}" ] || [ "$ORDER_ID" = "None" ]; then
  fail "order was not accepted"
  exit 1
fi
pass "order accepted: $ORDER_ID"

say "Waiting for the saga to settle"
STATUS=""
for _ in $(seq 1 45); do
  STATUS=$(curl -s "$GATEWAY/api/orders/$ORDER_ID" "${AUTH[@]}" | json "['data']['status']")
  if [ "$STATUS" = "CONFIRMED" ] || [ "$STATUS" = "CANCELLED" ]; then break; fi
  sleep 2
done
assert_eq "order status" "$STATUS" "$EXPECTED_STATUS"

say "Saga step history"
curl -s "$GATEWAY/api/orders/$ORDER_ID/saga" "${AUTH[@]}" | python3 -c "
import sys, json
d = json.load(sys.stdin)['data']
print('  saga', d['saga']['status'], 'at', d['saga'].get('currentStep'))
for s in d['steps']:
    print('   ', s['step'], '->', s['status'], s.get('detail') or '')
" 2>/dev/null || fail "could not read saga history"

# ---------------------------------------------------------------- effects

VIEW=$(curl -s "$GATEWAY/api/orders/$ORDER_ID" "${AUTH[@]}")
FINAL_QTY=$(curl -s "$GATEWAY/api/inventory/$SKU" "${AUTH[@]}" | json "['data']['quantity']")
RESERVED=$(curl -s "$GATEWAY/api/inventory/$SKU" "${AUTH[@]}" | json "['data']['reservedQuantity']")
POINTS=$(curl -s "$GATEWAY/api/clients/$CUSTOMER" "${AUTH[@]}" | json "['data']['points']")

if [ "$MODE" = "--compensate" ]; then
  say "Checking every completed step was undone"
  assert_eq "stock restored" "$FINAL_QTY" "$STOCK_QTY"
  assert_eq "no units left reserved" "$RESERVED" "0"
  assert_eq "points reversed" "$POINTS" "0"
  REASON=$(echo "$VIEW" | json "['data']['cancellationReason']")
  case "$REASON" in
    *delivery\ address*) pass "cancellation reason recorded: $REASON" ;;
    *) fail "expected a delivery-address reason, got: $REASON" ;;
  esac
elif [ "$MODE" = "--fail-path" ]; then
  say "Checking nothing was left held or awarded"
  assert_eq "stock untouched" "$FINAL_QTY" "$STOCK_QTY"
  assert_eq "no units left reserved" "$RESERVED" "0"
  assert_eq "no points awarded" "$POINTS" "0"
  REASON=$(echo "$VIEW" | json "['data']['cancellationReason']")
  case "$REASON" in
    *Insufficient*) pass "cancellation reason recorded: $REASON" ;;
    *) fail "expected an insufficient-stock reason, got: $REASON" ;;
  esac
else
  say "Checking the order's effects landed everywhere"
  assert_eq "stock decremented" "$FINAL_QTY" "$((STOCK_QTY - ORDER_QTY))"
  assert_eq "nothing left reserved" "$RESERVED" "0"

  # 3 x 12.50 = 37.50 goods, under the 50.00 free-delivery threshold, so 4.99 delivery
  TOTAL=$(echo "$VIEW" | json "['data']['total']")
  assert_eq "order total" "$TOTAL" "42.49"

  # BRONZE earns 1 point per pound, floored
  assert_eq "loyalty points" "$POINTS" "42"

  SHIPMENT=$(echo "$VIEW" | json "['data']['shipmentStatus']")
  case "$SHIPMENT" in
    CREATED|DISPATCHED|DELIVERED) pass "shipment status: $SHIPMENT" ;;
    *) fail "expected a shipment, got: $SHIPMENT" ;;
  esac

  say "Checking the analytics rollup consumed the same event"
  UNITS=""
  for _ in $(seq 1 15); do
    UNITS=$(curl -s "$GATEWAY/api/analytics/top-sellers?limit=50" "${AUTH[@]}" | python3 -c "
import sys, json
rows = json.load(sys.stdin)['data']
print(next((r['unitsSold'] for r in rows if r['productCode'] == '$SKU'), ''))
" 2>/dev/null)
    [ -n "$UNITS" ] && break
    sleep 2
  done
  assert_eq "units rolled up" "$UNITS" "$ORDER_QTY"

  say "Checking the notification service reacted"
  NOTE=$(curl -s "$GATEWAY/api/notifications?recipient=customer:$CUSTOMER" "${AUTH[@]}" | json "['data'][0]['type']")
  assert_eq "customer notification" "$NOTE" "ORDER_CONFIRMED"
fi

# ---------------------------------------------------------------- federated graph

say "Querying the federated graph (one request, five subgraphs)"
GRAPH_RESULT=$(curl -s -X POST "$GRAPH/graphql" \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d "{\"query\":\"{ order(orderId: \\\"$ORDER_ID\\\") { orderId status total customerName items { productCode quantity unitPrice } shipment { status carrier trackingReference } financeRequest { status } } customer(customerId: \\\"$CUSTOMER\\\") { name tier points orders { orderId status } } product(productCode: \\\"$SKU\\\") { productName basePrice quantity availableQuantity unitsSold revenue } }\"}")

echo "$GRAPH_RESULT" | python3 -m json.tool 2>/dev/null | head -40

GRAPH_STATUS=$(echo "$GRAPH_RESULT" | json "['data']['order']['status']")
assert_eq "graph: order status" "$GRAPH_STATUS" "$EXPECTED_STATUS"

GRAPH_TIER=$(echo "$GRAPH_RESULT" | json "['data']['customer']['tier']")
assert_eq "graph: customer tier (client subgraph)" "$GRAPH_TIER" "BRONZE"

GRAPH_STOCK=$(echo "$GRAPH_RESULT" | json "['data']['product']['availableQuantity']")
if [ "$MODE" = "--fail-path" ] || [ "$MODE" = "--compensate" ]; then
  assert_eq "graph: available stock (inventory subgraph)" "$GRAPH_STOCK" "$STOCK_QTY"
else
  assert_eq "graph: available stock (inventory subgraph)" "$GRAPH_STOCK" "$((STOCK_QTY - ORDER_QTY))"
fi

# ---------------------------------------------------------------- result

say "Result"
if [ "$FAILURES" -eq 0 ]; then
  printf '  \033[32mall checks passed\033[0m (%s)\n\n' "${MODE:-happy path}"
  exit 0
fi
printf '  \033[31m%d check(s) failed\033[0m (%s)\n\n' "$FAILURES" "${MODE:-happy path}"
exit 1
