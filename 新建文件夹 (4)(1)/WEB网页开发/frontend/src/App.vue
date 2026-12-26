<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import BankView from '@/components/BankView.vue';
import DiagnosisView from '@/components/DiagnosisView.vue';
import GameView from '@/components/GameView.vue';
import IntroGate from '@/components/IntroGate.vue';
import KeyModal from '@/components/KeyModal.vue';
import LoginGate from '@/components/LoginGate.vue';
import WelcomeGate from '@/components/WelcomeGate.vue';
import LedgerView from '@/components/LedgerView.vue';
import MapView from '@/components/MapView.vue';
import PaperView from '@/components/PaperView.vue';
import TutorDock from '@/components/TutorDock.vue';
import { useByok } from '@/composables/useByok';
import { useDiagnose } from '@/composables/useDiagnose';
import { useModels } from '@/composables/useModels';
import { useSoundscape } from '@/composables/useSoundscape';
import { useStudentStore } from '@/composables/useStudent';
import { useStudyClock } from '@/composables/useStudyClock';
import { K } from '@/lib/knowledge';
import type { Draft, Seed } from '@/types';

type View = 'diagnose' | 'map' | 'bank' | 'papers' | 'ledger' | 'game';

const NAV: { id: View; no: string; label: string }[] = [
  { id: 'diagnose', no: '01', label: '诊断台' },
  { id: 'map', no: '02', label: '知识谱系' },
  { id: 'bank', no: '03', label: '题库' },
  { id: 'papers', no: '04', label: '试卷' },
  { id: 'ledger', no: '05', label: '学案' },
  { id: 'game', no: '06', label: '闯关' },
];

const view = ref<View>('diagnose');
const draft = ref<Draft>({ question: '', work: '' });
const focusNode = ref<string | null>(null);
const bankNode = ref<string | null>(null);
const tutorOpen = ref(false);
const seed = ref<Seed | null>(null);
const keyOpen = ref(false);
let seedSeq = 0;

const scrolled = ref(false);
const progress = ref(0);

interface DemoSession {
  name: string;
  studentNo: string;
  at: number;
}

const SESSION_KEY = 'dongjian.session.v1';

