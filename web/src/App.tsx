import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, MotionConfig, motion } from 'motion/react';
import type {
  ApprovalResolvedEvent,
  Briefing,
  ChatDraftConfig,
  Conversation,
  ConversationDetail,
  ConversationErrorBanner,
  LiveTurnState,
  ModelProfile,
  Persona,
  Plan,
  PlanStep,
  ProviderView,
  RagCitation,
  RagCollection,
  ReasoningEffort,
  RunApprovalPolicy,
  SystemHealth,
  ToolApprovalRequest,
  Workspace,
} from './types/api';
import { ApiRequestError, api } from './lib/api';
import { soundEngine } from './lib/sound';
import { Sidebar, type NavSection } from './components/Sidebar';
import { CommandPalette } from './components/CommandPalette';
import { OpeningCeremony } from './components/OpeningCeremony';
import { CatEasterEggOverlay, SanctuaryModal } from './components/SanctuaryModal';
import { EDITORIAL_EASE, PAGE_TRANSITION } from './components/MotionPrimitives';
import { ChatView } from './views/ChatView';
import { BriefingsView } from './views/BriefingsView';
import { WorkspaceView } from './views/WorkspaceView';
import { MemoryView } from './views/MemoryView';
import { RagView } from './views/RagView';
import { LifeView } from './views/LifeView';
import { SettingsView } from './views/SettingsView';

interface Toast {
  id: number;
  message: string;
  tone: 'info' | 'success' | 'error';
}

const VALID_SECTIONS: NavSection[] = ['chat', 'briefings', 'workspace', 'memory', 'rag', 'life', 'settings'];

function readInitialSection(): NavSection {
  if (typeof window === 'undefined') return 'chat';
  const seg = window.location.pathname.replace(/^\/+/, '').split('/')[0] as NavSection;
  return VALID_SECTIONS.includes(seg) ? seg : 'chat';
}

function makeClientRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `req_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 10)}`;
}

