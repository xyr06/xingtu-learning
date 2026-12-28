<template>
	<XtPage reader>
		<XtTopBar :title="pageNo ? `课件原页 · P${pageNo}` : '课件原页'" @back="handleBack">
			<template #right>
				<text v-if="isDevMock || pageData" class="t-caption src-toggle" role="button" @click="showHighlight = !showHighlight">
					{{ showHighlight ? '隐藏高亮' : '显示高亮' }}
				</text>
			</template>
		</XtTopBar>

		<view class="src-main">
			<view v-if="loading" class="slide-sheet">
				<text class="slide-title">正在读取课件原页…</text>
				<text class="slide-sub">正在校验资料访问权限并加载原页预览。</text>
			</view>

			<view v-else-if="errorMsg" class="slide-sheet">
				<text class="slide-title">原页暂不可预览</text>
				<text class="slide-sub">{{ errorMsg }}</text>
				<view class="src-err-actions">
					<XtButton v-if="canRetry" variant="secondary" label="重试" @click="loadPage" />
					<XtButton variant="text" label="返回" @click="handleBack" />
				</view>
			</view>

			<template v-else-if="!isDevMock && pageData">
				<view class="src-head">
					<text class="t-meta">{{ materialLabel }}{{ formattedVersionTag ? ` · ${formattedVersionTag}` : '' }}</text>
					<text class="t-title">第 {{ pageNo }} 页{{ regionDisplay ? ` · ${regionDisplay}` : '' }}</text>
					<text v-if="quoteDisplay" class="t-caption">引用段落：{{ quoteDisplay }}</text>
					<view class="src-zoom-row">
						<text class="t-caption">缩放比例</text>
						<view class="src-zoom-pills">
							<text
								v-for="z in [1, 1.25, 1.5]"
								:key="z"
								class="t-caption t-num src-zoom-pill"
								:class="{ active: zoom === z }"
								@click="zoom = z"
							>{{ Math.round(z * 100) }}%</text>
						</view>
					</view>
				</view>

				<scroll-view scroll-x class="src-canvas-scroll">
					<view class="src-canvas" :style="{ width: `${Math.round(346 * zoom)}px` }">
						<view class="slide-sheet">
							<image
								v-if="!previewBroken && (pageData.previewUrl || pageData.imageUrl)"
								:src="pageData.previewUrl || pageData.imageUrl"
								mode="widthFix"
								class="src-preview-img"
								@error="previewBroken = true"
							/>
							<text v-if="previewBroken" class="slide-sub">原页图片加载失败，可参考下方识别文本或返回学习页。</text>
							<view v-if="Array.isArray(pageData.regions) && pageData.regions.length" class="slide-highlight" :class="{ 'is-active': showHighlight }">
								<text v-for="(reg, idx) in pageData.regions" :key="reg.id || idx" class="slide-item">{{ reg.text || reg.content }}</text>
							</view>
							<text v-else-if="pageData.text" class="slide-item">{{ pageData.text }}</text>
							<text v-else-if="!pageData.previewUrl && !pageData.imageUrl" class="slide-sub">该页暂无可展示的预览内容。</text>
						</view>
					</view>
				</scroll-view>
			</template>

			<template v-else-if="isDevMock">
			<view class="src-head">
				<text class="t-meta">{{ materialLabel }}</text>
				<text class="t-title">第 {{ pageNo }} 页 · {{ pageTopic }}</text>
				<view class="src-zoom-row">
					<text class="t-caption">缩放比例</text>
					<view class="src-zoom-pills">
						<text
							v-for="z in [1, 1.25, 1.5]"
							:key="z"
							class="t-caption t-num src-zoom-pill"
							:class="{ active: zoom === z }"
							@click="zoom = z"
						>{{ Math.round(z * 100) }}%</text>
					</view>
				</view>
			</view>

			<!-- 课件原页示意卡片（纯组件排布，不拷贝真实 PDF 图片，完整还原 P40 四个回归系数 / P6 残差图 / P48 课后作业） -->
			<scroll-view scroll-x class="src-canvas-scroll">
				<view class="src-canvas" :style="{ width: `${Math.round(346 * zoom)}px` }">
					<!-- P40：肯德基餐厅选址回归结果表 -->
					<view v-if="pageNo === 40" class="slide-sheet">
						<text class="slide-title">第 2 讲 普通最小二乘法 · P40（肯德基选址回归输出）</text>
						<view class="slide-rule"></view>
						<text class="slide-sub">Dependent Variable: Y（销售额） · Method: Least Squares</text>

						<view class="slide-highlight" :class="{ 'is-active': showHighlight }">
							<view class="slide-tbl-row slide-tbl-head">
								<text class="slide-col-var">Variable</text>
								<text class="slide-col-coef">Coefficient</text>
								<text class="slide-col-note">说明</text>
							</view>
							<view class="slide-tbl-row">
								<text class="slide-col-var t-num">C</text>
								<text class="slide-col-coef t-num">102192.4</text>
								<text class="slide-col-note">常数项</text>
							</view>
							<view class="slide-tbl-row is-emphasis">
								<text class="slide-col-var t-num">N</text>
								<text class="slide-col-coef t-num">−9074.674</text>
								<text class="slide-col-note">竞争对手（负）</text>
							</view>
							<view class="slide-tbl-row">
								<text class="slide-col-var t-num">P</text>
								<text class="slide-col-coef t-num">0.354668</text>
								<text class="slide-col-note">周边人口</text>
							</view>
							<view class="slide-tbl-row">
								<text class="slide-col-var t-num">I</text>
								<text class="slide-col-coef t-num">1.287923</text>
								<text class="slide-col-note">居民收入</text>
							</view>
						</view>

						<text class="slide-stat t-num">R-squared: 0.618154   |   Adjusted R-squared: 0.578653</text>
						<text class="slide-foot">关联知识点：多元回归偏回归系数、控制变量与拟合优度</text>
					</view>

					<!-- P48：课后作业页（仅触发提醒，绝不虚构教材原题） -->
					<view v-else-if="pageNo === 48" class="slide-sheet">
						<text class="slide-title">第 2 讲 课后作业（P48 示意 · 仅触发提醒）</text>
						<view class="slide-rule"></view>

						<view class="slide-highlight is-amber" :class="{ 'is-active': showHighlight }">
							<text class="slide-item">1. 结合第一讲和第二讲，自学教材第三章</text>
							<text class="slide-item">2. 自学教材中 OLS 估计相关的统计知识</text>
							<text class="slide-item">3. 完成教材 P34 习题 3、4</text>
							<text class="slide-item">4. 完成教材 P62 习题 6</text>
						</view>

						<text class="slide-sub">说明：未上传教材原题时，星图绝不虚构教材习题原文，仅在当日学习结束后轻量提醒。</text>
					</view>

					<!-- P6：残差与最小二乘示意 -->
					<view v-else-if="pageNo === 6" class="slide-sheet">
						<text class="slide-title">第 2 讲 普通最小二乘法 · P6（残差与 SSE 示意）</text>
						<view class="slide-rule"></view>
						<view class="slide-highlight" :class="{ 'is-active': showHighlight }">
							<text class="slide-item">· 实际值 Yᵢ 与拟合值 Ŷᵢ 之间的垂直距离称为残差 eᵢ = Yᵢ − Ŷᵢ</text>
							<text class="slide-item">· 残差直接求和会出现正负抵消，因此 OLS 采用残差平方和 SSE = Σ eᵢ²</text>
							<text class="slide-item">· 几何意义：寻找一条直线，使所有竖向残差线段长度的平方和最小</text>
						</view>
						<text class="slide-foot">关联单元：单元 1 · 普通最小二乘法的原理</text>
					</view>

					<!-- 其他页码通用定位示意 -->
					<view v-else class="slide-sheet">
						<text class="slide-title">第 2 讲 普通最小二乘法 · P{{ pageNo }} 原页示意</text>
						<view class="slide-rule"></view>
						<view class="slide-highlight" :class="{ 'is-active': showHighlight }">
							<text class="slide-item">重点定位区域：{{ pageTopic }}</text>
							<text class="slide-sub">本示意页用于联调前定位验证；接入真实 OCR 服务后将呈现受登录态保护的原始课件页面与归一化高亮框。</text>
						</view>
						<text class="slide-foot">可切换至 P6、P40、P48 查看重点页面示意</text>
					</view>
				</view>
			</scroll-view>

			<view class="src-quick-pages">
				<text class="t-caption">快捷跳转：</text>
				<text class="t-caption src-qlink" @click="pageNo = 6">P6 残差图</text>
				<text class="t-caption src-qlink" @click="pageNo = 40">P40 回归表</text>
				<text class="t-caption src-qlink" @click="pageNo = 48">P48 作业页</text>
			</view>
			</template>
		</view>

		<XtBottomBar>
			<XtButton variant="text" label="上一页" :disabled="pageNo <= 1 || (!isDevMock && !pageData)" @click="stepPage(-1)" />
			<XtButton variant="text" label="下一页" :disabled="(totalPages > 0 && pageNo >= totalPages) || (!isDevMock && !pageData)" @click="stepPage(1)" />
			<view class="src-cta">
				<XtButton variant="primary" block label="返回原学习位置" @click="handleBack" />
			</view>
		</XtBottomBar>
	</XtPage>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import XtPage from '@/components/xt/XtPage.vue';
