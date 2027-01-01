import React, { useEffect, useMemo, useRef, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import {
  AlertTriangle,
  ArrowUp,
  BookOpen,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Cpu,
  FolderCode,
  ListChecks,
  Pencil,
  Settings,
  ShieldAlert,
  Sparkles,
  Square,
  Terminal,
  Wrench,
  X,
} from 'lucide-react';
import type {
  ChatMessage,
  ConversationDetail,
  ModelProfile,
  Persona,
  PlanStep,
  ProviderView,
  RagCitation,
  RagCollection,
  ToolApprovalRequest,
  ToolCallRecord,
  Workspace,
} from '../types/api';
import { api } from '../lib/api';
import { soundEngine } from '../lib/sound';
import { AmbientOrb } from '../components/AmbientOrb';
import { ContextGauge } from '../components/ContextGauge';

interface ChatViewProps {
  detail: ConversationDetail | null;
  providers: ProviderView[];
  models: ModelProfile[];
  workspaces: Workspace[];
  personas: Persona[];
  ragCollections: RagCollection[];
  pendingApprovals: ToolApprovalRequest[];
  streaming: boolean;
  onStreamingChange: (v: boolean) => void;
  onReloadConversation: (id: string) => Promise<void>;
  onEnsureConversation: (firstPrompt: string) => Promise<ConversationDetail | null>;
  onPatchConversation: (patch: Record<string, unknown>) => Promise<void>;
  onOpenSettings: () => void;
  onRefreshApprovals: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

interface LiveTurnState {
  runId: string | null;
  userContent: string;
  thinking: string;
  content: string;
  tools: Array<ToolCallRecord & { pending?: boolean; riskLevel?: string }>;
  approvals: Array<{
    approvalId: string;
    callId: string;
    toolName: string;
    summary: string;
    argumentsJson: string;
    riskLevel: string;
    resolved?: 'APPROVED' | 'DENIED';
  }>;
  planSteps: PlanStep[];
  citations: RagCitation[];
  extractedMemories: Array<{ layer: string; content: string }>;
}

const STARTER_PROMPTS = [
  {
    title: '审阅并重构本地项目',
    prompt: '请帮我浏览当前工作区的目录结构，总结架构并指出可以优先优化的模块。',
    tag: '工作区与代码',
  },
  {
    title: '定制每日晨报与提醒',
    prompt: '请结合我的日常习惯，帮我规划一份每日早间简报和本周学习/工作计划。',
    tag: 'Muse 主动秘书',
  },
  {
    title: '检索私有知识库并带引用回答',
    prompt: '请基于本地知识库中的文档，整理核心要点并列出出处引用。',
    tag: '本地混合 RAG',
  },
  {
    title: '心愿商品比价与追踪',
    prompt: '帮我建立一份想买设备的比价清单，记录不同渠道的价格并计算最优入手时机。',
    tag: '生活助手',
  },
];

export const ChatView: React.FC<ChatViewProps> = ({
  detail,
  providers,
  models,
  workspaces,
  personas,
  ragCollections,
  pendingApprovals,
  streaming,
  onStreamingChange,
  onReloadConversation,
  onEnsureConversation,
  onPatchConversation,
  onOpenSettings,
  onRefreshApprovals,
  onToast,
}) => {
  const [input, setInput] = useState('');
  const [planMode, setPlanMode] = useState(false);
  const [enableTools, setEnableTools] = useState(true);
  const [enableRag, setEnableRag] = useState(true);
  const [compacting, setCompacting] = useState(false);
  const [live, setLive] = useState<LiveTurnState | null>(null);
  const [expandedThinking, setExpandedThinking] = useState<Record<string, boolean>>({});
  const [editingTitle, setEditingTitle] = useState(false);
  const [titleDraft, setTitleDraft] = useState('');
  const [ragPickerOpen, setRagPickerOpen] = useState(false);
  const abortRef = useRef<AbortController | null>(null);
  const scrollEndRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    scrollEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [detail?.messages.length, live?.content, live?.thinking, live?.tools.length, live?.approvals.length]);

  const activeProviderModels = useMemo(() => {
    if (!detail) return models;
    const filtered = models.filter((m) => m.providerId === detail.providerId);
    return filtered.length > 0 ? filtered : models;
  }, [detail, models]);

  const activePersona = useMemo(
    () => personas.find((p) => p.id === detail?.personaId) ?? personas.find((p) => p.isDefault),
    [personas, detail?.personaId],
  );

  const hasConfiguredCloudOrLocal = useMemo(
    () => providers.some((p) => p.enabled && (p.hasApiKey || p.authMode === 'LOCAL_NONE')),
    [providers],
  );

  const submitRename = async () => {
    setEditingTitle(false);
    const trimmed = titleDraft.trim();
    if (!detail || !trimmed || trimmed === detail.title) return;
    await onPatchConversation({ title: trimmed });
  };

  const toggleRagCollection = async (colId: string) => {
    if (!detail) return;
    const current = detail.ragCollectionIds ?? [];
    const next = current.includes(colId) ? current.filter((x) => x !== colId) : [...current, colId];
    await onPatchConversation({ ragCollectionIds: next });
  };

  const handleCompact = async () => {
    if (!detail || compacting) return;
    setCompacting(true);
    try {
      const res = await api.compactConversation(detail.id);
      onToast(`上下文已压缩：${res.beforeTokens} → ${res.afterTokens} tokens`, 'success');
      await onReloadConversation(detail.id);
    } catch (e) {
      onToast((e as Error).message, 'error');
    } finally {
      setCompacting(false);
    }
  };

  const handleCancel = async () => {
    if (live?.runId) {
      try {
        await api.cancelRun(live.runId);
      } catch {
        // ignore
      }
    }
    abortRef.current?.abort();
  };

  const handleApproval = async (approvalId: string, approved: boolean, rememberForSession = false) => {
    try {
      await api.decideApproval(approvalId, { approved, rememberForSession });
      setLive((prev) =>
        prev
          ? {
              ...prev,
              approvals: prev.approvals.map((a) =>
                a.approvalId === approvalId ? { ...a, resolved: approved ? 'APPROVED' : 'DENIED' } : a,
              ),
            }
          : prev,
      );
      soundEngine.playSoftTick();
      await onRefreshApprovals();
    } catch (e) {
      onToast((e as Error).message, 'error');
    }
  };

  const sendMessage = async (textOverride?: string) => {
    const content = (textOverride ?? input).trim();
    if (!content || streaming) return;

    let targetDetail = detail;
    if (!targetDetail) {
      targetDetail = await onEnsureConversation(content);
      if (!targetDetail) return;
    }

    setInput('');
    onStreamingChange(true);
    const controller = new AbortController();
    abortRef.current = controller;

    setLive({
      runId: null,
      userContent: content,
      thinking: '',
      content: '',
      tools: [],
      approvals: [],
      planSteps: [],
      citations: [],
      extractedMemories: [],
    });

    try {
      await api.streamMessage(
        targetDetail.id,
        { content, planMode, enableTools, enableRag },
        ({ event, data }) => {
          setLive((prev) => {
            if (!prev) return prev;
            switch (event) {
              case 'run_started':
                return { ...prev, runId: String(data.runId ?? '') };
              case 'thinking':
                return { ...prev, thinking: prev.thinking + String(data.delta ?? '') };
              case 'token':
                return { ...prev, content: prev.content + String(data.delta ?? '') };
              case 'plan_update':
                return { ...prev, planSteps: (data.steps as PlanStep[]) ?? [] };
              case 'tool_call_start':
                return {
                  ...prev,
                  tools: [
                    ...prev.tools,
                    {
                      callId: String(data.callId ?? ''),
                      toolName: String(data.toolName ?? ''),
                      argumentsJson: String(data.argumentsJson ?? '{}'),
                      riskLevel: String(data.riskLevel ?? 'READ_ONLY'),
                      success: true,
                      outputPreview: '',
                      durationMs: 0,
                      pending: true,
                    },
                  ],
                };
              case 'approval_required':
                soundEngine.playApprovalChime();
                void onRefreshApprovals();
                return {
                  ...prev,
                  approvals: [
                    ...prev.approvals,
                    {
                      approvalId: String(data.approvalId ?? ''),
                      callId: String(data.callId ?? ''),
                      toolName: String(data.toolName ?? ''),
                      summary: String(data.summary ?? ''),
                      argumentsJson: String(data.argumentsJson ?? '{}'),
                      riskLevel: String(data.riskLevel ?? 'MUTATING'),
                    },
                  ],
                };
              case 'tool_call_result':
                return {
                  ...prev,
                  tools: prev.tools.map((t) =>
                    t.callId === String(data.callId ?? '')
                      ? {
                          ...t,
                          pending: false,
                          success: Boolean(data.success),
                          outputPreview: String(data.outputPreview ?? ''),
                          durationMs: Number(data.durationMs ?? 0),
                        }
                      : t,
                  ),
                };
              case 'rag_citations':
                return { ...prev, citations: (data.citations as RagCitation[]) ?? [] };
              case 'memory_extracted':
                return {
                  ...prev,
                  extractedMemories: (data.items as Array<{ layer: string; content: string }>) ?? [],
                };
              case 'context_compacted':
                onToast(
                  `已自动压缩上下文：${data.beforeTokens} → ${data.afterTokens} tokens`,
                  'info',
                );
                return prev;
              case 'error':
                onToast(String(data.message ?? '模型执行发生错误'), 'error');
                return prev;
              default:
                return prev;
            }
          });
        },
        controller.signal,
      );
      await onReloadConversation(targetDetail.id);
      await onRefreshApprovals();
    } catch (e) {
      if ((e as Error).name !== 'AbortError') {
        onToast((e as Error).message, 'error');
      }
      await onReloadConversation(targetDetail.id);
    } finally {
      setLive(null);
      abortRef.current = null;
      onStreamingChange(false);
    }
  };

  const renderMessage = (msg: ChatMessage) => {
    const isUser = msg.role === 'USER';
    const isThinkingOpen = Boolean(expandedThinking[msg.id]);

    if (isUser) {
      return (
        <div key={msg.id} className="flex justify-end animate-fade-up">
          <div className="max-w-[78%] rounded-2xl rounded-br-md px-4 py-3 bg-[var(--bg-subtle)] text-[var(--ink-primary)] text-[14.5px] leading-relaxed whitespace-pre-wrap shadow-2xs">
            {msg.content}
          </div>
        </div>
      );
    }

    return (
      <div key={msg.id} className="flex gap-3.5 items-start animate-fade-up">
        <img
          src="/a1ex-mark.png"
          alt="A1ex"
          className="w-7 h-7 rounded-lg object-cover border border-[var(--border-soft)] mt-1 shrink-0"
        />
        <div className="flex-1 min-w-0 space-y-2.5">
          {msg.thinking && (
            <div className="rounded-xl border border-[var(--border-soft)] bg-[var(--bg-surface)] overflow-hidden">
              <button
                type="button"
                onClick={() => setExpandedThinking((s) => ({ ...s, [msg.id]: !s[msg.id] }))}
                className="w-full flex items-center gap-2 px-3 py-2 text-xs font-medium text-[var(--ink-secondary)] hover:bg-[var(--bg-surface-hover)] cursor-pointer"
              >
                {isThinkingOpen ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronRight className="w-3.5 h-3.5" />}
                <Sparkles className="w-3.5 h-3.5 text-[var(--indigo)]" />
                <span>思考过程（Reasoning）</span>
              </button>
              {isThinkingOpen && (
                <div className="px-3.5 pb-3 pt-1 text-xs leading-relaxed text-[var(--ink-muted)] whitespace-pre-wrap border-t border-[var(--border-soft)] font-mono-code">
                  {msg.thinking}
                </div>
              )}
            </div>
          )}

          {msg.toolCalls && msg.toolCalls.length > 0 && (
            <div className="space-y-1.5">
              {msg.toolCalls.map((tc) => (
                <details
                  key={tc.callId}
                  className="rounded-xl border border-[var(--border-soft)] bg-[var(--bg-surface)] px-3 py-2 text-xs"
                >
                  <summary className="flex items-center justify-between cursor-pointer list-none">
                    <span className="flex items-center gap-2 font-medium text-[var(--ink-primary)]">
                      <Wrench className="w-3.5 h-3.5 text-[var(--accent)]" />
                      <span className="font-mono-code">{tc.toolName}</span>
                      <span
                        className={`px-1.5 py-0.5 rounded-full text-[10px] ${
                          tc.success
                            ? 'bg-[var(--sage-soft)] text-[var(--sage)]'
                            : 'bg-[var(--crimson-soft)] text-[var(--crimson)]'
                        }`}
                      >
                        {tc.success ? '完成' : '失败'}
                      </span>
                    </span>
                    <span className="text-[11px] font-mono-code text-[var(--ink-muted)]">{tc.durationMs}ms</span>
                  </summary>
                  <div className="mt-2 pt-2 border-t border-[var(--border-soft)] space-y-1.5 font-mono-code text-[11px]">
                    <div className="text-[var(--ink-muted)] break-all">参数: {tc.argumentsJson}</div>
                    {tc.outputPreview && (
                      <pre className="p-2 rounded-lg bg-[var(--bg-canvas)] text-[var(--ink-secondary)] overflow-x-auto max-h-44">
                        {tc.outputPreview}
                      </pre>
                    )}
                  </div>
                </details>
              ))}
            </div>
          )}

          <div className="a1ex-prose">
            <ReactMarkdown remarkPlugins={[remarkGfm]}>{msg.content}</ReactMarkdown>
          </div>

          {msg.citations && msg.citations.length > 0 && (
            <div className="pt-2 border-t border-[var(--border-soft)] flex flex-wrap gap-1.5">
              {msg.citations.map((cit, idx) => (
                <span
                  key={`${cit.docId}-${cit.chunkIndex}-${idx}`}
                  title={cit.snippet}
                  className="inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-[11px] bg-[var(--bg-surface)] border border-[var(--border-soft)] text-[var(--ink-secondary)]"
                >
                  <BookOpen className="w-3 h-3 text-[var(--accent)]" />
                  <span>{cit.docName}</span>
                  <span className="text-[var(--ink-muted)]">§{cit.chunkIndex + 1}</span>
                </span>
              ))}
            </div>
          )}
        </div>
      </div>
    );
  };

  const showWelcome = !detail || (detail.messages.length === 0 && !live);

  return (
    <div className="flex flex-col h-full bg-[var(--bg-canvas)]">
      {/* Top context & model control bar */}
      <header className="shrink-0 flex flex-wrap items-center justify-between gap-2 px-5 py-3 border-b border-[var(--border-soft)] bg-[var(--bg-canvas)]/90 backdrop-blur-xs">
        <div className="flex flex-wrap items-center gap-2">
          {/* Editable conversation title */}
          {detail && (
            editingTitle ? (
              <input
                autoFocus
                value={titleDraft}
                onChange={(e) => setTitleDraft(e.target.value)}
                onBlur={() => void submitRename()}
                onKeyDown={(e) => {
                  if (e.key === 'Enter') void submitRename();
                  if (e.key === 'Escape') setEditingTitle(false);
                }}
                className="rounded-full px-3 py-1 text-xs font-medium bg-[var(--bg-surface)] border border-[var(--accent)] text-[var(--ink-primary)] focus:outline-none w-44"
              />
            ) : (
              <button
                type="button"
                disabled={streaming}
                onClick={() => {
                  setTitleDraft(detail.title || '');
                  setEditingTitle(true);
                }}
                title="点击重命名当前会话"
                className="inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-medium text-[var(--ink-primary)] hover:bg-[var(--bg-surface)] border border-transparent hover:border-[var(--border-soft)] transition-colors cursor-pointer max-w-[180px]"
              >
                <span className="truncate">{detail.title || '新对话'}</span>
                <Pencil className="w-3 h-3 text-[var(--ink-muted)] shrink-0" />
              </button>
            )
          )}

          {/* Provider selector */}
          <div className="inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs bg-[var(--bg-surface)] border border-[var(--border-soft)]">
            <Cpu className="w-3.5 h-3.5 text-[var(--accent)]" />
            <select
              value={detail?.providerId ?? providers.find((p) => p.isDefault)?.id ?? 'deepseek'}
              disabled={!detail || streaming}
              onChange={(e) => {
                const nextProv = providers.find((p) => p.id === e.target.value);
                if (nextProv) {
                  void onPatchConversation({ providerId: nextProv.id, modelId: nextProv.defaultModel });
                }
              }}
              className="bg-transparent text-[var(--ink-primary)] font-medium focus:outline-none cursor-pointer"
            >
              {providers.map((p) => (
                <option key={p.id} value={p.id} className="bg-[var(--bg-surface)] text-[var(--ink-primary)]">
                  {p.displayName}
                </option>
              ))}
            </select>
            <span className="text-[var(--ink-muted)]">/</span>
            <select
              value={detail?.modelId ?? activeProviderModels[0]?.modelId ?? 'deepseek-chat'}
              disabled={!detail || streaming}
              onChange={(e) => void onPatchConversation({ modelId: e.target.value })}
              className="bg-transparent text-[var(--ink-secondary)] font-mono-code text-[11.5px] focus:outline-none cursor-pointer max-w-[175px]"
            >
              {activeProviderModels.map((m) => (
                <option key={m.modelId} value={m.modelId} className="bg-[var(--bg-surface)] text-[var(--ink-primary)]">
                  {m.modelId}
                </option>
              ))}
            </select>
          </div>

          {/* Workspace selector */}
          <div className="inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs bg-[var(--bg-surface)] border border-[var(--border-soft)]">
            <FolderCode className="w-3.5 h-3.5 text-[var(--ink-muted)]" />
            <select
              value={detail?.workspaceId ?? ''}
              disabled={!detail || streaming}
              onChange={(e) => void onPatchConversation({ workspaceId: e.target.value || null })}
              className="bg-transparent text-[var(--ink-secondary)] focus:outline-none cursor-pointer max-w-[150px]"
            >
              <option value="" className="bg-[var(--bg-surface)]">未绑定工作区</option>
              {workspaces.map((w) => (
                <option key={w.id} value={w.id} className="bg-[var(--bg-surface)]">
                  {w.name}
                </option>
              ))}
            </select>
          </div>

          {/* Persona selector */}
          <div className="inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs bg-[var(--bg-surface)] border border-[var(--border-soft)]">
            <Sparkles className="w-3.5 h-3.5 text-[var(--accent)]" />
            <select
              value={detail?.personaId ?? activePersona?.id ?? ''}
              disabled={!detail || streaming}
              onChange={(e) => void onPatchConversation({ personaId: e.target.value || null })}
              className="bg-transparent text-[var(--ink-secondary)] focus:outline-none cursor-pointer"
            >
              {personas.map((p) => (
                <option key={p.id} value={p.id} className="bg-[var(--bg-surface)]">
                  {p.name}
                </option>
              ))}
            </select>
          </div>
        </div>

        {/* Context meter */}
        {detail && (
          <ContextGauge
            used={detail.estimatedTokens}
            limit={detail.contextWindow || 64000}
            compacting={compacting}
            onCompact={handleCompact}
          />
        )}
      </header>

      {/* First-run onboarding guide when no API key is set */}
      {!hasConfiguredCloudOrLocal && (
        <div className="mx-5 mt-3 rounded-2xl border border-[var(--accent-ring)] bg-[var(--accent-soft)]/70 px-4 py-3 flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-[var(--ink-primary)]">
            <strong>首次使用引导：</strong>
            当前尚未配置云端 API Key（或本地 Ollama 模型），点击右侧前往填入 DeepSeek / Kimi / OpenAI 密钥，或一键探测本机 Ollama。
          </div>
          <button
            type="button"
            onClick={onOpenSettings}
            className="inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] cursor-pointer"
          >
            <Settings className="w-3.5 h-3.5" /> 立即配置模型
          </button>
        </div>
      )}

      {/* Pending approval banner (if outside active stream) */}
      {pendingApprovals.length > 0 && !live?.approvals.some((a) => !a.resolved) && (
        <div className="mx-5 mt-3 rounded-2xl border border-[var(--amber)]/35 bg-[var(--amber-soft)] px-4 py-3 flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5 text-xs text-[var(--ink-primary)]">
            <ShieldAlert className="w-4 h-4 text-[var(--amber)] shrink-0" />
            <span>
              有 <strong>{pendingApprovals.length}</strong> 项工具操作正在等待你的安全确认：
              <code className="ml-1 font-mono-code">{pendingApprovals[0].toolName}</code> — {pendingApprovals[0].summary}
            </span>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => void handleApproval(pendingApprovals[0].id, true, false)}
              className="px-3 py-1 rounded-full text-xs font-medium bg-[var(--sage)] text-white hover:opacity-90 cursor-pointer"
            >
              批准执行
            </button>
            <button
              type="button"
              onClick={() => void handleApproval(pendingApprovals[0].id, false, false)}
              className="px-3 py-1 rounded-full text-xs font-medium bg-[var(--crimson)] text-white hover:opacity-90 cursor-pointer"
            >
              拒绝
            </button>
          </div>
        </div>
      )}

      {/* Main message area */}
      <div className="flex-1 overflow-y-auto px-5 py-6">
        <div className="max-w-3xl mx-auto">
          {showWelcome ? (
            <div className="py-10 flex flex-col items-center text-center animate-fade-up">
              <div className="mb-4">
                <AmbientOrb size={92} active={false} tone="warm" title="A1ex 伴随光球 — 悬停感受呼吸光感" />
              </div>
              <h1 className="font-serif-editorial text-3xl sm:text-4xl font-medium tracking-tight text-[var(--ink-primary)]">
                你好，今天想一起完成什么？
              </h1>
              <p className="mt-2.5 max-w-lg text-sm leading-relaxed text-[var(--ink-secondary)]">
                我是部署在你本机的个人智能体 <strong>A1ex</strong>。我可以理解你的工作区代码、检索私有知识库、记住你的生活与工作习惯，并在你需要时主动提醒与执行。
              </p>

              <div className="mt-8 grid grid-cols-1 sm:grid-cols-2 gap-3 w-full text-left">
                {STARTER_PROMPTS.map((item) => (
                  <button
                    key={item.title}
                    type="button"
                    onClick={() => void sendMessage(item.prompt)}
                    className="group rounded-2xl p-4 border border-[var(--border-soft)] bg-[var(--bg-surface)] hover:bg-[var(--bg-elevated)] hover:border-[var(--border-strong)] shadow-2xs transition-all cursor-pointer text-left"
                  >
                    <div className="text-[11px] font-medium text-[var(--accent)] mb-1">{item.tag}</div>
                    <div className="text-sm font-medium text-[var(--ink-primary)] group-hover:text-[var(--accent)] transition-colors">
                      {item.title}
                    </div>
                    <div className="mt-1 text-xs text-[var(--ink-muted)] line-clamp-2">{item.prompt}</div>
                  </button>
                ))}
              </div>
            </div>
          ) : (
            <div className="space-y-6 pb-4">
              {detail?.summaryText && (
                <details className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] px-4 py-2.5 text-xs text-[var(--ink-secondary)]">
                  <summary className="cursor-pointer font-medium text-[var(--ink-primary)]">
                    已折叠早期对话摘要（累计压缩 {detail.compactedCount} 次）
                  </summary>
                  <div className="mt-2 whitespace-pre-wrap leading-relaxed text-[var(--ink-muted)]">
                    {detail.summaryText}
                  </div>
                </details>
              )}

              {detail?.messages.map(renderMessage)}

              {/* Live streaming turn */}
              {live && (
                <div className="space-y-6">
                  <div className="flex justify-end">
                    <div className="max-w-[78%] rounded-2xl rounded-br-md px-4 py-3 bg-[var(--bg-subtle)] text-[var(--ink-primary)] text-[14.5px] leading-relaxed whitespace-pre-wrap">
                      {live.userContent}
                    </div>
                  </div>

                  <div className="flex gap-3.5 items-start">
                    <div className="mt-0.5 shrink-0">
                      <AmbientOrb size={30} active={true} tone="warm" interactive={false} />
                    </div>
                    <div className="flex-1 min-w-0 space-y-3">
                      {live.planSteps.length > 0 && (
                        <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-3.5">
                          <div className="flex items-center gap-2 text-xs font-semibold text-[var(--ink-primary)] mb-2">
                            <ListChecks className="w-3.5 h-3.5 text-[var(--accent)]" />
                            <span>执行计划</span>
                          </div>
                          <div className="space-y-1.5">
                            {live.planSteps.map((s) => (
                              <div key={s.index} className="flex items-center gap-2 text-xs text-[var(--ink-secondary)]">
                                <CheckCircle2
                                  className={`w-3.5 h-3.5 shrink-0 ${
                                    s.status === 'DONE' ? 'text-[var(--sage)]' : 'text-[var(--ink-muted)]'
                                  }`}
                                />
                                <span>{s.title}</span>
                              </div>
                            ))}
                          </div>
                        </div>
                      )}

                      {live.thinking && (
                        <div className="rounded-xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-3">
                          <div className="flex items-center gap-1.5 text-xs font-medium text-[var(--indigo)] mb-1.5">
                            <Sparkles className="w-3.5 h-3.5" />
                            <span>正在深度思考…</span>
                          </div>
                          <div className="text-xs leading-relaxed text-[var(--ink-muted)] whitespace-pre-wrap font-mono-code max-h-48 overflow-y-auto">
                            {live.thinking}
                          </div>
                        </div>
                      )}

                      {live.tools.map((t) => (
                        <div
                          key={t.callId}
                          className="rounded-xl border border-[var(--border-soft)] bg-[var(--bg-surface)] px-3.5 py-2.5 text-xs flex items-center justify-between gap-2"
                        >
                          <div className="flex items-center gap-2 min-w-0">
                            <Terminal className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" />
                            <span className="font-mono-code font-medium text-[var(--ink-primary)]">{t.toolName}</span>
                            <span className="text-[var(--ink-muted)] truncate">{t.argumentsJson}</span>
                          </div>
                          <span className="shrink-0 text-[11px] font-medium text-[var(--ink-secondary)]">
                            {t.pending ? '执行中…' : t.success ? `${t.durationMs}ms` : '失败'}
                          </span>
                        </div>
                      ))}

                      {live.approvals.map((ap) => (
                        <div
                          key={ap.approvalId}
                          className="rounded-2xl border border-[var(--amber)]/45 bg-[var(--amber-soft)] p-4 space-y-2.5"
                        >
                          <div className="flex items-center justify-between gap-2">
                            <div className="flex items-center gap-2 text-xs font-semibold text-[var(--ink-primary)]">
                              <AlertTriangle className="w-4 h-4 text-[var(--amber)]" />
                              <span>需要你确认执行：{ap.toolName}</span>
                            </div>
                            <span className="text-[10px] font-mono-code px-2 py-0.5 rounded-full bg-[var(--bg-surface)] text-[var(--amber)]">
                              {ap.riskLevel}
                            </span>
                          </div>
                          <div className="text-xs text-[var(--ink-secondary)]">{ap.summary}</div>
                          <pre className="p-2.5 rounded-xl bg-[var(--bg-surface)] text-[11px] font-mono-code text-[var(--ink-secondary)] overflow-x-auto">
                            {ap.argumentsJson}
                          </pre>
                          {ap.resolved ? (
                            <div className="text-xs font-medium text-[var(--ink-secondary)]">
                              已处理：{ap.resolved === 'APPROVED' ? '已批准' : '已拒绝'}
                            </div>
                          ) : (
                            <div className="flex flex-wrap items-center gap-2 pt-1">
                              <button
                                type="button"
                                onClick={() => void handleApproval(ap.approvalId, true, false)}
                                className="inline-flex items-center gap-1 px-3.5 py-1.5 rounded-full text-xs font-medium bg-[var(--sage)] text-white hover:opacity-90 cursor-pointer"
                              >
                                <Check className="w-3.5 h-3.5" /> 批准本次
                              </button>
                              <button
                                type="button"
                                onClick={() => void handleApproval(ap.approvalId, true, true)}
                                className="inline-flex items-center gap-1 px-3.5 py-1.5 rounded-full text-xs font-medium bg-[var(--bg-surface)] border border-[var(--border-strong)] text-[var(--ink-primary)] hover:bg-[var(--bg-elevated)] cursor-pointer"
                              >
                                本会话记住批准
                              </button>
                              <button
                                type="button"
                                onClick={() => void handleApproval(ap.approvalId, false, false)}
                                className="inline-flex items-center gap-1 px-3.5 py-1.5 rounded-full text-xs font-medium bg-[var(--crimson)] text-white hover:opacity-90 cursor-pointer"
                              >
                                <X className="w-3.5 h-3.5" /> 拒绝
                              </button>
                            </div>
                          )}
                        </div>
                      ))}

                      {live.content ? (
                        <div className="a1ex-prose">
                          <ReactMarkdown remarkPlugins={[remarkGfm]}>{live.content}</ReactMarkdown>
                        </div>
                      ) : (
                        <div className="text-xs text-[var(--ink-muted)]">A1ex 正在组织回复…</div>
                      )}

                      {live.citations.length > 0 && (
                        <div className="flex flex-wrap gap-1.5 pt-1">
                          {live.citations.map((c, idx) => (
                            <span
                              key={`${c.docId}-${idx}`}
                              className="inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-[11px] bg-[var(--bg-surface)] border border-[var(--border-soft)] text-[var(--ink-secondary)]"
                            >
                              <BookOpen className="w-3 h-3 text-[var(--accent)]" />
                              {c.docName} §{c.chunkIndex + 1}
                            </span>
                          ))}
                        </div>
                      )}

                      {live.extractedMemories.length > 0 && (
                        <div className="text-[11px] text-[var(--sage)] flex items-center gap-1.5">
                          <Sparkles className="w-3.5 h-3.5" />
                          <span>已自动记住 {live.extractedMemories.length} 条新偏好/事实</span>
                        </div>
                      )}
                    </div>
                  </div>
                </div>
              )}
              <div ref={scrollEndRef} />
            </div>
          )}
        </div>
      </div>

      {/* Warm Claude-style floating composer */}
      <div className="shrink-0 px-5 pb-5 pt-2">
        <div className="max-w-3xl mx-auto rounded-[22px] border border-[var(--border-soft)] bg-[var(--bg-surface)] shadow-[var(--shadow-composer)] focus-within:border-[var(--accent-ring)] transition-all">
          <textarea
            rows={3}
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                void sendMessage();
              }
            }}
            placeholder="告诉 A1ex 你想处理的事情…（Enter 发送，Shift + Enter 换行）"
            className="w-full resize-none bg-transparent px-4 pt-3.5 pb-2 text-[14.5px] leading-relaxed text-[var(--ink-primary)] placeholder:text-[var(--ink-muted)] focus:outline-none"
          />

          <div className="flex flex-wrap items-center justify-between gap-2 px-3 pb-3 pt-1">
            <div className="flex flex-wrap items-center gap-1.5">
              <button
                type="button"
                onClick={() => setEnableTools((v) => !v)}
                className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-medium transition-colors cursor-pointer ${
                  enableTools
                    ? 'bg-[var(--accent-soft)] text-[var(--accent)]'
                    : 'bg-[var(--bg-canvas)] text-[var(--ink-muted)] hover:text-[var(--ink-primary)]'
                }`}
              >
                <Wrench className="w-3.5 h-3.5" />
                工具调用
              </button>

              <div className="relative">
                <button
                  type="button"
                  onClick={() => {
                    if (ragCollections.length > 0 && detail) {
                      setRagPickerOpen((v) => !v);
                    } else {
                      setEnableRag((v) => !v);
                    }
                  }}
                  className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-medium transition-colors cursor-pointer ${
                    enableRag
                      ? 'bg-[var(--sage-soft)] text-[var(--sage)]'
                      : 'bg-[var(--bg-canvas)] text-[var(--ink-muted)] hover:text-[var(--ink-primary)]'
                  }`}
                >
                  <BookOpen className="w-3.5 h-3.5" />
                  知识库 RAG{' '}
                  {detail && detail.ragCollectionIds.length > 0
                    ? `(${detail.ragCollectionIds.length}/${ragCollections.length})`
                    : ragCollections.length > 0
                      ? `(全部 ${ragCollections.length})`
                      : ''}
                </button>
                {ragPickerOpen && detail && (
                  <div className="absolute bottom-10 left-0 z-30 w-64 rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-surface)] shadow-xl p-3 space-y-2 animate-fade-up">
                    <div className="flex items-center justify-between text-[11px] font-semibold text-[var(--ink-primary)]">
                      <span>绑定本会话知识库</span>
                      <label className="inline-flex items-center gap-1 font-normal text-[var(--ink-secondary)] cursor-pointer">
                        <input
                          type="checkbox"
                          checked={enableRag}
                          onChange={(e) => setEnableRag(e.target.checked)}
                          className="accent-[var(--sage)]"
                        />
                        启用
                      </label>
                    </div>
                    <div className="max-h-40 overflow-y-auto space-y-1">
                      {ragCollections.map((col) => {
                        const checked = detail.ragCollectionIds.includes(col.id);
                        return (
                          <label
                            key={col.id}
                            className="flex items-center justify-between gap-2 px-2 py-1.5 rounded-lg hover:bg-[var(--bg-surface-hover)] text-xs cursor-pointer"
                          >
                            <span className="flex items-center gap-2 min-w-0">
                              <input
                                type="checkbox"
                                checked={checked}
                                onChange={() => void toggleRagCollection(col.id)}
                                className="accent-[var(--sage)]"
                              />
                              <span className="truncate text-[var(--ink-primary)]">{col.name}</span>
                            </span>
                            <span className="text-[10px] font-mono-code text-[var(--ink-muted)] shrink-0">
                              {col.documentCount ?? 0}篇
                            </span>
                          </label>
                        );
                      })}
                    </div>
                    <div className="flex justify-between items-center pt-1 border-t border-[var(--border-soft)] text-[10.5px] text-[var(--ink-muted)]">
                      <span>不勾选则默认检索全部集合</span>
                      <button
                        type="button"
                        onClick={() => setRagPickerOpen(false)}
                        className="text-[var(--accent)] font-medium cursor-pointer"
                      >
                        完成
                      </button>
                    </div>
                  </div>
                )}
              </div>

              <button
                type="button"
                onClick={() => setPlanMode((v) => !v)}
                className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-medium transition-colors cursor-pointer ${
                  planMode
                    ? 'bg-[var(--indigo-soft)] text-[var(--indigo)]'
                    : 'bg-[var(--bg-canvas)] text-[var(--ink-muted)] hover:text-[var(--ink-primary)]'
                }`}
              >
                <ListChecks className="w-3.5 h-3.5" />
                分步规划
              </button>
            </div>

            {streaming ? (
              <button
                type="button"
                onClick={() => void handleCancel()}
                className="inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-medium bg-[var(--crimson)] text-white hover:opacity-90 transition-opacity cursor-pointer"
              >
                <Square className="w-3 h-3 fill-current" />
                停止生成
              </button>
            ) : (
              <button
                type="button"
                disabled={!input.trim()}
                onClick={() => void sendMessage()}
                className="inline-flex items-center justify-center w-9 h-9 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white disabled:opacity-35 transition-all cursor-pointer shadow-xs"
                title="发送消息"
              >
                <ArrowUp className="w-4 h-4" />
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
