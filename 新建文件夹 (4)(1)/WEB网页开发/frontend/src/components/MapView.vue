<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue';
import { K, NODE_MAP, NODES, ancestorsOf, childrenOf, depthOf } from '@/lib/knowledge';
import { evidenceOf, isPending, isResolved, masteryOf, type StudentState } from '@/lib/student';

const props = defineProps<{
  focusNode: string | null;
  student: StudentState;
}>();

const emit = defineEmits<{
  (e: 'focus', id: string): void;
  (e: 'ask', prompt: string): void;
  (e: 'practice', nodeId: string): void;
  (e: 'diagnose'): void;
}>();

interface Placed {
  id: string;
  x: number;
  y: number;
  lane: number;
  depth: number;
}

interface EdgeView {
  key: number;
  d: string;
  stroke: string;
  width: number;
  dash?: string;
  opacity: number;
  live: boolean;
}

const NODE_GAP = 36;
const COL_GAP = 120;
const LEFT = 140;
const TOP = 68;
const LANE_GAP = 18;
const TRUNC = 8;
const MIN_ZOOM = 0.58;
const MAX_ZOOM = 1.32;
const DEFAULT_ZOOM = 0.84;

function truncate(s: string, n = TRUNC) {
  return s.length > n ? `${s.slice(0, n)}…` : s;
}

const books: string[] = [];
for (const n of NODES) if (!books.includes(n.book)) books.push(n.book);

const memo: Record<string, number> = {};
const byCell: Record<string, string[]> = {};
let maxDepth = 0;
for (const n of NODES) {
  const d = depthOf(n.id, memo);
  maxDepth = Math.max(maxDepth, d);
  const key = `${n.book}|${d}`;
  (byCell[key] = byCell[key] || []).push(n.id);
}

/* 每个教材泳道按「同一深度最多几个节点」动态撑开，避免 6 个节点挤在一条线上 */
const laneDrafts = books.map((book) => {
  let maxCell = 1;
  for (const [key, ids] of Object.entries(byCell)) {
    if (key.startsWith(`${book}|`)) maxCell = Math.max(maxCell, ids.length);
  }
  return {
    book,
    level: NODES.find((n) => n.book === book)?.level || 'sen',
    count: NODES.filter((n) => n.book === book).length,
    height: Math.max(112, 76 + maxCell * NODE_GAP),
  };
});

let laneY = TOP;
const lanes = laneDrafts.map((lane) => {
  const placedLane = { ...lane, y: laneY };
  laneY += lane.height + LANE_GAP;
  return placedLane;
});
const height = laneY + 28;

const placed: Placed[] = [];
for (const n of NODES) {
  const lane = books.indexOf(n.book);
  const d = depthOf(n.id, memo);
  const cell = byCell[`${n.book}|${d}`] || [n.id];
  const idx = cell.indexOf(n.id);
  const laneInfo = lanes[lane];
  placed.push({
    id: n.id,
    x: LEFT + d * COL_GAP,
    y: laneInfo.y + laneInfo.height / 2 + (idx - (cell.length - 1) / 2) * NODE_GAP,
    lane,
    depth: d,
  });
}

const width = LEFT + maxDepth * COL_GAP + 130;
const pos: Record<string, Placed> = Object.fromEntries(placed.map((p) => [p.id, p]));
const depthTicks = Array.from({ length: maxDepth + 1 }, (_, d) => d);

const scrollRef = ref<HTMLDivElement | null>(null);
const zoom = ref(DEFAULT_ZOOM);
const panning = ref(false);
const zoomPercent = computed(() => Math.round(zoom.value * 100));
const scaledWidth = computed(() => Math.round(width * zoom.value));
const scaledHeight = computed(() => Math.round(height * zoom.value));

function clampZoom(value: number): number {
  return Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, value));
}

function changeZoom(delta: number) {
  zoom.value = clampZoom(Number((zoom.value + delta).toFixed(2)));
}

function fitWidth() {
  const el = scrollRef.value;
  if (!el) return;
  zoom.value = clampZoom(Math.min(1, (el.clientWidth - 24) / width));
}

let panStart: { x: number; y: number; left: number; top: number } | null = null;

function onMapPointerDown(event: PointerEvent) {
  if (event.pointerType !== 'mouse' || event.button !== 0) return;
  const target = event.target as Element | null;
  if (target?.closest('.map-node')) return;
  const el = scrollRef.value;
  if (!el) return;
  panStart = { x: event.clientX, y: event.clientY, left: el.scrollLeft, top: el.scrollTop };
  panning.value = true;
  el.setPointerCapture?.(event.pointerId);
}

