# Week 11 大作业实践：异步消息

## 1. 设计领域事件

### 场景

订单创建成功后，订单服务发布 `OrderCreated` 领域事件；商品服务异步消费事件，累计商品销量。销量统计不影响下单响应，适合用 RabbitMQ 解耦。

### 事件契约

| 项目 | 内容 |
|---|---|
| 事件名称 | `OrderCreated` |
| 事件类型 | `ORDER_CREATED` |
| 生产者 | `order-service` |
| 消费者 | `product-service` |
| Exchange | `grocery.order.events` |
| Queue | `grocery.order.created.queue` |
| Routing Key | `order.created` |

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

`eventId` 用于消费端幂等；`occurredAt` 使用 ISO-8601 字符串，避免跨服务时间类型差异。完整说明见 `docs/messaging.md`。

### 设计结论

订单服务只负责订单事务和事件发布，商品服务只负责销量统计，两个服务之间不新增同步调用。异步事件的代价是最终一致性，因此需要幂等、重试和日志。

## 2. 集成 RabbitMQ

### Compose

`compose.yaml` 新增：

```yaml
rabbitmq:
  image: rabbitmq:4.3.6-management
  ports:
    - "127.0.0.1:5672:5672"
    - "127.0.0.1:15672:15672"
```

订单和商品服务通过环境变量连接 RabbitMQ：

```yaml
RABBITMQ_HOST: rabbitmq
RABBITMQ_PORT: 5672
RABBITMQ_USERNAME: ${RABBITMQ_USER:-grocery}
RABBITMQ_PASSWORD: ${RABBITMQ_PASSWORD:-grocery}
```

### 生产者

订单服务在订单保存后发布事件：

```java
eventPublisher.publishEvent(new OrderCreatedEvent(
        UUID.randomUUID().toString(),
        "ORDER_CREATED",
        saved.getId(),
        saved.getUserId(),
        saved.getProductId(),
        saved.getQuantity(),
        Instant.now().toString()
));
```

`OrderEventPublisher` 使用 `@TransactionalEventListener(phase = AFTER_COMMIT)`，确保订单事务提交后才发送到 RabbitMQ；发送失败记录 ERROR 日志。

### 消费者

商品服务使用 `@RabbitListener(queues = RabbitConfig.QUEUE)` 消费事件：

- 按 `eventId` 检查 `sales_event_log`，重复消息直接忽略；
- 按 `productId` 累计 `product_sales_stats.sold_quantity`；
- 消费成功后写日志；
- 失败时抛出异常，由 Spring AMQP 按配置重试，最多 3 次，超过后拒绝消息并记录错误。

### 运行命令

```bash
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV docker compose up -d --build

docker compose ps rabbitmq
```

管理界面：

```text
http://127.0.0.1:15672
```

默认账号 `grocery / grocery`，真实环境从 `.env` 读取 `RABBITMQ_USER`、`RABBITMQ_PASSWORD`。

### 运行结果

- RabbitMQ 容器健康；
- `grocery.order.events` Exchange 存在；
- `grocery.order.created.queue` Queue 存在；
- order-service 启动后可以发布消息；
- product-service 启动后注册消费者。

## 3. 可观察证据

### 证据一：RabbitMQ 队列

管理界面能看到：

```text
Queue: grocery.order.created.queue
Exchange: grocery.order.events
Routing Key: order.created
```

也可以用命令查看：

```bash
docker compose exec -T rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged
docker compose exec -T rabbitmq rabbitmqctl list_exchanges name type
```

### 证据二：生产/消费日志

订单服务：

```text
OrderCreated published: eventId=..., orderId=57, productId=16, quantity=2
```

商品服务：

```text
OrderCreated consumed: eventId=..., orderId=57, productId=16, quantity=2
```

命令：

```bash
docker compose logs order-service | grep "OrderCreated published"
docker compose logs product-service | grep "OrderCreated consumed"
```

### 证据三：异步业务结果

调用：

```bash
curl -s http://localhost:8080/api/products/16/sales \
  -H "Authorization: Bearer $TOKEN"
```

消息消费前：

```json
{"productId":16,"soldQuantity":0}
```

消息消费后：

```json
{"productId":16,"soldQuantity":2}
```

这个变化发生在上游下单返回之后，说明销量统计是异步消费完成的，不阻塞订单响应。

## 4. 测试

### 测试脚本

新增 `scripts/message-test.sh`：

1. 等待网关就绪；
2. 管理员登录并创建测试商品；
3. 居民登录并读取初始销量；
4. 创建数量为 2 的订单，返回 201；
5. 轮询 `/api/products/{id}/sales`，等待销量从 0 增加到 2；
6. 输出 RabbitMQ 队列状态。

### 运行命令

```bash
bash scripts/message-test.sh
```

### 运行结果

```text
=== 1. 创建测试商品 ===
{"id":16,"name":"异步销量测试商品_...","price":9.9,"stock":50}

=== 2. 记录异步销量初始值 ===
{"productId":16,"soldQuantity":0}

=== 3. 下单，触发 OrderCreated 事件 ===
{"id":57,"productId":16,"productInstanceId":"product-2","quantity":2,"userId":1}

=== 4. 等待异步消费者更新销量 ===
before=0 expected=2 after=2
PASS  订单事件异步累计销量 (2)
PASS  订单创建返回 id (yes)

=== 5. RabbitMQ 队列状态 ===
grocery.order.created.queue  0  0
=== 异步消息测试全部通过 ===
```

脚本可重复运行：每次创建新商品，读取该商品的初始销量，再下单并等待异步累计，不依赖上一次运行的数据。
