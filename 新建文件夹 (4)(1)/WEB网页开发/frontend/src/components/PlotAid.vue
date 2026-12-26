<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { compileExpr, derivativeAt } from '@/lib/expr';
import { inferPlotSpec, type PlotAidSpec } from '@/lib/plotAid';
import { NODE_MAP, type KPlot } from '@/lib/knowledge';

const props = defineProps<{
  plot?: KPlot | null;
  nodeId?: string;
  stem?: string;
}>();

const open = defineModel<boolean>('open', { default: false });

const W = 520;
const H = 320;
const PAD = { left: 44, right: 18, top: 24, bottom: 34 };
const PLOT_W = W - PAD.left - PAD.right;
const PLOT_H = H - PAD.top - PAD.bottom;
const SAMPLES = 320;
const uid = Math.random().toString(36).slice(2, 9);
const clipId = `plot-clip-${uid}`;

const spec = ref<PlotAidSpec>({ expr: 'x^2', range: [-3, 3] });
const exprText = ref('x^2');
const rangeMin = ref(-3);
const rangeMax = ref(3);
const x0 = ref(1);
const showDerivative = ref(false);
const showTangent = ref(true);

const nodeLabel = computed(() => {
  const node = props.nodeId ? NODE_MAP[props.nodeId] : null;
  return node ? `${node.code} ${node.label}` : '函数图像';
});

const compiled = computed(() => {
  try {
    return { fn: compileExpr(exprText.value), error: '' };
  } catch (error) {
    return { fn: null as ((x: number) => number) | null, error: error instanceof Error ? error.message : '表达式写法有误' };
  }
});

const xRange = computed<[number, number]>(() => {
  let a = Number(rangeMin.value);
  let b = Number(rangeMax.value);
  if (!Number.isFinite(a) || !Number.isFinite(b)) return [-4, 4];
  if (b === a) {
    a -= 1;
    b += 1;
  }
  return [Math.min(a, b), Math.max(a, b)];
});

function finiteValue(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) && Math.abs(value) < 1e6 ? value : null;
}

function defaultX(seed: PlotAidSpec, fn: ((x: number) => number) | null): number {
  const [a, b] = seed.range;
  const candidates: number[] = [];
  if (finiteValue(seed.tangent?.x) !== null) candidates.push(seed.tangent!.x);
  candidates.push(a + (b - a) * 0.28, a + (b - a) * 0.62, (a + b) / 2, a + (b - a) * 0.4);
  for (const candidate of candidates) {
    if (candidate < a || candidate > b) continue;
    if (!fn || finiteValue(fn(candidate)) !== null) return candidate;
  }
  return a + (b - a) * 0.4;
}

function resetFromProps() {
  const next = inferPlotSpec(props.plot, props.nodeId, props.stem);
  let fn: ((x: number) => number) | null = null;
  try {
    fn = compileExpr(next.expr);
  } catch {
    fn = null;
  }
  spec.value = next;
  exprText.value = next.expr;
  rangeMin.value = next.range[0];
  rangeMax.value = next.range[1];
  showDerivative.value = !!next.deriv;
  showTangent.value = !!next.tangent;
  x0.value = defaultX(next, fn);
}

watch(() => [props.plot, props.nodeId, props.stem], resetFromProps, { immediate: true, deep: true });

watch(xRange, ([a, b]) => {
  if (x0.value < a || x0.value > b) x0.value = a + (b - a) * 0.4;
});

function changeRange(factor: number) {
  const [a, b] = xRange.value;
  const center = (a + b) / 2;
  const half = Math.max(0.1, ((b - a) / 2) * factor);
  rangeMin.value = center - half;
  rangeMax.value = center + half;
}

function formatNum(value: number): string {
  if (!Number.isFinite(value)) return '—';
  if (Math.abs(value) >= 1000 || (Math.abs(value) < 0.01 && value !== 0)) return value.toExponential(1);
  return Number(value.toFixed(2)).toString();
}

interface CurvePath {
  d: string;
}

interface PlotGeometry {
  curvePaths: CurvePath[];
  derivativePaths: CurvePath[];
  tangentPath: string;
  xTicks: { value: number; x: number }[];
  yTicks: { value: number; y: number }[];
  gridX: number[];
  gridY: number[];
  yMin: number;
  yMax: number;
}

