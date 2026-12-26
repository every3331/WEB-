<script setup lang="ts">
import { computed } from 'vue';
import { NODE_MAP } from '@/lib/knowledge';
import {
  evidenceOf,
  isResolved,
  masteryOf,
  pendingIds,
  type Issue,
  type PlanResult,
  type PlanStep,
  type ProbeRecord,
  type StudentState,
} from '@/lib/student';

const props = defineProps<{
  student: StudentState;
  plan: PlanResult;
}>();

const emit = defineEmits<{
  (e: 'open-map', nodeId: string): void;
  (e: 'ask', prompt: string, nodeId?: string): void;
  (e: 'practice', nodeId: string): void;
  (e: 'diagnose'): void;
  (e: 'reset'): void;
}>();

const pend = computed(() => pendingIds(props.student));
const mastered = computed(
  () => Object.values(props.student.evidence).filter((e) => e.ok >= 2).length,
);
const totalEv = computed(() =>
  Object.values(props.student.evidence).reduce((sum, e) => sum + e.n, 0),
);
const issues = computed(() =>
  [...props.student.issues]
    .filter((it) => !!NODE_MAP[it.nodeId])
    .sort(
      (a, b) =>
        Number(isResolved(props.student, a.nodeId)) - Number(isResolved(props.student, b.nodeId)) ||
        b.at - a.at,
    ),
);
const recentProbes = computed(() => props.student.probes.slice(-3).reverse());
const planMeta = computed(() =>
  props.plan.pending ? `${props.plan.pending} 个断点 → ${props.plan.steps.length} 步` : '等待断点',
);

function fmt(at: number) {
  const d = new Date(at);
  return `${String(d.getMonth() + 1).padStart(2, '0')} / ${String(d.getDate()).padStart(2, '0')}`;
}

function nodeCode(id: string): string {
  return NODE_MAP[id]?.code || '';
}

function nodeLabel(id: string): string {
  return NODE_MAP[id]?.label || id;
}

function askIssue(it: Issue) {
  const node = NODE_MAP[it.nodeId];
  if (!node) return;
  emit(
    'ask',
    `我在「${node.code} ${node.label}」上错了，错误类型是「${it.errorType}」。请先讲这个点最容易混淆的地方，再出一道能检验是否真正理解的题。`,
    it.nodeId,
  );
}

function askStep(step: PlanStep) {
  emit(
    'ask',
    `先补「${step.code} ${step.label}」：用最直白的话讲清定义，再给一道能检验我是否真正理解的题。`,
    step.id,
  );
}

function probeMeta(p: ProbeRecord): string {
  return `选了 ${p.picked} · 正确 ${p.answer} · ${p.correct ? '假设得到支持' : '假设需要复核'} · ${fmt(p.at)}`;
}

function confirmReset() {
  if (window.confirm('清空本机学习档案？此操作不可恢复。')) emit('reset');
}
</script>

