<template>
    <view class="item-practice">
        <view class="practice-head">
            <text class="practice-kicker">单知识点练习</text>
            <view class="head-badges">
                <text v-if="masteryLabel" class="practice-badge" :class="`badge--${resultState}`">{{ masteryLabel }}</text>
                <text v-if="scoreSuffix" class="score-meta">{{ scoreSuffix }}</text>
            </view>
        </view>

        <view v-if="loading" class="practice-status">正在加载后端练习题…</view>

        <view v-else-if="!question" class="practice-idle">
            <text v-if="error" class="practice-error">{{ error }}</text>
            <button class="practice-btn" :disabled="loading" @click="startPractice">
                {{ error ? '重试获取题目' : '做一道本项自练题' }}
            </button>
        </view>

        <template v-else>
            <view class="question-meta">
                <text class="type-pill">{{ typeLabel }}</text>
                <text v-if="question.questionScore" class="score-meta">满分 {{ question.questionScore }} 分</text>
                <text v-if="usedHint" class="hint-used-pill">本题已使用提示</text>
            </view>
            <text class="question-stem">{{ question.stem || '暂无题干' }}</text>

            <!-- 未提交：呈现作答区与主动触发的「卡住了，问星图」 -->
            <template v-if="!submittedAnswer">
                <view v-if="parsedOptions.length" class="option-list">
                    <button v-for="opt in parsedOptions" :key="opt.key" class="option-row"
                        :class="{ selected: isOptionSelected(opt.key) }" :disabled="submitting"
                        @click="selectOption(opt.key)">
                        <text class="option-key">{{ opt.key }}</text>
                        <text class="option-text">{{ opt.text }}</text>
                    </button>
                </view>
                <textarea v-else class="answer-input" v-model="draftAnswer" :disabled="submitting"
                    placeholder="请写下你的答案与主要思路…" auto-height :maxlength="2000" />

                <!-- F8a：仅用户主动点开时展示逐步提示区 -->
                <view v-if="hintOpen" class="hint-panel">
                    <text class="box-label">卡住了，问星图（绑定当前题目与你的步骤）</text>
                    <textarea class="hint-input" v-model="stuckStep" :disabled="hintLoading"
                        placeholder="写下你做到哪一步、卡在哪里（例如：我算出了借方金额，但不确定贷方科目）…" auto-height :maxlength="600" />
                    <text v-if="hintError" class="practice-error">{{ hintError }}</text>
                    <view class="practice-actions">
                        <button class="hint-submit-btn" :disabled="hintLoading || !stuckStep.trim()" @click="requestStepHint">
                            {{ hintLoading ? '星图思考中…' : hintError ? '重试获取提示' : '发送步骤求提示' }}
                        </button>
                        <button class="practice-btn" :disabled="hintLoading" @click="hintOpen = false">收起</button>
                    </view>
                    <view v-if="hintReply" class="hint-reply">
                        <text class="box-label">星图下一步提示</text>
                        <text class="box-value">{{ hintReply }}</text>
                    </view>
                </view>

                <text v-if="submitError" class="practice-error">{{ submitError }}</text>
                <view class="practice-actions">
                    <button class="practice-submit" :disabled="submitting || !hasAnswer" @click="submit">
                        {{ submitting ? '正在提交判分…' : submitError ? '重试提交' : '提交作答' }}
                    </button>
                    <button v-if="!hintOpen" class="practice-btn" :disabled="submitting" @click="hintOpen = true">
                        卡住了，问星图
                    </button>
                </view>
            </template>

            <!-- 已提交：立即显示 F7 完整解析 + F8b「再来一题」 -->
            <view v-else class="result-panel">
                <view class="result-compare">
                    <view class="answer-box" :class="{ wrong: resultState === 'wrong' }">
                        <text class="box-label">你的作答</text>
                        <text class="box-value">{{ submittedAnswer.userAnswer || '未作答' }}</text>
                    </view>
                    <view class="answer-box standard">
                        <text class="box-label">{{ isOpenQuestion ? '参考答案' : '正确答案' }}</text>
                        <text class="box-value">{{ question.answer || '暂无参考答案' }}</text>
                    </view>
                </view>

                <view v-if="submittedAnswer.judgeComment || resultState === 'wrong'" class="detail-box judge-box"
                    :class="`judge-box--${resultState || 'graded'}`">
                    <text class="box-label">{{ isOpenQuestion ? '评分依据与反馈' : resultState === 'correct' ? '判分说明' : '错因与判分说明' }}</text>
                    <text class="box-value">{{ submittedAnswer.judgeComment || '与正确答案不一致，请结合下方解析核对关键条件与步骤。' }}</text>
                </view>

                <view class="detail-box">
                    <text class="box-label">题目解析</text>
                    <text class="box-value">{{ question.analysis || '暂无解析' }}</text>
                </view>

                <text v-if="variantNotice" class="practice-status">{{ variantNotice }}</text>
                <view class="practice-actions">
                    <button class="practice-btn" :disabled="loadingVariant" @click="nextVariant">
                        {{ loadingVariant ? '正在获取新题…' : '再来一题' }}
                    </button>
                </view>
            </view>
        </template>

        <!-- F8b：本项练习历史（刷新后可回看，保留上一题、解析与是否用过提示） -->
        <view v-if="history.length" class="history-section">
            <view class="history-head" @click="historyExpanded = !historyExpanded">
                <text class="box-label">本项练习记录（{{ history.length }} 题）</text>
                <text class="history-toggle">{{ historyExpanded ? '收起' : '展开查看' }}</text>
            </view>
            <view v-if="historyExpanded" class="history-list">
                <view v-for="(entry, idx) in history" :key="`${entry.sessionId}-${entry.questionItemId}-${idx}`" class="history-card">
                    <view class="practice-head">
                        <text class="history-idx">第 {{ idx + 1 }} 题</text>
                        <view class="head-badges">
                            <text class="practice-badge" :class="`badge--${entry.resultState || 'graded'}`">{{ entry.masteryLabel || '已练' }}</text>
                            <text v-if="entry.usedHint" class="hint-used-pill">用过提示</text>
                        </view>
                    </view>
                    <text class="history-stem">{{ entry.stem }}</text>
                    <text class="history-line">你的作答：{{ entry.userAnswer || '未作答' }} ｜ 参考答案：{{ entry.correctAnswer || '暂无' }}</text>
                    <text v-if="entry.analysis" class="history-line">解析：{{ entry.analysis }}</text>
                </view>
            </view>
        </view>
    </view>
