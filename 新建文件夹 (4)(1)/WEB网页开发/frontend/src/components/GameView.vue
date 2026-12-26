<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { NODE_MAP, labelOf } from '@/lib/knowledge';
import type { StudentState } from '@/lib/student';
import {
  applyChallengeResult,
  buildChallengeQuestions,
  loadChallengeRecord,
  saveChallengeRecord,
  todayKey,
  weakNodeIds,
  type ChallengeAnswer,
  type ChallengeQuestion,
  type ChallengeRecord,
} from '@/lib/challenge';

const props = defineProps<{
  student: StudentState;
  musicPlaying: boolean;
  musicEnabled: boolean;
  sfxEnabled: boolean;
}>();

const emit = defineEmits<{
  (e: 'answer', payload: { nodeId: string; correct: boolean; errorType: string; recordEvidence: boolean }): void;
  (e: 'correct', combo: number): void;
  (e: 'wrong'): void;
  (e: 'finish', cleared: boolean): void;
  (e: 'toggle-music'): void;
  (e: 'toggle-sfx'): void;
  (e: 'exit'): void;
  (e: 'open-map', nodeId: string): void;
  (e: 'go-ledger'): void;
}>();

const MAX_HEARTS = 3;
const phase = ref<'intro' | 'playing' | 'result'>('intro');
const questions = ref<ChallengeQuestion[]>([]);
const index = ref(0);
const answers = ref<ChallengeAnswer[]>([]);
const hearts = ref(MAX_HEARTS);
const combo = ref(0);
const maxCombo = ref(0);
const baseScore = ref(0);
const comboBonus = ref(0);
const hintPenalty = ref(0);
const hintVisible = ref(false);
const startedAt = ref(0);
const elapsedSeconds = ref(0);
const finalScore = ref(0);
const heartBonus = ref(0);
const cleared = ref(false);
const stars = ref(0);
const resultSaved = ref(false);
const record = ref<ChallengeRecord>(loadChallengeRecord());

const celebrate = ref(false);
const celebrateKey = ref(0);
const celebratePoints = ref(0);
const celebrateCombo = ref(0);
let celebrateTimer: number | null = null;

const ROUTE = [
  { no: '01', label: '基础关', points: '10 分', kind: 'basic' },
  { no: '02', label: '基础关', points: '10 分', kind: 'basic' },
  { no: '03', label: '基础关', points: '10 分', kind: 'basic' },
  { no: '04', label: '进阶关', points: '15 分', kind: 'advanced' },
  { no: '05', label: 'BOSS 关', points: '20 分', kind: 'boss' },
];

const todayBest = computed(() => (record.value.todayDate === todayKey() ? record.value.todayBest : 0));
const weakCount = computed(() => weakNodeIds(props.student).length);
const currentQuestion = computed<ChallengeQuestion | null>(() => questions.value[index.value] || null);
const currentAnswer = computed<ChallengeAnswer | null>(() => answers.value[index.value] || null);
const answered = computed(() => !!currentAnswer.value);
const picked = computed(() => currentAnswer.value?.picked || null);
const lastCorrect = computed(() => !!currentAnswer.value?.correct);
const lastHintUsed = computed(() => !!currentAnswer.value?.hintUsed);
const lastPoints = computed(() => currentAnswer.value?.pointsAwarded ?? 0);
const liveScore = computed(() => baseScore.value + comboBonus.value - hintPenalty.value);
const correctCount = computed(() => answers.value.filter((item) => item.correct).length);
const wrongAnswers = computed(() => answers.value.filter((item) => !item.correct));
const hintText = computed(
  () => currentQuestion.value?.steps?.[0] || '先回到定义或定理的条件，再逐项排除和条件矛盾的选项。',
);
const lastWhy = computed(() => {
  const q = currentQuestion.value;
  const my = picked.value;
  if (!q || !my || my === q.answer) return '';
  return q.why?.[my] || '';
});
const nextLabel = computed(() => {
  if (!currentQuestion.value) return '查看战报';
  if (hearts.value <= 0 || index.value >= questions.value.length - 1) return '查看战报';
  return '下一关';
});
const elapsedText = computed(() => formatSeconds(elapsedSeconds.value));
const progressPct = computed(() => {
  if (!questions.value.length) return 0;
  return Math.round(((index.value + (answered.value ? 1 : 0)) / questions.value.length) * 100);
});
const musicChipLabel = computed(() => {
  if (props.musicPlaying) return '破阵 · 闯关';
  return props.musicEnabled ? '点我播放' : '音乐已关';
});

