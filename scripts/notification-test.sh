#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

BASE="${GATEWAY_BASE:-http://localhost:8080}"

for _ in $(seq 1 30); do
  [ "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/health" || true)" = "200" ] && break
  sleep 2
done

LOGIN_JSON="$(curl -s -X POST "$BASE/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}')"
TOKEN="$(printf '%s' "$LOGIN_JSON" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
[ -n "$TOKEN" ] || { echo "resident 登录失败: $LOGIN_JSON"; exit 1; }

echo "=== 用户通知列表 ==="
NOTIFICATIONS="$(curl -s "$BASE/api/notifications/user/1" \
  -H "Authorization: Bearer $TOKEN")"
echo "$NOTIFICATIONS"

COUNT="$(printf '%s' "$NOTIFICATIONS" | python3 -c 'import sys,json; print(len(json.load(sys.stdin)))' 2>/dev/null || echo 0)"
[ "$COUNT" -gt 0 ] || { echo "通知列表为空，请先运行 scripts/message-test.sh"; exit 1; }
echo "PASS 通知数量: $COUNT"

FIRST_ID="$(printf '%s' "$NOTIFICATIONS" | python3 -c 'import sys,json; print(json.load(sys.stdin)[0]["id"])')"
echo
echo "=== 标记通知已读 id=$FIRST_ID ==="
READ_JSON="$(curl -s -X PUT "$BASE/api/notifications/$FIRST_ID/read" \
  -H "Authorization: Bearer $TOKEN")"
echo "$READ_JSON"
IS_READ="$(printf '%s' "$READ_JSON" | python3 -c 'import sys,json; print(str(json.load(sys.stdin).get("read")).lower())')"
[ "$IS_READ" = "true" ] || { echo "标记已读失败"; exit 1; }
echo "PASS 通知已读状态已更新"
