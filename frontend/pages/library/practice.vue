<template>
	<ProjectPractice v-if="projectExam" :project-id="projectExam.projectId" :day-id="projectExam.dayId"/>
    <view v-else class="page-container a3-state-page">
		<AppDialogHost />
		<TimeBackground />

		<view class="sticky-shell">
			<view class="top-bar">
				<view class="icon-button" @click="goBack">
					<up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon>
				</view>
				<view class="title-block">
					<text class="page-title">在线检测</text>
					<text class="page-subtitle">{{ practice?.title || '专注完成每一道题' }}</text>
				</view>
				<view class="answered-badge" v-if="questions.length">
					<text>{{ answeredCount }}</text><text class="answered-total">/{{ questions.length }}</text>
				</view>
			</view>

			<view v-if="practice && questions.length" class="progress-panel">
				<view class="progress-copy">
					<text>答题进度</text>
					<text>{{ progressPercent }}%</text>
				</view>
				<view class="progress-track"><view class="progress-fill" :style="{ width: `${progressPercent}%` }"></view></view>
				<scroll-view class="question-nav" scroll-x :scroll-into-view="navTarget" :show-scrollbar="false">
					<view class="question-nav-inner">
						<view v-for="(question, index) in questions" :id="`question-nav-${index}`"
							:key="question.questionItemId || index" class="question-number"
							:class="{
								current: currentIndex === index,
								answered: hasAnswer(question),
								missed: isTouched(question) && !hasAnswer(question)
							}" @click="jumpToQuestion(index)">
							<text>{{ index + 1 }}</text>
							<view v-if="hasAnswer(question)" class="answer-dot"></view>
						</view>
					</view>
				</scroll-view>
			</view>
		</view>

		<view class="content a3-state-content">
			<view v-if="loading" class="state-card a3-full-page-state">
				<AppLoadingState title="正在准备题目" description="马上就好，先深呼吸一下" />
			</view>
			<view v-else-if="loadFailed" class="state-card a3-full-page-state">
				<view class="state-icon"><up-icon name="warning" size="28" color="#d06955"></up-icon></view>
				<text class="state-title">{{ loadErrorTitle }}</text>
				<text class="state-desc">{{ loadErrorMessage }}</text>
				<view v-if="canRetryLoad" class="state-action" @click="loadPractice">重新加载</view>
				<view v-else class="state-action" @click="goBackNow">返回上一页</view>
			</view>
			<view v-else-if="questions.length === 0" class="state-card a3-full-page-state">
				<view class="state-icon neutral"><up-icon name="file-text" size="28" color="#7f8ca1"></up-icon></view>
				<text class="state-title">这套题还没有内容</text>
				<text class="state-desc">返回检测列表，换一套题集再试试。</text>
				<view class="state-action" @click="goBackNow">返回列表</view>
			</view>

			<template v-else>
				<view v-if="isMockDayExam" class="mock-exam-bar">
					<text class="mock-exam-meta">覆盖第 2 讲单元 1–6 · 预计 30 分钟 · 已自动保存作答</text>
					<text class="mock-exam-skip" @click="skipDayExam">暂不测试，先看总结 ›</text>
				</view>

				<view class="session-card">
					<view class="session-icon"><up-icon name="bookmark" size="21" color="#557bd7"></up-icon></view>
					<view class="session-copy">
						<text class="session-title">{{ practice?.title || '知识检测' }}</text>
						<text class="session-meta">{{ practice?.courseName || '计算机网络' }} · {{ questions.length }} 题 · 总分 {{ totalScore }} 分</text>
					</view>
					<view class="focus-chip"><view class="focus-dot"></view><text>专注答题</text></view>
				</view>

				<view v-if="currentQuestion" :key="currentQuestion.questionItemId || currentIndex" class="question-card">
					<view class="question-head">
						<view class="index-copy">
							<text class="index-current">{{ String(currentIndex + 1).padStart(2, '0') }}</text>
							<text class="index-total">/ {{ String(questions.length).padStart(2, '0') }}</text>
						</view>
						<view class="question-tags">
							<text class="type-chip">{{ typeLabel(currentQuestion.questionType) }}</text>
							<text class="score-chip">{{ formatScore(currentQuestion.questionScore) }} 分</text>
						</view>
					</view>

					<text class="stem">{{ currentQuestion.stem || '暂无题干' }}</text>
					<view v-if="currentQuestion.imageUrls?.length" class="question-images">
						<template v-for="image in currentQuestion.imageUrls" :key="image">
							<image v-if="displayImage(image)" class="question-image" :src="displayImage(image)"
								mode="widthFix" @click="previewQuestionImage(image)" />
							<text v-else class="image-fallback">{{ imageFallbackText(image) }}</text>
						</template>
					</view>

					<view class="answer-section">
						<view class="answer-heading">
							<text>{{ answerInstruction }}</text>
							<text v-if="currentQuestion.questionType === 'multiple'" class="answer-tip">可多选</text>
						</view>

						<radio-group v-if="currentQuestion.questionType === 'single'" class="option-list" @change="setCurrentAnswer($event.detail.value)">
							<label v-for="(option, index) in currentOptions" :key="`${option}-${index}`" class="option-row"
								:class="{ selected: currentAnswer === optionValue(option) }">
								<radio class="native-control" :value="optionValue(option)" :checked="currentAnswer === optionValue(option)" color="#557cdf" />
								<text class="option-label">{{ option }}</text>
							</label>
						</radio-group>

						<checkbox-group v-else-if="currentQuestion.questionType === 'multiple'" class="option-list" @change="setMultipleAnswer($event.detail.value)">
							<label v-for="(option, index) in currentOptions" :key="`${option}-${index}`" class="option-row"
								:class="{ selected: isMultipleSelected(option) }">
								<checkbox class="native-control" :value="optionValue(option)" :checked="isMultipleSelected(option)" color="#557cdf" />
								<text class="option-label">{{ option }}</text>
							</label>
						</checkbox-group>

						<view v-else-if="currentQuestion.questionType === 'judge'" class="judge-grid">
							<view v-for="(option, index) in judgeOptions" :key="`${option}-${index}`" class="judge-option"
								:class="{ selected: currentAnswer === optionValue(option) }" @click="setCurrentAnswer(optionValue(option))">
								<view class="judge-icon" :class="{ negative: index === 1 }">
									<up-icon :name="index === 0 ? 'checkmark' : 'close'" size="22" :color="currentAnswer === optionValue(option) ? '#ffffff' : (index === 0 ? '#3f9c72' : '#cf6a5d')"></up-icon>
								</view>
								<text>{{ option }}</text>
							</view>
						</view>

						<view v-else class="text-answer-wrap" :class="{ focused: textFocused }">
							<textarea class="text-answer" :value="String(currentAnswer || '')" :maxlength="currentTextLimit"
								:placeholder="textPlaceholder" auto-height @focus="textFocused = true" @blur="textFocused = false"
								@input="setCurrentAnswer($event.detail.value)" />
							<view class="text-answer-footer">
								<text>{{ currentQuestion.questionType === 'subjective' ? '建议分点作答，表达会更清晰' : '填写你认为正确的答案' }}</text>
								<text>{{ String(currentAnswer || '').length }}/{{ currentTextLimit }}</text>
							</view>
						</view>

						<view v-if="isCurrentTouched && !hasAnswer(currentQuestion)" class="unanswered-hint">
							<up-icon name="info-circle" size="15" color="#c37638"></up-icon>
							<text>这道题还未作答，可以先跳过，提交前再回来检查。</text>
						</view>
					</view>

					<view v-if="submitFailure" class="submit-failure">
						<up-icon name="info-circle" size="16" color="#b95c51"></up-icon>
						<text class="submit-failure-text">{{ submitFailure }}</text>
						<text class="submit-failure-hint">你的作答已保留在页面上，可直接再次提交。</text>
					</view>
					<view v-else-if="judging" class="judging-banner">
						<up-icon name="clock" size="16" color="#4f7df3"></up-icon>
						<text>本次测验正在判分中，成绩稍后写入；请勿关闭页面或重复提交。</text>
					</view>

					<view class="question-actions">
						<view class="nav-button previous" :class="{ disabled: currentIndex === 0 }" @click="previousQuestion">
							<up-icon name="arrow-left" size="16" color="#68758a"></up-icon><text>上一题</text>
						</view>
						<view v-if="currentIndex < questions.length - 1" class="nav-button next" @click="nextQuestion">
							<text>下一题</text><up-icon name="arrow-right" size="16" color="#ffffff"></up-icon>
						</view>
						<view v-else class="nav-button submit" :class="{ disabled: submitting || judging }" @click="requestSubmit">
							<up-icon name="checkmark-circle" size="17" color="#ffffff"></up-icon><text>{{ submitting ? '提交中...' : (judging ? '判分中...' : '检查并提交') }}</text>
						</view>
					</view>
				</view>

				<view class="submit-note">
					<up-icon name="lock" size="14" color="#8a93a3"></up-icon>
					<text>提交后将立即判分，主观题会由模型给出得分与建议。</text>
				</view>
			</template>
		</view>
	</view>
