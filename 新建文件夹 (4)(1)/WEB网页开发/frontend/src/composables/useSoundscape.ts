import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

export interface StudyTrack {
  id: string;
  title: string;
  note: string;
  src: string;
  minutes: string;
}

/** 三个原创合成的学习场景，全部无歌词：暖钢琴、粉噪雨声、明亮晨间。 */
export const STUDY_TRACKS: StudyTrack[] = [
  {
    id: 'paper-rain',
    title: '纸窗微雨',
    note: '暖 pad · 柔和电钢 · 72 BPM',
    src: '/audio/study-ambient.mp3',
    minutes: '1:47',
  },
  {
    id: 'rain-noise',
    title: '雨窗静噪',
    note: '粉噪雨声 · 极低铺底 · 无旋律',
    src: '/audio/study-rain-noise.mp3',
    minutes: '1:36',
  },
  {
    id: 'morning-room',
    title: '晨间书房',
    note: '明亮大调 · 轻拨弦 · 80 BPM',
    src: '/audio/study-morning-room.mp3',
    minutes: '1:36',
  },
  {
    id: 'game-pulse',
    title: '破阵 · 闯关',
    note: '电子鼓点 · 明亮琶音 · 104 BPM',
    src: '/audio/study-game-pulse.mp3',
    minutes: '1:32',
  },
];

interface SoundPrefs {
  music: boolean;
  sfx: boolean;
  volume: number;
  track: number;
}

const STORAGE_KEY = 'dongjian.soundscape.v1';

function loadPrefs(): SoundPrefs {
  const fallback: SoundPrefs = { music: true, sfx: true, volume: 0.28, track: 0 };
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return fallback;
    const parsed = JSON.parse(raw) as Partial<SoundPrefs>;
    const volume = Number(parsed.volume);
    const track = Number(parsed.track);
    return {
      music: parsed.music !== false,
      sfx: parsed.sfx !== false,
      volume: Number.isFinite(volume) ? Math.min(0.7, Math.max(0, volume)) : fallback.volume,
      track: Number.isInteger(track) && track >= 0 && track < STUDY_TRACKS.length ? track : 0,
    };
  } catch {
    return fallback;
  }
}

const initial = loadPrefs();

const musicEnabled = ref(initial.music);
const sfxEnabled = ref(initial.sfx);
const musicVolume = ref(initial.volume);
const trackIndex = ref(initial.track);
const currentTrack = computed(() => STUDY_TRACKS[trackIndex.value] || STUDY_TRACKS[0]);
const musicPlaying = ref(false);
const ambientReady = ref(false);
const ambientFailed = ref(false);

let audio: HTMLAudioElement | null = null;
let audioContext: AudioContext | null = null;
let clickBuffer: AudioBuffer | null = null;
let fadeTimer: number | null = null;
let installed = false;
let musicStartedOnce = false;
let wantPlaying = false;

function persistPrefs() {
  try {
    window.localStorage.setItem(
      STORAGE_KEY,
      JSON.stringify({ music: musicEnabled.value, sfx: sfxEnabled.value, volume: musicVolume.value, track: trackIndex.value }),
    );
  } catch {
    /* 隐私模式：本次会话仍然有效 */
  }
}

function ensureAudio(): HTMLAudioElement | null {
  if (typeof window === 'undefined') return null;
  if (audio) return audio;
  audio = new Audio();
  audio.src = currentTrack.value?.src || STUDY_TRACKS[0].src;
  audio.loop = true;
  audio.preload = 'auto';
  audio.volume = 0;
  audio.setAttribute('aria-hidden', 'true');
  audio.style.display = 'none';
  audio.addEventListener('canplaythrough', () => {
    ambientReady.value = true;
  });
  audio.addEventListener('loadeddata', () => {
    ambientReady.value = true;
  });
  audio.addEventListener('error', () => {
    ambientFailed.value = true;
    musicPlaying.value = false;
  });
  audio.addEventListener('play', () => {
    musicPlaying.value = true;
  });
  audio.addEventListener('pause', () => {
    musicPlaying.value = false;
  });
  if (document.body) document.body.appendChild(audio);
  return audio;
}

function fadeTo(target: number, ms: number, done?: () => void) {
  const el = audio;
  if (fadeTimer !== null) {
    window.clearInterval(fadeTimer);
    fadeTimer = null;
  }
  if (!el) {
    done?.();
    return;
  }
  const clamped = Math.min(1, Math.max(0, target));
  if (ms <= 0) {
    el.volume = clamped;
    done?.();
    return;
  }
  const from = el.volume;
  const started = performance.now();
  fadeTimer = window.setInterval(() => {
    if (!audio) {
      if (fadeTimer !== null) window.clearInterval(fadeTimer);
      fadeTimer = null;
      return;
    }
    const p = Math.min(1, (performance.now() - started) / ms);
    audio.volume = Math.min(1, Math.max(0, from + (clamped - from) * p));
    if (p >= 1) {
      if (fadeTimer !== null) window.clearInterval(fadeTimer);
      fadeTimer = null;
      done?.();
    }
  }, 32);
}

