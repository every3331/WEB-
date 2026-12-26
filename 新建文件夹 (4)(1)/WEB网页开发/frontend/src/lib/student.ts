import { NODE_MAP, depthOf } from './knowledge';

export interface PlanHooks {
  masteryOf: (id: string) => number;
  evidenceOf: (id: string) => { ok: number; n: number };
}

export interface PlanStep {
  order: number;
  id: string;
  code: string;
  label: string;
  level: string;
  book: string;
  mastery: number;
  evOk: number;
  evN: number;
  why: string;
  broken: boolean;
}

export interface PlanResult {
  steps: PlanStep[];
  pending: number;
  reason: 'ok' | 'empty' | 'no-data';
}

/** 前置闭包 → 拓扑深度排序 → 取前 N 步（不使用模型，可复现） */
export function buildPlan(pendingIds: string[], hooks: PlanHooks, maxSteps = 6): PlanResult {
  const map = NODE_MAP as Record<string, { prereq: string; code: string; label: string; level: string; book: string }>;
  const pend = (pendingIds || []).filter((id) => !!map[id]);
  if (!pend.length) return { steps: [], pending: 0, reason: 'empty' };

  const need: Record<string, { id: string; count: number; broken: boolean }> = {};
  pend.forEach((id) => {
    let cur = id;
    let guard = 0;
    while (cur && map[cur] && guard++ < 14) {
      const n = map[cur];
      const m = hooks.masteryOf(cur);
      const isBroken = pend.includes(cur);
      if (isBroken || (typeof m === 'number' && m < 70)) {
        if (!need[cur]) need[cur] = { id: cur, count: 0, broken: false };
        need[cur].count++;
        if (isBroken) need[cur].broken = true;
      }
      cur = n.prereq;
    }
  });

  const memo: Record<string, number> = {};
  const list = Object.keys(need)
    .map((id) => ({ id, depth: depthOf(id, memo), count: need[id].count, broken: need[id].broken }))
    .sort((a, b) => a.depth - b.depth || b.count - a.count)
    .slice(0, maxSteps || 6);

  return {
    pending: pend.length,
    reason: 'ok',
    steps: list.map((x, i) => {
      const n = map[x.id];
      const m = hooks.masteryOf(x.id);
      const ev = hooks.evidenceOf(x.id) || { ok: 0, n: 0 };
      let why: string;
      if (i === 0 && x.depth === 0) why = '这条链的地基，先把它的定义过一遍';
      else if (x.count >= 2) why = `它同时是 ${x.count} 个断点的前置，补它最划算`;
      else if (x.broken) why = '你在这条链上确实断过，必须回补';
      else why = '它是后续内容的前置，掌握度还差一截';
      return {
        order: i + 1,
        id: x.id,
        code: n.code,
        label: n.label,
        level: n.level,
        book: n.book,
        mastery: m,
        evOk: ev.ok,
        evN: ev.n,
        why,
        broken: x.broken,
      };
    }),
  };
}

export interface Evidence {
  ok: number;
  n: number;
}

export interface Issue {
  nodeId: string;
  errorType: string;
  at: number;
}

export interface StudentLog {
  kind: 'diagnose' | 'correct' | 'wrong' | 'probe';
  nodeId: string;
  at: number;
}

export interface ProbeRecord {
  nodeId: string;
  picked: string;
  answer: string;
  correct: boolean;
  at: number;
}

export interface StudentState {
  issues: Issue[];
  evidence: Record<string, Evidence>;
  log: StudentLog[];
  probes: ProbeRecord[];
}

export const STUDENT_KEY = 'dongjian.student.v2';

export function emptyState(): StudentState {
  return { issues: [], evidence: {}, log: [], probes: [] };
}

function validNumber(value: unknown, fallback: number): number {
  return typeof value === 'number' && Number.isFinite(value) ? value : fallback;
}

