<script setup lang="ts">
import { computed, ref } from 'vue';
import PlotAid from '@/components/PlotAid.vue';
import { PAPERS, type Paper, type PaperQuestion } from '@/lib/knowledge';

type Mode = 'all' | 'choice' | 'big';
type Section = 'choice' | 'big';

interface PaperItem {
  key: string;
  section: Section;
  q: PaperQuestion;
}

const years = PAPERS.map((p) => p.year);
const year = ref<number>(years[years.length - 1] || 2025);
const mode = ref<Mode>('all');
const opened = ref<Record<string, boolean>>({});
const picked = ref<Record<string, string>>({});
const plotOpen = ref<Record<string, boolean>>({});

const paper = computed<Paper | null>(() => PAPERS.find((p) => p.year === year.value) ?? PAPERS[0] ?? null);

const items = computed<PaperItem[]>(() => {
  const current = paper.value;
  if (!current) return [];
  const list: PaperItem[] = [];
  if (mode.value !== 'big') {
    current.choice.forEach((q) =>
      list.push({ key: `${current.id}-choice-${q.no}`, section: 'choice', q }),
    );
  }
  if (mode.value !== 'choice') {
    current.big.forEach((q) => list.push({ key: `${current.id}-big-${q.no}`, section: 'big', q }));
  }
  return list;
});

const totalQ = computed(() => {
  const current = paper.value;
  return current ? current.choice.length + current.big.length : 0;
});

const answeredCount = computed(() => items.value.filter((item) => !!picked.value[item.key]).length);

const totalBankQuestions = computed(() =>
  PAPERS.reduce((sum, p) => sum + p.choice.length + p.big.length, 0),
);
const objectiveCount = computed(() => PAPERS.reduce((sum, p) => sum + p.choice.length, 0));
const bigCount = computed(() => PAPERS.reduce((sum, p) => sum + p.big.length, 0));

function switchYear(next: number) {
  year.value = next;
  opened.value = {};
  picked.value = {};
  plotOpen.value = {};
}

function toggleOpen(key: string) {
  opened.value = { ...opened.value, [key]: !opened.value[key] };
}

function pick(key: string, answer: string) {
  if (picked.value[key]) return;
  picked.value = { ...picked.value, [key]: answer };
}

function optionClass(q: PaperQuestion, key: string, k: string): string {
  const mine = picked.value[key];
  if (!mine) return '';
  if (k === q.answer) return 'ok';
  if (mine === k) return 'bad';
  return 'dim';
}

function printPaper() {
  window.print();
}
</script>

