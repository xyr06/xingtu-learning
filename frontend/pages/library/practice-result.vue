<template>
	<view class="page-container a3-state-page">
		<TimeBackground />

		<view class="sticky-header">
			<view class="top-bar">
				<view class="icon-button" @click="goBack">
					<up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon>
				</view>
				<view class="title-block">
					<text class="page-title">检测报告</text>
					<text class="page-subtitle">{{ practice?.title || '复盘比得分更重要' }}</text>
				</view>
				<view class="report-mark"><up-icon name="checkmark-circle" size="22" color="#438f70"></up-icon></view>
			</view>
		</view>

		<view class="content a3-state-content">
            <view v-if="hasStudyOrigin" class="study-origin">
                <text>本次覆盖 {{ (practice.studyDay.dates || []).join('、') || practice.studyDay.date || '当前学习日' }}</text>
                <button class="study-return" @click="returnToStudyDay">回到所属学习页</button>
            </view>
			<view v-if="loading" class="state-card a3-full-page-state">
				<AppLoadingState title="正在生成报告" description="整理得分、答案与知识点表现" />
			</view>
			<view v-else-if="loadFailed" class="state-card a3-full-page-state">
				<view class="state-icon"><up-icon name="warning" size="28" color="#d06955"></up-icon></view>
				<text class="state-title">报告加载失败</text>
				<text class="state-desc">结果已经保存，可以放心重新加载。</text>
				<view class="state-action" @click="loadResult">重新加载</view>
			</view>
			<view v-else-if="judging" class="state-card a3-full-page-state">
				<view class="state-icon neutral"><up-icon name="clock" size="28" color="#4f7df3"></up-icon></view>
				<text class="state-title">判分进行中</text>
				<text class="state-desc">本次测验正在判分，成绩写入后这里会显示完整报告，请勿重复提交。</text>
				<view class="state-action" @click="loadResult">刷新结果</view>
				<view class="state-action" @click="goBack">返回检测列表</view>
			</view>
			<view v-else-if="resultItems.length === 0" class="state-card a3-full-page-state">
				<view class="state-icon neutral"><up-icon name="file-text" size="28" color="#7f8ca1"></up-icon></view>
				<text class="state-title">暂无可展示的结果</text>
				<text class="state-desc">返回检测列表，完成一次测验后再来查看。</text>
				<view class="state-action" @click="goBack">返回检测列表</view>
			</view>

			<template v-else>
				<view class="report-hero">
					<view class="hero-orb orb-one"></view>
					<view class="hero-orb orb-two"></view>
					<view class="report-main">
						<view class="score-ring" :style="scoreRingStyle">
							<view class="score-ring-inner">
								<text class="score-value">{{ formatScore(earnedScore) }}</text>
								<text class="score-unit">分</text>
							</view>
						</view>
						<view class="report-copy">
							<text class="report-kicker">本次检测完成</text>
							<text class="report-title">{{ performanceTitle }}</text>
							<text class="report-desc">{{ performanceDescription }}</text>
						</view>
					</view>
					<view class="summary-grid">
						<view class="summary-item">
							<text class="summary-value">{{ correctCount }}<text class="summary-small">/{{ resultItems.length }}</text></text>
							<text class="summary-label">满分题目</text>
						</view>
						<view class="summary-divider"></view>
						<view class="summary-item">
							<text class="summary-value blue">{{ scorePercent }}%</text>
							<text class="summary-label">本次得分率</text>
						</view>
						<view class="summary-divider"></view>
						<view class="summary-item">
							<text class="summary-value warm">{{ reviewCount }}</text>
							<text class="summary-label">需要复盘</text>
						</view>
					</view>
				</view>

				<view v-if="knowledgeStats.length" class="kp-breakdown-card">
					<text class="kp-breakdown-title">各知识点表现</text>
					<view v-for="kp in knowledgeStats" :key="kp.name" class="kp-row">
						<text class="kp-name">{{ kp.name }}</text>
						<text class="kp-stat" :class="{ weak: kp.needsReview > 0 }">
							满分 {{ kp.correct }}/{{ kp.total }} 题（{{ kp.rate }}%）{{ kp.needsReview ? ' · 建议复盘' : '' }}
						</text>
					</view>
				</view>

				<view class="section-heading">
					<view>
						<text class="section-title">逐题复盘</text>
						<text class="section-subtitle">点击题目展开答案与解析</text>
					</view>
					<view class="review-progress-group">
						<text class="review-progress-copy">{{ reviewProgress.label }}</text>
						<view class="review-progress"><view class="review-progress-fill" :style="{ width: `${reviewProgress.percent}%` }"></view></view>
					</view>
				</view>

				<view class="filter-tabs">
					<view class="filter-tab" :class="{ active: resultFilter === 'all' }" @click="resultFilter = 'all'">
						<text>全部题目</text><text class="filter-count">{{ resultItems.length }}</text>
					</view>
					<view class="filter-tab" :class="{ active: resultFilter === 'review' }" @click="resultFilter = 'review'">
						<text>错题 / 部分得分</text><text class="filter-count warm">{{ reviewCount }}</text>
					</view>
				</view>

				<view v-if="filteredResultItems.length === 0" class="review-empty">
					<view class="review-empty-icon"><up-icon name="checkmark-circle" size="30" color="#3f966f"></up-icon></view>
					<text class="review-empty-title">没有需要复盘的题目</text>
					<text class="review-empty-desc">本次作答全部拿到满分，状态很棒。</text>
				</view>
				<view v-else class="result-list">
					<view v-for="item in filteredResultItems" :key="item.question.questionItemId || item.index"
						class="result-card" :class="resultCardClass(item)">
						<view class="result-card-head" @click="toggleExpanded(item)">
							<view class="result-index" :class="resultCardClass(item)">{{ item.index + 1 }}</view>
							<view class="result-head-copy">
								<view class="result-title-row">
									<text class="result-type">{{ typeLabel(item.question.questionType) }}</text>
									<text class="result-status" :class="resultCardClass(item)">{{ resultStatusLabel(item) }}</text>
								</view>
								<text class="stem-preview">{{ item.question.stem || '暂无题干' }}</text>
							</view>
							<view class="result-score-copy">
								<text class="result-score">{{ formatScore(item.answer?.score) }}</text>
								<text class="result-full">/{{ formatScore(item.question.questionScore) }}</text>
								<view class="expand-icon" :class="{ expanded: isExpanded(item) }">
									<up-icon name="arrow-down" size="15" color="#8a93a3"></up-icon>
								</view>
							</view>
						</view>

						<view v-if="isExpanded(item)" class="result-detail">
							<text class="full-stem">{{ item.question.stem || '暂无题干' }}</text>
							<view v-if="item.question.imageUrls?.length" class="question-images">
								<image v-for="image in item.question.imageUrls" :key="image" class="question-image"
									:src="displayImage(image)" mode="widthFix" @click="previewQuestionImage(item.question, image)" />
								<text v-if="imageFallbackText(item.question)" class="image-fallback">{{ imageFallbackText(item.question) }}</text>
							</view>

							<view class="answer-compare">
								<view class="answer-panel user" :class="{ wrong: isReviewCandidate(item) }">
									<view class="answer-label-row"><view class="answer-dot user"></view><text>你的答案</text></view>
									<text class="answer-text">{{ displayAnswer(item.answer?.userAnswer, '未作答') }}</text>
								</view>
								<view class="answer-panel standard">
									<view class="answer-label-row"><view class="answer-dot standard"></view><text>参考答案</text></view>
									<text class="answer-text">{{ displayAnswer(item.question.answer, '暂无参考答案') }}</text>
								</view>
							</view>

							<view v-if="item.answer?.judgeComment" class="analysis-panel judge">
								<view class="analysis-heading"><up-icon name="chat" size="16" color="#5878bd"></up-icon><text>判分反馈</text></view>
								<text class="analysis-text">{{ item.answer.judgeComment }}</text>
							</view>
							<view class="analysis-panel">
								<view class="analysis-heading"><up-icon name="info-circle" size="17" color="#9b772f"></up-icon><text>题目解析</text></view>
								<text class="analysis-text">{{ item.question.analysis || '暂无解析' }}</text>
							</view>

							<view v-if="isReviewCandidate(item)" class="mistake-action"
								:class="{ imported: isImported(item.answer), disabled: importingAnswerId === item.answer?.answerId }"
								@click="importMistake(item)">
								<up-icon :name="isImported(item.answer) ? 'checkmark-circle' : 'plus-circle'" size="17"
									:color="isImported(item.answer) ? '#3b8c69' : '#ffffff'"></up-icon>
								<text>{{ mistakeActionText(item) }}</text>
							</view>
						</view>
					</view>
				</view>

				<view class="report-footer">
					<view class="footer-icon"><up-icon name="clock" size="16" color="#6f7e94"></up-icon></view>
					<text class="footer-text">错题已保留在本次报告中，也可以一键加入错题本或重新练习（保留历史记录）。</text>
					<view class="footer-actions">
						<button v-if="practice?.setId" class="footer-retry-btn" :disabled="retryingPractice" @click="retryPractice">
							{{ retryingPractice ? '创建中…' : '再练一次' }}
						</button>
						<button v-if="hasStudyOrigin" class="footer-return-btn" @click="returnToStudyDay">
							返回学习页
						</button>
					</view>
				</view>
			</template>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { buildQuestionImageUrl, createPracticeApi, getPracticeApi, importPracticeAnswerToMistakeApi } from '@/api/library.js';
