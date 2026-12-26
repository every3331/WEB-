<script setup lang="ts">
import { ref } from 'vue';

interface DemoSession {
  name: string;
  studentNo: string;
  at: number;
}

const emit = defineEmits<{
  (e: 'enter', session: DemoSession): void;
}>();

const name = ref('');
const studentNo = ref('');
const password = ref('');
const error = ref('');
const busy = ref(false);

const MARQUEE = [
  '证据先行',
  'EVIDENCE FIRST',
  '错题不是判决书',
  '是待检验的假设',
  '2 / 2 证据掌握',
  'ASK · PROBE · PROVE',
];

function submit() {
  if (busy.value) return;
  const n = name.value.trim();
  const s = studentNo.value.trim();
  if (n.length < 2) {
    error.value = '请填写姓名或昵称（至少 2 个字）';
    return;
  }
  if (s.length < 2) {
    error.value = '请填写学号或编号（至少 2 位）';
    return;
  }
  if (password.value.trim().length < 4) {
    error.value = '演示密码至少填 4 位';
    return;
  }
  error.value = '';
  busy.value = true;
  window.setTimeout(() => {
    busy.value = false;
    emit('enter', { name: n.slice(0, 20), studentNo: s.slice(0, 20), at: Date.now() });
  }, 420);
}

function enterAsDemo() {
  name.value = 'AetherPaget';
  studentNo.value = '2026-001';
  password.value = 'demo';
  error.value = '';
  submit();
}
</script>

<template>
  <main class="login-gate">
    <div class="login-ghost" aria-hidden="true">见</div>
    <div class="login-side" aria-hidden="true">INSIGHT ARCHIVE · 2026</div>

    <header class="login-top">
      <div class="brand">
        <span class="seal">见</span>
        <span>
          <div class="brand-title">洞见</div>
          <div class="brand-sub">学情诊断所 · Insight Archive</div>
        </span>
      </div>
      <span class="login-top__meta">国赛版 · 本地演示入口</span>
    </header>

    <div class="ink-marquee login-marquee" aria-hidden="true">
      <div class="ink-marquee__track">
        <template v-for="copy in 2" :key="copy">
          <span v-for="(item, index) in MARQUEE" :key="`${copy}-${index}`" class="ink-marquee__item">
            {{ item }}
          </span>
        </template>
      </div>
    </div>

    <section class="login-main">
      <div class="login-copy">
        <div class="eyebrow">BEFORE THE DIAGNOSIS · 卷首</div>
        <h1 class="login-title">先留下名字，<em>再开始诊断</em></h1>
        <p class="login-lede">
          这里不是考试系统，也不是学校教务。它是一个放在本机的学习档案：先给你一个演示身份，再开始把错题变成可验证的证据链。
        </p>
        <div class="login-quote">错题不是判决书，是待检验的假设。</div>
        <div class="login-stats">
          <span><b>76</b>知识节点</span>
          <span><b>85</b>道精选题</span>
          <span><b>2/2</b>证据掌握</span>
        </div>
      </div>

      <form class="login-card" @submit.prevent="submit">
        <div class="login-card__head">
          <div>
            <div class="login-card__eyebrow">STUDENT FILE · 学生档案</div>
            <h2>进入学情诊断所</h2>
          </div>
          <span class="login-card__stamp" aria-hidden="true">见</span>
        </div>

        <label class="login-field">
          <span>姓名 / 昵称</span>
          <input v-model="name" name="name" autocomplete="nickname" placeholder="例如：李同学" maxlength="20" />
        </label>
        <label class="login-field">
          <span>学号 / 编号</span>
          <input v-model="studentNo" name="studentNo" placeholder="例如：2026-001" maxlength="20" />
        </label>
        <label class="login-field">
          <span>演示密码</span>
          <input
            v-model="password"
            name="password"
            type="password"
            autocomplete="off"
            placeholder="任意 4 位以上即可"
            maxlength="40"
          />
        </label>

        <div v-if="error" class="form-error" role="alert">{{ error }}</div>

        <div class="login-actions">
          <button class="btn btn-primary login-submit" type="submit" :disabled="busy">
            {{ busy ? '核对档案…' : '进入诊断台 →' }}
          </button>
          <button class="btn btn-ghost login-demo" type="button" :disabled="busy" @click="enterAsDemo">
            以演示身份进入
          </button>
        </div>

        <p class="login-note">
          本地演示登录：不连接学校账号，不校验真实身份；密码只用于这一次入口，不会保存。学习记录仍然只留在这台浏览器。
        </p>
        <div class="login-card__foot">队伍 AetherPaget · 第九届传智杯 AI WEB 网页开发挑战赛</div>
      </form>
    </section>

    <footer class="login-foot">
      <span>洞见 · 学情诊断所 · AetherPaget</span>
      <span>本地演示入口 · 无账号 · 无埋点</span>
      <span>76 节点 / 78 前置边 / 85 道精选题 / 8 套结构卷</span>
    </footer>
  </main>
</template>
