import React, { useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { EDITORIAL_EASE } from './MotionPrimitives';

interface OpeningCeremonyProps {
  onDone?: () => void;
}

/**
 * Refined 1.15s warm editorial opening seal reveal.
 * Runs once per browser session, skippable on click, respects ?nosplash=1 and prefers-reduced-motion.
 */
export const OpeningCeremony: React.FC<OpeningCeremonyProps> = ({ onDone }) => {
  const [visible, setVisible] = useState<boolean>(() => {
    if (typeof window === 'undefined') return false;
    try {
      const params = new URLSearchParams(window.location.search);
      if (params.get('nosplash') === '1') return false;
      if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return false;
      if (sessionStorage.getItem('a1ex.ceremony.played') === '1') return false;
      sessionStorage.setItem('a1ex.ceremony.played', '1');
      return true;
    } catch {
      return false;
    }
  });

  useEffect(() => {
    if (!visible) return;
    const timer = window.setTimeout(() => {
      setVisible(false);
      onDone?.();
    }, 1150);
    return () => window.clearTimeout(timer);
  }, [visible, onDone]);

  return (
    <AnimatePresence>
      {visible && (
        <motion.div
          initial={{ opacity: 1 }}
          exit={{ opacity: 0, transition: { duration: 0.42, ease: EDITORIAL_EASE } }}
          onClick={() => {
            setVisible(false);
            onDone?.();
          }}
          className="fixed inset-0 z-[100] flex flex-col items-center justify-center bg-[var(--bg-canvas)] atelier-canvas cursor-pointer select-none"
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.84, y: 18 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.92, y: -14 }}
            transition={{ duration: 0.65, ease: EDITORIAL_EASE }}
            className="relative flex flex-col items-center"
          >
            <div className="relative w-24 h-24 rounded-full p-1 bg-gradient-to-br from-[#d9b27c]/60 via-transparent to-[#c55d3b]/40 shadow-[var(--shadow-luxury)]">
              <div className="w-full h-full rounded-full overflow-hidden border border-[var(--glass-border)]">
                <img
                  src="/art/a1ex-companion.jpg"
                  alt="A1ex"
                  className="w-full h-full object-cover scale-120"
                />
              </div>
              <motion.div
                initial={{ rotate: -28, opacity: 0 }}
                animate={{ rotate: 12, opacity: 1 }}
                transition={{ duration: 0.95, ease: EDITORIAL_EASE }}
                className="pointer-events-none absolute -inset-3 rounded-full border border-[var(--brass)]/40"
              />
            </div>

            <motion.div
              initial={{ opacity: 0, y: 10 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ delay: 0.2, duration: 0.5, ease: EDITORIAL_EASE }}
              className="mt-5 text-center"
            >
              <div className="font-serif-editorial text-3xl font-medium tracking-tight text-[var(--ink-primary)]">
                A1ex
              </div>
              <div className="mt-1 text-[11px] uppercase tracking-[0.28em] text-[var(--ink-muted)] font-mono-code">
                Personal Agent Atelier
              </div>
            </motion.div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
