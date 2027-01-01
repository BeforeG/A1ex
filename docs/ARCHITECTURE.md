# A1ex System Architecture

## 1. Design Goals
A1ex is a local-first Windows desktop personal AI Agent Harness built around six engineering pillars:
1. **Local Sovereignty & Privacy**: All conversations, documents, memories, user portrait data, schedules, and encrypted credentials remain on the user's computer (`%USERPROFILE%\.a1ex` by default, configurable via `a1ex.data-dir`). Only explicit LLM requests to cloud providers leave the machine.
2. **True Agent Harness (Not a Wrapper)**: Decoupled model adapters, model-aware context window budgeting & rolling compaction, ReAct + Plan-Execute loop, human-in-the-loop tool approval gates, and extensible MCP/CLI tooling.
3. **Focused Excellence Over Bloat**: Deeply tuned adapters for **DeepSeek**, **Local Ollama**, **Kimi (Moonshot)**, and **OpenAI GPT** (plus custom OpenAI-compatible subscription/proxy endpoints), rather than 30 half-broken presets.
4. **Muse-Style Personalization & Proactivity**: Editable `SOUL.md` / `AGENT.md` / `USER.md`, 3-layer long-term memory, structured **User Portrait**, cron-driven autonomous briefings, and practical daily secretary tools (alarms, plans, price watchlist, approval-gated email).
5. **Clean Multi-Module Java 21 Architecture**: Idiomatic Java 21 (Virtual Threads, Records, Sealed Interfaces) + Spring Boot 3.5 + LangChain4j 1.24.1 + SQLite WAL/FTS5.
6. **Single-JAR Portable Deployment**: Builds cleanly in IntelliJ IDEA and packages the compiled React frontend into `a1ex-server` so `java -jar a1ex-server-1.0.0.jar` launches the complete desktop app on any machine with JDK 21.

---

## 2. Module Dependency Graph

```text
                       ┌───────────────────┐
                       │    a1ex-server    │  Spring Boot 3.5 REST + SSE + Static UI + Fat JAR
                       └─────────┬─────────┘
                                 │
                       ┌─────────▼─────────┐
                       │    a1ex-agent     │  ReAct/Plan Loop, Event Bus, Cron Scheduler, Briefings
                       └────┬────┬────┬────┘
              ┌─────────────┘    │    └──────────────┐
              ▼                  ▼                   ▼
     ┌────────────────┐ ┌────────────────┐  ┌────────────────┐
     │   a1ex-tools   │ │  a1ex-memory   │  │    a1ex-rag    │
     │ Workspace/Web/ │ │ SOUL/AGENT/USER│  │ Parsers/Chunker│
     │ MCP/CLI/Life   │ │ Memory/Portrait│  │ Hybrid RRF     │
     └───────┬────────┘ └───────┬────────┘  └───────┬────────┘
             │                  │                   │
             └───────────┬──────┴──────┬────────────┘
                         ▼             ▼
                ┌────────────────┐ ┌────────────────┐
                │    a1ex-llm    │ │  a1ex-storage  │
                │ LangChain4j    │ │ SQLite WAL/FTS │
                │ Router/Context │ │ AES-256 Vault  │
                └───────┬────────┘ └───────┬────────┘
                        └─────────┬────────┘
                                  ▼
                       ┌───────────────────┐
                       │    a1ex-common    │  Records, Sealed Events, Exceptions, Token Estimator
                       └───────────────────┘
```

---

## 3. Data Storage Design (SQLite WAL + FTS5 + Local Markdown Files)

### Why SQLite + Markdown?
- **Zero-install desktop database**: Single portable file (`<data-dir>/a1ex.db`) with `PRAGMA journal_mode=WAL`, `PRAGMA foreign_keys=ON`, and `PRAGMA busy_timeout=5000`.
- **SQLite FTS5**: Built-in inverted index for fast BM25 keyword retrieval (supports CJK tokenization via bigram/unicode61 preprocessing) paired with vector cosine similarity for **Hybrid RRF RAG**.
- **Human-readable Identity Files**: `<data-dir>/identity/SOUL.md`, `AGENT.md`, and `USER.md` live as real Markdown files (synced with workspace overrides `<workspace>/AGENT.md`) so power users can inspect or edit them in any editor as well as inside A1ex.
- **Encrypted Secret Vault**: `<data-dir>/vault.enc` encrypts API keys and SMTP credentials with AES-256-GCM using a locally persisted machine-bound keyfile (`<data-dir>/.vault.key` with restricted file permissions).

