<script setup lang="ts">
import { onBeforeUnmount, onMounted } from 'vue';

const props = defineProps<{
  name: string;
  studentNo?: string;
}>();

const emit = defineEmits<{
  (e: 'done'): void;
}>();

let timer = 0;
let finished = false;

function finish() {
  if (finished) return;
  finished = true;
  if (timer) window.clearTimeout(timer);
  window.removeEventListener('keydown', onKeydown);
  emit('done');
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' || event.key === ' ' || event.key === 'Escape') {
    event.preventDefault();
    finish();
  }
}

onMounted(() => {
  const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
  timer = window.setTimeout(finish, reduce ? 350 : 2400);
  window.addEventListener('keydown', onKeydown);
});

onBeforeUnmount(() => {
  if (timer) window.clearTimeout(timer);
  window.removeEventListener('keydown', onKeydown);
});
</script>

<template>
  <main class="welcome-gate" tabindex="0" aria-label="欢迎回来，点击跳过" @click="finish" @keydown.enter.prevent="finish" @keydown.escape.prevent="finish">
    <div class="welcome-grain" aria-hidden="true" />
    <div class="welcome-ghost" aria-hidden="true">启</div>
    <div class="welcome-ring welcome-ring--one" aria-hidden="true" />
    <div class="welcome-ring welcome-ring--two" aria-hidden="true" />
    <div class="welcome-spark welcome-spark--one" aria-hidden="true" />
    <div class="welcome-spark welcome-spark--two" aria-hidden="true" />

    <div class="welcome-core">
      <div class="welcome-eyebrow">STUDENT ARCHIVE · OPENED</div>
      <span class="welcome-seal">启</span>
      <h1 class="welcome-title">欢迎回来，<em>{{ props.name || '同学' }}</em></h1>
      <p class="welcome-sub">学号 {{ props.studentNo || '2026-001' }} · 本地演示身份</p>
      <div class="welcome-rule"><i /></div>
      <p class="welcome-hint">档案已开启，正在展开你的诊断台</p>
      <div class="welcome-chips">
        <span>76 知识节点</span>
        <span>85 道精选题</span>
        <span>2 / 2 证据掌握</span>
      </div>
    </div>

    <div class="welcome-foot">洞见 · 学情诊断所 · AetherPaget</div>
    <button class="welcome-skip" type="button" @click.stop="finish">跳过 <span>ESC</span></button>
  </main>
</template>
