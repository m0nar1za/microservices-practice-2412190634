# API 文档

统一入口：`http://localhost:8080`。除登录、健康检查外，其余接口都需要：

```http
Authorization: Bearer <JWT>
```

## 1. 认证

### 登录

```http
POST /api/auth/login
Content-Type: application/json
```

```json
{"username":"resident","password":"password"}
```

响应：

```json
{
  "token": "<JWT>",
  "tokenType": "Bearer",
  "role": "RESIDENT",
  "expiresIn": 7200
}
```

测试账号：

| 用户名 | 密码 | 角色 |
|---|---|---|
| `resident` | `password` | `RESIDENT` |
| `admin` | `password` | `ADMIN` |

## 2. 用户

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/users` | 登录 | 用户列表 |
| GET | `/api/users/{id}` | 登录 | 用户详情 |
| POST | `/api/users` | ADMIN | 创建用户 |

创建用户请求：

```json
{"username":"demo_user","password":"test123","role":"RESIDENT"}
```

密码只以 BCrypt 哈希保存，响应中不返回 `passwordHash`。

## 3. 商品

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/products?category=&keyword=` | 登录 | 商品列表、分类筛选、名称模糊搜索 |
| GET | `/api/products/{id}` | 登录 | 商品详情 |
| POST | `/api/products` | ADMIN | 创建商品 |
| PUT | `/api/products/{id}/deduct?quantity=2` | ADMIN | 扣减库存（订单服务内部也会调用） |
| PUT | `/api/products/{id}/restore?quantity=2` | ADMIN | 取消订单/超时关单时回补库存 |
| GET | `/api/products/{id}/sales` | 登录 | 商品累计销量 |

创建商品：

```json
{"name":"有机西红柿","price":8.5,"stock":50,"category":"蔬菜"}
```

扣减库存响应：

```json
{"instanceId":"product-2","remainingStock":48,"price":8.5}
```

## 4. 订单

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/orders` | 登录 | 创建订单 |
| GET | `/api/orders/{id}` | 登录 | 按 id 查询订单 |
| GET | `/api/orders/instance` | 登录 | 当前订单实例标识 |
| POST | `/api/orders/{id}/cancel` | 登录 | 取消 CREATED 订单并回补库存 |
| POST | `/api/orders/{id}/pickup?pickupCode=123456` | 登录 | PAID 订单自提核销 |

创建订单：

```json
{"userId":1,"productId":11,"quantity":2}
```

成功响应 `201`：

```json
{
  "id": 77,
  "userId": 1,
  "productId": 22,
  "quantity": 2,
  "status": "CREATED",
  "unitPrice": 9.9,
  "totalAmount": 19.8,
  "createdAt": "2026-12-14T07:23:49.336Z",
  "pickupCode": "257575",
  "productInstanceId": "product-2",
  "orderInstanceId": "order-1"
}
```

错误码：

| HTTP | 场景 |
|---|---|
| 400 | `productId` 为空或数量非正 |
| 401 | 未登录、Token 无效/过期 |
| 403 | 角色不足 |
| 404 | 商品或订单不存在 |
| 409 | 库存不足、订单状态不允许取消/核销 |
| 503 | 商品服务不可用/熔断打开 |

## 5. 通知

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/notifications/user/{userId}` | 当前用户 | 查询该用户通知 |
| PUT | `/api/notifications/{id}/read` | 登录 | 标记通知已读 |

通知示例：

```json
{
  "id": 2,
  "eventId": "60840b30-13c1-438a-a810-41c2aa7b5e6d",
  "userId": 1,
  "orderId": 77,
  "title": "订单创建成功",
  "content": "订单 #77 已创建，商品数量：2",
  "read": true,
  "createdAt": "2026-12-14T07:23:50.105Z"
}
```

通知由 `notification-service` 消费 `OrderCreated` 事件后生成；网关会写入可信的 `X-User-Id`，通知服务只允许当前用户读取自己的通知。

## 6. 支付

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/payments` | 登录 | 创建支付单 |
| POST | `/api/payments/{id}/pay` | 登录 | 支付成功，发布 PaymentSucceeded |
| GET | `/api/payments/order/{orderId}` | 登录 | 按订单查询支付记录 |

创建支付：

```json
{"orderId":86,"userId":1,"amount":25.0}
```

支付成功后，`payment-service` 发布 `PaymentSucceeded` 事件，`order-service` 消费后把订单状态从 `CREATED` 更新为 `PAID`。

## 7. 运维接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/health` | 网关公开健康检查 |
| GET | `/actuator/health` | 网关 Actuator |

## 8. 服务与端口

| 服务 | 端口 | 数据库 |
|---|---|---|
| gateway-service | 8080（唯一宿主机入口） | — |
| user-service | 8081 | user_db |
| product-service | 8082（2 实例） | product_db |
| order-service | 8083（1–2 实例） | order_db |
| notification-service | 8084 | notification_db |
| payment-service | 8085 | payment_db |
| Nacos | 8848 / 18080 | — |
| RabbitMQ | 5672 / 15672 | — |

## 9. 购物车

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/cart` | 登录 | 添加商品，同商品自动合并数量 |
| GET | `/api/cart/user/{userId}` | 登录 | 查询用户购物车 |
| PUT | `/api/cart/{id}?quantity=3` | 登录 | 修改数量 |
| DELETE | `/api/cart/{id}` | 登录 | 删除购物车项 |

```json
{"userId":1,"productId":26,"quantity":2}
```

## 10. 用户地址

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/users/{userId}/addresses` | 登录 | 地址列表 |
| POST | `/api/users/{userId}/addresses` | 登录 | 新增地址 |
| DELETE | `/api/users/{userId}/addresses/{id}` | 登录 | 删除地址 |

```json
{"receiver":"张三","phone":"13800000000","detail":"浙江省杭州市测试路1号","defaultAddress":true}
```

## 11. 订单状态流转

```text
CREATED --支付成功--> PAID --自提核销--> PICKED_UP
   |
   +--取消/超过支付时限--> CANCELLED
```

取消或超时关单会调用商品服务回补库存；定时任务默认检查 60 秒一次，默认超时时间 30 分钟（`order.timeout-seconds`）。