import { hydrateQuestionImages, questionImageSrc, questionImageError } from '@/utils/questionImages.js';
import { openStudyDay, summarizeKnowledgePerformance, computePracticeReviewProgress } from '@/utils/studyDayNav.js';
import AppLoadingState from '@/components/AppLoadingState.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const sessionId = ref('');
const practice = ref(null);
const loading = ref(false);
const judging = ref(false);
const loadFailed = ref(false);
const importingAnswerId = ref('');
const retryingPractice = ref(false);
const resultFilter = ref('all');
const expandedItems = ref({});
const reviewedItems = ref({});

const resultItems = computed(() => {
	const questions = Array.isArray(practice.value?.questions) ? practice.value.questions : [];
	const answerList = Array.isArray(practice.value?.answers) ? practice.value.answers : [];
	return questions.map((question, index) => ({
		index,
		question,
		answer: answerList.find(answer => answer.questionItemId === question.questionItemId) || null
	}));
});
const earnedScore = computed(() => Number(practice.value?.totalScore || 0));
const maximumScore = computed(() => {
	const total = resultItems.value.reduce((sum, item) => sum + Number(item.question?.questionScore || 0), 0);
	return total > 0 ? total : 100;
});
const scorePercent = computed(() => Math.max(0, Math.min(100, Math.round(earnedScore.value * 100 / maximumScore.value))));
const correctCount = computed(() => resultItems.value.filter(isFullyCorrect).length);
const reviewCount = computed(() => resultItems.value.filter(isReviewCandidate).length);
const reviewProgress = computed(() => computePracticeReviewProgress({
	resultItems: resultItems.value,
	reviewedMap: reviewedItems.value,
	filter: resultFilter.value,
	isReviewCandidate,
	itemKey
}));
const filteredResultItems = computed(() => resultFilter.value === 'review'
	? resultItems.value.filter(isReviewCandidate)
	: resultItems.value);
