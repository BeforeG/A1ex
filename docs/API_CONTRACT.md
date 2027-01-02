# A1ex REST & SSE API Contract (v1)

Base URL: `http://127.0.0.1:18789/api/v1`  
Content-Type: `application/json; charset=UTF-8` (unless `multipart/form-data` or `text/event-stream`).

## Standard Response Envelope & Errors
- Success responses return the resource DTO directly (or `{ "items": [...], "total": N }` for collections).
- Error responses always return HTTP 4xx/5xx with:
```json
{
  "code": "VALIDATION_ERROR",
  "message": "Human-readable error description",
  "details": {},
  "timestamp": "2027-01-01T14:00:00Z"
}
```

---

## 1. System & Health
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/system/health` | Returns `{ status, version, javaVersion, dataDir, dbStatus, activeProvider, uptimeSeconds, embeddingEngine, service, instanceId }` |
| `GET` | `/system/usage` | Returns `{ providerId, modelId, day, promptTokens, completionTokens, estimatedCostUsd }` per provider, model and day. `estimatedCost` is the legacy alias. |
| `GET` | `/system/audit` | Lists recent redacted entries `{ id, category, action, target, outcome, detailJson, createdAt }` (`?limit=50`, maximum 1000) |
| `POST` | `/system/export` | Exports local backup zip/json of conversations, memories, profile, plans, alarms |
| `POST` | `/system/shutdown` | Returns HTTP 202 and `{"status":"SHUTTING_DOWN"}` before graceful shutdown |

Health reports `service="a1ex"` and a random `instanceId` for this process. The default `embeddingEngine` is `bge-small-zh-v1.5-q`. Health checks do not initialize ONNX. A runtime failure switches it to `hashed`. Costs use uncached reference rates in USD. Local and unpriced models contribute zero.

Shutdown requires a loopback client and a loopback Host on the local server port. Browser requests need the exact same Origin. For a native launcher without an Origin, pass the startup `instanceId` in `X-A1ex-Instance-Id`. If `A1EX_SHUTDOWN_TOKEN` is configured, the launcher must pass that secret in `X-A1ex-Shutdown-Token` and the instance header is optional. Whenever supplied, `X-A1ex-Instance-Id` must match this process, even with a valid token. A mismatch returns HTTP 403 without starting shutdown. Health never exposes the token. Only close an instance owned by the launcher.

An authorized shutdown or Spring context close stops admission on both SSE endpoints. While the HTTP connector still accepts requests, new notification subscriptions and chat streams return HTTP 503 with JSON error code `SERVICE_UNAVAILABLE`. Existing notification streams close before active runs are cancelled. Pending approvals for those runs are marked `CANCELLED` synchronously, so subscribers should not expect a final `approval_resolved` during shutdown.

---

## 2. LLM Providers & Models
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/providers` | List all configured providers (`deepseek`, `ollama`, `kimi`, `openai`, `custom`). Secrets are ALWAYS masked (`apiKeyMasked`, `hasApiKey`). |
| `PUT` | `/providers/{id}` | Create/update provider config (`displayName`, `providerType`, `authMode`, `baseUrl`, `apiKey` [optional overwrite], `defaultModel`, `extraHeaders`, `contextWindowOverride`, `enabled`, `isDefault`). |
| `POST` | `/providers/{id}/test` | Tests connectivity & returns `{ ok, latencyMs, discoveredModels, error }` (for Ollama, fetches live `/api/tags`). |
| `GET` | `/providers/models` | Returns unified catalog of available models with `ModelProfile` metadata (`providerId`, `modelId`, `displayName`, `contextWindow`, `maxOutputTokens`, `supportsReasoning`, `supportedReasoningEfforts`, `supportsTools`, `supportsVision`, `compactionRatio`, `maxToolResultChars`). |

Offer only the values in `supportedReasoningEfforts`. An empty array means no selectable levels, including fixed-mode models. A null selection leaves the provider default in effect. For example, DeepSeek Flash offers `["OFF","LOW","HIGH"]`, o3-mini offers `["LOW","MEDIUM","HIGH"]` and fixed legacy DeepSeek aliases offer `[]`. OFF is a provider request to disable thinking.

---