### Core Schema Tables (`V1__init.sql` .. `V3__life_and_mcp.sql`)
1. `provider_configs`: Provider presets (`deepseek`, `ollama`, `kimi`, `openai`, `custom`), auth mode (`API_KEY` | `SUBSCRIPTION_PROXY` | `LOCAL_NONE`), base URL, active model, custom headers JSON, context override, enabled flag.
2. `workspaces`: Registered local directories (`id`, `name`, `root_path`, `description`, `default_approval_policy`, `last_opened_at`).
3. `conversations` & `messages`: Multi-turn sessions linked to optional `workspace_id`, `provider_id`, `model_id`, `persona_id`, rolling `summary_text`, `summary_up_to_msg_id`, token counters, thinking trace, tool calls JSON, RAG citations JSON.
4. `rag_collections`, `rag_documents`, `rag_chunks`, `rag_chunks_fts`: Knowledge collections, ingested files with SHA-256 dedup hash, semantic chunks with float32 BLOB embeddings, and FTS5 mirror table.
5. `memories`: 3-layer memory (`EPISODIC`, `SEMANTIC`, `PROCEDURAL`), importance score (`1..5`), confidence, pinned flag, source conversation ID, embedding BLOB, access count, last accessed timestamp.
6. `user_profile_traits`: Structured User Portrait (`category`: `IDENTITY` | `HABIT` | `INTEREST` | `WORK_STYLE` | `GOAL` | `PREFERENCE`, `trait_key`, `trait_value`, `confidence`, `evidence_count`, `user_verified`, `updated_at`).
7. `personas`: Built-in and custom personas (`name`, `tagline`, `avatar_key`, `soul_markdown`, `agent_markdown`, `temperature`, `is_default`).
8. `tool_approvals` & `audit_logs`: Pending/resolved tool execution approval records and structured audit trail (with secret redaction).
9. `mcp_servers` & `cli_tools`: Registered external MCP servers (`STDIO` | `SSE`) and custom CLI command definitions.
10. `scheduled_tasks` & `briefings`: Cron / one-shot tasks (`CRON` | `ONCE`), prompt/action payload, next run time, last run status, and generated proactive briefing cards (`unread`, `pinned`, `category`, `content_markdown`).
11. `alarms`: Personal reminders/alarms (`title`, `trigger_at`, `repeat_rule`, `status`, `sound_key`).
12. `plans` & `plan_items`: Personal goals/plans with hierarchical milestones, due dates, priority, completion percentage.
13. `price_watches` & `price_snapshots`: Tracked products, target price, currency, vendor/URL entries, historical price snapshots, lowest-price analytics.
14. `email_configs` & `email_drafts`: SMTP configuration (password in encrypted vault) and local draft/sent history with mandatory approval status.
15. `usage_stats`: Per-provider/model daily prompt/completion token counts and estimated cost tracking.

---

## 4. Model-Aware Adaptive Context Window Engine (`a1ex-llm`)

Each model registers a `ModelProfile`:
- **DeepSeek** (`deepseek-chat`: 64k ctx, tool-calling=true; `deepseek-reasoner`: 64k ctx, native `<think>`/reasoning_content stream)
- **Ollama** (dynamic discovery via `GET /api/tags` + `/api/show`, default 32k ctx, local zero-cost)
- **Kimi / Moonshot** (`moonshot-v1-128k` / `kimi-k2`: 128k ctx, strong Chinese long-doc synthesis)
- **OpenAI GPT** (`gpt-4o` / `gpt-4.1`: 128k ctx, strict JSON tool schema support)

### Prompt Assembly & Compaction Algorithm
1. **Budget Allocation**:
   - `B_total = modelProfile.contextWindow()`
   - `B_reserve = modelProfile.maxOutputTokens()`
   - `B_soft = (int)((B_total - B_reserve) * modelProfile.compactionRatio())` (default `0.72`)
2. **Layered Assembly**:
   - **Layer 1 (Pinned System Context)**: `SOUL.md` + `AGENT.md` (global + active workspace override) + User Portrait Digest + Recalled Top-K Memories + Active Workspace Tree Summary.
   - **Layer 2 (Retrieved Knowledge)**: Top-K RRF RAG chunks (if collection attached or auto-RAG enabled) with source citation IDs.
   - **Layer 3 (Episodic Summary)**: Rolling compressed summary of older turns (`summary_text`).
   - **Layer 4 (Active Sliding Window)**: Recent messages after `summary_up_to_msg_id`, with oversized tool results head+tail trimmed (`maxToolResultChars` tuned per model).