function formatSeconds(total: number): string {
  const safe = Math.max(0, Math.floor(total));
  const minutes = Math.floor(safe / 60);
  const seconds = safe % 60;
  return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
}

function questionById(id: string): ChallengeQuestion | undefined {
  return questions.value.find((q) => q.id === id);
}

/* ───────── 通关 / 答对彩带 ───────── */
interface ConfettiPiece {
  x: number;
  y: number;
  vx: number;
  vy: number;
  rot: number;
  vr: number;
  size: number;
  color: string;
  life: number;
  decay: number;
  gravity: number;
  shape: number;
}

const confettiCanvas = ref<HTMLCanvasElement | null>(null);
let confettiCtx: CanvasRenderingContext2D | null = null;
let confettiPieces: ConfettiPiece[] = [];
let confettiRaf = 0;
let rainUntil = 0;
let viewW = 0;
let viewH = 0;
const CONFETTI_COLORS = ['#ffd166', '#ff6b6b', '#4ecdc4', '#a78bfa', '#fff1c1', '#ff9f1c', '#7ae582'];

function resizeCanvas() {
  const canvas = confettiCanvas.value;
  if (!canvas) return;
  const dpr = Math.min(2, window.devicePixelRatio || 1);
  viewW = window.innerWidth;
  viewH = window.innerHeight;
  canvas.width = Math.max(1, Math.floor(viewW * dpr));
  canvas.height = Math.max(1, Math.floor(viewH * dpr));
  confettiCtx = canvas.getContext('2d');
  confettiCtx?.setTransform(dpr, 0, 0, dpr, 0, 0);
}

function makePiece(x: number, y: number, burst: boolean): ConfettiPiece {
  const angle = -Math.PI / 2 + (Math.random() - 0.5) * Math.PI * (burst ? 1.45 : 0.6);
  const speed = burst ? 5 + Math.random() * 10 : 2 + Math.random() * 4;
  return {
    x,
    y,
    vx: Math.cos(angle) * speed + (burst ? 0 : (Math.random() - 0.5) * 1.5),
    vy: burst ? Math.sin(angle) * speed : 1 + Math.random() * 2.5,
    rot: Math.random() * Math.PI * 2,
    vr: (Math.random() - 0.5) * 0.32,
    size: burst ? 6 + Math.random() * 7 : 5 + Math.random() * 6,
    color: CONFETTI_COLORS[Math.floor(Math.random() * CONFETTI_COLORS.length)],
    life: 1,
    decay: burst ? 0.007 + Math.random() * 0.006 : 0.0026 + Math.random() * 0.002,
    gravity: burst ? 0.2 : 0.055,
    shape: Math.floor(Math.random() * 3),
  };
}

function spawnBurst(count: number) {
  for (let i = 0; i < count; i += 1) {
    confettiPieces.push(makePiece(viewW * 0.5 + (Math.random() - 0.5) * 80, viewH * 0.4, true));
  }
}

function spawnRainPiece() {
  confettiPieces.push(makePiece(Math.random() * viewW, -10, false));
}

function drawPiece(ctx: CanvasRenderingContext2D, p: ConfettiPiece) {
  ctx.save();
  ctx.translate(p.x, p.y);
  ctx.rotate(p.rot);
  ctx.globalAlpha = Math.min(1, p.life);
  ctx.fillStyle = p.color;
  if (p.shape === 0) {
    ctx.fillRect(-p.size / 2, -p.size / 3, p.size, p.size * 0.66);
  } else if (p.shape === 1) {
    ctx.beginPath();
    ctx.arc(0, 0, p.size / 2, 0, Math.PI * 2);
    ctx.fill();
  } else {
    ctx.beginPath();
    ctx.moveTo(0, -p.size / 2);
    ctx.lineTo(p.size / 2, p.size / 2);
    ctx.lineTo(-p.size / 2, p.size / 2);
    ctx.closePath();
    ctx.fill();
  }
  ctx.restore();
}

