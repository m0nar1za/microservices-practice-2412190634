#!/usr/bin/env bash
set -euo pipefail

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

echo "=== 1. 商品分类与搜索 ==="
PRODUCT_NAME="第三优先级商品_$(date +%s%N)"
PRODUCT_JSON="$(curl -s -X POST "$BASE/api/products" \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d "{\"name\":\"$PRODUCT_NAME\",\"price\":9.9,\"stock\":10,\"category\":\"蔬菜\"}")"
echo "$PRODUCT_JSON"
PRODUCT_ID="$(printf '%s' "$PRODUCT_JSON" | json_field id)"
[ -n "$PRODUCT_ID" ] || { echo "商品创建失败"; exit 1; }
SEARCH_JSON="$(curl -s -G "$BASE/api/products" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" \
  --data-urlencode 'category=蔬菜' --data-urlencode "keyword=$PRODUCT_NAME")"
FOUND="$(printf '%s' "$SEARCH_JSON" | python3 -c 'import sys,json; d=json.load(sys.stdin); print(any(str(p.get("id"))=="'"$PRODUCT_ID"'" for p in d))')"
check "分类+关键词能查到商品" "$FOUND" "True"

echo
echo "=== 2. 购物车 ==="
CART_JSON="$(curl -s -X POST "$BASE/api/cart" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" -H 'Content-Type: application/json' \
  -d "{\"userId\":1,\"productId\":$PRODUCT_ID,\"quantity\":2}")"
echo "$CART_JSON"
CART_ID="$(printf '%s' "$CART_JSON" | json_field id)"
check "购物车初始数量" "$(printf '%s' "$CART_JSON" | json_field quantity)" "2"
curl -s -X PUT "$BASE/api/cart/$CART_ID?quantity=3" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" | json_field quantity | grep -qx '3'
echo "PASS  购物车数量更新为 3"
curl -s -X DELETE "$BASE/api/cart/$CART_ID" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" | grep -q 'deleted'
echo "PASS  购物车删除成功"

echo
echo "=== 3. 取消订单并回补库存 ==="
ORDER_JSON="$(curl -s -X POST "$BASE/api/orders" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" -H 'Content-Type: application/json' \
  -d "{\"userId\":1,\"productId\":$PRODUCT_ID,\"quantity\":2}")"
echo "$ORDER_JSON"
ORDER_ID="$(printf '%s' "$ORDER_JSON" | json_field id)"
STOCK_AFTER_ORDER="$(curl -s "$BASE/api/products/$PRODUCT_ID" -H "Authorization: Bearer $RESIDENT_TOKEN" | json_field stock)"
check "下单后库存" "$STOCK_AFTER_ORDER" "8"
CANCEL_JSON="$(curl -s -X POST "$BASE/api/orders/$ORDER_ID/cancel" \
  -H "Authorization: Bearer $RESIDENT_TOKEN")"
echo "$CANCEL_JSON"
check "取消后订单状态" "$(printf '%s' "$CANCEL_JSON" | json_field status)" "CANCELLED"
STOCK_AFTER_CANCEL="$(curl -s "$BASE/api/products/$PRODUCT_ID" -H "Authorization: Bearer $RESIDENT_TOKEN" | json_field stock)"
check "取消后库存回补" "$STOCK_AFTER_CANCEL" "10"

echo
echo "=== 4. 支付后自提核销 ==="
PICKUP_ORDER="$(curl -s -X POST "$BASE/api/orders" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" -H 'Content-Type: application/json' \
  -d "{\"userId\":1,\"productId\":$PRODUCT_ID,\"quantity\":1}")"
PICKUP_ORDER_ID="$(printf '%s' "$PICKUP_ORDER" | json_field id)"
PICKUP_CODE="$(printf '%s' "$PICKUP_ORDER" | json_field pickupCode)"
AMOUNT="$(printf '%s' "$PICKUP_ORDER" | json_field totalAmount)"
PAYMENT_JSON="$(curl -s -X POST "$BASE/api/payments" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" -H 'Content-Type: application/json' \
  -d "{\"orderId\":$PICKUP_ORDER_ID,\"userId\":1,\"amount\":$AMOUNT}")"
PAYMENT_ID="$(printf '%s' "$PAYMENT_JSON" | json_field id)"
curl -s -X POST "$BASE/api/payments/$PAYMENT_ID/pay" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" >/dev/null
for _ in $(seq 1 20); do
  STATUS="$(curl -s "$BASE/api/orders/$PICKUP_ORDER_ID" -H "Authorization: Bearer $RESIDENT_TOKEN" | json_field status)"
  [ "$STATUS" = "PAID" ] && break
  sleep 1
done
check "支付后订单状态" "$STATUS" "PAID"
PICKUP_JSON="$(curl -s -X POST "$BASE/api/orders/$PICKUP_ORDER_ID/pickup?pickupCode=$PICKUP_CODE" \
  -H "Authorization: Bearer $RESIDENT_TOKEN")"
echo "$PICKUP_JSON"
check "核销后订单状态" "$(printf '%s' "$PICKUP_JSON" | json_field status)" "PICKED_UP"

echo
echo "=== 5. 用户地址 ==="
ADDRESS_JSON="$(curl -s -X POST "$BASE/api/users/1/addresses" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" -H 'Content-Type: application/json' \
  -d '{"receiver":"测试用户","phone":"13800000000","detail":"浙江省杭州市测试路1号","defaultAddress":true}')"
echo "$ADDRESS_JSON"
ADDRESS_ID="$(printf '%s' "$ADDRESS_JSON" | json_field id)"
ADDRESS_COUNT="$(curl -s "$BASE/api/users/1/addresses" -H "Authorization: Bearer $RESIDENT_TOKEN" | python3 -c 'import sys,json; print(len(json.load(sys.stdin)))')"
[ "$ADDRESS_COUNT" -ge 1 ] && echo "PASS  地址列表可查询 (count=$ADDRESS_COUNT)" || { echo "FAIL  地址列表为空"; FAIL=$((FAIL + 1)); }
curl -s -X DELETE "$BASE/api/users/1/addresses/$ADDRESS_ID" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" | grep -q 'deleted'
echo "PASS  地址删除成功"

echo
if [ "$FAIL" -ne 0 ]; then
  echo "=== 第三优先级测试失败: FAIL=$FAIL ==="
  exit 1
fi
echo "=== 第三优先级测试全部通过 ==="
