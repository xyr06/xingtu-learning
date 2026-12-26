<template>
	<view class="sr-card" :class="{ 'sr-card--full': fullScreen }">
		<view class="sr-head">
			<view class="sr-head__copy">
				<text class="t-action">{{ title || '交互演示：普通最小二乘法与残差平方和' }}</text>
				<text v-if="caption" class="t-caption">{{ caption }}</text>
			</view>
			<text class="t-caption sr-link" role="button" @click="fullScreen = !fullScreen">
				{{ fullScreen ? '退出全屏' : '全屏演示' }}
			</text>
		</view>

		<!-- 实时方程与 SSE 指标 -->
		<view class="sr-metrics">
			<view class="sr-metric-item">
				<text class="t-caption">当前拟合直线</text>
				<text class="t-mono t-num sr-eq">Ŷ = {{ fmt(aVal) }} + {{ fmt(bVal) }} X</text>
			</view>
			<view class="sr-metric-item sr-metric-item--right">
				<text class="t-caption">残差平方和 SSE</text>
				<text class="t-title t-num sr-sse" :class="{ 'sr-sse--opt': isNearOptimal }">{{ fmt(calc.sse, 4) }}</text>
			</view>
		</view>

		<!-- SVG 散点、拟合直线与红褐虚线残差竖线（文字标注采用原生层叠加，兼容 uni-app 编译） -->
		<view class="sr-plot-wrap">
			<view class="sr-plot-stage">
				<svg class="sr-svg" viewBox="0 0 320 210" xmlns="http://www.w3.org/2000/svg">
					<!-- 网格与坐标轴 -->
					<line x1="36" y1="180" x2="300" y2="180" stroke="var(--line)" stroke-width="1.2" />
					<line x1="36" y1="18" x2="36" y2="180" stroke="var(--line)" stroke-width="1.2" />
					<line v-for="gy in [140, 100, 60, 20]" :key="gy" x1="36" :y1="gy" x2="300" :y2="gy" stroke="var(--line-soft)" stroke-width="1" />

					<!-- 拟合直线 -->
					<line
						:x1="px(xRange.min)" :y1="py(aVal + bVal * xRange.min)"
						:x2="px(xRange.max)" :y2="py(aVal + bVal * xRange.max)"
						stroke="var(--brand)" stroke-width="2.4"
					/>

					<!-- 残差竖线（红褐 + 虚线双重编码，不单靠颜色） -->
					<line
						v-for="(pt, idx) in calc.points"
						:key="'res-' + idx"
						:x1="px(pt.x)" :y1="py(pt.y)"
						:x2="px(pt.x)" :y2="py(pt.yHat)"
						stroke="var(--danger)" stroke-width="2.2" stroke-dasharray="4 3"
					/>

					<!-- 样本散点 -->
					<circle
						v-for="(pt, idx) in calc.points"
						:key="'pt-' + idx"
						:cx="px(pt.x)" :cy="py(pt.y)"
						r="5"
						fill="var(--ink)"
					/>
				</svg>

				<!-- X / Y 轴刻度与样本点残差标注 -->
				<text
					v-for="tx in xTicks"
					:key="'tx-' + tx"
					class="sr-tick sr-tick--x t-num"
					:style="{ left: `${(px(tx) / 320) * 100}%` }"
				>{{ tx }}</text>
				<text
					v-for="ty in yTicks"
					:key="'ty-' + ty"
					class="sr-tick sr-tick--y t-num"
					:style="{ top: `${(py(ty) / 210) * 100}%` }"
				>{{ ty }}</text>
				<text
					v-for="(pt, idx) in calc.points"
					:key="'lbl-' + idx"
					class="sr-pt-label t-num"
					:style="pointLabelStyle(pt, idx)"
				>({{ pt.x }},{{ pt.y }}) e={{ fmt(pt.residual, 2) }}</text>
			</view>
		</view>

		<!-- 滑杆 + 精确数值输入双向同步 -->
		<view class="sr-controls">
			<view class="sr-ctrl-row">
				<text class="t-meta sr-ctrl-label">截距 a</text>
				<slider
					class="sr-slider"
					:min="-200" :max="400" :step="5"
					:value="Math.round(aVal * 100)"
					activeColor="#285f50"
					backgroundColor="#dddcd1"
					block-size="18"
					@changing="onASlider"
					@change="onASlider"
				/>
				<input
					class="sr-num-input t-num"
					:value="aInput"
					type="text"
					@input="onAInput"
					@blur="syncInputs"
				/>
			</view>

			<view class="sr-ctrl-row">
				<text class="t-meta sr-ctrl-label">斜率 b</text>
				<slider
					class="sr-slider"
					:min="-100" :max="350" :step="5"
					:value="Math.round(bVal * 100)"
					activeColor="#285f50"
					backgroundColor="#dddcd1"
					block-size="18"
					@changing="onBSlider"
					@change="onBSlider"
				/>
				<input
					class="sr-num-input t-num"
					:value="bInput"
					type="text"
					@input="onBInput"
					@blur="syncInputs"
				/>
			</view>
		</view>

		<view v-if="inputNotice" class="sr-notice">
			<text class="t-caption">{{ inputNotice }}</text>
		</view>

		<view class="sr-actions">
			<text class="t-caption sr-action-btn" role="button" @click="applyPreset(initialA, initialB)">重置初始 (a={{ fmt(initialA, 1) }}, b={{ fmt(initialB, 1) }})</text>
			<text class="t-caption sr-action-btn sr-action-btn--brand" role="button" @click="applyOptimal">查看最优 OLS 解</text>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { clampParam, computeRegressionSSE, solveOptimalOLS } from '@/utils/regressionMath.js';
