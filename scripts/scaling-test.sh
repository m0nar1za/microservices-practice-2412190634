#!/usr/bin/env bash
set -uo pipefail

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

wait_gateway() {
  local code="000"
  for _ in $(seq 1 60); do
    code="$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/health" || true)"
    [ "$code" = "200" ] && return 0
    sleep 2
  done
  echo "网关未就绪: $code"
  return 1
}

login() {
  local username="$1"
  curl -s -X POST "$BASE/api/auth/login" \
    -H 'Content-Type: application/json' \
    -d "{\"username\":\"$username\",\"password\":\"password\"}" \
    | sed -n 's/.*"token":"\([^"]*\)".*/\1/p'
}

current_order_instance() {
  curl -s "$BASE/api/orders/instance" \
    -H "Authorization: Bearer $RESIDENT_TOKEN" \
    | json_field instanceId
}

create_product() {
  local json
  json="$(curl -s -X POST "$BASE/api/products" \
    -H "Authorization: Bearer $ADMIN_TOKEN" \
    -H 'Content-Type: application/json' \
    -d "{\"name\":\"扩容验证商品_$(date +%s%N)\",\"price\":9.9,\"stock\":50}")"
  printf '%s' "$json" | json_field id
}

create_order() {
  local product_id="$1"
  curl -s -X POST "$BASE/api/orders" \
    -H "Authorization: Bearer $RESIDENT_TOKEN" \
    -H 'Content-Type: application/json' \
    -d "{\"userId\":1,\"productId\":$product_id,\"quantity\":1}"
}

get_order() {
  curl -s "$BASE/api/orders/$1" \
    -H "Authorization: Bearer $RESIDENT_TOKEN"
}

wait_for_instance() {
  local expected="$1"
  local actual=""
  for _ in $(seq 1 30); do
    actual="$(current_order_instance)"
    [ "$actual" = "$expected" ] && return 0
    sleep 2
  done
  echo "等待订单实例 $expected 超时，当前 $actual"
  return 1
}

wait_gateway || exit 1
ADMIN_TOKEN="$(login admin)"
RESIDENT_TOKEN="$(login resident)"
[ -n "$ADMIN_TOKEN" ] || { echo "admin 登录失败"; exit 1; }
[ -n "$RESIDENT_TOKEN" ] || { echo "resident 登录失败"; exit 1; }

echo "=== 准备：构建并启动两个订单实例（随后回到单实例基线）==="
docker compose up -d --build order-service order-service-2 >/dev/null 2>&1 || true
docker compose stop order-service-2 >/dev/null 2>&1 || true
docker compose up -d order-service >/dev/null 2>&1 || true
wait_for_instance order-1 || exit 1

PRODUCT_ID="$(create_product)"
[ -n "$PRODUCT_ID" ] || { echo "创建测试商品失败"; exit 1; }
echo "测试商品 productId=$PRODUCT_ID"

echo
echo "=== 1. 单实例基线：新建一条业务记录 ==="
BASE_ORDER_JSON="$(create_order "$PRODUCT_ID")"
echo "$BASE_ORDER_JSON"
BASE_ORDER_ID="$(printf '%s' "$BASE_ORDER_JSON" | json_field id)"
BASE_INSTANCE="$(printf '%s' "$BASE_ORDER_JSON" | json_field orderInstanceId)"
BASE_PRODUCT="$(printf '%s' "$BASE_ORDER_JSON" | json_field productId)"
BASE_QUANTITY="$(printf '%s' "$BASE_ORDER_JSON" | json_field quantity)"
check "基线写入实例" "$BASE_INSTANCE" "order-1"
[ -n "$BASE_ORDER_ID" ] || { echo "基线订单没有 id"; exit 1; }
echo "baseline orderId=$BASE_ORDER_ID productId=$BASE_PRODUCT quantity=$BASE_QUANTITY"

