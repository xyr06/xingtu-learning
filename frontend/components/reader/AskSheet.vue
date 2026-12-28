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
					:adjust-position="true"
					:cursor-spacing="28"
					maxlength="500"
					placeholder="例如：这里为什么是负的？请结合本页案例解释。"
				/>
			</view>

			<view class="ask-send-row">
				<XtButton variant="primary" block :loading="sending" loading-text="星图思考中…" label="发送提问" @click="handleSend" />
			</view>

			<view v-if="errorText" class="ask-error">
				<text class="t-caption ask-error__text">{{ errorText }}</text>
				<view class="ask-error__actions">
					<XtButton
						v-if="conflictKind === 'VERSION_CONFLICT'"
						variant="secondary"
						:loading="recovering"
						loading-text="核对中…"
						label="核对状态并重问"
						@click="verifyAndRetryVersionConflict"
					/>
					<XtButton
						v-else-if="conflictKind === 'TEACHING_REJECTED'"
						variant="secondary"
						:loading="sending || recovering"
						loading-text="重新提问中…"
						label="重新提问"
						@click="retryTeachingRejected"
					/>
					<XtButton
						v-else-if="conflictKind === 'SELECTION_CHANGED' || conflictKind === 'PLAN_CHANGED'"
						variant="secondary"
						label="知道了"
						@click="clearErrorState"
					/>
					<XtButton
						v-else-if="conflictKind === 'SESSION_EXPIRED'"
						variant="secondary"
						:loading="sending"
						loading-text="发送中…"
						label="重新发起提问"
						@click="handleSend"
					/>
					<XtButton
						v-else-if="conflictKind === 'SESSION_MISMATCH'"
						variant="secondary"
						:loading="sending"
						loading-text="发送中…"
						label="以新会话重新提问"
						@click="handleSend"
					/>
					<XtButton
						v-else-if="conflictKind === 'STALE'"
						variant="secondary"
						:loading="recovering"
						loading-text="刷新中…"
						label="刷新当前单元"
						@click="refreshUnitAfterStale"
					/>
					<XtButton
						v-else-if="conflictKind === 'LIMIT_EXCEEDED' || conflictKind === 'EXAM_LOCKED'"
						variant="secondary"
						label="知道了"
						@click="clearErrorState"
					/>
					<XtButton
						v-else-if="conflictKind === 'NETWORK'"
						variant="secondary"
						label="重试原问题"
						@click="retrySameRequest"
					/>
					<XtButton
						v-else-if="conflictKind === 'OTHER_409'"
						variant="secondary"
						label="清除冲突提示"
						@click="clearErrorState"
					/>
					<XtButton v-else variant="secondary" label="重试" @click="handleSend" />
				</view>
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

<script>
import { onAccountScopeReset } from '@/utils/accountScope.js';
const unitAskStore = new Map();
const ASK_STORAGE_PREFIX = 'xt:askStore:';

function readPersistedAskState(key) {
	try {
		if (typeof sessionStorage !== 'undefined') {
			const raw = sessionStorage.getItem(ASK_STORAGE_PREFIX + key);
			if (raw) return JSON.parse(raw);
		}
	} catch (_) {}
	return null;
}

function writePersistedAskState(key, st) {
	try {
		if (typeof sessionStorage !== 'undefined' && st) {
			sessionStorage.setItem(ASK_STORAGE_PREFIX + key, JSON.stringify({
				draft: st.draft || '',
				lastQuestion: st.lastQuestion || '',
				answerText: st.answerText || '',
				sourceRef: st.sourceRef || '',
				expectedVersion: st.expectedVersion ?? null,
				confirmedSession: st.confirmedSession || null,
				knownProjectSessionId: st.knownProjectSessionId || ''
			}));
		}
	} catch (_) {}
}

function clearAllPersistedAskState() {
	try {
		if (typeof sessionStorage !== 'undefined') {
			for (let i = sessionStorage.length - 1; i >= 0; i--) {
				const k = sessionStorage.key(i);
				if (k && k.startsWith(ASK_STORAGE_PREFIX)) sessionStorage.removeItem(k);
			}
		}
	} catch (_) {}
}

onAccountScopeReset(() => {
	unitAskStore.clear();
	clearAllPersistedAskState();
});
</script>

