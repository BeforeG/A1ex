import React, { useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Cat, Heart, Sparkles, Wind, X } from 'lucide-react';
import { LivingCompanion } from './LivingCompanion';
import { EDITORIAL_EASE, LUXURY_SPRING } from './MotionPrimitives';
import { soundEngine } from '../lib/sound';

const QUOTES = [
  '慢下来，先看清问题的纹理，再落下最克制的一笔。',
  '好的工具不喧哗，只在你需要时恰到好处地亮起微光。',
  '把繁琐交予本地引擎，把专注留给真正值得创造的事。',
  '每一行经过深思的代码、每一份晨间简报，都在为你积蓄时间。',
];

interface SanctuaryModalProps {
  open: boolean;
  onClose: () => void;
  onSummonCat: () => void;
}

export const SanctuaryModal: React.FC<SanctuaryModalProps> = ({ open, onClose, onSummonCat }) => {
  const [phase, setPhase] = useState<'吸气 · 4秒' | '停顿 · 2秒' | '呼气 · 6秒'>('吸气 · 4秒');
  const [quoteIdx, setQuoteIdx] = useState(0);

  useEffect(() => {
    if (!open) return;
    let step = 0;
    const phases: Array<typeof phase> = ['吸气 · 4秒', '停顿 · 2秒', '呼气 · 6秒'];
    const durations = [4000, 2000, 6000];
    let timer = 0;

    const tick = () => {
      setPhase(phases[step]);
      timer = window.setTimeout(() => {
        step = (step + 1) % phases.length;
        tick();
      }, durations[step]);
    };
    tick();
    return () => window.clearTimeout(timer);
  }, [open]);

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.28, ease: EDITORIAL_EASE }}
          onClick={onClose}
          className="fixed inset-0 z-50 flex items-center justify-center p-6 bg-[var(--bg-canvas)]/88 backdrop-blur-xl"
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.94, y: 14 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.96, y: 10 }}
            transition={LUXURY_SPRING}
            onClick={(e) => e.stopPropagation()}
            className="relative w-full max-w-lg rounded-[32px] atelier-glass p-8 text-center shadow-[var(--shadow-luxury)]"
          >
            <button
              type="button"
              onClick={onClose}
              className="absolute top-5 right-5 p-2 rounded-full text-[var(--ink-muted)] hover:text-[var(--ink-primary)] hover:bg-[var(--bg-surface-hover)] cursor-pointer"
            >
              <X className="w-4 h-4" />
            </button>

            <div className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-[11px] font-medium bg-[var(--brass-soft)] text-[var(--brass)] mb-5">
              <Wind className="w-3.5 h-3.5" />
              A1ex 静心庇护所 · Sanctuary
            </div>

            <div className="flex justify-center my-3">
              <motion.div
                animate={{
                  scale: phase.startsWith('吸气') ? 1.09 : phase.startsWith('停顿') ? 1.09 : 0.96,
                }}
                transition={{ duration: phase.startsWith('吸气') ? 3.8 : phase.startsWith('停顿') ? 1.8 : 5.6, ease: 'easeInOut' }}
              >
                <LivingCompanion
                  size={146}
                  active={phase.startsWith('吸气')}
                  tone="warm"
                  onClick={() => {
                    soundEngine.playSoftTick();
                    setQuoteIdx((i) => (i + 1) % QUOTES.length);
                  }}
                  title="点击切换一句静心箴言"
                />
              </motion.div>
            </div>

            <div className="mt-4 font-mono-code text-xs tracking-widest uppercase text-[var(--accent)]">
              {phase}
            </div>

            <AnimatePresence mode="wait">
              <motion.p
                key={quoteIdx}
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.3, ease: EDITORIAL_EASE }}
                className="mt-4 font-serif-editorial text-lg leading-relaxed text-[var(--ink-primary)] px-4"
              >
                “{QUOTES[quoteIdx]}”
              </motion.p>
            </AnimatePresence>

            <div className="mt-7 pt-5 border-t border-[var(--border-soft)] flex flex-wrap items-center justify-center gap-2.5">
              <button
                type="button"
                onClick={() => {
                  soundEngine.playBriefingChime();
                  setQuoteIdx((i) => (i + 1) % QUOTES.length);
                }}
                className="inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-xs font-medium bg-[var(--bg-surface)] border border-[var(--border-strong)] text-[var(--ink-primary)] hover:bg-[var(--bg-elevated)] cursor-pointer"
              >
                <Sparkles className="w-3.5 h-3.5 text-[var(--brass)]" />
                换一句灵感
              </button>
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onSummonCat();
                }}
                className="inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-xs font-medium bg-[var(--accent-soft)] text-[var(--accent)] hover:opacity-90 cursor-pointer"
              >
                <Cat className="w-3.5 h-3.5" />
                唤出京都瓷猫彩蛋
              </button>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};

