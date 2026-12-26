export class ApiError extends Error {
  status: number;
  code: string;
  retryAfter?: number;

  constructor(message: string, options: { status?: number; code?: string; retryAfter?: number } = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = options.status ?? 0;
    this.code = options.code ?? '';
    this.retryAfter = options.retryAfter;
  }
}

export function messageOf(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message) return error.message;
  if (typeof error === 'string' && error.trim()) return error;
  return fallback;
}

function statusMessage(status: number): string {
  if (status === 413) return '内容过大，请精简后再试';
  if (status === 429) return '请求过于频繁，请稍后再试';
  if (status === 502 || status === 503 || status === 504) return '服务暂时不可用，请稍后再试';
  return `请求失败（HTTP ${status}）`;
}

function headerValue(res: Response, name: string): string {
  try {
    return res.headers?.get(name) ?? '';
  } catch {
    return '';
  }
}

/** 统一 JSON 请求：网络错误、非 2xx、{ ok: false } 都抛出带 error/code 的 ApiError。 */
export async function apiJson<T>(input: string, init?: RequestInit): Promise<T> {
  let res: Response;
  try {
    res = await fetch(input, init);
  } catch (error) {
    if ((error as { name?: string } | null)?.name === 'AbortError') throw error;
    throw new ApiError('网络请求失败，请检查本机服务是否已启动');
  }

  const text = await res.text().catch(() => '');
  let json: unknown = null;
  if (text) {
    try {
      json = JSON.parse(text);
    } catch {
      json = null;
    }
  }

  const body = json && typeof json === 'object' ? (json as Record<string, unknown>) : null;
  const code = body && typeof body.error === 'string' ? body.error : '';

  if (!res.ok) {
    const message = code || (body && typeof body.message === 'string' ? body.message : '') || statusMessage(res.status);
    const retryHeader = Number(headerValue(res, 'retry-after'));
    throw new ApiError(message, {
      status: res.status,
      code,
      retryAfter: Number.isFinite(retryHeader) && retryHeader > 0 ? retryHeader : undefined,
    });
  }

  if (!body) throw new ApiError('服务返回的数据格式不正确', { status: res.status });
  if (body.ok === false) {
    throw new ApiError(code || (typeof body.message === 'string' ? body.message : '') || '请求失败', {
      status: res.status,
      code,
    });
  }

  return json as T;
}