function onMapPointerMove(event: PointerEvent) {
  if (!panStart) return;
  const el = scrollRef.value;
  if (!el) return;
  event.preventDefault();
  el.scrollLeft = panStart.left - (event.clientX - panStart.x);
  el.scrollTop = panStart.top - (event.clientY - panStart.y);
}

function onMapPointerUp(event: PointerEvent) {
  panStart = null;
  panning.value = false;
  const el = scrollRef.value;
  if (el?.hasPointerCapture?.(event.pointerId)) el.releasePointerCapture(event.pointerId);
}

const lineage = computed<Set<string>>(() => {
  const focus = props.focusNode;
  if (!focus) return new Set();
  const set = new Set<string>([focus]);
  for (const ancestor of ancestorsOf(focus)) set.add(ancestor.id);
  return set;
});

const edgeViews = computed<EdgeView[]>(() => {
  const views: EdgeView[] = [];
  K.edges.forEach((edge, index) => {
    const from = edge[0];
    const to = edge[1];
    const cross = !!edge[2];
    const a = pos[from];
    const b = pos[to];
    if (!a || !b) return;
    const focus = props.focusNode;
    const onLine = focus
      ? (lineage.value.has(from) && lineage.value.has(to)) || from === focus || to === focus
      : false;
    const live = !!focus && onLine;
    const dim = !!focus && !onLine;
    const midX = (a.x + b.x) / 2;
    views.push({
      key: index,
      d: `M ${a.x} ${a.y} C ${midX} ${a.y}, ${midX} ${b.y}, ${b.x} ${b.y}`,
      stroke: cross
        ? 'rgba(168,52,42,0.55)'
        : onLine
          ? 'rgba(168,52,42,0.85)'
          : 'rgba(28,25,20,0.16)',
      width: cross ? 1.3 : onLine ? 1.8 : 1,
      dash: cross ? '4 4' : live ? '6 6' : undefined,
      opacity: dim ? 0.12 : 1,
      live,
    });
  });
  return views;
});

const nodeViews = computed(() => {
  const views = [];
  for (const p of placed) {
    const n = NODE_MAP[p.id];
    if (!n) continue;
    const m = masteryOf(props.student, p.id);
    const ev = evidenceOf(props.student, p.id);
    const resolved = isResolved(props.student, p.id);
    const broken = isPending(props.student, p.id);
    const r = 7 + Math.round(m / 22);
    const isFocus = props.focusNode === p.id;
    const dim = !!props.focusNode && !lineage.value.has(p.id);
    const color = resolved ? 'var(--sage)' : broken ? 'var(--red)' : m < 65 ? 'var(--gold)' : 'var(--paper-2)';
    const stroke = resolved
      ? 'var(--sage)'
      : broken
        ? 'var(--red)'
        : n.level === 'uni'
          ? 'var(--blue)'
          : 'var(--gold)';
    views.push({
      ...p,
      n,
      m,
      ev,
      resolved,
      broken,
      r,
      isFocus,
      dim,
      color,
      stroke,
      label: truncate(n.label),
      title: `${n.code} ${n.label} · 掌握 ${m}% · 证据 ${ev.ok}/${ev.n}`,
    });
  }
  return views;
});

const selected = computed(() => (props.focusNode ? NODE_MAP[props.focusNode] ?? null : null));
const evidence = computed(() => (props.focusNode ? evidenceOf(props.student, props.focusNode) : { ok: 0, n: 0 }));
const mastery = computed(() => (props.focusNode ? masteryOf(props.student, props.focusNode) : 0));
const prereqs = computed(() => (props.focusNode ? ancestorsOf(props.focusNode) : []));
const children = computed(() => (props.focusNode ? childrenOf(props.focusNode) : []));
const intro = computed(() => (props.focusNode ? K.intros[props.focusNode] ?? null : null));
const tips = computed(() => (props.focusNode ? K.tips[props.focusNode] || [] : []));

async function scrollToFocus() {
  const id = props.focusNode;
  if (!id) return;
  await nextTick();
  const p = pos[id];
  const el = scrollRef.value;
  if (!p || !el) return;
  el.scrollTo({
    left: Math.max(0, p.x * zoom.value - 380),
    top: Math.max(0, p.y * zoom.value - 260),
    behavior: 'smooth',
  });
}

onMounted(() => {
  if (props.focusNode) void scrollToFocus();
});

