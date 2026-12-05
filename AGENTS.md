# AGENTS.md

本文件约束所有在本仓库工作的 AI 代理与新协作者。新会话先读本文件与 `docs/PROGRESS.md`，再读 `Personal Agent 开发计划.md`（项目任务书）。

## 工作规则

1. 每次只做一个任务编号（如 M0-2）。动手前先说明要改哪些文件，再写代码和测试。
2. 本地 `./mvnw verify` 通过后才能提交。不许删除、跳过或放宽测试来让构建通过。
3. 依赖版本以 `pom.xml` 为准。LangChain4j 的 API 要对照[官方文档](https://docs.langchain4j.dev/llms.txt)，不要使用旧的 `ChatLanguageModel`。
4. 密钥不得进入代码、日志、测试数据或 Git。
5. 不新增任务书范围外的功能和框架。需要偏离时，先提出理由并等确认。
6. 维护 `docs/PROGRESS.md`（已完成、进行中、遗留问题）和本文件，新会话先读这两个文件。
7. 遇到编译或接口问题，贴出报错和查证依据，不要猜。
8. 每个里程碑结束后停下，等项目作者验收。里程碑验收后才能打标签。
9. 前端代码要简单直白（作者熟悉 Java、不懂 Vue）；每个前端 PR 用中文说明改了什么、数据怎么流动，必要时用 Java 概念类比。

## 仓库结构

```text
agent-core/   领域模型、Agent 循环、工具接口、权限策略（不依赖 Web）
agent-infra/  SQLite、模型工厂、嵌入、文件与网页工具、调度
agent-app/    Spring Boot 启动、REST、SSE、安全过滤、打包
web/          Vue 3 + TypeScript + Vite + Pinia + Element Plus
docs/         架构、进度、前端导读、用户手册
```

调用方向：网页 → `agent-app` → `agent-core`；`agent-infra` 实现 `agent-core` 定义的接口。`agent-core` 不得依赖 Spring Web、SQLite 或任何具体模型厂商的类。

### 多用户数据隔离（M9 之后）

- 每个账号一个 SQLite 库：中心库 `<data-dir>/agent.db`（账号/会话 + 第一个管理员的业务数据），其他账号 `<data-dir>/users/<账号id>/agent.db`。
- 业务仓储注入的是 `UserAwareDataSource`：按 `UserContext`（ThreadLocal，`SessionAuthFilter` 设置）路由到当前账号的库；没有上下文时回落到中心库（启动/维护/单元测试）。
- **异步任务必须显式传账号上下文**：虚拟线程里用 `UserContext.runAs(userId, ...)`（对话、计划续跑、知识库导入、记忆提取、定时任务都已按此处理）。新增后台线程时不要依赖 ThreadLocal 自动继承。
- 账号/会话仓储（`UserRepository`、`UserSessionRepository`）用 `@Qualifier("authDataSource")`，只走中心库；不要改成路由数据源。

## 构建与检查命令

本机未安装 Maven 时用仓库自带的 Wrapper（`./mvnw`，Windows 上是 `mvnw.cmd`）。

| 目的 | 命令 |
| --- | --- |
| 全量构建（编译 + 测试 + 前端构建 + 打包） | `./mvnw verify` |
| 只跑后端测试 | `./mvnw -pl agent-core,agent-infra,agent-app test` |
| 格式化 / 校验格式 | `./mvnw spotless:apply` / `./mvnw spotless:check` |
| 覆盖率报告 | `./mvnw -pl agent-core verify`（报告在 `agent-core/target/site/jacoco/`） |
| 运行应用 | `./mvnw -pl agent-app spring-boot:run` |
| 前端开发服务器 | `cd web && npm run dev` |
| 前端检查与测试 | `cd web && npm run lint && npm run test:unit` |
| 密钥扫描 | `bash scripts/secret-scan.sh`（规则在 `scripts/secret-patterns.txt`） |

### 环境注意

- **仓库路径只能含 ASCII 字符**。实测（Windows 11 + JDK 21 + JaCoCo 0.8.16）：工作区路径里有中文或全角括号时，JaCoCo agent 用旧 IO 写 `jacoco.exec` 会把路径写坏、覆盖率文件不生成，`jacoco:check` 于是**静默跳过**。当前工作区为 `C:\Users\ASUS\Desktop\A1ex-Langchain4j`。
- Spotless 的 google-java-format 需要 `.mvn/jvm.config` 里的 `--add-exports`；执行 `mvn spotless:check` 时若绕开 `./mvnw` 也要带上这些参数。
- google-java-format 1.37.0 在本机 JDK 21 上会抛 `InvocationTargetException`（1.28.0、2.0.0 正常），已固定为 2.0.0。

## 测试分层

| 层 | 工具 | 覆盖内容 |
| --- | --- | --- |
| 单元 | JUnit 5、AssertJ、Mockito | Agent 循环、权限、裁剪、路径防护 |
| 集成 | Spring Boot Test、MockMvc、临时 SQLite | 接口、SSE、迁移、调度 |
| 模型协议 | WireMock 模拟流式接口 | 工具调用、思考回传、400、429、超时、断流 |
| 前端 | Vitest、Vue Test Utils | 状态管理、事件处理、确认弹窗 |
| 端到端 | Playwright 与假模型 | 配置、对话、确认工具、知识库问答 |
| 真实接口 | JUnit 标签 `live`，手动触发 | DeepSeek 冒烟测试，控制用量 |

日常 CI 不调用真实模型。`agent-core` 行覆盖率不低于 80%（JaCoCo），安全模块的每个拒绝分支都要有测试。

## Git 规范

- 分支：`feat/M2-3-sse-stream`、`fix/...`、`chore/M0-1-repo-bootstrap`；每个任务一个分支、一个 PR。
- 提交用 Conventional Commits 并带任务编号，例如 `feat(chat): M2-3 支持停止生成`。
- 一个任务可多次小提交，每次都能编译。禁止强推 `main`。
- 密钥扫描开启；提交前自查 `git diff` 中不含 Key、令牌、真实路径下的个人数据。

## 编码约定

- Java 21，UTF-8；4 空格缩进；由 Spotless（google-java-format AOSP 风格）统一格式化，不要手工对齐。
- 前端统一 `<script setup lang="ts">`，优先用 Element Plus 现成组件，少写自定义样式。
- 中文用于界面文案、文档与提交说明；代码标识符用英文。