async function playMusic() {
  if (!musicEnabled.value) return;
  const el = ensureAudio();
  if (!el) return;
  wantPlaying = true;
  try {
    if (el.paused) {
      el.volume = 0;
      await el.play();
      // 退出登录 / 关闭音乐可能发生在 play() 的异步等待期间；此时以最后一次意图为准。
      if (!wantPlaying || !musicEnabled.value) {
        el.pause();
        musicPlaying.value = false;
        return;
      }
      musicStartedOnce = true;
      fadeTo(musicVolume.value, 900);
    } else if (wantPlaying) {
      fadeTo(musicVolume.value, 300);
    }
  } catch {
    // 浏览器可能要求用户手势后才能播放；pointerdown/keydown 会再次尝试。
    wantPlaying = false;
    musicPlaying.value = false;
  }
}

function pauseMusic() {
  wantPlaying = false;
  if (!audio) {
    musicPlaying.value = false;
    return;
  }
  fadeTo(0, 320, () => {
    audio?.pause();
    musicPlaying.value = false;
  });
}

function toggleMusic() {
  // 按钮是“开/关 + 立即播放”的显式入口：未播放时点击先尝试播放，只有确实在播放时才关闭。
  if (musicEnabled.value && musicPlaying.value) {
    musicEnabled.value = false;
    pauseMusic();
  } else {
    musicEnabled.value = true;
    void playMusic();
  }
  persistPrefs();
}

interface SwitchTrackOptions {
  /** 是否立即播放；默认 true */
  start?: boolean;
  /** 是否同时把背景音乐开关打开；默认 true。场景自动切换时传 false，保留用户静音偏好。 */
  enable?: boolean;
}

async function switchTrack(index: number, options: SwitchTrackOptions = {}) {
  const next = ((index % STUDY_TRACKS.length) + STUDY_TRACKS.length) % STUDY_TRACKS.length;
  const start = options.start !== false;
  const enable = options.enable !== false;
  if (enable) musicEnabled.value = true;
  if (next === trackIndex.value) {
    if (start && musicEnabled.value) {
      persistPrefs();
      await playMusic();
    } else if (!start) {
      pauseMusic();
    }
    return;
  }
  trackIndex.value = next;
  persistPrefs();
  const el = ensureAudio();
  if (!el) return;
  if (fadeTimer !== null) {
    window.clearInterval(fadeTimer);
    fadeTimer = null;
  }
  el.pause();
  el.src = currentTrack.value?.src || STUDY_TRACKS[next].src;
  el.load();
  el.volume = 0;
  musicPlaying.value = false;
  if (!start || !musicEnabled.value) {
    wantPlaying = false;
    return;
  }
  wantPlaying = true;
  try {
    await el.play();
    if (!wantPlaying || !musicEnabled.value) {
      el.pause();
      musicPlaying.value = false;
      return;
    }
    musicStartedOnce = true;
    fadeTo(musicVolume.value, 650);
  } catch {
    wantPlaying = false;
    musicPlaying.value = false;
  }
}

/** 用户点选曲目：打开音乐并开始听。 */
async function selectTrack(index: number) {
  await switchTrack(index, { start: true, enable: true });
}

function nextTrack() {
  void selectTrack(trackIndex.value + 1);
}

function previousTrack() {
  void selectTrack(trackIndex.value - 1);
}

function toggleSfx() {
  sfxEnabled.value = !sfxEnabled.value;
  persistPrefs();
  if (sfxEnabled.value) playClick();
}

function setMusicVolume(value: number) {
  const v = Math.min(0.7, Math.max(0, Number(value) || 0));
  musicVolume.value = v;
  persistPrefs();
  if (audio && !audio.paused && musicEnabled.value) {
    // 用户主动拖动音量时立即生效；即使曲目切换的淡入还没结束，也以最后一次拖动的音量为准。
    if (fadeTimer !== null) {
      window.clearInterval(fadeTimer);
      fadeTimer = null;
    }
    audio.volume = v;
  }
}

function ensureContext(): AudioContext | null {
  if (typeof window === 'undefined' || !sfxEnabled.value) return null;
  const Ac = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
  if (!Ac) return null;
  if (!audioContext) {
    try {
      audioContext = new Ac();
    } catch {
      return null;
    }
  }
  if (audioContext.state === 'suspended') void audioContext.resume();
  return audioContext;
}

