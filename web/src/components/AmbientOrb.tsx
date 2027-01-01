import React, { useEffect, useRef } from 'react';

interface AmbientOrbProps {
  size?: number;
  active?: boolean;
  tone?: 'warm' | 'sage' | 'indigo' | 'amber';
  interactive?: boolean;
  onClick?: () => void;
  title?: string;
}

const PALETTES: Record<NonNullable<AmbientOrbProps['tone']>, [string, string, string]> = {
  warm: ['#D87C58', '#E8B88A', '#8F3F26'],
  sage: ['#4F8E69', '#99C7A7', '#2B563D'],
  indigo: ['#5B769E', '#A8BEDD', '#334663'],
  amber: ['#C98A32', '#E8C57C', '#7F5216'],
};

/**
 * Restrained tactile 3D presence orb (HTML5 Canvas organic kinetic sculpture).
 * Subtle enough never to distract from reading, reacts gently to pointer tilt & active agent streaming.
 */
export const AmbientOrb: React.FC<AmbientOrbProps> = ({
  size = 64,
  active = false,
  tone = 'warm',
  interactive = true,
  onClick,
  title,
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const pointerRef = useRef({ x: 0, y: 0, hovering: false });

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = size * dpr;
    canvas.height = size * dpr;
    ctx.scale(dpr, dpr);

    let rafId = 0;
    let phase = Math.random() * Math.PI * 2;
    const [primary, highlight, deep] = PALETTES[tone];

    const render = () => {
      phase += active ? 0.048 : 0.016;
      ctx.clearRect(0, 0, size, size);

      const cx = size / 2;
      const cy = size / 2;
      const baseR = size * 0.37;
      const tiltX = pointerRef.current.hovering ? pointerRef.current.x * 4.5 : Math.cos(phase * 0.6) * 1.4;
      const tiltY = pointerRef.current.hovering ? pointerRef.current.y * 4.5 : Math.sin(phase * 0.5) * 1.4;

      // Soft warm ambient halo
      const halo = ctx.createRadialGradient(cx, cy, baseR * 0.2, cx, cy, size * 0.49);
      halo.addColorStop(0, `${primary}44`);
      halo.addColorStop(1, `${primary}00`);
      ctx.fillStyle = halo;
      ctx.beginPath();
      ctx.arc(cx, cy, size * 0.49, 0, Math.PI * 2);
      ctx.fill();

      // Organic morphed glass/clay sphere
      ctx.save();
      ctx.beginPath();
      const points = 48;
      for (let i = 0; i <= points; i++) {
        const angle = (i / points) * Math.PI * 2;
        const wobble =
          Math.sin(angle * 3 + phase) * (active ? 1.8 : 0.85) +
          Math.cos(angle * 2 - phase * 1.3) * (active ? 1.2 : 0.55);
        const r = baseR + wobble * (size / 64);
        const px = cx + Math.cos(angle) * r;
        const py = cy + Math.sin(angle) * r;
        if (i === 0) ctx.moveTo(px, py);
        else ctx.lineTo(px, py);
      }
      ctx.closePath();

      const grad = ctx.createRadialGradient(
        cx - baseR * 0.34 + tiltX,
        cy - baseR * 0.36 + tiltY,
        baseR * 0.08,
        cx + tiltX * 0.3,
        cy + tiltY * 0.3,
        baseR * 1.28,
      );
      grad.addColorStop(0, highlight);
      grad.addColorStop(0.54, primary);
      grad.addColorStop(1, deep);
      ctx.fillStyle = grad;
      ctx.fill();

      // Subtle latitude ring (3D depth hint)
      ctx.strokeStyle = 'rgba(255, 250, 242, 0.35)';
      ctx.lineWidth = Math.max(1, size * 0.018);
      ctx.beginPath();
      ctx.ellipse(
        cx + tiltX * 0.25,
        cy + tiltY * 0.25,
        baseR * 0.84,
        baseR * (0.28 + Math.sin(phase * 0.8) * 0.08),
        -0.38 + tiltX * 0.03,
        0,
        Math.PI * 2,
      );
      ctx.stroke();

      // Soft ceramic specular highlight
      ctx.fillStyle = 'rgba(255, 252, 247, 0.52)';
      ctx.beginPath();
      ctx.ellipse(
        cx - baseR * 0.3 + tiltX * 0.4,
        cy - baseR * 0.32 + tiltY * 0.4,
        baseR * 0.22,
        baseR * 0.13,
        -0.55,
        0,
        Math.PI * 2,
      );
      ctx.fill();
      ctx.restore();

      rafId = requestAnimationFrame(render);
    };

    rafId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(rafId);
  }, [size, active, tone]);

  return (
    <button
      type="button"
      onClick={onClick}
      title={title}
      onMouseMove={(e) => {
        if (!interactive) return;
        const rect = e.currentTarget.getBoundingClientRect();
        pointerRef.current = {
          x: ((e.clientX - rect.left) / rect.width - 0.5) * 2,
          y: ((e.clientY - rect.top) / rect.height - 0.5) * 2,
          hovering: true,
        };
      }}
      onMouseLeave={() => {
        pointerRef.current = { x: 0, y: 0, hovering: false };
      }}
      className={`relative inline-flex items-center justify-center rounded-full transition-transform duration-300 ${
        onClick ? 'cursor-pointer hover:scale-105 active:scale-95' : 'cursor-default'
      }`}
      style={{ width: size, height: size }}
    >
      <canvas ref={canvasRef} style={{ width: size, height: size }} />
    </button>
  );
};