## 3. Workspaces & Local File Explorer
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/workspaces` | List registered local workspaces |
| `POST` | `/workspaces` | Register workspace `{ name, rootPath, description, approvalPolicy }` |
| `PUT` | `/workspaces/{id}` | Update workspace metadata or approval policy (`ASK_BEFORE_RUN` \| `AUTO_APPROVE_WORKSPACE` \| `DENY`) |
| `DELETE` | `/workspaces/{id}` | Unregister workspace (never deletes files on disk!) |
| `GET` | `/workspaces/{id}/tree` | List directory tree (`?path=&depth=2`) within workspace jail |
| `GET` | `/workspaces/{id}/file` | Read file contents (`?path=relative/path`) |
| `PUT` | `/workspaces/{id}/file` | Save edited file (`{ path, content }`) with automatic undo snapshot. Returns `path`, `preview`, nullable `snapshotId` and its optional alias `snapshotPath`. |
| `GET` | `/workspaces/{id}/snapshots` | List newest snapshots first as `{ items: [{ id, path, createdAt, sizeBytes }], total }`. Pass `?path=relative/path` for the full history of one file. Omitting the path returns up to 100 recent entries. |
| `POST` | `/workspaces/{id}/snapshots/{snapshotId}/restore` | Restore to the recorded relative path, backing up any current file first. Returns `{ path, restoredFrom, backupSnapshotId? }`. Foreign or unknown snapshots return 404. |

---

## 4. Conversations, Streaming Chat & Approvals
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/conversations` | List conversations (`?workspaceId=&archived=false`) ordered by `updatedAt DESC` |
| `POST` | `/conversations` | Create conversation `{ title, workspaceId, providerId, modelId, personaId, ragCollectionIds, approvalPolicy, reasoningEffort }` |
| `GET` | `/conversations/{id}` | Get conversation detail including messages, context budget stats (`estimatedTokens`, `contextWindow`, `compactedCount`), and active summary |
| `PATCH` | `/conversations/{id}` | Update any creation field or `archived`. Omissions keep prior settings. Switching provider/model clears an omitted reasoning selection. |
| `DELETE` | `/conversations/{id}` | Delete conversation & messages |
| `POST` | `/conversations/{id}/compact` | Returns `{ compacted, beforeTokens, afterTokens, compactedMessages, summaryText, savedTokens }` |
| `POST` | `/conversations/{id}/messages/stream` | Send user turn `{ content, attachmentDocIds, planMode, enableTools, enableRag, clientRequestId?, approvalPolicy?, reasoningEffort? }` and stream SSE events |
| `POST` | `/runs/{runId}/cancel` | Cancel a live run and close its pending approvals before returning `{ cancelled: true }`. A missing run returns 404. |
| `GET` | `/approvals/pending` | List live requests `{ id, runId, conversationId, callId, toolName, riskLevel, summary, argumentsJson, status, note, createdAt, resolvedAt }`. Orphaned requests are cancelled. |
| `POST` | `/approvals/{approvalId}/decision` | Submit `{ approved: true\|false, rememberForSession: false, note: "" }` |

### Conversation and run controls

Both conversation properties are nullable. Explicit null on PATCH restores inheritance. A non-null turn value overrides the conversation for one run only. The stream returns the effective selection in `run_started`. A null `reasoningEffort` means the provider default. Explicit choices are `OFF`, `LOW`, `MEDIUM` and `HIGH`, subject to the model catalog.

| Run approval policy | Behavior |
| --- | --- |
| `null` | Inherit workspace policy, or `ASK_BEFORE_RUN` without a workspace |
| `READ_ONLY` | Only safe reads, including list operations on trusted local tools. Skip automatic memory and profile extraction. |
| `ASK_BEFORE_RUN` | Ask before changes unless already granted for this action and resource |
| `AUTO_APPROVE_WORKSPACE` | Automatically approve workspace file writes and patches |
| `FULL_AUTO` | Also approve low-risk local life and schedule changes. Automatic local memory extraction remains enabled. Reset to `ASK_BEFORE_RUN` on restart. |

Tool `DENY` and disabled tools always block. Workspace `DENY` restricts the run to safe reads. Commands, CLI, MCP, external calls, immediate schedule execution and deletion require individual confirmation outside read-only mode. A remembered grant applies to the conversation, workspace, tool, action and resource. It never authorizes arbitrary commands or survives restart.

