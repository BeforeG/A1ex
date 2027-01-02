# A1ex — Local Personal AI Agent Harness & Desktop Companion

[![CI](https://github.com/BeforeG/A1ex/actions/workflows/ci.yml/badge.svg)](https://github.com/BeforeG/A1ex/actions/workflows/ci.yml)

**A1ex** is a Windows-first **local personal AI Agent Harness & standalone desktop companion** engineered with **Java 21 (Virtual Threads) + Spring Boot 3.5 + LangChain4j + SQLite WAL/FTS5** and a tactile warm editorial **React 19 + TypeScript + Motion** interface.

Unlike a stateless chat wrapper, A1ex runs locally on your machine, opens as a dedicated Windows desktop app (`A1ex.exe`), connects cleanly to your choice of LLM (**DeepSeek**, **Local Ollama**, **Kimi / Moonshot**, **OpenAI GPT** — supporting both API Key and custom/subscription endpoints), remembers who you are over time, understands your workspaces and documents, proactively delivers scheduled briefings, and assists with real-life daily workflows.

---

## Core Capabilities

- **Unified Codex / Antigravity / Muse Composer**: Switch **Model & Provider**, **Reasoning Effort** (`OFF / LOW / MEDIUM / HIGH`, model-capability aware), **4-Tier Run Approval Policy** (`READ_ONLY / ASK_BEFORE_RUN / AUTO_APPROVE_WORKSPACE / FULL_AUTO`), **Workspace (with inline quick-bind)**, **Persona**, **RAG Collections**, and **Plan Mode** directly inside the floating composer dock—immediately interactive from startup.
- **Model-Aware Agent Harness**: ReAct + Plan-Execute loop with real-time SSE streaming (reasoning tokens, tool invocations, approval prompts with live SSE heartbeats & atomic stop-cancel cleanup, structured error stages, and per-model adaptive context window compaction).
- **Focused 4-Provider LLM Router**: First-class tuning for **DeepSeek**, **Local Ollama** (auto-discovery + keyless briefings), **Kimi / Moonshot**, and **OpenAI GPT** / custom OpenAI-compatible relays.
- **Multi-Workspace & Tooling + MCP/CLI Bridge**: Canonical path-jailed file reading, unified-diff patching with SQLite-tracked undo snapshots & one-click restore, regex search, action-aware `ToolPolicyEngine`, SSRF-safe web fetching, `manage_schedule` (5/6-field Cron + one-shot), plus extensible **MCP (JSON-RPC 2.0)** and **CLI tool** registration.
- **Local Hybrid RAG Knowledge Base**: Ingests TXT, Markdown, PDF, DOCX, HTML, and source code locally (drag-and-drop or local path import); combines **local Chinese/English ONNX embeddings (`bge-small-zh-v1.5-q`)** with **SQLite FTS5** via **Reciprocal Rank Fusion (RRF)** and visual dual-track score breakdowns.
- **Persona Gallery (`SOUL.md` / `AGENT.md` / `USER.md`) & Long-Term Memory**: 3-layer memory (Episodic, Semantic, Procedural) plus a transparent **User Portrait (用户人物画像)** with curated Kyoto-ceramic persona editions—persisted locally in SQLite & Markdown (cloud requests send relevant context to the chosen provider; switch to local Ollama for full offline privacy).
- **Proactive Scheduler & Life Secretary**: Muse 24h proactive timeline & morning briefings, alarms/reminders with tactile kalimba chimes, radial-progress personal goal planner, chronological price-comparison watchlist with SSRF-safe auto-fetch, and human-approved AES-256-GCM SMTP email assistant.
- **Standalone Windows Desktop App (`A1ex.exe`)**: Native zero-console Windows GUI launcher with warm splash screen, System Tray guardian (keeps scheduled tasks & alarms alive), dedicated chrome-free app window, Windows Job Object lifecycle safety, and authenticated graceful shutdown.

---

## Architecture Overview

```text
A1ex/
├─ pom.xml                   # Maven multi-module aggregator (Java 21, Spring Boot 3.5, LangChain4j)
├─ a1ex-common/              # Domain records, event types, RunApprovalPolicy, ReasoningEffort, errors
├─ a1ex-storage/             # SQLite WAL + FTS5 schema migrations (V1–V7), DAOs, AES-256-GCM vault
├─ a1ex-llm/                 # LangChain4j multi-provider client, reasoning options, adaptive context
├─ a1ex-rag/                 # Document parsers (PDF/DOCX/MD/Code), BGE ONNX + FTS5 RRF retriever
├─ a1ex-memory/              # SOUL.md/AGENT.md/USER.md manager, 3-layer memory & User Portrait engine
├─ a1ex-tools/               # Tool SPI, atomic approval gate, action-aware policy, MCP/CLI/life tools
├─ a1ex-agent/               # Agent Harness loop, ScheduleTool, proactive cron scheduler & briefings
├─ a1ex-server/              # Spring Boot REST + SSE API, SPA controller, executable Fat JAR
├─ web/                      # React 19 + TypeScript + Motion + Tailwind CSS warm editorial studio
├─ desktop/                  # Native Windows desktop app launcher source (A1exLauncher.cs) & a1ex.ico
├─ scripts/                  # One-click build (build-all.ps1), desktop compiler & Windows launchers
├─ docs/                     # Architecture, API contract, roadmap, and course documentation
└─ .github/workflows/ci.yml  # Automated CI (199 JUnit 5 backend tests + 5 Vitest + Fat JAR verification)
```

---

## Quick Start (Windows)

### Prerequisites
- **JDK 21** (required to build and run A1ex)
- **Node.js 20+** (only needed when rebuilding the frontend)

### One-Click Full Build + Desktop App + Shortcut
```powershell
.\scripts\build-all.ps1 -CreateDesktopShortcut
```

### Launch A1ex
- **Recommended (Desktop App)**: Double-click **`A1ex.exe`** (or the **`A1ex`** shortcut created on your Desktop) to open A1ex in its dedicated standalone desktop window with System Tray guardian.
- **Script / CLI**: Double-click `scripts\start-a1ex.bat` or run:
```powershell
java -jar a1ex-server\target\a1ex-server-1.0.0.jar
```

---

## Verification Status
- **Backend**: 199 / 199 JUnit 5, MockMvc & real-Tomcat graceful shutdown tests passing across 8 Maven modules (`.\mvnw.cmd clean verify`)
- **Frontend**: TypeScript strict check + 5 / 5 Vitest unit tests + production Vite bundle (`npm run build`)

## Development Team & Collaboration Mode
- **Mode**: Hybrid Development Mode (混合模式)
- **Chief Architect & Frontend Lead**: `Gemini-Neon-High | 指挥官&前端`
- **Backend Tech Lead & Engineer**: `GPT-6.3-Astra-High | 后端总监`

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/API_CONTRACT.md](docs/API_CONTRACT.md), and [docs/ROADMAP.md](docs/ROADMAP.md) for full engineering details.