const scoreRingStyle = computed(() => ({
	background: `conic-gradient(#53a98a 0deg, #5e88df ${scorePercent.value * 3.6}deg, rgba(121, 141, 173, 0.14) ${scorePercent.value * 3.6}deg, rgba(121, 141, 173, 0.14) 360deg)`
}));
const hasStudyOrigin = computed(() => Boolean(practice.value?.studyDay?.profileId && practice.value?.studyDay?.dailyPlanId));
const knowledgeStats = computed(() => summarizeKnowledgePerformance(resultItems.value));
const returnToStudyDay = () => {
    const source = practice.value?.studyDay;
    if (!source?.profileId || !source?.dailyPlanId) return;
    openStudyDay({
        profileId: source.profileId,
        dailyPlanId: source.dailyPlanId,
        date: source.date || (Array.isArray(source.dates) ? source.dates[source.dates.length - 1] : '') || '',
        itemId: source.itemId || source.learningItemId || ''
    });
};
const retryPractice = async () => {
    if (retryingPractice.value || !practice.value?.setId) return;
    retryingPractice.value = true;
    try {
        const res = await createPracticeApi({
            setId: practice.value.setId,
            title: practice.value.title || '再次练习'
        });
        const newSessionId = res?.data?.sessionId;
        if (newSessionId) {
            uni.navigateTo({ url: `/pages/library/practice?sessionId=${encodeURIComponent(newSessionId)}` });
        } else {
            uni.showToast({ title: '暂时无法创建新练习', icon: 'none' });
        }
    } catch (error) {
        uni.showToast({ title: error?.message || '创建新练习失败，请重试', icon: 'none' });
    } finally {
        retryingPractice.value = false;
    }
};
const performanceTitle = computed(() => {
	if (scorePercent.value >= 90) return '掌握得非常扎实';
	if (scorePercent.value >= 75) return '整体表现很不错';
	if (scorePercent.value >= 60) return '基础已经建立起来';
	return '找到薄弱点就是进步';
});
const performanceDescription = computed(() => {
	if (!reviewCount.value) return '所有题目都拿到了满分，继续保持这份专注。';
	if (reviewCount.value <= 2) return `再复盘 ${reviewCount.value} 道题，就能把这次检测完整吃透。`;
	return `建议先处理下面 ${reviewCount.value} 道题，重点看答案差异和解析。`;
});

