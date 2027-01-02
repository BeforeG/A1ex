# 北京理工大学计算机学院《Java程序设计》课程设计报告

> **填报提示**：文中所有带中文/英文括号的占位项——如 `(班级)`、`(学号)`、`(姓名)`、`(此处插入运行截图：...)`、`(请按账单核对 Token 与费用)`——请在最终提交前由本人核对并补充替换。

**班级**：`(班级)` &emsp;&emsp; **学号**：`(学号)` &emsp;&emsp; **姓名**：`(姓名)`

---

## 1 程序概述

### （1）程序名称
**A1ex**（面向 Windows 桌面的本地个人智能体 Harness 框架与客户端）

### （2）程序简介
A1ex 是一个部署在用户本机、以 **Java 21 + Spring Boot 3.5 + LangChain4j 1.24 + SQLite** 为核心后端、搭配 **React + TypeScript** 暖纸风前端界面的个人智能体桌面系统。它并非简单的云端大模型聊天套壳，而是一套完整的本地 Agent Harness：
- **多模型精调路由**：聚焦适配 **DeepSeek**、**本地 Ollama**、**Kimi（Moonshot）** 与 **OpenAI / 兼容中转代理**，支持 API Key 与订阅代理接入，并依据不同模型的上下文窗口自动进行预算分配与滚动摘要压缩；
- **工具调用与安全治理**：支持本地多工作区目录浏览、文件读写与带回滚快照的补丁修改、正则检索、受控命令执行、防 SSRF 网页抓取，并内置 **MCP（JSON-RPC 2.0 STDIO/SSE）** 与 **自定义 CLI 工具** 扩展桥接；高风险操作通过 Java 21 虚拟线程挂起，经用户前端实时审批后继续执行；
- **本地混合 RAG 知识库**：离线解析 TXT、Markdown、PDF、DOCX、HTML 与代码文件，融合本地中文向量模型（`bge-small-zh-v1.5-q` ONNX / 哈希向量回退）与 SQLite FTS5 中文二元分词全文检索（RRF 倒排融合），回答附带可追溯引用来源；
- **Muse 风格主动伴随与生活秘书**：通过可编辑的 `SOUL.md` / `AGENT.md` / `USER.md`、三层长期记忆（情景/语义/流程）与**用户人物画像**让系统越用越懂用户；结合虚拟线程定时调度器主动生成每日简报，并提供闹钟提醒、个人计划进度追踪、商品智能比价清单以及经人工二次审核发信的 SMTP 邮件助手。

---

## 2 系统规模与开发平台

### （1）代码行数统计（基于真实源码统计，不含 `node_modules` 与生成产物）
全项目源码总计约 **21,514 行**（含 Maven POM / YAML 配置约 **22,100+ 行**），以 **Java 21 为核心主力语言**（后端 8 个 Maven 子模块共 **187 个 Java 源文件 + 7 份 SQL 迁移**、**87 个 REST/SSE 接口**、**199 项 JUnit 5 自动化测试**）：

| 子系统 / 模块 | 源码文件数 | 生产代码行数 | 测试代码行数 | 合计行数 | 核心职责 |
| --- | ---: | ---: | ---: | ---: | --- |
| `a1ex-common` | 57 | 733 | 85 | 818 | 领域模型、`RunApprovalPolicy`/`ReasoningEffort`、密封 SSE 事件、脱敏、路径防护 |
| `a1ex-storage` | 34 (+7 SQL) | 1,973 | 387 | 2,360 | SQLite WAL/FTS5 迁移（V1–V7）、25 张表、20 个 JDBC 仓储、AES-256-GCM 密钥库 |
| `a1ex-llm` | 16 | 602 | 383 | 985 | LangChain4j 适配、模型能力表、`ReasoningOptions`、`<think>` 拆解、`ModelFailure` 脱敏 |
| `a1ex-rag` | 10 | 452 | 172 | 624 | PDFBox/DOCX/MD/HTML 解析、切片、BGE 懒加载 + 哈希回退、FTS5 RRF 与页码/章节溯源 |
| `a1ex-memory` | 7 | 294 | 76 | 370 | `SOUL/AGENT/USER.md` 同步、人格服务、三层记忆召回、人物画像自动提炼 |
| `a1ex-tools` | 24 | 1,395 | 494 | 1,889 | 内置工具、原子审批闸门、动作级策略引擎、快照与回滚、SSRF 抓取与 `PriceExtractor`、MCP/CLI |
| `a1ex-agent` | 13 | 837 | 397 | 1,234 | 虚拟线程 ReAct/Plan 循环、`ScheduleTool`（5/6 段 Cron）、Muse 定时调度器与 SSE 通知总线 |
| `a1ex-server` | 26 (+YML) | 1,359 | 920 | 2,279 | Spring Boot 3.5 启动器、87 个 REST/SSE 接口、`SseStreams` 优雅排空关机鉴权与 Fat JAR |
| **Java 后端小计** | **187 Java (+7 SQL)** | **7,645** | **2,914** | **10,559** | *(199 项 JUnit 5 + MockMvc + 真 Tomcat 优雅关机测试全绿)* |
| `web/src` 前端 | 23 TS/CSS | 9,682 | 159 | 9,841 | React 19 + TypeScript + Motion 弹簧动效 + 8 张暖瓷艺术图 + 一体化 Composer + 5 项 Vitest |
| 桌面壳 / 脚本 / CI | 5 (+CI) | 1,114 | — | 1,114 | 原生 Windows 桌面应用 `A1exLauncher.cs`（托盘+Job Object+命名唤醒）、光学 `a1ex.ico`、一键构建脚本 |
| **项目总计** | **222+** | **~18,441** | **~3,073** | **~21,514** | 处于混合模式 15,000~25,000 行推荐规模核心区间 |

