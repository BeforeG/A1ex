import React, { useEffect, useMemo, useRef, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { AnimatePresence, motion } from 'motion/react';
import {
  AlertTriangle,
  ArrowUp,
  ArrowUpRight,
  Bell,
  BookOpen,
  BrainCircuit,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Clock,
  Cpu,
  FolderCode,
  FolderPlus,
  ListChecks,
  Pencil,
  RotateCcw,
  Settings,
  Shield,
  ShieldAlert,
  Sparkles,
  Square,
  Target,
  Terminal,
  Wrench,
  X,
} from 'lucide-react';
import type {
  ChatDraftConfig,
  ChatMessage,
  ConversationDetail,
  ConversationErrorBanner,
  LiveTurnState,
  ModelProfile,
  Persona,
  ProviderView,
  RagCitation,
  RagCollection,
  ReasoningEffort,
  RunApprovalPolicy,
  ToolApprovalRequest,
  Workspace,
} from '../types/api';
import type { NavSection } from '../components/Sidebar';
import { api } from '../lib/api';
import {
  REASONING_EFFORT_LABELS,
  RUN_APPROVAL_MODES,
  formatCitationLocation,
  getApprovalModeMeta,
  getPersonaArtwork,
  isApprovalRememberable,
} from '../lib/personaArt';
import { LivingCompanion } from '../components/LivingCompanion';
import { ContextGauge } from '../components/ContextGauge';
import { EDITORIAL_EASE, LUXURY_SPRING } from '../components/MotionPrimitives';

interface ChatViewProps {
  detail: ConversationDetail | null;
  draftConfig: ChatDraftConfig;
  providers: ProviderView[];
  models: ModelProfile[];
  workspaces: Workspace[];
  personas: Persona[];
  ragCollections: RagCollection[];
  pendingApprovals: ToolApprovalRequest[];
  live: LiveTurnState | null;
  errorBanner: ConversationErrorBanner | null;
  inputValue: string;
  onInputChange: (val: string) => void;
  savingSettings: boolean;
  unreadBriefings: number;
  remainingPlanSummary: { title: string; left: number } | null;
  onNavigateSection: (s: NavSection) => void;
  onDismissError: () => void;
  onStartTurn: (params: {
    conversationId?: string | null;
    content: string;
    planMode: boolean;
    enableTools: boolean;
    enableRag: boolean;
  }) => Promise<boolean>;
  onCancelRun: (conversationId: string) => Promise<void>;
  onDecideApproval: (approvalId: string, approved: boolean, rememberForSession?: boolean) => Promise<void>;
  onReloadConversation: (id: string) => Promise<void>;
  onSelectConversation: (id: string) => void;
  onPatchConversation: (patch: Record<string, unknown>) => Promise<boolean>;
  onRefreshWorkspaces: () => Promise<void>;
  onOpenSettings: () => void;
  onOpenSanctuary: () => void;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

type PopoverKind = 'model' | 'effort' | 'approval' | 'workspace' | 'persona' | 'rag' | null;

const STARTER_PROMPTS = [
  {
    index: '01',
    title: '审阅并重构本地项目',
    prompt: '请帮我浏览当前工作区的目录结构，总结架构并指出可以优先优化的模块。',
    tag: 'WORKSPACE · 代码工程',
    needsWorkspace: true,
  },
  {
    index: '02',
    title: '定制每日晨报与定时调度',
    prompt: '请帮我添加一个每天早上 8:30 的每日晨报定时任务，汇总我的计划进度和待办提醒。',
    tag: 'MUSE · 主动秘书',
    needsWorkspace: false,
  },
  {
    index: '03',
    title: '检索私有知识库并溯源回答',
    prompt: '请基于本地知识库中的文档，整理核心要点并列出出处引用。',
    tag: 'HYBRID RAG · 知识检索',
    needsWorkspace: false,
  },
  {
    index: '04',
    title: '心愿商品比价与入手分析',
    prompt: '帮我建立一份想买设备的比价清单，记录不同渠道的价格并计算最优入手时机。',
    tag: 'LIFE · 生活助理',
    needsWorkspace: false,
  },
];

function timeSalutation(): string {
  const h = new Date().getHours();
  if (h < 6) return '夜深了，静心创作';
  if (h < 12) return '早安，愿今日明朗从容';
  if (h < 14) return '午安，小憩片刻再出发';
  if (h < 18) return '下午好，今天想构筑什么？';
  return '晚上好，梳理今日的灵感';
}

function prettyJson(raw: string): string {
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw;
  }
}

function approvalResolutionText(status: string): string {
  switch (status) {
    case 'APPROVED':
      return '已批准执行';
    case 'CANCELLED':
      return '已随停止取消';
    case 'EXPIRED':
      return '已失效（超时或状态已同步）';
    default:
      return '已拒绝';
  }
}

export const ChatView: React.FC<ChatViewProps> = ({
  detail,
  draftConfig,
  providers,
  models,
  workspaces,
  personas,
  ragCollections,
  pendingApprovals,
  live,
  errorBanner,
  inputValue,
  onInputChange,
  savingSettings,
  unreadBriefings,
  remainingPlanSummary,
  onNavigateSection,
  onDismissError,
  onStartTurn,
  onCancelRun,
  onDecideApproval,
  onReloadConversation,
  onSelectConversation,
  onPatchConversation,
  onRefreshWorkspaces,
  onOpenSettings,
  onOpenSanctuary,
  onToast,
}) => {
  const [planMode, setPlanMode] = useState(false);
  const [enableTools, setEnableTools] = useState(true);
  const [enableRag, setEnableRag] = useState(true);
  const [compacting, setCompacting] = useState(false);
  const [openPopover, setOpenPopover] = useState<PopoverKind>(null);
  const [confirmFullAuto, setConfirmFullAuto] = useState(false);
  const [expandedThinking, setExpandedThinking] = useState<Record<string, boolean>>({});
  const [activeCitation, setActiveCitation] = useState<RagCitation | null>(null);
  const [editingTitle, setEditingTitle] = useState(false);
  const [titleDraft, setTitleDraft] = useState('');

  const [quickWsOpen, setQuickWsOpen] = useState(false);
  const [quickWsName, setQuickWsName] = useState('');
  const [quickWsPath, setQuickWsPath] = useState('');

  const popoverHostRef = useRef<HTMLDivElement | null>(null);
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const scrollEndRef = useRef<HTMLDivElement | null>(null);
  const streaming = Boolean(live);

  useEffect(() => {
    const onDocClick = (e: MouseEvent) => {
      if (popoverHostRef.current && !popoverHostRef.current.contains(e.target as Node)) {
        setOpenPopover(null);
        setConfirmFullAuto(false);
      }
    };
    document.addEventListener('mousedown', onDocClick);
    return () => document.removeEventListener('mousedown', onDocClick);
  }, []);

  useEffect(() => {
    scrollEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [detail?.messages.length, live?.content, live?.thinking, live?.tools.length, live?.approvals.length, errorBanner?.runId]);

  const defaultProvider = useMemo(
    () => providers.find((p) => p.isDefault) ?? providers[0] ?? null,
    [providers],
  );
  const currentProviderId = detail?.providerId ?? draftConfig.providerId ?? defaultProvider?.id ?? 'deepseek';
  const currentProvider = useMemo(
    () => providers.find((p) => p.id === currentProviderId) ?? defaultProvider,
    [providers, currentProviderId, defaultProvider],
  );
  const currentModelId =
    detail?.modelId ?? draftConfig.modelId ?? currentProvider?.defaultModel ?? models[0]?.modelId ?? 'deepseek-chat';
  // Strict providerId + modelId match (never cross-provider fallback)
  const currentModelProfile = useMemo(
    () => models.find((m) => m.providerId === currentProviderId && m.modelId === currentModelId) ?? null,
    [models, currentProviderId, currentModelId],
  );
  const currentWorkspaceId = detail ? detail.workspaceId : draftConfig.workspaceId;
  const currentWorkspace = useMemo(
    () => workspaces.find((w) => w.id === currentWorkspaceId) ?? null,
    [workspaces, currentWorkspaceId],
  );
  const currentPersonaId =
    detail?.personaId ?? draftConfig.personaId ?? personas.find((p) => p.isDefault)?.id ?? personas[0]?.id ?? null;
  const currentPersona = useMemo(
    () => personas.find((p) => p.id === currentPersonaId) ?? null,
    [personas, currentPersonaId],
  );
  const currentRagIds = detail ? detail.ragCollectionIds : draftConfig.ragCollectionIds;

  const explicitApprovalPolicy = detail ? detail.approvalPolicy ?? null : draftConfig.approvalPolicy;
  const workspaceHardDeny = currentWorkspace?.approvalPolicy === 'DENY';

  // Effective approval policy: live run_started takes precedence while running; Workspace DENY hard-locks workspace writes
  const effectiveApprovalPolicy: RunApprovalPolicy = useMemo(() => {
    if (live?.effectiveApprovalPolicy) return live.effectiveApprovalPolicy;
    if (explicitApprovalPolicy) return explicitApprovalPolicy;
    if (workspaceHardDeny) return 'READ_ONLY';
    if (currentWorkspace?.approvalPolicy === 'AUTO_APPROVE_WORKSPACE') return 'AUTO_APPROVE_WORKSPACE';
    return 'ASK_BEFORE_RUN';
  }, [live?.effectiveApprovalPolicy, explicitApprovalPolicy, currentWorkspace, workspaceHardDeny]);

  // Strict whitelist from backend ModelProfile.supportedReasoningEfforts (never guesses efforts!)
  const supportedEfforts: ReasoningEffort[] = useMemo(
    () => currentModelProfile?.supportedReasoningEfforts ?? [],
    [currentModelProfile],
  );

  const rawReasoningEffort: ReasoningEffort | null = detail
    ? detail.reasoningEffort ?? null
    : draftConfig.reasoningEffort;
  const currentReasoningEffort: ReasoningEffort | null =
    live?.effectiveReasoningEffort !== undefined
      ? live.effectiveReasoningEffort
      : rawReasoningEffort && supportedEfforts.includes(rawReasoningEffort)
        ? rawReasoningEffort
        : null;

  const currentConvApprovals = useMemo(
    () => (detail ? pendingApprovals.filter((a) => a.conversationId === detail.id) : []),
    [pendingApprovals, detail],
  );
  const otherConvApprovals = useMemo(
    () => pendingApprovals.filter((a) => !detail || a.conversationId !== detail.id),
    [pendingApprovals, detail],
  );

  // Only check readiness of the CURRENTLY SELECTED provider (don't hide missing DeepSeek key behind seeded Ollama!)
  const currentProviderReady = useMemo(() => {
    if (!currentProvider) return false;
    return currentProvider.enabled && (currentProvider.hasApiKey || currentProvider.authMode === 'LOCAL_NONE');
  }, [currentProvider]);
  const isLocalProvider = currentProvider?.authMode === 'LOCAL_NONE' || currentProvider?.providerType === 'OLLAMA';

  const modelsGroupedByProvider = useMemo(
    () => providers.map((p) => ({ provider: p, models: models.filter((m) => m.providerId === p.id) })),
    [providers, models],
  );

  const ragScopeLabel = useMemo(() => {
    if (!enableRag) return '知识: 关';
    if (currentRagIds.length > 0) return `知识: ${currentRagIds.length}库`;
    return '知识: 自动';
  }, [enableRag, currentRagIds.length]);

  const submitRename = async () => {
    setEditingTitle(false);
    const trimmed = titleDraft.trim();
    if (!detail || !trimmed || trimmed === detail.title) return;
    await onPatchConversation({ title: trimmed });
  };

  const toggleRagCollection = async (colId: string) => {
    const next = currentRagIds.includes(colId)
      ? currentRagIds.filter((x) => x !== colId)
      : [...currentRagIds, colId];
    await onPatchConversation({ ragCollectionIds: next });
  };

  const handleQuickCreateWorkspace = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!quickWsName.trim() || !quickWsPath.trim()) return;
    try {
      const created = await api.createWorkspace({
        name: quickWsName.trim(),
        rootPath: quickWsPath.trim(),
        approvalPolicy: 'ASK_BEFORE_RUN',
      });
      await onRefreshWorkspaces();
      await onPatchConversation({ workspaceId: created.id });
      setQuickWsName('');
      setQuickWsPath('');
      setQuickWsOpen(false);
      setOpenPopover(null);
      onToast(`已绑定并切换工作区「${created.name}」`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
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

  const handlePrefillStarter = (item: (typeof STARTER_PROMPTS)[number]) => {
    onInputChange(item.prompt);
    window.setTimeout(() => textareaRef.current?.focus(), 20);
    if (item.needsWorkspace && !currentWorkspaceId) {
      setOpenPopover('workspace');
      onToast('该任务需要读取代码目录，请先在下方选择或绑定本地工作区', 'info');
    }
  };

  const handleSend = async (overrideText?: string) => {
    const text = (overrideText ?? inputValue).trim();
    if (!text || streaming || savingSettings) return;
    setOpenPopover(null);
    setConfirmFullAuto(false);
    const started = await onStartTurn({
      conversationId: detail?.id ?? null,
      content: text,
      planMode,
      enableTools,
      enableRag,
    });
    if (started && !overrideText) {
      onInputChange('');
    }
  };

  const approvalMeta = getApprovalModeMeta(effectiveApprovalPolicy);
  const showWelcome = !detail || (detail.messages.length === 0 && !live && !errorBanner);

  const renderFullApprovalCard = (ap: {
    approvalId: string;
    toolName: string;
    riskLevel: string;
    summary: string;
    argumentsJson: string;
    resolved?: string;
  }) => {
    const canRemember = isApprovalRememberable(ap.toolName, ap.argumentsJson, ap.riskLevel);
    return (
      <motion.div
        key={ap.approvalId}
        initial={{ opacity: 0, y: 8 }}
        animate={{ opacity: 1, y: 0 }}
        transition={LUXURY_SPRING}
        className="rounded-2xl border border-[var(--amber)]/45 bg-[var(--amber-soft)]/80 p-5 space-y-3"
      >
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 text-xs font-semibold text-[var(--ink-primary)]">
            <AlertTriangle className="w-4 h-4 text-[var(--amber)]" />
            <span>安全确认：{ap.toolName}</span>
          </div>
          <span className="text-[10px] font-mono-code px-2.5 py-0.5 rounded-full bg-[var(--bg-surface)] text-[var(--amber)]">
            {ap.riskLevel}
          </span>
        </div>
        <div className="text-xs text-[var(--ink-secondary)]">{ap.summary}</div>
        <pre className="p-3 rounded-xl bg-[var(--bg-surface)] border border-[var(--border-soft)] text-[11px] font-mono-code text-[var(--ink-secondary)] overflow-x-auto max-h-48">
          {prettyJson(ap.argumentsJson)}
        </pre>
        {ap.resolved ? (
          <div className="text-xs font-medium text-[var(--ink-secondary)] flex items-center gap-1.5">
            <Clock className="w-3.5 h-3.5" />
            已处理：{approvalResolutionText(ap.resolved)}
          </div>
        ) : (
          <div className="flex flex-wrap items-center gap-2 pt-0.5">
            <button
              type="button"
              onClick={() => void onDecideApproval(ap.approvalId, true, false)}
              className="tactile-btn inline-flex items-center gap-1 px-4 py-1.5 rounded-full text-xs font-medium bg-[var(--sage)] text-white cursor-pointer"
            >
              <Check className="w-3.5 h-3.5" /> 批准本次
            </button>
            {canRemember && (
              <button
                type="button"
                onClick={() => void onDecideApproval(ap.approvalId, true, true)}
                className="tactile-btn inline-flex items-center gap-1 px-4 py-1.5 rounded-full text-xs font-medium bg-[var(--bg-surface)] border border-[var(--border-strong)] text-[var(--ink-primary)] cursor-pointer"
              >
                本会话同类放行
              </button>
            )}
            <button
              type="button"
              onClick={() => void onDecideApproval(ap.approvalId, false, false)}
              className="tactile-btn inline-flex items-center gap-1 px-4 py-1.5 rounded-full text-xs font-medium bg-[var(--crimson)] text-white cursor-pointer"
            >
              <X className="w-3.5 h-3.5" /> 拒绝
            </button>
          </div>
        )}
      </motion.div>
    );
  };

  const renderMessage = (msg: ChatMessage) => {
    const isUser = msg.role === 'USER';
    const isThinkingOpen = Boolean(expandedThinking[msg.id]);

    if (isUser) {
      return (
        <motion.div
          key={msg.id}
          initial={{ opacity: 0, y: 8 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
          className="flex justify-end"
        >
          <div className="max-w-[76%] rounded-2xl rounded-br-sm px-5 py-3.5 bg-[var(--bg-subtle)]/90 text-[var(--ink-primary)] text-[14.5px] leading-relaxed whitespace-pre-wrap">
            {msg.content}
          </div>
        </motion.div>
      );
    }

    return (
      <motion.div
        key={msg.id}
        initial={{ opacity: 0, y: 8 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.24, ease: EDITORIAL_EASE }}
        className="flex gap-4 items-start"
      >
        <div className="w-8 h-8 rounded-full overflow-hidden border border-[var(--border-strong)] mt-0.5 shrink-0">
          <img src="/art/a1ex-companion.jpg" alt="A1ex" className="w-full h-full object-cover scale-120" />
        </div>
        <div className="flex-1 min-w-0 space-y-3">
          {msg.thinking && (
            <div className="border-l-2 border-[var(--indigo)]/45 pl-3.5 py-0.5">
              <button
                type="button"
                onClick={() => setExpandedThinking((s) => ({ ...s, [msg.id]: !s[msg.id] }))}
                className="flex items-center gap-2 text-xs font-medium text-[var(--indigo)] hover:opacity-80 cursor-pointer"
              >
                {isThinkingOpen ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronRight className="w-3.5 h-3.5" />}
                <BrainCircuit className="w-3.5 h-3.5" />
                <span>思考过程</span>
                <span className="font-mono-code text-[11px] text-[var(--ink-muted)]">{msg.thinking.length} 字</span>
              </button>
              <AnimatePresence initial={false}>
                {isThinkingOpen && (
                  <motion.div
                    initial={{ height: 0, opacity: 0 }}
                    animate={{ height: 'auto', opacity: 1 }}
                    exit={{ height: 0, opacity: 0 }}
                    transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                    className="overflow-hidden"
                  >
                    <div className="pt-2 text-xs leading-relaxed text-[var(--ink-muted)] whitespace-pre-wrap font-mono-code">
                      {msg.thinking}
                    </div>
                  </motion.div>
                )}
              </AnimatePresence>
            </div>
          )}

          {msg.toolCalls && msg.toolCalls.length > 0 && (
            <div className="divide-y divide-[var(--border-soft)] border-y border-[var(--border-soft)]">
              {msg.toolCalls.map((tc) => (
                <details key={tc.callId} className="py-2 text-xs">
                  <summary className="flex items-center justify-between gap-2 cursor-pointer list-none">
                    <span className="flex items-center gap-2 font-medium text-[var(--ink-primary)] min-w-0">
                      <Wrench className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" />
                      <span className="font-mono-code truncate">{tc.toolName}</span>
                      <span
                        className={`text-[10.5px] font-mono-code ${
                          tc.success ? 'text-[var(--sage)]' : 'text-[var(--crimson)]'
                        }`}
                      >
                        {tc.success ? 'OK' : 'FAILED'}
                      </span>
                    </span>
                    <span className="flex items-center gap-2 text-[10.5px] font-mono-code text-[var(--ink-muted)] shrink-0">
                      {tc.approvalWaitMs && tc.approvalWaitMs > 0 ? (
                        <span title="人工审批等待时间">审 {(tc.approvalWaitMs / 1000).toFixed(1)}s</span>
                      ) : null}
                      <span>执行 {Math.max(0, tc.durationMs - (tc.approvalWaitMs ?? 0))}ms</span>
                    </span>
                  </summary>
                  <div className="mt-2 space-y-1.5 font-mono-code text-[11px] pl-5">
                    <div className="text-[var(--ink-muted)] break-all">参数: {tc.argumentsJson}</div>
                    {tc.outputPreview && (
                      <pre className="p-2.5 rounded-lg bg-[var(--bg-surface)] border border-[var(--border-soft)] text-[var(--ink-secondary)] overflow-x-auto max-h-44">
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
            <div className="pt-2.5 border-t border-[var(--border-soft)] flex flex-wrap gap-3">
              {msg.citations.map((cit, idx) => (
                <button
                  key={`${cit.docId}-${cit.chunkIndex}-${idx}`}
                  type="button"
                  onClick={() =>
                    setActiveCitation(
                      activeCitation?.docId === cit.docId && activeCitation.chunkIndex === cit.chunkIndex ? null : cit,
                    )
                  }
                  className="inline-flex items-center gap-1.5 text-[11.5px] text-[var(--ink-secondary)] hover:text-[var(--accent)] transition-colors cursor-pointer"
                >
                  <BookOpen className="w-3 h-3 text-[var(--accent)]" />
                  <span className="underline underline-offset-4 decoration-[var(--border-strong)]">{cit.docName}</span>
                  <span className="text-[var(--ink-muted)] font-mono-code text-[10.5px]">
                    {formatCitationLocation(cit.docName, cit.chunkIndex, cit.page, cit.section)}
                  </span>
                </button>
              ))}
            </div>
          )}
        </div>
      </motion.div>
    );
  };

  return (
    <div className="flex flex-col h-full">
      {/* Ultra-clean minimal header rail */}
      <header className="shrink-0 flex items-center justify-between gap-3 px-8 py-3 border-b border-[var(--border-soft)]">
        <div className="flex items-center gap-3 min-w-0">
          {detail ? (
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
                className="hairline-input text-sm font-medium text-[var(--ink-primary)] w-64 py-0.5"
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
                className="inline-flex items-center gap-2 text-base font-serif-editorial font-medium text-[var(--ink-primary)] hover:text-[var(--accent)] transition-colors cursor-pointer max-w-[320px]"
              >
                <span className="truncate">{detail.title || '新对话'}</span>
                <Pencil className="w-3 h-3 text-[var(--ink-muted)] shrink-0" />
              </button>
            )
          ) : (
            <div className="flex items-center gap-2.5">
              <span className="eyebrow">CHAT STUDIO</span>
              <span className="w-px h-3 bg-[var(--border-strong)]" />
              <span className="text-xs font-mono-code text-[var(--ink-secondary)]">
                {currentProvider?.displayName ?? 'DeepSeek'} / {currentModelId}
              </span>
              <span className="text-[10px] font-mono-code px-1.5 py-0.5 rounded bg-[var(--bg-subtle)] text-[var(--ink-muted)]">
                {isLocalProvider ? '本机' : '云端'}
              </span>
            </div>
          )}

          {currentWorkspace && (
            <span className="hidden md:inline-flex items-center gap-1.5 text-xs text-[var(--ink-secondary)] pl-3 border-l border-[var(--border-soft)]">
              <FolderCode className="w-3.5 h-3.5 text-[var(--accent)]" />
              <span className="truncate max-w-[160px]">{currentWorkspace.name}</span>
              {workspaceHardDeny && (
                <span className="text-[10px] font-mono-code text-[var(--indigo)]">(工作区只读锁)</span>
              )}
            </span>
          )}
        </div>

        <div className="flex items-center gap-3">
          {otherConvApprovals.length > 0 && (
            <button
              type="button"
              onClick={() => onSelectConversation(otherConvApprovals[0].conversationId)}
              className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-[11px] font-medium bg-[var(--amber-soft)] text-[var(--amber)] cursor-pointer hover:opacity-90"
            >
              <ShieldAlert className="w-3.5 h-3.5" />
              其他会话待审批 ({otherConvApprovals.length}) · 前往
            </button>
          )}
          {detail && (
            <ContextGauge
              used={detail.estimatedTokens}
              limit={detail.contextWindow || 64000}
              compacting={compacting}
              onCompact={handleCompact}
            />
          )}
        </div>
      </header>

      {/* Current-selection readiness banner (only warns when the CURRENTLY SELECTED provider is not ready!) */}
      {currentProvider && !currentProviderReady && (
        <div className="px-8 py-2 border-b border-[var(--border-soft)] bg-[var(--accent-soft)]/50 flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-[var(--ink-primary)]">
            当前模型 <code className="font-mono-code font-medium">{currentProvider.displayName} / {currentModelId}</code> 尚未配置可用密钥；可前往配置或切换至本地 Ollama。
          </div>
          <button
            type="button"
            onClick={onOpenSettings}
            className="inline-flex items-center gap-1.5 text-xs font-medium text-[var(--accent)] hover:underline cursor-pointer"
          >
            <Settings className="w-3.5 h-3.5" /> 前往模型配置 →
          </button>
        </div>
      )}

      {/* Main Canvas */}
      <div className="flex-1 overflow-y-auto px-8 py-5">
        <div className={showWelcome ? 'max-w-4xl mx-auto h-full flex flex-col justify-center' : 'max-w-3xl mx-auto'}>
          {/* Full approval card for reconnected pending approvals in this conversation */}
          <AnimatePresence>
            {currentConvApprovals.length > 0 && !live?.approvals.some((a) => !a.resolved) && (
              <div className="mb-6 space-y-3">
                {currentConvApprovals.map((ap) =>
                  renderFullApprovalCard({
                    approvalId: ap.id,
                    toolName: ap.toolName,
                    riskLevel: ap.riskLevel,
                    summary: ap.summary,
                    argumentsJson: ap.argumentsJson,
                  }),
                )}
              </div>
            )}
          </AnimatePresence>

          {showWelcome ? (
            <div className="py-2 flex flex-col items-center">
              {/* Grand Editorial Hero — calibrated for zero scrollbar at 1440x900 */}
              <motion.div
                initial={{ opacity: 0, scale: 0.94, y: 10 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                transition={LUXURY_SPRING}
                className="mb-4"
              >
                <LivingCompanion
                  size={96}
                  active={false}
                  tone="warm"
                  onClick={onOpenSanctuary}
                  title="悬停感受微光 · 点击进入 A1ex 静心庇护所"
                />
              </motion.div>

              <motion.div
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ delay: 0.04, duration: 0.3, ease: EDITORIAL_EASE }}
                className="eyebrow mb-2"
              >
                A1EX · LOCAL PERSONAL AGENT HARNESS
              </motion.div>

              <motion.h1
                initial={{ opacity: 0, y: 10 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ delay: 0.07, duration: 0.36, ease: EDITORIAL_EASE }}
                className="font-display text-4xl sm:text-[46px] text-center text-[var(--ink-primary)]"
              >
                {timeSalutation()}
              </motion.h1>

              {/* Real clickable status strip instead of version notes */}
              <motion.div
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ delay: 0.11, duration: 0.34, ease: EDITORIAL_EASE }}
                className="mt-2.5 flex flex-wrap items-center justify-center gap-3 text-[13px] text-[var(--ink-secondary)]"
              >
                {unreadBriefings > 0 && (
                  <button
                    type="button"
                    onClick={() => onNavigateSection('briefings')}
                    className="inline-flex items-center gap-1.5 hover:text-[var(--accent)] transition-colors cursor-pointer"
                  >
                    <Bell className="w-3.5 h-3.5 text-[var(--accent)]" />
                    <span>{unreadBriefings} 份简报待阅</span>
                  </button>
                )}
                {unreadBriefings > 0 && remainingPlanSummary && (
                  <span className="text-[var(--border-strong)]">·</span>
                )}
                {remainingPlanSummary && (
                  <button
                    type="button"
                    onClick={() => onNavigateSection('life')}
                    className="inline-flex items-center gap-1.5 hover:text-[var(--accent)] transition-colors cursor-pointer"
                  >
                    <Target className="w-3.5 h-3.5 text-[var(--brass)]" />
                    <span>
                      「{remainingPlanSummary.title.slice(0, 14)}
                      {remainingPlanSummary.title.length > 14 ? '…' : ''}」还差 {remainingPlanSummary.left} 步
                    </span>
                  </button>
                )}
                {unreadBriefings === 0 && !remainingPlanSummary && (
                  <span className="text-[var(--ink-muted)]">
                    本地记忆、知识检索与主动日程引擎均已待命
                  </span>
                )}
              </motion.div>

              {/* Kinfolk x Linear Hairline 2x2 Architectural Editorial Grid — evenly top-aligned! */}
              <motion.div
                initial={{ opacity: 0, y: 12 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ delay: 0.15, duration: 0.38, ease: EDITORIAL_EASE }}
                className="mt-7 w-full border-y border-[var(--border-soft)] grid grid-cols-1 sm:grid-cols-2"
              >
                {STARTER_PROMPTS.map((item, idx) => (
                  <button
                    key={item.index}
                    type="button"
                    onClick={() => handlePrefillStarter(item)}
                    className={`editorial-cell group text-left p-5 flex flex-col justify-start items-stretch cursor-pointer ${
                      idx % 2 === 0 ? 'sm:border-r border-[var(--border-soft)]' : ''
                    } ${idx < 2 ? 'border-b border-[var(--border-soft)]' : idx === 2 ? 'border-b sm:border-b-0 border-[var(--border-soft)]' : ''}`}
                  >
                    <div className="flex items-center justify-between gap-2 mb-2.5">
                      <span className="flex items-baseline gap-3">
                        <span className="font-display italic text-2xl leading-none text-[var(--brass)] w-6">
                          {item.index}
                        </span>
                        <span className="text-[10px] font-mono-code uppercase tracking-[0.18em] text-[var(--ink-muted)]">
                          {item.tag}
                        </span>
                      </span>
                      <ArrowUpRight className="w-4 h-4 text-[var(--ink-muted)] group-hover:text-[var(--accent)] group-hover:translate-x-0.5 group-hover:-translate-y-0.5 transition-all shrink-0" />
                    </div>
                    <div className="font-serif-editorial text-[16.5px] font-medium text-[var(--ink-primary)] group-hover:text-[var(--accent)] transition-colors">
                      {item.title}
                    </div>
                    <div className="mt-1 text-[12.5px] text-[var(--ink-muted)] leading-relaxed line-clamp-2">
                      {item.prompt}
                    </div>
                  </button>
                ))}
              </motion.div>
            </div>
          ) : (
            <div className="space-y-7 pb-4">
              {detail?.summaryText && (
                <details className="border-y border-[var(--border-soft)] py-3 text-xs text-[var(--ink-secondary)]">
                  <summary className="cursor-pointer font-medium text-[var(--ink-primary)]">
                    已折叠早期对话摘要（累计压缩 {detail.compactedCount} 次）
                  </summary>
                  <div className="mt-2 whitespace-pre-wrap leading-relaxed text-[var(--ink-muted)]">
                    {detail.summaryText}
                  </div>
                </details>
              )}

              {detail?.messages.map(renderMessage)}

              {live && (
                <div className="space-y-7">
                  <div className="flex justify-end">
                    <div className="max-w-[76%] rounded-2xl rounded-br-sm px-5 py-3.5 bg-[var(--bg-subtle)]/90 text-[var(--ink-primary)] text-[14.5px] leading-relaxed whitespace-pre-wrap">
                      {live.userContent}
                    </div>
                  </div>

                  <div className="flex gap-4 items-start">
                    <div className="mt-0.5 shrink-0">
                      <LivingCompanion size={34} active={true} tone="warm" interactive={false} />
                    </div>
                    <div className="flex-1 min-w-0 space-y-3.5">
                      {live.planSteps.length > 0 && (
                        <div className="border-l-2 border-[var(--accent)] pl-4 py-1 space-y-1.5">
                          <div className="eyebrow">EXECUTION PLAN</div>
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
                      )}

                      {live.thinking && (
                        <div className="border-l-2 border-[var(--indigo)]/50 pl-4 py-1">
                          <div className="flex items-center gap-1.5 text-xs font-medium text-[var(--indigo)] mb-1">
                            <BrainCircuit className="w-3.5 h-3.5 animate-pulse" />
                            <span>深度推演中…</span>
                          </div>
                          <div className="text-xs leading-relaxed text-[var(--ink-muted)] whitespace-pre-wrap font-mono-code max-h-48 overflow-y-auto">
                            {live.thinking}
                          </div>
                        </div>
                      )}

                      {live.tools.map((t) => (
                        <div
                          key={t.callId}
                          className="py-2 border-y border-[var(--border-soft)] text-xs flex items-center justify-between gap-2"
                        >
                          <div className="flex items-center gap-2 min-w-0">
                            <Terminal className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" />
                            <span className="font-mono-code font-medium text-[var(--ink-primary)]">{t.toolName}</span>
                            <span className="text-[var(--ink-muted)] truncate">{t.argumentsJson}</span>
                          </div>
                          <span className="shrink-0 text-[11px] font-mono-code text-[var(--ink-secondary)] flex items-center gap-1.5">
                            {t.pending ? (
                              <span className="text-[var(--accent)]">执行中…</span>
                            ) : t.success ? (
                              <>
                                {t.approvalWaitMs && t.approvalWaitMs > 0 ? (
                                  <span className="text-[var(--ink-muted)]">审 {(t.approvalWaitMs / 1000).toFixed(1)}s</span>
                                ) : null}
                                <span className="text-[var(--sage)]">{Math.max(0, t.durationMs - (t.approvalWaitMs ?? 0))}ms</span>
                              </>
                            ) : (
                              <span className="text-[var(--crimson)]">失败</span>
                            )}
                          </span>
                        </div>
                      ))}

                      {live.approvals.map((ap) => renderFullApprovalCard(ap))}

                      {live.content ? (
                        <div className="a1ex-prose">
                          <ReactMarkdown remarkPlugins={[remarkGfm]}>{live.content}</ReactMarkdown>
                        </div>
                      ) : (
                        <div className="text-xs text-[var(--ink-muted)]">A1ex 正在组织回复…</div>
                      )}

                      {live.citations.length > 0 && (
                        <div className="flex flex-wrap gap-3 pt-1">
                          {live.citations.map((c, idx) => (
                            <button
                              key={`${c.docId}-${idx}`}
                              type="button"
                              onClick={() => setActiveCitation(c)}
                              className="inline-flex items-center gap-1 text-[11.5px] text-[var(--ink-secondary)] hover:text-[var(--accent)] cursor-pointer"
                            >
                              <BookOpen className="w-3 h-3 text-[var(--accent)]" />
                              <span className="underline underline-offset-4">{c.docName}</span>
                              <span className="font-mono-code text-[10.5px] text-[var(--ink-muted)]">
                                {formatCitationLocation(c.docName, c.chunkIndex, c.page, c.section)}
                              </span>
                            </button>
                          ))}
                        </div>
                      )}

                      {live.extractedMemories.length > 0 && (
                        <div className="text-[11.5px] text-[var(--sage)] flex items-center gap-1.5">
                          <Sparkles className="w-3.5 h-3.5" />
                          <span>已自动沉淀 {live.extractedMemories.length} 条新偏好与事实至本机记忆</span>
                        </div>
                      )}
                    </div>
                  </div>
                </div>
              )}

              {/* Persistent Error Banner — survives stream finally until dismissed or next send */}
              {errorBanner && (
                <div className="border-l-2 border-[var(--crimson)] bg-[var(--crimson-soft)] px-5 py-4 text-xs text-[var(--crimson)] space-y-2 rounded-r-2xl">
                  <div className="flex items-start justify-between gap-3">
                    <div className="font-semibold flex flex-wrap items-center gap-2">
                      <AlertTriangle className="w-4 h-4 shrink-0" />
                      <span>{errorBanner.message}</span>
                      {errorBanner.httpStatus ? (
                        <span className="font-mono-code text-[10.5px] px-1.5 py-0.5 rounded bg-[var(--bg-surface)] text-[var(--crimson)]">
                          HTTP {errorBanner.httpStatus}
                        </span>
                      ) : null}
                      {errorBanner.retryable && (
                        <span className="font-mono-code text-[10.5px] opacity-85">可稍后重试</span>
                      )}
                    </div>
                    <button
                      type="button"
                      onClick={onDismissError}
                      className="text-[var(--crimson)]/70 hover:text-[var(--crimson)] cursor-pointer"
                      title="关闭错误提示"
                    >
                      <X className="w-3.5 h-3.5" />
                    </button>
                  </div>
                  {errorBanner.stage && (
                    <div className="text-[11px] opacity-85 font-mono-code">
                      阶段：{errorBanner.stage} · 错误码：{errorBanner.code}
                    </div>
                  )}
                  <div className="flex flex-wrap items-center gap-3 pt-1">
                    <button
                      type="button"
                      onClick={() => {
                        onInputChange(errorBanner.userContent);
                        onDismissError();
                        window.setTimeout(() => textareaRef.current?.focus(), 20);
                      }}
                      className="inline-flex items-center gap-1.5 px-3 py-1 rounded-lg bg-[var(--bg-surface)] text-[var(--ink-primary)] font-medium hover:opacity-90 cursor-pointer"
                    >
                      <RotateCcw className="w-3 h-3" /> 恢复到输入框
                    </button>
                    {errorBanner.hadToolMutation && (
                      <span className="text-[11px] text-[var(--ink-secondary)]">
                        本轮已执行过写入类工具，请核对结果后再决定是否重新发送。
                      </span>
                    )}
                  </div>
                </div>
              )}

              <AnimatePresence>
                {activeCitation && (
                  <motion.div
                    initial={{ opacity: 0, y: 8 }}
                    animate={{ opacity: 1, y: 0 }}
                    exit={{ opacity: 0, y: 6 }}
                    className="border-l-2 border-[var(--accent)] bg-[var(--bg-surface)] px-5 py-4 text-xs space-y-2 rounded-r-2xl shadow-sm"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-medium text-[var(--ink-primary)] flex items-center gap-1.5">
                        <BookOpen className="w-3.5 h-3.5 text-[var(--accent)]" />
                        引用出处：{activeCitation.docName} ·{' '}
                        {formatCitationLocation(
                          activeCitation.docName,
                          activeCitation.chunkIndex,
                          activeCitation.page,
                          activeCitation.section,
                        )}
                      </span>
                      <button
                        type="button"
                        onClick={() => setActiveCitation(null)}
                        className="text-[var(--ink-muted)] hover:text-[var(--ink-primary)] cursor-pointer"
                      >
                        <X className="w-3.5 h-3.5" />
                      </button>
                    </div>
                    <p className="text-[var(--ink-secondary)] leading-relaxed whitespace-pre-wrap">
                      {activeCitation.snippet}
                    </p>
                  </motion.div>
                )}
              </AnimatePresence>

              <div ref={scrollEndRef} />
            </div>
          )}
        </div>
      </div>

      {/* Hardware-Grade Sculptural Floating Composer */}
      <div className="shrink-0 px-8 pb-5 pt-2">
        <div ref={popoverHostRef} className="max-w-3xl mx-auto relative">
          <AnimatePresence>
            {openPopover === 'model' && (
              <motion.div
                initial={{ opacity: 0, y: 10, scale: 0.98 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: 8, scale: 0.98 }}
                transition={LUXURY_SPRING}
                className="absolute bottom-full left-0 mb-2.5 w-[356px] max-w-[92vw] max-h-80 overflow-y-auto rounded-2xl atelier-glass border border-[var(--border-strong)] p-2.5 shadow-2xl z-30"
              >
                <div className="px-2.5 py-1.5 flex items-center justify-between border-b border-[var(--border-soft)] mb-1">
                  <span className="eyebrow">MODEL ROUTER</span>
                  <button
                    type="button"
                    onClick={() => {
                      setOpenPopover(null);
                      onOpenSettings();
                    }}
                    className="text-[11px] text-[var(--accent)] hover:underline cursor-pointer font-medium"
                  >
                    管理供应商 →
                  </button>
                </div>
                <div className="space-y-2 mt-1">
                  {modelsGroupedByProvider.map(({ provider, models: pModels }) => (
                    <div key={provider.id} className="space-y-0.5">
                      <div className="px-2.5 py-1 text-[11px] font-semibold text-[var(--ink-secondary)] flex items-center justify-between">
                        <span>{provider.displayName}</span>
                        <span className="text-[10px] font-mono-code text-[var(--ink-muted)]">
                          {provider.authMode === 'LOCAL_NONE' ? 'LOCAL' : provider.hasApiKey ? 'READY' : 'NO KEY'}
                        </span>
                      </div>
                      {(pModels.length > 0
                        ? pModels
                        : [
                            {
                              providerId: provider.id,
                              modelId: provider.defaultModel,
                              displayName: provider.defaultModel,
                              contextWindow: 65536,
                              maxOutputTokens: 8192,
                              supportsTools: true,
                              supportsReasoning: false,
                              supportedReasoningEfforts: [],
                              supportsVision: false,
                              compactionRatio: 0.72,
                              maxToolResultChars: 12000,
                            } as ModelProfile,
                          ]
                      ).map((m) => {
                        const selected = provider.id === currentProviderId && m.modelId === currentModelId;
                        return (
                          <button
                            key={`${provider.id}:${m.modelId}`}
                            type="button"
                            onClick={() => {
                              void onPatchConversation({ providerId: provider.id, modelId: m.modelId });
                              setOpenPopover(null);
                            }}
                            className={`w-full flex items-center justify-between gap-2 px-2.5 py-2 rounded-xl text-left text-xs transition-colors cursor-pointer ${
                              selected
                                ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium'
                                : 'hover:bg-[var(--bg-surface-hover)] text-[var(--ink-primary)]'
                            }`}
                          >
                            <span className="font-mono-code truncate">{m.modelId}</span>
                            <span className="flex items-center gap-1.5 shrink-0 text-[10px]">
                              {(m.supportedReasoningEfforts?.length ?? 0) > 0 && (
                                <span className="text-[var(--indigo)] font-medium">可调思考</span>
                              )}
                              <span className="font-mono-code text-[var(--ink-muted)]">
                                {Math.round((m.contextWindow || 64000) / 1000)}K
                              </span>
                            </span>
                          </button>
                        );
                      })}
                    </div>
                  ))}
                </div>
              </motion.div>
            )}

            {openPopover === 'effort' && (
              <motion.div
                initial={{ opacity: 0, y: 10, scale: 0.98 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: 8, scale: 0.98 }}
                transition={LUXURY_SPRING}
                className="absolute bottom-full left-12 mb-2.5 w-72 rounded-2xl atelier-glass border border-[var(--border-strong)] p-2.5 shadow-2xl z-30 space-y-1"
              >
                <div className="px-2.5 py-1.5 border-b border-[var(--border-soft)] mb-1">
                  <span className="eyebrow">REASONING EFFORT</span>
                </div>
                {supportedEfforts.length === 0 ? (
                  <div className="px-2.5 py-3 text-xs text-[var(--ink-muted)] leading-relaxed">
                    当前模型 <code className="font-mono-code">{currentModelId}</code> 不可调节思考档位；切换至支持可调思考的模型即可按档控制深度。
                  </div>
                ) : (
                  <>
                    <button
                      type="button"
                      onClick={() => {
                        void onPatchConversation({ reasoningEffort: null });
                        setOpenPopover(null);
                      }}
                      className={`w-full text-left px-3 py-2 rounded-xl text-xs transition-colors cursor-pointer ${
                        currentReasoningEffort === null
                          ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium'
                          : 'hover:bg-[var(--bg-surface-hover)] text-[var(--ink-primary)]'
                      }`}
                    >
                      <div>模型默认</div>
                      <div className="text-[11px] text-[var(--ink-muted)]">使用模型内置推荐推理档位</div>
                    </button>
                    {supportedEfforts.map((eff) => {
                      const info = REASONING_EFFORT_LABELS[eff];
                      const active = currentReasoningEffort === eff;
                      return (
                        <button
                          key={eff}
                          type="button"
                          onClick={() => {
                            void onPatchConversation({ reasoningEffort: eff });
                            setOpenPopover(null);
                          }}
                          className={`w-full text-left px-3 py-2 rounded-xl text-xs transition-colors cursor-pointer ${
                            active
                              ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium'
                              : 'hover:bg-[var(--bg-surface-hover)] text-[var(--ink-primary)]'
                          }`}
                        >
                          <div>{info.label}</div>
                          <div className="text-[11px] text-[var(--ink-muted)]">{info.desc}</div>
                        </button>
                      );
                    })}
                  </>
                )}
              </motion.div>
            )}

            {openPopover === 'approval' && (
              <motion.div
                initial={{ opacity: 0, y: 10, scale: 0.98 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: 8, scale: 0.98 }}
                transition={LUXURY_SPRING}
                className="absolute bottom-full left-24 mb-2.5 w-84 max-w-[92vw] rounded-2xl atelier-glass border border-[var(--border-strong)] p-2.5 shadow-2xl z-30 space-y-1"
              >
                <div className="px-2.5 py-1.5 border-b border-[var(--border-soft)] mb-1 flex items-center justify-between">
                  <span className="eyebrow">EXECUTION POLICY · 实时生效</span>
                  {workspaceHardDeny && (
                    <span className="text-[10px] font-mono-code text-[var(--indigo)]">工作区只读优先</span>
                  )}
                </div>

                {/* Follow workspace default (explicit null) */}
                <button
                  type="button"
                  onClick={() => {
                    setConfirmFullAuto(false);
                    void onPatchConversation({ approvalPolicy: null });
                    setOpenPopover(null);
                  }}
                  className={`w-full text-left px-3 py-2 rounded-xl text-xs transition-colors cursor-pointer ${
                    explicitApprovalPolicy === null
                      ? 'bg-[var(--accent-soft)] text-[var(--ink-primary)]'
                      : 'hover:bg-[var(--bg-surface-hover)] text-[var(--ink-primary)]'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-medium">跟随工作区默认</span>
                    {explicitApprovalPolicy === null && <Check className="w-3.5 h-3.5 text-[var(--accent)]" />}
                  </div>
                  <div className="text-[11px] text-[var(--ink-muted)] mt-0.5">
                    {currentWorkspace ? `继承「${currentWorkspace.name}」策略` : '无工作区时默认每次询问'}
                  </div>
                </button>

                {RUN_APPROVAL_MODES.map((m) => {
                  const active = explicitApprovalPolicy === m.id;
                  return (
                    <button
                      key={m.id}
                      type="button"
                      onClick={() => {
                        if (m.id === 'FULL_AUTO' && explicitApprovalPolicy !== 'FULL_AUTO') {
                          setConfirmFullAuto(true);
                          return;
                        }
                        setConfirmFullAuto(false);
                        void onPatchConversation({ approvalPolicy: m.id });
                        setOpenPopover(null);
                      }}
                      className={`w-full text-left px-3 py-2 rounded-xl text-xs transition-colors cursor-pointer ${
                        active
                          ? 'bg-[var(--accent-soft)] text-[var(--ink-primary)]'
                          : 'hover:bg-[var(--bg-surface-hover)] text-[var(--ink-primary)]'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-medium">{m.label}</span>
                        {active && <Check className="w-3.5 h-3.5 text-[var(--accent)]" />}
                      </div>
                      <div className="text-[11px] text-[var(--ink-muted)] mt-0.5 leading-snug">{m.desc}</div>
                    </button>
                  );
                })}

                {confirmFullAuto && (
                  <div className="mt-1.5 p-3 rounded-xl border border-[var(--accent)]/40 bg-[var(--accent-soft)]/70 space-y-2 text-xs">
                    <div className="font-medium text-[var(--ink-primary)]">确认开启「全自动本地」？</div>
                    <p className="text-[11px] text-[var(--ink-secondary)] leading-relaxed">
                      仅本会话自动放行工作区文件写入与本地生活/定时任务；命令、CLI、MCP、删除、发信及工具显式 DENY 仍受保护，重启后自动降回「每次询问」。
                    </p>
                    <div className="flex justify-end gap-2">
                      <button
                        type="button"
                        onClick={() => setConfirmFullAuto(false)}
                        className="px-2.5 py-1 text-[var(--ink-secondary)] cursor-pointer"
                      >
                        取消
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          setConfirmFullAuto(false);
                          void onPatchConversation({ approvalPolicy: 'FULL_AUTO' });
                          setOpenPopover(null);
                        }}
                        className="px-3 py-1 rounded-lg bg-[var(--accent)] text-white font-medium cursor-pointer"
                      >
                        确认开启
                      </button>
                    </div>
                  </div>
                )}
              </motion.div>
            )}

            {openPopover === 'workspace' && (
              <motion.div
                initial={{ opacity: 0, y: 10, scale: 0.98 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: 8, scale: 0.98 }}
                transition={LUXURY_SPRING}
                className="absolute bottom-full left-36 mb-2.5 w-80 max-w-[92vw] rounded-2xl atelier-glass border border-[var(--border-strong)] p-2.5 shadow-2xl z-30 space-y-1.5"
              >
                <div className="px-2.5 py-1.5 border-b border-[var(--border-soft)] flex items-center justify-between">
                  <span className="eyebrow">WORKSPACE</span>
                  <button
                    type="button"
                    onClick={() => setQuickWsOpen((v) => !v)}
                    className="inline-flex items-center gap-1 text-[11px] text-[var(--accent)] hover:underline cursor-pointer font-medium"
                  >
                    <FolderPlus className="w-3 h-3" /> 快速绑定
                  </button>
                </div>

                {quickWsOpen && (
                  <form
                    onSubmit={(e) => void handleQuickCreateWorkspace(e)}
                    className="p-3 rounded-xl bg-[var(--bg-canvas)] border border-[var(--border-soft)] space-y-2.5 text-xs"
                  >
                    <input
                      required
                      value={quickWsName}
                      onChange={(e) => setQuickWsName(e.target.value)}
                      placeholder="工作区名称（如：A1ex 项目）"
                      className="w-full hairline-input py-1.5 text-xs"
                    />
                    <input
                      required
                      value={quickWsPath}
                      onChange={(e) => setQuickWsPath(e.target.value)}
                      placeholder="本地目录绝对路径（如 D:\A1ex）"
                      className="w-full hairline-input py-1.5 font-mono-code text-xs"
                    />
                    <div className="flex justify-end gap-2 pt-1">
                      <button
                        type="button"
                        onClick={() => setQuickWsOpen(false)}
                        className="px-2.5 py-1 text-[var(--ink-muted)] cursor-pointer"
                      >
                        取消
                      </button>
                      <button
                        type="submit"
                        className="tactile-btn px-3 py-1 rounded-lg bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer"
                      >
                        绑定并切换
                      </button>
                    </div>
                  </form>
                )}

                <button
                  type="button"
                  onClick={() => {
                    void onPatchConversation({ workspaceId: null });
                    setOpenPopover(null);
                  }}
                  className={`w-full text-left px-3 py-2 rounded-xl text-xs transition-colors cursor-pointer flex items-center justify-between ${
                    currentWorkspaceId === null
                      ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium'
                      : 'hover:bg-[var(--bg-surface-hover)] text-[var(--ink-secondary)]'
                  }`}
                >
                  <span>不绑定工作区（纯对话模式）</span>
                  {currentWorkspaceId === null && <Check className="w-3.5 h-3.5" />}
                </button>

                <div className="max-h-48 overflow-y-auto space-y-0.5">
                  {workspaces.map((w) => {
                    const active = w.id === currentWorkspaceId;
                    return (
                      <button
                        key={w.id}
                        type="button"
                        onClick={() => {
                          void onPatchConversation({ workspaceId: w.id });
                          setOpenPopover(null);
                        }}
                        className={`w-full text-left px-3 py-2 rounded-xl text-xs transition-colors cursor-pointer ${
                          active
                            ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium'
                            : 'hover:bg-[var(--bg-surface-hover)] text-[var(--ink-primary)]'
                        }`}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="truncate">{w.name}</span>
                          {active && <Check className="w-3.5 h-3.5 shrink-0" />}
                        </div>
                        <div className="text-[10.5px] font-mono-code text-[var(--ink-muted)] truncate">{w.rootPath}</div>
                      </button>
                    );
                  })}
                </div>
              </motion.div>
            )}

            {openPopover === 'persona' && (
              <motion.div
                initial={{ opacity: 0, y: 10, scale: 0.98 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: 8, scale: 0.98 }}
                transition={LUXURY_SPRING}
                className="absolute bottom-full right-24 mb-2.5 w-72 rounded-2xl atelier-glass border border-[var(--border-strong)] p-2.5 shadow-2xl z-30 space-y-1"
              >
                <div className="px-2.5 py-1.5 border-b border-[var(--border-soft)] mb-1">
                  <span className="eyebrow">PERSONA</span>
                </div>
                {personas.map((p) => {
                  const active = p.id === currentPersonaId;
                  return (
                    <button
                      key={p.id}
                      type="button"
                      onClick={() => {
                        void onPatchConversation({ personaId: p.id });
                        setOpenPopover(null);
                      }}
                      className={`w-full flex items-center gap-2.5 px-2.5 py-2 rounded-xl text-left text-xs transition-colors cursor-pointer ${
                        active
                          ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium'
                          : 'hover:bg-[var(--bg-surface-hover)] text-[var(--ink-primary)]'
                      }`}
                    >
                      <img
                        src={getPersonaArtwork(p)}
                        alt={p.name}
                        className="w-8 h-8 rounded-lg object-cover shrink-0"
                      />
                      <div className="min-w-0 flex-1">
                        <div className="truncate">{p.name}</div>
                        <div className="text-[10.5px] text-[var(--ink-muted)] truncate">{p.tagline}</div>
                      </div>
                    </button>
                  );
                })}
              </motion.div>
            )}

            {openPopover === 'rag' && (
              <motion.div
                initial={{ opacity: 0, y: 10, scale: 0.98 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: 8, scale: 0.98 }}
                transition={LUXURY_SPRING}
                className="absolute bottom-full right-6 mb-2.5 w-76 rounded-2xl atelier-glass border border-[var(--border-strong)] p-2.5 shadow-2xl z-30 space-y-1"
              >
                <div className="px-2.5 py-1.5 border-b border-[var(--border-soft)] flex items-center justify-between mb-1">
                  <span className="eyebrow">KNOWLEDGE SCOPE</span>
                  <button
                    type="button"
                    onClick={() => setEnableRag((v) => !v)}
                    className={`text-[11px] font-medium cursor-pointer ${enableRag ? 'text-[var(--sage)]' : 'text-[var(--ink-muted)]'}`}
                  >
                    {enableRag ? '已开启' : '已关闭'}
                  </button>
                </div>
                <div className="px-2.5 py-1 text-[11px] text-[var(--ink-muted)] leading-relaxed">
                  {!enableRag
                    ? '本轮不检索知识库。'
                    : currentRagIds.length === 0
                      ? '自动模式：检索全局知识集合与当前工作区关联集合。'
                      : `已指定 ${currentRagIds.length} 个知识集合。`}
                </div>
                {ragCollections.length === 0 ? (
                  <div className="px-2.5 py-3 text-xs text-[var(--ink-muted)]">尚未建立知识库集合。</div>
                ) : (
                  ragCollections.map((col) => {
                    const checked = currentRagIds.includes(col.id);
                    return (
                      <label
                        key={col.id}
                        className="flex items-center justify-between gap-2 px-2.5 py-2 rounded-xl hover:bg-[var(--bg-surface-hover)] text-xs cursor-pointer"
                      >
                        <span className="flex items-center gap-2 min-w-0">
                          <input
                            type="checkbox"
                            checked={checked}
                            onChange={() => void toggleRagCollection(col.id)}
                            className="accent-[var(--accent)]"
                          />
                          <span className="truncate text-[var(--ink-primary)]">{col.name}</span>
                        </span>
                        <span className="text-[10.5px] font-mono-code text-[var(--ink-muted)]">
                          {col.documentCount ?? 0}
                        </span>
                      </label>
                    );
                  })
                )}
              </motion.div>
            )}
          </AnimatePresence>

          {/* Clean Hardware-Grade Floating Composer — Hairline Control Strip */}
          <div className="atelier-composer rounded-[22px] px-5 pt-3.5 pb-2.5">
            <textarea
              ref={textareaRef}
              rows={2}
              value={inputValue}
              onChange={(e) => onInputChange(e.target.value)}
              onKeyDown={(e) => {
                if (e.nativeEvent.isComposing || e.keyCode === 229) return;
                if (e.key === 'Enter' && !e.shiftKey) {
                  e.preventDefault();
                  void handleSend();
                }
              }}
              placeholder={
                currentWorkspace
                  ? `向 A1ex 下达指令（工作区：${currentWorkspace.name}）…`
                  : '输入你的想法、代码任务、定时安排或 /meow…'
              }
              className="w-full resize-none bg-transparent py-0.5 text-[15px] leading-relaxed text-[var(--ink-primary)] placeholder:text-[var(--ink-muted)] focus:outline-none max-h-44"
            />

            <div className="mt-2.5 pt-2.5 border-t border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-0.5">
                <button
                  type="button"
                  disabled={streaming}
                  onClick={() => setOpenPopover((p) => (p === 'model' ? null : 'model'))}
                  className="inline-flex items-center gap-1.5 rounded-lg px-2 py-1.5 text-[12px] font-medium text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] disabled:opacity-45 transition-colors cursor-pointer"
                >
                  <Cpu className="w-3.5 h-3.5 text-[var(--accent)]" />
                  <span className="font-mono-code max-w-[130px] truncate">{currentModelId}</span>
                  <ChevronDown className="w-3 h-3 text-[var(--ink-muted)]" />
                </button>

                <span className="w-px h-3.5 bg-[var(--border-soft)] mx-0.5" />

                <button
                  type="button"
                  disabled={streaming}
                  onClick={() => setOpenPopover((p) => (p === 'effort' ? null : 'effort'))}
                  title={supportedEfforts.length === 0 ? '当前模型不可调节思考强度' : '调整思考强度'}
                  className={`inline-flex items-center gap-1 rounded-lg px-2 py-1.5 text-[12px] transition-colors cursor-pointer disabled:opacity-45 ${
                    supportedEfforts.length === 0
                      ? 'text-[var(--ink-muted)] hover:bg-[var(--bg-surface-hover)]/60'
                      : currentReasoningEffort
                        ? 'text-[var(--indigo)] bg-[var(--indigo-soft)] font-medium'
                        : 'text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)]'
                  }`}
                >
                  <BrainCircuit className="w-3.5 h-3.5" />
                  <span>
                    {supportedEfforts.length === 0
                      ? '固定'
                      : currentReasoningEffort
                        ? REASONING_EFFORT_LABELS[currentReasoningEffort].short
                        : '思考默认'}
                  </span>
                </button>

                <span className="w-px h-3.5 bg-[var(--border-soft)] mx-0.5" />

                <button
                  type="button"
                  disabled={streaming}
                  onClick={() => {
                    setConfirmFullAuto(false);
                    setOpenPopover((p) => (p === 'approval' ? null : 'approval'));
                  }}
                  title="切换本会话的工具审批权限"
                  className="inline-flex items-center gap-1 rounded-lg px-2 py-1.5 text-[12px] font-medium text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] disabled:opacity-45 transition-colors cursor-pointer"
                >
                  <Shield
                    className={`w-3.5 h-3.5 ${
                      effectiveApprovalPolicy === 'FULL_AUTO'
                        ? 'text-[var(--accent)]'
                        : effectiveApprovalPolicy === 'AUTO_APPROVE_WORKSPACE'
                          ? 'text-[var(--sage)]'
                          : effectiveApprovalPolicy === 'READ_ONLY'
                            ? 'text-[var(--indigo)]'
                            : 'text-[var(--amber)]'
                    }`}
                  />
                  <span>{approvalMeta.shortLabel}</span>
                </button>

                <span className="w-px h-3.5 bg-[var(--border-soft)] mx-0.5" />

                <button
                  type="button"
                  disabled={streaming}
                  onClick={() => setOpenPopover((p) => (p === 'workspace' ? null : 'workspace'))}
                  className={`inline-flex items-center gap-1 rounded-lg px-2 py-1.5 text-[12px] transition-colors cursor-pointer disabled:opacity-45 ${
                    currentWorkspace
                      ? 'text-[var(--ink-primary)] font-medium hover:bg-[var(--bg-surface-hover)]'
                      : 'text-[var(--ink-muted)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)]'
                  }`}
                >
                  <FolderCode className="w-3.5 h-3.5" />
                  <span className="max-w-[90px] truncate">{currentWorkspace ? currentWorkspace.name : '工作区'}</span>
                </button>

                <button
                  type="button"
                  disabled={streaming}
                  onClick={() => setOpenPopover((p) => (p === 'persona' ? null : 'persona'))}
                  className="inline-flex items-center gap-1 rounded-lg px-2 py-1.5 text-[12px] text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] disabled:opacity-45 transition-colors cursor-pointer"
                >
                  <Sparkles className="w-3.5 h-3.5 text-[var(--brass)]" />
                  <span className="max-w-[64px] truncate">{currentPersona?.name ?? '人格'}</span>
                </button>

                <span className="w-px h-3.5 bg-[var(--border-soft)] mx-0.5" />

                <button
                  type="button"
                  disabled={streaming}
                  onClick={() => setOpenPopover((p) => (p === 'rag' ? null : 'rag'))}
                  title="查看或指定本轮 RAG 知识检索范围"
                  className={`inline-flex items-center gap-1 rounded-lg px-2 py-1.5 text-[11.5px] transition-colors cursor-pointer ${
                    !enableRag
                      ? 'text-[var(--ink-muted)] line-through opacity-75 hover:bg-[var(--bg-surface-hover)]'
                      : currentRagIds.length > 0
                        ? 'text-[var(--accent)] font-medium bg-[var(--accent-soft)]'
                        : 'text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)]'
                  }`}
                >
                  <BookOpen className="w-3.5 h-3.5" />
                  <span>{ragScopeLabel}</span>
                </button>

                <button
                  type="button"
                  onClick={() => setPlanMode((v) => !v)}
                  title="先输出结构化执行计划再分步执行"
                  className={`inline-flex items-center gap-1 rounded-lg px-2 py-1.5 text-[11.5px] transition-colors cursor-pointer ${
                    planMode
                      ? 'text-[var(--accent)] font-medium bg-[var(--accent-soft)]'
                      : 'text-[var(--ink-muted)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)]'
                  }`}
                >
                  <ListChecks className="w-3.5 h-3.5" />
                  <span className="hidden sm:inline">计划</span>
                </button>

                <button
                  type="button"
                  onClick={() => setEnableTools((v) => !v)}
                  title={enableTools ? '工具调用已启用，点击暂停' : '工具调用已关闭，点击启用'}
                  className={`inline-flex items-center gap-1 rounded-lg px-2 py-1.5 text-[11.5px] transition-colors cursor-pointer ${
                    enableTools
                      ? 'text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)]'
                      : 'text-[var(--crimson)] bg-[var(--crimson-soft)]'
                  }`}
                >
                  <Wrench className="w-3.5 h-3.5" />
                  <span className="hidden sm:inline">{enableTools ? '工具' : '关工具'}</span>
                </button>
              </div>

              {streaming && detail ? (
                <button
                  type="button"
                  onClick={() => void onCancelRun(detail.id)}
                  className="tactile-btn inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-xs font-medium bg-[var(--crimson)] text-white cursor-pointer"
                >
                  <Square className="w-3 h-3 fill-current" /> 停止生成
                </button>
              ) : (
                <button
                  type="button"
                  disabled={!inputValue.trim() || streaming || savingSettings}
                  onClick={() => void handleSend()}
                  className="tactile-btn inline-flex items-center justify-center w-9 h-9 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] disabled:opacity-25 cursor-pointer"
                  title={savingSettings ? '正在同步会话配置…' : '发送消息 (Enter)'}
                >
                  <ArrowUp className="w-4 h-4" />
                </button>
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