</template>

<script setup>
import { showAppModal } from '@/utils/appModal.js';
import { computed, ref } from 'vue';
import { onBackPress, onLoad } from '@dcloudio/uni-app';
import { buildQuestionImageUrl, getPracticeApi, submitPracticeApi } from '@/api/library.js';
import ProjectPractice from '@/components/reader/ProjectPractice.vue';
const projectExam=ref(null);
import { isDevMockMode } from '@/utils/dataSource.js';
import { hydrateQuestionImages, questionImageSrc, questionImageError } from '@/utils/questionImages.js';
import AppLoadingState from '@/components/AppLoadingState.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const sessionId = ref('');
const routeOptions = ref({});
const isMockDayExam = ref(false);
const mockProjectId = ref('');
const mockDayId = ref('');
const loadErrorTitle = ref('题目加载失败');
const loadErrorMessage = ref('网络可能不太稳定，请重新加载本次检测。');
const canRetryLoad = ref(true);
const practice = ref(null);

const MOCK_DAY_EXAM = {
	title: '第 4 天综合测试 · 普通最小二乘法',
	courseName: '计量经济学 · 预计 30 分钟 · 单元 1–6',
	questions: [
		{
			questionItemId: 'dq-1',
			questionType: 'single',
			questionScore: 20,
			stem: '1. 普通最小二乘法（OLS）确定样本回归直线的核心准则是使下列哪一项达到最小？',
			options: ['A. 残差之和 Σeᵢ', 'B. 残差平方和 Σeᵢ²', 'C. 预测值之和 ΣŶᵢ', 'D. 解释变量平方和 ΣXᵢ²']
		},
		{
			questionItemId: 'dq-2',
			questionType: 'single',
			questionScore: 20,
			stem: '2. 在多元线性回归模型 Y = β₀ + β₁X₁ + β₂X₂ + ε 中，矩阵估计公式 β̂ = (XᵀX)⁻¹XᵀY 存在唯一解的前提是？',
			options: ['A. 样本量 n ≥ 100', 'B. 设计矩阵 X 列满秩（无完全多重共线性）', 'C. 所有解释变量均服从正态分布', 'D. 拟合优度 R² > 0.5']
		},
		{
			questionItemId: 'dq-3',
			questionType: 'judge',
			questionScore: 15,
			stem: '3. 若回归模型中出现异方差，但零条件均值 E(ε|X)=0 等前四条经典假定仍成立，则 OLS 估计量仍然无偏，但不再是最优线性无偏估计量（BLUE）。',
			options: ['正确', '错误']
		},
		{
			questionItemId: 'dq-4',
			questionType: 'fill',
			questionScore: 20,
			stem: '4. 已知某次样本回归得到三个观测点的残差分别为 2、−3、1，请计算该样本的残差平方和 SSE（填写数字）。'
		},
		{
			questionItemId: 'dq-5',
			questionType: 'subjective',
			questionScore: 25,
			stem: '5. 结合课件 P40 肯德基餐厅选址回归结果（N = −9074.674，P = 0.354668，I = 1.287923，R² = 0.618154），请规范解释竞争对手数量 N 的偏回归系数含义，并说明为何不能直接断言“收入提高必然导致销售额增加”。'
		}
	]
};