</template>

<script setup>
import { computed, ref, watch } from 'vue';
import {
    generateStudyDaySetApi,
    createPracticeApi,
    getPracticeApi,
    submitPracticeApi
} from '@/api/library.js';
import { sendChatMessageApi } from '@/api/agent.js';
import { practiceMasteryLabel } from '@/utils/studyDayNav.js';

const props = defineProps({
    profileId: { type: String, default: '' },
    dailyPlanId: { type: String, default: '' },
    itemKey: { type: String, default: '' },
    itemIndex: { type: Number, default: 0 },
    itemTitle: { type: String, default: '' }
});

const loading = ref(false);
const submitting = ref(false);
const loadingVariant = ref(false);
const error = ref('');
const submitError = ref('');
const variantNotice = ref('');
const setId = ref('');
const sessionId = ref('');
const question = ref(null);
const sessionQuestions = ref([]);
const submittedAnswer = ref(null);
const draftAnswer = ref('');
const selectedOptions = ref([]);

// F8a 状态
const hintOpen = ref(false);
const stuckStep = ref('');
const hintLoading = ref(false);
const hintError = ref('');
const hintReply = ref('');
const usedHint = ref(false);

// F8b 历史状态
const history = ref([]);
const historyExpanded = ref(false);

let generation = 0;