### （2）开发环境
- **操作系统**：Windows 11 x64（CI 在 Ubuntu Linux 同步交叉验证）
- **开发工具**：IntelliJ IDEA 2026 + JDK 21 (`21.0.12 LTS`) + Maven Wrapper `3.9.11` + Node.js `24.x` / Vite `6.4`
- **版本管理与持续集成**：Git + GitHub 公开仓库（`https://github.com/BeforeG/A1ex`）+ GitHub Actions 自动化测试流水线

### （3）主要开发框架与核心依赖
- **后端框架**：Spring Boot `3.5.16`（启用 Java 21 虚拟线程 `spring.threads.virtual.enabled=true`）、LangChain4j `1.24.1`（`langchain4j-open-ai` + `langchain4j-embeddings-bge-small-zh-v15-q`）
- **本地持久化与解析**：SQLite JDBC `3.53.4.0`（HikariCP + WAL 模式 + FTS5 全文索引）、Apache PDFBox `3.x`、JDK StAX/Zip DOCX 安全解析、Jakarta Mail（`spring-boot-starter-mail`）
- **测试框架**：JUnit 5、AssertJ、Mockito、Spring MockMvc、Vitest `3.2`
- **前端技术栈**：React `19.1`、TypeScript `5.8`、Motion `15.1`（弹簧微动效与 `layoutId` 共享过渡）、Vite `6.4`、Tailwind CSS `4.1`、Lucide Icons、`react-markdown` + `remark-gfm`
- **Windows 独立桌面壳**：`desktop/A1exLauncher.cs`（原生 Win32/WinForms 零控制台托盘应用 + Windows Job Object 生命周期守护 + 独立无地址栏应用窗口）

---

## 3 程序的运行环境与安装步骤

### （1）运行环境
- **必备运行环境**：JRE 21 或 JDK 21（Windows 10/11、macOS 或 Linux 均可运行，优先面向 Windows 桌面体验）
- **浏览器**：Chrome / Edge / Firefox 任意现代浏览器
- **可选依赖**：如需完全离线使用本地大模型，可在本机安装并运行 Ollama（默认 `http://127.0.0.1:11434`）；如需云端大模型，准备 DeepSeek / Kimi / OpenAI API Key 即可。

### （2）程序的组成部分
1. **可执行主程序**：`a1ex-server/target/a1ex-server-1.0.0.jar`（已通过 Maven 资源打包内置全部编译后的前端静态页面、定制暖瓷艺术图包与本地中文 ONNX 嵌入模型，单文件即可独立运行）；
2. **Windows 独立桌面应用与启动脚本**：
   - `A1ex.exe`（由 `desktop/A1exLauncher.cs` 编译并内嵌多分辨率 `desktop/a1ex.ico`，同步创建桌面快捷方式 `A1ex.lnk`）：双击零黑框启动暖纸欢迎页，就绪后自动以独立桌面应用窗口打开，并驻留 Windows 系统托盘守护 Muse 定时调度与优雅退出；
   - `scripts/start-a1ex.bat` / `scripts/launch-a1ex.ps1`：命令行兼容启动方式，自动校验 Java 21 与健康检查身份后唤起独立应用窗口；
3. **本地运行数据目录**（首次启动自动创建于 `%USERPROFILE%\.a1ex`，无需手动建库）：
   - `a1ex.db`：SQLite WAL 本地数据库（对话、知识库索引、记忆、画像、定时任务、计划、闹钟、比价、审计日志）
   - `vault.enc` 与 `.vault.key`：AES-256-GCM 加密凭据保险箱
   - `identity/SOUL.md`、`AGENT.md`、`USER.md`：可读可编辑的人格与用户画像档案
   - `snapshots/` 与 `exports/`：文件编辑前自动回滚快照与一键备份导出压缩包

### （3）安装与运行步骤（在干净计算机上）
1. 安装 **JDK 21 / JRE 21**，确认命令行执行 `java -version` 输出 `21.x`；
2. 将 `a1ex-server-1.0.0.jar` 与 `scripts/start-a1ex.bat` 拷贝至任意目录；
3. **方式一（桌面应用双击启动 · 推荐）**：运行 `.\scripts\build-all.ps1 -CreateDesktopShortcut` 后，直接双击桌面 **`A1ex`** 快捷方式或项目根目录 **`A1ex.exe`**，以独立桌面应用窗口运行（无浏览器标签栏与黑框），右键托盘图标可随时打开或优雅退出；
4. **方式二（脚本 / 命令行启动）**：双击 `scripts/start-a1ex.bat` 或执行：
   ```powershell
   java -jar a1ex-server-1.0.0.jar
   ```
   随后在浏览器访问 `http://127.0.0.1:18789` 即可使用（进入「模型与设置」填入 DeepSeek API Key 或点击探测本地 Ollama 模型即可对话）。
5. **从源码完整编译打包**（开发者模式）：
   ```powershell
   .\scripts\build-all.ps1
   ```
   或直接用 IntelliJ IDEA 打开根目录 `pom.xml` 导入全部 8 个 Maven 子模块。

---

## 4 开发模式

本项目采用 **混合模式（Hybrid Mode）** 进行开发。

- **总体比例估计**：人工主导约 **25%**（负责选题构思、竞品调研、核心产品需求定义、开发节奏拆解、接口/交互审美把关、实机联调与故障排查、手工审核与整理文档），AI 多智能体协作约 **75%**（在明确架构契约与分阶段任务书约束下，承担多模块 Java 代码编写、前端界面实现、单元测试/集成测试生成与 CI 流水线配置）。
- **核心协作模式**：采用**双线程分工编排**——由主指挥与前端架构线程（`Gemini-Neon-High | 指挥官&前端`）统筹规划、维护 `docs/ARCHITECTURE.md` / `docs/API_CONTRACT.md`、全权构建前端与把关验收；另开独立后端顶层线程（`GPT-6.3-Astra-High | 后端总监`）专注高质量 Java 21 后端实现，按 M0 → M6 逐里程碑推进，每一阶段都由人参与验收和确认方向。

