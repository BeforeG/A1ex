import React, { useEffect, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { AnimatePresence, motion } from 'motion/react';
import {
  BadgeCheck,
  Brain,
  Eye,
  FileText,
  Pencil,
  Pin,
  Plus,
  RefreshCw,
  Save,
  Search,
  Trash2,
  UserCheck,
  X,
} from 'lucide-react';
import type {
  IdentityFiles,
  MemoryItem,
  MemoryLayer,
  Persona,
  TraitCategory,
  UserProfileResponse,
  Workspace,
} from '../types/api';
import { api } from '../lib/api';
import { getPersonaArtwork } from '../lib/personaArt';
import {
  AtelierDrawer,
  EDITORIAL_EASE,
  LUXURY_SPRING,
  SpringTabs,
} from '../components/MotionPrimitives';

interface MemoryViewProps {
  personas: Persona[];
  workspaces: Workspace[];
  onRefreshPersonas: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

const CATEGORY_META: Record<TraitCategory, { num: string; label: string; desc: string; accent: string }> = {
  IDENTITY: { num: '01', label: '身份与背景', desc: '专业方向、角色与个人定位', accent: 'var(--accent)' },
  HABIT: { num: '02', label: '作息与习惯', desc: '活跃时段、生活节律与日常规律', accent: 'var(--brass)' },
  WORK_STYLE: { num: '03', label: '协作偏好', desc: '沟通风格、回复粒度与工具习惯', accent: 'var(--indigo)' },
  INTEREST: { num: '04', label: '兴趣与关注', desc: '常看领域、技术话题与消费偏好', accent: 'var(--sage)' },
  GOAL: { num: '05', label: '阶段目标', desc: '正在推进的计划与长期愿景', accent: 'var(--amber)' },
  PREFERENCE: { num: '06', label: '个人偏好', desc: '饮食、审美、提醒方式等细节', accent: 'var(--accent)' },
};

const LAYER_META: Record<MemoryLayer, { label: string; accent: string }> = {
  SEMANTIC: { label: '语义事实', accent: 'var(--accent)' },
  EPISODIC: { label: '情景记忆', accent: 'var(--indigo)' },
  PROCEDURAL: { label: '流程习惯', accent: 'var(--sage)' },
};

export const MemoryView: React.FC<MemoryViewProps> = ({
  personas,
  workspaces,
  onRefreshPersonas,
  onToast,
}) => {
  const [tab, setTab] = useState<'portrait' | 'memories' | 'identity'>('portrait');
  const [drawer, setDrawer] = useState<'trait' | 'memory' | null>(null);
  const [profile, setProfile] = useState<UserProfileResponse | null>(null);
  const [memories, setMemories] = useState<MemoryItem[]>([]);
  const [identity, setIdentity] = useState<IdentityFiles | null>(null);

  const [memLayer, setMemLayer] = useState<MemoryLayer | ''>('');
  const [memQuery, setMemQuery] = useState('');
  const [newMemContent, setNewMemContent] = useState('');
  const [newMemLayer, setNewMemLayer] = useState<MemoryLayer>('SEMANTIC');

  const [newTraitCat, setNewTraitCat] = useState<TraitCategory>('HABIT');
  const [newTraitKey, setNewTraitKey] = useState('');
  const [newTraitVal, setNewTraitVal] = useState('');
  const [refreshingProfile, setRefreshingProfile] = useState(false);

  const [identityKind, setIdentityKind] = useState<'soul' | 'agent' | 'user'>('soul');
  const [identityDraft, setIdentityDraft] = useState('');
  const [identityDirty, setIdentityDirty] = useState(false);
  const [savingIdentity, setSavingIdentity] = useState(false);
  const [previewIdentity, setPreviewIdentity] = useState(false);
  const [selectedWsId, setSelectedWsId] = useState('');
  const [userMdDrawerOpen, setUserMdDrawerOpen] = useState(false);
  const identityLoadSeqRef = React.useRef(0);
  const identityRevRef = React.useRef(0);

  const [personaModalOpen, setPersonaModalOpen] = useState(false);
  const [editingPersonaId, setEditingPersonaId] = useState<string | null>(null);
  const [pName, setPName] = useState('');
  const [pTagline, setPTagline] = useState('');
  const [pTemp, setPTemp] = useState(0.7);
  const [pSoul, setPSoul] = useState('');
  const [pAgent, setPAgent] = useState('');

  const openNewPersona = () => {
    setEditingPersonaId(null);
    setPName('');
    setPTagline('');
    setPTemp(0.7);
    setPSoul('# SOUL.md\n你是一位细腻、克制、擅长深度思考的个人搭档。');
    setPAgent('# AGENT.md\n先理解目标，优先查阅工作区与知识库再给结论。');
    setPersonaModalOpen(true);
  };

  const openEditPersona = (p: Persona) => {
    setEditingPersonaId(p.id);
    setPName(p.name);
    setPTagline(p.tagline);
    setPTemp(p.temperature);
    setPSoul(p.soulMarkdown);
    setPAgent(p.agentMarkdown);
    setPersonaModalOpen(true);
  };

  const handleSavePersona = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!pName.trim()) return;
    const payload = {
      name: pName.trim(),
      tagline: pTagline.trim() || '自定义个人智能体人格',
      avatarKey: 'warm',
      temperature: Number(pTemp),
      soulMarkdown: pSoul,
      agentMarkdown: pAgent,
    };
    try {
      if (editingPersonaId) {
        await api.updatePersona(editingPersonaId, payload);
        onToast(`人格「${payload.name}」已更新`, 'success');
      } else {
        await api.createPersona(payload);
        onToast(`自定义人格「${payload.name}」已创建`, 'success');
      }
      setPersonaModalOpen(false);
      await onRefreshPersonas();
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const loadProfile = async () => {
    try {
      setProfile(await api.getProfile());
    } catch {}
  };

  const loadMemories = async (layer = memLayer, q = memQuery) => {
    try {
      const res = await api.listMemories(layer, q);
      setMemories(res.items);
    } catch {}
  };

  const extractIdentityText = (files: IdentityFiles, kind: 'soul' | 'agent' | 'user', wsId: string) =>
    kind === 'soul'
      ? files.soulMarkdown
      : kind === 'agent'
        ? (wsId && files.workspaceAgentMarkdown !== null ? files.workspaceAgentMarkdown : files.agentMarkdown)
        : files.userMarkdown;

  const loadIdentity = async (wsId = selectedWsId, kind = identityKind) => {
    const seq = ++identityLoadSeqRef.current;
    try {
      const files = await api.getIdentityFiles(wsId || undefined);
      if (seq !== identityLoadSeqRef.current) return;
      setIdentity(files);
      setIdentityDraft(extractIdentityText(files, kind, wsId));
      setIdentityDirty(false);
    } catch {}
  };

  useEffect(() => {
    void loadProfile();
    void loadMemories();
    void loadIdentity('', 'soul');
  }, []);

  const switchIdentityTarget = (nextKind: 'soul' | 'agent' | 'user', nextWsId = selectedWsId) => {
    if (identityDirty && !window.confirm('当前身份文件有未保存的修改，确定切换并放弃更改吗？')) {
      return;
    }
    setIdentityKind(nextKind);
    setSelectedWsId(nextWsId);
    if (nextWsId !== selectedWsId) {
      void loadIdentity(nextWsId, nextKind);
    } else if (identity) {
      setIdentityDraft(extractIdentityText(identity, nextKind, nextWsId));
      setIdentityDirty(false);
    }
  };

  const handleRefreshProfile = async () => {
    setRefreshingProfile(true);
    try {
      const next = await api.refreshProfile();
      setProfile(next);
      await loadIdentity();
      onToast('已刷新人物画像并同步 USER.md', 'success');
    } catch (e) {
      onToast((e as Error).message, 'error');
    } finally {
      setRefreshingProfile(false);
    }
  };

  const handleAddTrait = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newTraitKey.trim() || !newTraitVal.trim()) return;
    try {
      await api.createProfileTrait({
        category: newTraitCat,
        traitKey: newTraitKey.trim(),
        traitValue: newTraitVal.trim(),
        userVerified: true,
      });
      setNewTraitKey('');
      setNewTraitVal('');
      setDrawer(null);
      await loadProfile();
      onToast('人物画像特征已添加', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleAddMemory = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newMemContent.trim()) return;
    try {
      await api.createMemory({ layer: newMemLayer, content: newMemContent.trim(), importance: 4, pinned: false });
      setNewMemContent('');
      setDrawer(null);
      await loadMemories();
      onToast('长期记忆已写入本地 SQLite', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleSaveIdentity = async () => {
    const revAtStart = identityRevRef.current;
    const targetKind = identityKind;
    const targetWsId = targetKind === 'agent' && selectedWsId ? selectedWsId : undefined;
    setSavingIdentity(true);
    try {
      const updated = await api.saveIdentityFile(targetKind, identityDraft, targetWsId);
      setIdentity(updated);
      if (identityRevRef.current === revAtStart) {
        setIdentityDirty(false);
      }
      onToast(`${targetKind.toUpperCase()}.md 已保存生效`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    } finally {
      setSavingIdentity(false);
    }
  };

  const userSummaryHighlights = React.useMemo(() => {
    const raw = profile?.summaryMarkdown || '';
    return raw
      .split(/\r?\n/)
      .map((l) => l.trim())
      .filter((l) => l.startsWith('- ') || l.startsWith('* '))
      .map((l) => l.replace(/^[-*]\s+/, '').replace(/\*\*/g, '').trim())
      .filter(Boolean)
      .slice(0, 2);
  }, [profile?.summaryMarkdown]);

  return (
    <div className="h-full flex flex-col overflow-hidden">
      {/* Grand Editorial Header */}
      <header className="shrink-0 px-8 lg:px-12 pt-7 pb-0 border-b border-[var(--border-soft)]">
        <div className="flex flex-wrap items-end justify-between gap-4 pb-5">
          <div>
            <div className="eyebrow">PERSONAL DOSSIER · LOCAL MEMORY</div>
            <h1 className="font-display text-4xl sm:text-[42px] text-[var(--ink-primary)] mt-1">
              长期记忆、人物画像与人格档案
            </h1>
          </div>
          <div className="flex items-center gap-2.5">
            {tab === 'portrait' && (
              <>
                <button
                  type="button"
                  disabled={refreshingProfile}
                  onClick={() => void handleRefreshProfile()}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface)] disabled:opacity-45 transition-colors cursor-pointer"
                >
                  <RefreshCw className={`w-3.5 h-3.5 ${refreshingProfile ? 'animate-spin' : ''}`} />
                  同步 USER.md
                </button>
                <button
                  type="button"
                  onClick={() => setDrawer('trait')}
                  className="tactile-btn inline-flex items-center gap-1.5 rounded-xl px-4.5 py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
                >
                  <Plus className="w-3.5 h-3.5" /> 记录画像特征
                </button>
              </>
            )}
            {tab === 'memories' && (
              <button
                type="button"
                onClick={() => setDrawer('memory')}
                className="tactile-btn inline-flex items-center gap-1.5 rounded-xl px-4.5 py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
              >
                <Plus className="w-3.5 h-3.5" /> 写入长期记忆
              </button>
            )}
            {tab === 'identity' && (
              <button
                type="button"
                onClick={openNewPersona}
                className="tactile-btn inline-flex items-center gap-1.5 rounded-xl px-4.5 py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
              >
                <Plus className="w-3.5 h-3.5" /> 新建伴随人格
              </button>
            )}
          </div>
        </div>

        <SpringTabs
          layoutId="memory-tabs-pill"
          value={tab}
          onChange={setTab}
          items={[
            { id: 'portrait', label: '人物画像', icon: UserCheck, badge: profile?.traits.length ?? 0 },
            { id: 'memories', label: '三层记忆库', icon: Brain, badge: memories.length },
            { id: 'identity', label: '人格画廊与 SOUL.md', icon: FileText, badge: personas.length },
          ]}
        />
      </header>

      <div className="flex-1 overflow-y-auto px-8 lg:px-12 py-8">
        <AnimatePresence mode="wait">
          {/* TAB 1: PERSONAL DOSSIER — Editorial KPI Strip + Borderless 3x2 Hairline Matrix */}
          {tab === 'portrait' && (
            <motion.div
              key="portrait"
              initial={{ opacity: 0, y: 8 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -6 }}
              transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
              className="max-w-6xl space-y-9"
            >
              {/* Dossier KPI + Narrative Banner (NO heavy rounded box!) */}
              <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 pb-8 border-b border-[var(--border-soft)]">
                <div className="lg:col-span-4 flex flex-col justify-between gap-5 lg:border-r lg:border-[var(--border-soft)] lg:pr-8">
                  <div className="space-y-1">
                    <div className="eyebrow">LIVING PROFILE METRICS</div>
                    <div className="font-serif-editorial text-xl text-[var(--ink-primary)]">
                      本机持久化认知档案
                    </div>
                    <p className="text-xs text-[var(--ink-muted)] leading-relaxed">
                      记忆与画像保存在本机 SQLite 与 <code className="font-mono-code">USER.md</code>。使用云端模型时，相关内容可能随请求发送给所选服务商；切换本地 Ollama 可全程离线运行。
                    </p>
                  </div>
                  {profile?.metrics && (
                    <div className="grid grid-cols-3 gap-4 pt-4 border-t border-[var(--border-soft)]">
                      <div>
                        <div className="font-display text-4xl text-[var(--ink-primary)] tabular-nums">
                          {profile.metrics.totalMemories}
                        </div>
                        <div className="text-[11px] text-[var(--ink-muted)] mt-1">长期记忆</div>
                      </div>
                      <div>
                        <div className="font-display text-4xl text-[var(--sage)] tabular-nums">
                          {profile.metrics.verifiedTraits}
                        </div>
                        <div className="text-[11px] text-[var(--ink-muted)] mt-1">人工验证</div>
                      </div>
                      <div>
                        <div className="font-display text-4xl text-[var(--accent)] tabular-nums">
                          {profile.metrics.totalConversations}
                        </div>
                        <div className="text-[11px] text-[var(--ink-muted)] mt-1">累计对话</div>
                      </div>
                    </div>
                  )}
                </div>

                <div className="lg:col-span-8 flex flex-col justify-between gap-4">
                  <div className="space-y-3">
                    <div className="flex items-center justify-between gap-3">
                      <div className="eyebrow">SYNTHESIZED USER.MD</div>
                      <button
                        type="button"
                        onClick={() => setUserMdDrawerOpen(true)}
                        className="text-xs font-medium text-[var(--accent)] hover:underline cursor-pointer"
                      >
                        展开 USER.md →
                      </button>
                    </div>
                    {userSummaryHighlights.length > 0 ? (
                      <ul className="space-y-3 text-[14px] text-[var(--ink-secondary)] leading-relaxed">
                        {userSummaryHighlights.map((line, i) => (
                          <li key={i} className="flex items-start gap-3">
                            <span className="font-display italic text-xl leading-none text-[var(--brass)] mt-0.5 shrink-0">
                              {String(i + 1).padStart(2, '0')}
                            </span>
                            <span>{line}</span>
                          </li>
                        ))}
                      </ul>
                    ) : (
                      <p className="text-[13.5px] text-[var(--ink-muted)] leading-relaxed">
                        随着你与 A1ex 的日常交流与项目协作，系统会自动沉淀你的行为习惯与目标重心。
                      </p>
                    )}
                  </div>
                </div>
              </div>

              {/* 6-Dimension Borderless Hairline Architectural Matrix */}
              <div className="border-t border-[var(--border-soft)] grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3">
                {(Object.keys(CATEGORY_META) as TraitCategory[]).map((cat, idx) => {
                  const meta = CATEGORY_META[cat];
                  const list = profile?.grouped?.[cat] ?? (profile?.traits ?? []).filter((t) => t.category === cat);
                  return (
                    <div
                      key={cat}
                      className={`p-6 border-b border-[var(--border-soft)] flex flex-col gap-4 transition-colors hover:bg-[var(--bg-surface)]/70 ${
                        (idx + 1) % 3 !== 0 ? 'lg:border-r' : ''
                      }`}
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div>
                          <div className="flex items-center gap-2.5">
                            <span className="font-display italic text-xl leading-none text-[var(--brass)]">
                              {meta.num}
                            </span>
                            <span className="font-serif-editorial text-lg font-medium text-[var(--ink-primary)]">
                              {meta.label}
                            </span>
                          </div>
                          <div className="text-[11.5px] text-[var(--ink-muted)] mt-1">{meta.desc}</div>
                        </div>
                        <span className="font-mono-code text-xs text-[var(--ink-muted)]">{list.length}</span>
                      </div>

                      {list.length === 0 ? (
                        <div className="text-xs text-[var(--ink-muted)] py-4 italic">待对话沉淀…</div>
                      ) : (
                        <div className="space-y-4">
                          {list.map((t) => {
                            const confPct = Math.round(Math.max(0.15, Math.min(1, t.confidence ?? 0.8)) * 100);
                            return (
                              <div key={t.id} className="space-y-1.5">
                                <div className="flex items-center justify-between gap-2">
                                  <span className="text-[13px] font-medium text-[var(--ink-primary)]">{t.traitKey}</span>
                                  <div className="flex items-center gap-1.5">
                                    <button
                                      type="button"
                                      title={t.userVerified ? '已人工确认' : '点击确认'}
                                      onClick={async () => {
                                        await api.updateProfileTrait(t.id, { userVerified: !t.userVerified });
                                        await loadProfile();
                                      }}
                                      className={`cursor-pointer ${
                                        t.userVerified ? 'text-[var(--sage)]' : 'text-[var(--ink-muted)]'
                                      }`}
                                    >
                                      <BadgeCheck className="w-3.5 h-3.5" />
                                    </button>
                                    <button
                                      type="button"
                                      onClick={async () => {
                                        await api.deleteProfileTrait(t.id);
                                        await loadProfile();
                                      }}
                                      className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                                    >
                                      <Trash2 className="w-3.5 h-3.5" />
                                    </button>
                                  </div>
                                </div>
                                <p className="text-[12.5px] text-[var(--ink-secondary)] leading-relaxed">{t.traitValue}</p>
                                <div className="flex items-center gap-2.5 text-[10.5px] font-mono-code text-[var(--ink-muted)] pt-0.5">
                                  {(t.evidenceCount ?? 0) > 1 ? (
                                    <>
                                      <div className="flex-1 h-[2px] bg-[var(--bg-subtle)] overflow-hidden">
                                        <div
                                          className="h-full transition-all duration-500"
                                          style={{ width: `${confPct}%`, backgroundColor: meta.accent }}
                                        />
                                      </div>
                                      <span>{confPct}%</span>
                                      <span>· {t.evidenceCount} 条依据</span>
                                    </>
                                  ) : (
                                    <span>
                                      {t.evidenceCount > 0 ? `${t.evidenceCount} 条依据` : '人工录入'}
                                      {t.userVerified ? ' · 已人工验证' : ''}
                                    </span>
                                  )}
                                </div>
                              </div>
                            );
                          })}
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            </motion.div>
          )}

          {/* TAB 2: THREE-LAYER MEMORY LEDGER */}
          {tab === 'memories' && (
            <motion.div
              key="memories"
              initial={{ opacity: 0, y: 8 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -6 }}
              transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
              className="max-w-4xl space-y-6"
            >
              <div className="flex flex-wrap items-center justify-between gap-4 pb-4 border-b border-[var(--border-soft)]">
                <div className="relative flex-1 min-w-[240px]">
                  <Search className="w-4 h-4 absolute left-0 top-1/2 -translate-y-1/2 text-[var(--ink-muted)]" />
                  <input
                    value={memQuery}
                    onChange={(e) => {
                      setMemQuery(e.target.value);
                      void loadMemories(memLayer, e.target.value);
                    }}
                    placeholder="检索记忆关键词…"
                    className="w-full pl-7 py-1.5 bg-transparent text-sm text-[var(--ink-primary)] placeholder:text-[var(--ink-muted)] focus:outline-none"
                  />
                </div>
                <div className="flex items-center gap-4 text-xs">
                  {(['', 'SEMANTIC', 'EPISODIC', 'PROCEDURAL'] as const).map((l) => (
                    <button
                      key={l || 'ALL'}
                      type="button"
                      onClick={() => {
                        setMemLayer(l);
                        void loadMemories(l, memQuery);
                      }}
                      className={`cursor-pointer transition-colors ${
                        memLayer === l
                          ? 'text-[var(--accent)] font-semibold'
                          : 'text-[var(--ink-muted)] hover:text-[var(--ink-primary)]'
                      }`}
                    >
                      {l === '' ? '全部' : LAYER_META[l].label}
                    </button>
                  ))}
                </div>
              </div>

              <div className="divide-y divide-[var(--border-soft)]">
                {memories.length === 0 ? (
                  <div className="py-16 text-center text-xs text-[var(--ink-muted)]">暂无匹配的记忆条目</div>
                ) : (
                  memories.map((m) => {
                    const lmeta = LAYER_META[m.layer];
                    return (
                      <div key={m.id} className="py-5 pl-5 relative flex items-start justify-between gap-4 hover:bg-[var(--bg-surface)]/55 transition-colors">
                        <span className="absolute left-0 top-5 bottom-5 w-[2.5px]" style={{ backgroundColor: lmeta.accent }} />
                        <div className="space-y-2 min-w-0">
                          <div className="flex flex-wrap items-center gap-3 text-[11px] font-mono-code">
                            <span style={{ color: lmeta.accent }} className="font-semibold">
                              {lmeta.label}
                            </span>
                            <span className="inline-flex items-center gap-1" title={`重要度 ${m.importance}/5`}>
                              {[1, 2, 3, 4, 5].map((n) => (
                                <span
                                  key={n}
                                  className={`w-1.5 h-1.5 rounded-full ${
                                    n <= m.importance ? 'bg-[var(--brass)]' : 'bg-[var(--bg-subtle)]'
                                  }`}
                                />
                              ))}
                            </span>
                            <span className="text-[var(--ink-muted)]">置信 {Math.round((m.confidence ?? 0.85) * 100)}%</span>
                            {m.pinned && <span className="text-[var(--amber)]">★ 常驻上下文</span>}
                          </div>
                          <p className="text-[14.5px] text-[var(--ink-primary)] leading-relaxed">{m.content}</p>
                        </div>
                        <div className="flex items-center gap-1 shrink-0">
                          <button
                            type="button"
                            onClick={async () => {
                              await api.updateMemory(m.id, { pinned: !m.pinned });
                              await loadMemories();
                            }}
                            className={`p-1.5 rounded-lg cursor-pointer ${
                              m.pinned ? 'text-[var(--amber)] bg-[var(--amber-soft)]' : 'text-[var(--ink-muted)] hover:text-[var(--ink-primary)]'
                            }`}
                            title="固定至系统提示词"
                          >
                            <Pin className="w-3.5 h-3.5" />
                          </button>
                          <button
                            type="button"
                            onClick={async () => {
                              await api.deleteMemory(m.id);
                              await loadMemories();
                              onToast('已遗忘该记忆', 'info');
                            }}
                            className="p-1.5 rounded-lg text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                            title="遗忘"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </div>
                    );
                  })
                )}
              </div>
            </motion.div>
          )}

          {/* TAB 3: KYOTO CERAMIC PERSONA GALLERY + MANUSCRIPT EDITOR */}
          {tab === 'identity' && (
            <motion.div
              key="identity"
              initial={{ opacity: 0, y: 8 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -6 }}
              transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
              className="max-w-6xl space-y-10"
            >
              {/* Full-Width 4-Column Museum Gallery Strip */}
              <div className="space-y-4">
                <div className="eyebrow">CURATED PERSONA GALLERY · {personas.length} EDITIONS</div>
                <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-6">
                  {personas.map((p) => (
                    <div
                      key={p.id}
                      className={`group flex flex-col border-b pb-4 transition-colors ${
                        p.isDefault ? 'border-[var(--accent)]' : 'border-[var(--border-soft)]'
                      }`}
                    >
                      <div className="relative aspect-square overflow-hidden rounded-xl bg-[var(--bg-subtle)] mb-3.5">
                        <img
                          src={getPersonaArtwork(p)}
                          alt={p.name}
                          className="w-full h-full object-cover group-hover:scale-105 transition-transform duration-700 ease-[cubic-bezier(0.16,1,0.3,1)]"
                        />
                        {p.isDefault && (
                          <span className="absolute top-2.5 left-2.5 px-2.5 py-0.5 rounded-full text-[10px] font-mono-code bg-[var(--bg-surface)]/92 text-[var(--accent)] shadow-xs">
                            DEFAULT
                          </span>
                        )}
                      </div>
                      <div className="flex items-start justify-between gap-2">
                        <div className="min-w-0">
                          <div className="font-serif-editorial text-lg font-medium text-[var(--ink-primary)] truncate">
                            {p.name}
                          </div>
                          <p className="text-xs text-[var(--ink-muted)] line-clamp-2 mt-0.5 leading-relaxed">{p.tagline}</p>
                        </div>
                        <div className="flex items-center gap-0.5 shrink-0">
                          <button
                            type="button"
                            onClick={() => openEditPersona(p)}
                            className="p-1 text-[var(--ink-muted)] hover:text-[var(--ink-primary)] cursor-pointer"
                            title="编辑设定"
                          >
                            <Pencil className="w-3.5 h-3.5" />
                          </button>
                          {!p.isDefault && (
                            <button
                              type="button"
                              onClick={async () => {
                                await api.deletePersona(p.id);
                                await onRefreshPersonas();
                                onToast(`已删除人格「${p.name}」`, 'info');
                              }}
                              className="p-1 text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                              title="删除"
                            >
                              <Trash2 className="w-3.5 h-3.5" />
                            </button>
                          )}
                        </div>
                      </div>
                      <div className="mt-3 flex items-center justify-between text-[11px]">
                        <span className="font-mono-code text-[var(--ink-muted)]">T={p.temperature}</span>
                        {!p.isDefault && (
                          <button
                            type="button"
                            onClick={async () => {
                              await api.updatePersona(p.id, { ...p, isDefault: true });
                              await onRefreshPersonas();
                              onToast(`已将「${p.name}」设为默认人格`, 'success');
                            }}
                            className="text-[var(--accent)] hover:underline cursor-pointer font-medium"
                          >
                            设为默认
                          </button>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              </div>

              {/* Clean Manuscript Editor for SOUL.md / AGENT.md / USER.md */}
              <div className="border-t border-[var(--border-strong)] pt-6 space-y-4">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div className="flex flex-wrap items-center gap-4">
                    {(['soul', 'agent', 'user'] as const).map((k) => (
                      <button
                        key={k}
                        type="button"
                        onClick={() => switchIdentityTarget(k, selectedWsId)}
                        className={`font-mono-code text-xs pb-1 border-b-2 transition-colors cursor-pointer ${
                          identityKind === k
                            ? 'border-[var(--accent)] text-[var(--ink-primary)] font-semibold'
                            : 'border-transparent text-[var(--ink-muted)] hover:text-[var(--ink-primary)]'
                        }`}
                      >
                        {k.toUpperCase()}.md
                      </button>
                    ))}
                    {identityKind === 'agent' && (
                      <select
                        value={selectedWsId}
                        onChange={(e) => switchIdentityTarget('agent', e.target.value)}
                        className="hairline-input py-1 text-xs bg-transparent text-[var(--ink-secondary)]"
                      >
                        <option value="" className="bg-[var(--bg-surface)]">全局 AGENT.md</option>
                        {workspaces.map((w) => (
                          <option key={w.id} value={w.id} className="bg-[var(--bg-surface)]">
                            工作区覆盖：{w.name}
                          </option>
                        ))}
                      </select>
                    )}
                    {identityDirty && <span className="text-[11px] font-mono-code text-[var(--accent)]">● 未保存</span>}
                  </div>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => setPreviewIdentity((v) => !v)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs text-[var(--ink-secondary)] hover:bg-[var(--bg-surface)] cursor-pointer"
                    >
                      <Eye className="w-3.5 h-3.5" /> {previewIdentity ? '编辑源码' : '排版预览'}
                    </button>
                    <button
                      type="button"
                      disabled={savingIdentity || !identityDirty}
                      onClick={() => void handleSaveIdentity()}
                      className="tactile-btn inline-flex items-center gap-1.5 rounded-xl px-4 py-1.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] disabled:opacity-35 cursor-pointer"
                    >
                      <Save className="w-3.5 h-3.5" /> {savingIdentity ? '保存中…' : '保存文件'}
                    </button>
                  </div>
                </div>

                {previewIdentity ? (
                  <div className="min-h-[320px] p-6 bg-[var(--bg-surface)] border border-[var(--border-soft)] rounded-2xl a1ex-prose">
                    <ReactMarkdown remarkPlugins={[remarkGfm]}>{identityDraft}</ReactMarkdown>
                  </div>
                ) : (
                  <textarea
                    rows={14}
                    value={identityDraft}
                    onChange={(e) => {
                      identityRevRef.current += 1;
                      setIdentityDraft(e.target.value);
                      setIdentityDirty(true);
                    }}
                    spellCheck={false}
                    className="w-full p-6 bg-[var(--bg-surface)] border border-[var(--border-soft)] rounded-2xl font-mono-code text-xs leading-relaxed text-[var(--ink-primary)] focus:outline-none focus:border-[var(--accent)]"
                  />
                )}
              </div>
            </motion.div>
          )}
        </AnimatePresence>
      </div>

      {/* Full USER.md Reader Drawer (Esc-closable with focus return) */}
      <AtelierDrawer
        open={userMdDrawerOpen}
        onClose={() => setUserMdDrawerOpen(false)}
        eyebrow="SYNTHESIZED USER.MD"
        title="完整协作认知档案"
        subtitle="按 Esc 关闭；可在「人格画廊与 SOUL.md」标签页直接手动编辑。"
        widthClass="max-w-xl"
      >
        <div className="a1ex-prose text-[14px]">
          <ReactMarkdown remarkPlugins={[remarkGfm]}>
            {profile?.summaryMarkdown || '暂无自动汇总内容。'}
          </ReactMarkdown>
        </div>
      </AtelierDrawer>

      {/* Drawers for Adding Trait / Memory */}
      <AtelierDrawer open={drawer === 'trait'} onClose={() => setDrawer(null)} eyebrow="PERSONAL TRAIT" title="记录人物画像特征">
        <form onSubmit={(e) => void handleAddTrait(e)} className="space-y-5 text-xs">
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">维度分类</label>
            <select value={newTraitCat} onChange={(e) => setNewTraitCat(e.target.value as TraitCategory)} className="w-full hairline-input py-2 bg-transparent">
              {Object.entries(CATEGORY_META).map(([k, v]) => (
                <option key={k} value={k} className="bg-[var(--bg-surface)]">
                  {v.num} · {v.label}
                </option>
              ))}
            </select>
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">特征名称</label>
            <input required value={newTraitKey} onChange={(e) => setNewTraitKey(e.target.value)} placeholder="如：常用技术栈 / 作息习惯" className="w-full hairline-input py-2 text-sm" />
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">详细描述</label>
            <textarea required rows={4} value={newTraitVal} onChange={(e) => setNewTraitVal(e.target.value)} placeholder="如：偏爱深夜深度编码，回复希望先给结论…" className="w-full rounded-xl p-3 border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
          </div>
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            写入画像并同步 USER.md
          </button>
        </form>
      </AtelierDrawer>

      <AtelierDrawer open={drawer === 'memory'} onClose={() => setDrawer(null)} eyebrow="LONG-TERM MEMORY" title="写入长期记忆">
        <form onSubmit={(e) => void handleAddMemory(e)} className="space-y-5 text-xs">
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">记忆层次</label>
            <select value={newMemLayer} onChange={(e) => setNewMemLayer(e.target.value as MemoryLayer)} className="w-full hairline-input py-2 bg-transparent">
              <option value="SEMANTIC" className="bg-[var(--bg-surface)]">语义事实 (Semantic)</option>
              <option value="EPISODIC" className="bg-[var(--bg-surface)]">情景记忆 (Episodic)</option>
              <option value="PROCEDURAL" className="bg-[var(--bg-surface)]">流程习惯 (Procedural)</option>
            </select>
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">记忆内容</label>
            <textarea required rows={5} value={newMemContent} onChange={(e) => setNewMemContent(e.target.value)} placeholder="教 A1ex 记住一条长期事实、规范或个人偏好…" className="w-full rounded-xl p-3 border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
          </div>
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            保存至本地 SQLite
          </button>
        </form>
      </AtelierDrawer>

      {/* Create / Edit Persona Modal */}
      <AnimatePresence>
        {personaModalOpen && (
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            className="fixed inset-0 z-50 bg-black/38 backdrop-blur-xs flex items-center justify-center p-4"
          >
            <motion.form
              initial={{ opacity: 0, scale: 0.94, y: 12 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.95 }}
              transition={LUXURY_SPRING}
              onSubmit={(e) => void handleSavePersona(e)}
              className="w-full max-w-xl rounded-2xl atelier-glass border border-[var(--border-strong)] p-7 shadow-2xl space-y-4"
            >
              <div className="flex items-center justify-between">
                <div>
                  <div className="eyebrow">PERSONA EDITION</div>
                  <h3 className="font-display text-3xl text-[var(--ink-primary)] mt-0.5">
                    {editingPersonaId ? '编辑人格设定' : '新建自定义人格'}
                  </h3>
                </div>
                <button type="button" onClick={() => setPersonaModalOpen(false)} className="text-[var(--ink-muted)] cursor-pointer">
                  <X className="w-4 h-4" />
                </button>
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-4 text-xs">
                <input required value={pName} onChange={(e) => setPName(e.target.value)} placeholder="人格名称" className="sm:col-span-2 hairline-input py-2 text-sm" />
                <input type="number" step="0.1" min="0" max="1.5" value={pTemp} onChange={(e) => setPTemp(Number(e.target.value))} placeholder="温度 0.7" className="hairline-input py-2 font-mono-code" />
              </div>
              <input value={pTagline} onChange={(e) => setPTagline(e.target.value)} placeholder="一句话风格定位" className="w-full hairline-input py-2 text-xs" />
              <div className="space-y-1">
                <label className="text-[11px] font-mono-code text-[var(--ink-muted)]">SOUL.md</label>
                <textarea rows={4} value={pSoul} onChange={(e) => setPSoul(e.target.value)} className="w-full rounded-xl p-3 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
              </div>
              <div className="space-y-1">
                <label className="text-[11px] font-mono-code text-[var(--ink-muted)]">AGENT.md</label>
                <textarea rows={3} value={pAgent} onChange={(e) => setPAgent(e.target.value)} className="w-full rounded-xl p-3 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
              </div>
              <div className="flex justify-end gap-2 pt-1">
                <button type="button" onClick={() => setPersonaModalOpen(false)} className="px-4 py-2 text-xs text-[var(--ink-secondary)] cursor-pointer">
                  取消
                </button>
                <button type="submit" className="tactile-btn px-5 py-2 rounded-xl text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer">
                  保存人格
                </button>
              </div>
            </motion.form>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
};
