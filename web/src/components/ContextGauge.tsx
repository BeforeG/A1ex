import React from 'react';
import { Shrink } from 'lucide-react';

interface ContextGaugeProps {
  used: number;
  limit: number;
  compacting: boolean;
  onCompact: () => void;
}

export const ContextGauge: React.FC<ContextGaugeProps> = ({ used, limit, compacting, onCompact }) => {
  const safeLimit = Math.max(limit || 64000, 1);
  const ratio = Math.min(1, used / safeLimit);
  const pct = Math.round(ratio * 100);
  const r = 8;
  const c = 2 * Math.PI * r;
  const offset = c * (1 - ratio);

  const strokeColor =
    ratio > 0.8 ? 'var(--crimson)' : ratio > 0.62 ? 'var(--amber)' : 'var(--accent)';

  const formatK = (n: number) => (n >= 1000 ? `${(n / 1000).toFixed(1)}k` : `${n}`);

  return (
    <div className="inline-flex items-center gap-2 rounded-full px-2.5 py-1 text-xs border border-[var(--border-soft)] bg-[var(--bg-canvas)] text-[var(--ink-secondary)]">
      <svg width="20" height="20" viewBox="0 0 22 22" className="-rotate-90 shrink-0">
        <circle cx="11" cy="11" r={r} fill="none" stroke="var(--border-strong)" strokeWidth="2.4" />
        <circle
          cx="11"
          cy="11"
          r={r}
          fill="none"
          stroke={strokeColor}
          strokeWidth="2.4"
          strokeDasharray={c}
          strokeDashoffset={offset}
          strokeLinecap="round"
          className="transition-all duration-500"
        />
      </svg>
      <span className="font-mono-code text-[11px]">
        {formatK(used)} / {formatK(safeLimit)} ({pct}%)
      </span>
      <button
        type="button"
        disabled={compacting || used === 0}
        onClick={onCompact}
        title="立即压缩上下文历史（保留关键摘要）"
        className="inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[11px] font-medium text-[var(--ink-secondary)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-subtle)] disabled:opacity-40 transition-colors cursor-pointer"
      >
        <Shrink className="w-3 h-3" />
        {compacting ? '压缩中' : '压缩'}
      </button>
    </div>
  );
};