onLoad((options = {}) => {
	sessionId.value = options.sessionId || '';
	if (!sessionId.value) {
		loadFailed.value = true;
		return;
	}
	loadResult();
});

const loadResult = async () => {
	if (!sessionId.value || loading.value) return;
	loading.value = true;
	loadFailed.value = false;
	try {
		const result = await getPracticeApi(sessionId.value);
		practice.value = result.data || null;
		judging.value = result.data?.status === 'judging';
		hydrateQuestionImages(resultItems.value.flatMap(item => item.question?.imageUrls || []));
		expandedItems.value = {};
		reviewedItems.value = {};
		const firstReviewItem = resultItems.value.find(isReviewCandidate);
		const firstItem = firstReviewItem || resultItems.value[0];
		if (firstItem) {
			const key = itemKey(firstItem);
			expandedItems.value = { [key]: true };
			reviewedItems.value = { [key]: true };
		}
	} catch (error) {
		loadFailed.value = true;
	} finally {
		loading.value = false;
	}
};

function isFullyCorrect(item) {
	const score = Number(item?.answer?.score || 0);
	const full = Number(item?.question?.questionScore || 0);
	return full > 0 ? score >= full - 0.01 : !!item?.answer?.isCorrect;
}

function isPartial(item) {
	const score = Number(item?.answer?.score || 0);
	return score > 0 && !isFullyCorrect(item);
}

function isReviewCandidate(item) {
	return !isFullyCorrect(item);
}

const isImported = (answer) => answer?.importedToMistake === true || Number(answer?.importedToMistake || 0) === 1;
const itemKey = (item) => item?.question?.questionItemId || `question-${item?.index || 0}`;
const isExpanded = (item) => !!expandedItems.value[itemKey(item)];
const toggleExpanded = (item) => {
	const key = itemKey(item);
	const willExpand = !expandedItems.value[key];
	expandedItems.value = { ...expandedItems.value, [key]: willExpand };
	if (willExpand) {
		reviewedItems.value = { ...reviewedItems.value, [key]: true };
	}
};

const resultCardClass = (item) => {
	if (isFullyCorrect(item)) return 'correct';
	if (isPartial(item)) return 'partial';
	return 'wrong';
};
const resultStatusLabel = (item) => {
	if (isFullyCorrect(item)) return '满分';
	if (isPartial(item)) return '部分得分';
	return item.answer?.userAnswer ? '需要复盘' : '未作答';
};

const importMistake = async (item) => {
	const answer = item?.answer;
	if (!isReviewCandidate(item) || !answer?.answerId || importingAnswerId.value || isImported(answer)) return;
	importingAnswerId.value = answer.answerId;
	try {
		await importPracticeAnswerToMistakeApi(answer.answerId);
		answer.importedToMistake = true;
		uni.showToast({ title: '已加入错题本', icon: 'success' });
	} catch (error) {
		uni.showToast({ title: error?.message || '导入失败，请稍后重试', icon: 'none' });
	} finally {
		importingAnswerId.value = '';
	}
};

