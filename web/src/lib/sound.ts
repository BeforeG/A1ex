/**
 * Tactile Web Audio synthesizer — gentle wooden kalimba/marimba chimes
 * with zero external audio assets and graceful autoplay handling.
 */
class SoundEngine {
  private ctx: AudioContext | null = null;
  private enabled = true;

  constructor() {
    try {
      const saved = localStorage.getItem('a1ex.soundEnabled');
      if (saved !== null) this.enabled = saved === 'true';
    } catch {
      // ignore
    }
  }

  isEnabled(): boolean {
    return this.enabled;
  }

  setEnabled(next: boolean): void {
    this.enabled = next;
    try {
      localStorage.setItem('a1ex.soundEnabled', String(next));
    } catch {
      // ignore
    }
  }

  private ensureContext(): AudioContext | null {
    if (!this.enabled || typeof window === 'undefined') return null;
    if (!this.ctx) {
      const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (!AudioCtx) return null;
      this.ctx = new AudioCtx();
    }
    if (this.ctx.state === 'suspended') {
      void this.ctx.resume();
    }
    return this.ctx;
  }

  private playTone(
    freq: number,
    delay: number,
    duration: number,
    peakGain = 0.055,
    type: OscillatorType = 'sine',
  ): void {
    const ctx = this.ensureContext();
    if (!ctx) return;
    const now = ctx.currentTime + delay;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = type;
    osc.frequency.setValueAtTime(freq, now);
    gain.gain.setValueAtTime(0.0001, now);
    gain.gain.exponentialRampToValueAtTime(peakGain, now + 0.014);
    gain.gain.exponentialRampToValueAtTime(0.0001, now + duration);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(now);
    osc.stop(now + duration + 0.02);
  }

  playSoftTick(): void {
    this.playTone(528, 0, 0.085, 0.024);
  }

  playApprovalChime(): void {
    this.playTone(440, 0, 0.22, 0.045);
    this.playTone(554.37, 0.11, 0.28, 0.04);
  }

  playBriefingChime(): void {
    this.playTone(392, 0, 0.25, 0.04);
    this.playTone(493.88, 0.12, 0.28, 0.04);
    this.playTone(587.33, 0.24, 0.38, 0.035);
  }

  playAlarmChime(): void {
    this.playTone(523.25, 0, 0.26, 0.055);
    this.playTone(659.25, 0.14, 0.28, 0.055);
    this.playTone(783.99, 0.28, 0.42, 0.05);
  }

  playStampChime(): void {
    // Tactile warm wooden seal stamp chord
    this.playTone(261.63, 0, 0.26, 0.045, 'triangle');
    this.playTone(392.0, 0.06, 0.32, 0.038, 'sine');
    this.playTone(523.25, 0.13, 0.42, 0.032, 'sine');
  }

  playPurrChime(): void {
    // Playful ascending kalimba notes for the Kyoto Ceramic Cat Easter egg
    this.playTone(587.33, 0, 0.14, 0.036);
    this.playTone(739.99, 0.09, 0.16, 0.038);
    this.playTone(880.0, 0.18, 0.28, 0.034);
  }
}

export const soundEngine = new SoundEngine();
