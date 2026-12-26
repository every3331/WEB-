import { ref, watch } from 'vue';
import type { ByokMap } from '@/types';

/* 浏览器端「自带密钥」(BYOK)：Key 只存在本机 localStorage，随单次请求的 keys 字段发出；不落盘、不写入仓库。 */
const BYOK_KEY = 'dongjian.byok.v1';

function loadByok(): ByokMap {
  if (typeof window === 'undefined') return {};
  try {
    const raw = window.localStorage.getItem(BYOK_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw) as Record<string, unknown>;
    const out: ByokMap = {};
    for (const [k, v] of Object.entries(parsed || {})) {
      if (typeof v === 'string' && v.trim()) out[k] = v.trim();
    }
    return out;
  } catch {
    return {};
  }
}

function saveByok(map: ByokMap) {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(BYOK_KEY, JSON.stringify(map));
  } catch {
    /* 存储满了或隐私模式：保持内存态 */
  }
}

/** BYOK 状态：启动时从 localStorage 读取，变化时写回；Key 不离开本机与本次请求。 */
export function useByok() {
  const byok = ref<ByokMap>(loadByok());

  watch(
    byok,
    (map) => {
      saveByok({ ...map });
    },
    { deep: true },
  );

  function setKey(providerId: string, key: string) {
    const trimmed = key.trim();
    const next: ByokMap = { ...byok.value };
    if (trimmed) next[providerId] = trimmed;
    else delete next[providerId];
    byok.value = next;
  }

  function clearKey(providerId: string) {
    const next: ByokMap = { ...byok.value };
    delete next[providerId];
    byok.value = next;
  }

  return { byok, setKey, clearKey };
}
