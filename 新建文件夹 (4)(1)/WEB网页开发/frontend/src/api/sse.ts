/**
 * SSE 解析器：按空行切分事件，拼接多个 data: 行；兼容 LF / CRLF / CR，
 * 并处理网络分片把 CRLF 切在两个 chunk 之间的情况。
 */
export interface SseParser {
  feed(chunk: string): void;
  flush(): void;
}

export function createSseParser(onPayload: (payload: string) => void): SseParser {
  let buffer = '';

  function consume(raw: string) {
    const dataLines: string[] = [];
    for (const line of raw.split('\n')) {
      if (!line.startsWith('data:')) continue;
      let value = line.slice(5);
      if (value.startsWith(' ')) value = value.slice(1);
      dataLines.push(value);
    }
    if (!dataLines.length) return;
    const payload = dataLines.join('\n').trim();
    if (payload) onPayload(payload);
  }

  function normalize(final: boolean) {
    if (final) {
      buffer = buffer.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
      return;
    }
    // 保留末尾的 CR，等待下一个 chunk 判断它是 CRLF 还是单独的 CR。
    if (buffer.endsWith('\r')) {
      const head = buffer.slice(0, -1).replace(/\r\n/g, '\n').replace(/\r/g, '\n');
      buffer = `${head}\r`;
    } else {
      buffer = buffer.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
    }
  }

  function drain(final: boolean) {
    normalize(final);
    let index = buffer.indexOf('\n\n');
    while (index >= 0) {
      const raw = buffer.slice(0, index);
      buffer = buffer.slice(index + 2);
      consume(raw);
      index = buffer.indexOf('\n\n');
    }
    if (final) {
      if (buffer.trim()) consume(buffer);
      buffer = '';
    }
  }

  return {
    feed(chunk: string) {
      if (!chunk) return;
      buffer += chunk;
      drain(false);
    },
    flush() {
      drain(true);
    },
  };
}
