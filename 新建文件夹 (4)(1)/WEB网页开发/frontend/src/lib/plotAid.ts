import type { KPlot } from './knowledge';

/** 常见节点的默认图形：有 plot 数据时优先使用 plot，没有时给一个最贴近该节点的示意。 */
const NODE_PLOTS: Record<string, KPlot> = {
  limit: { expr: 'sin(x)/x', range: [-12, 12] },
  'limit-method': { expr: 'sin(x)/x', range: [-12, 12] },
  lhopital: { expr: 'sin(x)/x', range: [-12, 12] },
  continuous: { expr: 'sin(x)/x', range: [-12, 12] },
  'der-def': { expr: 'x^2', range: [-1, 3], tangent: { x: 1, slope: 2 } },
  'der-con': { expr: 'x^2', range: [-2, 4], tangent: { x: 1, slope: 2 } },
  'der-calc': { expr: 'x*sin(x)', range: [-8, 8], deriv: true },
  'der-rule': { expr: 'x^3-3x', range: [-2.6, 2.6], deriv: true },
  'der-app': { expr: 'x^3-3x', range: [-2.6, 2.6], deriv: true },
  'der-opt': { expr: 'x^2', range: [-1, 3], tangent: { x: 1, slope: 2 } },
  mvt: { expr: 'x^2', range: [-1, 3], tangent: { x: 1, slope: 2 } },
  'monotone-ext': { expr: 'x^3-3x', range: [-2.6, 2.6], deriv: true },
  concavity: { expr: 'x^3-3x', range: [-2.6, 2.6], deriv: true },
  'curve-sketch': { expr: 'x^3-3x', range: [-2.6, 2.6], deriv: true },
  'indef-int': { expr: 'x^2', range: [-2, 2] },
  'def-int': { expr: 'x^2', range: [0, 3] },
  ftc: { expr: 'x^2', range: [0, 3] },
  'int-app': { expr: 'x^2', range: [0, 3] },
  'int-sub': { expr: 'x^2', range: [-2, 2] },
  'int-parts': { expr: 'x*e^x', range: [-3, 2], deriv: true },
  'exp-log': { expr: 'e^x', range: [-2, 3] },
  trig: { expr: 'sin(x)', range: [-6.5, 6.5] },
  'trig-graph': { expr: 'sin(x)', range: [-6.5, 6.5] },
  'trig-ident': { expr: 'sin(x)', range: [-6.5, 6.5] },
  taylor: { expr: 'sin(x)', range: [-6.5, 6.5], tangent: { x: 1, slope: Math.cos(1) } },
  seq: { expr: 'sin(x)', range: [-6.5, 6.5] },
  'diff-eq1': { expr: 'e^x', range: [-2, 3] },
  'diff-eq2': { expr: 'sin(x)', range: [-6.5, 6.5] },
  'func-concept': { expr: 'x^2-2x', range: [-2, 4] },
  'func-prop': { expr: 'x^2', range: [-3, 3] },
  'func-zero': { expr: 'x^3-3x', range: [-2.6, 2.6] },
  'ineq-basic': { expr: 'x^2-2x', range: [-2, 4] },
};

const DEFAULT_PLOT: KPlot = { expr: 'x^2', range: [-3, 3], tangent: { x: 1, slope: 2 } };

function cleanExpression(raw: string): string | null {
  let value = raw.trim()
    .replace(/[。；;，,]+$/g, '')
    .replace(/^[\s:：]+/, '')
    .replace(/^y\s*=/i, '')
    .replace(/[×·]/g, '*')
    .replace(/[−–—]/g, '-')
    .replace(/÷/g, '/')
    .replace(/\s+/g, '');
  if (!value || value.length > 28) return null;
  if (/[\u4e00-\u9fff]/.test(value)) return null;
  if (!/[xX]/.test(value)) return null;
  /* 只接受解析器支持的字母和符号；其余让用户手动改 */
  if (!/^[0-9a-zA-Z+\-*/^()._π⁰¹²³⁴⁵⁶⁷⁸⁹ˣ]+$/.test(value)) return null;
  const superDigits = '⁰¹²³⁴⁵⁶⁷⁸⁹';
  value = value
    .replace(/π/g, 'pi')
    .replace(/([⁰¹²³⁴⁵⁶⁷⁸⁹])ˣ/g, (_match, ch: string) => `^(${superDigits.indexOf(ch)}x)`)
    .replace(/[⁰¹²³⁴⁵⁶⁷⁸⁹]/g, (ch) => `^${superDigits.indexOf(ch)}`)
    .replace(/ˣ/g, '^x')
    /* sin2x / cosx 这类题目里的写法 → sin(2*x) / cos(x) */
    .replace(/(sin|cos|tan|ln|log|sqrt|exp|abs)(\d*)x/g, (_match, fn: string, coefficient: string) =>
      `${fn}(${coefficient ? `${coefficient}*` : ''}x)`,
    )
    .replace(/([0-9)])\s*(?=(?:sin|cos|tan|sqrt|ln|log|exp|abs|x|\())/g, '$1*');
  return value;
}

function expressionFromStem(stem?: string): string | null {
  if (!stem) return null;
  const s = stem.replace(/[（）]/g, (m) => (m === '（' ? '(' : ')')).replace(/′/g, "'");
  const patterns = [
    /f\s*\(\s*x\s*\)\s*=\s*([^。；;，,]+?)(?=\s*(?:在|的|，|。|；|,|求|$))/i,
    /y\s*=\s*([^。；;，,]+?)(?=\s*(?:在|与|和|，|。|；|,|求|$))/i,
    /曲线\s*y\s*=\s*([^。；;，,]+?)(?=\s*(?:在|与|和|，|。|；|,|求|$))/i,
    /lim\s*\([^)]*\)\s*([^=。；;，,？?]+?)\s*=/i,
  ];
  for (const pattern of patterns) {
    const match = s.match(pattern);
    const expr = match ? cleanExpression(match[1]) : null;
    if (expr) return expr;
  }
  return null;
}

export interface PlotAidSpec extends KPlot {
  expr: string;
  range: [number, number];
}

function guessNodeFromStem(stem?: string): string | null {
  if (!stem) return null;
  if (/lim|极限|趋近|趋于/.test(stem)) return 'limit';
  if (/积分|∫/.test(stem)) return 'def-int';
  if (/三角函数|sin|cos|tan|周期/.test(stem)) return 'trig';
  if (/导数|切线|单调|极值|最值|f′|f'/.test(stem)) return 'der-app';
  if (/ln|log|e\^x|指数/.test(stem)) return 'exp-log';
  if (/微分方程/.test(stem)) return 'diff-eq1';
  return null;
}

/** 传入 plot / nodeId / stem，得到可画的表达式、范围与切线初值。 */
export function inferPlotSpec(plot?: KPlot | null, nodeId?: string, stem?: string): PlotAidSpec {
  const base = plot?.expr
    ? plot
    : NODE_PLOTS[nodeId || ''] || NODE_PLOTS[guessNodeFromStem(stem) || ''] || DEFAULT_PLOT;
  const explicit = !plot?.expr ? expressionFromStem(stem) : null;
  const rawRange = base.range;
  const range: [number, number] = rawRange && rawRange[1] > rawRange[0] ? [rawRange[0], rawRange[1]] : [-4, 4];
  return {
    ...base,
    ...(explicit ? { expr: explicit } : {}),
    expr: (explicit || base.expr || 'x^2').replace(/\s+/g, ''),
    range,
  };
}
