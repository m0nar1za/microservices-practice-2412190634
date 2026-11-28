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

NACOS_API="${NACOS_API:-http://127.0.0.1:8848}"
NACOS_USERNAME="${NACOS_USERNAME:-nacos}"
NACOS_PASSWORD="${NACOS_PASSWORD:-nacos}"

echo "=== Nacos 登录: $NACOS_API ==="
LOGIN_JSON="$(curl -s -X POST "$NACOS_API/nacos/v3/auth/user/login" \
  --data-urlencode "username=$NACOS_USERNAME" \
  --data-urlencode "password=$NACOS_PASSWORD")"
NACOS_ACCESS_TOKEN="$(printf '%s' "$LOGIN_JSON" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("accessToken",""))' 2>/dev/null || true)"

if [ -z "$NACOS_ACCESS_TOKEN" ]; then
  echo "错误: Nacos 登录失败，请检查 NACOS_PASSWORD 和 Nacos 状态。" >&2
  echo "$LOGIN_JSON" >&2
  exit 1
fi
echo "Nacos 登录成功"

publish_file() {
  local env="$1"
  local file="$2"
  local data_id
  local group
  data_id="$(basename "$file")"
  group="GROCERY_$(printf '%s' "$env" | tr '[:lower:]' '[:upper:]')"

  local response
  response="$(curl -s -X POST "$NACOS_API/nacos/v3/admin/cs/config" \
    -H "accessToken: $NACOS_ACCESS_TOKEN" \
    --data-urlencode "dataId=$data_id" \
    --data-urlencode "groupName=$group" \
    --data-urlencode "namespaceId=public" \
    --data-urlencode "type=yaml" \
    --data-urlencode "content@$file")"

  if printf '%s' "$response" | grep -q '"code":0'; then
    echo "PUBLISH  $group/$data_id"
  else
    echo "FAIL     $group/$data_id -> $response" >&2
    exit 1
  fi
}

echo
echo "=== 发布 dev 配置 ==="
for file in config/nacos/dev/*.yaml; do
  [ -e "$file" ] || continue
  publish_file dev "$file"
done

echo
echo "=== 发布 test 配置 ==="
for file in config/nacos/test/*.yaml; do
  [ -e "$file" ] || continue
  publish_file test "$file"
done

echo
echo "=== 配置发布完成 ==="
echo "dev  Group: GROCERY_DEV"
echo "test Group: GROCERY_TEST"