function buildPaths(
  fn: (x: number) => number,
  mapX: (x: number) => number,
  mapY: (y: number) => number,
  [xmin, xmax]: [number, number],
  ySpan: number,
): CurvePath[] {
  const paths: CurvePath[] = [];
  let d = '';
  let previousY: number | null = null;
  const step = (xmax - xmin) / SAMPLES;
  for (let i = 0; i <= SAMPLES; i += 1) {
    const x = xmin + i * step;
    let y: number;
    try {
      y = fn(x);
    } catch {
      y = NaN;
    }
    const finite = Number.isFinite(y) && Math.abs(y) < 1e6;
    const jump = finite && previousY !== null && Math.abs(y - previousY) > ySpan * 3.2;
    if (finite && !jump) {
      const px = mapX(x);
      const py = mapY(y);
      d += d ? ` L ${px.toFixed(2)} ${py.toFixed(2)}` : `M ${px.toFixed(2)} ${py.toFixed(2)}`;
    } else if (d) {
      paths.push({ d });
      d = '';
    }
    previousY = finite ? y : null;
  }
  if (d) paths.push({ d });
  return paths;
}

const geometry = computed<PlotGeometry | null>(() => {
  const fn = compiled.value.fn;
  if (!fn) return null;
  const [xmin, xmax] = xRange.value;
  const ySamples: number[] = [];
  for (let i = 0; i <= SAMPLES; i += 1) {
    const x = xmin + ((xmax - xmin) * i) / SAMPLES;
    let y: number;
    try {
      y = fn(x);
    } catch {
      y = NaN;
    }
    const safe = finiteValue(y);
    if (safe !== null) ySamples.push(safe);
  }
  for (const mark of spec.value.marks || []) {
    const value = finiteValue(mark.y ?? fn(mark.x));
    if (value !== null) ySamples.push(value);
  }
  const x0Value = finiteValue(fn(x0.value));
  if (x0Value !== null) ySamples.push(x0Value);
  if (showDerivative.value) {
    for (let i = 0; i <= SAMPLES; i += 60) {
      const x = xmin + ((xmax - xmin) * i) / SAMPLES;
      const safe = finiteValue(derivativeAt(fn, x));
      if (safe !== null) ySamples.push(safe);
    }
  }

  ySamples.sort((a, b) => a - b);
  let yMin = -1;
  let yMax = 1;
  if (ySamples.length) {
    const low = ySamples[Math.floor(ySamples.length * 0.02)];
    const high = ySamples[Math.min(ySamples.length - 1, Math.floor(ySamples.length * 0.98))];
    yMin = Math.min(low, 0);
    yMax = Math.max(high, 0);
    if (yMax - yMin < 0.01) {
      yMin -= 1;
      yMax += 1;
    }
    const padding = (yMax - yMin) * 0.14;
    yMin -= padding;
    yMax += padding;
  }
  const mapX = (x: number) => PAD.left + ((x - xmin) / (xmax - xmin)) * PLOT_W;
  const mapY = (y: number) => PAD.top + ((yMax - y) / (yMax - yMin)) * PLOT_H;
  const ySpan = yMax - yMin;

  const curvePaths = buildPaths(fn, mapX, mapY, [xmin, xmax], ySpan);
  const derivativePaths = showDerivative.value
    ? buildPaths((x) => derivativeAt(fn, x), mapX, mapY, [xmin, xmax], ySpan)
    : [];

  let tangentPath = '';
  if (showTangent.value) {
    const y0 = finiteValue(fn(x0.value));
    const slope = derivativeAt(fn, x0.value);
    if (y0 !== null && Number.isFinite(slope)) {
      const ya = y0 + slope * (xmin - x0.value);
      const yb = y0 + slope * (xmax - x0.value);
      if (Number.isFinite(ya) && Number.isFinite(yb)) {
        tangentPath = `M ${mapX(xmin).toFixed(2)} ${mapY(ya).toFixed(2)} L ${mapX(xmax).toFixed(2)} ${mapY(yb).toFixed(2)}`;
      }
    }
  }

  const xTicks = Array.from({ length: 5 }, (_, index) => {
    const value = xmin + ((xmax - xmin) * index) / 4;
    return { value, x: mapX(value) };
  });
  const yTicks = Array.from({ length: 5 }, (_, index) => {
    const value = yMin + ((yMax - yMin) * index) / 4;
    return { value, y: mapY(value) };
  });
  const gridX = Array.from({ length: 9 }, (_, index) => mapX(xmin + ((xmax - xmin) * index) / 8));
  const gridY = Array.from({ length: 7 }, (_, index) => mapY(yMin + ((yMax - yMin) * index) / 6));

  return {
    curvePaths,
    derivativePaths,
    tangentPath,
    xTicks,
    yTicks,
    gridX,
    gridY,
    yMin,
    yMax,
  };
});

