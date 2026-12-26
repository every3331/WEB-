import { K, NODE_MAP, type KQuestion } from './knowledge';
import { pendingIds, type StudentState } from './student';

export type ChallengeStage = 'basic' | 'advanced' | 'boss';

export interface ChallengeQuestion extends KQuestion {
  stage: ChallengeStage;
  stageLabel: string;
  points: number;
}

export interface ChallengeAnswer {
  questionId: string;
  nodeId: string;
  picked: string;
  correct: boolean;
  hintUsed: boolean;
  /** 本题实际计入本局总分的分值（基础 + 连击 - 提示）。 */
  pointsAwarded: number;
  comboAfter: number;
}

export interface ChallengeRecord {
  bestScore: number;
  bestStars: number;
  todayDate: string;
  todayBest: number;
  plays: number;
  cleared: number;
  streakDays: number;
  lastClearedDate: string;
}

export const CHALLENGE_KEY = 'dongjian.challenge.v1';

export function todayKey(date = new Date()): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export function emptyChallengeRecord(): ChallengeRecord {
  return {
    bestScore: 0,
    bestStars: 0,
    todayDate: todayKey(),
    todayBest: 0,
    plays: 0,
    cleared: 0,
    streakDays: 0,
    lastClearedDate: '',
  };
}

function safeNumber(value: unknown, fallback = 0): number {
  const n = Number(value);
  return Number.isFinite(n) && n >= 0 ? Math.floor(n) : fallback;
}

export function loadChallengeRecord(): ChallengeRecord {
  const base = emptyChallengeRecord();
  if (typeof window === 'undefined') return base;
  try {
    const raw = window.localStorage.getItem(CHALLENGE_KEY);
    if (!raw) return base;
    const parsed = JSON.parse(raw) as Partial<ChallengeRecord>;
    return {
      bestScore: Math.min(100, safeNumber(parsed.bestScore)),
      bestStars: Math.min(3, safeNumber(parsed.bestStars)),
      todayDate: typeof parsed.todayDate === 'string' ? parsed.todayDate : base.todayDate,
      todayBest: Math.min(100, safeNumber(parsed.todayBest)),
      plays: safeNumber(parsed.plays),
      cleared: safeNumber(parsed.cleared),
      streakDays: safeNumber(parsed.streakDays),
      lastClearedDate: typeof parsed.lastClearedDate === 'string' ? parsed.lastClearedDate : '',
    };
  } catch {
    return base;
  }
}

export function saveChallengeRecord(record: ChallengeRecord) {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(CHALLENGE_KEY, JSON.stringify(record));
  } catch {
    /* 隐私模式：本次会话仍然有效 */
  }
}

export function applyChallengeResult(
  previous: ChallengeRecord,
  result: { cleared: boolean; score: number; stars: number },
): ChallengeRecord {
  const today = todayKey();
  const next: ChallengeRecord = {
    ...previous,
    plays: previous.plays + 1,
    todayDate: today,
    todayBest: previous.todayDate === today ? previous.todayBest : 0,
  };
  if (!result.cleared) return next;
  next.cleared += 1;
  next.bestScore = Math.max(next.bestScore, result.score);
  next.bestStars = Math.max(next.bestStars, result.stars);
  next.todayBest = Math.max(next.todayBest, result.score);
  if (next.lastClearedDate !== today) {
    const yesterday = new Date();
    yesterday.setDate(yesterday.getDate() - 1);
    next.streakDays = next.lastClearedDate === todayKey(yesterday) ? next.streakDays + 1 : 1;
    next.lastClearedDate = today;
  }
  return next;
}

/** 只返回确实薄弱/待复习的节点：待还债、错题、证据不足 2/2；按优先级排序。 */
export function weakNodeScores(student: StudentState): Record<string, number> {
  const scores: Record<string, number> = {};
  const bump = (id: string, value: number) => {
    if (!NODE_MAP[id]) return;
    scores[id] = (scores[id] || 0) + value;
  };
  pendingIds(student).forEach((id) => bump(id, 100));
  student.issues.forEach((issue, index) => bump(issue.nodeId, 50 + Math.max(0, 20 - index) * 2));
  Object.entries(student.evidence || {}).forEach(([id, ev]) => {
    if (ev.n > 0 && ev.ok < 2) bump(id, 35);
  });
  (student.log || []).slice(-25).forEach((entry, index) => {
    if (entry.kind === 'wrong' || entry.kind === 'probe') bump(entry.nodeId, 8 + index * 0.2);
  });
  return scores;
}

export function weakNodeIds(student: StudentState): string[] {
  const scores = weakNodeScores(student);
  return Object.entries(scores)
    .filter(([, score]) => score > 0)
    .sort((a, b) => b[1] - a[1])
    .map(([id]) => id);
}

function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state += 0x6d2b79f5;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function shuffled<T>(list: T[], rng: () => number): T[] {
  const out = [...list];
  for (let i = out.length - 1; i > 0; i -= 1) {
    const j = Math.floor(rng() * (i + 1));
    [out[i], out[j]] = [out[j], out[i]];
  }
  return out;
}

/**
 * 每日闯关 5 题：3 基础（高中）/ 1 进阶（大学）/ 1 BOSS（大学）。
 * 优先待还债、错题与证据不足节点；题目不重复，尽量使用不同知识点。
 */
export function buildChallengeQuestions(student: StudentState): ChallengeQuestion[] {
  const rng = mulberry32((Date.now() ^ Math.floor(Math.random() * 0xffffffff)) >>> 0);
  const weak = weakNodeScores(student);
  const all = K.questions.map((question) => ({
    question,
    level: NODE_MAP[question.nodeId]?.level || 'uni',
  }));
  const basicPool = all.filter((item) => item.level === 'sen').map((item) => item.question);
  const uniPool = all.filter((item) => item.level !== 'sen').map((item) => item.question);
  const usedQuestions = new Set<string>();
  const usedNodes = new Set<string>();

  function pick(pool: KQuestion[], count: number): KQuestion[] {
    const ranked = shuffled(pool, rng)
      .map((question) => ({
        question,
        priority: (weak[question.nodeId] || 0) + rng() * 18 + (usedNodes.has(question.nodeId) ? -12 : 0),
      }))
      .sort((a, b) => b.priority - a.priority);
    const picked: KQuestion[] = [];
    // 先尽量保证知识点不同
    for (const item of ranked) {
      if (picked.length >= count) break;
      if (usedQuestions.has(item.question.id) || usedNodes.has(item.question.nodeId)) continue;
      picked.push(item.question);
      usedQuestions.add(item.question.id);
      usedNodes.add(item.question.nodeId);
    }
    // 节点数量不够时，允许复用节点但不出重复题
    for (const item of ranked) {
      if (picked.length >= count) break;
      if (usedQuestions.has(item.question.id)) continue;
      picked.push(item.question);
      usedQuestions.add(item.question.id);
      usedNodes.add(item.question.nodeId);
    }
    return picked;
  }

  const basics = pick(basicPool, 3);
  const advanced = pick(uniPool, 1);
  const boss = pick(uniPool, 1);
  return [
    ...basics.map((question, index) => ({
      ...question,
      stage: 'basic' as const,
      stageLabel: `基础关 · ${index + 1}/3`,
      points: 10,
    })),
    ...advanced.map((question) => ({
      ...question,
      stage: 'advanced' as const,
      stageLabel: '进阶关',
      points: 15,
    })),
    ...boss.map((question) => ({
      ...question,
      stage: 'boss' as const,
      stageLabel: 'BOSS 关',
      points: 20,
    })),
  ];
}