watch(
  () => props.focusNode,
  (id) => {
    if (id) void scrollToFocus();
  },
);

function onNodeKeydown(event: KeyboardEvent, id: string) {
  if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault();
    emit('focus', id);
  }
}

function askSelected() {
  const node = selected.value;
  if (!node) return;
  emit('ask', `请讲讲「${node.code} ${node.label}」，再出一道能检验我是否掌握的题。`);
}

function practiceSelected() {
  if (selected.value) emit('practice', selected.value.id);
}
</script>

<template>
    <div class="page-head">
      <div>
        <div class="eyebrow">KNOWLEDGE ATLAS · 跨学段知识谱系</div>
        <h1 class="h1">一条补课链，<em>先修在哪</em></h1>
        <p class="lede">
          {{ K.meta.nodeCount }} 个节点、{{ K.meta.edgeCount }} 条前置边、{{ lanes.length }}
          条教材泳道。左边的根是地基，越往右越靠近你现在卡住的那一节；红色虚线是高中→大学的跨学段连接。
        </p>
      </div>
      <div class="head-aside">
        <div>{{ K.meta.nodeCount }} 节点 · {{ K.meta.edgeCount }} 前置边</div>
        <div>无环 · 全可达（单测校验）</div>
      </div>
    </div>

    <div class="map-tools">
      <span class="map-tools__hint">拖动平移 · 点节点看档案 · 红色虚线是跨学段连接</span>
      <div class="map-zoom" aria-label="知识谱系缩放">
        <button type="button" aria-label="缩小" @click="changeZoom(-0.08)">−</button>
        <span class="map-zoom__pct">{{ zoomPercent }}%</span>
        <button type="button" aria-label="放大" @click="changeZoom(0.08)">+</button>
        <button type="button" class="map-zoom__fit" @click="fitWidth">适配宽度</button>
      </div>
    </div>

    <div class="map-layout">
      <div class="map-wrap">
        <div
          ref="scrollRef"
          class="map-scroll"
          :class="{ panning }"
          @pointerdown="onMapPointerDown"
          @pointermove="onMapPointerMove"
          @pointerup="onMapPointerUp"
          @pointercancel="onMapPointerUp"
          @pointerleave="onMapPointerUp"
        >
          <svg
            class="map-svg"
            :width="scaledWidth"
            :height="scaledHeight"
            :viewBox="`0 0 ${width} ${height}`"
            role="img"
            aria-label="跨学段知识谱系"
          >
            <!-- 泳道底色 -->
            <g v-for="(ln, i) in lanes" :key="ln.book">
              <rect
                :x="0"
                :y="ln.y"
                :width="width"
                :height="ln.height"
                :fill="i % 2 === 0 ? 'rgba(28,25,20,0.018)' : 'transparent'"
              />
              <line
                :x1="0"
                :y1="ln.y"
                :x2="width"
                :y2="ln.y"
                stroke="rgba(28,25,20,0.045)"
              />
              <text
                :x="16"
                :y="ln.y + 28"
                :font-size="11"
                :fill="ln.level === 'sen' ? 'var(--gold)' : 'var(--blue)'"
                font-family="var(--serif)"
                letter-spacing="0.04em"
              >
                {{ ln.book }} · {{ ln.count }}
              </text>
            </g>

            <!-- 列刻度 -->
            <g v-for="d in depthTicks" :key="d">
              <line
                :x1="LEFT + d * COL_GAP"
                :y1="TOP - 14"
                :x2="LEFT + d * COL_GAP"
                :y2="height - 26"
                stroke="rgba(28,25,20,0.05)"
              />
              <text
                :x="LEFT + d * COL_GAP"
                :y="TOP - 22"
                :font-size="8.5"
                fill="var(--ink-3)"
                text-anchor="middle"
                font-family="var(--mono)"
              >
                {{ d === 0 ? '根' : d }}
              </text>
            </g>

            <!-- 前置边 -->
            <path
              v-for="edge in edgeViews"
              :key="edge.key"
              class="edge-line"
              :class="{ live: edge.live }"
              :d="edge.d"
              fill="none"
              :stroke="edge.stroke"
              :stroke-width="edge.width"
              :stroke-dasharray="edge.dash"
              :opacity="edge.opacity"
            />

            <!-- 节点 -->
            <g
              v-for="node in nodeViews"
              :key="node.id"
              class="map-node"
              :opacity="node.dim ? 0.28 : 1"
              :tabindex="0"
              role="button"
              :aria-label="`${node.n.code} ${node.n.label}`"
              @click="emit('focus', node.id)"
              @keydown="onNodeKeydown($event, node.id)"
            >
              <title>{{ node.title }}</title>
              <circle
                v-if="node.isFocus"
                :cx="node.x"
                :cy="node.y"
                :r="node.r + 7"
                fill="none"
                stroke="var(--red)"
                :stroke-width="1.4"
                stroke-dasharray="3 3"
              />
              <circle
                :cx="node.x"
                :cy="node.y"
                :r="node.r"
                :fill="node.color"
                :stroke="node.stroke"
                :stroke-width="node.isFocus ? 2.4 : 1.5"
              />
              <text
                :x="node.x"
                :y="node.y - node.r - 8"
                text-anchor="middle"
                :font-size="9.6"
                fill="var(--ink-2)"
                style="font-family: var(--sans)"
              >
                {{ node.label }}
              </text>
            </g>
          </svg>
        </div>
        <div class="map-legend">
          <span><i class="dot open" /> 未开始</span>
          <span><i class="dot mastered" /> 已掌握（2 次正确证据）</span>
          <span><i class="dot broken" /> 断点（待修复）</span>
          <span><i class="dot frontier" /> 待巩固</span>
          <span>圆越大 = 掌握度越高</span>
        </div>
      </div>

      <aside class="sheet map-side">
        <template v-if="selected">
          <div class="sheet-head">
            <h2 class="sheet-title">节点档案</h2>
            <span class="sheet-meta">{{ selected.level === 'sen' ? '高中' : '大学' }}</span>
          </div>
          <div class="node-code">{{ selected.code }} · {{ selected.chapter }}</div>
          <div class="node-title">{{ selected.label }}</div>
          <div class="node-book">{{ selected.book }}</div>

          <div class="ev-bar">
            <span>证据</span>
            <span class="ev-cells">
              <i v-for="i in [0, 1]" :key="i" class="ev-cell" :class="{ on: i < Math.min(2, evidence.ok) }" />
            </span>
            <span>{{ evidence.ok }}/{{ evidence.n }}</span>
            <span style="margin-left: auto">掌握度 {{ mastery }}%</span>
          </div>

          <template v-if="intro">
            <div class="report-sub" style="margin-top: 16px">它是什么</div>
            <p style="font-family: var(--serif); font-size: 13.5px; line-height: 1.85; margin: 0; color: var(--ink-2)">
              {{ intro.one }}
            </p>
            <div v-if="intro.trap" class="trap-box" style="margin-top: 12px">
              <b>最常见的坑</b><span>{{ intro.trap }}</span>
            </div>
          </template>

          <template v-if="prereqs.length">
            <div class="report-sub">前置链（从近到远）</div>
            <div class="anc-list">
              <button
                v-for="ancestor in prereqs"
                :key="ancestor.id"
                type="button"
                class="anc-item"
                @click="emit('focus', ancestor.id)"
              >
                <span class="anc-code">{{ ancestor.code }}</span>{{ ancestor.label }}
              </button>
            </div>
          </template>

          <template v-if="children.length">
            <div class="report-sub">直接后继</div>
            <div class="anc-list">
              <button
                v-for="child in children"
                :key="child.id"
                type="button"
                class="anc-item"
                @click="emit('focus', child.id)"
              >
                <span class="anc-code">{{ child.code }}</span>{{ child.label }}
              </button>
            </div>
          </template>

          <template v-if="tips.length">
            <div class="report-sub">做题提示</div>
            <ul style="margin: 0; padding-left: 18px; font-size: 12.5px; line-height: 1.8; color: var(--ink-2)">
              <li v-for="(tip, i) in tips" :key="i">{{ tip }}</li>
            </ul>
          </template>

          <div class="node-actions">
            <button class="btn btn-primary btn-sm" type="button" @click="askSelected">让学伴讲</button>
            <button class="btn btn-ghost btn-sm" type="button" @click="practiceSelected">做这节题</button>
            <button class="btn btn-ghost btn-sm" type="button" @click="emit('diagnose')">回诊断台</button>
          </div>
        </template>
        <div v-else class="report-empty" style="min-height: 280px">
          <div class="seal-big" style="width: 72px; height: 72px; font-size: 36px">谱</div>
          <h3>点一个节点</h3>
          <p>看它的前置链、证据与易错点。红色虚线圈表示它已经进入你的错题本，等两次正确证据来愈合。</p>
        </div>
      </aside>
    </div>
</template>