const currentUserScope = () => {
	try {
		return String(uni.getStorageSync('userId') || '').trim() || 'guest';
	} catch (e) {
		return 'guest';
	}
};
const mockDraftKey = () => `xt:draft:day-exam:${currentUserScope()}:${mockProjectId.value}:${mockDayId.value}`;
const questions = ref([]);
const answers = ref({});
const touchedQuestions = ref({});
const currentIndex = ref(0);
const loading = ref(false);
const loadFailed = ref(false);
const submitting = ref(false);
const judging = ref(false);
const submitFailure = ref('');
const textFocused = ref(false);
const submitted = ref(false);
const leaveConfirmVisible = ref(false);
const bypassNextBackPress = ref(false);

const currentQuestion = computed(() => questions.value[currentIndex.value] || null);
const currentQuestionId = computed(() => currentQuestion.value?.questionItemId || '');
const currentAnswer = computed(() => answers.value[currentQuestionId.value] ?? '');
const currentOptions = computed(() => Array.isArray(currentQuestion.value?.options) ? currentQuestion.value.options : []);
const judgeOptions = computed(() => currentOptions.value.length >= 2 ? currentOptions.value.slice(0, 2) : ['正确', '错误']);
const answeredCount = computed(() => questions.value.filter(hasAnswer).length);
const hasUnsubmittedAnswers = computed(() => !submitted.value && answeredCount.value > 0);
const progressPercent = computed(() => questions.value.length
	? Math.round(answeredCount.value * 100 / questions.value.length)
	: 0);
const totalScore = computed(() => {
	const sum = questions.value.reduce((total, question) => total + Number(question.questionScore || 0), 0);
	return formatScore(sum || 100);
});
const navTarget = computed(() => `question-nav-${Math.max(0, currentIndex.value - 2)}`);
const isCurrentTouched = computed(() => !!touchedQuestions.value[currentQuestionId.value]);
const currentTextLimit = computed(() => currentQuestion.value?.questionType === 'subjective' ? 2000 : 600);
const textPlaceholder = computed(() => currentQuestion.value?.questionType === 'subjective'
	? '写下你的思路和结论，尽量分点说明…'
	: '请输入答案…');
