#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

GATEWAY="${GATEWAY_BASE:-http://localhost:8080}"
NACOS_API="${NACOS_API:-http://127.0.0.1:8848}"
NACOS_USERNAME="${NACOS_USERNAME:-nacos}"
NACOS_PASSWORD="${NACOS_PASSWORD:-nacos}"
APP_ENV="${APP_ENV:-dev}"
GROUP="${NACOS_CONFIG_GROUP:-GROCERY_$(printf '%s' "$APP_ENV" | tr '[:lower:]' '[:upper:]')}"
DATA_ID="order-service-${APP_ENV}.yaml"
ORIGINAL_FILE="config/nacos/${APP_ENV}/${DATA_ID}"

if [ ! -f "$ORIGINAL_FILE" ]; then
  echo "错误: 找不到本地配置 $ORIGINAL_FILE" >&2
  exit 1
fi

echo "=== 1. Nacos 登录与配置读取 ==="
LOGIN_JSON="$(curl -s -X POST "$NACOS_API/nacos/v3/auth/user/login" \
  --data-urlencode "username=$NACOS_USERNAME" \
  --data-urlencode "password=$NACOS_PASSWORD")"
NACOS_ACCESS_TOKEN="$(printf '%s' "$LOGIN_JSON" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("accessToken",""))' 2>/dev/null || true)"
if [ -z "$NACOS_ACCESS_TOKEN" ]; then
  echo "错误: Nacos 登录失败: $LOGIN_JSON" >&2
  exit 1
fi

get_nacos_content() {
  curl -s -H "accessToken: $NACOS_ACCESS_TOKEN" \
    "$NACOS_API/nacos/v3/admin/cs/config?dataId=${DATA_ID}&groupName=${GROUP}&namespaceId=public" \
    | python3 -c 'import sys,json; print(json.load(sys.stdin).get("data",{}).get("content",""))'
}

publish_content() {
  local content_file="$1"
  local response
  response="$(curl -s -X POST "$NACOS_API/nacos/v3/admin/cs/config" \
    -H "accessToken: $NACOS_ACCESS_TOKEN" \
    --data-urlencode "dataId=$DATA_ID" \
    --data-urlencode "groupName=$GROUP" \
    --data-urlencode "namespaceId=public" \
    --data-urlencode "type=yaml" \
    --data-urlencode "content@$content_file")"
  if ! printf '%s' "$response" | grep -q '"code":0'; then
    echo "错误: 发布配置失败: $response" >&2
    exit 1
  fi
}

CONTENT="$(get_nacos_content)"
if [ -z "$CONTENT" ]; then
  echo "错误: Nacos 中不存在 ${GROUP}/${DATA_ID}，请先运行 bash scripts/init-config.sh" >&2
  exit 1
fi
echo "已读取 ${GROUP}/${DATA_ID}"

echo
echo "=== 2. 登录网关，读取服务当前配置 ==="
RESIDENT_JSON="$(curl -s -X POST "$GATEWAY/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}')"
TOKEN="$(printf '%s' "$RESIDENT_JSON" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
if [ -z "$TOKEN" ]; then
  echo "错误: resident 登录失败: $RESIDENT_JSON" >&2
  exit 1
fi

get_runtime_json() {
  curl -s -H "Authorization: Bearer $TOKEN" "$GATEWAY/api/orders/config"
}

BEFORE_JSON="$(get_runtime_json)"
BEFORE_ENV="$(printf '%s' "$BEFORE_JSON" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("environment",""))' 2>/dev/null || true)"
BEFORE="$(printf '%s' "$BEFORE_JSON" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("maxQuantity",""))' 2>/dev/null || true)"
if [ -z "$BEFORE" ]; then
  echo "错误: 无法读取 /api/orders/config: $BEFORE_JSON" >&2
  exit 1
fi
echo "环境: $BEFORE_ENV"
echo "变更前 maxQuantity: $BEFORE"
if [ "$BEFORE_ENV" != "$APP_ENV" ]; then
  echo "错误: 服务读取到的环境是 $BEFORE_ENV，期望 $APP_ENV" >&2
  exit 1
fi

TARGET=$((BEFORE + 1))
TMP_FILE="$(mktemp)"
ORIGINAL_TMP="$(mktemp)"
trap 'rm -f "$TMP_FILE" "$ORIGINAL_TMP"' EXIT
printf '%s' "$CONTENT" > "$ORIGINAL_TMP"
sed -E "s/^([[:space:]]*max-quantity:[[:space:]]*).*/\1${TARGET}/" "$ORIGINAL_TMP" > "$TMP_FILE"
if ! grep -q "max-quantity: ${TARGET}" "$TMP_FILE"; then
  echo "错误: 配置文件中没有 max-quantity 行" >&2
  exit 1
fi

echo
echo "=== 3. 修改 Nacos 配置：max-quantity ${BEFORE} -> ${TARGET} ==="
publish_content "$TMP_FILE"

AFTER=""
for _ in $(seq 1 15); do
  AFTER_JSON="$(get_runtime_json)"
  AFTER="$(printf '%s' "$AFTER_JSON" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("maxQuantity",""))' 2>/dev/null || true)"
  [ "$AFTER" = "$TARGET" ] && break
  sleep 2
done
echo "变更后 maxQuantity: ${AFTER:-<empty>}"
if [ "$AFTER" != "$TARGET" ]; then
  echo "错误: 动态刷新未生效。服务没有重新打包，也没有重启。" >&2
  publish_content "$ORIGINAL_TMP"
  exit 1
fi
echo "PASS 动态配置已生效，无需重启服务"

echo
echo "=== 4. 恢复原配置：max-quantity ${TARGET} -> ${BEFORE} ==="
publish_content "$ORIGINAL_TMP"
RESTORED=""
for _ in $(seq 1 15); do
  RESTORED_JSON="$(get_runtime_json)"
  RESTORED="$(printf '%s' "$RESTORED_JSON" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("maxQuantity",""))' 2>/dev/null || true)"
  [ "$RESTORED" = "$BEFORE" ] && break
  sleep 2
done
if [ "$RESTORED" != "$BEFORE" ]; then
  echo "错误: 恢复配置未生效，当前值 ${RESTORED:-<empty>}" >&2
  exit 1
fi
echo "PASS 配置已恢复为 $BEFORE"

echo
echo "=== 结果: 配置读取 + 动态刷新 + 恢复 全部通过 ==="