import { formatSignedNumber } from '@/utils/format.js';

const props = defineProps({
	title: { type: String, default: '' },
	caption: { type: String, default: '' },
	x: { type: Array, default: () => [1, 2, 3] },
	y: { type: Array, default: () => [2, 4, 5] },
	initialA: { type: Number, default: 0 },
	initialB: { type: Number, default: 2 }
});

const aVal = ref(props.initialA);
const bVal = ref(props.initialB);
const aInput = ref(String(props.initialA));
const bInput = ref(String(props.initialB));
const inputNotice = ref('');
const fullScreen = ref(false);

const optimal = computed(() => solveOptimalOLS(props.x, props.y));
const calc = computed(() => computeRegressionSSE(props.x, props.y, aVal.value, bVal.value));
const isNearOptimal = computed(() => Math.abs(calc.value.sse - optimal.value.sse) < 0.02);

// 动态坐标系映射：默认 x in [0, 4], y in [0, 7]，样本超出时自动扩展边界
const xRange = computed(() => {
	const xs = Array.isArray(props.x) ? props.x.map(Number).filter(Number.isFinite) : [];
	const minVal = xs.length ? Math.min(0, ...xs) : 0;
	const maxVal = xs.length ? Math.max(4, ...xs) : 4;
	const span = Math.max(1, maxVal - minVal);
	return { min: minVal, max: maxVal, span };
});

const yRange = computed(() => {
	const ys = Array.isArray(props.y) ? props.y.map(Number).filter(Number.isFinite) : [];
	const minVal = ys.length ? Math.min(0, ...ys) : 0;
	const maxVal = ys.length ? Math.max(7, ...ys) : 7;
	const span = Math.max(1, maxVal - minVal);
	return { min: minVal, max: maxVal, span };
});

const xTicks = computed(() => {
	const { min, max } = xRange.value;
	if (min === 0 && max === 4) return [0, 1, 2, 3, 4];
	return [0, 0.25, 0.5, 0.75, 1].map((r) => Number((min + (max - min) * r).toFixed(1)));
});

const yTicks = computed(() => {
	const { min, max } = yRange.value;
	if (min === 0 && max === 7) return [0, 2, 4, 6];
	return [0, 0.33, 0.67, 1].map((r) => Number((min + (max - min) * r).toFixed(1)));
});

const px = (x) => {
	const { min, span } = xRange.value;
	const clamped = Math.min(min + span * 1.05, Math.max(min - span * 0.05, x));
	return 36 + ((clamped - min) / span) * 256;
};
const py = (y) => {
	const { min, span } = yRange.value;
	const clamped = Math.min(min + span * 1.05, Math.max(min - span * 0.05, y));
	return 180 - ((clamped - min) / span) * 160;
};

function fmt(n, digits = 2) {
	return formatSignedNumber(Number(n.toFixed(digits)), digits);
}

function pointLabelStyle(pt, idx) {
	const leftPct = (px(pt.x) / 320) * 100;
	const topPct = (py(pt.y) / 210) * 100;
	const alignRight = idx === calc.value.points.length - 1;
	return {
		left: alignRight ? 'auto' : `${Math.min(72, leftPct + 3)}%`,
		right: alignRight ? `${Math.max(4, 100 - leftPct + 3)}%` : 'auto',
		top: `${Math.max(6, topPct - 10)}%`
	};
}

function onASlider(e) {
	inputNotice.value = '';
	aVal.value = Number((Number(e.detail.value) / 100).toFixed(2));
	aInput.value = String(aVal.value);
}

function onBSlider(e) {
	inputNotice.value = '';
	bVal.value = Number((Number(e.detail.value) / 100).toFixed(2));
	bInput.value = String(bVal.value);
}

function onAInput(e) {
	const raw = e.detail.value;
	aInput.value = raw;
	const parsed = Number(String(raw).replace(/\u2212/g, '-').trim());
	if (!Number.isFinite(parsed)) {
		inputNotice.value = '请输入有效数值（截距范围 −2 至 4）。';
		return;
	}
	const clamped = clampParam(parsed, -2, 4, aVal.value);
	inputNotice.value = clamped !== parsed ? '截距超出演示范围，已自动限制在 [−2, 4]。' : '';
	aVal.value = clamped;
}