echo
echo "=== 2. 扩容到两个实例 ==="
docker compose up -d order-service order-service-2 >/dev/null 2>&1 || true
SEEN_1=""
SEEN_2=""
for _ in $(seq 1 30); do
  CURRENT="$(current_order_instance)"
  [ "$CURRENT" = "order-1" ] && SEEN_1=1
  [ "$CURRENT" = "order-2" ] && SEEN_2=1
  [ -n "$SEEN_1" ] && [ -n "$SEEN_2" ] && break
  sleep 2
done
check "网关已分发到 order-1" "${SEEN_1:-no}" "1"
check "网关已分发到 order-2" "${SEEN_2:-no}" "1"

WRITE_INSTANCES=""
for i in 1 2 3 4 5 6; do
  ORDER_JSON="$(create_order "$PRODUCT_ID")"
  INSTANCE="$(printf '%s' "$ORDER_JSON" | json_field orderInstanceId)"
  WRITE_INSTANCES="$WRITE_INSTANCES $INSTANCE"
done
echo "扩容后写入实例:$WRITE_INSTANCES"
case "$WRITE_INSTANCES" in
  *order-1*) ;;
  *) check "双实例写入包含 order-1" "no" "yes" ;;
esac
case "$WRITE_INSTANCES" in
  *order-2*) ;;
  *) check "双实例写入包含 order-2" "no" "yes" ;;
esac

echo
echo "=== 3. 停止原实例 order-1，验证剩余实例读写 ==="
docker compose stop order-service >/dev/null 2>&1 || true
wait_for_instance order-2 || exit 1
check "停原实例后当前实例" "$(current_order_instance)" "order-2"

READ_BASE_JSON="$(get_order "$BASE_ORDER_ID")"
echo "$READ_BASE_JSON"
check "剩余实例可读基线订单 id" "$(printf '%s' "$READ_BASE_JSON" | json_field id)" "$BASE_ORDER_ID"
check "剩余实例可读基线订单 productId" "$(printf '%s' "$READ_BASE_JSON" | json_field productId)" "$BASE_PRODUCT"
check "剩余实例可读基线订单 quantity" "$(printf '%s' "$READ_BASE_JSON" | json_field quantity)" "$BASE_QUANTITY"

AFTER_STOP_JSON="$(create_order "$PRODUCT_ID")"
echo "$AFTER_STOP_JSON"
AFTER_STOP_ID="$(printf '%s' "$AFTER_STOP_JSON" | json_field id)"
AFTER_STOP_INSTANCE="$(printf '%s' "$AFTER_STOP_JSON" | json_field orderInstanceId)"
check "停原实例后写入实例" "$AFTER_STOP_INSTANCE" "order-2"
READ_AFTER_JSON="$(get_order "$AFTER_STOP_ID")"
check "剩余实例可读新订单 id" "$(printf '%s' "$READ_AFTER_JSON" | json_field id)" "$AFTER_STOP_ID"

echo
echo "=== 4. 恢复 order-1 并缩容回单实例 ==="
docker compose start order-service >/dev/null 2>&1 || true
docker compose stop order-service-2 >/dev/null 2>&1 || true
wait_for_instance order-1 || exit 1
check "缩容后当前实例" "$(current_order_instance)" "order-1"

READ_BASE_JSON="$(get_order "$BASE_ORDER_ID")"
check "缩容后基线订单仍存在" "$(printf '%s' "$READ_BASE_JSON" | json_field id)" "$BASE_ORDER_ID"
check "缩容后基线订单 productId 不变" "$(printf '%s' "$READ_BASE_JSON" | json_field productId)" "$BASE_PRODUCT"
check "缩容后基线订单 quantity 不变" "$(printf '%s' "$READ_BASE_JSON" | json_field quantity)" "$BASE_QUANTITY"
READ_AFTER_JSON="$(get_order "$AFTER_STOP_ID")"
check "缩容后停原实例期间订单仍存在" "$(printf '%s' "$READ_AFTER_JSON" | json_field id)" "$AFTER_STOP_ID"

echo
if [ "$FAIL" -ne 0 ]; then
  echo "=== 扩容验证失败: FAIL=$FAIL ==="
  exit 1
fi
echo "=== 扩容验证全部通过（orderId=$BASE_ORDER_ID / $AFTER_STOP_ID）==="
