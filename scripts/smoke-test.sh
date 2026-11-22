#!/usr/bin/env bash
set -e

echo "=== 检查 Nacos 控制台 HTTP 地址 ==="
if curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1:18080 | grep -qE "200|302"; then
    echo "Nacos 控制台访问正常 (18080)"
else
    echo "错误: Nacos 控制台不可访问"
    exit 1
fi

echo "=== 检查网关健康检查 ==="
if curl --fail --silent --show-error http://localhost:8080/api/health | grep -q '"status":"UP"'; then
    echo "网关 /api/health: UP"
else
    echo "错误: 网关 /api/health 不可用"
    exit 1
fi

if curl --fail --silent --show-error http://localhost:8080/actuator/health | grep -q '"status":"UP"'; then
    echo "网关 /actuator/health: UP"
else
    echo "错误: 网关 /actuator/health 不可用"
    exit 1
fi

echo "=== 检查登录接口 ==="
if curl -s -X POST http://localhost:8080/api/auth/login \
    -H 'Content-Type: application/json' \
    -d '{"username":"resident","password":"password"}' | grep -q '"token"'; then
    echo "resident 登录: OK"
else
    echo "错误: resident 登录失败"
    exit 1
fi

echo "=== 所有检查通过 ==="
