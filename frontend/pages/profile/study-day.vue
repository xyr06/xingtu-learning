<template>
	<view class="native-study-page" :class="{ 'native-study-page--sticky': showStickyBar }">
		<TimeBackground />

		<view class="native-topbar-wrap">
			<view class="native-topbar">
				<view class="nav-icon" role="button" aria-label="返回" @click="handleBack">
					<up-icon name="arrow-left" size="20" color="#1a1a1a" />
				</view>
				<text class="nav-title">{{ viewState === 'forbidden' ? '星图' : (dayData?.projectTitle || '今日学习') }}</text>
				<view v-if="viewState === 'ready'" class="nav-icon" role="button" aria-label="更多" @click="menuOpen = true">
					<up-icon name="more-dot-fill" size="20" color="#1a1a1a" />
				</view>
				<view v-else class="nav-icon-spacer"></view>
			</view>
		</view>

		<view class="page-inner" :class="{ 'page-inner--with-sticky': showStickyBar }">
			<!-- 骨架加载 -->
			<view v-if="viewState === 'loading'" class="native-card state-card">
				<view class="skel skel--meta"></view>
				<view class="skel skel--title"></view>
				<view class="skel skel--line"></view>
				<view class="skel skel--line skel--short"></view>
				<view class="skel-rows">
					<view v-for="n in 4" :key="n" class="skel skel--row"></view>
				</view>
			</view>

			<!-- 无权限 / 未登录 -->
			<view v-else-if="viewState === 'forbidden'" class="native-card state-card">
				<text class="state-title">无权访问该内容</text>
				<text class="state-desc">请确认已登录对应账号，或返回首页查看你的学习项目。</text>
				<view class="state-actions">
					<view class="primary-btn" role="button" @click="goLogin">去登录</view>
					<view class="ghost-btn" role="button" @click="goHome">返回首页</view>
				</view>
			</view>

			<!-- 旧版链接映射提示 -->
			<view v-else-if="viewState === 'legacy'" class="native-card state-card">
				<text class="state-title">旧版链接已更新</text>
				<text class="state-desc">{{ errorMessage }}</text>
				<view class="state-actions">
					<view class="primary-btn" role="button" @click="openFallbackDay">打开所属日目录</view>
					<view class="ghost-btn" role="button" @click="goHome">返回首页</view>
				</view>
			</view>

			<!-- 读取失败 -->
			<view v-else-if="viewState === 'error'" class="native-card state-card">
				<text class="state-title">内容暂时无法加载</text>
				<text class="state-desc">{{ errorMessage }}</text>
				<view class="state-actions">
					<view class="primary-btn" role="button" @click="loadDay">重试</view>
					<view class="ghost-btn" role="button" @click="handleBack">返回</view>
				</view>
			</view>

			<!-- 空安排 -->
			<view v-else-if="viewState === 'empty'" class="native-card state-card">
				<text class="state-title">今天还没有学习安排</text>
				<text class="state-desc">你可以先去星图对话制定计划，或查看项目的学习路径。</text>
				<view class="state-actions">
					<view class="primary-btn" role="button" @click="goPlanInChat">去星图制定计划</view>
					<view class="ghost-btn" role="button" @click="goLearnIndex">查看学习中心</view>
				</view>
			</view>

			<!-- 正常内容 -->
			<template v-else-if="dayData">
				<!-- 概览卡：保留暖白纸感与宋体主题标题，延续星图原生卡片结构 -->
				<view class="native-card overview-card">
					<view class="day-eyebrow">
						<text class="day-meta num">{{ formattedDate }}</text>
						<text v-if="showDayIndexInEyebrow" class="day-meta day-eyebrow__dot">·</text>
						<text v-if="showDayIndexInEyebrow" class="day-meta num">第 {{ dayData.dayIndex }} 天</text>
					</view>

					<text class="xt-font-book day-title">{{ dayData.title }}</text>

					<text v-if="dayData.objective" class="day-objective">{{ dayData.objective }}</text>

					<view class="day-progress-block">
						<view class="day-progress-row">
							<text class="day-progress-text num">已完成 {{ dayData.completedUnits }} / {{ dayData.totalUnits }} 单元</text>
							<text class="day-progress-dot">·</text>
							<text class="day-progress-text num">今日计划 {{ dayData.minutesPlanned }} 分钟</text>
						</view>
						<view class="prog-track">
							<view class="prog-fill" :style="{ width: `${progressPercent}%` }"></view>
						</view>
					</view>

					<view v-if="dayData.preparing" class="day-preparing">
						<text class="day-preparing__text">
							正在后台准备后续单元（已就绪 {{ dayData.readyUnitsCount || 2 }} / {{ dayData.totalUnits }} 单元 · {{ dayData.prepareProgress || 35 }}%），可先开始学习已就绪内容。
						</text>
					</view>
				</view>

				<!-- 学习安排：单一共用表面列表卡，不给每行加卡片 -->
				<view class="native-card schedule-card">
					<view class="schedule-head">
						<text class="schedule-head__title">学习安排</text>
						<text v-if="hasTestOrReview" class="schedule-head__note">含测试与订正</text>
					</view>

					<view class="unit-list">
						<view
							v-for="(item, idx) in dayData.units"
							:key="item.unitId || idx"
							class="unit-item-wrap"
						>
							<view v-if="shouldShowGroupDivider(item, idx)" class="unit-group-sep"></view>
							<view
								class="unit-row"
								:class="{
									'unit-row--active': item.status === 'IN_PROGRESS',
									'unit-row--done': item.status === 'COMPLETED',
									'unit-row--skipped': item.status === 'SKIPPED',
									'unit-row--bordered': shouldShowRowBorder(item, idx)
								}"
								role="button"
								@click="handleUnitTap(item)"
							>
								<view class="unit-row__marker" :class="{ 'unit-row__marker--active': item.status === 'IN_PROGRESS' }">
									<text v-if="item.status === 'COMPLETED'" class="marker-done">✓</text>
									<text v-else-if="item.status === 'IN_PROGRESS'" class="marker-play">▶</text>
									<text v-else class="marker-num num">{{ item.ordinal }}</text>
								</view>

								<view class="unit-row__main">
									<text class="unit-row__title" :class="{ 'unit-row__title--active': item.status === 'IN_PROGRESS' }">
										{{ formatUnitTitle(item.title) }}
									</text>
									<text v-if="item.status === 'SKIPPED'" class="unit-row__skip">已跳过</text>
								</view>

								<text
									v-if="item.minutes > 0"
									class="unit-row__mins num"
									:class="{ 'unit-row__mins--active': item.status === 'IN_PROGRESS' }"
								>
									{{ formatMinutes(item.minutes) }}
								</text>
							</view>
						</view>
					</view>
				</view>

				<!-- 参考资料：与学习安排同款卡片标题结构，仅当存在真实资料时展示 -->
				<view v-if="dayData.sources && dayData.sources.length" class="native-card sources-card">
					<view class="schedule-head sources-head">
						<text class="schedule-head__title">参考资料</text>
					</view>
					<view
						v-for="(src, sIdx) in dayData.sources"
						:key="src.materialId || sIdx"
						class="source-row"
						:class="{ 'source-row--last': sIdx === dayData.sources.length - 1 }"
						role="button"
						@click="handleOpenSource(src)"
					>
						<text class="source-tag" :class="resolveSourceTag(src).cls">{{ resolveSourceTag(src).text }}</text>
						<text class="source-label">{{ src.label }}</text>
						<text class="source-pages num">{{ formatSourcePages(src.pages) }} ›</text>
					</view>
				</view>

				<!-- 短列表（如仅 2 项）：主操作紧跟列表，气泡置于流式布局避免遮挡单元行 -->
				<view v-if="!showStickyBar && showAskBubble" class="ask-bubble ask-bubble--flow" @click="handleAskStar">
					<view class="ask-bubble__pulse" />
					<text class="ask-bubble__text">{{ currentAskTip }}</text>
					<text class="ask-bubble__close" @click.stop="dismissAskBubble">×</text>
					<view class="ask-bubble__arrow" />
				</view>
				<view v-if="!showStickyBar" class="inline-actions">
					<view class="ask-btn-wrap">
						<view class="ask-btn" role="button" aria-label="问星图" title="问星图" @click="handleAskStar">
							<view class="ask-btn__ai-icon" />
						</view>
					</view>
					<view class="primary-btn primary-btn--flex" role="button" @click="handleContinue">
						<text>{{ primaryCtaLabel }}</text>
						<text class="primary-btn__arrow">→</text>
					</view>
				</view>

				<text v-if="dayData.__sample" class="sample-note">示例内容 · 真实接口待联调</text>
			</template>
		</view>

		<!-- 长列表：吸底操作栏，气泡在流式顶部避免遮挡 -->
		<view v-if="showStickyBar" class="sticky-bottom-bar">
			<view v-if="showAskBubble" class="ask-bubble ask-bubble--flow" @click="handleAskStar">
				<view class="ask-bubble__pulse" />
				<text class="ask-bubble__text">{{ currentAskTip }}</text>
				<text class="ask-bubble__close" @click.stop="dismissAskBubble">×</text>
				<view class="ask-bubble__arrow" />
			</view>
			<view class="sticky-bottom-bar__inner">
				<view class="ask-btn-wrap">
					<view class="ask-btn" role="button" aria-label="问星图" title="问星图" @click="handleAskStar">
						<view class="ask-btn__ai-icon" />
					</view>
				</view>
				<view class="primary-btn primary-btn--flex" role="button" @click="handleContinue">
					<text>{{ primaryCtaLabel }}</text>
					<text class="primary-btn__arrow">→</text>
				</view>
			</view>
		</view>

		<!-- 更多菜单（原生底部抽屉：顶部灰色抓手支持下滑关闭，点击上方遮罩也可关闭） -->
		<view v-if="menuOpen" class="sheet-mask" @click="closeMenu">
			<view
				class="sheet-panel"
				:class="{ 'is-dragging': sheetDragging }"
				:style="sheetPanelStyle"
				@click.stop
				@touchstart="onSheetTouchStart"
				@touchmove="onSheetTouchMove"
				@touchend="onSheetTouchEnd"
				@touchcancel="onSheetTouchEnd"
			>
				<view
					class="sheet-handle-bar"
					@mousedown="onSheetMouseDown"
				>
					<view class="sheet-handle-pill" />
				</view>
				<text class="sheet-title">本学习日操作</text>
				<view class="sheet-row" role="button" @click="onMenuRefresh">
					<view class="sheet-copy">
						<text class="sheet-name">刷新当前学习日</text>
						<text class="sheet-sub">重新同步单元进度与后台准备状态</text>
					</view>
					<text class="sheet-val">›</text>
				</view>
				<view class="sheet-row" role="button" @click="onMenuCalendar">
					<view class="sheet-copy">
						<text class="sheet-name">查看其他学习日</text>
						<text class="sheet-sub">在日历中切换本项目的任意一天</text>
					</view>
					<text class="sheet-val">›</text>
				</view>
				<view class="sheet-row" role="button" @click="onMenuPath">
					<view class="sheet-copy">
						<text class="sheet-name">查看学习路径</text>
						<text class="sheet-sub">浏览全部阶段目标、依赖与验收标准</text>
					</view>
					<text class="sheet-val">›</text>
				</view>
				<view class="sheet-row sheet-row--last" role="button" @click="onMenuReport">
					<view class="sheet-copy">
						<text class="sheet-name">查看今日总结报告</text>
						<text class="sheet-sub">查看用时、知识点掌握与明日调整</text>
					</view>
					<text class="sheet-val">›</text>
				</view>
			</view>
		</view>
	</view>