### 人与 AI 协作方式统计表

| 工作任务 | 完成方式 |
| --- | --- |
| 选题构思与产品需求定义 | 人工主导，先明确对标 Muse 的本地个人智能体愿景，再通过多轮语音与 AI 细化需求边界 |
| 总体架构设计与模块划分 | 人 + AI 联合评审，确定 8 模块 Maven 依赖 DAG、SQLite WAL/FTS5 方案与 84 个 REST/SSE 契约 |
| M1 基础骨架、SQLite 迁移与加密密钥库 | AI 后端线程生成代码与单测，人工核验目录结构、安全规则与 Maven Wrapper 构建 |
| M2 多模型路由、自适应上下文、工具与 MCP | AI 后端线程实现并做安全复查，人工确认只精做 4 家主流模型与审批闸门交互逻辑 |
| M3 本地混合 RAG、三层记忆画像与生活秘书 | AI 后端线程实现并通过真实 PDF/DOCX/BGE 本地实测，人工复核生活秘书场景实用性 |
| M4 暖纸风前端 UI 与交互体验 | 人工明确拒绝“廉价星空赛博风”并指定 Claude 克制温暖审美，AI 前端实现并经人工微调确认 |
| 软件测试与 GitHub Actions CI | AI 编写 199 项 JUnit 5 测试 + 5 项 Vitest 测试及 CI 配置，人工监督每次提交均绿灯通过 |
| 实机调试、Fat JAR 打包与验收 | 人 + AI 配合完成 Windows 实机启动验证、接口联调与异常场景回归排查 |
| 课程设计文档撰写与个性化整理 | 基于真实 Git 历史与代码统计整理初稿，人工逐节审校、补充运行截图与个人反思感悟 |

---

## 5 程序需求分析

### （1）动因描述
当前主流大模型客户端（如网页版 ChatGPT、DeepSeek 网页端、豆包客户端）普遍存在三个痛点：
1. **数据割裂与隐私顾虑**：聊天记录、文档资料和用户偏好全部锁死在单一厂商的云端服务器中，换一个模型就等于“失忆”；
2. **缺少本地行动力与安全护栏**：要么完全无法读写本地代码和知识库，要么给 AI 开放无限制的命令行权限带来误删文件风险；
3. **被动问答而非主动伴随**：大多数工具只能“你问一句它答一句”，无法像真正的私人秘书（如 Muse 的理念）那样持续记住你的习惯画像、按时整理推送简报，或协助管理闹钟、计划、比价与邮件草稿。

因此，我希望用 Java 从零设计一套**部署在自己电脑上、数据完全私有、模型可自由切换、既能写代码又能当生活秘书**的个人智能体 Harness——**A1ex**。

### （2）竞品分析

| 对比维度 | 豆包桌面客户端 | 通用云端聊天前端（如 Open WebUI） | **A1ex（本项目）** |
| --- | --- | --- | --- |
| 模型绑定 | 绑定单一厂商模型 | 多模型支持，但缺少针对模型特性的上下文调优 | **聚焦 4 家主力模型（DeepSeek/Ollama/Kimi/OpenAI）**，内置 `ModelProfile` 自动适配思考流与上下文压缩阈值 |
| 本地工作区与工具 | 仅支持简单文件上传 | 偏聊天展示，少有本地安全沙箱 | **路径规范化沙箱 + 写前自动快照 + 虚拟线程人工审批闸门 + MCP/CLI 桥接** |
| 私有知识库（RAG） | 云端托管 | 往往依赖外部向量数据库（Qdrant/Chroma） | **零外部部署**：SQLite FTS5 中文分词 + 本地 ONNX `bge-small-zh` 向量 + RRF 融合，单文件便携 |
| 长期记忆与用户画像 | 黑盒记忆，难以细粒度编辑 | 多为无状态或简单提示词拼接 | **透明可读**：三层记忆库 + 分维度人物画像 + `SOUL.md`/`AGENT.md`/`USER.md` 真实文件 |
| 主动性与生活秘书 | 被动问答为主 | 无主动调度 | **虚拟线程定时调度 + 主动简报收件箱 + 闹钟/计划/比价/审核发信** |
| 现有不足 | 生态成熟、多模态语音强 | 插件社区庞大 | 首版聚焦桌面单机与核心文本/文档/工具闭环，未内置实时语音通话与移动端同步 |

### （3）功能清单、功能分解图与 UML 用例图

#### 核心功能清单（6 大子系统）
1. **智能体对话与上下文子系统**：多会话管理、SSE 逐字流式输出、思考过程折叠、分步规划模式、实时上下文环形仪表盘与自动/手动滚动压缩、运行中断。
2. **多模型路由与凭据安全子系统**：DeepSeek / Ollama / Kimi / OpenAI 预设与订阅代理、Ollama 本地模型自动探测、AES-256-GCM 凭据加密、响应与日志自动脱敏。
3. **本地工作区与可扩展工具子系统**：多工作区注册、防穿越与符号链接拦截目录树、在线代码查看与快照保存、8 个开发/网页工具、MCP（STDIO/SSE）发现调用、自定义 CLI 适配、审批闸门。
4. **本地混合 RAG 知识库子系统**：多集合管理、PDF/DOCX/MD/HTML/代码解析、SHA-256 去重导入、语义切片、向量+FTS5 RRF 混合检索可视化调试、对话自动引用溯源。
5. **人格、三层记忆与人物画像子系统**：4 套内置中文人格 + 自定义编辑器、`SOUL.md`/`AGENT.md`/`USER.md` 实时编辑、情景/语义/流程三层记忆检索与常驻固定、6 维度动态人物画像与对话后自动提炼。
6. **Muse 主动调度与生活秘书子系统**：Cron/单次定时任务、主动简报生成与收件箱、全局 SSE 实时通知、闹钟与重复提醒、个人计划与进度条、商品智能比价与趋势折线图、SMTP 邮件草稿与人工确认发信。

