<template>
	<view class="prac-box">
		<view class="prac-head">
			<text class="t-action">随堂练习</text>
			<text class="t-caption">{{ questionTypeLabel }}</text>
		</view>

		<text class="t-body prac-prompt">{{ activeQuestion.prompt }}</text>

		<!-- 单选 / 判断 -->
		<view v-if="activeQuestion.questionType === 'single' || activeQuestion.questionType === 'judge'" class="prac-options">
			<view
				v-for="opt in (activeQuestion.options || [])"
				:key="opt.key"
				class="prac-opt"
				:class="{ 'prac-opt--selected': answer === opt.key }"
				role="button"
				@click="!result && (answer = opt.key)"
			>
				<text class="t-num prac-opt__key">{{ opt.key }}</text>
				<text class="t-row prac-opt__text">{{ opt.text }}</text>
			</view>
		</view>

		<!-- 数值计算（带单位） -->
		<view v-else-if="activeQuestion.questionType === 'numeric'" class="prac-num-row">
			<input
				v-model="answer"
				class="prac-input t-num"
				:disabled="Boolean(result)"
				placeholder="请输入数值结果（支持 − 负号）"
			/>
			<text v-if="activeQuestion.unit" class="t-meta">{{ activeQuestion.unit }}</text>
		</view>

		<!-- 简答 / 推导 / 代码 -->
		<view v-else class="prac-text-wrap">
			<textarea
				v-model="answer"
				class="prac-textarea"
				:class="{ 't-mono': activeQuestion.questionType === 'code' }"
				:disabled="Boolean(result)"
				auto-height
				placeholder="请写出你的解答思路或结论…"
			/>
		</view>

		<!-- 分级提示 -->
		<view v-if="shownHints.length" class="prac-hints">
			<text v-for="(h, hi) in shownHints" :key="hi" class="t-caption prac-hint-item">{{ h }}</text>
		</view>

		<!-- 操作栏（提交前绝不显示答案） -->
		<view v-if="!result" class="prac-actions">
			<XtButton variant="primary" :loading="submitting" loading-text="批改中…" label="提交答案" @click="handleSubmit" />
			<XtButton variant="text" :label="hintBtnLabel" @click="handleHint" />
			<XtButton variant="text" label="问星图" @click="emitAsk" />
		</view>

		<!-- 提交后即刻展示正误（符号+文字双重编码）、解析与再来一题 -->
		<view v-else class="prac-result" :class="result.correct ? 'prac-result--ok' : 'prac-result--wrong'">
			<view class="prac-result__head">
				<text class="t-action">{{ result.correct ? '✓ 回答正确' : '✗ 回答有偏差' }}</text>
				<text class="t-caption">{{ result.masteryTag }}</text>
			</view>
			<text class="t-meta">参考答案：{{ result.expectedAnswer }}</text>
			<text class="t-body prac-result__exp">{{ result.explanation }}</text>
			<view class="prac-result__actions">
				<XtButton variant="secondary" :loading="swapping" loading-text="换题中…" label="再来一题" @click="handleNextVariant" />
				<XtButton variant="text" label="继续追问星图" @click="emitAsk" />
			</view>
		</view>

		<text v-if="errText" class="t-caption prac-err">{{ errText }}</text>
	</view>
</template>

<script setup>
import { computed, ref, watch } from 'vue';
import XtButton from '@/components/xt/XtButton.vue';
import { createPractice, submitAnswer, getHint } from '@/api/v2/index.js';
import { createViewGuard } from '@/utils/viewGuard.js';

const props = defineProps({
	question: { type: Object, required: true },
	projectId: { type: String, default: '' },
	dayId: { type: String, default: '' },
	unitId: { type: String, default: '' }
});

const emit = defineEmits(['ask']);

const activeQuestion = ref({ ...props.question });
const answer = ref('');
const submitting = ref(false);
const swapping = ref(false);
const result = ref(null);
const shownHints = ref([]);
const errText = ref('');
const historyIds = ref([props.question.practiceId]);
const guard = createViewGuard();

watch(() => props.question, (q) => {
	guard.reset();
	activeQuestion.value = { ...q };
	answer.value = '';
	result.value = null;
	shownHints.value = [];
	errText.value = '';
	historyIds.value = [q.practiceId];
});

const questionTypeLabel = computed(() => ({
	numeric: '数值计算',
	single: '单选题',
	judge: '判断题',
	short_text: '简答与解读',
	code: '编程题'
}[activeQuestion.value.questionType] || '随堂检测'));

const hintBtnLabel = computed(() => (shownHints.value.length ? `再看提示 (${shownHints.value.length})` : '卡住了'));

