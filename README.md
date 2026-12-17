# 社区生鲜团购/配送系统

> 课程：微服务开发与实践
> 姓名：郭浩宇
> 学号：2412190634
> 仓库：microservices-practice-2412190634

## 项目简介

本项目是一个面向城市社区的线上生鲜团购平台，连接供应商、团长与社区居民，覆盖商品浏览、下单、库存扣减、订单生成等核心链路。当前版本按微服务架构组织：用户、商品、订单、通知、支付五个业务服务，各自拥有独立数据库，通过 Nacos 完成服务注册与发现；Week09 新增 `gateway-service` 统一入口和 JWT 认证授权；Week10 接入 Nacos Config，集中管理 dev/test 非敏感配置并支持动态刷新；Week11 接入 RabbitMQ，用 OrderCreated 事件异步累计商品销量；Week12 将 order-service 扩容到两个实例，验证网关分发、共享数据库和停实例/缩容；Week13 新增 notification-service，补订单金额/状态、Resilience4j 熔断和 Outbox；后续扩展了 payment-service、商品分类搜索、购物车、取消/超时关单、自提核销、用户地址，以及 Prometheus/Grafana/Zipkin 与 GitHub Actions。

## 测试账号与角色

| 用户名 | 密码 | 角色 | 说明 |
|---|---|---|---|
| `resident` | `password` | `RESIDENT` | 普通居民，可访问受保护读接口；调用管理员接口返回 403 |
| `admin` | `password` | `ADMIN` | 管理员，可创建用户、调用商品写接口 |

密码在 `user_db.users.password_hash` 中以 BCrypt 哈希保存，不保存明文；`User.passwordHash` 不会出现在 JSON 响应中。

## 目标用户

- **居民（买家）**：浏览商品、参与团购、下单、凭提货码自提。
- **团长**：管理自提点、分拣商品、核销提货码、佣金结算。
- **供应商**：管理商品、维护库存、处理供货订单。
- **平台管理员**：审核资质、处理售后、查看报表。

> 当前代码已实现五个业务服务、Gateway/JWT、Nacos 注册与配置、RabbitMQ 异步通知与销量、Outbox、Resilience4j、支付与订单状态联动、商品分类搜索、购物车、取消/超时关单、自提核销、用户地址，以及 Prometheus/Grafana/Zipkin 与 GitHub Actions 配置。

## 系统架构

| 服务 | 端口 | 数据库 | 职责 |
|---|---|---|---|
| gateway-service | 8080（唯一宿主机入口） | — | 统一入口、路由、JWT 鉴权 |
| user-service | 8081（仅容器网络） | user_db | 用户、角色、登录签发 JWT |
| product-service | 8082（仅容器网络，两个实例） | product_db | 商品与库存 |
| order-service / order-service-2 | 8083（1–2 个实例，仅容器网络） | order_db | 订单创建、查询、金额快照与事件 Outbox |
| notification-service | 8084（仅容器网络） | notification_db | 消费订单事件、站内通知与已读 |
| payment-service | 8085（仅容器网络） | payment_db | 支付单、支付成功事件与订单状态联动 |
| Nacos | 18080（控制台）/ 8848（API）/ 9848（gRPC） | — | 注册中心 |

```mermaid
graph TD
    Client[客户端] --> Gateway[gateway-service :8080]
    Gateway -->|/api/auth, /api/users| User[user-service :8081]
    Gateway -->|/api/products| Product[product-service :8082]
    Gateway -->|/api/orders| Order[order-service :8083]
    Gateway -->|/api/notifications| Notification[notification-service :8084]
    Gateway -->|/api/payments| Payment[payment-service :8085]

    Order -->|OpenFeign + LoadBalancer| Product

    User --> UserDB[(user_db)]
    Product --> ProductDB[(product_db)]
    Order --> OrderDB[(order_db)]
    Notification --> NotificationDB[(notification_db)]
    Payment --> PaymentDB[(payment_db)]

    Gateway -.注册/心跳.-> Nacos[Nacos :8848]
    User -.注册/心跳.-> Nacos
    Product -.注册/心跳.-> Nacos
    Order -.注册/心跳.-> Nacos
```

**下游服务不再发布宿主机端口**，只通过 Docker 网络被网关访问，避免绕过网关直接调用。

## 技术栈