export function loadStudent(): StudentState {
  if (typeof window === 'undefined') return emptyState();
  try {
    const raw = window.localStorage.getItem(STUDENT_KEY);
    if (!raw) return emptyState();
    const parsed = JSON.parse(raw) as Partial<StudentState>;
    const issues: Issue[] = Array.isArray(parsed.issues)
      ? parsed.issues
          .filter((i): i is Issue => !!i && typeof i.nodeId === 'string')
          .map((i) => ({
            nodeId: i.nodeId,
            errorType: typeof i.errorType === 'string' && i.errorType ? i.errorType : '待确认',
            at: validNumber(i.at, 0),
          }))
      : [];
    const evidence: Record<string, Evidence> = {};
    if (parsed.evidence && typeof parsed.evidence === 'object') {
      for (const [id, ev] of Object.entries(parsed.evidence)) {
        if (ev && typeof ev === 'object') {
          const source = ev as Partial<Evidence>;
          evidence[id] = {
            ok: Math.max(0, validNumber(source.ok, 0)),
            n: Math.max(0, validNumber(source.n, 0)),
          };
        }
      }
    }
    const log = Array.isArray(parsed.log)
      ? parsed.log
          .filter((item): item is StudentLog => !!item && typeof item.nodeId === 'string')
          .slice(-100)
      : [];
    const probes = Array.isArray(parsed.probes)
      ? parsed.probes
          .filter((item): item is ProbeRecord => !!item && typeof item.nodeId === 'string')
          .slice(-50)
      : [];
    return { issues, evidence, log, probes };
  } catch {
    return emptyState();
  }
}

export function saveStudent(state: StudentState) {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(STUDENT_KEY, JSON.stringify(state));
  } catch {
    /* 存储满了或隐私模式：保持内存态 */
  }
}

export function masteryOf(state: StudentState, id: string): number {
  const e = state.evidence[id];
  /* 「掌握」以 2 次正确证据为满格：1/1 只是 50%，不是 100% */
  if (e && e.n > 0) return Math.min(100, Math.round((e.ok / Math.max(2, e.n)) * 100));
  return NODE_MAP[id]?.m ?? 55;
}

export function evidenceOf(state: StudentState, id: string): Evidence {
  return state.evidence[id] || { ok: 0, n: 0 };
}

export function isResolved(state: StudentState, id: string): boolean {
  const e = state.evidence[id];
  return !!e && e.ok >= 2;
}

export function isPending(state: StudentState, id: string): boolean {
  return !!state.issues.find((i) => i.nodeId === id) && !isResolved(state, id);
}

export function pendingIds(state: StudentState): string[] {
  const ids = Array.from(new Set(state.issues.map((i) => i.nodeId))).filter((id) => NODE_MAP[id] && !isResolved(state, id));
  return ids;
}

export function addIssue(state: StudentState, nodeId: string, errorType: string): StudentState {
  if (!NODE_MAP[nodeId]) return state;
  const next = state.issues.filter((i) => i.nodeId !== nodeId);
  next.unshift({ nodeId, errorType: errorType || '待确认', at: Date.now() });
  return { ...state, issues: next.slice(0, 40), log: [...state.log.slice(-99), { kind: 'diagnose', nodeId, at: Date.now() }] };
}

export function recordAnswer(state: StudentState, nodeId: string, correct: boolean, errorType?: string): StudentState {
  if (!NODE_MAP[nodeId]) return state;
  const prev = state.evidence[nodeId] || { ok: 0, n: 0 };
  const nextEv: Evidence = { ok: prev.ok + (correct ? 1 : 0), n: prev.n + 1 };
  const evidence = { ...state.evidence, [nodeId]: nextEv };
  let issues = state.issues;
  if (!correct) {
    issues = state.issues.filter((i) => i.nodeId !== nodeId);
    issues.unshift({ nodeId, errorType: errorType || '待确认', at: Date.now() });
  }
  const log = [...state.log.slice(-99), { kind: correct ? ('correct' as const) : ('wrong' as const), nodeId, at: Date.now() }];
  return { ...state, issues: issues.slice(0, 40), evidence, log };
}

/** 诊断实验：记录「假设 → 检验题 → 结果」，同时更新证据 */
export function recordProbe(
  state: StudentState,
  nodeId: string,
  picked: string,
  answer: string,
  correct: boolean,
  errorType: string,
): StudentState {
  const base = recordAnswer(state, nodeId, correct, errorType);
  const next = [...(base.probes || []).slice(-49), { nodeId, picked, answer, correct, at: Date.now() }];
  return { ...base, probes: next };
}

/** 某个节点的掌握度只由证据驱动：0/0 时用图谱默认值 */
export function planFor(state: StudentState): PlanResult {
  return buildPlan(pendingIds(state), {
    masteryOf: (id) => masteryOf(state, id),
    evidenceOf: (id) => evidenceOf(state, id),
  });
}

export function resetStudent(): StudentState {
  if (typeof window !== 'undefined') {
    try {
      window.localStorage.removeItem(STUDENT_KEY);
    } catch {
      /* ignore */
    }
  }
  return emptyState();
}
