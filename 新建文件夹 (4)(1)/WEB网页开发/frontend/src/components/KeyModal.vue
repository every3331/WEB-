<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue';
import type { ByokMap } from '@/types';
import type { ProviderInfo } from '@/types';

const props = defineProps<{
  open: boolean;
  providers: ProviderInfo[];
  byok: ByokMap;
}>();

const emit = defineEmits<{
  (e: 'close'): void;
  (e: 'save', providerId: string, key: string): void;
  (e: 'clear', providerId: string): void;
}>();

const provider = ref('zhipu');
const key = ref('');
const show = ref(false);
const inputRef = ref<HTMLInputElement | null>(null);
let focusTimer: number | undefined;

const current = computed(() => props.providers.find((p) => p.id === provider.value));
const existing = computed(() => props.byok[provider.value] || '');
const isZhipu = computed(() => provider.value === 'zhipu');

function clearFocusTimer() {
  if (focusTimer !== undefined) {
    window.clearTimeout(focusTimer);
    focusTimer = undefined;
  }
}

function scheduleFocus() {
  clearFocusTimer();
  focusTimer = window.setTimeout(() => {
    inputRef.value?.focus();
  }, 120);
}

function init() {
  const preferred = props.providers.find((p) => p.id === 'zhipu') || props.providers[0];
  if (preferred) provider.value = preferred.id;
  key.value = '';
  show.value = false;
  void nextTick(scheduleFocus);
}

function onProviderChange() {
  key.value = '';
}

function save() {
  if (!current.value || !key.value.trim()) return;
  emit('save', provider.value, key.value.trim());
  emit('close');
}

function clearCurrent() {
  emit('clear', provider.value);
  key.value = '';
}

function onWindowKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape') emit('close');
}

watch(
  () => props.open,
  (open) => {
    if (open) {
      window.addEventListener('keydown', onWindowKeydown);
      init();
    } else {
      window.removeEventListener('keydown', onWindowKeydown);
      clearFocusTimer();
    }
  },
  { immediate: true },
);

watch(
  () => props.providers,
  () => {
    if (props.open) init();
  },
);

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onWindowKeydown);
  clearFocusTimer();
});
</script>

<template>
  <div v-if="open" class="modal-mask" @mousedown.self="emit('close')">
    <div class="modal-card" role="dialog" aria-modal="true" aria-label="配置模型密钥">
      <div class="modal-head">
        <div>
          <div class="modal-title">配置模型密钥</div>
          <div class="modal-sub">
            Key 只保存在这台浏览器；调用时随请求发给当前服务端用于转发模型请求，不写入仓库。
          </div>
        </div>
        <button class="icon-btn" type="button" aria-label="关闭" @click="emit('close')">×</button>
      </div>

      <div class="modal-row">
        <label for="byok-provider">模型平台</label>
        <select
          id="byok-provider"
          v-model="provider"
          class="model-select"
          style="max-width: 100%; width: 100%"
          @change="onProviderChange"
        >
          <option v-for="p in providers" :key="p.id" :value="p.id">
            {{ p.label }}{{ p.id === 'zhipu' ? '（有免费模型）' : '' }}{{ p.available ? ' · 服务端已配置' : ''
            }}{{ byok[p.id] ? ' · 本机已填' : '' }}
          </option>
        </select>
      </div>

      <div class="modal-row">
        <label for="byok-key">API Key</label>
        <div class="key-input-row">
          <input
            id="byok-key"
            ref="inputRef"
            v-model="key"
            class="input"
            :type="show ? 'text' : 'password'"
            :placeholder="existing ? '已保存；留空表示不修改' : '粘贴该平台的 API Key'"
            autocomplete="off"
            spellcheck="false"
            @keydown.enter.prevent="save"
          />
          <button class="btn btn-ghost btn-sm" type="button" @click="show = !show">
            {{ show ? '隐藏' : '显示' }}
          </button>
        </div>
        <div v-if="existing" class="modal-status">当前浏览器已保存该平台的密钥。</div>
      </div>

      <p v-if="isZhipu" class="modal-note">
        <b>智谱免费模型：</b>文本 <code>glm-4-flash-250414</code>（稳定）、视觉
        <code>glm-4.6v-flash</code>。在
        <a href="https://open.bigmodel.cn/" target="_blank" rel="noreferrer">open.bigmodel.cn</a>
        注册后，控制台 → API Key → 创建，粘贴到这里即可。免费模型的速率与额度以平台控制台为准。
      </p>
      <p v-else class="modal-note">
        在对应平台控制台创建 API Key 后粘贴到这里；保存后可在右上角模型列表直接切换。
      </p>

      <div class="modal-foot">
        <button class="btn btn-primary" type="button" :disabled="!current || !key.trim()" @click="save">
          保存并使用
        </button>
        <button v-if="existing" class="btn btn-ghost" type="button" @click="clearCurrent">
          清除该平台密钥
        </button>
        <button class="btn btn-ghost" type="button" @click="emit('close')">取消</button>
        <span class="shortcut" style="margin-left: auto">ESC 关闭</span>
      </div>
    </div>
  </div>
</template>