3. **Automatic Rolling Compaction**:
   - Whenever estimated tokens exceed `B_soft`, the oldest 50% of active-window turns are summarized asynchronously (or inline before dispatch) via the active LLM (with deterministic extractive fallback if offline/error), updating `summary_text` and `summary_up_to_msg_id` atomically in SQLite.

---

## 5. Agent Harness Loop & Approval Gate (`a1ex-agent` + `a1ex-tools`)

1. User sends a message (`POST /api/conversations/{id}/messages/stream`, returning `text/event-stream`).
2. Virtual thread (`Executors.newVirtualThreadPerTaskExecutor()`) executes `AgentHarnessService.runTurn(...)`:
   - Emits `run_started`.
   - Builds adaptive context + resolves active tools (Built-in + Life Secretary + enabled MCP tools + enabled CLI tools).
   - Enters bounded ReAct loop (`maxSteps = 12`, cancellable via `POST /api/runs/{runId}/cancel`):
     - Streams `thinking` and `token` deltas via LangChain4j `StreamingChatModel`.
     - If model requests tool call(s):
       - Checks `ToolPolicyEngine`:
         - `READ_ONLY` tools -> execute immediately.
         - `MUTATING` / `EXTERNAL` / `COMMAND` tools -> check workspace approval policy; if `ASK_BEFORE_RUN`, persist `tool_approvals` row, emit SSE `approval_required`, and suspend Virtual Thread on a `CompletableFuture<ApprovalDecision>` (with configurable timeout, default 120s).
         - Frontend displays an inline warm confirmation card; user clicks **Approve** or **Deny** (`POST /api/approvals/{approvalId}/decision`), immediately completing the future and resuming the Agent loop!
       - Tool result is recorded, emitted via `tool_call_result`, and fed back into the next iteration.
   - Persists assistant message, citations, tool trace, and usage stats.
   - Triggers non-blocking background `MemoryAndPortraitExtractor` (on Virtual Thread) to propose/extract durable facts & user profile traits, emitting `memory_extracted` if new insights are captured.
   - Emits `done`.

---

## 6. Local Hybrid RAG Pipeline (`a1ex-rag`)

1. **Parsers**:
   - `.txt`, `.md`, `.java`, `.ts`, `.tsx`, `.py`, `.json`, `.yml`, `.xml`, `.css`, `.html`: UTF-8 text/code reader (JSoup for HTML stripping).
   - `.pdf`: Apache PDFBox text extraction with page markers.
   - `.docx`: Apache POI XWPF paragraph + table extractor.
2. **Semantic Chunker**:
   - Respects Markdown headings, code fences, and paragraph boundaries; default 650 chars with 100-char overlap.
3. **Dual Index & RRF Fusion**:
   - **Vector Path**: Pluggable `EmbeddingProvider`:
     1. Local ONNX `bge-small-zh-v1.5-q` (via `langchain4j-embeddings-bge-small-zh-v15-q`, 512-dim quantized Chinese/English embeddings — 100% local & offline!)
     2. Local Ollama Embedding endpoint (optional toggle)
     3. Pure-Java hashed N-gram TF-IDF cosine vector fallback (guaranteed zero-failure fallback in constrained environments/tests)
   - **Lexical Path**: SQLite FTS5 BM25 search with CJK bigram tokenization so Chinese queries match accurately.
   - **Fusion**: `score(d) = 1/(k + rank_vec(d)) + 1/(k + rank_fts(d))` (`k = 60`), returning ranked chunks with file path, page/section, and snippet.

---

## 7. Security & Exception Resilience
- **Local Binding Default**: Binds `127.0.0.1:18789` by default so it is safe on Windows desktops.
- **Workspace Path Jail**: Every file tool validates `canonicalTarget.startsWith(canonicalWorkspaceRoot)`.
- **Patch Undo Snapshots**: Before `write_file` or `patch_file` mutates a file, a timestamped backup snapshot is stored in `<data-dir>/snapshots/` so mistakes can always be reverted.
- **SSRF Guard**: Web fetcher resolves hostnames and rejects loopback, link-local, multicast, and private RFC1918/ULA addresses.
- **Graceful Shutdown**: `POST /api/system/shutdown` cleanly stops the scheduler, closes SQLite WAL checkpoints, and exits cleanly.
