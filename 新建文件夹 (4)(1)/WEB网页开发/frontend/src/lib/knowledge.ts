import knowledgeJson from '../data/knowledge.json';
import papersJson from '../data/papers.json';

export type Level = 'sen' | 'uni';

export interface KNode {
  id: string;
  label: string;
  level: Level;
  book: string;
  chapter: string;
  code: string;
  prereq: string;
  kw: string[];
  m?: number;
  chKey?: string;
}

export interface KEdge {
  0: string;
  1: string;
  2: number;
  length?: number;
}

export interface KPlotMark {
  x: number;
  y?: number;
  kind?: string;
  label?: string;
}

export interface KPlot {
  expr?: string;
  range?: [number, number];
  deriv?: boolean;
  tangent?: { x: number; slope?: number };
  marks?: KPlotMark[];
}

export interface KQuestion {
  id: string;
  nodeId: string;
  errorType: string;
  stem: string;
  options: { k: string; t: string }[];
  answer: string;
  why?: Record<string, string>;
  steps: string[];
  plot?: KPlot;
}

export interface KSample {
  chip: string;
  text: string;
  right: boolean;
  yourAnswer: string;
  rightAnswer: string;
  reason: string;
  steps: string[];
  plot?: KPlot;
}

export interface KProbe {
  nodeId: string;
  why: string;
  stem: string;
  options: { k: string; t: string }[];
  answer: string;
  hint: string;
}

export interface KIntro {
  brief?: boolean;
  one: string;
  pts?: string[];
  trap?: string;
}

export interface Knowledge {
  meta: { textbook: string; nodeCount: number; edgeCount: number; questionCount: number; exportedAt?: string };
  levels: { key: string; name: string; full: string }[];
  errorTypes: Record<string, string[]>;
  allTypes: string[];
  nodes: KNode[];
  edges: KEdge[];
  chapters: { key: string; name: string; book: string; level: Level; order: number; nodes: string[] }[];
  samples: KSample[];
  variants: Record<string, { stem: string; options: { k: string; t: string }[]; answer: string; hint: string; steps: string[] }>;
  probes: Record<string, KProbe>;
  evalSet: { q: string; node: string }[];
  questions: KQuestion[];
  intros: Record<string, KIntro | null>;
  teach: Record<string, { t: string; d: string; tag: string; q: string }[]>;
  tips: Record<string, string[]>;
}

export interface PaperQuestion {
  no: number;
  score: number;
  stem: string;
  nodeId?: string;
  options?: { k: string; t: string }[];
  answer: string;
  steps?: string[];
  plot?: KPlot;
  baby?: { ask: string; idea: string; steps?: string[]; trap: string };
}

export interface Paper {
  id: string;
  year: number;
  region: string;
  subject: string;
  title: string;
  source: string;
  minutes: number;
  total: number;
  choice: PaperQuestion[];
  big: PaperQuestion[];
  objective?: PaperQuestion[];
}

export const K = knowledgeJson as unknown as Knowledge;
export const PAPERS = (papersJson as unknown as { papers: Paper[] }).papers;

export const NODE_MAP: Record<string, KNode> = Object.fromEntries(K.nodes.map((n) => [n.id, n]));
export const NODES = K.nodes;

/** 顶层前置深度：根为 0 */
export function depthOf(id: string, memo: Record<string, number> = {}): number {
  if (memo[id] !== undefined) return memo[id];
  const n = NODE_MAP[id];
  if (!n || !n.prereq || !NODE_MAP[n.prereq]) return (memo[id] = 0);
  return (memo[id] = depthOf(n.prereq, memo) + 1);
}

export function ancestorsOf(id: string, limit = 20): KNode[] {
  const out: KNode[] = [];
  let cur = NODE_MAP[id]?.prereq;
  let guard = 0;
  while (cur && NODE_MAP[cur] && guard++ < limit) {
    out.push(NODE_MAP[cur]);
    cur = NODE_MAP[cur].prereq;
  }
  return out;
}

export function childrenOf(id: string): KNode[] {
  return NODES.filter((n) => n.prereq === id);
}

export function labelOf(id: string): string {
  return NODE_MAP[id]?.label || id;
}

export function codeOf(id: string): string {
  return NODE_MAP[id]?.code || '';
}

export function fullName(id: string): string {
  const n = NODE_MAP[id];
  return n ? `${n.code} ${n.label}` : id;
}

export function questionsForNode(nodeId: string): KQuestion[] {
  return K.questions.filter((q) => q.nodeId === nodeId);
}

export function questionsForAncestors(nodeId: string): KQuestion[] {
  const ids = new Set([nodeId, ...ancestorsOf(nodeId).map((n) => n.id)]);
  return K.questions.filter((q) => ids.has(q.nodeId));
}

export function probeForNode(nodeId: string): KProbe | null {
  return K.probes[nodeId] || null;
}
