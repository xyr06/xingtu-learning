<template>
	<view class="native-page">
		<TimeBackground />
		<view class="native-topbar">
			<view class="nav-icon" @click="handleBack"><up-icon name="arrow-left" size="20" color="#1a1a1a" /></view>
			<text class="nav-title">{{ calData?.projectTitle ? `${calData.projectTitle} · 日历` : '学习日历' }}</text>
			<view class="nav-spacer"></view>
		</view>

		<view class="page-inner">
			<view v-if="loading" class="native-card"><text class="meta">正在读取学习日历…</text></view>
			<view v-else-if="errorMsg" class="native-card">
				<text class="sec-title">日历读取失败</text>
				<text class="meta">{{ errorMsg }}</text>
				<view class="retry-btn" @click="loadCalendar">重试</view>
			</view>

			<template v-else-if="calData">
				<!-- 方案 C · 连续计划色带日历卡 -->
				<view class="native-card cal-card">
					<view class="cal-header">
						<view class="cal-title-row">
							<text class="page-title num">{{ calData.year }} 年 {{ calData.month }} 月</text>
							<text class="cal-count-pill num">{{ (calData.days || []).length }} 个学习日</text>
						</view>
						<view class="cal-legend">
							<view class="cal-legend__item">
								<view class="cal-legend__ring is-done"></view>
								<text>已完成</text>
							</view>
							<view class="cal-legend__item">
								<view class="cal-legend__ring is-study"></view>
								<text>进行中</text>
							</view>
							<view v-if="hasPartialDay" class="cal-legend__item">
								<view class="cal-legend__ring is-partial"></view>
								<text>未完成</text>
							</view>
							<view v-if="calData.examDate" class="cal-legend__item">
								<view class="cal-legend__ring is-exam"></view>
								<text>结课</text>
							</view>
						</view>
					</view>

					<view class="cal-weekdays">
						<text v-for="w in ['一', '二', '三', '四', '五', '六', '日']" :key="w" class="cal-wd">{{ w }}</text>
					</view>

					<view class="cal-grid">
						<view
							v-for="cell in monthCells"
							:key="cell.key"
							class="cal-cell-wrap"
							@click="cell.iso && selectDate(cell.iso)"
						>
							<view
								v-if="cell.inWindow"
								class="cal-band"
								:class="{ 'cal-band--start': cell.isBandStart, 'cal-band--end': cell.isBandEnd }"
							></view>

							<!-- 学习日：Apple 活动圆环进度 -->
							<view
								v-if="cell.dayNum && cell.plan"
								class="cal-ring-cell"
								:class="{
									'is-selected': cell.iso === selectedDate,
									'is-done': cell.progress >= 100,
									'is-exam': cell.iso === calData.examDate
								}"
							>
								<svg class="cal-ring-svg" viewBox="0 0 38 38">
									<circle cx="19" cy="19" r="14" :fill="cell.ringStyle.fill" />
									<circle cx="19" cy="19" r="15.5" fill="none" :stroke="cell.ringStyle.track" stroke-width="2.6" />
									<circle
										v-if="cell.progress > 0"
										class="cal-ring-arc"
										cx="19"
										cy="19"
										r="15.5"
										fill="none"
										:stroke="cell.ringStyle.arc"
										stroke-width="2.8"
										stroke-linecap="round"
										:stroke-dasharray="RING_CIRC"
										:stroke-dashoffset="cell.ringOffset"
									/>
								</svg>
								<view class="cal-ring-inner">
									<text class="cal-num num" :style="{ color: cell.ringStyle.text }">{{ cell.dayNum }}</text>
									<text v-if="cell.iso === calData.examDate" class="cal-exam-micro">{{ cell.progress >= 100 ? '✓结课' : '结课' }}</text>
								</view>
							</view>

							<!-- 非学习日（休息日 / 区间外日期） -->
							<view
								v-else-if="cell.dayNum"
								class="cal-plain-cell"
								:class="{
									'is-selected': cell.iso === selectedDate,
									'is-off': !!cell.offReason,
									'is-outside': !cell.inWindow
								}"
							>
								<text class="cal-num num">{{ cell.dayNum }}</text>
								<text v-if="cell.offReason" class="cal-off-micro">{{ formatOffTag(cell.offReason) }}</text>
							</view>
						</view>
					</view>
				</view>

				<!-- 下方学习日程卡（左侧日期块 + 阶段分组头 + 状态徽章） -->
				<view class="native-card list-card">
					<view class="list-head">
						<text class="sec-title">学习日程</text>
						<text class="list-count num">共 {{ (calData.days || []).length }} 天</text>
					</view>

					<view class="day-list">
						<template v-for="(d, di) in calData.days" :key="d.dayId">
							<view
								v-if="d.phaseTitle && (di === 0 || d.phaseTitle !== calData.days[di - 1].phaseTitle)"
								class="phase-divider"
								:class="{ 'phase-divider--first': di === 0 }"
							>
								<text class="phase-divider__badge">{{ splitPhaseTitle(d.phaseTitle).badge }}</text>
								<text v-if="splitPhaseTitle(d.phaseTitle).name" class="phase-divider__name">{{ splitPhaseTitle(d.phaseTitle).name }}</text>
								<view class="phase-divider__line"></view>
							</view>

							<view
								:id="`day-${d.date}`"
								class="day-item"
								:class="{
									'is-selected': d.date === selectedDate,
									'is-done': d.status === 'COMPLETED',
									'is-last-in-group': di === calData.days.length - 1 || calData.days[di + 1].phaseTitle !== d.phaseTitle
								}"
								@click="enterDay(d)"
							>
								<!-- 左侧精致日期方格 -->
								<view
									class="day-tile num"
									:class="{
										'is-selected': d.date === selectedDate,
										'is-done': d.date !== selectedDate && d.status === 'COMPLETED',
										'is-active': d.date !== selectedDate && d.status === 'IN_PROGRESS',
										'is-partial': d.date !== selectedDate && isPartialDay(d),
										'is-exam': d.date !== selectedDate && d.date === calData.examDate
									}"
								>
									<text class="day-tile__num">{{ formatDayNumber(d.date) }}</text>
									<text class="day-tile__wd">{{ formatWeekday(d.date) }}</text>
								</view>

								<!-- 中间主信息（标题优先 + 次行元信息与状态） -->
								<view class="day-item__main">
									<view class="day-item__title-row">
										<text class="day-item__title">{{ d.title }}</text>
									</view>
									<view class="day-item__meta num">
										<text class="day-meta-text">第 {{ d.dayIndex }} 天</text>
										<text class="day-meta-dot">·</text>
										<text class="day-meta-text">{{ formatMinutes(d.minutes) }}</text>
										<text v-if="d.status === 'COMPLETED' && !isDayReviewPending(d)" class="day-status is-done">✓ 已完成</text>
										<view v-else-if="d.status === 'IN_PROGRESS'" class="day-status is-active">
											<view class="day-status__dot"></view>
											<text>{{ formatProgressLabel(d, '进行中') }}</text>
										</view>
										<text v-else-if="isPartialDay(d)" class="day-status is-partial">{{ formatProgressLabel(d, '未完成') }}</text>
										<text v-if="dayAssessmentBadge(d)" class="day-status" :class="dayAssessmentBadge(d).cls">{{ dayAssessmentBadge(d).label }}</text>
										<text v-if="d.date === calData.examDate" class="day-status is-exam">结课</text>
									</view>
								</view>

								<!-- 右侧轻量进入箭头 -->
								<view class="day-item__chevron-wrap">
									<view class="day-item__chevron"></view>
								</view>
							</view>
						</template>
					</view>
				</view>

				<text v-if="calData.__sample" class="sample-note">示例内容 · 真实接口待联调</text>
			</template>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import { getCalendar } from '@/api/v2/index.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { formatMinutes, formatMonthDay } from '@/utils/format.js';
