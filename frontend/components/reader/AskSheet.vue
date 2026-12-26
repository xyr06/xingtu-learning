<template>
	<XtSheet :model-value="modelValue" title="问星图" expandable @update:model-value="$emit('update:modelValue', $event)">
		<template #head-actions>
			<text class="t-caption ask-expand-link" role="button" @click="expandToFullChat">展开完整对话 ›</text>
		</template>

		<view class="ask-body">
			<view v-if="quote" class="ask-quote">
				<text class="t-caption">已引用当前段落</text>
				<text class="t-book-md ask-quote__text">{{ quote }}</text>
			</view>

			<view class="ask-input-group">
				<text class="t-meta">你的问题（确认后再发送）</text>
				<textarea
					v-model="questionText"
					class="ask-textarea"
					auto-height
					maxlength="500"
					placeholder="例如：这里为什么是负的？请结合本页案例解释。"
				/>
			</view>

			<view class="ask-send-row">
				<XtButton variant="primary" block :loading="sending" loading-text="星图思考中…" label="发送提问" @click="handleSend" />
			</view>

			<view v-if="errorText" class="ask-error">
				<text class="t-caption ask-error__text">{{ errorText }}</text>
				<XtButton variant="secondary" label="重试" @click="handleSend" />
			</view>

			<view v-if="answerText" class="ask-reply">
				<view class="ask-reply__head">
					<text class="t-action">星图解答</text>
					<text v-if="sourceRef" class="t-caption">{{ sourceRef }}</text>
				</view>
				<MathText :text="answerText" />
				<view class="ask-reply__foot">
					<XtButton variant="secondary" :loading="savingNote" loading-text="保存中…" label="加入学习笔记" @click="saveToNote" />
					<XtButton variant="text" label="展开完整对话 ›" @click="expandToFullChat" />
				</view>
			</view>
		</view>
	</XtSheet>
</template>

<script setup>
import { ref, watch } from 'vue';
import XtSheet from '@/components/xt/XtSheet.vue';
import XtButton from '@/components/xt/XtButton.vue';
import MathText from './MathText.vue';
import { askInContext, saveExcerpt } from '@/api/v2/index.js';

import { openChat } from '@/utils/nav.js';

const props = defineProps({
	modelValue: { type: Boolean, default: false },
	projectId: { type: String, default: '' },
	unitId: { type: String, default: '' },
	blockId: { type: String, default: '' },
	selectedCell: { type: String, default: '' },
	quote: { type: String, default: '' },
	defaultQuestion: { type: String, default: '' }
});

const emit = defineEmits(['update:modelValue', 'saved-note']);

const questionText = ref('');
const sending = ref(false);
const savingNote = ref(false);
const answerText = ref('');
const sourceRef = ref('');
const errorText = ref('');
const activeSessionId = ref('');
let askSeq = 0;

function currentAccountKey() {
	try {
		return `${uni.getStorageSync('userId') || ''}:${uni.getStorageSync('token') || ''}`;
	} catch (e) {
		return '';
	}
}

watch(() => [props.projectId, props.unitId], () => {
	askSeq += 1;
	activeSessionId.value = '';
	sending.value = false;
	savingNote.value = false;
	answerText.value = '';
	sourceRef.value = '';
	errorText.value = '';
});

watch(() => [props.modelValue, props.defaultQuestion, props.blockId, props.selectedCell, props.unitId], ([open], prev) => {
	const prevUnit = prev?.[4];
	if (prevUnit !== undefined && prevUnit !== props.unitId) {
		askSeq += 1;
		sending.value = false;
		savingNote.value = false;
	}
	if (open) {
		questionText.value = props.defaultQuestion || '';
		answerText.value = '';
		sourceRef.value = '';
		errorText.value = '';
	}
});

