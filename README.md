# GWL 创意工坊 · V0.6 本地版

玩家在本机运行游戏，工坊负责分享无素材的剧情。网站只监听 127.0.0.1，不扫描游戏目录，也不会自动上传文件。

## 启动

macOS 需要 JDK 17、Maven 3.9、MySQL 8.4、Node.js 22.18+ 和 npm。可通过 Homebrew 安装。双击 Start.command 或在项目根目录执行 `./Start.command`，打开 http://127.0.0.1:8765 。首次构建联网下载依赖，日常使用无需联网。脚本在源码更新后重新构建。按 Ctrl+C 停止网站。数据库单独运行，在 Apple Silicon Mac 上用以下命令停止。

```bash
/opt/homebrew/opt/mysql@8.4/bin/mysqladmin --defaults-file="$PWD/.local/admin.cnf" shutdown
```

脚本在端口 13306 启动独立 MySQL，数据库为 gwl 和 gwl_test。随机密码存放于权限受限的 `.local/env` 和 `.local/admin.cnf`。请保护整个 `.local` 目录，不要删除、分享或提交。

## 从旧版升级

- 先备份数据库，停止旧服务。旧 MySQL 表会自动登记为 Flyway V1，在此基础上依次执行 V2 至 V5。空库会按顺序建表并生成 7 篇虚构短篇。请勿将应用指向其他项目的数据库。
- 如需保留原游客作品和收藏，请在原浏览器保留 Cookie，点击「登录」→「注册账号」，先注册再操作。注册会一次性认领该浏览器旧记录。直接登录会替换旧 Cookie，不会合并数据。缺失旧 Cookie 时无法自动认领。
- 仍使用 SQLite 的旧用户仅在首次创建 MySQL 空库后、启动网站前执行 `bash scripts/mysql.sh` 及 `python3 scripts/migrate.py`。导入器只读打开 community.sqlite，迁移后逐字段核对。非空目标会拒绝覆盖。日常运行不依赖 Python。

## 创作者中心、排行榜与推荐