</template>

<script setup>
import { computed, onUnmounted, ref } from 'vue';
import { onLoad, onShow, onPullDownRefresh } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import { getDay, getV2Practice } from '@/api/v2/index.js';
import { V2_CAPABILITIES } from '@/api/v2/capabilities.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { formatDate, formatMinutes } from '@/utils/format.js';
import { createViewGuard } from '@/utils/viewGuard.js';
import { openUnit, openSource, openCalendar, openPath, openReport, openChat, openDay, goBackOr } from '@/utils/nav.js';

const routeOptions = ref({});
const dayData = ref(null);
const viewState = ref('loading'); // loading | ready | empty | error | forbidden | legacy
const errorMessage = ref('');
const fallbackInfo = ref(null);
const menuOpen = ref(false);
const sheetDragY = ref(0);
const sheetDragging = ref(false);
let sheetStartY = 0;

const sheetPanelStyle = computed(() => (
	sheetDragY.value > 0 ? { transform: `translateY(${sheetDragY.value}px)` } : {}
));

function closeMenu() {
	sheetDragging.value = false;
	sheetDragY.value = 0;
	menuOpen.value = false;
}

function startSheetDrag(clientY) {
	sheetStartY = Number(clientY || 0);
	sheetDragging.value = true;
	sheetDragY.value = 0;
}

