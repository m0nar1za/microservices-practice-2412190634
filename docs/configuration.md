# Nacos Config 配置中心设计

## 1. 接入方式

三个业务服务（user-service、product-service、order-service）都引入：

```xml
<dependency>
    <groupId>com.alibaba.cloud</groupId>
    <artifactId>spring-cloud-starter-alibaba-nacos-config</artifactId>
</dependency>
```

每个服务在本地 `application.yml` 中只保留“如何连接 Nacos”的引导信息，以及数据库地址、账号密码、JWT 密钥等敏感/环境相关变量；非敏感业务配置通过 `spring.config.import` 从 Nacos 导入：

```yaml
spring:
  config:
    import:
      - optional:nacos:grocery-common-${APP_ENV:dev}.yaml
      - optional:nacos:${spring.application.name}-${APP_ENV:dev}.yaml
  cloud:
    nacos:
      config:
        server-addr: ${NACOS_SERVER_ADDR:localhost:8848}
        group: ${NACOS_CONFIG_GROUP:GROCERY_DEV}
        file-extension: yaml
        refresh-enabled: true
```

实际代码中第二条 import 写成了 `user-service-${APP_ENV}.yaml`、`product-service-${APP_ENV}.yaml`、`order-service-${APP_ENV}.yaml`，避免配置导入阶段解析 `spring.application.name` 的顺序问题。

## 2. Data ID、Group 与用途

命名规则：

```text
公共配置：grocery-common-<env>.yaml
服务配置：<service-name>-<env>.yaml
Group：GROCERY_DEV / GROCERY_TEST
Namespace：public
```

| Data ID | Group | 用途 | 主要内容 |
|---|---|---|---|
| `grocery-common-dev.yaml` | `GROCERY_DEV` | dev 公共配置 | 环境标识、日志级别、Hikari 连接池 |
| `grocery-common-test.yaml` | `GROCERY_TEST` | test 公共配置 | test 环境标识、DEBUG 日志、精简连接池 |
| `user-service-dev.yaml` | `GROCERY_DEV` | dev 用户服务 | JWT 过期时间、安全日志级别 |
| `user-service-test.yaml` | `GROCERY_TEST` | test 用户服务 | 较短 JWT 有效期、安全日志级别 |
| `product-service-dev.yaml` | `GROCERY_DEV` | dev 商品服务 | 库存预警阈值、服务日志级别 |
| `product-service-test.yaml` | `GROCERY_TEST` | test 商品服务 | 更低的库存阈值、DEBUG 日志 |
| `order-service-dev.yaml` | `GROCERY_DEV` | dev 订单服务 | 最大购买数、订单开关、Feign 超时 |
| `order-service-test.yaml` | `GROCERY_TEST` | test 订单服务 | 更严格购买数、更短 Feign 超时 |

本地样例保存在：

```text
config/nacos/dev/
config/nacos/test/
```

这些文件只包含非敏感配置，可以提交到 Git；真实密码、JWT 密钥不进入这些文件。

## 3. 多环境设计

通过两个环境变量切换：

| 变量 | dev | test |
|---|---|---|
| `APP_ENV` | `dev` | `test` |
| `NACOS_CONFIG_GROUP` | `GROCERY_DEV` | `GROCERY_TEST` |

启动 dev：

```bash
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV docker compose up -d --build
```

启动 test：

```bash
APP_ENV=test NACOS_CONFIG_GROUP=GROCERY_TEST docker compose up -d --build
```

dev 与 test 的差异包括：

- 日志级别：dev 为 INFO，test 为 DEBUG。
- 数据库连接池：dev 最大 5，test 最大 2。
- 订单最大购买数：dev 为 5，test 为 3。
- JWT 有效期：dev 为 7200 秒，test 为 900 秒。
- Feign 超时：test 更短，便于快速暴露依赖问题。

## 4. 动态配置验证

订单服务新增：

```java
@RestController
@RefreshScope
@RequestMapping("/api/orders/config")
public class OrderConfigController {

    @Value("${grocery.common.env:unknown}")
    private String environment;

    @Value("${grocery.order.max-quantity:5}")
    private int maxQuantity;

    @Value("${grocery.order.enabled:true}")
    private boolean orderEnabled;

    @GetMapping
    public Map<String, Object> config() {
        return Map.of(
                "environment", environment,
                "maxQuantity", maxQuantity,
                "orderEnabled", orderEnabled
        );
    }
}
```

`@RefreshScope` 使 Bean 在 Nacos 配置变更后重新创建，`@Value` 重新注入。验证脚本 `scripts/config-test.sh`：

1. 登录 Nacos OpenAPI，读取 `order-service-<env>.yaml`。
2. 通过网关登录 resident，读取 `/api/orders/config`。
3. 把 `max-quantity` 从 5 改成 6（test 环境从 3 改成 4）。
4. 不重启、不重新打包，轮询接口直到值变为 6/4。
5. 恢复原配置，再次确认恢复成功。

实际运行结果：

```text
环境: dev
变更前 maxQuantity: 5
变更后 maxQuantity: 6
PASS 动态配置已生效，无需重启服务
PASS 配置已恢复为 5
=== 结果: 配置读取 + 动态刷新 + 恢复 全部通过 ===
```

test 环境也验证通过：环境为 `test`，`maxQuantity` 从 3 变为 4 再恢复。

## 5. 安全配置

- `.env` 已在 `.gitignore` 中，不提交。
- 提供 `.env.example`，只包含占位符。
- `README.md` 说明本地如何生成 `.env` 和设置 `JWT_SECRET`。
- Nacos 配置只放非敏感参数：日志、连接池、业务阈值、超时；数据库密码、JWT 密钥、Nacos Token 仍通过 `.env`/环境变量注入。
- Nacos 开启鉴权，配置发布脚本从 `.env` 读取 `NACOS_PASSWORD`，不在代码或文档中写死真实密码。
- 文档中的 Token 只使用 `<JWT>` 或 `<NACOS_ACCESS_TOKEN>` 占位符。

## 6. 验证命令

```bash
# 1. 发布 dev/test 配置到 Nacos
bash scripts/init-config.sh

# 2. 启动 dev 环境
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV docker compose up -d --build

# 3. 查看配置是否被服务读取
TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"resident","password":"password"}' \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')

curl -s http://localhost:8080/api/orders/config \
  -H "Authorization: Bearer $TOKEN"

# 4. 动态变更并自动恢复
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV bash scripts/config-test.sh

# 5. 切换 test 环境
APP_ENV=test NACOS_CONFIG_GROUP=GROCERY_TEST docker compose up -d
APP_ENV=test NACOS_CONFIG_GROUP=GROCERY_TEST bash scripts/config-test.sh
```

## 7. 截图

保存到 `docs/homework/week-10/screenshots/`：

- `nacos-config-list.png`：Nacos 配置列表，包含 dev/test 的 Data ID 和 Group。
- `init-config.png`：`scripts/init-config.sh` 发布成功。
- `config-runtime.png`：`/api/orders/config` 返回 `environment=dev`、`maxQuantity=5`。
- `config-before-after.png`：`config-test.sh` 显示 5→6→5（或 test 3→4→3）。
- `config-test-pass.png`：脚本最终全部通过。
- `env-test.png`：test 环境返回 `environment=test`、`maxQuantity=3`。
- `env-example.png`：`.env.example` 与 `.gitignore` 中的 `.env`。
- `security-check.png`：`git check-ignore -v .env` 输出。