async function handleSend() {
	const q = questionText.value.trim();
	if (!q || sending.value) return;
	const mySeq = ++askSeq;
	const reqAccount = currentAccountKey();
	const reqProject = props.projectId;
	const reqUnit = props.unitId;
	const reqBlock = props.blockId;
	const reqCell = props.selectedCell;
	const isStillValid = () => (
		mySeq === askSeq &&
		reqAccount === currentAccountKey() &&
		reqProject === props.projectId &&
		reqUnit === props.unitId &&
		reqBlock === props.blockId &&
		reqCell === props.selectedCell
	);

	sending.value = true;
	errorText.value = '';
	try {
		const res = await askInContext({
			projectId: reqProject,
			unitId: reqUnit,
			blockId: reqBlock,
			selectedCell: reqCell,
			quote: props.quote,
			question: q,
			sessionId: activeSessionId.value || undefined
		});
		if (!isStillValid()) return;
		if (res.sessionId) activeSessionId.value = res.sessionId;
		answerText.value = res.reply || '';
		sourceRef.value = res.sourceRef || '';
	} catch (e) {
		if (!isStillValid()) return;
		answerText.value = '';
		sourceRef.value = '';
		errorText.value = e?.message || '提问失败，请检查网络或登录状态后重试。';
	} finally {
		if (mySeq === askSeq && reqAccount === currentAccountKey()) {
			sending.value = false;
		}
	}
}

async function saveToNote() {
	if (!answerText.value || savingNote.value) return;
	const mySeq = askSeq;
	const reqAccount = currentAccountKey();
	const reqUnit = props.unitId;
	const reqProject = props.projectId;
	savingNote.value = true;
	try {
		await saveExcerpt({
			unitId: reqUnit,
			recordDate: new Date().toISOString().slice(0, 10),
			title: questionText.value.trim().slice(0, 48) || '单元答疑笔记',
			content: `问题：${questionText.value.trim()}\n\n解答：${answerText.value}`,
			images: [],
			projectId: reqProject || undefined
		});
		if (mySeq !== askSeq || reqAccount !== currentAccountKey() || reqUnit !== props.unitId) return;
		emit('saved-note', { quote: props.quote, question: questionText.value, reply: answerText.value });
		uni.showToast({ title: '已保存到学习笔记', icon: 'none' });
	} catch (e) {
		if (mySeq !== askSeq || reqAccount !== currentAccountKey()) return;
		uni.showToast({ title: e?.message || '保存笔记失败，请重试', icon: 'none' });
	} finally {
		if (reqAccount === currentAccountKey()) {
			savingNote.value = false;
		}
	}
}

function expandToFullChat() {
	emit('update:modelValue', false);
	openChat({
		intent: 'ask_unit',
		projectId: props.projectId,
		unitId: props.unitId,
		blockId: props.blockId,
		selectedCell: props.selectedCell,
		sessionId: activeSessionId.value || undefined,
		question: questionText.value.trim() || props.defaultQuestion || `关于「${props.quote.slice(0, 30)}」，请进一步解释。`
	});
}
</script>

<style lang="scss" scoped>
.ask-expand-link {
	color: var(--brand);
	font-weight: 600;
	cursor: pointer;
}

.ask-body {
	display: flex;
	flex-direction: column;
	gap: 14px;
}

.ask-quote {
	padding: 10px 12px;
	border-left: 3px solid var(--brand);
	background-color: var(--paper-sunk);
	display: flex;
	flex-direction: column;
	gap: 4px;
}

.ask-quote__text {
	font-size: 15px;
	line-height: 23px;
}

.ask-input-group {
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.ask-textarea {
	width: 100%;
	min-height: 76px;
	padding: 10px 12px;
	border-radius: 8px;
	border: 1px solid var(--line);
	background-color: var(--paper-raised);
	color: var(--ink);
	font-size: 15px;
	line-height: 23px;
	box-sizing: border-box;
}

.ask-reply {
	padding-top: 12px;
	border-top: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 10px;
}

.ask-reply__head {
	display: flex;
	align-items: baseline;
	justify-content: space-between;
}

.ask-reply__foot {
	display: flex;
	align-items: center;
	gap: 10px;
	flex-wrap: wrap;
}

.ask-error {
	padding: 10px 12px;
	border-radius: 8px;
	background-color: var(--danger-soft, #fff0ed);
	border-left: 3px solid var(--danger, #b5473d);
	display: flex;
	flex-direction: column;
	gap: 8px;
	align-items: flex-start;
}

.ask-error__text {
	color: var(--danger, #b5473d);
}
</style>