#### 功能分解图（多叉树）
![图 5-1  A1ex 系统功能分解树（6 大子系统 24 项核心能力）](images/uml-01-features.png)

```mermaid
flowchart TD
    Root["A1ex 本地个人智能体系统"]
    Root --> S1["1. 对话与 Agent Harness"]
    Root --> S2["2. 多模型路由与上下文"]
    Root --> S3["3. 工作区与工具/MCP"]
    Root --> S4["4. 本地混合 RAG 知识库"]
    Root --> S5["5. 记忆、画像与人格"]
    Root --> S6["6. Muse 主动调度与生活秘书"]

    S1 --> S1a["SSE 流式回复与思考链"]
    S1 --> S1b["ReAct / Plan-Execute 循环"]
    S1 --> S1c["虚拟线程人工审批闸门"]

    S2 --> S2a["DeepSeek / Ollama / Kimi / OpenAI"]
    S2 --> S2b["ModelProfile 自适应裁剪与压缩"]
    S2 --> S2c["AES-256-GCM 本地密钥库"]

    S3 --> S3a["路径沙箱与写前快照"]
    S3 --> S3b["8 项开发/防 SSRF 网页工具"]
    S3 --> S3c["MCP JSON-RPC 与 CLI 桥接"]

    S4 --> S4a["PDF / DOCX / MD / 代码解析"]
    S4 --> S4b["BGE 向量 + FTS5 中文分词"]
    S4 --> S4c["RRF 融合与引用溯源"]

    S5 --> S5a["SOUL / AGENT / USER.md"]
    S5 --> S5b["三层长期记忆召回"]
    S5 --> S5c["6 维度动态人物画像"]

    S6 --> S6a["Cron / 单次定时简报"]
    S6 --> S6b["闹钟提醒与个人计划"]
    S6 --> S6c["智能比价与审核发信"]
```

#### UML 用例图（角色与功能边界）
![图 5-2  A1ex 系统 UML 用例图](images/uml-02-usecase.png)

```mermaid
flowchart LR
    User(["本机个人用户"])
    Scheduler(["本地定时调度引擎"])
    External(["外部 LLM / MCP / SMTP"])

    subgraph A1ex["A1ex 桌面个人智能体系统"]
        UC1["多轮流式对话与工具审批"]
        UC2["管理本地工作区与编辑代码"]
        UC3["导入私有文档与混合 RAG 检索"]
        UC4["查看/修正长期记忆与人物画像"]
        UC5["配置大模型凭据与 MCP/CLI 工具"]
        UC6["管理闹钟、计划、比价与邮件草稿"]
        UC7["定时巡检并推送主动简报"]
        UC8["导出本地备份与审计日志"]
    end

    User --> UC1
    User --> UC2
    User --> UC3
    User --> UC4
    User --> UC5
    User --> UC6
    User --> UC8
    Scheduler --> UC7
    UC1 --> External
    UC5 --> External
    UC6 --> External
    UC7 --> External
```

### （4）UI 界面与交互设计
为了避免市面上常见的“深蓝发光星空、廉价赛博科技感”疲劳视觉，同时消除普通管理后台的“生硬大线框塞纯文字”感，A1ex 融合了 **Claude 编辑部美学 + Muse 主动卡片质感 + Codex/Antigravity 一体化交互人机工程**：
- **材质与定制艺术体系**：默认采用温润的**暖纸浅色主题（`#F5F1E9` 宣纸底色 + `#C55D3B` 陶土暖橙 + `#B58D4D` 哑光香槟黄铜）**并支持暖炭深色主题；专门创作了 **8 张统一京都陶瓷与黄铜摄影质感的原创艺术图**（动态伴随雕塑、晨报编辑部头图、知识库书房头图、4 套人格画廊瓷器雕塑、以及隐藏京都小瓷猫彩蛋）；
- **一体化 Composer 人机工程与克制高级动效**：
  - 参考 Codex 与 Antigravity，将**模型路由、思考深度（Reasoning Effort）、四档工具审批权限（只读规划 / 每次询问 / 工作区自动 / 全自动本地）、工作区切换与一键绑定、人格与知识库挂载**全部整合在浮动输入栏底部，启动即点即用；
  - 引入 **Motion** 物理弹簧动效体系：首屏暖纸落印入场仪式、`layoutId` 导航与标签平滑滑块、180–220ms 编辑风页面过渡、3D 指针倾斜与高光扫光卡片、动态旋转黄铜光环伴随雕塑；
  - 内置**静心呼吸庇护所**（点击动态雕塑进入）、**`/meow` / `Ctrl+Shift+M` 京都瓷猫彩蛋**、以及计划达成 100% 时的**陶土落印盖章动效**，并全程尊重系统 `prefers-reduced-motion` 无障碍设置。

![图 5-3  A1ex 对话工作台（动态暖瓷雕塑、Codex/Muse 一体化输入控制栏与 3D 触感引导卡片）](images/ui-01-chat.png)

![图 5-4  Muse 主动简报与定时调度中心（编辑部晨报头图 + 24h 倒计时时间轴 + 杂志阅读室）](images/ui-02-briefings.png)

![图 5-5  长期记忆、六维用户人物画像（置信度与证据条）及京都瓷器人格画廊](images/ui-03-memory.png)

![图 5-6  生活秘书中心（圆形进度环个人计划、下一步焦点行动、闹钟与时序比价曲线）](images/ui-04-life.png)