import XtTopBar from '@/components/xt/XtTopBar.vue';
import XtBottomBar from '@/components/xt/XtBottomBar.vue';
import XtButton from '@/components/xt/XtButton.vue';
import { getMaterialPage } from '@/api/v2/index.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { goBackOr } from '@/utils/nav.js';

const routeOptions = ref({});
const isDevMock = ref(false);
const pageNo = ref(0);
const totalPages = ref(0);
const showHighlight = ref(true);
const zoom = ref(1);
const materialId = ref('');
const expectedFileRev = ref('');
const customLabel = ref('');
const customVersion = ref('');
const customRegion = ref('');
const customQuote = ref('');
const loading = ref(false);
const errorMsg = ref('');
const canRetry = ref(true);
const pageData = ref(null);
const previewBroken = ref(false);

const safeDecode = (v) => {
	try { return decodeURIComponent(String(v || '')); } catch (_) { return String(v || ''); }
};

const materialLabel = computed(() => {
	if (customLabel.value) return customLabel.value;
	if (pageData.value?.fileName) return pageData.value.fileName;
	if (pageData.value?.title) return pageData.value.title;
	if (isDevMock.value) return '第 2 讲 · 普通最小二乘法（48 页）';
	return materialId.value ? `资料 ${materialId.value}` : '课件原页';
});
const versionDisplay = computed(() => customVersion.value || pageData.value?.materialVersion || pageData.value?.version || '');
const formattedVersionTag = computed(() => {
	const v = String(versionDisplay.value || '').trim();
	if (!v) return '';
	if (materialLabel.value.includes(v)) return '';
	return /^v/i.test(v) ? v : (/^\d+(\.\d+)*$/.test(v) ? `v${v}` : v);
});
const regionDisplay = computed(() => customRegion.value || pageData.value?.region || pageData.value?.section || '');
const quoteDisplay = computed(() => customQuote.value || pageData.value?.quote || '');

