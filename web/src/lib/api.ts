import type {
  Alarm,
  AuditLogEntry,
  Briefing,
  CliToolConfig,
  CompactionResult,
  Conversation,
  ConversationDetail,
  EmailConfigView,
  EmailDraft,
  FileSnapshotItem,
  FileTreeNode,
  IdentityFiles,
  ItemsResponse,
  McpServerView,
  MemoryItem,
  MemoryLayer,
  ModelProfile,
  Persona,
  Plan,
  PriceSnapshot,
  PriceWatch,
  ProviderSaveInput,
  ProviderTestReport,
  ProviderView,
  RagCollection,
  RagDocument,
  RagSearchHit,
  ReasoningEffort,
  RunApprovalPolicy,
  ScheduledTask,
  StreamEventPayload,
  SystemHealth,
  ToolApprovalRequest,
  ToolView,
  TraitCategory,
  UsageStat,
  UserProfileResponse,
  UserProfileTrait,
  Workspace,
} from '../types/api';

const BASE = '/api/v1';

export class ApiRequestError extends Error {
  status: number;
  code?: string;
  details?: Record<string, unknown>;

  constructor(message: string, status: number, code?: string, details?: Record<string, unknown>) {
    super(message);
    this.name = 'ApiRequestError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

async function parseError(res: Response): Promise<ApiRequestError> {
  let message = `HTTP ${res.status}`;
  let code: string | undefined;
  let details: Record<string, unknown> | undefined;
  try {
    const err = (await res.json()) as {
      message?: string;
      code?: string;
      details?: Record<string, unknown>;
    };
    if (err?.message) message = err.message;
    if (err?.code) code = err.code;
    if (err?.details) details = err.details;
  } catch {
    // ignore parse error
  }
  return new ApiRequestError(message, res.status, code, details);
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${BASE}${path}`, {
    ...init,
    headers: {
      ...(init?.body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
      ...(init?.headers ?? {}),
    },
  });
  if (!res.ok) {
    throw await parseError(res);
  }
  if (res.status === 204 || res.status === 202) {
    const text = await res.text();
    if (!text) return undefined as T;
    return JSON.parse(text) as T;
  }
  return (await res.json()) as T;
}

export const api = {
  // System
  health: () => request<SystemHealth>('/system/health'),
  usage: () => request<ItemsResponse<UsageStat>>('/system/usage'),
  audit: (limit = 60) => request<ItemsResponse<AuditLogEntry>>(`/system/audit?limit=${limit}`),
  exportBackup: () => request<{ path: string }>('/system/export', { method: 'POST' }),
  shutdown: (instanceId?: string) =>
    request<{ status: string }>('/system/shutdown', {
      method: 'POST',
      headers: instanceId ? { 'X-A1ex-Instance-Id': instanceId } : undefined,
    }),

  // Providers & Models
  listProviders: () => request<ItemsResponse<ProviderView>>('/providers'),
  saveProvider: (id: string, body: ProviderSaveInput) =>
    request<ProviderView>(`/providers/${encodeURIComponent(id)}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  testProvider: (id: string) =>
    request<ProviderTestReport>(`/providers/${encodeURIComponent(id)}/test`, { method: 'POST' }),
  listModels: () => request<ItemsResponse<ModelProfile>>('/providers/models'),

  // Workspaces & Files
  listWorkspaces: () => request<ItemsResponse<Workspace>>('/workspaces'),
  createWorkspace: (body: { name: string; rootPath: string; description?: string; approvalPolicy?: string }) =>
    request<Workspace>('/workspaces', { method: 'POST', body: JSON.stringify(body) }),
  updateWorkspace: (id: string, body: Partial<{ name: string; description: string; approvalPolicy: string }>) =>
    request<Workspace>(`/workspaces/${encodeURIComponent(id)}`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteWorkspace: (id: string) =>
    request<void>(`/workspaces/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  workspaceTree: (id: string, path = '', depth = 3) =>
    request<ItemsResponse<FileTreeNode>>(
      `/workspaces/${encodeURIComponent(id)}/tree?path=${encodeURIComponent(path)}&depth=${depth}`,
    ),
  readWorkspaceFile: (id: string, path: string) =>
    request<{ path: string; content: string }>(
      `/workspaces/${encodeURIComponent(id)}/file?path=${encodeURIComponent(path)}`,
    ),
  saveWorkspaceFile: (id: string, path: string, content: string) =>
    request<{ path: string; snapshotPath?: string }>(`/workspaces/${encodeURIComponent(id)}/file`, {
      method: 'PUT',
      body: JSON.stringify({ path, content }),
    }),
  listWorkspaceSnapshots: (id: string, path?: string) =>
    request<ItemsResponse<FileSnapshotItem>>(
      `/workspaces/${encodeURIComponent(id)}/snapshots${path ? `?path=${encodeURIComponent(path)}` : ''}`,
    ),
  restoreWorkspaceSnapshot: (id: string, snapshotId: string) =>
    request<{ path: string; restoredFrom: string; backupSnapshotId?: string }>(
      `/workspaces/${encodeURIComponent(id)}/snapshots/${encodeURIComponent(snapshotId)}/restore`,
      { method: 'POST' },
    ),

  // Conversations & Streaming
  listConversations: (workspaceId?: string) =>
    request<ItemsResponse<Conversation>>(
      `/conversations${workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : ''}`,
    ),
  createConversation: (body: {
    title?: string;
    workspaceId?: string | null;
    providerId?: string;
    modelId?: string;
    personaId?: string | null;
    ragCollectionIds?: string[];
    approvalPolicy?: RunApprovalPolicy | null;
    reasoningEffort?: ReasoningEffort | null;
  }) => request<Conversation>('/conversations', { method: 'POST', body: JSON.stringify(body) }),
  getConversation: (id: string) => request<ConversationDetail>(`/conversations/${encodeURIComponent(id)}`),
  patchConversation: (id: string, body: Record<string, unknown>) =>
    request<Conversation>(`/conversations/${encodeURIComponent(id)}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),
  deleteConversation: (id: string) =>
    request<void>(`/conversations/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  compactConversation: (id: string) =>
    request<CompactionResult>(`/conversations/${encodeURIComponent(id)}/compact`, { method: 'POST' }),
  cancelRun: (runId: string) =>
    request<{ cancelled: boolean }>(`/runs/${encodeURIComponent(runId)}/cancel`, { method: 'POST' }),

  async streamMessage(
    conversationId: string,
    payload: {
      content: string;
      attachmentDocIds?: string[];
      planMode?: boolean;
      enableTools?: boolean;
      enableRag?: boolean;
      approvalPolicy?: RunApprovalPolicy | null;
      reasoningEffort?: ReasoningEffort | null;
      clientRequestId?: string;
    },
    onEvent: (ev: StreamEventPayload) => void,
    signal?: AbortSignal,
    onRunId?: (runId: string) => void,
  ): Promise<void> {
    const res = await fetch(`${BASE}/conversations/${encodeURIComponent(conversationId)}/messages/stream`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
      body: JSON.stringify(payload),
      signal,
    });
    if (!res.ok) {
      throw await parseError(res);
    }
    const headerRunId = res.headers.get('X-Run-Id');
    if (headerRunId && onRunId) {
      onRunId(headerRunId);
    }
    const reader = res.body?.getReader();
    if (!reader) return;
    const decoder = new TextDecoder('utf-8');
    let buffer = '';
    let pendingCarriageReturn = false;
    let sawTerminal = false;

    const flushFrame = (frame: string) => {
      const lines = frame.split('\n');
      let eventName = 'message';
      const dataLines: string[] = [];
      for (const line of lines) {
        if (!line || line.startsWith(':')) continue; // SSE heartbeat comment or empty line
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim();
        } else if (line.startsWith('data:')) {
          const val = line.slice(5);
          dataLines.push(val.startsWith(' ') ? val.slice(1) : val);
        }
      }
      if (dataLines.length === 0) return;
      if (eventName === 'done' || eventName === 'error') {
        sawTerminal = true;
      }
      const raw = dataLines.join('\n');
      let parsed: Record<string, unknown>;
      try {
        parsed = JSON.parse(raw) as Record<string, unknown>;
      } catch {
        parsed = { raw };
      }
      // Keep onEvent outside JSON.parse's catch so consumer errors are never masked as raw payloads
      onEvent({ event: eventName, data: parsed });
    };

    const appendNormalized = (chunkText: string) => {
      let text = chunkText;
      if (pendingCarriageReturn) {
        pendingCarriageReturn = false;
        if (text.startsWith('\n')) {
          text = text.slice(1);
        }
        buffer += '\n';
      }
      if (text.endsWith('\r')) {
        pendingCarriageReturn = true;
        text = text.slice(0, -1);
      }
      buffer += text.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
    };

    while (true) {
      const { value, done } = await reader.read();
      if (done) {
        appendNormalized(decoder.decode());
        if (pendingCarriageReturn) {
          pendingCarriageReturn = false;
          buffer += '\n';
        }
        break;
      }
      appendNormalized(decoder.decode(value, { stream: true }));
      let idx = buffer.indexOf('\n\n');
      while (idx !== -1) {
        const frame = buffer.slice(0, idx);
        buffer = buffer.slice(idx + 2);
        if (frame.trim()) flushFrame(frame);
        idx = buffer.indexOf('\n\n');
      }
    }
    if (buffer.trim()) flushFrame(buffer);
    if (!sawTerminal && !signal?.aborted) {
      throw new ApiRequestError('模型流式响应在完成前提前中断，请检查服务或网络状态', 0, 'STREAM_TRUNCATED');
    }
  },

  // Approvals
  pendingApprovals: () => request<ItemsResponse<ToolApprovalRequest>>('/approvals/pending'),
  decideApproval: (approvalId: string, body: { approved: boolean; rememberForSession?: boolean; note?: string }) =>
    request<ToolApprovalRequest>(`/approvals/${encodeURIComponent(approvalId)}/decision`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  // Tools, MCP & CLI
  listTools: () => request<ItemsResponse<ToolView>>('/tools'),
  patchTool: (name: string, body: { enabled?: boolean; riskLevel?: string; approvalPolicy?: string }) =>
    request<ToolView>(`/tools/${encodeURIComponent(name)}`, { method: 'PATCH', body: JSON.stringify(body) }),
  listMcpServers: () => request<ItemsResponse<McpServerView>>('/mcp/servers'),
  createMcpServer: (body: Record<string, unknown>) =>
    request<McpServerView>('/mcp/servers', { method: 'POST', body: JSON.stringify(body) }),
  syncMcpServer: (id: string) =>
    request<McpServerView>(`/mcp/servers/${encodeURIComponent(id)}/sync`, { method: 'POST' }),
  deleteMcpServer: (id: string) =>
    request<void>(`/mcp/servers/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  listCliTools: () => request<ItemsResponse<CliToolConfig>>('/cli-tools'),
  createCliTool: (body: Record<string, unknown>) =>
    request<CliToolConfig>('/cli-tools', { method: 'POST', body: JSON.stringify(body) }),
  deleteCliTool: (id: string) =>
    request<void>(`/cli-tools/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  // Identity, Personas, Memories & Portrait
  getIdentityFiles: (workspaceId?: string) =>
    request<IdentityFiles>(
      `/identity/files${workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : ''}`,
    ),
  saveIdentityFile: (kind: 'soul' | 'agent' | 'user', content: string, workspaceId?: string) =>
    request<IdentityFiles>(
      `/identity/files/${kind}${workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : ''}`,
      { method: 'PUT', body: JSON.stringify({ content }) },
    ),
  listPersonas: () => request<ItemsResponse<Persona>>('/personas'),
  createPersona: (body: Partial<Persona>) =>
    request<Persona>('/personas', { method: 'POST', body: JSON.stringify(body) }),
  updatePersona: (id: string, body: Partial<Persona>) =>
    request<Persona>(`/personas/${encodeURIComponent(id)}`, { method: 'PUT', body: JSON.stringify(body) }),
  deletePersona: (id: string) =>
    request<void>(`/personas/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  listMemories: (layer?: MemoryLayer | '', q?: string) => {
    const params = new URLSearchParams();
    if (layer) params.set('layer', layer);
    if (q) params.set('q', q);
    const qs = params.toString();
    return request<ItemsResponse<MemoryItem>>(`/memories${qs ? `?${qs}` : ''}`);
  },
  createMemory: (body: { layer: MemoryLayer; content: string; importance?: number; tags?: string[]; pinned?: boolean }) =>
    request<MemoryItem>('/memories', { method: 'POST', body: JSON.stringify(body) }),
  updateMemory: (id: string, body: Partial<MemoryItem>) =>
    request<MemoryItem>(`/memories/${encodeURIComponent(id)}`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteMemory: (id: string) =>
    request<void>(`/memories/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  getProfile: () => request<UserProfileResponse>('/profile'),
  createProfileTrait: (body: { category: TraitCategory; traitKey: string; traitValue: string; userVerified?: boolean }) =>
    request<UserProfileTrait>('/profile/traits', { method: 'POST', body: JSON.stringify(body) }),
  updateProfileTrait: (id: string, body: Partial<UserProfileTrait>) =>
    request<UserProfileTrait>(`/profile/traits/${encodeURIComponent(id)}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  deleteProfileTrait: (id: string) =>
    request<void>(`/profile/traits/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  refreshProfile: () => request<UserProfileResponse>('/profile/refresh', { method: 'POST' }),

  // Local RAG
  listRagCollections: () => request<ItemsResponse<RagCollection>>('/rag/collections'),
  createRagCollection: (body: { name: string; description?: string; workspaceId?: string | null }) =>
    request<RagCollection>('/rag/collections', { method: 'POST', body: JSON.stringify(body) }),
  deleteRagCollection: (id: string) =>
    request<void>(`/rag/collections/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  listRagDocuments: (collectionId: string) =>
    request<ItemsResponse<RagDocument>>(`/rag/collections/${encodeURIComponent(collectionId)}/documents`),
  uploadRagDocument: (collectionId: string, file: File) => {
    const fd = new FormData();
    fd.append('file', file);
    return request<RagDocument>(`/rag/collections/${encodeURIComponent(collectionId)}/documents/upload`, {
      method: 'POST',
      body: fd,
    });
  },
  importRagPath: (collectionId: string, body: { path: string; recursive: boolean }) =>
    request<ItemsResponse<RagDocument>>(`/rag/collections/${encodeURIComponent(collectionId)}/documents/import-path`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  deleteRagDocument: (docId: string) =>
    request<void>(`/rag/documents/${encodeURIComponent(docId)}`, { method: 'DELETE' }),
  searchRag: (body: { query: string; collectionIds?: string[]; topK?: number }) =>
    request<ItemsResponse<RagSearchHit>>('/rag/search', { method: 'POST', body: JSON.stringify(body) }),

  // Scheduler & Briefings
  listSchedules: () => request<ItemsResponse<ScheduledTask>>('/schedules'),
  createSchedule: (body: Record<string, unknown>) =>
    request<ScheduledTask>('/schedules', { method: 'POST', body: JSON.stringify(body) }),
  updateSchedule: (id: string, body: Record<string, unknown>) =>
    request<ScheduledTask>(`/schedules/${encodeURIComponent(id)}`, { method: 'PUT', body: JSON.stringify(body) }),
  runScheduleNow: (id: string) =>
    request<Briefing>(`/schedules/${encodeURIComponent(id)}/run-now`, { method: 'POST' }),
  deleteSchedule: (id: string) =>
    request<void>(`/schedules/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  listBriefings: (unreadOnly = false) =>
    request<ItemsResponse<Briefing>>(`/briefings?unreadOnly=${unreadOnly}`),
  patchBriefing: (id: string, body: { unread?: boolean; pinned?: boolean }) =>
    request<Briefing>(`/briefings/${encodeURIComponent(id)}`, { method: 'PATCH', body: JSON.stringify(body) }),
  deleteBriefing: (id: string) =>
    request<void>(`/briefings/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  // Life Secretary
  listAlarms: () => request<ItemsResponse<Alarm>>('/life/alarms'),
  createAlarm: (body: { title: string; triggerAt: string; repeatRule?: string; note?: string; soundKey?: string }) =>
    request<Alarm>('/life/alarms', { method: 'POST', body: JSON.stringify(body) }),
  patchAlarm: (id: string, body: Record<string, unknown>) =>
    request<Alarm>(`/life/alarms/${encodeURIComponent(id)}`, { method: 'PATCH', body: JSON.stringify(body) }),
  deleteAlarm: (id: string) => request<void>(`/life/alarms/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  listPlans: () => request<ItemsResponse<Plan>>('/life/plans'),
  createPlan: (body: Record<string, unknown>) =>
    request<Plan>('/life/plans', { method: 'POST', body: JSON.stringify(body) }),
  updatePlan: (id: string, body: Record<string, unknown>) =>
    request<Plan>(`/life/plans/${encodeURIComponent(id)}`, { method: 'PUT', body: JSON.stringify(body) }),
  deletePlan: (id: string) => request<void>(`/life/plans/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  listPriceWatches: () => request<ItemsResponse<PriceWatch>>('/life/prices'),
  createPriceWatch: (body: { productName: string; category?: string; targetPrice: number; currency?: string; notes?: string }) =>
    request<PriceWatch>('/life/prices', { method: 'POST', body: JSON.stringify(body) }),
  addPriceSnapshot: (watchId: string, body: { sourceName: string; price: number; url?: string; inStock?: boolean }) =>
    request<PriceSnapshot>(`/life/prices/${encodeURIComponent(watchId)}/snapshots`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  fetchPriceQuote: (watchId: string, body: { url: string; sourceName?: string }) =>
    request<{ snapshot: PriceSnapshot; extractedFrom?: string }>(
      `/life/prices/${encodeURIComponent(watchId)}/fetch`,
      { method: 'POST', body: JSON.stringify(body) },
    ),
  deletePriceWatch: (id: string) => request<void>(`/life/prices/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  getEmailConfig: () => request<EmailConfigView>('/life/email/config'),
  saveEmailConfig: (body: Record<string, unknown>) =>
    request<EmailConfigView>('/life/email/config', { method: 'PUT', body: JSON.stringify(body) }),
  listEmailDrafts: () => request<ItemsResponse<EmailDraft>>('/life/email/drafts'),
  createEmailDraft: (body: { toAddress: string; subject: string; bodyMarkdown: string }) =>
    request<EmailDraft>('/life/email/drafts', { method: 'POST', body: JSON.stringify(body) }),
  sendEmailDraft: (id: string) =>
    request<EmailDraft>(`/life/email/drafts/${encodeURIComponent(id)}/send`, { method: 'POST' }),
};
