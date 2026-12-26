<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue';
import PlotAid from '@/components/PlotAid.vue';
import { apiJson, messageOf } from '@/api/http';
import { useVisionUpload } from '@/composables/useVisionUpload';
import type { ByokMap } from '@/types';
import { K, NODE_MAP } from '@/lib/knowledge';
import { evidenceOf, type StudentState } from '@/lib/student';
import type { DiagnoseResult, Draft, Probe, ProbeResponse, Selection } from '@/types';

const props = defineProps<{
  draft: Draft;
  result: DiagnoseResult | null;
  busy: boolean;
  error: string | null;
  selection: Selection | null;
  visionSelection: Selection | null;
  hasVisionModel: boolean;
  byok: ByokMap;
  student: StudentState;
}>();

const emit = defineEmits<{
  (e: 'update:draft', value: Draft): void;
  (e: 'diagnose'): void;
  (e: 'reset'): void;
  (e: 'open-map', nodeId: string): void;
  (e: 'go-bank', nodeId: string): void;
  (e: 'ask', prompt: string, nodeId: string): void;
  (e: 'record-probe', correct: boolean, errorType: string, picked: string, answer: string): void;
}>();

const probeAnswer = ref<string | null>(null);
const extraProbe = ref<Probe | null>(null);
const extraProbeAnswer = ref<string | null>(null);
const probeRound = ref(1);
const probeBusy = ref(false);
const probeError = ref<string | null>(null);
let probeRequestSeq = 0;
const plotPanelOpen = ref(true);
const samples = K.samples.slice(0, 3);

const {
  image,
  busy: imgBusy,
  error: imgError,
  visionMeta,
  handleFile,
  clear: clearImage,
} = useVisionUpload({
  getDraft: () => props.draft,
  setDraft: (next) => emit('update:draft', next),
  getVisionSelection: () => props.visionSelection,
  getByok: () => props.byok,
});

function resetProbeState() {
  probeRequestSeq += 1;
  probeAnswer.value = null;
  extraProbe.value = null;
  extraProbeAnswer.value = null;
  probeRound.value = 1;
  probeBusy.value = false;
  probeError.value = null;
}

watch(
  () => props.result,
  () => {
    stopSpeaking();
    resetProbeState();
    plotPanelOpen.value = true;
  },
);

onBeforeUnmount(stopSpeaking);

watch(
  () => [props.draft.question, props.draft.work],
  () => {
    resetProbeState();
  },
);

const steps = computed(() => props.result?.data.steps || []);
const hypotheses = computed(() => props.result?.data.hypotheses || []);
const topCandidates = computed(() => (props.result?.candidates || []).slice(0, 5));
const probe = computed(() => props.result?.data.probe ?? null);
const activeProbe = computed(() => extraProbe.value ?? probe.value);
const activeProbeAnswer = computed(() => (extraProbe.value ? extraProbeAnswer.value : probeAnswer.value));
const probeEvidence = computed(() => {
  const current = props.result;
  return current ? evidenceOf(props.student, current.data.nodeId) : { ok: 0, n: 0 };
});
const canNextProbe = computed(
  () =>
    !!props.result &&
    props.result.source === 'model' &&
    !!activeProbe.value &&
    activeProbeAnswer.value !== null &&
    probeEvidence.value.ok < 2 &&
    probeRound.value < 3,
);
const nodeLevel = computed(() => NODE_MAP[props.result?.data.nodeId || '']?.level);
const workflowSteps = computed(() => props.result?.workflow?.steps || []);
const retrievalInfo = computed(() => props.result?.retrieval || null);
const retrievalHits = computed(() => (props.result?.retrieval?.hits || []).slice(0, 5));
const guardrails = computed(() => props.result?.guardrails || null);

const speaking = ref(false);
const speechSupported = typeof window !== 'undefined'
  && 'speechSynthesis' in window
  && typeof SpeechSynthesisUtterance !== 'undefined';

function stopSpeaking() {
  if (speechSupported) {
    try {
      window.speechSynthesis.cancel();
    } catch {
      /* 语音合成不可用时不影响诊断 */
    }
  }
  speaking.value = false;
}