const answerInstruction = computed(() => ({
	single: '请选择一个答案',
	multiple: '请选择所有正确答案',
	judge: '请判断下列说法',
	fill: '请填写你的答案',
	subjective: '请写出完整作答'
}[currentQuestion.value?.questionType] || '请作答'));

onLoad(async (options = {}) => {
	routeOptions.value = options;
	sessionId.value = options.sessionId || '';
	if (!sessionId.value && isDevMockMode(options)) {
		isMockDayExam.value = true;
		mockProjectId.value = options.projectId || 'metrics';
		mockDayId.value = options.dayId || 'd4';
		practice.value = { title: MOCK_DAY_EXAM.title, courseName: MOCK_DAY_EXAM.courseName };
		questions.value = MOCK_DAY_EXAM.questions;
		try {
			const saved = uni.getStorageSync(mockDraftKey());
			if (saved && typeof saved === 'object') {
				answers.value = { ...saved };
			}
		} catch (e) {}
		return;
	}
	if (!sessionId.value && options.projectId && options.dayId) {
        projectExam.value = options;
        return;
    }
    if (!sessionId.value) {
		loadFailed.value = true;
		canRetryLoad.value = false;
		loadErrorTitle.value = '缺少测验编号';
		loadErrorMessage.value = '请从题库或学习日重新进入在线检测。';
		return;
	}
	loadPractice();
});

const skipDayExam = () => {
	bypassNextBackPress.value = true;
	const pid = encodeURIComponent(mockProjectId.value || routeOptions.value.projectId || '');
	const did = encodeURIComponent(mockDayId.value || routeOptions.value.dayId || '');
	uni.navigateTo({ url: `/pages/learn/report?projectId=${pid}&dayId=${did}&state=skipped` });
};

onBackPress(() => {
    if(projectExam.value)return false;
	if (bypassNextBackPress.value) {
		bypassNextBackPress.value = false;
		return false;
	}
	if (submitted.value) return false;
	if (submitting.value) return true;
	if (!hasUnsubmittedAnswers.value) return false;
	requestLeaveConfirmation();
	return true;
});

const loadPractice = async () => {
	if (!sessionId.value || loading.value) return;
	loading.value = true;
	loadFailed.value = false;
	try {
		const result = await getPracticeApi(sessionId.value);
		practice.value = result.data || null;
		questions.value = Array.isArray(result.data?.questions) ? result.data.questions : [];
		hydrateQuestionImages(questions.value.flatMap(question => question.imageUrls || []));
		hydrateExistingAnswers(questions.value, result.data?.answers || []);
		currentIndex.value = Math.min(currentIndex.value, Math.max(0, questions.value.length - 1));
		judging.value = result.data?.status === 'judging';
		if (result.data?.status === 'submitted') {
			submitted.value = true;
			uni.redirectTo({ url: `/pages/library/practice-result?sessionId=${sessionId.value}` });
		}
	} catch (error) {
		loadFailed.value = true;
	} finally {
		loading.value = false;
	}
};

const hydrateExistingAnswers = (questionList, serverAnswers) => {
	const next = {};
	const answerMap = new Map((Array.isArray(serverAnswers) ? serverAnswers : [])
		.map(item => [item.questionItemId, item.userAnswer]));
	questionList.forEach((question) => {
		const raw = answerMap.get(question.questionItemId);
		if (raw === undefined || raw === null || String(raw).trim() === '') return;
		next[question.questionItemId] = question.questionType === 'multiple'
			? parseMultipleAnswer(raw, question.options)
			: normalizeExistingAnswer(raw, question.options);
	});
	answers.value = next;
};

const normalizeExistingAnswer = (raw, options = []) => {
	const text = String(raw ?? '').trim();
	const optionValues = (Array.isArray(options) ? options : []).map(optionValue);
	if (optionValues.includes(text)) return text;
	const letter = text.match(/^[A-Ha-h]/)?.[0]?.toUpperCase();
	if (letter && optionValues.includes(letter)) return letter;
	return text;
};

const parseMultipleAnswer = (raw, options = []) => {
	let values = [];
	if (Array.isArray(raw)) {
		values = raw;
	} else {
		const text = String(raw ?? '').trim();
		try {
			const parsed = JSON.parse(text);
			if (Array.isArray(parsed)) values = parsed;
		} catch (error) {
			values = text.split(/[,，;；|、]+/);
		}
		if (!values.length) values = text.split(/[,，;；|、]+/);
	}
	const optionValues = (Array.isArray(options) ? options : []).map(optionValue);
	return [...new Set(values.map(value => normalizeExistingAnswer(value, options)).filter(value => value && (!optionValues.length || optionValues.includes(value))))];
};

const setCurrentAnswer = (value) => {
	if (!currentQuestionId.value) return;
	answers.value = { ...answers.value, [currentQuestionId.value]: value };
	touchedQuestions.value = { ...touchedQuestions.value, [currentQuestionId.value]: true };
	if (isMockDayExam.value) {
		try {
			uni.setStorageSync(mockDraftKey(), answers.value);
		} catch (e) {}
	}
};

