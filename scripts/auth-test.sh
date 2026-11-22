#!/usr/bin/env bash
set -uo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT_DIR"

BASE="${GATEWAY_BASE:-http://localhost:8080}"
PASS=0
FAIL=0
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

check() {
  local name="$1" actual="$2" expected="$3"
  if [ "$actual" = "$expected" ]; then
    echo "PASS  $name (HTTP $actual)"
    PASS=$((PASS + 1))
  else
    echo "FAIL  $name (expected HTTP $expected, got $actual)"
    FAIL=$((FAIL + 1))
  fi
}

echo "=== 等待网关就绪: $BASE/api/health ==="
HEALTH_CODE="000"
for _ in $(seq 1 60); do
  HEALTH_CODE="$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/health" || true)"
  [ "$HEALTH_CODE" = "200" ] && break
  sleep 2
done
check "公开健康检查 /api/health" "$HEALTH_CODE" "200"

echo
echo "=== 1. 未登录访问受保护接口，应返回 401 ==="
CODE="$(curl -s -o "$TMP_DIR/no-token.json" -w '%{http_code}' "$BASE/api/users" || true)"
check "未携带 Token 访问 /api/users" "$CODE" "401"

echo
echo "=== 2. 登录 resident，获取 Token ==="
RESIDENT_JSON="$(curl -s -X POST "$BASE/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}')"
RESIDENT_TOKEN="$(printf '%s' "$RESIDENT_JSON" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
if [ -n "$RESIDENT_TOKEN" ]; then
  echo "PASS  resident 登录成功，已获取 JWT"
  PASS=$((PASS + 1))
else
  echo "FAIL  resident 登录未返回 token: $RESIDENT_JSON"
  FAIL=$((FAIL + 1))
fi

echo
echo "=== 3. 携带 resident Token 访问受保护接口，应成功 ==="
CODE="$(curl -s -o "$TMP_DIR/users.json" -w '%{http_code}' \
  -H "Authorization: Bearer $RESIDENT_TOKEN" "$BASE/api/users" || true)"
check "resident 访问 GET /api/users" "$CODE" "200"

echo
echo "=== 4. resident 调用管理员接口，应被拒绝 ==="
CODE="$(curl -s -o "$TMP_DIR/resident-create.json" -w '%{http_code}' \
  -X POST "$BASE/api/users" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"auth_test_resident_$(date +%s%N)\",\"password\":\"test123\",\"role\":\"RESIDENT\"}" || true)"
check "resident POST /api/users" "$CODE" "403"

echo
echo "=== 5. resident 伪造 X-User-Role: ADMIN，仍应被拒绝 ==="
CODE="$(curl -s -o "$TMP_DIR/forged-create.json" -w '%{http_code}' \
  -X POST "$BASE/api/users" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" \
  -H 'X-User-Role: ADMIN' \
  -H 'X-User-Id: 1' \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"auth_test_forged_$(date +%s%N)\",\"password\":\"test123\",\"role\":\"RESIDENT\"}" || true)"
check "resident + 伪造管理员请求头" "$CODE" "403"

echo
echo "=== 6. 无 Token 但伪造管理员请求头，应返回 401 ==="
CODE="$(curl -s -o "$TMP_DIR/forged-no-token.json" -w '%{http_code}' \
  -H 'X-User-Role: ADMIN' \
  -H 'X-User-Id: 1' "$BASE/api/users" || true)"
check "无 Token + 伪造管理员请求头" "$CODE" "401"

echo
echo "=== 7. 使用无效 Token，应返回 401 ==="
CODE="$(curl -s -o "$TMP_DIR/invalid-token.json" -w '%{http_code}' \
  -H 'Authorization: Bearer invalid.token.value' "$BASE/api/users" || true)"
check "无效 JWT" "$CODE" "401"

echo
echo "=== 8. 登录 admin，调用管理员接口，应成功 ==="
ADMIN_JSON="$(curl -s -X POST "$BASE/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"password"}')"
ADMIN_TOKEN="$(printf '%s' "$ADMIN_JSON" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
if [ -n "$ADMIN_TOKEN" ]; then
  echo "PASS  admin 登录成功，已获取 JWT"
  PASS=$((PASS + 1))
else
  echo "FAIL  admin 登录未返回 token: $ADMIN_JSON"
  FAIL=$((FAIL + 1))
fi

CODE="$(curl -s -o "$TMP_DIR/admin-create.json" -w '%{http_code}' \
  -X POST "$BASE/api/users" \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"auth_test_admin_$(date +%s%N)\",\"password\":\"test123\",\"role\":\"RESIDENT\"}" || true)"
check "admin POST /api/users" "$CODE" "201"

echo
echo "=== 9. 错误密码应返回 401 ==="
CODE="$(curl -s -o "$TMP_DIR/wrong-password.json" -w '%{http_code}' \
  -X POST "$BASE/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"wrong-password"}' || true)"
check "resident 错误密码登录" "$CODE" "401"

echo
echo "=== 10. 网关商品/订单路由 ==="
PRODUCT_CODE="$(curl -s -o "$TMP_DIR/product.json" -w '%{http_code}' \
  -X POST "$BASE/api/products" \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' \
  -d "{\"name\":\"auth_test_product_$(date +%s%N)\",\"price\":9.9,\"stock\":5}" || true)"
check "admin POST /api/products" "$PRODUCT_CODE" "200"
PRODUCT_ID="$(sed -n 's/.*"id":\([0-9]*\).*/\1/p' "$TMP_DIR/product.json")"
ORDER_CODE="$(curl -s -o "$TMP_DIR/order.json" -w '%{http_code}' \
  -X POST "$BASE/api/orders" \
  -H "Authorization: Bearer $RESIDENT_TOKEN" \
  -H 'Content-Type: application/json' \
  -d "{\"userId\":1,\"productId\":${PRODUCT_ID:-0},\"quantity\":1}" || true)"
check "resident POST /api/orders（经网关）" "$ORDER_CODE" "201"

echo
echo "=== 结果: PASS=$PASS FAIL=$FAIL ==="
if [ "$FAIL" -ne 0 ]; then
  echo "认证与鉴权测试失败"
  exit 1
fi
echo "认证与鉴权测试全部通过"