function onBInput(e) {
	const raw = e.detail.value;
	bInput.value = raw;
	const parsed = Number(String(raw).replace(/\u2212/g, '-').trim());
	if (!Number.isFinite(parsed)) {
		inputNotice.value = '请输入有效数值（斜率范围 −1 至 3.5）。';
		return;
	}
	const clamped = clampParam(parsed, -1, 3.5, bVal.value);
	inputNotice.value = clamped !== parsed ? '斜率超出演示范围，已自动限制在 [−1, 3.5]。' : '';
	bVal.value = clamped;
}

function syncInputs() {
	aInput.value = String(Number(aVal.value.toFixed(2)));
	bInput.value = String(Number(bVal.value.toFixed(2)));
}

function applyPreset(a, b) {
	inputNotice.value = '';
	aVal.value = a;
	bVal.value = b;
	syncInputs();
}

function applyOptimal() {
	inputNotice.value = '已定位至最小二乘最优解（最小残差平方和）。';
	aVal.value = Number(optimal.value.a.toFixed(4));
	bVal.value = Number(optimal.value.b.toFixed(4));
	aInput.value = String(Number(optimal.value.a.toFixed(2)));
	bInput.value = String(Number(optimal.value.b.toFixed(2)));
}
</script>

<style lang="scss" scoped>
.sr-card {
	padding: 16px;
	border-radius: 10px;
	background-color: var(--paper-sunk);
	border: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 12px;
}

.sr-card--full {
	position: fixed;
	inset: 0;
	z-index: 150;
	border-radius: 0;
	background-color: var(--paper);
	padding: calc(var(--status-bar-height, 0px) + 16px) var(--gutter) 24px;
	overflow-y: auto;
}

.sr-head {
	display: flex;
	align-items: flex-start;
	justify-content: space-between;
	gap: 10px;
}

.sr-head__copy {
	flex: 1;
	min-width: 0;
	display: flex;
	flex-direction: column;
	gap: 3px;
}

.sr-link {
	color: var(--brand);
	font-weight: 600;
	flex-shrink: 0;
	cursor: pointer;
}

.sr-metrics {
	display: flex;
	align-items: flex-end;
	justify-content: space-between;
	gap: 12px;
	padding: 10px 12px;
	background-color: var(--paper-raised);
	border-radius: 8px;
	border: 1px solid var(--line-soft);
}

.sr-metric-item {
	display: flex;
	flex-direction: column;
	gap: 2px;
}

.sr-metric-item--right {
	align-items: flex-end;
}

.sr-eq {
	font-size: 14px;
	font-weight: 600;
}

.sr-sse {
	font-size: 22px;
	line-height: 26px;
	color: var(--danger);
}

.sr-sse--opt {
	color: var(--brand);
}

.sr-plot-wrap {
	width: 100%;
	background-color: var(--paper-raised);
	border: 1px solid var(--line-soft);
	border-radius: 8px;
	padding: 6px;
	box-sizing: border-box;
}

.sr-plot-stage {
	position: relative;
	width: 100%;
}

.sr-svg {
	width: 100%;
	height: auto;
	display: block;
}

.sr-tick {
	position: absolute;
	font-size: 11px;
	line-height: 14px;
	color: var(--muted);
	pointer-events: none;
}

.sr-tick--x {
	bottom: 2px;
	transform: translateX(-50%);
}

.sr-tick--y {
	left: 4px;
	transform: translateY(-50%);
}

.sr-pt-label {
	position: absolute;
	font-size: 10px;
	line-height: 14px;
	color: var(--ink-body);
	background-color: rgba(255, 253, 246, 0.88);
	padding: 1px 4px;
	border-radius: 4px;
	white-space: nowrap;
	pointer-events: none;
}

.sr-controls {
	display: flex;
	flex-direction: column;
	gap: 8px;
}

.sr-ctrl-row {
	display: flex;
	align-items: center;
	gap: 8px;
}

.sr-ctrl-label {
	width: 48px;
	flex-shrink: 0;
}

.sr-slider {
	flex: 1;
	margin: 0;
}

.sr-num-input {
	width: 60px;
	height: 34px;
	padding: 0 8px;
	border-radius: 6px;
	border: 1px solid var(--line);
	background-color: var(--paper-raised);
	color: var(--ink);
	font-size: 14px;
	text-align: center;
	box-sizing: border-box;
}

.sr-notice {
	padding: 6px 10px;
	border-radius: 6px;
	background-color: var(--brand-soft);
}

.sr-actions {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 10px;
	flex-wrap: wrap;
}

.sr-action-btn {
	padding: 6px 12px;
	border-radius: 6px;
	background-color: var(--paper-raised);
	border: 1px solid var(--line);
	color: var(--ink);
	cursor: pointer;
}

.sr-action-btn--brand {
	background-color: var(--brand-soft);
	border-color: var(--brand);
	color: var(--brand-press);
	font-weight: 600;
}
</style>