const setMultipleAnswer = (values) => {
	const ordered = currentOptions.value.map(optionValue).filter(value => (values || []).includes(value));
	setCurrentAnswer(ordered);
};

const isMultipleSelected = (option) => Array.isArray(currentAnswer.value) && currentAnswer.value.includes(optionValue(option));

function hasAnswer(question) {
	const value = answers.value[question?.questionItemId];
	return Array.isArray(value) ? value.length > 0 : String(value ?? '').trim().length > 0;
}

const isTouched = (question) => !!touchedQuestions.value[question?.questionItemId];
const markCurrentTouched = () => {
	if (!currentQuestionId.value) return;
	touchedQuestions.value = { ...touchedQuestions.value, [currentQuestionId.value]: true };
};

const jumpToQuestion = (index) => {
	markCurrentTouched();
	currentIndex.value = Math.min(Math.max(0, Number(index) || 0), questions.value.length - 1);
	textFocused.value = false;
};
const previousQuestion = () => {
	if (currentIndex.value <= 0) return;
	markCurrentTouched();
	currentIndex.value -= 1;
	textFocused.value = false;
};
const nextQuestion = () => {
	markCurrentTouched();
	if (!hasAnswer(currentQuestion.value)) uni.showToast({ title: '已先跳过本题，提交前记得检查', icon: 'none' });
	if (currentIndex.value < questions.value.length - 1) currentIndex.value += 1;
	textFocused.value = false;
};

const requestSubmit = () => {
	if (submitting.value) return;
	markCurrentTouched();
	const unanswered = questions.value.filter(question => !hasAnswer(question));
	if (unanswered.length) {
		const touched = { ...touchedQuestions.value };
		unanswered.forEach(question => { touched[question.questionItemId] = true; });
		touchedQuestions.value = touched;
	}
	showAppModal({
		title: unanswered.length ? `还有 ${unanswered.length} 题未作答` : '确认提交检测？',
		content: unanswered.length
			? '未作答题目会按 0 分计算。你可以取消并点击上方题号继续检查。'
			: '提交后将立即判分，并进入本次检测报告。',
		cancelText: '再检查',
		confirmText: unanswered.length ? '仍然提交' : '确认提交',
		confirmColor: '#4f79d8',
		success: ({ confirm }) => {
			if (confirm) submitPractice();
		}
	});
};

const submitPractice = async () => {
	if (submitting.value) return;
	if (judging.value) {
		uni.showToast({ title: '本次测验正在判分中，请稍后查看结果', icon: 'none' });
		return;
	}
	submitting.value = true;
	submitFailure.value = '';
	if (isMockDayExam.value) {
		try {
			uni.removeStorageSync(mockDraftKey());
		} catch (e) {}
		submitted.value = true;
		submitting.value = false;
		uni.showToast({ title: '已完成交卷，正在生成今日总结', icon: 'none' });
		const pid = encodeURIComponent(mockProjectId.value);
		const did = encodeURIComponent(mockDayId.value);
		setTimeout(() => {
			uni.redirectTo({ url: `/pages/learn/report?projectId=${pid}&dayId=${did}` });
		}, 350);
		return;
	}
	uni.showLoading({ title: '正在判分...', mask: true });
	try {
		const serializedAnswers = {};
		questions.value.forEach((question) => {
			const value = answers.value[question.questionItemId];
			serializedAnswers[question.questionItemId] = Array.isArray(value) ? value.join(',') : String(value ?? '').trim();
		});
		await submitPracticeApi(sessionId.value, serializedAnswers);
		submitted.value = true;
		uni.redirectTo({ url: `/pages/library/practice-result?sessionId=${sessionId.value}` });
	} catch (error) {
		// 判分失败：后端不会保存任何成绩，这里保留页面上的作答并给出可识别的失败状态。
		submitFailure.value = error?.message || '提交失败，请稍后重试';
		uni.showToast({ title: submitFailure.value, icon: 'none' });
	} finally {
		submitting.value = false;
		uni.hideLoading();
	}
};

const typeLabel = (type) => ({
	single: '单选题', multiple: '多选题', judge: '判断题', fill: '填空题', subjective: '主观题'
}[type] || '题目');
const optionValue = (option) => {
	const text = String(option || '').trim();
	const match = text.match(/^([A-Ha-h])(?:\s*[.．、)）:：]|\s+)/);
	return match ? match[1].toUpperCase() : text;
};
const formatScore = (value) => {
	const number = Number(value || 0);
	return number.toFixed(number % 1 ? 1 : 0);
};
const displayImage = (raw) => questionImageSrc(raw)
	|| (String(raw || '').includes('/question-platform/question-images/') ? '' : buildQuestionImageUrl(raw));
