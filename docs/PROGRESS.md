# 进度

> 新会话先读本文件与 `AGENTS.md`，再读 `Personal Agent 开发计划.md`。
> 更新时间：2026-12-01

## 里程碑总览

| 里程碑 | 版本 | 内容 | 状态 |
| --- | --- | --- | --- |
| M0 | v0.0.1 | 工程骨架与 CI | 已完成（CI 绿） |
| M1 | v0.1.0 | 配置与基础设施 | 已完成（标签待验收后打） |
| M2 | v0.2.0 | 对话与流式输出 | 已完成（标签待验收后打） |
| M3 | v0.3.0 | 工具调用与确认 | 已完成（标签待验收后打） |
| M4 | v0.4.0 | 私有知识库 | 已完成（M4-1～M4-5，待作者验收） |
| M5 | v0.5.0 | 长期记忆与画像 | 已完成（M5-1～M5-3，待作者验收） |
| M6 | v0.6.0 | 规划与多步执行 | 已完成（M6-1～M6-3，待作者验收） |
| M7 | v0.7.0 | 定时任务与图片输入 | 已完成（M7-1～M7-3，待作者验收） |
| M8 | v1.0.0 | 打磨与正式发布 | 未开始 |
| M9 | v0.9.0 | 多用户账号与数据隔离（公网 ECS） | 已完成（M9-1～M9-5，待作者验收） |

## M9 说明（偏离任务书，作者已确认）

原任务书明确「不做多用户与账号系统」。2026-12-05 作者决定把 A1ex 部署到公网 ECS，支持多人注册使用，并确认：

- 部署：**公网 ECS**（反向代理 + HTTPS），开放注册、无邮箱验证（靠限流与反向代理防护兜底）。
- 账号：**第一个注册的账号自动成为管理员**，之后注册的都是普通用户；现有数据归第一个管理员。
- 模型 Key：**每个账号自己配置**，不共用。
- 数据隔离：对话、知识库、记忆、计划、定时任务、设置、通知**全部按账号隔离**，工作区也各账号独立。
- 兼容：**现有单用户桌面版保留**在分支 `legacy/desktop-single-user`（main 的 `383f5cb`），出问题可回退/单独发版。

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M9-1 | 账号注册登录与会话（替换启动令牌） | 已完成（见下） |
| M9-2 | 数据按账号隔离（每账号独立 SQLite + 路由数据源） | 已完成（见下） |
| M9-3 | 公网部署安全加固（客户端 IP、代理信任、安全头、部署文档） | 已完成（见下） |
| M9-4 | 账号与管理员界面（改密码、用户管理、每账号设置） | 已完成（见下） |
| M9-5 | 服务器部署文档、备份说明、桌面/服务器发布区分 | 已完成（见下） |

## M9-1 说明

- 迁移 V4：新增 `app_user`（用户名唯一、PBKDF2 密码哈希、角色 admin/user、启用状态）与 `user_session`（只存 token 的 SHA-256、过期时间）。
- 认证：`POST /api/auth/register|login|logout`、`GET /api/auth/me`；密码用 JDK 自带 PBKDF2-HMAC-SHA512（21 万次迭代 + 随机盐，格式 `pbkdf2$sha512$...`）；会话 7 天、活跃滑动续期；Cookie 为 HttpOnly + SameSite=Lax，HTTPS 下可配 Secure。
- 第一个注册者管理员：注册时在锁内判断账号数，第一个是 `admin`，其余 `user`。
- 限流：同一「账号+IP」5 分钟内失败 5 次后登录返回 429；同一 IP 每小时最多注册 10 次。
- 访问控制：`SessionAuthFilter` 替换原来的启动令牌过滤器；保留 Host 校验（默认本机，可配公网域名）、Origin 校验（同源/白名单）；没有会话访问 `/api/**` 返回 401 JSON；静态资源放行到 SPA，前端路由守卫跳登录页。
- 前端：新增登录/注册页、认证 store、路由守卫、顶部显示当前用户与「退出登录」。
- 测试：账号接口 5（首账号管理员/普通用户/非法注册/登录登出/401 与 429）、过滤器规则 3、前端 3（登录成功/失败、退出登录）；原 15 个集成测试的登录辅助统一改为真实注册接口。
- 已知限制：**M9-1 阶段数据还没隔离**，登录后的所有账号共享同一份对话/知识库/记忆（M9-2 处理）；公网部署前必须完成 M9-3 的 HTTPS 与限流加固。

## M9-2 说明

- 方案：没有给 15 张表加 `user_id`，而是**每个账号一个 SQLite 库 + 按登录用户路由的数据源**：`<data-dir>/agent.db` 是中心库（账号/会话 + 第一个管理员的业务数据，沿用老数据），其他账号在 `<data-dir>/users/<账号id>/agent.db`；第一次访问时自动建目录、跑 Flyway。账号之间物理隔离，仓储 SQL 不需要改。
- 路由：`UserContext`（ThreadLocal）由 `SessionAuthFilter` 在请求线程设置/清理；`UserAwareDataSource` 按当前账号取库，没有上下文时回落到中心库（启动、维护任务、单元测试直接构造仓储）。
- 异步任务显式传账号：对话流、计划续跑、知识库导入、记忆提取在虚拟线程里用 `UserContext.runAs` 恢复；定时任务扫描改成「枚举中心库的账号 → 逐个账号跑」，每人的任务、模型 Key、通知都落在自己的库。
- 知识库：内存索引从「全局一份」改成「按账号懒加载」（每账号首次用到知识库时从自己的库载入向量）；检索器依赖 `VectorSearch` 接口，测试仍可直接用 `EmbeddingIndex`。
- 隔离测试：`DataIsolationTest` 注册 A（管理员）和 B，验证对话、知识库文档、记忆、定时任务互相看不到，且 B 的数据落在 `users/<B>/agent.db`。
- 测试：隔离 1；原有全部测试在新路由下通过（测试辅助固定用第一个管理员账号，保持旧断言）。
- 本阶段已知限制（API Key 全局的问题已由 M9-4 解决）：上传文件目录仍共享（访问必须经过各自库里的记录，文件名是服务端 UUID）；计划/步骤的中断恢复启动时只处理中心库，其他账号的恢复留到 M8。

## M0 任务

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M0-1 | 克隆现有仓库并补充 README、`.gitattributes`、`.gitignore`、`AGENTS.md`、进度文件 | 已完成 |
| M0-2 | Maven 多模块、Wrapper、BOM、Spotless | 已完成 |
| M0-3 | Vue 工程、ESLint、Vitest，接入 Maven 打包 | 已完成 |
| M0-4 | `ci.yml` | 已完成（GitHub Actions 首跑通过） |

## 已完成

