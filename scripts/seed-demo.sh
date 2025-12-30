#!/usr/bin/env bash
# Seeds a running stack with a demo dataset: a Scottish-leaning catalogue across four
# stores, a customer book, three promotions, and enough order history that the console
# has something to show.
#
#   ./scripts/seed-demo.sh            catalogue, stores, customers, promotions, 40 orders
#   ./scripts/seed-demo.sh --orders 0 reference data only, no order history
#
# Safe to re-run: anything that already exists is left alone and reported as skipped.
# Orders go through the real saga, so history accumulates on every run.
set -uo pipefail

GATEWAY="${GATEWAY_URL:-http://localhost:8080}"
ORDER_COUNT=40
[ "${1:-}" = "--orders" ] && ORDER_COUNT="${2:-0}"

say()  { printf '\n\033[1m%s\033[0m\n' "$*"; }
note() { printf '  %s\n' "$*"; }

# POST that treats a duplicate as success, because the seed is meant to be re-runnable.
# Products answer 400 for a duplicate and 400 for a malformed body alike, so the
# message is what separates "already there" from "you sent rubbish".
LAST_ERROR=""
post() {
  local path="$1" body="$2" response code
  response=$(curl -s -w '\n%{http_code}' -X POST "$GATEWAY$path" "${AUTH[@]}" -d "$body")
  code="${response##*$'\n'}"
  body="${response%$'\n'*}"

  case "$code" in
    2*) echo created ;;
    *)
      if [[ "$body" == *"already exists"* ]]; then
        echo skipped
      else
        LAST_ERROR=$(echo "$body" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("message","?"))' 2>/dev/null || echo "http $code")
        echo failed
      fi
      ;;
  esac
}

tally() {
  local label="$1" created="$2" skipped="$3" failed="$4"
  note "$label: $created created, $skipped already there${failed:+, $failed failed}"
  [ "$failed" -gt 0 ] && note "  last error: $LAST_ERROR"
  return 0
}

# ---------------------------------------------------------------- auth

say "Authenticating"
TOKEN=$(curl -s -X POST "$GATEWAY/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin123!"}' |
  python3 -c 'import sys,json; print(json.load(sys.stdin)["data"]["accessToken"])' 2>/dev/null)

if [ -z "${TOKEN:-}" ]; then
  echo "Could not authenticate against $GATEWAY. Is the stack up?" >&2
  exit 1
