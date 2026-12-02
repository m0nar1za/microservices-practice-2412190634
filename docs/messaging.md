# RabbitMQ 异步消息设计

## 1. 领域事件

场景：订单创建成功后，订单服务发布 `OrderCreated` 事件；商品服务异步消费该事件，累计商品销量。销量统计不阻塞下单响应，属于适合异步解耦的跨服务业务。

| 项目 | 内容 |
|---|---|
| 事件名称 | `OrderCreated` |
| 事件类型 | `ORDER_CREATED` |
| 生产者 | `order-service` |
| 消费者 | `product-service` |
| Exchange | `grocery.order.events` |
| Queue | `grocery.order.created.queue` |
| Routing Key | `order.created` |
| 消息格式 | JSON |

消息 JSON 示例：

```json
{
  "eventId": "b0ce6226-1c23-4cff-b1e8-d3a32389e02b",
  "eventType": "ORDER_CREATED",
  "orderId": 57,
  "userId": 1,
  "productId": 16,
  "quantity": 2,
  "occurredAt": "2026-12-02T08:57:09.720Z"
}
```

字段说明：

- `eventId`：全局唯一事件 ID，消费端用于幂等。
- `eventType`：事件类型，便于后续扩展其他订单事件。
- `orderId`：订单服务生成的订单 id。
- `userId`、`productId`、`quantity`：业务载荷。
- `occurredAt`：事件发生时间（ISO-8601 字符串）。

## 2. 生产与消费流程

```text
客户端 POST /api/orders
        │
        ▼
order-service
  1. 创建订单（本地事务）
  2. 提交事务
  3. @TransactionalEventListener(AFTER_COMMIT)
  4. 发送 OrderCreated 到 grocery.order.events
        │ routing key: order.created
        ▼
grocery.order.created.queue
        │
        ▼
product-service
  1. @RabbitListener 消费
  2. 按 eventId 幂等检查
  3. 累计 product_sales_stats.sold_quantity
  4. 写入 sales_event_log
        │
        ▼
GET /api/products/{id}/sales 可观察到销量变化
```

生产者只在订单事务提交后发送消息，避免消费者读到未提交订单。消费者使用 `eventId` 作为 `sales_event_log` 主键，重复消息会被忽略。

## 3. RabbitMQ 集成

Compose 新增：

```yaml
rabbitmq:
  image: rabbitmq:4.3.6-management
  ports:
    - "127.0.0.1:5672:5672"
    - "127.0.0.1:15672:15672"
```

业务服务通过环境变量连接：

```yaml
spring:
  rabbitmq:
    host: ${RABBITMQ_HOST:localhost}
    port: ${RABBITMQ_PORT:5672}
    username: ${RABBITMQ_USERNAME:grocery}
    password: ${RABBITMQ_PASSWORD:grocery}
```

管理界面：

```text
http://127.0.0.1:15672
```

本地默认账号是 `grocery / grocery`；真实环境使用 `.env` 中的 `RABBITMQ_USER`、`RABBITMQ_PASSWORD`。

## 4. 可靠性处理

- 生产端：`@TransactionalEventListener(phase = AFTER_COMMIT)`，订单提交成功后才发送；发送失败写入 ERROR 日志。
- 消费端：`spring.rabbitmq.listener.simple.retry` 开启，最多 3 次，间隔 1 秒；`default-requeue-rejected: false`，超过重试次数不再无限回队。
- 幂等：`sales_event_log.event_id` 主键，重复消息只记录一次。
- 失败日志：生产者和消费者都记录 `eventId`、`orderId`、异常堆栈。
- 当前未实现本地消息表/Outbox，生产端发送失败只能记录日志；后续可补 Outbox 和定时补偿。

## 5. 验证

```bash
# 启动 RabbitMQ 和业务服务
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV docker compose up -d --build

# 一键验证：创建商品 → 查询初始销量 → 下单 → 等待异步销量增加
bash scripts/message-test.sh
```

实际结果：

```text
before=0 expected=2 after=2
PASS  订单事件异步累计销量 (2)
PASS  订单创建返回 id (yes)
grocery.order.created.queue  0  0
=== 异步消息测试全部通过 ===
```

## 6. 可观察证据

1. RabbitMQ 管理界面 `Queues` 中可以看到 `grocery.order.created.queue`。
2. RabbitMQ 管理界面 `Exchanges` 中可以看到 `grocery.order.events`。
3. `order-service` 日志：`OrderCreated published: eventId=..., orderId=..., productId=..., quantity=...`。
4. `product-service` 日志：`OrderCreated consumed: eventId=..., orderId=..., productId=..., quantity=...`。
5. `GET /api/products/{id}/sales` 在消息消费后从 `0` 变为 `2`。
