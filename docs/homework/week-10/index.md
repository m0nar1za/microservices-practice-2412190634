# Week 10 大作业实践：Nacos 配置管理

## 1. 配置中心

### 实现思路

三个业务服务都引入 `spring-cloud-starter-alibaba-nacos-config`，通过 `spring.config.import` 从 Nacos 导入公共配置和服务配置：

```yaml
spring:
  config:
    import:
      - optional:nacos:grocery-common-${APP_ENV:dev}.yaml
      - optional:nacos:user-service-${APP_ENV:dev}.yaml
  cloud:
    nacos:
      config:
        server-addr: ${NACOS_SERVER_ADDR:localhost:8848}
        group: ${NACOS_CONFIG_GROUP:GROCERY_DEV}
        file-extension: yaml
        refresh-enabled: true
```

从 Nacos 集中管理的非敏感配置包括：

- 日志级别
- Hikari 数据库连接池参数
- JWT 过期时间
- 商品库存预警阈值
- 订单最大购买数、订单开关
- Feign 连接/读取超时

Data ID 命名规则：

```text
grocery-common-<env>.yaml
<service-name>-<env>.yaml
```

dev/test 共 8 个配置，完整 Data ID、Group 和用途见 [配置中心设计](../../configuration.md)。

### 运行命令

```bash
# 发布配置到 Nacos
bash scripts/init-config.sh

# 启动完整服务栈
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV docker compose up -d --build
```

### 运行结果

`scripts/init-config.sh` 成功发布：

```text
PUBLISH  GROCERY_DEV/grocery-common-dev.yaml
PUBLISH  GROCERY_DEV/order-service-dev.yaml
PUBLISH  GROCERY_DEV/product-service-dev.yaml
PUBLISH  GROCERY_DEV/user-service-dev.yaml
PUBLISH  GROCERY_TEST/grocery-common-test.yaml
PUBLISH  GROCERY_TEST/order-service-test.yaml
PUBLISH  GROCERY_TEST/product-service-test.yaml
PUBLISH  GROCERY_TEST/user-service-test.yaml
```

订单服务日志显示已监听：

```text
[Nacos Config] Listening config: dataId=grocery-common-dev.yaml, group=GROCERY_DEV
[Nacos Config] Listening config: dataId=order-service-dev.yaml, group=GROCERY_DEV
```

截图：`nacos-config-list.png`、`init-config.png`、`nacos-listener.png`。

## 2. 多环境配置

### 实现思路

用两个环境变量切换：

| 变量 | dev | test |
|---|---|---|
| `APP_ENV` | `dev` | `test` |
| `NACOS_CONFIG_GROUP` | `GROCERY_DEV` | `GROCERY_TEST` |

Compose 中每个业务服务都注入这两个变量，服务再根据变量拼接 Data ID 和 Group。

dev 与 test 的关键差异：

| 配置 | dev | test |
|---|---|---|
| 日志级别 | INFO | DEBUG |
| Hikari 最大连接数 | 5 | 2 |
| 订单最大购买数 | 5 | 3 |
| JWT 有效期 | 7200 秒 | 900 秒 |
| Feign 读取超时 | 3000 ms | 2000 ms |

### 运行命令

```bash
# dev
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV docker compose up -d

# test
APP_ENV=test NACOS_CONFIG_GROUP=GROCERY_TEST docker compose up -d
```

### 运行结果

dev：

```json
{"environment":"dev","maxQuantity":5,"orderEnabled":true}
```

test：

```json
{"environment":"test","maxQuantity":3,"orderEnabled":true}
```

切换 test 后运行 `config-test.sh`，输出 `环境: test`、`变更前 maxQuantity: 3`，动态变更 3→4→3 验证通过。

截图：`env-dev.png`、`env-test.png`、`env-switch.png`。

## 3. 动态配置验证

### 实现思路

订单服务新增 `OrderConfigController`：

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

`scripts/config-test.sh` 通过网关登录 resident，读取 `/api/orders/config`，再用 Nacos v3 Admin API 修改 `order-service-<env>.yaml` 中的 `max-quantity`，轮询接口直到变化，最后恢复原值。整个过程不重新打包、不重启服务。

### 运行命令

```bash
APP_ENV=dev NACOS_CONFIG_GROUP=GROCERY_DEV bash scripts/config-test.sh
```

### 运行结果

```text
=== 1. Nacos 登录与配置读取 ===
已读取 GROCERY_DEV/order-service-dev.yaml

=== 2. 登录网关，读取服务当前配置 ===
环境: dev
变更前 maxQuantity: 5

=== 3. 修改 Nacos 配置：max-quantity 5 -> 6 ===
变更后 maxQuantity: 6
PASS 动态配置已生效，无需重启服务

=== 4. 恢复原配置：max-quantity 6 -> 5 ===
PASS 配置已恢复为 5

=== 结果: 配置读取 + 动态刷新 + 恢复 全部通过 ===
```

test 环境同样通过：3→4→3。

截图：`config-runtime.png`、`config-before-after.png`、`config-test-pass.png`。

## 4. 安全配置

### 实现思路

- `.env` 已被 `.gitignore` 忽略，不提交。
- 提供 `.env.example`，只包含 `change-me` 占位符。
- README 说明 `bash scripts/init-env.sh` 生成 `.env`，以及 `JWT_SECRET`、`NACOS_PASSWORD` 的来源。
- Nacos 中只放非敏感配置；数据库密码、JWT 密钥、Nacos Token 仍由 `.env` 注入。
- 文档中的 Token 只使用 `<JWT>`、`<NACOS_ACCESS_TOKEN>` 占位符。
- Nacos Config 开启鉴权，`init-config.sh` 从 `.env` 读取密码，不写死真实密码。

### 运行命令

```bash
git check-ignore -v .env
git status --short
bash -n scripts/init-env.sh scripts/init-config.sh scripts/config-test.sh
```

### 运行结果

- `git check-ignore -v .env` 命中 `.gitignore` 中的 `.env` 规则。
- `.env` 不出现在 `git status` 中。
- `.env.example` 中只有占位符，没有真实密码或 JWT 密钥。
- 三个脚本通过 `bash -n` 语法检查。

截图：`env-example.png`、`security-check.png`。

## 5. 截图清单

保存目录：`docs/homework/week-10/screenshots/`

| 文件 | 内容 |
|---|---|
| `nacos-config-list.png` | Nacos 配置列表，包含 dev/test Data ID 和 Group |
| `init-config.png` | `scripts/init-config.sh` 发布 8 个配置成功 |
| `nacos-listener.png` | 订单服务日志显示监听两个配置文件 |
| `env-dev.png` | `/api/orders/config` 返回 dev 环境和 maxQuantity=5 |
| `env-test.png` | test 环境返回 maxQuantity=3 |
| `env-switch.png` | Compose 切到 test 的命令和容器状态 |
| `config-runtime.png` | 变更前接口值 |
| `config-before-after.png` | 5→6、6→5 的动态变化 |
| `config-test-pass.png` | `config-test.sh` 全部 PASS |
| `env-example.png` | `.env.example` 的占位符内容 |
| `security-check.png` | `git check-ignore -v .env` 结果 |