<template>
  <template v-if="paper">
    <div class="page-head">
      <div>
        <div class="eyebrow">PAPER ARCHIVE · 8 套结构卷</div>
        <h1 class="h1">按卷复习，<em>答案另页</em></h1>
        <p class="lede">
          {{ PAPERS.length }} 套（{{ years[0] }}–{{ years[years.length - 1] }}）按专升本考纲结构编写的示例结构卷，共
          {{ totalBankQuestions }} 题（客观 {{ objectiveCount }} / 大题 {{ bigCount }}），全部标注「非官方真题」。每题附「这题在问
          / 怎么想到 / 一步步算 / 最容易错」，先做再看答案；每题都可以打开「画图辅助」把函数、切线搬上坐标纸。
        </p>
      </div>
      <div class="head-aside">
        <div>{{ PAPERS.length }} 套卷 · {{ totalBankQuestions }} 题</div>
        <div>每题可打开画图辅助 · 示例结构卷</div>
      </div>
    </div>

    <div class="bank-toolbar paper-tools">
      <button
        v-for="y in years"
        :key="y"
        type="button"
        class="chip"
        :class="{ on: y === year }"
        @click="switchYear(y)"
      >
        {{ y }}
      </button>
      <span style="width: 1px; height: 18px; background: var(--line-strong); margin: 0 4px" />
      <button type="button" class="chip" :class="{ on: mode === 'all' }" @click="mode = 'all'">全部</button>
      <button type="button" class="chip" :class="{ on: mode === 'choice' }" @click="mode = 'choice'">
        客观题 {{ paper.choice.length }}
      </button>
      <button type="button" class="chip" :class="{ on: mode === 'big' }" @click="mode = 'big'">
        大题 {{ paper.big.length }}
      </button>
      <span class="sheet-meta">已答 {{ answeredCount }}/{{ items.length }}</span>
      <button class="btn btn-ghost btn-sm" type="button" style="margin-left: auto" @click="printPaper">
        打印本卷
      </button>
    </div>

    <div class="sheet" style="margin-bottom: 16px">
      <div class="sheet-head">
        <h2 class="sheet-title">{{ paper.title }}</h2>
        <span class="sheet-meta">{{ paper.minutes }} 分钟 · 满分 {{ paper.total }} · 共 {{ totalQ }} 题</span>
      </div>
      <div class="sheet-meta" style="line-height: 1.8; white-space: normal">{{ paper.source }}</div>
    </div>

    <div style="display: grid; gap: 16px; max-width: 980px">
      <article v-for="item in items" :id="item.key" :key="item.key" class="q-card">
        <div class="q-meta">
          <span class="q-no">{{ item.section === 'choice' ? '客观' : '大题' }} · 第 {{ item.q.no }} 题</span>
          <span>{{ item.q.score }} 分</span>
          <span style="margin-left: auto">
            {{ item.q.options ? '选择题' : item.section === 'big' ? '解答题' : '填空 / 判断' }}
          </span>
        </div>
        <p class="q-stem" style="white-space: pre-wrap">{{ item.q.stem }}</p>

        <div v-if="item.q.options?.length" class="q-opts" style="margin-bottom: 8px">
          <button
            v-for="o in item.q.options"
            :key="o.k"
            type="button"
            class="q-opt"
            :class="optionClass(item.q, item.key, o.k)"
            :disabled="!!picked[item.key]"
            @click="pick(item.key, o.k)"
          >
            <span class="k">{{ o.k }}</span><span>{{ o.t }}</span>
          </button>
        </div>

        <div
          v-if="picked[item.key]"
          class="q-exp"
          style="border-top: none; padding-top: 6px; margin-top: 6px"
        >
          <b :class="picked[item.key] === item.q.answer ? '' : 'why'">
            {{
              picked[item.key] === item.q.answer
                ? '答对了。'
                : `选的 ${picked[item.key]} 不对，正确答案是 ${item.q.answer}。`
            }}
          </b>
          <span style="margin-left: 6px">可以点下面看解析。</span>
        </div>

        <div class="q-actions">
          <button class="btn btn-ghost btn-sm" type="button" @click="toggleOpen(item.key)">
            {{ opened[item.key] ? '收起答案与解析' : '看答案与解析' }}
          </button>
          <button class="btn btn-ghost btn-sm" type="button" @click="plotOpen[item.key] = !plotOpen[item.key]">
            {{ plotOpen[item.key] ? '收起画图' : '画图辅助' }}
          </button>
        </div>

        <div v-if="opened[item.key]" class="q-exp">
          <b>答案：</b><span>{{ item.q.answer }}</span>
          <div v-if="item.q.baby?.ask" style="margin-top: 8px">
            <b>这题在问：</b>{{ item.q.baby.ask }}
          </div>
          <div v-if="item.q.baby?.idea"><b>怎么想到：</b>{{ item.q.baby.idea }}</div>
          <div v-if="item.q.baby?.trap" class="why"><b>最容易错：</b>{{ item.q.baby.trap }}</div>
          <ol v-if="item.q.steps?.length || item.q.baby?.steps?.length">
            <li v-for="(step, i) in item.q.steps || item.q.baby?.steps || []" :key="i">{{ step }}</li>
          </ol>
        </div>

        <PlotAid
          v-if="plotOpen[item.key]"
          v-model:open="plotOpen[item.key]"
          :plot="item.q.plot"
          :node-id="item.q.nodeId"
          :stem="item.q.stem"
        />
      </article>
    </div>
  </template>
  <div v-else class="sheet empty-note">试卷数据尚未导出。</div>
</template>
