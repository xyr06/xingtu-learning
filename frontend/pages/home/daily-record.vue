<template>
	<view class="page-container a3-state-page">
		<TimeBackground />
		<view class="custom-nav">
			<view class="nav-side nav-back" hover-class="nav-back--pressed" @click="goBack">
				<up-icon name="arrow-left" size="22" color="#1a1a1a"></up-icon>
			</view>
			<text class="nav-title">学习记录</text>
			<view class="nav-side"></view>
		</view>
		<view v-if="loading" class="loading-state a3-full-page-state">
			<view class="loading-content">
				<view class="newtons-cradle">
					<view class="newtons-cradle__dot"></view>
					<view class="newtons-cradle__dot"></view>
					<view class="newtons-cradle__dot"></view>
					<view class="newtons-cradle__dot"></view>
				</view>
				<text class="state-title">正在整理学习记录</text>
				<text class="state-desc">正在同步学习路径中的每日数据。</text>
				<text class="state-hint">请稍等，马上为你呈现今天的学习进度</text>
			</view>
		</view>

		<view v-else-if="!dailyPlans.length" class="state-card a3-full-page-state">
			<text class="state-title">还没有每日计划</text>
			<text class="state-desc">生成学习路径后，每天的计划与记录会在这里汇总。</text>
		</view>

		<template v-else>
			<view class="calendar-panel">
				<view class="calendar-heading">
					<view>
						<text class="calendar-month">{{ selectedMonthText }}</text>
					</view>
					<view class="calendar-actions">
						<text class="today-action" :class="{ disabled: selectedDate === todayDate }"
							@click="selectDate(todayDate)">回到今天</text>
						<view class="calendar-button" @click="calendarVisible = true">
							<up-icon name="calendar" size="19" color="#3568d4"></up-icon>
						</view>
					</view>
				</view>

				<scroll-view class="date-scroll" scroll-x :scroll-left="calendarScrollLeft"
					:show-scrollbar="false" enhanced>
					<view class="date-list">
						<view v-for="day in calendarDays" :id="day.anchor" :key="day.date" class="date-item"
							:class="{ active: day.date === selectedDate, today: day.isToday }"
							@click="selectDate(day.date)">
							<text class="date-week">{{ day.weekday }}</text>
							<text class="date-number">{{ day.day }}</text>
							<view class="date-marker" :class="{ planned: day.hasPlan, recorded: day.hasRecord }"></view>
						</view>
					</view>
				</scroll-view>

			</view>

			<view v-if="!selectedPlan" class="empty-day-card">
				<text class="empty-emoji">☕</text>
				<text class="empty-day-title">当天没有计划和记录哦</text>
				<text class="empty-day-desc">请继续专注于今天和接下来的学习安排，稳稳地向目标前进。</text>
				<view v-if="selectedDate !== todayDate" class="empty-day-action" @click="selectDate(todayDate)">
					回到今天
				</view>
			</view>

			<view v-if="selectedPlan" class="overview-card">
				<view class="overview-top">
					<view class="overview-copy">
						<text class="eyebrow">当日主题</text>
						<text class="overview-title">{{ selectedPlan.title }}</text>
					</view>
					<view class="progress-badge">{{ selectedCompletionRate }}%</view>
				</view>

				<view class="knowledge-line">
					<view class="knowledge-icon">
						<up-icon name="bookmark" size="17" color="#3568d4"></up-icon>
					</view>
					<view class="knowledge-copy">
						<text class="meta-label">核心知识点</text>
						<text class="knowledge-text">{{ selectedPlan.knowledgePoint || '暂无知识点说明' }}</text>
					</view>
				</view>

				<view class="metric-row">
					<view class="metric-item">
						<text class="metric-value">{{ selectedPlan.tasks.length }}</text>
						<text class="metric-label">任务</text>
					</view>
					<view class="metric-divider"></view>
					<view class="metric-item">
						<text class="metric-value">{{ selectedPlan.estimatedMinutes }}</text>
						<text class="metric-label">预计分钟</text>
					</view>
					<view class="metric-divider"></view>
					<view class="metric-item">
						<text class="metric-value">{{ selectedPlan.actualMinutes || '--' }}</text>
						<text class="metric-label">实际分钟</text>
					</view>
				</view>

				<view class="progress-track">
					<view class="progress-fill" :style="{ width: `${selectedCompletionRate}%` }"></view>
				</view>

				<button v-if="selectedPlan.dailyPlanId" class="study-day-entry-btn" @click="openSelectedStudyDay()">
					打开当天学习
				</button>
			</view>

			<view v-if="selectedPlan" class="content-section task-section">
				<view class="section-heading">
					<view>
						<text class="section-title">计划与完成</text>
						<text class="section-subtitle">当天安排的学习任务</text>
					</view>
					<text class="section-count">{{ completedTaskCount }}/{{ selectedPlan.tasks.length }}</text>
				</view>

				<view v-for="(task, index) in selectedPlan.tasks" :key="index" class="task-row">
					<view class="task-index">{{ index + 1 }}</view>
					<view class="task-copy">
						<text class="task-title" :class="{ done: isTaskCompleted(index) }">{{ task.title }}</text>
						<text v-if="task.description" class="task-desc">{{ task.description }}</text>
					</view>
					<text v-if="task.estimatedMinutes" class="task-time">{{ task.estimatedMinutes }}m</text>
					<text v-if="selectedPlan.dailyPlanId" class="task-study-link"
						@click.stop="openSelectedStudyDay(task.itemId || String(index))">学习</text>
					<view v-if="isTaskCompleted(index) || isPastDate" class="task-result"
						:class="{ done: isTaskCompleted(index), missed: isPastDate && !isTaskCompleted(index) }">
						<up-icon v-if="isTaskCompleted(index)" name="checkmark" size="12" color="#fff"></up-icon>
						<up-icon v-else name="close" size="12" color="#fff"></up-icon>
					</view>
				</view>

				<view v-if="selectedPlan.expectedOutcome" class="outcome-row">
					<up-icon name="checkmark-circle" size="17" color="#42a77a"></up-icon>
					<view>
						<text class="meta-label">预期成果</text>
						<text class="outcome-text">{{ selectedPlan.expectedOutcome }}</text>
					</view>
				</view>
			</view>

			<view v-if="selectedPlan" class="content-section archive-section">
				<view class="section-heading">
					<view>
						<text class="section-title">学习沉淀</text>
						<text class="section-subtitle">把当天留下的内容集中起来</text>
					</view>
				</view>

				<view class="archive-row" @click="goToNotes">
					<view class="archive-icon note">
						<up-icon name="file-text" size="18" color="#8a63d2"></up-icon>
					</view>
					<view class="archive-copy">
						<text class="archive-title">知识点与学习笔记</text>
						<text class="archive-value">{{ selectedPlan.knowledgePoint || '整理当天知识点与笔记' }}</text>
					</view>
					<view class="archive-action">
						<text>{{ noteCount }} 条</text>
						<up-icon name="arrow-right" size="14" color="#8a93a3"></up-icon>
					</view>
				</view>

				<view class="archive-row" @click="goToMistakes">
					<view class="archive-icon mistake">
						<up-icon name="edit-pen" size="18" color="#d17b43"></up-icon>
					</view>
					<view class="archive-copy">
						<text class="archive-title">错题整理</text>
						<text class="archive-empty">{{ mistakeCount ? `已记录 ${mistakeCount} 道错题` : '暂无错题' }}</text>
					</view>
					<view class="archive-action">
						<text>{{ mistakeCount }} 题</text>
						<up-icon name="arrow-right" size="14" color="#8a93a3"></up-icon>
					</view>
				</view>
			</view>

			<view v-if="selectedPlan" class="content-section record-section">
				<view class="section-heading record-heading">
					<view class="record-heading-copy">
						<text class="section-title">{{ isFutureDate ? '学习记录' : '记录这一天' }}</text>
						<text class="section-subtitle">{{ recordSectionSubtitle }}</text>
					</view>
					<view v-if="!isFutureDate" class="record-edit-button"
						:class="{ active: isFeedbackEditing }" hover-class="record-edit-button--pressed"
						@click="startFeedbackEditing">
						<up-icon name="edit-pen" size="18" :color="isFeedbackEditing ? '#ffffff' : '#526ed2'"></up-icon>
					</view>
				</view>

				<view v-if="isFutureDate" class="future-state">
					<view class="future-icon">
						<up-icon name="clock" size="22" color="#7c8798"></up-icon>
					</view>
					<view>
						<text class="future-title">计划还未开始</text>
						<text class="future-desc">到 {{ selectedDateShortText }} 后即可填写学习记录</text>
					</view>
				</view>

				<template v-else>
					<view class="record-form">
					<view class="form-block first">
						<view class="form-label-row">
							<view class="form-label-icon time">
								<up-icon name="clock" size="17" color="#4f7df3"></up-icon>
							</view>
							<view class="form-label-copy">
								<text class="form-label">实际投入</text>
								<text class="form-hint">记录今天专注学习的时间</text>
							</view>
						</view>
						<view class="minutes-input">
						<view class="step-button" hover-class="step-button--pressed" @click="adjustMinutes(-10)">
								<up-icon name="minus" size="16" color="#1a1a1a"></up-icon>
							</view>
							<view class="minutes-display">
								<text class="minutes-value">{{ form.actualMinutes }}</text>
								<text class="minutes-unit">分钟</text>
							</view>
						<view class="step-button" hover-class="step-button--pressed" @click="adjustMinutes(10)">
								<up-icon name="plus" size="16" color="#1a1a1a"></up-icon>
							</view>
						</view>
					</view>

					<view class="form-block">
						<view class="form-label-row">
							<view class="form-label-icon quality">
								<up-icon name="checkmark-circle" size="17" color="#36a474"></up-icon>
							</view>
							<view class="form-label-copy">
								<text class="form-label">完成感受</text>
								<text class="form-hint">今天的计划完成得怎么样</text>
							</view>
						</view>
						<view class="option-row">
						<view v-for="item in qualityOptions" :key="item.value" class="option-chip"
							:class="{ active: form.quality === item.value }"
							hover-class="option-chip--pressed" @click="selectQuality(item.value)">
								<text class="option-label">{{ item.label }}</text>
								<view v-if="form.quality === item.value" class="option-selected">
									<up-icon name="checkmark" size="9" color="#4f7df3"></up-icon>
								</view>
							</view>
						</view>
					</view>

					<view class="form-block">
						<view class="form-label-row">
							<view class="form-label-icon difficulty">
								<up-icon name="level" size="17" color="#e4883e"></up-icon>
							</view>
							<view class="form-label-copy">
								<text class="form-label">主观难度</text>
								<text class="form-hint">选择最符合今天体验的难度</text>
							</view>
						</view>
						<view class="option-row">
						<view v-for="item in difficultyOptions" :key="item.value" class="option-chip"
							:class="{ active: form.difficulty === item.value }"
							hover-class="option-chip--pressed" @click="selectDifficulty(item.value)">
								<text class="option-label">{{ item.label }}</text>
								<view v-if="form.difficulty === item.value" class="option-selected">
									<up-icon name="checkmark" size="9" color="#4f7df3"></up-icon>
								</view>
							</view>
						</view>
					</view>

					<view class="form-block">
						<view class="form-label-row">
							<view class="form-label-icon feedback">
								<up-icon name="edit-pen" size="17" color="#8a63d2"></up-icon>
							</view>
							<view class="form-label-copy">
								<text class="form-label">学习感受</text>
								<text class="form-hint">留下一点复盘，帮助后续调整</text>
							</view>
							<view v-if="isFeedbackEditing" class="feedback-editing-badge">
								<view class="feedback-editing-dot"></view>
								<text>可输入</text>
							</view>
						</view>
						<view class="feedback-field" :class="{ editing: isFeedbackEditing }">
						<textarea v-model="form.feedback" class="feedback-input" :class="{ 'is-readonly': !isFeedbackEditing }"
							:disabled="!isFeedbackEditing" maxlength="500" auto-height
							placeholder="哪些已经掌握？哪里还需要继续练习？"
							placeholder-style="color: #a4adbc;" />
							<text class="character-count">{{ form.feedback.length }}/500</text>
						</view>
					</view>

					<view v-if="hasRecordChanges" class="record-bottom-save"
						:class="{ disabled: submitting }" hover-class="record-bottom-save--pressed"
						@click="submitFeedback">
						<view class="record-bottom-save-icon">
							<up-icon :name="submitting ? 'reload' : 'checkmark'" size="18" color="#ffffff"></up-icon>
						</view>
						<view class="record-bottom-save-copy">
							<text class="record-bottom-save-title">{{ submitting ? '正在保存' : '保存本次修改' }}</text>
							<text class="record-bottom-save-hint">已检测到学习记录发生变化</text>
						</view>
						<up-icon name="arrow-right" size="16" color="rgba(255,255,255,.8)"></up-icon>
					</view>
					</view>

				</template>
			</view>
		</template>

		<up-calendar :show="calendarVisible" mode="single" color="#4f7df3" title="选择记录日期"
			:defaultDate="selectedDate" :minDate="calendarMinDate" :maxDate="calendarMaxDate"
			:monthNum="25" :showMark="false" :closeOnClickOverlay="true"
			@confirm="handleCalendarConfirm" @close="calendarVisible = false"></up-calendar>
	</view>
