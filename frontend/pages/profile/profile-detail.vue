<template>
	<view class="page-container">
		<TimeBackground />
		<AppDialogHost />
		<view class="custom-nav">
			<view class="nav-side nav-back" hover-class="nav-back--pressed" @click="goBack">
				<up-icon name="arrow-left" size="21" color="#1a1a1a"></up-icon>
			</view>
			<text class="nav-title">阶段任务</text>
			<view class="nav-side"></view>
		</view>
		<view class="hero-card">
			<view class="hero-atmosphere" aria-hidden="true">
				<view class="hero-orbit orbit-large"><view class="orbit-node"></view></view>
				<view class="hero-orbit orbit-small"></view>
				<view class="hero-spark spark-one"></view>
				<view class="hero-spark spark-two"></view>
			</view>
			<view class="hero-top">
				<view class="hero-copy">
					<view class="hero-eyebrow">
						<view class="hero-eyebrow-icon">
							<up-icon name="map" size="13" color="#4f7df3"></up-icon>
						</view>
						<text>当前学习阶段</text>
					</view>
					<text class="course-name">{{ profile.courseName || '未指定课程' }}</text>
					<view class="profile-id-row">
						<up-icon name="bookmark" size="12" color="#8794ab"></up-icon>
						<text class="profile-id">{{ task.taskId || pathTaskId }}</text>
					</view>
				</view>
				<view class="hero-actions">
					<view class="status-pill" :class="{ muted: task.status !== 'active' }">
						<view class="status-dot"></view>
						{{ task.status === 'active' ? '进行中' : '历史任务' }}
					</view>
				</view>
			</view>
			<view class="goal-panel">
				<view class="goal-label-row">
					<view class="goal-marker"></view>
					<text class="goal-label">阶段目标</text>
				</view>
				<text class="goal-text">{{ profile.learningGoal || '暂未生成阶段目标' }}</text>
			</view>
			<view v-if="hasLearningPath" class="hero-meta">
				<view class="hero-meta-item plan-days">
					<view class="hero-meta-icon">
						<up-icon name="clock" size="15" color="#4f7df3"></up-icon>
					</view>
					<text>{{ learningPath.plannedDays || '--' }} 天计划</text>
				</view>
				<view class="hero-meta-item date-range">
					<view class="hero-meta-icon">
						<up-icon name="calendar" size="15" color="#4f7df3"></up-icon>
					</view>
					<text>{{ learningPath.startDate }} 至 {{ learningPath.endDate }}</text>
				</view>
			</view>
			<view class="hero-footer-actions">
				<view class="delete-task-button" @click="confirmDeleteTask">
					<up-icon name="trash" size="14" color="#bd5960"></up-icon>
					<text>删除</text>
				</view>
			</view>
		</view>

		<view class="profile-detail-card">
			<view class="profile-card-head">
				<view class="profile-title-wrap">
					<view class="profile-title-icon">
						<up-icon name="grid" size="18" color="#ffffff"></up-icon>
					</view>
					<text class="section-title">学习画像</text>
				</view>
				<view class="profile-history-link" @click="goToProfileVersions">
					<text>画像历史</text>
					<view class="history-arrow">
						<up-icon name="arrow-right" size="13" color="#536ca7"></up-icon>
					</view>
				</view>
			</view>
			<ProfileContextDetails :profile="profile" show-summary />
			<view v-if="hasExtraProfileFields" class="profile-field-grid">
				<view v-if="profile.learningHistory" class="profile-field history-field">
					<view class="profile-field-heading">
						<view class="profile-field-icon"><up-icon name="file-text" size="15" color="#8b66c9"></up-icon></view>
						<text class="profile-field-label">学习经历</text>
					</view>
					<text class="profile-field-value">{{ profile.learningHistory || '待补充' }}</text>
				</view>
				<view v-if="profile.weakPoints?.length" class="profile-field full weak-field">
					<view class="profile-field-heading">
						<view class="profile-field-icon"><up-icon name="warning" size="15" color="#c7863c"></up-icon></view>
						<text class="profile-field-label">薄弱点</text>
					</view>
					<view class="profile-tags">
						<text class="profile-tag" v-for="item in (profile.weakPoints || [])" :key="item">{{ item }}</text>
						<text v-if="!(profile.weakPoints || []).length" class="profile-field-value">待补充</text>
					</view>
				</view>
				<view v-if="profile.cognitiveStyle" class="profile-field full cognitive-field">
					<view class="profile-field-heading">
						<view class="profile-field-icon"><up-icon name="eye" size="15" color="#318577"></up-icon></view>
						<text class="profile-field-label">认知风格</text>
					</view>
					<text class="profile-field-value">{{ profile.cognitiveStyle || '待补充' }}</text>
				</view>
				<view v-if="profile.errorPreference?.length" class="profile-field error-field">
					<view class="profile-field-heading">
						<view class="profile-field-icon"><up-icon name="error-circle" size="15" color="#c05d68"></up-icon></view>
						<text class="profile-field-label">易错偏好</text>
					</view>
					<text class="profile-field-value">{{ formatList(profile.errorPreference) }}</text>
				</view>
				<view v-if="profile.resourcePreference?.length" class="profile-field resource-field">
					<view class="profile-field-heading">
						<view class="profile-field-icon"><up-icon name="bookmark" size="15" color="#3976b5"></up-icon></view>
						<text class="profile-field-label">资源偏好</text>
					</view>
					<text class="profile-field-value">{{ formatList(profile.resourcePreference) }}</text>
				</view>
			</view>
		</view>

		<view v-if="hasLearningPath" class="overview-band">
			<view class="overview-head">
				<view class="overview-title-wrap">
					<view class="overview-icon">
						<up-icon name="map" size="16" color="#ffffff"></up-icon>
					</view>
					<text class="overview-title">路线摘要</text>
				</view>
				<text v-if="learningPath.milestones?.length" class="overview-count">
					共 {{ learningPath.milestones.length }} 个阶段
				</text>
			</view>
			<view class="overview-body">
				<text class="overview-text">{{ learningPath.overview }}</text>
			</view>
			<view v-if="learningPath.milestones.some(item => item.detail)" class="phase-detail-button"
				hover-class="phase-detail-button--pressed" @click="showStageDetails = !showStageDetails">
				<text>{{ showStageDetails ? '收起阶段安排' : '查看阶段安排' }}</text>
				<up-icon :name="showStageDetails ? 'arrow-up' : 'arrow-down'" size="13" color="#405bb0"></up-icon>
			</view>
			<LearningPathTimeline v-if="showStageDetails" :payload="{ learningPath }" :study-profile-id="resolvedProfileId" />
			<StudyVideoRecommendation v-if="resolvedProfileId" :profile-id="resolvedProfileId" />
			<view v-for="entry in savedStudyResources" :key="entry.bundleId" class="saved-study-resource">
				<view v-if="entry.status === 'AVAILABLE'" class="phase-detail-button"
					hover-class="phase-detail-button--pressed" @click="openStudyBundle(entry)">
					<text>{{ openedStudyBundleId === entry.bundleId ? '收起' : '打开' }}{{ entry.topic }}学习资料</text>
					<up-icon :name="openedStudyBundleId === entry.bundleId ? 'arrow-up' : 'arrow-down'" size="13" color="#405bb0"></up-icon>
				</view>
				<text v-else class="resource-withdrawn">{{ entry.topic }}学习资料已撤回</text>
				<StudyBundlePreview v-if="openedStudyBundleId === entry.bundleId && openedStudyBundle"
					:bundle="openedStudyBundle" :bundle-id="entry.bundleId" />
			</view>
		</view>

		<view class="route-section">
			<view class="section-head">
				<view>
					<text class="section-title">学习路径</text>
					<text class="section-subtitle">从起点出发，按阶段逐步解锁新的知识</text>
				</view>
				<view class="path-state" :class="{ empty: !hasLearningPath }">
					{{ pathLoading ? '同步中' : hasLearningPath ? '已生成' : '待生成' }}
				</view>
			</view>

			<view v-if="!hasLearningPath && !pathLoading" class="empty-path a3-full-page-state">
				<text class="empty-title">路径还没有生成</text>
				<text class="empty-desc">去星图页面通过对话继续构建当前任务的学习路径。</text>
				<view class="generate-button" @click="handleGeneratePath">
					去星图构建学习路径
				</view>
			</view>

			<template v-else-if="hasLearningPath">
				<view v-if="learningPath.dailyPlanStatus !== 'generated'" class="daily-plan-pending">
					<text class="empty-title">每日计划待生成</text>
					<text class="empty-desc">学习路径已单独导入。可回到星图生成并确认每日计划。</text>
				</view>
				<template v-if="dayTimeline.length">
					<view class="journey-overview">
						<view class="journey-heading">
							<view class="compass-mark">
								<view class="compass-needle"></view>
							</view>
							<view class="journey-copy">
								<text class="journey-kicker">我的探索旅程</text>
								<text class="journey-title">已完成 {{ reachedDays }} / {{ dayTimeline.length }} 天</text>
							</view>
							<text class="journey-percent">{{ journeyProgress }}%</text>
						</view>
						<view class="journey-progress">
							<view class="journey-progress-fill" :style="{ width: `${journeyProgress}%` }"></view>
						</view>
						<view class="journey-meta">
							<text>起点 {{ formatMonthDay(learningPath.lifecycleStartDate || learningPath.startDate) }}</text>
							<text>{{ currentJourneyHint }}</text>
							<text>终点 {{ formatMonthDay(learningPath.lifecycleEndDate || learningPath.endDate) }}</text>
						</view>
					</view>

					<view class="plan-time-grid">
						<view class="plan-time-card created">
							<view class="plan-time-orbit"></view>
							<view class="plan-time-icon">
								<up-icon name="calendar" size="16" color="#ffffff"></up-icon>
							</view>
							<view class="plan-time-copy">
								<text class="plan-time-kicker">学习起点</text>
								<text class="plan-time-title">首次构建</text>
								<text class="plan-time-date">{{ planTimeInfo.created.date }}</text>
								<text class="plan-time-detail">{{ planTimeInfo.created.detail }}</text>
							</view>
						</view>
						<view class="plan-time-card updated">
							<view class="plan-time-orbit"></view>
							<view class="plan-time-icon">
								<up-icon name="reload" size="16" color="#ffffff"></up-icon>
								<view class="plan-time-live-dot"></view>
							</view>
							<view class="plan-time-copy">
								<text class="plan-time-kicker">保持进化</text>
								<text class="plan-time-title">最近更新</text>
								<text class="plan-time-date">{{ planTimeInfo.updated.date }}</text>
								<text class="plan-time-detail">{{ planTimeInfo.updated.detail }}</text>
							</view>
						</view>
					</view>

					<scroll-view class="timeline-scroll" scroll-x :show-scrollbar="false"
						:scroll-into-view="selectedAnchor" scroll-with-animation>
						<view class="timeline-track">
							<view class="star-map-signature">
								<text class="star-map-glyph">✦</text>
								<text>学习星图</text>
								<text class="star-map-en">STAR MAP</text>
							</view>
							<view class="day-unit" :class="day.segment" v-for="(day, index) in dayTimeline" :key="day.date"
								:id="`day-${day.date}`" @click="selectDay(day.date)">
							<view v-if="day.planningMarkers.length" class="timeline-planning-stack"
								:style="{ top: `${day.planningLabelTop}rpx` }">
								<view v-for="marker in day.planningMarkers" :key="`${marker.pathId}-${marker.sequence}`"
									class="timeline-planning-label" :class="{ latest: marker.isLatest }">
									<view class="planning-spark"></view>
									<text>{{ marker.label }}</text>
								</view>
							</view>
							<view v-if="index === 0" class="terminal-badge start-badge"
								:style="{ top: `${day.routeTop + 158}rpx` }">起点</view>
							<view v-if="index === dayTimeline.length - 1" class="terminal-badge finish-badge"
								:style="{ top: `${day.routeTop + 158}rpx` }">终点</view>

							<view v-if="day.phaseStart" class="phase-card-connector"
								:style="{
									top: '230rpx',
									height: `${Math.max(34, day.phaseEventTop - 218)}rpx`,
									background: `linear-gradient(180deg, ${day.phaseStart.color}, rgba(102, 121, 203, .16))`
								}"></view>
							<view v-if="day.phaseStart" class="phase-card" :class="day.state"
								:style="{ '--phase-color': day.phaseStart.color }">
								<view class="milestone-accent" :style="{ backgroundColor: day.phaseStart.color }"></view>
								<view class="milestone-head">
									<view class="milestone-type"><view class="milestone-dot"></view><text>阶段 {{ day.phaseStart.phaseNumber }}</text></view>
									<text>{{ formatPhaseShortRange(day.phaseStart) }}</text>
								</view>
								<text class="milestone-title">{{ day.phaseStart.title }}</text>
								<text class="milestone-target">{{ day.phaseStart.target }}</text>
							</view>

							<view v-if="day.phaseStart || day.phaseEnd" class="phase-event-stack"
								:class="{ combined: day.phaseStart && day.phaseEnd }"
								:style="{ top: `${day.phaseEventTop}rpx` }">
								<view v-if="day.phaseStart" class="phase-event start">
									<view class="phase-event-icon">↗</view>
									<text>阶段{{ day.phaseStart.phaseNumber }}开始</text>
								</view>
								<view v-if="day.phaseEnd" class="phase-event end"
									:class="{ achieved: day.state === 'completed' }">
									<view class="phase-event-icon">◆</view>
									<text>阶段{{ day.phaseEnd.phaseNumber }}结束</text>
								</view>
							</view>

							<view class="day-node" :class="[
								day.state,
								day.segment,
								{ selected: selectedDate === day.date, milestone: day.phaseStart || day.phaseEnd, today: day.isToday }
							]" :style="{ top: `${day.routeTop}rpx` }">
								<text v-if="day.isToday" class="today-node-text">今</text>
								<view v-else-if="day.state === 'completed'" class="node-check">✓</view>
								<view v-else-if="day.state === 'missed'" class="node-miss">×</view>
								<text v-else class="node-order">{{ index + 1 }}</text>
							</view>

							<view v-if="index < dayTimeline.length - 1" class="day-link"
								:class="[day.segment, { completed: day.state === 'completed' }]"
								:style="{
									top: `${day.routeTop + 27}rpx`,
									width: `${day.linkWidth}rpx`,
									transform: `rotate(${day.linkAngle}deg)`
								}">
								<view class="link-arrow"></view>
							</view>

							<view class="day-label"
								:class="{
									selected: selectedDate === day.date,
									active: day.state === 'active',
									missed: day.state === 'missed'
								}"
								:style="{ top: `${day.routeTop + 78}rpx` }">
								<text class="weekday">{{ day.weekday }}</text>
								<text class="date">{{ formatMonthDay(day.date) }}</text>
							</view>
							</view>
						</view>
					</scroll-view>
				</template>
			</template>

			<view v-else class="route-loading">
				<view class="loading-route-line"></view>
				<view class="loading-route-node node-one"></view>
				<view class="loading-route-node node-two"></view>
				<view class="loading-route-node node-three"></view>
				<text>正在绘制你的探索路线...</text>
			</view>
		</view>

		<view v-if="selectedPlan" class="plan-detail">
			<StudyDayDetails :detail="selectedPlan.dayDetail" />
			<view class="plan-heading">
				<view>
					<view class="plan-label-row">
						<text class="eyebrow">每日计划</text>
						<text class="plan-status-tag" :class="planStatusClass(selectedPlan)">
							{{ planStatusText(selectedPlan) }}
						</text>
					</view>
					<text class="plan-title">{{ selectedPlanDisplayTitle }}</text>
				</view>
				<view class="plan-date">{{ selectedPlan.date }}</view>
			</view>

			<view class="knowledge-row">
				<view class="knowledge-icon">
					<up-icon name="bookmark" size="18" color="#3568d4"></up-icon>
				</view>
				<view>
					<text class="meta-label">核心知识点</text>
					<text class="knowledge-text">{{ selectedPlan.knowledgePoint || '暂无' }}</text>
				</view>
			</view>

            <view class="phase-detail-button phase-detail-button--primary" hover-class="phase-detail-button--pressed"
                @click="openSelectedStudyDay" v-if="selectedPlan.dailyPlanId">
                <text>打开当天学习</text>
                <up-icon name="arrow-right" size="13" color="#ffffff"></up-icon>
            </view>
			<view class="plan-metrics">
				<view class="metric">
					<text class="metric-value">{{ selectedPlan.estimatedMinutes || 0 }}</text>
					<text class="metric-label">预计分钟</text>
				</view>
				<view class="metric">
						<text class="metric-value">{{ selectedPlan.actualMinutes > 0 ? selectedPlan.actualMinutes : '—' }}</text>
					<text class="metric-label">实际分钟</text>
				</view>
				<view class="metric">
					<text class="metric-value">{{ selectedPlan.completionRate || 0 }}%</text>
					<text class="metric-label">完成进度</text>
				</view>
			</view>

			<view class="progress-track">
				<view class="progress-fill" :style="{ width: `${selectedPlan.completionRate || 0}%` }"></view>
			</view>

			<view class="task-section">
				<text class="block-title">任务清单</text>
				<view class="task-item" v-for="(task, index) in selectedPlan.tasks" :key="index">
					<view class="task-index">{{ index + 1 }}</view>
					<view class="task-copy">
						<text class="task-title" :class="{ done: isSelectedTaskCompleted(index) }">{{ task.title }}</text>
						<text v-if="task.description" class="task-desc">{{ task.description }}</text>
					</view>
					<text v-if="task.estimatedMinutes" class="task-time">{{ task.estimatedMinutes }} 分钟</text>
					<view class="task-check" :class="selectedTaskOutcome(index)">
						<up-icon v-if="selectedTaskOutcome(index) === 'done'" name="checkmark" size="13" color="#21343a"></up-icon>
						<text v-else-if="selectedTaskOutcome(index) === 'missed'" class="task-miss">×</text>
					</view>
				</view>
				<text v-if="!selectedPlan.tasks.length" class="empty-tasks">暂无任务明细</text>
			</view>

			<view v-if="selectedPlan.expectedOutcome" class="outcome-box">
				<text class="meta-label">完成后你将能够</text>
				<text class="outcome-text">{{ selectedPlan.expectedOutcome }}</text>
			</view>

			<view class="feedback-summary">
				<view class="summary-head">
					<text class="block-title">学习记录</text>
				</view>
				<view v-if="selectedPlan.quality || selectedPlan.difficulty" class="summary-tags">
					<text v-if="selectedPlan.quality" class="summary-tag">{{ qualityText(selectedPlan.quality) }}</text>
					<text v-if="selectedPlan.difficulty" class="summary-tag">{{ difficultyText(selectedPlan.difficulty) }}</text>
				</view>
				<text class="feedback-text">{{ selectedPlan.feedback || '还没有提交学习感受，完成后可在首页记录。' }}</text>
			</view>
		</view>

		<view v-else-if="selectedDate && hasLearningPath && !pathLoading" class="missing-plan-state">
			<view class="missing-plan-icon">
				<up-icon name="calendar" size="24" color="#4f7df3"></up-icon>
			</view>
			<text class="missing-plan-title">这一天还没有每日计划</text>
			<text class="missing-plan-date">{{ formatFullDate(selectedDate) }}</text>
			<text class="missing-plan-desc">{{ missingPlanHint }}</text>
			<view class="generate-button missing-plan-button" @click="handleBuildMissingDailyPlan">
				{{ missingPlanActionText }}
			</view>
		</view>
	</view>
