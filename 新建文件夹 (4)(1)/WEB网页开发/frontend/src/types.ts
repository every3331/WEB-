export interface ModelDefClient {
  id: string;
  label: string;
  vision?: boolean;
  reasoning?: boolean;
  note?: string;
}

export interface ProviderInfo {
  id: string;
  label: string;
  note?: string;
  available: boolean;
  custom?: boolean;
  models: ModelDefClient[];
}

export interface Selection {
  provider: string;
  model: string;
}

export interface ModelsResponse {
  ok: boolean;
  localEngine: boolean;
  providers: ProviderInfo[];
  default: Selection | null;
}

export interface Hypothesis {
  nodeId: string;
  errorType: string;
  p: number;
  evidence: string;
}

export interface Probe {
  stem: string;
  options: { k: string; t: string }[];
  answer: string;
  hint?: string;
}

export type DiagnosisVerdict = 'right' | 'wrong' | 'unclear';

export interface DiagnosisData {
  nodeId: string;
  errorType: string;
  confidence: number;
  verdict: DiagnosisVerdict;
  diagnosis: string;
  steps: string[];
  trap: string;
  next?: string[];
  hypotheses?: Hypothesis[];
  probe?: Probe;
}

export interface CandidateInfo {
  id: string;
  label: string;
  code: string;
  level: string;
  prereq: string;
  score: number;
  levelLabel: string;
  intro: string;
  tips: string[];
}

export interface Citation {
  nodeId: string;
  label: string;
  code: string;
  book: string;
  chapter: string;
  one: string;
  pts: string[];
  trap: string;
  tips: string[];
}

export interface RetrievalHit {
  id: string;
  label: string;
  code: string;
  level: string;
  levelLabel: string;
  score: number;
  source: string;
  sourceLabel: string;
  prereq: string;
  matched: string[];
  snippets: string[];
  neighbors: string[];
}

export interface RetrievalTrace {
  method: string;
  methodLabel: string;
  description: string;
  corpusNodes: number;
  topK: number;
  returned: number;
  topScore: number;
  queryTerms: string[];
  hits: RetrievalHit[];
}

export interface WorkflowStep {
  key: string;
  title: string;
  kind: string;
  detail: string;
  status: string;
  metrics?: Record<string, unknown>;
}

export interface WorkflowInfo {
  method: string;
  methodName: string;
  tagline: string;
  engine: string;
  retrievalMethod: string;
  constraintChecked: boolean;
  fallback: boolean;
  steps: WorkflowStep[];
}

export interface GuardrailsInfo {
  candidateConstrained: boolean;
  enumValidated: boolean;
  schemaValidated: boolean;
  localFallback: boolean;
  fallbackReason?: string;
  retrievalMethod: string;
  topK: number;
  evidenceWritesByRulesOnly: boolean;
  promptInjectionGuard: boolean;
}

export interface DiagnoseResult {
  ok: boolean;
  source: 'model' | 'local-engine';
  provider: string | null;
  providerLabel?: string;
  model: string | null;
  data: DiagnosisData;
  candidates: CandidateInfo[];
  citations: Citation;
  latencyMs: number;
  fallbackReason?: string;
  cached?: boolean;
  retrieval?: RetrievalTrace;
  workflow?: WorkflowInfo;
  guardrails?: GuardrailsInfo;
}

export interface VisionResponse {
  ok: boolean;
  question: string;
  work: string;
  provider?: string;
  model?: string;
}

export interface ProbeResponse {
  ok: boolean;
  source: 'model' | 'local-engine';
  provider: string | null;
  providerLabel?: string;
  model: string | null;
  probe: Probe;
  latencyMs: number;
  cached?: boolean;
  fallbackReason?: string;
}

export interface ChatMessage {
  role: 'user' | 'assistant';
  content: string;
}

export interface ToolCallView {
  id: string;
  name: string;
  input: unknown;
  output?: unknown;
  done: boolean;
}

export interface Draft {
  question: string;
  work: string;
}

export interface Seed {
  id: number;
  text: string;
  nodeId?: string;
}

/** 浏览器端自带密钥（BYOK）映射：providerId -> 用户 Key；只保存在本机 localStorage。 */
export type ByokMap = Record<string, string>;
