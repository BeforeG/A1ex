import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { X } from 'lucide-react';

export const LUXURY_SPRING = {
  type: 'spring' as const,
  stiffness: 280,
  damping: 29,
  mass: 0.88,
};

export const EDITORIAL_EASE = [0.16, 1, 0.3, 1] as const;

export const PAGE_TRANSITION = {
  initial: { opacity: 0, y: 8 },
  animate: { opacity: 1, y: 0 },
  exit: { opacity: 0, y: -6 },
  transition: { duration: 0.21, ease: EDITORIAL_EASE },
};

interface TactileCardProps {
  children: React.ReactNode;
  className?: string;
  onClick?: () => void;
  tilt?: boolean;
}

export const TactileCard: React.FC<TactileCardProps> = ({
  children,
  className = '',
  onClick,
  tilt = true,
}) => {
  const ref = useRef<HTMLDivElement | null>(null);
  const [style, setStyle] = useState<{ rx: number; ry: number; mx: number; my: number; hover: boolean }>({
    rx: 0,
    ry: 0,
    mx: 50,
    my: 50,
    hover: false,
  });

  const handleMove = (e: React.MouseEvent<HTMLDivElement>) => {
    if (!tilt || !ref.current) return;
    const rect = ref.current.getBoundingClientRect();
    const x = (e.clientX - rect.left) / rect.width;
    const y = (e.clientY - rect.top) / rect.height;
    setStyle({
      rx: (0.5 - y) * 5,
      ry: (x - 0.5) * 6,
      mx: x * 100,
      my: y * 100,
      hover: true,
    });
  };

  return (
    <motion.div
      ref={ref}
      onClick={onClick}
      onMouseMove={handleMove}
      onMouseLeave={() => setStyle((s) => ({ ...s, rx: 0, ry: 0, hover: false }))}
      animate={{ rotateX: style.rx, rotateY: style.ry }}
      transition={{ type: 'spring', stiffness: 320, damping: 24 }}
      style={{ transformStyle: 'preserve-3d', perspective: 900 }}
      className={`atelier-card-interactive ${className}`}
    >
      {tilt && (
        <div
          className="pointer-events-none absolute inset-0 transition-opacity duration-300"
          style={{
            opacity: style.hover ? 1 : 0,
            background: `radial-gradient(240px circle at ${style.mx}% ${style.my}%, rgba(196, 152, 94, 0.12), transparent 72%)`,
          }}
        />
      )}
      <div className="relative z-10 h-full">{children}</div>
    </motion.div>
  );
};

export interface SpringTabItem<T extends string> {
  id: T;
  label: string;
  icon: React.ComponentType<{ className?: string }>;
  badge?: number;
}

interface SpringTabsProps<T extends string> {
  items: SpringTabItem<T>[];
  value: T;
  onChange: (next: T) => void;
  layoutId: string;
}

/**
 * Architectural editorial underline/hairline tabs (replaces chunky rounded pill containers).
 */
export function SpringTabs<T extends string>({ items, value, onChange, layoutId }: SpringTabsProps<T>) {
  return (
    <div className="inline-flex items-center gap-6 border-b border-[var(--border-soft)]">
      {items.map(({ id, label, icon: Icon, badge }) => {
        const active = value === id;
        return (
          <button
            key={id}
            type="button"
            onClick={() => onChange(id)}
            className={`relative inline-flex items-center gap-2 pb-3 pt-1 text-[13.5px] font-medium transition-colors cursor-pointer ${
              active ? 'text-[var(--ink-primary)]' : 'text-[var(--ink-muted)] hover:text-[var(--ink-primary)]'
            }`}
          >
            <Icon className={`w-3.5 h-3.5 ${active ? 'text-[var(--accent)]' : 'opacity-70'}`} />
            <span>{label}</span>
            {badge !== undefined && badge > 0 && (
              <span className="font-mono-code text-[11px] text-[var(--ink-muted)]">{badge}</span>
            )}
            {active && (
              <motion.div
                layoutId={layoutId}
                transition={LUXURY_SPRING}
                className="absolute left-0 right-0 -bottom-[1px] h-[2px] bg-[var(--accent)]"
              />
            )}
          </button>
        );
      })}
    </div>
  );
}

interface SpringSwitchProps {
  checked: boolean;
  onChange: (next: boolean) => void;
  disabled?: boolean;
  title?: string;
}

