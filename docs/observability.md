# 可观测性设计

## 组件

| 组件 | 端口 | 用途 |
|---|---|---|
| Prometheus | 9090 | 抓取各服务 `/actuator/prometheus` 指标 |
| Grafana | 3000 | 可视化 Prometheus 指标 |
| Zipkin | 9411 | 查看 Micrometer Tracing 链路 |

## 服务接入

六个服务都引入：

- `micrometer-registry-prometheus`
- `micrometer-tracing-bridge-brave`
- `zipkin-reporter-brave`

并打开：

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
  tracing:
    sampling:
      probability: 1.0
    export:
      zipkin:
        endpoint: ${ZIPKIN_ENDPOINT:http://zipkin:9411/api/v2/spans}
```

## 启动

```bash
docker compose up -d zipkin prometheus grafana
```

访问：

- Prometheus：`http://127.0.0.1:9090`
- Grafana：`http://127.0.0.1:3000`，默认 `admin/admin`，可用 `.env` 的 `GRAFANA_PASSWORD` 覆盖
- Zipkin：`http://127.0.0.1:9411`

## 验证

```bash
# 指标端点
curl -s http://localhost:8080/actuator/prometheus | head

# Prometheus targets
curl -s http://localhost:9090/api/v1/targets | head

# Zipkin 已注册服务
curl -s http://localhost:9411/api/v2/services
```

Grafana 已通过 provisioning 自动配置 Prometheus 数据源；在 Explore 中查询 `up`、`http_server_requests_seconds_count` 等指标。

## 说明

当前是课程级可观测性：

- 指标和链路已接入；
- 没有配置告警规则和 Grafana 面板 JSON；
- 没有接入 ELK 日志聚合；
- 采样率为 1.0，生产环境应降低采样率。
