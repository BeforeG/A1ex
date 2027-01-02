import React, { useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  AlarmClock,
  ArrowRight,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Circle,
  Globe,
  Mail,
  Plus,
  Send,
  Settings2,
  Stamp,
  Tag,
  Target,
  Trash2,
  TrendingDown,
  Volume2,
} from 'lucide-react';
import type { Alarm, EmailConfigView, EmailDraft, Plan, PriceWatch } from '../types/api';
import { api } from '../lib/api';
import { soundEngine } from '../lib/sound';
import {
  AnimatedProgressRing,
  AtelierDrawer,
  EDITORIAL_EASE,
  LUXURY_SPRING,
  SpringTabs,
} from '../components/MotionPrimitives';

interface LifeViewProps {
  onPlansChanged?: () => void;
  onToast: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

function currencySymbol(code?: string | null): string {
  const c = (code || 'CNY').toUpperCase();
  if (c === 'CNY' || c === 'RMB' || c === 'JPY') return '¥';
  if (c === 'USD') return '$';
  if (c === 'EUR') return '€';
  if (c === 'GBP') return '£';
  return `${c} `;
}

function formatAlarmParts(iso: string): { time: string; date: string; relative: string } {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return { time: '--:--', date: iso, relative: '' };
  const time = d.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false });
  const date = d.toLocaleDateString('zh-CN', { month: 'long', day: 'numeric', weekday: 'short' });
  const diff = d.getTime() - Date.now();
  let relative = '已过提醒时间';
  if (diff > 0) {
    const mins = Math.floor(diff / 60000);
    if (mins < 60) relative = `${mins} 分钟后响铃`;
    else if (mins < 1440) relative = `${Math.floor(mins / 60)} 小时 ${mins % 60} 分后`;
    else relative = `${Math.floor(mins / 1440)} 天后`;
  }
  return { time, date, relative };
}

