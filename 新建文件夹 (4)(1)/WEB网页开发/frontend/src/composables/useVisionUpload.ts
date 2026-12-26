import { ref } from 'vue';
import { apiJson, ApiError, messageOf } from '@/api/http';
import type { ByokMap } from '@/types';
import type { Draft, Selection, VisionResponse } from '@/types';

export interface UseVisionUploadOptions {
  getDraft: () => Draft;
  setDraft: (next: Draft) => void;
  getVisionSelection: () => Selection | null;
  getByok: () => ByokMap;
}

function readAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || ''));
    reader.onerror = () => reject(new Error('图片读取失败，请重试'));
    reader.readAsDataURL(file);
  });
}

/** 图片上传：校验 → 预览 → POST /api/vision → 回填题目与写法。 */
export function useVisionUpload(options: UseVisionUploadOptions) {
  const image = ref<string | null>(null);
  const busy = ref(false);
  const error = ref<string | null>(null);
  const visionMeta = ref<{ provider?: string; model?: string } | null>(null);
  let sequence = 0;

  async function handleFile(file: File) {
    error.value = null;
    if (!file.type.startsWith('image/')) {
      error.value = '请选择图片文件';
      return;
    }
    if (file.size > 6 * 1024 * 1024) {
      error.value = '图片超过 6MB，请压缩后再试';
      return;
    }

    const token = ++sequence;
    let dataUrl = '';
    try {
      dataUrl = await readAsDataUrl(file);
    } catch (e) {
      if (token === sequence) error.value = messageOf(e, '图片读取失败，请重试');
      return;
    }
    if (token !== sequence) return;

    image.value = dataUrl;
    busy.value = true;
    try {
      const vision = options.getVisionSelection();
      const json = await apiJson<VisionResponse>('/api/vision', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({
          image: dataUrl,
          provider: vision?.provider,
          model: vision?.model,
          keys: { ...options.getByok() },
        }),
      });
      if (token !== sequence) return;
      const current = options.getDraft();
      options.setDraft({
        question: json.question || current.question,
        work: json.work || current.work,
      });
      visionMeta.value = { provider: json.provider, model: json.model };
    } catch (e) {
      if (token !== sequence) return;
      if (e instanceof ApiError && e.code === 'no_vision_model') {
        error.value =
          '当前没有可用的视觉模型：在环境变量里配置 qwen-vl-max / glm-4.6v-flash / gpt-4o 后再试，或直接粘贴文字。';
      } else {
        error.value = messageOf(e, '识别请求失败，请检查本机服务是否在运行');
      }
    } finally {
      if (token === sequence) busy.value = false;
    }
  }

  function clear() {
    sequence += 1;
    image.value = null;
    busy.value = false;
    error.value = null;
    visionMeta.value = null;
  }

  return { image, busy, error, visionMeta, handleFile, clear };
}