- **M0-1**：克隆 `BeforeG/A1ex`（初始提交 `b595258`，含 MIT LICENSE 与 README），补充 `README.md`、`AGENTS.md`、`.gitignore`、`.gitattributes`、`docs/PROGRESS.md`。
- **M0-2**：Maven 多模块（`a1ex-parent` + `agent-core` / `agent-infra` / `agent-app`）、Maven Wrapper 3.3.4（Maven 3.10.2）、`spring-boot-dependencies` 4.2.0 与 `langchain4j-bom` 1.24.1 两个 BOM、Spotless（google-java-format 2.0.0，AOSP 风格）、JaCoCo（`agent-core` 行覆盖率 ≥ 80%，`check` 绑在 `verify`）。`./mvnw verify` 通过；`/api/health` 有真实 HTTP 测试。
- **M0-3**：`web/` 用 create-vue 生成（Vue 3 + TS + Router + Pinia + Vitest + ESLint），接入 Element Plus；首页 `/` 显示后端连接卡片（状态/服务名/版本）。`frontend-maven-plugin` 自动下载 Node 26.14.0，在 `generate-resources` 阶段跑 `npm install` → `lint` → `build`，把 `web/dist` 复制进 jar 的 `static/`；**`npm run test:unit` 绑在 `test` 阶段**，所以 `./mvnw verify` 同时跑前后端测试。`docs/FRONTEND.md` 讲清目录、启动方式、请求链路与「改一处文字」实操。截图见 `docs/images/m0-home.png`。

**M0-3 验收记录**（2026-12-01）：`java -jar agent-app/target/agent-app-0.0.1-SNAPSHOT.jar` 启动后，`GET /` 返回 200 + Vue 页面，`GET /api/health` 返回 `{"status":"ok","name":"a1ex","version":"0.0.1-SNAPSHOT"}`，`GET /assets/index-*.js` 返回 200；无头 Edge 截图确认页面渲染出「正常 / a1ex / 0.0.1-SNAPSHOT」。

## 进行中

- **M1-1 目录解析与 bootstrap.json**：`agent-infra` 新增 `infra.config` 包（`ConfigDirectories`、`BootstrapConfigStore`、`DataDirectory`、`DataDirectoryResolver`、`DataDirectoryMover`）；`agent-app` 启动时装配数据目录，`--data-dir` 优先于 `bootstrap.json` 优先于默认 `%USERPROFILE%\.a1ex\data`。

## M1 任务

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M1-1 | 目录解析、`bootstrap.json`、更换与复制数据目录 | 已完成（PR #10 已合并） |
| M1-2 | SQLite、Flyway 初始表 | 已完成（PR #11 已合并） |
| M1-3 | 本地访问安全（令牌、Host/Origin 校验） | 进行中 |
| M1-4 | 首次启动向导与设置页 | 未开始 |

## M1-1 说明

- 解析优先级：`--data-dir` > `bootstrap.json` > `%USERPROFILE%\.a1ex\data`；相对路径按当前工作目录解析。
- 数据目录结构固定为 `agent.db`、`files/`、`logs/`、`backups/`；启动时创建并**实际写探针文件**确认可写（`Files.isWritable` 在 Windows 上不可靠）。
- 路径被文件占用、父级不是目录、无权限：启动直接失败，错误信息带路径与原因。
- 云同步目录（OneDrive、Dropbox、Google Drive、iCloud、坚果云、百度网盘、微云）只记 WARN，不阻止启动。
- 更换目录：先复制 → 逐文件比对大小与 SHA-256 → 成功后原子改写 `bootstrap.json`；旧目录数据保留。相同目录、互为上下级、目标已存在 `agent.db` 三种情况直接拒绝。
- 测试共 34 个：`agent-infra` 29 个（含中文与空格路径、无权限、非法 JSON、复制校验、三种拒绝场景、大小写不同的嵌套目录）+ `agent-app` 5 个（含 3 个启动装配的优先级用例）。
- 踩坑（CI 才暴露）：嵌套目录判断原先对已存在目录取 `toRealPath()`、对新目录用普通绝对路径，GitHub Actions 的 Windows Runner 上两者大小写/联接解析不一致，`startsWith` 漏判导致测试失败。已改为大小写无关的路径前缀比较，并补「大小写不同的同一目录」与「上级目录」两个回归测试。
- 踩坑：`HealthEndpointTest` 一开始会污染真实的 `%USERPROFILE%\.a1ex`，已改为 `@DynamicPropertySource` 指向临时配置目录。

## M1-2 说明

- `agent-infra` 新增 `infra.db`：`SqliteUrls`（连接串带 `foreign_keys=on`、`journal_mode=WAL`、`busy_timeout=5000`、`synchronous=normal`）、`DatabaseMigrator`（Flyway，可重复调用，返回本次执行脚本数）、`resources/db/migration/V1__init.sql`。
- `V1__init.sql` 建 11 张业务表：`conversation`、`message`（含 `thinking` 与 `tool_calls` JSON）、`tool_audit`、`document`、`chunk`（`embedding` BLOB）、`memory`、`scheduled_task`、`task_run`、`notification`、`setting`、`usage_record`；主键 TEXT（UUID），时间 ISO-8601 字符串，布尔 INTEGER，带外键与必要索引。
- `agent-app` 新增 `DatabaseConfiguration`：HikariCP（`agent.db`，池 4）→ Flyway 迁移 → `JdbcClient`；`JdbcClient` Bean 依赖迁移完成，别处拿到的库一定是建好表的。
- 依赖：`sqlite-jdbc` 与 `flyway-core` 由 Spring Boot BOM 管版本（Boot 4.2.0 的 Flyway 是 12.11.0）。Flyway 13/12 没有独立的 SQLite 模块，SQLite 支持在 `flyway-core` 里。
- 测试：`agent-infra` 34 个（新增 5 个迁移测试：建表、幂等、重连后数据仍在、URL 参数、外键真的生效），`agent-app` 8 个（新增 3 个：空目录自动建库建表、重启后数据保留、外键在应用连接上生效）。
- 踩坑：WAL 模式下临时目录里的 `agent.db-wal` 在上下文关闭后可能仍被占用，测试清理改成「尽力而为」，否则清理异常会把测试判失败。

## M1-3 说明

- 启动时生成 43 字符随机启动令牌（32 字节，Base64URL），控制台打印 `http://127.0.0.1:<port>/auth?token=…`。
- `/auth` 用启动令牌换 **HttpOnly + SameSite=Strict** 的 `a1ex_session` Cookie，同时换掉旧会话，然后 302 回首页；令牌不再出现在后续请求里。
- `LocalAccessFilter`（最高优先级）三类拒绝：Host 不是本机 → 403；Origin 存在但不是本机来源 → 403（可配置 `a1ex.security.extra-origins` 放行开发端口）；无有效会话 → 401。放行 `/auth`、`/api/health`、`/favicon.ico`、`/assets/**`。
- 附加响应头：`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`；`/auth` 带 `Cache-Control: no-store`。
- 没用 Spring Security：规则少，手写更清楚；Cookie 用 `ResponseCookie` 生成。
- 开发模式：`application-dev.yml` 把 `http://127.0.0.1:5173` 加入允许来源，Vite 代理改为 `changeOrigin: true` 并转发 `/auth`。
- 测试：`agent-app` 19 个（新增 11 个：无 Cookie 401、健康检查免令牌、坏 Host 403、坏 Origin 403、错误令牌 401、令牌换 Cookie、带 Cookie 200、伪造 Cookie 401、令牌随机性、开发来源放行、临时配置目录不污染家目录）。
- 真机验收：`--server.port=8099` 启动后 curl 验证 401/200/403/403/302+cookie/200 全对。