</template>

<script setup>
	import {
		computed,
		nextTick,
		reactive,
		ref
	} from 'vue';
	import {
		onLoad,
		onShow
	} from '@dcloudio/uni-app';
	import {
		getCurrentLearningPathApi,
		submitDailyPlanFeedbackApi
	} from '@/api/path.js';
	import {
		getMistakeRecordsApi,
		getStudyNotesApi
	} from '@/api/learning-record.js';
	import TimeBackground from '@/components/TimeBackground.vue';
	import { openStudyDay } from '@/utils/studyDayNav.js';

	const loading = ref(false);
	const submitting = ref(false);
	const isFeedbackEditing = ref(false);
	const initialFormSnapshot = ref('');
	const pathData = ref({});
	const selectedDate = ref('');
	const calendarScrollLeft = ref(0);
	const routeCompletionRate = ref(null);
	const calendarVisible = ref(false);
	const noteCount = ref(0);
	const mistakeCount = ref(0);
	const todayDate = formatDate(new Date());
	const calendarMinDate = shiftDate(todayDate, -365);
	const calendarMaxDate = shiftDate(todayDate, 365);
	const routeCompletedTaskIndexes = ref(null);
	let recordsRequest = null;
	let lastRecordsLoadAt = 0;
	const LOAD_DEDUP_MS = 1500;

	const form = reactive({
		actualMinutes: 0,
		quality: '',
		difficulty: '',
		feedback: ''
	});
	const buildFormSnapshot = () => JSON.stringify({
		actualMinutes: Number(form.actualMinutes || 0),
		quality: String(form.quality || ''),
		difficulty: String(form.difficulty || ''),
		feedback: String(form.feedback || '').trim()
	});
	const rememberFormSnapshot = () => {
		initialFormSnapshot.value = buildFormSnapshot();
	};
	const hasRecordChanges = computed(() => buildFormSnapshot() !== initialFormSnapshot.value);

	const qualityOptions = [
		{ label: '完成得不错', value: 'great' },
		{ label: '正常完成', value: 'normal' },
		{ label: '有些勉强', value: 'rough' }
	];
	const difficultyOptions = [
		{ label: '简单', value: 'easy' },
		{ label: '适中', value: 'normal' },
		{ label: '偏难', value: 'hard' }
	];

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

	const normalizePlan = (plan = {}) => ({
		...plan,
		dailyPlanId: plan.dailyPlanId || plan.id,
		date: plan.date || plan.planDate || '',
		title: plan.title || '暂无计划',
		knowledgePoint: plan.knowledgePoint || '',
		tasks: normalizeTasks(plan.tasks),
		estimatedMinutes: Number(plan.estimatedMinutes || 0),
		expectedOutcome: plan.expectedOutcome || '',
		status: plan.status || 'todo',
		completionRate: Number(plan.completionRate || 0),
		completedTaskIndexes: Array.isArray(plan.completedTaskIndexes) ? plan.completedTaskIndexes : [],
		feedbackId: plan.feedbackId || null,
		quality: plan.quality || '',
		difficulty: plan.difficulty || '',
		actualMinutes: Number(plan.actualMinutes || 0),
		feedback: plan.feedback || '',
		completedAt: plan.completedAt || null
	});

	const dailyPlans = computed(() => {
		const plans = Array.isArray(pathData.value?.dailyPlans) ? pathData.value.dailyPlans : [];
		return plans.map(normalizePlan).filter(item => item.date).sort((a, b) => a.date.localeCompare(b.date));
	});

	const selectedPlan = computed(() => {
		return dailyPlans.value.find(item => item.date === selectedDate.value) || null;
	});

	const openSelectedStudyDay = (itemId = '') => {
		const plan = selectedPlan.value;
		if (!plan?.dailyPlanId) return;
		openStudyDay({
			profileId: pathData.value?.profileId || '',
			dailyPlanId: plan.dailyPlanId,
			date: plan.date || selectedDate.value || '',
			itemId
		});
	};

	const calendarDays = computed(() => {
		const days = [];
		let cursor = parseDate(calendarMinDate);
		const end = parseDate(calendarMaxDate);
		while (cursor <= end) {
			const date = formatDate(cursor);
			const plan = dailyPlans.value.find(item => item.date === date);
			days.push({
				date,
				anchor: `record-date-${date}`,
				weekday: weekdayText(date),
				day: String(cursor.getDate()),
				isToday: date === todayDate,
				hasPlan: Boolean(plan),
				hasRecord: planHasRecord(plan)
			});
			cursor = new Date(cursor.getFullYear(), cursor.getMonth(), cursor.getDate() + 1);
		}
		return days;
	});

	const selectedCompletionRate = computed(() => {
		if (!selectedPlan.value) return 0;
		const rate = selectedDate.value === todayDate && routeCompletionRate.value !== null
			? routeCompletionRate.value
			: selectedPlan.value.completionRate;
		return Math.min(100, Math.max(0, Number(rate) || 0));
	});

	const completedTaskCount = computed(() => {
		return completedTaskIndexesForSelectedPlan().length;
	});

	const isFutureDate = computed(() => Boolean(selectedDate.value && selectedDate.value > todayDate));
	const isPastDate = computed(() => Boolean(selectedDate.value && selectedDate.value < todayDate));
	const selectedMonthText = computed(() => {
		if (!selectedDate.value) return '';
		const [year, month] = selectedDate.value.split('-');
		return `${year}年 ${Number(month)}月`;
	});
	const selectedDateShortText = computed(() => {
		if (!selectedDate.value) return '';
		const [, month, day] = selectedDate.value.split('-');
		return `${Number(month)}月${Number(day)}日`;
	});
	const recordSectionSubtitle = computed(() => {
		if (isFutureDate.value) return '可提前查看安排，记录将在当天开放';
		if (hasRecordChanges.value) return '已检测到修改，可在表单底部统一保存';
		if (isFeedbackEditing.value) return '学习感受编辑已开启，输入后可统一保存';
		if (selectedDate.value === todayDate) return '反馈会用于调整后续学习安排';
		return '可以回顾或补充当天的学习情况';
	});
	const planHasRecord = (plan) => Boolean(plan && (
		plan.quality
		|| plan.difficulty
		|| plan.feedback
		|| Number(plan.actualMinutes) > 0
	));

	const applyPlanToForm = () => {
		const plan = selectedPlan.value;
		if (!plan) {
			form.actualMinutes = 0;
			form.quality = '';
			form.difficulty = '';
			form.feedback = '';
		} else {
			form.actualMinutes = plan.actualMinutes || plan.estimatedMinutes;
			form.quality = plan.quality || '';
			form.difficulty = plan.difficulty || '';
			form.feedback = plan.feedback || '';
		}
		rememberFormSnapshot();
		isFeedbackEditing.value = false;
	};

	const chooseDefaultDate = (resetToToday = false) => {
		if (resetToToday || !selectedDate.value) {
			selectedDate.value = todayDate;
		}
	};

	const syncCalendarPosition = () => {
		if (loading.value || !selectedDate.value || !dailyPlans.value.length) return;
		nextTick(() => {
			const targetSelector = `#record-date-${selectedDate.value}`;
			const query = uni.createSelectorQuery();
			query.select('.date-scroll').boundingClientRect();
			query.select('.date-scroll').scrollOffset();
			query.select(targetSelector).boundingClientRect();
			query.exec((result = []) => {
				const viewportRect = result[0];
				const scrollInfo = result[1];
				const targetRect = result[2];
				if (!viewportRect || !scrollInfo || !targetRect) return;

				const targetLeft = Math.max(
					0,
					scrollInfo.scrollLeft
						+ targetRect.left
						- viewportRect.left
						- ((viewportRect.width - targetRect.width) / 2)
				);

				calendarScrollLeft.value = targetLeft === 0 ? 1 : 0;
				nextTick(() => {
					calendarScrollLeft.value = targetLeft;
				});
			});
		});
	};

	const loadRecords = async ({ resetToToday = false, force = false } = {}) => {
		if (recordsRequest) return recordsRequest;
		if (!force && Date.now() - lastRecordsLoadAt < LOAD_DEDUP_MS) return Promise.resolve();
		lastRecordsLoadAt = Date.now();
		loading.value = true;
		recordsRequest = getCurrentLearningPathApi()
			.then(result => {
				pathData.value = result.data || {};
				chooseDefaultDate(resetToToday);
				applyPlanToForm();
				loadArchiveCounts();
			})
			.catch(() => {
				pathData.value = {};
				noteCount.value = 0;
				mistakeCount.value = 0;
			})
			.finally(async () => {
				loading.value = false;
				recordsRequest = null;
				await nextTick();
				syncCalendarPosition();
			});
		return recordsRequest;
	};

	const selectDate = (date) => {
		selectedDate.value = date;
		applyPlanToForm();
		loadArchiveCounts();
		syncCalendarPosition();
	};

	const loadArchiveCounts = async () => {
		if (!selectedDate.value || !selectedPlan.value) {
			noteCount.value = 0;
			mistakeCount.value = 0;
			return;
		}
		try {
			const [notes, mistakes] = await Promise.all([
				getStudyNotesApi({ date: selectedDate.value }),
				getMistakeRecordsApi({ date: selectedDate.value })
			]);
			noteCount.value = (notes.data || []).length;
			mistakeCount.value = (mistakes.data || []).length;
		} catch (error) {
			noteCount.value = 0;
			mistakeCount.value = 0;
		}
	};

	const handleCalendarConfirm = (items = []) => {
		const selected = Array.isArray(items) ? items[0] : items;
		const date = typeof selected === 'string' ? selected : selected?.date;
		if (date) {
			selectDate(date);
		}
		calendarVisible.value = false;
	};

	const goToNotes = () => {
		uni.navigateTo({
			url: `/pages/home/study-notes?date=${selectedDate.value}&dailyPlanId=${selectedPlan.value?.dailyPlanId || ''}&knowledgePoint=${encodeURIComponent(selectedPlan.value?.knowledgePoint || '')}`
		});
	};

	const goToMistakes = () => {
		uni.navigateTo({
			url: `/pages/home/mistake-book?date=${selectedDate.value}&dailyPlanId=${selectedPlan.value?.dailyPlanId || ''}&knowledgePoint=${encodeURIComponent(selectedPlan.value?.knowledgePoint || '')}`
		});
	};

	const completedTaskIndexesForSelectedPlan = () => {
		const plan = selectedPlan.value;
		if (!plan) return [];
		const indexes = selectedDate.value === todayDate && Array.isArray(routeCompletedTaskIndexes.value)
			? routeCompletedTaskIndexes.value
			: plan.completedTaskIndexes;
		if (Array.isArray(indexes) && indexes.length) {
			return indexes
				.filter(item => Number.isInteger(item) && item >= 0 && item < plan.tasks.length)
				.sort((a, b) => a - b);
		}
		if (!plan.feedbackId && routeCompletionRate.value === null) {
			return [];
		}
		const completedCount = Math.round((selectedCompletionRate.value / 100) * plan.tasks.length);
		return Array.from({ length: completedCount }, (_, index) => index);
	};

	const isTaskCompleted = (index) => completedTaskIndexesForSelectedPlan().includes(index);
	const startFeedbackEditing = () => {
		if (isFutureDate.value || submitting.value) return;
		isFeedbackEditing.value = true;
	};
	const selectQuality = (value) => {
		form.quality = value;
	};
	const selectDifficulty = (value) => {
		form.difficulty = value;
	};

	const adjustMinutes = (step) => {
		form.actualMinutes = Math.min(1440, Math.max(0, Number(form.actualMinutes || 0) + step));
	};

	const submitFeedback = async () => {
		if (submitting.value || !selectedPlan.value || isFutureDate.value
			|| !hasRecordChanges.value) return;
		submitting.value = true;
		try {
			await submitDailyPlanFeedbackApi({
				dailyPlanId: selectedPlan.value.dailyPlanId,
				completionRate: selectedCompletionRate.value,
				completedTaskIndexes: completedTaskIndexesForSelectedPlan(),
				quality: form.quality,
				difficulty: form.difficulty,
				actualMinutes: form.actualMinutes,
				feedback: form.feedback.trim()
			});
			routeCompletionRate.value = null;
			rememberFormSnapshot();
			isFeedbackEditing.value = false;
			uni.showToast({
				title: '记录已保存',
				icon: 'success'
			});
			await loadRecords({ force: true });
		} finally {
			submitting.value = false;
		}
	};

	const goBack = () => {
		uni.navigateBack({
			fail: () => uni.switchTab({ url: '/pages/home/home' })
		});
	};

	onLoad((options = {}) => {
		if (options.completionRate !== undefined) {
			const rate = Number(options.completionRate);
			if (Number.isFinite(rate)) {
				routeCompletionRate.value = Math.min(100, Math.max(0, rate));
			}
		}
		if (options.completedTaskIndexes) {
			try {
				const indexes = JSON.parse(decodeURIComponent(options.completedTaskIndexes));
				routeCompletedTaskIndexes.value = Array.isArray(indexes) ? indexes : null;
			} catch (error) {
				routeCompletedTaskIndexes.value = null;
			}
		}
	});

	onShow(() => {
		if (!uni.getStorageSync('token')) {
			uni.reLaunch({ url: '/pages/login/login' });
			return;
		}
		loadRecords({ resetToToday: true });
	});

	function formatDate(date) {
		const year = date.getFullYear();
		const month = String(date.getMonth() + 1).padStart(2, '0');
		const day = String(date.getDate()).padStart(2, '0');
		return `${year}-${month}-${day}`;
	}

	function parseDate(dateString) {
		const [year, month, day] = dateString.split('-').map(Number);
		return new Date(year, month - 1, day);
	}

	function weekdayText(dateString) {
		return ['日', '一', '二', '三', '四', '五', '六'][parseDate(dateString).getDay()];
	}

	function shiftDate(dateString, amount) {
		const date = parseDate(dateString);
		date.setDate(date.getDate() + amount);
		return formatDate(date);
	}