import { openDay, goBackOr } from '@/utils/nav.js';

const routeOptions = ref({});
const calData = ref(null);
const loading = ref(true);
const errorMsg = ref('');
const selectedDate = ref('');

function formatDayNumber(dateStr) {
	const m = String(dateStr || '').trim().match(/^(\d{4})-(\d{1,2})-(\d{1,2})/);
	return m ? String(Number(m[3])) : formatMonthDay(dateStr);
}

function formatWeekday(dateStr) {
	const wdNames = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];
	const m = String(dateStr || '').trim().match(/^(\d{4})-(\d{1,2})-(\d{1,2})/);
	if (!m) return '';
	const dt = new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3])));
	return wdNames[dt.getUTCDay()] || '';
}

function splitPhaseTitle(title) {
	const raw = String(title || '').trim();
	const parts = raw.split(/\s*[·•]\s*/);
	if (parts.length >= 2) {
		return { badge: parts[0], name: parts.slice(1).join(' · ') };
	}
	return { badge: raw, name: '' };
}

function formatOffTag(reason) {
	const s = String(reason || '').trim();
	if (!s) return '休';
	if (s.includes('休')) return '休';
	if (s.includes('假')) return '假';
	return s.slice(0, 2);
}

async function loadCalendar() {
	loading.value = true;
	errorMsg.value = '';
	try {
		const pid = routeOptions.value.projectId || (isDevMockMode(routeOptions.value) ? 'metrics' : '');
		const res = await getCalendar(pid, routeOptions.value);
		calData.value = res;
		if (routeOptions.value.date) selectedDate.value = routeOptions.value.date;
		else if (routeOptions.value.phaseId) {
			const hit = (res.days || []).find(d => d.phaseId === routeOptions.value.phaseId);
			if (hit) selectedDate.value = hit.date;
		} else {
			const activeDay = (res.days || []).find(d => d.status === 'IN_PROGRESS');
			selectedDate.value = activeDay?.date || res.days?.[0]?.date || '';
		}
	} catch (err) {
		calData.value = null;
		errorMsg.value = err?.message || '日历读取失败。';
	} finally {
		loading.value = false;
	}
}

