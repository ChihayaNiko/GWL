# GWL 本机容器部署

在仓库根目录执行命令。Docker 版只监听本机，和原有 Start.command 各自运行。浏览器请用 [localhost:18765](http://localhost:18765/) 而非数字 IP，后者会被 Host 校验拒绝。两个地址使用不同 Cookie。容器不能通过回环地址连接宿主机的 GalWithoutLimit，网页仍可逐句预览和发弹幕，下载后可在本机客户端打开。

## 运行

需要本机 Docker Engine、Compose v2.20.2 或更新版、BuildKit、Python 3、Bash 和 OpenSSL。Apple Silicon 本机使用 Colima 的 gwl 配置，4 核、5 GiB 内存，独立 Docker 上下文。若已停止该虚拟机，先执行以下命令。Docker Desktop 用户可以跳过这一步。

```bash
mkdir -p "$PWD/.local/compose"
colima start gwl --cpu 4 --memory 5 --disk 18 --vm-type vz --mount "$PWD/.local/compose:w" --activate=false --ssh-config=false
```

脚本默认优先使用本机 gwl 虚拟机的 Unix 套接字，遵循显式指定的 DOCKER_CONTEXT 或 DOCKER_HOST。仅在本机执行，Docker 应能读取项目的 .local/compose 子目录。无需挂载游戏目录或原有数据库。

```bash
bash scripts/docker.sh up
bash scripts/docker.sh ps
bash scripts/docker.sh logs app1
python3 -B scripts/docker_test.py
bash scripts/docker.sh stop
```

- up 复用已构建的 gwl-workshop:local，首次没有镜像时走源码构建。更新代码后显式执行 source 或 prebuilt。
- source 在 Docker 内使用 Node 22、Maven 和 JDK 21 执行测试、构建 Vue 页面并打包 Spring Boot，最终只复制 JAR 到 JRE 镜像。需要容器能访问镜像仓库、npm 和 Maven Central。
- prebuilt 在宿主机运行 scripts/build.sh，再通过 Docker 构建相同的 JRE 运行层。适合本机已有构建工具、依赖缓存及基础镜像的情况。当前 Mac 验证的是这条路径。
- stop 保留容器和卷，down 删除该项目容器与网络并保留卷。下次运行 up 即可恢复。没有配置系统登录自启。

## 端口和存储

| 本机入口 | 用途 |
| --- | --- |
| [工坊](http://localhost:18765/) | Nginx 分发 HTTP 和 WebSocket 到 app1、app2、app3 |
| [Grafana](http://127.0.0.1:13001/d/gwl-overview/) | 本机匿名只读监控 |
| [Prometheus](http://127.0.0.1:19091/targets) | 检查三个实例和告警 |

MySQL、Redis、Kafka 与应用不映射宿主机端口。app1 在中间件就绪后执行 Flyway 迁移，其余实例等待 app1 健康。WebSocket 使用同源握手和 Nginx Upgrade，存量连接在节点退出时需要客户端重连。应用以 UID 10001 运行。网关保留浏览器 Host，拒绝对外提供 Actuator 接口，内部抓取使用独立令牌。

五个命名卷分别保存 MySQL、Redis AOF、Kafka、Prometheus 和 Grafana 数据。首次启动生成 .local/compose/env，包含随机数据库凭据、监控令牌及 Grafana 初始密码。请连同数据安全备份，勿提交或分享，删除后新生成的密码无法访问旧卷。Docker 管理员可查看环境变量。不要向公网暴露此次部署。单机单副本不提供跨机容灾，数据卷不能代替备份。

## 验收

启动脚本等待容器就绪后执行只读验收，检查网关访问、Host 和 Origin 拒绝、Actuator 隔离、三个应用的抓取状态、数据库和 Redis 指标、弹幕服务与 Grafana 数据源和看板。若未通过，使用 logs 查看对应服务，并通过 Prometheus 的 Targets 判断是否仍在预热。脚本不会自动删除卷。
