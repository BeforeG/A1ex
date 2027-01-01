import React, { useCallback, useEffect, useState } from 'react';
import type {
  Briefing,
  Conversation,
  ConversationDetail,
  ModelProfile,
  Persona,
  ProviderView,
  RagCollection,
  SystemHealth,
  ToolApprovalRequest,
  Workspace,
} from './types/api';
import { api } from './lib/api';
import { soundEngine } from './lib/sound';
import { Sidebar, type NavSection } from './components/Sidebar';
import { CommandPalette } from './components/CommandPalette';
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
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [activeConvId, setActiveConvId] = useState<string | null>(null);
  const [activeDetail, setActiveDetail] = useState<ConversationDetail | null>(null);
  const [pendingApprovals, setPendingApprovals] = useState<ToolApprovalRequest[]>([]);
  const [streaming, setStreaming] = useState(false);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [toasts, setToasts] = useState<Toast[]>([]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setPaletteOpen((v) => !v);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, []);

  const pushToast = useCallback((message: string, tone: 'info' | 'success' | 'error' = 'info') => {
    const id = Date.now() + Math.random();
    setToasts((prev) => [...prev.slice(-3), { id, message, tone }]);
    setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 4200);
  }, []);

  useEffect(() => {
    document.documentElement.classList.toggle('dark', dark);
    try {
      localStorage.setItem('a1ex.theme', dark ? 'dark' : 'light');
    } catch {
      // ignore
    }
  }, [dark]);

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

  const refreshApprovals = useCallback(async () => {
    const res = await api.pendingApprovals().catch(() => ({ items: [] }));
    setPendingApprovals(res.items);
  }, []);

  const refreshConversations = useCallback(async () => {
    const res = await api.listConversations().catch(() => ({ items: [] }));
    setConversations(res.items);
  }, []);

  const loadConversationDetail = useCallback(async (id: string) => {
    try {
      const d = await api.getConversation(id);
      setActiveDetail(d);
      setActiveConvId(id);
    } catch (e) {
      pushToast((e as Error).message, 'error');
    }
  }, [pushToast]);

  // Initial bootstrap
  useEffect(() => {
    void (async () => {
      try {
        setHealth(await api.health());
      } catch {
        // backend starting
      }
      await Promise.all([
        refreshProviders(),
        refreshWorkspaces(),
        refreshPersonas(),
        refreshRagCollections(),
        refreshBriefings(),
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
    refreshApprovals,
    refreshConversations,
  ]);

  // Subscribe to real-time global notifications SSE (briefings / alarms / approvals)
  useEffect(() => {
    const es = new EventSource('/api/v1/events/notifications');
    es.addEventListener('briefing', (e) => {
      soundEngine.playBriefingChime();
      void refreshBriefings();
      try {
        const data = JSON.parse((e as MessageEvent).data) as { title?: string };
        pushToast(`收到新简报：${data.title || '主动推送已送达'}`, 'info');
      } catch {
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
    es.onerror = () => {
      // Browser EventSource reconnects automatically
    };
    return () => es.close();
  }, [refreshBriefings, refreshApprovals, pushToast]);

  const handleNewConversation = async () => {
    try {
      const defProv = providers.find((p) => p.isDefault) ?? providers[0];
      const defPersona = personas.find((p) => p.isDefault) ?? personas[0];
      const created = await api.createConversation({
        title: '新对话',
        providerId: defProv?.id,
        modelId: defProv?.defaultModel,
        personaId: defPersona?.id ?? null,
        workspaceId: workspaces[0]?.id ?? null,
      });
      await refreshConversations();
      await loadConversationDetail(created.id);
    } catch (e) {
      pushToast((e as Error).message, 'error');
    }
  };

  const handleEnsureConversation = async (firstPrompt: string): Promise<ConversationDetail | null> => {
    try {
      const defProv = providers.find((p) => p.isDefault) ?? providers[0];
      const defPersona = personas.find((p) => p.isDefault) ?? personas[0];
      const title = firstPrompt.slice(0, 24) + (firstPrompt.length > 24 ? '…' : '');
      const created = await api.createConversation({
        title,
        providerId: defProv?.id,
        modelId: defProv?.defaultModel,
        personaId: defPersona?.id ?? null,
        workspaceId: workspaces[0]?.id ?? null,
      });
      await refreshConversations();
      const d = await api.getConversation(created.id);
      setActiveDetail(d);
      setActiveConvId(created.id);
      return d;
    } catch (e) {
      pushToast((e as Error).message, 'error');
      return null;
    }
  };

  const handleDeleteConversation = async (id: string) => {
    try {
      await api.deleteConversation(id);
      if (activeConvId === id) {
        setActiveConvId(null);
        setActiveDetail(null);
      }
      await refreshConversations();
    } catch (e) {
      pushToast((e as Error).message, 'error');
    }
  };

  const handlePatchConversation = async (patch: Record<string, unknown>) => {
    if (!activeConvId) return;
    try {
      await api.patchConversation(activeConvId, patch);
      await Promise.all([loadConversationDetail(activeConvId), refreshConversations()]);
    } catch (e) {
      pushToast((e as Error).message, 'error');
    }
  };

  const unreadBriefings = briefings.filter((b) => b.unread).length;

  return (
    <div className="h-screen w-screen flex overflow-hidden bg-[var(--bg-canvas)] text-[var(--ink-primary)]">
      <Sidebar
        section={section}
        onSelectSection={setSection}
        collapsed={sidebarCollapsed}
        onToggleCollapse={() => setSidebarCollapsed((v) => !v)}
        conversations={conversations}
        activeConversationId={activeConvId}
        onSelectConversation={(id) => void loadConversationDetail(id)}
        onNewConversation={() => void handleNewConversation()}
        onDeleteConversation={(id) => void handleDeleteConversation(id)}
        unreadBriefings={unreadBriefings}
        pendingApprovals={pendingApprovals.length}
        streaming={streaming}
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
      />

      <main className="flex-1 min-w-0 h-full overflow-hidden">
        {section === 'chat' && (
          <ChatView
            detail={activeDetail}
            providers={providers}
            models={models}
            workspaces={workspaces}
            personas={personas}
            ragCollections={ragCollections}
            pendingApprovals={pendingApprovals}
            streaming={streaming}
            onStreamingChange={setStreaming}
            onReloadConversation={async (id) => {
              await Promise.all([loadConversationDetail(id), refreshConversations()]);
            }}
            onEnsureConversation={handleEnsureConversation}
            onPatchConversation={handlePatchConversation}
            onOpenSettings={() => setSection('settings')}
            onRefreshApprovals={refreshApprovals}
            onToast={pushToast}
          />
        )}
        {section === 'briefings' && (
          <BriefingsView
            briefings={briefings}
            providers={providers}
            workspaces={workspaces}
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
        {section === 'life' && <LifeView onToast={pushToast} />}
        {section === 'settings' && (
          <SettingsView
            providers={providers}
            health={health}
            onRefreshProviders={refreshProviders}
            onToast={pushToast}
          />
        )}
      </main>

      <CommandPalette
        open={paletteOpen}
        onClose={() => setPaletteOpen(false)}
        conversations={conversations}
        dark={dark}
        onSelectSection={setSection}
        onSelectConversation={(id) => void loadConversationDetail(id)}
        onNewConversation={() => void handleNewConversation()}
        onToggleDark={() => setDark((v) => !v)}
      />

      {/* Subtle warm floating toast stack */}
      <div className="fixed bottom-5 right-5 z-50 space-y-2 pointer-events-none">
        {toasts.map((t) => (
          <div
            key={t.id}
            className={`pointer-events-auto rounded-2xl px-4 py-2.5 text-xs font-medium shadow-[var(--shadow-md)] border animate-fade-up ${
              t.tone === 'error'
                ? 'bg-[var(--bg-surface)] border-[var(--crimson)]/40 text-[var(--crimson)]'
                : t.tone === 'success'
                  ? 'bg-[var(--bg-surface)] border-[var(--sage)]/40 text-[var(--sage)]'
                  : 'bg-[var(--bg-surface)] border-[var(--border-strong)] text-[var(--ink-primary)]'
            }`}
          >
            {t.message}
          </div>
        ))}
      </div>
    </div>
  );
};

export default App;
