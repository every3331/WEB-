/**
 * 轻量数学表达式解析器：只支持四则、乘方、常见初等函数。
 * 图形辅助用它把 `x^3-3x`、`sin(x)/x`、`e^x` 等题目表达式画出来，
 * 不执行任意 JS，也不依赖外部绘图库。
 */

type TokenKind = 'num' | 'id' | 'op' | '(' | ')';
interface Token {
  kind: TokenKind;
  value: string;
}

type Node =
  | { kind: 'num'; value: number }
  | { kind: 'var' }
  | { kind: 'unary'; op: '-' | '+'; value: Node }
  | { kind: 'binary'; op: '+' | '-' | '*' | '/' | '^'; left: Node; right: Node }
  | { kind: 'call'; name: string; arg: Node };

const FUNCTIONS: Record<string, (x: number) => number> = {
  sin: Math.sin,
  cos: Math.cos,
  tan: Math.tan,
  asin: Math.asin,
  acos: Math.acos,
  atan: Math.atan,
  sinh: Math.sinh,
  cosh: Math.cosh,
  tanh: Math.tanh,
  sqrt: Math.sqrt,
  abs: Math.abs,
  exp: Math.exp,
  ln: Math.log,
  log: Math.log10,
};

const CONSTANTS: Record<string, number> = {
  pi: Math.PI,
  'π': Math.PI,
  e: Math.E,
};

function tokenize(input: string): Token[] {
  const superDigits = '⁰¹²³⁴⁵⁶⁷⁸⁹';
  const source = input
    .replace(/([⁰¹²³⁴⁵⁶⁷⁸⁹])ˣ/g, (_match, ch: string) => `^(${superDigits.indexOf(ch)}x)`)
    .replace(/[⁰¹²³⁴⁵⁶⁷⁸⁹]/g, (ch) => `^${superDigits.indexOf(ch)}`)
    .replace(/ˣ/g, '^x')
    .replace(/[−–—]/g, '-')
    .replace(/[×·]/g, '*')
    .replace(/÷/g, '/')
    .replace(/\s+/g, '')
    .toLowerCase();
  const tokens: Token[] = [];
  let i = 0;
  while (i < source.length) {
    const ch = source[i];
    if (/[0-9.]/.test(ch)) {
      let j = i + 1;
      while (j < source.length && /[0-9.]/.test(source[j])) j += 1;
      const raw = source.slice(i, j);
      if (!/^(\d+(\.\d*)?|\.\d+)$/.test(raw)) throw new Error(`数字写法：${raw}`);
      tokens.push({ kind: 'num', value: raw });
      i = j;
      continue;
    }
    if (/[a-zπ]/.test(ch)) {
      let j = i + 1;
      while (j < source.length && /[a-z]/.test(source[j])) j += 1;
      tokens.push({ kind: 'id', value: source.slice(i, j) });
      i = j;
      continue;
    }
    if ('+-*/^'.includes(ch)) {
      tokens.push({ kind: 'op', value: ch });
      i += 1;
      continue;
    }
    if (ch === '(' || ch === ')') {
      tokens.push({ kind: ch, value: ch });
      i += 1;
      continue;
    }
    throw new Error(`不支持的字符：${ch}`);
  }
  return tokens;
}

class Parser {
  private pos = 0;

  constructor(private readonly tokens: Token[]) {}

  private peek(): Token | undefined {
    return this.tokens[this.pos];
  }

  private next(): Token | undefined {
    return this.tokens[this.pos++];
  }

  private isOp(value: string): boolean {
    const token = this.peek();
    return token?.kind === 'op' && token.value === value;
  }

  parse(): Node {
    const node = this.parseAddSub();
    if (this.pos < this.tokens.length) throw new Error('表达式未完整解析');
    return node;
  }

