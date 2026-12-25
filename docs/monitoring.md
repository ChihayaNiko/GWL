# GWL 本机监控

打开 [Grafana 运行监控](http://127.0.0.1:13000/d/gwl-overview/) 查看 32 个面板。使用 [Prometheus 采集状态](http://127.0.0.1:19090/targets) 核对实例，通过[告警列表](http://127.0.0.1:19090/alerts)查看触发原因。采集和规则评估间隔为 5 秒，MySQL 与 Redis 后台采样间隔为 10 秒。无请求时分位数显示横线。初次启动等待约 30 秒。

## 启动与验证

使用本项目的 JDK 21、MySQL 和 Python 3。完整弹幕指标还需要 Redis 和 Kafka。当前 Mac 已在 .local/obs 准备好 Prometheus 和 Grafana。全新 Mac 可先用 Homebrew 安装 prometheus 和 grafana，无需启动 Homebrew 服务。脚本也接受 PROMETHEUS_BIN 和 GRAFANA_PREFIX 指定安装路径。Grafana 13 缺少 Prometheus 插件时，脚本通过 Grafana CLI 安装 13.3.2，首次需要联网。

在项目目录开两个终端。第一次启动前生成本机令牌，已有文件不会覆盖。工坊服务启动时读取令牌，先前已运行的服务应重启一次。

```bash
# 终端一
bash scripts/monitor.sh init
./Start.command
```

```bash
# 终端二
bash scripts/monitor.sh main
```

用第三个终端运行 `python3 -B scripts/monitor_test.py`，验证匿名和错误令牌被拒绝、健康状态、抓取目标、Grafana 数据源、47 个表达式以及 9 条告警规则。检验表达式能执行不代表每个时刻都有样本。按 Ctrl+C 停止监控，工坊进程独立运行。脚本未配置系统自动启动。

三实例实验先停止当前监控，保留主站亦可。运行 `bash scripts/live-lab.sh`，另开终端执行 `bash scripts/monitor.sh lab`，就绪后运行 `python3 -B scripts/monitor_test.py lab`。该模式仅抓取 8766–8768。主站模式仅抓取 8765。两个模式使用独立的 Prometheus 数据目录，各自保留时间目标 7 天、容量目标 1 GB。MySQL 和 Redis 的服务器级指标仍会包含共用中间件的其他负载。

## 如何定位问题

1. 先看可抓取实例、业务请求量、状态码和最慢接口。HTTP P99 来自一分钟直方图估算，剔除监控和静态资源目录。接口按路由模板聚合。检查 CPU、JVM 堆、数据库连接池和读取排队线程。
2. 下载变慢时一起看正文回源、租约等待、缓存熔断和 MySQL 行锁等待。下载与预览读取成功包含重试，不能作为唯一下载量。MySQL 行锁等待取全局累计值的变化率。Redis 指标来自 INFO。任一依赖采样失败时可用性变为 0，其他数值可能保留上次结果。
3. 弹幕延迟时先检查限流和接受速率，再看消费者分区分配、读取积压及处理耗时。Kafka lag 取客户端观测的最大分区读取积压，不能替代 broker 已提交偏移差。批次耗时从首条 Kafka 消息的时间戳算到本批处理结束，包含等待与重试，未含浏览器渲染。确认写入死信仅统计全部发送确认的批次，可能因重投而重复。
4. 共享补偿任务表按状态取各节点最大值，避免简单相加。多节点采样时刻不同，任务消除后可能短暂显示旧值。人工任务到「管理后台 → 弹幕补偿」处理。用测试库执行 [故障演练](kafka-recovery.md)。
5. 最后检查 WebSocket 连接、写出帧、弹幕条数、丢弃及错误。写出成功不能证明客户端收取。需要端到端交付数据时运行[弹幕压测](live.md)。

告警阈值见 [alerts.yml](../monitoring/alerts.yml)。抓取中断、依赖失效或缓存持续熔断 30 秒，连接池等待 1 分钟，业务 5xx 比例超过 5% 持续 2 分钟，消费者积压超过 1000 持续 1 分钟，到期任务逾期超过 60 秒再持续 30 秒，人工任务持续 30 秒，或一分钟内发生弹幕丢弃、写出异常时触发对应规则。仅提供本机可视告警，没有发送外部通知。

## 安全和边界

Actuator 只开放 health 与 prometheus 两个 GET 路径，未设置至少 32 字符的令牌时拒绝访问。令牌与 Grafana 初始管理员密码位于 .local/obs 下的 token 和 grafana-password，禁止提交。Grafana 本机匿名访问为只读，Prometheus 本机查询无需登录，任何本机用户都可能查看指标。禁止公网转发。当前仅为指标监控，不记录剧情正文、用户身份或请求参数作为自定义标签，不提供逐请求 Trace ID、集中日志或客户端埋点。Grafana 的 Canvas 插件和 Linux /proc 进程信息在本机可能不可用，本仪表盘只使用 Stat 与 Time series。
