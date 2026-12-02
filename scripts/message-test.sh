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

echo "=== 等待网关就绪 ==="
for _ in $(seq 1 60); do
  CODE="$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/health" || true)"
  if [ "$CODE" = "200" ]; then break; fi
  sleep 2
done

ADMIN_JSON="$(curl -s -X POST "$BASE/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"password"}')"
ADMIN_TOKEN="$(printf '%s' "$ADMIN_JSON" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
[ -n "$ADMIN_TOKEN" ] || { echo "admin login failed: $ADMIN_JSON"; exit 1; }

RESIDENT_JSON="$(curl -s -X POST "$BASE/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}')"
RESIDENT_TOKEN="$(printf '%s' "$RESIDENT_JSON" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
[ -n "$RESIDENT_TOKEN" ] || { echo "resident login failed: $RESIDENT_JSON"; exit 1; }

echo
echo "=== 1. 创建测试商品 ==="
PRODUCT_JSON="$(curl -s -X POST "$BASE/api/products" \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' \
  -d "{\"name\":\"异步销量测试商品_$(date +%s%N)\",\"price\":9.9,\"stock\":50}")"
echo "$PRODUCT_JSON"
PRODUCT_ID="$(printf '%s' "$PRODUCT_JSON" | json_field id)"
[ -n "$PRODUCT_ID" ] || { echo "商品创建失败"; exit 1; }

echo
echo "=== 2. 记录异步销量初始值 ==="
BEFORE_JSON="$(curl -s "$BASE/api/products/$PRODUCT_ID/sales" \
  -H "Authorization: Bearer $RESIDENT_TOKEN")"
echo "$BEFORE_JSON"
BEFORE="$(printf '%s' "$BEFORE_JSON" | json_field soldQuantity)"
[ -n "$BEFORE" ] || { echo "销量接口不可用"; exit 1; }

echo
echo "=== 3. 下单，触发 OrderCreated 事件 ==="
ORDER_JSON="$(curl -s -X POST "$BASE/api/orders" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" \
  -H 'Content-Type: application/json' \
  -d "{\"userId\":1,\"productId\":$PRODUCT_ID,\"quantity\":2}")"
echo "$ORDER_JSON"
ORDER_ID="$(printf '%s' "$ORDER_JSON" | json_field id)"
[ -n "$ORDER_ID" ] || { echo "下单失败"; exit 1; }

echo
echo "=== 4. 等待异步消费者更新销量 ==="
EXPECTED=$((BEFORE + 2))
AFTER="$BEFORE"
for _ in $(seq 1 30); do
  AFTER_JSON="$(curl -s "$BASE/api/products/$PRODUCT_ID/sales" \
    -H "Authorization: Bearer $RESIDENT_TOKEN")"
  AFTER="$(printf '%s' "$AFTER_JSON" | json_field soldQuantity)"
  [ "$AFTER" = "$EXPECTED" ] && break
  sleep 1
done
echo "before=$BEFORE expected=$EXPECTED after=$AFTER"
check "订单事件异步累计销量" "$AFTER" "$EXPECTED"
check "订单创建返回 id" "$([ -n "$ORDER_ID" ] && echo yes || echo no)" "yes"

echo
echo "=== 5. RabbitMQ 队列状态 ==="
if command -v docker >/dev/null 2>&1; then
  docker compose exec -T rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged 2>/dev/null \
    | grep -E 'grocery.order.created.queue|name' || true
else
  echo "docker CLI 不可用，跳过队列状态检查"
fi

echo
if [ "$FAIL" -ne 0 ]; then
  echo "=== 异步消息测试失败: FAIL=$FAIL ==="
  exit 1
fi
echo "=== 异步消息测试全部通过 ==="
