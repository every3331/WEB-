import { computed, ref } from 'vue';
import { createSseParser } from '@/api/sse';
import type { ByokMap } from '@/types';
import type { StudentState } from '@/lib/student';
import type { ChatMessage, Selection, ToolCallView } from '@/types';

export interface TutorChatContext {
  getSelection: () => Selection | null;
  getByok: () => ByokMap;
  getStudent: () => StudentState;
  getQuestion: () => string;
  getWork: () => string;
  getNodeId: () => string | undefined;
}

export interface UiMessage extends ChatMessage {
  tools?: ToolCallView[];
}

type SourceKind = '' | 'model' | 'local-engine';

interface SourceInfo {
  source: SourceKind;
  provider: string;
  model: string;
  fallbackReason: string;
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value && typeof value === 'object' ? (value as Record<string, unknown>) : null;
}

function readText(...values: unknown[]): string {
  for (const value of values) {
    if (typeof value === 'string' && value.trim()) return value.trim();
  }
  return '';
}

function readHeader(res: Response, name: string): string {
  try {
    return res.headers?.get(name)?.trim() ?? '';
  } catch {
    return '';
  }
}

function isAbortError(error: unknown): boolean {
  return !!error && typeof error === 'object' && (error as { name?: string }).name === 'AbortError';
}

/**
 * AI 学伴：POST /api/chat 的 SSE 流、查证工具记录、来源显示与中止。
 * 事件名与旧 AI SDK UIMessage 流一致：text-delta、tool-input-start、
 * tool-input-available、tool-output-available、error、[DONE]。
 */