<template>
  <div class="page-head">
    <div>
      <div class="eyebrow">STUDENT LEDGER · 学习档案与学习债</div>
      <h1 class="h1">错题不是列表，<em>是一笔待还的债</em></h1>
      <p class="lede">
        每一条错题都落到一个知识节点上；还债的方式只有一条：拿到 2 次正确证据。补课顺序由前置闭包 + 拓扑排序算出，不经过模型，可复现。
      </p>
    </div>
    <div class="head-aside">
      <div>本机浏览器保存 · 不上传</div>
      <div>无账号 · 无埋点</div>
    </div>
  </div>

  <div class="stat-row">
    <div class="stat">
      <div class="num">{{ pend.length }}</div>
      <div class="lab">待修复断点</div>
    </div>
    <div class="stat">
      <div class="num">{{ mastered }}</div>
      <div class="lab">已拿到 2 次正确证据</div>
    </div>
    <div class="stat">
      <div class="num">{{ totalEv }}</div>
      <div class="lab">累计作答次数</div>
    </div>
    <div class="stat">
      <div class="num">{{ student.probes.length }}</div>
      <div class="lab">诊断检验实验</div>
    </div>
  </div>

  <div class="ledger-grid">
    <section class="sheet">
      <div class="sheet-head">
        <h2 class="sheet-title">错题本</h2>
        <span class="sheet-meta">{{ issues.length }} 条记录</span>
      </div>

      <div v-if="issues.length === 0" class="empty-note">
        还没有错题。去「诊断台」贴一道错题，或在「题库」里做错一道，这里就会出现记录。
        <div style="margin-top: 14px">
          <button class="btn btn-primary btn-sm" type="button" @click="emit('diagnose')">去诊断台 →</button>
        </div>
      </div>
      <template v-else>
        <div
          v-for="it in issues"
          :key="it.nodeId"
          class="issue"
          :class="isResolved(student, it.nodeId) ? 'resolved' : 'broken'"
        >
          <div class="issue-mark">{{ isResolved(student, it.nodeId) ? '愈' : '断' }}</div>
          <div class="issue-main">
            <div class="issue-title">{{ nodeCode(it.nodeId) }} {{ nodeLabel(it.nodeId) }}</div>
            <div class="issue-meta">
              {{ it.errorType }} · 掌握度 {{ masteryOf(student, it.nodeId) }}% · 证据
              {{ evidenceOf(student, it.nodeId).ok }}/{{ evidenceOf(student, it.nodeId).n }} · {{ fmt(it.at) }}
            </div>
            <div class="issue-acts">
              <button class="btn btn-ghost btn-sm" type="button" @click="emit('open-map', it.nodeId)">
                地图定位
              </button>
              <button class="btn btn-ghost btn-sm" type="button" @click="emit('practice', it.nodeId)">
                做同类题
              </button>
              <button class="btn btn-ghost btn-sm" type="button" @click="askIssue(it)">问学伴</button>
            </div>
          </div>
        </div>
      </template>

      <template v-if="student.probes.length">
        <div class="report-sub">最近检验实验</div>
        <div
          v-for="(p, i) in recentProbes"
          :key="`${p.at}-${i}`"
          class="issue"
          style="padding: 8px 0"
        >
          <div
            class="issue-mark"
            :style="{ borderColor: p.correct ? 'var(--sage)' : 'var(--red)', color: p.correct ? 'var(--sage)' : 'var(--red)' }"
          >
            {{ p.correct ? '验' : '析' }}
          </div>
          <div class="issue-main">
            <div class="issue-title" style="font-size: 13px">{{ nodeCode(p.nodeId) }} {{ nodeLabel(p.nodeId) }}</div>
            <div class="issue-meta">{{ probeMeta(p) }}</div>
          </div>
        </div>
      </template>

      <div style="margin-top: 18px; display: flex; gap: 8px; flex-wrap: wrap">
        <button class="btn btn-ghost btn-sm" type="button" @click="confirmReset">清空本机档案</button>
      </div>
    </section>

    <section class="sheet">
      <div class="sheet-head">
        <h2 class="sheet-title">最短补课链</h2>
        <span class="sheet-meta">{{ planMeta }}</span>
      </div>

      <div v-if="plan.steps.length === 0" class="plan-empty">
        暂时没有待修复的知识点。<br />
        补课链只有在有断点时才出现——先诊断一道题，或做错一道题。
      </div>
      <template v-else>
        <div v-for="step in plan.steps" :key="step.id" class="plan-step">
          <div class="plan-no">{{ step.order }}</div>
          <div class="plan-main">
            <div class="plan-title">
              <span>{{ step.code }} {{ step.label }}</span>
              <span class="chip" :class="step.level === 'uni' ? 'blue' : 'red'" style="font-size: 10px">
                {{ step.level === 'sen' ? '高中' : '大学' }}
              </span>
              <span v-if="step.broken" class="chip red" style="font-size: 10px">断点</span>
              <span class="pl-meta">掌握 {{ step.mastery }}% · 证据 {{ step.evOk }}/{{ step.evN }}</span>
            </div>
            <div class="plan-why">{{ step.why }}</div>
            <div class="plan-acts">
              <button class="btn btn-ghost btn-sm" type="button" @click="emit('open-map', step.id)">
                地图定位
              </button>
              <button class="btn btn-ghost btn-sm" type="button" @click="emit('practice', step.id)">
                做这节题
              </button>
              <button class="btn btn-primary btn-sm" type="button" @click="askStep(step)">让学伴讲</button>
            </div>
          </div>
        </div>
        <div class="foot-note" style="margin-top: 16px">
          <span>算法：断点 → 前置闭包 → 拓扑深度 → 被依赖数</span>
          <span>模型只负责把话说清楚</span>
        </div>
      </template>
    </section>
  </div>
</template>