  private parseAddSub(): Node {
    let node = this.parseMulDiv();
    while (this.isOp('+') || this.isOp('-')) {
      const op = this.next()!.value as '+' | '-';
      node = { kind: 'binary', op, left: node, right: this.parseMulDiv() };
    }
    return node;
  }

  private canStartImplicit(token: Token | undefined): boolean {
    return !!token && (token.kind === 'num' || token.kind === 'id' || token.kind === '(');
  }

  private parseMulDiv(): Node {
    let node = this.parsePower();
    while (true) {
      if (this.isOp('*') || this.isOp('/')) {
        const op = this.next()!.value as '*' | '/';
        node = { kind: 'binary', op, left: node, right: this.parsePower() };
      } else if (this.canStartImplicit(this.peek())) {
        /* 2x、3sin(x)、x(x-1) 这类隐含乘法 */
        node = { kind: 'binary', op: '*', left: node, right: this.parsePower() };
      } else {
        break;
      }
    }
    return node;
  }

  private parsePower(): Node {
    const base = this.parseUnary();
    if (this.isOp('^')) {
      this.next();
      return { kind: 'binary', op: '^', left: base, right: this.parsePower() };
    }
    return base;
  }

  private parseUnary(): Node {
    if (this.isOp('-')) {
      this.next();
      return { kind: 'unary', op: '-', value: this.parseUnary() };
    }
    if (this.isOp('+')) {
      this.next();
      return { kind: 'unary', op: '+', value: this.parseUnary() };
    }
    return this.parsePrimary();
  }

  private parsePrimary(): Node {
    const token = this.next();
    if (!token) throw new Error('表达式缺少内容');
    if (token.kind === 'num') return { kind: 'num', value: Number(token.value) };
    if (token.kind === '(') {
      const inner = this.parseAddSub();
      if (this.next()?.kind !== ')') throw new Error('括号没有闭合');
      return inner;
    }
    if (token.kind === 'id') {
      const name = token.value;
      if (name === 'x') return { kind: 'var' };
      if (this.peek()?.kind === '(') {
        if (!FUNCTIONS[name]) throw new Error(`不支持的函数：${name}`);
        this.next();
        const arg = this.parseAddSub();
        if (this.next()?.kind !== ')') throw new Error('函数括号没有闭合');
        return { kind: 'call', name, arg };
      }
      if (name in CONSTANTS) return { kind: 'num', value: CONSTANTS[name] };
      if (FUNCTIONS[name]) throw new Error(`函数 ${name} 需要括号`);
      throw new Error(`未知符号：${name}`);
    }
    throw new Error(`意外的符号：${token.value}`);
  }
}

function evaluate(node: Node, x: number): number {
  switch (node.kind) {
    case 'num':
      return node.value;
    case 'var':
      return x;
    case 'unary':
      return node.op === '-' ? -evaluate(node.value, x) : evaluate(node.value, x);
    case 'binary': {
      const a = evaluate(node.left, x);
      const b = evaluate(node.right, x);
      switch (node.op) {
        case '+':
          return a + b;
        case '-':
          return a - b;
        case '*':
          return a * b;
        case '/':
          return b === 0 ? NaN : a / b;
        case '^':
          return Math.pow(a, b);
      }
      return NaN;
    }
    case 'call':
      return FUNCTIONS[node.name](evaluate(node.arg, x));
  }
}

/** 编译为 f(x)；语法错误会抛出 Error，由组件转成友好提示。 */
export function compileExpr(expr: string): (x: number) => number {
  const ast = new Parser(tokenize(expr)).parse();
  return (x: number) => evaluate(ast, x);
}

/** 中心差分：图形辅助里的切线斜率，不依赖模型。 */
export function derivativeAt(fn: (x: number) => number, x: number): number {
  const h = 1e-4;
  const a = fn(x + h);
  const b = fn(x - h);
  if (!Number.isFinite(a) || !Number.isFinite(b)) return NaN;
  return (a - b) / (2 * h);
}
