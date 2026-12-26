import { computed, ref, type Ref } from 'vue';
import { apiJson } from '@/api/http';
import type { ByokMap } from '@/types';
import type { ModelsResponse, ProviderInfo, Selection } from '@/types';

function sanitizeModels(raw: ModelsResponse): ModelsResponse {
  const providers: ProviderInfo[] = Array.isArray(raw.providers)
    ? raw.providers
        .filter((p): p is ProviderInfo => !!p && typeof p.id === 'string')
        .map((p) => ({
          ...p,
          label: typeof p.label === 'string' && p.label ? p.label : p.id,
          available: !!p.available,
          models: Array.isArray(p.models)
            ? p.models.filter((m) => !!m && typeof m.id === 'string')
            : [],
        }))
    : [];
  const def =
    raw.default && typeof raw.default.provider === 'string' && typeof raw.default.model === 'string'
      ? { provider: raw.default.provider, model: raw.default.model }
      : null;
  return { ok: true, localEngine: raw.localEngine !== false, providers, default: def };
}

/**
 * 模型目录与当前选择。
 * - 默认使用 /api/models 的 default；
 * - 下拉里只出现 available 或本机 BYOK 已填 Key 的 Provider；
 * - 没有可用 Key 时 selection = null，对应本地引擎。
 */
export function useModels(byok: Ref<ByokMap>) {
  const models = ref<ModelsResponse | null>(null);
  const selection = ref<Selection | null>(null);
  const loading = ref(false);
  const loadError = ref<string | null>(null);

  const providers = computed<ProviderInfo[]>(() => models.value?.providers ?? []);
  const selectableProviders = computed<ProviderInfo[]>(() =>
    providers.value.filter((p) => p.available || !!byok.value[p.id]),
  );

  const selectedProvider = computed<ProviderInfo | null>(() => {
    const current = selection.value;
    if (!current) return null;
    return selectableProviders.value.find((p) => p.id === current.provider) ?? null;
  });

  const selectedModel = computed(() => {
    const current = selection.value;
    if (!current || !selectedProvider.value) return null;
    return selectedProvider.value.models.find((m) => m.id === current.model) ?? null;
  });

  const hasVisionModel = computed(() =>
    selectableProviders.value.some((p) => p.models.some((m) => m.vision === true)),
  );

  const visionSelection = computed<Selection | null>(() =>
    selectedModel.value?.vision && selection.value ? selection.value : null,
  );

  const selectedProviderLabel = computed(() => {
    if (selectedProvider.value) return selectedProvider.value.label;
    if (selection.value) {
      return providers.value.find((p) => p.id === selection.value?.provider)?.label || selection.value.provider;
    }
    return '';
  });

  function firstByokSelection(): Selection | null {
    for (const provider of providers.value) {
      if (byok.value[provider.id] && provider.models[0]) {
        return { provider: provider.id, model: provider.models[0].id };
      }
    }
    return null;
  }

  function defaultSelection(): Selection | null {
    const def = models.value?.default;
    if (!def) return null;
    const provider = providers.value.find((p) => p.id === def.provider);
    if (!provider) return null;
    if (!provider.available && !byok.value[provider.id]) return null;
    if (!provider.models.some((m) => m.id === def.model)) return null;
    return { provider: def.provider, model: def.model };
  }

  function isSelectionUsable(candidate: Selection | null): boolean {
    if (!candidate) return false;
    const provider = selectableProviders.value.find((p) => p.id === candidate.provider);
    return !!provider && provider.models.some((m) => m.id === candidate.model);
  }

  async function loadModels() {
    loading.value = true;
    loadError.value = null;
    try {
      const raw = await apiJson<ModelsResponse>('/api/models', { headers: { accept: 'application/json' } });
      models.value = sanitizeModels(raw);
      const current = selection.value;
      if (current && isSelectionUsable(current)) return;
      selection.value = defaultSelection() ?? firstByokSelection();
    } catch (error) {
      // 模型目录失败时保持本地引擎，不阻断诊断台。
      loadError.value = error instanceof Error ? error.message : '模型目录读取失败';
      if (!isSelectionUsable(selection.value)) selection.value = null;
    } finally {
      loading.value = false;
    }
  }

  function setSelection(next: Selection | null) {
    selection.value = next && isSelectionUsable(next) ? next : null;
  }

  function setSelectionFromValue(value: string) {
    if (!value) {
      selection.value = null;
      return;
    }
    const [provider, model] = value.split('::');
    if (!provider || !model) {
      selection.value = null;
      return;
    }
    setSelection({ provider, model });
  }

  /** 保存了某个平台的 Key 后：优先切到该平台的第一个模型（旧版行为）。 */
  function afterKeySaved(providerId: string) {
    const provider = providers.value.find((p) => p.id === providerId);
    const model = provider?.models[0];
    if (provider && model) selection.value = { provider: provider.id, model: model.id };
  }

  /** 清除了 Key：若当前选中的正是该平台，回落到 default，否则本地引擎。 */
  function afterKeyCleared(providerId: string) {
    if (selection.value?.provider !== providerId) return;
    selection.value = defaultSelection() ?? firstByokSelection();
  }

  return {
    models,
    selection,
    loading,
    loadError,
    providers,
    selectableProviders,
    selectedProvider,
    selectedModel,
    selectedProviderLabel,
    hasVisionModel,
    visionSelection,
    loadModels,
    setSelection,
    setSelectionFromValue,
    afterKeySaved,
    afterKeyCleared,
  };
}