async function handleHint() {
	errText.value = '';
	const nextLevel = shownHints.value.length + 1;
	try {
		const res = await getHint({ practiceId: activeQuestion.value.practiceId, question: activeQuestion.value, level: nextLevel });
		if (res?.text && !shownHints.value.includes(res.text)) {
			shownHints.value.push(res.text);
		}
	} catch (e) {
		errText.value = e?.message || '获取提示失败，请重试。';
	}
}

async function handleSubmit() {
	if (submitting.value) return;
	if (!String(answer.value || '').trim()) {
		errText.value = '请先输入或选择你的答案后再提交。';
		return;
	}
	errText.value = '';
	submitting.value = true;
	const token = guard.begin({ projectId: props.projectId, dayId: props.dayId, unitId: props.unitId, revision: activeQuestion.value.practiceId });
	try {
		const res = await submitAnswer({
			practiceId: activeQuestion.value.practiceId,
			question: activeQuestion.value,
			answer: answer.value,
			usedHints: shownHints.value.length
		});
		if (!token.isValid()) return;
		result.value = res;
	} catch (e) {
		if (!token.isValid()) return;
		errText.value = e?.message || '提交失败，已保留你的作答，请重试。';
	} finally {
		submitting.value = false;
	}
}

async function handleNextVariant() {
	if (swapping.value) return;
	swapping.value = true;
	errText.value = '';
	const token = guard.begin({ projectId: props.projectId, dayId: props.dayId, unitId: props.unitId, revision: 'swap' });
	try {
		const nextQ = await createPractice({
			projectId: props.projectId,
			dayId: props.dayId,
			unitId: props.unitId,
			nodeIds: [activeQuestion.value.nodeId],
			intent: result.value?.correct ? 'similar' : 'target_error',
			previousId: activeQuestion.value.practiceId,
			exclude: historyIds.value
		});
		if (!token.isValid()) return;
		activeQuestion.value = nextQ;
		historyIds.value.push(nextQ.practiceId);
		answer.value = '';
		result.value = null;
		shownHints.value = [];
	} catch (e) {
		if (!token.isValid()) return;
		errText.value = e?.message || '新题加载失败，已保留当前题目与解析。';
	} finally {
		swapping.value = false;
	}
}

function emitAsk() {
	emit('ask', {
		quote: activeQuestion.value.prompt,
		defaultQuestion: result.value ? '这道题的解题关键是什么？我哪里理解有偏差？' : '这道随堂练习应该从哪个思路切入？'
	});
}
</script>

<style lang="scss" scoped>
.prac-box {
	padding: 16px;
	border-radius: 10px;
	background-color: var(--paper-sunk);
	border: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 12px;
}

.prac-head {
	display: flex;
	align-items: baseline;
	justify-content: space-between;
}

.prac-options {
	display: flex;
	flex-direction: column;
	gap: 8px;
}

.prac-opt {
	padding: 10px 12px;
	border-radius: 8px;
	background-color: var(--paper-raised);
	border: 1px solid var(--line);
	display: flex;
	align-items: flex-start;
	gap: 10px;
	cursor: pointer;
}

.prac-opt--selected {
	background-color: var(--brand-soft);
	border-color: var(--brand);
}

.prac-opt__key {
	width: 22px;
	font-weight: 600;
	color: var(--brand);
	flex-shrink: 0;
}

.prac-opt__text {
	flex: 1;
	font-size: 15px;
}

.prac-num-row {
	display: flex;
	align-items: center;
	gap: 10px;
}

.prac-input,
.prac-textarea {
	flex: 1;
	width: 100%;
	min-height: 44px;
	padding: 10px 12px;
	border-radius: 8px;
	border: 1px solid var(--line);
	background-color: var(--paper-raised);
	color: var(--ink);
	font-size: 16px;
	box-sizing: border-box;
}

.prac-textarea {
	min-height: 82px;
	line-height: 24px;
}

.prac-hints {
	padding: 10px 12px;
	border-left: 3px solid var(--warn);
	background-color: var(--warn-soft);
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.prac-actions {
	display: flex;
	align-items: center;
	gap: 8px;
	flex-wrap: wrap;
}

.prac-result {
	padding: 12px 14px;
	border-radius: 8px;
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.prac-result--ok {
	background-color: var(--brand-soft);
	border-left: 3px solid var(--brand);
}

.prac-result--wrong {
	background-color: var(--danger-soft);
	border-left: 3px solid var(--danger);
}

.prac-result__head {
	display: flex;
	align-items: baseline;
	justify-content: space-between;
}

.prac-result__actions {
	margin-top: 6px;
	display: flex;
	align-items: center;
	gap: 10px;
	flex-wrap: wrap;
}

.prac-err {
	color: var(--danger);
}
</style>