## M0-4 说明

- `.github/workflows/ci.yml`：`windows-latest` 上 `actions/checkout` → `setup-java 21 (temurin, maven 缓存)` → npm 缓存 → `./mvnw -B verify`（格式检查、后端测试、覆盖率门禁、前端 install/lint/build/Vitest、打 jar）→ `scripts/secret-scan.sh` → 上传 jar 与 JaCoCo 报告。
- `.github/dependabot.yml`：每周检查 Maven（`/`）、npm（`/web`）、GitHub Actions。
- 已用 `actionlint 1.7.7` 校验 `ci.yml`，无告警；`./mvnw -B verify` 与 `scripts/secret-scan.sh` 已在本机 Windows 上跑通（含密钥扫描的正向/反向用例）。
- **2026-12-01 已推送到 GitHub 并通过 CI**：`main` 推到 `BeforeG/A1ex`，run [46591210197](https://github.com/BeforeG/A1ex/actions/runs/46591210197) 在 `windows-latest` 上全绿（构建与测试 → 密钥扫描 → 上传 jar / 覆盖率），无告警。动作版本已升到 checkout@v5 / setup-java@v5 / cache@v5 / upload-artifact@v6（都跑在 Node 24 上）。
- 推送时发现 OAuth 令牌缺少 `workflow` 权限会被拒（`refusing to allow an OAuth App to create or update workflow`），已用 `gh auth refresh -s workflow` 补齐。
- `dependabot.yml` 已生效，推送后立刻开出 3 个更新任务（maven / npm / github-actions）。
- `release.yml`（打 `v*` 标签发布）与 `live.yml`（真实接口冒烟）按计划在后面的里程碑再加：前者要等 M4-5 的 `jpackage` 打包，后者要等 M2 的模型接入与仓库 Secret。

## 踩过的坑（重要，避免重复）

1. **工作区路径必须 ASCII**：路径含中文或全角括号时，JaCoCo agent 写 `jacoco.exec` 会写坏路径（实测会生成乱码目录），覆盖率门禁静默跳过。已把工作区从 `A1ex（Langchain4j）` 改名为 `A1ex-Langchain4j`。
2. **google-java-format 1.37.0 在 JDK 21 上抛 `InvocationTargetException`**（1.28.0 与 2.0.0 正常）；已固定 2.0.0。
3. **GJF 需要 `--add-exports`**：放在 `.mvn/jvm.config`，`mvnw` 与 `mvnw.cmd` 都会读取（`mvn` 直接命令行调用也读）。
4. **Spring Boot 4 的 starter 改名**：`spring-boot-starter-web` 已 deprecated，用 `spring-boot-starter-webmvc`（Boot 4.2.0 的 POM 描述里写明）。
5. **Spotless 换行**：显式设 `lineEndings=UNIX`，与 `.gitattributes` 的 `eol=lf` 一致，避免 Windows/Linux 假失败。


## 版本核对记录（开工时查证）

| 依赖 | 选定版本 | 依据 |
| --- | --- | --- |
| JDK | 21（LTS） | 本机 `21.0.12.1` |
| Spring Boot | 4.2.0 | Maven Central `spring-boot-dependencies` 最新稳定版（4.3.x 未发布） |
| LangChain4j | 1.24.1（`langchain4j-bom`） | Maven Central 最新；与计划基线一致 |
| Apache Tika | 3.4.0 | Maven Central 最新稳定版（4.0.0 还是 alpha） |
| bge-small-zh-v1.5 量化模型 | `langchain4j-embeddings-bge-small-zh-v15-q` 1.24.1-beta34 | 与 `langchain4j-bom` 1.24.1 配套的 beta 版本；量化模型 16 MB，离线可用 |
| Maven | 3.10.2 | Maven Central 最新稳定版 |
| Node.js | 26.x LTS | nodejs.org `index.json` 最新 LTS（Lithium），M0-3 由 `frontend-maven-plugin` 下载 |
| spotless-maven-plugin | 3.12.0 | Maven Central 最新 |
| google-java-format | 2.0.0 | 1.37.0 在本机 JDK 21 上报错，见「踩过的坑」 |
| jacoco-maven-plugin | 0.8.16 | Maven Central 最新 |

## 遗留问题

1. **推送凭据**：2026-12-01 已用 `gh auth login` 完成（账号 `BeforeG`，令牌含 `repo` + `workflow`），`git push` 可直接用；代理 `127.0.0.1:7897` 已在 git 配置里，gh 需要 `HTTPS_PROXY` 环境变量。
2. **待作者补充项按默认值执行**（2026-12-01 作者确认）：邮件与日历不进首版（以后通过 MCP 接入）；界面语言中文并预留多语言；暂不做联网搜索工具；README 的 “like muse” 按任务书功能范围理解，不额外对标。
3. **CI 尚未在 GitHub 上真实跑过**：M0-4 的 `ci.yml` 已用 `actionlint` 校验，各步骤命令已在本机 Windows 上跑通，但首次运行结果需要作者推送后确认。

## M1-4 说明

- 设置页（`web/src/views/SettingsView.vue`）分四块：模型、API Key、数据目录、工作区；首页在没有 Key 时显示「去设置」提示。
- 后端接口都在 `/api/settings` 下（需要会话 Cookie）：读写模型、保存/删除 Key（响应只有掩码）、测试连接、工作区增删、更换数据目录、目录浏览。参数错误统一返回 400 + 中文 `message`。
- Key 存 `%USERPROFILE%\.a1ex\secrets.json`：先按 POSIX 600 / ACL 收紧（删掉 Everyone、Users、Authenticated Users 这类宽泛授权，保留 SYSTEM、Administrators 与当前用户；Administrators/SYSTEM 可读是 NTFS 固有行为，已写进文档）。
  - 踩坑：最初把 ACL 改写成「只剩 owner」，本机进程用的是受限令牌（靠 `CodexSandboxUsers` 授权），结果应用自己读不了 Key；改为「删除宽泛授权、保留其余继承项」后正常。
- 测试连接用 `GET <baseUrl>/models`，把结果分成 `OK` / `MISSING_KEY` / `INVALID_KEY`（401/403）/ `NETWORK`（DNS、拒绝连接、超时、TLS）/ `SERVER`（其他状态码），界面据此给不同提示。
- 目录浏览由后端提供（网页拿不到本地绝对路径），也允许手填；工作区校验拒绝配置目录、数据目录及其子目录，也拒绝把两者包在工作区里。
- 测试：`agent-infra` 从 34 到 58 个（配置读写、工作区持久化与损坏容错、Key 存储与 ACL、连接测试五种分类、工作区校验），`agent-app` 从 19 到 29 个（设置接口 10 个，含 401、掩码、400、工作区拒绝、换目录写 bootstrap.json），前端 16 个（设置 store 7 个、设置页 2 个、首页 3 个）。

## M2 任务

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M2-1 | ModelProvider 与 DeepSeek 适配器 | 已完成（PR #14） |
| M2-2 | 会话与消息接口、持久化 | 已完成（PR #15） |
| M2-3 | SSE 流式、停止生成、错误与限流重试 | 已完成（PR #16） |
| M2-4 | 上下文预算、裁剪与摘要 | 已完成（PR #17） |
| M2-5 | 聊天界面：Markdown、代码高亮、思考折叠 | 进行中 |

## M2-5 说明

- 前端新增 `/chat`：左侧会话列表（新建/删除），右侧消息流 + 输入框；流式回答实时追加，思考内容折叠展示，中断的回答显示「已中断」。
- `api/chat.ts`：普通 JSON 用于会话 CRUD；发消息用 `fetch` 读 SSE（EventSource 不支持 POST），自己解析 `event:` / `data:` 行。
- `utils/markdown.ts`：markdown-it 渲染（`html: false`）+ highlight.js 代码高亮 + DOMPurify 白名单清洗；模型输出当不可信内容处理。
- 测试：markdown XSS 过滤 5 个、chat store 5 个。

## M3 任务

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M3-1 | 工具注册、Agent 循环、步数上限 | 已完成（PR #19） |
| M3-2 | 权限策略、确认与恢复、审计记录 | 已完成（PR #20） |
| M3-3 | 文件工具与路径防护 | 已完成（PR #21） |
| M3-4 | 时间与网页抓取工具 | 已完成（PR #22；时间工具随 M3-1 落地） |
| M3-5 | 工具过程与确认弹窗 | 已完成（PR #23） |

## M3-2 说明

- `PermissionPolicy`：READ 直接放行，WRITE/DELETE 需用户确认；支持自动放行开关（无人值守场景，默认关闭）。
- `ToolApprovalService`：Agent 循环挂起 `CompletableFuture`，前端点「允许/拒绝」调 `POST /api/tool-approvals/{requestId}`；同一 requestId 只认第一次，重复确认返回 `applied=false`，工具不会执行两次；超时 5 分钟按拒绝处理；停止生成时把该会话的等待确认全部按拒绝处理。
- `tool_audit` 落库：`pending` → `allowed` / `rejected`，含参数与结果。
- 测试：`PermissionPolicy` 3 个、`ToolApprovalService` 5 个、确认流程端到端 2 个（确认后执行一次且重复确认不再执行；拒绝则不执行）。
- 已知限制：工具往返的中间消息（assistant 的 tool_calls 与 tool 结果）目前只进内存上下文与审计表，还没写回 `message` 表；下次对话时历史里看不到工具细节。计划在 M3-3/M3-5 一并补上（需要给 `ChatMessage` 加 `toolCallId` 字段）。

## M3-3 说明

- `WorkspacePathGuard`：所有文件路径先解析真实路径（跟随符号链接、目录联接），再判断是否落在设置页添加的工作区内。拦截 `../`、绝对路径越界、符号链接/目录联接跳出、UNC 网络共享、Windows 保留设备名（CON/NUL/COM1…，带扩展名也算）、备用数据流（`a.txt:stream`）、控制字符、以点或空格结尾的名字；另外拒绝配置目录与数据目录（工作区校验之外的第二道防线）。
- `WorkspaceFileService` + 五个工具：`list_files`、`read_file`、`search_files`（只读，不确认）、`write_file`（写，需确认）、`delete_file`（删除，需确认，移到数据目录 `trash/`，可恢复）。读上限 1 MB / 2000 行，二进制（NUL 或非 UTF-8）拒绝；写上限 2 MB；搜索最多 50 条并跳过 `.git`、`node_modules`、`target` 等；列目录最多 200 条。
- 测试：路径防护 21、文件操作 23、工具接口 7、应用装配 1。符号链接测试先试 `Files.createSymbolicLink`，失败再试 `mklink /J` 目录联接，两者都不行时跳过（并写明原因）。
- 已知限制：删除只移到回收目录，不做永久删除；工具往返中间消息仍未落库（留到 M3-5）。

## M3-4 说明

- `PublicWebAddressPolicy`：只允许 `http/https`；每次请求（含每一跳重定向）都先解析域名，拒绝本机、内网、链路本地、CGNAT、保留/文档/多播地址、IPv4 映射地址，以及带用户名密码的网址。`WebAddressPolicy` 抽成接口，抓取逻辑可以用本机服务器单独测试。
- `WebFetchService`：`HttpClient` 手动跟随重定向（最多 5 跳，每跳都重新校验地址），10 秒超时，512 KB 上限，正文超过 20000 字符截断；只接受文本类型（`text/*`、JSON/XML/JS），按响应头里的 charset 解码；HTML 用正则提取标题与正文（去脚本/样式/注释/标签，解常见实体）。
- `current_time` 时间工具已在 M3-1 落地，本任务只补网页抓取 `fetch_web_page`。
- 测试：地址策略 7、HTML 转文本 6、抓取逻辑 12、工具接口 3。
- 已知限制：域名解析与真正连接之间有时间差，理论上存在 DNS 重绑定绕过（个人本地工具接受，以后可以改成直连解析出的 IP）；HTML 用正则而不是解析库，复杂页面可能留少量空白。

## M3-5 说明

- 后端预览：`A1exTool` 新增可选方法 `preview(arguments)`（默认没有）；`ToolPreview` 带「一句话说明、目标路径、详细差异」。`write_file` 的预览包含目标文件、大小变化与逐行差异（`LineDiff`，LCS；最多显示 200 行，两文件乘积超过 100 万格时退化为只给行数），`delete_file` 的预览包含目标与「移到回收目录可恢复」。`ChatService` 在 `approval_required` 事件里附带 `preview`；预览出错只记日志、退化为只显示原始参数，不影响确认流程。
- 前端：`api/chat.ts` 增加 `tool_request` / `approval_required` / `tool_result` 三类事件和 `approveTool()`；`stores/chat.ts` 记录工具步骤（执行中/等待确认/已完成/失败/已拒绝）与 `pendingApproval`；`ChatView.vue` 在流式回答里显示工具调用卡片，需要确认时弹窗展示「目标文件 + 操作类型 + 红绿逐行差异」，允许/拒绝调 `POST /api/tool-approvals/{requestId}`。
- 测试：后端 `LineDiff` 4、服务预览 6、工具预览 1、确认流程断言 `preview` 1；前端 store 3、`ChatView` 弹窗 2。
- 已知限制：工具往返的中间消息与工具步骤仍未落库，历史对话里看不到工具过程；计划与 M6-2「重启后不重复执行已完成的写操作」一起补（需要给 `ChatMessage` 加 `toolCallId` 并在组装上下文时重建 `AiMessage` 的 tool_calls 与工具结果消息）。

## M4 任务

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M4-1 | 导入、解析、切块、去重、进度 | 已完成（PR #24） |
| M4-2 | 本地嵌入、向量落库、启动载入 | 已完成（见下） |
| M4-3 | 检索、注入、来源引用 | 已完成（见下） |
| M4-4 | 知识库页面与开关 | 已完成（见下） |
| M4-5 | 发布流程与 Windows 打包，界面提供「退出应用」 | 已完成（见下） |

## M4-1 说明

- 依赖：新增 Apache Tika 3.4.0（`tika-core` + `tika-parsers-standard-package`），版本写在根 `pom.xml` 的 `tika.version`。
- 解析：`DocumentTextParser` 按扩展名决定格式（txt/md/pdf/docx），用 Tika 抽纯文本；单文件上限 50 MB；解析失败、没有文字、文件太大都给可读错误。Markdown 标题取第一个标题，其它用文件名。
- 切块：`TextChunker` 每块不超过 400 字，先按空行分段再合并；超长段落按句号/问号/叹号断句，单句仍超长才硬切。
- 去重：按文件内容 SHA-256（`document.sha256` 唯一索引），重复导入标成「已存在，跳过」。
- 进度：`KnowledgeImportService` 后台线程逐个处理文件，内存里保留最近 20 个任务；坏文件只记该文件的失败，不影响同批其它文件。
- 接口：`POST /api/knowledge/import`（multipart，字段 `files`）→ `{jobId,total}`；`GET /api/knowledge/import/{jobId}` 轮询进度；`GET /api/knowledge/documents`；`DELETE /api/knowledge/documents/{id}`。上传副本存到数据目录 `files/imports/`，文件名加 UUID 前缀。
- 测试：格式 2、切块 5、解析 7（TXT/Markdown/真实 PDF/真实 DOCX/空文件/坏 PDF/超大文件）、存储 4（去重、级联删除）、导入 3（混合批次、重复跳过、任务不存在）、接口 2（上传→进度→列表→删除；不支持的文件只记失败）。
- 已知限制：PDF 只支持能抽出文字的文件，扫描件没有 OCR。

## M4-2 说明

- 依赖：`dev.langchain4j:langchain4j-embeddings-bge-small-zh-v15-q:1.24.1-beta34`（版本由根 `pom.xml` 的 `langchain4j-bom` 管理，与 1.24.1 配套）。选量化版是为了体积：量化模型约 16 MB，完整版 55 MB；中文小模型对私有知识库够用。再带上 ONNX 运行时（75 MB）和 DJL 分词器（18 MB），安装包会明显变大，M4-5 打包时再评估。
- 嵌入：`TextEmbedder` 接口只暴露 `embed` / `embedAll` 两个方法；生产实现 `LocalTextEmbedder` 包装 LangChain4j 的 `EmbeddingModel`，单元测试用确定性的假实现，不必加载 ONNX。模型随 jar 发布，**断网也能建索引**。
- 落库：`chunk.embedding` 存小端 32 位浮点 BLOB（`EmbeddingCodec`），每块 512 维约 2 KB；不足 4 字节倍数的坏数据、NaN、无穷大会被拒绝。导入时先算向量再写库，嵌入失败则该文件记失败，数据库里不留半条记录。
- 索引：`EmbeddingIndex` 放在内存里（SQLite 仍是唯一数据来源），向量写入时归一化，检索用点积即余弦相似度，按分数倒序取前 K；写入加写锁、检索加读锁。删除文档时同时移除索引，删完检索不到。
- 启动载入：`KnowledgeIndex` 在应用启动（Flyway 迁移完成后）把所有带向量的切块读进内存索引；M4-1 时期没有向量的旧切块会被跳过，并计入状态里的 `chunksWithoutEmbedding`，删掉重新导入即可补上。
- 接口：`DELETE /api/knowledge/documents/{id}` 现在返回 `{deleted, removedChunks}`；新增 `GET /api/knowledge/status` → `{documents, chunks, indexedChunks, chunksWithoutEmbedding, dimension}`，用来验收「启动载入」。
- 装配：`TextEmbedder` 标了 `@Lazy`，使用方通过 `ObjectProvider` 取，应用启动不加载模型；模型初始化失败只让那一次导入/检索失败，不会拖垮整个应用启动（M4-5 打包时发现并修正了注入方式，见 M4-5 说明）。
- 测试：编解码 5、索引 8、门面 4、存储 6（含向量往返、旧数据无向量）、导入 6（含向量落库进索引、嵌入失败不留数据、删除后检索不到）、真实模型 5（512 维、确定性、语义接近、批量、空输入）、接口 2（真实模型端到端 + 状态 + 删除后索引清零）。
- 验证「离线可建索引」：`LocalTextEmbedderTest` 不访问任何网络；接口测试同样只在本机进程内跑真实模型。

## M4-3 说明

- 检索：`KnowledgeRetriever` 把用户问题向量化后查内存索引，取前 5 条；余弦相似度低于 **0.55** 的不算命中（宁可不注入，也不塞无关内容，模型才能如实说「知识库里没有」）。索引为空或问题为空时**不加载嵌入模型**，普通聊天不受影响。
- 注入：`ChatService` 在组装上下文后、调用模型前检索一次，把资料拼成一条系统提示插在原有系统提示之后：要求优先依据资料、资料不足时如实说明、引用用 `[1]` 编号。检索失败只记警告，不影响正常回答。
- 来源引用：同一条资料同时通过 SSE `sources` 事件发给前端（`index`、`documentId`、`title`、`preview` 前 120 字、`score`），前端在回答下方显示「参考资料」，编号与模型写的 `[1]` 对应。前端改动见 `docs/FRONTEND.md` 的「来源引用（M4-3）」。
- 检索质量基线：`KnowledgeRetrievalBenchmarkTest` 用 11 篇 A1ex 自述文档 + 固定 20 条问答，真实 bge 模型实测**前 5 条命中率 20/20 = 100%**，基线定为 20，后续改动低于它即视为退化。语料是结构清晰的短文档，真实用户文档的命中率会低一些，这个数字只用于防回退。
- 测试：检索器 6（排序、阈值、top-5、空索引不加载模型、提示词、来源负载）、注入端到端 1（假模型服务抓请求体，断言系统提示含资料、前端收到 `sources`）、基线 1；前端新增 4（sources 事件分发 2、store 记录/清空 1、界面渲染 1）。
- 已知限制：来源只随本次回答下发，没有写进消息表，重新打开历史对话看不到（和工具过程一起等 M6-2 补持久化）；检索不做问题改写/多轮合并，只按最新一条用户消息查。

## M4-4 说明

- 页面：新增 `/knowledge` 路由与「知识库」导航项。`KnowledgeView.vue` 一个页面管四件事：总开关、导入文件与进度、索引统计、文档表格（删除带二次确认）。数据都来自已有的 `GET /api/knowledge/*`，页面状态放在组件本地，没有引入新的 Pinia store。
- 导入交互：选文件后 `POST /api/knowledge/import` 拿任务 id，每 500ms 轮询 `GET /api/knowledge/import/{jobId}`，进度条 + 每个文件的结果（已导入/已存在/失败）；结束后自动刷新文档列表和统计。
- 开关：`SettingsKeys.KNOWLEDGE_ENABLED`（`knowledge.enabled`）存 `setting` 表，默认开启；`KnowledgeSettings` 读写，`GET/PUT /api/knowledge/settings` 暴露给页面。关掉后 `ChatService` 完全不检索、不发 `sources` 事件，文档和向量都保留。
- 「无相关内容时如实说明」：开关开着但检索为空时，后端**仍然发一个空的 `sources` 事件**；前端据此在回答下方显示「知识库中没有找到相关内容」。开关关掉时没有这个提示（用户主动关闭，界面不打扰）。
- 统计兜底：页面直接显示 `chunksWithoutEmbedding`，M4-1 时期导入的旧文档会提示「删除后重新导入即可补上」。
- 测试：开关存储 2、接口 3（默认开启/关闭再打开/缺字段 400）、注入端到端 3（有资料注入、关掉不检索、开着但为空发空事件）；前端新增 6（页面 4 + 无相关内容提示 1 + store `sourcesReceived` 1）。
- 已知限制：页面没有搜索/预览文档正文的入口（检索只在聊天里用）；导入进度只保存在后端内存，最多 20 个任务，刷新页面后旧任务进度查不到。

## M4-5 说明

- 退出应用：右上角「退出应用」→ 二次确认 → `POST /api/app/exit`。`ExitService` 先让 HTTP 响应正常返回，200ms 后在虚拟线程里关闭 Spring 上下文（释放 SQLite 连接池等）再 `System.exit(0)`；重复点击只退出一次。接口需要会话 Cookie，没登录的请求被 401 拦下。
- Windows 打包：`scripts/package-windows.sh [版本号]` 用 `jpackage --type app-image` 把 Spring Boot fat jar + 精简 JDK 运行时打成 `agent-app/target/dist/A1ex/`（内含 `A1ex.exe`、`app/`、`runtime/`），再压成 `agent-app/target/A1ex-<版本>-win-x64.zip`。用户解压后双击 `A1ex.exe` 即可启动，不需要装 Java；控制台会打印带一次性令牌的入口链接。
- 发布流程：`.github/workflows/release.yml` 监听 `v*` 标签——完整跑 `./mvnw verify`、打 Windows 包、上传 artifact、用 `gh release create --generate-notes` 创建 GitHub Release。也可以手动触发（只打包上传，不建 Release）。
- 实测（Windows 11 + JDK 21）：应用目录约 355 MB，zip 约 247 MB（体积主要来自 214 MB 的 fat jar，里面包含 bge 模型和 ONNX 运行时）。启动 exe 后 `/api/health` 正常返回；用会话 Cookie 走完整流程：上传 TXT → 真实 bge 模型在打包环境里从 jar 内加载 → `dimension=512`、`indexedChunks=1` → `POST /api/app/exit` 后进程消失、端口关闭。启动时没有加载模型（改用 `ObjectProvider` 后才导入/检索时加载），因此「首次启动」不再受模型初始化影响。
- 打包时发现并修掉一个真问题：之前嵌入模型虽然在 `@Lazy` Bean 里，但注入点直接要 `TextEmbedder`，Spring 仍会在启动时创建它；模型初始化失败（例如 DJL 本地库问题）会让整个应用起不来。现在使用方都通过 `ObjectProvider` 取，启动完全不碰模型，第一次导入/检索才初始化，失败只影响那一次操作。
- 测试：退出接口 2（无会话 401、带会话触发且重复请求无副作用）、前端退出按钮 1；打包脚本在本地实跑通过。
- 已知限制：发布包没有代码签名，Windows SmartScreen 可能提示；首次启动仍需用户自己从控制台复制入口链接（还没做自动打开浏览器）；只在 Windows 11 x64 实测。

## M5 任务

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M5-1 | 记忆提取为「待确认」条目，过滤密钥等敏感内容 | 已完成（见下） |
| M5-2 | 记忆检索与画像摘要注入，有长度上限 | 已完成（见下） |
| M5-3 | 记忆管理页和总开关 | 已完成（见下） |

## M5-1 说明

- 存储：复用 V1 迁移里的 `memory` 表（kind 偏好/事实/画像，status 待确认/已确认/已拒绝）。新增 `MemoryRepository`：存待确认、确认、拒绝、删除、按状态查询、相同内容去重（待确认或已确认的相同正文算重复，被拒绝后可以重新提出）。
- 提取：每次回答结束后（只对正常完成、非空回答）异步跑一次 `MemoryExtractionService`——用非流式模型从「本轮用户话 + 助手回答」里提取最多 3 条偏好/事实，要求只输出 JSON。**任何失败都只记日志**，绝不影响对话。
- 三道入库关卡：类型合法（未知类型按事实处理）、正文 4～200 字、`SensitiveContentFilter` 拦截敏感内容。过滤规则包括各类密钥前缀（`sk-`、`ghp_`、`AIza`、`xox*`、AWS、Bearer）、明文 `password/token/api_key/密码`、18 位身份证、16～19 位银行卡、手机号。命中即整条丢弃，不做脱敏改写。
- 未确认不生效：提取结果一律 `pending`；`listConfirmed()` 只返回已确认的，M5-2 的画像注入只读这一份。待确认超过 20 条时不再提取，避免刷屏。
- 总开关：`memory.enabled`（默认开启）写在 `setting` 表，`MemorySettings` 读写；关掉后不提取、不注入。页面开关在 M5-3 交付。
- 集成：`ChatService` 在发完 `done` 事件之后调用 `extractAsync`，不影响首字延迟；聊天集成测试里把开关关掉，避免额外的模型调用影响原有断言。
- 测试：存储 4、敏感过滤 3、提取 7（正常/敏感/去重/乱码/上限/开关/模型失败）、端到端 1（聊天后异步出现待确认记忆，确认列表仍为空）。

## M5-2 说明

- 画像拼接：`MemoryProfileBuilder` 只接收已确认的记忆，按「与当前问题的二字片段重合度」排序，同分时最近确认的在前；问题无关时自然退化成最近确认优先。输出固定说明 + `- 偏好：…` / `- 事实：…` 行。
- 长度上限：最多 **800 字 / 30 条**，装不下就截断；待确认和已拒绝的记忆根本不会传进拼接器。
- 注入：`MemoryProfileService.blockFor(question)` 每次回答现算（读库 → 排序 → 拼接），`ChatService` 在系统提示后面插入一条画像系统消息，再插知识库资料。因为每次都读库，**删除/确认记忆立刻生效**，不需要重启或重开会话；「新会话能用上已确认的偏好」由此覆盖。
- 开关：沿用 `memory.enabled`（M5-1 已加），关掉后既不提取也不注入。
- 测试：拼接 6（空/标签/相关度排序/无关时按时间/字数上限/条数上限）、服务 4（空/待确认不注入/确认后注入且删除即消失/开关）、端到端 1（请求体里含已确认画像、待确认不出现、删除后下一轮没有）。

## M5-3 说明

- 接口：新增 `MemoryController`——`GET /api/memories`（列表 + 开关）、`PUT /api/memories/settings`、`POST /api/memories/{id}/confirm|reject`、`DELETE /api/memories/{id}`。只有待确认的记忆能确认/拒绝，其它状态或不存在的 id 返回 400 并给说明。
- 页面：新增 `/memory` 路由与「记忆」导航。`MemoryView.vue` 一个页面管四件事：总开关、待确认列表（确认/拒绝）、已确认列表（删除）、已拒绝列表（删除）。删除有二次确认。
- 删除后画像同步更新：画像每次回答前从库里现算（M5-2），所以页面上删除一条已确认记忆后，下一次回答的画像里立即没有它；无需重启或刷新会话。这一条由 `MemoryProfileServiceTest` 和 `MemoryInjectionTest` 覆盖。
- 测试：接口 3（列表/确认拒绝删除与 400/开关持久化）、前端页面 5（列表与计数、确认、拒绝、开关、删除前确认）。
- 已知限制：记忆列表按创建时间倒序，没有搜索与手工新增；提取依赖模型质量，偶尔会提出用户觉得没必要的条目（拒绝即可，不会生效）。

## M6 任务

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M6-1 | 结构化计划，用户确认后执行 | 已完成（见下） |
| M6-2 | 步骤状态、失败处理、取消、续跑 | 已完成（见下） |
| M6-3 | 步数与 token 上限、进度界面 | 已完成（见下） |

## M6-1 说明

- 入口：聊天框旁新增「计划模式」勾选框；勾选后请求体带 `plan:true`，后端先出计划、等用户确认再执行。
- 计划生成：`PlanService` 用非流式模型把请求拆成 JSON `{"goal":"...","steps":[...]}`；校验目标 2～200 字、步骤 1～8 条、每步 2～120 字。**不合法会重试一次，两次都失败就报错**（错误事件里说明「已重试一次」），不会硬着头皮执行。
- 确认：`PlanApprovalService` 与工具确认同一套机制（Future 挂起 + `POST /api/plan-approvals/{id}`，5 分钟超时按取消处理，重复确认只认第一次）。确认前后端发 `plan_required`（目标 + 步骤）。
- 执行：按步骤顺序，每步走一次普通的「模型 → 工具 → 再问一轮」循环（复用 `executeLoop`），每步开始/结束发 `plan_step` 事件；某步失败就停止并把错误告诉用户；最终回答按「第 N 步：标题 + 该步输出」拼成一条助手消息落库。用户取消时发 `plan_rejected`，只存一句「已取消计划。」。
- 前端：计划确认弹窗（目标 + 有序步骤 + 开始执行/取消）、执行中的步骤状态列表（执行中/已完成/失败）。
- 测试：计划生成 5（合法/重试成功/两次失败/模型异常/各种非法结构）、端到端 3（确认后逐步执行、取消不执行、无效计划重试一次后报错且不执行）、前端 6（事件分发 + store 确认/取消 + 弹窗展示）。
- 已知限制：计划执行期间的历史消息不落库（M6-2 处理）；没有「继续/续跑」，失败即停。

## M6-2 说明

- 迁移 V2：新增 `plan`（目标、状态 pending/running/done/failed/cancelled/suspended）与 `plan_step`（序号、标题、状态、结果、起止时间）。
- 生命周期：生成计划后先落库（`pending`）→ 用户确认改 `running` → 每步执行前 `running`、成功后写结果并改 `done`，失败写原因改 `failed` 并把计划标 `failed`；取消标 `cancelled`；全部完成标 `done`。
- 重启不重复执行写操作：应用启动时 `PlanConfiguration` 把上次处于 `running` 的计划标成 `suspended`、正在执行的步骤标成 `failed`（带「可继续执行」说明），**已完成的步骤状态和结果保持不变**；续跑只挑 `pending` 的步骤。
- 续跑：`GET /api/conversations/{id}/plans` 列出计划与步骤；`POST /api/conversations/{id}/plans/{planId}/resume` 走 SSE 只执行 pending 步骤并落库。前端打开会话时自动发现挂起计划，顶部显示「继续执行」按钮。
- 失败处理：某步失败即停止、把错误事件发给前端、已完成的步骤结果保留（可再点继续执行重试失败后的 pending 步骤）。
- 测试：计划存储 3（保存/状态流转/启动恢复保持已完成步骤不动）、续跑端到端 2（只执行 pending 步骤且请求体不包含已执行步骤、计划列表）、前端 2（发现挂起计划并续跑、页面提示与点击）。
- 已知限制：工具往返的中间消息仍未落库（历史回放看不到工具过程），计划续跑的历史上下文只包含已保存的消息。

## M6-3 说明

- 上限：计划模式最多调用模型 **40 次**（步数 × 工具往返），估算 token 上限 **40000**；估算方式为「字符数 / 2」（提示 + 输出 + 思考），不是精确计费值，只用于兜底保护。普通对话不受这个上限影响。
- 停止行为：每步开始前和每次模型调用前检查；超限立即停止，`error` 事件里说明原因（「本次计划估算已用 N token，超过上限 40000，已停止」或调用次数超限），计划状态记为 `failed`，已经完成的步骤结果保留。
- 进度界面：每完成一步后端发 `plan_progress` 事件（`{done,total,tokens}`）；前端在步骤列表下显示进度条（已完成/总数），错误信息直接显示在对话里。
- 测试：上限端到端 1（8 步、每步约 15000 token → 第 4 步前停止；断言 error 原因、plan_progress total=8、计划 failed、已完成步数在 0～8 之间）、前端 1（进度条显示 1/3 与事件分发/状态）。
## M7 任务

| 编号 | 任务 | 状态 |
| --- | --- | --- |
| M7-1 | 一次性与周期任务、时区、执行记录 | 已完成（见下） |
| M7-2 | 应用内通知、无人值守权限 | 已完成（见下） |
| M7-3 | 图片上传与粘贴、大小限制、历史保存 | 已完成（见下） |

## M7-1 说明

- 调度：`schedule` 存六段 Spring cron（秒 分 时 日 月 周）或 `ONCE:<ISO 时间>`（一次性）；时区单独存，默认 Asia/Shanghai；用 `CronExpression.next(ZonedDateTime)` 算下次执行。
- 执行：`ScheduledTaskService` 每 30 秒扫描到期任务，用非流式模型执行提示词，结果写入 `task_run`（done/failed + 摘要）；一次性任务执行后自动停用。
- 重启恢复与「最多补一次」：启动时 `ApplicationRunner` 立即扫一次，停机期间到期的任务只补执行一次，然后按当前时间重算下一次；周期任务不会连续补跑。
- 接口：`GET/POST /api/scheduled-tasks`、`DELETE /{id}`、`POST /{id}/run`、`GET /{id}/runs`。
- 前端：新增 `/schedule` 页面与「定时」导航：新建（名称/提示词/调度/时区）、列表、立即执行、执行记录弹窗、删除确认。
- 测试：存储 2、执行 4（一次性停用、周期任务补一次后算下次、失败记录、表达式解析）、前端 3。
- 已知限制：任务执行没有工具（M7-2 接入无人值守权限后再放开）；应用没运行时不会执行，只在启动时补一次。

## M7-2 说明

- 无人值守权限：定时任务执行改成「模型 → 工具 → 再问」的循环（最多 10 轮）。只读工具（查时间、读文件、搜索、抓网页）直接执行；写/删除工具**不执行**，返回「已挂起」给模型并生成通知，模型会在总结里说明需要用户手动处理的写操作。这样定时任务不会偷偷改文件。
- 通知：新增 `NotificationRepository` / `NotificationService` / `/api/notifications`（列表 + 未读数、单条已读、全部已读）；写操作被挂起时生成「定时任务有写操作被挂起」通知。
- 前端：顶部导航新增「通知」铃铛（未读角标），点开显示最近通知、点击标记已读、底部「全部已读」。
- 测试：定时任务执行 5（新增无人值守写挂起：工具未执行、通知生成、结果说明手动处理）、前端 1（角标与全部已读）。
- 已知限制：通知只记在本地库，没有桌面系统通知；被挂起的写操作需要用户之后手动在对话里处理，暂不支持「一键恢复当时的工具调用」。

## M7-3 说明

- 输入：聊天框支持「图片」按钮和直接粘贴图片；一张消息最多 4 张、单张解码后不超过 4 MB，只接受 PNG/JPEG/WebP。
- 能力开关：`GET /api/settings/capabilities` 返回当前模型是否支持图片（来自 `ModelCapabilities.images`），不支持时「图片」按钮禁用、后端也会拒绝并给出错误。
- 存储：图片文件存在数据目录 `files/images/`（文件名由服务端生成，避免路径注入），`message_image` 表存消息关联与元数据（V3 迁移）；历史消息通过 `GET /api/conversations/{id}/images` 列出、`GET /api/message-images/{id}` 取原图（同源请求自动带会话 Cookie）。
- 发给模型：当前这一轮图片以 `ImageContent`（data URL）放进用户消息；历史消息里的图片只在界面展示，不重复发给模型（控制上下文长度）。
- 测试：后端 2（模型收到 data URL、图片落库并可取回；超过 4 张/类型不支持时返回可读错误）、前端 1（发送时图片随请求传给后端、历史图片加载）。
- 已知限制：只做了图片输入，不做图片生成/语音；OCR 不在范围内（图片内容靠模型理解）；历史图片不参与后续上下文。

## M9-3 说明

- 客户端 IP：新增 `ClientIpResolver`。只有直连地址在 `a1ex.security.trusted-proxies`（默认回环，同机 Caddy/nginx 即可）里时才采信 `X-Forwarded-For`，否则一律用直连地址，防止伪造头绕过登录/注册限流；登录、注册限流改用真实客户端 IP。
- 安全响应头：`X-Content-Type-Options`、`X-Frame-Options`、`Referrer-Policy`、`Content-Security-Policy`（self + data: 图片）、`Permissions-Policy`；HTTPS 请求或 `a1ex.security.hsts-enabled=true` 时追加 HSTS。
- 配置：`a1ex.security.trusted-proxies`、`hsts-enabled`；监听地址仍默认 `127.0.0.1`，公网部署由反向代理转发，数据目录/账号库不需要改。
- 部署文档：新增 `docs/DEPLOY.md`（ECS + JDK 21 + systemd + Caddy 自动 HTTPS + 安全组 + 公网安全清单 + 备份恢复 + 升级 + 桌面版分支说明）。
- 测试：`ClientIpResolverTest` 4 个（伪造头、可信代理、回退、配置解析）；过滤器/接口原有测试保持通过。

## M9-4 说明

- 每账号 API Key：`ApiKeyStore` 按登录账号分文件（第一个管理员沿用配置目录旧 `secrets.json`，其他账号在 `users/<账号id>/secrets.json`），设置页保存/清除/掩码都只作用于当前账号；模型地址、模型名原本就在各账号自己的库里，天然隔离。
- 改密码：`POST /api/account/password`（校验原密码、新密码至少 8 位），成功后该账号所有会话失效、需要重新登录。
- 管理员：`GET /api/admin/users`、`PATCH /api/admin/users/{id}/enabled`、`POST /api/admin/users/{id}/password`。普通用户访问返回 403；不能停用自己、不能停用最后一个管理员；停用/重置密码会踢掉目标账号所有会话。
- 前端：设置页新增「账号」卡片（改密码）和「用户管理」卡片（仅管理员可见：用户列表、启用/停用开关、重置密码弹窗）；新增 `api/account.ts`、`api/admin.ts`。
- 测试：后端 `AccountAdminApiTest` 5 个（列表/403、停用启用、保护最后管理员、改密码、重置密码 + 每账号 Key 隔离）；前端 `AccountPanel`、`AdminUsersPanel` 各 2 个。
- 已知限制：API Key 仍以明文文件存放（已有权限收紧与掩码，加密存储留到 M8 的密钥/日志加固）；管理员界面没有分页/搜索，账号量大时需要补。

## M9-5 说明

- README 改成双形态说明：桌面单用户版（分支 `legacy/desktop-single-user`）与服务器多用户版（main）；补充账号与数据隔离、API Key 按账号保存、公网部署入口。
- `docs/DEPLOY.md`（M9-3 已加）覆盖 ECS 部署、systemd、Caddy HTTPS、安全组、公网安全清单、备份恢复与升级；文档里的备份方式就是「停服务 → 打包数据目录」，按账号的数据在 `users/<账号id>/`，第一个管理员在根目录。
- `docs/FRONTEND.md` 增加「登录与多用户」一节：登录态 store、路由守卫、Cookie、后端鉴权、顶栏与设置页账号/用户管理，并用 Spring 概念类比。
- 发布形态：桌面单用户版从 `legacy/desktop-single-user` 分支构建；服务器版用 main。两者数据目录结构不同，不要混用。
- 已知限制（延续）：按账号导出为 zip 的按钮还没做，运维备份走文件系统（见 DEPLOY.md）；API Key 明文文件加密留到 M8。