const storageKey = () => {
    const userId = uni.getStorageSync('userId') || 'current';
    return `studyItemPractice:v2:${userId}:${props.dailyPlanId}:${props.itemKey}`;
};

const legacyStorageKey = () => {
    const userId = uni.getStorageSync('userId') || 'current';
    return `studyItemPractice:v1:${userId}:${props.dailyPlanId}:${props.itemKey}`;
};

const persistState = () => {
    if (!props.dailyPlanId || !props.itemKey) return;
    uni.setStorageSync(storageKey(), {
        current: sessionId.value ? {
            setId: setId.value,
            sessionId: sessionId.value,
            questionItemId: question.value?.questionItemId || '',
            usedHint: usedHint.value
        } : null,
        history: history.value.slice(0, 15)
    });
};

const resetCurrentQuestion = () => {
    submitError.value = '';
    variantNotice.value = '';
    draftAnswer.value = '';
    selectedOptions.value = [];
    hintOpen.value = false;
    stuckStep.value = '';
    hintLoading.value = false;
    hintError.value = '';
    hintReply.value = '';
    usedHint.value = false;
};

const resetAll = () => {
    loading.value = false;
    submitting.value = false;
    loadingVariant.value = false;
    error.value = '';
    setId.value = '';
    sessionId.value = '';
    question.value = null;
    sessionQuestions.value = [];
    submittedAnswer.value = null;
    history.value = [];
    historyExpanded.value = false;
    resetCurrentQuestion();
};

const isMultiple = computed(() => {
    const t = String(question.value?.questionType || '').toLowerCase();
    return t.includes('multiple') || t.includes('multi');
});

const isOpenQuestion = computed(() => {
    const t = String(question.value?.questionType || '').toLowerCase();
    return !parsedOptions.value.length || ['short_answer', 'essay', 'open', 'subjective', 'calculation', 'case'].includes(t);
});

const typeLabel = computed(() => {
    const map = {
        single_choice: '单选题',
        multiple_choice: '多选题',
        true_false: '判断题',
        fill_blank: '填空题',
        short_answer: '简答题',
        calculation: '计算/分录题',
        open: '开放题'
    };
    const key = String(question.value?.questionType || '').toLowerCase();
    return map[key] || (parsedOptions.value.length ? '选择题' : '作答题');
});

const parsedOptions = computed(() => {
    const raw = question.value?.options;
    if (!raw) return [];
    let list = raw;
    if (typeof raw === 'string') {
        try { list = JSON.parse(raw); } catch { list = []; }
    }
    if (!Array.isArray(list)) return [];
    return list.map((item, idx) => {
        if (typeof item === 'string') {
            const m = /^([A-H])[\.\、\s]+(.*)$/.exec(item.trim());
            return m ? { key: m[1], text: m[2] } : { key: String.fromCharCode(65 + idx), text: item };
        }
        return {
            key: String(item.key || item.label || item.optionKey || String.fromCharCode(65 + idx)),
            text: String(item.text || item.content || item.value || '')
        };
    }).filter(opt => opt.text);
});

const isOptionSelected = key => selectedOptions.value.includes(key);
const selectOption = key => {
    if (submitting.value || submittedAnswer.value) return;
    if (isMultiple.value) {
        selectedOptions.value = isOptionSelected(key)
            ? selectedOptions.value.filter(k => k !== key)
            : [...selectedOptions.value, key].sort();
    } else {
        selectedOptions.value = [key];
    }
};

const currentSerializedAnswer = computed(() => (
    parsedOptions.value.length ? selectedOptions.value.join(',') : String(draftAnswer.value || '').trim()
));
const hasAnswer = computed(() => Boolean(currentSerializedAnswer.value));

const resultState = computed(() => {
    if (!submittedAnswer.value) return '';
    const fullScore = Number(question.value?.questionScore || 0);
    const score = Number(submittedAnswer.value.score ?? -1);
    if (submittedAnswer.value.isCorrect === true || (fullScore > 0 && score >= fullScore)) return 'correct';
    if (submittedAnswer.value.isCorrect === false || (fullScore > 0 && score >= 0 && score < fullScore)) return 'wrong';
    return 'graded';
});

