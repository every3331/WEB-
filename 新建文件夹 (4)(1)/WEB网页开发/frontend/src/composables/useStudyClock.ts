import { computed, onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue';

const STORAGE_KEY = 'dongjian.studyday.v1';

interface StudyDay {
  date: string;
  seconds: number;
}

function pad(value: number): string {
  return String(value).padStart(2, '0');
}

function dateKey(date = new Date()): string {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

function loadSeconds(day: string): number {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return 0;
    const parsed = JSON.parse(raw) as Partial<StudyDay>;
    if (parsed.date !== day) return 0;
    const value = Number(parsed.seconds);
    return Number.isFinite(value) && value > 0 ? Math.floor(value) : 0;
  } catch {
    return 0;
  }
}

/** 记录“今天待在本页面”的累计学习时长；只统计浏览器窗口可见的时间。 */
export function useStudyClock(active: Ref<boolean>) {
  const day = ref(dateKey());
  const seconds = ref(loadSeconds(day.value));
  let timer: number | null = null;

  function persist() {
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ date: day.value, seconds: seconds.value } satisfies StudyDay));
    } catch {
      /* 隐私模式：本次会话仍然有效 */
    }
  }

  function tick() {
    const today = dateKey();
    if (today !== day.value) {
      day.value = today;
      seconds.value = 0;
      persist();
    }
    if (active.value && document.visibilityState === 'visible') {
      seconds.value += 1;
      if (seconds.value % 5 === 0) persist();
    }
  }

  function start() {
    if (timer === null) timer = window.setInterval(tick, 1000);
  }

  function stop() {
    if (timer !== null) {
      window.clearInterval(timer);
      timer = null;
    }
    persist();
  }

  function onVisibilityChange() {
    if (document.visibilityState === 'hidden') persist();
  }

  const studyTimeText = computed(() => {
    const total = Math.max(0, seconds.value);
    const hours = Math.floor(total / 3600);
    const minutes = Math.floor((total % 3600) / 60);
    const secs = total % 60;
    return `${pad(hours)}:${pad(minutes)}:${pad(secs)}`;
  });

  const dateLabel = computed(() => {
    const [y, m, d] = day.value.split('-').map(Number);
    const dt = new Date(y, (m || 1) - 1, d || 1);
    const weekday = '日一二三四五六'[dt.getDay()];
    return `${y}.${pad(m || 1)}.${pad(d || 1)} · 周${weekday}`;
  });

  watch(
    active,
    (on) => {
      if (on) start();
      else stop();
    },
    { immediate: true },
  );

  onMounted(() => {
    document.addEventListener('visibilitychange', onVisibilityChange);
    window.addEventListener('beforeunload', persist);
    if (active.value) start();
  });

  onBeforeUnmount(() => {
    stop();
    document.removeEventListener('visibilitychange', onVisibilityChange);
    window.removeEventListener('beforeunload', persist);
  });

  return { seconds, studyTimeText, dateLabel };
}
