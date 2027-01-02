import React, { useState } from 'react';
import { motion } from 'motion/react';

export interface LivingCompanionProps {
  size?: number;
  active?: boolean;
  tone?: 'warm' | 'sage' | 'indigo' | 'amber';
  interactive?: boolean;
  onClick?: () => void;
  title?: string;
  showHalo?: boolean;
}

const TONE_GLOW: Record<NonNullable<LivingCompanionProps['tone']>, { glow: string; ring: string; lens: string }> = {
  warm: {
    glow: 'rgba(208, 128, 76, 0.36)',
    ring: 'rgba(193, 152, 92, 0.68)',
    lens: 'rgba(248, 198, 114, 0.65)',
  },
  sage: {
    glow: 'rgba(79, 142, 105, 0.34)',
    ring: 'rgba(122, 178, 142, 0.65)',
    lens: 'rgba(166, 224, 186, 0.58)',
  },
  indigo: {
    glow: 'rgba(91, 118, 158, 0.34)',
    ring: 'rgba(148, 176, 214, 0.65)',
    lens: 'rgba(182, 206, 238, 0.58)',
  },
  amber: {
    glow: 'rgba(217, 145, 42, 0.42)',
    ring: 'rgba(232, 181, 88, 0.78)',
    lens: 'rgba(255, 214, 118, 0.76)',
  },
};

/**
 * Muse-inspired Living Ceramic & Champagne-Brass Companion Sculpture.
 * Combines our bespoke gallery studio photography with interactive 3D spring tilt,
 * rotating orbital brass halo, and living optical-lens breathing pulse.
 */
export const LivingCompanion: React.FC<LivingCompanionProps> = ({
  size = 96,
  active = false,
  tone = 'warm',
  interactive = true,
  onClick,
  title,
  showHalo = true,
}) => {
  const [tilt, setTilt] = useState({ rx: 0, ry: 0, px: 0, py: 0, hover: false });
  const [wink, setWink] = useState(false);
  const palette = TONE_GLOW[tone];

  const handleMouseMove = (e: React.MouseEvent<HTMLButtonElement>) => {
    if (!interactive) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const nx = ((e.clientX - rect.left) / rect.width - 0.5) * 2;
    const ny = ((e.clientY - rect.top) / rect.height - 0.5) * 2;
    setTilt({
      rx: -ny * 12,
      ry: nx * 12,
      px: nx * 3.5,
      py: ny * 3.5,
      hover: true,
    });
  };

  const handleClick = () => {
    setWink(true);
    setTimeout(() => setWink(false), 380);
    onClick?.();
  };

  const isCompact = size <= 44;

  return (
    <motion.button
      type="button"
      onClick={handleClick}
      title={title}
      onMouseMove={handleMouseMove}
      onMouseLeave={() => setTilt({ rx: 0, ry: 0, px: 0, py: 0, hover: false })}
      animate={{
        rotateX: tilt.rx,
        rotateY: tilt.ry,
        scale: wink ? 0.93 : tilt.hover && interactive ? 1.045 : 1,
      }}
      transition={{ type: 'spring', stiffness: 260, damping: 20 }}
      style={{
        width: size,
        height: size,
        perspective: 800,
        transformStyle: 'preserve-3d',
      }}
      className={`relative inline-flex items-center justify-center rounded-full select-none outline-none ${
        onClick ? 'cursor-pointer' : 'cursor-default'
      }`}
    >
      {/* Warm ambient radiance */}
      {showHalo && (
        <motion.span
          aria-hidden="true"
          animate={{
            scale: active ? [1, 1.18, 1] : [0.96, 1.06, 0.96],
            opacity: active ? [0.55, 0.9, 0.55] : [0.32, 0.52, 0.32],
          }}
          transition={{
            duration: active ? 2.1 : 5.2,
            repeat: Infinity,
            ease: 'easeInOut',
          }}
          className="pointer-events-none absolute -inset-2 rounded-full blur-xl"
          style={{
            background: `radial-gradient(circle, ${palette.glow} 0%, transparent 70%)`,
          }}
        />
      )}

      {/* Animated champagne-brass orbital ring */}
      {!isCompact && (
        <svg
          aria-hidden="true"
          viewBox="0 0 120 120"
          className={`pointer-events-none absolute -inset-2.5 w-[calc(100%+20px)] h-[calc(100%+20px)] ${
            active ? 'animate-brass-orbit-fast' : 'animate-brass-orbit'
          }`}
        >
          <defs>
            <linearGradient id={`brass-ring-${tone}`} x1="0%" y1="0%" x2="100%" y2="100%">
              <stop offset="0%" stopColor={palette.ring} stopOpacity="0.9" />
              <stop offset="48%" stopColor={palette.ring} stopOpacity="0.12" />
              <stop offset="100%" stopColor={palette.ring} stopOpacity="0.75" />
            </linearGradient>
          </defs>
          <circle
            cx="60"
            cy="60"
            r="56"
            fill="none"
            stroke={`url(#brass-ring-${tone})`}
            strokeWidth="1.2"
            strokeDasharray={active ? '44 16 14 16' : '88 26'}
            strokeLinecap="round"
          />
          <circle cx="60" cy="4" r={active ? '2.6' : '2'} fill={palette.ring} />
        </svg>
      )}

      {/* Sculptural porcelain medallion body */}
      <div
        className={`relative w-full h-full rounded-full overflow-hidden border border-[var(--border-strong)] shadow-[var(--shadow-luxury)] ${
          active ? '' : 'animate-orb-breathe'
        }`}
      >
        <img
          src="/art/a1ex-companion.jpg"
          alt="A1ex Companion"
          draggable={false}
          className="w-full h-full object-cover scale-[1.18] transition-transform duration-500"
          style={{
            transform: `scale(1.18) translate(${tilt.px}px, ${tilt.py}px)`,
          }}
        />

        {/* Living optical lens light overlay — tracks cursor subtly and breathes */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute rounded-full mix-blend-screen animate-lens-pulse"
          style={{
            width: '36%',
            height: '36%',
            left: '26%',
            top: '25%',
            transform: `translate(${tilt.px * 1.15}px, ${tilt.py * 1.15}px) scaleY(${wink ? 0.18 : 1})`,
            transition: 'transform 180ms cubic-bezier(0.16, 1, 0.3, 1)',
            background: `radial-gradient(circle, ${palette.lens} 0%, transparent 72%)`,
            filter: 'blur(3px)',
          }}
        />

        {/* Soft glass rim specular */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 rounded-full"
          style={{
            boxShadow: 'inset 0 1.5px 3px rgba(255, 253, 248, 0.65), inset 0 -4px 10px rgba(42, 28, 16, 0.22)',
          }}
        />
      </div>

      {/* Active streaming status dot on compact companion */}
      {isCompact && active && (
        <span className="absolute -bottom-0.5 -right-0.5 flex h-2.5 w-2.5">
          <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-[var(--accent)] opacity-75" />
          <span className="relative inline-flex rounded-full h-2.5 w-2.5 bg-[var(--accent)] border border-[var(--bg-sidebar)]" />
        </span>
      )}
    </motion.button>
  );
};