- 登录后打开 [创作者中心](http://127.0.0.1:8765/#/studio)，按全部或单部在架作品查看 7、30、90 天的每日趋势，切换预览、下载、点赞、收藏、评论。管理列表还可编辑作品信息或上传新版本。未发布时提供首次发布入口。
- [排行榜](http://127.0.0.1:8765/#/rankings) 支持今日、近 7 天、近 30 天和总榜，按游戏及指标筛选。只展示有得分的作品。热度按下载 + 点赞 × 2 + 收藏 × 3 + 评论 × 2 计算。暂无互动时榜单可以为空。
- 发现页「为你推荐」参考当前账号点赞、收藏的作品和关注的作者，详情页按游戏、标签、作者展示相似作品。推荐只使用工坊内数据，不调用外部模型。
- 日界线采用北京时间。V0.6 开始按作品和日期汇总成功的预览及下载请求，包括作者本人和重复请求，不统计独立读者。旧版下载量、点赞和收藏会保留，未记录发生日期的数据不计入区间榜或趋势。已取消的互动不再计入。详见 [V0.6 接口与统计说明](docs/v06.md)。

## 游戏专区与作品版本

- 打开游戏广场查看各专区。游戏名称和标签由工坊保存，下载文件仍是 GWL v1 JSON。名称仅作分类，不代表已核验原作兼容性。示例使用虚构游戏，旧版未标记的玩家作品归入“未分类”。
- 登录后发布作品，选择已有游戏或输入新名称。最多设置 6 个标签，每个 16 字，使用中英文逗号分隔。作者可后续调整分区和标签。
- 作品详情链接使用 `#/works/作品编号`，能在运行同一工坊的浏览器中直接打开。旧作从第 1 版开始，旧作初版时间为迁移时间。作者手动上传新文件并填写更新说明后版本号递增，作品链接、评论和收藏保持不变。版本记录可查看或下载指定版本。撤回或下架会同时关闭所有版本。
- 游戏与版本属于社区元数据，无需修改游戏客户端。当前网站只监听本机，链接无法跨设备公开访问。

## 社区互动

点赞表达认可，收藏用于个人书架，两者互不影响。访客可浏览评论。登录后可以发表评论或回复一级评论，评论最多 500 字。作者可删除自己的评论，管理员也可处理评论。删除主评论后保留其他人的回复。

从注册作者的主页关注或取消关注。关注、点赞、评论、回复，以及关注作者的发布和版本更新会产生站内通知。通知仅对接收者可见，支持全部标记已读。示例作者没有真实账号。接口与字段详见 [版本说明](docs/v05.md)。

## 账号与权限

- 访客可检索、预览、下载和查看作者主页。登录后可手动选择 example.gwl，确认原创或授权并发布，署名来自当前账号。支持收藏、举报、撤回自己的作品。点击作者进入其公开主页，示例作者按名称筛选。
- 邮箱用于本地登录，不公开展示，不发送邮件。邮箱和昵称分别唯一。请用测试邮箱和独立密码。点击右上角头像编辑昵称、头像和简介，或修改密码、退出。密码至少 10 个字符且不超过 72 个 UTF-8 字节，使用 BCrypt 保存。会话最长 30 天，登录凭据仅以摘要存库，改密使其余会话失效。
- 注册默认是普通用户。管理员需由本机维护者授权。个人主页地址 `#/users/12` 的数字是账号 ID。在项目根目录执行 `scripts/admin.sh grant 12` 授权，或 `scripts/admin.sh revoke 12` 取消，替换为目标 ID。刷新页面后管理员可进入「审核」，预览、下架或驳回。仍可用 `scripts/admin.sh reports`、`scripts/admin.sh remove 1`、`scripts/admin.sh dismiss 1` 处理举报，后两条使用举报编号。
- 下架和撤回立即停止展示和新下载，不能追回已有副本。版权与授权仍需人工判断。未接入邮箱验证、忘记密码邮件、生产限流或公网 HTTPS，当前配置仅供本机。

## 开发与测试

前端位于 frontend，使用 Vue 3、TypeScript、Vite、Pinia 和 Vue Router。构建使用 Rollup 官方 WebAssembly 版本。后端使用 Java 17、Spring Boot、Spring Security 和 JDBC。Controller 负责 HTTP，Accounts 和 WorkService 管理业务与事务，Repository 负责持久化。Flyway 脚本在 src/main/resources/db/migration。历史 sessions 表的口令仅用于旧数据认领和关联作品，新登录仅通过 login_sessions 校验。

- `bash scripts/build.sh` 运行前端测试、类型检查、Vite 构建、Java 测试并打包。仅执行 Maven 不会重新编译前端。
- 开发时启动本机后端，再在 frontend 下执行 `npm run dev`。生产构建与前端开发环境都使用相对 API 路径。
- 集成测试在独立终端执行 `GWL_DB=gwl_test GWL_PORT=8766 ./Start.command`，再执行 `python3 scripts/smoke.py` 、`python3 scripts/legacy_test.py`、`python3 scripts/v05_test.py`、`python3 scripts/v06_test.py` 和 `python3 scripts/period_test.py`。脚本写入合成测试数据，验证权限、会话、文件往返、审核与旧身份认领。测试和主站请使用不同浏览器配置文件，同域不同端口共享 Cookie。
- 如已有独立本机 MySQL，先准备空 utf8mb4 库和具备读写、CREATE、REFERENCES、ALTER、INDEX 权限的专用账号。设置 GWL_MYSQL_PORT、GWL_DB、GWL_USER、GWL_PASSWORD 后执行 `bash scripts/build.sh` 及 `java -jar target/workshop-0.6.0.jar`。配套管理脚本只操作默认本机实例。

## 本地采用的 GWL v1 子集

参见 example.gwl。文件名在选择时要求 .gwl。UTF-8 无 BOM，最多 1 MiB。只允许以下字段，拒绝重复键、额外字段及类型不符。

- format 固定 gwl，version 为整数 1，kind 仅 story，拒绝私人 save。title 最多 80 字。mode 使用 side 或 after。
- source 暂定为 scene（场景定位，160 字）和 summary（摘要，500 字）。
- turns 暂定为 1 至 2000 个单对白对象，每个含 speaker（40 字）和 text（2000 字）。旁白可署名“旁白”。cursor 为整数，范围从 0 至 turns 长度减一。
- 文字不得为空白，禁止控制字符、尖括号、常见链接协议和疑似长编码串。文件中没有脚本、附件或媒体字段。内容始终作为文本展示。规则可能误拒部分正常文本，也无法识别所有伪装数据。
- 已用 GalWithoutLimit 播放器导出的 GWL v1 分享文件通过本地发布、下载及重新读取测试，私人存档被拒绝。两套服务仍相互独立。
