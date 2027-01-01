# A1ex Incremental Development Roadmap

We execute A1ex in clean, independently testable milestones—every milestone ends with passing tests and a dedicated Git commit pushed to `BeforeG/A1ex`.

## Milestone M0 — Repository, Architecture & CI Bootstrap (Commander)
- Rename legacy repo to `BeforeG/A1ex-Before`, create clean public repo `BeforeG/A1ex`.
- Author `README.md`, `AGENTS.md`, `docs/ARCHITECTURE.md`, `docs/API_CONTRACT.md`, `docs/ROADMAP.md`, `.gitignore`, and `.github/workflows/ci.yml`.
- **Exit Criteria**: Initial architecture commit pushed to `main`.

## Milestone M1 — Multi-Module Maven Foundation & SQLite Storage + Vault (`GPT-6.3-Astra-High | 后端总监`)
- Set up Maven Wrapper (`mvnw` / `mvnw.cmd`) + IntelliJ IDEA multi-module Maven reactor (`pom.xml` + 8 Java modules).
- Implement `a1ex-common` (domain records, sealed SSE events, exception hierarchy, token estimator, JSON utilities).
- Implement `a1ex-storage` (SQLite WAL + FTS5 migration engine, JDBC repositories/DAOs for all tables, AES-256-GCM local secret vault).
- Implement minimal `a1ex-server` Spring Boot 3.5 bootstrap (`/api/v1/system/health`, global exception handler, CORS, virtual threads).
- **Tests**: Unit tests for token estimator, AES-256-GCM vault, SQLite migrations & CRUD repositories, and `/system/health` integration test.

## Milestone M2 — Multi-Provider LLM Router, Adaptive Context & Workspace/Tool/MCP Engine (`GPT-6.3-Astra-High | 后端总监`)
- Implement `a1ex-llm`: LangChain4j 1.24.1 provider factory (**DeepSeek**, **Ollama**, **Kimi**, **OpenAI / Custom**), streaming bridge (including reasoning tokens), `ModelProfile` registry, and adaptive context manager + rolling compaction.
- Implement `a1ex-tools`: Tool SPI, `ToolPolicyEngine`, Virtual-Thread `ApprovalGate`, workspace path-jail file tools (`list`, `read`, `write`, `patch` with undo snapshots, `search`), sandboxed CLI runner, SSRF-safe web fetcher, MCP JSON-RPC 2.0 client (`stdio` & `SSE`), and custom CLI tool adapter.
- Implement `a1ex-agent` core ReAct + Plan-Execute loop and wire SSE streaming endpoints + workspace/provider/tool/MCP REST controllers in `a1ex-server`.
- **Tests**: Mock streaming model tests for ReAct tool loops, approval approve/deny suspension, path-jail traversal blocking, SSRF blocking, context compaction, and MockMvc controller tests.

## Milestone M3 — Local Hybrid RAG, 3-Layer Memory, User Portrait, Scheduler & Life Secretary (`GPT-6.3-Astra-High | 后端总监`)
- Implement `a1ex-rag`: PDF/DOCX/MD/HTML/Code parsers, semantic chunker, local ONNX `bge-small-zh-v1.5-q` + Ollama + TF-IDF fallback embeddings, SQLite FTS5 + Vector RRF hybrid search.
- Implement `a1ex-memory`: `SOUL.md` / `AGENT.md` / `USER.md` file manager, 4 curated built-in personas, 3-layer memory store, automatic background Memory & User Portrait extractor.
- Implement `a1ex-agent` Proactive Cron Scheduler & Briefing Engine + Global Notification SSE bus.
- Implement Life Secretary tools & REST controllers: Alarms/Reminders, Personal Plans/Habits, Smart Price Comparison Watchlist, and Jakarta Mail SMTP Email Assistant (mandatory approval preview).
- **Tests**: Hybrid RRF retrieval tests, PDF/DOCX parser tests, Memory & Portrait extraction tests, Cron scheduler trigger tests, Life Secretary API integration tests.

## Milestone M4 — Claude-Inspired Warm Editorial Frontend UI (`Gemini-Neon-High | 指挥官&前端`)
- Scaffold React 19 + TypeScript + Vite + Tailwind CSS v4 in `web/`.
- Craft custom design system: warm alabaster/parchment light theme & warm charcoal/espresso dark theme, terracotta/amber accent, refined serif display + clean sans + mono typography, subtle organic radii & micro-animations, tactile optional sound cues, and an interactive subtle 3D ambient presence orb Easter egg.
- Build complete views:
  1. **Chat & Agent Studio**: Streaming markdown + reasoning accordion + inline tool execution timeline + interactive approval cards + RAG source citations + live context-window meter & 1-click compaction + workspace switcher.
  2. **Workspace & Code Explorer**: Split file tree + syntax-highlighted editor + workspace `AGENT.md` quick editor.
  3. **Briefing Inbox & Proactive Center (Muse Hub)**: Morning/scheduled briefings, cron task builder, real-time notification toast.
  4. **Memory, Portrait & Identity Studio**: Visual User Portrait dashboard, 3-layer Memory inspector, `SOUL.md` / `AGENT.md` / `USER.md` editor & Persona switcher.
  5. **Knowledge Base (Local RAG)**: Drag-and-drop multi-format document upload, local folder import, interactive hybrid search tester with Vector vs. FTS5 score breakdown.
  6. **Life Secretary Hub**: Alarms & countdowns, Goals/Plans tracker, Price Comparison Watchlist with trend sparkline, and Email Draft/Approval center.
  7. **Settings, Providers, MCP & Usage**: 4-provider wizard (DeepSeek/Ollama/Kimi/OpenAI + API/Subscription mode), MCP & CLI tool registry, token/cost usage charts, export & graceful exit.

## Milestone M5 — Full-Stack Bundling, Executable JAR, End-to-End Verification & CI Green
- Integrate compiled `web/dist` into `a1ex-server/src/main/resources/static` via Maven build lifecycle.
- Run full `mvnw verify`, package standalone `a1ex-server-1.0.0.jar`, launch the real JAR on Windows, verify live API + UI end-to-end, confirm GitHub Actions CI passes green!

## Milestone M6 — BIT Course Documentation & Final Submission Package
- Author comprehensive, authentic, human-toned course design document (`docs/A1ex_Java程序设计课程设计文档.md` + `.docx`) strictly matching every section of `Java程序设计课题说明及模板.docx` (Hybrid Mode, real UML diagrams, real Git commit timeline, real code line counts, real technical challenges, bracketed `(姓名)` / `(学号)` / `(班级)` placeholders).
- Prepare clean submission summary and list every placeholder for the user before discussing demo video recording!