const point = computed(() => {
  const fn = compiled.value.fn;
  const geo = geometry.value;
  if (!fn || !geo) return null;
  const [xmin, xmax] = xRange.value;
  const y = finiteValue(fn(x0.value));
  const slope = derivativeAt(fn, x0.value);
  if (y === null) return null;
  const px = PAD.left + ((x0.value - xmin) / (xmax - xmin)) * PLOT_W;
  const py = PAD.top + ((geo.yMax - y) / (geo.yMax - geo.yMin)) * PLOT_H;
  return { x: x0.value, y, slope, px, py };
});

const markViews = computed(() => {
  const fn = compiled.value.fn;
  const geo = geometry.value;
  if (!fn || !geo) return [];
  const [xmin, xmax] = xRange.value;
  return (spec.value.marks || [])
    .map((mark) => {
      let y: number | undefined = mark.y;
      if (y === undefined) {
        try {
          y = fn(mark.x);
        } catch {
          y = NaN;
        }
      }
      if (y === undefined || !Number.isFinite(y)) return null;
      return {
        ...mark,
        y,
        px: PAD.left + ((mark.x - xmin) / (xmax - xmin)) * PLOT_W,
        py: PAD.top + ((geo.yMax - y) / (geo.yMax - geo.yMin)) * PLOT_H,
      };
    })
    .filter((mark): mark is NonNullable<typeof mark> => !!mark);
});

const curveKey = computed(() => `${exprText.value}|${xRange.value[0]}|${xRange.value[1]}`);

function setExpression() {
  /* 输入框回车/失焦时已由 v-model 更新；保留函数让模板有明确的提交点 */
}

function clearExpression() {
  exprText.value = spec.value.expr;
}

function resetAll() {
  resetFromProps();
}

function close() {
  open.value = false;
}
</script>