function moveSheetDrag(clientY) {
	if (!sheetDragging.value) return;
	const delta = Number(clientY || 0) - sheetStartY;
	sheetDragY.value = delta > 0 ? delta : 0;
}

function endSheetDrag() {
	if (!sheetDragging.value) return;
	const shouldClose = sheetDragY.value >= 64;
	sheetDragging.value = false;
	if (shouldClose) {
		sheetDragY.value = 0;
		menuOpen.value = false;
	} else {
		sheetDragY.value = 0;
	}
}

function onSheetTouchStart(e) {
	const touch = e?.touches?.[0];
	if (touch) startSheetDrag(touch.clientY);
}

function onSheetTouchMove(e) {
	const touch = e?.touches?.[0];
	if (touch) moveSheetDrag(touch.clientY);
}

function onSheetTouchEnd() {
	endSheetDrag();
}

function onSheetMouseDown(e) {
	// #ifdef H5
	if (typeof window === 'undefined') return;
	startSheetDrag(e?.clientY);
	const onMove = (ev) => moveSheetDrag(ev?.clientY);
	const onUp = () => {
		window.removeEventListener('mousemove', onMove);
		window.removeEventListener('mouseup', onUp);
		endSheetDrag();
	};
	window.addEventListener('mousemove', onMove);
	window.addEventListener('mouseup', onUp);
	// #endif
}

const ASK_TIPS = [
	'今天计划太满？点我随时帮你调',
	'今日哪块没听懂，随时来问我',
	'想先抓今天的学习重点？点这里'
];
const showAskBubble = ref(true);
const askTipIdx = ref(0);
const currentAskTip = computed(() => ASK_TIPS[askTipIdx.value % ASK_TIPS.length]);
let askTipTimer = null;

function startAskTipCycle() {
	stopAskTipCycle();
	if (!showAskBubble.value) return;
	askTipTimer = setInterval(() => {
		askTipIdx.value = (askTipIdx.value + 1) % ASK_TIPS.length;
	}, 3600);
}

function stopAskTipCycle() {
	if (askTipTimer) {
		clearInterval(askTipTimer);
		askTipTimer = null;
	}
}

function dismissAskBubble() {
	showAskBubble.value = false;
	stopAskTipCycle();
}

onUnmounted(() => {
	stopAskTipCycle();
});

const guard = createViewGuard();

const formattedDate = computed(() => formatDate(dayData.value?.date || '2026-12-14'));

// 避免“第 X 天”在眉标与标题里重复出现；保留原始标题
const showDayIndexInEyebrow = computed(() => {
	const idx = dayData.value?.dayIndex;
	if (!idx) return false;
	const title = String(dayData.value?.title || '');
	return !new RegExp(`第\\s*${idx}\\s*天`).test(title);
});

const progressPercent = computed(() => {
	const total = Math.max(1, Number(dayData.value?.totalUnits || 0));
	const done = Math.max(0, Number(dayData.value?.completedUnits || 0));
	return Math.max(0, Math.min(100, Math.round((done / total) * 100)));
});

const hasTestOrReview = computed(() => {
	const units = dayData.value?.units || [];
	return units.some(u => u.kind === 'test' || u.kind === 'review');
});

// 短列表（<= 3 项且资料 <= 1）采用紧跟列表的内联操作，长列表吸底
const showStickyBar = computed(() => {
	if (viewState.value !== 'ready' || !dayData.value) return false;
	const count = (dayData.value.units || []).length;
	const srcCount = (dayData.value.sources || []).length;
	return count > 3 || srcCount > 1;
});

const activeUnit = computed(() => {
	const units = (dayData.value?.units || []).filter(u => u.kind === 'unit');
	return units.find(u => u.status === 'IN_PROGRESS')
		|| units.find(u => u.status === 'NOT_STARTED')
		|| units[0]
		|| null;
});