### SSE Event Contract (`/conversations/{id}/messages/stream`)
The server returns the run ID in `X-Run-Id`. An optional unique `clientRequestId` (1–96 ASCII letters, digits, hyphens or underscores) becomes the run ID. Concurrent duplicates return 409. During approval waits the stream sends SSE comment heartbeats every 10 seconds by default. Ignore comment lines. Every named event uses `event: <type>` and JSON `data`.
- `run_started`: `{ runId, conversationId, modelId, estimatedInputTokens, contextWindow, approvalPolicy, reasoningEffort }`
- `thinking`: `{ runId, delta }` (reasoning trace for DeepSeek Reasoner / thinking models)
- `token`: `{ runId, delta }` (assistant response text chunk)
- `plan_update`: `{ runId, steps: [{ index, title, status }] }`
- `tool_call_start`: `{ runId, callId, toolName, argumentsJson, riskLevel }`
- `approval_required`: `{ runId, approvalId, callId, toolName, summary, argumentsJson, riskLevel }`
- `tool_call_result`: `{ runId, callId, toolName, success, outputPreview, durationMs, approvalWaitMs }`. Both live results and persisted `toolCalls` include wait time in the total `durationMs`. Older records default to zero wait.
- `rag_citations`: `{ runId, citations: [{ docId, docName, chunkIndex, score, snippet, page, section }] }`
- `memory_extracted`: `{ runId, count, items: [{ layer, content }] }`
- `context_compacted`: `{ runId, beforeTokens, afterTokens, summaryPreview }`
- `done`: `{ runId, messageId, promptTokens, completionTokens, totalTokens, latencyMs }`
- `error`: `{ runId, code, message, stage, httpStatus, retryable }`. Stage is `CONTEXT`, `LLM`, `TOOL`, `APPROVAL` or `PERSIST`. `httpStatus` is a number or null. Messages never contain provider response bodies. `CANCELLED` ends a stopped run. `STEP_LIMIT` and `TOOL_LIMIT` distinguish model turns from tool count. `TOOL_INVALID` indicates that the correction attempt failed.

---

## 5. Identity (`SOUL.md` / `AGENT.md` / `USER.md`), Personas, Memory & User Portrait
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/identity/files` | Returns `{ soulMarkdown, agentMarkdown, userMarkdown, workspaceAgentMarkdown }` (`?workspaceId=`) |
| `PUT` | `/identity/files/{kind}` | Save `soul`, `agent`, or `user` Markdown file (`?workspaceId=` for workspace `AGENT.md`) |
| `GET` | `/personas` | List built-in & custom personas |
| `POST` | `/personas` | Create custom persona |
| `PUT` | `/personas/{id}` | Update persona |
| `DELETE` | `/personas/{id}` | Delete custom persona |
| `GET` | `/memories` | List/search memories (`?layer=EPISODIC\|SEMANTIC\|PROCEDURAL&q=`) |
| `POST` | `/memories` | Manually create a memory `{ layer, content, importance, tags, pinned }` |
| `PUT` | `/memories/{id}` | Edit/pin memory |
| `DELETE` | `/memories/{id}` | Forget memory |
| `GET` | `/profile` | Get structured **User Portrait** (grouped traits + human-readable portrait summary + activity rhythm metrics) |
| `PUT` | `/profile/traits/{id}` | Verify or edit a portrait trait |
| `POST` | `/profile/traits` | Add a portrait trait manually |
| `DELETE` | `/profile/traits/{id}` | Delete a portrait trait |
| `POST` | `/profile/refresh` | Synthesize fresh `USER.md` & portrait insights from recent memories |

---

## 6. Local RAG Knowledge Base
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/rag/collections` | List knowledge collections with document & chunk counts |
| `POST` | `/rag/collections` | Create collection `{ name, description, workspaceId }` |
| `DELETE` | `/rag/collections/{id}` | Delete collection & its documents/chunks |
| `GET` | `/rag/collections/{id}/documents` | List documents in collection |
| `POST` | `/rag/collections/{id}/documents/upload` | Multipart file upload (TXT, MD, PDF, DOCX, HTML, code) -> parse, chunk, embed, index |
| `POST` | `/rag/collections/{id}/documents/import-path` | Import local file or directory path `{ path, recursive }` |
| `DELETE` | `/rag/documents/{docId}` | Remove document & chunks |
| `POST` | `/rag/search` | Direct hybrid search `{ query, collectionIds, topK }` returning RRF scores + vector/FTS breakdown |

Each `RagSearchHit` in `items` contains `{ chunkId, docId, docName, chunkIndex, content, rrfScore, vectorScore, lexicalScore, page, section }`. Hits, SSE citations and saved chat citations share two optional location fields. `page` is the nullable one-based parser page number (a physical page for PDF, a single logical page for unpaginated text). `section` is the nullable heading text. Older citations may omit both fields. `chunkIndex` remains the zero-based chunk position within the document.

---