function tone(ctx: AudioContext, frequency: number, start: number, duration: number, peak: number, type: OscillatorType = 'sine') {
  const osc = ctx.createOscillator();
  const gain = ctx.createGain();
  osc.type = type;
  osc.frequency.setValueAtTime(frequency, start);
  gain.gain.setValueAtTime(0.0001, start);
  gain.gain.exponentialRampToValueAtTime(Math.max(0.0002, peak), start + 0.01);
  gain.gain.exponentialRampToValueAtTime(0.0001, start + duration);
  osc.connect(gain).connect(ctx.destination);
  osc.start(start);
  osc.stop(start + duration + 0.04);
}

function ensureClickBuffer(ctx: AudioContext): AudioBuffer {
  if (clickBuffer) return clickBuffer;
  const length = Math.floor(ctx.sampleRate * 0.06);
  const buffer = ctx.createBuffer(1, length, ctx.sampleRate);
  const data = buffer.getChannelData(0);
  let smooth = 0;
  for (let i = 0; i < length; i += 1) {
    const white = Math.random() * 2 - 1;
    smooth = smooth * 0.46 + white * 0.54;
    data[i] = smooth * Math.exp(-i / (length * 0.24));
  }
  clickBuffer = buffer;
  return buffer;
}

/** 柔软的纸木轻触：极短带通噪声 + 低频体感，替代电子“哔”声。 */
function playClick(target?: HTMLElement | null) {
  if (!sfxEnabled.value) return;
  const ctx = ensureContext();
  if (!ctx) return;
  const now = ctx.currentTime + 0.004;
  const isProbe = !!target?.classList.contains('probe-opt');
  const isNav = !!target?.classList.contains('nav-item');
  const isTrack = !!target?.classList.contains('track-option') || !!target?.classList.contains('music-play');
  const center = isProbe ? 1650 : isNav ? 920 : 1250;
  const noise = ctx.createBufferSource();
  noise.buffer = ensureClickBuffer(ctx);
  const bp = ctx.createBiquadFilter();
  bp.type = 'bandpass';
  bp.frequency.setValueAtTime(center, now);
  bp.Q.value = 0.75;
  const gain = ctx.createGain();
  gain.gain.setValueAtTime(0.0001, now);
  gain.gain.exponentialRampToValueAtTime(isTrack ? 0.052 : 0.075, now + 0.004);
  gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.068);
  noise.connect(bp).connect(gain).connect(ctx.destination);
  noise.start(now);
  noise.stop(now + 0.08);
  // 一点点木质共鸣感
  tone(ctx, isNav ? 150 : 188, now, 0.052, 0.032, 'sine');
}

/** 答对 / 证据入账：两声很轻的玻璃风铃，替代原先的电子三连音。 */
function playSuccess() {
  if (!sfxEnabled.value) return;
  const ctx = ensureContext();
  if (!ctx) return;
  const now = ctx.currentTime + 0.012;
  tone(ctx, 987.77, now, 0.85, 0.027, 'sine');
  tone(ctx, 1318.51, now + 0.085, 0.8, 0.022, 'sine');
  tone(ctx, 1975.53, now + 0.085, 0.5, 0.009, 'sine');
}

/** 闯关答对：更明亮的四连上行琶音 + 高音闪光；连击越高音高越亮。 */
function playGameCorrect(combo = 1) {
  if (!sfxEnabled.value) return;
  const ctx = ensureContext();
  if (!ctx) return;
  const now = ctx.currentTime + 0.015;
  const shift = 2 ** (Math.min(5, Math.max(0, combo - 1)) * 2 / 12);
  const base = 523.25 * shift;
  [1, 1.25, 1.5, 2].forEach((ratio, i) => {
    tone(ctx, base * ratio, now + i * 0.065, 0.42, 0.06 - i * 0.008, i % 2 ? 'triangle' : 'sine');
  });
  tone(ctx, base * 3, now + 0.25, 0.45, 0.018, 'sine');
  tone(ctx, base * 1.5, now + 0.28, 0.6, 0.026, 'sine');
  if (combo >= 3) tone(ctx, base * 4, now + 0.34, 0.42, 0.012, 'sine');
}

/** 闯关答错：短促、温和的下行两音，不用刺耳蜂鸣。 */
function playGameWrong() {
  if (!sfxEnabled.value) return;
  const ctx = ensureContext();
  if (!ctx) return;
  const now = ctx.currentTime + 0.015;
  tone(ctx, 233.08, now, 0.22, 0.038, 'triangle');
  tone(ctx, 174.61, now + 0.13, 0.32, 0.034, 'triangle');
}