onLoad((opts) => { routeOptions.value = opts || {}; loadCalendar(); });

const RING_RADIUS = 15.5;
const RING_CIRC = Number((2 * Math.PI * RING_RADIUS).toFixed(2));

function computeDayProgress(plan) {
	if (!plan) return 0;
	if (plan.status === 'COMPLETED') return 100;
	if (typeof plan.progress === 'number' && Number.isFinite(plan.progress)) {
		return Math.max(0, Math.min(100, Math.round(plan.progress)));
	}
	const total = Number(plan.totalUnits || 0);
	const done = Number(plan.completedUnits || 0);
	if (total > 0 && done >= 0) {
		return Math.max(0, Math.min(100, Math.round((done / total) * 100)));
	}
	if (plan.status === 'IN_PROGRESS') return 35;
	return 0;
}

function isPartialDay(d) {
	if (!d || d.status === 'COMPLETED' || d.status === 'IN_PROGRESS') return false;
	const p = computeDayProgress(d);
	return p > 0 && p < 100;
}

function isDayReviewPending(d) {
	const assess = d?.assessment || null;
	const g = String(assess?.gradingStatus || d?.gradingStatus || '').toUpperCase();
	const s = String(assess?.status || d?.assessmentStatus || '').toUpperCase();
	return g === 'REVIEW_PENDING' || s === 'REVIEW_PENDING';
}

function dayAssessmentBadge(d) {
	if (!d) return null;
	const assess = d.assessment || null;
	const g = String(assess?.gradingStatus || d.gradingStatus || '').toUpperCase();
	const s = String(assess?.status || d.assessmentStatus || '').toUpperCase();
	const canRetry = assess?.canRetry ?? d.canRetry;
	if (g === 'REVIEW_PENDING' || s === 'REVIEW_PENDING') {
		return {
			label: canRetry === false ? '待复核·只读' : '待复核',
			cls: 'is-review'
		};
	}
	if (s === 'GRADED') {
		const sc = assess?.score ?? d.score;
		const validScore = sc !== null && sc !== undefined && Number.isFinite(Number(sc));
		return {
			label: validScore ? `已判分 ${Math.round(Number(sc))}分` : '已判分',
			cls: 'is-done'
		};
	}
	if (s === 'IN_PROGRESS' || s === 'NOT_SUBMITTED') {
		return { label: '测验进行中', cls: 'is-active' };
	}
	if (s === 'SKIPPED') {
		return { label: '未检测', cls: 'is-muted' };
	}
	return null;
}

