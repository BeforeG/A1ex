import React, { useEffect, useState } from 'react';
import {
  AlarmClock,
  CheckCircle2,
  Circle,
  Globe,
  Mail,
  Plus,
  Send,
  Settings2,
  Tag,
  Target,
  Trash2,
  TrendingDown,
} from 'lucide-react';
import type { Alarm, EmailConfigView, EmailDraft, Plan, PriceWatch } from '../types/api';
import { api } from '../lib/api';
import { soundEngine } from '../lib/sound';

interface LifeViewProps {
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

export const LifeView: React.FC<LifeViewProps> = ({ onToast }) => {
  const [tab, setTab] = useState<'alarms' | 'plans' | 'prices' | 'email'>('alarms');

  // Alarms
  const [alarms, setAlarms] = useState<Alarm[]>([]);
  const [alarmTitle, setAlarmTitle] = useState('');
  const [alarmTime, setAlarmTime] = useState('');
  const [alarmRepeat, setAlarmRepeat] = useState('');
  const [alarmNote, setAlarmNote] = useState('');

  // Plans
  const [plans, setPlans] = useState<Plan[]>([]);
  const [planTitle, setPlanTitle] = useState('');
  const [planCategory, setPlanCategory] = useState('学习与成长');
  const [planDate, setPlanDate] = useState('');
  const [planItemsRaw, setPlanItemsRaw] = useState('');

  // Prices
  const [watches, setWatches] = useState<PriceWatch[]>([]);
  const [prodName, setProdName] = useState('');
  const [prodCat, setProdCat] = useState('数码');
  const [prodTarget, setProdTarget] = useState('');
  const [quoteWatchId, setQuoteWatchId] = useState<string | null>(null);
  const [quoteSource, setQuoteSource] = useState('');
  const [quotePrice, setQuotePrice] = useState('');
  const [quoteUrl, setQuoteUrl] = useState('');
  const [fetchingPriceId, setFetchingPriceId] = useState<string | null>(null);

  // Email
  const [emailConfig, setEmailConfig] = useState<EmailConfigView | null>(null);
  const [showSmtp, setShowSmtp] = useState(false);
  const [smtpHost, setSmtpHost] = useState('smtp.qq.com');
  const [smtpPort, setSmtpPort] = useState(587);
  const [smtpUser, setSmtpUser] = useState('');
  const [smtpFrom, setSmtpFrom] = useState('');
  const [smtpPass, setSmtpPass] = useState('');
  const [drafts, setDrafts] = useState<EmailDraft[]>([]);
  const [draftTo, setDraftTo] = useState('');
  const [draftSubj, setDraftSubj] = useState('');
  const [draftBody, setDraftBody] = useState('');
  const [confirmSendDraft, setConfirmSendDraft] = useState<EmailDraft | null>(null);
  const [sendingEmail, setSendingEmail] = useState(false);

  const loadAll = async () => {
    try {
      const [al, pl, pr, ec, ed] = await Promise.all([
        api.listAlarms().catch(() => ({ items: [] })),
        api.listPlans().catch(() => ({ items: [] })),
        api.listPriceWatches().catch(() => ({ items: [] })),
        api.getEmailConfig().catch(() => null),
        api.listEmailDrafts().catch(() => ({ items: [] })),
      ]);
      setAlarms(al.items);
      setPlans(pl.items);
      setWatches(pr.items);
      if (ec) {
        setEmailConfig(ec);
        setSmtpHost(ec.host || 'smtp.qq.com');
        setSmtpPort(ec.port || 587);
        setSmtpUser(ec.username || '');
        setSmtpFrom(ec.fromAddress || '');
      }
      setDrafts(ed.items);
    } catch {
      // ignore
    }
  };

  useEffect(() => {
    void loadAll();
  }, []);

  const handleCreateAlarm = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!alarmTitle.trim() || !alarmTime) return;
    try {
      await api.createAlarm({
        title: alarmTitle.trim(),
        triggerAt: new Date(alarmTime).toISOString(),
        repeatRule: alarmRepeat || undefined,
        note: alarmNote.trim() || undefined,
      });
      setAlarmTitle('');
      setAlarmTime('');
      setAlarmNote('');
      await loadAll();
      soundEngine.playSoftTick();
      onToast('闹钟提醒已设定', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleCreatePlan = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!planTitle.trim()) return;
    const items = planItemsRaw
      .split('\n')
      .map((s) => s.trim())
      .filter(Boolean)
      .map((title, idx) => ({ title, done: false, priority: 2, sortOrder: idx }));
    try {
      await api.createPlan({
        title: planTitle.trim(),
        category: planCategory,
        targetDate: planDate || null,
        items,
      });
      setPlanTitle('');
      setPlanItemsRaw('');
      await loadAll();
      onToast('个人计划已创建', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const togglePlanItem = async (plan: Plan, itemId: string) => {
    const nextItems = plan.items.map((it) => (it.id === itemId ? { ...it, done: !it.done } : it));
    try {
      await api.updatePlan(plan.id, { ...plan, items: nextItems });
      await loadAll();
      soundEngine.playSoftTick();
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleCreateWatch = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!prodName.trim() || !prodTarget) return;
    try {
      await api.createPriceWatch({
        productName: prodName.trim(),
        category: prodCat,
        targetPrice: Number(prodTarget),
        currency: 'CNY',
      });
      setProdName('');
      setProdTarget('');
      await loadAll();
      onToast('已加入智能比价清单', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleAddQuote = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!quoteWatchId || !quoteSource.trim() || !quotePrice) return;
    try {
      await api.addPriceSnapshot(quoteWatchId, {
        sourceName: quoteSource.trim(),
        price: Number(quotePrice),
        url: quoteUrl.trim() || undefined,
        inStock: true,
      });
      setQuoteWatchId(null);
      setQuoteSource('');
      setQuotePrice('');
      setQuoteUrl('');
      await loadAll();
      onToast('价格记录已更新', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleAutoFetchPrice = async (watchId: string) => {
    if (!quoteUrl.trim()) return;
    setFetchingPriceId(watchId);
    try {
      const res = await api.fetchPriceQuote(watchId, {
        url: quoteUrl.trim(),
        sourceName: quoteSource.trim() || undefined,
      });
      setQuoteWatchId(null);
      setQuoteUrl('');
      setQuoteSource('');
      await loadAll();
      onToast(`自动抓价成功：¥${res.snapshot.price}（来源 ${res.snapshot.sourceName}）`, 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    } finally {
      setFetchingPriceId(null);
    }
  };

  const handleSaveSmtp = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await api.saveEmailConfig({
        host: smtpHost,
        port: Number(smtpPort),
        username: smtpUser,
        fromAddress: smtpFrom || smtpUser,
        password: smtpPass || undefined,
        useTls: true,
        enabled: true,
      });
      setSmtpPass('');
      setShowSmtp(false);
      await loadAll();
      onToast('SMTP 凭据已 AES-256-GCM 加密保存', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleCreateDraft = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!draftTo.trim() || !draftSubj.trim()) return;
    try {
      await api.createEmailDraft({
        toAddress: draftTo.trim(),
        subject: draftSubj.trim(),
        bodyMarkdown: draftBody,
      });
      setDraftTo('');
      setDraftSubj('');
      setDraftBody('');
      await loadAll();
      onToast('邮件草稿已保存（发送前需人工确认）', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const handleSendDraft = async () => {
    if (!confirmSendDraft) return;
    setSendingEmail(true);
    try {
      await api.sendEmailDraft(confirmSendDraft.id);
      setConfirmSendDraft(null);
      await loadAll();
      soundEngine.playBriefingChime();
      onToast('邮件已成功发送', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    } finally {
      setSendingEmail(false);
    }
  };

  const renderSparkline = (watch: PriceWatch) => {
    const pts = watch.snapshots.map((s) => s.price);
    if (pts.length < 2) return null;
    const min = Math.min(...pts, watch.targetPrice);
    const max = Math.max(...pts, watch.targetPrice);
    const span = Math.max(max - min, 1);
    const w = 160;
    const h = 36;
    const coords = pts
      .map((p, idx) => `${(idx / (pts.length - 1)) * w},${h - ((p - min) / span) * (h - 6) - 3}`)
      .join(' ');
    const targetY = h - ((watch.targetPrice - min) / span) * (h - 6) - 3;
    return (
      <svg width={w} height={h} className="overflow-visible">
        <line x1="0" y1={targetY} x2={w} y2={targetY} stroke="var(--sage)" strokeDasharray="3 3" strokeWidth="1" />
        <polyline fill="none" stroke="var(--accent)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" points={coords} />
      </svg>
    );
  };

  return (
    <div className="h-full flex flex-col bg-[var(--bg-canvas)]">
      <header className="px-6 py-4 border-b border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-serif-editorial text-2xl font-medium text-[var(--ink-primary)]">
            生活秘书与个人事务中心
          </h2>
          <p className="text-xs text-[var(--ink-muted)] mt-0.5">
            既可在这里直接管理，也可以在对话里用自然语言让 A1ex 帮你定闹钟、建计划、比价或起草邮件
          </p>
        </div>

        <div className="inline-flex rounded-full p-1 bg-[var(--bg-sidebar)] border border-[var(--border-soft)] text-xs">
          {[
            { id: 'alarms', label: '闹钟提醒', icon: AlarmClock },
            { id: 'plans', label: '个人计划', icon: Target },
            { id: 'prices', label: '智能比价', icon: Tag },
            { id: 'email', label: '邮件助手', icon: Mail },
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
        <div className="max-w-5xl mx-auto">
          {tab === 'alarms' && (
            <div className="space-y-4">
              <form
                onSubmit={(e) => void handleCreateAlarm(e)}
                className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 grid grid-cols-1 md:grid-cols-12 gap-3"
              >
                <input
                  required
                  value={alarmTitle}
                  onChange={(e) => setAlarmTitle(e.target.value)}
                  placeholder="提醒事项（如：提交课程设计 / 喝水休息）"
                  className="md:col-span-4 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                />
                <input
                  required
                  type="datetime-local"
                  value={alarmTime}
                  onChange={(e) => setAlarmTime(e.target.value)}
                  className="md:col-span-3 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                />
                <select
                  value={alarmRepeat}
                  onChange={(e) => setAlarmRepeat(e.target.value)}
                  className="md:col-span-2 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                >
                  <option value="">单次提醒</option>
                  <option value="DAILY">每天重复</option>
                  <option value="WEEKLY">每周重复</option>
                </select>
                <input
                  value={alarmNote}
                  onChange={(e) => setAlarmNote(e.target.value)}
                  placeholder="备注"
                  className="md:col-span-2 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                />
                <button
                  type="submit"
                  className="md:col-span-1 inline-flex items-center justify-center rounded-xl py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
                  title="添加闹钟"
                >
                  <Plus className="w-4 h-4" />
                </button>
              </form>

              <div className="flex items-center justify-between text-xs text-[var(--ink-muted)] px-1">
                <span>本地闹钟由 Java 21 虚拟线程调度器实时监测，到点通过全局 SSE 自动响铃提醒</span>
                <button
                  type="button"
                  onClick={() => {
                    soundEngine.playAlarmChime();
                    onToast('已试听 A1ex 木质卡林巴提示音', 'info');
                  }}
                  className="text-[var(--accent)] hover:underline cursor-pointer"
                >
                  试听提醒音
                </button>
              </div>

              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {alarms.length === 0 ? (
                  <div className="md:col-span-2 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-8 text-center text-xs text-[var(--ink-muted)]">
                    还没有设定闹钟或提醒
                  </div>
                ) : (
                  alarms.map((a) => (
                    <div
                      key={a.id}
                      className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 flex items-center justify-between gap-3"
                    >
                      <div className="space-y-1">
                        <div className="flex items-center gap-2">
                          <AlarmClock className="w-4 h-4 text-[var(--accent)]" />
                          <span className="text-sm font-medium text-[var(--ink-primary)]">{a.title}</span>
                          <span className="px-2 py-0.5 rounded-full text-[10px] bg-[var(--bg-canvas)] text-[var(--ink-muted)]">
                            {a.status}
                          </span>
                        </div>
                        <div className="text-xs font-mono-code text-[var(--ink-secondary)]">
                          {new Date(a.triggerAt).toLocaleString('zh-CN')} {a.repeatRule ? `· ${a.repeatRule}` : ''}
                        </div>
                        {a.note && <div className="text-xs text-[var(--ink-muted)]">{a.note}</div>}
                      </div>
                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={async () => {
                            await api.patchAlarm(a.id, { status: a.status === 'DISMISSED' ? 'ACTIVE' : 'DISMISSED' });
                            await loadAll();
                          }}
                          className="px-2.5 py-1 rounded-full text-[11px] border border-[var(--border-soft)] text-[var(--ink-secondary)] cursor-pointer"
                        >
                          {a.status === 'DISMISSED' ? '恢复' : '完成'}
                        </button>
                        <button
                          type="button"
                          onClick={async () => {
                            await api.deleteAlarm(a.id);
                            await loadAll();
                          }}
                          className="p-1.5 text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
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

          {tab === 'plans' && (
            <div className="space-y-4">
              <form
                onSubmit={(e) => void handleCreatePlan(e)}
                className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3"
              >
                <div className="grid grid-cols-1 md:grid-cols-4 gap-3">
                  <input
                    required
                    value={planTitle}
                    onChange={(e) => setPlanTitle(e.target.value)}
                    placeholder="计划名称（如：完成 Java 课程设计答辩）"
                    className="md:col-span-2 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                  />
                  <input
                    value={planCategory}
                    onChange={(e) => setPlanCategory(e.target.value)}
                    placeholder="分类"
                    className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                  />
                  <input
                    type="date"
                    value={planDate}
                    onChange={(e) => setPlanDate(e.target.value)}
                    className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                  />
                </div>
                <textarea
                  rows={2}
                  value={planItemsRaw}
                  onChange={(e) => setPlanItemsRaw(e.target.value)}
                  placeholder="子步骤（每行一条，如：&#10;完成单元测试覆盖&#10;整理 UML 架构图&#10;录制演示视频）"
                  className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                />
                <div className="flex justify-end">
                  <button
                    type="submit"
                    className="px-4 py-1.5 rounded-full text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
                  >
                    创建计划
                  </button>
                </div>
              </form>

              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                {plans.map((p) => (
                  <div
                    key={p.id}
                    className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3"
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <span className="text-[10.5px] px-2 py-0.5 rounded-full bg-[var(--accent-soft)] text-[var(--accent)]">
                          {p.category}
                        </span>
                        <h3 className="text-sm font-semibold text-[var(--ink-primary)] mt-1">{p.title}</h3>
                      </div>
                      <button
                        type="button"
                        onClick={async () => {
                          await api.deletePlan(p.id);
                          await loadAll();
                        }}
                        className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>

                    <div className="space-y-1">
                      <div className="flex justify-between text-[11px] font-mono-code text-[var(--ink-muted)]">
                        <span>完成度</span>
                        <span>{Math.round((p.progress ?? 0) * 100)}%</span>
                      </div>
                      <div className="h-1.5 rounded-full bg-[var(--bg-subtle)] overflow-hidden">
                        <div
                          className="h-full bg-[var(--sage)] transition-all duration-300"
                          style={{ width: `${Math.round((p.progress ?? 0) * 100)}%` }}
                        />
                      </div>
                    </div>

                    <div className="space-y-1.5">
                      {p.items.map((it) => (
                        <button
                          key={it.id}
                          type="button"
                          onClick={() => void togglePlanItem(p, it.id)}
                          className="w-full flex items-center gap-2 text-xs text-left py-1 rounded-lg hover:bg-[var(--bg-surface-hover)] px-1.5 cursor-pointer"
                        >
                          {it.done ? (
                            <CheckCircle2 className="w-4 h-4 text-[var(--sage)] shrink-0" />
                          ) : (
                            <Circle className="w-4 h-4 text-[var(--ink-muted)] shrink-0" />
                          )}
                          <span className={it.done ? 'line-through text-[var(--ink-muted)]' : 'text-[var(--ink-primary)]'}>
                            {it.title}
                          </span>
                        </button>
                      ))}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}

          {tab === 'prices' && (
            <div className="space-y-4">
              <form
                onSubmit={(e) => void handleCreateWatch(e)}
                className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 grid grid-cols-1 md:grid-cols-12 gap-3"
              >
                <input
                  required
                  value={prodName}
                  onChange={(e) => setProdName(e.target.value)}
                  placeholder="想比价的商品（如：Sony WH-1000XM6 / 机械键盘）"
                  className="md:col-span-5 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                />
                <input
                  value={prodCat}
                  onChange={(e) => setProdCat(e.target.value)}
                  placeholder="品类"
                  className="md:col-span-2 rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                />
                <input
                  required
                  type="number"
                  step="0.01"
                  value={prodTarget}
                  onChange={(e) => setProdTarget(e.target.value)}
                  placeholder="心理目标价 (CNY)"
                  className="md:col-span-3 rounded-xl px-3 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                />
                <button
                  type="submit"
                  className="md:col-span-2 rounded-xl py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
                >
                  加入比价
                </button>
              </form>

              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                {watches.map((w) => {
                  const lowest = w.snapshots.length > 0 ? Math.min(...w.snapshots.map((s) => s.price)) : null;
                  const hitTarget = lowest !== null && lowest <= w.targetPrice;
                  return (
                    <div
                      key={w.id}
                      className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3"
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div>
                          <div className="flex items-center gap-2">
                            <span className="text-sm font-semibold text-[var(--ink-primary)]">{w.productName}</span>
                            {hitTarget && (
                              <span className="inline-flex items-center gap-0.5 px-2 py-0.5 rounded-full text-[10px] bg-[var(--sage-soft)] text-[var(--sage)] font-medium">
                                <TrendingDown className="w-3 h-3" /> 已达目标价
                              </span>
                            )}
                          </div>
                          <div className="text-xs text-[var(--ink-muted)] mt-0.5 font-mono-code">
                            目标价 ¥{w.targetPrice} · 最低价 {lowest !== null ? `¥${lowest}` : '待采集'}
                          </div>
                        </div>
                        <div className="flex items-center gap-1.5">
                          <button
                            type="button"
                            onClick={() => setQuoteWatchId(quoteWatchId === w.id ? null : w.id)}
                            className="px-2.5 py-1 rounded-full text-[11px] bg-[var(--accent-soft)] text-[var(--accent)] cursor-pointer"
                          >
                            + 录报价
                          </button>
                          <button
                            type="button"
                            onClick={async () => {
                              await api.deletePriceWatch(w.id);
                              await loadAll();
                            }}
                            className="text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </div>

                      {renderSparkline(w)}

                      {quoteWatchId === w.id && (
                        <div className="space-y-2 pt-1">
                          <form onSubmit={(e) => void handleAddQuote(e)} className="grid grid-cols-3 gap-2">
                            <input
                              required
                              value={quoteSource}
                              onChange={(e) => setQuoteSource(e.target.value)}
                              placeholder="平台（京东/淘宝）"
                              className="rounded-lg px-2.5 py-1.5 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                            />
                            <input
                              required
                              type="number"
                              step="0.01"
                              value={quotePrice}
                              onChange={(e) => setQuotePrice(e.target.value)}
                              placeholder="手工录入价格"
                              className="rounded-lg px-2.5 py-1.5 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                            />
                            <button type="submit" className="rounded-lg text-xs bg-[var(--accent)] text-white cursor-pointer">
                              手工记录
                            </button>
                          </form>
                          <div className="flex gap-2">
                            <input
                              value={quoteUrl}
                              onChange={(e) => setQuoteUrl(e.target.value)}
                              placeholder="或粘贴商品网页 URL 自动解析价格（SSRF 防护）…"
                              className="flex-1 rounded-lg px-2.5 py-1.5 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]"
                            />
                            <button
                              type="button"
                              disabled={fetchingPriceId === w.id || !quoteUrl.trim()}
                              onClick={() => void handleAutoFetchPrice(w.id)}
                              className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg text-xs border border-[var(--border-strong)] bg-[var(--bg-canvas)] text-[var(--ink-primary)] disabled:opacity-40 cursor-pointer"
                            >
                              <Globe className="w-3 h-3" />
                              {fetchingPriceId === w.id ? '抓取中…' : '自动抓价'}
                            </button>
                          </div>
                        </div>
                      )}

                      {w.snapshots.length > 0 && (
                        <div className="divide-y divide-[var(--border-soft)] text-xs">
                          {w.snapshots.slice(0, 4).map((s) => (
                            <div key={s.id} className="py-1.5 flex items-center justify-between">
                              <span className="text-[var(--ink-secondary)]">{s.sourceName}</span>
                              <span className="font-mono-code font-medium text-[var(--ink-primary)]">¥{s.price}</span>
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

          {tab === 'email' && (
            <div className="space-y-4">
              <div className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 flex flex-wrap items-center justify-between gap-3">
                <div className="text-xs">
                  <div className="font-medium text-[var(--ink-primary)]">
                    SMTP 邮件发信通道：{emailConfig?.enabled ? `${emailConfig.host}:${emailConfig.port} (${emailConfig.fromAddress})` : '未配置'}
                  </div>
                  <div className="text-[var(--ink-muted)] mt-0.5">
                    SMTP 授权码使用 AES-256-GCM 加密保存在本机密钥库；任何邮件必须经你二次预览确认才会发出
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => setShowSmtp((v) => !v)}
                  className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full text-xs border border-[var(--border-strong)] bg-[var(--bg-canvas)] cursor-pointer"
                >
                  <Settings2 className="w-3.5 h-3.5" /> 配置 SMTP
                </button>
              </div>

              {showSmtp && (
                <form
                  onSubmit={(e) => void handleSaveSmtp(e)}
                  className="rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 grid grid-cols-1 md:grid-cols-5 gap-3"
                >
                  <input required value={smtpHost} onChange={(e) => setSmtpHost(e.target.value)} placeholder="smtp.qq.com" className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input required type="number" value={smtpPort} onChange={(e) => setSmtpPort(Number(e.target.value))} placeholder="587" className="rounded-xl px-3 py-2 text-xs font-mono-code border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input required value={smtpUser} onChange={(e) => setSmtpUser(e.target.value)} placeholder="邮箱账号" className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input type="password" value={smtpPass} onChange={(e) => setSmtpPass(e.target.value)} placeholder="授权码（留空保留原值）" className="rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <button type="submit" className="rounded-xl py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer">
                    保存加密凭据
                  </button>
                </form>
              )}

              <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
                <form
                  onSubmit={(e) => void handleCreateDraft(e)}
                  className="lg:col-span-5 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-3"
                >
                  <div className="text-xs font-semibold text-[var(--ink-primary)]">起草邮件草稿</div>
                  <input required type="email" value={draftTo} onChange={(e) => setDraftTo(e.target.value)} placeholder="收件人邮箱" className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <input required value={draftSubj} onChange={(e) => setDraftSubj(e.target.value)} placeholder="主题" className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <textarea rows={5} required value={draftBody} onChange={(e) => setDraftBody(e.target.value)} placeholder="正文内容…" className="w-full rounded-xl px-3 py-2 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
                  <button type="submit" className="w-full rounded-xl py-2 text-xs font-medium bg-[var(--accent)] text-white cursor-pointer">
                    存为待审草稿
                  </button>
                </form>

                <div className="lg:col-span-7 rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-4 space-y-2.5">
                  <div className="text-xs font-semibold text-[var(--ink-primary)]">草稿箱与发信记录 ({drafts.length})</div>
                  {drafts.length === 0 ? (
                    <div className="py-8 text-center text-xs text-[var(--ink-muted)]">暂无邮件草稿</div>
                  ) : (
                    drafts.map((d) => (
                      <div key={d.id} className="rounded-xl p-3 border border-[var(--border-soft)] bg-[var(--bg-canvas)] space-y-1.5">
                        <div className="flex items-center justify-between gap-2">
                          <span className="text-xs font-medium text-[var(--ink-primary)]">{d.subject}</span>
                          <span className="text-[10px] px-2 py-0.5 rounded-full bg-[var(--bg-surface)] text-[var(--ink-muted)]">
                            {d.status}
                          </span>
                        </div>
                        <div className="text-[11px] text-[var(--ink-muted)]">收件人：{d.toAddress}</div>
                        <p className="text-xs text-[var(--ink-secondary)] line-clamp-2">{d.bodyMarkdown}</p>
                        {d.status !== 'SENT' && (
                          <div className="pt-1 flex justify-end">
                            <button
                              type="button"
                              onClick={() => setConfirmSendDraft(d)}
                              className="inline-flex items-center gap-1 px-3 py-1 rounded-full text-[11px] font-medium bg-[var(--sage)] text-white cursor-pointer"
                            >
                              <Send className="w-3 h-3" /> 预览并批准发送
                            </button>
                          </div>
                        )}
                      </div>
                    ))
                  )}
                </div>
              </div>
            </div>
          )}
        </div>
      </div>

      {/* Explicit approval modal before sending email */}
      {confirmSendDraft && (
        <div className="fixed inset-0 z-50 bg-black/40 backdrop-blur-xs flex items-center justify-center p-4">
          <div className="w-full max-w-lg rounded-2xl border border-[var(--border-soft)] bg-[var(--bg-surface)] p-5 shadow-xl space-y-3">
            <h3 className="font-serif-editorial text-lg font-medium text-[var(--ink-primary)]">
              人工确认发送邮件
            </h3>
            <div className="text-xs space-y-1 text-[var(--ink-secondary)]">
              <div><strong>收件人：</strong>{confirmSendDraft.toAddress}</div>
              <div><strong>主题：</strong>{confirmSendDraft.subject}</div>
            </div>
            <pre className="p-3 rounded-xl bg-[var(--bg-canvas)] text-xs whitespace-pre-wrap max-h-56 overflow-y-auto text-[var(--ink-primary)]">
              {confirmSendDraft.bodyMarkdown}
            </pre>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setConfirmSendDraft(null)}
                className="px-4 py-1.5 rounded-full text-xs text-[var(--ink-secondary)] cursor-pointer"
              >
                取消
              </button>
              <button
                type="button"
                disabled={sendingEmail}
                onClick={() => void handleSendDraft()}
                className="px-4 py-1.5 rounded-full text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
              >
                {sendingEmail ? '发送中…' : '确认发送'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
