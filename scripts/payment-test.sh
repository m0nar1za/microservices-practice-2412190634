#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

BASE="${GATEWAY_BASE:-http://localhost:8080}"
FAIL=0

json_field() {
  python3 -c 'import sys,json; print(json.load(sys.stdin).get("'"$1"'",""))'
}

check() {
  local name="$1" actual="$2" expected="$3"
  if [ "$actual" = "$expected" ]; then
    echo "PASS  $name ($actual)"
  else
    echo "FAIL  $name (expected $expected, got $actual)"
    FAIL=$((FAIL + 1))
  fi
}

for _ in $(seq 1 60); do
  [ "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/health" || true)" = "200" ] && break
  sleep 2
done

ADMIN_TOKEN="$(curl -s -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"password"}' | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
RESIDENT_TOKEN="$(curl -s -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}' | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
[ -n "$ADMIN_TOKEN" ] || { echo "admin 登录失败"; exit 1; }
[ -n "$RESIDENT_TOKEN" ] || { echo "resident 登录失败"; exit 1; }

echo "=== 1. 创建商品和订单 ==="
PRODUCT_JSON="$(curl -s -X POST "$BASE/api/products" \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d "{\"name\":\"支付测试商品_$(date +%s%N)\",\"price\":12.5,\"stock\":20}")"
echo "$PRODUCT_JSON"
PRODUCT_ID="$(printf '%s' "$PRODUCT_JSON" | json_field id)"
[ -n "$PRODUCT_ID" ] || { echo "商品创建失败"; exit 1; }

ORDER_JSON="$(curl -s -X POST "$BASE/api/orders" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" -H 'Content-Type: application/json' \
  -d "{\"userId\":1,\"productId\":$PRODUCT_ID,\"quantity\":2}")"
echo "$ORDER_JSON"
ORDER_ID="$(printf '%s' "$ORDER_JSON" | json_field id)"
AMOUNT="$(printf '%s' "$ORDER_JSON" | json_field totalAmount)"
STATUS="$(printf '%s' "$ORDER_JSON" | json_field status)"
check "订单初始状态" "$STATUS" "CREATED"
[ -n "$ORDER_ID" ] || { echo "订单创建失败"; exit 1; }

echo
echo "=== 2. 创建支付并支付 ==="
PAYMENT_JSON="$(curl -s -X POST "$BASE/api/payments" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" -H 'Content-Type: application/json' \
  -d "{\"orderId\":$ORDER_ID,\"userId\":1,\"amount\":$AMOUNT}")"
echo "$PAYMENT_JSON"
PAYMENT_ID="$(printf '%s' "$PAYMENT_JSON" | json_field id)"
check "支付初始状态" "$(printf '%s' "$PAYMENT_JSON" | json_field status)" "PENDING"
[ -n "$PAYMENT_ID" ] || { echo "支付创建失败"; exit 1; }

PAID_JSON="$(curl -s -X POST "$BASE/api/payments/$PAYMENT_ID/pay" \
  -H "Authorization: Bearer $RESIDENT_TOKEN")"
echo "$PAID_JSON"
check "支付成功状态" "$(printf '%s' "$PAID_JSON" | json_field status)" "SUCCESS"

echo
echo "=== 3. 等待订单状态变为 PAID ==="
ORDER_STATUS=""
for _ in $(seq 1 20); do
  ORDER_NOW="$(curl -s "$BASE/api/orders/$ORDER_ID" -H "Authorization: Bearer $RESIDENT_TOKEN")"
  ORDER_STATUS="$(printf '%s' "$ORDER_NOW" | json_field status)"
  [ "$ORDER_STATUS" = "PAID" ] && break
  sleep 1
done
echo "orderId=$ORDER_ID status=$ORDER_STATUS"
check "支付事件更新订单状态" "$ORDER_STATUS" "PAID"

echo
if [ "$FAIL" -ne 0 ]; then
  echo "=== 支付测试失败: FAIL=$FAIL ==="
  exit 1
fi
echo "=== 支付测试全部通过 ==="