function formatProgressLabel(d, prefix) {
	const total = Number(d?.totalUnits || 0);
	const done = Number(d?.completedUnits || 0);
	if (total > 0 && done > 0 && done < total) {
		return `${prefix} · ${done}/${total}`;
	}
	const p = computeDayProgress(d);
	if (p > 0 && p < 100 && prefix !== '进行中') {
		return `${prefix} · ${p}%`;
	}
	return prefix;
}

const hasPartialDay = computed(() => (calData.value?.days || []).some(d => isPartialDay(d)));

function getRingStyle({ progress, isSelected, isExam, isPartial }) {
	const isDone = progress >= 100;
	if (isExam) {
		return isSelected
			? { fill: '#fff1cc', track: '#f7dca0', arc: '#d97706', text: '#92400e' }
			: { fill: '#fff6e0', track: '#f6d58e', arc: '#d97706', text: '#9a5b00' };
	}
	if (isSelected) {
		if (isDone) return { fill: '#e7f8f0', track: '#cdeee0', arc: '#2b8a66', text: '#166534' };
		if (isPartial) return { fill: '#fff0f2', track: '#f5ccd3', arc: '#df566d', text: '#a82c42' };
		return { fill: '#e6eeff', track: '#cddcff', arc: '#4f7df3', text: '#254ec0' };
	}
	if (isDone) return { fill: '#f2fbf7', track: '#d1f0e1', arc: '#2b8a66', text: '#1f6b4e' };
	if (isPartial) return { fill: '#fff7f8', track: '#f7d5db', arc: '#e15b72', text: '#b83b50' };
	return { fill: '#ffffff', track: '#dce5f5', arc: '#4f7df3', text: '#1e293b' };
}