const masteryLabel = computed(() => practiceMasteryLabel({
    resultState: resultState.value,
    usedHint: usedHint.value
}));

const scoreSuffix = computed(() => {
    if (!submittedAnswer.value) return '';
    const score = submittedAnswer.value.score;
    const full = question.value?.questionScore;
    return score !== undefined && score !== null && full ? `${score}/${full} 分` : '';
});

const pickQuestionFromSession = (data, preferredId = '') => {
    const qs = Array.isArray(data?.questions) ? data.questions : [];
    sessionQuestions.value = qs;
    if (!qs.length) return null;
    if (preferredId) {
        const hit = qs.find(q => String(q.questionItemId) === String(preferredId));
        if (hit) return hit;
    }
    return qs[Math.abs(Number(props.itemIndex) || 0) % qs.length];
};

const hydrateSession = async (savedCurrent) => {
    if (!savedCurrent?.sessionId) return;
    const version = ++generation;
    loading.value = true;
    error.value = '';
    try {
        const res = await getPracticeApi(savedCurrent.sessionId);
        if (version !== generation) return;
        const data = res?.data || {};
        const picked = pickQuestionFromSession(data, savedCurrent.questionItemId || '');
        if (!picked) {
            error.value = '当前练习会话暂无可用题目。';
            return;
        }
        setId.value = savedCurrent.setId || data.setId || '';
        sessionId.value = savedCurrent.sessionId;
        question.value = picked;
        usedHint.value = Boolean(savedCurrent.usedHint);
        const answers = Array.isArray(data.answers) ? data.answers : [];
        const matched = answers.find(a => String(a.questionItemId) === String(picked.questionItemId)) || null;
        submittedAnswer.value = data.status === 'submitted' ? (matched || { userAnswer: currentSerializedAnswer.value }) : null;
    } catch (e) {
        if (version === generation) error.value = e?.message || '练习记录加载失败，请重试。';
    } finally {
        if (version === generation) loading.value = false;
    }
};

const startPractice = async () => {
    if (loading.value || !props.profileId || !props.dailyPlanId) return;
    const version = ++generation;
    loading.value = true;
    error.value = '';
    resetCurrentQuestion();
    try {
        const setRes = await generateStudyDaySetApi({
            profileId: props.profileId,
            dailyPlanId: props.dailyPlanId,
            days: 1,
            shortPractice: true
        });
        if (version !== generation) return;
        const sidSet = setRes?.data?.setId;
        if (!sidSet) {
            error.value = '当前学习项暂无可用练习题。';
            return;
        }
        const pracRes = await createPracticeApi({
            setId: sidSet,
            title: props.itemTitle ? `${props.itemTitle} · 单题练习` : '学习项单题练习'
        });
        if (version !== generation) return;
        const sid = pracRes?.data?.sessionId;
        if (!sid) {
            error.value = '练习会话创建失败，请重试。';
            return;
        }
        const detailRes = await getPracticeApi(sid);
        if (version !== generation) return;
        const data = detailRes?.data || {};
        const picked = pickQuestionFromSession(data);
        if (!picked) {
            error.value = '该题集暂无可作答题目。';
            return;
        }
        setId.value = sidSet;
        sessionId.value = sid;
        question.value = picked;
        submittedAnswer.value = null;
        persistState();
    } catch (e) {
        if (version === generation) error.value = e?.message || '获取练习题失败，请重试。';
    } finally {
        if (version === generation) loading.value = false;
    }
};