export function useTutorChat(ctx: TutorChatContext) {
  const messages = ref<UiMessage[]>([]);
  const busy = ref(false);
  const streaming = ref('');
  const tools = ref<ToolCallView[]>([]);
  const error = ref<string | null>(null);
  const sourceInfo = ref<SourceInfo>({ source: '', provider: '', model: '', fallbackReason: '' });
  const abortRef = ref<AbortController | null>(null);

  /**
   * 来源优先级：响应头 x-dj-* → SSE 事件里可选的来源字段 → 当前 selection 状态兜底。
   */
  const sourceLabel = computed(() => {
    const info = sourceInfo.value;
    const selected = ctx.getSelection();
    if (info.source === 'local-engine') return '本地引擎';
    if (info.source === 'model') {
      const provider = info.provider || selected?.provider || '';
      const model = info.model || selected?.model || '';
      const tail = `${provider}${model ? `${provider ? '/' : ''}${model}` : ''}`;
      return tail ? `模型 · ${tail}` : '模型';
    }
    return selected ? `模型 · ${selected.provider}/${selected.model}` : '本地引擎';
  });

  function absorbEventSource(event: Record<string, unknown>) {
    const data = asRecord(event.data);
    const metadata = asRecord(event.metadata);
    const messageMetadata = asRecord(event.messageMetadata);
    const source = readText(
      event.source,
      event['x-dj-source'],
      data?.source,
      data?.['x-dj-source'],
      metadata?.source,
      metadata?.['x-dj-source'],
      messageMetadata?.source,
      messageMetadata?.['x-dj-source'],
    );
    const provider = readText(
      event.provider,
      event['x-dj-provider'],
      data?.provider,
      metadata?.provider,
      messageMetadata?.provider,
    );
    const model = readText(
      event.model,
      event['x-dj-model'],
      data?.model,
      metadata?.model,
      messageMetadata?.model,
    );
    const fallbackReason = readText(
      event.fallbackReason,
      event['x-dj-fallback'],
      data?.fallbackReason,
      metadata?.fallbackReason,
      messageMetadata?.fallbackReason,
    );

    if (source === 'model' || source === 'local-engine') {
      sourceInfo.value = {
        source,
        provider,
        model,
        fallbackReason: fallbackReason || sourceInfo.value.fallbackReason,
      };
      return;
    }

    const type = typeof event.type === 'string' ? event.type : '';
    if (['source', 'metadata', 'message-metadata', 'data-source'].includes(type)) {
      const localEngine =
        event.localEngine === true || data?.localEngine === true || metadata?.localEngine === true;
      if (localEngine) {
        sourceInfo.value = { source: 'local-engine', provider: '', model: '', fallbackReason };
      } else if (provider || model) {
        sourceInfo.value = { source: 'model', provider, model, fallbackReason };
      }
    }
  }

  function readSourceHeaders(res: Response): boolean {
    const headerSource = readHeader(res, 'x-dj-source');
    const provider = readHeader(res, 'x-dj-provider');
    const model = readHeader(res, 'x-dj-model');
    const fallbackReason = readHeader(res, 'x-dj-fallback');

    if (headerSource === 'model' || headerSource === 'local-engine') {
      sourceInfo.value = { source: headerSource, provider, model, fallbackReason };
      return true;
    }
    if (provider || model) {
      sourceInfo.value = { source: 'model', provider, model, fallbackReason };
      return true;
    }
    return false;
  }

  async function send(text: string) {
    const content = text.trim();
    if (!content || busy.value) return;

    error.value = null;
    streaming.value = '';
    tools.value = [];
    sourceInfo.value = { source: '', provider: '', model: '', fallbackReason: '' };
    busy.value = true;

    const history: ChatMessage[] = [
      ...messages.value.map((message) => ({ role: message.role, content: message.content })),
      { role: 'user', content },
    ];
    messages.value = [...messages.value, { role: 'user', content }];

    const controller = new AbortController();
    abortRef.value = controller;

    let fullText = '';
    let currentTools: ToolCallView[] = [];
    let toolFallbackSeq = 0;
    let headerSourceKnown = false;

    const pushTools = (next: ToolCallView[]) => {
      currentTools = next;
      tools.value = next;
    };

    const handleEvent = (event: Record<string, unknown>) => {
      if (!headerSourceKnown) absorbEventSource(event);

      switch (event.type) {
        case 'text-delta': {
          const delta = String(event.delta ?? event.textDelta ?? '');
          if (delta) {
            fullText += delta;
            streaming.value = fullText;
          }
          break;
        }
        case 'reasoning-delta':
        case 'text-delta-reasoning':
        case 'text-start':
        case 'text-end':
        case 'start':
        case 'finish':
          break;
        case 'tool-input-start': {
          const id = String(event.toolCallId ?? event.id ?? `tool-${++toolFallbackSeq}`);
          const name = String(event.toolName || 'tool');
          const index = currentTools.findIndex((tool) => tool.id === id);
          if (index >= 0) {
            pushTools(currentTools.map((tool) => (tool.id === id ? { ...tool, name, done: false } : tool)));
          } else {
            pushTools([...currentTools, { id, name, input: undefined, done: false }]);
          }
          break;
        }
        case 'tool-input-available': {
          const id = String(event.toolCallId ?? event.id ?? `tool-${++toolFallbackSeq}`);
          const name = String(event.toolName || 'tool');
          const index = currentTools.findIndex((tool) => tool.id === id);
          if (index >= 0) {
            pushTools(currentTools.map((tool) => (tool.id === id ? { ...tool, name, input: event.input } : tool)));
          } else {
            pushTools([...currentTools, { id, name, input: event.input, done: false }]);
          }
          break;
        }
        case 'tool-output-available': {
          const id = String(event.toolCallId ?? event.id ?? '');
          if (!currentTools.some((tool) => tool.id === id)) break;
          pushTools(currentTools.map((tool) => (tool.id === id ? { ...tool, output: event.output, done: true } : tool)));
          break;
        }
        case 'tool-output-error': {
          const id = String(event.toolCallId ?? event.id ?? '');
          if (!currentTools.some((tool) => tool.id === id)) break;
          const output = { error: event.errorText ?? event.message ?? '工具执行失败' };
          pushTools(currentTools.map((tool) => (tool.id === id ? { ...tool, output, done: true } : tool)));
          break;
        }
        case 'error': {
          error.value = String(event.errorText ?? event.message ?? '模型返回错误');
          break;
        }
        default:
          break;
      }
    };

    const parser = createSseParser((payload) => {
      if (payload === '[DONE]') return;
      let parsed: unknown;
      try {
        parsed = JSON.parse(payload);
      } catch {
        return;
      }
      const event = asRecord(parsed);
      if (event) handleEvent(event);
    });

    try {
      const res = await fetch('/api/chat', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({
          messages: history,
          question: ctx.getQuestion(),
          work: ctx.getWork(),
          nodeId: ctx.getNodeId(),
          state: ctx.getStudent(),
          provider: ctx.getSelection()?.provider || '__local__',
          model: ctx.getSelection()?.model || '',
          keys: { ...ctx.getByok() },
        }),
        signal: controller.signal,
      });

      if (!res.ok || !res.body) {
        let message = `HTTP ${res.status}`;
        try {
          const body = await res.text();
          if (body) {
            const asJson = JSON.parse(body) as { error?: unknown; message?: unknown };
            message = String(asJson.error || asJson.message || message);
          }
        } catch {
          /* 非 JSON 错误体：保留 HTTP 状态 */
        }
        throw new Error(message);
      }

      if (readSourceHeaders(res)) headerSourceKnown = true;

      const reader = res.body.getReader();
      const decoder = new TextDecoder();

      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        parser.feed(decoder.decode(value, { stream: true }));
      }
      parser.feed(decoder.decode());
      parser.flush();

      const finalTools = currentTools.length ? currentTools.map((tool) => ({ ...tool })) : undefined;
      if (fullText.trim()) {
        messages.value = [...messages.value, { role: 'assistant', content: fullText.trim(), tools: finalTools }];
      } else {
        messages.value = [
          ...messages.value,
          {
            role: 'assistant',
            content: '模型这次没有给出正文。可以换一个模型，或直接看上面的诊断卡片。',
            tools: finalTools,
          },
        ];
      }
    } catch (e) {
      if (isAbortError(e)) {
        if (fullText.trim()) {
          messages.value = [
            ...messages.value,
            {
              role: 'assistant',
              content: `${fullText.trim()}\n（已停止）`,
              tools: currentTools.length ? currentTools.map((tool) => ({ ...tool })) : undefined,
            },
          ];
        }
      } else {
        error.value = e instanceof Error ? e.message : String(e);
      }
    } finally {
      busy.value = false;
      streaming.value = '';
      tools.value = [];
      abortRef.value = null;
    }
  }

  function abort() {
    abortRef.value?.abort();
  }

  return {
    messages,
    busy,
    streaming,
    tools,
    error,
    sourceInfo,
    sourceLabel,
    send,
    abort,
  };
}
