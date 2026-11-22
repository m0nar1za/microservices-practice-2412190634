# 安全设计：API Gateway 与 JWT 认证授权

## 1. 统一入口

Week09 新增 `services/gateway-service`，对外只发布 `8080`。用户、商品、订单服务在 Compose 网络中通过服务名访问，不再把 `8081/8082/8083/8092` 映射到宿主机。

```text
客户端
  │  http://localhost:8080
  ▼
gateway-service :8080
  ├── /api/auth/**      → lb://user-service   （登录公开）
  ├── /api/users/**     → lb://user-service   （需 JWT）
  ├── /api/products/**  → lb://product-service（需 JWT）
  └── /api/orders/**    → lb://order-service  （需 JWT）
```

| 路由 | 目标服务 | 访问规则 |
|---|---|---|
| `/api/auth/**` | `user-service` | 仅 `/api/auth/login` 公开 |
| `/api/users/**` | `user-service` | 需登录；非 GET 需 `ADMIN` |
| `/api/products/**` | `product-service` | 需登录；非 GET 需 `ADMIN` |
| `/api/orders/**` | `order-service` | 需登录 |
| `/api/health` | `gateway-service` | 公开 |

`/api/products/{id}/deduct` 是订单服务的内部调用接口。外部通过网关调用时，非 GET 会要求 `ADMIN`，普通 `RESIDENT` 不能直接扣库存；订单服务在 Docker 内部网络调用商品服务，不经过网关。

## 2. JWT 认证流程

```mermaid
sequenceDiagram
    participant C as 客户端
    participant G as gateway-service
    participant U as user-service
    participant P as product-service
    participant O as order-service

    C->>G: POST /api/auth/login {username,password}
    G->>U: 转发登录请求（公开）
    U->>U: BCrypt 校验密码
    U-->>G: {token, role, expiresIn}
    G-->>C: 返回 JWT

    C->>G: GET /api/users + Bearer JWT
    G->>G: 验签、校验 issuer/过期时间
    G->>U: 转发，写入 X-User-Id / X-User-Role
    U-->>C: 200

    C->>G: POST /api/orders + Bearer JWT
    G->>O: 转发
    O->>P: 内部调用扣库存
```

- 算法：HS256
- 签发方：`JWT_ISSUER`，默认 `grocery-auth`
- 有效期：`JWT_EXPIRATION_SECONDS`，默认 7200 秒
- 密钥：`JWT_SECRET`，网关和 user-service 必须一致
- 文档和 PPT 中只使用 `Bearer <JWT>` 占位符，不提交真实密钥或真实 Token

## 3. 密码存储

- 使用 `BCryptPasswordEncoder`，数据库只保存 BCrypt 哈希。
- `User.passwordHash` 标注 `@JsonIgnore`，不会出现在用户查询响应中。
- 初始化测试账号时也只写入哈希，不写入明文。

## 4. 角色与测试账号

| 用户名 | 密码 | 角色 | 用途 |
|---|---|---|---|
| `resident` | `password` | `RESIDENT` | 普通居民，访问受保护读接口；调用管理员接口返回 403 |
| `admin` | `password` | `ADMIN` | 管理员，可创建用户、调用商品写接口 |

这两个账号由 `DataInitializer` 在空库启动时写入。密码只以 BCrypt 哈希形式存入 `user_db.users.password_hash`。

## 5. 网关鉴权规则

`JwtAuthFilter` 是一个 `GlobalFilter`：

1. 公开路径直接放行：`/api/auth/login`、`/api/health`、`/actuator/health`。
2. 其他 `/api/**` 必须带 `Authorization: Bearer <token>`，否则返回 401。
3. 验签失败、issuer 不匹配、Token 过期，返回 401。
4. `POST/PUT/DELETE /api/users/**` 和 `/api/products/**` 需要 `ADMIN`，否则返回 403。
5. 转发前删除客户端传入的 `X-User-Id`、`X-User-Role`、`X-User-Name`，再用 JWT 中的 `uid`、`role`、`sub` 重新写入，防止客户端伪造身份请求头。

## 6. 下游服务如何避免绕过网关

- Compose 中只发布 `gateway-service:8080`；user/product/order 使用 `expose`，没有宿主机端口映射。
- 外部无法直接访问 `localhost:8081/8082/8083/8092`，只能经过网关。
- 订单服务调用商品服务是 Docker 内部网络调用，属于可信服务间通信；外部扣库存请求会在网关被角色规则拦截。
- 如果后续把服务部署到 Kubernetes，可继续使用 NetworkPolicy/Ingress，只允许网关访问业务服务。

## 7. 验证命令

```bash
# 公开健康检查
curl -i http://localhost:8080/api/health

# 未登录访问受保护接口：401
curl -i http://localhost:8080/api/users

# 登录 resident
curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}'

# 携带 Token 访问：200
TOKEN='<粘贴上一步返回的 token>'
curl -i http://localhost:8080/api/users \
  -H "Authorization: Bearer $TOKEN"

# resident 调用管理员接口：403
curl -i -X POST http://localhost:8080/api/users \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"username":"demo_user","password":"test123","role":"RESIDENT"}'

# 完整自动化测试
bash scripts/auth-test.sh
```

预期结果：公开健康检查 200；未登录 401；resident 登录成功；携带 Token 访问 200；resident 调管理员接口 403；伪造 `X-User-Role: ADMIN` 仍然 403；无效 Token 401；admin 创建用户 201；admin 创建商品 200；resident 经网关下单 201。

## 8. 截图

截图存放于 `docs/homework/week-09/screenshots/`，建议至少包含：

1. `gateway-ports.png`：`docker compose ps`，只看到 gateway 8080 对外。
2. `login-resident.png`：resident 登录返回 JWT（Token 可打码）。
3. `unauthorized-401.png`：未登录访问 `/api/users`。
4. `resident-403.png`：resident 调用 `POST /api/users`。
5. `forged-header-403.png`：resident 带伪造 `X-User-Role: ADMIN` 仍 403。
6. `admin-201.png`：admin 创建用户成功。
7. `auth-test-pass.png`：`bash scripts/auth-test.sh` 全部 PASS。
8. `nacos-gateway.png`：Nacos 服务列表包含 `gateway-service`。
