<template>
	<view class="native-page">
		<TimeBackground />
		<view class="native-topbar">
			<view class="nav-icon" @click="handleBack"><up-icon name="arrow-left" size="20" color="#1a1a1a" /></view>
			<text class="nav-title">{{ pathData?.projectTitle ? `${pathData.projectTitle} · 路径` : '学习路径' }}</text>
			<view class="nav-spacer"></view>
		</view>

		<view class="page-inner">
			<view v-if="loading" class="native-card"><text class="meta">正在读取学习路径…</text></view>
			<view v-else-if="errorMsg" class="native-card">
				<text class="sec-title">路径读取失败</text>
				<text class="meta">{{ errorMsg }}</text>
				<view class="retry-btn" @click="loadPath">重试</view>
			</view>

			<view v-else-if="pathData && !(pathData.phases && pathData.phases.length)" class="native-card">
				<text class="sec-title">暂无学习路径</text>
				<text class="meta">该项目尚未生成或确认学习路径，请先在星图对话中完成路径规划。</text>
			</view>

			<template v-else-if="pathData">
				<view class="native-card summary-card">
					<view class="summary-top">
						<text class="summary-range num">{{ formatRangeDash(pathData.dateRange) }}</text>
						<text class="summary-phase-pill num">共 {{ (pathData.phases || []).length }} 个阶段</text>
					</view>
					<text class="page-title">学习路径时间轴</text>
					<view class="summary-stats num">
						<view class="summary-stat">
							<text class="summary-stat__val">{{ pathData.totalStudyDays }}</text>
							<text class="summary-stat__unit">个学习日</text>
						</view>
						<view class="summary-stat__sep"></view>
						<view class="summary-stat">
							<text class="summary-stat__val">{{ formatMinutes(pathData.totalMinutes) }}</text>
							<text class="summary-stat__unit">总计用时</text>
						</view>
					</view>
					<view v-if="pathData.tradeoffNote" class="summary-note">
						<view class="summary-note__bar"></view>
						<text class="summary-note__text">{{ pathData.tradeoffNote }}</text>
					</view>
				</view>

				<view class="timeline">
					<view v-for="(ph, pIdx) in pathData.phases" :key="ph.phaseId" class="tl-item">
						<view class="tl-rail">
							<view class="tl-dot" :class="{ current: ph.status === 'CURRENT', done: ph.status === 'COMPLETED' }">
								<view v-if="ph.status === 'CURRENT'" class="tl-dot__core"></view>
							</view>
							<view class="tl-line" :class="{ current: ph.status === 'CURRENT', done: ph.status === 'COMPLETED' }"></view>
						</view>
						<view class="native-card tl-card" :class="{ 'tl-card--current': ph.status === 'CURRENT', 'tl-card--done': ph.status === 'COMPLETED' }">
							<view class="tl-head" @click="togglePhase(ph.phaseId)">
								<view class="tl-head__left">
									<view class="tl-meta-row num">
										<view v-if="ph.status === 'CURRENT'" class="tl-status-pill is-current">
											<view class="tl-pulse-dot"></view>
											<text>进行中</text>
										</view>
										<view v-else-if="ph.status === 'COMPLETED'" class="tl-status-pill is-done">
											<text>✓ 已完成</text>
										</view>
										<view v-else class="tl-status-pill is-pending">
											<text>阶段 {{ pIdx + 1 }}</text>
										</view>
										<text class="caption">{{ formatRangeDash(ph.dateRange) }} · {{ ph.daysCount }} 天 · {{ formatPhaseHours(ph.minutes) }}</text>
									</view>
									<text class="sec-title">{{ ph.title }}</text>
								</view>
								<view class="tl-chevron-wrap" :class="{ 'is-open': expandedMap[ph.phaseId] }">
									<view class="tl-chevron" :class="{ 'is-open': expandedMap[ph.phaseId] }" />
								</view>
							</view>

							<view v-if="expandedMap[ph.phaseId]" class="tl-details">
								<!-- 1. 核心目标（淡蓝聚焦块 + 左侧精致色条） -->
								<view v-if="ph.goal" class="ph-goal-box">
									<view class="ph-goal-head">
										<view class="ph-goal-dot"></view>
										<text class="ph-box-label is-blue">阶段目标</text>
									</view>
									<text class="ph-goal-text">{{ ph.goal }}</text>
								</view>

								<!-- 2. 学习内容标签（必学 + 可选拓展） -->
								<view v-if="(ph.required && ph.required.length) || (ph.optional && ph.optional.length)" class="ph-block">
									<text class="ph-sub-label">学习内容</text>
									<view class="ph-chip-wrap">
										<view v-for="(req, ri) in (ph.required || [])" :key="`r-${ri}`" class="ph-chip">
											<view class="ph-chip__dot"></view>
											<text>{{ req }}</text>
										</view>
										<view v-for="(opt, oi) in (ph.optional || [])" :key="`o-${oi}`" class="ph-chip ph-chip--opt">
											<text class="ph-chip__tag">拓展</text>
											<text>{{ opt }}</text>
										</view>
									</view>
								</view>

								<!-- 3. 阶段验收（淡绿过关线 + 圆形勾选徽标） -->
								<view v-if="ph.acceptance" class="ph-accept-box">
									<view class="ph-accept-badge">✓</view>
									<text class="ph-accept-text"><text class="ph-accept-strong">过关标准：</text>{{ ph.acceptance }}</text>
								</view>

								<!-- 4. 次要背景折叠（独立轻胶囊触发条，避免双分割线与箭头错位） -->
								<view v-if="ph.dependencies || ph.materials || ph.reason" class="ph-more-wrap">
									<view class="ph-more-trigger" :class="{ 'is-open': moreExpandedMap[ph.phaseId] }" @click="toggleMore(ph.phaseId)">
										<text class="ph-more-label">前置依赖 · 关联资料 · 安排理由</text>
										<view class="ph-more-action">
											<text>{{ moreExpandedMap[ph.phaseId] ? '收起' : '展开' }}</text>
											<view class="ph-more-chevron" :class="{ 'is-open': moreExpandedMap[ph.phaseId] }" />
										</view>
									</view>
									<view v-if="moreExpandedMap[ph.phaseId]" class="ph-more-body">
										<view v-if="ph.dependencies" class="ph-more-row">
											<text class="ph-more-k">前置依赖</text>
											<text class="ph-more-v">{{ ph.dependencies }}</text>
										</view>
										<view v-if="ph.materials" class="ph-more-row">
											<text class="ph-more-k">关联资料</text>
											<text class="ph-more-v">{{ ph.materials }}</text>
										</view>
										<view v-if="ph.reason" class="ph-more-row">
											<text class="ph-more-k">安排理由</text>
											<text class="ph-more-v">{{ ph.reason }}</text>
										</view>
									</view>
								</view>

								<!-- 5. 本阶段每日日程 -->
								<view v-if="ph.days && ph.days.length" class="tl-days-section">
									<view class="tl-days-head">
										<text class="ph-sub-label">本阶段日程</text>
										<view class="link-pill" @click="goCalendarPhase(ph.phaseId)">
											<text>在日历中查看</text>
											<text class="link-pill__arrow">›</text>
										</view>
									</view>
									<view class="tl-days">
										<view
											v-for="(d, di) in ph.days"
											:key="d.dayId"
											class="tl-day-row"
											:class="{ 'tl-day-row--last': di === ph.days.length - 1 }"
											@click="goDay(d)"
										>
											<text class="tl-day-date num">{{ formatShortDate(d.date) }}</text>
											<text class="tl-day-title">{{ d.title }}</text>
											<view class="tl-day-right num">
												<text class="tl-day-min">{{ formatMinutes(d.minutes) }}</text>
												<text class="tl-day-arrow">›</text>
											</view>
										</view>
									</view>
								</view>
							</view>
						</view>
					</view>
				</view>

				<text v-if="pathData.__sample" class="sample-note">示例内容 · 真实接口待联调</text>
			</template>
		</view>
	</view>