function toggleSpeak() {
  const current = props.result;
  if (!speechSupported || !current) return;
  if (speaking.value) {
    stopSpeaking();
    return;
  }
  try {
    window.speechSynthesis.cancel();
    const node = NODE_MAP[current.data.nodeId];
    const label = current.citations?.label || node?.label || current.data.nodeId;
    const parts = [
      `诊断结果：${label}，错因类型：${current.data.errorType}。`,
      current.data.diagnosis,
      '分步订正：',
      ...steps.value.slice(0, 4).map((step, index) => `第${index + 1}步，${step}。`),
    ];
    const utterance = new SpeechSynthesisUtterance(parts.join('').slice(0, 1400));
    utterance.lang = 'zh-CN';
    utterance.rate = 1.03;
    utterance.pitch = 1;
    utterance.onend = () => { speaking.value = false; };
    utterance.onerror = () => { speaking.value = false; };
    speaking.value = true;
    window.speechSynthesis.speak(utterance);
  } catch {
    speaking.value = false;
  }
}

function statusMark(status: string): string {
  if (status === 'done') return '✓';
  if (status === 'model') return '●';
  if (status === 'local') return '▣';
  if (status === 'awaiting') return '◷';
  return '!';
}

const citation = computed(() => {
  const current = props.result;
  if (!current) return null;
  const node = NODE_MAP[current.data.nodeId];
  return {
    code: current.citations?.code || node?.code || '—',
    book: current.citations?.book || node?.book || '',
    label: current.citations?.label || node?.label || current.data.nodeId,
  };
});

function confidencePercent(): number {
  const value = Number(props.result?.data.confidence ?? 0);
  return Math.max(0, Math.min(100, Math.round(value * 100)));
}

function hypothesisWidth(p: number): string {
  return `${Math.max(4, Math.round(p * 100))}%`;
}

function applySample(index: number) {
  const sample = K.samples[index];
  if (!sample) return;
  emit('update:draft', { question: sample.text, work: sample.yourAnswer || '' });
}

function onQuestionInput(event: Event) {
  emit('update:draft', { ...props.draft, question: (event.target as HTMLTextAreaElement).value });
}

function onWorkInput(event: Event) {
  emit('update:draft', { ...props.draft, work: (event.target as HTMLTextAreaElement).value });
}

function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  if (file) void handleFile(file);
  input.value = '';
}

function clearAll() {
  emit('update:draft', { question: '', work: '' });
  clearImage();
  resetProbeState();
  emit('reset');
}

function resetAnother() {
  resetProbeState();
  emit('reset');
}

function probeClass(k: string): string {
  const currentProbe = activeProbe.value;
  const mine = activeProbeAnswer.value;
  if (!currentProbe || mine === null) return '';
  if (k === currentProbe.answer) return 'correct';
  if (k === mine) return 'wrong';
  return 'dim';
}

function answerProbe(k: string) {
  const current = props.result;
  const currentProbe = activeProbe.value;
  if (!current || !currentProbe || activeProbeAnswer.value !== null) return;
  if (extraProbe.value) {
    extraProbeAnswer.value = k;
  } else {
    probeAnswer.value = k;
  }
  emit('record-probe', k === currentProbe.answer, current.data.errorType, k, currentProbe.answer);
}

async function requestNextProbe() {
  const current = props.result;
  const currentProbe = activeProbe.value;
  const mine = activeProbeAnswer.value;
  if (!current || !currentProbe || mine === null || probeBusy.value) return;
  const seq = ++probeRequestSeq;
  probeBusy.value = true;
  probeError.value = null;
  try {
    const json = await apiJson<ProbeResponse>('/api/probe', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        question: props.draft.question,
        work: props.draft.work,
        nodeId: current.data.nodeId,
        errorType: current.data.errorType,
        hypotheses: hypotheses.value,
        previousProbe: currentProbe,
        previousAnswer: mine,
        previousCorrect: mine === currentProbe.answer,
        provider: props.selection?.provider || '',
        model: props.selection?.model || '',
        keys: { ...props.byok },
      }),
    });
    if (!json.probe) throw new Error('响应里没有新的检验题');
    if (seq !== probeRequestSeq) return;
    extraProbe.value = json.probe;
    extraProbeAnswer.value = null;
    probeRound.value += 1;
  } catch (error) {
    if (seq === probeRequestSeq) {
      probeError.value = messageOf(error, '下一道检验题生成失败，请稍后再试');
    }
  } finally {
    if (seq === probeRequestSeq) probeBusy.value = false;
  }
}

function askTutor() {
  const current = props.result;
  if (!current) return;
  const node = NODE_MAP[current.data.nodeId];
  const code = current.citations?.code || node?.code || '';
  const label = current.citations?.label || node?.label || current.data.nodeId;
  emit(
    'ask',
    `请讲讲「${code} ${label}」：这道题我到底错在哪一步，再出一道能检验的题。`,
    current.data.nodeId,
  );
}
</script>