const pageTopic = computed(() => {
	const p = pageNo.value;
	if (p <= 7) return '最小二乘思想与残差平方和';
	if (p <= 16) return '一元回归计算与身高体重实例';
	if (p <= 22) return '多元回归模型与矩阵正规方程';
	if (p <= 35) return 'OLS 经典假定与 Gauss-Markov 定理';
	if (p === 40) return '肯德基餐厅选址回归结果表';
	if (p <= 41) return '肯德基餐厅选址案例';
	if (p <= 47) return '总离差分解、R² 与调整后 R²';
	return '本讲课后作业与教材练习提醒';
});

async function loadPage() {
	if (isDevMock.value) return;
	loading.value = true;
	errorMsg.value = '';
	canRetry.value = true;
	pageData.value = null;
	previewBroken.value = false;
	try {
		const res = await getMaterialPage({ materialId: materialId.value, page: pageNo.value, fileRev: expectedFileRev.value || undefined }, routeOptions.value);
		pageData.value = {...res,previewUrl:res.previewUrl||res.preview};
		if (res?.pageCount) totalPages.value = Number(res.pageCount);
	} catch (err) {
		errorMsg.value = err?.message || '课件原页暂不可预览。';
		canRetry.value = err?.kind !== 'missing_param' && err?.kind !== 'forbidden' && err?.kind !== 'not_found';
	} finally {
		loading.value = false;
	}
}

function stepPage(delta) {
	const next = pageNo.value + delta;
	if (next < 1) return;
	if (totalPages.value > 0 && next > totalPages.value) return;
	pageNo.value = next;
	if (!isDevMock.value) loadPage();
}

onLoad((opts = {}) => {
	routeOptions.value = opts;
	isDevMock.value = isDevMockMode(opts);
	if (opts.label) customLabel.value = safeDecode(opts.label);
	if (opts.version) customVersion.value = safeDecode(opts.version);
	if (opts.region) customRegion.value = safeDecode(opts.region);
	if (opts.quote) customQuote.value = safeDecode(opts.quote);
	if (opts.materialId) materialId.value = String(opts.materialId);
	if (opts.fileRev) expectedFileRev.value = safeDecode(opts.fileRev);
	const p = Number(opts.page);
	if (isDevMock.value) {
		totalPages.value = 48;
		pageNo.value = Number.isFinite(p) && p >= 1 && p <= 48 ? Math.round(p) : 40;
		return;
	}
	pageNo.value = Number.isInteger(p) && p >= 1 ? p : 0;
	loadPage();
});

