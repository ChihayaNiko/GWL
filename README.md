# GWL 创意工坊 · 本地版

后端使用 Java 17、Spring Boot 3.5.7、Spring JDBC 和 MySQL 8.4。静态前端放在 `src/main/resources/static`，由同一个服务提供。

## 本机启动

macOS 需要 JDK 17、Maven 3.9 和 MySQL 8.4，可用 `brew install openjdk@17 maven mysql@8.4`。双击 Start.command 或在项目根目录执行 `./Start.command`，打开 http://127.0.0.1:8765 。首次构建需要联网下载依赖。按 Ctrl+C 停止网站。数据库单独运行，停止命令为 `/opt/homebrew/opt/mysql@8.4/bin/mysqladmin --defaults-file="$PWD/.local/admin.cnf" shutdown`。

启动脚本使用独立的 MySQL 数据目录 `.local/mysql` 和回环端口 13306，初始化 gwl 和 gwl_test 两个库。密码随机生成，保存在权限受限的 `.local/env` 和 `.local/admin.cnf`。不要删除、分享或提交 .local。首次启动空库会写入示例。若使用已有 MySQL，请单独创建 utf8mb4 库和受限用户，配置 GWL_MYSQL_PORT、GWL_DB、GWL_USER、GWL_PASSWORD 后执行 `mvn package` 和 `java -jar target/workshop-1.0.0.jar`。默认连接仅供本机使用。

## 旧版迁移与验证

已有 SQLite 的用户仅在第一次启动网站之前执行 `bash scripts/mysql.sh`，再执行 `python3 scripts/migrate.py`。脚本只读打开 community.sqlite，在一个事务中迁移四张表，随后逐字段比对，目标库非空时拒绝写入。保留旧文件作为备份。运行网站不依赖 Python 或 SQLite。

单元测试运行 `mvn test`。集成测试先在一个终端运行 `GWL_DB=gwl_test GWL_PORT=8766 ./Start.command`，再在另一终端运行 `python3 scripts/smoke.py`。测试将写入独立测试库，覆盖双会话授权、拒收存档、发布、预览、原始下载、收藏、举报下架与撤回。

## 体验流程

1. 首次运行生成七篇虚构短篇。点击卡片预览，在预览中下载。点作者署名按名称检索，点击心形收藏。
2. 点击发布作品，手动选择 example.gwl 或下载的示例，填写署名并确认原创或已获授权。文件先在浏览器初筛，确认后提交本机服务做完整验证。保存原始字节，允许重复发布。没有目录扫描、云同步或游戏运行功能。
3. 在我的发布中打开作品即可撤回。使用另一个浏览器配置文件可模拟另一名读者。身份使用一年期本机 Cookie，清除后失去该身份。署名可重名，并非认证账户。
4. 预览中提交版权申诉或举报。管理员在本目录另开终端执行 `scripts/admin.sh reports`，依次显示举报编号、作品编号、署名、原因、说明和状态。核实后执行 `scripts/admin.sh remove 1` 下架或 `scripts/admin.sh dismiss 1` 驳回，1 替换为举报编号。下架和撤回均停止展示、预览和新下载，保留数据库记录，不能追回已有副本。授权真实性及文字中是否夹带原作内容需要人工判断。

## 本地采用的 GWL v1 子集

参见 example.gwl。文件名在选择时要求 .gwl。UTF-8 无 BOM，最多 1 MiB。只允许以下字段，拒绝重复键、额外字段及类型不符。

- format 固定 gwl，version 为整数 1，kind 仅 story，拒绝私人 save。title 最多 80 字。mode 使用 side 或 after。
- source 暂定为 scene（场景定位，160 字）和 summary（摘要，500 字）。
- turns 暂定为 1 至 2000 个单对白对象，每个含 speaker（40 字）和 text（2000 字）。旁白可署名“旁白”。cursor 为整数，范围从 0 至 turns 长度减一。
- 文字不得为空白，禁止控制字符、尖括号、常见链接协议和疑似长编码串。文件中没有脚本、附件或媒体字段。内容始终作为文本展示。规则可能误拒部分正常文本，也无法识别所有伪装数据。
- 已用 GalWithoutLimit 播放器导出的 GWL v1 分享文件通过本地发布、下载及重新读取测试，私人存档被拒绝。两套服务仍相互独立。