fi
AUTH=(-H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json')
note "authenticated as admin"

# The console can switch Enabling's auto-approval off. Put it back before placing
# orders, or every credit order sits waiting on a decision that never comes.
curl -s -o /dev/null -X PUT "$GATEWAY/api/finance-approval/config" \
  -H 'Content-Type: application/json' -d '{"autoApproveEnabled":true}'

# ---------------------------------------------------------------- catalogue
# code|name|price|store|opening stock|low-stock threshold

CATALOGUE='
GRO-1001|Murrayfield Sourdough Loaf|4.25|EDI-01|157|20
GRO-1002|North Coast Free-Range Eggs 12 Pack|3.80|GLA-02|197|25
GRO-1003|Cairngorm Smoked Cheddar 400g|6.95|MAN-01|80|12
GRO-1004|Perthshire Heather Honey 340g|7.50|LON-03|200|25
GRO-1005|Fife Oat Granola 500g|5.60|EDI-01|218|8
GRO-1006|Moray Sea Salt Crisps 150g|2.35|GLA-02|181|25
GRO-1007|Borders Raspberry Preserve 340g|4.90|MAN-01|199|8
GRO-1008|Isle of Skye Mineral Water 6x500ml|4.75|LON-03|96|10
GRO-1009|Loch Lomond Roasted Coffee 250g|8.90|EDI-01|134|8
GRO-1010|Hebridean Dark Chocolate 70%|3.40|GLA-02|121|10
HOM-2001|Clyde Cotton Bath Towel - Slate|18.00|MAN-01|74|10
HOM-2002|Lothian Linen Tea Towel Set|12.50|LON-03|114|25
HOM-2003|Caledonia Soy Candle - Cedar|16.75|EDI-01|199|10
HOM-2004|Forth Glass Storage Jar 1.2L|9.25|GLA-02|189|15
HOM-2005|Highland Wool Throw - Oatmeal|64.00|MAN-01|179|20
HOM-2006|Tay Bamboo Chopping Board|22.50|LON-03|83|25
HOM-2007|Lochside Ceramic Mug - Moss|8.50|EDI-01|199|12
HOM-2008|Royal Mile Picture Frame 8x10|14.00|GLA-02|135|20
ELE-3001|Aster Wireless Earbuds|39.99|MAN-01|106|8
ELE-3002|Orion USB-C Charging Hub|29.50|LON-03|161|15
ELE-3003|Mica Compact Bluetooth Speaker|54.00|EDI-01|92|12
ELE-3004|Northstar Smart Plug Twin Pack|24.95|GLA-02|84|8
ELE-3005|Kestrel Noise Cancelling Headphones|119.00|MAN-01|82|8
ELE-3006|Forth 10,000mAh Power Bank|32.00|LON-03|212|8
OUT-4001|Pentland Waterproof Daypack 18L|48.00|EDI-01|98|8
OUT-4002|Ben Nevis Insulated Flask 750ml|21.00|GLA-02|73|15
OUT-4003|Tweed Trail Fleece - Navy|58.00|MAN-01|160|12
OUT-4004|Cairn LED Head Torch|17.50|LON-03|143|12
OUT-4005|Loch Earn Picnic Blanket|35.00|EDI-01|133|8
OUT-4006|Glenmore Walking Poles Pair|44.00|GLA-02|87|20
BAB-5001|Heather & Pine Baby Sleepsuit 0-3m|15.00|MAN-01|184|10
BAB-5002|Meadow Organic Muslin 3 Pack|11.50|LON-03|87|8
'

say "Catalogue"
c=0 s=0 f=0
while IFS='|' read -r code name price store qty threshold; do
  [ -z "$code" ] && continue
  case "$(post /api/pricing/products "{\"productCode\":\"$code\",\"productName\":\"$name\",\"basePrice\":$price}")" in
    created) c=$((c+1)) ;;
    skipped) s=$((s+1)) ;;
    *) f=$((f+1)) ;;
  esac
done <<< "$CATALOGUE"
tally "products" $c $s $f

say "Stock across EDI-01, GLA-02, MAN-01 and LON-03"
c=0 s=0 f=0
while IFS='|' read -r code name price store qty threshold; do
  [ -z "$code" ] && continue
  case "$(post /api/inventory "{\"productCode\":\"$code\",\"quantity\":$qty,\"lowStockThreshold\":$threshold,\"storeId\":\"$store\"}")" in
    created) c=$((c+1)) ;;
    skipped) s=$((s+1)) ;;
    *) f=$((f+1)) ;;
  esac
done <<< "$CATALOGUE"
tally "inventory rows" $c $s $f

# ---------------------------------------------------------------- customers

CUSTOMERS='
Aisha Murray|Callum Morrison|Chloe Gibson|Eilidh Douglas|Fraser Wilson|Georgia Bennett
Hamish Stewart|Imogen Thomson|Isla Fleming|Jack Graham|Kirsty McKenzie|Lewis MacLeod
Maisie Robertson|Megan Ross|Niamh Campbell|Owen Anderson|Rebecca Duncan|Ross Fraser
Sophie Paterson|Alistair Hunter|Amelia Murray|Ben Morrison|Catriona Gibson|Dylan Douglas
Ella Wilson|Finlay Bennett|Holly Stewart|James Thomson|Lauren Fleming|Michael Graham
Orla McKenzie|Rory MacLeod|Sarah Robertson|Thomas Ross|Victoria Campbell|William Anderson
'