const primaryCtaLabel = computed(() => {
	const units = (dayData.value?.units || []).filter(u => u.kind === 'unit');
	if (!units.length) return '开始学习';
	const doneCount = units.filter(u => u.status === 'COMPLETED').length;
	if (doneCount === 0) return '开始学习';
	if (doneCount >= units.length) {
		const assess = dayData.value?.assessment || {};
		if (assess.status === 'GRADED') return '查看今日报告';
		if (String(assess.gradingStatus || '').toUpperCase() === 'REVIEW_PENDING') {
			return assess.canRetry ? '原卷重新评分' : '查看待复核答卷';
		}
		return '进入综合测试';
	}
	return '继续学习';
});

function formatUnitTitle(text) {
	return String(text || '').replace(/([A-Za-z0-9])([\u4e00-\u9fa5])/g, '$1 $2').replace(/([\u4e00-\u9fa5])([A-Za-z0-9])/g, '$1 $2');
}

function shouldShowGroupDivider(item, idx) {
	if (idx <= 0) return false;
	const prev = dayData.value?.units?.[idx - 1];
	return Boolean(prev && prev.kind === 'unit' && item.kind !== 'unit');
}

function shouldShowRowBorder(item, idx) {
	const units = dayData.value?.units || [];
	if (idx >= units.length - 1) return false;
	const next = units[idx + 1];
	if (shouldShowGroupDivider(next, idx + 1)) return false;
	if (item.status === 'IN_PROGRESS' || next?.status === 'IN_PROGRESS') return false;
	return true;
}

async function loadDay() {
	const opts = routeOptions.value || {};
	const devMock = isDevMockMode(opts);
	const token = guard.begin({
		userId: uni.getStorageSync('userId') || '',
		projectId: opts.projectId || opts.profileId || (devMock ? 'metrics' : ''),
		dayId: opts.dayId || opts.dailyPlanId || (devMock ? 'd4' : '')
	});
	viewState.value = 'loading';
	errorMessage.value = '';
	fallbackInfo.value = null;

	try {
		const data = await getDay(opts, opts);
		if (!token.isValid()) return;
		if (data?.empty || (!data?.units?.length && !data?.title)) {
			dayData.value = data;
			viewState.value = 'empty';
			return;
		}
		if (!devMock && data?.assessment?.practiceId && data.assessment.status === 'IN_PROGRESS' && !data.assessment.gradingStatus) {
			try {
				const pDoc = await getV2Practice(data.assessment.practiceId, opts);
				if (token.isValid() && pDoc) {
					data.assessment = {
						...data.assessment,
						gradingStatus: pDoc.gradingStatus || '',
						canRetry: Boolean(pDoc.canRetry),
						status: pDoc.state === 'GRADED' ? 'GRADED' : data.assessment.status
					};
				}
			} catch (_) {}
		}
		dayData.value = data;
		viewState.value = 'ready';
	} catch (err) {
		if (!token.isValid()) return;
		const code = Number(err?.code || err?.statusCode || 0);
		if (err?.kind === 'forbidden' || code === 401 || code === 403) {
			dayData.value = null;
			viewState.value = 'forbidden';
			return;
		}
		if (err?.kind === 'legacy_unmapped' || err?.kind === 'legacy_missing') {
			dayData.value = null;
			errorMessage.value = err.message || '旧版学习链接已更新，请返回所属学习日目录。';
			fallbackInfo.value = {
				projectId: err.projectId || err.profileId || '',
				dayId: err.fallbackDayId || ''
			};
			viewState.value = 'legacy';
			return;
		}
		errorMessage.value = err?.message || '学习日信息读取失败，请重试。';
		viewState.value = 'error';
	} finally {
		uni.stopPullDownRefresh();
	}
}

onLoad((options) => {
	routeOptions.value = options || {};
	startAskTipCycle();
});

onShow(() => {
	loadDay();
});

onPullDownRefresh(() => {
	loadDay();
});

function resolveSourceTag(src) {
	const raw = String(
		src?.fileType || src?.materialType || src?.extension || src?.format || src?.mimeType || ''
	).toLowerCase();
	const name = String(src?.fileName || src?.label || '').toLowerCase();
	const probe = `${raw} ${name}`;
	if (/\b(md|markdown)\b|\.md\b/.test(probe)) return { text: 'MD', cls: 'is-md' };
	if (/\bpdf\b|\.pdf\b/.test(probe)) return { text: 'PDF', cls: 'is-pdf' };
	if (/\b(ppt|pptx|powerpoint)\b|\.pptx?\b/.test(probe)) return { text: 'PPT', cls: 'is-ppt' };
	if (/\b(doc|docx|word)\b|\.docx?\b/.test(probe)) return { text: 'DOC', cls: 'is-other' };
	if (/\btxt\b|\.txt\b/.test(probe)) return { text: 'TXT', cls: 'is-other' };
	return { text: '资料', cls: 'is-other' };
}

function formatSourcePages(pages) {
	if (!pages) return '查看';
	const text = String(pages).trim();
	if (!text) return '查看';
	if (/^[pP]\s*\d/.test(text) || text.endsWith('页')) return text;
	return `${text} 页`;
}

function handleBack() {
	goBackOr(() => {
		uni.switchTab({ url: '/pages/home/home' });
	});
}