![图 5-7  本地混合 RAG 知识库与双轨 RRF（向量 vs FTS5）可视化检索调试台](images/ui-05-rag.png)

---

## 6 程序架构设计与技术实现方案

### （1）总体技术方案的确定
在选型阶段，我对比了三条技术路线：
1. **JavaFX 原生桌面 + 纯手写 HTTP 调用**：开发复杂富文本（Markdown 表格、代码高亮、流式工具卡片、折线图）的 UI 维护成本过高，且跨多厂商工具调用协议需要重复造轮子；
2. **Electron + Python 后端**：违背课程“必须以 Java 为主要编程语言”的强制要求，且部署依赖 Python 虚拟环境；
3. **Java 21 + Spring Boot 3.5 + LangChain4j 1.24 + SQLite + 内嵌 React SPA 单体 Fat JAR（最终选定）**：
   - 全部核心智能体编排、上下文管理、工具安全沙箱、RAG 混合检索、记忆画像、调度与持久化均用纯正 **Java 21** 编写，充分发挥虚拟线程、Record、Sealed Interface 等现代 Java 特性；
   - 借助 **LangChain4j** 统一 OpenAI 兼容协议与本地 ONNX 中文向量模型；
   - 前端打包后嵌入 Spring Boot `static/` 资源目录，最终只需一个 JAR 包与 JRE 21 即可在任意电脑双击启动，兼顾工程规范性、跨平台便携性与顶级的界面交互体验。

### （2）数据存储与核心处理算法

#### 为什么选择 SQLite WAL + 本地 Markdown 文件 + AES-256-GCM 密钥库？
桌面个人智能体不应要求用户额外安装 MySQL、Redis 或 Milvus 向量库。SQLite 是单文件零运维的关系型数据库，开启 `PRAGMA journal_mode=WAL`、`foreign_keys=ON`、`busy_timeout=5000` 后可支撑高并发读写且崩溃安全；同时 SQLite 内置 **FTS5 全文检索扩展**，配合自定义触发器即可自动维护倒排索引。对于用户需要直观审阅的 `SOUL.md`、`AGENT.md`、`USER.md`，直接以真实 Markdown 文件落盘，做到“代码可读、人类亦可读”。对于敏感的 API Key、自定义请求头与 SMTP 授权码，绝不存入明文配置，而是由 `SecretVault` 使用 **AES-256-GCM**（每次写入随机生成 12 字节 IV，认证标签防篡改，先写临时文件再原子替换）加密保存于 `vault.enc`。

#### 核心自研算法说明
1. **模型感知自适应上下文裁剪与滚动压缩算法（`AdaptiveContextManager`）**：
   - **步骤**：根据 `ModelProfile` 计算软阈值 $B_{\text{soft}} = \lfloor (C_{\text{win}} - M_{\text{out}}) \times r \rfloor$；按 4 层优先级组装 Prompt（Layer 1 固定人格与画像 → Layer 2 RAG 知识切片 → Layer 3 滚动摘要 `summaryText` → Layer 4 滑动窗口消息，其中工具输出按 `maxToolResultChars` 做头尾保留截断）；当估算 Token 数超过 $B_{\text{soft}}$ 时，截取活跃窗口中较早的 50% 消息调用 LLM 生成增量摘要（若离线或失败则降级为确定性抽取式摘要），在同一数据库事务内更新 `summary_text` 与 `summary_up_to_msg_id`。
   - **复杂度**：设活跃消息数为 $N$、总字符数为 $L$，组装与 Token 估算时间为 $O(L)$，空间复杂度 $O(L)$；滚动压缩将长期上下文内存占用严格控制在 $O(C_{\text{win}})$ 常数上界内。
2. **中英文双路 RRF 混合检索算法（`HybridRagService` + `CjkTokenizer`）**：
   - **步骤**：入库时对文档做标题/代码块感知的语义切片（约 650 字，重叠 100 字），一路经 `CjkTokenizer` 生成中文二元分词（Bigram）写入 `rag_chunks_fts`（FTS5 BM25），另一路经本地 BGE ONNX（或确定性哈希 N-gram 回退）生成 L2 归一化浮点向量存入 `rag_chunks.embedding`；查询时并行取向量余弦相似度 Top-$K_1$ 与 FTS5 BM25 Top-$K_2$，按 Reciprocal Rank Fusion 公式融合：
     $$\text{Score}_{\text{RRF}}(d) = \frac{1}{k + \text{rank}_{\text{vec}}(d)} + \frac{1}{k + \text{rank}_{\text{fts}}(d)} \quad (k = 60)$$
   - **复杂度**：单库 $M$ 个切片（维数 $D$）的向量扫描为 $O(M \cdot D)$，FTS5 倒排查询为 $O(\text{posting list})$，融合排序为 $O((K_1 + K_2)\log(K_1 + K_2))$，在个人知识库（万级切片以内）下可在毫秒级完成。

### （3）面向对象架构设计与模块图

#### 多模块包图 / 组件图（严格单向无环 DAG）
![图 6-1  A1ex 八模块分层架构与依赖包图](images/uml-03-architecture.png)