function confettiLoop(now: number) {
  const ctx = confettiCtx;
  if (!ctx) {
    confettiRaf = 0;
    return;
  }
  ctx.clearRect(0, 0, viewW, viewH);
  if (now < rainUntil) {
    for (let i = 0; i < 6; i += 1) spawnRainPiece();
  }
  for (const p of confettiPieces) {
    p.vy += p.gravity;
    p.vx *= 0.992;
    p.x += p.vx;
    p.y += p.vy;
    p.rot += p.vr;
    p.life -= p.decay;
  }
  confettiPieces = confettiPieces.filter((p) => p.life > 0 && p.y < viewH + 40);
  for (const p of confettiPieces) drawPiece(ctx, p);
  if (confettiPieces.length > 0 || now < rainUntil) {
    confettiRaf = requestAnimationFrame(confettiLoop);
  } else {
    confettiRaf = 0;
    ctx.clearRect(0, 0, viewW, viewH);
  }
}

function ensureConfettiLoop() {
  if (!confettiCanvas.value) return;
  if (!viewW || !viewH) resizeCanvas();
  if (!confettiRaf) confettiRaf = requestAnimationFrame(confettiLoop);
}

function burstConfetti(count = 100) {
  if (!confettiCanvas.value) return;
  if (!viewW || !viewH) resizeCanvas();
  spawnBurst(count);
  ensureConfettiLoop();
}

function startConfettiRain(ms = 2800, burst = 70) {
  if (!confettiCanvas.value) return;
  if (!viewW || !viewH) resizeCanvas();
  if (burst > 0) spawnBurst(burst);
  rainUntil = performance.now() + ms;
  for (let i = 0; i < 35; i += 1) spawnRainPiece();
  ensureConfettiLoop();
}

function stopConfetti() {
  rainUntil = 0;
  confettiPieces = [];
  if (confettiRaf) cancelAnimationFrame(confettiRaf);
  confettiRaf = 0;
  if (confettiCtx) confettiCtx.clearRect(0, 0, viewW, viewH);
}

function clearCelebrate() {
  celebrate.value = false;
  if (celebrateTimer !== null) {
    window.clearTimeout(celebrateTimer);
    celebrateTimer = null;
  }
}

function triggerCelebrate(points: number, streak: number) {
  celebratePoints.value = points;
  celebrateCombo.value = streak;
  celebrateKey.value += 1;
  celebrate.value = true;
  if (celebrateTimer !== null) window.clearTimeout(celebrateTimer);
  celebrateTimer = window.setTimeout(() => {
    celebrate.value = false;
    celebrateTimer = null;
  }, 1500);
  burstConfetti(streak >= 3 ? 140 : 100);
}