function handleUnitTap(item) {
	if (!dayData.value) return;
	const devMock = isDevMockMode(routeOptions.value);
	if (dayData.value.__legacy && !devMock && !V2_CAPABILITIES.unit) {
		uni.showModal({
			title: item.title || '旧版学习项',
			content: item.criterion
				? `${item.criterion}\n\n当前为旧版学习计划，互动讲义单元暂未开放，可前往星图围绕本项展开提问。`
				: '当前为旧版学习计划，互动讲义单元暂未开放，可前往星图围绕本项展开提问。',
			confirmText: '向星图提问',
			cancelText: '知道了',
			success: (res) => {
				if (res.confirm) {
					openChat({
						intent: 'ask_day',
						projectId: dayData.value.projectId || '',
						projectTitle: dayData.value.projectTitle || '',
						dayId: dayData.value.dayId || '',
						question: `请结合我今天的学习安排，帮我讲解「${item.title || '这一学习项'}」。`
					});
				}
			}
		});
		return;
	}
	if (item.kind === 'test') {
		uni.navigateTo({
			url: `/pages/library/practice?projectId=${encodeURIComponent(dayData.value.projectId || '')}&dayId=${encodeURIComponent(dayData.value.dayId || '')}`
		});
		return;
	}
	if (item.kind === 'review') {
		openReport({ projectId: dayData.value.projectId, dayId: dayData.value.dayId });
		return;
	}
	openUnit({
		projectId: dayData.value.projectId,
		dayId: dayData.value.dayId,
		unitId: item.unitId
	});
}

function handleContinue() {
	if (!dayData.value) return;
	const devMock = isDevMockMode(routeOptions.value);
	if (dayData.value.__legacy && !devMock && !V2_CAPABILITIES.unit) {
		if (activeUnit.value) handleUnitTap(activeUnit.value);
		return;
	}
	const units = (dayData.value.units || []).filter(u => u.kind === 'unit');
	const doneCount = units.filter(u => u.status === 'COMPLETED').length;
	if (units.length && doneCount >= units.length) {
        if(dayData.value.assessment?.status==='GRADED')return openReport({projectId:dayData.value.projectId,dayId:dayData.value.dayId});
		uni.navigateTo({
			url: `/pages/library/practice?projectId=${encodeURIComponent(dayData.value.projectId || '')}&dayId=${encodeURIComponent(dayData.value.dayId || '')}`
		});
		return;
	}
	if (activeUnit.value) {
		openUnit({
			projectId: dayData.value.projectId,
			dayId: dayData.value.dayId,
			unitId: activeUnit.value.unitId
		});
	}
}

function handleAskStar() {
	dismissAskBubble();
	openChat({
		intent: 'ask_day',
		projectId: dayData.value?.projectId || '',
		projectTitle: dayData.value?.projectTitle || '',
		dayId: dayData.value?.dayId || '',
		dayTitle: dayData.value?.title || ''
	});
}

function handleOpenSource(src) {
	if (!src?.materialId) {
		uni.showToast({ title: '缺少课件资料编号，暂不可预览', icon: 'none' });
		return;
	}
	openSource({
		materialId: src.materialId,
		page: src.defaultPage || 1,
		label: src.label,
		projectId: dayData.value?.projectId || ''
	});
}

function openFallbackDay() {
	const info = fallbackInfo.value;
	if (info?.projectId && info?.dayId) {
		openDay({ profileId: info.projectId, dailyPlanId: info.dayId });
		return;
	}
	goLearnIndex();
}

function goLogin() {
	uni.navigateTo({ url: '/pages/login/login' });
}

function goHome() {
	uni.switchTab({ url: '/pages/home/home' });
}

function goLearnIndex() {
	uni.switchTab({ url: '/pages/learn/index', fail: () => goHome() });
}

function goPlanInChat() {
	openChat({ intent: 'plan' });
}

function onMenuRefresh() {
	menuOpen.value = false;
	loadDay();
}

function onMenuCalendar() {
	menuOpen.value = false;
	if (!dayData.value?.projectId) return;
	openCalendar({ projectId: dayData.value.projectId, date: dayData.value.date });
}

function onMenuPath() {
	menuOpen.value = false;
	if (!dayData.value?.projectId) return;
	openPath({ projectId: dayData.value.projectId });
}

function onMenuReport() {
	menuOpen.value = false;
	if (!dayData.value?.projectId) return;
	openReport({ projectId: dayData.value.projectId, dayId: dayData.value.dayId || '' });
}
</script>

<style lang="scss" scoped>
.native-study-page {
	position: relative;
	isolation: isolate;
	min-height: 100vh;
	display: flex;
	flex-direction: column;
}

.native-topbar-wrap {
	position: sticky;
	top: 0;
	z-index: 30;
	width: 100%;
	backdrop-filter: blur(12px);
	-webkit-backdrop-filter: blur(12px);
	background: rgba(250, 250, 252, 0.72);
}

.native-topbar {
	height: 88rpx;
	padding: calc(var(--status-bar-height, 0px) + 8rpx) 28rpx 8rpx;
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 16rpx;
	max-width: 760px;
	margin: 0 auto;
	box-sizing: content-box;
}

.nav-icon {
	width: 68rpx;
	height: 68rpx;
	border-radius: 20rpx;
	background: rgba(255, 255, 255, 0.78);
	border: 1rpx solid rgba(57, 82, 105, 0.08);
	display: flex;
	align-items: center;
	justify-content: center;
	flex-shrink: 0;
	cursor: pointer;
	transition: opacity 120ms ease, transform 120ms ease;
}

.nav-icon:active {
	opacity: 0.78;
	transform: scale(0.96);
}

.nav-icon-spacer {
	width: 68rpx;
	height: 68rpx;
	flex-shrink: 0;
}

.nav-title {
	flex: 1;
	min-width: 0;
	text-align: center;
	font-size: 32rpx;
	font-weight: 700;
	color: var(--a3-text-main);
	overflow: hidden;
	text-overflow: ellipsis;
	white-space: nowrap;
}