- Java 25
- Spring Boot 4.0.0
- Spring Data JPA + MySQL 8.4.11
- Spring Cloud Gateway Server WebFlux
- Spring Cloud OpenFeign + Spring Cloud LoadBalancer
- Spring Cloud Alibaba Nacos Discovery / Config 2025.1.0.0
- Spring Security Crypto（BCrypt）
- JJWT 0.12.6（HS256）
- Spring Boot Actuator
- RabbitMQ 4.3.6 + Spring AMQP
- Resilience4j 熔断
- Micrometer + Prometheus + Grafana + Zipkin
- GitHub Actions
- Docker / Docker Compose
- JUnit 5 + Mockito + H2

## 仓库结构

```text
.
├── monolith/                 # 第 3–5 周的单体基线，保留用于对比
├── services/
│   ├── gateway-service/      # 8080，统一入口、路由、JWT 鉴权
│   ├── user-service/         # 8081，user_db，登录签发 JWT
│   ├── product-service/      # 8082，product_db，两个实例
│   ├── order-service/        # 8083，order_db，支持 2 实例
│   ├── notification-service/ # 8084，notification_db，消费订单事件
│   └── payment-service/      # 8085，payment_db，支付与订单状态联动
├── docs/                     # 每周作业记录与设计文档
├── scripts/
│   ├── init-env.sh           # 生成 .env
│   ├── init-config.sh        # 发布 Nacos dev/test 配置
│   ├── config-test.sh        # 读取/动态刷新/恢复配置
│   ├── smoke-test.sh         # 冒烟验证
│   ├── auth-test.sh          # Week09 认证与鉴权测试
│   ├── message-test.sh       # Week11 异步消息测试
│   ├── notification-test.sh  # Week13 通知服务测试
│   ├── payment-test.sh       # 支付与订单状态联动测试
│   ├── priority3-test.sh     # 第三优先级业务测试
│   ├── timeout-test.sh       # 超时关单测试
│   └── scaling-test.sh       # Week12 扩容与缩容验证
├── observability/             # Prometheus/Grafana/Zipkin 配置
├── compose.yaml
└── README.md
```

## 快速开始

### 1. 环境要求

- Java 25
- Docker Desktop（含 Docker Compose）
- Maven Wrapper（仓库已自带，无需全局 Maven）

### 2. 生成环境变量

```bash
bash scripts/init-env.sh
```

脚本会生成 `.env`，包含随机 MySQL 密码和合法的 Nacos Base64 Token；`.env` 已被 `.gitignore` 忽略。

JWT 使用同一个 `JWT_SECRET` 同时配置网关和 user-service。未设置时 Compose 使用本地开发默认值；真实部署请在 `.env` 中设置至少 32 字节的随机密钥。

Week10 的非敏感配置由 Nacos Config 管理。首次启动前先发布 dev/test 配置：

```bash
bash scripts/init-config.sh
```

默认使用 `APP_ENV=dev`、`NACOS_CONFIG_GROUP=GROCERY_DEV`；切到 test 时使用 `APP_ENV=test`、`NACOS_CONFIG_GROUP=GROCERY_TEST`。Data ID、Group 和用途见 [配置中心设计](docs/configuration.md)。

### 3. 启动

```bash
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV docker compose up -d --build
docker compose ps
```

首次启动需要拉取镜像并构建服务，时间取决于网络。

### 4. 健康检查

```bash
curl -s http://localhost:8080/api/health
curl -s http://localhost:8080/actuator/health
```

预期返回 `{"service":"gateway-service","status":"UP"}` 或 `{"status":"UP"}`。下游业务端口不再映射到宿主机。

### 5. Nacos 控制台

http://127.0.0.1:18080

账号 `nacos`，密码见 `.env` 的 `NACOS_PASSWORD`。服务列表应看到 `gateway-service`、`user-service`、`order-service`、`product-service`，分组 `PERSONAL_GROUP`；product-service 有 2 个实例。配置列表中应看到 `GROCERY_DEV` 和 `GROCERY_TEST` 两组配置，共 8 个 Data ID。

## 认证与鉴权

### 登录

```bash
curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}'
```

返回示例（Token 已用占位符代替）：

```json
{"token":"<JWT>","tokenType":"Bearer","role":"RESIDENT","expiresIn":7200}
```

### 携带 Token 访问

```bash
TOKEN='<粘贴上一步返回的 token>'

curl -i http://localhost:8080/api/users \
  -H "Authorization: Bearer $TOKEN"
```

### 401 / 403 示例

