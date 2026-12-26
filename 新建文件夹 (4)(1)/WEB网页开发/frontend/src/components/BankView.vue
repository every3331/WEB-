<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import PlotAid from '@/components/PlotAid.vue';
import { K, NODE_MAP, fullName, labelOf, type KQuestion } from '@/lib/knowledge';
import { pendingIds, type StudentState } from '@/lib/student';

const props = defineProps<{
  student: StudentState;
  initialNode: string | null;
}>();

const emit = defineEmits<{
  (e: 'answer', nodeId: string, correct: boolean, errorType: string): void;
  (e: 'ask', prompt: string, nodeId: string): void;
  (e: 'open-map', nodeId: string): void;
}>();

const filter = ref(props.initialNode || 'all');
const picked = ref<Record<string, string>>({});
const plotOpen = ref<Record<string, boolean>>({});

watch(
  () => props.initialNode,
  (node) => {
    if (node) filter.value = node;
  },
);

const pending = computed(() => pendingIds(props.student));
const withPlotCount = computed(() => K.questions.filter((q) => q.plot).length);
const filtered = computed(() => {
  if (filter.value === 'all') return K.questions;
  return K.questions.filter((q) => q.nodeId === filter.value);
});

function answer(q: KQuestion, k: string) {
  if (picked.value[q.id]) return;
  picked.value = { ...picked.value, [q.id]: k };
  emit('answer', q.nodeId, k === q.answer, q.errorType);
}

function optionClass(q: KQuestion, k: string): string {
  const mine = picked.value[q.id];
  if (!mine) return '';
  if (k === q.answer) return 'ok';
  if (mine === k) return 'bad';
  return 'dim';
}

function isCorrect(q: KQuestion): boolean {
  return picked.value[q.id] === q.answer;
}

function whyFor(q: KQuestion): string | null {
  const mine = picked.value[q.id];
  if (!mine || mine === q.answer || !q.why) return null;
  return q.why[mine] || null;
}

function formatNo(index: number): string {
  return String(index + 1).padStart(2, '0');
}

function countForNode(nodeId: string): number {
  return K.questions.filter((q) => q.nodeId === nodeId).length;
}

function askVariant(q: KQuestion) {
  emit(
    'ask',
    `就「${fullName(q.nodeId)}」这个知识点，再给我出一道能检验是否真正理解的题，不要给答案。`,
    q.nodeId,
  );
}
</script>

<template>
  <div class="page-head">
    <div>
      <div class="eyebrow">PRACTICE ARCHIVE · 证据只认做对</div>
      <h1 class="h1">做一道，<em>留一条证据</em></h1>
      <p class="lede">
        答对一次只记 1 条证据，同一知识点累计 2 次正确才愈合；答错自动进错题本。题目按知识点编号归档，做错的题会告诉你错在哪个选项。
      </p>
    </div>
    <div class="head-aside">
      <div>{{ K.questions.length }} 道精选题 · {{ withPlotCount }} 道带函数图 · 全部可画图</div>
      <div>待修复节点优先</div>
    </div>
  </div>

  <div class="bank-toolbar">
    <button type="button" class="chip" :class="{ on: filter === 'all' }" @click="filter = 'all'">
      全部
    </button>
    <button
      v-for="id in pending.slice(0, 6)"
      :key="id"
      type="button"
      class="chip red"
      :class="{ on: filter === id }"
      @click="filter = id"
    >
      {{ fullName(id) }}
    </button>
    <select v-model="filter" class="model-select" aria-label="按知识点筛选">
      <option value="all">按知识点筛选…</option>
      <option v-for="n in K.nodes" :key="n.id" :value="n.id">
        {{ n.code }} {{ n.label }}{{ countForNode(n.id) ? `（${countForNode(n.id)}）` : '' }}
      </option>
    </select>
    <span class="sheet-meta" style="margin-left: auto">{{ filtered.length }} 题</span>
  </div>

  <div v-if="filtered.length === 0" class="sheet empty-note" style="padding: 26px">
    这个知识点暂时没有录题。可以点左侧「诊断台」贴一道题，或让学伴出一道变式。
  </div>
  <div v-else class="bank-grid">
    <article v-for="(q, idx) in filtered" :key="q.id" class="q-card">
      <div class="q-meta">
        <span class="q-no">{{ formatNo(idx) }}</span>
        <span>{{ NODE_MAP[q.nodeId]?.code }} {{ labelOf(q.nodeId) }}</span>
        <span v-if="q.plot" class="chip sage" title="题目自带函数图形数据">带图</span>
        <span class="chip" style="margin-left: auto">{{ q.errorType }}</span>
      </div>
      <p class="q-stem">{{ q.stem }}</p>
      <div class="q-opts">
        <button
          v-for="o in q.options"
          :key="o.k"
          type="button"
          class="q-opt"
          :class="optionClass(q, o.k)"
          :disabled="!!picked[q.id]"
          @click="answer(q, o.k)"
        >
          <span class="k">{{ o.k }}</span><span>{{ o.t }}</span>
        </button>
      </div>

      <div v-if="picked[q.id]" class="q-exp">
        <b v-if="isCorrect(q)">答对了，证据 +1。</b>
        <b v-else class="why">选的 {{ picked[q.id] }} 不对，正确答案是 {{ q.answer }}。</b>
        <div v-if="whyFor(q)" class="why">为什么这个选项不对：{{ whyFor(q) }}</div>
        <ol>
          <li v-for="(step, i) in q.steps || []" :key="i">{{ step }}</li>
        </ol>
      </div>

      <div class="q-actions">
        <button class="btn btn-ghost btn-sm" type="button" @click="emit('open-map', q.nodeId)">
          看它在地图哪里
        </button>
        <button class="btn btn-ghost btn-sm" type="button" @click="askVariant(q)">让学伴出变式</button>
        <button class="btn btn-ghost btn-sm" type="button" @click="plotOpen[q.id] = !plotOpen[q.id]">
          {{ plotOpen[q.id] ? '收起画图' : '画图辅助' }}
        </button>
      </div>

      <PlotAid
        v-if="plotOpen[q.id]"
        v-model:open="plotOpen[q.id]"
        :plot="q.plot"
        :node-id="q.nodeId"
        :stem="q.stem"
      />
    </article>
  </div>
</template>