.page-inner {
	position: relative;
	z-index: 1;
	width: 100%;
	max-width: 760px;
	margin: 0 auto;
	padding: 12rpx 28rpx calc(48rpx + env(safe-area-inset-bottom, 0px));
	display: flex;
	flex-direction: column;
	gap: 22rpx;
	box-sizing: border-box;
}

.page-inner--with-sticky {
	flex: 1 0 auto;
	padding-bottom: 48rpx;
}

.native-card {
	background: rgba(255, 255, 255, 0.92);
	border: 1rpx solid var(--a3-border-light);
	border-radius: 26rpx;
	box-shadow: var(--a3-shadow-card);
	padding: 28rpx;
	box-sizing: border-box;
}

/* 概览卡：融入克制的暖白纸感与宋体主题标题 */
.overview-card {
	background: linear-gradient(180deg, rgba(255, 253, 246, 0.97) 0%, rgba(255, 255, 255, 0.95) 100%);
	border-color: rgba(222, 223, 211, 0.85);
	display: flex;
	flex-direction: column;
	gap: 12rpx;
}

.day-eyebrow {
	display: flex;
	align-items: center;
	flex-wrap: wrap;
	gap: 8rpx;
}

.day-meta {
	font-size: 24rpx;
	color: var(--a3-text-muted);
}

.day-eyebrow__dot {
	color: var(--a3-text-sub);
}

.day-title {
	font-size: 44rpx;
	line-height: 1.36;
	font-weight: 600;
	letter-spacing: 0.02em;
	color: #1d2f28;
	word-break: break-word;
	overflow-wrap: anywhere;
}

.day-objective {
	font-size: 27rpx;
	line-height: 1.65;
	color: #475467;
	word-break: break-word;
	overflow-wrap: anywhere;
}

.day-progress-block {
	margin-top: 8rpx;
	display: flex;
	flex-direction: column;
	gap: 10rpx;
}

.day-progress-row {
	display: flex;
	align-items: center;
	flex-wrap: wrap;
	gap: 8rpx;
}

.day-progress-text {
	font-size: 24rpx;
	color: var(--a3-text-muted);
}

.day-progress-dot {
	font-size: 24rpx;
	color: var(--a3-text-sub);
}

.prog-track {
	height: 10rpx;
	border-radius: 999rpx;
	background: #e9eef5;
	overflow: hidden;
}

.prog-fill {
	height: 100%;
	border-radius: 999rpx;
	background: var(--a3-accent);
	transition: width 220ms ease;
}

.day-preparing {
	margin-top: 8rpx;
	padding: 16rpx 18rpx;
	border-radius: 16rpx;
	background: rgba(40, 95, 80, 0.08);
	border: 1rpx solid rgba(40, 95, 80, 0.16);
}

.day-preparing__text {
	font-size: 23rpx;
	line-height: 1.55;
	color: #1f4d41;
}

/* 学习安排共用表面列表卡 */
.schedule-card {
	padding: 26rpx 20rpx 16rpx;
	display: flex;
	flex-direction: column;
	gap: 10rpx;
}

.schedule-head {
	padding: 0 12rpx 6rpx;
	display: flex;
	align-items: baseline;
	justify-content: space-between;
	gap: 12rpx;
}

.schedule-head__title {
	font-size: 30rpx;
	font-weight: 700;
	color: var(--a3-text-main);
}

.schedule-head__note {
	font-size: 23rpx;
	color: var(--a3-text-sub);
	flex-shrink: 0;
}

.unit-list {
	display: flex;
	flex-direction: column;
}

.unit-item-wrap {
	display: flex;
	flex-direction: column;
}

.unit-group-sep {
	height: 1rpx;
	background: var(--a3-border);
	margin: 10rpx 12rpx;
}

.unit-row {
	position: relative;
	min-height: 88rpx;
	padding: 18rpx 14rpx;
	border-radius: 18rpx;
	display: flex;
	align-items: flex-start;
	gap: 16rpx;
	box-sizing: border-box;
	cursor: pointer;
	transition: background-color 120ms ease;
}

.unit-row:active {
	background: var(--a3-bg-hover);
}

.unit-row--bordered::after {
	content: '';
	position: absolute;
	left: 14rpx;
	right: 14rpx;
	bottom: 0;
	height: 1rpx;
	background: var(--a3-border-light);
}

.unit-row--active {
	background: rgba(40, 95, 80, 0.085);
	margin: 4rpx 0;
}

.unit-row--active:active {
	background: rgba(40, 95, 80, 0.13);
}

.unit-row__marker {
	width: 38rpx;
	height: 38rpx;
	margin-top: 2rpx;
	border-radius: 999rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
}

.unit-row__marker--active {
	background: rgba(40, 95, 80, 0.14);
}

.marker-done {
	font-size: 26rpx;
	font-weight: 700;
	color: #3d7a66;
	line-height: 1;
}

.marker-play {
	font-size: 18rpx;
	color: #1f4d41;
	line-height: 1;
	margin-left: 2rpx;
}

.marker-num {
	font-size: 25rpx;
	color: var(--a3-text-sub);
	line-height: 1;
}

.unit-row__main {
	flex: 1;
	min-width: 0;
	display: flex;
	flex-direction: column;
	gap: 4rpx;
}

.unit-row__title {
	font-size: 29rpx;
	line-height: 1.48;
	font-weight: 500;
	color: var(--a3-text-main);
	word-break: break-word;
	overflow-wrap: anywhere;
}

.unit-row__title--active {
	font-weight: 600;
	color: #1d463a;
}

.unit-row--skipped .unit-row__title {
	color: var(--a3-text-sub);
}

.unit-row__skip {
	font-size: 22rpx;
	color: var(--a3-text-sub);
}