```mermaid
flowchart TB
    Server["a1ex-server<br/>Spring Boot 3.5 · 84 REST/SSE · SPA"]
    Agent["a1ex-agent<br/>AgentHarnessService · ProactiveScheduler · NotificationBus"]
    Tools["a1ex-tools<br/>ToolRegistry · ApprovalGate · Builtin/MCP/CLI/LifeTools"]
    Memory["a1ex-memory<br/>IdentityFileManager · MemoryService · UserProfileService"]
    Rag["a1ex-rag<br/>DocumentParser · Chunker · BGE/Hashed · HybridRagService"]
    Llm["a1ex-llm<br/>LangChain4jLlmClient · ModelProfileRegistry · AdaptiveContextManager"]
    Storage["a1ex-storage<br/>SqliteDatabase · SchemaMigrator V1-V5 · 19 Repos · SecretVault"]
    Common["a1ex-common<br/>Domain Records · Sealed AgentStreamEvent · WorkspacePathGuard"]

    Server --> Agent
    Server --> Tools
    Server --> Memory
    Server --> Rag
    Server --> Llm
    Server --> Storage
    Agent --> Tools
    Agent --> Memory
    Agent --> Rag
    Agent --> Llm
    Tools --> Storage
    Tools --> Common
    Memory --> Storage
    Memory --> Llm
    Rag --> Storage
    Rag --> Llm
    Llm --> Storage
    Storage --> Common
```

#### 核心类图（Agent Harness 与可扩展工具 SPI）
![图 6-2  Agent Harness 核心领域类图](images/uml-04-classdiagram.png)

```mermaid
classDiagram
    class AgentHarnessService {
        -LlmClient llm
        -AdaptiveContextManager contexts
        -ToolRegistry tools
        -ToolPolicyEngine policy
        -ApprovalGate gate
        -RagContextHook ragHook
        -MemoryContextHook memoryHook
        -PostTurnMemoryHook postHook
        +runTurn(conversationId, turn, listener, onDone) String
        +cancelRun(runId) boolean
    }

    class LlmClient {
        <<interface>>
        +stream(request, listener) LlmResponse
        +complete(request) String
    }

    class LangChain4jLlmClient {
        -ProviderCredentials credentials
        +stream(request, listener) LlmResponse
    }

    class A1exTool {
        <<interface>>
        +name() String
        +riskLevel() ToolRiskLevel
        +parametersSchema() Map
        +execute(ctx, args) ToolResult
    }

    class BuiltinTools
    class LifeTools
    class CliToolAdapter
    class McpClientManager

    class ApprovalGate {
        -ConcurrentHashMap~String, CompletableFuture~ pending
        +awaitApproval(request, timeout) ApprovalDecision
        +resolve(approvalId, decision) boolean
    }

    LlmClient <|.. LangChain4jLlmClient
    AgentHarnessService --> LlmClient
    AgentHarnessService --> ApprovalGate
    AgentHarnessService --> A1exTool
    A1exTool <|.. BuiltinTools
    A1exTool <|.. LifeTools
    A1exTool <|.. CliToolAdapter
    McpClientManager ..> A1exTool : 动态注册 MCP 工具
```

#### 扩展性、性能与异常一致性保障
- **低耦合扩展**：新增工具只需实现 `A1exTool` 接口并注册到 `ToolRegistry`（或通过界面动态注册 MCP Server / CLI 模板），核心 `AgentHarnessService` 无需修改一行代码；新增模型供应商只需扩展 `ModelProfileRegistry` 与 `LlmClient`。
- **并发与性能**：Spring Boot 启用 Java 21 虚拟线程，长耗时 SSE 流、等待人工审批挂起以及后台记忆提炼均运行于虚拟线程上，不阻塞传统平台线程池；同一会话内置并发互斥锁，防止同时提交两轮对话破坏消息顺序与摘要一致性。
- **未捕获异常与数据一致性**：`GlobalExceptionHandler` 统一拦截所有受检与非受检异常并返回标准 `ApiError` JSON（绝不泄漏堆栈或崩溃）；SQLite 迁移、会话摘要更新、计划与子项更新以及邮件 `SENDING` 状态切换均在显式事务中执行；服务关闭时通过 `@PreDestroy` 执行 `PRAGMA wal_checkpoint(TRUNCATE)` 落盘，确保已录入数据零丢失。

---

## 7 技术亮点、关键点及其解决方案

### （1）本程序的核心技术亮点
1. **基于 Java 21 虚拟线程的人机协同审批闸门**：当 Agent 试图写入文件、执行命令或调用外部高风险工具时，执行线程在 `ApprovalGate` 上以 `CompletableFuture` 轻量挂起并通过 SSE 向前端推送确认卡片；用户点击“批准 / 本会话记住 / 拒绝”或关闭页面取消时，虚拟线程毫秒级唤醒恢复或优雅终止，兼顾自动化效率与系统绝对安全。
2. **零外部依赖的本地双路中文 RAG**：仅靠单文件 SQLite + 本地量化 ONNX 模型（`bge-small-zh-v1.5-q`）与中文 Bigram FTS5 即可在离线笔记本上跑通高精度中英文混合检索，并在模型不可用时无感回退至哈希词法向量，不因环境差异崩溃。
3. **透明可编辑的“Muse 式”人格与画像系统**：打破传统 AI 记忆的黑盒，将 `SOUL.md`、`AGENT.md`、`USER.md` 暴露给用户直接审阅修改，并在对话后异步提炼新特征（自动过滤包含敏感密钥的文本，且绝不覆盖用户已手工核实的画像条目）。
4. **完整的工程化测试与 CI 闭环**：全项目沉淀 **199 项 JUnit 5 后端单测/集成测试 + 5 项 Vitest 前端测试**（共 **204 项自动化测试**），全流程在 GitHub Actions Linux 环境与 Windows 本机同步验证通过，并能一键打成前后端一体化的 Fat JAR 与原生 Windows 独立桌面应用 `A1ex.exe`。

### （2）开发中遇到的真实技术难点及解决方案