say "Customer book"
DOMAINS=(gmail.com outlook.com yahoo.co.uk proton.me)
c=0 s=0 f=0 n=0
while read -r line; do
  [ -z "$line" ] && continue
  IFS='|' read -ra names <<< "$line"
  for name in "${names[@]}"; do
    n=$((n+1))
    id=$(printf 'CUST-2026-%04d' "$n")
    email="$(echo "$name" | tr '[:upper:] ' '[:lower:].')@${DOMAINS[$((n % 4))]}"
    case "$(post /api/clients "{\"customerId\":\"$id\",\"name\":\"$name\",\"email\":\"$email\"}")" in
      created) c=$((c+1)) ;;
      skipped) s=$((s+1)) ;;
      *) f=$((f+1)) ;;
    esac
  done
done <<< "$CUSTOMERS"
tally "customers" $c $s $f
CUSTOMER_TOTAL=$n

# ---------------------------------------------------------------- promotions

say "Promotions"
TOMORROW=$(date -u -d '+90 days' +%Y-%m-%dT00:00:00 2>/dev/null || date -u -v+90d +%Y-%m-%dT00:00:00)
YESTERDAY=$(date -u -d '-1 day' +%Y-%m-%dT00:00:00 2>/dev/null || date -u -v-1d +%Y-%m-%dT00:00:00)

c=0 s=0 f=0
for promo in \
  "SPRING-BREAKFAST|Breakfast three for two|THREE_FOR_TWO|GRO-1001,GRO-1002,GRO-1005" \
  "HOME-WEEKEND|Home weekend buy one get one|BOGO|HOM-2003,HOM-2007" \
  "FREE-DELIVERY-50|Free delivery over £50|FREE_DELIVERY|"
do
  IFS='|' read -r code name type products <<< "$promo"
  case "$(post /api/pricing/promotions "{\"promotionCode\":\"$code\",\"promotionName\":\"$name\",\"promotionType\":\"$type\",\"applicableProductCodes\":\"$products\",\"startDate\":\"$YESTERDAY\",\"endDate\":\"$TOMORROW\"}")" in
    created) c=$((c+1)) ;;
    skipped) s=$((s+1)) ;;
    *) f=$((f+1)) ;;
  esac
done
tally "promotions" $c $s $f

# ---------------------------------------------------------------- order history

