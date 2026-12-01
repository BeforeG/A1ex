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
   ├─ api/client.ts        所有 HTTP 请求的唯一出口
   ├─ stores/app.ts        应用状态（健康检查结果）
   ├─ views/HomeView.vue   首页：后端连接卡片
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