1. **难点一：Windows 目录联接（Directory Junction）与符号链接路径穿越漏洞**
   - **问题描述**：仅用 `Path.toAbsolutePath().normalize().startsWith(root)` 校验工作区路径时，如果攻击者或用户在工作区内创建 Windows 目录联接（`mklink /J`），逻辑路径看似在工作区内，实际访问却已逃逸到系统敏感目录。
   - **解决方案**：设计 `WorkspacePathGuard` 并下沉至 `a1ex-common` 供工作区、知识库和记忆模块共享；对已存在路径强制调用 `Path.toRealPath()` 核对真实物理路径是否仍位于规范化根目录内，同时逐级检查父路径是否为符号链接，并在测试中实测创建真实 Windows 目录联接验证返回 HTTP `403`。

2. **难点二：流式推理模型 `<think>...</think>` 标签跨分片撕裂问题**
   - **问题描述**：DeepSeek Reasoner 或本地 Ollama DeepSeek-R1 在 SSE 推流时，标签 `<think>` 或 `</think>` 可能被切分在相邻两个网络分片中（如上一片末尾为 `</thi`，下一片开头为 `nk>`），简单字符串替换会把半截标签泄漏到正文里。
   - **解决方案**：在 `a1ex-llm` 中实现有限状态机分流器 `ThinkingStreamSplitter`，针对标签前缀建立尾部安全缓冲窗口，确保跨任意字节边界切分时均能精准将思考内容路由至 `AgentStreamEvent.Thinking`、将正文路由至 `AgentStreamEvent.Token`，并覆盖 8 项边界单测。

3. **难点三：修改供应商 Base URL 时可能引发的跨主机凭据泄漏**
   - **问题描述**：复查 `ProviderController` 时发现，如果用户将某个供应商的 `baseUrl` 从官方域名改指向第三方测试地址但未重新填写 `apiKey`，沿用旧密钥会导致原 API Key 被意外发送到新主机。
   - **解决方案**：在更新供应商配置时比对新旧 URI 的 Origin（Scheme + Host + Port），一旦发生跨源变更且未显式提交新密钥，立即清空旧凭据并强制重新配置，同时补充回归集成测试锁定该安全约束。

4. **难点四：SQLite FTS5 默认分词器对中文检索命中率低 & DOCX Zip-Bomb/XXE 风险**
   - **问题描述**：SQLite 默认 `unicode61` 分词器按空格切词，导致连续中文短语在 FTS5 中无法命中；同时直接用 XML 解析器读取用户上传的 `.docx` 压缩包存在 XXE 外部实体注入与压缩炸弹内存溢出风险。
   - **解决方案**：通过数据库 V5 迁移新增中文 Bigram 预处理全文索引并在启动时自动补齐历史文档索引；DOCX 解析器强制禁用 DTD 与外部实体（`disallow-doctype-decl=true`），并对单文件解压总字节数与条目数设置硬上限，彻底消除解析安全隐患。

5. **难点五：LLM 输出不确定性与离线环境下的主动简报可用性**
   - **问题描述**：定时任务触发时，用户本机可能尚未配置云端 API Key 或临时断网，导致定时简报直接报错空白。
   - **解决方案**：在 `BriefingComposer` 与 `ProactiveSchedulerService` 中引入“主模型生成 + 结构化本地回退”双轨机制：当模型可用时由 LLM 综合生成；当未配置凭据或网络不可达时，自动聚合本地待办计划进度、临近闹钟、比价低价提醒与用户画像生成结构化 Markdown 简报，保证功能始终可用不中断。

---

## 8 本项目中 AI 技术及工具应用情况的介绍

### （1）AI 模型与协作工具使用说明
本项目在 **T3 Code** 多线程协作工作台中完成，采用双顶层线程分工编排：
- **主指挥、架构师与前端工程师（`Gemini-Neon-High | 指挥官&前端`，Google Antigravity `gemini-4-neon` High 思考档）**：负责审阅课程要求、设计总体架构与 REST/SSE 契约、按里程碑拆解任务、构建全部 React + TypeScript 暖纸风前端与品牌图标生成（Nano Banana）、代码审查、Git 里程碑提交管理及 CI 验收。
- **后端技术总监与 Java 工程师（`GPT-6.3-Astra-High | 后端总监`，Codex `gpt-6.3-astra` High 推理档）**：负责全部 8 个 Java Maven 模块的工程落地、SQLite V1–V7 迁移、LangChain4j 多模型流式集成、工具/MCP/RAG/记忆/调度实现、优雅关机与安全加固、199 项 JUnit 5 测试、双视角架构/交互评审及 Fat JAR 实测。

### （2）Token 耗费与开发成本统计
> *(请按个人 T3 Code / 订阅账单核对下表数值后再提交)*
- **开发周期**：约 `(X)` 天（集中推进架构、M0–M7.5 全栈实现、双人交叉评审与实机测试验证）
- **预估 Token 消耗**：总计约 `(请按账单核对，约 800万 ~ 1500万 Tokens，含多轮长上下文代码审查与测试修复)`
- **预估工具费用**：基于个人 Google AI Pro / Codex 订阅额度使用，折合额外按量花费约 `(请按实际填写，如 0 元 / 订阅内含)`

### （3）在软件开发中使用 AI 的真实感悟
1. **AI 最有价值的帮助**：它极大压缩了“从构想到可验证原型”的反馈周期。过去一个人写 8 个 Maven 模块、25 张表、87 个接口、199 项测试再加一套完整前端与原生 Windows 桌面启动器，往往需要数周的体力编码；借助 AI 双角色分工与互相评审，我可以把精力集中在**产品定义、接口契约设计、安全边界把关和界面审美**上。
2. **AI 带来的真实麻烦与教训**：
   - 如果需求描述模糊，AI 很容易做出“看起来很炫但用不起来”的过度设计或前后端字段对不上的代码。因此我在编码前先锁定了 `docs/API_CONTRACT.md` 和 `docs/ARCHITECTURE.md`，并强迫按 M0→M6 逐步提交，每一步都必须跑通真实编译和离线测试；
   - AI 生成的安全边界代码需要反复追问与边界测试（例如 Windows 目录联接、跨源 API Key 清空、工具风险等级禁止降级等），这些往往是在复查和实机跑测时才真正打磨扎实的。
