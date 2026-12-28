<template>
	<view class="page-container a3-state-page" :class="[timeTheme, { 'no-plan-page': isLoggedIn && !loading && !todayPlan && !planCards.length }]">
		<view class="time-scene" aria-hidden="true">
			<view class="scene-sun"></view>
			<view class="scene-moon"></view>
			<view class="scene-star star-1"></view>
			<view class="scene-star star-2"></view>
			<view class="scene-star star-3"></view>
			<view class="scene-star star-4"></view>
			<view class="scene-star star-5"></view>
			<view class="scene-cloud cloud-1"></view>
			<view class="scene-cloud cloud-2"></view>
			<view class="scene-horizon horizon-back"></view>
			<view class="scene-horizon horizon-front"></view>
			<view class="sport-track"></view>
			<image class="morning-runner" src="/static/time-background/runner.svg" mode="aspectFit"></image>
		</view>
		<view class="header">
			<view>
				<text class="greeting">{{ greetingText }}，{{ nickname }}</text>
				<text class="sub-greeting">今天也向目标靠近一点！</text>
			</view>
			<view class="date-block">
				<view class="date-binding" aria-hidden="true">
					<view class="date-binding-dot"></view>
					<view class="date-binding-dot"></view>
				</view>
				<text class="date-month">{{ currentMonth }}</text>
				<text class="date-day">{{ currentDay }}</text>
				<view class="date-status-dot" aria-hidden="true"></view>
			</view>
		</view>

		<view v-if="!isLoggedIn && !isMockMode" class="guest-card a3-full-page-state">
			<view class="guest-panel">
				<view class="guest-badge">
					<view class="guest-badge-dot"></view>
					<text>同步你的专属学习进度</text>
				</view>
				<view class="guest-icon-wrap">
					<view class="guest-icon-halo" aria-hidden="true"></view>
					<view class="guest-icon">
						<up-icon name="account" size="30" color="#ffffff"></up-icon>
					</view>
				</view>
				<text class="guest-title">登录后查看你的今日计划</text>
				<text class="guest-desc">学习路径、任务进度和每日记录会安全保存在你的账号中。</text>
				<view class="guest-actions">
					<view class="guest-primary" @click="goToLogin">
						<view class="guest-action-copy">
							<text class="guest-action-title">登录</text>
							<text class="guest-action-hint">继续你的学习旅程</text>
						</view>
						<view class="guest-action-arrow">
							<up-icon name="arrow-right" size="16" color="#ffffff"></up-icon>
						</view>
					</view>
					<view class="guest-secondary" @click="goToRegister">
						<view class="guest-action-copy">
							<text class="guest-action-title">注册账号</text>
							<text class="guest-action-hint">首次使用，创建学习档案</text>
						</view>
						<view class="guest-action-arrow secondary-arrow">
							<up-icon name="arrow-right" size="16" color="#4e67a7"></up-icon>
						</view>
					</view>
				</view>
			</view>
		</view>

		<view v-else-if="loading" class="state-card a3-full-page-state">
			<AppLoadingState title="正在准备今日计划" description="正在同步智能体为你安排的学习内容" />
		</view>

		<template v-else>
			<view v-if="todayError && !planCards.length && !todayPlan" class="state-card no-plan-card">
				<text class="state-title">今日学习项目读取失败</text>
				<text class="state-desc">{{ todayError }}</text>
				<view class="state-action" @click="retryLoadHome">
					<text>重试加载</text>
				</view>
			</view>
			<view v-else-if="homeLoadFailed && !planCards.length && !todayPlan" class="state-card no-plan-card">
				<text class="state-title">今日学习计划读取失败</text>
				<text class="state-desc">网络或服务暂时不可用，请稍后重试，当前不会清空你的历史进度。</text>
				<view class="state-action" @click="retryLoadHome">
					<text>重新加载</text>
				</view>
			</view>
			<view v-else-if="!planCards.length && !todayPlan" class="state-card no-plan-card">
				<view class="no-plan-visual" aria-hidden="true">
					<view class="visual-halo"></view>
					<view class="route-line"><view class="route-progress-bar"></view></view>
					<view class="route-node node-start"><view class="node-core"></view></view>
					<view class="route-node node-current">
						<view class="node-ripple"></view>
						<view class="node-core"></view>
					</view>
					<view class="route-node node-end"><view class="node-core"></view></view>
					<view class="empty-book">
						<view class="book-page book-page-left">
							<view class="book-line"></view><view class="book-line short"></view>
						</view>
						<view class="book-page book-page-right">
							<view class="book-line"></view><view class="book-line short"></view>
						</view>
					</view>
					<view class="visual-spark spark-one"></view>
					<view class="visual-spark spark-two"></view>
				</view>
				<view class="no-plan-status">
					<view class="status-dot"></view><text>等待新的学习安排</text>
				</view>
				<text class="state-title">今天暂时没有计划</text>
			<text class="state-desc">告诉星图你的学习目标和可用时间，它会依次生成学习画像、学习路径和每日计划。</text>
			<!-- 明确入口：直接进入星图学习 Agent，在对话中完成画像、路径和每日计划。 -->
			<view class="state-action" @click="goToStarChat">
				<text>去星图制定学习计划</text><up-icon name="arrow-right" size="15" color="#ffffff"></up-icon>
			</view>
		</view>

			<template v-else-if="planCards.length">
				<view class="today-summary-bar">
					<text class="today-summary-text">今日 {{ planCards.length }} 个项目 · {{ todayTotalLabel }}</text>
					<text class="today-summary-link" @click="goToLearn">学习中心 ›</text>
				</view>
				<scroll-view :class="planCards.length > 1 ? 'plan-scroll' : 'plan-single-wrap'"
					:scroll-x="planCards.length > 1" :show-scrollbar="false"
					:scroll-into-view="planScrollIntoView" :scroll-with-animation="true"
					@touchstart="onPlanTouchStart" @scroll="onPlanCardsScroll">
					<view class="plan-cards-track"
						:class="{ 'plan-cards-track--multi': planCards.length > 1 }">
					<view class="focus-card plan-card" :class="{ 'plan-card--single': planCards.length === 1 }"
						v-for="(card, cardIndex) in planCards" :key="card.cardKey || card.plan.dailyPlanId"
						:id="`plan-card-${cardIndex}`">
						<view class="focus-top">
							<view class="plan-identity">
								<view class="course-pill">
									<view class="course-dot"></view>
									<text>{{ card.courseName || '今日学习' }}</text>
								</view>
								<text v-if="cardPhaseLabel(card)" class="phase-pill">{{ cardPhaseLabel(card) }}</text>
								<text v-if="cardDateLabel(card)" class="date-pill">{{ cardDateLabel(card) }}</text>
							</view>
							<text v-if="planCards.length > 1" class="card-counter">{{ cardIndex + 1 }} / {{ planCards.length }}</text>
						</view>
						<view class="focus-copy">
							<text class="focus-title">{{ card.plan.title }}</text>
							<text v-if="cardSummaryText(card)" class="focus-knowledge">{{ cardSummaryText(card) }}</text>
						</view>
						<view class="progress-panel">
							<view class="progress-heading">
								<text class="progress-label">学习进度 · {{ cardProgressLabel(card) }}</text>
								<text class="progress-value">{{ cardProgressRate(card) }}%</text>
							</view>
							<view class="progress-track">
								<view class="progress-fill" :style="{ width: `${cardProgressRate(card)}%` }">
									<view class="progress-glint" aria-hidden="true"></view>
								</view>
							</view>
						</view>
						<view v-if="card._loadError" class="card-load-error">
							<text class="card-load-error-text">{{ card._loadError }}</text>
							<text class="today-summary-link" @click.stop="retrySingleCard(card)">重试 ›</text>
						</view>
						<view v-else-if="card.plan.tasks.length" class="plan-items-list">
							<view class="task-item" v-for="(task, index) in card.plan.tasks" :key="task.itemId || index"
								@click="onCardTaskTap(card, task, index)">
								<view class="task-check" :class="{ done: isCardTaskDone(card, index), skipped: task.status === 'SKIPPED' }" @click.stop="onCardTaskCheckTap(card, task, index)">
									<up-icon v-if="isCardTaskDone(card, index)" name="checkmark" size="13" color="#21343a"></up-icon>
									<text v-else-if="task.status === 'SKIPPED'" class="task-skip-mark">跳</text>
								</view>
								<view class="task-copy">
									<text class="task-title" :class="{ done: isCardTaskDone(card, index) }">{{ task.title }}</text>
									<text v-if="task.description" class="task-desc">{{ task.description }}</text>
								</view>
								<view class="task-actions">
									<text v-if="task.status === 'SKIPPED'" class="task-status-tag">已跳过</text>
									<text v-if="task.estimatedMinutes" class="task-time">{{ task.estimatedMinutes }} 分</text>
								</view>
							</view>
						</view>
						<view v-if="card.plan.assessmentStatus" class="card-assess-row">
							<text class="card-assess-label">综合测试：{{ assessmentStatusLabel(card.plan.assessmentStatus) }}</text>
							<text v-if="card.plan.estimatedMinutes || card.plan.actualMinutes > 0 || card.plan.actualSeconds > 0" class="card-assess-mins">
								{{ card.plan.estimatedMinutes ? `今日计划 ${card.plan.estimatedMinutes} 分钟` : '' }}{{ (card.plan.actualMinutes > 0 || card.plan.actualSeconds > 0) ? `${card.plan.estimatedMinutes ? ' · ' : ''}已学 ${card.plan.actualMinutes > 0 ? `${card.plan.actualMinutes} 分钟` : `不足 1 分钟（${card.plan.actualSeconds} 秒）`}` : '' }}
							</text>
						</view>
						<view class="plan-card-footer">
							<button class="plan-study-button plan-study-button--full" @click.stop="openCardStudyDay(card)">
								{{ cardProgressRate(card) ? '继续学习' : '开始学习' }}
							</button>
							<view class="plan-card-links">
								<text class="plan-inline-link" @click.stop="openCardPath(card)">学习路径 ›</text>
								<text class="plan-inline-sep">·</text>
								<text class="plan-inline-link" @click.stop="goToCardDailyRecord(card)">
									{{ card._source === 'v2' ? '今日总结' : (hasRecordFor(card.plan) ? '今日已记录' : '记录今天') }} ›
								</text>
							</view>
						</view>
					</view>
					</view>
				</scroll-view>
				<view v-if="planCards.length > 1" class="plan-pager" role="navigation" aria-label="切换今日学习计划">
					<button class="plan-pager-btn" :disabled="activePlanCardIndex <= 0"
						@click="switchPlanCard(activePlanCardIndex - 1)">上一份</button>
					<view class="plan-pager-dots">
						<view v-for="(card, idx) in planCards" :key="card.cardKey || card.plan.dailyPlanId || idx"
							class="plan-pager-dot" :class="{ active: activePlanCardIndex === idx }"
							@click="switchPlanCard(idx)"></view>
					</view>
					<button class="plan-pager-btn" :disabled="activePlanCardIndex >= planCards.length - 1"
						@click="switchPlanCard(activePlanCardIndex + 1)">下一份</button>
				</view>
			</template>

			<template v-else-if="todayPlan">
				<view class="focus-card">
					<view class="focus-top">
						<view class="focus-label-wrap">
							<view class="focus-label-icon" aria-hidden="true">
								<view class="focus-label-icon-core"></view>
							</view>
							<text class="focus-label">今日专注</text>
						</view>
						<view class="course-pill">
							<view class="course-dot"></view>
							<text>{{ todayData.courseName || '今日学习' }}</text>
						</view>
					</view>
					<view class="focus-copy">
						<text class="focus-title">{{ todayPlan.title }}</text>
						<text class="focus-knowledge">{{ todayPlan.knowledgePoint }}</text>
					</view>

					<view class="progress-panel">
						<view class="progress-heading">
							<text class="progress-label">学习进度</text>
							<text class="progress-value">{{ taskCompletionRate }}%</text>
						</view>
						<view class="progress-track">
							<view class="progress-fill" :style="{ width: `${taskCompletionRate}%` }">
								<view class="progress-glint" aria-hidden="true"></view>
							</view>
						</view>
					</view>

					<view class="route-inline" hover-class="route-inline-active" hover-stay-time="80"
						@click="goToPathDetail">
						<view class="route-symbol" aria-hidden="true">
							<view class="route-symbol-line"></view>
							<view class="route-symbol-dot route-symbol-dot-start"></view>
							<view class="route-symbol-dot route-symbol-dot-end"></view>
						</view>
						<view class="route-copy">
							<text class="route-title">{{ currentPhaseTitle }}</text>
							<text class="route-range">{{ currentPhaseRange }}</text>
						</view>
						<view class="route-action">
							<text class="route-progress-label">第 {{ pathElapsedDays }}/{{ pathTotalDays }} 天</text>
							<view class="route-arrow">
								<up-icon name="arrow-right" size="14" color="#5f7194"></up-icon>
							</view>
						</view>
					</view>
				</view>

				<view class="task-card">
					<view class="section-head">
						<view>
							<text class="section-title">今日任务</text>
							<text class="section-subtitle">共 {{ todayPlan.tasks.length }} 项安排，预计 {{ todayPlan.estimatedMinutes }} 分钟</text>
						</view>
						<view class="task-progress-chip">{{ taskCompletionRate }}%</view>
					</view>

					<StudyDayDetails v-if="nextStudyBlock" :detail="todayPlan.dayDetail"
						:task-index="nextStudyBlock.taskIndex" label="查看下一项行动" />
					<TodayStudyResources v-if="todayData.profileId" :key="todayData.profileId"
						:profile-id="todayData.profileId" :knowledge-point="todayPlan.knowledgePoint" @open-path="goToPathDetail" />
					<view class="task-item" v-for="(task, index) in todayPlan.tasks" :key="index"
						@click="toggleTask(index)">
						<view class="task-check" :class="{ done: isTaskCompleted(index) }">
							<up-icon v-if="isTaskCompleted(index)" name="checkmark" size="13" color="#21343a"></up-icon>
						</view>
						<view class="task-copy">
							<text class="task-title" :class="{ done: isTaskCompleted(index) }">{{ task.title }}</text>
							<text v-if="task.description" class="task-desc">{{ task.description }}</text>
						</view>
						<text v-if="task.estimatedMinutes" class="task-time">{{ task.estimatedMinutes }}m</text>
					</view>

					<view class="record-entry" @click="goToDailyRecord">
						<view class="record-icon" :class="{ completed: hasDailyRecord }">
							<up-icon :name="hasDailyRecord ? 'checkmark' : 'edit-pen'" size="18"
								:color="hasDailyRecord ? '#32835f' : '#3568d4'"></up-icon>
						</view>
						<view class="record-copy">
							<view class="record-title-row">
								<text class="record-title">记录今天</text>
								<text class="record-status" :class="{ completed: hasDailyRecord }">
									{{ hasDailyRecord ? '已记录' : '待记录' }}
								</text>
							</view>
							<text class="record-summary">{{ recordSummary }}</text>
						</view>
						<up-icon name="arrow-right" size="16" color="#58729d"></up-icon>
					</view>
				</view>
			</template>

			<view v-if="todayPlan" class="assessment-card">
					<view class="assessment-entry" :class="{ attached: assessmentResult }">
						<view class="assessment-icon">
							<up-icon name="file-text" size="18" color="#4f7df3"></up-icon>
						</view>
						<view class="assessment-copy">
							<text class="assessment-title">学习评估</text>
							<text class="assessment-subtitle">根据今日任务、笔记和错题生成学习反馈</text>
						</view>
						<view class="assessment-button"
							:class="{ disabled: assessmentLoading || savingTaskProgress }"
							@click.stop="generateAssessment">
							{{ assessmentLoading ? '评估中' : assessmentResult ? '重新评估' : '开始评估' }}
						</view>
					</view>

					<view v-if="assessmentResult" class="assessment-result attached">
						<view class="assessment-result-head">
							<view>
								<text class="assessment-result-label">今日评估</text>
								<text class="assessment-result-level">{{ assessmentLevel }}</text>
							</view>
							<view class="assessment-score">
								<text class="assessment-score-number">{{ assessmentScore }}</text>
								<text class="assessment-score-unit">分</text>
							</view>
						</view>
						<text v-if="assessmentComment" class="assessment-comment">{{ assessmentComment }}</text>
						<view v-if="assessmentStrengths.length" class="assessment-group">
							<view class="assessment-group-head" @click="assessmentStrengthsExpanded = !assessmentStrengthsExpanded">
								<text class="assessment-group-title">优势</text>
								<text class="assessment-toggle">{{ assessmentStrengthsExpanded ? '收起' : '展开' }}</text>
							</view>
							<text v-if="assessmentStrengthsExpanded" class="assessment-group-text">{{ assessmentStrengthsText }}</text>
						</view>
						<view v-if="assessmentProblems.length" class="assessment-group">
							<view class="assessment-group-head" @click="assessmentProblemsExpanded = !assessmentProblemsExpanded">
								<text class="assessment-group-title">问题</text>
								<text class="assessment-toggle">{{ assessmentProblemsExpanded ? '收起' : '展开' }}</text>
							</view>
							<text v-if="assessmentProblemsExpanded" class="assessment-group-text">{{ assessmentProblemsText }}</text>
						</view>
						<view v-if="assessmentSuggestions.length" class="assessment-group">
							<view class="assessment-group-head" @click="assessmentSuggestionsExpanded = !assessmentSuggestionsExpanded">
								<text class="assessment-group-title">建议</text>
								<text class="assessment-toggle">{{ assessmentSuggestionsExpanded ? '收起' : '展开' }}</text>
							</view>
							<text v-if="assessmentSuggestionsExpanded" class="assessment-group-text">{{ assessmentSuggestionsText }}</text>
						</view>
						<text v-if="assessmentEncouragement" class="assessment-encouragement">
							{{ assessmentEncouragement }}
						</text>
					</view>
				</view>

			<view class="tweet-card">
				<view class="tweet-head">
					<view class="tweet-copy">
						<text class="tweet-title">学习推文</text>
						<text class="tweet-subtitle">精选学习推文</text>
					</view>
					<view class="tweet-refresh" :class="{ disabled: tweetsLoading, spinning: tweetsLoading }" @click="refreshTweets">
						<up-icon name="reload" size="17" color="#4f7df3"></up-icon>
					</view>
				</view>
				<view v-if="visibleTweets.length" class="tweet-list">
					<view class="tweet-item" v-for="tweet in visibleTweets" :key="tweet.id" @click="showTweet(tweet)">
						<image class="tweet-cover" :src="tweet.coverUrl" mode="aspectFill"
							@error="handleTweetImageError(tweet)"></image>
						<text class="tweet-item-title">{{ tweet.title }}</text>
					</view>
				</view>
				<view v-else class="tweet-reminder">
					<text class="tweet-reminder-title">今日学习提醒</text>
					<text class="tweet-reminder-text">{{ tweetReminderText }}</text>
				</view>
			</view>
		</template>
		<AppCopyright />
	</view>