.unit-row__mins {
	font-size: 25rpx;
	line-height: 1.48;
	color: var(--a3-text-muted);
	flex-shrink: 0;
	text-align: right;
	white-space: nowrap;
	padding-top: 2rpx;
}

.unit-row__mins--active {
	font-weight: 600;
	color: #1f4d41;
}

/* 参考资料卡（与学习安排卡保持一致的标题结构与内边距） */
.sources-card {
	padding: 26rpx 24rpx 14rpx;
	display: flex;
	flex-direction: column;
}

.sources-head {
	margin-bottom: 6rpx;
}

.source-row {
	min-height: 78rpx;
	padding: 14rpx 8rpx;
	border-bottom: 1rpx solid var(--a3-border-light);
	display: flex;
	align-items: center;
	gap: 14rpx;
	cursor: pointer;
}

.source-row--last {
	border-bottom: none;
}

.source-row:active {
	opacity: 0.72;
}

.source-tag {
	min-width: 68rpx;
	padding: 4rpx 12rpx;
	border-radius: 10rpx;
	font-size: 21rpx;
	font-weight: 600;
	text-align: center;
	box-sizing: border-box;
	flex-shrink: 0;
}

.source-tag.is-md {
	background: #edf2ff;
	color: #2f5ac7;
}

.source-tag.is-pdf {
	background: #fff0ed;
	color: #c93f34;
}

.source-tag.is-ppt {
	background: #fff3e8;
	color: #d4621a;
}

.source-tag.is-other {
	background: #eef6f4;
	color: #2a6f62;
}

.source-label {
	flex: 1;
	min-width: 0;
	font-size: 27rpx;
	color: var(--a3-text-main);
	overflow: hidden;
	text-overflow: ellipsis;
	white-space: nowrap;
}

.source-pages {
	font-size: 24rpx;
	color: var(--a3-text-muted);
	flex-shrink: 0;
	white-space: nowrap;
}

/* 内联操作栏（短列表紧跟内容） */
.inline-actions {
	display: flex;
	align-items: center;
	gap: 16rpx;
	margin-top: 4rpx;
}

/* 吸底操作栏（长列表固定底部） */
.sticky-bottom-bar {
	position: sticky;
	bottom: 0;
	z-index: 35;
	width: 100%;
	background: rgba(255, 255, 255, 0.94);
	backdrop-filter: blur(12px);
	-webkit-backdrop-filter: blur(12px);
	border-top: 1rpx solid var(--a3-border-light);
	box-shadow: 0 -6rpx 20rpx rgba(31, 41, 55, 0.04);
	padding: 18rpx 28rpx calc(20rpx + env(safe-area-inset-bottom, 0px));
	box-sizing: border-box;
}

.sticky-bottom-bar__inner {
	max-width: 760px;
	margin: 0 auto;
	display: flex;
	align-items: center;
	gap: 16rpx;
}

.ask-btn-wrap {
	position: relative;
	flex-shrink: 0;
	display: inline-flex;
	align-items: center;
}

.ask-bubble {
	position: absolute;
	left: 0;
	bottom: calc(100% + 12px);
	z-index: 40;
	width: max-content;
	max-width: calc(100vw - 32px);
	display: inline-flex;
	align-items: center;
	gap: 7px;
	padding: 8px 11px 8px 10px;
	border-radius: 14px;
	background: rgba(255, 255, 255, 0.97);
	border: 1px solid rgba(79, 125, 243, 0.24);
	box-shadow: 0 8px 22px rgba(47, 90, 199, 0.14), 0 2px 6px rgba(15, 23, 42, 0.05);
	white-space: nowrap;
	cursor: pointer;
	transform-origin: 22px bottom;
	animation: askBubbleIn 0.35s cubic-bezier(0.22, 1, 0.36, 1) both, askBubbleFloat 2.8s ease-in-out 0.35s infinite;
}

.ask-bubble__pulse {
	width: 7px;
	height: 7px;
	border-radius: 999px;
	background: #4f7df3;
	box-shadow: 0 0 0 3px rgba(79, 125, 243, 0.18);
	flex-shrink: 0;
	animation: askPulse 2s ease-in-out infinite;
}

.ask-bubble--flow {
	position: relative;
	left: 0;
	bottom: auto;
	margin-bottom: 10px;
	align-self: flex-start;
	max-width: 100%;
	box-sizing: border-box;
}

.ask-bubble__text {
	font-size: 12px;
	font-weight: 500;
	line-height: 16px;
	color: #1f2937;
	white-space: normal;
}

.ask-bubble__close {
	font-size: 14px;
	line-height: 14px;
	color: #9aa3af;
	padding: 2px 2px 2px 4px;
	flex-shrink: 0;
}

.ask-bubble__arrow {
	position: absolute;
	left: 18px;
	bottom: -5px;
	width: 9px;
	height: 9px;
	background: rgba(255, 255, 255, 0.97);
	border-right: 1px solid rgba(79, 125, 243, 0.24);
	border-bottom: 1px solid rgba(79, 125, 243, 0.24);
	transform: rotate(45deg);
}

@keyframes askBubbleIn {
	0% {
		opacity: 0;
		transform: translateY(6px) scale(0.92);
	}
	100% {
		opacity: 1;
		transform: translateY(0) scale(1);
	}
}

@keyframes askBubbleFloat {
	0%, 100% {
		transform: translateY(0);
	}
	50% {
		transform: translateY(-4px);
	}
}

@keyframes askPulse {
	0%, 100% {
		box-shadow: 0 0 0 2px rgba(79, 125, 243, 0.16);
		opacity: 1;
	}
	50% {
		box-shadow: 0 0 0 5px rgba(79, 125, 243, 0.06);
		opacity: 0.8;
	}
}