// F8a：仅在用户主动提交卡住的步骤时请求下一步提示，不直接给答案。
const requestStepHint = async () => {
    const stepText = stuckStep.value.trim();
    if (hintLoading.value || !stepText || !question.value || submittedAnswer.value) return;
    const version = generation;
    const targetQId = question.value.questionItemId;
    hintLoading.value = true;
    hintError.value = '';
    try {
        const prompt = [
            `我正在做日计划(${props.dailyPlanId})学习项「${props.itemTitle || props.itemKey}」的练习题，请只针对我卡住的步骤给一步引导提示，不要直接透露最终答案。`,
            `题目：${question.value.stem || ''}`,
            `我做到这一步卡住了：${stepText}`
        ].join('\n');
        const res = await sendChatMessageApi({
            content: prompt,
            mode: 'learning_qa',
            startOperation: false
        });
        if (version !== generation || question.value?.questionItemId !== targetQId || submittedAnswer.value) return;
        const replyText = res?.data?.assistantMessage?.content || res?.data?.content || '';
        if (!replyText) {
            hintError.value = '未收到提示内容，请重试。';
            return;
        }
        hintReply.value = replyText;
        usedHint.value = true;
        persistState();
    } catch (e) {
        if (version === generation && question.value?.questionItemId === targetQId) {
            hintError.value = e?.message || '获取提示失败，你的步骤已保留，请重试。';
        }
    } finally {
        if (version === generation) hintLoading.value = false;
    }
};

const submit = async () => {
    if (submitting.value || submittedAnswer.value || !sessionId.value || !question.value?.questionItemId || !hasAnswer.value) {
        return;
    }
    const version = generation;
    submitting.value = true;
    submitError.value = '';
    try {
        await submitPracticeApi(sessionId.value, {
            [question.value.questionItemId]: currentSerializedAnswer.value
        });
        if (version !== generation) return;
        const res = await getPracticeApi(sessionId.value);
        if (version !== generation) return;
        const data = res?.data || {};
        const picked = pickQuestionFromSession(data, question.value.questionItemId) || question.value;
        question.value = picked;
        const answers = Array.isArray(data.answers) ? data.answers : [];
        submittedAnswer.value = answers.find(a => String(a.questionItemId) === String(picked.questionItemId))
            || { userAnswer: currentSerializedAnswer.value };
        hintOpen.value = false;
        persistState();
    } catch (e) {
        if (version === generation) {
            submitError.value = e?.message || '提交失败，原答案已保留，请重试。';
        }
    } finally {
        if (version === generation) submitting.value = false;
    }
};

// F8b：再来一题，保留上一题到 history，挑选同知识点未练过的后端变式，无新题则显示暂缺。
const nextVariant = async () => {
    if (loadingVariant.value || !submittedAnswer.value || !question.value) return;
    const version = ++generation;
    loadingVariant.value = true;
    variantNotice.value = '';
    try {
        const seenIds = new Set([
            String(question.value.questionItemId),
            ...history.value.map(item => String(item.questionItemId))
        ]);
        let candidateSetId = setId.value;
        let candidateQuestion = sessionQuestions.value.find(q => !seenIds.has(String(q.questionItemId))) || null;

        if (!candidateQuestion && props.profileId && props.dailyPlanId) {
            const setRes = await generateStudyDaySetApi({
                profileId: props.profileId,
                dailyPlanId: props.dailyPlanId,
                days: 1,
                shortPractice: true
            });
            if (version !== generation) return;
            const freshSetId = setRes?.data?.setId;
            if (freshSetId && freshSetId !== candidateSetId) {
                candidateSetId = freshSetId;
            }
        }

        if (!candidateSetId) {
            variantNotice.value = '当前知识点暂无更多可用新题（暂缺）。';
            return;
        }
        const pracRes = await createPracticeApi({
            setId: candidateSetId,
            title: props.itemTitle ? `${props.itemTitle} · 变式练习` : '学习项变式练习'
        });
        if (version !== generation) return;
        const newSid = pracRes?.data?.sessionId;
        if (!newSid) {
            variantNotice.value = '暂时无法创建新题会话，请重试。';
            return;
        }
        const detailRes = await getPracticeApi(newSid);
        if (version !== generation) return;
        const data = detailRes?.data || {};
        const qs = Array.isArray(data.questions) ? data.questions : [];
        const picked = candidateQuestion
            ? (qs.find(q => String(q.questionItemId) === String(candidateQuestion.questionItemId)) || qs.find(q => !seenIds.has(String(q.questionItemId))))
            : qs.find(q => !seenIds.has(String(q.questionItemId)));
        if (!picked) {
            variantNotice.value = '当前知识点暂无更多可用新题（暂缺）。';
            return;
        }

        // 将当前已完成的题目归档到本项练习历史，保留题干、作答、解析和是否用过提示。
        history.value = [{
            sessionId: sessionId.value,
            questionItemId: question.value.questionItemId,
            stem: question.value.stem || '',
            userAnswer: submittedAnswer.value.userAnswer || '',
            correctAnswer: question.value.answer || '',
            analysis: question.value.analysis || '',
            usedHint: usedHint.value,
            resultState: resultState.value,
            masteryLabel: masteryLabel.value || '已练'
        }, ...history.value];

        setId.value = candidateSetId;
        sessionId.value = newSid;
        sessionQuestions.value = qs;
        question.value = picked;
        submittedAnswer.value = null;
        resetCurrentQuestion();
        persistState();
    } catch (e) {
        if (version === generation) variantNotice.value = e?.message || '获取新题失败，请稍后重试。';
    } finally {
        if (version === generation) loadingVariant.value = false;
    }
};

