<template>
	<view class="path-timeline">
		<view v-if="period.range || period.pillText" class="timeline-period">
			<text class="period-label">学习周期</text>
			<view class="period-body">
				<text v-if="period.range" class="period-value">{{ period.range }}</text>
				<text v-if="period.pillText" class="period-pill">{{ period.pillText }}</text>
			</view>
		</view>

		<view v-if="showSegments" class="segment-overview">
			<view v-if="segmentInfo.retained.visible" class="segment-card retained">
				<view class="segment-icon retained">
					<up-icon name="checkmark" size="14" color="#667085"></up-icon>
				</view>
				<view class="segment-copy">
					<text class="segment-kicker">已走过</text>
					<text class="segment-title">原计划保留</text>
					<text v-if="segmentInfo.retained.period" class="segment-period">{{ segmentInfo.retained.period }}</text>
				</view>
			</view>
			<view v-if="segmentInfo.retained.visible && segmentInfo.replanned.visible" class="segment-arrow">
				<view class="segment-arrow-line"></view>
				<up-icon name="arrow-right" size="12" color="#8a93a3"></up-icon>
			</view>
			<view v-if="segmentInfo.replanned.visible" class="segment-card replanned">
				<view class="segment-icon replanned">
					<up-icon name="reload" size="14" color="#ffffff"></up-icon>
				</view>
				<view class="segment-copy">
					<text class="segment-kicker">{{ segmentInfo.cutoverLabel }}</text>
					<text class="segment-title">本次新规划</text>
					<text v-if="segmentInfo.replanned.period" class="segment-period">{{ segmentInfo.replanned.period }}</text>
				</view>
			</view>
		</view>
		<view v-if="showSegments" class="preserve-note">
			<up-icon name="lock" size="13" color="#4e907d"></up-icon>
			<text>已完成内容与学习记录保持不变，只调整规划分界日后的安排</text>
		</view>

		<view v-if="nodes.length" class="timeline-list">
			<view v-for="(node, index) in nodes" :key="node.key" class="timeline-node-wrap">
				<view v-if="node.showSegmentHeader" class="timeline-segment-head" :class="node.segment">
					<view class="segment-head-mark">
						<up-icon :name="node.segment === 'retained' ? 'checkmark-circle' : 'star'" size="14"
							:color="node.segment === 'retained' ? '#748095' : '#5b70d0'"></up-icon>
					</view>
					<view class="segment-head-copy">
						<text>{{ node.segment === 'retained' ? '已走过 · 原计划保留' : '今日起 · 本次新规划' }}</text>
						<text class="segment-head-hint">
							{{ node.segment === 'retained' ? '仅作学习历程回顾' : '以下内容由本次调整生成' }}
						</text>
					</view>
				</view>
				<view class="timeline-item" :class="[node.segment, { last: index === nodes.length - 1 }]">
					<view class="timeline-rail"></view>
					<view class="timeline-bullet" :class="[node.type, node.segment]">
						<view class="bullet-core"></view>
					</view>

					<view class="timeline-body">
						<view class="timeline-heading">
							<text class="timeline-title">{{ node.title }}</text>
							<text v-if="node.badge" class="timeline-badge" :class="node.type">{{ node.badge }}</text>
						</view>
						<view v-if="node.dateText || node.minutes" class="timeline-meta">
							<view v-if="node.dateText" class="meta-chip">
								<up-icon name="calendar" size="12" color="#8794ab"></up-icon>
								<text>{{ node.dateText }}</text>
							</view>
							<view v-if="node.minutes" class="meta-chip">
								<up-icon name="clock" size="12" color="#8794ab"></up-icon>
								<text>{{ node.minutes }} 分钟</text>
							</view>
						</view>
						<text v-if="node.summary" class="timeline-summary"
							:class="{ collapsed: !expandedNodes[node.key] }">
							{{ node.summary }}
						</text>

                        <button v-if="studyDayFor(node)" class="timeline-study-button" @click.stop="openStudyDay(node)">打开阶段首日学习</button>
						<view v-if="expandedNodes[node.key]" class="timeline-details">
							<template v-if="node.detail">
								<view v-if="node.detail.objective" class="detail-row">
									<text class="detail-label">阶段目标</text>
									<text class="detail-value">{{ node.detail.objective }}</text>
								</view>
								<view v-if="node.reasons.length" class="detail-row">
									<text class="detail-label">安排依据</text>
									<view class="detail-col">
										<view v-for="(reason, reasonIndex) in node.reasons" :key="reason" class="reason-item">
											<text class="reason-index">{{ reasonIndex + 1 }}</text>
											<text class="detail-value">{{ reason }}</text>
										</view>
									</view>
								</view>
								<view v-if="node.detail.materialResources?.length" class="detail-row">
									<text class="detail-label">引用片段</text>
									<view class="detail-col">
										<MaterialSources :resources="node.detail.materialResources" label="" />
									</view>
								</view>
								<view v-if="node.detail.practice" class="detail-row">
									<text class="detail-label">练习内容</text>
									<text class="detail-value">{{ node.detail.practice }}</text>
								</view>
								<view v-if="node.detail.completionCriteria?.length" class="detail-row">
									<text class="detail-label">过关标准</text>
									<view class="detail-col">
										<view v-for="criterion in node.detail.completionCriteria" :key="criterion" class="check-item">
											<view class="check-mark">
												<up-icon name="checkmark" size="10" color="#ffffff"></up-icon>
											</view>
											<text class="detail-value">{{ criterion }}</text>
										</view>
									</view>
								</view>
								<view v-if="node.detail.prerequisiteKeys?.length" class="detail-row">
									<text class="detail-label">先修条件</text>
									<text class="detail-value">完成上一阶段</text>
								</view>
								<view v-if="node.detail.resources?.length" class="detail-row">
									<text class="detail-label">课程资料</text>
									<view class="detail-col">
										<StudyResource v-for="resource in node.detail.resources" :key="resource.resourceId" :resource="resource" />
									</view>
								</view>
							</template>
							<view v-if="node.focus" class="detail-row">
								<text class="detail-label">学习重点</text>
								<text class="detail-value">{{ node.focus }}</text>
							</view>
							<view v-if="node.strategy" class="detail-row">
								<text class="detail-label">学习策略</text>
								<text class="detail-value">{{ node.strategy }}</text>
							</view>
							<view v-if="node.expectedOutcome" class="detail-row">
								<text class="detail-label">预期成果</text>
								<text class="detail-value">{{ node.expectedOutcome }}</text>
							</view>
							<view v-if="node.knowledgePoints.length" class="detail-row">
								<text class="detail-label">知识点</text>
								<view class="knowledge-tags">
									<text v-for="point in node.knowledgePoints" :key="point"
										class="knowledge-tag">{{ point }}</text>
								</view>
							</view>
						</view>

						<view v-if="node.expandable" class="timeline-toggle" hover-class="timeline-toggle--pressed"
							@click.stop="toggleNode(node.key)">
							<text>{{ expandedNodes[node.key] ? '收起详情' : '展开详情' }}</text>
							<up-icon :name="expandedNodes[node.key] ? 'arrow-up' : 'arrow-down'"
								size="12" color="#3f609b"></up-icon>
						</view>
					</view>
				</view>
			</view>
		</view>

		<view v-else class="timeline-empty">暂未生成路径节点</view>
	</view>
