<script setup lang="ts">
import { onBeforeUnmount, onMounted } from 'vue';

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

function skip() {
  finish();
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' || event.key === ' ' || event.key === 'Escape') {
    event.preventDefault();
    finish();
  }
}

onMounted(() => {
  const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
  timer = window.setTimeout(finish, reduce ? 350 : 4300);
  window.addEventListener('keydown', onKeydown);
});

onBeforeUnmount(() => {
  if (timer) window.clearTimeout(timer);
  window.removeEventListener('keydown', onKeydown);
});
</script>

<template>
  <main
    class="intro-gate"
    tabindex="0"
    aria-label="洞见入场动画，点击或按任意键跳过"
    @click="skip"
    @keydown.enter.prevent="skip"
    @keydown.space.prevent="skip"
    @keydown.escape.prevent="skip"
  >
    <div class="intro-grain" aria-hidden="true" />
    <div class="intro-ghost" aria-hidden="true">见</div>
    <div class="intro-quote intro-quote--left" aria-hidden="true">EVIDENCE</div>
    <div class="intro-quote intro-quote--right" aria-hidden="true">ARCHIVE</div>

    <div class="intro-blob intro-blob--one" aria-hidden="true" />
    <div class="intro-blob intro-blob--two" aria-hidden="true" />
    <div class="intro-slash intro-slash--one" aria-hidden="true" />
    <div class="intro-slash intro-slash--two" aria-hidden="true" />

    <svg class="intro-rings" viewBox="0 0 800 800" aria-hidden="true">
      <defs>
        <path
          id="intro-circle-path"
          d="M 400,400 m -312,0 a 312,312 0 1,1 624,0 a 312,312 0 1,1 -624,0"
        />
      </defs>
      <circle cx="400" cy="400" r="348" class="intro-ring-outer" />
      <circle cx="400" cy="400" r="292" class="intro-ring-mid" />
      <circle cx="400" cy="400" r="176" class="intro-ring-inner" />
      <g class="intro-ring-rotor">
        <text class="intro-ring-text">
          <textPath href="#intro-circle-path" startOffset="0">
            ASK · RECALL · HYPOTHESIS · PROBE · EVIDENCE · 2 / 2 · ASK · RECALL · HYPOTHESIS · PROBE · EVIDENCE · 2 / 2 ·
          </textPath>
        </text>
      </g>
      <line x1="400" y1="72" x2="400" y2="728" class="intro-cross" />
      <line x1="72" y1="400" x2="728" y2="400" class="intro-cross" />
      <circle cx="400" cy="400" r="5" class="intro-core-dot" />
    </svg>

    <div class="intro-core">
      <div class="intro-seal-wrap">
        <span class="intro-seal-halo" aria-hidden="true" />
        <span class="intro-seal">见</span>
      </div>
      <div class="intro-wordmark">洞见</div>
      <div class="intro-sub">学情诊断所 · INSIGHT ARCHIVE</div>
      <div class="intro-motto">把一次做错，<em>变成一条证据链</em></div>
    </div>

    <div class="intro-hud intro-hud--top" aria-hidden="true">
      <span>INSIGHT ARCHIVE / 2026</span>
      <span class="intro-hud-dot">●</span>
      <span>VOL. 03</span>
    </div>

    <div class="intro-steps" aria-hidden="true">
      <span>01 / 召回</span>
      <span>02 / 假设</span>
      <span>03 / 检验</span>
      <span>04 / 证据</span>
    </div>

    <div class="intro-hud intro-hud--bottom" aria-hidden="true">
      <span>RECALL</span>
      <span>HYPOTHESIS</span>
      <span>PROBE</span>
      <span>EVIDENCE</span>
      <span class="intro-progress"><i /></span>
      <span>2 / 2</span>
    </div>

    <button class="intro-skip" type="button" @click.stop="skip">跳过入场 <span>ESC</span></button>
  </main>
</template>