</template>

<script setup>
	import StudyDayDetails from '@/components/StudyDayDetails.vue';
	import LearningPathTimeline from '@/components/LearningPathTimeline.vue';
	import StudyBundlePreview from '@/components/StudyBundlePreview.vue';
	import StudyVideoRecommendation from '@/components/StudyVideoRecommendation.vue';
import { showAppModal } from '@/utils/appModal.js';
import { putChatHandoff } from '@/utils/chatHandoff.js';
	import TimeBackground from '@/components/TimeBackground.vue';
	import {
		computed,
		reactive,
		ref
	} from 'vue';
	import {
		onLoad,
		onShow
	} from '@dcloudio/uni-app';
	import {
		getCurrentLearningPathApi,
		getStudyResourceBundlesApi,
		getStudyResourceBundleApi
	} from '@/api/path.js';
	import {
		getStageTaskDetailApi,
		deleteStageTaskApi
	} from '@/api/task.js';

    import ProfileContextDetails from '@/components/ProfileContextDetails.vue';
    import { openStudyDay } from '@/utils/studyDayNav.js';
	const task = reactive({});
	const profile = reactive({});
	const pathTaskId = ref('');
	const pathProfileId = ref('');
	const pathLoading = ref(false);
	const backendLearningPath = ref(null);
	const selectedDate = ref('');
	const showStageDetails = ref(false);
	const savedStudyResources = ref([]);
	const openedStudyBundleId = ref('');
	const openedStudyBundle = ref(null);
	const isDeleting = ref(false);
	const todayDate = formatDate(new Date());

	const fallbackPath = {
		overview: '学习路径生成后，将按日期展示每一天的计划。',
		startDate: '待定',
		endDate: '待定',
		lifecycleStartDate: '待定',
		lifecycleEndDate: '待定',
		initialCreatedAt: '',
		lastUpdatedAt: '',
		initialPathId: '',
		planningEvents: [],
		plannedDays: 0,
		milestones: [],
		dailyPlans: [],
		timelineSegment: null
	};

	const learningPath = computed(() => backendLearningPath.value || fallbackPath);
	const hasLearningPath = computed(() => Boolean(backendLearningPath.value?.pathId));
	const buildPathDates = (startDate, endDate) => {
		if (!startDate || !endDate || startDate === '待定' || endDate === '待定') return [];
		const start = new Date(`${startDate}T00:00:00`);
		const end = new Date(`${endDate}T00:00:00`);
		if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || start > end) return [];
		const dates = [];
		for (const cursor = new Date(start); cursor <= end && dates.length < 90; cursor.setDate(cursor.getDate() + 1)) {
			dates.push(formatDate(cursor));
		}
		return dates;
	};
	const parsePlanTimestamp = (value) => {
		if (!value) return null;
		if (Array.isArray(value) && value.length >= 3) {
			const [year, month, day, hour = 0, minute = 0, second = 0] = value.map(Number);
			const parsed = new Date(year, month - 1, day, hour, minute, second);
			return Number.isNaN(parsed.getTime()) ? null : parsed;
		}
		if (typeof value === 'object') {
			const year = Number(value.year);
			const month = Number(value.monthValue || value.month);
			const day = Number(value.dayOfMonth || value.day);
			if (year && month && day) {
				const parsed = new Date(
					year,
					month - 1,
					day,
					Number(value.hour || 0),
					Number(value.minute || 0),
					Number(value.second || 0)
				);
				return Number.isNaN(parsed.getTime()) ? null : parsed;
			}
		}
		const parsed = new Date(String(value).trim().replace(' ', 'T'));
		return Number.isNaN(parsed.getTime()) ? null : parsed;
	};
	const twoDigits = (value) => String(value).padStart(2, '0');
	const planTimeDateText = (date) => date
		? `${date.getFullYear()}.${twoDigits(date.getMonth() + 1)}.${twoDigits(date.getDate())}`
		: '时间待记录';
	const planTimeDetailText = (date, action) => {
		if (!date) return '等待时间信息同步';
		const time = `${twoDigits(date.getHours())}:${twoDigits(date.getMinutes())}`;
		const today = new Date();
		const todayStart = new Date(today.getFullYear(), today.getMonth(), today.getDate());
		const dateStart = new Date(date.getFullYear(), date.getMonth(), date.getDate());
		const dayDiff = Math.floor((todayStart.getTime() - dateStart.getTime()) / 86400000);
		if (dayDiff === 0) return `${time} · 今天${action}`;
		if (dayDiff === 1) return `${time} · 昨天${action}`;
		if (dayDiff > 1 && dayDiff < 30) return `${time} · ${dayDiff} 天前${action}`;
		return `${time} · ${action}`;
	};
	const planTimeInfo = computed(() => {
		const createdAt = parsePlanTimestamp(learningPath.value.initialCreatedAt);
		const updatedAt = parsePlanTimestamp(learningPath.value.lastUpdatedAt);
		return {
			created: {
				date: planTimeDateText(createdAt),
				detail: planTimeDetailText(createdAt, '建立画像')
			},
			updated: {
				date: planTimeDateText(updatedAt),
				detail: planTimeDetailText(updatedAt, '完成更新')
			}
		};
	});
	const planningMarkersByDate = computed(() => {
		const events = [...(learningPath.value.planningEvents || [])]
			.filter(event => event.date)
			.sort((left, right) => left.date.localeCompare(right.date) || left.sequence - right.sequence);
		const latestEventByDate = new Map();
		events.forEach(event => latestEventByDate.set(event.date, event));
		const markers = new Map();
		latestEventByDate.forEach((event, date) => {
			markers.set(date, [{
				...event,
				isLatest: true,
				label: `${formatMonthDay(date)}规划`
			}]);
		});
		return markers;
	});
	const phaseSegments = computed(() => {
		const lifecycleStart = learningPath.value.lifecycleStartDate || learningPath.value.startDate;
		const lifecycleEnd = learningPath.value.lifecycleEndDate || learningPath.value.endDate;
		if (!lifecycleStart || !lifecycleEnd || lifecycleStart === '待定' || lifecycleEnd === '待定') return [];
		const colors = ['#6577dc', '#39a792', '#ee9d45', '#8a68d8', '#e06676', '#3a8bc2'];
		const events = [...(learningPath.value.planningEvents || [])]
			.filter(event => event.date >= lifecycleStart && event.date <= lifecycleEnd)
			.sort((left, right) => left.date.localeCompare(right.date) || left.sequence - right.sequence);
		const versions = [
			{ pathId: learningPath.value.initialPathId || '', startDate: lifecycleStart },
			...events.map(event => ({ pathId: event.pathId, startDate: event.date }))
		].map((version, index, source) => ({
			...version,
			endDate: source[index + 1] ? shiftDate(source[index + 1].startDate, -1) : lifecycleEnd
		})).filter(version => version.startDate <= version.endDate);
		const milestones = [...(learningPath.value.milestones || [])]
			.filter(item => item.planDate && String(item.type || '').toLowerCase() !== 'start')
			.sort((left, right) => left.planDate.localeCompare(right.planDate) || left.sortOrder - right.sortOrder);
		const phases = [];
		versions.forEach(version => {
			const versionMilestones = milestones.filter(item =>
				item.planDate >= version.startDate
				&& item.planDate <= version.endDate
				&& (!item.originPathId || !version.pathId || item.originPathId === version.pathId)
			);
			let cursor = version.startDate;
			versionMilestones.forEach(endpoint => {
				if (endpoint.planDate < cursor) return;
				phases.push({
					phaseNumber: phases.length + 1,
					startDate: cursor,
					endDate: endpoint.planDate,
					title: endpoint.title || `阶段${phases.length + 1}`,
					target: endpoint.target || '完成本阶段学习安排',
					color: endpoint.color || colors[phases.length % colors.length],
					originPathId: version.pathId
				});
				cursor = shiftDate(endpoint.planDate, 1);
			});
			if (cursor <= version.endDate) {
				const reference = versionMilestones[versionMilestones.length - 1]
					|| milestones.find(item => item.planDate >= cursor && (!item.originPathId || item.originPathId === version.pathId));
				phases.push({
					phaseNumber: phases.length + 1,
					startDate: cursor,
					endDate: version.endDate,
					title: reference?.title || '持续学习与巩固',
					target: reference?.target || '按每日计划稳步推进，完成阶段目标',
					color: reference?.color || colors[phases.length % colors.length],
					originPathId: version.pathId
				});
			}
		});
		return phases;
	});
	const resolvePathVersion = (date = '') => {
		return (learningPath.value.planningEvents || []).filter(event => event.date <= date).length;
	};
	const dayTimeline = computed(() => {
		const routeTops = [404, 368, 398, 358, 390, 370];
		const daySpacing = 260;
		const savedPlans = learningPath.value.dailyPlans || [];
		const planByDate = new Map(savedPlans.map(plan => [plan.date, plan]));
		const pathDates = buildPathDates(
			learningPath.value.lifecycleStartDate || learningPath.value.startDate,
			learningPath.value.lifecycleEndDate || learningPath.value.endDate
		);
		const timelinePlans = pathDates.map(date => planByDate.get(date) || {
			date,
			status: date < todayDate ? 'done' : date === todayDate ? 'doing' : 'todo'
		});
		return timelinePlans.map((plan, index) => {
			const phaseStart = phaseSegments.value.find(item => item.startDate === plan.date) || null;
			const phaseEnd = phaseSegments.value.find(item => item.endDate === plan.date) || null;
			const routeTop = routeTops[index % routeTops.length];
			const nextRouteTop = routeTops[(index + 1) % routeTops.length];
			const routeRise = nextRouteTop - routeTop;
			const completionRate = Math.min(100, Math.max(0, Number(plan.completionRate) || 0));
			const journeyVersion = resolvePathVersion(plan.date);
			const planningMarkers = planningMarkersByDate.value.get(plan.date) || [];
			const state = completionRate >= 100
				? 'completed'
				: plan.date < todayDate
					? 'missed'
					: plan.date === todayDate
						? 'active'
						: 'upcoming';
			const result = {
				date: plan.date,
				weekday: weekdayText(plan.date),
				isToday: plan.date === todayDate,
				plan,
				phaseStart,
				phaseEnd,
				segment: journeyVersion > 0 ? 'replanned' : 'standard',
				journeyVersion,
				planningMarkers,
				planningLabelTop: routeTop + 202,
				phaseEventTop: routeTop - (phaseStart && phaseEnd ? 92 : 62),
				state,
				routeTop,
				linkAngle: Math.round(Math.atan2(routeRise, daySpacing) * 180 / Math.PI),
				linkWidth: Math.round(Math.sqrt(daySpacing ** 2 + routeRise ** 2))
			};
			return result;
		});
	});
	const reachedDays = computed(() => {
		return dayTimeline.value.filter(day => day.state === 'completed').length;
	});
	const journeyProgress = computed(() => {
		if (!dayTimeline.value.length) return 0;
		return Math.min(100, Math.round((reachedDays.value / dayTimeline.value.length) * 100));
	});
	const currentJourneyHint = computed(() => {
		const activeIndex = dayTimeline.value.findIndex(day => day.state === 'active');
		if (activeIndex >= 0) {
			const activeDay = dayTimeline.value[activeIndex];
			const phase = phaseSegments.value.find(item =>
				activeDay.date >= item.startDate && activeDay.date <= item.endDate
			);
			return phase ? `阶段${phase.phaseNumber}：${phase.title}` : `正在学习 ${formatMonthDay(activeDay.date)}`;
		}
		if (journeyProgress.value >= 100) return '旅程已完成';
		return '继续向前探索';
	});
    const resolvedProfileId = computed(() => (
        pathProfileId.value || learningPath.value?.profileId || task.profileId || profile.profileId || ''
    ));
    const hasExtraProfileFields = computed(() => Boolean(
        profile.learningHistory
        || profile.weakPoints?.length
        || profile.cognitiveStyle
        || profile.errorPreference?.length
        || profile.resourcePreference?.length
    ));
    const openSelectedStudyDay = () => {
        if (!selectedPlan.value?.dailyPlanId) return;
        openStudyDay({
            profileId: resolvedProfileId.value,
            dailyPlanId: selectedPlan.value.dailyPlanId,
            date: selectedPlan.value.date || selectedDate.value || ''
        });
    };
	const selectedPlan = computed(() => {
		return learningPath.value.dailyPlans?.find(item => item.date === selectedDate.value) || null;
	});
	const selectedPlanDisplayTitle = computed(() => {
		if (!selectedPlan.value) return '';
		const dayIndex = dayTimeline.value.findIndex(day => day.date === selectedPlan.value.date) + 1;
		if (dayIndex <= 0) return selectedPlan.value.title;
		const baseTitle = String(selectedPlan.value.title || '今日学习计划')
			.replace(/^第\s*\d+\s*天\s*[：:·\-—]?\s*/, '')
			.trim();
		return `第 ${dayIndex} 天：${baseTitle || '今日学习计划'}`;
	});
	const hasAnyDailyPlan = computed(() => Boolean((learningPath.value.dailyPlans || []).length));
	const missingPlanActionText = computed(() => hasAnyDailyPlan.value ? '去更新每日计划' : '去构建每日计划');
	const missingPlanHint = computed(() => hasAnyDailyPlan.value
		? '当前日期暂时没有具体任务安排。更新每日计划后，智能体会保留已有学习进度，并重新生成尚未开始的未来计划。'
		: '当前学习路径还没有具体任务安排。去星图构建每日计划后，就能按天推进学习。');
	const selectedCompletedTaskCount = computed(() => {
		const total = selectedPlan.value?.tasks.length || 0;
		if (!total) return 0;
		const rate = Math.min(100, Math.max(0, Number(selectedPlan.value?.completionRate) || 0));
		return Math.round((rate / 100) * total);
	});
	const selectedAnchor = computed(() => selectedDate.value ? `day-${selectedDate.value}` : '');

	const normalizeTasks = (tasks = []) => {
		if (!Array.isArray(tasks)) return [];
		return tasks.map((task, index) => {
			if (typeof task === 'string') {
				return {
					type: 'task',
					title: task,
					description: '',
					estimatedMinutes: 0
				};
			}
			return {
				type: task.type || 'task',
				title: task.title || `任务 ${index + 1}`,
				description: task.description || '',
				estimatedMinutes: Number(task.estimatedMinutes || 0)
			};
		});
	};
	const normalizeDateValue = (value) => {
		if (!value) return '';
		if (Array.isArray(value)) {
			if (value.length >= 3) {
				return `${value[0]}-${String(value[1]).padStart(2, '0')}-${String(value[2]).padStart(2, '0')}`;
			}
			return value.join('-');
		}
		if (typeof value === 'object') {
			const year = value.year;
			const month = value.monthValue || value.month;
			const day = value.dayOfMonth || value.day;
			if (year && month && day) {
				return `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
			}
		}
		const text = String(value);
		return text.includes('T') ? text.slice(0, 10) : text;
	};

	const normalizePlan = (plan = {}) => ({
		dailyPlanId: plan.dailyPlanId || plan.id,
		milestoneId: plan.milestoneId,
		date: normalizeDateValue(plan.date || plan.planDate || plan.plan_date),
		title: plan.title || '暂无计划',
		knowledgePoint: plan.knowledgePoint || '',
		tasks: normalizeTasks(plan.tasks),
		dayDetail: plan.dayDetail,
		estimatedMinutes: Number(plan.estimatedMinutes || 0),
		expectedOutcome: plan.expectedOutcome || '',
		status: plan.status || 'todo',
		completionRate: Number(plan.completionRate || 0),
		quality: plan.quality || '',
		difficulty: plan.difficulty || '',
		actualMinutes: Number(plan.actualMinutes || 0),
		feedback: plan.feedback || '',
		completedAt: plan.completedAt || null,
		adjustmentStatus: String(plan.adjustmentStatus || plan.adjustment_status || '').toLowerCase(),
		segmentType: String(plan.segmentType || plan.segment_type || '').toLowerCase(),
		originPathId: plan.originPathId || plan.origin_path_id || '',
		locked: plan.locked === true
	});
	const displayFocusLabels = ['概念框架', '关键机制', '方法辨析', '专项训练', '综合应用', '错因复盘', '迁移实践', '阶段总结'];
	const normalizedContent = (value) => String(value || '').toLowerCase().replace(/\s+/g, '');
	const displayFocusLabel = (dayIndex) => {
		const offset = Math.max(1, dayIndex) - 1;
		const label = displayFocusLabels[offset % displayFocusLabels.length];
		const round = Math.floor(offset / displayFocusLabels.length) + 1;
		return round === 1 ? label : `${label}·第${round}轮`;
	};
	const ensureDistinctDisplayPlans = (plans = [], lifecycleStartDate = '') => {
		const start = new Date(`${lifecycleStartDate}T00:00:00`);
		const seenTitles = new Set();
		const seenKnowledge = new Set();
		const seenTasks = new Set();
		return [...plans].sort((a, b) => a.date.localeCompare(b.date)).map((plan, index) => {
			const date = new Date(`${plan.date}T00:00:00`);
			const dayIndex = Number.isNaN(start.getTime()) || Number.isNaN(date.getTime())
				? index + 1
				: Math.max(1, Math.round((date.getTime() - start.getTime()) / 86400000) + 1);
			const focus = displayFocusLabel(dayIndex);
			let titleBody = String(plan.title || '今日学习计划')
				.replace(/^第\s*\d+\s*天\s*[：:·\-—]?\s*/, '')
				.trim() || '今日学习计划';
			if (seenTitles.has(normalizedContent(titleBody))) titleBody = `${titleBody} · ${focus}`;
			seenTitles.add(normalizedContent(titleBody));

			let knowledgePoint = String(plan.knowledgePoint || '暂无').trim() || '暂无';
			if (seenKnowledge.has(normalizedContent(knowledgePoint))) knowledgePoint = `${knowledgePoint} · ${focus}`;
			seenKnowledge.add(normalizedContent(knowledgePoint));

			let tasks = (plan.tasks || []).map(task => ({ ...task }));
			let taskSignature = tasks.map(task => `${normalizedContent(task.title)}|${normalizedContent(task.description)}`).sort().join('||');
			if (taskSignature && seenTasks.has(taskSignature)) {
				tasks = tasks.map(task => ({
					...task,
					title: `${focus}：${task.title}`,
					description: `${task.description || ''}${task.description ? '；' : ''}本日重点聚焦“${focus}”并形成独立学习记录`
				}));
				taskSignature = tasks.map(task => `${normalizedContent(task.title)}|${normalizedContent(task.description)}`).sort().join('||');
			}
			if (taskSignature) seenTasks.add(taskSignature);

			return {
				...plan,
				title: `第 ${dayIndex} 天：${titleBody}`,
				knowledgePoint,
				tasks
			};
		});
	};

	const readPathTimeline = (data = {}) => {
		const direct = data.displayTimeline || data.display_timeline
			|| data.timelineSegment || data.timeline_segment;
		if (direct) return direct;
		const flat = Array.isArray(data.timelineSegments)
			? data.timelineSegments
			: Array.isArray(data.timeline_segments) ? data.timeline_segments : [];
		if (!flat.length) return null;
		return {
			cutoverDate: data.changeBoundaryDate || data.change_boundary_date,
			retained: flat.find(item => String(item?.segmentType || item?.segment_type).toLowerCase() === 'retained') || {},
			replanned: flat.find(item => String(item?.segmentType || item?.segment_type).toLowerCase() === 'replanned') || {}
		};
	};

	const normalizePath = (data = {}) => {
		const rawTimeline = readPathTimeline(data);
		const retained = rawTimeline?.retained || rawTimeline?.preserved || {};
		const replanned = rawTimeline?.replanned || rawTimeline?.newPlan || {};
		const retainedMilestones = Array.isArray(retained.milestones) ? retained.milestones : [];
		const replannedMilestones = Array.isArray(replanned.milestones) ? replanned.milestones : [];
		const timelineMilestones = [
			...retainedMilestones.map(item => ({ ...item, adjustmentStatus: 'retained' })),
			...replannedMilestones.map(item => ({ ...item, adjustmentStatus: 'replanned' }))
		];
		const milestoneSource = timelineMilestones.length ? timelineMilestones : (data.milestones || []);
		const milestones = milestoneSource.map((item, index) => ({
			milestoneId: item.milestoneId || item.id,
			type: item.type || 'milestone',
			title: item.title || '阶段节点',
			target: item.target || '',
			detail: item.detail,
			planDate: normalizeDateValue(item.planDate || item.plan_date || item.date),
			color: item.color || ['#20242c', '#4f7df3', '#42a77a', '#e59a45', '#7a67d8'][index % 5],
			sortOrder: item.sortOrder ?? index,
			status: item.status || 'todo',
			adjustmentStatus: String(item.adjustmentStatus || item.adjustment_status || '').toLowerCase(),
			originPathId: item.originPathId || item.origin_path_id || ''
		}));
		const retainedPlans = Array.isArray(retained.dailyPlans)
			? retained.dailyPlans
			: Array.isArray(retained.daily_plans) ? retained.daily_plans : [];
		const replannedPlans = Array.isArray(replanned.dailyPlans)
			? replanned.dailyPlans
			: Array.isArray(replanned.daily_plans) ? replanned.daily_plans : [];
		const timelinePlans = [
			...retainedPlans.map(item => ({ ...item, adjustmentStatus: 'retained' })),
			...replannedPlans.map(item => ({ ...item, adjustmentStatus: 'replanned' }))
		];
		const displayPlans = Array.isArray(data.displayDailyPlans)
			? data.displayDailyPlans
			: Array.isArray(data.display_daily_plans) ? data.display_daily_plans : [];
		const planSource = displayPlans.length
			? displayPlans
			: timelinePlans.length ? timelinePlans : (Array.isArray(data.dailyPlans) ? data.dailyPlans : data.daily_plans || []);
		let dailyPlans = Array.isArray(planSource) ? planSource.map(normalizePlan) : [];
		if (!dailyPlans.length && data.todayPlan?.dailyPlanId) {
			dailyPlans = [normalizePlan(data.todayPlan)];
		}
		const lifecycleStartDate = normalizeDateValue(
			data.lifecycleStartDate || data.lifecycle_start_date
			|| retained.startDate || retained.start_date
			|| data.startDate || data.start_date
		) || '待定';
		const lifecycleEndDate = normalizeDateValue(
			data.lifecycleEndDate || data.lifecycle_end_date
			|| replanned.endDate || replanned.end_date
			|| data.endDate || data.end_date
		) || '待定';
		dailyPlans = ensureDistinctDisplayPlans(dailyPlans, lifecycleStartDate);
		const timelineSegment = rawTimeline ? {
			cutoverDate: normalizeDateValue(
				rawTimeline.cutoverDate || rawTimeline.cutover_date
				|| data.changeBoundaryDate || data.change_boundary_date
			),
			retained: {
				...retained,
				startDate: normalizeDateValue(retained.startDate || retained.start_date),
				endDate: normalizeDateValue(retained.endDate || retained.end_date)
			},
			replanned: {
				...replanned,
				startDate: normalizeDateValue(replanned.startDate || replanned.start_date),
				endDate: normalizeDateValue(replanned.endDate || replanned.end_date)
			}
		} : null;
		const rawPlanningEvents = Array.isArray(data.planningEvents)
			? data.planningEvents
			: Array.isArray(data.planning_events) ? data.planning_events : [];
		const planningEvents = rawPlanningEvents
			.map((item, index) => ({
				sequence: Number(item.sequence ?? index + 1),
				date: normalizeDateValue(item.date || item.changeBoundaryDate || item.change_boundary_date),
				pathId: item.pathId || item.path_id || '',
				basePathId: item.basePathId || item.base_path_id || '',
				profileVersionId: item.profileVersionId || item.profile_version_id || '',
				createdAt: item.createdAt || item.created_at || '',
				isLatest: item.isLatest === true || item.is_latest === true
			}))
			.filter(item => item.date)
			.sort((left, right) => left.date.localeCompare(right.date) || left.sequence - right.sequence);
		return {
			pathId: data.pathId || data.id,
			initialPathId: data.initialPathId || data.initial_path_id || planningEvents[0]?.basePathId || data.pathId || data.id,
			profileId: data.profileId,
			status: data.status || 'active',
			overview: data.overview || fallbackPath.overview,
			startDate: normalizeDateValue(data.startDate || data.start_date) || lifecycleStartDate,
			endDate: normalizeDateValue(data.endDate || data.end_date) || lifecycleEndDate,
			lifecycleStartDate,
			lifecycleEndDate,
			initialCreatedAt: data.initialCreatedAt || data.initial_created_at || data.createdAt || data.createTime || '',
			lastUpdatedAt: data.lastUpdatedAt || data.last_updated_at || data.updatedAt || data.updateTime || '',
			planningEvents,
			changeBoundaryDate: timelineSegment?.cutoverDate || '',
			adaptiveUpdate: data.adaptiveUpdate === true || data.adaptive_update === true,
			plannedDays: Number(data.lifecyclePlannedDays || data.lifecycle_planned_days || dailyPlans.length || data.plannedDays),
			dailyPlanStatus: data.dailyPlanStatus || (dailyPlans.length ? 'generated' : 'pending'),
			milestones,
			phases: Array.isArray(data.phases) ? data.phases : [],
			dailyPlans: dailyPlans.sort((a, b) => a.date.localeCompare(b.date)),
			timelineSegment
		};
	};

	const chooseDefaultDate = () => {
		const plans = learningPath.value.dailyPlans || [];
		if (!plans.length) {
			selectedDate.value = '';
			return;
		}
		if (plans.some(item => item.date === todayDate)) {
			selectedDate.value = todayDate;
			return;
		}
		selectedDate.value = todayDate < plans[0].date ? plans[0].date : plans[plans.length - 1].date;
	};

	const selectDay = (date) => {
		selectedDate.value = date;
	};
	const isSelectedTaskCompleted = (index) => index < selectedCompletedTaskCount.value;
	const selectedTaskOutcome = (index) => {
		if (isSelectedTaskCompleted(index)) return 'done';
		if (selectedPlan.value?.date < todayDate) return 'missed';
		return 'pending';
	};

	const loadProfileDetail = async () => {
		if (!pathTaskId.value && !pathProfileId.value) return;
		try {
			const res = await getStageTaskDetailApi({
				taskId: pathTaskId.value,
				profileId: pathProfileId.value
			});
			const data = res.data || {};
			Object.assign(task, data);
			Object.assign(profile, data.profile || {});
			if (!pathProfileId.value && (data.profileId || data.profile?.profileId)) {
				pathProfileId.value = data.profileId || data.profile?.profileId;
			}
		} catch (error) {}
	};

	const loadLearningPath = async () => {
		pathLoading.value = true;
		try {
			const res = await getCurrentLearningPathApi({
				profileId: task.profileId || profile.profileId
			});
			backendLearningPath.value = normalizePath(res.data || {});
			chooseDefaultDate();
		} catch (error) {
			backendLearningPath.value = null;
		} finally {
			pathLoading.value = false;
		}
	};

	const loadStudyResources = async () => {
		const id = task.profileId || profile.profileId;
		if (!id) return;
		try {
			const { data } = await getStudyResourceBundlesApi(id);
			savedStudyResources.value = data || [];
		} catch {
			savedStudyResources.value = [];
		}
	};

	const openStudyBundle = async entry => {
		const closing = openedStudyBundleId.value === entry.bundleId;
		openedStudyBundleId.value = closing ? '' : entry.bundleId;
		openedStudyBundle.value = null;
		if (closing) return;
		try {
			const { data } = await getStudyResourceBundleApi(entry.bundleId);
			if (openedStudyBundleId.value === entry.bundleId) openedStudyBundle.value = data;
		} catch {
			await loadStudyResources();
		}
	};

	const handleGeneratePath = async () => {
		if (!putChatHandoff('task', {
			mode: task.pathId ? 'path_update' : 'path_build',
			taskId: task.taskId
		})) return;
		uni.switchTab({ url: '/pages/starchat/starchat' });
	};

	const handleBuildMissingDailyPlan = () => {
		const taskId = task.taskId || pathTaskId.value;
		if (!taskId) {
			uni.showToast({ title: '未找到对应阶段任务', icon: 'none' });
			return;
		}
		if (!putChatHandoff('task', {
			mode: hasAnyDailyPlan.value ? 'daily_plan_update' : 'daily_plan_build',
			taskId
		})) return;
		uni.switchTab({ url: '/pages/starchat/starchat' });
	};

	const goToProfileVersions = () => {
		const taskId = task.taskId || pathTaskId.value;
		if (!taskId) return;
		uni.navigateTo({
			url: `/pages/profile/profile-versions?taskId=${taskId}`
		});
	};

	const confirmDeleteTask = () => {
		const deleteTaskId = task.taskId || pathTaskId.value;
		if (isDeleting.value || !deleteTaskId) return;
		showAppModal({
			title: '删除阶段任务',
			content: '确定删除该阶段任务吗？对应的学习画像、学习路径和每日计划也会一并删除。',
			confirmText: '删除',
			confirmColor: '#d93025',
			success: async (res) => {
				if (!res.confirm) return;
				isDeleting.value = true;
				try {
					await deleteStageTaskApi(deleteTaskId);
					uni.showToast({ title: '已删除', icon: 'success' });
					setTimeout(() => {
						uni.navigateBack({
							fail: () => uni.switchTab({ url: '/pages/profile/profile' })
						});
					}, 350);
				} catch (error) {
					uni.showToast({
						title: error?.message || '删除失败',
						icon: 'none'
					});
				} finally {
					isDeleting.value = false;
				}
			}
		});
	};

	const formatPhaseShortRange = (phase) => `${formatShortDotDate(phase.startDate)}-${formatShortDotDate(phase.endDate)}`;
	const planStatusText = (plan) => {
		const completionRate = Math.min(100, Math.max(0, Number(plan?.completionRate) || 0));
		if (completionRate >= 100) return '已完成';
		if (plan?.date < todayDate) return completionRate > 0 ? '部分完成' : '未完成';
		if (plan?.date === todayDate) return '进行中';
		return '待开始';
	};
	const planStatusClass = (plan) => {
		const completionRate = Math.min(100, Math.max(0, Number(plan?.completionRate) || 0));
		if (completionRate >= 100) return 'completed';
		if (plan?.date < todayDate) return completionRate > 0 ? 'partial' : 'missed';
		if (plan?.date === todayDate) return 'active';
		return 'upcoming';
	};
	const qualityText = (quality) => ({
		great: '完成得不错',
		normal: '正常完成',
		rough: '勉强完成'
	}[quality] || quality);
	const difficultyText = (difficulty) => ({
		easy: '难度简单',
		normal: '难度适中',
		hard: '难度偏高'
	}[difficulty] || difficulty);
	const formatList = (items) => Array.isArray(items) && items.length ? items.join('、') : '待补充';

	function formatDate(date) {
		const year = date.getFullYear();
		const month = String(date.getMonth() + 1).padStart(2, '0');
		const day = String(date.getDate()).padStart(2, '0');
		return `${year}-${month}-${day}`;
	}

	const formatMonthDay = (date) => date ? date.slice(5).replace('-', '/') : '--';
	const formatShortDate = (date) => date ? date.slice(5) : '--';
	const formatDotDate = (date) => {
		if (!date) return '--';
		const [year, month, day] = date.split('-');
		return `${year}.${Number(month)}.${Number(day)}`;
	};
	const formatShortDotDate = (date) => {
		if (!date) return '--';
		const [, month, day] = date.split('-');
		return `${Number(month)}.${Number(day)}`;
	};
	const shiftDate = (date, days) => {
		const value = new Date(`${date}T00:00:00`);
		value.setDate(value.getDate() + days);
		return formatDate(value);
	};
	const weekdayText = (date) => {
		if (!date) return '';
		const weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];
		return weekdays[new Date(`${date}T00:00:00`).getDay()];
	};

	const goToLogin = () => uni.reLaunch({ url: '/pages/login/login' });
	const goBack = () => uni.navigateBack();

	onLoad((options) => {
		pathTaskId.value = options?.taskId || '';
		pathProfileId.value = options?.profileId || '';
	});

	onShow(() => {
		if (!uni.getStorageSync('token')) {
			goToLogin();
			return;
		}
		loadProfileDetail().then(() => Promise.all([loadLearningPath(), loadStudyResources()]));
	});
</script>

<style lang="scss" scoped>
	.page-container {
		position: relative;
		isolation: isolate;
		min-height: 100vh;
		background: transparent;
		padding: 0 28rpx 110rpx;
	}

	.custom-nav {
		position: relative;
		z-index: 20;
		display: flex;
		align-items: center;
		justify-content: space-between;
		height: 88rpx;
		box-sizing: content-box;
		padding-top: calc(var(--status-bar-height) + 8rpx);
		margin-bottom: 22rpx;
		background: transparent;
	}

	.nav-side { width: 68rpx; height: 68rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
	.nav-back { background: rgba(255,255,255,.54); border: 1rpx solid rgba(57,82,105,.07); box-shadow: 0 8rpx 22rpx rgba(36,55,73,.05); transition: transform .18s ease, background .18s ease; }
	.nav-back:active,
	.nav-back--pressed { transform: scale(.92); background: rgba(255,255,255,.7); }
	.nav-title { color: #1a1a1a; font-size: 32rpx; font-weight: 700; letter-spacing: 1rpx; }

	.hero-card,
	.profile-detail-card,
	.route-section,
	.plan-detail,
	.missing-plan-state {
		background: #fff;
		border: 2rpx solid rgba(26, 32, 44, 0.05);
		border-radius: 28rpx;
		box-shadow: 0 16rpx 48rpx rgba(36, 45, 66, 0.06);
	}

	.hero-card {
		position: relative;
		isolation: isolate;
		overflow: hidden;
		padding: 34rpx;
		border-color: rgba(89, 122, 194, 0.15);
		background:
			radial-gradient(circle at 12% 0%, rgba(101, 190, 224, 0.13), transparent 36%),
			radial-gradient(circle at 92% 92%, rgba(95, 111, 206, 0.11), transparent 38%),
			linear-gradient(145deg, #ffffff 0%, #f8fbff 52%, #f6f8ff 100%);
		box-shadow:
			0 20rpx 52rpx rgba(51, 72, 112, 0.09),
			inset 0 1rpx 0 rgba(255, 255, 255, 0.92);
	}

	.hero-atmosphere {
		position: absolute;
		z-index: 0;
		top: 0;
		right: 0;
		bottom: 0;
		left: 0;
		overflow: hidden;
		pointer-events: none;
	}

	.hero-orbit {
		position: absolute;
		border: 2rpx solid rgba(79, 111, 190, 0.12);
		border-radius: 50%;
		transform: rotate(-18deg);
	}

	.orbit-large {
		top: -120rpx;
		right: -88rpx;
		width: 310rpx;
		height: 310rpx;
	}

	.orbit-small {
		right: 30rpx;
		bottom: -124rpx;
		width: 238rpx;
		height: 238rpx;
		border-color: rgba(91, 166, 184, 0.11);
	}

	.orbit-node {
		position: absolute;
		left: 30rpx;
		bottom: 42rpx;
		width: 11rpx;
		height: 11rpx;
		border: 5rpx solid rgba(255, 255, 255, 0.86);
		border-radius: 50%;
		background: #6f8bd9;
		box-shadow: 0 0 20rpx rgba(79, 111, 190, 0.38);
	}

	.hero-spark {
		position: absolute;
		width: 9rpx;
		height: 9rpx;
		border-radius: 3rpx;
		background: rgba(88, 119, 194, 0.32);
		transform: rotate(45deg);
	}

	.spark-one {
		top: 54rpx;
		right: 186rpx;
	}

	.spark-two {
		right: 70rpx;
		bottom: 132rpx;
		width: 6rpx;
		height: 6rpx;
		background: rgba(68, 159, 153, 0.34);
	}

	.hero-top,
	.section-head,
	.plan-heading,
	.summary-head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 20rpx;
	}

	.hero-copy {
		position: relative;
		z-index: 1;
		min-width: 0;
		flex: 1;
	}

	.hero-eyebrow {
		display: flex;
		align-items: center;
		gap: 9rpx;
		margin-bottom: 14rpx;
		font-size: 20rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
		color: #62739a;
	}

	.hero-eyebrow-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 34rpx;
		height: 34rpx;
		border: 1rpx solid rgba(79, 111, 206, 0.15);
		border-radius: 12rpx;
		background: rgba(235, 241, 255, 0.92);
	}

	.course-name {
		display: block;
		font-size: 44rpx;
		font-weight: 700;
		line-height: 1.24;
		letter-spacing: -1rpx;
		color: #152039;
		margin-bottom: 12rpx;
	}

	.profile-id-row {
		display: flex;
		align-items: center;
		gap: 8rpx;
		min-width: 0;
	}

	.profile-id,
	.goal-label,
	.eyebrow,
	.meta-label {
		font-size: 22rpx;
		color: #8a93a3;
	}

	.profile-id {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-size: 20rpx;
		font-weight: 600;
		letter-spacing: 0.4rpx;
		color: #8794ab;
	}

	.status-pill,
	.path-state,
	.readonly-tag {
		padding: 8rpx 18rpx;
		border-radius: 999rpx;
		background: #1a1a1a;
		color: #fff;
		font-size: 22rpx;
		font-weight: 700;
		flex-shrink: 0;
	}

	.status-pill {
		display: flex;
		align-items: center;
		gap: 9rpx;
		padding: 10rpx 17rpx;
		border: 1rpx solid rgba(255, 255, 255, 0.22);
		background: linear-gradient(135deg, #22304f 0%, #405884 100%);
		box-shadow: 0 10rpx 22rpx rgba(39, 56, 91, 0.18);
	}

	.status-dot {
		width: 9rpx;
		height: 9rpx;
		border-radius: 50%;
		background: #75dec2;
		box-shadow: 0 0 0 5rpx rgba(117, 222, 194, 0.13);
	}

	.status-pill.muted,
	.path-state.empty {
		background: #eef1f5;
		color: #8a93a3;
		box-shadow: none;
	}

	.status-pill.muted .status-dot {
		background: #aab2bf;
		box-shadow: 0 0 0 5rpx rgba(170, 178, 191, 0.13);
	}

	.goal-panel {
		position: relative;
		z-index: 1;
		margin-top: 28rpx;
		padding: 22rpx 24rpx 24rpx;
		border: 1rpx solid rgba(91, 122, 185, 0.12);
		border-radius: 20rpx;
		background: rgba(255, 255, 255, 0.72);
		box-shadow: inset 0 1rpx 0 rgba(255, 255, 255, 0.96);
	}

	.goal-label-row {
		display: flex;
		align-items: center;
		gap: 10rpx;
		margin-bottom: 10rpx;
	}

	.goal-marker {
		width: 7rpx;
		height: 24rpx;
		border-radius: 999rpx;
		background: linear-gradient(180deg, #4f7df3, #55a9a1);
		box-shadow: 0 4rpx 12rpx rgba(79, 111, 206, 0.22);
	}

	.goal-label {
		display: block;
		font-size: 22rpx;
		font-weight: 700;
		color: #73819a;
	}

	.goal-text {
		display: block;
		font-size: 30rpx;
		line-height: 1.5;
		font-weight: 700;
		color: #202a3f;
	}

	.hero-meta {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: stretch;
		justify-content: space-between;
		gap: 14rpx;
		margin-top: 16rpx;
		font-size: 22rpx;
		font-weight: 700;
		color: #66738b;
	}

	.hero-meta-item {
		display: flex;
		align-items: center;
		gap: 10rpx;
		min-width: 0;
		padding: 13rpx 15rpx;
		border: 1rpx solid rgba(91, 122, 185, 0.1);
		border-radius: 16rpx;
		background: rgba(246, 249, 255, 0.86);
	}

	.hero-meta-item.plan-days {
		flex-shrink: 0;
	}

	.hero-meta-item.date-range {
		flex: 1;
		justify-content: flex-end;
		text-align: right;
	}

	.hero-meta-item text {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.hero-meta-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 37rpx;
		height: 37rpx;
		flex-shrink: 0;
		border-radius: 12rpx;
		background: #eaf0ff;
	}

	.overview-band {
		display: flex;
		flex-direction: column;
		gap: 18rpx;
		margin: 24rpx 0;
		padding: 28rpx 30rpx;
		background: linear-gradient(145deg, #ffffff 0%, #f5f8ff 60%, #f1faf7 100%);
		border: 1rpx solid rgba(82, 107, 199, .12);
		box-shadow: 0 10rpx 28rpx rgba(41, 61, 107, .06);
		border-radius: 28rpx;
	}

	.overview-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12rpx;
	}

	.overview-title-wrap {
		display: flex;
		align-items: center;
		gap: 14rpx;
	}

	.overview-icon {
		width: 52rpx;
		height: 52rpx;
		border-radius: 16rpx;
		background: linear-gradient(135deg, #5a72d4, #4aa39a);
		display: flex;
		align-items: center;
		justify-content: center;
		box-shadow: 0 6rpx 14rpx rgba(82, 107, 199, .22);
	}

	.overview-title {
		font-size: 30rpx;
		font-weight: 700;
		color: #22304a;
	}

	.overview-count {
		padding: 6rpx 16rpx;
		border-radius: 999rpx;
		background: rgba(82, 107, 199, .1);
		color: #405bb0;
		font-size: 22rpx;
		font-weight: 600;
	}

	.overview-body {
		padding: 18rpx 22rpx;
		border-radius: 18rpx;
		background: rgba(255, 255, 255, .86);
		border: 1rpx solid rgba(82, 107, 199, .09);
	}

	.overview-text {
		display: block;
		font-size: 27rpx;
		line-height: 1.65;
		font-weight: 500;
		color: #2f3e58;
	}

	.phase-detail-button {
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 8rpx;
		min-height: 44px;
		padding: 10rpx 24rpx;
		border-radius: 18rpx;
		background: #ffffff;
		border: 1rpx solid rgba(64, 91, 176, .2);
		box-shadow: 0 4rpx 14rpx rgba(64, 91, 176, .07);
		color: #405bb0;
		font-size: 25rpx;
		font-weight: 600;
		cursor: pointer;
	}

	.phase-detail-button--primary {
		margin: 14rpx 0 18rpx;
		background: linear-gradient(120deg, #536cd0, #469b96);
		border-color: transparent;
		color: #ffffff;
		box-shadow: 0 8rpx 20rpx rgba(73, 114, 186, .22);
	}

	.phase-detail-button--pressed {
		opacity: .85;
		transform: scale(.99);
	}

	.resource-withdrawn {
		font-size: 23rpx;
		color: #9aa6ba;
	}

	.route-section {
		position: relative;
		isolation: isolate;
		padding: 30rpx 0 18rpx;
		overflow: hidden;
		background:
			radial-gradient(circle at 8% 22%, rgba(121, 112, 224, .18) 0 94rpx, transparent 97rpx),
			radial-gradient(circle at 94% 12%, rgba(91, 184, 233, .17) 0 120rpx, transparent 123rpx),
			radial-gradient(circle at 82% 88%, rgba(117, 92, 210, .12) 0 136rpx, transparent 139rpx),
			linear-gradient(155deg, #f6f3ff 0%, #eef5ff 48%, #f0fbff 100%);
		border-color: rgba(99, 120, 204, .11);
		box-shadow: 0 22rpx 58rpx rgba(59, 78, 142, .11);
	}

	.section-head {
		padding: 0 30rpx 12rpx;
	}

	.section-title {
		display: block;
		font-size: 36rpx;
		font-weight: 700;
		color: #151922;
		margin-bottom: 6rpx;
	}

	.section-subtitle {
		font-size: 22rpx;
		color: #8a93a3;
	}

	.empty-path {
		padding: 60rpx 34rpx 30rpx;
		text-align: center;
	}

	.empty-title {
		display: block;
		font-size: 30rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.empty-desc,
	.empty-tasks {
		display: block;
		margin-top: 12rpx;
		font-size: 24rpx;
		color: #8a93a3;
	}

	.route-loading {
		position: relative;
		height: 260rpx;
		margin: 20rpx 30rpx 0;
		overflow: hidden;
		border-radius: 24rpx;
		background: #f7f9fd;
		color: #8a93a3;
		font-size: 22rpx;
		text-align: center;
		line-height: 390rpx;
	}

	.loading-route-line {
		position: absolute;
		top: 104rpx;
		left: 80rpx;
		right: 80rpx;
		height: 5rpx;
		border-radius: 999rpx;
		background: linear-gradient(90deg, #dfe4f1, #cbd4eb, #dfe4f1);
	}

	.loading-route-node {
		position: absolute;
		top: 86rpx;
		width: 38rpx;
		height: 38rpx;
		border: 6rpx solid #fff;
		border-radius: 50%;
		background: #cbd4eb;
		box-shadow: 0 6rpx 18rpx rgba(71, 86, 126, 0.14);
	}

	.loading-route-node.node-one {
		left: 64rpx;
	}

	.loading-route-node.node-two {
		left: 50%;
		transform: translateX(-50%);
	}

	.loading-route-node.node-three {
		right: 64rpx;
	}

	.generate-button {
		display: inline-flex;
		margin-top: 28rpx;
		padding: 18rpx 34rpx;
		background: #1a1a1a;
		border-radius: 999rpx;
		color: #fff;
		font-size: 26rpx;
		font-weight: 700;
	}

	.timeline-scroll {
		width: 100%;
		white-space: nowrap;
		background: transparent;
	}

	.journey-overview {
		margin: 20rpx 30rpx 4rpx;
		padding: 24rpx 26rpx 20rpx;
		border-radius: 24rpx;
		background: linear-gradient(135deg, #252b50 0%, #3f4e9e 62%, #697be0 100%);
		box-shadow: 0 16rpx 34rpx rgba(50, 63, 133, 0.2);
		color: #fff;
	}

	.journey-heading {
		display: flex;
		align-items: center;
		gap: 18rpx;
	}

	.compass-mark {
		position: relative;
		width: 62rpx;
		height: 62rpx;
		flex-shrink: 0;
		border: 2rpx solid rgba(255, 255, 255, 0.42);
		border-radius: 50%;
		background: rgba(255, 255, 255, 0.1);
		box-shadow: inset 0 0 0 8rpx rgba(255, 255, 255, 0.05);
	}

	.compass-mark::before,
	.compass-mark::after {
		content: '';
		position: absolute;
		background: rgba(255, 255, 255, 0.36);
	}

	.compass-mark::before {
		top: 8rpx;
		bottom: 8rpx;
		left: 29rpx;
		width: 2rpx;
	}

	.compass-mark::after {
		top: 29rpx;
		left: 8rpx;
		right: 8rpx;
		height: 2rpx;
	}

	.compass-needle {
		position: absolute;
		top: 13rpx;
		left: 26rpx;
		z-index: 2;
		width: 10rpx;
		height: 36rpx;
		border-radius: 100% 100% 60% 60%;
		background: linear-gradient(180deg, #ffc979 0 50%, #fff 50% 100%);
		transform: rotate(38deg);
	}

	.journey-copy {
		flex: 1;
		min-width: 0;
	}

	.journey-kicker,
	.journey-title {
		display: block;
	}

	.journey-kicker {
		margin-bottom: 4rpx;
		font-size: 20rpx;
		color: rgba(255, 255, 255, 0.66);
		letter-spacing: 2rpx;
	}

	.journey-title {
		font-size: 28rpx;
		font-weight: 700;
	}

	.journey-percent {
		font-size: 32rpx;
		font-weight: 700;
		color: #ffd28f;
	}

	.journey-progress {
		height: 10rpx;
		margin-top: 20rpx;
		overflow: hidden;
		border-radius: 999rpx;
		background: rgba(255, 255, 255, 0.16);
	}

	.journey-progress-fill {
		height: 100%;
		border-radius: inherit;
		background: linear-gradient(90deg, #ffbd73, #ffe1a8);
		box-shadow: 0 0 16rpx rgba(255, 205, 132, 0.6);
	}

	.journey-meta {
		display: flex;
		justify-content: space-between;
		margin-top: 12rpx;
		font-size: 20rpx;
		color: rgba(255, 255, 255, 0.7);
	}

	.plan-time-grid {
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		gap: 14rpx;
		margin: 18rpx 30rpx 12rpx;
	}

	.plan-time-card {
		position: relative;
		overflow: hidden;
		display: flex;
		align-items: flex-start;
		gap: 13rpx;
		min-width: 0;
		padding: 20rpx 18rpx 19rpx;
		border: 1rpx solid rgba(204, 150, 77, .14);
		border-radius: 20rpx;
		background: linear-gradient(145deg, rgba(255, 250, 240, .98), rgba(250, 244, 233, .96));
		box-shadow: 0 10rpx 26rpx rgba(139, 103, 52, .07), inset 0 1rpx 0 rgba(255, 255, 255, .94);
	}

	.plan-time-card.updated {
		border-color: rgba(73, 143, 163, .15);
		background: linear-gradient(145deg, rgba(239, 248, 251, .98), rgba(235, 246, 243, .97));
		box-shadow: 0 10rpx 28rpx rgba(52, 115, 137, .09), inset 0 1rpx 0 rgba(255, 255, 255, .94);
	}

	.plan-time-orbit {
		position: absolute;
		right: -40rpx;
		top: -48rpx;
		width: 130rpx;
		height: 130rpx;
		border: 18rpx solid rgba(225, 170, 91, .07);
		border-radius: 50%;
	}

	.plan-time-card.updated .plan-time-orbit {
		border-color: rgba(65, 155, 157, .075);
	}

	.plan-time-icon {
		position: relative;
		z-index: 1;
		width: 42rpx;
		height: 42rpx;
		flex: 0 0 42rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		border-radius: 16rpx;
		background: linear-gradient(135deg, #e4a653, #c98235);
		box-shadow: 0 7rpx 16rpx rgba(193, 125, 43, .22);
	}

	.plan-time-card.updated .plan-time-icon {
		background: linear-gradient(135deg, #5b88d5, #43aa9c);
		box-shadow: 0 7rpx 16rpx rgba(62, 125, 156, .22);
	}

	.plan-time-live-dot {
		position: absolute;
		right: -3rpx;
		top: -3rpx;
		width: 10rpx;
		height: 10rpx;
		border: 3rpx solid #eef9f7;
		border-radius: 50%;
		background: #54c786;
		box-shadow: 0 0 0 4rpx rgba(84, 199, 134, .12);
	}

	.plan-time-copy,
	.plan-time-kicker,
	.plan-time-title,
	.plan-time-date,
	.plan-time-detail {
		display: block;
	}

	.plan-time-copy {
		position: relative;
		z-index: 1;
		min-width: 0;
	}

	.plan-time-kicker {
		color: #a48664;
		font-size: 20rpx;
		font-weight: 700;
		letter-spacing: .5rpx;
	}

	.plan-time-card.updated .plan-time-kicker { color: #668d91; }

	.plan-time-title {
		margin-top: 2rpx;
		color: #5d4a36;
		font-size: 22rpx;
		font-weight: 700;
		line-height: 1.3;
	}

	.plan-time-card.updated .plan-time-title { color: #3f6268; }

	.plan-time-date {
		margin-top: 8rpx;
		color: #2f3948;
		font-size: 24rpx;
		font-weight: 700;
		line-height: 1.2;
		letter-spacing: .4rpx;
	}

	.plan-time-detail {
		margin-top: 7rpx;
		overflow: hidden;
		color: #9b8d7e;
		font-size: 16rpx;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.plan-time-card.updated .plan-time-detail { color: #789498; }

	.timeline-track {
		position: relative;
		isolation: isolate;
		display: inline-flex;
		align-items: flex-start;
		height: 710rpx;
		padding: 18rpx 48rpx 8rpx;
		overflow: hidden;
		background:
			radial-gradient(circle at 12% 18%, rgba(167, 151, 239, .18) 0 74rpx, transparent 224rpx),
			radial-gradient(circle at 44% 76%, rgba(108, 211, 215, .15) 0 94rpx, transparent 270rpx),
			radial-gradient(circle at 76% 16%, rgba(126, 165, 237, .16) 0 82rpx, transparent 250rpx),
			radial-gradient(circle at 94% 72%, rgba(203, 160, 230, .14) 0 94rpx, transparent 270rpx),
			radial-gradient(circle, rgba(102, 118, 190, .24) 0 2rpx, transparent 3rpx) 0 0 / 92rpx 104rpx,
			radial-gradient(circle, rgba(67, 170, 194, .22) 0 2rpx, transparent 3rpx) 36rpx 27rpx / 157rpx 139rpx,
			radial-gradient(circle, rgba(156, 120, 205, .18) 0 3rpx, transparent 4rpx) 18rpx 8rpx / 241rpx 193rpx,
			linear-gradient(160deg, #fdfcff 0%, #f3f6ff 38%, #edfafa 72%, #faf7ff 100%);
		box-shadow:
			inset 0 2rpx 0 rgba(255, 255, 255, .82),
			inset 0 -2rpx 0 rgba(94, 151, 193, .08);
	}

	.timeline-track::before {
		content: '';
		position: absolute;
		z-index: 0;
		left: -80rpx;
		right: -80rpx;
		bottom: -150rpx;
		height: 460rpx;
		background:
			radial-gradient(ellipse at 18% 100%, rgba(112, 143, 244, .2) 0 24%, transparent 48%),
			radial-gradient(ellipse at 52% 104%, rgba(62, 211, 211, .13) 0 20%, transparent 46%),
			radial-gradient(ellipse at 88% 98%, rgba(179, 102, 229, .17) 0 22%, transparent 47%),
			linear-gradient(171deg, transparent 0 47%, rgba(107, 128, 204, .13) 47.3% 47.8%, transparent 48.1%),
			linear-gradient(188deg, transparent 0 60%, rgba(62, 170, 178, .1) 60.3% 60.7%, transparent 61%);
		pointer-events: none;
	}

	.timeline-track::after {
		content: '';
		position: absolute;
		z-index: 0;
		top: 96rpx;
		left: 3%;
		width: 176rpx;
		height: 176rpx;
		border: 2rpx solid rgba(103, 123, 199, .17);
		border-radius: 50%;
		box-shadow:
			720rpx 178rpx 0 34rpx rgba(111, 201, 236, .08),
			1390rpx -36rpx 0 54rpx rgba(171, 137, 243, .08),
			2100rpx 214rpx 0 38rpx rgba(103, 218, 214, .07);
		pointer-events: none;
	}

	.star-map-signature {
		position: absolute;
		z-index: 2;
		left: 54rpx;
		bottom: 26rpx;
		display: inline-flex;
		align-items: center;
		gap: 9rpx;
		padding: 8rpx 14rpx;
		border: 1rpx solid rgba(98, 116, 184, .12);
		border-radius: 999rpx;
		background: rgba(255, 255, 255, .48);
		box-shadow: 0 8rpx 22rpx rgba(68, 86, 150, .08);
		color: #6573a7;
		font-size: 16rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
		pointer-events: none;
	}

	.star-map-glyph {
		color: #796bd1;
		font-size: 22rpx;
		text-shadow: 0 0 12rpx rgba(121, 107, 209, .28);
	}

	.star-map-en {
		color: #8e9ac1;
		font-size: 13rpx;
		font-weight: 700;
		letter-spacing: 1.5rpx;
	}

	.day-unit {
		position: relative;
		z-index: 1;
		width: 260rpx;
		height: 680rpx;
		flex-shrink: 0;
	}

	.timeline-planning-stack {
		position: absolute;
		left: 63rpx;
		z-index: 8;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 7rpx;
		transform: translateX(-50%);
	}

	.timeline-planning-label {
		display: inline-flex;
		align-items: center;
		gap: 10rpx;
		padding: 9rpx 16rpx;
		border: 1rpx solid rgba(80, 101, 183, .13);
		border-radius: 999rpx;
		background: rgba(246, 248, 255, .96);
		box-shadow: 0 8rpx 22rpx rgba(58, 75, 143, .1);
		color: #62709f;
		font-size: 20rpx;
		font-weight: 700;
		white-space: nowrap;
	}

	.timeline-planning-label.latest {
		border-color: rgba(88, 103, 196, .2);
		background: linear-gradient(135deg, #6879da 0%, #4c77c3 48%, #43aaa1 100%);
		box-shadow: 0 10rpx 24rpx rgba(70, 93, 177, .2), 0 0 0 5rpx rgba(103, 124, 211, .07);
		color: #fff;
	}

	.planning-spark {
		width: 10rpx;
		height: 10rpx;
		border-radius: 50%;
		background: #7485d5;
		box-shadow: 0 0 0 5rpx rgba(116, 133, 213, .13);
	}

	.timeline-planning-label.latest .planning-spark {
		background: #fff;
		box-shadow: 0 0 0 5rpx rgba(255, 255, 255, .18);
	}

	.terminal-badge {
		position: absolute;
		z-index: 6;
		left: 6rpx;
		width: 114rpx;
		box-sizing: border-box;
		padding: 7rpx 0;
		border-radius: 999rpx;
		font-size: 20rpx;
		font-weight: 700;
		letter-spacing: 2rpx;
		text-align: center;
	}

	.start-badge {
		color: #4054b3;
		background: #eef1ff;
	}

	.finish-badge {
		color: #9b672f;
		background: #fff1dc;
	}

	.phase-card {
		position: absolute;
		top: 18rpx;
		left: -2rpx;
		width: 252rpx;
		height: 214rpx;
		box-sizing: border-box;
		padding: 18rpx 18rpx 16rpx;
		border-radius: 24rpx 24rpx 24rpx 9rpx;
		background:
			radial-gradient(circle at 94% 8%, rgba(105, 123, 205, .1), transparent 36%),
			linear-gradient(145deg, rgba(255, 255, 255, .99), rgba(247, 249, 255, .97));
		border: 2rpx solid rgba(87, 105, 184, 0.11);
		box-shadow: 0 16rpx 36rpx rgba(45, 55, 108, 0.12), inset 0 1rpx 0 rgba(255, 255, 255, .92);
		z-index: 5;
		white-space: normal;
		overflow: hidden;
	}

	.phase-card-connector {
		position: absolute;
		left: 60rpx;
		z-index: 3;
		width: 4rpx;
		min-height: 34rpx;
		border-radius: 999rpx;
		box-shadow: 0 0 12rpx rgba(94, 111, 194, .18);
		pointer-events: none;
	}

	.phase-card-connector::after {
		content: '';
		position: absolute;
		left: 50%;
		bottom: -6rpx;
		width: 11rpx;
		height: 11rpx;
		border: 4rpx solid rgba(255, 255, 255, .9);
		border-radius: 50%;
		background: #6679d8;
		box-shadow: 0 0 0 5rpx rgba(102, 121, 216, .12);
		transform: translateX(-50%);
	}

	.phase-card.completed {
		background: linear-gradient(145deg, #f7f9ff, #ffffff);
	}

	.phase-card.active {
		border-color: rgba(255, 177, 91, 0.55);
		box-shadow: 0 18rpx 42rpx rgba(218, 139, 54, 0.17);
	}

	.phase-card.upcoming {
		opacity: 0.82;
	}

	.phase-event-stack {
		position: absolute;
		left: 63rpx;
		z-index: 9;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 6rpx;
		transform: translateX(-50%);
		pointer-events: none;
	}

	.phase-event-stack::after {
		content: '';
		position: absolute;
		top: 100%;
		left: 50%;
		width: 3rpx;
		height: 22rpx;
		border-radius: 999rpx;
		background: linear-gradient(180deg, rgba(86, 105, 195, .68), rgba(86, 105, 195, .16));
		transform: translateX(-50%);
	}

	.phase-event-stack.combined {
		gap: 4rpx;
	}

	.phase-event {
		display: inline-flex;
		align-items: center;
		gap: 7rpx;
		padding: 7rpx 11rpx 7rpx 8rpx;
		border-radius: 999rpx;
		border: 1rpx solid rgba(80, 99, 186, .13);
		background: rgba(242, 245, 255, .97);
		color: #4054b3;
		font-size: 16rpx;
		font-weight: 700;
		white-space: nowrap;
		box-shadow: 0 7rpx 18rpx rgba(64, 84, 179, 0.11);
	}

	.phase-event.end {
		border-color: rgba(218, 150, 60, .14);
		background: rgba(255, 247, 232, .97);
		color: #9a6b2e;
		opacity: .72;
	}

	.phase-event.end.achieved {
		opacity: 1;
	}

	.phase-event-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 25rpx;
		height: 25rpx;
		border-radius: 50%;
		background: linear-gradient(135deg, #6578dc, #4758b8);
		color: #fff;
		font-size: 15rpx;
		line-height: 1;
	}

	.phase-event.end .phase-event-icon {
		background: linear-gradient(135deg, #f3b35e, #d98b32);
	}

	.milestone-accent {
		position: absolute;
		top: 0;
		left: 0;
		width: 100%;
		height: 7rpx;
		border-radius: 999rpx;
	}

	.milestone-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 10rpx;
		font-size: 20rpx;
		color: #8a93a3;
		font-weight: 700;
	}

	.milestone-type {
		flex: 1;
		display: inline-flex;
		align-items: center;
		gap: 8rpx;
		min-width: 0;
	}

	.milestone-dot {
		width: 10rpx;
		height: 10rpx;
		flex-shrink: 0;
		border-radius: 50%;
		background: var(--phase-color);
		box-shadow: 0 0 0 5rpx rgba(102, 121, 216, .12);
	}

	.daily-plan-pending {
		margin: 20rpx 30rpx 4rpx;
		padding: 34rpx 28rpx;
		border-radius: 20rpx;
		background: #f7f9fd;
		text-align: center;
	}

	.hero-actions {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: flex-end;
		flex-shrink: 0;
	}

	.hero-footer-actions {
		position: relative;
		z-index: 1;
		display: flex;
		justify-content: flex-end;
		margin-top: 14rpx;
		padding-top: 12rpx;
		border-top: 1rpx solid rgba(91, 122, 185, 0.09);
	}

	.delete-task-button {
		display: flex;
		align-items: center;
		gap: 7rpx;
		padding: 5rpx 2rpx 5rpx 12rpx;
		color: #bd5960;
		font-size: 20rpx;
		font-weight: 700;
		transition: transform 0.16s ease, opacity 0.16s ease;

		&:active {
			opacity: 0.72;
			transform: scale(0.96);
		}
	}

	.profile-detail-card {
		position: relative;
		isolation: isolate;
		overflow: hidden;
		margin-top: 24rpx;
		padding: 30rpx;
		border-color: rgba(91, 122, 185, 0.12);
		background:
			radial-gradient(circle at 96% 2%, rgba(104, 129, 204, 0.1), transparent 25%),
			radial-gradient(circle at 4% 98%, rgba(74, 167, 151, 0.07), transparent 24%),
			#ffffff;
		box-shadow: 0 20rpx 52rpx rgba(51, 72, 112, 0.08);
	}

	.profile-detail-card::before {
		content: '';
		position: absolute;
		z-index: 0;
		top: 0;
		left: 54rpx;
		right: 54rpx;
		height: 3rpx;
		border-radius: 0 0 999rpx 999rpx;
		background: linear-gradient(90deg, transparent, rgba(79, 111, 206, 0.55), rgba(74, 167, 151, 0.48), transparent);
	}

	.profile-detail-card + .route-section {
		margin-top: 24rpx;
	}

	.profile-card-head {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 18rpx;
	}

	.profile-title-wrap {
		display: flex;
		align-items: center;
		gap: 14rpx;
		min-width: 0;
	}

	.profile-title-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 54rpx;
		height: 54rpx;
		flex-shrink: 0;
		border-radius: 20rpx;
		background: linear-gradient(145deg, #3f5284, #617dcc);
		box-shadow: 0 10rpx 22rpx rgba(59, 79, 132, 0.2);
	}

	.profile-title-wrap .section-title {
		margin-bottom: 0;
		font-size: 32rpx;
		color: #172139;
	}

	.profile-history-link {
		display: flex;
		align-items: center;
		gap: 9rpx;
		padding: 8rpx 9rpx 8rpx 16rpx;
		border: 1rpx solid rgba(79, 111, 190, 0.12);
		border-radius: 999rpx;
		background: rgba(241, 245, 255, 0.9);
		font-size: 22rpx;
		font-weight: 700;
		color: #536583;
		transition: transform 0.16s ease, opacity 0.16s ease;

		&:active {
			opacity: 0.72;
			transform: scale(0.97);
		}
	}

	.history-arrow {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 35rpx;
		height: 35rpx;
		border-radius: 50%;
		background: #ffffff;
		box-shadow: 0 4rpx 12rpx rgba(68, 88, 132, 0.1);
	}

	.profile-field-grid {
		position: relative;
		z-index: 1;
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		gap: 14rpx;
		margin-top: 26rpx;
	}

	.profile-field {
		position: relative;
		overflow: hidden;
		min-width: 0;
		padding: 20rpx 20rpx 22rpx;
		border: 1rpx solid rgba(83, 109, 165, 0.1);
		border-radius: 20rpx;
		background: linear-gradient(145deg, #f8faff, #f4f7fd);
		box-shadow: inset 0 1rpx 0 rgba(255, 255, 255, 0.9);
	}

	.profile-field::after {
		content: '';
		position: absolute;
		right: -34rpx;
		bottom: -42rpx;
		width: 96rpx;
		height: 96rpx;
		border-radius: 50%;
		background: rgba(89, 121, 196, 0.045);
		pointer-events: none;
	}

	.profile-field.full {
		grid-column: 1 / -1;
	}

	.history-field {
		border-color: rgba(139, 102, 201, 0.11);
		background: linear-gradient(145deg, #fbf9ff, #f7f4fc);
	}

	.history-field::after {
		background: rgba(139, 102, 201, 0.05);
	}

	.weak-field {
		border-color: rgba(199, 134, 60, 0.12);
		background: linear-gradient(145deg, #fffcf8, #fbf7f0);
	}

	.weak-field::after {
		background: rgba(199, 134, 60, 0.05);
	}

	.cognitive-field {
		border-color: rgba(49, 133, 119, 0.11);
		background: linear-gradient(145deg, #f8fcfb, #f2f9f7);
	}

	.cognitive-field::after {
		background: rgba(49, 133, 119, 0.045);
	}

	.error-field {
		border-color: rgba(192, 93, 104, 0.1);
		background: linear-gradient(145deg, #fffafa, #fbf5f6);
	}

	.error-field::after {
		background: rgba(192, 93, 104, 0.045);
	}

	.resource-field {
		border-color: rgba(57, 118, 181, 0.1);
		background: linear-gradient(145deg, #f9fcff, #f3f8fc);
	}

	.time-field {
		border-color: rgba(79, 111, 206, 0.11);
		background:
			linear-gradient(90deg, transparent 98%, rgba(79, 111, 206, 0.035) 98%),
			linear-gradient(145deg, #fafbff, #f4f7fd);
	}

	.profile-field-heading {
		display: flex;
		align-items: center;
		gap: 10rpx;
		min-width: 0;
	}

	.profile-field-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 39rpx;
		height: 39rpx;
		flex-shrink: 0;
		border-radius: 12rpx;
		background: rgba(255, 255, 255, 0.82);
		box-shadow: 0 5rpx 14rpx rgba(68, 88, 132, 0.08);
	}

	.profile-field-label,
	.profile-field-value {
		display: block;
	}

	.profile-field-label {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-size: 20rpx;
		font-weight: 700;
		letter-spacing: 0.4rpx;
		color: #7a879e;
	}

	.profile-field-value {
		position: relative;
		z-index: 1;
		margin-top: 13rpx;
		font-size: 26rpx;
		line-height: 1.5;
		font-weight: 700;
		color: #26334a;
	}

	.profile-tags {
		position: relative;
		z-index: 1;
		display: flex;
		flex-wrap: wrap;
		gap: 11rpx;
		margin-top: 14rpx;
	}

	.profile-tag {
		padding: 8rpx 15rpx;
		border: 1rpx solid rgba(184, 116, 43, 0.11);
		border-radius: 999rpx;
		background: rgba(255, 255, 255, 0.82);
		color: #8a602f;
		font-size: 22rpx;
		font-weight: 700;
		box-shadow: 0 5rpx 14rpx rgba(129, 91, 47, 0.06);
	}

	.profile-tags .profile-field-value {
		margin-top: 0;
	}

	.milestone-title {
		display: block;
		margin-top: 10rpx;
		font-size: 26rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.milestone-target {
		display: -webkit-box;
		margin-top: 6rpx;
		font-size: 20rpx;
		line-height: 1.45;
		color: #8a93a3;
		-webkit-line-clamp: 3;
		-webkit-box-orient: vertical;
		overflow: hidden;
	}

	.day-node {
		position: absolute;
		left: 34rpx;
		width: 58rpx;
		height: 58rpx;
		border-radius: 50%;
		background: linear-gradient(145deg, #ffffff, #f1f4ff);
		border: 6rpx solid #adc9ff;
		box-shadow: 0 0 22rpx rgba(130, 186, 255, .38), 0 0 0 5rpx rgba(255, 255, 255, .13);
		z-index: 4;
		display: flex;
		align-items: center;
		justify-content: center;
		box-sizing: border-box;
		transition: transform 0.2s, box-shadow 0.2s;
	}

	.node-order {
		font-size: 20rpx;
		font-weight: 700;
		color: #6575b8;
	}

	.node-check {
		font-size: 26rpx;
		font-weight: 700;
		color: #fff;
	}

	.node-miss {
		font-size: 32rpx;
		line-height: 1;
		font-weight: 700;
		color: #d65454;
	}

	.day-node.completed {
		border-color: #6678d8;
		background: linear-gradient(145deg, #7184e8, #4558bb);
		box-shadow: 0 8rpx 24rpx rgba(69, 88, 187, 0.26);
	}

	.day-node.active {
		border-color: #ffb152;
		background: linear-gradient(145deg, #ff8b58, #ef4557);
		box-shadow: 0 0 0 10rpx rgba(255, 110, 77, .16), 0 14rpx 32rpx rgba(222, 67, 80, .28);
	}

	.day-node.missed {
		border-color: #f0b2b2;
		background: #fff6f6;
		box-shadow: 0 8rpx 22rpx rgba(194, 69, 69, 0.12);
	}

	.day-node.selected {
		transform: scale(1.14);
		border-color: #252b50;
	}

	.day-node.milestone {
		width: 66rpx;
		height: 66rpx;
		left: 30rpx;
	}

	.day-node.today {
		left: 25rpx;
		width: 76rpx;
		height: 76rpx;
		border: 7rpx solid #fff;
		background: linear-gradient(145deg, #ff8a52 0%, #f04457 100%);
		box-shadow:
			0 0 0 8rpx rgba(255, 104, 75, .2),
			0 0 0 18rpx rgba(255, 104, 75, .08),
			0 16rpx 34rpx rgba(215, 61, 78, .32);
		animation: todayPulse 2s ease-in-out infinite;
	}

	.today-node-text {
		color: #fff;
		font-size: 28rpx;
		font-weight: 700;
		text-shadow: 0 2rpx 7rpx rgba(150, 33, 47, .22);
	}

	.day-link {
		position: absolute;
		left: 62rpx;
		height: 6rpx;
		border-radius: 999rpx;
		background: repeating-linear-gradient(90deg, #879ee6 0 13rpx, transparent 13rpx 22rpx);
		box-shadow: 0 0 10rpx rgba(93, 119, 201, .18);
		transform-origin: left center;
		z-index: 1;
	}

	.day-link.completed {
		background: linear-gradient(90deg, #6376d5, #7d8ee5);
		box-shadow: 0 0 12rpx rgba(99, 118, 213, 0.18);
	}

	.link-arrow {
		position: absolute;
		right: -2rpx;
		top: -6rpx;
		width: 12rpx;
		height: 12rpx;
		border-top: 4rpx solid #879ee6;
		border-right: 4rpx solid #879ee6;
		transform: rotate(45deg);
	}

	.day-link.completed .link-arrow {
		border-color: #7183df;
	}

	.day-node.replanned.upcoming {
		border-color: #a9b7eb;
		background: linear-gradient(145deg, #ffffff, #f0f8f8);
		box-shadow: 0 8rpx 23rpx rgba(77, 105, 171, .12);
	}

	.day-link.replanned {
		background: repeating-linear-gradient(90deg, #77ddd7 0 13rpx, transparent 13rpx 22rpx);
		box-shadow: 0 0 11rpx rgba(85, 218, 213, .28);
	}

	.day-link.replanned.completed {
		background: linear-gradient(90deg, #6879d8, #59aaa9);
		box-shadow: 0 0 12rpx rgba(83, 110, 185, .18);
	}

	.day-link.replanned .link-arrow {
		border-color: #7be0d9;
	}

	.day-label {
		position: absolute;
		left: 6rpx;
		width: 114rpx;
		padding: 11rpx 0;
		border-radius: 20rpx;
		text-align: center;
		color: #8a93a3;
	}

	.day-label.selected {
		background: linear-gradient(135deg, #4557b9, #6579dc);
		color: #fff;
		box-shadow: 0 10rpx 26rpx rgba(62, 78, 161, .25);
	}

	.day-label.active:not(.selected) {
		color: #fff;
		background: linear-gradient(135deg, #ff7753, #f04b59);
		box-shadow: 0 10rpx 25rpx rgba(224, 67, 81, .22);
	}

	@keyframes todayPulse {
		0%, 100% { transform: scale(1); }
		50% { transform: scale(1.08); }
	}

	.day-label.missed:not(.selected) {
		color: #bd5e5e;
		background: #fff4f4;
	}

	.weekday,
	.date {
		display: block;
		font-size: 20rpx;
	}

	.date {
		margin-top: 4rpx;
		font-size: 22rpx;
		font-weight: 700;
	}

	.plan-detail {
		margin-top: 24rpx;
		padding: 32rpx;
	}

	.missing-plan-state {
		display: flex;
		flex-direction: column;
		align-items: center;
		margin-top: 24rpx;
		padding: 46rpx 38rpx 42rpx;
		text-align: center;
		background:
			radial-gradient(circle at 50% 0%, rgba(102, 126, 219, 0.11), transparent 48%),
			linear-gradient(180deg, #ffffff 0%, #f8faff 100%);
	}

	.missing-plan-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 78rpx;
		height: 78rpx;
		border-radius: 24rpx;
		background: #edf2ff;
		box-shadow: inset 0 0 0 1rpx rgba(79, 111, 206, 0.08);
	}

	.missing-plan-title {
		margin-top: 24rpx;
		font-size: 32rpx;
		font-weight: 700;
		color: #202938;
	}

	.missing-plan-date {
		margin-top: 8rpx;
		font-size: 22rpx;
		font-weight: 700;
		color: #667085;
	}

	.missing-plan-desc {
		max-width: 560rpx;
		margin-top: 18rpx;
		font-size: 24rpx;
		line-height: 1.7;
		color: #7c879a;
	}

	.missing-plan-button {
		margin-top: 28rpx;
		background: linear-gradient(135deg, #3e4f9b 0%, #6078da 100%);
		box-shadow: 0 12rpx 26rpx rgba(68, 86, 165, 0.2);
	}

	.plan-label-row {
		display: flex;
		align-items: center;
		gap: 12rpx;
	}

	.plan-label-row .eyebrow {
		margin-bottom: 0;
	}

	.plan-status-tag {
		padding: 6rpx 14rpx;
		border-radius: 999rpx;
		font-size: 20rpx;
		font-weight: 700;
		line-height: 1.2;
	}

	.plan-status-tag.completed {
		background: #e3f5eb;
		color: #32835f;
	}

	.plan-status-tag.active {
		background: #e9f0ff;
		color: #3568d4;
	}

	.plan-status-tag.partial {
		background: #fff3df;
		color: #a96d24;
	}

	.plan-status-tag.missed {
		background: #fff0f0;
		color: #c74f4f;
	}

	.plan-status-tag.upcoming {
		background: #f0f2f5;
		color: #7b8492;
	}

	.plan-title {
		display: block;
		margin-top: 12rpx;
		font-size: 36rpx;
		font-weight: 700;
		color: #171b24;
		line-height: 1.35;
	}

	.plan-date {
		padding: 10rpx 16rpx;
		border-radius: 999rpx;
		background: #f1f3f6;
		color: #667085;
		font-size: 22rpx;
		font-weight: 700;
		flex-shrink: 0;
	}

	.knowledge-row {
		display: flex;
		align-items: center;
		gap: 18rpx;
		margin-top: 28rpx;
		padding: 22rpx;
		background: #f5f8ff;
		border-radius: 20rpx;
	}

	.knowledge-icon {
		width: 64rpx;
		height: 64rpx;
		border-radius: 20rpx;
		background: #e6eeff;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.knowledge-text {
		display: block;
		margin-top: 6rpx;
		font-size: 26rpx;
		font-weight: 700;
		color: #2b3444;
	}

	.plan-metrics {
		display: grid;
		grid-template-columns: repeat(3, minmax(0, 1fr));
		gap: 12rpx;
		margin-top: 24rpx;
	}

	.metric {
		padding: 20rpx 10rpx;
		border-radius: 20rpx;
		background: #f7f8fa;
		text-align: center;
	}

	.metric-value {
		display: block;
		font-size: 28rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.metric-label {
		display: block;
		margin-top: 5rpx;
		font-size: 20rpx;
		color: #8a93a3;
	}

	.progress-track {
		height: 10rpx;
		margin-top: 18rpx;
		border-radius: 999rpx;
		background: #edf0f4;
		overflow: hidden;
	}

	.progress-fill {
		height: 100%;
		border-radius: 999rpx;
		background: linear-gradient(90deg, #4f7df3, #42a77a);
	}

	.task-section,
	.feedback-summary {
		margin-top: 30rpx;
	}

	.block-title {
		font-size: 28rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.task-item {
		display: flex;
		align-items: flex-start;
		gap: 16rpx;
		margin-top: 16rpx;
		padding: 20rpx;
		border: 2rpx solid #eef0f4;
		border-radius: 20rpx;
	}

	.task-index {
		width: 42rpx;
		height: 42rpx;
		border-radius: 16rpx;
		background: #1a1a1a;
		color: #fff;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 20rpx;
		font-weight: 700;
		flex-shrink: 0;
	}

	.task-copy {
		flex: 1;
		min-width: 0;
	}

	.task-title {
		display: block;
		font-size: 26rpx;
		font-weight: 700;
		color: #2a303b;
	}

	.task-title.done {
		color: #8a93a3;
		text-decoration: line-through;
	}

	.task-desc {
		display: block;
		margin-top: 6rpx;
		font-size: 22rpx;
		line-height: 1.45;
		color: #7c8594;
	}

	.task-time {
		font-size: 20rpx;
		color: #5e6b96;
		background: rgba(255, 255, 255, .58);
		border: 1rpx solid rgba(96, 116, 188, .11);
		box-shadow: 0 6rpx 16rpx rgba(73, 91, 154, .07), inset 0 1rpx 0 rgba(255, 255, 255, .82);
		flex-shrink: 0;
	}

	.task-check {
		width: 36rpx;
		height: 36rpx;
		border-radius: 50%;
		background: #edf2f7;
		border: 2rpx solid #c9d3e0;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		margin-top: 2rpx;
	}

	.task-check.done {
		background: #55c7cd;
		border-color: #55c7cd;
		box-shadow: 0 7rpx 16rpx rgba(63, 172, 181, 0.22);
	}

	.task-check.missed {
		background: #fff1f1;
		border-color: #e9a4a4;
	}

	.task-miss {
		color: #cf5353;
		font-size: 28rpx;
		font-weight: 700;
		line-height: 1;
	}

	.outcome-box {
		margin-top: 24rpx;
		padding: 22rpx;
		border-radius: 20rpx;
		background: #eef9f4;
	}

	.outcome-text {
		display: block;
		margin-top: 8rpx;
		font-size: 26rpx;
		line-height: 1.5;
		font-weight: 700;
		color: #285f48;
	}

	.readonly-tag {
		background: #f0f2f5;
		color: #8a93a3;
		padding: 5rpx 13rpx;
	}

	.summary-tags {
		display: flex;
		flex-wrap: wrap;
		gap: 12rpx;
		margin-top: 16rpx;
	}

	.summary-tag {
		padding: 9rpx 16rpx;
		border-radius: 999rpx;
		background: #f2f4f7;
		color: #5f6979;
		font-size: 22rpx;
		font-weight: 700;
	}

	.feedback-text {
		display: block;
		margin-top: 16rpx;
		font-size: 24rpx;
		line-height: 1.55;
		color: #737d8c;
	}

/* 电脑与平板：内容列居中 */
.custom-nav { @include a3-desktop-block($a3-reading-max); }
.hero-card, .overview-band, .plan-detail, .profile-detail-card, .route-section, .missing-plan-state { @include a3-desktop($a3-reading-max); }
</style>