const imageFallbackText = (raw) => {
	const reason = questionImageError(raw);
	if (reason === 'UNAUTHORIZED') return '登录已失效，请重新登录后查看图片';
	if (reason === 'FORBIDDEN') return '无权查看该题图片';
	if (reason) return '图片加载失败，可稍后重试';
	return '图片加载中…';
};
const previewQuestionImage = (image) => {
	const list = currentQuestion.value?.imageUrls || [];
	const urls = list.map(raw => displayImage(raw) || buildQuestionImageUrl(raw)).filter(Boolean);
	uni.previewImage({ current: displayImage(image) || buildQuestionImageUrl(image), urls });
};
const goBackNow = () => {
	bypassNextBackPress.value = true;
	uni.navigateBack({
		fail: () => uni.redirectTo({ url: '/pages/library/practice-list' })
	});
};
const requestLeaveConfirmation = () => {
	if (leaveConfirmVisible.value || submitting.value) return;
	leaveConfirmVisible.value = true;
	showAppModal({
		title: '暂时离开检测？',
		content: '当前答案尚未提交，离开页面后可能无法保留。',
		cancelText: '继续答题',
		confirmText: '离开',
		confirmColor: '#d06955',
		success: ({ confirm }) => { if (confirm) goBackNow(); },
		complete: () => { leaveConfirmVisible.value = false; }
	});
};
const goBack = () => {
	if (submitting.value) return;
	if (hasUnsubmittedAnswers.value) {
		requestLeaveConfirmation();
		return;
	}
	goBackNow();
};
</script>

<style lang="scss" scoped>
.page-container {
	position: relative;
	isolation: isolate;
	min-height: 100vh;
	padding-bottom: calc(50rpx + env(safe-area-inset-bottom));
	box-sizing: border-box;
	overflow-x: hidden;
	background: transparent;
}

