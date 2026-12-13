# Week 12 大作业实践：应用扩容与验证

## 1. 扩容对象与方案

选择 `order-service` 作为扩容对象。它负责订单创建、订单查询，使用独立数据库 `order_db`，对外读写接口为：

- `POST /api/orders`：创建订单并扣减商品库存；
- `GET /api/orders/{id}`：按订单 id 读取订单；
- `GET /api/orders/instance`：返回当前处理请求的订单实例标识，仅用于扩容验证。

请求入口统一为网关 `http://localhost:8080`，网关通过 `lb://order-service` 转发，不写死实例地址。

三个阶段：

| 阶段 | 实例 | 说明 |
|---|---|---|
| 单实例基线 | `order-service`（order-1） | 新建一条带本次实验标识的订单 |
| 双实例运行 | `order-service` + `order-service-2` | 两个实例共享 `order_db`，由网关分发 |
| 恢复单实例 | `order-service` | 停止 order-2，原数据仍可读写 |

两个实例连接同一个 `order_db`。订单数据、主键和业务字段都落库，不放在容器内存或容器本地目录中，因此任一实例都能读取另一实例写入的订单。

增加应用实例后，数据库连接数会随之增加。每个实例默认使用 Hikari 连接池，连接上限由 Nacos 公共配置中的 `spring.datasource.hikari.maximum-pool-size` 控制，需要按数据库容量评估，不能无限扩容。

## 2. 多实例配置

`compose.yaml` 中新增 `order-service-2`，与 `order-service` 使用同一个镜像构建，但：

- 两个实例都没有固定 `container_name`；
- 两个实例只 `expose: 8083`，不重复映射宿主机端口；
- `order-service` 设置 `INSTANCE_ID=order-1`，`order-service-2` 设置 `INSTANCE_ID=order-2`；
- 两个实例使用相同的 `order_db`、Nacos 地址和 RabbitMQ 地址；
- 网关路由仍为 `lb://order-service`，按 Nacos 注册列表转发。

关键配置：

```yaml
order-service:
  environment:
    INSTANCE_ID: order-1
    DB_URL: jdbc:mysql://order-db:3306/order_db
    NACOS_SERVER_ADDR: nacos:8848

order-service-2:
  environment:
    INSTANCE_ID: order-2
    DB_URL: jdbc:mysql://order-db:3306/order_db
    NACOS_SERVER_ADDR: nacos:8848
```

启动两个实例：

```bash
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV docker compose up -d --build order-service order-service-2
```

查看：

```bash
docker compose ps order-service order-service-2
```

预期两个实例都是 `Up`，端口列只有 `8083/tcp`，没有宿主机端口映射。Nacos 服务列表中 `order-service` 显示 2 个实例，IP/端口不同，服务名相同。

## 3. 扩容验证

`scripts/scaling-test.sh` 自动执行以下阶段：

1. **单实例基线**：只启动 order-1，创建测试商品，再创建一条订单 60，记录订单 id、productId、quantity 和 `orderInstanceId=order-1`。
2. **扩容双实例**：启动 order-2，重复访问 `/api/orders/instance`，确认网关能分发到 order-1 和 order-2；连续创建 6 条订单，写入实例为 `order-1 order-2 order-1 order-2 order-1 order-2`。
3. **停原实例**：停止 order-1，等待 Nacos 摘除和网关刷新；当前实例变为 order-2；通过网关读取订单 60，id/productId/quantity 完全一致；再创建订单 67，写入实例为 order-2，并读回成功。
4. **恢复并缩容**：启动 order-1，停止 order-2；当前实例回到 order-1；订单 60 和订单 67 都仍然存在，字段不变。

运行：

```bash
bash scripts/scaling-test.sh
```

实际结果：

```text
基线写入实例: order-1
baseline orderId=60 productId=19 quantity=1

PASS  网关已分发到 order-1
PASS  网关已分发到 order-2
扩容后写入实例: order-1 order-2 order-1 order-2 order-1 order-2

PASS  停原实例后当前实例 (order-2)
PASS  剩余实例可读基线订单 id (60)
PASS  剩余实例可读基线订单 productId (19)
PASS  剩余实例可读基线订单 quantity (1)
PASS  停原实例后写入实例 (order-2)
PASS  剩余实例可读新订单 id (67)

PASS  缩容后当前实例 (order-1)
PASS  缩容后基线订单仍存在 (60)
PASS  缩容后基线订单 productId 不变 (19)
PASS  缩容后基线订单 quantity 不变 (1)
PASS  缩容后停原实例期间订单仍存在 (67)

=== 扩容验证全部通过（orderId=60 / 67）===
```

脚本不依赖 Nacos 管理接口，等待和重试以业务接口结果为准；关键检查失败会返回非零退出码。

## 4. 复盘说明

### 什么证据证明新实例读取了扩容前的数据

订单 60 在单实例阶段由 order-1 写入。扩容并停止 order-1 后，order-2 通过网关读取订单 60，返回相同的 `id=60`、`productId=19`、`quantity=1`。这说明订单不在 order-1 的内存或容器本地目录中，而是两个实例共享 `order_db`。

### 为什么停止一个实例后仍能服务

因为两个实例使用相同的 Nacos 服务名 `order-service` 注册，网关使用 `lb://order-service`，不固定到某个 IP。order-1 停止后，Nacos 将其摘除，网关刷新实例列表，请求转发到 order-2。前提是：

- 另一个实例已启动并健康注册；
- 数据库和 RabbitMQ 等共享依赖仍可用；
- 网关/Nacos 的摘除和刷新有短暂延迟，脚本通过重试等待。

### 数据库成为瓶颈时，增加应用实例能否解决

不能。增加 order-service 实例只能分摊应用层 CPU、连接和请求处理压力；如果数据库连接数、锁竞争、磁盘 IO 或单表写入成为瓶颈，继续增加应用实例可能加重数据库压力。需要配合连接池上限、索引、读写分离、分库分表、缓存或消息削峰等手段。

### 本次遇到的问题

第一次启动后立即访问时，网关可能仍短暂保留旧实例；脚本增加了“等待当前实例/重试”的逻辑，按业务接口就绪后的结果为准，不要求零中断。另一个注意点是两个实例不能使用相同 `INSTANCE_ID`，也不应固定 `container_name` 或重复映射宿主机端口，否则无法区分实例或无法扩容。

### 适用条件与局限

该方案适用于无状态应用实例 + 共享数据库的读写服务；它验证的是应用层水平扩容，不解决数据库单点、分布式事务、会话共享和消息重复消费等问题。当前订单查询按主键读取，未做分页/缓存；RabbitMQ 事件消费使用 `eventId` 幂等，但生产端尚未实现 Outbox。