## 7. Tools, MCP Servers & CLI Registry
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/tools` | List all registered tools (built-in, life-secretary, scheduler, MCP, CLI) with `source`, `category`, `riskLevel`, `approvalPolicy`, `parametersSchema` and `enabled` |
| `PATCH` | `/tools/{name}` | Toggle tool enabled state or default approval policy |
| `GET` | `/mcp/servers` | List configured MCP servers and their discovered tools/status |
| `POST` | `/mcp/servers` | Register MCP server `{ name, transport: "STDIO"\|"SSE", command, args, env, url, enabled }` |
| `POST` | `/mcp/servers/{id}/sync` | Connect & discover tools from MCP server |
| `DELETE` | `/mcp/servers/{id}` | Remove MCP server |
| `GET` | `/cli-tools` | List registered custom CLI tools |
| `POST` | `/cli-tools` | Register CLI tool `{ name, description, commandTemplate, riskLevel, timeoutSeconds, enabled }` |
| `DELETE` | `/cli-tools/{id}` | Remove CLI tool |

---

## 8. Proactive Scheduler & Briefings (Muse Feature)
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/schedules` | List scheduled tasks (`CRON` / `ONCE`) |
| `POST` | `/schedules` | Create scheduled task `{ name, description, scheduleType, cronExpression, runAt, prompt, providerId, modelId, workspaceId, deliverBriefing, enabled }` |
| `PUT` | `/schedules/{id}` | Update scheduled task |
| `POST` | `/schedules/{id}/run-now` | Trigger immediate execution and generate briefing |
| `DELETE` | `/schedules/{id}` | Delete scheduled task |
| `GET` | `/briefings` | List proactive briefings (`?unreadOnly=false`) |
| `PATCH` | `/briefings/{id}` | Mark read/unread or pin |
| `DELETE` | `/briefings/{id}` | Delete briefing |
| `GET` | `/events/notifications` | Global SSE channel for `briefing`, `alarm`, `approval` and `approval_resolved` |

- `approval` carries the same fields as `approval_required`. The terminal `approval_resolved` event carries `{ approvalId, runId, conversationId, status, resolvedAt }`. Status moves once from `PENDING` to `APPROVED`, `DENIED`, `EXPIRED` or `CANCELLED`. A late decision returns 404. Refresh pending approvals on reconnect.
- `manage_schedule` handles AI briefings. Use `manage_alarm` for simple reminders. The tool accepts schedule creation fields and an `action` of `list`, `create`, `update`, `toggle`, `delete` or `run_now`. The last four require `taskId`. Toggle requires an explicit boolean `enabled`. List returns `{ items, zoneId }`. Mutations return `{ taskId, nextRunAt, zoneId, task, briefing }`, with null values where inapplicable.
- REST and tool inputs accept five cron fields (implicit zero seconds) or six Spring fields. Day-of-month and weekday restrictions both apply. Use `*` for one when only the other matters. `runAt` for ONCE must include a UTC offset. Schedules return six-field cron text, nullable `nextRunAt`, `lastRunAt` and `lastStatus` (`SUCCESS`, `LOCAL_FALLBACK` or `FAILED`, also exposed as `lastRunStatus`).
- Local briefing Markdown displays alarm times in the scheduler time zone using `yyyy-MM-dd HH:mm` (for example, `2027-01-10 20:00`). Structured timestamps such as `triggerAt` remain ISO-8601 instants.

---

## 9. Life Secretary Suite (Alarms, Plans, Price Watchlist, Email)
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/life/alarms` | List alarms & reminders |
| `POST` | `/life/alarms` | Create alarm `{ title, triggerAt, repeatRule, note, soundKey }` |
| `PATCH` | `/life/alarms/{id}` | Snooze, dismiss, or toggle alarm |
| `DELETE` | `/life/alarms/{id}` | Delete alarm |
| `GET` | `/life/plans` | List personal goals & plans with `items`, fractional `progress` (0–1) and `createdAt` |
| `POST` | `/life/plans` | Create plan `{ title, category, description, targetDate, items }` |
| `PUT` | `/life/plans/{id}` | Update plan or toggle item completion |
| `DELETE` | `/life/plans/{id}` | Delete plan |
| `GET` | `/life/prices` | List tracked products with `latestPrice`, in-stock `lowestPrice`, `targetReached`, `createdAt` and newest-first `snapshots` |
| `POST` | `/life/prices` | Add tracked item `{ productName, category, targetPrice, currency, notes }` |
| `POST` | `/life/prices/{id}/snapshots` | Add/record price quote `{ sourceName, price, url, inStock }` |
| `POST` | `/life/prices/{id}/fetch` | Fetch a public HTTP(S) page using `{ url, sourceName? }`. The default source is the hostname. Returns `{ snapshot, extractedFrom }` with `json-ld`, `meta` or `text`, in that priority order. Login walls and unrecognized prices return 400 and private addresses return 403. |
| `DELETE` | `/life/prices/{id}` | Remove tracked item |
| `GET` | `/life/email/config` | Get SMTP settings (password masked) |
| `PUT` | `/life/email/config` | Save SMTP settings (password encrypted in vault) |
| `GET` | `/life/email/drafts` | List email drafts & sent log |
| `POST` | `/life/email/drafts` | Create draft `{ toAddress, subject, bodyMarkdown }` |
| `POST` | `/life/email/drafts/{id}/send` | Explicitly approve & send draft via Jakarta Mail SMTP |
