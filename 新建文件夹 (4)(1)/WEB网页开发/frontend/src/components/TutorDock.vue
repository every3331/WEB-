<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue';
import { useTutorChat } from '@/composables/useTutorChat';
import type { ByokMap } from '@/types';
import { NODE_MAP } from '@/lib/knowledge';
import type { StudentState } from '@/lib/student';
import type { Seed, Selection } from '@/types';

const props = defineProps<{
  open: boolean;
  seed: Seed | null;
  question: string;
  work: string;
  nodeId?: string;
  student: StudentState;
  selection: Selection | null;
  byok: ByokMap;
}>();

const emit = defineEmits<{
  (e: 'close'): void;
}>();

const { messages, busy, streaming, tools, error, sourceLabel, send, abort } = useTutorChat({
  getSelection: () => props.selection,
  getByok: () => props.byok,
  getStudent: () => props.student,
  getQuestion: () => props.question,
  getWork: () => props.work,
  getNodeId: () => props.nodeId,
});

const TOOL_NAMES: Record<string, string> = {
  recall_nodes: '召回知识点',
  get_node: '查节点档案',
  get_practice: '取练习题',
  build_plan: '算补课链',
  get_evidence: '查学习证据（只读）',
};

const input = ref('');
const inputRef = ref<HTMLTextAreaElement | null>(null);
const logRef = ref<HTMLDivElement | null>(null);
let focusTimer: number | undefined;
let lastSeed = 0;

const seedQueue: Seed[] = [];
let seedDraining = false;

const modelBacked = computed(() => sourceLabel.value.startsWith('模型'));
const nodeLabel = computed(() => {
  const id = props.nodeId;
  if (!id) return null;
  const node = NODE_MAP[id];
  return node ? `${node.code} ${node.label}` : null;
});

function brief(value: unknown, limit = 90): string {
  if (value === undefined || value === null) return '';
  let text: string;
  try {
    text = typeof value === 'string' ? value : JSON.stringify(value) ?? String(value);
  } catch {
    text = String(value);
  }
  return text.length > limit ? `${text.slice(0, limit)}…` : text;
}

async function drainSeedQueue() {
  if (seedDraining) return;
  seedDraining = true;
  try {
    while (seedQueue.length) {
      if (busy.value) {
        await new Promise<void>((resolve) => {
          window.setTimeout(resolve, 40);
        });
        continue;
      }
      const next = seedQueue.shift();
      if (next) await send(next.text);
    }
  } finally {
    seedDraining = false;
  }
}

watch(
  () => props.seed,
  (seed) => {
    if (!seed || seed.id === lastSeed) return;
    lastSeed = seed.id;
    seedQueue.push(seed);
    void drainSeedQueue();
  },
  { immediate: true },
);

function submit() {
  if (busy.value) return;
  const text = input.value;
  if (!text.trim()) return;
  input.value = '';
  void send(text);
}

function sendQuick(text: string) {
  if (busy.value) return;
  void send(text);
}

function onInputKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    submit();
  }
}

function scrollToBottom() {
  void nextTick(() => {
    const el = logRef.value;
    if (el) el.scrollTop = el.scrollHeight;
  });
}

watch([() => messages.value, streaming, tools, () => props.open], scrollToBottom);

function clearFocusTimer() {
  if (focusTimer !== undefined) {
    window.clearTimeout(focusTimer);
    focusTimer = undefined;
  }
}

function onWindowKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') emit('close');
}

watch(
  () => props.open,
  (open) => {
    if (!open) {
      window.removeEventListener('keydown', onWindowKeydown);
      clearFocusTimer();
      return;
    }
    window.addEventListener('keydown', onWindowKeydown);
    clearFocusTimer();
    focusTimer = window.setTimeout(() => {
      inputRef.value?.focus();
    }, 80);
    scrollToBottom();
  },
  { immediate: true },
);

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onWindowKeydown);
  clearFocusTimer();
});
</script>

<template>
  <aside v-if="open" class="tutor-drawer" aria-label="AI 学伴">
    <div class="tutor-head">
      <div>
        <div class="tutor-title">问学伴</div>
        <div class="tutor-sub">
          {{ sourceLabel }} · {{ modelBacked ? '会查图谱与题库再回答' : '本地题库 + 常见极限规则'
          }}<template v-if="nodeLabel"> · 当前聚焦 {{ nodeLabel }}</template>
        </div>
      </div>
      <button class="icon-btn" type="button" aria-label="关闭" @click="emit('close')">×</button>
    </div>

    <div ref="logRef" class="tutor-log">
      <div v-if="messages.length === 0 && !busy" class="empty-note" style="font-size: 13px">
        可以直接问：这道题我为什么错、这个概念怎么建立、按我的错题排一条补课路线、来一道能检验的题。
      </div>

      <div
        v-for="(message, index) in messages"
        :key="index"
        class="msg"
        :class="message.role === 'user' ? 'user' : 'bot'"
      >
        <template v-if="message.role === 'assistant'">
          <div class="msg-note">学伴</div>
          <details v-if="message.tools?.length" class="tool-trace">
            <summary>工具调用轨迹 · Function Calling · {{ message.tools.length }} 次</summary>
            <div v-for="tool in message.tools" :key="tool.id" class="tool-call">
              <b>{{ TOOL_NAMES[tool.name] || tool.name }}</b>
              <span> {{ brief(tool.input, 70) }}</span>
              <div v-if="tool.done"><span>→</span> {{ brief(tool.output, 110) }}</div>
            </div>
          </details>
        </template>
        {{ message.content }}
      </div>

      <div v-if="busy" class="msg bot">
        <div class="msg-note">学伴 · {{ sourceLabel }}</div>
        <details v-if="tools.length" class="tool-trace" open>
          <summary>工具调用轨迹 · Function Calling · {{ tools.length }} 次</summary>
          <div v-for="tool in tools" :key="tool.id" class="tool-call">
            <b>{{ TOOL_NAMES[tool.name] || tool.name }}</b>
            <span> {{ brief(tool.input, 70) }}</span>
            <div v-if="tool.done"><span>→</span> {{ brief(tool.output, 110) }}</div>
            <div v-else><span>执行中…</span></div>
          </div>
        </details>
        <template v-if="streaming">{{ streaming }}</template>
        <span v-else class="typing"><i /><i /><i /></span>
      </div>

      <div v-if="error" class="form-error">学伴请求出错：{{ error }}</div>
    </div>

    <div class="tutor-quick">
      <button
        type="button"
        :disabled="busy"
        @click="sendQuick('先别给答案：这道题我卡在哪一步？给我一个能自己验算的提示。')"
      >
        只给提示
      </button>
      <button
        type="button"
        :disabled="busy"
        @click="sendQuick('出一道能检验我是否真正理解的题，先不要给答案。')"
      >
        出一道检验题
      </button>
      <button
        type="button"
        :disabled="busy"
        @click="sendQuick('根据我错题本里的待修复节点，排一条最短补课路线，并说明为什么先补第一步。')"
      >
        排补课路线
      </button>
    </div>

    <div class="tutor-input">
      <textarea
        ref="inputRef"
        v-model="input"
        rows="2"
        placeholder="问这道题、问概念、或让它出题…"
        @keydown="onInputKeydown"
      />
      <button v-if="busy" class="btn btn-ghost" type="button" aria-label="停止生成" @click="abort">
        停止
      </button>
      <button v-else class="btn btn-primary" type="button" :disabled="!input.trim()" @click="submit">
        发问
      </button>
    </div>
  </aside>
</template>