export const SpringSwitch: React.FC<SpringSwitchProps> = ({ checked, onChange, disabled = false, title }) => (
  <button
    type="button"
    role="switch"
    aria-checked={checked}
    data-checked={checked ? 'true' : 'false'}
    disabled={disabled}
    title={title}
    onClick={() => onChange(!checked)}
    className="uiverse-switch shrink-0 disabled:opacity-45"
  >
    <span className="uiverse-switch-thumb" />
  </button>
);

interface AnimatedProgressRingProps {
  progress: number;
  size?: number;
  strokeWidth?: number;
  color?: string;
  label?: string;
}

export const AnimatedProgressRing: React.FC<AnimatedProgressRingProps> = ({
  progress,
  size = 64,
  strokeWidth = 4.5,
  color = 'var(--accent)',
  label,
}) => {
  const clamped = Math.max(0, Math.min(1, progress));
  const r = (size - strokeWidth) / 2;
  const circ = 2 * Math.PI * r;
  const dashOffset = circ * (1 - clamped);

  return (
    <div className="relative inline-flex items-center justify-center shrink-0" style={{ width: size, height: size }}>
      <svg width={size} height={size} className="-rotate-90">
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke="var(--bg-subtle)" strokeWidth={strokeWidth} />
        <motion.circle
          cx={size / 2}
          cy={size / 2}
          r={r}
          fill="none"
          stroke={color}
          strokeWidth={strokeWidth}
          strokeLinecap="round"
          strokeDasharray={circ}
          initial={{ strokeDashoffset: circ }}
          animate={{ strokeDashoffset: dashOffset }}
          transition={{ duration: 0.72, ease: EDITORIAL_EASE }}
        />
      </svg>
      <span
        className="absolute font-serif-editorial font-medium text-[var(--ink-primary)] tabular-nums"
        style={{ fontSize: size >= 84 ? 22 : 13 }}
      >
        {label ?? `${Math.round(clamped * 100)}%`}
      </span>
    </div>
  );
};

interface AtelierDrawerProps {
  open: boolean;
  onClose: () => void;
  eyebrow: string;
  title: string;
  subtitle?: string;
  widthClass?: string;
  children: React.ReactNode;
}

/**
 * Clean architectural slide-over sheet — Esc-closable with focus restoration.
 */
export const AtelierDrawer: React.FC<AtelierDrawerProps> = ({
  open,
  onClose,
  eyebrow,
  title,
  subtitle,
  widthClass = 'max-w-md',
  children,
}) => {
  const closeBtnRef = useRef<HTMLButtonElement | null>(null);
  const prevFocusRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    if (!open) return;
    prevFocusRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const timer = window.setTimeout(() => closeBtnRef.current?.focus(), 40);
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener('keydown', onKey);
      if (prevFocusRef.current && document.contains(prevFocusRef.current)) {
        prevFocusRef.current.focus();
      }
    };
  }, [open, onClose]);

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          role="dialog"
          aria-modal="true"
          aria-label={title}
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: EDITORIAL_EASE }}
          onClick={onClose}
          className="fixed inset-0 z-50 bg-black/28 backdrop-blur-xs flex justify-end"
        >
          <motion.div
            initial={{ x: '100%' }}
            animate={{ x: 0 }}
            exit={{ x: '100%' }}
            transition={{ duration: 0.34, ease: EDITORIAL_EASE }}
            onClick={(e) => e.stopPropagation()}
            className={`w-full ${widthClass} h-full bg-[var(--bg-surface)] border-l border-[var(--border-strong)] shadow-2xl flex flex-col`}
          >
            <div className="px-7 py-6 border-b border-[var(--border-soft)] flex items-start justify-between gap-4">
              <div>
                <div className="eyebrow">{eyebrow}</div>
                <h3 className="font-display text-3xl text-[var(--ink-primary)] mt-1">{title}</h3>
                {subtitle && <p className="text-xs text-[var(--ink-muted)] mt-1 leading-relaxed">{subtitle}</p>}
              </div>
              <button
                ref={closeBtnRef}
                type="button"
                aria-label="关闭抽屉"
                onClick={onClose}
                className="p-2 rounded-full text-[var(--ink-muted)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] transition-colors cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <div className="flex-1 overflow-y-auto px-7 py-6">{children}</div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