```bash
# 未登录：401
curl -i http://localhost:8080/api/users

# resident 调管理员接口：403
curl -i -X POST http://localhost:8080/api/users \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"username":"demo_user","password":"test123","role":"RESIDENT"}'

# resident 伪造管理员请求头：仍然 403
curl -i -X POST http://localhost:8080/api/users \
  -H "Authorization: Bearer $TOKEN" \
  -H 'X-User-Role: ADMIN' \
  -H 'Content-Type: application/json' \
  -d '{"username":"demo_forged","password":"test123","role":"RESIDENT"}'
```

网关会删除客户端传入的 `X-User-Id`、`X-User-Role`、`X-User-Name`，再用 JWT 中的可信值重写。

### 角色规则

- `/api/auth/login`、`/api/health`、`/actuator/health`：公开。
- `/api/users/**`、`/api/products/**`、`/api/orders/**`：需要 JWT。
- `POST/PUT/DELETE /api/users/**`、`/api/products/**`：需要 `ADMIN`。
- `GET` 类接口：`RESIDENT`、`ADMIN` 均可访问。

## 核心业务流程

1. 客户端通过网关 `POST /api/orders`，请求体包含 `userId`、`productId`、`quantity`。
2. 网关校验 JWT 后转发到 order-service。
3. order-service 通过 OpenFeign 按服务名 `product-service` 调用，Nacos + LoadBalancer 选择实例。
4. 实例列表为空 → 返回 `503`。
5. 商品不存在 → `404`；库存不足 → `409`；扣减成功 → `200`。
6. order-service 保存订单，返回 `201`。

## API 示例

### 管理员创建商品

```bash
ADMIN_TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"password"}' \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')

curl -i -X POST http://localhost:8080/api/products \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"name":"有机西红柿","price":8.5,"stock":50}'
```

### 居民创建订单

```bash
RESIDENT_TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}' \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')

curl -i -X POST http://localhost:8080/api/orders \
  -H "Authorization: Bearer $RESIDENT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"userId":1,"productId":11,"quantity":2}'
```

预期 `201 Created`。`productId` 换成实际创建的商品 id。

### 错误响应

```bash
# 404：商品不存在
curl -i -X POST http://localhost:8080/api/orders \
  -H "Authorization: Bearer $RESIDENT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"userId":1,"productId":999999,"quantity":1}'

# 409：库存不足
curl -i -X POST http://localhost:8080/api/orders \
  -H "Authorization: Bearer $RESIDENT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"userId":1,"productId":11,"quantity":100}'
```

## 测试

```bash
# Week13 通知：查询通知并标记已读
bash scripts/notification-test.sh

# Week12 扩容：单实例 → 双实例 → 停原实例 → 缩容
bash scripts/scaling-test.sh

# Week11 异步消息：下单 → RabbitMQ → 商品销量
bash scripts/message-test.sh

# Week10 配置读取、动态刷新与恢复
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV bash scripts/config-test.sh

# Week09 认证与鉴权，走网关
bash scripts/auth-test.sh

# 各服务单元/上下文测试
cd services/user-service && ./mvnw test
cd ../gateway-service && ./mvnw test
cd ../product-service && ./mvnw test
cd ../order-service && ./mvnw test
```

Week09 的 `auth-test.sh` 覆盖 13 项：公开健康检查、未登录 401、resident 登录、Token 访问 200、resident 调管理员接口 403、伪造管理员请求头 403、无 Token + 伪造头 401、无效 Token 401、admin 创建用户 201、错误密码 401，以及商品/订单路由（admin 创建商品 200、resident 下单 201）。

## 当前实现范围