<script setup>
import { ref, watch } from 'vue';
import XtSheet from '@/components/xt/XtSheet.vue';
import XtButton from '@/components/xt/XtButton.vue';
import MathText from './MathText.vue';
import { askInContext, getDay, getProject, getUnit, saveExcerpt } from '@/api/v2/index.js';
import { openChat } from '@/utils/nav.js';

const props = defineProps({
	modelValue: { type: Boolean, default: false },
	projectId: { type: String, default: '' },
	dayId: { type: String, default: '' },
	unitId: { type: String, default: '' },
	unitRev: { type: [String, Number], default: '' },
	projectVersion: { type: [String, Number], default: null },
	blockId: { type: String, default: '' },
	selectedCell: { type: String, default: '' },
	quote: { type: String, default: '' },
	defaultQuestion: { type: String, default: '' }
});

const emit = defineEmits(['update:modelValue', 'saved-note', 'context-refreshed']);

const questionText = ref('');
const sending = ref(false);
const recovering = ref(false);
const savingNote = ref(false);
const answerText = ref('');
const sourceRef = ref('');
const errorText = ref('');
const conflictKind = ref('');
const activeSessionId = ref('');
let globalReqSeq = 0;
let selectionEpoch = 0;

function currentAccountKey() {
	try {
		return `${uni.getStorageSync('userId') || ''}:${uni.getStorageSync('token') || ''}`;
	} catch (e) {
		return '';
	}
}