const mistakeActionText = (item) => {
	if (isImported(item.answer)) return '已加入错题本';
	if (importingAnswerId.value === item.answer?.answerId) return '正在导入...';
	return '加入错题本继续复习';
};
const displayAnswer = (value, fallback) => {
	if (Array.isArray(value)) return value.length ? value.join('、') : fallback;
	const text = String(value ?? '').trim();
	return text || fallback;
};
const typeLabel = (type) => ({
	single: '单选题', multiple: '多选题', judge: '判断题', fill: '填空题', subjective: '主观题'
}[type] || '题目');
const formatScore = (value) => {
	const number = Number(value || 0);
	return number.toFixed(number % 1 ? 1 : 0);
};
const displayImage = (raw) => questionImageSrc(raw)
	|| (String(raw || '').includes('/question-platform/question-images/') ? '' : buildQuestionImageUrl(raw));
const imageFallbackText = (question) => {
	const list = question?.imageUrls || [];
	if (!list.length) return '';
	if (list.some(raw => displayImage(raw))) return '';
	const reason = list.map(raw => questionImageError(raw)).find(Boolean);
	if (reason === 'UNAUTHORIZED') return '登录已失效，请重新登录后查看图片';
	if (reason === 'FORBIDDEN') return '无权查看该题图片';
	if (reason) return '图片加载失败，可稍后重试';
	return '图片加载中…';
};
const previewQuestionImage = (question, image) => {
	const urls = (question?.imageUrls || []).map(raw => displayImage(raw) || buildQuestionImageUrl(raw)).filter(Boolean);
	uni.previewImage({ current: displayImage(image) || buildQuestionImageUrl(image), urls });
};
const goBack = () => uni.navigateBack({ fail: () => uni.redirectTo({ url: '/pages/library/practice-list' }) });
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
.sticky-header { position: sticky; z-index: 35; top: 0; padding-top: var(--status-bar-height); background: rgba(249,251,253,.76); border-bottom: 1rpx solid rgba(84,106,143,.08); box-shadow: 0 11rpx 32rpx rgba(48,68,102,.045); backdrop-filter: blur(26rpx) saturate(1.25); -webkit-backdrop-filter: blur(26rpx) saturate(1.25); }
.top-bar { height: 102rpx; padding: 0 29rpx; display: flex; align-items: center; gap: 19rpx; }
.icon-button { flex: 0 0 auto; width: 66rpx; height: 66rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; background: rgba(255,255,255,.78); border: 1rpx solid rgba(83,109,153,.1); box-shadow: 0 8rpx 22rpx rgba(43,62,94,.055); }
.icon-button:active,.filter-tab:active,.result-card-head:active,.mistake-action:active,.state-action:active { transform: scale(.975); }
.title-block { flex: 1; min-width: 0; }
.page-title { display: block; font-size: 32rpx; font-weight: 700; color: #202b3e; }
.page-subtitle { display: block; max-width: 450rpx; margin-top: 4rpx; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 20rpx; color: #8a93a3; }
.report-mark { flex: 0 0 auto; width: 62rpx; height: 62rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; background: #eaf7f1; border: 1rpx solid rgba(57,148,108,.1); }
.content { padding: 29rpx 27rpx 0; box-sizing: border-box; }

.state-card { min-height: 680rpx; padding: 60rpx 34rpx; border-radius: 28rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; box-sizing: border-box; background: rgba(255,255,255,.82); border: 1rpx solid rgba(83,109,153,.08); box-shadow: 0 16rpx 42rpx rgba(45,64,96,.06); }
.state-icon { width: 88rpx; height: 88rpx; border-radius: 28rpx; display: flex; align-items: center; justify-content: center; background: #fff0ec; }
.state-icon.neutral { background: #eef3f9; }
.state-title { display: block; margin-top: 25rpx; font-size: 30rpx; font-weight: 700; color: #1a1a1a; }
.state-desc { display: block; max-width: 500rpx; margin-top: 11rpx; text-align: center; font-size: 22rpx; line-height: 1.6; color: #8a93a3; }
.state-action { margin-top: 30rpx; padding: 18rpx 34rpx; border-radius: 20rpx; font-size: 22rpx; font-weight: 700; color: #fff; background: linear-gradient(135deg,#4f7df3,#4c9a9d); box-shadow: 0 10rpx 22rpx rgba(66,111,174,.18); }

.report-hero { position: relative; overflow: hidden; padding: 35rpx 30rpx 28rpx; border-radius: 36rpx; background: linear-gradient(145deg,rgba(255,255,255,.94),rgba(239,247,255,.86)); border: 1rpx solid rgba(83,109,153,.1); box-shadow: 0 19rpx 52rpx rgba(40,62,99,.085); }
.hero-orb { position: absolute; border-radius: 50%; pointer-events: none; }
.orb-one { right: -70rpx; top: -90rpx; width: 300rpx; height: 300rpx; background: rgba(86,137,221,.11); filter: blur(5rpx); }
.orb-two { left: -100rpx; bottom: -145rpx; width: 280rpx; height: 280rpx; background: rgba(71,171,143,.09); filter: blur(8rpx); }
.report-main { position: relative; z-index: 1; display: flex; align-items: center; gap: 30rpx; }
.score-ring { flex: 0 0 auto; width: 190rpx; height: 190rpx; padding: 14rpx; border-radius: 50%; box-sizing: border-box; display: flex; align-items: center; justify-content: center; box-shadow: 0 13rpx 32rpx rgba(72,111,171,.14); }
.score-ring-inner { width: 100%; height: 100%; border-radius: 50%; display: flex; align-items: baseline; justify-content: center; padding-top: 51rpx; box-sizing: border-box; background: rgba(255,255,255,.96); box-shadow: inset 0 0 0 1rpx rgba(89,111,150,.06); }
.score-value { font-size: 52rpx; font-weight: 700; line-height: 1; color: #30415a; }
.score-unit { margin-left: 5rpx; font-size: 20rpx; font-weight: 700; color: #8090a8; }
.report-copy { flex: 1; min-width: 0; }
.report-kicker { display: block; font-size: 20rpx; font-weight: 700; letter-spacing: 2rpx; color: #53827c; }
.report-title { display: block; margin-top: 10rpx; font-size: 32rpx; font-weight: 700; line-height: 1.35; color: #29364b; }
.report-desc { display: block; margin-top: 11rpx; font-size: 22rpx; line-height: 1.55; color: #8a93a3; }
.summary-grid { position: relative; z-index: 1; display: flex; align-items: center; margin-top: 31rpx; padding: 21rpx 8rpx; border-radius: 24rpx; background: rgba(255,255,255,.66); border: 1rpx solid rgba(91,111,151,.07); }
.summary-item { flex: 1; text-align: center; }
.summary-value { display: block; font-size: 32rpx; font-weight: 700; color: #358663; }
.summary-value.blue { color: #5579d1; }
.summary-value.warm { color: #c2773c; }
.summary-small { font-size: 20rpx; font-weight: 700; color: #9aa3b2; }
.summary-label { display: block; margin-top: 5rpx; font-size: 20rpx; color: #8e99aa; }
.summary-divider { width: 1rpx; height: 45rpx; background: rgba(91,111,151,.12); }

.section-heading { display: flex; align-items: flex-end; justify-content: space-between; margin: 34rpx 3rpx 19rpx; }
.section-title { display: block; font-size: 30rpx; font-weight: 700; color: #283449; }
.section-subtitle { display: block; margin-top: 5rpx; font-size: 20rpx; color: #8c97a8; }
.review-progress-group { display: flex; flex-direction: column; align-items: flex-end; gap: 8rpx; margin-bottom: 3rpx; }
.review-progress-copy { font-size: 20rpx; font-weight: 700; color: #738197; }
.review-progress { width: 116rpx; height: 8rpx; overflow: hidden; border-radius: 999rpx; background: rgba(130,148,177,.16); }
.review-progress-fill { height: 100%; border-radius: inherit; background: linear-gradient(90deg,#5a82df,#4ca284); transition: width .22s ease; }
.filter-tabs { display: flex; gap: 10rpx; margin-bottom: 22rpx; padding: 8rpx; border-radius: 24rpx; background: rgba(229,235,244,.68); border: 1rpx solid rgba(91,111,151,.06); }
.filter-tab { flex: 1; min-height: 65rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; gap: 8rpx; font-size: 22rpx; font-weight: 700; color: #7c8799; transition: all .18s ease; }
.filter-tab.active { color: #2d3a4e; background: rgba(255,255,255,.94); box-shadow: 0 7rpx 20rpx rgba(53,72,105,.08); }
.filter-count { min-width: 30rpx; height: 30rpx; padding: 0 7rpx; border-radius: 999rpx; display: flex; align-items: center; justify-content: center; box-sizing: border-box; font-size: 20rpx; background: rgba(108,124,150,.11); }
.filter-count.warm { color: #a86434; background: rgba(211,136,72,.11); }

.review-empty { min-height: 390rpx; padding: 45rpx; border-radius: 31rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; background: rgba(255,255,255,.8); border: 1rpx solid rgba(83,109,153,.08); box-shadow: 0 15rpx 39rpx rgba(45,64,96,.055); }
.review-empty-icon { width: 82rpx; height: 82rpx; border-radius: 28rpx; display: flex; align-items: center; justify-content: center; background: #eaf7f1; }
.review-empty-title { display: block; margin-top: 23rpx; font-size: 28rpx; font-weight: 700; color: #30403b; }
.review-empty-desc { display: block; margin-top: 9rpx; font-size: 22rpx; color: #8a93a3; }
.result-list { display: flex; flex-direction: column; gap: 18rpx; }
.result-card { overflow: hidden; border-radius: 28rpx; background: rgba(255,255,255,.88); border: 1rpx solid rgba(83,109,153,.085); box-shadow: 0 14rpx 40rpx rgba(42,61,93,.065); }
.result-card.correct { border-left: 7rpx solid #54a47e; }
.result-card.partial { border-left: 7rpx solid #dfa04f; }
.result-card.wrong { border-left: 7rpx solid #d36c60; }
.result-card-head { min-height: 124rpx; padding: 23rpx 23rpx 23rpx 20rpx; display: flex; align-items: center; gap: 17rpx; box-sizing: border-box; transition: transform .16s ease; }
.result-index { flex: 0 0 auto; width: 58rpx; height: 58rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; font-size: 22rpx; font-weight: 700; }
.result-index.correct { color: #358663; background: #eaf7f1; }
.result-index.partial { color: #af6f27; background: #fff4df; }
.result-index.wrong { color: #bd5e52; background: #fff0ed; }
.result-head-copy { flex: 1; min-width: 0; }
.result-title-row { display: flex; align-items: center; gap: 10rpx; }
.result-type { font-size: 22rpx; font-weight: 700; color: #536075; }
.result-status { padding: 5rpx 10rpx; border-radius: 999rpx; font-size: 20rpx; font-weight: 700; }
.result-status.correct { color: #358663; background: #eaf7f1; }
.result-status.partial { color: #aa6a26; background: #fff3de; }
.result-status.wrong { color: #b95c51; background: #fff0ed; }
.stem-preview { display: block; max-width: 100%; margin-top: 8rpx; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 22rpx; color: #8791a1; }
.result-score-copy { flex: 0 0 auto; display: flex; align-items: baseline; }
.result-score { font-size: 28rpx; font-weight: 700; color: #354257; }
.result-full { font-size: 20rpx; color: #9ba4b3; }
.expand-icon { margin-left: 9rpx; transition: transform .2s ease; }
.expand-icon.expanded { transform: rotate(180deg); }
.result-detail { padding: 4rpx 24rpx 26rpx; border-top: 1rpx solid rgba(86,108,144,.08); animation: detail-in .2s ease-out; }
.full-stem { display: block; padding: 24rpx 2rpx 20rpx; font-size: 26rpx; font-weight: 700; line-height: 1.65; color: #354156; }
.question-images { display: flex; flex-direction: column; gap: 13rpx; margin-bottom: 18rpx; }
.question-image { width: 100%; overflow: hidden; border-radius: 20rpx; background: #f2f5f9; }
.answer-compare { display: grid; grid-template-columns: 1fr 1fr; gap: 13rpx; }
.answer-panel { min-height: 130rpx; padding: 18rpx; border-radius: 20rpx; box-sizing: border-box; }
.answer-panel.user { background: #f3f6fb; }
.answer-panel.user.wrong { background: #fff3f0; }
.answer-panel.standard { background: #edf8f3; }
.answer-label-row { display: flex; align-items: center; gap: 8rpx; font-size: 20rpx; font-weight: 700; color: #6a7689; }
.answer-dot { width: 10rpx; height: 10rpx; border-radius: 50%; }
.answer-dot.user { background: #7d8ba2; }
.answer-dot.standard { background: #4a9b76; }
.answer-text { display: block; margin-top: 12rpx; font-size: 22rpx; font-weight: 700; line-height: 1.55; color: #3f4c60; word-break: break-word; }
.analysis-panel { margin-top: 14rpx; padding: 20rpx; border-radius: 20rpx; background: #fff8e9; border: 1rpx solid rgba(183,134,51,.08); }
.analysis-panel.judge { background: #eef3ff; border-color: rgba(79,117,191,.08); }
.analysis-heading { display: flex; align-items: center; gap: 9rpx; font-size: 22rpx; font-weight: 700; color: #65563a; }
.analysis-panel.judge .analysis-heading { color: #536a9d; }
.analysis-text { display: block; margin-top: 11rpx; font-size: 22rpx; line-height: 1.65; color: #5f6672; word-break: break-word; }
.mistake-action { height: 76rpx; margin-top: 18rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; gap: 9rpx; font-size: 22rpx; font-weight: 700; color: #fff; background: linear-gradient(135deg,#d57460,#bf5d55); box-shadow: 0 10rpx 24rpx rgba(188,88,75,.17); transition: transform .16s ease; }
.mistake-action.imported { color: #3b8c69; background: #eaf7f1; box-shadow: none; border: 1rpx solid rgba(57,148,108,.12); pointer-events: none; }
.mistake-action.disabled { opacity: .55; pointer-events: none; }
.report-footer { display: flex; align-items: flex-start; gap: 12rpx; margin-top: 24rpx; padding: 21rpx 22rpx; border-radius: 20rpx; font-size: 20rpx; line-height: 1.55; color: #748197; background: rgba(255,255,255,.62); border: 1rpx solid rgba(83,109,153,.07); }
.footer-icon { flex: 0 0 auto; width: 38rpx; height: 38rpx; border-radius: 12rpx; display: flex; align-items: center; justify-content: center; background: #edf1f7; }
.report-kicker, .summary-small, .summary-label, .review-progress-copy, .filter-count,
.result-status, .result-full, .answer-label-row { font-size: 20rpx; }

@keyframes detail-in { from { opacity: .4; transform: translateY(-7rpx); } to { opacity: 1; transform: translateY(0); } }
@media (max-width: 380px) {
	.report-main { gap: 20rpx; }
	.score-ring { width: 170rpx; height: 170rpx; }
	.score-ring-inner { padding-top: 44rpx; }
	.report-title { font-size: 30rpx; }
	.answer-compare { grid-template-columns: 1fr; }
}
@media (prefers-reduced-motion: reduce) {
	.result-detail { animation: none; }
	.review-progress-fill,.expand-icon,.filter-tab { transition: none; }
}

/* 电脑与平板：内容列居中，吸顶栏保持通栏 */
.content { @include a3-desktop(880px); }
.sticky-header .top-bar { @include a3-desktop-inset(880px); }
.study-origin { display: flex; flex-wrap: wrap; align-items: center; gap: 14rpx; margin-bottom: 20rpx; font-size: 24rpx; }
.study-return { margin: 0; width: fit-content; color: #354f9c; background: #eaf0fd; font-size: 25rpx; }
.kp-breakdown-card { display: flex; flex-direction: column; gap: 12rpx; margin: 20rpx 0 8rpx; padding: 22rpx; border-radius: 22rpx; background: rgba(255,255,255,.86); border: 1rpx solid rgba(83,109,153,.1); }
.kp-breakdown-title { font-size: 26rpx; font-weight: 700; color: #2d3c56; }
.kp-row { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; flex-wrap: wrap; padding-top: 8rpx; border-top: 1rpx solid rgba(83,109,153,.08); font-size: 23rpx; }
.kp-name { font-weight: 600; color: #33435d; }
.kp-stat { color: #2b867d; font-weight: 600; }
.kp-stat.weak { color: #c4673f; }
.report-footer { flex-wrap: wrap; }
.footer-text { flex: 1; min-width: 240rpx; }
.footer-actions { display: flex; flex-wrap: wrap; gap: 12rpx; width: 100%; margin-top: 8rpx; }
.footer-retry-btn, .footer-return-btn { margin: 0; min-height: 36px; padding: 6rpx 20rpx; border-radius: 14rpx; font-size: 23rpx; font-weight: 600; }
.footer-retry-btn { background: #4f68c8; color: #ffffff; }
.footer-return-btn { background: #eaf0fd; color: #354f9c; }
.footer-retry-btn::after, .footer-return-btn::after { border: 0; }
</style>