| 能力 | 状态 |
|---|---|
| 多服务拆分（5 个业务服务）、独立数据库 | 已完成 |
| Nacos 注册与发现 | 已完成 |
| 下单扣库存、404/409/503 | 已完成 |
| OpenFeign 服务调用、连接/读取超时 | 已完成 |
| 多实例 product-service、客户端负载均衡 | 已完成 |
| Docker Compose 一键启动 | 已完成 |
| API Gateway 统一入口、多服务路由 | 已完成 |
| 登录、JWT 签发与验签、BCrypt 密码 | 已完成 |
| 401/403、ADMIN 角色校验、防伪造身份头 | 已完成 |
| 下游服务不发布宿主机端口 | 已完成 |
| Nacos Config 集中管理非敏感配置 | 已完成 |
| dev/test 多环境配置 | 已完成 |
| 配置动态刷新（@RefreshScope） | 已完成 |
| RabbitMQ 领域事件、生产/消费 | 已完成 |
| 异步销量统计与 eventId 幂等 | 已完成 |
| order-service 双实例、网关轮询 | 已完成 |
| 停实例/缩容后共享数据读写 | 已完成 |
| notification-service 业务服务 | 已完成 |
| 订单状态、单价、总金额、创建时间 | 已完成 |
| Resilience4j 熔断与 fallback | 已完成 |
| Outbox 本地消息表与定时发布 | 已完成 |
| API 文档（docs/api.md） | 已完成 |
| payment-service 支付业务 | 已完成 |
| Prometheus/Grafana/Zipkin 接入 | 已完成配置 |
| GitHub Actions CI | 已完成配置 |
| 商品分类、关键词搜索 | 已完成 |
| 购物车 | 已完成 |
| 取消订单、超时关单、库存回补 | 已完成 |
| 支付后自提核销 | 已完成 |
| 用户收货地址 | 已完成 |
| 分布式事务/最终一致性 | Outbox 已实现，Saga/退款未实现 |
| 支付、核销、消息通知 | 已完成 |
| 监控/链路追踪 | 已接入 Prometheus/Grafana/Zipkin |

> 当前课程演示中数据库使用 root 账号；生产环境应为每个库创建独立账号并遵循最小权限。

## 各周作业文档

- [Week 01：环境与仓库](docs/homework/week-01/index.md)
- [Week 02：项目选题](docs/homework/week-02/index.md)
- [Week 03：Spring Boot 工程](docs/homework/week-03/index.md)
- [Week 04：业务建模与持久化](docs/homework/week-04/index.md)
- [Week 05：Docker 容器化](docs/homework/week-05/index.md)
- [Week 06：微服务拆分](docs/homework/week-06/index.md)
- [Week 07：Nacos 服务发现](docs/homework/week-07/index.md)
- [Week 08：服务通信与负载均衡](docs/homework/week-08/index.md)
- [Week 09：API 网关与认证授权](docs/homework/week-09/index.md)
- [Week 10：Nacos 配置管理](docs/homework/week-10/index.md)
- [Week 11：异步消息](docs/homework/week-11/index.md)
- [Week 12：应用扩容与验证](docs/homework/week-12/index.md)

设计文档：

- [项目提案](docs/project-proposal.md)
- [数据库设计](docs/database.md)
- [微服务拆分设计](docs/microservices-design.md)
- [安全设计：API Gateway 与 JWT](docs/security.md)
- [配置中心设计：Nacos Config](docs/configuration.md)
- [异步消息设计：RabbitMQ](docs/messaging.md)
- [API 文档](docs/api.md)
- [可观测性设计](docs/observability.md)

## 历史版本说明

- `monolith/` 保留第 3–5 周的单体实现，用于对比演进，不是当前根 `compose.yaml` 的启动目标。
- Week08 的直连端口截图和脚本是历史记录；Week09 起 user/product/order 不再发布宿主机端口，统一从 `http://localhost:8080` 进入。

## 常见问题

- **Nacos 启动失败**：检查 `.env` 的 `NACOS_AUTH_TOKEN` 是否为合法 Base64；运行 `bash scripts/init-env.sh` 重新生成。
- **服务不在 Nacos**：Nacos 可能还没 ready，等 30 秒或 `docker compose restart gateway-service user-service`。
- **登录返回 501/连接失败**：确认 gateway 和 user-service 的 `JWT_SECRET` 一致，且 user-service 已启动。
- **访问 8081/8082/8083 失败**：这是预期行为，Week09 起下游端口不对外发布，请通过 8080 访问。
- **配置不生效**：先执行 `bash scripts/init-config.sh`，再确认 `APP_ENV`/`NACOS_CONFIG_GROUP` 与 Data ID 的 dev/test 后缀一致。
- **动态刷新不生效**：确认接口所在 Bean 使用 `@RefreshScope`，并查看 `config-test.sh` 输出。
- **异步销量不变化**：检查 RabbitMQ 是否 healthy，以及 `docker compose logs product-service | grep OrderCreated`。
- **RabbitMQ 登录失败**：检查 `.env` 的 `RABBITMQ_USER` / `RABBITMQ_PASSWORD`，管理界面默认 `grocery / grocery`。
- **扩容后只有 1 个订单实例**：确认 `order-service-2` 已启动，且两个实例的 `INSTANCE_ID` 不同；等待 Nacos 注册刷新后再验证。
- **端口被占用**：8080、18080、8848、9848 中任一端口冲突都会导致启动失败。
