# Week 09 大作业实践：API 网关与认证授权

## 1. API Gateway

### 实现思路

新增独立工程 `services/gateway-service/`，基于 Spring Cloud Gateway Server WebFlux，统一监听 `8080`。路由目标全部使用 Nacos 服务名，不在代码里写死容器 IP。

`GatewayRoutes` 中配置四条路由：

| 路由 ID | Path | 目标 |
|---|---|---|
| `auth-service` | `/api/auth/**` | `lb://user-service` |
| `user-service` | `/api/users/**` | `lb://user-service` |
| `product-service` | `/api/products/**` | `lb://product-service` |
| `order-service` | `/api/orders/**` | `lb://order-service` |

网关自身提供公开健康检查：

```text
GET /api/health
{"service":"gateway-service","status":"UP"}
```

Compose 中新增 `gateway-service`，只发布 `8080:8080`；user/product/order 改为 `expose`，不发布宿主机端口，避免绕过网关。

### 运行命令

```bash
docker compose up -d --build gateway-service user-service

curl -i http://localhost:8080/api/health
curl -i http://localhost:8080/api/users
```

### 运行结果

- `/api/health`：200，返回 `gateway-service` 的 UP 状态。
- 未登录访问 `/api/users`：401。
- `docker compose ps`：只看到 gateway-service 的 `8080` 发布到宿主机。

截图：`docs/homework/week-09/screenshots/gateway-health.png`、`gateway-ports.png`。

## 2. 认证服务

### 实现思路

认证功能放在 user-service：

- `POST /api/auth/login` 接收 `username`、`password`。
- 使用 `BCryptPasswordEncoder.matches` 校验密码。
- 登录成功返回 JWT，包含 `sub`（用户名）、`uid`、`role`、`iss`、`iat`、`exp`。
- 至少两种角色：`RESIDENT`、`ADMIN`。
- `User.passwordHash` 使用 `@JsonIgnore`，不会返回给客户端。
- 初始化账号只写入 BCrypt 哈希，不写入明文密码。

测试账号：

| 用户名 | 密码 | 角色 |
|---|---|---|
| `resident` | `password` | `RESIDENT` |
| `admin` | `password` | `ADMIN` |

### 运行命令

```bash
curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}'

# 查看数据库中的密码字段，确认不是明文
docker compose exec -T user-db mysql -uroot -p"$MYSQL_ROOT_PASSWORD" user_db -N \
  -e "select username, role, left(password_hash, 7) from users;"
```

### 运行结果

- resident / password 登录成功，返回 `tokenType=Bearer`、`role=RESIDENT`、`expiresIn=7200`。
- 错误密码返回 401。
- 数据库中 `password_hash` 以 `$2a$10$` 开头，不是明文。

截图：`docs/homework/week-09/screenshots/login-resident.png`、`password-hash.png`。

## 3. 网关鉴权

### 实现思路

`JwtAuthFilter` 在网关统一处理：

- 公开：`/api/auth/login`、`/api/health`、`/actuator/health`。
- 其他 `/api/**` 无 Token / Token 无效 / 过期：401。
- `POST/PUT/DELETE /api/users/**` 和 `/api/products/**` 需要 `ADMIN`：403。
- 转发前删除客户端伪造的 `X-User-Id`、`X-User-Role`、`X-User-Name`，用 JWT 中的值重新写入。
- 下游服务只在内网 `expose`，外部只能通过网关访问。

### 运行命令

```bash
# 1) 未登录：401
curl -i http://localhost:8080/api/users

# 2) resident 登录并访问：200
TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}' \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')

curl -i http://localhost:8080/api/users \
  -H "Authorization: Bearer $TOKEN"

# 3) resident 调管理员接口：403
curl -i -X POST http://localhost:8080/api/users \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"username":"demo_user","password":"test123","role":"RESIDENT"}'

# 4) resident + 伪造管理员请求头：仍然 403
curl -i -X POST http://localhost:8080/api/users \
  -H "Authorization: Bearer $TOKEN" \
  -H 'X-User-Role: ADMIN' \
  -H 'Content-Type: application/json' \
  -d '{"username":"demo_forged","password":"test123","role":"RESIDENT"}'
```

### 运行结果

- 未登录：401。
- resident Token 访问：200。
- resident 调管理员接口：403。
- resident 带 `X-User-Role: ADMIN`：仍然 403，说明网关不信任客户端请求头。
- 无效 Token：401。
- admin 登录后创建用户：201。

截图：`docs/homework/week-09/screenshots/unauthorized-401.png`、`resident-403.png`、`forged-header-403.png`、`admin-201.png`。

## 4. 测试脚本

### 实现思路

新增 `scripts/auth-test.sh`，通过网关 `8080` 依次验证：

1. 公开健康检查 200。
2. 未登录访问受保护接口 401。
3. resident 登录获取 JWT。
4. resident 携带 Token 访问 200。
5. resident 调管理员接口 403。
6. resident 伪造 `X-User-Role: ADMIN` 仍 403。
7. 无 Token + 伪造管理员头 401。
8. 无效 Token 401。
9. admin 登录并创建用户 201。
10. 错误密码 401。
11. admin 经网关创建商品 200。
12. resident 经网关创建订单 201（验证商品/订单路由）。

脚本用 `PASS/FAIL` 输出，失败时以非 0 退出，可重复运行。

### 运行命令

```bash
bash scripts/auth-test.sh
```

### 运行结果

```text
=== 结果: PASS=13 FAIL=0 ===
认证与鉴权测试全部通过
```

截图：`docs/homework/week-09/screenshots/auth-test-pass.png`。

## 5. 截图清单

保存目录：`docs/homework/week-09/screenshots/`

| 文件 | 内容 |
|---|---|
| `gateway-health.png` | `curl -i http://localhost:8080/api/health` 返回 200 |
| `gateway-ports.png` | `docker compose ps`，只有 gateway 8080 对外 |
| `login-resident.png` | resident 登录返回 JWT（Token 可打码） |
| `password-hash.png` | 数据库 password_hash 为 BCrypt 哈希 |
| `unauthorized-401.png` | 未登录访问 `/api/users` 返回 401 |
| `resident-403.png` | resident 调 `POST /api/users` 返回 403 |
| `forged-header-403.png` | 伪造 `X-User-Role: ADMIN` 仍 403 |
| `admin-201.png` | admin 创建用户返回 201 |
| `auth-test-pass.png` | `auth-test.sh` 全部 PASS |
| `nacos-gateway.png` | Nacos 服务列表包含 gateway-service |