const monthCells = computed(() => {
	if (!calData.value) return [];
	const y = calData.value.year || 2026;
	const m = calData.value.month || 12;
	const firstDow = new Date(Date.UTC(y, m - 1, 1)).getUTCDay();
	const leading = firstDow === 0 ? 6 : firstDow - 1;
	const daysInMonth = new Date(Date.UTC(y, m, 0)).getUTCDate();
	const days = calData.value.days || [];
	const planMap = new Map(days.map(d => [d.date, d]));
	const offMap = calData.value.offDays || {};
	const sel = selectedDate.value;

	// 计算本计划的起止日期窗口（用于连续浅蓝计划色带）
	const allWindowDates = days.map(d => d.date).filter(Boolean);
	if (calData.value.examDate) allWindowDates.push(calData.value.examDate);
	allWindowDates.sort();
	const winStart = allWindowDates[0] || '';
	const winEnd = allWindowDates[allWindowDates.length - 1] || '';

	const cells = [];
	for (let i = 0; i < leading; i++) cells.push({ key: `pad-${i}`, dayNum: 0, inWindow: false });
	for (let day = 1; day <= daysInMonth; day++) {
		const iso = `${y}-${String(m).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
		const colIdx = (leading + day - 1) % 7;
		const plan = planMap.get(iso) || null;
		const inWindow = Boolean(winStart && winEnd && iso >= winStart && iso <= winEnd);
		const isBandStart = inWindow && (iso === winStart || colIdx === 0 || day === 1);
		const isBandEnd = inWindow && (iso === winEnd || colIdx === 6 || day === daysInMonth);
		const progress = computeDayProgress(plan);
		const ringOffset = Number((RING_CIRC * (1 - progress / 100)).toFixed(2));
		const ringStyle = plan
			? getRingStyle({ progress, isSelected: iso === sel, isExam: iso === calData.value.examDate, isPartial: isPartialDay(plan) })
			: null;
		cells.push({
			key: iso,
			dayNum: day,
			iso,
			plan,
			progress,
			ringOffset,
			ringStyle,
			offReason: offMap[iso] || '',
			inWindow,
			isBandStart,
			isBandEnd
		});
	}
	return cells;
});

function selectDate(iso) {
	selectedDate.value = iso;
	uni.pageScrollTo({ selector: `#day-${iso}`, duration: 220, fail: () => {} });
}

function enterDay(d) {
	selectedDate.value = d.date;
	openDay({ projectId: calData.value.projectId, dayId: d.dayId });
}

const handleBack = () => goBackOr(() => uni.switchTab({ url: '/pages/learn/index' }));
</script>

<style lang="scss" scoped>
.native-page { position: relative; isolation: isolate; min-height: 100vh; }
.native-topbar { position: sticky; top: 0; z-index: 20; height: 88rpx; padding: calc(var(--status-bar-height, 0px) + 8rpx) 24rpx 8rpx; display: flex; align-items: center; justify-content: space-between; max-width: 760px; margin: 0 auto; box-sizing: content-box; background: rgba(255,255,255,.84); backdrop-filter: blur(16px); -webkit-backdrop-filter: blur(16px); border-bottom: 1rpx solid rgba(15,23,42,.05); }
.nav-icon { width: 68rpx; height: 68rpx; border-radius: 20rpx; background: rgba(255,255,255,.86); border: 1rpx solid rgba(57,82,105,.08); display: flex; align-items: center; justify-content: center; cursor: pointer; }
.nav-spacer { width: 68rpx; }
.nav-title { font-size: 31rpx; font-weight: 700; color: var(--a3-text-main); letter-spacing: -0.3rpx; }
.page-inner { position: relative; z-index: 1; padding: 14rpx 28rpx 68rpx; max-width: 760px; margin: 0 auto; display: flex; flex-direction: column; gap: 22rpx; box-sizing: border-box; }
.native-card { background: rgba(255,255,255,.94); border: 1rpx solid rgba(15,23,42,.06); border-radius: 28rpx; box-shadow: 0 4rpx 20rpx rgba(15,23,42,.035); padding: 28rpx; box-sizing: border-box; }

/* 方案 C 日历卡 */
.cal-card { display: flex; flex-direction: column; gap: 14rpx; }
.cal-header { display: flex; flex-direction: column; gap: 12rpx; }
.cal-title-row { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; }
.page-title { font-size: 36rpx; font-weight: 700; color: var(--a3-text-main); letter-spacing: -0.5rpx; }
.cal-count-pill { font-size: 21rpx; font-weight: 600; color: #3b5ec9; background: #eef3ff; padding: 4rpx 14rpx; border-radius: 999rpx; }
.cal-legend { display: flex; align-items: center; gap: 20rpx; }
.cal-legend__item { display: inline-flex; align-items: center; gap: 8rpx; font-size: 21rpx; color: #64748b; }
.cal-legend__ring { width: 18rpx; height: 18rpx; border-radius: 50%; box-sizing: border-box; border: 3.5rpx solid #4f7df3; }
.cal-legend__ring.is-done { border-color: #2b8a66; }
.cal-legend__ring.is-study { border-color: #4f7df3; }
.cal-legend__ring.is-partial { border-color: #e15b72; }
.cal-legend__ring.is-exam { border-color: #d97706; background: #fff4d8; }

.cal-weekdays { display: grid; grid-template-columns: repeat(7, 1fr); margin-top: 2rpx; }
.cal-wd { text-align: center; font-size: 21rpx; font-weight: 500; color: #94a3b8; padding: 6rpx 0; }
.cal-grid { display: grid; grid-template-columns: repeat(7, 1fr); row-gap: 8rpx; column-gap: 0; }
.cal-cell-wrap { position: relative; height: 88rpx; display: flex; align-items: center; justify-content: center; cursor: pointer; }
.cal-band { position: absolute; top: 6rpx; bottom: 6rpx; left: 0; right: 0; background: #f2f6ff; }
.cal-band--start { border-top-left-radius: 26rpx; border-bottom-left-radius: 26rpx; }
.cal-band--end { border-top-right-radius: 26rpx; border-bottom-right-radius: 26rpx; }

/* 学习日圆环格 */
.cal-ring-cell { position: relative; z-index: 1; width: 76rpx; height: 76rpx; border-radius: 50%; display: flex; align-items: center; justify-content: center; transition: transform 0.12s ease, box-shadow 0.16s ease; }
.cal-ring-cell:active { transform: scale(0.92); }
.cal-ring-cell.is-selected { box-shadow: 0 0 0 5rpx rgba(79,125,243,.22); }
.cal-ring-cell.is-selected.is-exam { box-shadow: 0 0 0 5rpx rgba(217,119,6,.24); }
.cal-ring-svg { position: absolute; inset: 0; width: 100%; height: 100%; transform: rotate(-90deg); pointer-events: none; }
.cal-ring-arc { transition: stroke-dashoffset 0.32s cubic-bezier(0.22, 1, 0.36, 1); }
.cal-ring-inner { position: relative; z-index: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; line-height: 1; }
.cal-num { font-size: 25rpx; font-weight: 600; line-height: 1; color: #1e293b; }
.cal-ring-cell.is-selected .cal-num,
.cal-ring-cell.is-exam .cal-num { font-weight: 700; }
.cal-exam-micro { font-size: 15rpx; font-weight: 600; color: #b45309; margin-top: 2rpx; line-height: 1; }

/* 非学习日格 */
.cal-plain-cell { position: relative; z-index: 1; width: 68rpx; height: 68rpx; border-radius: 50%; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 3rpx; transition: transform 0.12s ease, background 0.15s ease; }
.cal-plain-cell:active { transform: scale(0.92); }
.cal-plain-cell.is-selected { background: rgba(255,255,255,.92); box-shadow: 0 0 0 2rpx #cbd5e1; }
.cal-plain-cell.is-off .cal-num { font-weight: 400; color: #94a3b8; }
.cal-plain-cell.is-outside .cal-num { font-weight: 400; color: #cbd5e1; }
.cal-off-micro { font-size: 17rpx; line-height: 1; color: #a1acb9; }

/* 学习日程列表卡 */
.list-card { display: flex; flex-direction: column; gap: 16rpx; }
.list-head { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; }
.sec-title { font-size: 30rpx; font-weight: 700; color: var(--a3-text-main); letter-spacing: -0.3rpx; }
.list-count { font-size: 22rpx; font-weight: 500; color: #7c8798; background: #f4f6fa; padding: 4rpx 14rpx; border-radius: 999rpx; }
.meta { font-size: 24rpx; color: var(--a3-text-muted); }
.num { font-variant-numeric: tabular-nums; }

.day-list { display: flex; flex-direction: column; gap: 4rpx; }
.phase-divider { display: flex; align-items: center; gap: 10rpx; padding: 24rpx 2rpx 12rpx; }
.phase-divider--first { padding-top: 2rpx; }
.phase-divider__badge { font-size: 20rpx; font-weight: 600; color: #3b5ec9; background: #eef3ff; padding: 3rpx 12rpx; border-radius: 8rpx; flex-shrink: 0; }
.phase-divider__name { font-size: 22rpx; font-weight: 600; color: #475569; flex-shrink: 0; }
.phase-divider__line { flex: 1; height: 1rpx; background: linear-gradient(90deg, rgba(148,163,184,.28) 0%, rgba(148,163,184,0) 100%); }

.day-item { position: relative; display: flex; align-items: center; gap: 18rpx; padding: 16rpx 14rpx; border-radius: 20rpx; border: 1.5rpx solid transparent; cursor: pointer; transition: background 0.16s ease, border-color 0.16s ease, box-shadow 0.16s ease; }
.day-item::after { content: ''; position: absolute; left: 108rpx; right: 14rpx; bottom: 0; height: 1rpx; background: rgba(15,23,42,.05); }
.day-item.is-last-in-group::after,
.day-item.is-selected::after { display: none; }
.day-item:active { background: #f6f8fc; }
.day-item.is-selected { background: linear-gradient(135deg, #f4f8ff 0%, #f9fbff 100%); border-color: rgba(79,125,243,.24); box-shadow: 0 4rpx 16rpx rgba(79,125,243,.07); }

/* 左侧日期方格 */
.day-tile { width: 76rpx; height: 76rpx; border-radius: 18rpx; background: #f6f8fc; border: 1rpx solid #e8edf5; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 3rpx; flex-shrink: 0; box-sizing: border-box; transition: all 0.16s ease; }
.day-tile__num { font-size: 28rpx; font-weight: 700; line-height: 1.05; color: #1e293b; }
.day-tile__wd { font-size: 18rpx; font-weight: 500; line-height: 1; color: #8b97a8; }

.day-tile.is-done { background: #eefaf4; border-color: #d2f0e1; }
.day-tile.is-done .day-tile__num { color: #1f6b4e; }
.day-tile.is-done .day-tile__wd { color: #4d9478; }

.day-tile.is-active { background: #eef3ff; border-color: #c5d7ff; }
.day-tile.is-active .day-tile__num { color: #2f5ac7; }
.day-tile.is-active .day-tile__wd { color: #5b7fd6; }

.day-tile.is-partial { background: #fff5f6; border-color: #f8d4d9; }
.day-tile.is-partial .day-tile__num { color: #b83b50; }
.day-tile.is-partial .day-tile__wd { color: #c76979; }

.day-tile.is-exam { background: #fff6e0; border-color: #f6cf78; }
.day-tile.is-exam .day-tile__num { color: #9a5b00; }
.day-tile.is-exam .day-tile__wd { color: #b4690e; }

.day-tile.is-selected { background: linear-gradient(135deg, #5d88f7 0%, #4472ee 100%); border-color: transparent; box-shadow: 0 6rpx 16rpx rgba(79,125,243,.28); }
.day-tile.is-selected .day-tile__num { color: #ffffff; }
.day-tile.is-selected .day-tile__wd { color: rgba(255,255,255,.85); }

/* 中间主信息 */
.day-item__main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 8rpx; }
.day-item__title-row { display: flex; align-items: center; gap: 8rpx; }
.day-item__title { font-size: 27rpx; font-weight: 600; color: #0f172a; line-height: 1.35; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.day-item.is-done .day-item__title { color: #475569; font-weight: 500; }

.day-item__meta { display: flex; align-items: center; gap: 8rpx; flex-wrap: wrap; }
.day-meta-text { font-size: 22rpx; color: #7c8798; }
.day-meta-dot { font-size: 20rpx; color: #cbd5e1; }

.day-status { display: inline-flex; align-items: center; gap: 5rpx; font-size: 19rpx; font-weight: 600; padding: 2rpx 10rpx; border-radius: 999rpx; line-height: 1.4; }
.day-status.is-done { background: #e9f7f0; color: #1f6b4e; }
.day-status.is-active { background: #edf2ff; color: #2f5ac7; }
.day-status.is-partial { background: #fff1f2; color: #be364e; }
.day-status.is-review { background: #fff4e5; color: #9a5b00; }
.day-status.is-muted { background: #f1f5f9; color: #64748b; }
.day-status.is-exam { background: #fff4d8; color: #9a5b00; }
.day-status__dot { width: 8rpx; height: 8rpx; border-radius: 50%; background: #4f7df3; }

/* 右侧箭头 */
.day-item__chevron-wrap { width: 36rpx; height: 36rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.day-item__chevron { width: 10rpx; height: 10rpx; border-right: 2.6rpx solid #cbd5e1; border-bottom: 2.6rpx solid #cbd5e1; transform: rotate(-45deg); transition: border-color 0.16s ease; }
.day-item.is-selected .day-item__chevron { border-color: #4f7df3; }

.sample-note { text-align: center; font-size: 22rpx; color: var(--a3-text-sub); }
.retry-btn { margin-top: 16rpx; min-height: 40px; padding: 0 28rpx; border-radius: 16rpx; background: var(--a3-primary); color: #ffffff; font-size: 26rpx; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; cursor: pointer; }
</style>