</script>

<style lang="scss" scoped>
	.page-container {
		position: relative;
		isolation: isolate;
		min-height: 100vh;
		box-sizing: border-box;
		padding: 0 28rpx 90rpx;
		background: transparent;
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
		background: transparent;
	}

	.nav-side {
		width: 68rpx;
		height: 68rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.nav-back {
		border-radius: 20rpx;
		transition: transform 0.18s ease, background-color 0.18s ease;
	}

	.nav-back:active,
	.nav-back--pressed {
		transform: scale(0.92);
		background: rgba(255, 255, 255, 0.42);
	}

	.nav-title {
		color: #1a1a1a;
		font-size: 32rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
	}

	.state-card,
	.overview-card,
	.content-section {
		background: #fff;
		border: 2rpx solid rgba(25, 31, 43, 0.05);
		border-radius: 28rpx;
		box-shadow: 0 14rpx 42rpx rgba(36, 45, 66, 0.055);
	}

	.state-card {
		margin-top: 28rpx;
		padding: 70rpx 36rpx;
		text-align: center;
	}

	.loading-state {
		min-height: calc(100vh - 90rpx);
		display: flex;
		align-items: center;
		justify-content: center;
		box-sizing: border-box;
		padding: 32rpx 0 90rpx;
	}

	.loading-content {
		width: 100%;
		margin-top: 0;
		padding: 0 36rpx;
		display: flex;
		flex-direction: column;
		align-items: center;
	}

	.newtons-cradle {
		--uib-size: 108rpx;
		--uib-speed: 1.2s;
		--uib-color: #3568d4;
		position: relative;
		display: flex;
		align-items: center;
		justify-content: center;
		width: var(--uib-size);
		height: var(--uib-size);
		margin-bottom: 34rpx;
	}

	.newtons-cradle__dot {
		position: relative;
		display: flex;
		align-items: center;
		height: 100%;
		width: 25%;
		transform-origin: center top;
	}

	.newtons-cradle__dot::after {
		content: '';
		display: block;
		width: 100%;
		height: 25%;
		border-radius: 50%;
		background-color: var(--uib-color);
		box-shadow: 0 8rpx 18rpx rgba(53, 104, 212, 0.22);
	}

	.newtons-cradle__dot:first-child {
		animation: swing var(--uib-speed) linear infinite;
	}

	.newtons-cradle__dot:last-child {
		animation: swing2 var(--uib-speed) linear infinite;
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
		font-size: 22rpx;
		color: #8a93a3;
	}

	.state-hint {
		display: block;
		margin-top: 20rpx;
		padding: 12rpx 22rpx;
		border-radius: 999rpx;
		background: rgba(53, 104, 212, 0.08);
		color: #4f6fae;
		font-size: 22rpx;
		font-weight: 700;
	}

	@keyframes swing {
		0% {
			transform: rotate(0deg);
			animation-timing-function: ease-out;
		}

		25% {
			transform: rotate(70deg);
			animation-timing-function: ease-in;
		}

		50% {
			transform: rotate(0deg);
			animation-timing-function: linear;
		}
	}

	@keyframes swing2 {
		0% {
			transform: rotate(0deg);
			animation-timing-function: linear;
		}

		50% {
			transform: rotate(0deg);
			animation-timing-function: ease-out;
		}

		75% {
			transform: rotate(-70deg);
			animation-timing-function: ease-in;
		}
	}

	.calendar-panel {
		margin: 0 -28rpx;
		padding: 28rpx 28rpx 24rpx;
		background: linear-gradient(180deg, #f3f7ff 0%, #f8faff 100%);
		border-bottom: 2rpx solid rgba(79, 125, 243, 0.08);
	}

	.calendar-heading {
		display: flex;
		align-items: flex-end;
		justify-content: space-between;
		gap: 20rpx;
		margin-bottom: 22rpx;
	}

	.calendar-month {
		display: block;
		font-size: 36rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.calendar-actions {
		display: flex;
		align-items: center;
		gap: 12rpx;
	}

	.today-action {
		padding: 10rpx 16rpx;
		border-radius: 999rpx;
		background: #fff;
		color: #4f6fae;
		font-size: 20rpx;
		font-weight: 700;
		box-shadow: 0 6rpx 18rpx rgba(50, 77, 132, 0.07);
	}

	.today-action.disabled {
		color: #9aa5b7;
		background: rgba(255, 255, 255, 0.7);
		box-shadow: none;
	}

	.calendar-button {
		width: 62rpx;
		height: 62rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #fff;
		box-shadow: 0 6rpx 18rpx rgba(50, 77, 132, 0.08);
	}

	.date-scroll {
		width: 100%;
		white-space: nowrap;
	}

	.date-list {
		display: inline-flex;
		gap: 14rpx;
		padding: 2rpx 2rpx 8rpx;
	}

	.date-item {
		width: 106rpx;
		height: 130rpx;
		box-sizing: border-box;
		padding: 17rpx 10rpx 12rpx;
		border-radius: 20rpx;
		background: #fff;
		border: 2rpx solid rgba(79, 125, 243, 0.07);
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		transition: background-color 0.18s, border-color 0.18s;
	}

	.date-item.active {
		background: #4f7df3;
		border-color: #4f7df3;
		box-shadow: 0 12rpx 24rpx rgba(79, 125, 243, 0.22);
	}

	.date-week {
		font-size: 22rpx;
		color: #8a93a3;
	}

	.date-number {
		margin-top: 8rpx;
		font-size: 36rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.date-item.active .date-week,
	.date-item.active .date-number {
		color: #fff;
	}

	.date-marker {
		width: 8rpx;
		height: 8rpx;
		margin-top: 8rpx;
		border-radius: 50%;
		background: transparent;
	}

	.date-marker.planned {
		background: #9cb5f6;
	}

	.date-marker.recorded {
		background: #42a77a;
	}

	.date-item.active .date-marker.recorded {
		background: #9af0c8;
	}

	.date-item.today:not(.active) {
		border-color: rgba(79, 125, 243, 0.4);
	}

	.empty-day-card {
		flex: 1 1 auto;
		min-height: 0;
		margin-bottom: -90rpx;
		padding: 48rpx 42rpx calc(48rpx + env(safe-area-inset-bottom));
		box-sizing: border-box;
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		text-align: center;
	}

	.empty-emoji {
		display: block;
		font-size: 58rpx;
		line-height: 1;
	}

	.empty-day-title {
		display: block;
		margin-top: 24rpx;
		font-size: 30rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.empty-day-desc {
		display: block;
		max-width: 520rpx;
		margin: 12rpx auto 0;
		font-size: 22rpx;
		line-height: 1.65;
		color: #7f8998;
	}

	.empty-day-action {
		display: inline-flex;
		margin-top: 26rpx;
		padding: 13rpx 24rpx;
		border-radius: 999rpx;
		background: #eaf0ff;
		color: #3568d4;
		font-size: 22rpx;
		font-weight: 700;
	}

	.overview-card {
		margin-top: 24rpx;
		padding: 30rpx;
		background: linear-gradient(145deg, #ffffff, #f5f8ff);
	}

	.overview-top {
		display: flex;
		align-items: center;
		gap: 24rpx;
	}

	.overview-copy {
		flex: 1;
		min-width: 0;
	}

	.eyebrow,
	.meta-label {
		display: block;
		font-size: 20rpx;
		color: #8a93a3;
	}

	.overview-title {
		display: block;
		margin-top: 7rpx;
		font-size: 32rpx;
		line-height: 1.35;
		font-weight: 700;
		color: #1a1a1a;
	}

	.progress-badge {
		width: 84rpx;
		height: 84rpx;
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		background: #1a1a1a;
		color: #fff;
		font-size: 22rpx;
		font-weight: 700;
	}

	.knowledge-line {
		display: flex;
		align-items: flex-start;
		gap: 17rpx;
		margin-top: 24rpx;
		padding: 20rpx;
		border-radius: 20rpx;
		background: #f1f5ff;
	}

	.knowledge-icon {
		width: 54rpx;
		height: 54rpx;
		border-radius: 16rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		background: #fff;
	}

	.knowledge-copy {
		flex: 1;
		min-width: 0;
	}

	.knowledge-text {
		display: block;
		margin-top: 5rpx;
		font-size: 22rpx;
		line-height: 1.5;
		font-weight: 700;
		color: #35415a;
	}

	.metric-row {
		display: flex;
		align-items: center;
		margin-top: 24rpx;
	}

	.metric-item {
		flex: 1;
		text-align: center;
	}

	.metric-value {
		display: block;
		font-size: 30rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.metric-label {
		display: block;
		margin-top: 4rpx;
		font-size: 20rpx;
		color: #8a93a3;
	}

	.metric-divider {
		width: 2rpx;
		height: 42rpx;
		background: #e8ebef;
	}

	.progress-track {
		height: 10rpx;
		margin-top: 22rpx;
		border-radius: 999rpx;
		background: #e7ebf1;
		overflow: hidden;
	}

	.progress-fill {
		height: 100%;
		border-radius: 999rpx;
		background: linear-gradient(90deg, #4f7df3, #42a77a);
		transition: width 0.2s;
	}

	.content-section {
		margin-top: 24rpx;
		padding: 30rpx;
	}

	.section-heading {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 20rpx;
		margin-bottom: 22rpx;
	}

	.section-title {
		display: block;
		font-size: 30rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.section-subtitle {
		display: block;
		margin-top: 5rpx;
		font-size: 20rpx;
		color: #8a93a3;
	}

	.section-count {
		padding: 8rpx 15rpx;
		border-radius: 999rpx;
		background: #eef2f8;
		color: #667085;
		font-size: 20rpx;
		font-weight: 700;
	}

	.task-row {
		display: flex;
		align-items: flex-start;
		gap: 15rpx;
		padding: 18rpx 0;
		border-top: 2rpx solid #f0f2f5;
	}

	.task-index,
	.task-result {
		width: 40rpx;
		height: 40rpx;
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		background: #eef1f5;
		color: #8a93a3;
		font-size: 20rpx;
		font-weight: 700;
	}

	.task-result.done {
		background: #42a77a;
	}

	.task-result.missed {
		background: #e06464;
	}

	.task-copy {
		flex: 1;
		min-width: 0;
	}

	.task-title {
		display: block;
		font-size: 24rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.task-title.done {
		color: #8a93a3;
		text-decoration: line-through;
	}

	.task-desc {
		display: block;
		margin-top: 5rpx;
		font-size: 20rpx;
		line-height: 1.45;
		color: #8a93a3;
	}

	.task-time {
		font-size: 20rpx;
		color: #8a93a3;
		flex-shrink: 0;
	}

	.outcome-row {
		display: flex;
		align-items: flex-start;
		gap: 14rpx;
		margin-top: 12rpx;
		padding-top: 20rpx;
		border-top: 2rpx solid #f0f2f5;
	}

	.outcome-text {
		display: block;
		margin-top: 5rpx;
		font-size: 22rpx;
		line-height: 1.5;
		color: #425064;
	}

	.record-heading {
		align-items: center;
		margin-bottom: 28rpx;
	}

	.record-heading-copy {
		flex: 1;
		min-width: 0;
	}

	.record-edit-button {
		position: relative;
		width: 64rpx;
		height: 64rpx;
		box-sizing: border-box;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		border: 2rpx solid rgba(82, 110, 210, .15);
		border-radius: 20rpx;
		background: linear-gradient(145deg, #ffffff, #eef2ff);
		box-shadow: 0 9rpx 23rpx rgba(69, 91, 169, .13), inset 0 1rpx 0 rgba(255, 255, 255, .9);
		transition: transform .18s, box-shadow .18s, background .18s;
	}

	.record-edit-button.active {
		border-color: transparent;
		background: linear-gradient(135deg, #687ee5, #5068cf);
		box-shadow: 0 10rpx 25rpx rgba(72, 94, 190, .26);
	}

	.record-edit-button.active::after {
		content: '';
		position: absolute;
		right: 7rpx;
		bottom: 7rpx;
		width: 9rpx;
		height: 9rpx;
		border: 3rpx solid #fff;
		border-radius: 50%;
		background: #6ee0bd;
	}

	.record-edit-button:active,
	.record-edit-button--pressed {
		transform: scale(0.94);
		box-shadow: 0 5rpx 14rpx rgba(69, 91, 169, .14);
	}

	.record-section {
		position: relative;
		overflow: hidden;
		background: linear-gradient(155deg, #ffffff 0%, #fbfcff 52%, #f5f8ff 100%);
		border-color: rgba(79, 125, 243, 0.1);
		box-shadow: 0 18rpx 48rpx rgba(48, 69, 117, 0.075);
	}

	.record-section::before {
		content: '';
		position: absolute;
		top: -110rpx;
		right: -90rpx;
		width: 260rpx;
		height: 260rpx;
		border-radius: 50%;
		background: radial-gradient(circle, rgba(100, 135, 247, 0.13) 0%, rgba(100, 135, 247, 0) 70%);
		pointer-events: none;
	}

	.record-section .record-heading,
	.record-section .future-state,
	.record-section .record-form,
	.record-section .record-bottom-save {
		position: relative;
		z-index: 1;
	}

	.future-state {
		display: flex;
		align-items: center;
		gap: 18rpx;
		padding: 24rpx;
		border-radius: 20rpx;
		background: #f5f7fa;
	}

	.future-icon {
		width: 64rpx;
		height: 64rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #fff;
		flex-shrink: 0;
	}

	.future-title {
		display: block;
		font-size: 24rpx;
		font-weight: 700;
		color: #3b4350;
	}

	.future-desc {
		display: block;
		margin-top: 5rpx;
		font-size: 20rpx;
		color: #8992a0;
	}

	.record-form {
		display: flex;
		flex-direction: column;
		gap: 20rpx;
	}

	.form-block {
		box-sizing: border-box;
		margin-top: 0;
		padding: 24rpx;
		border: 2rpx solid rgba(66, 83, 116, 0.075);
		border-radius: 24rpx;
		background: rgba(255, 255, 255, 0.88);
		box-shadow: 0 8rpx 26rpx rgba(48, 62, 92, 0.045);
	}

	.form-block.first {
		margin-top: 0;
	}

	.form-label-row {
		display: flex;
		align-items: center;
		gap: 14rpx;
		margin-bottom: 20rpx;
	}

	.form-label-icon {
		width: 58rpx;
		height: 58rpx;
		border-radius: 16rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.form-label-icon.time {
		background: #edf2ff;
	}

	.form-label-icon.quality {
		background: #eaf8f1;
	}

	.form-label-icon.difficulty {
		background: #fff3e9;
	}

	.form-label-icon.feedback {
		background: #f3edfc;
	}

	.form-label-copy {
		flex: 1;
		min-width: 0;
	}

	.form-label {
		display: block;
		margin-bottom: 0;
		font-size: 24rpx;
		font-weight: 700;
		color: #293141;
	}

	.form-hint {
		display: block;
		margin-top: 4rpx;
		font-size: 20rpx;
		line-height: 1.35;
		color: #98a1b0;
	}

	.feedback-editing-badge {
		display: inline-flex;
		align-items: center;
		gap: 7rpx;
		padding: 7rpx 11rpx;
		border: 1rpx solid rgba(85, 110, 205, .12);
		border-radius: 999rpx;
		background: #eef2ff;
		color: #536bc8;
		font-size: 20rpx;
		font-weight: 700;
		white-space: nowrap;
	}

	.feedback-editing-dot {
		width: 8rpx;
		height: 8rpx;
		border-radius: 50%;
		background: #58c5a8;
		box-shadow: 0 0 0 4rpx rgba(88, 197, 168, .13);
	}

	.minutes-input {
		height: 96rpx;
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 20rpx;
		padding: 0 16rpx;
		border: 2rpx solid #e9edf5;
		border-radius: 20rpx;
		background: #f6f8fc;
	}

	.step-button {
		width: 64rpx;
		height: 64rpx;
		border-radius: 20rpx;
		background: #fff;
		border: 2rpx solid rgba(55, 69, 99, 0.07);
		display: flex;
		align-items: center;
		justify-content: center;
		box-shadow: 0 6rpx 16rpx rgba(48, 62, 92, 0.07);
		transition: transform 0.16s, background-color 0.16s;
	}

	.step-button:active,
	.step-button--pressed {
		transform: scale(0.92);
		background: #edf2ff;
	}

	.minutes-display {
		display: flex;
		align-items: baseline;
		justify-content: center;
		gap: 10rpx;
		flex: 1;
	}

	.minutes-value {
		min-width: 62rpx;
		text-align: center;
		font-size: 40rpx;
		font-weight: 700;
		letter-spacing: -1rpx;
		color: #222b3b;
	}

	.minutes-unit {
		font-size: 20rpx;
		font-weight: 700;
		color: #8993a3;
	}

	.option-row {
		display: flex;
		flex-wrap: nowrap;
		gap: 12rpx;
	}

	.option-chip {
		position: relative;
		flex: 1 1 0;
		min-width: 0;
		height: 72rpx;
		box-sizing: border-box;
		display: flex;
		align-items: center;
		justify-content: center;
		padding: 0 16rpx;
		border-radius: 20rpx;
		background: #f5f7fa;
		color: #667085;
		font-size: 22rpx;
		font-weight: 700;
		text-align: center;
		white-space: nowrap;
		border: 2rpx solid #edf0f5;
		transition: color 0.18s, background-color 0.18s, border-color 0.18s, transform 0.16s, box-shadow 0.18s;
	}

	.option-chip.active {
		background: linear-gradient(145deg, #edf2ff 0%, #e8efff 100%);
		border-color: #91acf4;
		color: #365fc4;
		box-shadow: 0 7rpx 16rpx rgba(79, 125, 243, 0.12);
	}

	.option-chip:active,
	.option-chip--pressed {
		transform: scale(0.96);
	}

	.option-label {
		font: inherit;
		color: inherit;
	}

	.option-selected {
		position: absolute;
		top: 6rpx;
		right: 6rpx;
		width: 20rpx;
		height: 20rpx;
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #fff;
		box-shadow: 0 3rpx 8rpx rgba(79, 125, 243, 0.15);
	}

	.feedback-field {
		position: relative;
		min-height: 188rpx;
		box-sizing: border-box;
		border: 2rpx solid #e9edf5;
		border-radius: 20rpx;
		background: #f6f8fc;
		overflow: hidden;
		transition: border-color 0.18s, box-shadow 0.18s, background-color 0.18s;
	}

	.feedback-field:focus-within {
		border-color: #9ab1f2;
		background: #fff;
		box-shadow: 0 0 0 6rpx rgba(79, 125, 243, 0.07);
	}

	.feedback-field.editing {
		border-color: #9ab1f2;
		background: #fff;
		box-shadow: 0 0 0 6rpx rgba(79, 125, 243, .06);
	}

	.feedback-input {
		width: 100%;
		min-height: 188rpx;
		box-sizing: border-box;
		padding: 22rpx 22rpx 54rpx;
		border-radius: 20rpx;
		background: transparent;
		font-size: 22rpx;
		line-height: 1.6;
		color: #1a1a1a;
	}

	.feedback-input.is-readonly {
		color: #677184;
	}

	.character-count {
		position: absolute;
		right: 20rpx;
		bottom: 16rpx;
		font-size: 20rpx;
		font-weight: 700;
		color: #a3abba;
		pointer-events: none;
	}

	.record-bottom-save {
		min-height: 92rpx;
		box-sizing: border-box;
		display: flex;
		align-items: center;
		gap: 15rpx;
		margin-top: 24rpx;
		padding: 16rpx 20rpx;
		border: 2rpx solid rgba(255, 255, 255, .52);
		border-radius: 24rpx;
		background: linear-gradient(118deg, #6078e2 0%, #4c67cd 58%, #3f9eaa 100%);
		box-shadow: 0 16rpx 34rpx rgba(66, 91, 179, .24);
		transition: transform .18s, opacity .18s, box-shadow .18s;
	}

	.record-bottom-save:active,
	.record-bottom-save--pressed {
		transform: scale(.98);
		box-shadow: 0 8rpx 20rpx rgba(66, 91, 179, .2);
	}

	.record-bottom-save.disabled {
		opacity: .58;
	}

	.record-bottom-save-icon {
		width: 54rpx;
		height: 54rpx;
		flex-shrink: 0;
		display: flex;
		align-items: center;
		justify-content: center;
		border-radius: 16rpx;
		background: rgba(255, 255, 255, .17);
		box-shadow: inset 0 1rpx 0 rgba(255, 255, 255, .24);
	}

	.record-bottom-save-copy {
		flex: 1;
		min-width: 0;
	}

	.record-bottom-save-title,
	.record-bottom-save-hint {
		display: block;
		color: #fff;
	}

	.record-bottom-save-title {
		font-size: 22rpx;
		font-weight: 700;
	}

	.record-bottom-save-hint {
		margin-top: 3rpx;
		font-size: 20rpx;
		color: rgba(255, 255, 255, .72);
	}

	.archive-section {
		padding-bottom: 18rpx;
	}

	.archive-row {
		display: flex;
		align-items: center;
		gap: 16rpx;
		min-height: 96rpx;
		padding: 16rpx 0;
		border-top: 2rpx solid #f0f2f5;
	}

	.archive-icon {
		width: 60rpx;
		height: 60rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.archive-icon.knowledge {
		background: #eaf0ff;
	}

	.archive-icon.note {
		background: #f1ebfb;
	}

	.archive-icon.mistake {
		background: #fff0e7;
	}

	.archive-copy {
		flex: 1;
		min-width: 0;
	}

	.archive-title {
		display: block;
		font-size: 24rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.archive-value,
	.archive-empty {
		display: block;
		margin-top: 5rpx;
		font-size: 20rpx;
		line-height: 1.4;
		color: #7f8897;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.archive-empty {
		color: #8a93a3;
	}

	.archive-count,
	.archive-action {
		flex-shrink: 0;
		font-size: 20rpx;
		font-weight: 700;
		color: #8b94a2;
	}

	.archive-action {
		display: flex;
		align-items: center;
		gap: 5rpx;
	}

/* 电脑与平板：内容列居中 */
.custom-nav { @include a3-desktop-block($a3-reading-max); }
.state-card, .loading-state, .record-day, .record-day-card, .record-list, .summary-card { @include a3-desktop($a3-reading-max); }
</style>
<style scoped>
.study-day-entry-btn{margin:20rpx 0 0;width:fit-content;min-height:40px;padding:8rpx 26rpx;border-radius:16rpx;background:#4f68c8;color:#ffffff;font-size:25rpx;font-weight:600}
.study-day-entry-btn::after{border:0}
.task-study-link{flex-shrink:0;padding:4rpx 14rpx;border-radius:999rpx;background:#edf2fb;color:#3d58a8;font-size:21rpx;font-weight:600}
</style>
