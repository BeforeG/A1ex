# 前端导读

给熟悉 Java、不熟悉 Vue 的人看的：目录怎么摆、请求怎么走、想改一处文字要动哪个文件。

## 一句话架构

后端是 Spring Boot（`agent-app`），前端是 Vue 3 单页应用（`web/`）。前端构建出来的静态文件被打进 jar，启动后浏览器访问 `http://127.0.0.1:8080` 就是同一个程序。开发时前后端分开跑（Vite 5173 端口，`/api` 转发到 8080）。

## 目录与职责

```text
web/
├─ index.html              页面骨架，只有一个 <div id="app">
├─ vite.config.ts          构建配置：dev 端口 5173、/api 代理到 8080、@ 指向 src
├─ vitest.config.ts        Vitest 配置（jsdom 环境）
├─ eslint.config.ts        ESLint 规则
├─ package.json            依赖与脚本（dev / build / lint / test:unit / type-check）
└─ src/
   ├─ main.ts              入口：创建应用、注册 Pinia/路由/Element Plus、挂载根组件
   ├─ App.vue              根组件：顶部标题栏 + <router-view />
   ├─ router/index.ts      路由表（hash 模式）
   ├─ api/client.ts        设置/健康检查的 HTTP 请求
   ├─ api/auth.ts          注册/登录/登出/当前用户
   ├─ api/account.ts       修改自己的密码
   ├─ api/admin.ts         管理员：用户列表、启用/停用、重置密码
   ├─ api/chat.ts          对话接口 + SSE 流解析
   ├─ api/knowledge.ts     知识库接口（文档、导入、开关）
   ├─ api/memory.ts        长期记忆接口（列表、确认/拒绝、删除、开关）
   ├─ stores/app.ts        应用状态（健康检查结果）
   ├─ stores/auth.ts       登录状态（当前用户、登录/注册/登出）
   ├─ stores/chat.ts       对话状态（会话、消息、流式内容、工具步骤、来源）
   ├─ stores/settings.ts   设置页状态
   ├─ components/          可复用小组件（目录选择、来源列表、账号与用户管理面板）
   ├─ utils/markdown.ts    Markdown 渲染 + DOMPurify 清洗
   ├─ views/LoginView.vue  登录/注册页（第一个注册的账号自动管理员）
   ├─ views/HomeView.vue   首页：后端连接卡片
   ├─ views/ChatView.vue   对话页：会话列表、消息、工具确认弹窗、来源引用
   ├─ views/KnowledgeView.vue  知识库页：开关、导入、文档列表
   ├─ views/MemoryView.vue     记忆页：开关、待确认/已确认/已拒绝列表
   ├─ views/SettingsView.vue   设置页
   ├─ assets/main.css      全局样式（只做最小排版）
   └─ __tests__/           与源码同目录的 Vitest 测试
```

## Java 概念对照

| Vue / 前端 | 等价的 Java / Spring 概念 |
| --- | --- |
| `views/*.vue` 单文件组件 | Controller + 模板（一个文件里含模板、逻辑、样式） |
| `<script setup>` 里的 `const app = useAppStore()` | `@Autowired` 注入一个单例 Bean |
| `stores/app.ts` 的 `defineStore` | `@Service` 单例：`ref()` 是字段，返回函数是方法 |
| `api/client.ts` 的 `fetch('/api/health')` | `RestTemplate` / `WebClient` 调用 |
| `router/index.ts` 的路由表 | `@GetMapping` 映射（这里是页面级，不是接口级） |
| `v-if` / `v-for` / `{{ }}` | Thymeleaf 的 `th:if` / `th:each` / `${}` |
| `computed()` | 由字段派生的只读 getter，自动重算 |

## 登录与多用户（M9）

- **登录态**放在 `stores/auth.ts`：`user` 是当前账号（未登录为 `null`），`loadMe()` 调 `GET /api/auth/me` 恢复登录态。
- **路由守卫**在 `router/index.ts`：每次跳页前，如果还没恢复登录态就先 `loadMe()`；没登录一律跳 `/login`，已登录再访问 `/login` 跳回首页。等价于 Spring 里的一个 `HandlerInterceptor`。
- **登录/注册**在 `views/LoginView.vue`：调用 `POST /api/auth/login|register`，成功后后端 Set-Cookie（HttpOnly，前端 JS 读不到），前端把返回的用户放进 store 再跳首页。
- **后端鉴权**：所有 `/api/**`（除登录/注册/健康检查）都要求会话，没有会话返回 401；前端拿到的错误消息会直接显示。
- **顶栏**（`App.vue`）：未登录时整个导航栏隐藏（登录页铺满全屏）；登录后显示当前用户和「退出登录」，「退出登录」调 `POST /api/auth/logout` 并清空 store。
- **设置页的账号区**：`AccountPanel.vue` 改密码（成功后所有会话失效，自动回登录页）；`AdminUsersPanel.vue` 只有管理员看得到，列出用户、启用/停用、重置密码。
- **多账号数据怎么隔离**：前端完全不用关心。后端按登录会话把每个请求路由到该账号自己的 SQLite 库，前端拿到的永远是「自己的数据」。API Key 也是按账号保存的，设置页保存后只影响当前账号。
| `package.json` | `pom.xml`（依赖 + `mvn` 脚本） |
| `npm run build` | `mvn package`（产物在 `web/dist`，被打进 jar 的 `static/`） |