function handleBack() {
	goBackOr(() => uni.switchTab({ url: '/pages/learn/index' }));
}
</script>

<style lang="scss" scoped>
.src-toggle {
	height: 36px;
	padding: 0 12px;
	border-radius: 10px;
	background-color: var(--chrome-btn-bg, rgba(255, 255, 255, 0.78));
	border: 1px solid var(--chrome-btn-border, rgba(32, 56, 48, 0.09));
	box-sizing: border-box;
	display: inline-flex;
	align-items: center;
	justify-content: center;
	color: var(--brand);
	font-weight: 600;
	white-space: nowrap;
	cursor: pointer;
	transition: opacity 100ms ease, background-color 100ms ease, transform 100ms ease;
}

.src-toggle:active {
	background-color: var(--brand-soft);
	opacity: 0.85;
	transform: scale(0.96);
}

.src-main {
	flex: 1;
	padding: 10px var(--gutter) 24px;
	display: flex;
	flex-direction: column;
	gap: 14px;
}

.src-head {
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.src-zoom-row {
	margin-top: 4px;
	display: flex;
	align-items: center;
	justify-content: space-between;
}

.src-zoom-pills {
	display: flex;
	gap: 8px;
}

.src-zoom-pill {
	padding: 4px 10px;
	border-radius: 6px;
	border: 1px solid var(--line);
	background-color: var(--paper-raised);
	cursor: pointer;
}

.src-zoom-pill.active {
	background-color: var(--brand);
	border-color: var(--brand);
	color: #fffdf6;
}

.src-canvas-scroll {
	width: 100%;
	overflow-x: auto;
}

.src-canvas {
	min-width: 100%;
	padding: 2px;
	box-sizing: border-box;
}

.slide-sheet {
	background-color: var(--paper-raised);
	border: 1px solid var(--line);
	border-radius: 10px;
	padding: 16px;
	display: flex;
	flex-direction: column;
	gap: 10px;
	box-sizing: border-box;
}

.slide-title {
	font-family: var(--font-ui);
	font-size: 14px;
	line-height: 20px;
	font-weight: 700;
	color: var(--ink);
}

.slide-rule {
	height: 1px;
	background-color: var(--line-soft);
}

.slide-sub {
	font-size: 12px;
	line-height: 18px;
	color: var(--muted);
}

.slide-highlight {
	padding: 10px 12px;
	border-radius: 8px;
	border: 1.5px dashed transparent;
	display: flex;
	flex-direction: column;
	gap: 8px;
	transition: background-color 0.2s ease, border-color 0.2s ease;
}

.slide-highlight.is-active {
	background-color: rgba(40, 95, 80, 0.08);
	border-color: var(--brand);
}

.slide-highlight.is-amber.is-active {
	background-color: rgba(138, 100, 20, 0.08);
	border-color: var(--warn);
}

.slide-tbl-row {
	display: flex;
	align-items: baseline;
	gap: 8px;
	font-size: 13px;
	line-height: 20px;
	color: var(--ink);
}

.slide-tbl-head {
	font-size: 12px;
	font-weight: 600;
	color: var(--muted);
	padding-bottom: 4px;
	border-bottom: 1px solid var(--line-soft);
}

.slide-tbl-row.is-emphasis {
	color: var(--danger);
	font-weight: 700;
}

.slide-col-var {
	width: 58px;
	flex-shrink: 0;
}

.slide-col-coef {
	flex: 1;
	text-align: right;
	padding-right: 8px;
}

.slide-col-note {
	width: 106px;
	flex-shrink: 0;
	font-size: 12px;
}

.slide-item {
	font-size: 13px;
	line-height: 21px;
	color: var(--ink);
}

.slide-stat {
	font-size: 12px;
	line-height: 18px;
	color: var(--ink-body);
}

.slide-foot {
	font-size: 12px;
	line-height: 18px;
	color: var(--brand);
}

.src-quick-pages {
	display: flex;
	align-items: center;
	gap: 12px;
	flex-wrap: wrap;
}

.src-qlink {
	color: var(--brand);
	font-weight: 600;
	cursor: pointer;
}

.src-cta {
	flex: 1;
}

.src-err-actions {
	display: flex;
	align-items: center;
	gap: 10px;
	margin-top: 6px;
}

.src-preview-img {
	width: 100%;
	border-radius: 6px;
}
</style>