watch(() => [props.dailyPlanId, props.itemKey], () => {
    generation += 1;
    resetAll();
    if (!props.dailyPlanId || !props.itemKey) return;
    const saved = uni.getStorageSync(storageKey());
    if (saved && typeof saved === 'object') {
        history.value = Array.isArray(saved.history) ? saved.history : [];
        if (saved.current?.sessionId) {
            void hydrateSession(saved.current);
        }
        return;
    }
    const legacy = uni.getStorageSync(legacyStorageKey());
    if (legacy && legacy.sessionId) {
        void hydrateSession({ sessionId: legacy.sessionId, questionItemId: legacy.questionItemId || '' });
    }
}, { immediate: true });
</script>

<style scoped>
.item-practice { display: flex; flex-direction: column; gap: 12rpx; margin-top: 8rpx; padding: 18rpx; border-radius: 16rpx; background: #ffffff; border: 1px solid #dce6f5; }
.practice-head { display: flex; align-items: center; justify-content: space-between; gap: 10rpx; flex-wrap: wrap; }
.head-badges { display: flex; align-items: center; gap: 8rpx; flex-wrap: wrap; }
.practice-kicker { font-size: 22rpx; font-weight: 700; color: #354f9c; }
.practice-badge { padding: 3rpx 14rpx; border-radius: 999rpx; font-size: 20rpx; font-weight: 600; }
.badge--correct { background: rgba(47, 143, 136, .15); color: #247b74; }
.badge--wrong { background: rgba(196, 103, 63, .15); color: #b5532c; }
.badge--graded { background: #e8eefc; color: #354f9c; }
.hint-used-pill { padding: 2rpx 12rpx; border-radius: 999rpx; background: #fff3df; color: #9c6318; font-size: 20rpx; font-weight: 600; }
.practice-status { font-size: 24rpx; color: #6c7f99; }
.practice-idle { display: flex; flex-direction: column; gap: 10rpx; }
.practice-error { font-size: 23rpx; color: #af5261; line-height: 1.5; }
.question-meta { display: flex; align-items: center; gap: 12rpx; flex-wrap: wrap; }
.type-pill { padding: 2rpx 12rpx; border-radius: 999rpx; background: #eef3fc; color: #354f9c; font-size: 20rpx; font-weight: 600; }
.score-meta { font-size: 21rpx; color: #71839c; }
.question-stem { font-size: 26rpx; font-weight: 600; color: #22304a; line-height: 1.6; white-space: pre-wrap; }
.option-list { display: flex; flex-direction: column; gap: 10rpx; }
.option-row { display: flex; align-items: flex-start; gap: 12rpx; width: 100%; margin: 0; padding: 14rpx 16rpx; border-radius: 14rpx; background: #f4f7fc; color: #25364a; text-align: left; font-size: 25rpx; line-height: 1.5; white-space: normal; }
.option-row::after { border: 0; }
.option-row.selected { background: #e5edff; color: #2f4aa8; border: 1px solid #758fe0; }
.option-key { font-weight: 700; flex-shrink: 0; }
.option-text { flex: 1; min-width: 0; }
.answer-input, .hint-input { width: 100%; min-height: 110rpx; padding: 14rpx 16rpx; box-sizing: border-box; border-radius: 14rpx; background: #f7f9fd; border: 1px solid #d9e3f4; font-size: 25rpx; line-height: 1.6; color: #25364a; }
.hint-panel { display: flex; flex-direction: column; gap: 10rpx; padding: 14rpx 16rpx; border-radius: 14rpx; background: #fffaf2; border: 1px solid #eed9b7; }
.hint-reply { display: flex; flex-direction: column; gap: 4rpx; padding: 12rpx 14rpx; border-radius: 12rpx; background: #ffffff; border: 1px solid #f0e1c6; }
.practice-actions { display: flex; flex-wrap: wrap; gap: 12rpx; }
.practice-btn, .practice-submit, .hint-submit-btn { margin: 0; width: fit-content; min-height: 40px; padding: 8rpx 22rpx; border-radius: 14rpx; font-size: 24rpx; font-weight: 600; }
.practice-btn { background: #eef3fc; color: #354f9c; }
.practice-submit { background: #4f68c8; color: #ffffff; }
.hint-submit-btn { background: #c5822a; color: #ffffff; }
.practice-btn::after, .practice-submit::after, .hint-submit-btn::after { border: 0; }
.practice-submit[disabled], .practice-btn[disabled], .hint-submit-btn[disabled] { opacity: .55; }
.result-panel { display: flex; flex-direction: column; gap: 12rpx; }
.result-compare { display: grid; grid-template-columns: 1fr; gap: 10rpx; }
@media (min-width: 640px) { .result-compare { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
.answer-box, .detail-box { display: flex; flex-direction: column; gap: 4rpx; padding: 14rpx 16rpx; border-radius: 14rpx; background: #f5f8ff; }
.answer-box.wrong { background: #fff3f0; border: 1px solid #f0c9bf; }
.answer-box.standard { background: #f1faf7; border: 1px solid #c5e6dd; }
.judge-box { background: #f5f8ff; border: 1px solid #d7e3f7; }
.judge-box--correct { background: #f0faf6; border: 1px solid #bfe4d8; }
.judge-box--correct .box-label { color: #247b74; }
.judge-box--wrong { background: #fff8ee; border: 1px solid #f0d7b5; }
.judge-box--wrong .box-label { color: #a86416; }
.box-label { font-size: 21rpx; font-weight: 600; color: #6c7f99; }
.box-value { font-size: 25rpx; color: #25364a; line-height: 1.6; white-space: pre-wrap; overflow-wrap: anywhere; }
.history-section { border-top: 1px dashed #d6e0f0; padding-top: 12rpx; display: flex; flex-direction: column; gap: 10rpx; }
.history-head { display: flex; align-items: center; justify-content: space-between; cursor: pointer; }
.history-toggle { font-size: 22rpx; color: #354f9c; font-weight: 600; }
.history-list { display: flex; flex-direction: column; gap: 10rpx; }
.history-card { display: flex; flex-direction: column; gap: 6rpx; padding: 14rpx 16rpx; border-radius: 14rpx; background: #f7f9fd; border: 1px solid #e2eaf7; }
.history-idx { font-size: 22rpx; font-weight: 700; color: #4e6385; }
.history-stem { font-size: 24rpx; font-weight: 600; color: #25364a; }
.history-line { font-size: 23rpx; color: #5b708b; line-height: 1.5; white-space: pre-wrap; }
</style>