Vue 用「响应式」代替手动刷新界面：**只要改了 `ref`/`computed` 的值，界面上用到它的地方会自动重画**，不需要 `model.addAttribute` 之类的动作。

## 本地访问控制（先看这个，否则打开是 401）

后端只接受带会话 Cookie 的请求。启动时控制台会打印一条入口链接：

```
在浏览器打开以下链接进入 A1ex：http://127.0.0.1:8080/auth?token=xxxxxxxx
```

打开它，后端会把一次性令牌换成 **HttpOnly + SameSite=Strict** 的 `a1ex_session` Cookie，然后跳回首页。之后直接访问 `http://127.0.0.1:8080/` 就行。

- 直接打开根地址而没有 Cookie：401，提示用启动链接进入（这是设计，不是 bug）。
- Host 不是 `127.0.0.1` / `localhost` / `[::1]`：403（防 DNS rebinding）。
- Origin 存在但不是本机来源：403（防跨站请求）。
- `/api/health` 与静态资源不需要会话，方便探活和首屏加载。

## 这条请求链路（首页健康检查）

1. 浏览器打开 `/auth?token=…` → `LocalAuthController` 换发 Cookie 并 302 到 `/`。
2. Spring Boot 返回 jar 里的 `static/index.html`。
3. `index.html` 加载 `assets/index-*.js`，执行 `src/main.ts`：注册 Pinia、路由、Element Plus，挂载 `App.vue`。
4. 路由匹配到 `/`，渲染 `views/HomeView.vue`。
5. `onMounted` 里调用 `useAppStore().refreshHealth()`。
6. `stores/app.ts` 把 `loading` 置 true，调用 `api/client.ts` 的 `fetchHealth()`。
7. `fetchHealth()` 请求 `GET /api/health`（相对路径；开发时 Vite 代理转发到 8080）。
8. 后端 `HealthController.health()` 返回 `{"status":"ok","name":"a1ex","version":"x"}`。
9. store 把结果写进 `health`、关掉 `loading`；`HomeView` 的模板自动更新标签、服务名、版本。
10. 失败时（网络错误、HTTP 非 2xx），store 记录 `error`，页面显示红色提示与「无法连接」。

`useAppStore()` 返回的对象可以在任意组件里调用，拿到的是同一份状态（等价于 Spring 单例 Bean）。

## 工具调用与确认弹窗（M3-5）

聊天时模型可能调用工具（列目录、读文件、写文件、抓网页……）。这一块的数据流分两种工具：

- **只读工具**（读文件、搜索、抓网页）：后端直接执行，前端只显示过程。
- **写/删除工具**：后端先给出「预览」，等用户点「允许」才执行。

一次工具调用的完整链路：

1. 后端通过 SSE 发 `tool_request`（工具名 + 参数 JSON）。`api/chat.ts` 把它交给 `onToolRequest`。
2. 如果是写/删除，后端再发 `approval_required`（`requestId`、工具名、参数、风险等级、`preview`）。`preview` 里有 `summary`（一句话）、`target`（改哪个文件）、`detail`（逐行差异，`+` 新增、`-` 删除）。
3. `stores/chat.ts` 把这一步标成「等待确认」，并把 `pendingApproval` 交给界面；`ChatView.vue` 弹出对话框展示目标文件与差异。
4. 用户点「允许/拒绝」，`ChatView.vue` 调 `chat.approve()` → `api/chat.ts` 的 `approveTool()` → `POST /api/tool-approvals/{requestId}`（带 `{"approved":true|false}`）。
5. 后端执行（或拒绝）后发 `tool_result`，`stores/chat.ts` 把步骤改成「已完成/失败」并显示结果文本；模型继续回答，最后发 `done`。