<template>
  <section v-if="open" class="plot-aid">
    <div class="plot-aid__head">
      <div>
        <div class="eyebrow">GRAPH PAPER · 画图辅助</div>
        <h3 class="plot-aid__title">
          {{ nodeLabel }}
          <span class="plot-aid__sub">拖动 x，看函数值与切线怎么变</span>
        </h3>
      </div>
      <button class="icon-btn" type="button" aria-label="关闭画图辅助" @click="close">×</button>
    </div>

    <div class="plot-aid__controls">
      <label class="plot-aid__expr-box">
        <span>f(x) =</span>
        <input
          v-model="exprText"
          class="plot-aid__expr"
          spellcheck="false"
          aria-label="函数表达式"
          @change="setExpression"
          @keydown.enter.prevent="setExpression"
        />
        <button class="btn btn-ghost btn-sm" type="button" title="恢复题目给出的表达式" @click="clearExpression">还原</button>
      </label>
      <label class="plot-aid__check">
        <input v-model="showDerivative" type="checkbox" />
        导函数 f′(x)
      </label>
      <label class="plot-aid__check">
        <input v-model="showTangent" type="checkbox" />
        切线
      </label>
      <div class="plot-aid__range">
        <button type="button" title="缩小 x 范围" @click="changeRange(0.78)">−</button>
        <span>{{ formatNum(xRange[0]) }} … {{ formatNum(xRange[1]) }}</span>
        <button type="button" title="扩大 x 范围" @click="changeRange(1.28)">+</button>
        <button type="button" class="plot-aid__reset" @click="resetAll">重置</button>
      </div>
    </div>

    <div v-if="compiled.error" class="plot-aid__error">
      表达式写法暂不支持：{{ compiled.error }}。可以试试 <code>x^2</code>、<code>sin(x)/x</code>、<code>e^x</code>。
    </div>

    <template v-else-if="geometry">
      <div class="plot-aid__canvas">
        <svg
          class="plot-aid__svg"
          :viewBox="`0 0 ${W} ${H}`"
          role="img"
          :aria-label="`${nodeLabel} 函数图像，表达式 f(x)=${exprText}`"
        >
          <defs>
            <clipPath :id="clipId">
              <rect :x="PAD.left" :y="PAD.top" :width="PLOT_W" :height="PLOT_H" />
            </clipPath>
          </defs>

          <rect :x="PAD.left" :y="PAD.top" :width="PLOT_W" :height="PLOT_H" class="plot-aid__paper" />
          <line
            v-for="(x, index) in geometry.gridX"
            :key="`gx-${index}`"
            :x1="x"
            :y1="PAD.top"
            :x2="x"
            :y2="PAD.top + PLOT_H"
            class="plot-aid__grid"
          />
          <line
            v-for="(y, index) in geometry.gridY"
            :key="`gy-${index}`"
            :x1="PAD.left"
            :y1="y"
            :x2="PAD.left + PLOT_W"
            :y2="y"
            class="plot-aid__grid"
          />

          <template v-if="geometry.yMin <= 0 && geometry.yMax >= 0">
            <line
              :x1="PAD.left"
              :y1="PAD.top + PLOT_H * (geometry.yMax / (geometry.yMax - geometry.yMin))"
              :x2="PAD.left + PLOT_W"
              :y2="PAD.top + PLOT_H * (geometry.yMax / (geometry.yMax - geometry.yMin))"
              class="plot-aid__axis"
            />
          </template>
          <template v-if="xRange[0] <= 0 && xRange[1] >= 0">
            <line
              :x1="PAD.left + PLOT_W * ((0 - xRange[0]) / (xRange[1] - xRange[0]))"
              :y1="PAD.top"
              :x2="PAD.left + PLOT_W * ((0 - xRange[0]) / (xRange[1] - xRange[0]))"
              :y2="PAD.top + PLOT_H"
              class="plot-aid__axis"
            />
          </template>

          <g clip-path="url(#plot-clip)">
            <path
              v-for="(curve, index) in geometry.curvePaths"
              :key="`curve-${curveKey}-${index}`"
              :d="curve.d"
              pathLength="1"
              class="plot-aid__curve"
            />
            <path
              v-for="(curve, index) in geometry.derivativePaths"
              :key="`derivative-${exprText}-${index}`"
              :d="curve.d"
              pathLength="1"
              class="plot-aid__curve plot-aid__curve--derivative"
            />
            <path v-if="geometry.tangentPath && showTangent" :d="geometry.tangentPath" class="plot-aid__tangent" />
          </g>

          <circle
            v-for="(mark, index) in markViews"
            :key="`mark-${index}`"
            :cx="mark.px"
            :cy="mark.py"
            r="4.2"
            class="plot-aid__mark"
            :class="`plot-aid__mark--${mark.kind || 'point'}`"
          />
          <text
            v-for="(mark, index) in markViews"
            :key="`mark-label-${index}`"
            :x="mark.px + 7"
            :y="mark.py - 6"
            class="plot-aid__mark-label"
          >
            {{ formatNum(mark.x) }}
          </text>

          <circle v-if="point" :cx="point.px" :cy="point.py" r="4.5" class="plot-aid__point" />
          <line
            v-if="point"
            :x1="point.px"
            :y1="point.py"
            :x2="point.px"
            :y2="PAD.top + PLOT_H"
            class="plot-aid__drop"
          />

          <text
            v-for="tick in geometry.xTicks"
            :key="`xt-${tick.value}`"
            :x="tick.x"
            :y="PAD.top + PLOT_H + 18"
            text-anchor="middle"
            class="plot-aid__tick"
          >
            {{ formatNum(tick.value) }}
          </text>
          <text
            v-for="tick in geometry.yTicks"
            :key="`yt-${tick.value}`"
            :x="PAD.left - 8"
            :y="tick.y + 3"
            text-anchor="end"
            class="plot-aid__tick"
          >
            {{ formatNum(tick.value) }}
          </text>
        </svg>

        <div class="plot-aid__legend">
          <span><i class="plot-aid__dot plot-aid__dot--curve" /> f(x)</span>
          <span v-if="showDerivative"><i class="plot-aid__dot plot-aid__dot--derivative" /> f′(x)</span>
          <span v-if="showTangent"><i class="plot-aid__dot plot-aid__dot--tangent" /> 切线</span>
          <span v-if="markViews.length"><i class="plot-aid__dot plot-aid__dot--mark" /> 题目关键点</span>
        </div>
      </div>

      <div class="plot-aid__explore">
        <span>观察点</span>
        <input
          v-model.number="x0"
          type="range"
          :min="xRange[0]"
          :max="xRange[1]"
          :step="(xRange[1] - xRange[0]) / 240"
          aria-label="拖动观察点"
        />
        <output class="plot-aid__readout">
          <b>x = {{ formatNum(x0) }}</b>
          <span>f(x) = {{ point ? formatNum(point.y) : '无定义' }}</span>
          <span v-if="point">k = {{ Number.isFinite(point.slope) ? formatNum(point.slope) : '—' }}</span>
        </output>
      </div>
    </template>
  </section>
</template>
