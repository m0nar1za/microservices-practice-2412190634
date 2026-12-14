#!/usr/bin/env bash
set -euo pipefail

BASE="${GATEWAY_BASE:-http://localhost:8080}"
json_field() {
  python3 -c 'import sys,json; print(json.load(sys.stdin).get("'"$1"'",""))'
}
TOKEN="$(curl -s -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}' | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
ADMIN="$(curl -s -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"password"}' | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
PRODUCT="$(curl -s -X POST "$BASE/api/products" \
  -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d "{\"name\":\"超时关单测试_$(date +%s%N)\",\"price\":5.0,\"stock\":10,\"category\":\"测试\"}")"
PRODUCT_ID="$(printf '%s' "$PRODUCT" | json_field id)"
ORDER="$(curl -s -X POST "$BASE/api/orders" \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"userId\":1,\"productId\":$PRODUCT_ID,\"quantity\":2}")"
ORDER_ID="$(printf '%s' "$ORDER" | json_field id)"
echo "created orderId=$ORDER_ID"

DB_PASS="$(grep '^MYSQL_ROOT_PASSWORD=' .env | cut -d= -f2)"
docker exec -e MYSQL_PWD="$DB_PASS" grocery-microservices-order-db-1 \
  mysql -uroot order_db -e "UPDATE orders SET created_at='2020-01-01T00:00:00Z' WHERE id=$ORDER_ID;"

STATUS=""
for _ in $(seq 1 90); do
  STATUS="$(curl -s "$BASE/api/orders/$ORDER_ID" -H "Authorization: Bearer $TOKEN" | json_field status)"
  [ "$STATUS" = "CANCELLED" ] && break
  sleep 1
done
echo "status=$STATUS"
[ "$STATUS" = "CANCELLED" ] || { echo "FAIL timeout order not cancelled"; exit 1; }
STOCK="$(curl -s "$BASE/api/products/$PRODUCT_ID" -H "Authorization: Bearer $TOKEN" | json_field stock)"
[ "$STOCK" = "10" ] || { echo "FAIL stock not restored: $STOCK"; exit 1; }
echo "PASS 超时关单并回补库存"
