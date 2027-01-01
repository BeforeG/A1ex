import React, { useEffect, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import {
  Bell,
  CalendarClock,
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

interface BriefingsViewProps {
  briefings: Briefing[];
  providers: ProviderView[];
  workspaces: Workspace[];
  onRefreshBriefings: () => Promise<void>;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

const CRON_PRESETS = [
  { label: '每日晨报 (08:30)', cron: '0 30 8 * * *', prompt: '结合我的近期目标、待办计划和关注话题，生成一份精炼温暖的每日晨报与今日行动建议。' },
  { label: '午间进度提醒 (12:30)', cron: '0 30 12 * * *', prompt: '检查我今天的计划进度和临近提醒，给出下午优先级建议。' },
  { label: '每周五复盘 (18:00)', cron: '0 0 18 * * FRI', prompt: '梳理本周记忆与完成事项，总结收获并提出下周优化建议。' },
];

export const BriefingsView: React.FC<BriefingsViewProps> = ({
  briefings,
  providers,
  workspaces,
  onRefreshBriefings,
  onToast,
}) => {
  const [schedules, setSchedules] = useState<ScheduledTask[]>([]);
  const [selectedBriefingId, setSelectedBriefingId] = useState<string | null>(briefings[0]?.id ?? null);
  const [creating, setCreating] = useState(false);
  const [runningId, setRunningId] = useState<string | null>(null);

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
      // M3 pending or offline
    }
  };

  useEffect(() => {
    void loadSchedules();
  }, []);

  useEffect(() => {
    if (!selectedBriefingId && briefings.length > 0) {
      setSelectedBriefingId(briefings[0].id);
    }
  }, [briefings, selectedBriefingId]);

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
      setCreating(false);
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
      soundEngine.playBriefingChime();
      await Promise.all([loadSchedules(), onRefreshBriefings()]);
      if (created?.id) setSelectedBriefingId(created.id);
      onToast(`任务「${task.name}」执行完成，已生成简报`, 'success');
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

  return (
    <div className="h-full flex flex-col bg-[var(--bg-canvas)]">
      <header className="px-6 py-4 border-b border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-serif-editorial text-2xl font-medium text-[var(--ink-primary)]">
            Muse 主动简报与定时任务
          </h2>
          <p className="text-xs text-[var(--ink-muted)] mt-0.5">
            让 A1ex 按周期自主调用工具、检索你的记忆与知识库，把真正关心的内容整理成精炼简报推送给你
          </p>
        </div>
        <button
          type="button"
          onClick={() => setCreating((v) => !v)}
          className="inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-xs font-medium bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)] cursor-pointer shadow-xs"
        >
          <Plus className="w-3.5 h-3.5" />
          新建定时任务
        </button>
      </header>

      {creating && (
        <form
          onSubmit={(e) => void handleCreateSchedule(e)}
          className="mx-6 mt-4 p-4 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] space-y-3 animate-fade-up"
        >
          <div className="flex flex-wrap items-center gap-1.5">
            <span className="text-[11px] text-[var(--ink-muted)] mr-1">快捷模板：</span>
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
                className="px-2.5 py-1 rounded-full text-[11px] bg-[var(--accent-soft)] text-[var(--accent)] hover:opacity-85 cursor-pointer"
              >
                {p.label}
              </button>
            ))}
          </div>

          <div className="grid grid-cols-1 md:grid-cols-4 gap-3">
            <input
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="任务名称（如：每日晨报）"
              className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)] focus:outline-none focus:border-[var(--accent)]"
            />
            <select
              value={scheduleType}
              onChange={(e) => setScheduleType(e.target.value as ScheduleType)}
              className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
            >
              <option value="CRON">周期 Cron 表达式</option>
              <option value="ONCE">单次定时执行</option>
            </select>
            {scheduleType === 'CRON' ? (
              <input
                required
                value={cronExpression}
                onChange={(e) => setCronExpression(e.target.value)}
                placeholder="0 30 8 * * *"
                className="rounded-xl px-3 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
            ) : (
              <input
                required
                type="datetime-local"
                value={runAt}
                onChange={(e) => setRunAt(e.target.value)}
                className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              />
            )}
            <select
              value={workspaceId}
              onChange={(e) => setWorkspaceId(e.target.value)}
              className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
            >
              <option value="">不限定工作区</option>
              {workspaces.map((w) => (
                <option key={w.id} value={w.id}>
                  工作区：{w.name}
                </option>
              ))}
            </select>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-4 gap-3">
            <textarea
              required
              rows={2}
              value={prompt}
              onChange={(e) => setPrompt(e.target.value)}
              placeholder="输入给 A1ex 的自主执行指令（可要求总结计划、比价跟踪、信息整理等）…"
              className="md:col-span-3 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)] focus:outline-none focus:border-[var(--accent)]"
            />
            <div className="flex flex-col justify-between gap-2">
              <select
                value={providerId}
                onChange={(e) => setProviderId(e.target.value)}
                className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
              >
                {providers.map((p) => (
                  <option key={p.id} value={p.id}>
                    模型：{p.displayName}
                  </option>
                ))}
              </select>
              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setCreating(false)}
                  className="px-3 py-1.5 rounded-xl text-xs text-[var(--ink-secondary)] cursor-pointer"
                >
                  取消
                </button>
                <button
                  type="submit"
                  className="px-4 py-1.5 rounded-xl text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
                >
                  保存任务
                </button>
              </div>
            </div>
          </div>
        </form>
      )}

      <div className="flex-1 min-h-0 grid grid-cols-1 lg:grid-cols-12 gap-5 p-6">
        {/* Left: Scheduled tasks + Briefing list */}
        <div className="lg:col-span-5 flex flex-col min-h-0 gap-4">
          {/* Schedules card */}
          <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] flex flex-col max-h-[45%] overflow-hidden">
            <div className="px-4 py-3 border-b border-[var(--border-soft)] flex items-center justify-between">
              <span className="flex items-center gap-2 text-xs font-semibold text-[var(--ink-primary)]">
                <CalendarClock className="w-4 h-4 text-[var(--accent)]" />
                定时任务引擎 ({schedules.length})
              </span>
            </div>
            <div className="flex-1 overflow-y-auto p-3 space-y-2">
              {schedules.length === 0 ? (
                <div className="py-5 text-center text-xs text-[var(--ink-muted)]">
                  还没有定时任务，可点击右上角使用「每日晨报」模板一键创建
                </div>
              ) : (
                schedules.map((t) => (
                  <div
                    key={t.id}
                    className="rounded-xl p-3 border border-[var(--border-soft)] bg-[var(--bg-canvas)] space-y-1.5"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex items-center gap-2 min-w-0">
                        <input
                          type="checkbox"
                          checked={t.enabled}
                          onChange={() => void handleToggleSchedule(t)}
                          className="accent-[var(--accent)] cursor-pointer"
                        />
                        <span className="text-xs font-medium text-[var(--ink-primary)] truncate">{t.name}</span>
                      </div>
                      <div className="flex items-center gap-1 shrink-0">
                        <button
                          type="button"
                          disabled={runningId === t.id}
                          onClick={() => void handleRunNow(t)}
                          title="立即执行并生成简报"
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[11px] bg-[var(--accent-soft)] text-[var(--accent)] hover:opacity-85 disabled:opacity-40 cursor-pointer"
                        >
                          <Play className="w-3 h-3" />
                          {runningId === t.id ? '生成中…' : '立即运行'}
                        </button>
                        <button
                          type="button"
                          onClick={() => void handleDeleteSchedule(t.id)}
                          className="p-1 text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </div>
                    <div className="flex items-center gap-2 text-[11px] text-[var(--ink-muted)] font-mono-code">
                      <Clock className="w-3 h-3" />
                      <span>{t.scheduleType === 'CRON' ? t.cronExpression : t.runAt?.slice(0, 16)}</span>
                      {t.lastStatus && <span className="ml-auto text-[var(--sage)]">{t.lastStatus}</span>}
                    </div>
                  </div>
                ))
              )}
            </div>
          </div>

          {/* Briefing list */}
          <div className="flex-1 min-h-0 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] flex flex-col overflow-hidden">
            <div className="px-4 py-3 border-b border-[var(--border-soft)] flex items-center justify-between">
              <span className="flex items-center gap-2 text-xs font-semibold text-[var(--ink-primary)]">
                <Bell className="w-4 h-4 text-[var(--accent)]" />
                简报收件箱 ({briefings.length})
              </span>
            </div>
            <div className="flex-1 overflow-y-auto p-3 space-y-2">
              {briefings.length === 0 ? (
                <div className="py-8 text-center text-xs text-[var(--ink-muted)]">
                  暂无主动推送简报，触发任意定时任务后内容将自动投递到这里
                </div>
              ) : (
                briefings.map((b) => {
                  const active = selectedBriefing?.id === b.id;
                  return (
                    <div
                      key={b.id}
                      onClick={() => {
                        setSelectedBriefingId(b.id);
                        if (b.unread) void handlePatchBriefing(b, { unread: false });
                      }}
                      className={`rounded-xl p-3 border cursor-pointer transition-colors ${
                        active
                          ? 'border-[var(--accent-ring)] bg-[var(--accent-soft)]/50'
                          : 'border-[var(--border-soft)] bg-[var(--bg-canvas)] hover:bg-[var(--bg-surface-hover)]'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="flex items-center gap-1.5 text-xs font-medium text-[var(--ink-primary)] truncate">
                          {b.unread && <span className="w-2 h-2 rounded-full bg-[var(--accent)] shrink-0" />}
                          {b.pinned && <Pin className="w-3 h-3 text-[var(--amber)] shrink-0" />}
                          <span className="truncate">{b.title}</span>
                        </span>
                        <span className="text-[10px] text-[var(--ink-muted)] shrink-0">
                          {new Date(b.createdAt).toLocaleDateString('zh-CN')}
                        </span>
                      </div>
                      <div className="mt-1 text-[11px] text-[var(--ink-muted)] line-clamp-2">
                        {b.contentMarkdown.replace(/[#*`>-]/g, '')}
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          </div>
        </div>

        {/* Right: Reading canvas */}
        <div className="lg:col-span-7 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] flex flex-col min-h-0 overflow-hidden">
          {selectedBriefing ? (
            <>
              <div className="px-6 py-4 border-b border-[var(--border-soft)] flex items-center justify-between gap-3">
                <div>
                  <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[10.5px] font-medium bg-[var(--accent-soft)] text-[var(--accent)] mb-1.5">
                    <Sparkles className="w-3 h-3" />
                    {selectedBriefing.category || 'A1ex 简报'}
                  </span>
                  <h3 className="font-serif-editorial text-xl font-medium text-[var(--ink-primary)]">
                    {selectedBriefing.title}
                  </h3>
                  <div className="text-[11px] text-[var(--ink-muted)] mt-0.5">
                    生成于 {new Date(selectedBriefing.createdAt).toLocaleString('zh-CN')}
                  </div>
                </div>
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => void handlePatchBriefing(selectedBriefing, { pinned: !selectedBriefing.pinned })}
                    className={`p-2 rounded-xl border border-[var(--border-soft)] cursor-pointer ${
                      selectedBriefing.pinned ? 'bg-[var(--amber-soft)] text-[var(--amber)]' : 'text-[var(--ink-muted)]'
                    }`}
                    title="置顶简报"
                  >
                    <Pin className="w-4 h-4" />
                  </button>
                  <button
                    type="button"
                    onClick={() => void handlePatchBriefing(selectedBriefing, { unread: false })}
                    className="p-2 rounded-xl border border-[var(--border-soft)] text-[var(--ink-muted)] hover:text-[var(--sage)] cursor-pointer"
                    title="标为已读"
                  >
                    <CheckCheck className="w-4 h-4" />
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleDeleteBriefing(selectedBriefing.id)}
                    className="p-2 rounded-xl border border-[var(--border-soft)] text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                    title="删除简报"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
              <div className="flex-1 overflow-y-auto px-6 py-5 a1ex-prose">
                <ReactMarkdown remarkPlugins={[remarkGfm]}>{selectedBriefing.contentMarkdown}</ReactMarkdown>
              </div>
            </>
          ) : (
            <div className="flex-1 flex flex-col items-center justify-center p-8 text-center text-[var(--ink-muted)]">
              <Sparkles className="w-8 h-8 mb-3 opacity-40 text-[var(--accent)]" />
              <div className="font-serif-editorial text-lg text-[var(--ink-secondary)]">主动简报阅读室</div>
              <p className="text-xs mt-1 max-w-sm">
                在左侧选择一份简报阅读，或立即运行一条定时任务，让 A1ex 为你生成今日洞察。
              </p>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