function loadSession(): DemoSession | null {
  try {
    const raw = window.sessionStorage.getItem(SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<DemoSession>;
    if (typeof parsed.name !== 'string' || typeof parsed.studentNo !== 'string') return null;
    return { name: parsed.name, studentNo: parsed.studentNo, at: Number(parsed.at) || Date.now() };
  } catch {
    return null;
  }
}

const session = ref<DemoSession | null>(loadSession());
const INTRO_KEY = 'dongjian.intro.v1';

function readIntroSeen(): boolean {
  try {
    return window.sessionStorage.getItem(INTRO_KEY) === '1';
  } catch {
    return false;
  }
}

const introDone = ref(!!session.value || readIntroSeen());
const welcome = ref(false);
const appActive = computed(() => !!session.value && !welcome.value);
const {
  tracks,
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
  toggleMusic,
  toggleSfx,
  setMusicVolume,
  playMusic,
  pauseMusic,
  playSuccess,
  playGameCorrect,
  playGameWrong,
  playGameWin,
  playGameFail,
} = useSoundscape();
const { studyTimeText, dateLabel } = useStudyClock(appActive);

/* 今日学习悬浮窗：可拖动、可缩小、可贴边缩入屏幕外侧；状态保存在本机 */
const FLOAT_KEY = 'dongjian.studyfloat.v1';
const floatRef = ref<HTMLElement | null>(null);
const floatCollapsed = ref(false);
const floatPos = ref<{ left: number; top: number } | null>(null);
const floatDragging = ref(false);
const floatDock = ref<'left' | 'right' | null>(null);
const floatHover = ref(false);
const floatHoverMuted = ref(false);
let floatDragOffset = { x: 0, y: 0 };
const FLOAT_EDGE = 54;

function loadFloatState() {
  try {
    const raw = window.localStorage.getItem(FLOAT_KEY);
    if (!raw) return;
    const parsed = JSON.parse(raw) as { collapsed?: boolean; left?: number; top?: number; dock?: string | null };
    floatCollapsed.value = parsed.collapsed === true;
    if (Number.isFinite(parsed.left) && Number.isFinite(parsed.top)) {
      floatPos.value = { left: Number(parsed.left), top: Number(parsed.top) };
    }
    if (parsed.dock === 'left' || parsed.dock === 'right') floatDock.value = parsed.dock;
  } catch {
    /* 忽略损坏的本机悬浮窗状态 */
  }
}
loadFloatState();

const floatStyle = computed(() => {
  if (floatDock.value) {
    return { top: `${floatPos.value?.top ?? 132}px`, bottom: 'auto' };
  }
  if (!floatPos.value) return {};
  return {
    left: `${floatPos.value.left}px`,
    top: `${floatPos.value.top}px`,
    right: 'auto',
    bottom: 'auto',
  };
});
const floatClasses = computed(() => ({
  'is-collapsed': floatCollapsed.value,
  'is-dragging': floatDragging.value,
  'is-dragged': !!floatPos.value,
  'is-docked': !!floatDock.value,
  'dock-left': floatDock.value === 'left',
  'dock-right': floatDock.value === 'right',
  'is-dock-hover': !!floatDock.value && floatHover.value,
}));

function saveFloatState() {
  try {
    window.localStorage.setItem(
      FLOAT_KEY,
      JSON.stringify({
        collapsed: floatCollapsed.value,
        left: floatPos.value?.left,
        top: floatPos.value?.top,
        dock: floatDock.value,
      }),
    );
  } catch {
    /* 隐私模式：本次会话仍然可用 */
  }
}

function clampFloatPosition() {
  if (!floatRef.value) return;
  const maxTop = Math.max(8, window.innerHeight - floatRef.value.offsetHeight - 8);
  if (floatDock.value) {
    floatPos.value = {
      left: floatPos.value?.left ?? 0,
      top: Math.min(maxTop, Math.max(8, floatPos.value?.top ?? 132)),
    };
    saveFloatState();
    return;
  }
  if (!floatPos.value) return;
  const maxLeft = Math.max(8, window.innerWidth - floatRef.value.offsetWidth - 8);
  floatPos.value = {
    left: Math.min(maxLeft, Math.max(8, floatPos.value.left)),
    top: Math.min(maxTop, Math.max(8, floatPos.value.top)),
  };
  saveFloatState();
}

function onFloatDrag(event: PointerEvent) {
  if (!floatDragging.value || !floatRef.value) return;
  const maxLeft = Math.max(8, window.innerWidth - floatRef.value.offsetWidth - 8);
  const maxTop = Math.max(8, window.innerHeight - floatRef.value.offsetHeight - 8);
  floatPos.value = {
    left: Math.min(maxLeft, Math.max(8, event.clientX - floatDragOffset.x)),
    top: Math.min(maxTop, Math.max(8, event.clientY - floatDragOffset.y)),
  };
}

function stopFloatDrag() {
  if (!floatDragging.value) return;
  floatDragging.value = false;
  window.removeEventListener('pointermove', onFloatDrag);
  window.removeEventListener('pointerup', stopFloatDrag);
  window.removeEventListener('pointercancel', stopFloatDrag);
  const el = floatRef.value;
  if (el) {
    const rect = el.getBoundingClientRect();
    let dock: 'left' | 'right' | null = null;
    if (rect.left <= FLOAT_EDGE) dock = 'left';
    else if (rect.right >= window.innerWidth - FLOAT_EDGE) dock = 'right';
    if (dock) {
      const maxTop = Math.max(8, window.innerHeight - rect.height - 8);
      floatDock.value = dock;
      floatHover.value = false;
      floatHoverMuted.value = true;
      floatPos.value = {
        left: dock === 'left' ? 0 : Math.max(0, window.innerWidth - rect.width),
        top: Math.min(maxTop, Math.max(8, rect.top)),
      };
      saveFloatState();
      return;
    }
  }
  saveFloatState();
}

function startFloatDrag(event: PointerEvent) {
  if (event.button !== 0) return;
  if (event.target instanceof Element && event.target.closest('button')) return;
  const el = floatRef.value;
  if (!el) return;
  const rect = el.getBoundingClientRect();
  if (floatDock.value) {
    floatDock.value = null;
    floatHover.value = false;
    floatHoverMuted.value = false;
    floatPos.value = { left: rect.left, top: rect.top };
  }
  floatDragOffset = { x: event.clientX - rect.left, y: event.clientY - rect.top };
  floatDragging.value = true;
  window.addEventListener('pointermove', onFloatDrag);
  window.addEventListener('pointerup', stopFloatDrag);
  window.addEventListener('pointercancel', stopFloatDrag);
  event.preventDefault();
}

function onFloatEnter() {
  if (floatDock.value && !floatHoverMuted.value) floatHover.value = true;
}

function onFloatLeave() {
  floatHover.value = false;
  floatHoverMuted.value = false;
}

function openDock() {
  if (!floatDock.value) return;
  const el = floatRef.value;
  const width = el?.offsetWidth || 286;
  const height = el?.offsetHeight || 100;
  const maxLeft = Math.max(8, window.innerWidth - width - 8);
  const maxTop = Math.max(8, window.innerHeight - height - 8);
  const top = Math.min(maxTop, Math.max(8, floatPos.value?.top ?? 132));
  floatPos.value = {
    left: floatDock.value === 'left' ? 8 : maxLeft,
    top,
  };
  floatDock.value = null;
  floatHover.value = false;
  floatHoverMuted.value = false;
  saveFloatState();
}

function toggleFloatCollapse() {
  floatCollapsed.value = !floatCollapsed.value;
  saveFloatState();
  void nextTick(clampFloatPosition);
}

const musicButtonLabel = computed(() => {
  if (!musicEnabled.value) return '开启背景音乐';
  return musicPlaying.value ? '暂停背景音乐' : '播放背景音乐';
});

const GAME_TRACK_ID = 'game-pulse';
const gameTrackIndex = tracks.findIndex((track) => track.id === GAME_TRACK_ID);
let trackBeforeGame: number | null = null;
let gameAutoTrack = false;

function chooseTrack(index: number) {
  gameAutoTrack = false;
  void selectTrack(index);
}

function choosePreviousTrack() {
  gameAutoTrack = false;
  previousTrack();
}

function chooseNextTrack() {
  gameAutoTrack = false;
  nextTrack();
}

function onVolumeInput(event: Event) {
  setMusicVolume(Number((event.target as HTMLInputElement).value));
}

function finishIntro() {
  introDone.value = true;
  try {
    window.sessionStorage.setItem(INTRO_KEY, '1');
  } catch {
    /* 隐私模式下本次内存态 */
  }
  window.scrollTo({ top: 0, behavior: 'auto' });
}

function finishWelcome() {
  welcome.value = false;
  window.scrollTo({ top: 0, behavior: 'auto' });
}

function enterSession(next: DemoSession) {
  session.value = next;
  try {
    window.sessionStorage.setItem(SESSION_KEY, JSON.stringify(next));
  } catch {
    /* 隐私模式下只保留内存态 */
  }
  window.scrollTo({ top: 0, behavior: 'auto' });
  welcome.value = true;
  void playMusic();
}

function logout() {
  pauseMusic();
  gameAutoTrack = false;
  trackBeforeGame = null;
  session.value = null;
  welcome.value = false;
  try {
    window.sessionStorage.removeItem(SESSION_KEY);
  } catch {
    /* ignore */
  }
  view.value = 'diagnose';
  window.scrollTo({ top: 0, behavior: 'auto' });
}

const MARQUEE = [
  '证据先行',
  'EVIDENCE FIRST',
  '可证伪',
  '可追溯',
  '把一次做错，变成一条证据链',
  '2 / 2 证据掌握',
  '先修在哪',
  'ASK · PROBE · PROVE',
];

const SIDE_WORD: Record<View, { en: string; cn: string }> = {
  diagnose: { en: 'DIAGNOSE', cn: '诊断' },
  map: { en: 'LINEAGE', cn: '谱系' },
  bank: { en: 'PRACTICE', cn: '题库' },
  papers: { en: 'EXAMS', cn: '试卷' },
  ledger: { en: 'LEDGER', cn: '学案' },
  game: { en: 'CHALLENGE', cn: '闯关' },
};
const sideWord = computed(() => SIDE_WORD[view.value]);

const { byok, setKey: setByokKey, clearKey: clearByokKey } = useByok();
const {
  state: student,
  plan,
  addIssue,
  recordAnswer,
  recordProbe,
  reset: resetStudentStore,
} = useStudentStore();

const {
  selection,
  providers,
  selectableProviders,
  selectedProvider,
  hasVisionModel,
  visionSelection,
  loadModels,
  setSelectionFromValue,
  afterKeySaved,
  afterKeyCleared,
} = useModels(byok);

const {
  result,
  busy,
  error,
  diagnose,
  reset: resetDiagnoseState,
} = useDiagnose({
  draft,
  selection,
  byok,
  onIssue: addIssue,
});

const engineLabel = computed(() =>
  selection.value
    ? `模型 · ${selectedProvider.value?.label || selection.value.provider}`
    : '本地引擎 · 未配置 Key',
);

const tutorNodeId = computed(
  () => seed.value?.nodeId || focusNode.value || result.value?.data.nodeId || undefined,
);

function onModelChange(event: Event) {
  setSelectionFromValue((event.target as HTMLSelectElement).value);
}

function handleSaveKey(providerId: string, key: string) {
  setByokKey(providerId, key);
  afterKeySaved(providerId);
}

function handleClearKey(providerId: string) {
  clearByokKey(providerId);
  afterKeyCleared(providerId);
}

function openMap(nodeId: string) {
  focusNode.value = nodeId;
  view.value = 'map';
}

function goBank(nodeId: string) {
  bankNode.value = nodeId;
  view.value = 'bank';
}

function ask(prompt?: string, nodeId?: string) {
  if (!prompt) {
    tutorOpen.value = true;
    return;
  }
  seedSeq += 1;
  seed.value = { id: seedSeq, text: prompt, nodeId: nodeId || undefined };
  tutorOpen.value = true;
}

function askFromMap(prompt: string) {
  ask(prompt, focusNode.value || undefined);
}

function onRecordProbe(correct: boolean, errorType: string, picked: string, answer: string) {
  const current = result.value;
  if (!current) return;
  recordProbe(current.data.nodeId, picked, answer || current.data.probe?.answer || '', correct, errorType);
  if (correct) playSuccess();
}

function onBankAnswer(nodeId: string, correct: boolean, errorType: string) {
  recordAnswer(nodeId, correct, errorType);
  if (correct) playSuccess();
}

function onGameAnswer(payload: { nodeId: string; correct: boolean; errorType: string; recordEvidence: boolean }) {
  if (payload.recordEvidence) recordAnswer(payload.nodeId, payload.correct, payload.errorType);
}

function onGameCorrect(combo: number) {
  playGameCorrect(combo);
}

function onGameWrong() {
  playGameWrong();
}

function onGameFinish(cleared: boolean) {
  if (cleared) playGameWin();
  else playGameFail();
}

function resetDiagnosis() {
  resetDiagnoseState();
}

function resetAll() {
  resetStudentStore();
  result.value = null;
}

function onGlobalKeydown(event: KeyboardEvent) {
  if ((event.ctrlKey || event.metaKey) && event.key === 'Enter' && view.value === 'diagnose') {
    event.preventDefault();
    void diagnose();
  }
}

function updateScrollState() {
  scrolled.value = window.scrollY > 8;
  const doc = document.documentElement;
  const max = doc.scrollHeight - window.innerHeight;
  progress.value = max > 0 ? Math.min(1, Math.max(0, window.scrollY / max)) : 0;
}

watch(view, (next, previous) => {
  window.scrollTo({ top: 0, behavior: 'smooth' });
  if (next === 'game' && previous !== 'game') {
    trackBeforeGame = trackIndex.value;
    if (gameTrackIndex >= 0 && trackIndex.value !== gameTrackIndex) {
      gameAutoTrack = true;
      // 进入闯关自动切到更激昂的《破阵 · 闯关》；保持用户原本的音乐开关状态。
      void switchTrack(gameTrackIndex, { start: musicEnabled.value, enable: false });
    } else {
      gameAutoTrack = false;
    }
  } else if (previous === 'game' && next !== 'game') {
    if (gameAutoTrack && trackBeforeGame !== null && trackIndex.value !== trackBeforeGame) {
      void switchTrack(trackBeforeGame, { start: musicEnabled.value, enable: false });
    }
    gameAutoTrack = false;
    trackBeforeGame = null;
  }
});

onMounted(() => {
  window.addEventListener('keydown', onGlobalKeydown);
  window.addEventListener('scroll', updateScrollState, { passive: true });
  window.addEventListener('resize', clampFloatPosition);
  updateScrollState();
  void nextTick(clampFloatPosition);
  void loadModels();
});

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onGlobalKeydown);
  window.removeEventListener('scroll', updateScrollState);
  window.removeEventListener('resize', clampFloatPosition);
  stopFloatDrag();
});
</script>