export const LifeView: React.FC<LifeViewProps> = ({ onPlansChanged, onToast }) => {
  const [tab, setTab] = useState<'plans' | 'alarms' | 'prices' | 'email'>('plans');
  const [drawer, setDrawer] = useState<'alarm' | 'plan' | 'price' | 'smtp' | null>(null);
  const [expandedDonePlans, setExpandedDonePlans] = useState<Record<string, boolean>>({});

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
  const [justStampedId, setJustStampedId] = useState<string | null>(null);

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
      setDrawer(null);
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
      setDrawer(null);
      await loadAll();
      onPlansChanged?.();
      onToast('个人计划已创建', 'success');
    } catch (err) {
      onToast((err as Error).message, 'error');
    }
  };

  const togglePlanItem = async (plan: Plan, itemId: string) => {
    const nextItems = plan.items.map((it) => (it.id === itemId ? { ...it, done: !it.done } : it));
    const wasComplete = plan.items.length > 0 && plan.items.every((it) => it.done);
    const nowComplete = nextItems.length > 0 && nextItems.every((it) => it.done);
    try {
      await api.updatePlan(plan.id, { ...plan, items: nextItems });
      await loadAll();
      onPlansChanged?.();
      if (!wasComplete && nowComplete) {
        soundEngine.playStampChime();
        setJustStampedId(plan.id);
        onToast(`计划「${plan.title}」圆满达成，已落印归档！`, 'success');
      } else {
        soundEngine.playSoftTick();
      }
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
      setDrawer(null);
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
      setDrawer(null);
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
    if (!confirmSendDraft || sendingEmail) return;
    setSendingEmail(true);
    try {
      const result = await api.sendEmailDraft(confirmSendDraft.id);
      setConfirmSendDraft(null);
      await loadAll();
      if (result.status === 'SENT') {
        soundEngine.playBriefingChime();
        onToast('邮件已成功发送', 'success');
      } else if (result.status === 'FAILED') {
        onToast(`邮件发送失败：${result.errorMessage || '请检查 SMTP 服务器与授权码配置'}`, 'error');
      } else {
        onToast(`邮件当前状态：${result.status}`, 'info');
      }
    } catch (err) {
      onToast((err as Error).message, 'error');
    } finally {
      setSendingEmail(false);
    }
  };

  const renderPriceChart = (watch: PriceWatch) => {
    const ordered = [...watch.snapshots].sort(
      (a, b) => new Date(a.capturedAt).getTime() - new Date(b.capturedAt).getTime(),
    );
    if (ordered.length < 2) return null;
    const pts = ordered.map((s) => s.price);
    const min = Math.min(...pts, watch.targetPrice) * 0.97;
    const max = Math.max(...pts, watch.targetPrice) * 1.03;
    const span = Math.max(max - min, 1);
    const w = 440;
    const h = 104;
    const coords = ordered.map((s, idx) => ({
      x: 12 + (idx / (ordered.length - 1)) * (w - 24),
      y: h - 14 - ((s.price - min) / span) * (h - 28),
      snap: s,
    }));
    const linePath = coords.map((p) => `${p.x},${p.y}`).join(' ');
    const areaPath = `M ${coords[0].x},${h - 10} L ${coords.map((p) => `${p.x},${p.y}`).join(' L ')} L ${coords[coords.length - 1].x},${h - 10} Z`;
    const targetY = h - 14 - ((watch.targetPrice - min) / span) * (h - 28);
    const gradId = `price-grad-${watch.id.replace(/[^a-zA-Z0-9]/g, '')}`;
    const sym = currencySymbol(watch.currency);

    return (
      <div className="pt-2">
        <div className="flex items-center justify-between text-[10.5px] font-mono-code text-[var(--ink-muted)] mb-2">
          <span>CHRONOLOGICAL PRICE TREND · 旧 → 新</span>
          <span className="text-[var(--sage)]">TARGET {sym}{watch.targetPrice}</span>
        </div>
        <svg viewBox={`0 0 ${w} ${h + 14}`} className="w-full h-30 overflow-visible">
          <defs>
            <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="var(--accent)" stopOpacity="0.22" />
              <stop offset="100%" stopColor="var(--accent)" stopOpacity="0.0" />
            </linearGradient>
          </defs>
          <line x1="8" y1={targetY} x2={w - 8} y2={targetY} stroke="var(--sage)" strokeDasharray="4 4" strokeWidth="1.2" />
          <path d={areaPath} fill={`url(#${gradId})`} />
          <polyline
            fill="none"
            stroke="var(--accent)"
            strokeWidth="2.2"
            strokeLinecap="round"
            strokeLinejoin="round"
            points={linePath}
          />
          {coords.map((c, idx) => (
            <g key={c.snap.id}>
              <circle
                cx={c.x}
                cy={c.y}
                r="4"
                fill="var(--bg-surface)"
                stroke={c.snap.inStock ? 'var(--accent)' : 'var(--ink-muted)'}
                strokeWidth="2.2"
              >
                <title>{`${c.snap.sourceName} · ${sym}${c.snap.price} (${c.snap.inStock ? '有货' : '缺货'})`}</title>
              </circle>
              {(idx === 0 || idx === coords.length - 1 || coords.length <= 4) && (
                <text
                  x={c.x}
                  y={h + 8}
                  textAnchor={idx === 0 ? 'start' : idx === coords.length - 1 ? 'end' : 'middle'}
                  fill="var(--ink-muted)"
                  fontSize="9.5"
                  fontFamily="var(--font-mono)"
                >
                  {sym}{c.snap.price}
                </text>
              )}
            </g>
          ))}
        </svg>
      </div>
    );
  };

  const primaryAction =
    tab === 'plans'
      ? { label: '新建个人计划', run: () => setDrawer('plan') }
      : tab === 'alarms'
        ? { label: '设定新闹钟', run: () => setDrawer('alarm') }
        : tab === 'prices'
          ? { label: '添加比价商品', run: () => setDrawer('price') }
          : { label: '配置 SMTP 通道', run: () => setDrawer('smtp') };

  return (
    <div className="h-full flex flex-col overflow-hidden">
      {/* Grand Architectural Header — ZERO cluttered top form */}
      <header className="shrink-0 px-8 lg:px-12 pt-7 pb-0 border-b border-[var(--border-soft)]">
        <div className="flex flex-wrap items-end justify-between gap-4 pb-5">
          <div>
            <div className="eyebrow">LIFE SECRETARY · PERSONAL WORKFLOWS</div>
            <h1 className="font-display text-4xl sm:text-[42px] text-[var(--ink-primary)] mt-1">
              生活秘书与个人事务
            </h1>
          </div>
          <div className="flex items-center gap-2.5">
            {tab === 'alarms' && (
              <button
                type="button"
                onClick={() => {
                  soundEngine.playAlarmChime();
                  onToast('已试听 A1ex 木质卡林巴提示音', 'info');
                }}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface)] transition-colors cursor-pointer"
              >
                <Volume2 className="w-3.5 h-3.5 text-[var(--brass)]" /> 试听铃声
              </button>
            )}
            <button
              type="button"
              onClick={primaryAction.run}
              className="tactile-btn inline-flex items-center gap-1.5 rounded-xl px-4.5 py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer"
            >
              {tab === 'email' ? <Settings2 className="w-3.5 h-3.5" /> : <Plus className="w-3.5 h-3.5" />}
              {primaryAction.label}
            </button>
          </div>
        </div>

        <SpringTabs
          layoutId="life-tabs-pill"
          value={tab}
          onChange={setTab}
          items={[
            { id: 'plans', label: '个人计划', icon: Target, badge: plans.length },
            { id: 'alarms', label: '闹钟提醒', icon: AlarmClock, badge: alarms.filter((a) => a.status === 'ACTIVE').length },
            { id: 'prices', label: '智能比价', icon: Tag, badge: watches.length },
            { id: 'email', label: '邮件助手', icon: Mail, badge: drafts.filter((d) => d.status !== 'SENT').length },
          ]}
        />
      </header>

      <div className="flex-1 overflow-y-auto px-8 lg:px-12 py-8">
        <div className="max-w-5xl">
          <AnimatePresence mode="wait">
            {/* TAB 1: PLANS — Expansive Featured Focus Plan + Clean Hairline Milestone Ledger */}
            {tab === 'plans' && (
              <motion.div
                key="plans"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                className="space-y-10"
              >
                {plans.length === 0 ? (
                  <div className="py-16 border-y border-[var(--border-soft)] text-center space-y-3">
                    <div className="font-display text-3xl text-[var(--ink-secondary)]">开启你的第一份阶段计划</div>
                    <p className="text-xs text-[var(--ink-muted)]">点击右上角「新建个人计划」，或在对话工作台直接让 A1ex 拆解目标。</p>
                  </div>
                ) : (
                  plans.map((p, idx) => {
                    const ratio = Math.max(0, Math.min(1, p.progress ?? 0));
                    const completed = p.items.length > 0 && ratio >= 0.999;
                    const pendingItems = p.items.filter((it) => !it.done);
                    const doneItems = p.items.filter((it) => it.done);
                    const nextAction = pendingItems[0] ?? null;
                    const otherPending = pendingItems.slice(1);
                    const doneExpanded = Boolean(expandedDonePlans[p.id]);
                    const stampDate = p.completedAt
                      ? new Date(p.completedAt).toLocaleDateString('zh-CN')
                      : justStampedId === p.id
                        ? new Date().toLocaleDateString('zh-CN')
                        : null;
                    return (
                      <section
                        key={p.id}
                        className="group/plan pb-10 border-b border-[var(--border-soft)] last:border-b-0 space-y-6"
                      >
                        {/* Grand Asymmetric Hero Row */}
                        <div className="flex flex-wrap items-center justify-between gap-6">
                          <div className="flex items-center gap-6 min-w-0">
                            <AnimatedProgressRing
                              progress={ratio}
                              size={92}
                              strokeWidth={5}
                              color={completed ? 'var(--sage)' : 'var(--accent)'}
                            />
                            <div className="space-y-1.5 min-w-0">
                              <div className="flex flex-wrap items-center gap-3">
                                <span className="font-display italic text-xl text-[var(--brass)]">
                                  {String(idx + 1).padStart(2, '0')}
                                </span>
                                <span className="eyebrow">{p.category}</span>
                                {p.targetDate && (
                                  <span className="text-[11px] font-mono-code text-[var(--ink-muted)]">
                                    DUE {p.targetDate}
                                  </span>
                                )}
                              </div>
                              <h2 className="font-display text-3xl sm:text-[34px] text-[var(--ink-primary)] leading-tight">
                                {p.title}
                              </h2>
                              <div className="text-xs font-mono-code text-[var(--ink-muted)]">
                                已完成 {doneItems.length} / {p.items.length} 项里程碑
                              </div>
                            </div>
                          </div>

                          <button
                            type="button"
                            onClick={async () => {
                              await api.deletePlan(p.id);
                              await loadAll();
                              onPlansChanged?.();
                            }}
                            className="p-2 rounded-lg text-[var(--ink-muted)] opacity-0 group-hover/plan:opacity-100 focus-visible:opacity-100 hover:text-[var(--crimson)] transition-all cursor-pointer"
                            title="删除计划"
                          >
                            <Trash2 className="w-4 h-4" />
                          </button>
                        </div>

                        {/* Spotlight Next Action OR Wax Seal Completion Stamp */}
                        {completed ? (
                          <motion.div
                            initial={justStampedId === p.id ? { scale: 1.35, rotate: -10, opacity: 0 } : false}
                            animate={{ scale: 1, rotate: 0, opacity: 1 }}
                            transition={LUXURY_SPRING}
                            className="border-y border-[var(--sage)]/35 bg-[var(--sage-soft)]/70 px-5 py-4 flex items-center justify-between text-sm text-[var(--sage)]"
                          >
                            <span className="inline-flex items-center gap-2 font-serif-editorial font-medium text-base">
                              <Stamp className="w-4 h-4" />
                              计划圆满达成 · 完成
                            </span>
                            {stampDate && <span className="font-mono-code text-xs">{stampDate}</span>}
                          </motion.div>
                        ) : nextAction ? (
                          <button
                            type="button"
                            onClick={() => void togglePlanItem(p, nextAction.id)}
                            className="group w-full border-y border-[var(--border-strong)] bg-[var(--bg-surface)]/80 hover:bg-[var(--bg-surface)] px-6 py-4 flex items-center justify-between gap-4 text-left transition-colors cursor-pointer"
                          >
                            <div className="space-y-0.5 min-w-0">
                              <div className="eyebrow">NEXT ACTION · 下一步焦点行动</div>
                              <div className="font-serif-editorial text-lg text-[var(--ink-primary)] group-hover:text-[var(--accent)] transition-colors truncate">
                                {nextAction.title}
                              </div>
                            </div>
                            <span className="inline-flex items-center gap-1.5 text-xs font-medium text-[var(--accent)] shrink-0">
                              标记完成
                              <ArrowRight className="w-4 h-4 group-hover:translate-x-1 transition-transform" />
                            </span>
                          </button>
                        ) : null}

                        {/* Remaining pending steps (without repeating nextAction!) */}
                        {otherPending.length > 0 && (
                          <div className="space-y-1">
                            <div className="eyebrow pb-1">UPCOMING STEPS · {otherPending.length}</div>
                            <div className="grid grid-cols-1 md:grid-cols-2 gap-x-10">
                              {otherPending.map((it) => {
                                const order = p.items.findIndex((x) => x.id === it.id) + 1;
                                return (
                                  <button
                                    key={it.id}
                                    type="button"
                                    onClick={() => void togglePlanItem(p, it.id)}
                                    className="group flex items-center gap-3.5 py-3 border-b border-[var(--border-soft)] text-left cursor-pointer"
                                  >
                                    <Circle className="w-4 h-4 text-[var(--ink-muted)] group-hover:text-[var(--accent)] shrink-0 transition-colors" />
                                    <span className="font-mono-code text-[11px] text-[var(--ink-muted)] shrink-0">
                                      {String(order).padStart(2, '0')}
                                    </span>
                                    <span className="text-[14px] text-[var(--ink-primary)] group-hover:text-[var(--accent)] transition-colors">
                                      {it.title}
                                    </span>
                                  </button>
                                );
                              })}
                            </div>
                          </div>
                        )}

                        {/* Collapsible Completed Milestones — keeps page calm & avoids visual noise */}
                        {doneItems.length > 0 && (
                          <div className="pt-1">
                            <button
                              type="button"
                              onClick={() =>
                                setExpandedDonePlans((prev) => ({ ...prev, [p.id]: !prev[p.id] }))
                              }
                              className="inline-flex items-center gap-2 text-xs text-[var(--ink-muted)] hover:text-[var(--ink-primary)] transition-colors cursor-pointer"
                            >
                              {doneExpanded ? (
                                <ChevronDown className="w-3.5 h-3.5" />
                              ) : (
                                <ChevronRight className="w-3.5 h-3.5" />
                              )}
                              <span>已达成 {doneItems.length} 项里程碑</span>
                            </button>
                            <AnimatePresence initial={false}>
                              {doneExpanded && (
                                <motion.div
                                  initial={{ height: 0, opacity: 0 }}
                                  animate={{ height: 'auto', opacity: 1 }}
                                  exit={{ height: 0, opacity: 0 }}
                                  transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                                  className="overflow-hidden"
                                >
                                  <div className="mt-2 grid grid-cols-1 md:grid-cols-2 gap-x-10">
                                    {doneItems.map((it) => {
                                      const order = p.items.findIndex((x) => x.id === it.id) + 1;
                                      return (
                                        <button
                                          key={it.id}
                                          type="button"
                                          onClick={() => void togglePlanItem(p, it.id)}
                                          className="flex items-center gap-3.5 py-2.5 border-b border-[var(--border-soft)] text-left cursor-pointer"
                                        >
                                          <CheckCircle2 className="w-4 h-4 text-[var(--sage)] shrink-0" />
                                          <span className="font-mono-code text-[11px] text-[var(--ink-muted)] shrink-0">
                                            {String(order).padStart(2, '0')}
                                          </span>
                                          <span className="text-[13.5px] line-through text-[var(--ink-muted)]">
                                            {it.title}
                                          </span>
                                        </button>
                                      );
                                    })}
                                  </div>
                                </motion.div>
                              )}
                            </AnimatePresence>
                          </div>
                        )}
                      </section>
                    );
                  })
                )}
              </motion.div>
            )}

            {/* TAB 2: ALARMS — Dieter Rams / Braun-Clock Sculptural Time Tiles */}
            {tab === 'alarms' && (
              <motion.div
                key="alarms"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
              >
                {alarms.length === 0 ? (
                  <div className="py-16 border-y border-[var(--border-soft)] text-center space-y-2">
                    <div className="font-display text-3xl text-[var(--ink-secondary)]">静谧无扰</div>
                    <p className="text-xs text-[var(--ink-muted)]">还没有设定闹钟，点击右上角「设定新闹钟」或直接告诉 A1ex。</p>
                  </div>
                ) : (
                  <div className="border-y border-[var(--border-soft)] grid grid-cols-1 md:grid-cols-2">
                    {alarms.map((a, idx) => {
                      const parts = formatAlarmParts(a.triggerAt);
                      const dismissed = a.status === 'DISMISSED';
                      return (
                        <div
                          key={a.id}
                          className={`editorial-cell p-7 flex flex-col justify-between gap-6 border-b border-[var(--border-soft)] ${
                            idx % 2 === 0 ? 'md:border-r' : ''
                          } ${dismissed ? 'opacity-55' : ''}`}
                        >
                          <div className="flex items-start justify-between gap-4">
                            <div>
                              <div className="eyebrow">{parts.date} {a.repeatRule ? `· ${a.repeatRule}` : ''}</div>
                              <div className="font-display text-[56px] leading-none text-[var(--ink-primary)] tabular-nums mt-2">
                                {parts.time}
                              </div>
                            </div>
                            <span
                              className={`mt-2 w-2.5 h-2.5 rounded-full ${
                                dismissed ? 'bg-[var(--ink-muted)]/40' : 'bg-[var(--accent)] shadow-[0_0_10px_var(--accent)]'
                              }`}
                            />
                          </div>

                          <div className="flex items-end justify-between gap-4 pt-4 border-t border-[var(--border-soft)]">
                            <div className="min-w-0 space-y-0.5">
                              <div className="font-serif-editorial text-lg text-[var(--ink-primary)] truncate">
                                {a.title}
                              </div>
                              <div className="text-xs text-[var(--accent)] font-medium">{parts.relative}</div>
                              {a.note && <div className="text-xs text-[var(--ink-muted)] truncate">{a.note}</div>}
                            </div>
                            <div className="flex items-center gap-2 shrink-0">
                              <button
                                type="button"
                                onClick={async () => {
                                  await api.patchAlarm(a.id, { status: dismissed ? 'ACTIVE' : 'DISMISSED' });
                                  await loadAll();
                                }}
                                className="px-3 py-1 rounded-lg border border-[var(--border-strong)] text-xs text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] cursor-pointer"
                              >
                                {dismissed ? '恢复' : '完成'}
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
                        </div>
                      );
                    })}
                  </div>
                )}
              </motion.div>
            )}

            {/* TAB 3: PRICES — Expansive Price Intelligence Showcase */}
            {tab === 'prices' && (
              <motion.div
                key="prices"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                className="space-y-10"
              >
                {watches.length === 0 ? (
                  <div className="py-16 border-y border-[var(--border-soft)] text-center space-y-2">
                    <div className="font-display text-3xl text-[var(--ink-secondary)]">暂无比价追踪</div>
                    <p className="text-xs text-[var(--ink-muted)]">点击右上角「添加比价商品」，记录各渠道报价或自动网页抓价。</p>
                  </div>
                ) : (
                  watches.map((w) => {
                    const sym = currencySymbol(w.currency);
                    const inStock = w.snapshots.filter((s) => s.inStock !== false);
                    // Never fall back to out-of-stock snapshots as "in-stock lowest price"!
                    const lowest =
                      w.lowestPrice !== undefined
                        ? w.lowestPrice
                        : inStock.length > 0
                          ? Math.min(...inStock.map((s) => s.price))
                          : null;
                    const hitTarget =
                      typeof w.targetReached === 'boolean'
                        ? w.targetReached
                        : lowest !== null && lowest <= w.targetPrice;
                    const diff = lowest !== null ? Math.round((w.targetPrice - lowest) * 100) / 100 : null;
                    return (
                      <section key={w.id} className="pb-10 border-b border-[var(--border-soft)] last:border-b-0 space-y-6">
                        <div className="flex flex-wrap items-end justify-between gap-6">
                          <div className="space-y-1.5">
                            <div className="eyebrow">{w.category || 'PRICE WATCH'} · TARGET {sym}{w.targetPrice}</div>
                            <h2 className="font-display text-3xl sm:text-[36px] text-[var(--ink-primary)]">
                              {w.productName}
                            </h2>
                          </div>
                          <div className="flex items-end gap-6">
                            <div className="text-right">
                              <div className="text-[10.5px] font-mono-code text-[var(--ink-muted)]">有货最低价</div>
                              <div className="font-display text-[42px] leading-none text-[var(--ink-primary)] tabular-nums">
                                {lowest !== null ? `${sym}${lowest}` : '暂无有货'}
                              </div>
                            </div>
                            <div className="flex flex-col items-end gap-2">
                              {hitTarget ? (
                                <span className="inline-flex items-center gap-1 text-xs font-medium text-[var(--sage)]">
                                  <TrendingDown className="w-3.5 h-3.5" /> 已达目标 · 省 {sym}{Math.abs(diff ?? 0)}
                                </span>
                              ) : diff !== null ? (
                                <span className="text-xs font-mono-code text-[var(--amber)]">距目标差 {sym}{Math.abs(diff)}</span>
                              ) : (
                                <span className="text-xs font-mono-code text-[var(--ink-muted)]">等待有货报价</span>
                              )}
                              <div className="flex items-center gap-2">
                                <button
                                  type="button"
                                  onClick={() => setQuoteWatchId(quoteWatchId === w.id ? null : w.id)}
                                  className="px-3 py-1 rounded-lg border border-[var(--border-strong)] text-xs font-medium text-[var(--ink-primary)] hover:bg-[var(--bg-surface)] cursor-pointer"
                                >
                                  + 录入 / 抓价
                                </button>
                                <button
                                  type="button"
                                  onClick={async () => {
                                    await api.deletePriceWatch(w.id);
                                    await loadAll();
                                  }}
                                  className="p-1.5 text-[var(--ink-muted)] hover:text-[var(--crimson)] cursor-pointer"
                                >
                                  <Trash2 className="w-4 h-4" />
                                </button>
                              </div>
                            </div>
                          </div>
                        </div>

                        {quoteWatchId === w.id && (
                          <div className="p-5 bg-[var(--bg-surface)] border border-[var(--border-soft)] rounded-2xl space-y-3">
                            <form onSubmit={(e) => void handleAddQuote(e)} className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                              <input
                                required
                                value={quoteSource}
                                onChange={(e) => setQuoteSource(e.target.value)}
                                placeholder="渠道名称（京东/淘宝/官方）"
                                className="hairline-input py-1.5 text-xs"
                              />
                              <input
                                required
                                type="number"
                                step="0.01"
                                value={quotePrice}
                                onChange={(e) => setQuotePrice(e.target.value)}
                                placeholder="报价金额"
                                className="hairline-input py-1.5 text-xs font-mono-code"
                              />
                              <button type="submit" className="tactile-btn rounded-xl py-2 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer">
                                记录报价
                              </button>
                            </form>
                            <div className="flex gap-3 pt-1">
                              <input
                                value={quoteUrl}
                                onChange={(e) => setQuoteUrl(e.target.value)}
                                placeholder="或粘贴商品网页 URL 自动解析价格（SSRF 防护）…"
                                className="flex-1 hairline-input py-1.5 text-xs font-mono-code"
                              />
                              <button
                                type="button"
                                disabled={fetchingPriceId === w.id || !quoteUrl.trim()}
                                onClick={() => void handleAutoFetchPrice(w.id)}
                                className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl text-xs border border-[var(--border-strong)] disabled:opacity-40 cursor-pointer"
                              >
                                <Globe className="w-3.5 h-3.5" />
                                {fetchingPriceId === w.id ? '抓取中…' : '自动抓价'}
                              </button>
                            </div>
                          </div>
                        )}

                        <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
                          <div className="lg:col-span-7">{renderPriceChart(w)}</div>
                          <div className="lg:col-span-5 divide-y divide-[var(--border-soft)] border-t border-[var(--border-soft)] text-xs">
                            {w.snapshots.slice(0, 5).map((s) => (
                              <div key={s.id} className="py-2.5 flex items-center justify-between gap-2">
                                <span className="text-[var(--ink-secondary)]">
                                  {s.sourceName}
                                  {!s.inStock && <span className="ml-2 text-[10px] text-[var(--ink-muted)]">(缺货)</span>}
                                </span>
                                <span className="font-mono-code font-medium text-[var(--ink-primary)]">
                                  {sym}{s.price}
                                </span>
                              </div>
                            ))}
                          </div>
                        </div>
                      </section>
                    );
                  })
                )}
              </motion.div>
            )}

            {/* TAB 4: EMAIL — Stationery Two-Column Split */}
            {tab === 'email' && (
              <motion.div
                key="email"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.22, ease: EDITORIAL_EASE }}
                className="space-y-6"
              >
                <div className="pb-4 border-b border-[var(--border-soft)] flex flex-wrap items-center justify-between gap-3 text-xs text-[var(--ink-secondary)]">
                  <span>
                    SMTP 发信通道：
                    <strong className="text-[var(--ink-primary)] ml-1 font-mono-code">
                      {emailConfig?.enabled ? `${emailConfig.host}:${emailConfig.port} (${emailConfig.fromAddress})` : '尚未配置'}
                    </strong>
                  </span>
                  <span className="text-[var(--ink-muted)]">AES-256-GCM 本地加密 · 人工二次确认发信</span>
                </div>

                <div className="grid grid-cols-1 lg:grid-cols-12 gap-10">
                  <form onSubmit={(e) => void handleCreateDraft(e)} className="lg:col-span-5 space-y-4">
                    <div className="eyebrow">COMPOSE STATIONERY</div>
                    <input required type="email" value={draftTo} onChange={(e) => setDraftTo(e.target.value)} placeholder="收件人邮箱" className="w-full hairline-input py-2 text-sm" />
                    <input required value={draftSubj} onChange={(e) => setDraftSubj(e.target.value)} placeholder="邮件主题" className="w-full hairline-input py-2 text-sm" />
                    <textarea rows={7} required value={draftBody} onChange={(e) => setDraftBody(e.target.value)} placeholder="写下正文内容…" className="w-full rounded-xl p-4 text-sm leading-relaxed border border-[var(--border-soft)] bg-[var(--bg-surface)] focus:outline-none focus:border-[var(--accent)]" />
                    <button type="submit" className="tactile-btn w-full rounded-xl py-2.5 text-xs font-medium bg-[var(--ink-primary)] text-[var(--bg-canvas)] cursor-pointer">
                      保存为待审草稿
                    </button>
                  </form>

                  <div className="lg:col-span-7 space-y-3 lg:border-l lg:border-[var(--border-soft)] lg:pl-10">
                    <div className="eyebrow">DRAFTS & OUTBOX · {drafts.length}</div>
                    {drafts.length === 0 ? (
                      <div className="py-10 text-xs text-[var(--ink-muted)]">暂无邮件草稿</div>
                    ) : (
                      <div className="divide-y divide-[var(--border-soft)]">
                        {drafts.map((d) => (
                          <div key={d.id} className="py-4 space-y-1.5">
                            <div className="flex items-center justify-between gap-2">
                              <span className="font-serif-editorial text-lg text-[var(--ink-primary)]">{d.subject}</span>
                              <span
                                className={`text-[10.5px] font-mono-code ${
                                  d.status === 'SENT'
                                    ? 'text-[var(--sage)]'
                                    : d.status === 'FAILED'
                                      ? 'text-[var(--crimson)]'
                                      : 'text-[var(--ink-muted)]'
                                }`}
                              >
                                {d.status === 'SENT' ? '已发送' : d.status === 'FAILED' ? '发送失败' : d.status === 'SENDING' ? '发送中' : '草稿'}
                              </span>
                            </div>
                            <div className="text-xs font-mono-code text-[var(--ink-muted)]">To: {d.toAddress}</div>
                            {d.status === 'FAILED' && d.errorMessage && (
                              <div className="text-xs text-[var(--crimson)] bg-[var(--crimson-soft)] px-3 py-1.5 rounded-lg">
                                失败原因：{d.errorMessage}
                              </div>
                            )}
                            <p className="text-xs text-[var(--ink-secondary)] line-clamp-2 leading-relaxed">{d.bodyMarkdown}</p>
                            {d.status !== 'SENT' && (
                              <div className="pt-2">
                                <button
                                  type="button"
                                  disabled={sendingEmail || d.status === 'SENDING'}
                                  onClick={() => setConfirmSendDraft(d)}
                                  className="inline-flex items-center gap-1.5 text-xs font-medium text-[var(--accent)] hover:underline disabled:opacity-40 cursor-pointer"
                                >
                                  <Send className="w-3.5 h-3.5" />{' '}
                                  {d.status === 'FAILED' ? '重新确认并重试发送 →' : '预览并批准发送 →'}
                                </button>
                              </div>
                            )}
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                </div>
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </div>

      {/* Slide-Over Creation Drawers */}
      <AtelierDrawer open={drawer === 'plan'} onClose={() => setDrawer(null)} eyebrow="NEW PLAN" title="新建个人计划">
        <form onSubmit={(e) => void handleCreatePlan(e)} className="space-y-5 text-xs">
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">计划名称</label>
            <input required value={planTitle} onChange={(e) => setPlanTitle(e.target.value)} placeholder="例如：完成 Java 课程设计答辩" className="w-full hairline-input py-2 text-sm" />
          </div>
          <div className="grid grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <label className="text-[11px] text-[var(--ink-muted)]">分类</label>
              <input value={planCategory} onChange={(e) => setPlanCategory(e.target.value)} className="w-full hairline-input py-2 text-xs" />
            </div>
            <div className="space-y-1.5">
              <label className="text-[11px] text-[var(--ink-muted)]">目标日期</label>
              <input type="date" value={planDate} onChange={(e) => setPlanDate(e.target.value)} className="w-full hairline-input py-2 text-xs" />
            </div>
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">里程碑子步骤（每行一条）</label>
            <textarea rows={5} value={planItemsRaw} onChange={(e) => setPlanItemsRaw(e.target.value)} placeholder="完成单元测试&#10;整理演示视频&#10;最终归档提交" className="w-full rounded-xl p-3 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)]" />
          </div>
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            创建计划
          </button>
        </form>
      </AtelierDrawer>

      <AtelierDrawer open={drawer === 'alarm'} onClose={() => setDrawer(null)} eyebrow="NEW ALARM" title="设定闹钟提醒">
        <form onSubmit={(e) => void handleCreateAlarm(e)} className="space-y-5 text-xs">
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">提醒事项</label>
            <input required value={alarmTitle} onChange={(e) => setAlarmTitle(e.target.value)} placeholder="例如：提交结课设计" className="w-full hairline-input py-2 text-sm" />
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">触发时间</label>
            <input required type="datetime-local" value={alarmTime} onChange={(e) => setAlarmTime(e.target.value)} className="w-full hairline-input py-2 text-xs" />
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">重复规则</label>
            <select value={alarmRepeat} onChange={(e) => setAlarmRepeat(e.target.value)} className="w-full hairline-input py-2 text-xs bg-transparent">
              <option value="" className="bg-[var(--bg-surface)]">单次提醒</option>
              <option value="DAILY" className="bg-[var(--bg-surface)]">每天重复</option>
              <option value="WEEKLY" className="bg-[var(--bg-surface)]">每周重复</option>
            </select>
          </div>
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">备注说明</label>
            <input value={alarmNote} onChange={(e) => setAlarmNote(e.target.value)} placeholder="可选备注" className="w-full hairline-input py-2 text-xs" />
          </div>
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            保存闹钟
          </button>
        </form>
      </AtelierDrawer>

      <AtelierDrawer open={drawer === 'price'} onClose={() => setDrawer(null)} eyebrow="PRICE WATCH" title="添加比价追踪">
        <form onSubmit={(e) => void handleCreateWatch(e)} className="space-y-5 text-xs">
          <div className="space-y-1.5">
            <label className="text-[11px] text-[var(--ink-muted)]">商品名称</label>
            <input required value={prodName} onChange={(e) => setProdName(e.target.value)} placeholder="例如：Sony WH-1000XM6" className="w-full hairline-input py-2 text-sm" />
          </div>
          <div className="grid grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <label className="text-[11px] text-[var(--ink-muted)]">品类</label>
              <input value={prodCat} onChange={(e) => setProdCat(e.target.value)} className="w-full hairline-input py-2 text-xs" />
            </div>
            <div className="space-y-1.5">
              <label className="text-[11px] text-[var(--ink-muted)]">心理目标价 (CNY)</label>
              <input required type="number" step="0.01" value={prodTarget} onChange={(e) => setProdTarget(e.target.value)} className="w-full hairline-input py-2 font-mono-code text-xs" />
            </div>
          </div>
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            加入比价清单
          </button>
        </form>
      </AtelierDrawer>

      <AtelierDrawer open={drawer === 'smtp'} onClose={() => setDrawer(null)} eyebrow="SMTP CREDENTIALS" title="配置发信通道" subtitle="授权码经本机 AES-256-GCM 加密保存。">
        <form onSubmit={(e) => void handleSaveSmtp(e)} className="space-y-5 text-xs">
          <input required value={smtpHost} onChange={(e) => setSmtpHost(e.target.value)} placeholder="SMTP 主机（如 smtp.qq.com）" className="w-full hairline-input py-2" />
          <input required type="number" value={smtpPort} onChange={(e) => setSmtpPort(Number(e.target.value))} placeholder="端口（587 / 465）" className="w-full hairline-input py-2 font-mono-code" />
          <input required value={smtpUser} onChange={(e) => setSmtpUser(e.target.value)} placeholder="邮箱账号" className="w-full hairline-input py-2" />
          <input type="password" value={smtpPass} onChange={(e) => setSmtpPass(e.target.value)} placeholder="授权码（留空保留原值）" className="w-full hairline-input py-2" />
          <button type="submit" className="tactile-btn w-full py-2.5 rounded-xl bg-[var(--ink-primary)] text-[var(--bg-canvas)] font-medium cursor-pointer">
            保存加密凭据
          </button>
        </form>
      </AtelierDrawer>

      {/* Email Approval Confirmation Dialog */}
      <AnimatePresence>
        {confirmSendDraft && (
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            className="fixed inset-0 z-50 bg-black/38 backdrop-blur-xs flex items-center justify-center p-4"
          >
            <motion.div
              initial={{ opacity: 0, scale: 0.94, y: 12 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.95 }}
              transition={LUXURY_SPRING}
              className="w-full max-w-lg rounded-2xl atelier-glass border border-[var(--border-strong)] p-7 shadow-2xl space-y-4"
            >
              <div className="eyebrow">HUMAN APPROVAL REQUIRED</div>
              <h3 className="font-display text-3xl text-[var(--ink-primary)]">人工落印 · 确认发送</h3>
              <div className="text-xs space-y-1 text-[var(--ink-secondary)]">
                <div><strong>收件人：</strong>{confirmSendDraft.toAddress}</div>
                <div><strong>主题：</strong>{confirmSendDraft.subject}</div>
              </div>
              <pre className="p-4 rounded-xl bg-[var(--bg-canvas)] border border-[var(--border-soft)] text-xs whitespace-pre-wrap max-h-56 overflow-y-auto text-[var(--ink-primary)] leading-relaxed">
                {confirmSendDraft.bodyMarkdown}
              </pre>
              <div className="flex justify-end gap-2.5 pt-2">
                <button type="button" onClick={() => setConfirmSendDraft(null)} className="px-4 py-2 text-xs text-[var(--ink-secondary)] cursor-pointer">
                  取消
                </button>
                <button
                  type="button"
                  disabled={sendingEmail}
                  onClick={() => void handleSendDraft()}
                  className="tactile-btn px-5 py-2 rounded-xl text-xs font-medium bg-[var(--accent)] text-white cursor-pointer"
                >
                  {sendingEmail ? '发送中…' : '确认发送'}
                </button>
              </div>
            </motion.div>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
};