export const App: React.FC = () => {
  const [section, setSectionState] = useState<NavSection>(readInitialSection);
  const setSection = useCallback((next: NavSection) => {
    setSectionState(next);
    try {
      const target = next === 'chat' ? '/' : `/${next}`;
      if (window.location.pathname !== target) {
        window.history.replaceState(null, '', target);
      }
    } catch {
      // ignore
    }
  }, []);

  const [sidebarCollapsed, setSidebarCollapsed] = useState(false);
  const [dark, setDark] = useState<boolean>(() => {
    try {
      return localStorage.getItem('a1ex.theme') === 'dark';
    } catch {
      return false;
    }
  });
  const [soundOn, setSoundOn] = useState<boolean>(() => soundEngine.isEnabled());

  const [health, setHealth] = useState<SystemHealth | null>(null);
  const [providers, setProviders] = useState<ProviderView[]>([]);
  const [models, setModels] = useState<ModelProfile[]>([]);
  const [workspaces, setWorkspaces] = useState<Workspace[]>([]);
  const [personas, setPersonas] = useState<Persona[]>([]);
  const [ragCollections, setRagCollections] = useState<RagCollection[]>([]);
  const [briefings, setBriefings] = useState<Briefing[]>([]);
  const [plansSummary, setPlansSummary] = useState<Plan[]>([]);
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [activeConvId, setActiveConvId] = useState<string | null>(null);
  const [activeDetail, setActiveDetail] = useState<ConversationDetail | null>(null);
  const [pendingApprovals, setPendingApprovals] = useState<ToolApprovalRequest[]>([]);

  // Lifted multi-conversation streaming state, persistent error banners & per-conversation input drafts
  const [liveRuns, setLiveRuns] = useState<Record<string, LiveTurnState>>({});
  const [conversationErrors, setConversationErrors] = useState<Record<string, ConversationErrorBanner>>({});
  const [inputDrafts, setInputDrafts] = useState<Record<string, string>>({});
  const [savingSettings, setSavingSettings] = useState(false);
  const [scheduleRefreshTick, setScheduleRefreshTick] = useState(0);
  const [briefingNavPulse, setBriefingNavPulse] = useState(false);

  const abortMapRef = useRef<Map<string, AbortController>>(new Map());
  const runIdMapRef = useRef<Map<string, string>>(new Map());
  const activeConvIdRef = useRef<string | null>(null);
  const activeDetailRef = useRef<ConversationDetail | null>(null);
  const approvalFetchSeqRef = useRef(0);
  const patchChainRef = useRef<Promise<boolean>>(Promise.resolve(true));
  const pendingPatchCountRef = useRef(0);
  const chimedBriefingIdsRef = useRef<Set<string>>(new Set());

  // Welcome-screen draft configuration: 100% live & clickable on boot; explicitly preserves workspaceId: null
  const [draftConfig, setDraftConfig] = useState<ChatDraftConfig>({
    providerId: null,
    modelId: null,
    workspaceId: null,
    personaId: null,
    ragCollectionIds: [],
    approvalPolicy: null,
    reasoningEffort: null,
  });

  const [paletteOpen, setPaletteOpen] = useState(false);
  const [sanctuaryOpen, setSanctuaryOpen] = useState(false);
  const [catOpen, setCatOpen] = useState(false);
  const [toasts, setToasts] = useState<Toast[]>([]);

  useEffect(() => {
    activeConvIdRef.current = activeConvId;
  }, [activeConvId]);

  useEffect(() => {
    activeDetailRef.current = activeDetail;
  }, [activeDetail]);

  const pushToast = useCallback((message: string, tone: 'info' | 'success' | 'error' = 'info') => {
    const id = Date.now() + Math.random();
    setToasts((prev) => [...prev.slice(-3), { id, message, tone }]);
    window.setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 4500);
  }, []);

  const playBriefingChimeOnce = useCallback((briefingId?: string | null) => {
    if (briefingId) {
      if (chimedBriefingIdsRef.current.has(briefingId)) return;
      chimedBriefingIdsRef.current.add(briefingId);
      if (chimedBriefingIdsRef.current.size > 120) {
        const first = chimedBriefingIdsRef.current.values().next().value;
        if (first) chimedBriefingIdsRef.current.delete(first);
      }
    }
    soundEngine.playBriefingChime();
  }, []);

  const summonCat = useCallback(() => {
    soundEngine.playPurrChime();
    setCatOpen(true);
  }, []);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setPaletteOpen((v) => !v);
      } else if ((e.ctrlKey || e.metaKey) && e.shiftKey && e.key.toLowerCase() === 'm') {
        e.preventDefault();
        summonCat();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [summonCat]);

  useEffect(() => {
    document.documentElement.classList.toggle('dark', dark);
    try {
      localStorage.setItem('a1ex.theme', dark ? 'dark' : 'light');
    } catch {
      // ignore
    }
  }, [dark]);

  const validateEffortForModel = useCallback(
    (providerId: string | null | undefined, modelId: string | null | undefined, effort: ReasoningEffort | null | undefined): ReasoningEffort | null => {
      if (!effort || !providerId || !modelId) return null;
      const profile = models.find((m) => m.providerId === providerId && m.modelId === modelId);
      const allowed = profile?.supportedReasoningEfforts ?? [];
      return allowed.includes(effort) ? effort : null;
    },
    [models],
  );

  const refreshProviders = useCallback(async () => {
    const [p, m] = await Promise.all([
      api.listProviders().catch(() => ({ items: [] })),
      api.listModels().catch(() => ({ items: [] })),
    ]);
    setProviders(p.items);
    setModels(m.items);
  }, []);

  const refreshWorkspaces = useCallback(async () => {
    const res = await api.listWorkspaces().catch(() => ({ items: [] }));
    setWorkspaces(res.items);
  }, []);

  const refreshPersonas = useCallback(async () => {
    const res = await api.listPersonas().catch(() => ({ items: [] }));
    setPersonas(res.items);
  }, []);

  const refreshRagCollections = useCallback(async () => {
    const res = await api.listRagCollections().catch(() => ({ items: [] }));
    setRagCollections(res.items);
  }, []);

  const refreshBriefings = useCallback(async () => {
    const res = await api.listBriefings().catch(() => ({ items: [] }));
    setBriefings(res.items);
  }, []);

  const refreshPlansSummary = useCallback(async () => {
    const res = await api.listPlans().catch(() => ({ items: [] }));
    setPlansSummary(res.items);
  }, []);

  // Guard against out-of-order stale approval responses AND reconcile live.approvals missing from active set
  const refreshApprovals = useCallback(async () => {
    const seq = ++approvalFetchSeqRef.current;
    try {
      const res = await api.pendingApprovals();
      if (seq !== approvalFetchSeqRef.current) return;
      setPendingApprovals(res.items);
      const activeIds = new Set(res.items.map((a) => a.id));
      setLiveRuns((prev) => {
        let changed = false;
        const next: Record<string, LiveTurnState> = {};
        for (const [cid, state] of Object.entries(prev)) {
          let subChanged = false;
          const nextApprovals = state.approvals.map((a) => {
            if (!a.resolved && a.approvalId && !activeIds.has(a.approvalId)) {
              subChanged = true;
              return { ...a, resolved: 'EXPIRED' as const };
            }
            return a;
          });
          if (subChanged) {
            changed = true;
            next[cid] = { ...state, approvals: nextApprovals };
          } else {
            next[cid] = state;
          }
        }
        return changed ? next : prev;
      });
    } catch {
      // silent retry on next event
    }
  }, []);

  const refreshConversations = useCallback(async () => {
    const res = await api.listConversations().catch(() => ({ items: [] }));
    setConversations(res.items);
  }, []);

  const loadConversationDetail = useCallback(
    async (id: string, switchFocus = true) => {
      try {
        const d = await api.getConversation(id);
        if (switchFocus || activeConvIdRef.current === id) {
          setActiveDetail(d);
          setActiveConvId(id);
        }
      } catch (e) {
        pushToast((e as Error).message, 'error');
      }
    },
    [pushToast],
  );

  // Initial bootstrap — parallel non-blocking fetch so controls are instant
  useEffect(() => {
    void (async () => {
      await Promise.all([
        api.health().then(setHealth).catch(() => undefined),
        refreshProviders(),
        refreshWorkspaces(),
        refreshPersonas(),
        refreshRagCollections(),
        refreshBriefings(),
        refreshPlansSummary(),
        refreshApprovals(),
        refreshConversations(),
      ]);
    })();
  }, [
    refreshProviders,
    refreshWorkspaces,
    refreshPersonas,
    refreshRagCollections,
    refreshBriefings,
    refreshPlansSummary,
    refreshApprovals,
    refreshConversations,
  ]);

  // Subscribe to real-time global notifications SSE (briefings / alarms / approvals / approval_resolved)
  useEffect(() => {
    const es = new EventSource('/api/v1/events/notifications');
    es.onopen = () => {
      void refreshApprovals();
    };
    es.addEventListener('briefing', (e) => {
      void refreshBriefings();
      setScheduleRefreshTick((v) => v + 1);
      try {
        const data = JSON.parse((e as MessageEvent).data) as { id?: string; briefingId?: string; title?: string };
        playBriefingChimeOnce(data.briefingId ?? data.id ?? null);
        pushToast(`收到新简报：${data.title || '主动推送已送达'}`, 'info');
      } catch {
        playBriefingChimeOnce(null);
        pushToast('收到新的主动推送简报', 'info');
      }
    });
    es.addEventListener('alarm', (e) => {
      soundEngine.playAlarmChime();
      try {
        const data = JSON.parse((e as MessageEvent).data) as { title?: string };
        pushToast(`闹钟提醒：${data.title || '时间到了！'}`, 'info');
      } catch {
        pushToast('闹钟提醒已触发！', 'info');
      }
    });
    es.addEventListener('approval', () => {
      soundEngine.playApprovalChime();
      void refreshApprovals();
    });
    es.addEventListener('approval_resolved', (e) => {
      try {
        const payload = JSON.parse((e as MessageEvent).data) as ApprovalResolvedEvent;
        if (payload?.approvalId) {
          setPendingApprovals((prev) => prev.filter((a) => a.id !== payload.approvalId));
          setLiveRuns((prev) => {
            const target = prev[payload.conversationId];
            if (!target) return prev;
            return {
              ...prev,
              [payload.conversationId]: {
                ...target,
                approvals: target.approvals.map((a) =>
                  a.approvalId === payload.approvalId ? { ...a, resolved: payload.status } : a,
                ),
              },
            };
          });
        }
      } catch {
        // ignore malformed payload
      }
      void refreshApprovals();
    });
    es.onerror = () => {
      // Browser EventSource reconnects automatically; onopen will re-sync pending approvals
    };
    return () => es.close();
  }, [refreshBriefings, refreshApprovals, playBriefingChimeOnce, pushToast]);

  const handleNewConversation = useCallback(() => {
    setActiveConvId(null);
    setActiveDetail(null);
    // Reset high-privilege policy and context bindings so FULL_AUTO / workspace / RAG never leak into new conversations
    setDraftConfig((prev) => ({
      ...prev,
      workspaceId: null,
      ragCollectionIds: [],
      approvalPolicy: null,
    }));
    setSection('chat');
  }, [setSection]);

  const handleEnsureConversation = useCallback(
    async (firstPrompt: string): Promise<ConversationDetail | null> => {
      try {
        const defProv =
          providers.find((p) => p.id === draftConfig.providerId) ??
          providers.find((p) => p.isDefault) ??
          providers[0];
        const targetProviderId = defProv?.id ?? 'deepseek';
        const targetModelId = draftConfig.modelId || defProv?.defaultModel || 'deepseek-chat';
        const safeEffort = validateEffortForModel(targetProviderId, targetModelId, draftConfig.reasoningEffort);
        const defPersona =
          personas.find((p) => p.id === draftConfig.personaId) ??
          personas.find((p) => p.isDefault) ??
          personas[0];
        const title = firstPrompt.slice(0, 26) + (firstPrompt.length > 26 ? '…' : '');
        const created = await api.createConversation({
          title,
          providerId: targetProviderId,
          modelId: targetModelId,
          personaId: defPersona?.id ?? null,
          workspaceId: draftConfig.workspaceId, // explicitly preserve null unless user chose one
          ragCollectionIds: draftConfig.ragCollectionIds,
          approvalPolicy: draftConfig.approvalPolicy,
          reasoningEffort: safeEffort,
        });
        // Clear high-privilege & context bindings on draft for subsequent new conversations
        setDraftConfig((prev) => ({
          ...prev,
          workspaceId: null,
          ragCollectionIds: [],
          approvalPolicy: null,
        }));
        await refreshConversations();
        const d = await api.getConversation(created.id);
        setActiveDetail(d);
        setActiveConvId(created.id);
        return d;
      } catch (e) {
        pushToast((e as Error).message, 'error');
        return null;
      }
    },
    [draftConfig, personas, providers, pushToast, refreshConversations, validateEffortForModel],
  );

  const handleDeleteConversation = useCallback(
    async (id: string) => {
      try {
        await api.deleteConversation(id);
        if (activeConvIdRef.current === id) {
          setActiveConvId(null);
          setActiveDetail(null);
        }
        setConversationErrors((prev) => {
          if (!prev[id]) return prev;
          const next = { ...prev };
          delete next[id];
          return next;
        });
        setInputDrafts((prev) => {
          if (!prev[id]) return prev;
          const next = { ...prev };
          delete next[id];
          return next;
        });
        await refreshConversations();
      } catch (e) {
        pushToast((e as Error).message, 'error');
      }
    },
    [pushToast, refreshConversations],
  );

  // Serialized conversation settings PATCH: clears incompatible reasoningEffort on model switch & locks send while saving
  const handlePatchConversation = useCallback(
    async (patch: Record<string, unknown>): Promise<boolean> => {
      const convId = activeConvIdRef.current;
      const modelChanged =
        Object.prototype.hasOwnProperty.call(patch, 'providerId') ||
        Object.prototype.hasOwnProperty.call(patch, 'modelId');

      if (!convId) {
        setDraftConfig((prev) => {
          const nextProv = Object.prototype.hasOwnProperty.call(patch, 'providerId')
            ? ((patch.providerId as string | null) ?? null)
            : prev.providerId;
          const nextModel = Object.prototype.hasOwnProperty.call(patch, 'modelId')
            ? ((patch.modelId as string | null) ?? null)
            : prev.modelId;
          const nextEffort = Object.prototype.hasOwnProperty.call(patch, 'reasoningEffort')
            ? ((patch.reasoningEffort as ReasoningEffort | null) ?? null)
            : modelChanged
              ? validateEffortForModel(nextProv, nextModel, prev.reasoningEffort)
              : prev.reasoningEffort;

          return {
            ...prev,
            providerId: nextProv,
            modelId: nextModel,
            workspaceId: Object.prototype.hasOwnProperty.call(patch, 'workspaceId')
              ? ((patch.workspaceId as string | null) ?? null)
              : prev.workspaceId,
            personaId: Object.prototype.hasOwnProperty.call(patch, 'personaId')
              ? ((patch.personaId as string | null) ?? null)
              : prev.personaId,
            ragCollectionIds: Object.prototype.hasOwnProperty.call(patch, 'ragCollectionIds')
              ? ((patch.ragCollectionIds as string[]) ?? [])
              : prev.ragCollectionIds,
            approvalPolicy: Object.prototype.hasOwnProperty.call(patch, 'approvalPolicy')
              ? ((patch.approvalPolicy as RunApprovalPolicy | null) ?? null)
              : prev.approvalPolicy,
            reasoningEffort: nextEffort,
          };
        });
        return true;
      }

      const normalizedPatch: Record<string, unknown> = { ...patch };
      if (modelChanged && !Object.prototype.hasOwnProperty.call(normalizedPatch, 'reasoningEffort')) {
        const cur = activeDetailRef.current;
        const targetProv = (normalizedPatch.providerId as string | undefined) ?? cur?.providerId;
        const targetModel = (normalizedPatch.modelId as string | undefined) ?? cur?.modelId;
        const validated = validateEffortForModel(targetProv, targetModel, cur?.reasoningEffort ?? null);
        if (validated !== (cur?.reasoningEffort ?? null)) {
          normalizedPatch.reasoningEffort = validated;
        }
      }

      pendingPatchCountRef.current += 1;
      setSavingSettings(true);

      const task = patchChainRef.current.then(async () => {
        try {
          await api.patchConversation(convId, normalizedPatch);
          await Promise.all([loadConversationDetail(convId, false), refreshConversations()]);
          return true;
        } catch (e) {
          pushToast(`保存会话配置失败：${(e as Error).message}`, 'error');
          return false;
        } finally {
          pendingPatchCountRef.current = Math.max(0, pendingPatchCountRef.current - 1);
          if (pendingPatchCountRef.current === 0) {
            setSavingSettings(false);
          }
        }
      });

      patchChainRef.current = task.catch(() => false);
      return task;
    },
    [loadConversationDetail, pushToast, refreshConversations, validateEffortForModel],
  );

  // Capture exact controller & runId at cancel start so slow responses can NEVER abort a subsequent run
  const handleCancelRun = useCallback(
    async (conversationId: string) => {
      const capturedController = abortMapRef.current.get(conversationId) ?? null;
      const capturedRunId = runIdMapRef.current.get(conversationId) ?? liveRuns[conversationId]?.runId ?? null;

      // Immediately scrub pending approvals for this captured run/conversation so banner vanishes at once
      setPendingApprovals((prev) =>
        prev.filter((a) => a.conversationId !== conversationId && (!capturedRunId || a.runId !== capturedRunId)),
      );
      setLiveRuns((prev) => {
        const cur = prev[conversationId];
        if (!cur || (capturedRunId && cur.runId !== capturedRunId)) return prev;
        return {
          ...prev,
          [conversationId]: {
            ...cur,
            approvals: cur.approvals.map((a) => (a.resolved ? a : { ...a, resolved: 'CANCELLED' })),
          },
        };
      });

      if (capturedRunId) {
        try {
          await Promise.race([
            api.cancelRun(capturedRunId),
            new Promise<void>((resolve) => window.setTimeout(resolve, 2500)),
          ]);
        } catch (e) {
          if (!(e instanceof ApiRequestError && (e.status === 404 || e.status === 409))) {
            pushToast(`取消请求返回异常：${(e as Error).message}`, 'error');
          }
        }
      }

      if (capturedController) {
        capturedController.abort();
      }
      await refreshApprovals();
    },
    [liveRuns, pushToast, refreshApprovals],
  );

  const handleDecideApproval = useCallback(
    async (approvalId: string, approved: boolean, rememberForSession = false) => {
      const markLiveApproval = (status: 'APPROVED' | 'DENIED' | 'EXPIRED') => {
        setLiveRuns((prev) => {
          const next: Record<string, LiveTurnState> = {};
          for (const [cid, state] of Object.entries(prev)) {
            next[cid] = {
              ...state,
              approvals: state.approvals.map((a) =>
                a.approvalId === approvalId ? { ...a, resolved: status } : a,
              ),
            };
          }
          return next;
        });
      };

      try {
        await api.decideApproval(approvalId, { approved, rememberForSession });
        setPendingApprovals((prev) => prev.filter((a) => a.id !== approvalId));
        markLiveApproval(approved ? 'APPROVED' : 'DENIED');
        soundEngine.playSoftTick();
        await refreshApprovals();
      } catch (e) {
        if (e instanceof ApiRequestError && (e.status === 404 || e.status === 409)) {
          setPendingApprovals((prev) => prev.filter((a) => a.id !== approvalId));
          markLiveApproval('EXPIRED');
          pushToast('该审批请求已失效或被取消，已自动清理', 'info');
          await refreshApprovals();
        } else {
          pushToast((e as Error).message, 'error');
        }
      }
    },
    [pushToast, refreshApprovals],
  );

  const handleStartTurn = useCallback(
    async (params: {
      conversationId?: string | null;
      content: string;
      planMode: boolean;
      enableTools: boolean;
      enableRag: boolean;
    }): Promise<boolean> => {
      const content = params.content.trim();
      if (!content) return false;

      // Local Easter egg: /meow summons Kyoto Ceramic Cat without hitting LLM
      if (content.toLowerCase() === '/meow' || content === '喵' || content === '/cat') {
        summonCat();
        return true;
      }

      // Wait for any in-flight PATCH settings save before sending so stale policies never execute!
      if (pendingPatchCountRef.current > 0) {
        const ok = await patchChainRef.current;
        if (!ok) {
          pushToast('会话配置尚未保存成功，已阻止本次发送', 'error');
          return false;
        }
      }

      let targetId = params.conversationId ?? activeConvIdRef.current;
      if (!targetId) {
        const created = await handleEnsureConversation(content);
        if (!created) return false;
        targetId = created.id;
      }

      if (abortMapRef.current.has(targetId)) {
        pushToast('当前会话正在执行中，请先等待完成或停止生成', 'info');
        return false;
      }

      const convId = targetId;
      // Clear any previous error banner on this conversation once a new turn begins
      setConversationErrors((prev) => {
        if (!prev[convId]) return prev;
        const next = { ...prev };
        delete next[convId];
        return next;
      });

      const controller = new AbortController();
      abortMapRef.current.set(convId, controller);
      const clientRequestId = makeClientRequestId();
      runIdMapRef.current.set(convId, clientRequestId);

      let hadToolMutation = false;
      let scheduleCreated = false;
      let receivedStreamError = false;

      setLiveRuns((prev) => ({
        ...prev,
        [convId]: {
          conversationId: convId,
          runId: clientRequestId,
          userContent: content,
          thinking: '',
          content: '',
          tools: [],
          approvals: [],
          planSteps: [],
          citations: [],
          extractedMemories: [],
          errorBanner: null,
        },
      }));

      try {
        await api.streamMessage(
          convId,
          {
            content,
            planMode: params.planMode,
            enableTools: params.enableTools,
            enableRag: params.enableRag,
            // Conversation-persisted approvalPolicy & reasoningEffort govern this run (no stale client override!)
            clientRequestId,
          },
          ({ event, data }) => {
            if (event === 'run_started' && data.runId) {
              runIdMapRef.current.set(convId, String(data.runId));
            } else if (event === 'approval_required') {
              void refreshApprovals();
            } else if (event === 'tool_call_result') {
              const risk = String(data.riskLevel ?? '');
              const tName = String(data.toolName ?? '');
              if (Boolean(data.success) && (risk !== 'READ_ONLY' || tName.includes('write') || tName.includes('schedule') || tName.includes('plan'))) {
                hadToolMutation = true;
              }
              if (Boolean(data.success) && tName === 'manage_schedule') {
                scheduleCreated = true;
              }
            } else if (event === 'context_compacted') {
              pushToast(
                `已自动压缩上下文：${data.beforeTokens} → ${data.afterTokens} tokens`,
                'info',
              );
            } else if (event === 'error') {
              const code = String(data.code ?? 'RUN_FAILED');
              if (code !== 'CANCELLED') {
                receivedStreamError = true;
                const msg = String(data.message ?? '模型执行发生错误');
                const banner: ConversationErrorBanner = {
                  runId: runIdMapRef.current.get(convId) ?? clientRequestId,
                  code,
                  message: msg,
                  stage: data.stage ? String(data.stage) : undefined,
                  httpStatus: typeof data.httpStatus === 'number' ? data.httpStatus : null,
                  retryable: Boolean(data.retryable),
                  userContent: content,
                  hadToolMutation,
                };
                setConversationErrors((prev) => ({ ...prev, [convId]: banner }));
                pushToast(msg, 'error');
              }
            }

            setLiveRuns((prev) => {
              const cur = prev[convId];
              if (!cur) return prev;
              let updated: LiveTurnState = cur;
              switch (event) {
                case 'run_started':
                  updated = {
                    ...cur,
                    runId: String(data.runId ?? cur.runId ?? ''),
                    effectiveApprovalPolicy:
                      (data.approvalPolicy as RunApprovalPolicy | undefined) ?? cur.effectiveApprovalPolicy,
                    effectiveReasoningEffort:
                      (data.reasoningEffort as ReasoningEffort | null | undefined) ?? cur.effectiveReasoningEffort,
                  };
                  break;
                case 'thinking':
                  updated = { ...cur, thinking: cur.thinking + String(data.delta ?? '') };
                  break;
                case 'token':
                  updated = { ...cur, content: cur.content + String(data.delta ?? '') };
                  break;
                case 'plan_update':
                  updated = { ...cur, planSteps: (data.steps as PlanStep[]) ?? [] };
                  break;
                case 'tool_call_start':
                  updated = {
                    ...cur,
                    tools: [
                      ...cur.tools,
                      {
                        callId: String(data.callId ?? ''),
                        toolName: String(data.toolName ?? ''),
                        argumentsJson: String(data.argumentsJson ?? '{}'),
                        riskLevel: String(data.riskLevel ?? 'READ_ONLY'),
                        success: true,
                        outputPreview: '',
                        durationMs: 0,
                        approvalWaitMs: 0,
                        pending: true,
                      },
                    ],
                  };
                  break;
                case 'approval_required': {
                  const approvalId = String(data.approvalId ?? '');
                  if (cur.approvals.some((a) => a.approvalId === approvalId)) break;
                  updated = {
                    ...cur,
                    approvals: [
                      ...cur.approvals,
                      {
                        approvalId,
                        runId: String(data.runId ?? cur.runId ?? ''),
                        callId: String(data.callId ?? ''),
                        toolName: String(data.toolName ?? ''),
                        summary: String(data.summary ?? ''),
                        argumentsJson: String(data.argumentsJson ?? '{}'),
                        riskLevel: String(data.riskLevel ?? 'MUTATING'),
                      },
                    ],
                  };
                  break;
                }
                case 'tool_call_result':
                  updated = {
                    ...cur,
                    tools: cur.tools.map((t) =>
                      t.callId === String(data.callId ?? '')
                        ? {
                            ...t,
                            pending: false,
                            success: Boolean(data.success),
                            outputPreview: String(data.outputPreview ?? ''),
                            durationMs: Number(data.durationMs ?? 0),
                            approvalWaitMs: Number(data.approvalWaitMs ?? 0),
                          }
                        : t,
                    ),
                  };
                  break;
                case 'rag_citations':
                  updated = { ...cur, citations: (data.citations as RagCitation[]) ?? [] };
                  break;
                case 'memory_extracted':
                  updated = {
                    ...cur,
                    extractedMemories: (data.items as Array<{ layer: string; content: string }>) ?? [],
                  };
                  break;
                default:
                  return prev;
              }
              return { ...prev, [convId]: updated };
            });
          },
          controller.signal,
          (headerRunId) => {
            runIdMapRef.current.set(convId, headerRunId);
            setLiveRuns((prev) => {
              const cur = prev[convId];
              if (!cur) return prev;
              return { ...prev, [convId]: { ...cur, runId: headerRunId } };
            });
          },
        );
      } catch (e) {
        if ((e as Error).name !== 'AbortError' && !receivedStreamError) {
          const err = e as Error;
          const status = e instanceof ApiRequestError ? e.status : null;
          const code = (e instanceof ApiRequestError && e.code) ? e.code : 'STREAM_ERROR';
          setConversationErrors((prev) => ({
            ...prev,
            [convId]: {
              runId: runIdMapRef.current.get(convId) ?? clientRequestId,
              code,
              message: err.message || '模型请求失败',
              httpStatus: status,
              retryable: status === 429 || status === 502 || status === 503 || status === 504 || code === 'STREAM_TRUNCATED',
              userContent: content,
              hadToolMutation,
            },
          }));
          pushToast(err.message, 'error');
        }
      } finally {
        if (abortMapRef.current.get(convId) === controller) {
          abortMapRef.current.delete(convId);
        }
        const endedRunId = runIdMapRef.current.get(convId);
        if (endedRunId === clientRequestId || abortMapRef.current.get(convId) === undefined) {
          runIdMapRef.current.delete(convId);
        }
        setLiveRuns((prev) => {
          const next = { ...prev };
          delete next[convId];
          return next;
        });
        if (endedRunId) {
          setPendingApprovals((prev) => prev.filter((a) => a.runId !== endedRunId));
        }
        if (scheduleCreated) {
          setScheduleRefreshTick((v) => v + 1);
          setBriefingNavPulse(true);
          window.setTimeout(() => setBriefingNavPulse(false), 3200);
        }
        await Promise.all([
          refreshConversations(),
          refreshApprovals(),
          refreshPlansSummary(),
          activeConvIdRef.current === convId ? loadConversationDetail(convId, false) : Promise.resolve(),
        ]);
      }
      return true;
    },
    [handleEnsureConversation, loadConversationDetail, pushToast, refreshApprovals, refreshConversations, refreshPlansSummary, summonCat],
  );

  const streamingConvIds = useMemo(() => new Set(Object.keys(liveRuns)), [liveRuns]);
  const anyStreaming = streamingConvIds.size > 0;
  const activeLive = activeConvId ? liveRuns[activeConvId] ?? null : null;
  const activeError = activeConvId ? conversationErrors[activeConvId] ?? null : null;
  const unreadBriefings = briefings.filter((b) => b.unread).length;

  const activeRouteLabel = useMemo(() => {
    const provId = activeDetail?.providerId ?? draftConfig.providerId ?? providers.find((p) => p.isDefault)?.id ?? providers[0]?.id;
    const prov = providers.find((p) => p.id === provId) ?? providers[0];
    if (!prov) return 'SQLite WAL · Java 21';
    const isLocal = prov.authMode === 'LOCAL_NONE' || prov.providerType === 'OLLAMA';
    return `${isLocal ? '本机推理' : '云端模型'} · ${prov.displayName}`;
  }, [activeDetail, draftConfig.providerId, providers]);

  const draftInputKey = activeConvId ?? '__new__';
  const currentDraftInput = inputDrafts[draftInputKey] ?? '';

  const remainingPlanSummary = useMemo(() => {
    const unfinished = plansSummary
      .map((p) => ({
        title: p.title,
        left: p.items.filter((i) => !i.done).length,
      }))
      .filter((p) => p.left > 0);
    return unfinished[0] ?? null;
  }, [plansSummary]);

  return (
    <MotionConfig reducedMotion="user">
      <div className="paper-grain atelier-canvas h-screen w-screen flex overflow-hidden text-[var(--ink-primary)] relative">
        <OpeningCeremony />

        <Sidebar
          section={section}
          onSelectSection={setSection}
          collapsed={sidebarCollapsed}
          onToggleCollapse={() => setSidebarCollapsed((v) => !v)}
          conversations={conversations}
          activeConversationId={activeConvId}
          streamingConvIds={streamingConvIds}
          onSelectConversation={(id) => void loadConversationDetail(id, true)}
          onNewConversation={handleNewConversation}
          onDeleteConversation={(id) => void handleDeleteConversation(id)}
          unreadBriefings={unreadBriefings}
          pendingApprovals={pendingApprovals}
          streaming={anyStreaming}
          dark={dark}
          onToggleDark={() => setDark((v) => !v)}
          soundOn={soundOn}
          onToggleSound={() => {
            const next = !soundOn;
            setSoundOn(next);
            soundEngine.setEnabled(next);
            if (next) soundEngine.playSoftTick();
          }}
          healthStatus={health?.status ?? 'CONNECTING'}
          activeRouteLabel={activeRouteLabel}
          briefingPulse={briefingNavPulse}
          onJumpToApproval={(convId) => {
            setSection('chat');
            void loadConversationDetail(convId, true);
          }}
          onOpenPalette={() => setPaletteOpen(true)}
          onOpenSanctuary={() => setSanctuaryOpen(true)}
        />

        <main className="relative z-10 flex-1 min-w-0 h-full overflow-hidden">
          <AnimatePresence mode="wait">
            <motion.div
              key={section}
              initial={PAGE_TRANSITION.initial}
              animate={PAGE_TRANSITION.animate}
              exit={PAGE_TRANSITION.exit}
              transition={PAGE_TRANSITION.transition}
              className="h-full w-full"
            >
              {section === 'chat' && (
                <ChatView
                  detail={activeDetail}
                  draftConfig={draftConfig}
                  providers={providers}
                  models={models}
                  workspaces={workspaces}
                  personas={personas}
                  ragCollections={ragCollections}
                  pendingApprovals={pendingApprovals}
                  live={activeLive}
                  errorBanner={activeError}
                  inputValue={currentDraftInput}
                  onInputChange={(val) =>
                    setInputDrafts((prev) => ({ ...prev, [draftInputKey]: val }))
                  }
                  savingSettings={savingSettings}
                  unreadBriefings={unreadBriefings}
                  remainingPlanSummary={remainingPlanSummary}
                  onNavigateSection={setSection}
                  onDismissError={() => {
                    if (!activeConvId) return;
                    setConversationErrors((prev) => {
                      const next = { ...prev };
                      delete next[activeConvId];
                      return next;
                    });
                  }}
                  onStartTurn={handleStartTurn}
                  onCancelRun={handleCancelRun}
                  onDecideApproval={handleDecideApproval}
                  onReloadConversation={async (id) => {
                    await Promise.all([loadConversationDetail(id, false), refreshConversations()]);
                  }}
                  onSelectConversation={(id) => void loadConversationDetail(id, true)}
                  onPatchConversation={handlePatchConversation}
                  onRefreshWorkspaces={refreshWorkspaces}
                  onOpenSettings={() => setSection('settings')}
                  onOpenSanctuary={() => setSanctuaryOpen(true)}
                  onToast={pushToast}
                />
              )}
              {section === 'briefings' && (
                <BriefingsView
                  briefings={briefings}
                  providers={providers}
                  workspaces={workspaces}
                  scheduleRefreshTick={scheduleRefreshTick}
                  onPlayBriefingChimeOnce={playBriefingChimeOnce}
                  onRefreshBriefings={refreshBriefings}
                  onToast={pushToast}
                />
              )}
              {section === 'workspace' && (
                <WorkspaceView
                  workspaces={workspaces}
                  onRefreshWorkspaces={refreshWorkspaces}
                  onToast={pushToast}
                />
              )}
              {section === 'memory' && (
                <MemoryView
                  personas={personas}
                  workspaces={workspaces}
                  onRefreshPersonas={refreshPersonas}
                  onToast={pushToast}
                />
              )}
              {section === 'rag' && (
                <RagView
                  collections={ragCollections}
                  workspaces={workspaces}
                  onRefreshCollections={refreshRagCollections}
                  onToast={pushToast}
                />
              )}
              {section === 'life' && (
                <LifeView
                  onPlansChanged={() => void refreshPlansSummary()}
                  onToast={pushToast}
                />
              )}
              {section === 'settings' && (
                <SettingsView
                  providers={providers}
                  health={health}
                  onRefreshProviders={refreshProviders}
                  onToast={pushToast}
                />
              )}
            </motion.div>
          </AnimatePresence>
        </main>

        <CommandPalette
          open={paletteOpen}
          onClose={() => setPaletteOpen(false)}
          conversations={conversations}
          dark={dark}
          onSelectSection={setSection}
          onSelectConversation={(id) => void loadConversationDetail(id, true)}
          onNewConversation={handleNewConversation}
          onToggleDark={() => setDark((v) => !v)}
          onOpenSanctuary={() => setSanctuaryOpen(true)}
          onSummonCat={summonCat}
        />

        <SanctuaryModal
          open={sanctuaryOpen}
          onClose={() => setSanctuaryOpen(false)}
          onSummonCat={summonCat}
        />

        <CatEasterEggOverlay open={catOpen} onClose={() => setCatOpen(false)} />

        {/* Refined warm floating toast stack */}
        <div className="fixed bottom-5 right-5 z-50 space-y-2 pointer-events-none">
          <AnimatePresence>
            {toasts.map((t) => (
              <motion.div
                key={t.id}
                initial={{ opacity: 0, y: 12, scale: 0.96 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: 8, scale: 0.96 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                className={`pointer-events-auto rounded-2xl px-4 py-2.5 text-xs font-medium atelier-glass shadow-[var(--shadow-md)] border ${
                  t.tone === 'error'
                    ? 'border-[var(--crimson)]/40 text-[var(--crimson)]'
                    : t.tone === 'success'
                      ? 'border-[var(--sage)]/40 text-[var(--sage)]'
                      : 'border-[var(--border-strong)] text-[var(--ink-primary)]'
                }`}
              >
                {t.message}
              </motion.div>
            ))}
          </AnimatePresence>
        </div>
      </div>
    </MotionConfig>
  );
};

export default App;