<template>
  <div class="diag-grid">
    <!-- 左：投递错题 -->
    <section class="sheet">
      <div class="sheet-head">
        <h2 class="sheet-title">投递一道做错的题</h2>
        <span class="sheet-meta">FORM · 01 / 诊断台</span>
      </div>
      <div class="sheet-tape" aria-hidden="true">错题不是判决书 · 是待检验的假设</div>

      <div class="samples">
        <button
          v-for="(s, i) in samples"
          :key="i"
          class="sample-chip"
          type="button"
          @click="applySample(i)"
        >
          {{ s.chip }}
        </button>
      </div>

      <div class="field-label">
        <b>题目</b>
        <span>粘贴题干，或拍照识别</span>
      </div>
      <textarea
        class="textarea"
        :value="draft.question"
        placeholder="例如：求极限 lim(x→0) sinx / x。"
        spellcheck="false"
        @input="onQuestionInput"
      />

      <div class="field-label" style="margin-top: 14px">
        <b>我的写法</b>
        <span>关键步骤写出来，诊断才落得到具体那一步</span>
      </div>
      <textarea
        class="textarea small"
        :value="draft.work"
        placeholder="例如：0/0 型，用洛必达，上下分别求导得 cosx/1，代入 x=0 得 1。"
        spellcheck="false"
        @input="onWorkInput"
      />

      <div class="upload-row">
        <label class="btn btn-ghost btn-sm file-btn">
          {{ imgBusy ? '识别中…' : '拍照 / 上传题目' }}
          <input
            type="file"
            accept="image/png,image/jpeg,image/webp"
            @change="onFileChange"
          />
        </label>
        <img v-if="image" class="thumb" :src="image" alt="题目图片预览" />
        <span class="upload-note">
          <template v-if="hasVisionModel">
            <template v-if="imgBusy">视觉模型读题中…</template>
            <template v-else-if="visionMeta">视觉读题：{{ visionMeta.provider || '视觉模型' }}{{ visionMeta.model ? ' · ' + visionMeta.model : '' }} · 已回填</template>
            <template v-else>视觉模型读题，手写公式也能认</template>
          </template>
          <template v-else>未配置视觉模型时请直接粘贴文字</template>
        </span>
      </div>
      <div v-if="imgError" class="form-error">{{ imgError }}</div>

      <div class="actions">
        <button
          class="btn btn-primary"
          type="button"
          :disabled="busy || draft.question.trim().length < 4"
          @click="emit('diagnose')"
        >
          {{ busy ? '诊断中…' : '开始诊断' }} <span class="arrow">→</span>
        </button>
        <button class="btn btn-ghost btn-sm" type="button" @click="clearAll">清空</button>
        <span class="shortcut">Ctrl / ⌘ + Enter</span>
      </div>
      <div v-if="error" class="form-error">{{ error }}</div>
    </section>

    <!-- 右：诊断意见书 -->
    <section class="sheet">
      <div class="sheet-head">
        <h2 class="sheet-title">诊断意见书</h2>
        <span class="sheet-meta">REPORT · 02 / 证据链</span>
      </div>

      <div v-if="busy && !result" class="loading-card">
        <div class="loading-line" />
        <span>正在召回候选题点，逐条比对你的写法…</span>
      </div>

      <div v-if="!busy && !result" class="report-empty">
        <div class="seal-big">见</div>
        <h3>这里会给出诊断意见书</h3>
        <p>先召回最可能的 10 个知识点，再让模型在候选里选一个；越界就回落本地引擎。每条结论都要能点回图谱。</p>
      </div>

      <div
        v-if="result"
        :key="`${result.data.nodeId}-${result.latencyMs}`"
        class="report-anim"
      >
        <div class="report-top">
          <span class="report-id">
            DJ · {{ result.data.nodeId.toUpperCase() }} ·
            {{ result.cached ? '缓存' : ((result.latencyMs || 0) / 1000).toFixed(1) + 's' }}
          </span>
          <span class="stamp">{{ result.source === 'model' ? '模型诊断' : '本地诊断' }}</span>
        </div>

        <div class="ai-method-ribbon">
          <span class="ai-method-ribbon__badge">EVIDENCE-GATED</span>
          <div class="ai-method-ribbon__copy">
            <b>{{ result.workflow?.methodName || '证据门控诊断环' }}</b>
            <small>{{ result.workflow?.tagline || 'Recall → Constrain → Hypothesize → Probe → Evidence' }}</small>
          </div>
          <span class="ai-method-ribbon__engine">{{ result.source === 'model' ? 'MODEL' : 'LOCAL' }}</span>
        </div>

        <div v-if="workflowSteps.length" class="ai-workflow" aria-label="AI 诊断工作流">
          <div
            v-for="(step, i) in workflowSteps"
            :key="step.key"
            class="ai-workflow__step"
            :class="[`is-${step.status}`, { 'is-awaiting': step.key === 'evidence' }]"
            :title="`${step.title} · ${step.kind}：${step.detail}`"
          >
            <span class="ai-workflow__no">{{ String(i + 1).padStart(2, '0') }}</span>
            <b>{{ step.title }}</b>
            <small>{{ step.kind }}</small>
            <span class="ai-workflow__status">{{ statusMark(step.status) }}</span>
          </div>
        </div>

        <div v-if="guardrails" class="ai-guardrail">
          <span class="ai-guardrail__label">AI 可控性</span>
          <span class="ai-guardrail__chip">候选强约束</span>
          <span class="ai-guardrail__chip">错因枚举</span>
          <span v-if="guardrails.schemaValidated" class="ai-guardrail__chip">Schema 校验</span>
          <span class="ai-guardrail__chip">规则写证据</span>
          <span class="ai-guardrail__chip">Prompt 注入防护</span>
          <span class="ai-guardrail__chip is-ok">本地兜底可用</span>
        </div>

        <div class="report-node">
          <div class="report-code">{{ citation?.code || '—' }} · {{ citation?.book || '' }}</div>
          <h3 class="report-label">
            {{ citation?.label || result.data.nodeId }}
            <small>{{ result.data.errorType }}</small>
          </h3>
        </div>

        <div class="report-tags">
          <span class="chip" :class="nodeLevel === 'uni' ? 'blue' : 'red'">
            {{ nodeLevel === 'sen' ? '高中' : '大学' }}
          </span>
          <span class="chip red">
            {{
              result.data.verdict === 'right'
                ? '过程正确'
                : result.data.verdict === 'wrong'
                  ? '过程有误'
                  : '待判'
            }}
          </span>
          <span v-if="result.source === 'model'" class="chip sage">
            {{ result.providerLabel || result.provider || '模型' }}
            <template v-if="result.model"> · {{ result.model }}</template>
          </span>
          <span v-else class="chip">规则引擎 · 不调用外部模型</span>
          <span v-if="result.fallbackReason" class="chip" :title="result.fallbackReason">已回落</span>
        </div>

        <div class="conf">
          <span class="sheet-meta">置信</span>
          <div class="conf-track">
            <div class="conf-fill" :style="{ width: `${confidencePercent()}%` }" />
          </div>
          <span class="conf-num">{{ confidencePercent() }}%</span>
        </div>

        <p class="report-text">{{ result.data.diagnosis }}</p>

        <div class="report-sub">分步订正</div>
        <ol class="steps">
          <li v-for="(step, i) in steps" :key="i">{{ step }}</li>
        </ol>

        <div v-if="result.data.trap" class="trap-box">
          <b>最容易错</b>
          <span>{{ result.data.trap }}</span>
        </div>

        <div class="next-row">
          <button class="next-btn" type="button" @click="emit('open-map', result.data.nodeId)">
            去图谱看断点 →
          </button>
          <button class="next-btn" type="button" @click="emit('go-bank', result.data.nodeId)">
            做同类题 →
          </button>
          <button class="next-btn" type="button" @click="askTutor">问学伴 →</button>
          <button class="next-btn" type="button" @click="plotPanelOpen = !plotPanelOpen">
            画图辅助 {{ plotPanelOpen ? '↑' : '↓' }}
          </button>
          <button
            v-if="speechSupported"
            class="next-btn"
            :class="{ 'is-speaking': speaking }"
            type="button"
            :title="speaking ? '停止语音朗读' : '用浏览器语音合成朗读诊断'"
            @click="toggleSpeak"
          >
            {{ speaking ? '停止朗读 ■' : '朗读诊断 ♪' }}
          </button>
          <button class="next-btn" type="button" @click="resetAnother">再诊断一道 →</button>
        </div>

        <div class="evidence">
          <div class="evidence-head">
            <span class="evidence-title">证据链 · 为什么是它</span>
            <span class="source-note">{{ result.source === 'model' ? 'retrieval + LLM' : 'keyword retrieval' }}</span>
          </div>

          <div v-if="hypotheses.length" class="hyp">
            <div
              v-for="(h, i) in hypotheses"
              :key="`${h.nodeId}-${i}`"
              class="hyp-row"
              :class="{ lead: i === 0 }"
              :title="h.evidence"
            >
              <span class="hyp-name">
                {{ NODE_MAP[h.nodeId] ? `${NODE_MAP[h.nodeId].code} ${NODE_MAP[h.nodeId].label}` : h.nodeId }}
              </span>
              <div class="hyp-bar"><i :style="{ width: hypothesisWidth(h.p) }" /></div>
              <span class="hyp-p">{{ Math.round(h.p * 100) }}%</span>
            </div>
            <div class="probe-result" style="margin-top: 4px">
              {{ hypotheses[0]?.evidence }}
            </div>
          </div>

          <div v-if="activeProbe" class="probe">
            <div class="probe-head">
              <span class="probe-title">假设检验 · 第 {{ probeRound }} 轮</span>
              <span class="source-note">答对 = 证据 +1</span>
            </div>
            <div class="probe-stem">{{ activeProbe.stem }}</div>
            <div class="probe-opts">
              <button
                v-for="o in activeProbe.options"
                :key="o.k"
                type="button"
                class="probe-opt"
                :class="probeClass(o.k)"
                :disabled="activeProbeAnswer !== null"
                @click="answerProbe(o.k)"
              >
                <span class="k">{{ o.k }}</span><span>{{ o.t }}</span>
              </button>
            </div>
            <div v-if="activeProbeAnswer !== null" class="probe-result">
              <b>{{ activeProbeAnswer === activeProbe.answer ? '判断正确。' : '判断有误。' }}</b>
              {{ activeProbe.hint || '回到定义式再核对一遍。' }} 当前证据：{{ probeEvidence.ok }}/{{ probeEvidence.n }}。
            </div>
            <div v-else class="probe-result" style="color: var(--ink-3)">
              不必重做原题——这道题只用来区分「概念没建立」还是「步骤跳了」。
            </div>
            <div v-if="activeProbeAnswer !== null && canNextProbe" class="probe-next">
              <button class="btn btn-ghost btn-sm" type="button" :disabled="probeBusy" @click="requestNextProbe">
                {{ probeBusy ? '正在生成下一道检验题…' : '再检验一轮 →' }}
              </button>
              <span class="source-note">用新一轮判别题继续验证，直到证据 2/2</span>
            </div>
            <div v-if="probeError" class="form-error" role="alert">{{ probeError }}</div>
          </div>

          <div class="retrieval retrieval--rag">
            <div class="rag-head">
              <span class="figure-caption">检索增强 · RAG 证据</span>
              <span class="rag-method">{{ retrievalInfo?.methodLabel || '结构化检索增强 · Graph-RAG' }}</span>
            </div>
            <p class="rag-desc">
              {{ retrievalInfo?.description || '关键词/同义词/题型信号召回 + 教材片段 + 先修图上下文；模型只在 Top-K 候选内生成，越界即拒绝。' }}
            </p>
            <div v-if="retrievalInfo" class="rag-metrics">
              <span>语料 {{ retrievalInfo.corpusNodes }} 节点</span>
              <span>Top-{{ retrievalInfo.topK }}</span>
              <span>命中 {{ retrievalInfo.returned }} 条</span>
              <span>TopScore {{ retrievalInfo.topScore.toFixed(2) }}</span>
            </div>
            <div v-if="retrievalInfo?.queryTerms?.length" class="rag-terms">
              <span v-for="term in retrievalInfo.queryTerms.slice(0, 6)" :key="term">{{ term }}</span>
            </div>

            <template v-if="retrievalHits.length">
              <div v-for="(hit, i) in retrievalHits" :key="hit.id" class="rag-hit">
                <div class="rag-hit__main">
                  <span class="rag-rank">{{ i + 1 }}</span>
                  <span class="r-code">{{ hit.code }}</span>
                  <span class="r-label">{{ hit.label }}</span>
                  <span class="r-score">{{ hit.score.toFixed(2) }}</span>
                </div>
                <div class="rag-hit__meta">
                  <span v-for="term in hit.matched.slice(0, 3)" :key="term" class="rag-term">{{ term }}</span>
                  <span class="rag-source">{{ hit.sourceLabel }}</span>
                  <span v-if="hit.neighbors.length" class="rag-neighbor" :title="hit.neighbors.join(' / ')">{{ hit.neighbors[0] }}</span>
                </div>
                <div v-if="hit.snippets.length" class="rag-snippet">{{ hit.snippets[0] }}</div>
              </div>
            </template>
            <template v-else>
              <div v-for="c in topCandidates" :key="c.id" class="retrieval-row">
                <span class="r-code">{{ c.code }}</span>
                <span class="r-label">{{ c.label }}</span>
                <span class="r-score">{{ c.score.toFixed(1) }}</span>
              </div>
            </template>
          </div>
        </div>

        <PlotAid
          v-model:open="plotPanelOpen"
          :node-id="result.data.nodeId"
          :stem="draft.question"
        />
      </div>
    </section>
  </div>
</template>