function makeAskRequestId() {
	return `ask-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
}

function stateKeyFor(accountKey, projectId, unitId) {
	return `${accountKey || 'guest'}::${projectId || ''}::${unitId || ''}`;
}

function currentKey() {
	return stateKeyFor(currentAccountKey(), props.projectId, props.unitId);
}

function getOrCreateState(key) {
	if (!unitAskStore.has(key)) {
		const saved = readPersistedAskState(key);
		unitAskStore.set(key, {
			draft: saved?.draft || '',
			lastQuestion: saved?.lastQuestion || '',
			answerText: saved?.answerText || '',
			sourceRef: saved?.sourceRef || '',
			errorText: '',
			conflictKind: '',
			latestData: null,
			expectedVersion: saved?.expectedVersion ?? null,
			confirmedSession: saved?.confirmedSession || null,
			knownProjectSessionId: saved?.knownProjectSessionId || '',
			sending: false,
			lastRequestSeq: 0,
			retryRequestId: '',
			retryQuestion: '',
			retryPayloadKey: ''
		});
	}
	return unitAskStore.get(key);
}

function getConfirmedUnitSessionId(st, accountKey, projectId, unitId) {
	const rec = st?.confirmedSession;
	if (!rec || !rec.sessionId) return undefined;
	if (rec.accountKey !== accountKey || rec.projectId !== projectId || rec.unitId !== unitId) return undefined;
	if (st.knownProjectSessionId && rec.sessionId === st.knownProjectSessionId) return undefined;
	return rec.sessionId;
}

function syncFromState(key, preferDefault = false) {
	const st = getOrCreateState(key);
	const defaultQ = String(props.defaultQuestion || '').trim();
	const preservedQ = String(st.draft || st.lastQuestion || '').trim();
	questionText.value = preservedQ
		? preservedQ
		: ((preferDefault && defaultQ) ? defaultQ : (defaultQ || ''));
	sending.value = Boolean(st.sending);
	answerText.value = st.answerText || '';
	sourceRef.value = st.sourceRef || '';
	errorText.value = st.errorText || '';
	conflictKind.value = st.conflictKind || '';
	activeSessionId.value = getConfirmedUnitSessionId(st, currentAccountKey(), props.projectId, props.unitId) || '';
}

watch(questionText, (val) => {
	const key = currentKey();
	const st = getOrCreateState(key);
	st.draft = String(val ?? '');
	writePersistedAskState(key, st);
});

watch(() => [props.projectId, props.dayId, props.unitId, props.blockId, props.selectedCell, props.quote], () => {
	selectionEpoch += 1;
	const st = getOrCreateState(currentKey());
	st.retryRequestId = '';
	st.retryPayloadKey = '';
});

watch(() => [props.projectId, props.unitId], () => {
	savingNote.value = false;
	recovering.value = false;
	syncFromState(currentKey(), true);
});

watch(() => [props.modelValue, props.defaultQuestion, props.blockId, props.selectedCell, props.quote, props.unitId], ([open], prev) => {
	const prevDefault = prev?.[1];
	const preferDefault = Boolean(props.defaultQuestion && props.defaultQuestion !== prevDefault);
	if (open) {
		syncFromState(currentKey(), preferDefault);
	}
});

function clearErrorState() {
	const st = getOrCreateState(currentKey());
	st.errorText = '';
	st.conflictKind = '';
	st.latestData = null;
	errorText.value = '';
	conflictKind.value = '';
}

function resolveBlockPlainText(block) {
	if (!block || !block.body) return '';
	const b = block.body;
	const parts = [b.text, b.title, b.caption, b.explain, b.condition, b.question, b.latex];
	if (Array.isArray(b.items)) parts.push(b.items.join(' '));
	if (Array.isArray(b.steps)) parts.push(b.steps.join(' '));
	return parts.filter(Boolean).join(' ');
}

function isSelectionValidInUnit(unit, blockId, quote, selectedCell) {
	if (!unit || !Array.isArray(unit.blocks)) return true;
	if (!blockId) return true;
	const blk = unit.blocks.find(b => b.id === blockId);
	if (!blk) return false;
	const q = String(quote || '').trim();
	if (q && !selectedCell) {
		const normalizedBlock = resolveBlockPlainText(blk).replace(/\*\*/g, '').replace(/\s+/g, ' ');
		const normalizedQuote = q.replace(/\*\*/g, '').replace(/\s+/g, ' ');
		if (normalizedBlock && !normalizedBlock.includes(normalizedQuote)) {
			return false;
		}
	}
	return true;
}

async function refreshContextAfterRejection({ reqAccount, reqKey, reqProject, reqDay, reqUnit, reqUnitRev, reqBlock, reqQuote, reqCell, st }) {
	const startEpoch = selectionEpoch;
	recovering.value = true;
	try {
		const [latestProject, latestDay, latestUnit] = await Promise.all([
			reqProject ? getProject(reqProject).catch(() => null) : Promise.resolve(null),
			reqProject && reqDay ? getDay({ projectId: reqProject, dayId: reqDay }).catch(() => null) : Promise.resolve(null),
			reqUnit ? getUnit(reqUnit).catch(() => null) : Promise.resolve(null)
		]);
		if (reqAccount !== currentAccountKey()) return;
		if (latestProject?.sessionId) st.knownProjectSessionId = String(latestProject.sessionId);
		const selectionValid = isSelectionValidInUnit(latestUnit, reqBlock, reqQuote, reqCell);
		const latestPlanRev = latestUnit?.planRev ?? latestDay?.planRev ?? latestProject?.planRev ?? null;
		const planChanged = reqUnitRev !== '' && reqUnitRev !== null && reqUnitRev !== undefined
			&& latestPlanRev !== null && latestPlanRev !== undefined
			&& Number(reqUnitRev) !== Number(latestPlanRev);
		if (latestProject?.version !== undefined && latestProject?.version !== null && Number.isFinite(Number(latestProject.version))) {
			st.expectedVersion = Number(latestProject.version);
		}
		if (latestProject || latestDay || latestUnit) {
			emit('context-refreshed', {
				project: latestProject,
				day: latestDay,
				unit: latestUnit,
				clearSelection: !selectionValid
			});
		}
		if (reqKey === currentKey()) {
			if (selectionEpoch !== startEpoch || !selectionValid) {
				st.conflictKind = 'SELECTION_CHANGED';
				st.errorText = '刚才的解答未通过教学核验且未计入对话；当前段落选区已变化，请重新核对段落后再点击发送提问。';
			} else if (planChanged) {
				st.conflictKind = 'PLAN_CHANGED';
				st.errorText = '刚才的解答未通过教学核验且未计入对话；学习计划已更新，请核对当前单元内容后再点击发送提问。';
			}
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
		}
	} catch (_) {
	} finally {
		if (reqAccount === currentAccountKey()) recovering.value = false;
	}
}

function isReadableServerMessage(msg) {
	if (!msg) return false;
	if (/^(操作失败|请求失败|Request failed|Bad Request|Conflict|Not Found)/i.test(msg)) return false;
	return /[\u4e00-\u9fa5]/.test(msg);
}

async function dispatchAsk({ reuseRequestId = false, overrideSessionId = undefined, overrideExpectedVersion = undefined, overrideUnitRev = undefined } = {}) {
	const q = questionText.value.trim();
	const reqAccount = currentAccountKey();
	const reqProject = props.projectId;
	const reqDay = props.dayId;
	const reqUnit = props.unitId;
	const reqUnitRev = overrideUnitRev !== undefined ? overrideUnitRev : props.unitRev;
	const reqBlock = props.blockId;
	const reqCell = props.selectedCell;
	const reqQuote = props.quote;
	const reqKey = stateKeyFor(reqAccount, reqProject, reqUnit);
	const st = getOrCreateState(reqKey);
	if (!q || st.sending) return;

	const confirmedSid = getConfirmedUnitSessionId(st, reqAccount, reqProject, reqUnit);
	const sessionToSend = overrideSessionId !== undefined
		? (overrideSessionId && overrideSessionId !== st.knownProjectSessionId ? overrideSessionId : undefined)
		: confirmedSid;

	const rawExpectedVersion = overrideExpectedVersion !== undefined
		? overrideExpectedVersion
		: (st.expectedVersion ?? props.projectVersion);
	const resolvedExpectedVersion = (rawExpectedVersion !== undefined && rawExpectedVersion !== null && rawExpectedVersion !== '' && Number.isFinite(Number(rawExpectedVersion)))
		? Number(rawExpectedVersion)
		: undefined;
	const payloadSignature = JSON.stringify([reqAccount, reqProject, reqDay, reqUnit, reqUnitRev, resolvedExpectedVersion ?? null, sessionToSend || '', reqBlock, reqCell, reqQuote, q]);

	const mySeq = ++globalReqSeq;
	const reqId = (reuseRequestId && st.retryRequestId && st.retryQuestion === q && st.retryPayloadKey === payloadSignature)
		? st.retryRequestId
		: makeAskRequestId();

	st.sending = true;
	st.lastRequestSeq = mySeq;
	st.lastQuestion = q;
	st.draft = q;
	st.retryRequestId = reqId;
	st.retryQuestion = q;
	st.retryPayloadKey = payloadSignature;
	st.errorText = '';
	st.conflictKind = '';
	st.latestData = null;

	const isCurrentView = () => reqAccount === currentAccountKey() && reqKey === currentKey();
	if (isCurrentView()) {
		sending.value = true;
		errorText.value = '';
		conflictKind.value = '';
	}

	try {
		const res = await askInContext({
			projectId: reqProject,
			dayId: reqDay || undefined,
			unitId: reqUnit,
			unitRev: reqUnitRev || undefined,
			expectedVersion: resolvedExpectedVersion,
			blockId: reqBlock,
			selectedCell: reqCell,
			quote: reqQuote,
			question: q,
			sessionId: sessionToSend,
			requestId: reqId
		});
		if (reqAccount !== currentAccountKey()) return;
		if (st.lastRequestSeq !== mySeq) return;
		if (res.sessionId && String(res.sessionId) !== st.knownProjectSessionId) {
			st.confirmedSession = {
				sessionId: String(res.sessionId),
				accountKey: reqAccount,
				projectId: reqProject,
				unitId: reqUnit
			};
		}
		if (res.projectVersion !== undefined && res.projectVersion !== null && Number.isFinite(Number(res.projectVersion))) {
			st.expectedVersion = Number(res.projectVersion);
		} else if (resolvedExpectedVersion !== undefined) {
			st.expectedVersion = resolvedExpectedVersion;
		}
		st.answerText = res.reply || '';
		st.sourceRef = res.sourceRef || '';
		st.errorText = '';
		st.conflictKind = '';
		st.retryRequestId = '';
		st.retryQuestion = '';
		st.retryPayloadKey = '';
		writePersistedAskState(reqKey, st);
		if (isCurrentView()) {
			activeSessionId.value = getConfirmedUnitSessionId(st, reqAccount, reqProject, reqUnit) || '';
			answerText.value = st.answerText;
			sourceRef.value = st.sourceRef;
			errorText.value = '';
			conflictKind.value = '';
		}
	} catch (e) {
		if (reqAccount !== currentAccountKey()) return;
		if (st.lastRequestSeq !== mySeq) return;
		const code = Number(e?.code || e?.statusCode || 0);
		const reason = String(e?.reason || e?.data?.reason || '').toUpperCase();
		const recovery = String(e?.recovery || e?.data?.recovery || '').toUpperCase();
		const rawMsg = String(e?.message || e?.data?.message || '').trim();
		const latest = e?.latest || e?.data?.latest || null;
		const hasLatestVersion = Boolean(latest && latest.version !== undefined && latest.version !== null && Number.isFinite(Number(latest.version)));
		const isExplicitVersionConflict = code === 409 && reason === 'VERSION_CONFLICT' && hasLatestVersion && (!recovery || recovery === 'REFRESH');
		const isReplayableInProgress = reason === 'IN_PROGRESS' && recovery === 'REPLAY';
		const isExplicitStop = recovery === 'STOP';
		const isTeachingRejected = code === 422 && reason === 'TEACHING_REJECTED';
		const isSessionExpired = (code === 404 && (/会话/.test(rawMsg) && !/选区不属于当前单元会话/.test(rawMsg)))
			|| ['SESSION_NOT_FOUND', 'SESSION_EXPIRED', 'SESSION_INVALID'].includes(reason);
		const isSessionMismatch = ['SESSION_MISMATCH', 'UNIT_SESSION_REQUIRED'].includes(reason)
			|| (code === 409 && /会话/.test(rawMsg))
			|| (code === 404 && /选区不属于当前单元会话/.test(rawMsg));
		const isStaleConflict = ['STALE', 'UNIT_STALE', 'PLAN_STALE'].includes(reason)
			|| ((code === 409 || code === 422) && /已过期|单元已失效|计划已过期/.test(rawMsg));
		const isExamLocked = ['EXAM_IN_PROGRESS', 'EXAM_LOCKED', 'IN_EXAM', 'ASSESSMENT_IN_PROGRESS'].includes(reason)
			|| /在考|测验中|交卷后再提问/.test(rawMsg);
		const isLimitExceeded = code === 429 || code === 413
			|| ['RATE_LIMIT', 'LIMIT_EXCEEDED', 'QUOTA_EXCEEDED', 'TOO_MANY_REQUESTS', 'CONTEXT_LIMIT_EXCEEDED', 'MESSAGE_TOO_LONG'].includes(reason)
			|| /超限|上限|过于频繁|频率限制|字数超出/.test(rawMsg);
		const isBusinessHttpError = code >= 400 && code < 500 && code !== 408;
		const isNetworkOrTimeout = isReplayableInProgress || (!isExplicitStop && !isBusinessHttpError && (!code || code === 408 || code >= 500 || /timeout|fail|network|abort/i.test(rawMsg)));

		if (isExplicitVersionConflict) {
			st.conflictKind = 'VERSION_CONFLICT';
			st.latestData = latest;
			st.expectedVersion = Number(latest.version);
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			st.errorText = `项目已更新至版本 ${latest.version}，已保留你的原问题；点击下方按钮核对项目、学习日与当前段落状态后再重问。`;
		} else if (isReplayableInProgress) {
			st.conflictKind = 'NETWORK';
			st.errorText = '上一轮提问仍在处理中，已保留原请求编号，点击可安全回放查询结果。';
		} else if (isSessionExpired) {
			st.confirmedSession = null;
			st.conflictKind = 'SESSION_EXPIRED';
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			st.errorText = '当前单元答疑会话已过期或不可用，已重置会话并保留你的原问题；点击下方按钮可重新发起提问。';
			if (isCurrentView()) activeSessionId.value = '';
		} else if (isSessionMismatch) {
			st.confirmedSession = null;
			st.conflictKind = 'SESSION_MISMATCH';
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			const detail = isReadableServerMessage(rawMsg) ? rawMsg : '当前会话与本学习单元不匹配，请使用当前单元的答疑会话';
			st.errorText = `会话校验未通过（SESSION_MISMATCH / ${code || 409}）：${detail}。已重置会话并保留你的原问题，未自动重发。`;
			if (isCurrentView()) activeSessionId.value = '';
		} else if (isStaleConflict) {
			st.conflictKind = 'STALE';
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			const detail = isReadableServerMessage(rawMsg) ? rawMsg : '当前学习计划或单元状态已过期';
			st.errorText = `状态已过期（STALE）：${detail}。已保留你的原问题，未自动重发；请先刷新当前单元状态后再提问。`;
		} else if (isExamLocked) {
			st.conflictKind = 'EXAM_LOCKED';
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			const detail = isReadableServerMessage(rawMsg) ? rawMsg : '当前正在进行综合测验，暂不可提问';
			st.errorText = `在考限制：${detail}。请交卷后再提问，已保留你的原问题，未自动重发。`;
		} else if (isLimitExceeded) {
			st.conflictKind = 'LIMIT_EXCEEDED';
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			const detail = isReadableServerMessage(rawMsg) ? rawMsg : '当前提问已超出频次或内容长度限制';
			st.errorText = `请求超限：${detail}。已保留你的原问题，请稍后或精简问题后再试。`;
		} else if (code === 409 || (isExplicitStop && code !== 422)) {
			st.conflictKind = 'OTHER_409';
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			const reasonLabels = {
				REQUEST_ID_REUSED: '该请求编号已被使用',
				SELECTION_INVALID: '所选引用段落与当前单元不符，请重新选择段落',
				ARCHIVED: '当前学习项目已归档，暂不可提问',
				EXAM_IN_PROGRESS: '当前正在进行综合测验，请交卷后再提问',
				FORBIDDEN: '当前无权访问该项目或会话',
				NOT_FOUND: '目标项目或学习单元不存在'
			};
			const hint = isReadableServerMessage(rawMsg)
				? rawMsg
				: (reasonLabels[reason] || rawMsg || '当前状态冲突');
			st.errorText = code === 409
				? `状态冲突（409）：${hint}。已保留你的原问题，未自动重发。`
				: `${hint}。已保留你的原问题，未自动重发。`;
		} else if (isTeachingRejected) {
			st.conflictKind = 'TEACHING_REJECTED';
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			st.errorText = '刚才的解答未通过教学核验，未计入对话记录；已刷新当前学习状态并保留原问题，核对选区后可点击重新提问。';
			void refreshContextAfterRejection({ reqAccount, reqKey, reqProject, reqDay, reqUnit, reqUnitRev, reqBlock, reqQuote, reqCell, st });
		} else if (isNetworkOrTimeout) {
			st.conflictKind = 'NETWORK';
			st.errorText = rawMsg || '网络连接超时，已保留原问题与请求编号，可安全重试。';
		} else {
			st.conflictKind = 'ERROR';
			st.retryRequestId = '';
			st.retryPayloadKey = '';
			st.errorText = rawMsg || '提问失败，请检查网络或登录状态后重试。';
		}

		if (isCurrentView()) {
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
		}
	} finally {
		if (reqAccount === currentAccountKey() && st.lastRequestSeq === mySeq) {
			st.sending = false;
			if (isCurrentView()) sending.value = false;
		}
	}
}

function handleSend() {
	return dispatchAsk({ reuseRequestId: false });
}

function retrySameRequest() {
	return dispatchAsk({ reuseRequestId: true });
}

function retryTeachingRejected() {
	if (recovering.value || sending.value) return;
	return dispatchAsk({ reuseRequestId: false });
}

async function refreshUnitAfterStale() {
	if (recovering.value || sending.value) return;
	const snapAccount = currentAccountKey();
	const snapProject = props.projectId;
	const snapDay = props.dayId;
	const snapUnit = props.unitId;
	const snapBlock = props.blockId;
	const snapQuote = props.quote;
	const snapCell = props.selectedCell;
	const snapKey = currentKey();
	const st = getOrCreateState(snapKey);
	recovering.value = true;
	try {
		const [latestProject, latestDay, latestUnit] = await Promise.all([
			snapProject ? getProject(snapProject).catch(() => null) : Promise.resolve(null),
			snapProject && snapDay ? getDay({ projectId: snapProject, dayId: snapDay }).catch(() => null) : Promise.resolve(null),
			snapUnit ? getUnit(snapUnit).catch(() => null) : Promise.resolve(null)
		]);
		if (snapAccount !== currentAccountKey()) return;
		if (latestProject?.sessionId) st.knownProjectSessionId = String(latestProject.sessionId);
		if (latestProject?.version !== undefined && latestProject?.version !== null && Number.isFinite(Number(latestProject.version))) {
			st.expectedVersion = Number(latestProject.version);
		}
		const selectionValid = isSelectionValidInUnit(latestUnit, snapBlock, snapQuote, snapCell);
		if (latestProject || latestDay || latestUnit) {
			emit('context-refreshed', {
				project: latestProject,
				day: latestDay,
				unit: latestUnit,
				clearSelection: !selectionValid
			});
		}
		if (snapKey === currentKey()) {
			st.conflictKind = selectionValid ? 'PLAN_CHANGED' : 'SELECTION_CHANGED';
			st.errorText = selectionValid
				? '已同步最新单元状态并保留你的原问题；请确认内容后点击「发送提问」。'
				: '已同步最新单元状态，原引用段落已失效；已保留你的原问题，请重新选择段落后发送提问。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
		}
	} finally {
		if (snapAccount === currentAccountKey()) recovering.value = false;
	}
}

async function verifyAndRetryVersionConflict() {
	if (recovering.value || sending.value) return;
	const snapAccount = currentAccountKey();
	const snapProject = props.projectId;
	const snapDay = props.dayId;
	const snapUnit = props.unitId;
	const snapUnitRev = props.unitRev;
	const snapBlock = props.blockId;
	const snapQuote = props.quote;
	const snapCell = props.selectedCell;
	const snapKey = currentKey();
	const snapEpoch = selectionEpoch;
	const st = getOrCreateState(snapKey);
	if (!snapProject || st.sending) return;

	const isAccountOrUnitChanged = () => snapAccount !== currentAccountKey() || snapKey !== currentKey();
	const isSelectionMutatedMidFlight = () => (
		selectionEpoch !== snapEpoch
		|| props.projectId !== snapProject
		|| props.dayId !== snapDay
		|| props.unitId !== snapUnit
		|| props.blockId !== snapBlock
		|| props.selectedCell !== snapCell
		|| props.quote !== snapQuote
	);

	recovering.value = true;
	try {
		const latestProject = await getProject(snapProject);
		if (isAccountOrUnitChanged()) return;
		if (isSelectionMutatedMidFlight()) {
			st.conflictKind = 'SELECTION_CHANGED';
			st.errorText = '核对期间引用选区已变更，已停止重发并保留原问题；请确认当前选区后再发送提问。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}
		if (latestProject?.sessionId) {
			st.knownProjectSessionId = String(latestProject.sessionId);
		}
		const currentUid = String(snapAccount.split(':')[0] || '').trim();
		const projOwner = String(latestProject?.ownerId || latestProject?.userId || '').trim();
		if (projOwner && currentUid && projOwner !== currentUid) {
			st.conflictKind = 'OTHER_409';
			st.errorText = '当前账号与该项目归属不一致，已停止重发，请重新登录核对。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}
		const status = String(latestProject?.status || '').toUpperCase();
		if (status !== 'ACTIVE') {
			st.conflictKind = 'OTHER_409';
			st.errorText = `当前项目状态为「${status || '不可用'}」，已停止重发，请返回项目页核对。`;
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}
		if (latestProject?.pending) {
			st.conflictKind = 'PLAN_CHANGED';
			st.errorText = '当前项目有待确认的计划变更，已停止重发并保留原问题；请先确认计划后再提问。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}
		if (latestProject?.activeExam || latestProject?.inExam) {
			st.conflictKind = 'OTHER_409';
			st.errorText = '当前处于在考限制状态，暂不可提问，已保留原问题。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}

		const latestDay = snapDay ? await getDay({ projectId: snapProject, dayId: snapDay }) : null;
		if (isAccountOrUnitChanged()) return;
		if (isSelectionMutatedMidFlight()) {
			st.conflictKind = 'SELECTION_CHANGED';
			st.errorText = '核对期间引用选区已变更，已停止重发并保留原问题；请确认当前选区后再发送提问。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}
		const dayAssessStatus = String(latestDay?.assessment?.status || '').toUpperCase();
		const dayGradingStatus = String(latestDay?.assessment?.gradingStatus || '').toUpperCase();
		if (dayAssessStatus === 'IN_PROGRESS' && dayGradingStatus !== 'REVIEW_PENDING') {
			st.conflictKind = 'OTHER_409';
			st.errorText = '今日综合测验正在作答中，请交卷后再进行相关答疑，已保留原问题。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}
		if (latestDay && Array.isArray(latestDay.units) && snapUnit && !latestDay.units.some(u => u.unitId === snapUnit)) {
			st.conflictKind = 'PLAN_CHANGED';
			st.errorText = '当前学习单元已不在最新学习日安排中，已停止重发，请返回今日概览。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}

		const latestUnit = snapUnit ? await getUnit(snapUnit) : null;
		if (isAccountOrUnitChanged()) return;
		if (isSelectionMutatedMidFlight()) {
			st.conflictKind = 'SELECTION_CHANGED';
			st.errorText = '核对期间引用选区已变更，已停止重发并保留原问题；请确认当前选区后再发送提问。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}
		if (latestUnit && latestUnit.generationState === 'NOT_READY') {
			st.conflictKind = 'PLAN_CHANGED';
			st.errorText = '当前学习单元正在重新准备中，暂不可重发提问，请稍后再试。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}

		const selectionValid = isSelectionValidInUnit(latestUnit, snapBlock, snapQuote, snapCell);
		const resolvedVersion = Number(latestProject?.version ?? st.latestData?.version);
		const validVersion = Number.isFinite(resolvedVersion) ? resolvedVersion : undefined;
		const latestPlanRev = latestUnit?.planRev ?? latestDay?.planRev ?? latestProject?.planRev ?? null;
		const resolvedUnitRev = latestPlanRev ?? snapUnitRev;
		const planRevChanged = snapUnitRev !== '' && snapUnitRev !== null && snapUnitRev !== undefined
			&& latestPlanRev !== null && latestPlanRev !== undefined
			&& Number(snapUnitRev) !== Number(latestPlanRev);

		if (validVersion !== undefined) st.expectedVersion = validVersion;
		emit('context-refreshed', {
			project: latestProject,
			day: latestDay,
			unit: latestUnit,
			clearSelection: !selectionValid
		});

		if (planRevChanged) {
			st.conflictKind = 'PLAN_CHANGED';
			st.errorText = '学习计划已更新，已同步最新单元内容并保留你的原问题；请核对后重新点击发送提问。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}
		if (!selectionValid) {
			st.conflictKind = 'SELECTION_CHANGED';
			st.errorText = '当前单元内容已更新，原引用段落已失效；已为你刷新页面内容并保留原问题，请重新核对段落后再发送提问。';
			errorText.value = st.errorText;
			conflictKind.value = st.conflictKind;
			return;
		}

		// 严格隔离：项目 sessionId 仅用于项目聊天；单元首问不传会话，追问只用同用户/项目/单元已确认的单元答疑会话
		const confirmedUnitSid = getConfirmedUnitSessionId(st, snapAccount, snapProject, snapUnit);
		st.conflictKind = '';
		st.errorText = '';
		conflictKind.value = '';
		errorText.value = '';
		await dispatchAsk({
			reuseRequestId: false,
			overrideSessionId: confirmedUnitSid,
			overrideExpectedVersion: validVersion,
			overrideUnitRev: resolvedUnitRev
		});
	} catch (e) {
		if (isAccountOrUnitChanged()) return;
		st.conflictKind = 'OTHER_409';
		st.errorText = e?.message || '回读项目、学习日或单元状态失败，未自动重发，请稍后重试。';
		errorText.value = st.errorText;
		conflictKind.value = st.conflictKind;
	} finally {
		recovering.value = false;
	}
}

async function saveToNote() {
	if (!answerText.value || savingNote.value) return;
	const reqAccount = currentAccountKey();
	const reqUnit = props.unitId;
	const reqProject = props.projectId;
	const reqKey = currentKey();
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
		if (reqAccount !== currentAccountKey() || reqKey !== currentKey()) return;
		emit('saved-note', { quote: props.quote, question: questionText.value, reply: answerText.value });
		uni.showToast({ title: '已保存到学习笔记', icon: 'none' });
	} catch (e) {
		if (reqAccount !== currentAccountKey()) return;
		uni.showToast({ title: e?.message || '保存笔记失败，请重试', icon: 'none' });
	} finally {
		if (reqAccount === currentAccountKey()) {
			savingNote.value = false;
		}
	}
}

function expandToFullChat() {
	const st = getOrCreateState(currentKey());
	const confirmedSid = getConfirmedUnitSessionId(st, currentAccountKey(), props.projectId, props.unitId);
	emit('update:modelValue', false);
	openChat({
		intent: 'ask_unit',
		projectId: props.projectId,
		dayId: props.dayId || undefined,
		unitId: props.unitId,
		unitRev: props.unitRev || undefined,
		blockId: props.blockId,
		selectedCell: props.selectedCell,
		quote: props.quote || undefined,
		sessionId: confirmedSid,
		question: questionText.value.trim() || props.defaultQuestion || (props.quote ? `关于「${props.quote.slice(0, 30)}」，请进一步解释。` : '')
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