</template>

<script setup>
import MaterialSources from '@/components/MaterialSources.vue';
import { computed, reactive } from 'vue';
import StudyResource from '@/components/StudyResource.vue';
import { openStudyDay as navigateToStudyDay, resolvePathPeriodSummary } from '@/utils/studyDayNav.js';

	const props = defineProps({
        studyProfileId: { type: String, default: '' },
		payload: {
			type: Object,
			default: () => ({})
		},
		operation: {
			type: String,
			default: ''
		}
	});

	const expandedNodes = reactive({});
	const today = formatDate(new Date());

	const pathData = computed(() => (
		props.payload?.learningPath || props.payload?.learning_path || {}
	));

	const phaseGoal = computed(() => (
		props.payload?.phaseGoal || props.payload?.phase_goal || {}
	));

	const rawTimelineSegment = computed(() => {
		const direct = props.payload?.displayTimeline
			|| props.payload?.display_timeline
			|| props.payload?.timelineSegment
			|| props.payload?.timeline_segment
			|| pathData.value?.displayTimeline
			|| pathData.value?.display_timeline
			|| pathData.value?.timelineSegment
			|| pathData.value?.timeline_segment;
		if (direct) return direct;
		const flatSegments = arrayValue(
			props.payload?.timelineSegments || props.payload?.timeline_segments
			|| pathData.value?.timelineSegments || pathData.value?.timeline_segments
		);
		if (!flatSegments.length) return null;
		return {
			cutoverDate: props.payload?.changeBoundaryDate || props.payload?.change_boundary_date,
			retained: flatSegments.find(item => String(item?.segmentType || item?.segment_type) === 'retained') || {},
			replanned: flatSegments.find(item => String(item?.segmentType || item?.segment_type) === 'replanned') || {}
		};
	});

	const showSegments = computed(() => Boolean(
		rawTimelineSegment.value
		|| props.payload?.adaptiveUpdate
		|| props.payload?.adaptive_update
		|| props.operation === 'update'
	));

	const segmentInfo = computed(() => {
		const raw = rawTimelineSegment.value || {};
		const retainedRaw = raw.retained || raw.preserved || raw.history || {};
		const replannedRaw = raw.replanned || raw.planned || raw.newPlan || raw.new_plan || {};
		const replannedStart = normalizeDate(
			replannedRaw.startDate || replannedRaw.start_date
			|| pathData.value.startDate || pathData.value.start_date
		);
		const cutoverDate = normalizeDate(
			raw.cutoverDate || raw.cutover_date || props.payload?.cutoverDate || replannedStart || today
		);
		const originalStart = normalizeDate(
			retainedRaw.startDate || retainedRaw.start_date
			|| props.payload?.originalStartDate || props.payload?.original_start_date
		);
		const retainedEnd = normalizeDate(
			retainedRaw.endDate || retainedRaw.end_date || previousDate(cutoverDate)
		);
		const replannedEnd = normalizeDate(
			replannedRaw.endDate || replannedRaw.end_date
			|| pathData.value.endDate || pathData.value.end_date
		);
		const retainedMilestones = arrayValue(retainedRaw.milestones);
		const retainedPlans = arrayValue(retainedRaw.dailyPlans || retainedRaw.daily_plans);
		const replannedMilestones = arrayValue(replannedRaw.milestones);
		const replannedPlans = arrayValue(replannedRaw.dailyPlans || replannedRaw.daily_plans);
		const retainedVisible = Boolean(
			retainedMilestones.length || retainedPlans.length
			|| (originalStart && retainedEnd && originalStart <= retainedEnd)
		);
		const replannedVisible = Boolean(
			replannedMilestones.length || replannedPlans.length || replannedStart || replannedEnd
		);

		return {
			cutoverDate,
			cutoverLabel: cutoverDate === today ? '今日起' : `${formatShortDate(cutoverDate)} 起`,
			retained: {
				...retainedRaw,
				visible: retainedVisible,
				startDate: originalStart,
				endDate: retainedEnd,
				period: formatRange(originalStart, retainedEnd),
				milestones: retainedMilestones,
				dailyPlans: retainedPlans,
				pathIds: arrayValue(retainedRaw.pathIds || retainedRaw.path_ids).map(String)
			},
			replanned: {
				...replannedRaw,
				visible: replannedVisible,
				startDate: replannedStart,
				endDate: replannedEnd,
				period: formatRange(replannedStart, replannedEnd),
				milestones: replannedMilestones,
				dailyPlans: replannedPlans
			}
		};
	});

	const period = computed(() => {
		const lifecycleStart = normalizeDate(
			props.payload?.lifecycleStartDate || props.payload?.lifecycle_start_date
			|| pathData.value.lifecycleStartDate || pathData.value.lifecycle_start_date
		);
		const lifecycleEnd = normalizeDate(
			props.payload?.lifecycleEndDate || props.payload?.lifecycle_end_date
			|| pathData.value.lifecycleEndDate || pathData.value.lifecycle_end_date
		);
		const startDate = lifecycleStart
			|| (showSegments.value && segmentInfo.value.retained.visible
				? segmentInfo.value.retained.startDate
				: normalizeDate(pathData.value.startDate || pathData.value.start_date));
		const endDate = lifecycleEnd
			|| (showSegments.value
				? segmentInfo.value.replanned.endDate
				: normalizeDate(pathData.value.endDate || pathData.value.end_date));
		const range = startDate && endDate ? formatRange(startDate, endDate) : '';
		return resolvePathPeriodSummary({
			payload: props.payload,
			startDate,
			endDate,
			range
		});
	});

	const nodes = computed(() => {
		const displayMilestones = showSegments.value
			? [
				...segmentInfo.value.retained.milestones.map(item => ({ ...item, adjustmentStatus: 'retained' })),
				...segmentInfo.value.replanned.milestones.map(item => ({ ...item, adjustmentStatus: 'replanned' }))
			]
			: [];
		const stages = arrayValue(pathData.value.pathStages || pathData.value.path_stages);
		let normalized = [];
		if (displayMilestones.length) {
			normalized = displayMilestones.map((milestone, index) => normalizeMilestone(milestone, index));
		} else if (stages.length) {
			normalized = stages.map((stage, index) => normalizeStage(stage, index));
		} else {
			let milestones = arrayValue(pathData.value.milestones);
			normalized = milestones.map((milestone, index) => normalizeMilestone(milestone, index));
		}

		const seenSegments = new Set();
		return normalized.map((node, index) => {
			const showSegmentHeader = showSegments.value && !seenSegments.has(node.segment);
			seenSegments.add(node.segment);
			return {
				...node,
				key: `${node.segment || 'path'}-${node.key}-${index}`,
				showSegmentHeader
			};
		});
	});

	const normalizeStage = (stage, index) => {
		const knowledgePoints = normalizeKnowledgePoints(
			stage.knowledgePoints || stage.knowledge_points
		);
		const startDay = stage.startDayIndex || stage.start_day_index;
		const endDay = stage.endDayIndex || stage.end_day_index;
		const baseStart = normalizeDate(pathData.value.startDate || pathData.value.start_date);
		const startDate = normalizeDate(stage.startDate || stage.start_date)
			|| (baseStart && startDay ? addDays(baseStart, Number(startDay) - 1) : '');
		const endDate = normalizeDate(stage.endDate || stage.end_date)
			|| (baseStart && endDay ? addDays(baseStart, Number(endDay) - 1) : '');
		const dayRange = startDate
			? formatRange(startDate, endDate || startDate)
			: startDay && endDay
				? startDay === endDay ? `第 ${startDay} 天` : `第 ${startDay}-${endDay} 天`
				: '';
		const type = index === 0 ? 'start' : 'stage';
		const detailValues = [
			stage.focus,
			stage.strategy,
			stage.expectedOutcome || stage.expected_outcome,
			...knowledgePoints
		].filter(Boolean);

		return {
			key: stage.stageKey || stage.stage_key || `stage-${index}`,
			type,
			segment: resolveNodeSegment(stage, startDate),
			title: stage.title || `学习阶段 ${index + 1}`,
			badge: `阶段 ${index + 1}`,
			dateText: dayRange,
			minutes: 0,
			summary: stage.goal || stage.focus || '',
			focus: stage.focus || '',
			strategy: stage.strategy || '',
			expectedOutcome: stage.expectedOutcome || stage.expected_outcome || '',
			knowledgePoints,
			reasons: [],
			expandable: detailValues.length > 0
		};
	};

	const normalizeMilestone = (milestone, index) => {
		const type = milestone.type === 'start'
			? 'start'
			: milestone.type === 'finish' ? 'finish' : 'stage';
		const labelMap = {
			start: '起点',
			finish: '终点',
			stage: `阶段 ${milestone.detail?.order || index + 1}`
		};
		const planDate = normalizeDate(milestone.planDate || milestone.plan_date || milestone.date);
		const title = milestone.title || '学习节点';
		const target = String(milestone.target || '').trim();

		return {
			key: milestone.clientKey || milestone.client_key || milestone.milestoneId || `milestone-${index}`,
			type,
			segment: resolveNodeSegment(milestone, planDate),
			title,
			badge: labelMap[type],
			dateText: formatShortDate(planDate),
            planDate,
			minutes: Number(milestone.detail?.estimatedMinutes) || 0,
			// 目标与标题相同时不重复显示。
			summary: target && target !== title.trim() ? target : '',
			focus: '',
			strategy: '',
			expectedOutcome: '',
			knowledgePoints: [],
			reasons: arrayValue(milestone.detail?.planningReasons).filter(Boolean),
			detail: milestone.detail,
			expandable: !!milestone.detail
		};
	};

    function studyDayFor(node) {
        if (!props.studyProfileId || node.type !== 'stage') return null;
        return pathData.value.dailyPlans?.find(day => day.date === node.planDate && day.dailyPlanId) || null;
    }

    function openStudyDay(node) {
        const day = studyDayFor(node);
        if (!day) return;
        navigateToStudyDay({
            profileId: props.studyProfileId,
            dailyPlanId: day.dailyPlanId,
            date: day.date || node.planDate || ''
        });
    }

	function resolveNodeSegment(item, date) {
		const explicit = String(
			item?.adjustmentStatus || item?.adjustment_status || item?.segmentType || item?.segment_type || ''
		).toLowerCase();
		if (explicit === 'retained' || explicit === 'preserved') return 'retained';
		if (explicit === 'replanned' || explicit === 'planned' || explicit === 'new') return 'replanned';
		const originPathId = String(item?.originPathId || item?.origin_path_id || '');
		if (originPathId && segmentInfo.value.retained.pathIds.includes(originPathId)) return 'retained';
		if (showSegments.value && date && segmentInfo.value.cutoverDate) {
			return date < segmentInfo.value.cutoverDate ? 'retained' : 'replanned';
		}
		return showSegments.value ? 'replanned' : '';
	}

	function normalizeDate(value) {
		if (!value) return '';
		if (Array.isArray(value) && value.length >= 3) {
			return `${value[0]}-${String(value[1]).padStart(2, '0')}-${String(value[2]).padStart(2, '0')}`;
		}
		if (typeof value === 'object') {
			const year = value.year;
			const month = value.monthValue || value.month;
			const day = value.dayOfMonth || value.day;
			if (year && month && day) return `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
		}
		const text = String(value).trim();
		return /^\d{4}-\d{2}-\d{2}/.test(text) ? text.slice(0, 10) : text;
	}

	function formatDate(value) {
		const year = value.getFullYear();
		const month = String(value.getMonth() + 1).padStart(2, '0');
		const day = String(value.getDate()).padStart(2, '0');
		return `${year}-${month}-${day}`;
	}

	function addDays(dateText, days) {
		const date = new Date(`${dateText}T00:00:00`);
		if (Number.isNaN(date.getTime())) return '';
		date.setDate(date.getDate() + days);
		return formatDate(date);
	}

	function previousDate(dateText) {
		return dateText ? addDays(dateText, -1) : '';
	}

	function inclusiveDays(startDate, endDate) {
		const start = new Date(`${startDate}T00:00:00`);
		const end = new Date(`${endDate}T00:00:00`);
		if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || start > end) return 0;
		return Math.round((end - start) / 86400000) + 1;
	}

	function formatShortDate(value) {
		const date = normalizeDate(value);
		if (!date) return '';
		if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) return date;
		return `${Number(date.slice(5, 7))}月${Number(date.slice(8, 10))}日`;
	}

	function formatRange(start, end) {
		if (!start && !end) return '';
		if (start && end) {
			if (start === end) return formatShortDate(start);
			// 跨年时右端带年份，避免歧义。
			const sameYear = start.slice(0, 4) === end.slice(0, 4);
			return `${formatShortDate(start)} → ${sameYear ? formatShortDate(end) : `${Number(end.slice(0, 4))}年${formatShortDate(end)}`}`;
		}
		return formatShortDate(start || end);
	}

	function arrayValue(value) {
		return Array.isArray(value) ? value : [];
	}

	function normalizeKnowledgePoints(points) {
		if (!Array.isArray(points)) return [];
		return points
			.map(point => typeof point === 'string' ? point : point?.name)
			.filter(Boolean)
			.slice(0, 8);
	}

	const toggleNode = (key) => {
		expandedNodes[key] = !expandedNodes[key];
	};
</script>

<style lang="scss" scoped>
	// 直接铺在产物卡片上，不再套一层白色内框，与学习画像卡保持同一底色。
	.path-timeline {
		min-width: 0;
	}

	/* 学习周期：左标签右内容 */
	.timeline-period {
		display: flex;
		align-items: center;
		gap: 16rpx;
		padding: 0 0 18rpx;
		border-bottom: 1rpx solid rgba(76, 91, 123, .09);
	}

	.period-label {
		flex-shrink: 0;
		width: 160rpx;
		color: #8794ab;
		font-size: 23rpx;
	}

	.period-body {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8rpx 12rpx;
	}

	.period-value {
		color: #2b3850;
		font-size: 26rpx;
		font-weight: 600;
	}

	.period-pill {
		padding: 2rpx 14rpx;
		border-radius: 999rpx;
		background: rgba(83, 185, 177, .14);
		color: #2f8f88;
		font-size: 21rpx;
		font-weight: 600;
		line-height: 1.5;
	}

	/* 调整场景：保留 / 新规划 概览 */
	.segment-overview {
		display: flex;
		align-items: stretch;
		gap: 10rpx;
		margin-top: 18rpx;
	}

	.segment-card {
		min-width: 0;
		flex: 1;
		display: flex;
		align-items: flex-start;
		gap: 12rpx;
		padding: 17rpx 15rpx;
		border: 1rpx solid rgba(76, 91, 123, .08);
		border-radius: 18rpx;
		background: #ffffff;
	}

	.segment-card.replanned {
		border-color: rgba(102, 120, 217, .14);
		background: linear-gradient(145deg, #f0f2ff, #edf9f7);
	}

	.segment-icon {
		width: 36rpx;
		height: 36rpx;
		flex: 0 0 36rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		border-radius: 12rpx;
		background: #f0f3f8;
	}

	.segment-icon.replanned {
		background: linear-gradient(135deg, #6678d9, #53b9b1);
	}

	.segment-copy {
		min-width: 0;
		flex: 1;
	}

	.segment-kicker,
	.segment-title,
	.segment-period {
		display: block;
	}

	.segment-kicker {
		color: #8794ab;
		font-size: 20rpx;
	}

	.segment-title {
		margin-top: 3rpx;
		color: #22304a;
		font-size: 23rpx;
		font-weight: 700;
		line-height: 1.35;
	}

	.segment-period {
		margin-top: 6rpx;
		overflow: hidden;
		color: #8794ab;
		font-size: 20rpx;
		line-height: 1.35;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.segment-arrow {
		width: 28rpx;
		flex: 0 0 28rpx;
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.preserve-note {
		display: flex;
		align-items: center;
		gap: 8rpx;
		margin-top: 12rpx;
		padding: 10rpx 14rpx;
		border-radius: 12rpx;
		background: rgba(83, 185, 177, .1);
		color: #4f7d74;
		font-size: 21rpx;
		line-height: 1.5;
	}

	.timeline-list {
		padding-top: 24rpx;
	}

	.timeline-node-wrap {
		position: relative;
	}

	.timeline-segment-head {
		display: flex;
		align-items: center;
		gap: 12rpx;
		margin: 0 0 20rpx;
		padding: 12rpx 16rpx;
		border-radius: 14rpx;
		background: #f0f2f5;
	}

	.timeline-segment-head.replanned {
		background: linear-gradient(135deg, rgba(102, 120, 217, .12), rgba(83, 185, 177, .12));
	}

	.segment-head-mark {
		width: 34rpx;
		height: 34rpx;
		flex: 0 0 34rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		border-radius: 50%;
		background: rgba(255, 255, 255, .85);
	}

	.segment-head-copy {
		min-width: 0;
		flex: 1;
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12rpx;
		color: #637087;
		font-size: 22rpx;
		font-weight: 700;
	}

	.timeline-segment-head.replanned .segment-head-copy {
		color: #5566c4;
	}

	.segment-head-hint {
		color: #9aa5b7;
		font-size: 20rpx;
		font-weight: 500;
		text-align: right;
	}

	/* 节点：左侧时间轴 + 右侧内容 */
	.timeline-item {
		position: relative;
		padding: 0 0 32rpx 60rpx;
	}

	.timeline-item.last {
		padding-bottom: 8rpx;
	}

	.timeline-rail {
		position: absolute;
		top: 36rpx;
		bottom: -4rpx;
		left: 18rpx;
		border-left: 4rpx dotted #d9b45a;
	}

	.timeline-item.last .timeline-rail {
		display: none;
	}

	.timeline-bullet {
		position: absolute;
		top: 2rpx;
		left: 0;
		width: 40rpx;
		height: 40rpx;
		border: 4rpx solid #5566c4;
		border-radius: 50%;
		background: #ffffff;
		display: flex;
		align-items: center;
		justify-content: center;
		box-sizing: border-box;
		z-index: 1;
	}

	.timeline-bullet.start {
		border-color: #d3a52f;
	}

	.timeline-bullet.finish {
		border-color: #2f8f88;
	}

	.bullet-core {
		width: 10rpx;
		height: 10rpx;
		border-radius: 50%;
		background: #5566c4;
	}

	.timeline-bullet.start .bullet-core {
		background: #d3a52f;
	}

	.timeline-bullet.finish .bullet-core {
		background: #2f8f88;
	}

	.timeline-body {
		min-width: 0;
	}

	.timeline-heading {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 16rpx;
	}

	.timeline-title {
		flex: 1;
		min-width: 0;
		color: #22304a;
		font-size: 27rpx;
		font-weight: 700;
		line-height: 1.4;
		overflow-wrap: anywhere;
	}

	.timeline-badge {
		flex-shrink: 0;
		margin-top: 2rpx;
		padding: 4rpx 14rpx;
		border-radius: 999rpx;
		background: rgba(102, 120, 217, .12);
		color: #5566c4;
		font-size: 20rpx;
		font-weight: 700;
		line-height: 1.5;
	}

	.timeline-badge.start {
		background: rgba(211, 165, 47, .14);
		color: #a9821f;
	}

	.timeline-badge.finish {
		background: rgba(83, 185, 177, .14);
		color: #2f8f88;
	}

	.timeline-meta {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 6rpx 20rpx;
		margin-top: 8rpx;
	}

	.meta-chip {
		display: flex;
		align-items: center;
		gap: 6rpx;
		color: #8794ab;
		font-size: 22rpx;
		line-height: 1.5;
	}

	.timeline-summary {
		display: block;
		margin-top: 10rpx;
		color: #4f5b70;
		font-size: 25rpx;
		line-height: 1.6;
		overflow-wrap: anywhere;
	}

	.timeline-summary.collapsed {
		display: -webkit-box;
		-webkit-box-orient: vertical;
		-webkit-line-clamp: 2;
		overflow: hidden;
	}

	/* 展开后的详情：浅色面板，左标签右内容 */
	.timeline-details {
		display: flex;
		flex-direction: column;
		gap: 16rpx;
		margin-top: 14rpx;
		padding: 18rpx 20rpx;
		border: 1rpx solid rgba(76, 91, 123, .08);
		border-radius: 18rpx;
		background: rgba(255, 255, 255, .72);
	}

	.detail-row {
		display: flex;
		align-items: flex-start;
		gap: 14rpx;
		min-width: 0;
	}

	.detail-label {
		flex-shrink: 0;
		width: 92rpx;
		color: #8794ab;
		font-size: 22rpx;
		line-height: 1.7;
	}

	.detail-value {
		flex: 1;
		min-width: 0;
		color: #2b3850;
		font-size: 24rpx;
		line-height: 1.65;
		overflow-wrap: anywhere;
	}

	.detail-col {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
		align-items: stretch;
		gap: 10rpx;
	}

	.reason-item {
		display: flex;
		align-items: flex-start;
		gap: 10rpx;
	}

	.reason-index {
		flex-shrink: 0;
		min-width: 30rpx;
		height: 30rpx;
		padding: 0 8rpx;
		box-sizing: border-box;
		border-radius: 999rpx;
		background: rgba(102, 120, 217, .12);
		color: #5566c4;
		font-size: 19rpx;
		font-weight: 700;
		line-height: 30rpx;
		text-align: center;
	}

	.check-item {
		display: flex;
		align-items: flex-start;
		gap: 10rpx;
	}

	.check-mark {
		flex-shrink: 0;
		width: 28rpx;
		height: 28rpx;
		margin-top: 7rpx;
		border-radius: 50%;
		background: #53b9b1;
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.knowledge-tags {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-wrap: wrap;
		gap: 8rpx;
	}

	.knowledge-tag {
		padding: 6rpx 14rpx;
		border-radius: 999rpx;
		background: rgba(102, 120, 217, .1);
		color: #4a5aa8;
		font-size: 21rpx;
		line-height: 1.4;
	}

	/* 展开 / 收起：与学习画像卡的虚线按钮同款 */
	.timeline-toggle {
		display: inline-flex;
		align-items: center;
		gap: 6rpx;
		margin-top: 12rpx;
		padding: 8rpx 20rpx;
		border: 1rpx dashed rgba(63, 96, 155, .35);
		border-radius: 999rpx;
		color: #3f609b;
		font-size: 22rpx;
		font-weight: 600;
		line-height: 1.5;
	}

	.timeline-toggle--pressed {
		background: #edf2fb;
	}

	.timeline-empty {
		padding: 28rpx 10rpx;
		color: #929aa8;
		font-size: 22rpx;
		text-align: center;
	}

	/* 已走过：弱化 */
	.timeline-item.retained .timeline-rail {
		border-left-color: #c5ccd8;
	}

	.timeline-item.retained .timeline-title {
		color: #657187;
	}

	.timeline-item.retained .timeline-badge {
		background: #eef0f4;
		color: #7d8798;
	}

	.timeline-bullet.retained,
	.timeline-bullet.retained.start,
	.timeline-bullet.retained.finish {
		border-color: #a3adc0;
		background: #f7f8fa;
	}

	.timeline-bullet.retained .bullet-core,
	.timeline-bullet.retained.start .bullet-core,
	.timeline-bullet.retained.finish .bullet-core {
		background: #a3adc0;
	}

	/* 本次新规划：强调 */
	.timeline-item.replanned .timeline-rail {
		border-left-color: #8a98e0;
	}

	.timeline-bullet.replanned,
	.timeline-bullet.replanned.start,
	.timeline-bullet.replanned.finish {
		border-color: #6074d2;
		box-shadow: 0 0 0 7rpx rgba(96, 116, 210, .1);
	}

	@media screen and (max-width: 360px) {
		.segment-overview {
			gap: 7rpx;
		}

		.segment-card {
			padding: 14rpx 11rpx;
			gap: 8rpx;
		}

		.segment-icon {
			width: 31rpx;
			height: 31rpx;
			flex-basis: 31rpx;
		}

		.segment-arrow {
			width: 20rpx;
			flex-basis: 20rpx;
		}

		.segment-head-copy {
			align-items: flex-start;
			flex-direction: column;
			gap: 3rpx;
		}

		.segment-head-hint {
			text-align: left;
		}
	}
.timeline-study-button { margin: 12rpx 0; width: fit-content; color: #354f9c; background: #eaf0fd; font-size: 24rpx; }
</style>