.sticky-shell {
	position: sticky;
	z-index: 40;
	top: 0;
	padding-top: var(--status-bar-height);
	background: rgba(248, 251, 253, 0.78);
	border-bottom: 1rpx solid rgba(84, 106, 143, 0.08);
	box-shadow: 0 12rpx 34rpx rgba(48, 68, 102, 0.05);
	backdrop-filter: blur(26rpx) saturate(1.25);
	-webkit-backdrop-filter: blur(26rpx) saturate(1.25);
}
.top-bar { height: 98rpx; padding: 0 29rpx; display: flex; align-items: center; gap: 19rpx; }
.icon-button { flex: 0 0 auto; width: 66rpx; height: 66rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; background: rgba(255,255,255,.78); border: 1rpx solid rgba(83,109,153,.1); box-shadow: 0 8rpx 22rpx rgba(43,62,94,.055); }
.icon-button:active, .question-number:active, .option-row:active, .judge-option:active, .nav-button:active, .state-action:active { transform: scale(.975); }
.title-block { flex: 1; min-width: 0; }
.page-title { display: block; font-size: 32rpx; font-weight: 700; color: #202b3e; }
.page-subtitle { display: block; max-width: 440rpx; margin-top: 4rpx; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 20rpx; color: #8a93a3; }
.answered-badge { min-width: 66rpx; height: 56rpx; padding: 0 13rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; box-sizing: border-box; font-size: 24rpx; font-weight: 700; color: #5279d6; background: rgba(235,241,255,.9); border: 1rpx solid rgba(79,125,243,.1); }
.answered-total { font-size: 20rpx; font-weight: 700; color: #929cae; }

.progress-panel { padding: 0 29rpx 20rpx; }
.progress-copy { display: flex; align-items: center; justify-content: space-between; margin-bottom: 10rpx; font-size: 20rpx; font-weight: 700; color: #718097; }
.progress-track { height: 8rpx; overflow: hidden; border-radius: 999rpx; background: rgba(134,151,180,.16); }
.progress-fill { height: 100%; border-radius: inherit; background: linear-gradient(90deg, #5a82e5, #55b6b0); box-shadow: 0 0 16rpx rgba(76,139,193,.2); transition: width .24s ease; }
.question-nav { width: 100%; margin-top: 16rpx; white-space: nowrap; }
.question-nav-inner { display: inline-flex; gap: 12rpx; padding: 0 2rpx 4rpx; }
.question-number { position: relative; flex: 0 0 auto; width: 58rpx; height: 58rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; box-sizing: border-box; font-size: 22rpx; font-weight: 700; color: #8590a2; background: rgba(255,255,255,.65); border: 2rpx solid rgba(104,124,157,.1); transition: all .18s ease; }
.question-number.answered { color: #3e8069; background: #edf8f3; border-color: rgba(57,148,108,.14); }
.question-number.missed { color: #bd7440; background: #fff7eb; border-color: rgba(203,126,62,.2); }
.question-number.current { color: #fff; background: linear-gradient(145deg, #5b82e1, #5273cb); border-color: transparent; box-shadow: 0 9rpx 20rpx rgba(71,107,185,.22); transform: translateY(-2rpx); }
.answer-dot { position: absolute; right: 5rpx; bottom: 5rpx; width: 8rpx; height: 8rpx; border-radius: 50%; background: #4ea37d; }
.question-number.current .answer-dot { background: #bdf1dc; }

.content { padding: 28rpx 27rpx 0; box-sizing: border-box; }
.state-card { min-height: 640rpx; padding: 60rpx 34rpx; border-radius: 28rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; box-sizing: border-box; background: rgba(255,255,255,.82); border: 1rpx solid rgba(83,109,153,.08); box-shadow: 0 16rpx 42rpx rgba(45,64,96,.06); }
.state-icon { width: 88rpx; height: 88rpx; border-radius: 28rpx; display: flex; align-items: center; justify-content: center; background: #fff0ec; }
.state-icon.neutral { background: #eef3f9; }
.state-title { display: block; margin-top: 25rpx; font-size: 30rpx; font-weight: 700; color: #1a1a1a; }
.state-desc { display: block; max-width: 500rpx; margin-top: 11rpx; text-align: center; font-size: 22rpx; line-height: 1.6; color: #8a93a3; }
.state-action { margin-top: 30rpx; padding: 18rpx 34rpx; border-radius: 20rpx; font-size: 22rpx; font-weight: 700; color: #fff; background: linear-gradient(135deg,#4f7df3,#4c9a9d); box-shadow: 0 10rpx 22rpx rgba(66,111,174,.18); }

.session-card { display: flex; align-items: center; gap: 17rpx; margin-bottom: 21rpx; padding: 23rpx 24rpx; border-radius: 24rpx; background: rgba(255,255,255,.77); border: 1rpx solid rgba(83,109,153,.08); box-shadow: 0 12rpx 32rpx rgba(44,63,95,.05); }
.session-icon { flex: 0 0 auto; width: 66rpx; height: 66rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; background: linear-gradient(145deg,#edf3ff,#f5f8ff); }
.session-copy { flex: 1; min-width: 0; }
.session-title { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 26rpx; font-weight: 700; color: #2c384b; }
.session-meta { display: block; margin-top: 7rpx; font-size: 20rpx; color: #909bad; }
.focus-chip { flex: 0 0 auto; display: flex; align-items: center; gap: 7rpx; padding: 9rpx 13rpx; border-radius: 999rpx; font-size: 20rpx; font-weight: 700; color: #418168; background: #eaf7f1; }
.focus-dot { width: 8rpx; height: 8rpx; border-radius: 50%; background: #4da17c; box-shadow: 0 0 0 5rpx rgba(77,161,124,.09); }

.question-card { padding: 31rpx 29rpx 28rpx; border-radius: 28rpx; background: rgba(255,255,255,.9); border: 1rpx solid rgba(83,109,153,.09); box-shadow: 0 18rpx 50rpx rgba(40,61,96,.08); animation: card-in .22s ease-out; }
.question-head { display: flex; align-items: center; justify-content: space-between; }
.index-copy { display: flex; align-items: baseline; }
.index-current { font-size: 40rpx; font-weight: 700; color: #334159; }
.index-total { margin-left: 6rpx; font-size: 22rpx; font-weight: 700; color: #a0a8b7; }
.question-tags { display: flex; gap: 9rpx; }
.type-chip,.score-chip { padding: 8rpx 14rpx; border-radius: 999rpx; font-size: 20rpx; font-weight: 700; }
.type-chip { color: #5276ce; background: #edf2ff; }
.score-chip { color: #40836a; background: #eaf7f1; }
.stem { display: block; margin-top: 27rpx; font-size: 30rpx; font-weight: 700; line-height: 1.75; color: #283448; word-break: break-word; }
.question-images { display: flex; flex-direction: column; gap: 14rpx; margin-top: 20rpx; }
.question-image { width: 100%; overflow: hidden; border-radius: 20rpx; background: #f2f5f9; }
.answer-section { margin-top: 30rpx; padding-top: 27rpx; border-top: 1rpx solid rgba(87,108,143,.09); }
.answer-heading { display: flex; align-items: center; justify-content: space-between; margin-bottom: 18rpx; font-size: 22rpx; font-weight: 700; color: #48566c; }
.answer-tip { font-size: 20rpx; font-weight: 700; color: #7987a0; }
.option-list { display: flex; flex-direction: column; gap: 14rpx; }
.option-row { min-height: 88rpx; padding: 18rpx 21rpx; border-radius: 20rpx; display: flex; align-items: center; gap: 14rpx; box-sizing: border-box; background: #f7f9fc; border: 2rpx solid transparent; transition: all .18s ease; }
.option-row.selected { background: linear-gradient(135deg,#eef3ff,#f0faf8); border-color: rgba(81,123,218,.36); box-shadow: 0 8rpx 22rpx rgba(68,106,175,.08); }
.native-control { flex: 0 0 auto; transform: scale(.86); }
.option-label { flex: 1; font-size: 24rpx; line-height: 1.55; color: #4c586b; }
.option-row.selected .option-label { color: #30435f; font-weight: 700; }
.judge-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 15rpx; }
.judge-option { height: 116rpx; border-radius: 24rpx; display: flex; align-items: center; justify-content: center; gap: 13rpx; font-size: 26rpx; font-weight: 700; color: #526075; background: #f7f9fc; border: 2rpx solid transparent; transition: all .18s ease; }
.judge-icon { width: 48rpx; height: 48rpx; border-radius: 16rpx; display: flex; align-items: center; justify-content: center; background: #e9f6ef; }
.judge-icon.negative { background: #fff0ed; }
.judge-option.selected { color: #fff; background: linear-gradient(145deg,#5a82df,#4c9ca0); border-color: transparent; box-shadow: 0 11rpx 26rpx rgba(69,112,178,.18); }
.judge-option.selected .judge-icon { background: rgba(255,255,255,.17); }
.text-answer-wrap { padding: 20rpx 21rpx 15rpx; border-radius: 24rpx; background: #f7f9fc; border: 2rpx solid transparent; transition: border-color .18s ease, background .18s ease; }
.text-answer-wrap.focused { background: #fbfcff; border-color: rgba(81,123,218,.32); }
.text-answer { width: 100%; min-height: 180rpx; font-size: 24rpx; line-height: 1.65; color: #354155; }
.text-answer-footer { display: flex; align-items: center; justify-content: space-between; margin-top: 13rpx; padding-top: 13rpx; border-top: 1rpx solid rgba(94,116,150,.08); font-size: 20rpx; color: #99a2b1; }
.unanswered-hint { display: flex; align-items: flex-start; gap: 9rpx; margin-top: 17rpx; padding: 14rpx 16rpx; border-radius: 16rpx; font-size: 20rpx; line-height: 1.45; color: #a66533; background: #fff7ea; border: 1rpx solid rgba(204,129,62,.1); }
.question-actions { display: flex; gap: 15rpx; margin-top: 30rpx; padding-top: 25rpx; border-top: 1rpx solid rgba(87,108,143,.09); }
.nav-button { height: 82rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; gap: 9rpx; font-size: 22rpx; font-weight: 700; transition: transform .18s ease; }
.nav-button.previous { flex: .78; color: #68758a; background: #edf1f6; }
.nav-button.next,.nav-button.submit { flex: 1.22; color: #fff; background: linear-gradient(135deg,#4f7df3,#4e9c9e); box-shadow: 0 11rpx 25rpx rgba(67,111,174,.19); }
.nav-button.submit { background: linear-gradient(135deg,#4d8d75,#4ba7a0); }
.disabled { opacity: .45; pointer-events: none; }
.submit-note { display: flex; align-items: flex-start; justify-content: center; gap: 9rpx; padding: 22rpx 18rpx 0; font-size: 20rpx; line-height: 1.5; color: #8a93a3; }
.submit-failure { display: flex; flex-direction: column; gap: 8rpx; margin-top: 26rpx; padding: 18rpx 20rpx; border-radius: 20rpx; color: #a94f43; background: #fff1ee; border: 1rpx solid rgba(185,92,81,.16); }
.submit-failure-text { font-size: 22rpx; font-weight: 700; line-height: 1.45; }
.submit-failure-hint { font-size: 20rpx; line-height: 1.5; color: #b57a72; }
.judging-banner { display: flex; align-items: flex-start; gap: 10rpx; margin-top: 26rpx; padding: 18rpx 20rpx; border-radius: 20rpx; font-size: 22rpx; line-height: 1.5; color: #45639f; background: #eef3ff; border: 1rpx solid rgba(79,121,216,.16); }
.answered-total, .progress-copy, .session-meta, .focus-chip, .type-chip, .score-chip,
.answer-tip, .text-answer-footer, .submit-note { font-size: 20rpx; }

@keyframes card-in { from { opacity: .45; transform: translateY(10rpx); } to { opacity: 1; transform: translateY(0); } }
@media (prefers-reduced-motion: reduce) {
	.question-card { animation: none; }
	.progress-fill,.question-number,.option-row,.judge-option { transition: none; }
}

.mock-exam-bar {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 12rpx;
	flex-wrap: wrap;
	margin-bottom: 18rpx;
	padding: 16rpx 22rpx;
	border-radius: 20rpx;
	background: rgba(255, 255, 255, 0.88);
	border: 1rpx solid rgba(79, 125, 243, 0.16);
}
.mock-exam-meta { font-size: 21rpx; color: #5b6980; }
.mock-exam-skip { font-size: 21rpx; font-weight: 600; color: #4f7df3; flex-shrink: 0; }

/* 电脑与平板：内容列居中，吸顶栏保持通栏 */
.content { @include a3-desktop(880px); }
.sticky-shell .top-bar { @include a3-desktop-inset(880px); }
</style>