用 Java 类比：`stores/chat.ts` 相当于一个 `@Service`，`api/chat.ts` 相当于它依赖的 Feign/RestTemplate 客户端，`ChatView.vue` 只负责把状态渲染成页面；SSE 事件就像后端一条条推过来的领域事件，store 是唯一的事件处理者（页面自己不解析流）。

工具过程目前只在「本轮流式回答」里显示，重新打开历史对话看不到（还没落库，见 `docs/PROGRESS.md` 的 M3-5 遗留项）。

## 来源引用（M4-3）

当知识库里有相关内容时，后端回答前会先检索资料，并把用到的资料作为 SSE 事件推给前端：

1. 后端发 `sources` 事件，内容是 `{ snippets: [{ index, documentId, title, preview, score }] }`。`index` 是编号，和回答里出现的 `[1]`、`[2]` 对应；`preview` 是正文前 120 字。
2. `api/chat.ts` 把事件交给 `onSources`；`stores/chat.ts` 存进 `sources`（切换会话或发新消息时清空）。
3. `ChatView.vue` 用 `components/SourceList.vue` 渲染「参考资料」列表：编号、标题、正文开头。流式回答时显示在回答上方；回答结束后挂在最后一条助手消息下面。

用 Java 类比：`SourceList.vue` 是一个只接收 `List<Snippet>` 的展示组件（相当于一个 `record` 加 `toString()`），它不请求数据、不改状态；数据由 store 统一持有，和工具调用那套是同一个模式。后端在 `KnowledgeRetriever.systemPrompt()` 里把同一条资料写进系统提示，编号两边一致，所以模型写的 `[1]` 和界面上的 `[1]` 指向同一段。

说明：来源只随本次回答下发，没有写进消息表，所以重新打开历史对话不会显示来源（和工具过程一样，等 M6-2 一起补持久化）。

## 知识库页面（M4-4）

`views/KnowledgeView.vue` 是「知识库」导航项对应的页面，自己管状态、不经过 Pinia，因为只有这一个页面用到：

1. 打开页面：`onMounted` 依次调 `getKnowledgeSettings()`（开关）、`listDocuments()`（表格）、`knowledgeStatus()`（统计卡片）。
2. 导入：点「导入文件」触发隐藏的 `<input type="file" multiple>`；选中后 `importFiles()` 用 `FormData` 一次上传多个文件，后端立刻返回 `jobId`，然后每 500ms 轮询 `getImportJob()`，直到 `finished` 为 true 再刷新列表。
3. 删除：`ElMessageBox.confirm` 二次确认后调 `deleteDocument()`，再刷新列表。
4. 开关：`el-switch` 的 `change` 事件调 `setKnowledgeSettings()`；失败时把开关拨回去并显示错误。

「无相关内容时如实说明」的数据流：后端开着知识库但检索为空时会发一个空的 `sources` 事件，store 把 `sourcesReceived` 置为 true；`ChatView.vue` 看到「收到过 sources 但列表为空」就显示「知识库中没有找到相关内容」。开关关掉时后端不发事件，界面也不提示。

用 Java 类比：这个页面相当于一个 `@Controller` + 一小段 `@Service` 逻辑合在客户端——`api/knowledge.ts` 是它的 `RestTemplate` 客户端，页面里的 `ref` 就是它的局部变量；`ElMessageBox.confirm` 相当于一次阻塞式确认对话框（`JOptionPane.showConfirmDialog`），返回 Promise 所以写成 `await`。轮询就像定时任务里 `while (!finished) sleep(500)`，只是用 `setInterval` 实现，离开页面时要 `clearInterval`（相当于 `@PreDestroy` 里关资源）。

## 记忆页面（M5-3）

`views/MemoryView.vue` 是「记忆」导航项对应的页面，和知识库页同一个模式：页面自带状态、`api/memory.ts` 负责请求。

1. 打开页面：`GET /api/memories` 一次拿到开关状态和全部记忆，按 `status` 分成「待确认 / 已确认 / 已拒绝」三个 `computed` 列表；用 `el-tabs` 展示，标签上直接显示数量。
2. 确认 / 拒绝：调 `POST /api/memories/{id}/confirm|reject`，成功后重新拉列表。确认后这条记忆才会进入下一次回答的画像（后端每次回答前现算画像）。
3. 删除：`ElMessageBox.confirm` 二次确认后调 `DELETE /api/memories/{id}`，再刷新列表；删除后画像立即同步（下一次回答不再包含它）。
4. 开关：`el-switch` 的 `change` 事件调 `PUT /api/memories/settings`；失败时把开关拨回去。

用 Java 类比：三个 tab 就是三个 `List<MemoryItem>` 的过滤视图（相当于三个 `Stream.filter` 的结果），不需要额外存一份数据；操作后统一重新拉列表，等价于「改完直接 `refresh()` 而不是在本地拼状态」，逻辑最不容易出错。