<template>
  <Transition name="gate" mode="out-in">
    <IntroGate v-if="!introDone" key="intro" @done="finishIntro" />
    <LoginGate v-else-if="!session" key="login" @enter="enterSession" />
    <WelcomeGate
      v-else-if="welcome && session"
      key="welcome"
      :name="session.name"
      :student-no="session.studentNo"
      @done="finishWelcome"
    />
    <div v-else key="app" class="app" :class="{ 'app--game': view === 'game' }">
    <div class="ambient-dust" aria-hidden="true"><i v-for="n in 8" :key="n" /></div>
    <div class="scroll-progress" :style="{ transform: `scaleX(${progress})` }" aria-hidden="true" />
    <header class="masthead" :class="{ scrolled }">
      <div class="mast-inner">
        <a class="brand" href="#" @click.prevent="view = 'diagnose'">
          <span class="seal">见</span>
          <span>
            <div class="brand-title">洞见</div>
            <div class="brand-sub">学情诊断所 · Insight Archive</div>
          </span>
        </a>

        <nav class="nav" aria-label="主导航">
          <button
            v-for="n in NAV"
            :key="n.id"
            type="button"
            class="nav-item"
            :class="{ active: view === n.id, 'nav-item--game': n.id === 'game' }"
            @click="view = n.id"
          >
            <span class="nav-no">{{ n.no }}</span>{{ n.label }}
          </button>
        </nav>

        <div class="mast-right">
          <span class="user-pill" :title="`${session?.name || ''} · ${session?.studentNo || ''} · 本地演示身份`">
            <b>{{ session?.name }}</b>
            <small>{{ session?.studentNo }} · 本地演示</small>
          </span>
          <button
            class="mast-key"
            type="button"
            title="在本机浏览器保存模型平台 Key（自带密钥）"
            @click="keyOpen = true"
          >
            密钥
          </button>
          <select
            class="model-select"
            aria-label="选择模型"
            :value="selection ? `${selection.provider}::${selection.model}` : ''"
            title="在环境变量中配置任意一个 Provider 的 Key 即可启用；未配置时使用本地引擎"
            @change="onModelChange"
          >
            <option value="">本地引擎（规则诊断）</option>
            <optgroup v-for="p in selectableProviders" :key="p.id" :label="p.label">
              <option v-for="m in p.models" :key="`${p.id}::${m.id}`" :value="`${p.id}::${m.id}`">
                {{ m.label }}{{ m.vision ? ' · 视觉' : '' }}
              </option>
            </optgroup>
          </select>
          <span class="mast-chip" :class="{ live: !!selection }">
            <b>{{ selection ? '●' : '○' }}</b> {{ engineLabel }}
          </span>
          <button
            class="mast-key mast-sfx"
            :class="{ on: sfxEnabled }"
            type="button"
            :aria-pressed="sfxEnabled"
            :title="sfxEnabled ? '按钮音效：已开启（点击关闭）' : '按钮音效：已关闭（点击开启）'"
            @click="toggleSfx"
          >
            <span aria-hidden="true">♪</span> {{ sfxEnabled ? '音效开' : '音效关' }}
          </button>
          <button class="mast-key mast-exit" type="button" title="退出当前本地演示身份" @click="logout">退出</button>
        </div>
      </div>
    </header>

    <div class="ink-marquee" aria-hidden="true">
      <div class="ink-marquee__track">
        <template v-for="copy in 2" :key="copy">
          <span v-for="(item, index) in MARQUEE" :key="`${copy}-${index}`" class="ink-marquee__item">
            {{ item }}
          </span>
        </template>
      </div>
    </div>

    <div class="side-word" aria-hidden="true">
      <span class="side-word__en">{{ sideWord.en }}</span>
      <span class="side-word__cn">{{ sideWord.cn }}</span>
    </div>

    <aside
      v-if="view !== 'game' && session"
      ref="floatRef"
      class="study-float"
      :class="floatClasses"
      :style="floatStyle"
      aria-label="今日学习悬浮窗"
      title="按住任意位置拖动 · 拖到左右边缘自动贴边 · 可缩小"
      @pointerdown="startFloatDrag"
      @pointerenter="onFloatEnter"
      @pointerleave="onFloatLeave"
    >
      <div class="study-float__head" :class="{ 'is-mini': floatCollapsed }">
        <span class="study-float__seal" aria-hidden="true">见</span>
        <div v-if="floatCollapsed" class="study-float__mini-inline">
          <span>今日学习</span>
          <strong>{{ studyTimeText }}</strong>
        </div>
        <template v-else>
          <div class="study-float__hello">
            <small>WELCOME BACK · 今日学习</small>
            <b>欢迎回来，<em>{{ session.name }}</em></b>
          </div>
          <span class="study-float__grip" aria-hidden="true">⠿</span>
        </template>
        <button
          class="study-float__toggle"
          type="button"
          :aria-expanded="!floatCollapsed"
          :title="floatCollapsed ? '展开今日学习悬浮窗' : '缩小成小条'"
          @click.stop="toggleFloatCollapse"
        >
          {{ floatCollapsed ? '展开' : '缩小' }}
        </button>
      </div>
      <div v-if="!floatCollapsed" class="study-float__body">
        <div class="study-float__time-row">
          <span class="study-float__label">今日学习</span>
          <strong class="study-float__clock">{{ studyTimeText }}</strong>
        </div>
        <div class="study-float__meta">{{ dateLabel }} · 只记录本机</div>
      </div>
      <button
        v-if="floatDock"
        class="study-float__dock-tab"
        type="button"
        data-dock-tab
        :title="floatDock === 'left' ? '点击从左侧展开悬浮窗' : '点击从右侧展开悬浮窗'"
        @click.stop="openDock"
      >
        <span class="study-float__dock-arrow" aria-hidden="true">{{ floatDock === 'left' ? '›' : '‹' }}</span>
        <span class="study-float__dock-label">今日</span>
      </button>
    </aside>

    <main class="page" :class="`view-${view}`">
      <div v-if="view !== 'game'" class="study-overview">
        <section class="music-station" aria-label="学习电台">
          <div class="music-station__head">
            <div class="music-station__meta">
              <span class="music-station__eyebrow">
                <i class="music-station__dot" :class="{ playing: musicPlaying }" aria-hidden="true" />
                FOCUS RADIO · 学习电台
              </span>
              <h2 class="music-station__title">
                {{ currentTrack.title }}
                <span class="music-station__time">{{ currentTrack.minutes }}</span>
              </h2>
              <p class="music-station__note">{{ currentTrack.note }} · 无歌词 · 低刺激</p>
            </div>
            <div class="music-station__disc" :class="{ spinning: musicPlaying }" aria-hidden="true">♫</div>
          </div>

          <div class="music-station__tracks" role="group" aria-label="选择曲目">
            <button
              v-for="(track, index) in tracks"
              :key="track.id"
              class="track-option"
              :class="{ active: index === trackIndex }"
              type="button"
              data-audio-toggle
              :aria-pressed="index === trackIndex"
              :title="`切换并播放：${track.title}`"
              @click="chooseTrack(index)"
            >
              <span class="track-option__no">0{{ index + 1 }}</span>
              <span class="track-option__name">{{ track.title }}</span>
            </button>
          </div>

          <div class="music-station__controls">
            <button class="music-round" type="button" data-audio-toggle aria-label="上一首" title="上一首" @click="choosePreviousTrack">‹</button>
            <button
              class="music-play"
              :class="{ playing: musicPlaying }"
              type="button"
              data-audio-toggle
              :aria-pressed="musicPlaying"
              :title="musicButtonLabel"
              @click="toggleMusic"
            >
              <span class="audio-eq" aria-hidden="true"><i /><i /><i /><i /></span>
              <span>{{ musicEnabled && musicPlaying ? '暂停' : '播放' }}</span>
            </button>
            <button class="music-round" type="button" data-audio-toggle aria-label="下一首" title="下一首" @click="chooseNextTrack">›</button>
            <label class="music-volume">
              <span>音量</span>
              <input
                type="range"
                min="0"
                max="0.7"
                step="0.01"
                :value="musicVolume"
                aria-label="背景音乐音量"
                :aria-valuetext="`${Math.round(musicVolume * 100)}%`"
                @input="onVolumeInput"
              />
            </label>
            <button
              class="music-station__sfx-mobile"
              :class="{ on: sfxEnabled }"
              type="button"
              :aria-pressed="sfxEnabled"
              :title="sfxEnabled ? '关闭按钮音效' : '开启按钮音效'"
              @click="toggleSfx"
            >
              <span aria-hidden="true">♪</span> {{ sfxEnabled ? '音效开' : '音效关' }}
            </button>
          </div>
        </section>
      </div>

      <div class="view-stage" :key="view">
      <template v-if="view === 'diagnose'">
        <div class="page-head">
          <div>
            <div class="eyebrow">DIAGNOSIS DESK · 诊断台</div>
            <h1 class="h1">把一次做错，<em>变成一条证据链</em></h1>
            <p class="lede">
              先召回最可能的 10 个知识点，再让模型在候选里选中并给出假设与检验题；模型越界就回落本地引擎。
              诊断不止告诉你错在哪，还会给一道小题，用来验证它是不是真的判断对了。
            </p>
          </div>
          <div class="head-aside">
            <div>{{ K.meta.nodeCount }} 节点 · {{ K.meta.questionCount }} 道精选题 · 8 套结构卷</div>
            <div>规则负责约束 · 模型负责表达</div>
          </div>
        </div>

        <DiagnosisView
          v-model:draft="draft"
          :result="result"
          :busy="busy"
          :error="error"
          :selection="selection"
          :vision-selection="visionSelection"
          :has-vision-model="hasVisionModel"
          :byok="byok"
          :student="student"
          @diagnose="diagnose"
          @reset="resetDiagnosis"
          @open-map="openMap"
          @go-bank="goBank"
          @ask="ask"
          @record-probe="onRecordProbe"
        />
      </template>

      <MapView
        v-else-if="view === 'map'"
        :focus-node="focusNode"
        :student="student"
        @focus="focusNode = $event"
        @ask="askFromMap"
        @practice="goBank"
        @diagnose="view = 'diagnose'"
      />

      <BankView
        v-else-if="view === 'bank'"
        :student="student"
        :initial-node="bankNode"
        @answer="onBankAnswer"
        @ask="ask"
        @open-map="openMap"
      />

      <PaperView v-else-if="view === 'papers'" />

      <LedgerView
        v-else-if="view === 'ledger'"
        :student="student"
        :plan="plan"
        @open-map="openMap"
        @ask="ask"
        @practice="goBank"
        @diagnose="view = 'diagnose'"
        @reset="resetAll"
      />

      <GameView
        v-else-if="view === 'game'"
        :student="student"
        :music-playing="musicPlaying"
        :music-enabled="musicEnabled"
        :sfx-enabled="sfxEnabled"
        @answer="onGameAnswer"
        @correct="onGameCorrect"
        @wrong="onGameWrong"
        @finish="onGameFinish"
        @toggle-music="toggleMusic"
        @toggle-sfx="toggleSfx"
        @exit="view = 'diagnose'"
        @open-map="openMap"
        @go-ledger="view = 'ledger'"
      />

      </div>
      <div class="foot-note">
        <span>洞见 · 学情诊断所 · 队伍 AetherPaget</span>
        <span>学习记录只保存在本机浏览器 · 无账号 · 无埋点</span>
        <span>AI WEB 网页开发挑战赛 · 国赛版</span>
      </div>
    </main>

    <button class="tutor-fab" type="button" aria-label="打开 AI 学伴" @click="tutorOpen = true">问</button>

    <TutorDock
      :open="tutorOpen"
      :seed="seed"
      :question="draft.question"
      :work="draft.work"
      :node-id="tutorNodeId"
      :student="student"
      :selection="selection"
      :byok="byok"
      @close="tutorOpen = false"
    />

    <KeyModal
      :open="keyOpen"
      :providers="providers"
      :byok="byok"
      @close="keyOpen = false"
      @save="handleSaveKey"
      @clear="handleClearKey"
    />
    </div>
  </Transition>
</template>
