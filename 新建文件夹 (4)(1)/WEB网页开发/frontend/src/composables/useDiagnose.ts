import { ref, type Ref } from 'vue';
import { apiJson, messageOf } from '@/api/http';
import type { ByokMap } from '@/types';
import type { DiagnoseResult, Draft, Selection } from '@/types';

export interface UseDiagnoseOptions {
  draft: Ref<Draft>;
  selection: Ref<Selection | null>;
  byok: Ref<ByokMap>;
  onIssue: (nodeId: string, errorType: string) => void;
}

/** 诊断请求与意见书状态。 */
export function useDiagnose(options: UseDiagnoseOptions) {
  const result = ref<DiagnoseResult | null>(null);
  const busy = ref(false);
  const error = ref<string | null>(null);

  async function diagnose() {
    if (busy.value) return;
    if (options.draft.value.question.trim().length < 4) {
      error.value = '题目太短，至少写 4 个字';
      return;
    }

    busy.value = true;
    error.value = null;
    try {
      const json = await apiJson<DiagnoseResult>('/api/diagnose', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({
          question: options.draft.value.question,
          work: options.draft.value.work,
          provider: options.selection.value?.provider || '__local__',
          model: options.selection.value?.model || '',
          keys: { ...options.byok.value },
        }),
      });
      if (!json || typeof json.data?.nodeId !== 'string') {
        throw new Error('诊断结果格式不完整');
      }
      result.value = json;
      options.onIssue(json.data.nodeId, json.data.errorType);
    } catch (e) {
      error.value = messageOf(e, '诊断请求失败');
    } finally {
      busy.value = false;
    }
  }

  function reset() {
    result.value = null;
    error.value = null;
    options.draft.value = { question: '', work: '' };
  }

  return { result, busy, error, diagnose, reset };
}
