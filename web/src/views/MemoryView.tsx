import React, { useEffect, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import {
  BadgeCheck,
  Brain,
  FileText,
  Pencil,
  Pin,
  Plus,
  RefreshCw,
  Save,
  Search,
  Sparkles,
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

interface MemoryViewProps {
  personas: Persona[];
  workspaces: Workspace[];
  onRefreshPersonas: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

const CATEGORY_META: Record<TraitCategory, { label: string; desc: string }> = {
  IDENTITY: { label: '身份与背景', desc: '专业方向、角色与个人定位' },
  HABIT: { label: '作息与习惯', desc: '活跃时段、生活节律与日常规律' },
  WORK_STYLE: { label: '协作偏好', desc: '沟通风格、回复粒度与工具习惯' },
  INTEREST: { label: '兴趣与关注', desc: '常看领域、技术话题与消费偏好' },
  GOAL: { label: '阶段目标', desc: '正在推进的计划与长期愿景' },
  PREFERENCE: { label: '个人偏好', desc: '饮食、审美、提醒方式等细节' },
};

const LAYER_LABEL: Record<MemoryLayer, string> = {
  EPISODIC: '情景记忆',
  SEMANTIC: '语义事实',
  PROCEDURAL: '流程习惯',
};

export const MemoryView: React.FC<MemoryViewProps> = ({
  personas,
  workspaces,
  onRefreshPersonas,
  onToast,
}) => {
  const [tab, setTab] = useState<'portrait' | 'memories' | 'identity'>('portrait');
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
  const [selectedWsId, setSelectedWsId] = useState('');

  // Custom persona modal state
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
    } catch {
      // M3 pending
    }
  };

  const loadMemories = async (layer = memLayer, q = memQuery) => {
    try {
      const res = await api.listMemories(layer, q);
      setMemories(res.items);
    } catch {
      // M3 pending
    }
  };

  const loadIdentity = async (wsId = selectedWsId) => {
    try {
      const files = await api.getIdentityFiles(wsId || undefined);
      setIdentity(files);
      setIdentityDraft(
        identityKind === 'soul'
          ? files.soulMarkdown
          : identityKind === 'agent'
            ? (wsId && files.workspaceAgentMarkdown !== null ? files.workspaceAgentMarkdown : files.agentMarkdown)
            : files.userMarkdown,
      );
    } catch {
      // M3 pending
    }
  };

  useEffect(() => {
    void loadProfile();
    void loadMemories();
    void loadIdentity();
  }, []);

  useEffect(() => {
    if (!identity) return;
    setIdentityDraft(
      identityKind === 'soul'
        ? identity.soulMarkdown
        : identityKind === 'agent'
          ? (selectedWsId && identity.workspaceAgentMarkdown !== null
              ? identity.workspaceAgentMarkdown
              : identity.agentMarkdown)
          : identity.userMarkdown,
    );
  }, [identityKind, identity, selectedWsId]);

  const handleRefreshProfile = async () => {
    setRefreshingProfile(true);
    try {
      const next = await api.refreshProfile();
      setProfile(next);
      await loadIdentity();
      onToast('已根据近期对话与记忆刷新人物画像并同步 USER.md', 'success');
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
      await loadMemories();
      onToast('长期记忆已写入本地 SQLite', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleSaveIdentity = async () => {
    try {
      const updated = await api.saveIdentityFile(
        identityKind,
        identityDraft,
        identityKind === 'agent' && selectedWsId ? selectedWsId : undefined,
      );
      setIdentity(updated);
      onToast(`${identityKind.toUpperCase()}.md 已保存生效`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  return (
    <div className="h-full flex flex-col bg-[var(--bg-canvas)]">
      <header className="px-6 py-4 border-b border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-serif-editorial text-2xl font-medium text-[var(--ink-primary)]">
            长期记忆、用户画像与人格档案
          </h2>
          <p className="text-xs text-[var(--ink-muted)] mt-0.5">
            全部记忆与画像仅保存在你的本机，你随时可以查看、修正、验证或遗忘任何一条认知
          </p>
        </div>

        <div className="inline-flex rounded-full p-1 bg-[var(--bg-sidebar)] border border-[var(--border-soft)] text-xs">
          {[
            { id: 'portrait', label: '人物画像', icon: UserCheck },
            { id: 'memories', label: '三层记忆库', icon: Brain },
            { id: 'identity', label: 'SOUL / AGENT.md', icon: FileText },
          ].map(({ id, label, icon: Icon }) => (
            <button
              key={id}
              type="button"
              onClick={() => setTab(id as typeof tab)}
              className={`inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 font-medium transition-all cursor-pointer ${
                tab === id
                  ? 'bg-[var(--bg-surface)] text-[var(--accent)] shadow-2xs'
                  : 'text-[var(--ink-secondary)] hover:text-[var(--ink-primary)]'
              }`}
            >
              <Icon className="w-3.5 h-3.5" />
              {label}
            </button>
          ))}
        </div>
      </header>

      <div className="flex-1 overflow-y-auto p-6">
        {tab === 'portrait' && (
          <div className="max-w-5xl mx-auto space-y-5">
            {/* Summary banner */}
            <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-5 flex flex-wrap items-start justify-between gap-4">
              <div className="space-y-1.5 max-w-2xl">
                <div className="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--accent)]">
                  <Sparkles className="w-3.5 h-3.5" />
                  A1ex 对你的动态理解（实时同步至 USER.md）
                </div>
                <div className="a1ex-prose text-sm text-[var(--ink-secondary)]">
                  <ReactMarkdown remarkPlugins={[remarkGfm]}>
                    {profile?.summaryMarkdown ||
                      '随着你与 A1ex 日常交流、管理计划与工作区，系统会自动归纳你的行为习惯、偏好和近期重心。你也可以在下方主动补充。'}
                  </ReactMarkdown>
                </div>
                {profile?.metrics && (
                  <div className="pt-2 flex flex-wrap gap-4 text-xs text-[var(--ink-muted)] font-mono-code">
                    <span>长期记忆：{profile.metrics.totalMemories} 条</span>
                    <span>已验证画像：{profile.metrics.verifiedTraits} 项</span>
                    <span>累计对话：{profile.metrics.totalConversations} 场</span>
                  </div>
                )}
              </div>
              <button
                type="button"
                disabled={refreshingProfile}
                onClick={() => void handleRefreshProfile()}
                className="inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] disabled:opacity-45 cursor-pointer"
              >
                <RefreshCw className={`w-3.5 h-3.5 ${refreshingProfile ? 'animate-spin' : ''}`} />
                刷新画像摘要
              </button>
            </div>

            {/* Add trait */}
            <form
              onSubmit={(e) => void handleAddTrait(e)}
              className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 grid grid-cols-1 md:grid-cols-12 gap-3"
            >
              <select
                value={newTraitCat}
                onChange={(e) => setNewTraitCat(e.target.value as TraitCategory)}
                className="md:col-span-3 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              >
                {Object.entries(CATEGORY_META).map(([k, v]) => (
                  <option key={k} value={k}>
                    {v.label}
                  </option>
                ))}
              </select>
              <input
                required
                value={newTraitKey}
                onChange={(e) => setNewTraitKey(e.target.value)}
                placeholder="特征名（如：作息习惯 / 常用技术栈）"
                className="md:col-span-3 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
              <input
                required
                value={newTraitVal}
                onChange={(e) => setNewTraitVal(e.target.value)}
                placeholder="具体描述（如：偏爱深夜写代码，回答喜欢先给结论）"
                className="md:col-span-4 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
              <button
                type="submit"
                className="md:col-span-2 inline-flex items-center justify-center gap-1 rounded-xl px-3 py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
              >
                <Plus className="w-3.5 h-3.5" /> 添加画像
              </button>
            </form>

            {/* Trait cards by category */}
            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
              {(Object.keys(CATEGORY_META) as TraitCategory[]).map((cat) => {
                const list = profile?.grouped?.[cat] ?? (profile?.traits ?? []).filter((t) => t.category === cat);
                return (
                  <div
                    key={cat}
                    className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 flex flex-col gap-3"
                  >
                    <div>
                      <div className="text-sm font-medium text-[var(--ink-primary)]">{CATEGORY_META[cat].label}</div>
                      <div className="text-[11px] text-[var(--ink-muted)]">{CATEGORY_META[cat].desc}</div>
                    </div>
                    {list.length === 0 ? (
                      <div className="text-xs text-[var(--ink-muted)] py-3">尚无记录，持续对话将自动沉淀</div>
                    ) : (
                      <div className="space-y-2">
                        {list.map((t) => (
                          <div
                            key={t.id}
                            className="rounded-xl p-2.5 border border-[var(--border-soft)] bg-[var(--bg-canvas)] text-xs space-y-1"
                          >
                            <div className="flex items-center justify-between gap-2">
                              <span className="font-medium text-[var(--ink-primary)]">{t.traitKey}</span>
                              <div className="flex items-center gap-1">
                                <button
                                  type="button"
                                  title={t.userVerified ? '已人工确认' : '点击确认准确'}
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
                            <div className="text-[var(--ink-secondary)] leading-relaxed">{t.traitValue}</div>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          </div>
        )}

        {tab === 'memories' && (
          <div className="max-w-4xl mx-auto space-y-4">
            <div className="flex flex-wrap items-center gap-2">
              <div className="relative flex-1 min-w-[200px]">
                <Search className="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 text-[var(--ink-muted)]" />
                <input
                  value={memQuery}
                  onChange={(e) => {
                    setMemQuery(e.target.value);
                    void loadMemories(memLayer, e.target.value);
                  }}
                  placeholder="检索记忆关键词…"
                  className="w-full rounded-full pl-9 pr-4 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-surface)] focus:outline-none focus:border-[var(--accent)]"
                />
              </div>
              {(['', 'SEMANTIC', 'EPISODIC', 'PROCEDURAL'] as const).map((l) => (
                <button
                  key={l || 'ALL'}
                  type="button"
                  onClick={() => {
                    setMemLayer(l);
                    void loadMemories(l, memQuery);
                  }}
                  className={`px-3 py-1.5 rounded-full text-xs cursor-pointer border ${
                    memLayer === l
                      ? 'bg-[var(--accent-soft)] text-[var(--accent)] border-[var(--accent-ring)] font-medium'
                      : 'bg-[var(--bg-surface)] text-[var(--ink-secondary)] border-[var(--border-soft)]'
                  }`}
                >
                  {l === '' ? '全部' : LAYER_LABEL[l]}
                </button>
              ))}
            </div>

            <form
              onSubmit={(e) => void handleAddMemory(e)}
              className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-3.5 flex flex-wrap gap-2"
            >
              <select
                value={newMemLayer}
                onChange={(e) => setNewMemLayer(e.target.value as MemoryLayer)}
                className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              >
                <option value="SEMANTIC">语义事实</option>
                <option value="EPISODIC">情景记忆</option>
                <option value="PROCEDURAL">流程习惯</option>
              </select>
              <input
                required
                value={newMemContent}
                onChange={(e) => setNewMemContent(e.target.value)}
                placeholder="手动教 A1ex 记住一条长期事实或流程…"
                className="flex-1 min-w-[220px] rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
              <button
                type="submit"
                className="px-4 py-2 rounded-xl text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
              >
                写入记忆
              </button>
            </form>

            <div className="space-y-2.5">
              {memories.length === 0 ? (
                <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-8 text-center text-xs text-[var(--ink-muted)]">
                  暂无匹配的记忆条目
                </div>
              ) : (
                memories.map((m) => (
                  <div
                    key={m.id}
                    className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 flex items-start justify-between gap-3"
                  >
                    <div className="space-y-1.5 min-w-0">
                      <div className="flex items-center gap-2 text-[11px]">
                        <span className="px-2 py-0.5 rounded-full bg-[var(--accent-soft)] text-[var(--accent)] font-medium">
                          {LAYER_LABEL[m.layer]}
                        </span>
                        <span className="text-[var(--ink-muted)] font-mono-code">重要度 {m.importance}/5</span>
                        {m.pinned && <span className="text-[var(--amber)] font-medium">★ 常驻上下文</span>}
                      </div>
                      <p className="text-sm text-[var(--ink-primary)] leading-relaxed">{m.content}</p>
                    </div>
                    <div className="flex items-center gap-1 shrink-0">
                      <button
                        type="button"
                        onClick={async () => {
                          await api.updateMemory(m.id, { pinned: !m.pinned });
                          await loadMemories();
                        }}
                        className={`p-1.5 rounded-lg cursor-pointer ${
                          m.pinned ? 'text-[var(--amber)] bg-[var(--amber-soft)]' : 'text-[var(--ink-muted)]'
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
                ))
              )}
            </div>
          </div>
        )}

        {tab === 'identity' && (
          <div className="max-w-5xl mx-auto grid grid-cols-1 lg:grid-cols-12 gap-5">
            {/* Curated Personas */}
            <div className="lg:col-span-4 space-y-3">
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold text-[var(--ink-primary)]">内置与自定义人格 ({personas.length})</span>
                <button
                  type="button"
                  onClick={openNewPersona}
                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[11px] font-medium bg-[var(--accent-soft)] text-[var(--accent)] hover:opacity-85 cursor-pointer"
                >
                  <Plus className="w-3 h-3" /> 新建人格
                </button>
              </div>
              {personas.map((p) => (
                <div
                  key={p.id}
                  className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-2"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-medium text-sm text-[var(--ink-primary)] truncate">{p.name}</span>
                    <div className="flex items-center gap-1 shrink-0">
                      {p.isDefault && (
                        <span className="px-2 py-0.5 rounded-full text-[10px] bg-[var(--accent-soft)] text-[var(--accent)]">
                          默认
                        </span>
                      )}
                      <button
                        type="button"
                        onClick={() => openEditPersona(p)}
                        title="编辑人格设定"
                        className="p-1 text-[var(--ink-muted)] hover:text-[var(--ink-primary)] cursor-pointer"
                      >
                        <Pencil className="w-3.5 h-3.5" />
                      </button>
                      {!p.isDefault && (
                        <button
                          type="button"
                          onClick={async () => {
                            try {
                              await api.deletePersona(p.id);
                              await onRefreshPersonas();
                              onToast(`已删除人格「${p.name}」`, 'info');
                            } catch (err) {
                              onToast((err as Error).message, 'error');
                            }
                          }}
                          title="删除人格"
                          className="p-1 text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      )}
                    </div>
                  </div>
                  <p className="text-xs text-[var(--ink-muted)]">{p.tagline}</p>
                  <div className="flex items-center justify-between pt-1">
                    <span className="text-[11px] font-mono-code text-[var(--ink-muted)]">T={p.temperature}</span>
                    {!p.isDefault && (
                      <button
                        type="button"
                        onClick={async () => {
                          await api.updatePersona(p.id, { ...p, isDefault: true });
                          await onRefreshPersonas();
                          onToast(`已将「${p.name}」设为默认人格`, 'success');
                        }}
                        className="text-xs text-[var(--accent)] hover:underline cursor-pointer"
                      >
                        设为默认
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>

            {/* Markdown editor for SOUL.md / AGENT.md / USER.md */}
            <div className="lg:col-span-8 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] flex flex-col overflow-hidden min-h-[480px]">
              <div className="px-4 py-3 border-b border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-2 bg-[var(--bg-sidebar)]/40">
                <div className="flex items-center gap-1.5">
                  {(['soul', 'agent', 'user'] as const).map((k) => (
                    <button
                      key={k}
                      type="button"
                      onClick={() => setIdentityKind(k)}
                      className={`px-3 py-1 rounded-full text-xs font-mono-code cursor-pointer ${
                        identityKind === k
                          ? 'bg-[var(--accent)] text-white'
                          : 'bg-[var(--bg-canvas)] text-[var(--ink-secondary)]'
                      }`}
                    >
                      {k.toUpperCase()}.md
                    </button>
                  ))}
                  {identityKind === 'agent' && (
                    <select
                      value={selectedWsId}
                      onChange={(e) => {
                        setSelectedWsId(e.target.value);
                        void loadIdentity(e.target.value);
                      }}
                      className="ml-2 rounded-full px-3 py-1 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                    >
                      <option value="">全局 AGENT.md</option>
                      {workspaces.map((w) => (
                        <option key={w.id} value={w.id}>
                          工作区覆盖：{w.name}
                        </option>
                      ))}
                    </select>
                  )}
                </div>
                <button
                  type="button"
                  onClick={() => void handleSaveIdentity()}
                  className="inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] cursor-pointer"
                >
                  <Save className="w-3.5 h-3.5" /> 保存文件
                </button>
              </div>
              <textarea
                value={identityDraft}
                onChange={(e) => setIdentityDraft(e.target.value)}
                spellCheck={false}
                className="flex-1 w-full p-4 bg-transparent font-mono-code text-xs leading-relaxed text-[var(--ink-primary)] resize-none focus:outline-none"
              />
            </div>
          </div>
        )}
      </div>

      {/* Create / Edit Persona Modal */}
      {personaModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/40 backdrop-blur-xs flex items-center justify-center p-4">
          <form
            onSubmit={(e) => void handleSavePersona(e)}
            className="w-full max-w-xl rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-surface)] p-5 shadow-2xl space-y-3 animate-fade-up"
          >
            <div className="flex items-center justify-between">
              <h3 className="font-serif-editorial text-lg font-medium text-[var(--ink-primary)]">
                {editingPersonaId ? '编辑人格设定' : '新建自定义人格'}
              </h3>
              <button type="button" onClick={() => setPersonaModalOpen(false)} className="text-[var(--ink-muted)] cursor-pointer">
                <X className="w-4 h-4" />
              </button>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5 text-xs">
              <input
                required
                value={pName}
                onChange={(e) => setPName(e.target.value)}
                placeholder="人格名称（如：温柔英语陪练）"
                className="sm:col-span-2 rounded-xl px-3 py-2 border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
              <input
                type="number"
                step="0.1"
                min="0"
                max="1.5"
                value={pTemp}
                onChange={(e) => setPTemp(Number(e.target.value))}
                placeholder="温度 0.7"
                className="rounded-xl px-3 py-2 font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
            </div>
            <input
              value={pTagline}
              onChange={(e) => setPTagline(e.target.value)}
              placeholder="一句话简介（如：耐心纠错、自然对话、每天整理高频表达）"
              className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
            />
            <div className="space-y-1">
              <label className="text-[11px] font-mono-code text-[var(--ink-muted)]">SOUL.md（性格、语气与价值观）</label>
              <textarea
                rows={4}
                value={pSoul}
                onChange={(e) => setPSoul(e.target.value)}
                className="w-full rounded-xl p-3 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
            </div>
            <div className="space-y-1">
              <label className="text-[11px] font-mono-code text-[var(--ink-muted)]">AGENT.md（行动准则与工具偏好）</label>
              <textarea
                rows={3}
                value={pAgent}
                onChange={(e) => setPAgent(e.target.value)}
                className="w-full rounded-xl p-3 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
            </div>
            <div className="flex justify-end gap-2 pt-1">
              <button
                type="button"
                onClick={() => setPersonaModalOpen(false)}
                className="px-4 py-1.5 rounded-full text-xs text-[var(--ink-secondary)] cursor-pointer"
              >
                取消
              </button>
              <button
                type="submit"
                className="px-4 py-1.5 rounded-full text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] cursor-pointer"
              >
                保存人格
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
};
