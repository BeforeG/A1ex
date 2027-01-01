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
| `GET` | `/system/health` | Returns `{ status, version, javaVersion, dataDir, dbStatus, activeProvider, uptimeSeconds }` |
| `GET` | `/system/usage` | Returns aggregated token usage & cost stats by provider/model/day |
| `GET` | `/system/audit` | Lists recent tool/security audit log entries (`?limit=50`) |
| `POST` | `/system/export` | Exports local backup zip/json of conversations, memories, profile, plans, alarms |
| `POST` | `/system/shutdown` | Gracefully stops scheduler, checkpoints SQLite, and shuts down application |

---

## 2. LLM Providers & Models
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/providers` | List all configured providers (`deepseek`, `ollama`, `kimi`, `openai`, `custom`). Secrets are ALWAYS masked (`apiKeyMasked`, `hasApiKey`). |
| `PUT` | `/providers/{id}` | Create/update provider config (`displayName`, `providerType`, `authMode`, `baseUrl`, `apiKey` [optional overwrite], `defaultModel`, `extraHeaders`, `contextWindowOverride`, `enabled`, `isDefault`). |
| `POST` | `/providers/{id}/test` | Tests connectivity & returns `{ ok, latencyMs, discoveredModels, error }` (for Ollama, fetches live `/api/tags`). |
| `GET` | `/providers/models` | Returns unified catalog of available models with `ModelProfile` metadata (`contextWindow`, `supportsReasoning`, `supportsTools`, `compactionRatio`). |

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
| `PUT` | `/workspaces/{id}/file` | Save edited file (`{ path, content }`) with automatic undo snapshot |

---

## 4. Conversations, Streaming Chat & Approvals
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/conversations` | List conversations (`?workspaceId=&archived=false`) ordered by `updatedAt DESC` |
| `POST` | `/conversations` | Create conversation `{ title, workspaceId, providerId, modelId, personaId, ragCollectionIds }` |
| `GET` | `/conversations/{id}` | Get conversation detail including messages, context budget stats (`estimatedTokens`, `contextWindow`, `compactedCount`), and active summary |
| `PATCH` | `/conversations/{id}` | Rename, switch model/persona/workspace/RAG collections, or archive |
| `DELETE` | `/conversations/{id}` | Delete conversation & messages |
| `POST` | `/conversations/{id}/compact` | Manually trigger context compaction and return updated summary & token savings |
| `POST` | `/conversations/{id}/messages/stream` | Send user turn `{ content, attachmentDocIds, planMode, enableTools, enableRag }` and stream SSE events |
| `POST` | `/runs/{runId}/cancel` | Cancel an in-progress streaming agent run |
| `GET` | `/approvals/pending` | List currently pending tool approval requests |
| `POST` | `/approvals/{approvalId}/decision` | Submit `{ approved: true\|false, rememberForSession: false, note: "" }` |

### SSE Event Contract (`/conversations/{id}/messages/stream`)
Every SSE event uses `event: <type>` and JSON `data`:
- `run_started`: `{ runId, conversationId, modelId, estimatedInputTokens, contextWindow }`
- `thinking`: `{ runId, delta }` (reasoning trace for DeepSeek Reasoner / thinking models)
- `token`: `{ runId, delta }` (assistant response text chunk)
- `plan_update`: `{ runId, steps: [{ index, title, status }] }`
- `tool_call_start`: `{ runId, callId, toolName, argumentsJson, riskLevel }`
- `approval_required`: `{ runId, approvalId, callId, toolName, summary, argumentsJson, riskLevel }`
- `tool_call_result`: `{ runId, callId, toolName, success, outputPreview, durationMs }`
- `rag_citations`: `{ runId, citations: [{ docId, docName, chunkIndex, score, snippet }] }`
- `memory_extracted`: `{ runId, count, items: [{ layer, content }] }`
- `context_compacted`: `{ runId, beforeTokens, afterTokens, summaryPreview }`
- `done`: `{ runId, messageId, promptTokens, completionTokens, totalTokens, latencyMs }`
- `error`: `{ runId, code, message }`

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

---

## 7. Tools, MCP Servers & CLI Registry
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/tools` | List all registered tools (built-in, life-secretary, MCP, CLI) with risk level & enabled toggle |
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
| `GET` | `/events/notifications` | Global SSE channel pushing real-time briefing deliveries, alarm triggers, and approval alerts |

---

## 9. Life Secretary Suite (Alarms, Plans, Price Watchlist, Email)
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/life/alarms` | List alarms & reminders |
| `POST` | `/life/alarms` | Create alarm `{ title, triggerAt, repeatRule, note, soundKey }` |
| `PATCH` | `/life/alarms/{id}` | Snooze, dismiss, or toggle alarm |
| `DELETE` | `/life/alarms/{id}` | Delete alarm |
| `GET` | `/life/plans` | List personal goals & plans with items |
| `POST` | `/life/plans` | Create plan `{ title, category, description, targetDate, items }` |
| `PUT` | `/life/plans/{id}` | Update plan or toggle item completion |
| `DELETE` | `/life/plans/{id}` | Delete plan |
| `GET` | `/life/prices` | List tracked products with current lowest price & snapshot history |
| `POST` | `/life/prices` | Add tracked item `{ productName, category, targetPrice, currency, notes }` |
| `POST` | `/life/prices/{id}/snapshots` | Add/record price quote `{ sourceName, price, url, inStock }` (or auto-fetch via tool) |
| `DELETE` | `/life/prices/{id}` | Remove tracked item |
| `GET` | `/life/email/config` | Get SMTP settings (password masked) |
| `PUT` | `/life/email/config` | Save SMTP settings (password encrypted in vault) |
| `GET` | `/life/email/drafts` | List email drafts & sent log |
| `POST` | `/life/email/drafts` | Create draft `{ toAddress, subject, bodyMarkdown }` |
| `POST` | `/life/email/drafts/{id}/send` | Explicitly approve & send draft via Jakarta Mail SMTP |