</template>

<script setup>
	import StudyDayDetails from '@/components/StudyDayDetails.vue';
	import TodayStudyResources from '@/components/TodayStudyResources.vue';
	import {
		computed,
		ref
	} from 'vue';
	import {
		onLoad,
		onShow
	} from '@dcloudio/uni-app';
	import { isDevMockMode } from '@/utils/dataSource.js';
	import { sumMinutes, formatMonthDay } from '@/utils/format.js';
	import { getToday, getDay, getV2Practice } from '@/api/v2/index.js';
    import { openDay, openPath, openUnit, openReport } from '@/utils/nav.js';
	import { OLS_DAY_META } from '@/api/v2/mock/lesson-ols.js';
	import { MOCK_ARTICLES } from '@/api/v2/mock/projects.js';
	import {
		generateLearningAssessmentApi,
		getTodayLearningPlanApi,
		submitDailyPlanFeedbackApi
	} from '@/api/path.js';
	import {
		getRecommendedArticlesApi
	} from '@/api/article.js';
	import {
		BASE_URL
	} from '@/api/request.js';
	import { getStageTasksApi } from '@/api/task.js';
import AppLoadingState from '@/components/AppLoadingState.vue';
	import AppCopyright from '@/components/AppCopyright.vue';
	import { putChatHandoff } from '@/utils/chatHandoff.js';
	import { openStudyDay as navigateToStudyDay } from '@/utils/studyDayNav.js';
	import {
		getUserProfileApi
	} from '@/api/user.js';

	const DEFAULT_TWEET_COVER = '/static/brand/tweet-cover-default.svg';

	const loading = ref(false);
	const isLoggedIn = ref(false);
	const isMockMode = ref(false);
	const homeRouteOpts = ref({});
	const homeLoadFailed = ref(false);
	const todayData = ref({});
    const activeTasks=ref([]);
    const planCards=ref([]),cardProgress=ref({});
    const activePlanCardIndex = ref(0);
    const planScrollIntoView = ref('');
    const switchPlanCard = (index) => {
        const count = planCards.value.length;
        if (!count) return;
        const clamped = Math.max(0, Math.min(count - 1, Number(index) || 0));
        activePlanCardIndex.value = clamped;
        planScrollIntoView.value = '';
        setTimeout(() => { planScrollIntoView.value = `plan-card-${clamped}`; }, 0);
    };
    const onPlanTouchStart = () => {
        if (planScrollIntoView.value) planScrollIntoView.value = '';
    };
    const onPlanCardsScroll = (event) => {
        const count = planCards.value.length;
        if (count <= 1) return;
        const detail = event?.detail || {};
        const scrollLeft = Number(detail.scrollLeft || 0);
        const scrollWidth = Number(detail.scrollWidth || 0);
        if (scrollWidth <= 0) return;
        const step = scrollWidth / count;
        if (step > 0) {
            const idx = Math.max(0, Math.min(count - 1, Math.round(scrollLeft / step)));
            activePlanCardIndex.value = idx;
        }
    };

	const todayError = ref('');
	const v2PlanCards = ref([]);
	const legacyPlanCards = ref([]);
	let lastHomeUserId = '';

	const mergePlanCards = () => {
		const seen = new Set();
		const merged = [];
		for (const card of [...v2PlanCards.value, ...legacyPlanCards.value]) {
			const stableKey = card.cardKey || `${card._source || 'legacy'}:${card.profileId || ''}:${card.plan?.dailyPlanId || ''}`;
			const planIdKey = card.plan?.dailyPlanId ? `plan:${card.plan.dailyPlanId}` : '';
			if (seen.has(stableKey) || (planIdKey && seen.has(planIdKey))) continue;
			seen.add(stableKey);
			if (planIdKey) seen.add(planIdKey);
			merged.push({ ...card, cardKey: stableKey });
		}
		planCards.value = merged;
		if (activePlanCardIndex.value >= merged.length) {
			activePlanCardIndex.value = Math.max(0, merged.length - 1);
		}
		applyPlanProgress();
		if (merged.length > 1 && activePlanCardIndex.value > 0) {
			const keepIdx = activePlanCardIndex.value;
			setTimeout(() => { planScrollIntoView.value = `plan-card-${keepIdx}`; }, 60);
		}
	};

	const buildV2CardFromProject = async (p) => {
		let day = null;
		let loadError = '';
		if (p.todayDayId) {
			try {
				day = await getDay({ projectId: p.projectId, dayId: p.todayDayId });
			} catch (err) {
				loadError = err?.message || '今日学习单元读取失败';
			}
		}
		const rawUnits = Array.isArray(day?.units) ? day.units : [];
		const learningUnits = rawUnits.filter(u => !u.kind || u.kind === 'unit');
		const tasks = learningUnits.map((u, idx) => ({
			itemId: u.unitId || String(idx),
			title: u.title || `学习单元 ${idx + 1}`,
			description: u.criterion || u.objective || '',
			estimatedMinutes: Number(u.minutes || 0),
			status: u.status || 'NOT_STARTED',
			kind: u.kind || 'unit'
		}));
		const completedIndexes = tasks
			.map((t, idx) => (t.status === 'COMPLETED' ? idx : -1))
			.filter(idx => idx >= 0);
		let resolvedAssessStatus = day?.assessment?.status || '';
		let assessGradingStatus = String(day?.assessment?.gradingStatus || '').toUpperCase();
		let assessCanRetry = day?.assessment?.canRetry;
		if (day?.assessment?.practiceId && (resolvedAssessStatus === 'IN_PROGRESS' || resolvedAssessStatus === 'REVIEW_PENDING' || !assessGradingStatus)) {
			try {
				const pDoc = await getV2Practice(day.assessment.practiceId);
				if (pDoc) {
					assessGradingStatus = String(pDoc.gradingStatus || '').toUpperCase();
					assessCanRetry = Boolean(pDoc.canRetry);
					if (pDoc.state === 'GRADED') resolvedAssessStatus = 'GRADED';
				}
			} catch (_) {}
		}
		if (assessGradingStatus === 'REVIEW_PENDING') {
			resolvedAssessStatus = assessCanRetry ? 'REVIEW_PENDING_RETRY' : 'REVIEW_PENDING_EXHAUSTED';
		}
		return {
			_source: 'v2',
			_loadError: loadError,
			cardKey: `v2:${p.projectId}:${p.todayDayId || 'none'}`,
			projectId: p.projectId,
			dayId: p.todayDayId || '',
			profileId: p.projectId,
			courseName: p.title || '学习项目',
			currentPhase: {
				title: day?.stageTitle || p.stageTitle || ''
			},
			plan: {
				dailyPlanId: p.todayDayId || p.projectId,
				date: day?.date || p.todayDate || currentDateKey(),
				dayIndex: day?.dayIndex ?? p.dayIndex ?? null,
				title: day?.title || p.todayTheme || p.title || '今日学习',
				expectedOutcome: day?.objective || p.goal || '',
				estimatedMinutes: Number(day?.minutes ?? day?.minutesPlanned ?? p.todayMinutesPlanned ?? 0),
				actualMinutes: Number(day?.minutesDone ?? p.todayMinutesDone ?? 0),
				actualSeconds: Number(day?.secondsDone ?? p.todaySecondsDone ?? 0),
				assessmentStatus: resolvedAssessStatus,
				completedTaskIndexes: completedIndexes,
				tasks
			}
		};
	};

	const syncProjects = async () => {
		const owner = String(uni.getStorageSync('userId') || '');
		todayError.value = '';
		if (!uni.getStorageSync('token')) {
			v2PlanCards.value = [];
			mergePlanCards();
			return;
		}
		try {
			const { projects } = await getToday();
			if (owner !== String(uni.getStorageSync('userId') || '')) return;
			const cards = await Promise.all((projects || []).map(buildV2CardFromProject));
			if (owner !== String(uni.getStorageSync('userId') || '')) return;
			v2PlanCards.value = cards;
			mergePlanCards();
		} catch (e) {
			if (owner === String(uni.getStorageSync('userId') || '')) {
				todayError.value = e?.message || '读取学习项目失败';
			}
		}
	};

	const retrySingleCard = async (card) => {
		if (!card?.projectId) return;
		const idx = v2PlanCards.value.findIndex(c => c.cardKey === card.cardKey);
		if (idx < 0) return;
		const refreshed = await buildV2CardFromProject({
			projectId: card.projectId,
			todayDayId: card.dayId,
			title: card.courseName,
			stageTitle: card.currentPhase?.title,
			todayMinutesPlanned: card.plan?.estimatedMinutes,
			todayMinutesDone: card.plan?.actualMinutes,
			todaySecondsDone: card.plan?.actualSeconds
		});
		v2PlanCards.value.splice(idx, 1, refreshed);
		mergePlanCards();
	};
    const nickname = ref('同学');
	const completedTaskIndexes = ref([]);
	const openCardStudyDay = (card, itemId = '') => {
		if (card?._source === 'v2' || card?.__mock) {
			lastLoadAt = 0;
			if (itemId) {
				openUnit({ projectId: card.projectId || card.profileId || '', dayId: card.dayId || card.plan?.dailyPlanId || '', unitId: itemId });
			} else {
				openDay({ projectId: card.projectId || card.profileId || '', dayId: card.dayId || card.plan?.dailyPlanId || '' });
			}
			return;
		}
		const pid = card?.profileId || '';
		const planId = card?.plan?.dailyPlanId || '';
		if (!planId && !pid) return;
		// 返回首页时绕过短间隔节流，立即同步最新学习进度。
		lastLoadAt = 0;
		navigateToStudyDay({ profileId: pid, dailyPlanId: planId, date: card?.plan?.date || '', itemId });
	};
	const onCardTaskTap = (card, task, index) => {
		if (card?._source === 'v2') {
			openCardStudyDay(card, task?.itemId || '');
			return;
		}
		openCardStudyDay(card, task?.itemId || String(index));
	};
	const onCardTaskCheckTap = (card, task, index) => {
		if (card?._source === 'v2') {
			openCardStudyDay(card, task?.itemId || '');
			return;
		}
		toggleCardTask(card, index);
	};
	const openCardPath = (card) => {
		if (card?._source === 'v2' || card?.__mock) {
			openPath({ projectId: card.projectId || card.profileId || '' });
			return;
		}
		if (card?.profileId) {
			uni.navigateTo({ url: `/pages/profile/profile-detail?profileId=${encodeURIComponent(card.profileId)}` });
			return;
		}
		goToPathDetail();
	};
	const goToLearn = () => uni.switchTab({ url: '/pages/learn/index' });
	const todayTotalLabel = computed(() => {
		const mins = planCards.value.map(c => Number(c?.plan?.estimatedMinutes || 0));
		return sumMinutes(mins).label;
	});
	const cardDateLabel = (card) => {
		const parts = [];
		if (card?.plan?.date) parts.push(formatMonthDay(card.plan.date));
		if (card?.plan?.dayIndex) parts.push(`第 ${card.plan.dayIndex} 天`);
		return parts.join(' · ');
	};
	const cardProgressLabel = (card) => {
		const total = card?.plan?.tasks?.length || 0;
		const done = planIndexesFor(card?.plan).length;
		return total ? `${done}/${total} 单元` : '0/0 单元';
	};
	const assessmentStatusLabel = (status) => ({
		GRADED: '已判分',
		SKIPPED: '未检测（已跳过）',
		REVIEW_PENDING: '待复核',
		REVIEW_PENDING_RETRY: '待复核（可重评）',
		REVIEW_PENDING_EXHAUSTED: '待复核（次数已用尽）',
		IN_PROGRESS: '作答中',
		PENDING: '待检测'
	}[status] || '待检测');
	const cardPhaseLabel = (card) => {
		const phase = card?.currentPhase;
		if (phase?.title) return phase.phaseNumber ? `阶段${toChineseNumber(phase.phaseNumber)}：${phase.title}` : phase.title;
		return card?.plan?.stageTitle || card?.plan?.phaseTitle || '';
	};
	const cardSummaryText = (card) => (
		card?.plan?.expectedOutcome || card?.plan?.summary || card?.plan?.knowledgePoint || ''
	);
	const nextItemIdFor = (card) => {
		const tasks = card?.plan?.tasks || [];
		if (!tasks.length) return '';
		const done = planIndexesFor(card?.plan);
		const nextIdx = tasks.findIndex((_, index) => !done.includes(index));
		const picked = nextIdx >= 0 ? tasks[nextIdx] : tasks[0];
		return picked?.itemId || '';
	};
	const nextStudyBlock = computed(() => todayPlan.value?.dayDetail?.blocks?.find(
		block => block.taskIndex >= 0 && !completedTaskIndexes.value.includes(block.taskIndex)
	));
	const savingTaskProgress = ref(false);
	const assessmentLoading = ref(false);
	const assessmentResult = ref(null);
	const assessmentPlanId = ref('');
	const assessmentStrengthsExpanded = ref(false);
	const assessmentProblemsExpanded = ref(false);
	const assessmentSuggestionsExpanded = ref(false);
	const visibleTweets = ref([]);
	const tweetsLoading = ref(false);
	const todayDate = new Date();
	const currentHour = ref(todayDate.getHours());
	const loadedOnce = ref(false);
	const nicknameReady = ref(false);
	let homeRequest = null;
	let lastLoadAt = 0;
	const HOME_REFRESH_GAP = 1000;

	const greetingText = computed(() => {
		const hour = currentHour.value;
		if (hour < 10) return '早上好';
		if (hour < 18) return '下午好';
		return '晚上好';
	});
	const timeTheme = computed(() => {
		const hour = currentHour.value;
		if (hour >= 5 && hour < 10) return 'time-morning';
		if (hour >= 10 && hour < 17) return 'time-noon';
		if (hour >= 17 && hour < 20) return 'time-evening';
		return 'time-night';
	});
	const currentMonth = ref(`${todayDate.getMonth() + 1}月`);
	const currentDay = ref(String(todayDate.getDate()).padStart(2, '0'));

	const normalizeTasks = (tasks = []) => {
		if (!Array.isArray(tasks)) return [];
		return tasks.map((task, index) => typeof task === 'string'
			? { title: task, description: '', estimatedMinutes: 0, itemId: '' }
			: {
				title: task.title || `任务 ${index + 1}`,
				description: task.description || '',
				estimatedMinutes: Number(task.estimatedMinutes || 0),
				itemId: String(task.itemId || task.learningItemId || task.id || '')
			});
	};

	const todayPlan = computed(() => {
		const plan = todayData.value?.todayPlan;
		if (!plan?.dailyPlanId) return null;
		return {
			...plan,
			tasks: normalizeTasks(plan.tasks),
			estimatedMinutes: Number(plan.estimatedMinutes || 0),
			completionRate: Number(plan.completionRate || 0),
			actualMinutes: Number(plan.actualMinutes || 0)
		};
	});

	const tweetReminderText = computed(() => {
		const knowledgePoint = todayPlan.value?.knowledgePoint || todayData.value?.courseName || '今天的知识点';
		return `围绕「${knowledgePoint}」先完成今日任务，再用 5 分钟整理一个关键概念和一个疑问。`;
	});

	const taskCompletionRate = computed(() => {
		const total = todayPlan.value?.tasks.length || 0;
		if (!total) return 0;
		return Math.round((completedTaskIndexes.value.length / total) * 100);
	});

	const hasDailyRecord = computed(() => {
		if (!todayPlan.value) return false;
		return Boolean(
			todayPlan.value.quality
			|| todayPlan.value.difficulty
			|| todayPlan.value.feedback
			|| todayPlan.value.actualMinutes > 0
		);
	});

	const recordSummary = computed(() => {
		if (!hasDailyRecord.value) {
			return '完成后记录投入时间与学习感受';
		}
		const qualityLabels = {
			great: '完成得不错',
			normal: '正常完成',
			rough: '有些勉强'
		};
		const difficultyLabels = {
			easy: '难度简单',
			normal: '难度适中',
			hard: '难度偏高'
		};
		const parts = [];
		if (todayPlan.value.actualMinutes > 0) {
			parts.push(`投入 ${todayPlan.value.actualMinutes} 分钟`);
		} else if (Number(todayPlan.value.actualSeconds) > 0) {
			parts.push(`投入不足 1 分钟（${todayPlan.value.actualSeconds} 秒）`);
		}
		if (qualityLabels[todayPlan.value.quality]) {
			parts.push(qualityLabels[todayPlan.value.quality]);
		}
		if (difficultyLabels[todayPlan.value.difficulty]) {
			parts.push(difficultyLabels[todayPlan.value.difficulty]);
		}
		return parts.join(' · ') || '已保存今天的学习感受';
	});

	const normalizeAssessmentList = (value) => {
		if (Array.isArray(value)) {
			return value.filter(Boolean).map(item => String(item));
		}
		return value ? [String(value)] : [];
	};

	const assessmentScore = computed(() => {
		const score = assessmentResult.value?.overallScore;
		return score === undefined || score === null || score === '' ? '--' : score;
	});
	const assessmentLevel = computed(() => assessmentResult.value?.level || '学习评估');
	const assessmentComment = computed(() => {
		if (assessmentResult.value?.teacherComment) {
			return assessmentResult.value.teacherComment;
		}
		const analysis = assessmentResult.value?.todayAnalysis;
		return typeof analysis === 'string' ? analysis : '';
	});
	const assessmentStrengths = computed(() => normalizeAssessmentList(assessmentResult.value?.strengths));
	const assessmentProblems = computed(() => normalizeAssessmentList(assessmentResult.value?.problems));
	const assessmentSuggestions = computed(() => normalizeAssessmentList(assessmentResult.value?.suggestions));
	const assessmentStrengthsText = computed(() => assessmentStrengths.value.join('；'));
	const assessmentProblemsText = computed(() => assessmentProblems.value.join('；'));
	const assessmentSuggestionsText = computed(() => assessmentSuggestions.value.join('；'));
	const assessmentEncouragement = computed(() => assessmentResult.value?.encouragement || '');

	const currentPhaseTitle = computed(() => {
		const phase = todayData.value?.currentPhase;
		if (!phase) return '阶段一：持续学习';
		return `阶段${toChineseNumber(phase.phaseNumber)}：${phase.title}`;
	});

	const currentPhaseRange = computed(() => {
		const phase = todayData.value?.currentPhase;
		if (!phase?.startDate || !phase?.endDate) return '';
		return `${formatDotDate(phase.startDate)}-${formatDotDate(phase.endDate)}`;
	});

	const pathTotalDays = computed(() => {
		const backendDays = Number(todayData.value?.pathTotalDays) || 0;
		if (backendDays > 0) return backendDays;
		return inclusiveDays(todayData.value?.pathStartDate, todayData.value?.pathEndDate);
	});

	const pathElapsedDays = computed(() => {
		const backendDays = Number(todayData.value?.pathElapsedDays);
		if (Number.isFinite(backendDays) && backendDays >= 0) {
			return Math.min(backendDays, pathTotalDays.value);
		}
		const startDate = todayData.value?.pathStartDate;
		const endDate = todayData.value?.pathEndDate;
		if (!startDate || !endDate) return 0;
		const today = currentDateKey();
		if (today < startDate) return 0;
		if (today > endDate) return pathTotalDays.value;
		return inclusiveDays(startDate, today);
	});

	const applyPlanProgress = () => {
		const map = {};
		planCards.value.forEach(card => {
			map[card.plan.dailyPlanId] = derivePlanIndexes(card.plan);
		});
		if (todayPlan.value) {
			map[todayPlan.value.dailyPlanId] = derivePlanIndexes(todayPlan.value);
		}
		cardProgress.value = map;
		completedTaskIndexes.value = todayPlan.value ? (map[todayPlan.value.dailyPlanId] || []) : [];
	};

	const derivePlanIndexes = (plan) => {
		if (!plan) return [];
		if (Array.isArray(plan.completedTaskIndexes)) {
			return plan.completedTaskIndexes
				.filter(index => Number.isInteger(index) && index >= 0 && index < plan.tasks.length)
				.sort((a, b) => a - b);
		}
		if (!plan.feedbackId) return [];
		const taskCount = plan.tasks.length;
		const completedCount = Math.round((plan.completionRate / 100) * taskCount);
		return Array.from({ length: completedCount }, (_, index) => index);
	};

	const isTaskCompleted = (index) => completedTaskIndexes.value.includes(index);

	const planIndexesFor = (plan) => {
		const indexes = plan && cardProgress.value[plan.dailyPlanId];
		return Array.isArray(indexes) ? indexes : [];
	};
	const cardProgressRate = (card) => {
		const total = card?.plan?.tasks?.length || 0;
		if (!total) return 0;
		return Math.round((planIndexesFor(card.plan).length / total) * 100);
	};
	const isCardTaskDone = (card, index) => planIndexesFor(card.plan).includes(index);
	const nextBlockIndexFor = (card) => {
		const block = card?.plan?.dayDetail?.blocks?.find(
			block => block.taskIndex >= 0 && !planIndexesFor(card.plan).includes(block.taskIndex)
		);
		return block ? block.taskIndex : -1;
	};
	const hasRecordFor = (plan) => Boolean(plan && (
		plan.quality || plan.difficulty || plan.feedback || Number(plan.actualMinutes) > 0 || Number(plan.actualSeconds) > 0
	));
	const recordSummaryFor = (plan) => {
		const qualityLabels = { great: '完成得不错', normal: '正常完成', rough: '有些勉强' };
		const difficultyLabels = { easy: '难度简单', normal: '难度适中', hard: '难度偏高' };
		const parts = [];
		if (Number(plan?.actualMinutes) > 0) parts.push(`投入 ${plan.actualMinutes} 分钟`);
		else if (Number(plan?.actualSeconds) > 0) parts.push(`投入不足 1 分钟（${plan.actualSeconds} 秒）`);
		if (qualityLabels[plan?.quality]) parts.push(qualityLabels[plan.quality]);
		if (difficultyLabels[plan?.difficulty]) parts.push(difficultyLabels[plan.difficulty]);
		if (parts.length) return parts.join(' · ');
		return planIndexesFor(plan).length ? '今天已有进展，记录一下学习感受。' : '完成后记录投入时间与学习感受';
	};

	const toggleCardTask = async (card, index) => {
		const plan = card?.plan;
		if (!plan || savingTaskProgress.value) return;
		const previousIndexes = planIndexesFor(plan);
		const nextIndexes = previousIndexes.includes(index)
			? previousIndexes.filter(item => item !== index)
			: [...previousIndexes, index].sort((a, b) => a - b);
		const total = plan.tasks.length || 1;
		cardProgress.value = { ...cardProgress.value, [plan.dailyPlanId]: nextIndexes };
		if (todayPlan.value?.dailyPlanId === plan.dailyPlanId) {
			completedTaskIndexes.value = nextIndexes;
		}
		saveHomeSnapshot();
		savingTaskProgress.value = true;
		try {
			const result = await submitDailyPlanFeedbackApi({
				dailyPlanId: plan.dailyPlanId,
				completionRate: Math.round((nextIndexes.length / total) * 100),
				completedTaskIndexes: nextIndexes
			});
			if (result.data) {
				const mergedPlan = { ...plan, ...result.data, tasks: plan.tasks };
				planCards.value = planCards.value.map(item =>
					item.plan.dailyPlanId === plan.dailyPlanId ? { ...item, plan: mergedPlan } : item
				);
				if (todayPlan.value?.dailyPlanId === plan.dailyPlanId && todayData.value?.todayPlan) {
					todayData.value = {
						...todayData.value,
						todayPlan: { ...todayData.value.todayPlan, ...result.data }
					};
				}
				applyPlanProgress();
				saveHomeSnapshot();
			}
		} catch (error) {
			cardProgress.value = { ...cardProgress.value, [plan.dailyPlanId]: previousIndexes };
			if (todayPlan.value?.dailyPlanId === plan.dailyPlanId) {
				completedTaskIndexes.value = previousIndexes;
			}
			saveHomeSnapshot();
			uni.showToast({ title: '保存失败，请重试', icon: 'none' });
		} finally {
			savingTaskProgress.value = false;
		}
	};

	const goToCardDailyRecord = (card) => {
		if (card?._source === 'v2') {
			openReport({ projectId: card.projectId || '', dayId: card.dayId || '', scope: 'day' });
			return;
		}
		const indexes = planIndexesFor(card?.plan);
		uni.navigateTo({
			url: `/pages/home/daily-record?completionRate=${cardProgressRate(card)}&completedTaskIndexes=${encodeURIComponent(JSON.stringify(indexes))}`
		});
	};

	const loadPlanCards = async () => {
		const tasks = (activeTasks.value || []).filter(task => task.pathId || task.profileId);
		if (!tasks.length) {
			legacyPlanCards.value = [];
			mergePlanCards();
			return;
		}
		const results = await Promise.all(tasks.map(async (task) => {
			try {
				const response = await getTodayLearningPlanApi(task.profileId ? { profileId: task.profileId } : {});
				const data = response?.data || {};
				const plan = data.todayPlan;
				if (!plan?.dailyPlanId) return null;
				return {
					_source: 'legacy',
					cardKey: `legacy:${task.profileId || data.profileId || ''}:${plan.dailyPlanId}`,
					taskId: task.taskId || '',
					profileId: task.profileId || data.profileId || '',
					courseName: task.courseName || data.courseName || '今日学习',
					currentPhase: data.currentPhase || null,
					plan: {
						...plan,
						tasks: normalizeTasks(plan.tasks),
						estimatedMinutes: Number(plan.estimatedMinutes || 0),
						completionRate: Number(plan.completionRate || 0),
						actualMinutes: Number(plan.actualMinutes || 0),
						actualSeconds: Number(plan.actualSeconds || 0)
					}
				};
			} catch (error) {
				return null;
			}
		}));
		const seen = new Set();
		legacyPlanCards.value = results.filter(card => {
			if (!card?.plan?.dailyPlanId || seen.has(card.plan.dailyPlanId)) return false;
			seen.add(card.plan.dailyPlanId);
			return true;
		});
		mergePlanCards();
	};

	const toggleTask = async (index) => {
		if (!todayPlan.value || savingTaskProgress.value) return;
		const previousIndexes = [...completedTaskIndexes.value];
		const previousAssessment = assessmentResult.value;
		const previousAssessmentPlanId = assessmentPlanId.value;
		if (isTaskCompleted(index)) {
			completedTaskIndexes.value = completedTaskIndexes.value.filter(item => item !== index);
		} else {
			completedTaskIndexes.value = [...completedTaskIndexes.value, index].sort((a, b) => a - b);
		}
		assessmentResult.value = null;
		assessmentPlanId.value = '';
		resetAssessmentFold();
		saveHomeSnapshot();

		savingTaskProgress.value = true;
		try {
			const result = await submitDailyPlanFeedbackApi({
				dailyPlanId: todayPlan.value.dailyPlanId,
				completionRate: taskCompletionRate.value,
				completedTaskIndexes: completedTaskIndexes.value
			});
			if (result.data) {
				todayData.value = {
					...todayData.value,
					todayPlan: {
						...todayData.value.todayPlan,
						...result.data
					}
				};
				applyPlanProgress();
				saveHomeSnapshot();
			}
		} catch (error) {
			completedTaskIndexes.value = previousIndexes;
			assessmentResult.value = previousAssessment;
			assessmentPlanId.value = previousAssessmentPlanId;
			resetAssessmentFold();
			saveHomeSnapshot();
			uni.showToast({
				title: '保存失败，请重试',
				icon: 'none'
			});
		} finally {
			savingTaskProgress.value = false;
		}
	};

	const generateAssessment = async () => {
		if (!todayPlan.value || assessmentLoading.value || savingTaskProgress.value) return;
		assessmentLoading.value = true;
		try {
			const result = await generateLearningAssessmentApi({
				dailyPlanId: todayPlan.value.dailyPlanId,
				completionRate: taskCompletionRate.value,
				completedTaskIndexes: completedTaskIndexes.value
			});
			assessmentResult.value = result.data?.assessment || result.data || null;
			assessmentPlanId.value = todayPlan.value.dailyPlanId;
			resetAssessmentFold();
			saveHomeSnapshot();
			uni.showToast({
				title: '学习评估已生成',
				icon: 'none'
			});
		} catch (error) {
			uni.showToast({
				title: error?.message || '学习评估失败，请稍后再试',
				icon: 'none'
			});
		} finally {
			assessmentLoading.value = false;
		}
	};

	const resetAssessmentFold = () => {
		assessmentStrengthsExpanded.value = false;
		assessmentProblemsExpanded.value = false;
		assessmentSuggestionsExpanded.value = false;
	};

	const normalizeTweetImageUrl = (url) => {
		const rawUrl = String(url || '').trim();
		if (!rawUrl) return DEFAULT_TWEET_COVER;
		if (/^(https?:)?\/\//i.test(rawUrl) || rawUrl.startsWith('data:image')) {
			return rawUrl;
		}
		const publicPath = rawUrl.replace(/^\/admin\/articles\//, '/articles/');
		const prefix = BASE_URL.replace(/\/$/, '');
		return publicPath.startsWith('/')
			? `${prefix}${publicPath}`
			: `${prefix}/${publicPath}`;
	};

	const normalizeTweetArticle = (article = {}, index = 0) => ({
		id: article.articleId || article.id || article.articleNo || `tweet-${index}`,
		title: article.title || '未命名文章',
		content: article.content || '',
		coverUrl: normalizeTweetImageUrl(article.imageUrl || article.coverUrl || article.cover)
	});

	const showTweet = (tweet) => {
		if (!tweet?.id) return;
		uni.navigateTo({
			url: `/pages/home/article-detail?articleId=${encodeURIComponent(tweet.id)}`
		});
	};

	const tweetCacheKey = () => {
		const userId = uni.getStorageSync('userId') || 'current';
		return `homeTweets:v1:${userId}:${currentDateKey()}`;
	};

	const restoreTweetsFromCache = () => {
		const cached = uni.getStorageSync(tweetCacheKey());
		if (!cached || typeof cached !== 'object' || !Array.isArray(cached.articles)) return false;
		visibleTweets.value = cached.articles.slice(0, 3);
		return true;
	};

	const saveTweetsToCache = () => {
		uni.setStorageSync(tweetCacheKey(), {
			articles: visibleTweets.value.slice(0, 3),
			updatedAt: Date.now()
		});
	};

	const loadTweets = async ({ force = false, notifyWhenEmpty = false } = {}) => {
		if (tweetsLoading.value) return;
		if (!force && restoreTweetsFromCache()) return;
		tweetsLoading.value = true;
		try {
			const result = await getRecommendedArticlesApi(3);
			const articles = Array.isArray(result.data) ? result.data : [];
			visibleTweets.value = articles.map(normalizeTweetArticle).slice(0, 3);
			saveTweetsToCache();
			if (notifyWhenEmpty && !visibleTweets.value.length) {
				uni.showToast({
					title: '暂无可展示推文',
					icon: 'none'
				});
			} else if (notifyWhenEmpty) {
				uni.showToast({
					title: visibleTweets.value.length >= 3 ? '文章已刷新' : `已展示全部 ${visibleTweets.value.length} 篇文章`,
					icon: 'none',
					duration: 900
				});
			}
		} catch (error) {
			if (notifyWhenEmpty) {
				uni.showToast({
					title: error?.message || '推文刷新失败',
					icon: 'none'
				});
			}
		} finally {
			tweetsLoading.value = false;
		}
	};

	const refreshTweets = () => {
		loadTweets({ force: true, notifyWhenEmpty: true });
	};

	const handleTweetImageError = (tweet) => {
		if (tweet) {
			tweet.coverUrl = DEFAULT_TWEET_COVER;
		}
	};

	const currentDateKey = () => {
		const date = new Date();
		const year = date.getFullYear();
		const month = String(date.getMonth() + 1).padStart(2, '0');
		const day = String(date.getDate()).padStart(2, '0');
		return `${year}-${month}-${day}`;
	};
	const formatDotDate = (date) => {
		if (!date) return '';
		const [year, month, day] = date.split('-');
		return `${year}.${Number(month)}.${Number(day)}`;
	};
	const inclusiveDays = (startDate, endDate) => {
		if (!startDate || !endDate || startDate > endDate) return 0;
		const start = new Date(`${startDate}T00:00:00`);
		const end = new Date(`${endDate}T00:00:00`);
		return Math.floor((end - start) / 86400000) + 1;
	};
	const toChineseNumber = (value) => {
		const number = Math.max(1, Number(value) || 1);
		const digits = ['零', '一', '二', '三', '四', '五', '六', '七', '八', '九'];
		if (number < 10) return digits[number];
		if (number === 10) return '十';
		if (number < 20) return `十${digits[number % 10]}`;
		if (number < 100) {
			const rest = number % 10;
			return `${digits[Math.floor(number / 10)]}十${rest ? digits[rest] : ''}`;
		}
		return String(number);
	};

	const homeCacheKey = () => {
		const userId = uni.getStorageSync('userId') || 'current';
		return `homeSnapshot:v2:${userId}:${currentDateKey()}`;
	};

	const saveHomeSnapshot = () => {
		uni.setStorageSync(homeCacheKey(), {
			todayData: todayData.value,
			nickname: nickname.value,
			nicknameReady: nicknameReady.value,
			assessmentResult: assessmentResult.value,
			assessmentPlanId: assessmentPlanId.value || todayPlan.value?.dailyPlanId || '',
			updatedAt: Date.now()
		});
	};

	const restoreHomeSnapshot = () => {
		const snapshot = uni.getStorageSync(homeCacheKey());
		if (!snapshot || typeof snapshot !== 'object') return false;
		todayData.value = snapshot.todayData || {};
		nickname.value = snapshot.nickname || '同学';
		nicknameReady.value = Boolean(snapshot.nicknameReady);
		loadedOnce.value = true;
		if (todayPlan.value?.dailyPlanId) {
			planCards.value = [{
				taskId: '',
				profileId: todayData.value?.profileId || '',
				courseName: todayData.value?.courseName || '今日学习',
				plan: todayPlan.value
			}];
		}
		applyPlanProgress();
		const currentPlanId = todayPlan.value?.dailyPlanId || '';
		if (snapshot.assessmentResult && snapshot.assessmentPlanId === currentPlanId) {
			assessmentResult.value = snapshot.assessmentResult;
			assessmentPlanId.value = snapshot.assessmentPlanId;
		} else {
			assessmentResult.value = null;
			assessmentPlanId.value = '';
		}
		return true;
	};

	const syncStoredNickname = () => {
		const profile = uni.getStorageSync('personalProfile');
		if (!profile?.nickname) return false;
		nickname.value = profile.nickname;
		nicknameReady.value = true;
		return true;
	};

	const refreshNickname = async () => {
		if (nicknameReady.value) return;
		try {
			const userRes = await getUserProfileApi();
			nickname.value = userRes.data?.nickname || nickname.value || '同学';
			nicknameReady.value = true;
			saveHomeSnapshot();
		} catch (error) {
			// 今日计划可独立展示，昵称请求失败不阻塞首页。
		}
	};

	const loadHome = () => {
		if (homeRequest) return homeRequest;
		if (Date.now() - lastLoadAt < HOME_REFRESH_GAP) return Promise.resolve();

		lastLoadAt = Date.now();
		loading.value = !loadedOnce.value;
		homeLoadFailed.value = false;
		const previousAssessment = assessmentResult.value;
		const previousAssessmentPlanId = assessmentPlanId.value;
		homeRequest = Promise.allSettled([syncProjects(), getTodayLearningPlanApi(), getStageTasksApi({ purpose: 'profile_update' })])
			.then(async ([v2Settled, planSettled, tasksSettled]) => {
				const planRes = planSettled.status === 'fulfilled' ? planSettled.value : null;
				const tasksRes = tasksSettled.status === 'fulfilled' ? tasksSettled.value : null;
				activeTasks.value = tasksRes?.data || [];
				todayData.value = planRes?.data || {};
				loadedOnce.value = true;
				homeLoadFailed.value = v2Settled.status === 'rejected' && planSettled.status === 'rejected';
				await loadPlanCards();
				applyPlanProgress();
				const currentPlanId = todayPlan.value?.dailyPlanId || '';
				if (previousAssessment && previousAssessmentPlanId === currentPlanId) {
					assessmentResult.value = previousAssessment;
					assessmentPlanId.value = previousAssessmentPlanId;
				} else {
					assessmentResult.value = null;
					assessmentPlanId.value = '';
				}
				saveHomeSnapshot();
			})
			.catch(() => {
				if (!loadedOnce.value) {
					todayData.value = {};
					homeLoadFailed.value = true;
				}
			})
			.finally(() => {
				loading.value = false;
				homeRequest = null;
			});

		refreshNickname();
		return homeRequest;
	};
	const retryLoadHome = () => {
		lastLoadAt = 0;
		homeLoadFailed.value = false;
		loadHome();
	};

	const goToProfile = () => uni.switchTab({ url: '/pages/profile/profile' });
	// 「去星图制定学习计划」：进入星图后直接开始画像构建，否则新用户只会收到通用引导语。
	const goToStarChat = () => {
		putChatHandoff('operation', { mode: 'profile_build' });
		uni.switchTab({ url: '/pages/starchat/starchat' });
	};
	const goToLogin = () => uni.navigateTo({ url: '/pages/login/login' });
	const goToRegister = () => uni.navigateTo({ url: '/pages/login/register' });
	const goToPathDetail = () => {
		if (!todayData.value?.profileId) {
			goToProfile();
			return;
		}
		uni.navigateTo({
			url: `/pages/profile/profile-detail?profileId=${todayData.value.profileId}`
		});
	};
	const goToDailyRecord = () => {
		uni.navigateTo({
			url: `/pages/home/daily-record?completionRate=${taskCompletionRate.value}&completedTaskIndexes=${encodeURIComponent(JSON.stringify(completedTaskIndexes.value))}`
		});
	};

	onLoad((opts) => {
		homeRouteOpts.value = opts || {};
	});

	onShow(() => {
		const now = new Date();
		currentHour.value = now.getHours();
		currentMonth.value = `${now.getMonth() + 1}月`;
		currentDay.value = String(now.getDate()).padStart(2, '0');
		isMockMode.value = isDevMockMode(homeRouteOpts.value);
		isLoggedIn.value = Boolean(uni.getStorageSync('token'));
		const curUid = String(uni.getStorageSync('userId') || '');
		if (curUid !== lastHomeUserId) {
			lastHomeUserId = curUid;
			activePlanCardIndex.value = 0;
			planScrollIntoView.value = '';
			v2PlanCards.value = [];
			legacyPlanCards.value = [];
			planCards.value = [];
			todayError.value = '';
			loadedOnce.value = false;
			lastLoadAt = 0;
		}
		if (isMockMode.value) {
			nickname.value = '同学';
			homeLoadFailed.value = false;
			loading.value = false;
			planCards.value = [
				{
					__mock: true,
					taskId: 'mock-metrics',
					profileId: 'metrics',
					courseName: '计量经济学',
					currentPhase: { phaseNumber: 1, title: '经典线性回归模型' },
					plan: {
						dailyPlanId: 'd4',
						date: '2026-12-14',
						title: '第 4 天：普通最小二乘法',
						expectedOutcome: OLS_DAY_META.objective,
						estimatedMinutes: 180,
						completedTaskIndexes: [0, 1],
						tasks: OLS_DAY_META.units.filter(u => u.kind === 'unit').slice(0, 4).map(u => ({
							itemId: u.unitId,
							title: u.title,
							description: u.criterion,
							estimatedMinutes: u.minutes
						}))
					}
				},
				{
					__mock: true,
					taskId: 'mock-acct',
					profileId: 'acct',
					courseName: '会计学',
					currentPhase: { phaseNumber: 1, title: '会计要素与复式记账' },
					plan: {
						dailyPlanId: 'acct-d1',
						date: '2026-12-14',
						title: '第 1 天：会计等式与借贷记账法',
						expectedOutcome: '理解资产负债表恒等式并完成 3 笔基础借贷分录。',
						estimatedMinutes: 120,
						completedTaskIndexes: [],
						tasks: [
							{ itemId: 'a1', title: '资产负债表恒等式', description: '资产 = 负债 + 所有者权益', estimatedMinutes: 30 },
							{ itemId: 'a2', title: '借贷记账法规则与分录', description: '判断科目增减方向', estimatedMinutes: 45 }
						]
					}
				}
			];
			cardProgress.value = { d4: [0, 1], 'acct-d1': [] };
			visibleTweets.value = MOCK_ARTICLES.map(a => ({ id: a.id, title: a.title, content: a.summary, coverUrl: DEFAULT_TWEET_COVER }));
			return;
		}
		if (!isLoggedIn.value) {
			nickname.value = '访客';
			todayData.value = {};
			v2PlanCards.value = [];
			legacyPlanCards.value = [];
			planCards.value = [];
			activePlanCardIndex.value = 0;
			planScrollIntoView.value = '';
			todayError.value = '';
			cardProgress.value = {};
			completedTaskIndexes.value = [];
			assessmentResult.value = null;
			assessmentPlanId.value = '';
			assessmentLoading.value = false;
			visibleTweets.value = [];
			tweetsLoading.value = false;
			loadedOnce.value = false;
			nicknameReady.value = false;
			loading.value = false;
			return;
		}
		if (!loadedOnce.value) {
			restoreHomeSnapshot();
		}
		syncStoredNickname();
		lastLoadAt = 0;
		loadHome();
		loadTweets();
	});
</script>

<style lang="scss" scoped>
	.page-container {
		position: relative;
		isolation: isolate;
		display: flex;
		flex-direction: column;
		overflow: hidden;
		min-height: 100vh;
		padding: calc(38rpx + var(--status-bar-height)) 28rpx 120rpx;
		box-sizing: border-box;
		background: #f7f9fb;
		transition: background 0.8s ease;
	}

	.page-container > :not(.time-scene) {
		position: relative;
		z-index: 1;
	}

	.time-morning {
		background:
			linear-gradient(180deg, #fffaf2 0%, #f8fbf8 32%, #f5f8fa 70%);
	}

	.time-noon {
		background:
			linear-gradient(180deg, #f6fbff 0%, #fafcf8 34%, #f5f8fa 72%);
	}

	.time-evening {
		background:
			linear-gradient(180deg, #fff7f2 0%, #faf6f7 34%, #f5f7fa 72%);
	}

	.time-night {
		background:
			linear-gradient(180deg, #f2f5fb 0%, #f6f7fb 36%, #f5f7fa 72%);
	}

	.time-scene {
		position: absolute;
		z-index: 0;
		left: 0;
		top: 0;
		width: 100%;
		height: 570rpx;
		overflow: hidden;
		pointer-events: none;
		-webkit-mask-image: linear-gradient(to bottom, #000 0%, #000 68%, transparent 100%);
		mask-image: linear-gradient(to bottom, #000 0%, #000 68%, transparent 100%);
	}

	.scene-sun,
	.scene-moon,
	.scene-star,
	.scene-cloud,
	.scene-horizon,
	.sport-track,
	.morning-runner {
		position: absolute;
	}

	.scene-sun {
		width: 112rpx;
		height: 112rpx;
		border-radius: 50%;
		transition: all 0.8s ease;
	}

	.time-morning .scene-sun {
		left: 54rpx;
		top: 132rpx;
		background: rgba(255, 190, 86, 0.16);
		box-shadow: 0 0 0 30rpx rgba(255, 203, 112, 0.07), 0 0 76rpx 36rpx rgba(255, 192, 95, 0.1);
	}

	.time-noon .scene-sun {
		right: 62rpx;
		top: 64rpx;
		background: rgba(255, 205, 74, 0.15);
		box-shadow: 0 0 0 34rpx rgba(255, 218, 114, 0.055), 0 0 86rpx 42rpx rgba(255, 214, 97, 0.08);
	}

	.time-evening .scene-sun {
		left: 50%;
		top: 190rpx;
		width: 134rpx;
		height: 134rpx;
		transform: translateX(-50%);
		background: rgba(240, 137, 90, 0.14);
		box-shadow: 0 0 74rpx 30rpx rgba(239, 145, 103, 0.09);
	}

	.time-night .scene-sun,
	.time-morning .scene-moon,
	.time-noon .scene-moon,
	.time-evening .scene-moon {
		display: none;
	}

	.scene-moon {
		right: 72rpx;
		top: 86rpx;
		width: 92rpx;
		height: 92rpx;
		border-radius: 50%;
		background: rgba(255, 252, 219, 0.44);
		box-shadow: 0 0 48rpx 15rpx rgba(225, 231, 252, 0.28);
	}

	.scene-moon::after {
		content: '';
		position: absolute;
		left: 25rpx;
		top: -8rpx;
		width: 82rpx;
		height: 82rpx;
		border-radius: 50%;
		background: #f2f5fb;
	}

	.scene-star {
		display: none;
		width: 6rpx;
		height: 6rpx;
		border-radius: 50%;
		background: rgba(126, 145, 190, 0.34);
		box-shadow: 0 0 12rpx rgba(137, 154, 194, 0.22);
	}

	.time-night .scene-star {
		display: block;
		animation: scene-twinkle 3.2s ease-in-out infinite;
	}

	.star-1 { left: 10%; top: 92rpx; }
	.star-2 { left: 29%; top: 148rpx; width: 4rpx; height: 4rpx; animation-delay: 0.7s !important; }
	.star-3 { left: 48%; top: 74rpx; animation-delay: 1.4s !important; }
	.star-4 { left: 68%; top: 186rpx; width: 5rpx; height: 5rpx; animation-delay: 2.1s !important; }
	.star-5 { right: 8%; top: 244rpx; animation-delay: 1s !important; }

	.scene-cloud {
		height: 24rpx;
		border-radius: 999rpx;
		background: rgba(255, 255, 255, 0.46);
		filter: blur(1rpx);
	}

	.scene-cloud::before,
	.scene-cloud::after {
		content: '';
		position: absolute;
		bottom: 0;
		border-radius: 50%;
		background: inherit;
	}

	.scene-cloud::before { left: 22%; width: 48rpx; height: 48rpx; }
	.scene-cloud::after { right: 18%; width: 66rpx; height: 66rpx; }
	.cloud-1 { width: 178rpx; left: 43%; top: 174rpx; }
	.cloud-2 { width: 138rpx; left: 12%; top: 282rpx; opacity: 0.72; }

	.time-night .scene-cloud { display: none; }
	.time-evening .scene-cloud { background: rgba(255, 229, 221, 0.32); }

	.scene-horizon {
		left: -8%;
		bottom: 30rpx;
		width: 116%;
		border-radius: 50% 50% 0 0;
	}

	.horizon-back {
		height: 174rpx;
		bottom: 8rpx;
		background: rgba(126, 184, 164, 0.055);
		transform: rotate(-3deg);
	}

	.horizon-front {
		height: 112rpx;
		left: -16%;
		width: 132%;
		background: rgba(105, 164, 146, 0.06);
		transform: rotate(2deg);
	}

	.time-evening .horizon-back { background: rgba(188, 137, 145, 0.055); }
	.time-evening .horizon-front { background: rgba(157, 130, 151, 0.06); }
	.time-night .horizon-back { background: rgba(105, 122, 165, 0.055); }
	.time-night .horizon-front { background: rgba(83, 105, 146, 0.06); }

	.sport-track,
	.morning-runner {
		display: none;
	}

	.time-morning .sport-track,
	.time-morning .morning-runner {
		display: block;
	}

	.sport-track {
		left: 34rpx;
		right: 34rpx;
		top: 270rpx;
		height: 2rpx;
		background: linear-gradient(90deg, transparent, rgba(80, 155, 143, 0.16), transparent);
		transform: rotate(-2deg);
	}

	.morning-runner {
		right: 112rpx;
		top: 152rpx;
		width: 76rpx;
		height: 116rpx;
		opacity: 0.18;
		transform: rotate(-4deg);
	}

	@keyframes scene-twinkle {
		0%, 100% { opacity: 0.34; transform: scale(0.8); }
		50% { opacity: 0.8; transform: scale(1.25); }
	}

	.no-plan-page {
		display: flex;
		flex-direction: column;
		box-sizing: border-box;
	}

	.header {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-bottom: 34rpx;
	}

	.greeting {
		display: block;
		font-size: 44rpx;
		font-weight: 700;
		color: #171b24;
		margin-bottom: 8rpx;
	}

	.sub-greeting {
		font-size: 22rpx;
		color: #8a93a3;
	}

	.date-block {
		--date-primary: #516fcb;
		--date-secondary: #7f9df0;
		--date-shadow: rgba(77, 105, 184, 0.18);
		position: relative;
		isolation: isolate;
		overflow: hidden;
		box-sizing: border-box;
		flex-shrink: 0;
		width: 88rpx;
		height: 94rpx;
		border-radius: 24rpx;
		background:
			radial-gradient(circle at 88% 82%, rgba(126, 157, 239, 0.2), transparent 42%),
			linear-gradient(145deg, rgba(255, 255, 255, 0.98), rgba(235, 241, 255, 0.96));
		border: 2rpx solid rgba(105, 131, 204, 0.15);
		color: var(--date-primary);
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		box-shadow:
			0 12rpx 28rpx var(--date-shadow),
			inset 0 2rpx 0 rgba(255, 255, 255, 0.82);
		animation: date-card-float 5.4s ease-in-out infinite;
	}

	.date-block::before {
		content: '';
		position: absolute;
		z-index: -1;
		right: -22rpx;
		bottom: -26rpx;
		width: 70rpx;
		height: 70rpx;
		border-radius: 50%;
		background: var(--date-secondary);
		opacity: 0.12;
		animation: date-halo-breathe 3.8s ease-in-out infinite;
	}

	.date-block::after {
		content: '';
		position: absolute;
		z-index: 2;
		top: -30%;
		left: -85%;
		width: 34rpx;
		height: 160%;
		background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.65), transparent);
		transform: rotate(18deg);
		animation: date-soft-shine 6.4s ease-in-out infinite;
		pointer-events: none;
	}

	.time-morning .date-block {
		--date-primary: #347d76;
		--date-secondary: #69ad9c;
		--date-shadow: rgba(53, 130, 119, 0.16);
		background:
			radial-gradient(circle at 88% 82%, rgba(93, 174, 153, 0.19), transparent 42%),
			linear-gradient(145deg, rgba(255, 255, 255, 0.98), rgba(235, 247, 242, 0.96));
		border-color: rgba(73, 145, 132, 0.15);
	}

	.time-evening .date-block {
		--date-primary: #9b6678;
		--date-secondary: #d28e7e;
		--date-shadow: rgba(162, 100, 113, 0.16);
		background:
			radial-gradient(circle at 88% 82%, rgba(222, 145, 121, 0.18), transparent 42%),
			linear-gradient(145deg, rgba(255, 255, 255, 0.98), rgba(252, 237, 239, 0.96));
		border-color: rgba(181, 112, 121, 0.14);
	}

	.time-night .date-block {
		--date-primary: #5268a8;
		--date-secondary: #848bc5;
		--date-shadow: rgba(73, 91, 151, 0.17);
		background:
			radial-gradient(circle at 88% 82%, rgba(128, 137, 199, 0.2), transparent 42%),
			linear-gradient(145deg, rgba(255, 255, 255, 0.98), rgba(232, 236, 249, 0.96));
		border-color: rgba(87, 105, 164, 0.15);
	}

	.date-binding {
		position: absolute;
		top: 9rpx;
		left: 50%;
		display: flex;
		gap: 20rpx;
		transform: translateX(-50%);
	}

	.date-binding-dot {
		width: 5rpx;
		height: 5rpx;
		border-radius: 50%;
		background: var(--date-secondary);
		box-shadow: 0 0 0 3rpx rgba(255, 255, 255, 0.7);
	}

	.date-month {
		position: relative;
		z-index: 1;
		margin-top: 7rpx;
		font-size: 20rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
		opacity: 0.76;
	}

	.date-day {
		position: relative;
		z-index: 1;
		margin-top: 1rpx;
		font-size: 36rpx;
		font-weight: 700;
		line-height: 1.05;
		letter-spacing: 1rpx;
	}

	.date-status-dot {
		position: absolute;
		z-index: 1;
		right: 10rpx;
		bottom: 10rpx;
		width: 5rpx;
		height: 5rpx;
		border-radius: 50%;
		background: var(--date-secondary);
		box-shadow: 0 0 0 4rpx rgba(255, 255, 255, 0.56);
		animation: date-dot-pulse 2.8s ease-in-out infinite;
	}

	@keyframes date-card-float {
		0%, 100% { transform: translateY(0); }
		50% { transform: translateY(-3rpx); }
	}

	@keyframes date-halo-breathe {
		0%, 100% { transform: scale(0.9); opacity: 0.1; }
		50% { transform: scale(1.12); opacity: 0.18; }
	}

	@keyframes date-soft-shine {
		0%, 58% { left: -85%; opacity: 0; }
		66% { opacity: 0.7; }
		82%, 100% { left: 135%; opacity: 0; }
	}

	@keyframes date-dot-pulse {
		0%, 100% { transform: scale(0.82); opacity: 0.58; }
		50% { transform: scale(1.18); opacity: 1; }
	}

	@media (prefers-reduced-motion: reduce) {
		.date-block,
		.date-block::before,
		.date-block::after,
		.date-status-dot {
			animation: none;
		}
	}

	.focus-card,
	.state-card,
	.guest-card,
	.assessment-card,
	.tweet-card {
		background: #fff;
		border: 2rpx solid rgba(25, 31, 43, 0.05);
		border-radius: 28rpx;
		box-shadow: 0 16rpx 48rpx rgba(36, 45, 66, 0.06);
	}

	.state-card {
		padding: 60rpx 36rpx;
		text-align: center;
	}

	.no-plan-card {
		position: relative;
		flex: 1;
		min-height: 500rpx;
		padding: 40rpx 36rpx 38rpx;
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		overflow: hidden;
		background:
			radial-gradient(circle at 16% 18%, rgba(79, 209, 197, 0.14), transparent 30%),
			radial-gradient(circle at 88% 76%, rgba(77, 150, 255, 0.12), transparent 34%),
			linear-gradient(155deg, #ffffff 0%, #f9fffe 48%, #f7fbff 100%);
		border: 1rpx solid rgba(83, 190, 180, 0.14);
	}

	.no-plan-card::before,
	.no-plan-card::after {
		content: '';
		position: absolute;
		border-radius: 50%;
		pointer-events: none;
	}

	.no-plan-card::before {
		width: 180rpx;
		height: 180rpx;
		left: -90rpx;
		top: 38%;
		background: rgba(92, 222, 203, 0.08);
	}

	.no-plan-card::after {
		width: 230rpx;
		height: 230rpx;
		right: -130rpx;
		top: 8%;
		background: rgba(96, 165, 250, 0.07);
	}

	.no-plan-visual {
		position: relative;
		width: 360rpx;
		height: 150rpx;
		margin-bottom: 12rpx;
		flex-shrink: 0;
	}

	.visual-halo {
		position: absolute;
		left: 50%;
		top: 22rpx;
		width: 154rpx;
		height: 104rpx;
		transform: translateX(-50%);
		border-radius: 50%;
		background: radial-gradient(circle, rgba(76, 201, 190, 0.22), rgba(76, 201, 190, 0) 72%);
		animation: halo-breathe 2.8s ease-in-out infinite;
	}

	.route-line {
		position: absolute;
		left: 34rpx;
		right: 34rpx;
		top: 112rpx;
		height: 5rpx;
		border-radius: 999rpx;
		background: #dcefee;
		overflow: hidden;
	}

	.route-progress-bar {
		width: 45%;
		height: 100%;
		border-radius: inherit;
		background: linear-gradient(90deg, #53c9b8, #579ee9);
		animation: route-flow 2.6s ease-in-out infinite;
	}

	.route-node {
		position: absolute;
		top: 101rpx;
		width: 27rpx;
		height: 27rpx;
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #ffffff;
		box-shadow: 0 4rpx 14rpx rgba(60, 153, 150, 0.18);
		z-index: 2;
	}

	.node-start { left: 24rpx; }
	.node-current { left: 50%; transform: translateX(-50%); }
	.node-end { right: 24rpx; }

	.node-core {
		width: 13rpx;
		height: 13rpx;
		border-radius: 50%;
		background: #58c9b7;
	}

	.node-end .node-core { background: #d6e6ee; }

	.node-ripple {
		position: absolute;
		width: 27rpx;
		height: 27rpx;
		border: 2rpx solid rgba(76, 174, 214, 0.48);
		border-radius: 50%;
		animation: node-pulse 2s ease-out infinite;
	}

	.empty-book {
		position: absolute;
		left: 50%;
		top: 22rpx;
		width: 112rpx;
		height: 72rpx;
		transform: translateX(-50%);
		display: flex;
		filter: drop-shadow(0 12rpx 12rpx rgba(55, 139, 158, 0.15));
		animation: book-float 3s ease-in-out infinite;
	}

	.book-page {
		position: relative;
		width: 56rpx;
		height: 68rpx;
		padding: 18rpx 10rpx 0;
		box-sizing: border-box;
		background: linear-gradient(150deg, #ffffff, #ebfffa);
		border: 2rpx solid #66cdbc;
	}

	.book-page-left {
		border-radius: 12rpx 3rpx 3rpx 12rpx;
		transform: skewY(7deg);
	}

	.book-page-right {
		border-radius: 3rpx 12rpx 12rpx 3rpx;
		transform: skewY(-7deg);
		border-color: #67a9e4;
	}

	.book-line {
		height: 3rpx;
		margin-bottom: 9rpx;
		border-radius: 999rpx;
		background: rgba(74, 139, 160, 0.35);
	}

	.book-line.short { width: 66%; }

	.visual-spark {
		position: absolute;
		width: 9rpx;
		height: 9rpx;
		border-radius: 50%;
		background: #68d6c3;
		box-shadow: 0 0 0 8rpx rgba(104, 214, 195, 0.12);
		animation: spark-twinkle 2.2s ease-in-out infinite;
	}

	.spark-one { left: 58rpx; top: 42rpx; }
	.spark-two {
		right: 58rpx;
		top: 64rpx;
		background: #79aee8;
		box-shadow: 0 0 0 8rpx rgba(121, 174, 232, 0.12);
		animation-delay: 0.8s;
	}

	.no-plan-status {
		position: relative;
		z-index: 1;
		display: inline-flex;
		align-items: center;
		gap: 10rpx;
		padding: 10rpx 20rpx;
		margin-bottom: 18rpx;
		border-radius: 999rpx;
		background: rgba(82, 198, 182, 0.1);
		color: #328a80;
		font-size: 22rpx;
	}

	.status-dot {
		width: 10rpx;
		height: 10rpx;
		border-radius: 50%;
		background: #50c7b5;
		box-shadow: 0 0 0 6rpx rgba(80, 199, 181, 0.13);
	}

	.no-plan-card .state-title,
	.no-plan-card .state-desc,
	.no-plan-card .state-action {
		position: relative;
		z-index: 1;
	}

	.no-plan-card .state-desc {
		max-width: 540rpx;
		line-height: 1.75;
	}

	.guest-card {
		padding: 36rpx 0 54rpx;
		text-align: center;
	}

	.guest-card.a3-full-page-state {
		background: transparent !important;
	}

	.guest-panel {
		position: relative;
		width: 100%;
		max-width: 660rpx;
		padding: 24rpx 38rpx 30rpx;
		box-sizing: border-box;
		transform: translateY(-72rpx);
	}

	.guest-badge {
		display: inline-flex;
		align-items: center;
		gap: 10rpx;
		padding: 10rpx 18rpx;
		border: 1rpx solid rgba(79, 125, 243, 0.13);
		border-radius: 999rpx;
		background: rgba(235, 241, 255, 0.78);
		color: #536a9d;
		font-size: 20rpx;
		font-weight: 700;
	}

	.guest-badge-dot {
		width: 9rpx;
		height: 9rpx;
		border-radius: 50%;
		background: #5a83e8;
		box-shadow: 0 0 0 6rpx rgba(90, 131, 232, 0.12);
	}

	.guest-icon-wrap {
		position: relative;
		width: 112rpx;
		height: 112rpx;
		margin: 34rpx auto 0;
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.guest-icon-halo {
		position: absolute;
		inset: 0;
		border-radius: 28rpx;
		background: linear-gradient(135deg, rgba(91, 130, 228, 0.16), rgba(78, 190, 177, 0.12));
		transform: rotate(9deg);
	}

	.guest-icon {
		position: relative;
		width: 88rpx;
		height: 88rpx;
		border-radius: 28rpx;
		background: linear-gradient(135deg, #4f7df3 0%, #647fe0 52%, #47ab9f 100%);
		display: flex;
		align-items: center;
		justify-content: center;
		box-shadow: 0 16rpx 30rpx rgba(67, 102, 184, 0.24);
	}

	.guest-title {
		display: block;
		margin-top: 26rpx;
		font-size: 36rpx;
		line-height: 1.35;
		font-weight: 700;
		color: #1d2636;
	}

	.guest-desc {
		display: block;
		max-width: 520rpx;
		margin: 16rpx auto 0;
		font-size: 22rpx;
		line-height: 1.7;
		color: #778397;
	}

	.guest-actions {
		display: flex;
		flex-direction: column;
		gap: 20rpx;
		width: 100%;
		margin-top: 38rpx;
	}

	.guest-primary,
	.guest-secondary {
		width: 100%;
		min-height: 94rpx;
		padding: 18rpx 20rpx 18rpx 28rpx;
		box-sizing: border-box;
		border-radius: 24rpx;
		display: flex;
		align-items: center;
		justify-content: space-between;
		text-align: left;
		transition: transform 0.18s ease, box-shadow 0.18s ease;
	}

	.guest-primary {
		background: linear-gradient(105deg, #263347 0%, #354d78 54%, #446d91 100%);
		color: #fff;
		box-shadow: 0 14rpx 28rpx rgba(38, 55, 88, 0.2);
	}

	.guest-secondary {
		border: 2rpx solid rgba(83, 109, 166, 0.15);
		background: rgba(255, 255, 255, 0.78);
		color: #33435f;
		box-shadow: 0 10rpx 24rpx rgba(70, 91, 130, 0.06);
	}

	.guest-primary:active,
	.guest-secondary:active {
		transform: scale(0.985);
		box-shadow: 0 6rpx 16rpx rgba(38, 55, 88, 0.12);
	}

	.guest-action-copy {
		display: flex;
		flex-direction: column;
		gap: 5rpx;
	}

	.guest-action-title {
		font-size: 26rpx;
		line-height: 1.2;
		font-weight: 700;
	}

	.guest-action-hint {
		font-size: 20rpx;
		line-height: 1.3;
		opacity: 0.7;
	}

	.guest-action-arrow {
		width: 52rpx;
		height: 52rpx;
		border-radius: 16rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: rgba(255, 255, 255, 0.12);
		flex-shrink: 0;
	}

	.secondary-arrow {
		background: #edf2fc;
	}

	.state-title {
		display: block;
		font-size: 32rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.state-desc {
		display: block;
		margin-top: 12rpx;
		font-size: 24rpx;
		color: #8a93a3;
	}

	.state-action {
		display: inline-flex;
		align-items: center;
		gap: 8rpx;
		margin-top: 28rpx;
		padding: 16rpx 30rpx;
		border-radius: 999rpx;
		background: #1a1a1a;
		color: #fff;
		font-size: 24rpx;
		font-weight: 700;
	}

	.no-plan-card .state-action {
		margin-top: 26rpx;
		background: linear-gradient(110deg, #3ba99c, #448fd1);
		box-shadow: 0 12rpx 26rpx rgba(58, 145, 163, 0.22);
		transition: transform 0.2s ease, box-shadow 0.2s ease;
	}

	.no-plan-card .state-action:active {
		transform: scale(0.97);
		box-shadow: 0 6rpx 16rpx rgba(58, 145, 163, 0.18);
	}

	@keyframes book-float {
		0%, 100% { transform: translateX(-50%) translateY(0); }
		50% { transform: translateX(-50%) translateY(-9rpx); }
	}

	@keyframes halo-breathe {
		0%, 100% { transform: translateX(-50%) scale(0.92); opacity: 0.62; }
		50% { transform: translateX(-50%) scale(1.08); opacity: 1; }
	}

	@keyframes node-pulse {
		0% { transform: scale(0.7); opacity: 0.75; }
		70%, 100% { transform: scale(1.9); opacity: 0; }
	}

	@keyframes route-flow {
		0%, 100% { width: 38%; opacity: 0.72; }
		50% { width: 52%; opacity: 1; }
	}

	@keyframes spark-twinkle {
		0%, 100% { transform: scale(0.78); opacity: 0.5; }
		50% { transform: scale(1.2); opacity: 1; }
	}

	@media (prefers-reduced-motion: reduce) {
		.visual-halo,
		.route-progress-bar,
		.node-ripple,
		.empty-book,
		.visual-spark {
			animation: none;
		}
	}

	.focus-card {
		position: relative;
		isolation: isolate;
		overflow: hidden;
		padding: 30rpx 32rpx 26rpx;
		border-color: rgba(84, 119, 210, 0.14);
		background:
			radial-gradient(circle at 96% 2%, rgba(94, 125, 244, 0.16), transparent 34%),
			radial-gradient(circle at 0% 100%, rgba(65, 183, 148, 0.1), transparent 31%),
			linear-gradient(145deg, rgba(255, 255, 255, 0.98), rgba(247, 250, 255, 0.96));
		box-shadow:
			0 22rpx 58rpx rgba(43, 63, 105, 0.1),
			inset 0 2rpx 0 rgba(255, 255, 255, 0.86);
		animation: focus-card-enter 0.46s cubic-bezier(0.22, 1, 0.36, 1) both;
	}

	.focus-card::before {
		content: '';
		position: absolute;
		z-index: 3;
		top: 0;
		left: 12%;
		right: 12%;
		height: 3rpx;
		border-radius: 0 0 999rpx 999rpx;
		background: linear-gradient(90deg, transparent, #6e8ff5 38%, #55bfa1 66%, transparent);
		opacity: 0.78;
		pointer-events: none;
	}

	.focus-card::after {
		content: '';
		position: absolute;
		z-index: 0;
		top: -128rpx;
		right: -102rpx;
		width: 290rpx;
		height: 290rpx;
		border: 2rpx solid rgba(98, 130, 238, 0.08);
		border-radius: 50%;
		box-shadow:
			0 0 0 34rpx rgba(98, 130, 238, 0.025),
			0 0 0 68rpx rgba(71, 181, 151, 0.018);
		pointer-events: none;
	}

	.focus-top,
	.section-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 20rpx;
	}

	.focus-top,
	.focus-copy,
	.progress-panel,
	.route-inline {
		position: relative;
		z-index: 1;
	}

	.focus-label-wrap {
		display: flex;
		align-items: center;
		gap: 10rpx;
		flex-shrink: 0;
	}

	.focus-label-icon {
		width: 32rpx;
		height: 32rpx;
		border: 2rpx solid rgba(79, 125, 243, 0.13);
		border-radius: 12rpx;
		background: linear-gradient(145deg, rgba(105, 139, 246, 0.18), rgba(70, 182, 151, 0.14));
		box-shadow: 0 7rpx 16rpx rgba(71, 105, 184, 0.1);
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.focus-label-icon-core {
		width: 9rpx;
		height: 9rpx;
		border: 3rpx solid #5c7fe5;
		border-radius: 50%;
		background: #ffffff;
	}

	.course-pill {
		display: flex;
		align-items: center;
		min-width: 0;
		max-width: 58%;
		padding: 9rpx 16rpx;
		box-sizing: border-box;
		border: 2rpx solid rgba(79, 125, 243, 0.11);
		border-radius: 999rpx;
		background: rgba(239, 244, 255, 0.86);
		color: #4165b7;
		font-size: 22rpx;
		font-weight: 700;
		box-shadow: 0 8rpx 20rpx rgba(69, 101, 174, 0.07);
	}

	.course-pill text {
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.course-dot {
		width: 10rpx;
		height: 10rpx;
		border-radius: 50%;
		background: #4f7df3;
		margin-right: 9rpx;
		flex-shrink: 0;
		animation: course-dot-breathe 2.6s ease-in-out infinite;
	}

	.focus-label {
		font-size: 22rpx;
		color: #697792;
		font-weight: 700;
		letter-spacing: 1rpx;
	}

	.focus-title {
		display: block;
		margin-top: 20rpx;
		font-size: 36rpx;
		line-height: 1.32;
		font-weight: 700;
		color: #171b24;
		letter-spacing: -0.5rpx;
	}

	.focus-knowledge {
		display: block;
		margin-top: 10rpx;
		font-size: 26rpx;
		line-height: 1.5;
		color: #6b7689;
	}

	.progress-panel {
		margin-top: 24rpx;
		padding: 17rpx 20rpx 19rpx;
		border: 2rpx solid rgba(86, 119, 190, 0.09);
		border-radius: 20rpx;
		background: rgba(255, 255, 255, 0.66);
		box-shadow: inset 0 -8rpx 22rpx rgba(70, 104, 174, 0.025);
	}

	.progress-heading {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 20rpx;
	}

	.progress-label {
		font-size: 20rpx;
		font-weight: 700;
		color: #7a8598;
		letter-spacing: 1rpx;
	}

	.progress-track {
		height: 12rpx;
		margin-top: 12rpx;
		border-radius: 999rpx;
		background: rgba(103, 119, 148, 0.14);
		overflow: hidden;
		box-shadow: inset 0 2rpx 5rpx rgba(52, 69, 103, 0.08);
	}

	.progress-fill {
		position: relative;
		overflow: hidden;
		height: 100%;
		border-radius: 999rpx;
		background: linear-gradient(90deg, #5d7ff0 0%, #5b9ee2 48%, #45b58d 100%);
		box-shadow: 0 4rpx 12rpx rgba(72, 132, 191, 0.22);
		transition: width 0.55s cubic-bezier(0.22, 1, 0.36, 1);
	}

	.progress-glint {
		position: absolute;
		inset: 1rpx 7rpx auto;
		height: 3rpx;
		border-radius: 999rpx;
		background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.72), transparent);
		opacity: 0.66;
	}

	.progress-value {
		font-size: 28rpx;
		font-weight: 700;
		line-height: 1;
		color: #355baf;
		text-align: right;
		font-variant-numeric: tabular-nums;
	}

	.route-inline {
		display: flex;
		align-items: center;
		gap: 14rpx;
		margin-top: 18rpx;
		padding: 18rpx;
		border: 2rpx solid rgba(79, 125, 243, 0.09);
		border-radius: 20rpx;
		background: linear-gradient(105deg, rgba(246, 249, 255, 0.88), rgba(245, 251, 249, 0.84));
		box-shadow: inset 0 2rpx 0 rgba(255, 255, 255, 0.74);
		transition: transform 0.18s ease, background-color 0.18s ease, box-shadow 0.18s ease;
		cursor: pointer;
	}

	.route-inline:active,
	.route-inline-active {
		transform: scale(0.985);
		background: linear-gradient(105deg, rgba(239, 244, 255, 0.94), rgba(237, 248, 244, 0.92));
		box-shadow: inset 0 2rpx 8rpx rgba(69, 94, 147, 0.06);
	}

	.route-symbol {
		position: relative;
		width: 58rpx;
		height: 58rpx;
		border: 2rpx solid rgba(83, 124, 220, 0.12);
		border-radius: 20rpx;
		background: linear-gradient(145deg, rgba(93, 127, 240, 0.14), rgba(69, 181, 141, 0.12));
		box-shadow: 0 8rpx 18rpx rgba(63, 96, 164, 0.08);
		flex-shrink: 0;
	}

	.route-symbol-line {
		position: absolute;
		left: 15rpx;
		top: 28rpx;
		width: 29rpx;
		height: 3rpx;
		border-radius: 999rpx;
		background: linear-gradient(90deg, #5f82ea, #4bae8b);
		transform: rotate(-24deg);
	}

	.route-symbol-dot {
		position: absolute;
		width: 9rpx;
		height: 9rpx;
		border: 3rpx solid rgba(255, 255, 255, 0.92);
		border-radius: 50%;
		box-shadow: 0 3rpx 8rpx rgba(56, 85, 146, 0.16);
	}

	.route-symbol-dot-start {
		left: 11rpx;
		bottom: 12rpx;
		background: #5f82ea;
	}

	.route-symbol-dot-end {
		right: 10rpx;
		top: 11rpx;
		background: #4bae8b;
	}

	.route-copy {
		flex: 1;
		min-width: 0;
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 5rpx;
	}

	.route-title {
		font-size: 22rpx;
		font-weight: 700;
		color: #2c3442;
		line-height: 1.35;
	}

	.route-range {
		font-size: 20rpx;
		color: #8993a3;
		font-variant-numeric: tabular-nums;
	}

	.route-action {
		display: flex;
		align-items: center;
		gap: 8rpx;
		flex-shrink: 0;
	}

	.route-progress-label {
		font-size: 20rpx;
		font-weight: 700;
		line-height: 1;
		color: #516996;
		padding: 9rpx 12rpx;
		border: 1rpx solid rgba(79, 125, 243, 0.16);
		border-radius: 999rpx;
		background: linear-gradient(135deg, rgba(79, 125, 243, 0.1), rgba(66, 167, 122, 0.09));
		white-space: nowrap;
		flex-shrink: 0;
		font-variant-numeric: tabular-nums;
	}

	.route-arrow {
		width: 40rpx;
		height: 40rpx;
		border: 2rpx solid rgba(83, 113, 176, 0.09);
		border-radius: 16rpx;
		background: rgba(255, 255, 255, 0.72);
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		transition: transform 0.18s ease;
	}

	.route-inline:active .route-arrow,
	.route-inline-active .route-arrow {
		transform: translateX(2rpx);
	}

	@keyframes focus-card-enter {
		from {
			opacity: 0;
			transform: translateY(10rpx);
		}
		to {
			opacity: 1;
			transform: translateY(0);
		}
	}

	@keyframes course-dot-breathe {
		0%, 100% {
			box-shadow: 0 0 0 0 rgba(79, 125, 243, 0.2);
		}
		50% {
			box-shadow: 0 0 0 7rpx rgba(79, 125, 243, 0);
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.focus-card,
		.course-dot {
			animation: none;
		}

		.progress-fill,
		.route-inline,
		.route-arrow {
			transition: none;
		}
	}

	@media screen and (max-width: 360px) {
		.focus-card {
			padding-right: 26rpx;
			padding-left: 26rpx;
		}

		.route-inline {
			gap: 11rpx;
			padding: 16rpx;
			flex-wrap: wrap;
		}

		.route-symbol {
			width: 52rpx;
			height: 52rpx;
		}

		.route-progress-label {
			padding-right: 10rpx;
			padding-left: 10rpx;
		}

		.route-action {
			width: 100%;
			justify-content: flex-end;
			margin-top: 2rpx;
		}
	}

	.task-card {
		position: relative;
		isolation: isolate;
		overflow: hidden;
		margin-top: 24rpx;
		padding: 32rpx;
		border: 2rpx solid rgba(99, 139, 224, 0.16);
		border-radius: 28rpx;
		background:
			linear-gradient(145deg, rgba(98, 139, 232, 0.11), transparent 44%),
			linear-gradient(325deg, rgba(76, 183, 139, 0.1), transparent 40%),
			#ffffff;
		box-shadow:
			0 18rpx 44rpx rgba(50, 72, 112, 0.08),
			inset 0 -18rpx 32rpx rgba(112, 157, 244, 0.035);
	}

	.task-card::before {
		content: "";
		position: absolute;
		z-index: 1;
		pointer-events: none;
		top: 0;
		left: -55%;
		width: 42%;
		height: 3rpx;
		background: linear-gradient(90deg, transparent, #78a6ff, #70d3ad, transparent);
		animation: task-border-glow 5.5s linear infinite;
	}

	@keyframes task-border-glow {
		to {
			left: 115%;
		}
	}

	.section-head {
		align-items: flex-start;
		margin-bottom: 24rpx;
	}

	.section-title {
		display: block;
		font-size: 32rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.section-subtitle {
		display: block;
		margin-top: 6rpx;
		font-size: 22rpx;
		color: #7e899a;
	}

	.task-progress-chip {
		min-width: 70rpx;
		padding: 8rpx 14rpx;
		border-radius: 999rpx;
		background: #eaf0ff;
		border: 2rpx solid rgba(79, 125, 243, 0.14);
		color: #4f72c4;
		font-size: 20rpx;
		font-weight: 700;
		text-align: center;
	}

	.task-item {
		display: flex;
		align-items: flex-start;
		gap: 16rpx;
		padding: 19rpx 0;
		border-top: 2rpx solid rgba(84, 112, 158, 0.09);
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
		transition: background-color 0.18s, border-color 0.18s, box-shadow 0.18s;
	}

	.task-check.done {
		background: #55c7cd;
		border-color: #55c7cd;
		box-shadow: 0 7rpx 16rpx rgba(63, 172, 181, 0.22);
	}

	.task-copy {
		flex: 1;
		min-width: 0;
	}

	.task-title {
		display: block;
		font-size: 26rpx;
		font-weight: 700;
		color: #29313d;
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
		color: #8a93a3;
	}

	.task-time {
		font-size: 20rpx;
		color: #8791a0;
		flex-shrink: 0;
	}

	.record-entry {
		display: flex;
		align-items: center;
		gap: 18rpx;
		margin-top: 18rpx;
		padding: 20rpx 22rpx;
		border: 2rpx solid rgba(91, 139, 225, 0.16);
		border-radius: 20rpx;
		background: linear-gradient(100deg, #e9f0ff 0%, #edf8fa 54%, #e7f7ef 100%);
		box-shadow:
			inset 0 -10rpx 24rpx rgba(255, 255, 255, 0.28),
			0 10rpx 24rpx rgba(54, 91, 148, 0.08);
	}

	.record-icon {
		width: 62rpx;
		height: 62rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		background: rgba(255, 255, 255, 0.72);
	}

	.record-icon.completed {
		background: #e0f3e9;
	}

	.record-copy {
		flex: 1;
		min-width: 0;
	}

	.record-title-row {
		display: flex;
		align-items: center;
		gap: 12rpx;
	}

	.record-title {
		font-size: 28rpx;
		font-weight: 700;
		color: #2c3b52;
	}

	.record-status {
		padding: 4rpx 11rpx;
		border-radius: 999rpx;
		background: rgba(255, 255, 255, 0.68);
		color: #66758a;
		font-size: 20rpx;
		font-weight: 700;
	}

	.record-status.completed {
		background: #daf1e5;
		color: #32835f;
	}

	.record-summary {
		display: block;
		margin-top: 6rpx;
		font-size: 20rpx;
		line-height: 1.4;
		color: #718096;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.assessment-entry {
		display: flex;
		align-items: center;
		gap: 16rpx;
		margin-top: 18rpx;
		padding: 18rpx 20rpx;
		border-radius: 20rpx;
		background: #f7f9fc;
		border: 2rpx solid rgba(89, 111, 151, 0.12);
	}

	.assessment-entry.attached {
		border-bottom-color: transparent;
		border-radius: 20rpx 20rpx 0 0;
	}

	.assessment-icon {
		width: 56rpx;
		height: 56rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #eaf0ff;
		flex-shrink: 0;
	}

	.assessment-copy {
		flex: 1;
		min-width: 0;
	}

	.assessment-title {
		display: block;
		font-size: 26rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.assessment-subtitle {
		display: block;
		margin-top: 5rpx;
		font-size: 20rpx;
		line-height: 1.35;
		color: #78859a;
	}

	.assessment-button {
		min-width: 128rpx;
		padding: 14rpx 18rpx;
		border-radius: 20rpx;
		background: #1a1a1a;
		color: #ffffff;
		font-size: 22rpx;
		font-weight: 700;
		text-align: center;
		flex-shrink: 0;
		box-shadow: 0 10rpx 22rpx rgba(32, 36, 44, 0.14);
	}

	.assessment-button.disabled {
		opacity: 0.62;
	}

	.assessment-result {
		position: relative;
		margin-top: 18rpx;
		padding: 22rpx;
		border-radius: 24rpx;
		background: #ffffff;
		border: 2rpx solid rgba(79, 125, 243, 0.12);
		box-shadow: inset 0 -12rpx 24rpx rgba(80, 126, 191, 0.035);
	}

	.assessment-result.attached {
		margin-top: 0;
		border-top: 0;
		border-radius: 0 0 20rpx 20rpx;
		background: #ffffff;
	}

	.assessment-card {
		overflow: hidden;
		margin-top: 24rpx;
		border-color: rgba(99, 139, 224, 0.16);
		box-shadow: 0 18rpx 44rpx rgba(50, 72, 112, 0.08);
	}

	.assessment-card .assessment-entry {
		margin-top: 0;
		padding: 24rpx 28rpx;
		border: 0;
		border-radius: 0;
		background: linear-gradient(135deg, #f7f9ff 0%, #fbfcff 54%, #f4fbf8 100%);
	}

	.assessment-card .assessment-entry.attached {
		border-radius: 0;
	}

	.assessment-card .assessment-result {
		margin-top: 0;
		padding: 24rpx 28rpx 30rpx;
		border: 0;
		border-top: 2rpx solid rgba(82, 105, 141, 0.08);
		border-radius: 0;
		box-shadow: none;
	}

	.assessment-card .assessment-result.attached {
		border-top: 2rpx solid rgba(82, 105, 141, 0.08);
		border-radius: 0;
	}

	.assessment-result-head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 18rpx;
		margin-bottom: 14rpx;
	}

	.assessment-result-label {
		display: block;
		font-size: 20rpx;
		color: #8490a3;
	}

	.assessment-result-level {
		display: block;
		margin-top: 5rpx;
		font-size: 30rpx;
		font-weight: 700;
		color: #1a1a1a;
		line-height: 1.2;
	}

	.assessment-score {
		display: flex;
		align-items: flex-end;
		gap: 3rpx;
		color: #4f7df3;
		flex-shrink: 0;
	}

	.assessment-score-number {
		font-size: 40rpx;
		font-weight: 700;
		line-height: 1;
	}

	.assessment-score-unit {
		font-size: 20rpx;
		font-weight: 700;
		margin-bottom: 5rpx;
	}

	.assessment-comment,
	.assessment-encouragement {
		display: block;
		font-size: 22rpx;
		line-height: 1.55;
		color: #4f5b6e;
	}

	.assessment-group {
		margin-top: 14rpx;
		padding-top: 14rpx;
		border-top: 2rpx solid rgba(82, 105, 141, 0.08);
	}

	.assessment-group-title {
		display: block;
		font-size: 20rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.assessment-group-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 18rpx;
		margin-bottom: 6rpx;
	}

	.assessment-toggle {
		font-size: 20rpx;
		font-weight: 700;
		color: #4f7df3;
		flex-shrink: 0;
	}

	.assessment-group-text {
		display: block;
		font-size: 22rpx;
		line-height: 1.5;
		color: #657286;
	}

	.assessment-encouragement {
		margin-top: 14rpx;
		color: #2f7b62;
		font-weight: 700;
	}

	.tweet-card {
		margin-top: 24rpx;
		padding: 28rpx;
		border-color: rgba(197, 106, 29, 0.14);
		background: linear-gradient(135deg, #fffaf1 0%, #ffffff 52%, #f2fbff 100%);
	}

	.tweet-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 16rpx;
		margin-bottom: 20rpx;
	}

	.tweet-copy {
		flex: 1;
		min-width: 0;
		display: flex;
		align-items: baseline;
		gap: 14rpx;
	}

	.tweet-title {
		font-size: 28rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.tweet-subtitle {
		font-size: 20rpx;
		color: #7b8797;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.tweet-refresh {
		width: 58rpx;
		height: 58rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #eef4ff;
		border: 2rpx solid rgba(79, 125, 243, 0.12);
		flex-shrink: 0;
	}

	.tweet-refresh.disabled {
		opacity: 0.55;
	}

	.tweet-refresh.spinning :deep(.u-icon) {
		animation: tweet-refresh-spin 0.7s linear infinite;
	}

	@keyframes tweet-refresh-spin {
		to { transform: rotate(360deg); }
	}

	.tweet-list {
		display: flex;
		flex-direction: column;
		gap: 16rpx;
	}

	.tweet-item {
		display: flex;
		align-items: center;
		gap: 16rpx;
		padding: 14rpx;
		border-radius: 20rpx;
		background: rgba(255, 255, 255, 0.78);
		border: 2rpx solid rgba(89, 111, 151, 0.08);
	}

	.tweet-cover {
		width: 118rpx;
		height: 78rpx;
		border-radius: 16rpx;
		background: linear-gradient(135deg, #eef4ff, #fff0dd);
		flex-shrink: 0;
	}

	.tweet-item-title {
		flex: 1;
		min-width: 0;
		font-size: 22rpx;
		font-weight: 700;
		line-height: 1.42;
		color: #1a1a1a;
	}

	.tweet-reminder {
		padding: 22rpx;
		border-radius: 20rpx;
		background: rgba(255, 255, 255, 0.78);
		border: 2rpx solid rgba(89, 111, 151, 0.08);
	}

	.tweet-reminder-title {
		display: block;
		font-size: 22rpx;
		font-weight: 700;
		color: #1a1a1a;
		margin-bottom: 8rpx;
	}

	.tweet-reminder-text {
		display: block;
		font-size: 22rpx;
		line-height: 1.5;
		color: #667287;
	}


/* 电脑与平板：内容列居中，时段装饰仍铺满整屏 */
.header, .state-card, .no-plan-card, .guest-card, .focus-card, .task-card, .assessment-card, .tweet-card, .app-copyright { @include a3-desktop(880px); }
.plan-study-button { margin: 12rpx 0; width: fit-content; color: #fff; background: #5268c7; font-size: 26rpx; }
.live-project{display:flex; flex-direction:column;gap:12rpx;padding:30rpx;margin-bottom:22rpx;background:white;border-radius:28rpx;}
</style>

<style scoped>
/* 每日计划横滑卡片：单份直接全宽，多份整卡横向滑动并吸附，一屏完整展示一张 */
.plan-swipe-hint{margin:12rpx 0 4rpx;padding:0 8rpx;font-size:22rpx;color:#627594}
.plan-single-wrap{width:100%;max-width:880px;margin:16rpx auto 4rpx}
.plan-scroll{width:100%;max-width:880px;margin:12rpx auto 4rpx;padding:6rpx 0 18rpx;box-sizing:border-box;scroll-snap-type:x mandatory;-webkit-overflow-scrolling:touch;touch-action:auto}
.plan-scroll :deep(.uni-scroll-view){scroll-snap-type:x mandatory;-webkit-overflow-scrolling:touch;touch-action:auto}
.plan-cards-track{display:flex;align-items:flex-start;gap:0;width:100%;box-sizing:border-box}
.plan-cards-track--multi{flex-direction:row;width:100%}
.plan-card{display:flex;flex-direction:column;width:100%;flex:0 0 100%;margin-right:0;white-space:normal;box-sizing:border-box;scroll-snap-align:start;scroll-snap-stop:always}
.plan-card--single{width:100%;flex:1 1 auto}
.plan-card .course-pill{max-width:100%;border-radius:20rpx}
.plan-card .course-pill text{white-space:normal;overflow:visible;text-overflow:clip;overflow-wrap:anywhere;line-height:1.35}
.plan-card .focus-title,.plan-card .focus-knowledge,.plan-card .task-title,.plan-card .task-desc{white-space:normal;overflow-wrap:anywhere}
.plan-card-footer{margin-top:auto;display:flex;flex-direction:column}
.plan-pager{display:flex;align-items:center;justify-content:center;gap:20rpx;margin:6rpx auto 18rpx;max-width:880px}
.plan-pager-btn{margin:0;padding:4rpx 20rpx;min-height:32px;border-radius:999rpx;background:rgba(255,255,255,.85);border:1px solid rgba(82,104,199,.18);color:#3b56a6;font-size:22rpx;font-weight:600;line-height:2}
.plan-pager-btn::after{border:0}
.plan-pager-btn[disabled]{opacity:.4}
.plan-pager-dots{display:flex;align-items:center;gap:12rpx}
.plan-pager-dot{width:14rpx;height:14rpx;border-radius:999rpx;background:rgba(82,104,199,.24);transition:all .2s ease;cursor:pointer}
.plan-pager-dot.active{width:34rpx;background:#4f68c8}
.plan-identity{display:flex;flex-wrap:wrap;align-items:center;gap:10rpx;min-width:0;flex:1}
.phase-pill{padding:4rpx 14rpx;border-radius:999rpx;background:rgba(47,143,136,.12);color:#247b74;font-size:21rpx;font-weight:600;max-width:100%;white-space:normal;overflow-wrap:anywhere}
.date-pill{padding:4rpx 12rpx;border-radius:999rpx;background:rgba(99,115,142,.1);color:#50607a;font-size:21rpx;font-weight:500}
.card-counter{flex-shrink:0;padding:4rpx 12rpx;border-radius:999rpx;background:rgba(79,125,243,.1);color:#4663b8;font-size:21rpx;font-weight:600;font-variant-numeric:tabular-nums}
.plan-items-list{margin-top:12rpx}
.task-check.skipped{background:#f3f4f6;border-color:#cbd5e1}
.task-skip-mark{font-size:18rpx;color:#64748b;font-weight:600}
.task-status-tag{padding:2rpx 10rpx;border-radius:999rpx;background:#f3f4f6;color:#64748b;font-size:20rpx}
.task-actions{display:flex;align-items:center;gap:10rpx;flex-shrink:0}
.task-open-link{padding:4rpx 14rpx;border-radius:999rpx;background:#edf2fb;color:#3d58a8;font-size:21rpx;font-weight:600}
.card-assess-row{display:flex;align-items:center;justify-content:space-between;gap:12rpx;margin-top:14rpx;padding:12rpx 16rpx;border-radius:14rpx;background:rgba(244,247,252,.9);font-size:22rpx;color:#465672}
.card-assess-label{font-weight:600}
.card-assess-mins{color:#5e6f8c;font-variant-numeric:tabular-nums}
.card-load-error{display:flex;align-items:center;justify-content:space-between;gap:12rpx;margin-top:14rpx;padding:14rpx 18rpx;border-radius:14rpx;background:#fff4f2;border:1rpx solid #f5cdc6}
.card-load-error-text{font-size:23rpx;color:#a03828}
.plan-card-actions{display:flex;flex-wrap:wrap;gap:14rpx;margin:16rpx 0 10rpx}
.plan-practice-button{margin:12rpx 0;width:fit-content;color:#354f9c;background:#eaf0fd;font-size:26rpx}
.today-summary-bar{display:flex;align-items:center;justify-content:space-between;gap:16rpx;margin:12rpx auto 6rpx;max-width:880px;width:100%;padding:14rpx 22rpx;border-radius:18rpx;background:rgba(255,255,255,.78);border:1rpx solid rgba(57,82,105,.08);box-sizing:border-box}
.today-summary-text{font-size:24rpx;font-weight:600;color:#273449}
.today-summary-link{font-size:23rpx;font-weight:600;color:#4f7df3;flex-shrink:0;cursor:pointer}
.plan-study-button--full{width:100%;margin:16rpx 0 0;min-height:44px;border-radius:18rpx;display:flex;align-items:center;justify-content:center}
.plan-card-links{display:flex;align-items:center;justify-content:center;gap:18rpx;margin-top:14rpx;padding-top:10rpx;border-top:1rpx solid rgba(57,82,105,.08)}
.plan-inline-link{font-size:23rpx;color:#5a6b88;padding:6rpx 8rpx;cursor:pointer}
.plan-inline-sep{font-size:22rpx;color:#b8c2d2}
</style>