/** 闯关成功：上行五音小号角 + 收尾和弦。 */
function playGameWin() {
  if (!sfxEnabled.value) return;
  const ctx = ensureContext();
  if (!ctx) return;
  const now = ctx.currentTime + 0.03;
  const melody = [523.25, 659.25, 783.99, 1046.5, 1318.51];
  melody.forEach((f, i) => {
    tone(ctx, f, now + i * 0.11, 0.75, 0.058 - i * 0.006, i % 2 ? 'triangle' : 'sine');
  });
  [523.25, 659.25, 783.99, 1046.5].forEach((f) => tone(ctx, f, now + 0.58, 1.05, 0.026, 'sine'));
}

/** 闯关失败：三音回落，不带惩罚感。 */
function playGameFail() {
  if (!sfxEnabled.value) return;
  const ctx = ensureContext();
  if (!ctx) return;
  const now = ctx.currentTime + 0.02;
  [392, 329.63, 261.63].forEach((f, i) => tone(ctx, f, now + i * 0.15, 0.42, 0.036, 'triangle'));
}

function interactiveTarget(target: EventTarget | null): HTMLElement | null {
  if (!(target instanceof Element)) return null;
  return target.closest(
    'button, a, .btn, .nav-item, .chip, .sample-chip, .q-opt, .probe-opt, .map-node, .tutor-fab, .file-btn, .audio-toggle',
  ) as HTMLElement | null;
}

function isDisabled(el: HTMLElement): boolean {
  return el.matches(':disabled') || el.getAttribute('aria-disabled') === 'true' || !!el.closest('[aria-disabled="true"]');
}

function createRipple(x: number, y: number) {
  if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;
  const el = document.createElement('span');
  el.className = 'pointer-ripple';
  el.style.left = `${x}px`;
  el.style.top = `${y}px`;
  document.body.appendChild(el);
  window.setTimeout(() => el.remove(), 560);
}

function onPointerDown(event: PointerEvent) {
  const target = interactiveTarget(event.target);
  const isAudioToggle = !!target?.closest('[data-audio-toggle]');
  if (!isAudioToggle && musicEnabled.value && !musicPlaying.value) void playMusic();
  if (target && !isDisabled(target)) createRipple(event.clientX, event.clientY);
}

function onKeyDown(event: KeyboardEvent) {
  if (event.key === 'Enter' || event.key === ' ') {
    const target = event.target instanceof Element ? event.target.closest('[data-audio-toggle]') : null;
    if (!target && musicEnabled.value && !musicPlaying.value) void playMusic();
  }
}

function onClick(event: MouseEvent) {
  const target = interactiveTarget(event.target);
  if (!target || isDisabled(target)) return;
  playClick(target);
}

function onVisibilityChange() {
  if (document.visibilityState === 'visible' && musicEnabled.value && !musicPlaying.value) {
    void playMusic();
  }
}

export function useSoundscape() {
  onMounted(() => {
    if (installed) return;
    installed = true;
    document.addEventListener('pointerdown', onPointerDown, { capture: true, passive: true });
    document.addEventListener('keydown', onKeyDown, { capture: true, passive: true });
    document.addEventListener('click', onClick, { capture: true });
    document.addEventListener('visibilitychange', onVisibilityChange);
    if (musicEnabled.value) {
      // 如果浏览器允许（自动播放策略宽松 / 用户已授权），立即开始；
      // 否则在第一次 pointerdown/keydown 时再试。
      void playMusic();
    }
  });

  onBeforeUnmount(() => {
    document.removeEventListener('pointerdown', onPointerDown, { capture: true } as EventListenerOptions);
    document.removeEventListener('keydown', onKeyDown, { capture: true } as EventListenerOptions);
    document.removeEventListener('click', onClick, { capture: true } as EventListenerOptions);
    document.removeEventListener('visibilitychange', onVisibilityChange);
    if (fadeTimer !== null) window.clearInterval(fadeTimer);
    audio?.pause();
    void audioContext?.close();
    audioContext = null;
    clickBuffer = null;
    audio = null;
    installed = false;
  });

  return {
    tracks: STUDY_TRACKS,
    trackIndex,
    currentTrack,
    selectTrack,
    switchTrack,
    nextTrack,
    previousTrack,
    musicEnabled,
    sfxEnabled,
    musicVolume,
    musicPlaying,
    ambientReady,
    ambientFailed,
    toggleMusic,
    toggleSfx,
    setMusicVolume,
    playMusic,
    pauseMusic,
    playClick,
    playSuccess,
    playGameCorrect,
    playGameWrong,
    playGameWin,
    playGameFail,
    musicStartedOnce,
  };
}
