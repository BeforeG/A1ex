# A1ex — Local Personal AI Agent Harness & Desktop Companion

[![CI](https://github.com/BeforeG/A1ex/actions/workflows/ci.yml/badge.svg)](https://github.com/BeforeG/A1ex/actions/workflows/ci.yml)

**A1ex** is a Windows-first **local personal AI Agent Harness & desktop client** engineered with **Java 21 (Virtual Threads) + Spring Boot 3.5 + LangChain4j + SQLite** and a warm, restrained, Claude-inspired **React + TypeScript** interface.

Unlike a stateless chat wrapper, A1ex runs locally on your machine, connects cleanly to your choice of LLM (**DeepSeek**, **Local Ollama**, **Kimi / Moonshot**, **OpenAI GPT** — supporting both API Key and custom/subscription endpoints), remembers who you are over time, understands your workspaces and documents, proactively delivers scheduled briefings, and assists with real-life daily workflows.

---

## Core Capabilities

- **Model-Aware Agent Harness**: ReAct + Plan-Execute loop with real-time SSE streaming (reasoning tokens, tool invocations, approval prompts, plan progress) and per-model adaptive context window management & rolling compaction.
- **Focused 4-Provider LLM Router**: First-class tuning for **DeepSeek** (`deepseek-chat`, `deepseek-reasoner`), **Ollama** (local model auto-discovery), **Kimi / Moonshot**, and **OpenAI GPT** / custom OpenAI-compatible relays.
- **Multi-Workspace & Tooling + MCP/CLI Bridge**: Canonical path-jailed file reading, unified-diff patching with undo snapshots, regex search, approval-gated command execution, SSRF-safe web fetching, plus extensible **MCP (JSON-RPC 2.0)** and **CLI tool** registration.
- **Local Hybrid RAG Knowledge Base**: Ingests TXT, Markdown, PDF, DOCX, HTML, and source code locally; combines **local Chinese/English embeddings (`bge-small-zh-v1.5-q` / Ollama / TF-IDF fallback)** with **SQLite FTS5** via **Reciprocal Rank Fusion (RRF)** and transparent citations.
- **Persona (`SOUL.md` / `AGENT.md` / `USER.md`) & Long-Term Memory**: 3-layer memory (Episodic, Semantic, Procedural) plus a living **User Portrait (用户人物画像)** that learns your habits, rhythm, and preferences—fully transparent, editable, and stored locally.
- **Proactive Scheduler & Life Secretary**: Cron & one-shot scheduled tasks, autonomous briefing generation (with desktop alerts), alarms/reminders, personal goal planner, smart price-comparison watchlist, and human-approved SMTP email assistant.

---

## Architecture Overview

```text
A1ex/
├─ pom.xml                   # Maven multi-module aggregator (Java 21, Spring Boot 3.5, LangChain4j)
├─ a1ex-common/              # Domain records, event types, exception hierarchy, token estimator
├─ a1ex-storage/             # SQLite WAL + FTS5 schema migrations, DAOs, AES-256-GCM secret vault
├─ a1ex-llm/                 # LangChain4j multi-provider factory, streaming adapter, adaptive context
├─ a1ex-rag/                 # Document parsers (PDF/DOCX/MD/Code), chunker, hybrid RRF retriever
├─ a1ex-memory/              # SOUL.md/AGENT.md/USER.md manager, 3-layer memory & User Portrait engine
├─ a1ex-tools/               # Tool SPI, approval gate, workspace/web/MCP/CLI/life-secretary tools
├─ a1ex-agent/               # Agent Harness loop, event bus, proactive cron scheduler & briefings
├─ a1ex-server/              # Spring Boot REST + SSE API, static UI bundle, executable Fat JAR
├─ web/                      # React 19 + TypeScript + Vite + Tailwind CSS warm editorial UI
├─ docs/                     # Architecture, API contract, roadmap, and course documentation
└─ .github/workflows/ci.yml  # Automated CI (Maven test/verify + Frontend typecheck/build)
```

---

## Quick Start

### Prerequisites
- **JDK 21** (required to build and run the JAR)
- **Node.js 20+** (only needed when developing or rebuilding the frontend)

### Build & Run
```powershell
# Build backend, run all tests, and package executable JAR
.\mvnw.cmd verify

# Run the application (default: http://127.0.0.1:18789)
java -jar a1ex-server\target\a1ex-server-1.0.0.jar
```

For frontend hot-reload development:
```powershell
cd web
npm install
npm run dev
```

---

## Development Team & Collaboration Mode
- **Mode**: Hybrid Development Mode (混合模式)
- **Chief Architect & Frontend Lead**: `Gemini-Neon-High | 指挥官&前端`
- **Backend Tech Lead & Engineer**: `GPT-6.3-Astra-High | 后端总监`

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/API_CONTRACT.md](docs/API_CONTRACT.md), and [docs/ROADMAP.md](docs/ROADMAP.md) for full engineering details.