.ask-btn {
	width: 46px;
	height: 46px;
	padding: 0;
	border-radius: 20rpx;
	background: #f2f6ff;
	border: 1rpx solid rgba(79, 125, 243, 0.24);
	display: inline-flex;
	align-items: center;
	justify-content: center;
	flex-shrink: 0;
	box-sizing: border-box;
	cursor: pointer;
	transition: opacity 120ms ease, transform 120ms ease;
}

.ask-btn__ai-icon {
	width: 22px;
	height: 22px;
	background-repeat: no-repeat;
	background-position: center;
	background-size: contain;
	background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none'%3E%3Cg stroke='%234f7df3' stroke-width='1.45' stroke-linejoin='round' stroke-linecap='round'%3E%3Cpath d='M5 16.5 9.6 5.4l7.6 2.4 2.3 9.2-7.3 3.1Z'/%3E%3Cpath d='M9.6 5.4 12.2 20.1M5 16.5 17.2 7.8' opacity='.72'/%3E%3C/g%3E%3Cg fill='%234f7df3'%3E%3Ccircle cx='5' cy='16.5' r='1.85'/%3E%3Ccircle cx='9.6' cy='5.4' r='1.95'/%3E%3Ccircle cx='17.2' cy='7.8' r='1.85'/%3E%3Ccircle cx='19.5' cy='17' r='1.85'/%3E%3Ccircle cx='12.2' cy='20.1' r='1.85'/%3E%3C/g%3E%3C/svg%3E");
}

.ask-btn:active {
	opacity: 0.78;
	transform: scale(0.98);
}

.primary-btn {
	min-height: 46px;
	padding: 0 32rpx;
	border-radius: 20rpx;
	background: #285f50;
	color: #ffffff;
	font-size: 28rpx;
	font-weight: 600;
	display: inline-flex;
	align-items: center;
	justify-content: center;
	gap: 10rpx;
	box-sizing: border-box;
	cursor: pointer;
	transition: opacity 120ms ease, transform 120ms ease;
}

.primary-btn:active {
	opacity: 0.88;
	transform: scale(0.98);
}

.primary-btn--flex {
	flex: 1;
	min-width: 0;
	display: flex;
}

.primary-btn__arrow {
	font-size: 30rpx;
	line-height: 1;
}

.ghost-btn {
	min-height: 44px;
	padding: 0 24rpx;
	border-radius: 20rpx;
	background: transparent;
	border: 1rpx solid var(--a3-border);
	color: var(--a3-text-main);
	font-size: 26rpx;
	font-weight: 600;
	display: inline-flex;
	align-items: center;
	justify-content: center;
	cursor: pointer;
}

.num {
	font-variant-numeric: tabular-nums;
}

.sample-note {
	text-align: center;
	font-size: 22rpx;
	color: var(--a3-text-sub);
}

/* 状态与骨架 */
.state-card {
	display: flex;
	flex-direction: column;
	gap: 14rpx;
}

.state-title {
	font-size: 32rpx;
	font-weight: 700;
	color: var(--a3-text-main);
}

.state-desc {
	font-size: 26rpx;
	line-height: 1.6;
	color: var(--a3-text-muted);
}

.state-actions {
	margin-top: 10rpx;
	display: flex;
	align-items: center;
	flex-wrap: wrap;
	gap: 16rpx;
}

.skel {
	background: #eef1f5;
	border-radius: 12rpx;
}

.skel--meta {
	width: 220rpx;
	height: 28rpx;
}

.skel--title {
	width: 70%;
	height: 48rpx;
}

.skel--line {
	width: 100%;
	height: 30rpx;
}

.skel--short {
	width: 64%;
}

.skel-rows {
	margin-top: 16rpx;
	display: flex;
	flex-direction: column;
	gap: 18rpx;
}

.skel--row {
	width: 100%;
	height: 76rpx;
}

/* 底部操作菜单（与 project.vue 一致） */
.sheet-mask {
	position: fixed;
	inset: 0;
	z-index: 120;
	background: rgba(26, 32, 44, 0.42);
	display: flex;
	flex-direction: column;
	justify-content: flex-end;
}

.sheet-panel {
	background: #ffffff;
	border-radius: 30rpx 30rpx 0 0;
	padding: 12rpx 32rpx calc(30rpx + env(safe-area-inset-bottom, 0px));
	max-width: 760px;
	width: 100%;
	margin: 0 auto;
	box-sizing: border-box;
	transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1);
}

.sheet-panel.is-dragging {
	transition: none;
}

.sheet-handle-bar {
	width: 100%;
	padding: 8rpx 0 22rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	cursor: grab;
}

.sheet-handle-pill {
	width: 72rpx;
	height: 8rpx;
	border-radius: 999px;
	background: #d5dbe3;
}

.sheet-title {
	font-size: 32rpx;
	font-weight: 700;
	color: var(--a3-text-main);
	margin-bottom: 12rpx;
	display: block;
}

.sheet-row {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 16rpx;
	padding: 20rpx 0;
	border-bottom: 1rpx solid var(--a3-border-light);
	cursor: pointer;
}

.sheet-row--last {
	border-bottom: none;
	padding-bottom: 4rpx;
}

.sheet-copy {
	flex: 1;
	min-width: 0;
	display: flex;
	flex-direction: column;
	gap: 4rpx;
}

.sheet-name {
	font-size: 28rpx;
	font-weight: 600;
	color: var(--a3-text-main);
}

.sheet-sub {
	font-size: 23rpx;
	color: var(--a3-text-sub);
}

.sheet-val {
	font-size: 26rpx;
	color: var(--a3-text-muted);
	flex-shrink: 0;
}
</style>