if [ "$ORDER_COUNT" -gt 0 ]; then
  say "Placing $ORDER_COUNT orders through the saga"

  # ponytail: fire and forget. Each order is accepted immediately and settled
  # asynchronously, so there is nothing useful to wait on per order.
  SKUS=(GRO-1001 GRO-1003 GRO-1005 GRO-1009 HOM-2003 HOM-2007 HOM-2001 ELE-3001 ELE-3004 OUT-4002 OUT-4004 BAB-5002)
  STORES=(EDI-01 GLA-02 MAN-01 LON-03)
  placed=0
  for i in $(seq 1 "$ORDER_COUNT"); do
    cust=$(printf 'CUST-2026-%04d' $(( (RANDOM % CUSTOMER_TOTAL) + 1 )))
    sku=${SKUS[$((RANDOM % ${#SKUS[@]}))]}
    store=${STORES[$((RANDOM % ${#STORES[@]}))]}
    qty=$(( (RANDOM % 3) + 1 ))
    if curl -s -o /dev/null -X POST "$GATEWAY/api/orders" "${AUTH[@]}" -d "{
      \"customerId\":\"$cust\",
      \"storeId\":\"$store\",
      \"paymentMethod\":\"CARD\",
      \"deliveryAddress\":\"$((RANDOM % 200 + 1)) Dundas Street, Edinburgh EH3\",
      \"items\":[{\"productCode\":\"$sku\",\"quantity\":$qty}]
    }"; then placed=$((placed+1)); fi
  done
  note "$placed orders accepted; the saga settles them in the background"

  # one order that fails late, so the console has a compensated saga to show
  curl -s -o /dev/null -X POST "$GATEWAY/api/orders" "${AUTH[@]}" -d "{
    \"customerId\":\"CUST-2026-0007\",
    \"storeId\":\"EDI-01\",
    \"paymentMethod\":\"CARD\",
    \"deliveryAddress\":\"\",
    \"items\":[{\"productCode\":\"GRO-1003\",\"quantity\":2}]
  }"
  note "plus one order with no delivery address, which compensates"

  # ------------------------------------------------------------ loyalty tiers
  # Tiers are earned, not set: SILVER at 500 points, GOLD at 2000, PLATINUM at
  # 5000, and the multiplier climbs with the tier. So spend the customers up.
  say "Spending three customers up the loyalty tiers"

  bulk_orders() {
    local customer="$1" count="$2" sku="$3" qty="$4"
    for _ in $(seq 1 "$count"); do
      curl -s -o /dev/null -X POST "$GATEWAY/api/orders" "${AUTH[@]}" -d "{
        \"customerId\":\"$customer\",
        \"storeId\":\"MAN-01\",
        \"paymentMethod\":\"CARD\",
        \"deliveryAddress\":\"22 Buchanan Street, Glasgow G1 3HL\",
        \"items\":[{\"productCode\":\"$sku\",\"quantity\":$qty}]
      }"
    done
  }

  bulk_orders CUST-2026-0009 12 ELE-3005 4   # Isla Fleming     -> PLATINUM
  bulk_orders CUST-2026-0015 8  HOM-2005 5   # Niamh Campbell   -> GOLD
  bulk_orders CUST-2026-0021 2  OUT-4003 5   # Amelia Murray    -> SILVER
  note "placed; tiers land once the sagas award the points"

  # ------------------------------------------------------------ finance queue
  # Credit over the £1,000 threshold is the only thing that routes through finance.
  say "Credit orders over the £1,000 threshold"
  for customer in CUST-2026-0002 CUST-2026-0012 CUST-2026-0030; do
    curl -s -o /dev/null -X POST "$GATEWAY/api/orders" "${AUTH[@]}" -d "{
      \"customerId\":\"$customer\",
      \"storeId\":\"EDI-01\",
      \"paymentMethod\":\"CREDIT\",
      \"deliveryAddress\":\"9 Princes Street, Edinburgh EH2 2AN\",
      \"items\":[{\"productCode\":\"ELE-3005\",\"quantity\":10}]
    }"
  done
  note "3 credit orders placed, each needing finance approval"
fi

# ---------------------------------------------------------------- approvals queue
# The Enabling simulator auto-approves anything under its own threshold, so small
# requests become decision history on their own. Only the ones above it escalate
# and sit in the queue waiting on a human.
LIMIT=$(curl -s "$GATEWAY/api/finance-approval/config" |
  python3 -c 'import sys,json; print(json.load(sys.stdin)["approvalThreshold"])' 2>/dev/null || echo 50000)

raise() {
  curl -s -X POST "$GATEWAY/api/finance/approve" "${AUTH[@]}" \
    -d "{\"customerId\":\"$1\",\"amount\":$2,\"purpose\":\"$3\"}" |
    python3 -c 'import sys,json; print(json.load(sys.stdin)["data"]["requestId"])' 2>/dev/null
}

say "Finance approval history"

# Every request gets a terminal answer: Enabling approves under its limit and rejects
# over it, and if Enabling cannot be reached the fallback declines, because no answer
# is never an approval. Nothing sits pending by design, so seed the decision history
# on both sides of the limit rather than a queue that cannot exist.
for req in \
  "CUST-2026-0004|2450.00|Trade account for Cairngorm range restock" \
  "CUST-2026-0011|1875.50|Corporate gifting, Q3" \
  "CUST-2026-0027|1150.00|Bulk order of Hebridean chocolate" \
  "CUST-2026-0031|41250.00|Winter range, Cairngorm stores" \
  "CUST-2026-0018|68400.00|Store fit-out, Glasgow Buchanan Street" \
  "CUST-2026-0033|92500.00|Wholesale contract, Highland Wool" \
  "CUST-2026-0025|113000.00|New store opening, Aberdeen"
do
  IFS='|' read -r customer amount purpose <<< "$req"
  raise "$customer" "$amount" "$purpose" > /dev/null
done

stats=$(curl -s "$GATEWAY/api/finance/queue-stats" "${AUTH[@]}" |
  python3 -c 'import sys,json; d=json.load(sys.stdin)["data"]; print(d["totalApproved"], "approved,", d["totalRejected"], "rejected")' 2>/dev/null)
note "7 raised against a £${LIMIT%.*} limit; $stats to date"

# ---------------------------------------------------------------- low stock
# Deduct against whatever is on hand now, because the order history above has already
# moved these lines, so a fixed quantity would just bounce off.
say "Drawing stock down under the reorder threshold"
low=0
for sku in OUT-4002 GRO-1008 HOM-2001 ELE-3002; do
  read -r qty threshold <<< "$(curl -s "$GATEWAY/api/inventory/$sku" "${AUTH[@]}" |
    python3 -c 'import sys,json; d=json.load(sys.stdin)["data"]; print(d["quantity"], d["lowStockThreshold"])' 2>/dev/null)"
  [ -z "${qty:-}" ] && continue

  # land two under the threshold, which is where a reorder would trigger
  drop=$(( qty - threshold + 2 ))
  if [ "$drop" -gt 0 ]; then
    code=$(curl -s -o /dev/null -w '%{http_code}' -X POST \
      "$GATEWAY/api/inventory/$sku/deduct?quantity=$drop" "${AUTH[@]}")
    [ "$code" = "200" ] && low=$((low+1))
  fi
done
total_low=$(curl -s "$GATEWAY/api/inventory/low-stock" "${AUTH[@]}" |
  python3 -c 'import sys,json; print(len(json.load(sys.stdin)["data"]))' 2>/dev/null)
note "$low lines drawn down; $total_low below their reorder threshold in total"

# ---------------------------------------------------------------- read traffic
# The overview reads the gateway's breakers, and a breaker only reports a failure rate
# once it has seen minimumNumberOfCalls; its window then holds the last 100.
#
# Firing the same dozen reads at every route filled every window to exactly the same
# depth, so the console showed one number repeated down the page, which is the one thing
# a real estate never looks like. Put the traffic a trading day actually produces through
# it instead: the catalogue and stock are read constantly, notifications hardly at all,
# and orders need nothing here because the history above already went through that route.
# The rates the console shows are still measured from these calls, never asserted.
say "Putting a trading day's read traffic through the gateway"

TRAFFIC='
/api/pricing/products|47
/api/analytics/top-sellers?limit=1|31
/api/fulfilment/shipments|23
/api/inventory?limit=1|19
/api/finance/pending|13
/api/notifications|29
/api/clients|9
'

# ponytail: sequential. Firing dozens at once risks a self-inflicted timeout, and a
# breaker recording a failure the seed caused would be worse than a slow seed.
reads=0
while IFS='|' read -r path calls; do
  [ -z "$path" ] && continue
  for _ in $(seq 1 "$calls"); do
    curl -s -o /dev/null "$GATEWAY$path" "${AUTH[@]}"
    reads=$((reads+1))
  done
done <<< "$TRAFFIC"

for _ in $(seq 1 26); do
  curl -s -o /dev/null -X POST "$GATEWAY/graphql" "${AUTH[@]}" \
    -d '{"query":"{ products { productCode } }"}'
  reads=$((reads+1))
done
note "$reads reads placed across the routes"

breakers=$(curl -s "$GATEWAY/actuator/circuitbreakers" |
  python3 -c 'import sys,json; d=json.load(sys.stdin)["circuitBreakers"]; print(sum(1 for b in d.values() if b["failureRate"] != "-1.0%"), "of", len(d))' 2>/dev/null)
note "$breakers breakers now reporting a failure rate"

say "Done"
note "console:  http://localhost:8000"
note "sign in:  admin / Admin123!"