3. **关于 AI 时代计算机专业学生的思考**：AI 不会淘汰真正理解系统架构、懂得拆解复杂问题并对软件质量负最终责任的工程师，但它会迅速淘汰只会“搬运模板代码”的重复劳动者。计算机专业同学的真正出路在于：**夯实操作系统、网络、数据库、并发与软件工程底座**，具备驾驭和审查多个 AI 智能体协同构建复杂系统的架构力与工程判断力。

---

## 9 开发过程记录（基于真实 Git Commit 追踪）

本项目托管于 GitHub 公开仓库 `https://github.com/BeforeG/A1ex`，完整开发过程通过渐进式 Commit 与 GitHub Actions CI 留痕：

| 阶段 / 日期 | Git Commit | 里程碑工作内容与验证记录 |
| --- | --- | --- |
| M0（2027-01-01） | `6699820` | 确定项目定位（对标 Muse 的本地个人智能体 A1ex），完成 `ARCHITECTURE.md`、`API_CONTRACT.md`、`ROADMAP.md`、`AGENTS.md` 与 CI 流水线初始化。 |
| M1（2027-01-01） | `23fcffd` | 搭建 8 模块 Java 21 + Maven 3.9.11 工程骨架，实现 `a1ex-common` 领域模型、`a1ex-storage`（24 张表 + FTS5 + 19 个仓储 + AES-256-GCM 密钥库）与 Spring Boot 基础接口；44/44 测试通过，GitHub Actions 绿灯（34s）。 |
| M2（2027-01-01） | `3512ba0` | 实现 `a1ex-llm` 4 家模型路由与自适应上下文压缩、`a1ex-tools`（8 个内置工具 + 虚拟线程审批闸门 + SSRF 防护 + MCP STDIO/SSE + CLI 桥接）及 `a1ex-agent` SSE 流式 ReAct/Plan 循环；累计 89/89 测试通过，修复跨源密钥与工具降级边界，CI 绿灯（36s）。 |
| M3（2027-01-02） | `68e8c65` | 实现 `a1ex-rag`（PDF/DOCX/MD 解析 + BGE/FTS5 中文 RRF 混合检索）、`a1ex-memory`（`SOUL/AGENT/USER.md` + 三层记忆 + 人物画像）、Muse 定时调度简报与 4 大生活秘书工具；累计 124/124 测试通过并完成 Windows 本地 BGE 实测，CI 绿灯（56s）。 |
| M4（2027-01-02） | `31377fc` | 构建 React 19 + TypeScript + Tailwind CSS v4 暖纸风前端 7 大页面、定制品牌徽标、3D 伴随光球、`Ctrl+K` 命令面板、卡林巴提示音与 Vitest 前端测试（3/3），CI 前后端双绿（51s）。 |
| M5（2027-01-02） | `3ae9da2` | 打通 Maven 资源拷贝将前端 SPA 嵌入 `a1ex-server-1.0.0.jar`，编写 `SpaController` 与一键构建/Windows 双击启动脚本；独立启动 Fat JAR 冒烟实测通过。 |
| M5.5（2027-01-02） | `dbed263` / `a801703` | 深度精修与真机联调：默认启用本地中文 BGE 懒加载+降级、`ModelPricing` 费率、V6 文件快照与一键回滚、`PriceExtractor` 网页抓价、全量 87 路由 AST 契约对齐（修复计划完成度 5000% 显示 Bug）、修复 Windows `.bat` 启动轮询问题，测试增至 148/148。 |
| M6（2027-01-02） | `5cf3d5d` | 完成首版北京理工大学《Java程序设计》课程设计报告（Markdown + 含 9 张高清插图的 Word 成品版）并核对 CI 全绿。 |
| M7 / M7.5（2027-01-02） | `(最终提交)` | 全栈品质跃升、双人交叉评审与实测 Bug 清零：修复停止生成后审批横幅残留（原子取消 + `approval_resolved` + SSE 心跳 + App 级多会话状态提升）；修复 DeepSeek 定时任务 `run failed` 并新增 `manage_schedule` 工具（5/6 段 Cron）与结构化脱敏错误透传；落地 V7 `RunApprovalPolicy` 四档审批权限与 `ReasoningEffort` 思考深度并全部整合至一体化 Composer；打造原生零黑框 Windows 独立桌面应用 `A1ex.exe`（光学 16/32px 极简黑曜石折纸 A 图标 + 系统托盘 + 命名事件唤醒 + Job Object + `SseStreams` 68ms 优雅排空关机鉴权）并修复 PowerShell 5.1 启动脚本；全面升级暖瓷编辑风去框化 UI、Motion 物理弹簧动效、4 张独立京都陶瓷人格画廊、RAG 章节/页码溯源、CRLF/EOF 健壮 SSE 解析与邮件/比价可信度修复；后端测试跃升至 **199/199**（全项目 **204 项**测试），更新全部 2x 实机截图与最终 Word 报告。 |

---

## 10 个人小结及建议

通过这门《Java程序设计》课程和 A1ex 项目的完整实践，我深刻体会到现代 Java（Java 21 虚拟线程、Record、密封接口配合 Spring Boot 3 与 LangChain4j）在构建高可靠、强类型、并发安全的 AI 智能体底层框架时依然拥有极强的工程优势。相比以往只写几百行控制台作业，这一次真正经历了从需求收敛、契约先行、多模块解耦、安全攻防自查、自动化单测到 CI 持续集成与单体 JAR 发布的完整软件生命周期。

> *(此处可由本人补充 2–3 句对本课程教学节奏或 AI 辅助开发体验的个人建议与致谢)*
