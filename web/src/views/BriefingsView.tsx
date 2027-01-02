import React, { useEffect, useMemo, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { AnimatePresence, motion } from 'motion/react';
import {
  CheckCheck,
  Clock,
  Pin,
  Play,
  Plus,
  Sparkles,
  Trash2,
} from 'lucide-react';
import type { Briefing, ProviderView, ScheduledTask, ScheduleType, Workspace } from '../types/api';
import { api } from '../lib/api';
import { soundEngine } from '../lib/sound';
import { AtelierDrawer, EDITORIAL_EASE, SpringSwitch } from '../components/MotionPrimitives';

interface BriefingsViewProps {
  briefings: Briefing[];
  providers: ProviderView[];
  workspaces: Workspace[];
  scheduleRefreshTick?: number;
  onPlayBriefingChimeOnce?: (briefingId?: string | null) => void;
  onRefreshBriefings: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

const CRON_PRESETS = [
  { label: '每日晨报 (08:30)', cron: '0 30 8 * * *', prompt: '结合我的近期目标、待办计划和关注话题，生成一份精炼温暖的每日晨报与今日行动建议。' },
  { label: '午间进度提醒 (12:30)', cron: '0 30 12 * * *', prompt: '检查我今天的计划进度和临近提醒，给出下午优先级建议。' },
  { label: '每周五复盘 (18:00)', cron: '0 0 18 * * FRI', prompt: '梳理本周记忆与完成事项，总结收获并提出下周优化建议。' },
];

function formatCountdown(iso?: string | null, nowMs = Date.now()): string {
  if (!iso) return '未排程';
  const diff = new Date(iso).getTime() - nowMs;
  if (Number.isNaN(diff)) return '待更新';
  if (diff <= 0) return '即将执行';
  const mins = Math.max(1, Math.floor(diff / 60000));
  if (mins < 60) return `${mins} 分钟后`;
  const hours = Math.floor(mins / 60);
  if (hours < 24) return `${hours}h ${mins % 60}m 后`;
  return `${Math.floor(hours / 24)} 天后`;
}

function formatLocalDateTime(iso?: string | null): string {
  if (!iso) return '未指定时间';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return new Intl.DateTimeFormat('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(d);
}

function describeScheduleHuman(task: ScheduledTask): { primary: string; technical: string } {
  if (task.scheduleType === 'ONCE') {
    return {
      primary: `单次 · ${formatLocalDateTime(task.runAt)}`,
      technical: task.runAt ?? '',
    };
  }
  const raw = (task.cronExpression ?? '').trim();
  const parts = raw.split(/\s+/);
  // 6-field Spring cron: sec min hour dom mon dow
  if (parts.length === 6) {
    const [, min, hour, dom, mon, dow] = parts;
    const hh = hour.padStart(2, '0');
    const mm = min.padStart(2, '0');
    if (dom === '*' && mon === '*' && (dow === '*' || dow === '?') && /^\d+$/.test(hour) && /^\d+$/.test(min)) {
      return { primary: `每天 ${hh}:${mm}`, technical: raw };
    }
    if (dom === '*' && mon === '*' && /^\d+$/.test(hour) && /^\d+$/.test(min)) {
      const dowMap: Record<string, string> = {
        MON: '周一', TUE: '周二', WED: '周三', THU: '周四', FRI: '周五', SAT: '周六', SUN: '周日',
        '1': '周一', '2': '周二', '3': '周三', '4': '周四', '5': '周五', '6': '周六', '0': '周日', '7': '周日',
      };
      const label = dowMap[dow.toUpperCase()] ?? `周 ${dow}`;
      return { primary: `每${label} ${hh}:${mm}`, technical: raw };
    }
  }
  return { primary: raw || 'Cron 调度', technical: raw };
}

function stripBriefingExcerpt(md: string): string {
  return md
    .replace(/^\s{0,3}(?:#{1,6}\s+|[-*+]\s+|>\s+)/gm, '')
    .replace(/[*`]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function stripDuplicateLeadingTitle(md: string, title: string): string {
  const lines = md.replace(/\r\n/g, '\n').split('\n');
  const firstIdx = lines.findIndex((l) => l.trim().length > 0);
  if (firstIdx === -1) return md;
  const first = lines[firstIdx].trim();
  if (first.startsWith('# ')) {
    const h1 = first.slice(2).trim();
    const norm = (s: string) => s.replace(/[\s·\-—:：]/g, '').toLowerCase();
    if (norm(h1).startsWith(norm(title)) || norm(title).startsWith(norm(h1))) {
      return lines.slice(firstIdx + 1).join('\n').trimStart();
    }
  }
  return md;
}

function estimateReadingMins(md: string): number {
  return Math.max(1, Math.round(md.replace(/\s+/g, '').length / 380));
}

function taskStatusLabel(status?: string | null): { label: string; color: string } | null {
  if (!status) return null;
  if (status === 'SUCCESS') return { label: '上次成功', color: 'text-[var(--sage)]' };
  if (status === 'LOCAL_FALLBACK') return { label: '本地摘要', color: 'text-[var(--brass)]' };
  if (status === 'FAILED') return { label: '执行失败', color: 'text-[var(--crimson)]' };
  return { label: status, color: 'text-[var(--ink-muted)]' };
}

export const BriefingsView: React.FC<BriefingsViewProps> = ({
  briefings,
  providers,
  workspaces,
  scheduleRefreshTick = 0,
  onPlayBriefingChimeOnce,
  onRefreshBriefings,
  onToast,
}) => {
  const [schedules, setSchedules] = useState<ScheduledTask[]>([]);
  const [selectedBriefingId, setSelectedBriefingId] = useState<string | null>(briefings[0]?.id ?? null);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [runningId, setRunningId] = useState<string | null>(null);
  const [expandedCronId, setExpandedCronId] = useState<string | null>(null);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const [name, setName] = useState('');
  const [desc, setDesc] = useState('');
  const [scheduleType, setScheduleType] = useState<ScheduleType>('CRON');
  const [cronExpression, setCronExpression] = useState('0 30 8 * * *');
  const [runAt, setRunAt] = useState('');
  const [prompt, setPrompt] = useState('');
  const [providerId, setProviderId] = useState(providers.find((p) => p.isDefault)?.id ?? 'deepseek');
  const [workspaceId, setWorkspaceId] = useState('');

  const loadSchedules = async () => {
    try {
      const res = await api.listSchedules();
      setSchedules(res.items);
    } catch {
      // ignore
    }
  };

  useEffect(() => {
    void loadSchedules();
  }, [scheduleRefreshTick]);

  useEffect(() => {
    const timer = window.setInterval(() => setNowMs(Date.now()), 30000);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    if (!selectedBriefingId && briefings.length > 0) setSelectedBriefingId(briefings[0].id);
  }, [briefings, selectedBriefingId]);

  const upcoming24h = useMemo(() => {
    const limit = nowMs + 24 * 3600 * 1000;
    return schedules.filter((s) => s.enabled && s.nextRunAt && new Date(s.nextRunAt).getTime() <= limit);
  }, [schedules, nowMs]);

  const handleCreateSchedule = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || !prompt.trim()) return;
    try {
      await api.createSchedule({
        name: name.trim(),
        description: desc.trim() || null,
        scheduleType,
        cronExpression: scheduleType === 'CRON' ? cronExpression.trim() : null,
        runAt: scheduleType === 'ONCE' && runAt ? new Date(runAt).toISOString() : null,
        prompt: prompt.trim(),
        providerId: providerId || null,
        workspaceId: workspaceId || null,
        deliverBriefing: true,
        enabled: true,
      });
      setName('');
      setDesc('');
      setPrompt('');
      setDrawerOpen(false);
      await loadSchedules();
      onToast('定时任务已创建并纳入本地调度引擎', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleRunNow = async (task: ScheduledTask) => {
    setRunningId(task.id);
    try {
      const created = await api.runScheduleNow(task.id);
      if (onPlayBriefingChimeOnce) {
        onPlayBriefingChimeOnce(created?.id ?? null);
      } else {
        soundEngine.playBriefingChime();
      }
      await Promise.all([loadSchedules(), onRefreshBriefings()]);
      if (created?.id) setSelectedBriefingId(created.id);
      onToast(`任务「${task.name}」执行完成，简报已送达阅读室`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    } finally {
      setRunningId(null);
    }
  };

  const handleToggleSchedule = async (task: ScheduledTask) => {
    try {
      await api.updateSchedule(task.id, { ...task, enabled: !task.enabled });
      await loadSchedules();
      soundEngine.playSoftTick();
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleDeleteSchedule = async (id: string) => {
    try {
      await api.deleteSchedule(id);
      await loadSchedules();
      onToast('已删除定时任务', 'info');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handlePatchBriefing = async (b: Briefing, patch: { unread?: boolean; pinned?: boolean }) => {
    try {
      await api.patchBriefing(b.id, patch);
      await onRefreshBriefings();
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleDeleteBriefing = async (id: string) => {
    try {
      await api.deleteBriefing(id);
      if (selectedBriefingId === id) setSelectedBriefingId(null);
      await onRefreshBriefings();
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const selectedBriefing = briefings.find((b) => b.id === selectedBriefingId) ?? briefings[0] ?? null;
  const todayStr = new Date().toLocaleDateString('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' });

  return (
    <div className="h-full flex flex-col overflow-hidden">
      {/* Full-bleed Panoramic Kinfolk / Monocle Masthead */}
      <div className="relative shrink-0 border-b border-[var(--border-soft)] overflow-hidden">
        <img
          src="/art/briefing-masthead.jpg"
          alt="Morning Briefing Atelier"
          className="absolute inset-0 w-full h-full object-cover object-right"
        />
        <div className="absolute inset-0" style={{ background: 'var(--masthead-scrim)' }} />

        <div className="relative z-10 px-8 lg:px-10 py-7 flex flex-wrap items-end justify-between gap-6">
          <div className="space-y-2 max-w-2xl">
            <div className="eyebrow">MUSE PROACTIVE EDITION · {todayStr}</div>
            <h1 className="font-display text-4xl sm:text-[42px] text-[var(--ink-primary)]">
              主动简报与时间轴调度
            </h1>
            <div className="flex flex-wrap items-center gap-6 pt-1 text-xs text-[var(--ink-secondary)]">
              <span>
                活跃任务 <strong className="font-serif-editorial text-lg text-[var(--ink-primary)] ml-1">{schedules.filter((s) => s.enabled).length}</strong>
              </span>
              <span className="w-px h-3.5 bg-[var(--border-strong)]" />
              <span>
                24h 内触发 <strong className="font-serif-editorial text-lg text-[var(--accent)] ml-1">{upcoming24h.length}</strong>
              </span>
              <span className="w-px h-3.5 bg-[var(--border-strong)]" />
              <span>
                已归档简报 <strong className="font-serif-editorial text-lg text-[var(--ink-primary)] ml-1">{briefings.length}</strong>
              </span>
            </div>
          </div>

          <button
            type="button"
            onClick={() => setDrawerOpen(true)}
            className="tactile-btn inline-flex items-center gap-2 rounded-xl px-5 py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
          >
            <Plus className="w-4 h-4" />
            新建定时任务
          </button>
        </div>
      </div>

      {/* Borderless Architectural 12-Col Split (NO nested boxes!) */}
      <div className="flex-1 min-h-0 grid grid-cols-1 lg:grid-cols-12">
        {/* Left Column: Hairline Schedule Timeline + Archive Ledger */}
        <div className="lg:col-span-5 border-r border-[var(--border-soft)] flex flex-col min-h-0">
          {/* Schedules */}
          <div className="flex flex-col max-h-[48%] border-b border-[var(--border-soft)] min-h-0">
            <div className="px-8 py-3.5 flex items-center justify-between border-b border-[var(--border-soft)]">
              <span className="eyebrow">SCHEDULE TIMELINE · {schedules.length}</span>
              <span className="text-[11px] text-[var(--ink-muted)]">支持对话直接创建</span>
            </div>
            <div className="flex-1 overflow-y-auto divide-y divide-[var(--border-soft)]">
              {schedules.length === 0 ? (
                <div className="px-8 py-10 text-xs text-[var(--ink-muted)] leading-relaxed">
                  暂无定时任务。点击右上角「新建定时任务」，或直接在对话工作台说「帮我添加每日晨报」。
                </div>
              ) : (
                schedules.map((t) => {
                  const st = taskStatusLabel(t.lastRunStatus ?? t.lastStatus);
                  return (
                    <div
                      key={t.id}
                      className={`px-8 py-4 transition-colors hover:bg-[var(--bg-surface)]/80 ${
                        t.enabled ? '' : 'opacity-60'
                      }`}
                    >
                      <div className="flex items-start justify-between gap-3">
                        <div className="flex items-start gap-3 min-w-0">
                          <div className="pt-0.5">
                            <SpringSwitch
                              checked={t.enabled}
                              onChange={() => void handleToggleSchedule(t)}
                              title={t.enabled ? '停用' : '启用'}
                            />
                          </div>
                          <div className="min-w-0 space-y-1">
                            <div className="text-[14px] font-medium text-[var(--ink-primary)] truncate">{t.name}</div>
                            <div className="flex flex-wrap items-center gap-2.5 text-[11px] font-mono-code text-[var(--ink-muted)]">
                              <button
                                type="button"
                                onClick={() => setExpandedCronId((id) => (id === t.id ? null : t.id))}
                                title="点击展开原始 Cron / 时区详情"
                                className="inline-flex items-center gap-1 hover:text-[var(--ink-primary)] cursor-pointer"
                              >
                                <Clock className="w-3 h-3 text-[var(--brass)]" />
                                <span>{describeScheduleHuman(t).primary}</span>
                              </button>
                              {t.enabled && t.nextRunAt && (
                                <span className="text-[var(--accent)] font-medium">{formatCountdown(t.nextRunAt, nowMs)}</span>
                              )}
                              {st && <span className={st.color}>{st.label}</span>}
                            </div>
                            {expandedCronId === t.id && (
                              <div className="text-[10.5px] font-mono-code text-[var(--ink-muted)] pt-0.5">
                                表达式：{describeScheduleHuman(t).technical} · 本地时区 ({Intl.DateTimeFormat().resolvedOptions().timeZone})
                              </div>
                            )}
                          </div>
                        </div>

                        <div className="flex items-center gap-1.5 shrink-0">
                          <button
                            type="button"
                            disabled={runningId === t.id}
                            onClick={() => void handleRunNow(t)}
                            className="inline-flex items-center gap-1 px-3 py-1 rounded-lg text-[11px] font-medium text-[var(--accent)] hover:bg-[var(--accent-soft)] disabled:opacity-40 transition-colors cursor-pointer"
                          >
                            <Play className="w-3 h-3" />
                            {runningId === t.id ? '生成中…' : '运行'}
                          </button>
                          <button
                            type="button"
                            onClick={() => void handleDeleteSchedule(t.id)}
                            className="p-1.5 text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </div>
                      <p className="mt-2 pl-13 text-[12px] text-[var(--ink-muted)] line-clamp-2 leading-relaxed">
                        {t.prompt}
                      </p>
                    </div>
                  );
                })
              )}
            </div>
          </div>

          {/* Archive Inbox */}
          <div className="flex-1 min-h-0 flex flex-col">
            <div className="px-8 py-3.5 border-b border-[var(--border-soft)]">
              <span className="eyebrow">ISSUE ARCHIVE · {briefings.length}</span>
            </div>
            <div className="flex-1 overflow-y-auto divide-y divide-[var(--border-soft)]">
              {briefings.length === 0 ? (
                <div className="px-8 py-10 text-xs text-[var(--ink-muted)]">
                  运行任意定时任务后，主动简报将自动投递至此。
                </div>
              ) : (
                briefings.map((b) => {
                  const active = selectedBriefing?.id === b.id;
                  return (
                    <button
                      key={b.id}
                      type="button"
                      onClick={() => {
                        setSelectedBriefingId(b.id);
                        if (b.unread) void handlePatchBriefing(b, { unread: false });
                      }}
                      className={`relative w-full text-left px-8 py-4 transition-colors cursor-pointer ${
                        active ? 'bg-[var(--bg-surface)]' : 'hover:bg-[var(--bg-surface)]/55'
                      }`}
                    >
                      {active && <span className="absolute left-0 top-0 bottom-0 w-[3px] bg-[var(--accent)]" />}
                      <div className="flex items-center justify-between gap-2">
                        <span className="flex items-center gap-2 text-[14px] font-medium text-[var(--ink-primary)] truncate">
                          {b.unread && <span className="w-1.5 h-1.5 rounded-full bg-[var(--accent)] shrink-0" />}
                          {b.pinned && <Pin className="w-3 h-3 text-[var(--brass)] shrink-0" />}
                          <span className="truncate">{b.title}</span>
                        </span>
                        <span className="text-[11px] font-mono-code text-[var(--ink-muted)] shrink-0">
                          {new Date(b.createdAt).toLocaleDateString('zh-CN')}
                        </span>
                      </div>
                      <p className="mt-1.5 text-[12px] text-[var(--ink-muted)] line-clamp-2 leading-relaxed">
                        {stripBriefingExcerpt(b.contentMarkdown)}
                      </p>
                    </button>
                  );
                })
              )}
            </div>
          </div>
        </div>

        {/* Right Column: Monocle / Kinfolk Magazine Reading Room */}
        <div className="lg:col-span-7 flex flex-col min-h-0 bg-[var(--bg-surface)]/75">
          <AnimatePresence mode="wait">
            {selectedBriefing ? (
              <motion.article
                key={selectedBriefing.id}
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                className="flex-1 overflow-y-auto px-10 lg:px-14 py-9"
              >
                <div className="max-w-[66ch]">
                  <div className="flex items-center justify-between gap-4 pb-4 border-b border-[var(--border-soft)]">
                    <div className="flex items-center gap-3 text-[11px] font-mono-code uppercase tracking-[0.16em] text-[var(--brass)]">
                      <span>{selectedBriefing.category || 'MUSE BRIEFING'}</span>
                      <span>·</span>
                      <span>约 {estimateReadingMins(selectedBriefing.contentMarkdown)} 分钟阅读</span>
                    </div>
                    <div className="flex items-center gap-1">
                      <button
                        type="button"
                        onClick={() => void handlePatchBriefing(selectedBriefing, { pinned: !selectedBriefing.pinned })}
                        className={`p-2 rounded-lg transition-colors cursor-pointer ${
                          selectedBriefing.pinned ? 'text-[var(--brass)] bg-[var(--brass-soft)]' : 'text-[var(--ink-muted)] hover:text-[var(--ink-primary)]'
                        }`}
                        title="置顶简报"
                      >
                        <Pin className="w-4 h-4" />
                      </button>
                      <button
                        type="button"
                        onClick={() => void handlePatchBriefing(selectedBriefing, { unread: false })}
                        className="p-2 rounded-lg text-[var(--ink-muted)] hover:text-[var(--sage)] transition-colors cursor-pointer"
                        title="标为已读"
                      >
                        <CheckCheck className="w-4 h-4" />
                      </button>
                      <button
                        type="button"
                        onClick={() => void handleDeleteBriefing(selectedBriefing.id)}
                        className="p-2 rounded-lg text-[var(--ink-muted)] hover:text-[var(--crimson)] transition-colors cursor-pointer"
                        title="删除简报"
                      >
                        <Trash2 className="w-4 h-4" />
                      </button>
                    </div>
                  </div>

                  <h2 className="font-display text-3xl sm:text-[38px] text-[var(--ink-primary)] mt-6">
                    {selectedBriefing.title}
                  </h2>
                  <div className="mt-2 pb-6 mb-7 border-b border-[var(--border-strong)] text-xs font-mono-code text-[var(--ink-muted)]">
                    刊发时间 · {new Date(selectedBriefing.createdAt).toLocaleString('zh-CN')}
                  </div>

                  <div className="a1ex-prose">
                    <ReactMarkdown remarkPlugins={[remarkGfm]}>
                      {stripDuplicateLeadingTitle(selectedBriefing.contentMarkdown, selectedBriefing.title)}
                    </ReactMarkdown>
                  </div>
                </div>
              </motion.article>
            ) : (
              <div className="flex-1 flex flex-col items-center justify-center p-12 text-center text-[var(--ink-muted)]">
                <Sparkles className="w-8 h-8 mb-3 opacity-35 text-[var(--brass)]" />
                <div className="font-display text-2xl text-[var(--ink-secondary)]">主动简报阅读室</div>
                <p className="text-xs mt-1.5 max-w-sm leading-relaxed">
                  在左侧选择一份简报阅读，或点击「运行」立即生成今日晨报。
                </p>
              </div>
            )}
          </AnimatePresence>
        </div>
      </div>

      {/* Slide-over Drawer for Creating Schedule */}
      <AtelierDrawer
        open={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        eyebrow="MUSE SCHEDULER"
        title="新建定时任务"
        subtitle="兼容标准 5 段与 Spring 6 段 Cron 表达式；也可直接在对话中用自然语言让 A1ex 帮你创建。"
      >
        <form onSubmit={(e) => void handleCreateSchedule(e)} className="space-y-5 text-xs">
          <div className="space-y-2">
            <div className="eyebrow">QUICK PRESETS</div>
            <div className="flex flex-wrap gap-1.5">
              {CRON_PRESETS.map((p) => (
                <button
                  key={p.label}
                  type="button"
                  onClick={() => {
                    setName(p.label);
                    setScheduleType('CRON');
                    setCronExpression(p.cron);
                    setPrompt(p.prompt);
                  }}
                  className="px-3 py-1.5 rounded-lg bg-[var(--accent-soft)] text-[var(--accent)] hover:opacity-85 cursor-pointer font-medium"
                >
                  {p.label}
                </button>
              ))}
            </div>
          </div>

          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">任务名称</label>
            <input
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="例如：每日晨报 · 计划与比价追踪"
              className="w-full hairline-input py-2 text-sm text-[var(--ink-primary)]"
            />
          </div>

          <div className="grid grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <label className="text-[11px] text-[var(--ink-muted)]">调度类型</label>
              <select
                value={scheduleType}
                onChange={(e) => setScheduleType(e.target.value as ScheduleType)}
                className="w-full hairline-input py-2 text-xs text-[var(--ink-primary)] bg-transparent"
              >
                <option value="CRON" className="bg-[var(--bg-surface)]">周期 Cron</option>
                <option value="ONCE" className="bg-[var(--bg-surface)]">单次执行</option>
              </select>
            </div>
            <div className="space-y-1.5">
              <label className="text-[11px] text-[var(--ink-muted)]">
                {scheduleType === 'CRON' ? 'Cron 表达式' : '触发时间'}
              </label>
              {scheduleType === 'CRON' ? (
                <input
                  required
                  value={cronExpression}
                  onChange={(e) => setCronExpression(e.target.value)}
                  placeholder="0 30 8 * * *"
                  className="w-full hairline-input py-2 font-mono-code text-xs text-[var(--ink-primary)]"
                />
              ) : (
                <input
                  required
                  type="datetime-local"
                  value={runAt}
                  onChange={(e) => setRunAt(e.target.value)}
                  className="w-full hairline-input py-2 text-xs text-[var(--ink-primary)]"
                />
              )}
            </div>
          </div>

          <div className="grid grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <label className="text-[11px] text-[var(--ink-muted)]">执行模型</label>
              <select
                value={providerId}
                onChange={(e) => setProviderId(e.target.value)}
                className="w-full hairline-input py-2 text-xs text-[var(--ink-primary)] bg-transparent"
              >
                {providers.map((p) => (
                  <option key={p.id} value={p.id} className="bg-[var(--bg-surface)]">
                    {p.displayName}
                  </option>
                ))}
              </select>
            </div>
            <div className="space-y-1.5">
              <label className="text-[11px] text-[var(--ink-muted)]">关联工作区</label>
              <select
                value={workspaceId}
                onChange={(e) => setWorkspaceId(e.target.value)}
                className="w-full hairline-input py-2 text-xs text-[var(--ink-primary)] bg-transparent"
              >
                <option value="" className="bg-[var(--bg-surface)]">不限定工作区</option>
                {workspaces.map((w) => (
                  <option key={w.id} value={w.id} className="bg-[var(--bg-surface)]">
                    {w.name}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">执行指令 Prompt</label>
            <textarea
              required
              rows={4}
              value={prompt}
              onChange={(e) => setPrompt(e.target.value)}
              placeholder="输入给 A1ex 的自主执行指令…"
              className="w-full rounded-xl p-3 text-xs leading-relaxed border border-[var(--border-soft)] bg-[var(--bg-canvas)] focus:outline-none focus:border-[var(--accent)]"
            />
          </div>

          <div className="pt-3 flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setDrawerOpen(false)}
              className="px-4 py-2 text-xs text-[var(--ink-secondary)] cursor-pointer"
            >
              取消
            </button>
            <button
              type="submit"
              className="tactile-btn px-5 py-2 rounded-xl text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
            >
              保存并启动调度
            </button>
          </div>
        </form>
      </AtelierDrawer>
    </div>
  );
};
