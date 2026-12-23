# GWL 创意工坊 · V0.3 本地版

玩家在本机运行游戏，工坊负责分享无素材的剧情。网站只监听 127.0.0.1，不扫描游戏目录，也不会自动上传文件。

## 启动

macOS 需要 JDK 17、Maven 3.9、MySQL 8.4、Node.js 22.18+ 和 npm。可通过 Homebrew 安装。双击 Start.command 或在项目根目录执行 `./Start.command`，打开 http://127.0.0.1:8765 。首次构建联网下载依赖，日常使用无需联网。脚本在源码更新后重新构建。按 Ctrl+C 停止网站。数据库单独运行，在 Apple Silicon Mac 上用以下命令停止。

```bash
/opt/homebrew/opt/mysql@8.4/bin/mysqladmin --defaults-file="$PWD/.local/admin.cnf" shutdown
```

脚本在端口 13306 启动独立 MySQL，数据库为 gwl 和 gwl_test。随机密码存放于权限受限的 `.local/env` 和 `.local/admin.cnf`。请保护整个 `.local` 目录，不要删除、分享或提交。

## 从旧版升级

- 先备份数据库，停止旧服务。旧 MySQL 表会自动登记为 Flyway V1，在此基础上执行 V2。空库会按顺序建表并生成 7 篇虚构短篇。请勿将应用指向其他项目的数据库。
- 如需保留原游客作品和收藏，请在原浏览器保留 Cookie，点击「登录」→「注册账号」，先注册再操作。注册会一次性认领该浏览器旧记录。直接登录会替换旧 Cookie，不会合并数据。缺失旧 Cookie 时无法自动认领。
- 仍使用 SQLite 的旧用户仅在首次创建 MySQL 空库后、启动网站前执行 `bash scripts/mysql.sh` 及 `python3 scripts/migrate.py`。导入器只读打开 community.sqlite，迁移后逐字段核对。非空目标会拒绝覆盖。日常运行不依赖 Python。

## 账号与权限

- 访客可检索、预览、下载和查看作者主页。登录后可手动选择 example.gwl，确认原创或授权并发布，署名来自当前账号。支持收藏、举报、撤回自己的作品。点击作者进入其公开主页，示例作者按名称筛选。
- 邮箱用于本地登录，不公开展示，不发送邮件。邮箱和昵称分别唯一。请用测试邮箱和独立密码。点击右上角头像编辑昵称、头像和简介，或修改密码、退出。密码至少 10 个字符且不超过 72 个 UTF-8 字节，使用 BCrypt 保存。会话最长 30 天，登录凭据仅以摘要存库，改密使其余会话失效。
- 注册默认是普通用户。管理员需由本机维护者授权。个人主页地址 `#/users/12` 的数字是账号 ID。在项目根目录执行 `scripts/admin.sh grant 12` 授权，或 `scripts/admin.sh revoke 12` 取消，替换为目标 ID。刷新页面后管理员可进入「审核」，预览、下架或驳回。仍可用 `scripts/admin.sh reports`、`scripts/admin.sh remove 1`、`scripts/admin.sh dismiss 1` 处理举报，后两条使用举报编号。
- 下架和撤回立即停止展示和新下载，不能追回已有副本。版权与授权仍需人工判断。未接入邮箱验证、忘记密码邮件、生产限流或公网 HTTPS，当前配置仅供本机。

## 开发与测试

前端位于 frontend，使用 Vue 3、TypeScript、Vite、Pinia 和 Vue Router。构建使用 Rollup 官方 WebAssembly 版本。后端使用 Java 17、Spring Boot、Spring Security 和 JDBC。Controller 负责 HTTP，Accounts 和 WorkService 管理业务与事务，Repository 负责持久化。Flyway 脚本在 src/main/resources/db/migration。历史 sessions 表的口令仅用于旧数据认领和关联作品，新登录仅通过 login_sessions 校验。

- `bash scripts/build.sh` 运行前端测试、类型检查、Vite 构建、Java 测试并打包。仅执行 Maven 不会重新编译前端。
- 开发时启动本机后端，再在 frontend 下执行 `npm run dev`。生产构建与前端开发环境都使用相对 API 路径。
- 集成测试在独立终端执行 `GWL_DB=gwl_test GWL_PORT=8766 ./Start.command`，再执行 `python3 scripts/smoke.py` 和 `python3 scripts/legacy_test.py`。脚本写入合成测试数据，验证权限、会话、文件往返、审核与旧身份认领。测试和主站请使用不同浏览器配置文件，同域不同端口共享 Cookie。
- 如已有独立本机 MySQL，先准备空 utf8mb4 库和具备读写、CREATE、REFERENCES、ALTER、INDEX 权限的专用账号。设置 GWL_MYSQL_PORT、GWL_DB、GWL_USER、GWL_PASSWORD 后执行 `bash scripts/build.sh` 及 `java -jar target/workshop-0.3.0.jar`。配套管理脚本只操作默认本机实例。

## 本地采用的 GWL v1 子集

参见 example.gwl。文件名在选择时要求 .gwl。UTF-8 无 BOM，最多 1 MiB。只允许以下字段，拒绝重复键、额外字段及类型不符。

- format 固定 gwl，version 为整数 1，kind 仅 story，拒绝私人 save。title 最多 80 字。mode 使用 side 或 after。
- source 暂定为 scene（场景定位，160 字）和 summary（摘要，500 字）。
- turns 暂定为 1 至 2000 个单对白对象，每个含 speaker（40 字）和 text（2000 字）。旁白可署名“旁白”。cursor 为整数，范围从 0 至 turns 长度减一。
- 文字不得为空白，禁止控制字符、尖括号、常见链接协议和疑似长编码串。文件中没有脚本、附件或媒体字段。内容始终作为文本展示。规则可能误拒部分正常文本，也无法识别所有伪装数据。
- 已用 GalWithoutLimit 播放器导出的 GWL v1 分享文件通过本地发布、下载及重新读取测试，私人存档被拒绝。两套服务仍相互独立。