/* ───────── 游戏流程 ───────── */
function startGame() {
  stopConfetti();
  clearCelebrate();
  record.value = loadChallengeRecord();
  questions.value = buildChallengeQuestions(props.student);
  index.value = 0;
  answers.value = [];
  hearts.value = MAX_HEARTS;
  combo.value = 0;
  maxCombo.value = 0;
  baseScore.value = 0;
  comboBonus.value = 0;
  hintPenalty.value = 0;
  hintVisible.value = false;
  startedAt.value = Date.now();
  elapsedSeconds.value = 0;
  finalScore.value = 0;
  heartBonus.value = 0;
  cleared.value = false;
  stars.value = 0;
  resultSaved.value = false;
  phase.value = 'playing';
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

function showHint() {
  if (answered.value || hintVisible.value) return;
  hintVisible.value = true;
}

function optionClass(k: string): string {
  const answer = currentAnswer.value;
  if (!answer) return '';
  if (k === currentQuestion.value?.answer) return 'ok';
  if (k === answer.picked) return 'bad';
  return 'dim';
}

function answer(k: string) {
  if (phase.value !== 'playing' || !currentQuestion.value || currentAnswer.value) return;
  const q = currentQuestion.value;
  const correct = k === q.answer;
  const hintUsed = hintVisible.value;
  let comboAdd = 0;
  let earned = 0;

  if (correct) {
    baseScore.value += q.points;
    if (hintUsed) {
      combo.value = 0;
      hintPenalty.value += 4;
      earned = Math.max(0, q.points - 4);
    } else {
      combo.value += 1;
      maxCombo.value = Math.max(maxCombo.value, combo.value);
      comboAdd = Math.min((combo.value - 1) * 2, 10);
      comboBonus.value += comboAdd;
      earned = q.points + comboAdd;
    }
  } else {
    hearts.value = Math.max(0, hearts.value - 1);
    combo.value = 0;
  }

  const item: ChallengeAnswer = {
    questionId: q.id,
    nodeId: q.nodeId,
    picked: k,
    correct,
    hintUsed,
    pointsAwarded: earned,
    comboAfter: combo.value,
  };
  answers.value = [...answers.value, item];
  emit('answer', {
    nodeId: q.nodeId,
    correct,
    errorType: q.errorType,
    recordEvidence: correct ? !hintUsed : true,
  });
  if (correct) {
    triggerCelebrate(earned, combo.value);
    emit('correct', combo.value);
  } else {
    emit('wrong');
  }
}

function nextQuestion() {
  if (!currentQuestion.value) return;
  clearCelebrate();
  if (hearts.value <= 0 || index.value >= questions.value.length - 1) {
    finishGame();
    return;
  }
  index.value += 1;
  hintVisible.value = false;
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

function finishGame() {
  if (phase.value === 'result') return;
  clearCelebrate();
  elapsedSeconds.value = Math.max(0, Math.round((Date.now() - startedAt.value) / 1000));
  cleared.value = answers.value.length === questions.value.length && hearts.value > 0;
  heartBonus.value = cleared.value ? hearts.value * 5 : 0;
  finalScore.value = baseScore.value + comboBonus.value - hintPenalty.value + heartBonus.value;
  stars.value = cleared.value ? (finalScore.value >= 90 ? 3 : finalScore.value >= 70 ? 2 : 1) : 0;
  if (!resultSaved.value) {
    record.value = applyChallengeResult(record.value, {
      cleared: cleared.value,
      score: finalScore.value,
      stars: stars.value,
    });
    saveChallengeRecord(record.value);
    resultSaved.value = true;
  }
  phase.value = 'result';
  emit('finish', cleared.value);
  window.scrollTo({ top: 0, behavior: 'smooth' });
  if (cleared.value) {
    void nextTick(() => {
      startConfettiRain(3000, 95);
    });
  }
}

function backToIntro() {
  stopConfetti();
  clearCelebrate();
  record.value = loadChallengeRecord();
  phase.value = 'intro';
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

onMounted(() => {
  resizeCanvas();
  window.addEventListener('resize', resizeCanvas);
});

onBeforeUnmount(() => {
  stopConfetti();
  clearCelebrate();
  window.removeEventListener('resize', resizeCanvas);
});
</script>

<template>
  <div class="game-world" :class="`is-${phase}`">
    <canvas ref="confettiCanvas" class="game-confetti" aria-hidden="true" />

    <div class="game-glow game-glow--one" aria-hidden="true" />
    <div class="game-glow game-glow--two" aria-hidden="true" />
    <div class="game-glow game-glow--three" aria-hidden="true" />
    <div class="game-stars" aria-hidden="true" />

    <header class="game-topbar">
      <div class="game-brand">
        <span class="game-brand__mark">见</span>
        <div>
          <b>知识闯关岛</b>
          <small>DONGJIAN QUEST</small>
        </div>
      </div>
      <div class="game-topbar__actions">
        <button
          class="game-pill game-pill--music"
          :class="{ playing: musicPlaying, on: musicEnabled }"
          type="button"
          :title="musicPlaying ? '暂停 / 继续闯关音乐' : '点击播放闯关音乐'"
          @click="emit('toggle-music')"
        >
          <span class="game-eq" aria-hidden="true"><i /><i /><i /><i /><i /></span>
          <span>{{ musicChipLabel }}</span>
        </button>
        <button
          class="game-pill"
          :class="{ on: sfxEnabled }"
          type="button"
          :aria-pressed="sfxEnabled"
          :title="sfxEnabled ? '关闭音效' : '开启音效'"
          @click="emit('toggle-sfx')"
        >
          <span aria-hidden="true">♪</span><span>{{ sfxEnabled ? '音效开' : '音效关' }}</span>
        </button>
        <button class="game-pill game-pill--exit" type="button" @click="emit('exit')">离开闯关</button>
      </div>
    </header>

    <!-- 首页 / 关卡地图 -->
    <section v-if="phase === 'intro'" class="game-intro">
      <div class="game-hero">
        <div class="game-hero__eyebrow"><span class="game-live-dot" aria-hidden="true" /> DAILY QUEST · 每日闯关</div>
        <div class="game-hero__headline">
          <div class="game-mascot" aria-hidden="true">
            <span class="game-mascot__halo" />
            <svg viewBox="0 0 140 140">
              <defs>
                <linearGradient id="mascotSeal" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0" stop-color="#ff8a5b" />
                  <stop offset="1" stop-color="#d9382c" />
                </linearGradient>
                <linearGradient id="mascotCrown" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0" stop-color="#ffe58a" />
                  <stop offset="1" stop-color="#f3ad3b" />
                </linearGradient>
              </defs>
              <ellipse cx="70" cy="128" rx="40" ry="6" fill="rgba(0,0,0,.28)" />
              <path d="M44 30 L42 10 L58 20 L70 4 L82 20 L98 10 L96 30 Z" fill="url(#mascotCrown)" stroke="#ffe9a8" stroke-width="2" stroke-linejoin="round" />
              <rect x="28" y="28" width="84" height="86" rx="24" fill="url(#mascotSeal)" stroke="#ffd166" stroke-width="4" />
              <rect x="37" y="37" width="66" height="68" rx="17" fill="none" stroke="rgba(255,244,222,.38)" stroke-width="1.5" stroke-dasharray="3 4" />
              <text x="70" y="93" text-anchor="middle" font-family="Georgia, 'Noto Serif SC', serif" font-size="52" font-weight="900" fill="#fff4de">见</text>
              <circle cx="19" cy="94" r="9" fill="#ffd166" stroke="#fff2c2" stroke-width="2" />
              <circle cx="121" cy="94" r="9" fill="#ffd166" stroke="#fff2c2" stroke-width="2" />
            </svg>
            <span class="game-mascot__spark game-mascot__spark--a">✦</span>
            <span class="game-mascot__spark game-mascot__spark--b">✧</span>
            <span class="game-mascot__spark game-mascot__spark--c">✦</span>
          </div>
          <div>
            <h1 class="game-hero__title">闯进<br /><em>知识岛</em></h1>
            <p class="game-hero__sub">三颗心，五道关。把错题闯成星星，把连击打成传说。</p>
          </div>
        </div>

        <div class="game-records">
          <div class="game-record game-record--main">
            <span>今日最佳</span>
            <strong>{{ todayBest || '—' }}</strong>
            <small>分</small>
          </div>
          <div class="game-record">
            <span>历史最高</span>
            <b>{{ record.bestScore || '—' }}</b>
          </div>
          <div class="game-record">
            <span>最高星级</span>
            <b>{{ record.bestStars || '—' }}<small v-if="record.bestStars"> / 3</small></b>
          </div>
          <div class="game-record">
            <span>连续闯关</span>
            <b>{{ record.streakDays }}<small> 天</small></b>
          </div>
        </div>

        <button class="game-cta" type="button" @click="startGame">
          <span class="game-cta__glow" aria-hidden="true" />
          <span class="game-cta__main">开始闯关 <small>5 关 · 3 颗心</small></span>
          <span class="game-cta__arrow" aria-hidden="true">→</span>
        </button>
        <div class="game-rule-chips">
          <span>♥ 三颗心</span>
          <span>∞ 默认不限时</span>
          <span>★ 首次无提示答对记证据</span>
          <span>⚡ 提示 -4 分</span>
        </div>
      </div>

      <div class="game-map-panel">
        <div class="game-panel-head">
          <span>闯关地图</span>
          <small>QUEST MAP · 5 STAGES</small>
        </div>
        <div class="game-map" aria-label="五关地图">
          <svg class="game-map__line" viewBox="0 0 600 210" preserveAspectRatio="none" aria-hidden="true">
            <path d="M48 150 C120 45 185 30 252 108 S 365 186 420 94 S 505 24 560 128" />
          </svg>
          <div v-for="(step, i) in ROUTE" :key="step.no" class="game-map__node" :class="[`is-${step.kind}`, `is-n${i + 1}`]">
            <div class="game-map__bubble">
              <span>{{ step.no }}</span>
              <i v-if="step.kind === 'boss'" aria-hidden="true">♛</i>
            </div>
            <b>{{ step.label }}</b>
            <small>{{ step.points }}</small>
          </div>
        </div>
        <div class="game-map__foot">
          <span>优先出题：{{ weakCount ? `${weakCount} 个待还债 / 薄弱节点` : '全图谱均衡抽题' }}</span>
          <span>首次无提示答对照常写入 2/2 证据</span>
        </div>
      </div>
    </section>

    <!-- 游戏中 -->
    <section v-else-if="phase === 'playing' && currentQuestion" class="game-play">
      <div class="game-hud">
        <div class="game-hearts" :aria-label="`剩余生命 ${hearts} / 3`">
          <span v-for="n in MAX_HEARTS" :key="n" class="game-gem" :class="{ lost: n > hearts }" aria-hidden="true">♥</span>
          <small>{{ hearts }} / 3</small>
        </div>
        <div class="game-stage-meter">
          <div class="game-stage-meter__labels">
            <span>STAGE {{ index + 1 }} / {{ questions.length }}</span>
            <strong>{{ currentQuestion.stageLabel }}</strong>
            <span>{{ currentQuestion.points }} 分</span>
          </div>
          <div class="game-stage-meter__track"><i :style="{ width: `${progressPct}%` }" /></div>
        </div>
        <div class="game-score-box">
          <span v-if="combo >= 2" class="game-combo">⚡ 连击 ×{{ combo }}</span>
          <div><span>得分</span><strong>{{ liveScore }}</strong></div>
        </div>
      </div>

      <article class="game-card">
        <div class="game-card__meta">
          <span class="game-stage-chip" :class="`is-${currentQuestion.stage}`">{{ currentQuestion.stageLabel }}</span>
          <span class="game-node-chip">{{ NODE_MAP[currentQuestion.nodeId]?.code }} {{ labelOf(currentQuestion.nodeId) }}</span>
          <span class="game-error-chip">{{ currentQuestion.errorType }}</span>
          <span class="game-points-chip">+{{ currentQuestion.points }} 分</span>
        </div>

        <p class="game-stem">{{ currentQuestion.stem }}</p>

        <div class="game-options" role="group" aria-label="选择答案">
          <button
            v-for="o in currentQuestion.options"
            :key="o.k"
            type="button"
            class="game-option"
            :class="optionClass(o.k)"
            :disabled="answered"
            @click="answer(o.k)"
          >
            <span class="game-option__key">{{ o.k }}</span>
            <span class="game-option__text">{{ o.t }}</span>
            <span v-if="answered && o.k === currentQuestion.answer" class="game-option__mark">✓</span>
            <span v-else-if="answered && o.k === picked" class="game-option__mark bad">×</span>
          </button>
        </div>

        <div v-if="!answered" class="game-tools">
          <button class="game-hint-btn" type="button" :disabled="hintVisible" @click="showHint">
            {{ hintVisible ? '提示已展开' : '⚡ 给一点提示（-4 分 · 不计证据）' }}
          </button>
          <span class="game-tools__note">选对会放礼花；慢慢想，不赶时间。</span>
        </div>
        <div v-if="hintVisible && !answered" class="game-hintbox">
          <b>一点提示</b><span>{{ hintText }}</span>
        </div>
      </article>

      <section v-if="answered" class="game-explainer" :class="lastCorrect ? 'is-ok' : 'is-bad'" aria-live="polite">
        <div class="game-explainer__head">
          <div>
            <span class="game-explainer__eyebrow">{{ lastCorrect ? 'CORRECT · 答对' : 'KEEP GOING · 再来' }}</span>
            <b v-if="lastCorrect">
              {{ lastHintUsed ? '答对了，但用了提示：本题不计入证据' : '答对了：本题记 1 条证据' }}
            </b>
            <b v-else>答错了：扣 1 颗心，已记入错题本</b>
          </div>
          <span v-if="lastCorrect" class="game-gain">+{{ lastPoints }} 分</span>
          <span v-else class="game-lost-life">-1 ♥</span>
        </div>
        <p v-if="!lastCorrect" class="game-answer-line">
          <template v-if="lastWhy">你选 {{ picked }}：{{ lastWhy }}<br /></template>
          正确答案是 <b>{{ currentQuestion.answer }}</b>。
        </p>
        <ol v-if="currentQuestion.steps?.length" class="game-steps">
          <li v-for="(step, i) in currentQuestion.steps" :key="i">{{ step }}</li>
        </ol>
        <div class="game-next-row">
          <button class="game-next-btn" type="button" @click="nextQuestion">
            {{ nextLabel }} <span aria-hidden="true">→</span>
          </button>
          <span class="game-next-note">
            {{ hearts > 0 ? `还有 ${hearts} 颗心` : '心已用完，去看看这局留下的星星' }}
          </span>
        </div>
      </section>
    </section>

    <!-- 结算 -->
    <section v-else class="game-result" :class="{ 'is-failed': !cleared }">
      <div class="game-result__hero">
        <div class="game-result__seal" :class="{ 'is-failed': !cleared }" aria-hidden="true">{{ cleared ? '过' : '再' }}</div>
        <div class="game-result__eyebrow">{{ cleared ? 'QUEST CLEARED · 通关' : 'TRY AGAIN · 再战' }}</div>
        <h2>{{ cleared ? '闯关成功！' : '就差一点点' }}</h2>
        <p>
          {{ cleared
            ? (stars === 3 ? '五关全过，三颗心还在。这片知识岛，今晚归你。' : '这一局闯过去了；下一局把错题拿回来，向三颗星去。')
            : '这一局停在半路，但错题已经落入你的学案。下一次带着它们回来。' }}
        </p>
        <div class="game-result__stars" :aria-label="`${stars} 星`">
          <span v-for="n in 3" :key="n" :class="{ on: n <= stars }">★</span>
          <small>{{ stars }} / 3 星</small>
        </div>
        <div class="game-result__score">
          <span>本局得分</span>
          <strong>{{ finalScore }}</strong>
          <small>/ 100</small>
        </div>
        <div class="game-result__stats">
          <span>答对 {{ correctCount }} 题</span>
          <span>最高连击 ×{{ maxCombo }}</span>
          <span>用时 {{ elapsedText }}</span>
        </div>
      </div>

      <div class="game-result__report">
        <div class="game-report-head">
          <h3>得分账单</h3>
          <span>QUEST REPORT</span>
        </div>
        <div class="game-breakdown">
          <div><span>基础分</span><b>{{ baseScore }}</b></div>
          <div><span>连击加成</span><b>+{{ comboBonus }}</b></div>
          <div><span>提示扣分</span><b>{{ hintPenalty ? `-${hintPenalty}` : '0' }}</b></div>
          <div><span>生命奖励</span><b>+{{ heartBonus }}</b></div>
          <div class="total"><span>合计</span><b>{{ finalScore }}</b></div>
        </div>

        <div v-if="wrongAnswers.length" class="game-wrong-list">
          <h3>这局留下的错题债</h3>
          <div v-for="item in wrongAnswers" :key="item.questionId" class="game-wrong-row">
            <div class="game-wrong-row__meta">
              <span>{{ NODE_MAP[item.nodeId]?.code }} {{ labelOf(item.nodeId) }}</span>
              <span class="game-wrong-tag">待还</span>
            </div>
            <p>{{ questionById(item.questionId)?.stem }}</p>
            <button class="game-mini-btn" type="button" @click="emit('open-map', item.nodeId)">看它在地图哪里</button>
          </div>
        </div>
        <div v-else class="game-perfect-note">这局没有错题债，五关干干净净。</div>

        <div class="game-result__actions">
          <button class="game-next-btn" type="button" @click="startGame">再来一局 <span aria-hidden="true">→</span></button>
          <button class="game-ghost-btn" type="button" @click="emit('go-ledger')">去学案还债</button>
          <button class="game-ghost-btn" type="button" @click="backToIntro">返回闯关首页</button>
        </div>
      </div>
    </section>

    <Transition name="celebrate">
      <div v-if="celebrate" :key="celebrateKey" class="game-celebrate" aria-hidden="true">
        <span class="game-celebrate__ray" />
        <span class="game-celebrate__stars">✦</span>
        <div class="game-celebrate__title">答对啦！</div>
        <div class="game-celebrate__score">+{{ celebratePoints }} <small>分</small></div>
        <div v-if="celebrateCombo >= 2" class="game-celebrate__combo">连击 ×{{ celebrateCombo }}！</div>
      </div>
    </Transition>
  </div>
</template>