## 计划模式（M6-1）

聊天框旁勾选「计划模式」后，发送消息会多带一个 `plan: true`：

1. 后端先返回 `plan_required` 事件（`{requestId, goal, steps}`），暂时不生成回答；`stores/chat.ts` 把它存进 `pendingPlan` 并预先填好 `planSteps`（都标成执行中）。
2. `ChatView.vue` 弹出「确认计划」对话框展示目标和有序步骤；点「开始执行」调 `api/chat.ts` 的 `approvePlan(requestId, true)` → `POST /api/plan-approvals/{id}`，点「取消」传 `false`。
3. 确认后后端逐步执行：每步发 `plan_step`（`index/title/status`），前端把对应步骤改成「已完成/失败」；最后照常 `done`，流式回答里会按「第 N 步」分段显示结果。
4. 后端说计划格式无效时发 `error` 事件，界面按普通错误显示，不会执行任何步骤。

用 Java 类比：这和多步工具确认是同一套「挂起-恢复」机制——后端在 `Future` 上等（`PlanApprovalService.await`），前端点按钮相当于调 `future.complete(true/false)`；步骤列表就是普通的 `List<record>` 状态渲染，不需要额外的状态机。

计划的步骤状态会落库（M6-2），所以中断后还能续跑：打开会话时 `stores/chat.ts` 调 `GET /api/conversations/{id}/plans` 找 `status=suspended` 且还有 pending 步骤的计划，存进 `suspendedPlan`；`ChatView.vue` 顶部显示「上次的计划没有执行完 + 继续执行」按钮，点击走 `POST .../plans/{planId}/resume` 的 SSE 流（和聊天共用同一个事件解析器），只跑没完成的步骤。用 Java 类比：这相当于一个 `@Scheduled` 任务的断点续跑——状态存在数据库里，重启后从 `status=pending` 的那步继续，而不是从头再来。

## 怎么跑

```bash
# 方式一：一体化（构建后从 jar 启动，只需要一条命令）
./mvnw verify
java -jar agent-app/target/agent-app-0.0.1-SNAPSHOT.jar
# 打开控制台打印的 http://127.0.0.1:8080/auth?token=… 链接

# 方式二：前端热更新（改了 .vue 立即生效，不用重新打包）
./mvnw -pl agent-app spring-boot:run -Dspring-boot.run.profiles=dev   # 终端 1：后端 8080
cd web && npm install && npm run dev                                  # 终端 2：前端 5173
# 打开控制台里的链接，把端口 8080 换成 5173（/auth 与 /api 都会被代理到后端）
```

`dev` 配置（`agent-app/src/main/resources/application-dev.yml`）只做一件事：把 `http://127.0.0.1:5173` 加进允许的 Origin，否则跨端口的请求会被 403 挡掉。

首次 `npm install` 需要联网；Maven 打包时由 `frontend-maven-plugin` 自动下载 Node（版本写在父 `pom.xml` 的 `node.version`），不需要本机装 Node。

## 改一处文字（验收练习）

把首页卡片的标题「后端连接」改成「服务状态」：

1. 打开 `web/src/views/HomeView.vue`，找到 `<span>后端连接</span>`，改成 `<span>服务状态</span>`。
2. 跑检查：`cd web && npm run lint && npm run test:unit && npm run type-check`。测试断言的是「正常」「0.0.1」等文字，不含这个标题，所以不需要改测试。
3. 看效果：`npm run dev`（或重新 `./mvnw verify` 打包后启动 jar）。
4. 提交：`git commit -m "feat(web): 调整首页标题文案"`。

如果想改的是**后端**返回的字段（比如把 `name` 改成 `appName`），要同时改三处：`HealthController` 的 record、`web/src/api/client.ts` 的 `HealthResponse` 接口、`HomeView.vue` 里用到它的地方——这就是「前后端各有一份契约」，改字段等于改契约。

## 为什么这样选

- **hash 路由**（地址形如 `/#/`）：刷新和直达深层页面时不需要后端做转发配置，对本地单用户应用足够。以后要换成 `/chat` 这种好看地址，再给 `agent-app` 加一个「非 `/api` 路径转发到 index.html」的控制器即可。
- **Element Plus 整包引入**：少写自定义样式、组件直接可用；代价是首屏 JS 约 1 MB。本地同源加载，可以接受。
- **相对路径请求**：不写死 `http://localhost:8080`，开发用代理、生产同源，一处配置都不用改。
- **Pinia 的 setup 写法**：和 `<script setup>` 一致，读起来像普通类。