</template>

<script setup>
import { reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import { getPath } from '@/api/v2/index.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { formatMinutes, formatMonthDay } from '@/utils/format.js';
import { openDay, openCalendar, goBackOr } from '@/utils/nav.js';

const routeOptions = ref({});
const pathData = ref(null);
const loading = ref(true);
const errorMsg = ref('');
const expandedMap = reactive({});
const moreExpandedMap = reactive({});

function formatShortDate(dateStr) {
	if (!dateStr) return '';
	const m = String(dateStr).trim().match(/^(\d{4})-(\d{1,2})-(\d{1,2})/);
	if (m) return `${Number(m[2])}/${Number(m[3])}`;
	return formatMonthDay(dateStr);
}

function formatRangeDash(rangeStr) {
	if (!rangeStr) return '';
	return String(rangeStr).replace(/\s*-\s*/g, ' – ');
}

function formatPhaseHours(minutes) {
	const m = Number(minutes) || 0;
	if (m <= 0) return '共0分钟';
	if (m < 60) return `共${m}分钟`;
	const h = Math.round((m / 60) * 10) / 10;
	return `共${Number.isInteger(h) ? h : h.toFixed(1)}小时`;
}

async function loadPath() {
	loading.value = true;
	errorMsg.value = '';
	try {
		const pid = routeOptions.value.projectId || (isDevMockMode(routeOptions.value) ? 'metrics' : '');
		const res = await getPath(pid, routeOptions.value);
		pathData.value = res;
		for (const ph of (res.phases || [])) expandedMap[ph.phaseId] = ph.status === 'CURRENT';
	} catch (err) {
		pathData.value = null;
		errorMsg.value = err?.message || '路径加载失败。';
	} finally {
		loading.value = false;
	}
}

onLoad((opts) => { routeOptions.value = opts || {}; loadPath(); });

const togglePhase = (id) => { expandedMap[id] = !expandedMap[id]; };
const toggleMore = (id) => { moreExpandedMap[id] = !moreExpandedMap[id]; };
const goDay = (d) => openDay({ projectId: pathData.value.projectId, dayId: d.dayId });
const goCalendarPhase = (phaseId) => openCalendar({ projectId: pathData.value.projectId, phaseId });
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

/* 顶部概览卡 */
.summary-card { display: flex; flex-direction: column; gap: 12rpx; }
.summary-top { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; }
.summary-range { font-size: 23rpx; font-weight: 500; color: var(--a3-text-sub); }
.summary-phase-pill { font-size: 21rpx; font-weight: 600; color: #3b5ec9; background: #eef3ff; padding: 4rpx 14rpx; border-radius: 999rpx; }
.page-title { font-size: 38rpx; font-weight: 700; color: var(--a3-text-main); letter-spacing: -0.6rpx; line-height: 1.25; }
.summary-stats { display: flex; align-items: center; gap: 20rpx; padding: 14rpx 18rpx; border-radius: 16rpx; background: #f7f9fc; border: 1rpx solid rgba(15,23,42,.04); }
.summary-stat { display: inline-flex; align-items: baseline; gap: 6rpx; }
.summary-stat__val { font-size: 27rpx; font-weight: 700; color: var(--a3-text-main); }
.summary-stat__unit { font-size: 22rpx; color: var(--a3-text-sub); }
.summary-stat__sep { width: 1rpx; height: 24rpx; background: #dfe5ef; }
.summary-note { display: flex; align-items: stretch; gap: 12rpx; margin-top: 2rpx; }
.summary-note__bar { width: 5rpx; border-radius: 999rpx; background: linear-gradient(180deg, #6d95f8 0%, #c7d7fe 100%); flex-shrink: 0; }
.summary-note__text { flex: 1; font-size: 24rpx; line-height: 1.62; color: var(--a3-text-muted); }

.sec-title { font-size: 30rpx; font-weight: 700; color: var(--a3-text-main); letter-spacing: -0.3rpx; line-height: 1.35; }
.meta { font-size: 24rpx; color: var(--a3-text-muted); line-height: 1.5; }
.caption { font-size: 22rpx; color: #7c8798; line-height: 1.4; }
.num { font-variant-numeric: tabular-nums; }

/* 时间轴 */
.timeline { display: flex; flex-direction: column; gap: 20rpx; }
.tl-item { display: flex; gap: 16rpx; }
.tl-rail { width: 26rpx; display: flex; flex-direction: column; align-items: center; flex-shrink: 0; }
.tl-dot { width: 18rpx; height: 18rpx; border-radius: 50%; border: 3rpx solid #cbd5e1; background: #ffffff; margin-top: 30rpx; box-sizing: border-box; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.tl-dot.current { width: 22rpx; height: 22rpx; border: 3rpx solid rgba(79,125,243,.28); background: #edf3ff; box-shadow: 0 0 0 5rpx rgba(79,125,243,.1); margin-top: 28rpx; }
.tl-dot__core { width: 10rpx; height: 10rpx; border-radius: 50%; background: var(--a3-accent); }
.tl-dot.done { border-color: #2b8a66; background: #2b8a66; }
.tl-line { width: 3rpx; flex: 1; background: #e6ebf3; margin-top: 10rpx; border-radius: 999rpx; }
.tl-line.current { background: linear-gradient(180deg, rgba(79,125,243,.45) 0%, #e6ebf3 100%); }
.tl-line.done { background: rgba(43,138,102,.32); }
.tl-item:last-child .tl-line { background: transparent; }

/* 阶段卡片 */
.tl-card { flex: 1; min-width: 0; padding: 26rpx; transition: border-color 0.2s ease, box-shadow 0.2s ease; }
.tl-card--current { border: 1.5rpx solid rgba(79,125,243,.24); box-shadow: 0 8rpx 28rpx rgba(79,125,243,.075), 0 2rpx 8rpx rgba(15,23,42,.03); }
.tl-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 14rpx; cursor: pointer; }
.tl-head__left { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 8rpx; }
.tl-meta-row { display: flex; align-items: center; gap: 10rpx; flex-wrap: wrap; }
.tl-status-pill { display: inline-flex; align-items: center; gap: 6rpx; font-size: 20rpx; font-weight: 600; padding: 3rpx 12rpx; border-radius: 999rpx; line-height: 1.35; }
.tl-status-pill.is-current { background: #edf2ff; color: #2f5ac7; }
.tl-status-pill.is-done { background: #e9f7f0; color: #1f6b4e; }
.tl-status-pill.is-pending { background: #f2f4f8; color: #64748b; font-weight: 500; }
.tl-pulse-dot { width: 10rpx; height: 10rpx; border-radius: 50%; background: #4f7df3; animation: tlPulse 2.2s ease-in-out infinite; }
@keyframes tlPulse {
	0%, 100% { opacity: 1; transform: scale(1); }
	50% { opacity: 0.45; transform: scale(0.82); }
}

.tl-chevron-wrap { width: 46rpx; height: 46rpx; border-radius: 50%; background: #f4f6fa; display: flex; align-items: center; justify-content: center; flex-shrink: 0; transition: background 0.18s ease; }
.tl-chevron-wrap.is-open { background: #eef3ff; }
.tl-chevron { width: 11rpx; height: 11rpx; border-right: 2.8rpx solid #8b97a8; border-bottom: 2.8rpx solid #8b97a8; transform: rotate(45deg); margin-top: -4rpx; transition: transform 0.2s ease, border-color 0.2s ease; }
.tl-chevron.is-open { transform: rotate(-135deg); margin-top: 4rpx; border-color: #3b5ec9; }

.tl-details { margin-top: 20rpx; padding-top: 20rpx; border-top: 1rpx solid rgba(15,23,42,.06); display: flex; flex-direction: column; gap: 20rpx; }

/* 1. 阶段目标 */
.ph-goal-box { position: relative; padding: 18rpx 20rpx 18rpx 26rpx; border-radius: 18rpx; background: linear-gradient(135deg, #f4f8ff 0%, #f9fbff 100%); border: 1rpx solid rgba(79,125,243,.13); display: flex; flex-direction: column; gap: 6rpx; overflow: hidden; }
.ph-goal-box::before { content: ''; position: absolute; left: 0; top: 14rpx; bottom: 14rpx; width: 6rpx; border-radius: 0 999rpx 999rpx 0; background: linear-gradient(180deg, #5e89f7 0%, #4f7df3 100%); }
.ph-goal-head { display: flex; align-items: center; gap: 8rpx; }
.ph-goal-dot { width: 8rpx; height: 8rpx; border-radius: 50%; background: #4f7df3; }
.ph-box-label { font-size: 21rpx; font-weight: 600; letter-spacing: 0.3rpx; }
.ph-box-label.is-blue { color: #2f5ac7; }
.ph-goal-text { font-size: 25.5rpx; line-height: 1.6; color: #1e293b; font-weight: 450; }

/* 2. 学习内容 */
.ph-block { display: flex; flex-direction: column; gap: 12rpx; }
.ph-sub-label { font-size: 22rpx; font-weight: 600; color: #64748b; letter-spacing: 0.2rpx; }
.ph-chip-wrap { display: flex; flex-wrap: wrap; gap: 10rpx; }
.ph-chip { display: inline-flex; align-items: center; gap: 8rpx; font-size: 23rpx; font-weight: 500; color: #1e293b; background: #f6f8fc; border: 1rpx solid #e6ebf4; padding: 8rpx 16rpx; border-radius: 12rpx; line-height: 1.3; }
.ph-chip__dot { width: 8rpx; height: 8rpx; border-radius: 50%; background: #6d95f8; flex-shrink: 0; }
.ph-chip--opt { color: #526072; background: #ffffff; border: 1rpx dashed #cbd5e1; font-weight: 400; padding-left: 10rpx; }
.ph-chip__tag { font-size: 19rpx; font-weight: 600; color: #64748b; background: #f1f5f9; padding: 2rpx 8rpx; border-radius: 6rpx; line-height: 1.3; }

/* 3. 过关标准 */
.ph-accept-box { display: flex; align-items: flex-start; gap: 14rpx; padding: 16rpx 18rpx; border-radius: 18rpx; background: linear-gradient(135deg, #f0faf5 0%, #f7fcfa 100%); border: 1rpx solid rgba(43,138,102,.15); }
.ph-accept-badge { width: 32rpx; height: 32rpx; border-radius: 50%; background: #daf2e7; color: #1f6b4e; font-size: 20rpx; font-weight: 700; display: flex; align-items: center; justify-content: center; flex-shrink: 0; margin-top: 3rpx; }
.ph-accept-text { flex: 1; font-size: 24rpx; line-height: 1.58; color: #1f4e3d; }
.ph-accept-strong { font-weight: 600; color: #16523c; }

/* 4. 次要信息折叠条 */
.ph-more-wrap { display: flex; flex-direction: column; gap: 10rpx; }
.ph-more-trigger { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; padding: 14rpx 18rpx; border-radius: 14rpx; background: #f7f9fc; border: 1rpx solid rgba(15,23,42,.04); cursor: pointer; transition: background 0.16s ease; }
.ph-more-trigger.is-open { background: #f1f5fb; }
.ph-more-label { font-size: 22.5rpx; color: #64748b; }
.ph-more-action { display: inline-flex; align-items: center; gap: 8rpx; font-size: 22rpx; font-weight: 500; color: #64748b; flex-shrink: 0; }
.ph-more-chevron { width: 9rpx; height: 9rpx; border-right: 2.4rpx solid #94a3b8; border-bottom: 2.4rpx solid #94a3b8; transform: rotate(45deg); margin-top: -3rpx; transition: transform 0.18s ease; }
.ph-more-chevron.is-open { transform: rotate(-135deg); margin-top: 3rpx; }
.ph-more-body { padding: 16rpx 18rpx; border-radius: 16rpx; background: #f8fafc; border: 1rpx solid rgba(15,23,42,.045); display: flex; flex-direction: column; gap: 12rpx; }
.ph-more-row { display: flex; align-items: flex-start; gap: 14rpx; }
.ph-more-k { width: 96rpx; font-size: 22rpx; font-weight: 500; color: #94a3b8; line-height: 1.55; flex-shrink: 0; }
.ph-more-v { flex: 1; font-size: 23rpx; color: #475569; line-height: 1.55; }

/* 5. 本阶段日程 */
.tl-days-section { padding-top: 4rpx; display: flex; flex-direction: column; gap: 10rpx; }
.tl-days-head { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; }
.link-pill { display: inline-flex; align-items: center; gap: 4rpx; font-size: 22rpx; font-weight: 600; color: #3b5ec9; background: #f0f4ff; padding: 5rpx 14rpx; border-radius: 999rpx; cursor: pointer; flex-shrink: 0; }
.link-pill__arrow { font-size: 24rpx; line-height: 1; margin-top: -2rpx; }
.tl-days { display: flex; flex-direction: column; }
.tl-day-row { display: flex; align-items: center; gap: 14rpx; padding: 15rpx 8rpx; margin: 0 -8rpx; border-bottom: 1rpx solid rgba(15,23,42,.05); border-radius: 12rpx; cursor: pointer; transition: background 0.15s ease; }
.tl-day-row:active { background: #f6f8fc; }
.tl-day-row--last { border-bottom: none; padding-bottom: 4rpx; }
.tl-day-date { min-width: 78rpx; text-align: center; font-size: 21rpx; font-weight: 600; color: #475569; background: #f1f5f9; border: 1rpx solid rgba(15,23,42,.04); padding: 4rpx 10rpx; border-radius: 10rpx; flex-shrink: 0; box-sizing: border-box; }
.tl-day-title { flex: 1; min-width: 0; font-size: 25.5rpx; font-weight: 500; color: var(--a3-text-main); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tl-day-right { display: inline-flex; align-items: center; gap: 6rpx; flex-shrink: 0; }
.tl-day-min { font-size: 22rpx; color: #7c8798; }
.tl-day-arrow { font-size: 26rpx; color: #cbd5e1; line-height: 1; margin-top: -2rpx; }

.sample-note { text-align: center; font-size: 22rpx; color: var(--a3-text-sub); }
.retry-btn { margin-top: 16rpx; min-height: 40px; padding: 0 28rpx; border-radius: 16rpx; background: var(--a3-primary); color: #ffffff; font-size: 26rpx; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; cursor: pointer; }
</style>