interface CatEasterEggOverlayProps {
  open: boolean;
  onClose: () => void;
}

const CAT_NOTES = [
  '喵呜~ A1ex 工作室的京都小瓷猫向你报到！今天的代码和计划也由我一起守护。',
  '呼噜呼噜… 记得站起来伸个懒腰、喝一口温水哦，本地 SQLite 和调度器都在稳稳看着家。',
  '悄悄告诉你：输入 /meow 或按 Ctrl+Shift+M 随时都能把我叫出来摸摸头！',
];

export const CatEasterEggOverlay: React.FC<CatEasterEggOverlayProps> = ({ open, onClose }) => {
  const [pets, setPets] = useState(0);

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          onClick={onClose}
          className="fixed inset-0 z-[60] flex items-center justify-center p-4 bg-black/32 backdrop-blur-xs"
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.88, y: 20, rotate: -1.5 }}
            animate={{ opacity: 1, scale: 1, y: 0, rotate: 0 }}
            exit={{ opacity: 0, scale: 0.92, y: 12 }}
            transition={LUXURY_SPRING}
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-sm rounded-[28px] atelier-card overflow-hidden shadow-2xl border border-[var(--brass)]/35"
          >
            <div className="relative h-56 overflow-hidden bg-[var(--bg-subtle)]">
              <motion.img
                src="/art/a1ex-cat-charm.jpg"
                alt="A1ex Kyoto Ceramic Cat"
                animate={{ scale: pets > 0 ? [1.02, 1.07, 1.02] : 1.02 }}
                transition={{ duration: 0.4 }}
                className="w-full h-full object-cover"
              />
              <button
                type="button"
                onClick={onClose}
                className="absolute top-3 right-3 p-1.5 rounded-full bg-black/35 text-white hover:bg-black/55 backdrop-blur-xs cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
              <div className="absolute bottom-3 left-3 px-2.5 py-1 rounded-full text-[10.5px] font-mono-code bg-[var(--bg-surface)]/85 backdrop-blur-md text-[var(--ink-primary)] border border-[var(--glass-border)]">
                ATELIER EASTER EGG · /meow
              </div>
            </div>
            <div className="p-5 text-center space-y-3">
              <h3 className="font-serif-editorial text-xl font-medium text-[var(--ink-primary)]">
                工作室小瓷猫 · 喵~
              </h3>
              <p className="text-xs leading-relaxed text-[var(--ink-secondary)]">
                {CAT_NOTES[pets % CAT_NOTES.length]}
              </p>
              <div className="pt-1 flex items-center justify-center gap-2.5">
                <button
                  type="button"
                  onClick={() => {
                    soundEngine.playPurrChime();
                    setPets((n) => n + 1);
                  }}
                  className="tactile-btn inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-xs font-medium bg-[var(--accent)] text-white shadow-xs cursor-pointer"
                >
                  <Heart className="w-3.5 h-3.5" />
                  摸摸猫头 {pets > 0 ? `×${pets}` : ''}
                </button>
                <button
                  type="button"
                  onClick={onClose}
                  className="rounded-full px-3.5 py-2 text-xs text-[var(--ink-secondary)] hover:bg-[var(--bg-surface-hover)] cursor-pointer"
                >
                  收起
                </button>
              </div>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
