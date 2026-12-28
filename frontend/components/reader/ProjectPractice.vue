<template>
	<view class="paper" :class="{ full: !unitId }">
		<view class="head" v-if="!unitId">
			<text class="head-back" @click="back">‹ 返回</text>
			<text>综合测试</text>
		</view>

		<view v-if="!unitId && paper" class="mode-banner">
			<text v-if="isReviewPending">待复核答卷 · 只读回看（原答卷与附件已锁定保留，暂不计分）</text>
			<text v-else>正式综合测验 · 独立作答（不提供提示，支持暂存续考）</text>
		</view>

		<view v-if="skippedNotice" class="notice-card">
			<text class="notice-title">本日综合测试已跳过</text>
			<text class="notice-desc">本次测验记录为未检测，不计入知识点掌握度。</text>
			<button class="btn-secondary" @click="report">查看学习总结</button>
		</view>

		<text v-if="busy && !paper" class="status-hint">正在出题并核验答案，请稍候…</text>
		<text v-else-if="busy && paper" class="status-hint">{{ busyText || '正在处理中…' }}</text>

		<view v-if="err" class="warn">
			<text>{{ err }}</text>
		</view>

		<button v-if="!paper && !busy && !skippedNotice" @click="load">
			{{ err ? '重试出题' : (unitId ? '生成随堂练习' : '加载综合测试') }}
		</button>

		<template v-if="paper">
			<view class="question" v-for="(q, i) in paper.questions" :key="q.questionId || i">
				<view class="q-meta">
					<text class="q-type">{{ questionTypeLabel(q.questionType) }}</text>
					<text v-if="unitId && hintsUsed > 0" class="q-hint-tag">已用 {{ hintsUsed }} 级提示</text>
				</view>
				<text class="prompt">{{ i + 1 }}. {{ q.prompt }}</text>

				<!-- 单选 / 多选 -->
				<template v-if="q.options && q.options.length">
					<view
						v-for="opt in q.options"
						:key="opt.key"
						class="choice"
						:class="{ selected: chosen(i, opt.key) }"
						@click="choose(q, i, opt.key)"
					>{{ opt.key }} · {{ opt.text }}</view>
				</template>

				<!-- 判断题：使用明确的对/错选项而非输入 true/false -->
				<view v-else-if="q.questionType === 'boolean'" class="bool-row">
					<view
						class="choice bool-opt"
						:class="{ selected: values[i] === true }"
						@click="!result && !isReviewPending && !busy && (values[i] = true)"
					>正确</view>
					<view
						class="choice bool-opt"
						:class="{ selected: values[i] === false }"
						@click="!result && !isReviewPending && !busy && (values[i] = false)"
					>错误</view>
				</view>

				<!-- 填空 / 数值 / 简答 -->
				<template v-else>
					<text v-if="q.questionType === 'fill'" class="fill-tip">
						{{ fillHint(q) }}
					</text>
					<textarea
						v-model="values[i]"
						auto-height
						maxlength="12000"
						:disabled="!!result || isReviewPending || busy"
						:placeholder="q.questionType === 'fill' ? '各空按顺序用 | 分隔' : q.questionType === 'numeric' ? '请输入数值结果' : '写下你的答案'"
					/>
				</template>

				<view v-if="result?.results?.[i]" class="feedback">
					<text class="fb-score">{{ gradeStatusLabel(result.results[i]) }}</text>
					<text v-if="rawScoreLabel(result.results[i])" class="fb-raw">{{ rawScoreLabel(result.results[i]) }}</text>
					<text v-if="formatMarkError(result.results[i])" class="fb-err">错因：{{ formatMarkError(result.results[i]) }}</text>
					<text>{{ result.results[i].feedback || result.results[i].explanation }}</text>
					<text v-if="result.results[i].reviewFeedback" class="fb-review">复核说明：{{ result.results[i].reviewFeedback }}</text>
					<text v-if="result.results[i].expectedAnswer != null">参考答案 · {{ formatExpected(result.results[i].expectedAnswer) }}</text>

					<view v-if="canAppealMark(result.results[i])" class="appeal-wrap">
						<button
							v-if="appealQuestionId !== q.questionId"
							class="btn-secondary btn-appeal"
							:disabled="appealBusy"
							@click="openAppeal(q.questionId)"
						>申请评分复核</button>
						<view v-else class="appeal-box">
							<textarea
								v-model="appealReason"
								class="appeal-input"
								auto-height
								maxlength="1000"
								:disabled="appealBusy"
								placeholder="请简述复核理由（仅复核原作答，不可补交新答案）"
							/>
							<view class="sub-actions">
								<button class="btn-secondary" :disabled="appealBusy" @click="appealQuestionId = ''">取消</button>
								<button :disabled="appealBusy" @click="submitAppeal(q.questionId)">{{ appealBusy ? '复核中…' : '提交复核' }}</button>
							</view>
						</view>
					</view>
				</view>
			</view>

			<!-- 分级提示区（仅随堂练习开放；正式综合测试禁止显示） -->
			<view v-if="unitId && shownHints.length" class="hint-panel">
				<text class="hint-panel-title">分级提示（已记录至本次练习实例）</text>
				<view v-for="h in shownHints" :key="h.level" class="hint-item">
					<text class="hint-lvl">{{ h.level === 4 ? '完整解析' : `第 ${h.level} 级提示` }}：</text>
					<text class="hint-txt">{{ h.text }}</text>
				</view>
			</view>
			<view v-else-if="unitId && hintsUsed > 0 && !shownHints.length" class="hint-panel">
				<text class="hint-panel-title">本实例已使用 {{ hintsUsed }} 级提示（重新进入已保留计数）</text>
			</view>

			<!-- 拍照作答 OCR 核对区 -->
			<view v-if="photoPreview && !result && !isReviewPending" class="photo-card">
				<view class="q-meta">
					<text class="q-type">拍照识别核对</text>
					<text class="photo-remove" @click="clearPhoto">移除</text>
				</view>
				<text class="photo-tip">请核对识别出的手写内容，确认无误后再绑定提交（未确认不会计分）：</text>
				<text class="photo-ocr-text">{{ photoPreview.text }}</text>
				<view class="photo-actions">
					<button v-if="!photoConfirmed" class="btn-secondary" :disabled="busy" @click="confirmPhotoText">确认识别文字并填入</button>
					<text v-else class="photo-ok">✓ 已核对拍照识别内容，提交时将附带核对记录</text>
				</view>
			</view>

			<!-- 暂存提示 -->
			<text v-if="draftSavedHint && !result && !isReviewPending" class="draft-hint">{{ draftSavedHint }}</text>

			<!-- 操作按钮区 -->
			<view v-if="!result && !isReviewPending" class="action-group">
				<!-- 随堂练习专属：分级提示 -->
				<view v-if="unitId" class="sub-actions">
					<button
						v-if="hintsUsed < 3"
						class="btn-secondary"
						:disabled="busy || hintBusy"
						@click="requestNextHint"
					>{{ hintBusy ? '获取提示中…' : (hintsUsed === 0 ? '卡住了 · 第 1 级提示' : `再看第 ${hintsUsed + 1} 级提示`) }}</button>
					<button
						v-else-if="hintsUsed === 3"
						class="btn-secondary"
						:disabled="busy || hintBusy"
						@click="requestNextHint"
					>{{ hintBusy ? '加载解析中…' : '查看完整解析（第 4 级）' }}</button>
				</view>

				<!-- 拍照核对 & 显式暂存 -->
				<view class="sub-actions">
					<button class="btn-secondary" :disabled="busy || photoBusy" @click="pickPhotoAnswer">
						{{ photoBusy ? '识别中…' : '拍照/选图核对' }}
					</button>
					<button class="btn-secondary" :disabled="busy || savingDraft" @click="saveDraft">
						{{ savingDraft ? '暂存中…' : '暂存作答' }}
					</button>
				</view>

				<button :disabled="busy" @click="submit">{{ unitId ? '提交答案' : '提交测验' }}</button>
			</view>

			<!-- 待复核只读态 -->
			<view v-else-if="isReviewPending" class="notice-card pending-review-card">
				<text class="notice-title">待复核评分（已保留原作答与附件，暂不计分）</text>
				<text class="notice-desc">{{ canRetryGrading ? ('当前答卷处于待复核状态' + (reviewAttempts > 0 ? '（已累计尝试 ' + reviewAttempts + ' / 3 次）' : '') + '，已锁定作答内容，不可修改、查看提示或重复提交。') : ('已达自动重评上限（累计 ' + (reviewAttempts || 3) + ' 次未完成可靠判定），原答卷与附件已完整保留，已暂停自动重试，请稍后刷新查看复核结果。') }}</text>
				<text v-if="attachmentIds.length" class="notice-desc">已绑定拍照核对附件 {{ attachmentIds.length }} 份（只读保留）。</text>
				<button v-if="canRetryGrading" :disabled="busy" @click="retryGrading">
					{{ busy ? '正在重新评分…' : '重新评分（原卷原答）' }}
				</button>
				<button v-if="!unitId" class="btn-secondary" @click="report">返回学习总结</button>
			</view>

			<!-- 批改结果区 -->
			<view v-else-if="result" class="feedback">
				<text class="fb-score">{{ totalScoreLabel }}{{ unitId && hintsUsed > 0 ? `（本次使用了 ${hintsUsed} 级提示）` : '' }}</text>
				<button v-if="!unitId" @click="report">查看今日报告</button>
				<button v-else @click="again">再来一题</button>
			</view>
		</template>
	</view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue';
import {
	createPractice,
	getV2Practice,
	getDay,
	submitAnswer,
	savePracticeAnswers,
	getHint,
	appealPractice
} from '@/api/v2/index.js';
import { uploadAgentMaterial, getAgentMaterial } from '@/api/developer.js';
import { clearRequestCache } from '@/api/request.js';
import { openReport, goBackOr } from '@/utils/nav.js';
import { formatErrorType } from '@/utils/format.js';

const props = defineProps({ projectId: String, dayId: String, unitId: String });
const emit = defineEmits(['submitted']);

const paper = ref(null);
const result = ref(null);
const values = ref([]);
const busy = ref(false);
const busyText = ref('');
const err = ref('');
const skippedNotice = ref(false);

const practiceRevision = ref(1);
const gradingStatus = ref('');
const canRetryGrading = ref(false);
const reviewAttempts = ref(0);
const isReviewPending = computed(() => gradingStatus.value === 'REVIEW_PENDING');
const hintsUsed = ref(0);
const shownHints = ref([]);
const hintBusy = ref(false);

const savingDraft = ref(false);
const draftSavedHint = ref('');

const photoBusy = ref(false);
const photoPreview = ref(null);
const photoConfirmed = ref(false);
const attachmentIds = ref([]);
const attachmentHash = ref('');

const appealQuestionId = ref('');
const appealReason = ref('');
const appealBusy = ref(false);

const totalScoreLabel = computed(() => {
	const sc = result.value?.score;
	if (sc === null || sc === undefined) return '全部题目已作废（不计分）';
	return `得分 ${sc} / 100`;
});

function formatMarkError(mark) {
	return formatErrorType(mark?.errorType);
}

function gradeStatusLabel(mark) {
	if (!mark) return '';
	if (mark.disposition === 'VOID' || mark.score === null || mark.score === undefined) {
		return '题目作废（不计分）';
	}
	if (mark.disposition === 'ACCEPT') {
		return `复核已改判 · ${mark.score} 分`;
	}
	if (mark.disposition === 'PARTIAL') {
		return `复核部分得分 · ${mark.score} 分`;
	}
	if (mark.disposition === 'KEEP') {
		return `复核维持原判 · ${mark.score} 分`;
	}
	if (mark.status === 'PENDING_REVIEW') {
		return '待复核';
	}
	return `${mark.score} 分 · ${mark.correct ? '回答正确' : '待订正'}`;
}

function rawScoreLabel(mark) {
	if (!mark || mark.rawScore === null || mark.rawScore === undefined || mark.maxScore === null || mark.maxScore === undefined) {
		return '';
	}
	return `原始分 ${mark.rawScore} / ${mark.maxScore}（标准折算 ${mark.score ?? '--'} 分）`;
}

function canAppealMark(mark) {
	if (!mark || mark.disposition) return false;
	return !mark.correct || (mark.score !== null && mark.score !== undefined && mark.score < 100);
}

function openAppeal(qid) {
	appealQuestionId.value = qid;
	appealReason.value = '';
	err.value = '';
}

async function submitAppeal(qid) {
	if (!paper.value?.practiceId || !qid || appealBusy.value) return;
	const reason = String(appealReason.value || '').trim();
	if (!reason) {
		err.value = '请填写复核理由后再提交';
		return;
	}
	appealBusy.value = true;
	err.value = '';
	try {
		const res = await appealPractice({
			practiceId: paper.value.practiceId,
			questionId: qid,
			reason,
			practiceRevision: practiceRevision.value
		});
		if (res?.practiceRevision) practiceRevision.value = Number(res.practiceRevision);
		else practiceRevision.value += 1;
		if (res?.result) {
			result.value = res.result;
			emit('submitted', res.result);
		}
		clearRequestCache();
		appealQuestionId.value = '';
		appealReason.value = '';
		const msgMap = { ACCEPT: '复核通过，已更新得分与记录', VOID: '已确认为题目作废，不计入错误', KEEP: '复核完成，维持原判' };
		uni.showToast({ title: msgMap[res?.disposition] || '复核完成', icon: 'none' });
	} catch (e) {
		err.value = e?.message || '评分复核失败，请重试';
	} finally {
		appealBusy.value = false;
	}
}

const historyIds = ref([]);
const key = () => 'attempt-' + Date.now() + '-' + Math.random().toString(36).slice(2);
let creation = key();
let submission = '';
let last = '';
let retrySubmission = '';
let retryRevKey = '';

function currentUserKey() {
	try {
		return String(uni.getStorageSync('userId') || '').trim() || 'guest';
	} catch (e) {
		return 'guest';
	}
}

function unitPracticeStorageKey() {
	return `xt:unit-practice:${currentUserKey()}:${props.projectId || ''}:${props.dayId || ''}:${props.unitId || ''}`;
}

function hintCacheKey(pid) {
	return `xt:practice-hints:${currentUserKey()}:${pid || ''}`;
}

function persistUnitPracticeId(pid) {
	if (!props.unitId || !pid) return;
	try {
		uni.setStorageSync(unitPracticeStorageKey(), pid);
	} catch (e) {}
}

function clearPersistedUnitPracticeId() {
	if (!props.unitId) return;
	try {
		uni.removeStorageSync(unitPracticeStorageKey());
	} catch (e) {}
}

function persistHints(pid, list) {
	if (!pid) return;
	try {
		uni.setStorageSync(hintCacheKey(pid), list);
	} catch (e) {}
}

function readCachedHints(pid) {
	if (!pid) return [];
	try {
		const saved = uni.getStorageSync(hintCacheKey(pid));
		return Array.isArray(saved) ? saved : [];
	} catch (e) {
		return [];
	}
}

function back() {
	goBackOr(() => uni.switchTab({ url: '/pages/learn/index' }));
}

function report() {
	openReport({ projectId: props.projectId, dayId: props.dayId, scope: 'day' });
}

function questionTypeLabel(t) {
	return {
		numeric: '数值计算',
		single: '单选题',
		multiple: '多选题',
		boolean: '判断题',
		fill: '填空题',
		short: '简答题',
		case: '案例分析',
		proof: '推导证明',
		code: '编程题',
		open: '开放作答'
	}[t] || '练习题';
}

function fillHint(q) {
	const count = Number(q?.slotCount || 0);
	if (Number.isInteger(count) && count > 1) {
		return `本题包含 ${count} 个空，请按顺序填写并用 | 分隔`;
	}
	const matches = String(q?.prompt || '').match(/（\s*）|\(\s*\)|_{2,}/g);
	if (matches && matches.length > 1) {
		return `本题包含 ${matches.length} 个空，请按顺序填写并用 | 分隔`;
	}
	return '请按要求填写答案，如有多空用 | 分隔';
}

function formatExpected(val) {
	if (Array.isArray(val)) return val.join(' | ');
	if (typeof val === 'boolean') return val ? '正确' : '错误';
	return String(val);
}

function hydratePaper(data) {
	paper.value = data;
	gradingStatus.value = String(data?.gradingStatus || '').toUpperCase();
	canRetryGrading.value = Boolean(data?.canRetry);
	reviewAttempts.value = Number(data?.reviewAttempts ?? 0);
	const hasGraded = Boolean(data?.result && gradingStatus.value !== 'REVIEW_PENDING');
	result.value = hasGraded ? data.result : null;
	practiceRevision.value = Number(data.practiceRevision ?? data.revision ?? 1);
	if (Array.isArray(data.hintHistory) && data.hintHistory.length) {
		shownHints.value = data.hintHistory.map((item, idx) => (
			typeof item === 'string'
				? { level: idx + 1, text: item }
				: { level: Number(item?.level || idx + 1), text: String(item?.text || '') }
		)).filter(h => h.text);
		hintsUsed.value = Math.max(Number(data.hints || 0), shownHints.value.length);
		persistHints(data.practiceId, shownHints.value);
	} else {
		hintsUsed.value = Number(data.hints || 0);
		shownHints.value = readCachedHints(data.practiceId);
	}
	values.value = data.questions.map((q, i) => {
		const raw = data.answers?.[i];
		if (q.questionType === 'fill') return Array.isArray(raw) ? raw.join('|') : (raw ?? '');
		if (q.questionType === 'boolean') return typeof raw === 'boolean' ? raw : null;
		return raw ?? '';
	});
	if (Array.isArray(data.attachmentIds) && data.attachmentIds.length) {
		attachmentIds.value = data.attachmentIds;
		attachmentHash.value = data.attachmentHash || '';
		photoConfirmed.value = Boolean(data.attachmentHash);
	}
	if (props.unitId && data.practiceId) {
		persistUnitPracticeId(data.practiceId);
		if (!historyIds.value.includes(data.practiceId)) historyIds.value.push(data.practiceId);
	}
	if (result.value) emit('submitted', result.value);
}

async function load(forceNew = false) {
	if (busy.value) return;
	busy.value = true;
	busyText.value = '正在加载题目…';
	err.value = '';
	skippedNotice.value = false;
	try {
		const { projectId, dayId, unitId } = props;
		let data = null;
		if (!unitId) {
			const existing = (await getDay({ projectId, dayId })).assessment;
			if (existing?.status === 'SKIPPED') {
				skippedNotice.value = true;
				return;
			}
			data = existing?.practiceId
				? await getV2Practice(existing.practiceId)
				: await createPractice({ projectId, dayId, scope: 'day', requestId: creation });
		} else {
			if (!forceNew) {
				let savedId = '';
				try {
					savedId = String(uni.getStorageSync(unitPracticeStorageKey()) || '').trim();
				} catch (e) {}
				if (savedId) {
					try {
						data = await getV2Practice(savedId);
					} catch (_) {
						clearPersistedUnitPracticeId();
						data = null;
					}
				}
			}
			if (!data) {
				const previousId = historyIds.value.length ? historyIds.value[historyIds.value.length - 1] : undefined;
				data = await createPractice({
					projectId,
					dayId,
					unitId,
					scope: 'unit',
					previousId,
					exclude: historyIds.value.slice(-20),
					requestId: creation
				});
			}
		}
		if (!data?.questions?.length) throw new Error('没有收到完整试题，请重试');
		hydratePaper(data);
	} catch (e) {
		err.value = e?.message || '题目加载失败，请重试';
		if (e?.code === 422 || e?.code === 502 || e?.code === 503) creation = key();
	} finally {
		busy.value = false;
		busyText.value = '';
	}
}

function chosen(i, k) {
	const v = values.value[i];
	return Array.isArray(v) ? v.includes(k) : v === k;
}

function choose(q, i, k) {
	if (result.value || isReviewPending.value || busy.value) return;
	if (q.questionType !== 'multiple') {
		values.value[i] = k;
		return;
	}
	const set = new Set(Array.isArray(values.value[i]) ? values.value[i] : []);
	if (set.has(k)) set.delete(k);
	else set.add(k);
	values.value[i] = [...set];
}

function buildAnswersPayload() {
	return paper.value.questions.map((q, i) => {
		const v = values.value[i];
		if (v === null || v === undefined) return null;
		if (q.questionType === 'boolean') return typeof v === 'boolean' ? v : null;
		if (Array.isArray(v)) return v.length ? v : null;
		const str = String(v).trim();
		if (!str.length) return null;
		if (q.questionType === 'fill') return str.split('|').map(s => s.trim());
		return str;
	});
}

async function requestNextHint() {
	if (!props.unitId || !paper.value?.practiceId || hintBusy.value || result.value) return;
	const nextLevel = hintsUsed.value + 1;
	if (nextLevel > 4) return;
	hintBusy.value = true;
	err.value = '';
	try {
		const res = await getHint({
			practiceId: paper.value.practiceId,
			level: nextLevel,
			practiceRevision: practiceRevision.value
		});
		if (res?.practiceRevision) practiceRevision.value = Number(res.practiceRevision);
		else practiceRevision.value += 1;
		hintsUsed.value = Number(res?.level || nextLevel);
		if (res?.text && !shownHints.value.some(h => h.level === hintsUsed.value)) {
			shownHints.value.push({ level: hintsUsed.value, text: res.text });
			persistHints(paper.value.practiceId, shownHints.value);
		}
	} catch (e) {
		err.value = e?.message || '获取提示失败，请重试';
	} finally {
		hintBusy.value = false;
	}
}

async function saveDraft() {
	if (!paper.value?.practiceId || savingDraft.value || busy.value || result.value) return;
	savingDraft.value = true;
	err.value = '';
	draftSavedHint.value = '';
	try {
		const answers = buildAnswersPayload();
		const res = await savePracticeAnswers({
			practiceId: paper.value.practiceId,
			answers,
			attachmentIds: photoConfirmed.value && attachmentIds.value.length ? attachmentIds.value : undefined,
			attachmentHash: photoConfirmed.value && attachmentHash.value ? attachmentHash.value : undefined,
			practiceRevision: practiceRevision.value
		});
		if (res?.practiceRevision) practiceRevision.value = Number(res.practiceRevision);
		else practiceRevision.value += 1;
		draftSavedHint.value = '✓ 已暂存当前作答，刷新或换端可继续作答';
	} catch (e) {
		err.value = e?.message || '暂存作答失败，请重试';
	} finally {
		savingDraft.value = false;
	}
}

async function pickPhotoAnswer() {
	if (!paper.value?.practiceId || photoBusy.value || busy.value || result.value) return;
	err.value = '';
	uni.chooseImage({
		count: 1,
		success: async (res) => {
			const file = res.tempFiles?.[0];
			const filePath = res.tempFilePaths?.[0] || file?.path;
			if (!filePath && !file) return;
			photoBusy.value = true;
			try {
				const uploaded = await uploadAgentMaterial({
					file: typeof File !== 'undefined' && file instanceof File ? file : undefined,
					filePath
				});
				const matId = uploaded?.data?.id || uploaded?.id;
				if (!matId) throw new Error('作答图片上传失败，请重试');
				let mat = uploaded?.data || uploaded;
				for (let i = 0; i < 30; i++) {
					if (mat?.status === 'READY' || mat?.status === 'FAILED') break;
					await new Promise(r => setTimeout(r, 1500));
					const poll = await getAgentMaterial(matId);
					mat = poll?.data || poll;
				}
				if (mat?.status !== 'READY') {
					throw new Error('作答图片识别未完成或无法读取，请重拍后重试');
				}
				// 调用后端 answers 接口触发预览与 attachmentHash 核对
				try {
					await savePracticeAnswers({
						practiceId: paper.value.practiceId,
						answers: buildAnswersPayload(),
						attachmentIds: [matId],
						practiceRevision: practiceRevision.value
					});
				} catch (verifyErr) {
					const preview = verifyErr?.data?.preview;
					if (verifyErr?.code === 422 && preview?.attachmentHash) {
						const ocrText = (preview.pages || [])
							.flatMap(p => (p.regions || []).map(r => r.text))
							.filter(Boolean)
							.join('\n');
						attachmentIds.value = [matId];
						attachmentHash.value = preview.attachmentHash;
						photoPreview.value = { text: ocrText || '（未提取到文字，请手动核对输入）' };
						photoConfirmed.value = false;
						return;
					}
					throw verifyErr;
				}
			} catch (e) {
				err.value = e?.message || '拍照识别失败，请重拍或直接输入答案';
			} finally {
				photoBusy.value = false;
			}
		},
		fail: (e) => {
			if (!String(e?.errMsg || '').includes('cancel')) {
				err.value = '选择图片失败，请重试';
			}
		}
	});
}

function confirmPhotoText() {
	if (!photoPreview.value) return;
	photoConfirmed.value = true;
	// 若当前题为空文本题，自动填入识别文本供用户微调
	const idx = paper.value?.questions?.findIndex((q, i) => !q.options?.length && q.questionType !== 'boolean' && !String(values.value[i] || '').trim());
	if (idx !== undefined && idx >= 0 && photoPreview.value.text) {
		values.value[idx] = photoPreview.value.text;
	}
	draftSavedHint.value = '已确认拍照识别内容，可继续微调后提交';
}

function clearPhoto() {
	photoPreview.value = null;
	photoConfirmed.value = false;
	attachmentIds.value = [];
	attachmentHash.value = '';
}

function again() {
	clearPersistedUnitPracticeId();
	paper.value = null;
	result.value = null;
	hintsUsed.value = 0;
	shownHints.value = [];
	draftSavedHint.value = '';
	clearPhoto();
	creation = key();
	last = '';
	load(true);
}

function applySubmitResponse(res) {
	if (res?.practiceRevision) practiceRevision.value = Number(res.practiceRevision);
	gradingStatus.value = String(res?.gradingStatus || '').toUpperCase();
	canRetryGrading.value = Boolean(res?.canRetry);
	reviewAttempts.value = Number(res?.reviewAttempts ?? reviewAttempts.value ?? 0);
	if (Array.isArray(res?.answers)) {
		values.value = (paper.value?.questions || []).map((q, i) => {
			const raw = res.answers[i];
			if (q.questionType === 'fill') return Array.isArray(raw) ? raw.join('|') : (raw ?? '');
			if (q.questionType === 'boolean') return typeof raw === 'boolean' ? raw : null;
			return raw ?? '';
		});
	}
	if (gradingStatus.value === 'REVIEW_PENDING' || (!res?.result && res?.state === 'IN_PROGRESS')) {
		result.value = null;
		return;
	}
	const finalResult = res?.result || res;
	result.value = finalResult;
	clearRequestCache();
	emit('submitted', finalResult);
}

async function syncAfterTimeout() {
	if (!paper.value?.practiceId) return false;
	try {
		const latest = await getV2Practice(paper.value.practiceId);
		if (latest?.questions?.length) {
			hydratePaper(latest);
			return true;
		}
	} catch (_) {}
	return false;
}

async function submit() {
	if (busy.value || result.value || isReviewPending.value) return;
	if (photoPreview.value && !photoConfirmed.value) {
		err.value = '请先确认拍照识别内容后再提交，或移除该图片';
		return;
	}
	const answers = buildAnswersPayload();
	if (answers.includes(null)) {
		const response = await uni.showModal({ title: '有题目未完成', content: '未答题将按零分计，仍要提交吗？' });
		if (!response.confirm) return;
	}
	busy.value = true;
	busyText.value = '正在提交批改…';
	err.value = '';
	try {
		const next = JSON.stringify({ answers, attachmentHash: attachmentHash.value });
		if (next !== last) {
			submission = key();
			last = next;
		}
		const res = await submitAnswer({
			practiceId: paper.value.practiceId,
			answers,
			usedHints: hintsUsed.value,
			practiceRevision: practiceRevision.value,
			attachmentIds: photoConfirmed.value && attachmentIds.value.length ? attachmentIds.value : undefined,
			attachmentHash: photoConfirmed.value && attachmentHash.value ? attachmentHash.value : undefined,
			requestId: submission
		});
		applySubmitResponse(res);
	} catch (e) {
		await syncAfterTimeout();
		if (!isReviewPending.value && !result.value) {
			err.value = e?.message || '提交批改失败，已保留你的作答，请重试';
		}
	} finally {
		busy.value = false;
		busyText.value = '';
	}
}

async function retryGrading() {
	if (busy.value || !paper.value?.practiceId || !isReviewPending.value || !canRetryGrading.value) return;
	busy.value = true;
	busyText.value = '正在重新评分…';
	err.value = '';
	try {
		const revKey = `${paper.value.practiceId}:${practiceRevision.value}`;
		if (revKey !== retryRevKey || !retrySubmission) {
			retrySubmission = key();
			retryRevKey = revKey;
		}
		const res = await submitAnswer({
			practiceId: paper.value.practiceId,
			practiceRevision: practiceRevision.value,
			requestId: retrySubmission,
			regradeOnly: true
		});
		applySubmitResponse(res);
	} catch (e) {
		await syncAfterTimeout();
		if (!result.value) {
			err.value = e?.message || '重新评分暂未完成，可稍后重试';
		}
	} finally {
		busy.value = false;
		busyText.value = '';
	}
}

onMounted(() => {
	if (!props.unitId) {
		load();
	} else {
		// 随堂练习：如果本单元已有未完成/已完成的实例，自动恢复，不丢失提示与作答
		try {
			const savedId = String(uni.getStorageSync(unitPracticeStorageKey()) || '').trim();
			if (savedId) load(false);
		} catch (e) {}
	}
});
</script>

<style scoped>
.paper { font-size: 30rpx; line-height: 1.75; overflow-wrap: anywhere; color: #202942; }
.full { max-width: 760px; margin: auto; padding: calc(var(--status-bar-height, 0px) + 36rpx) 30rpx 100rpx; }
.head { display: flex; justify-content: space-between; font-weight: 700; margin-bottom: 24rpx; }
.head-back { cursor: pointer; }
.mode-banner { background: rgba(31, 78, 67, 0.08); color: #1f4e43; padding: 14rpx 20rpx; border-radius: 16rpx; font-size: 24rpx; margin-bottom: 18rpx; }
.notice-card { background: #fff; padding: 28rpx; border-radius: 24rpx; margin: 18rpx 0; display: flex; flex-direction: column; gap: 12rpx; }
.notice-title { font-size: 32rpx; font-weight: 700; }
.notice-desc { font-size: 26rpx; color: #5b657a; }
.status-hint { display: block; font-size: 26rpx; color: #5b657a; padding: 12rpx 0; }
.question, .feedback, .hint-panel, .photo-card { background: #fff; padding: 24rpx; border-radius: 24rpx; margin: 18rpx 0; border: 1px solid #eceff5; }
.q-meta { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8rpx; }
.q-type { font-size: 22rpx; font-weight: 600; color: #1f4e43; background: rgba(31, 78, 67, 0.08); padding: 4rpx 12rpx; border-radius: 8rpx; }
.q-hint-tag { font-size: 22rpx; color: #9a6500; background: #fff4df; padding: 4rpx 12rpx; border-radius: 8rpx; }
.prompt, .feedback text { white-space: pre-wrap; display: block; }
.fill-tip { display: block; font-size: 23rpx; color: #6c7790; margin-top: 10rpx; }
textarea, .choice { box-sizing: border-box; width: 100%; margin-top: 16rpx; padding: 20rpx; border: 1px solid #dedfeb; border-radius: 18rpx; }
.bool-row { display: flex; gap: 16rpx; }
.bool-opt { flex: 1; text-align: center; font-weight: 600; }
.selected, .feedback { background: #eaf3ff; color: #304790; }
.fb-score { font-weight: 700; margin-bottom: 6rpx; }
.hint-panel { background: #fffaf0; border-color: #f1d8a7; }
.hint-panel-title { display: block; font-size: 24rpx; font-weight: 700; color: #9a6500; margin-bottom: 10rpx; }
.hint-item { margin-top: 8rpx; font-size: 26rpx; color: #4a3a18; }
.hint-lvl { font-weight: 700; }
.photo-card { background: #f8fafc; }
.photo-tip { display: block; font-size: 24rpx; color: #5b657a; margin-bottom: 10rpx; }
.photo-ocr-text { display: block; background: #fff; border: 1px solid #e2e8f0; border-radius: 14rpx; padding: 16rpx; font-size: 26rpx; white-space: pre-wrap; }
.photo-remove { font-size: 24rpx; color: #a02e24; cursor: pointer; }
.photo-ok { display: block; margin-top: 12rpx; font-size: 24rpx; color: #15803d; font-weight: 600; }
.draft-hint { display: block; font-size: 24rpx; color: #15803d; padding: 6rpx 4rpx; }
.action-group { display: flex; flex-direction: column; gap: 12rpx; margin-top: 16rpx; }
.sub-actions { display: flex; gap: 14rpx; }
.sub-actions button { flex: 1; margin-top: 0; }
.warn { color: #a02e24; background: #fff1f0; padding: 18rpx 22rpx; border-radius: 16rpx; margin: 14rpx 0; font-size: 26rpx; }
button { background: #1f4e43; color: #fff; border-radius: 22rpx; font-size: 28rpx; margin-top: 12rpx; }
.btn-secondary { background: #fff; color: #202942; border: 1px solid #d5dbe8; }
.fb-raw { font-size: 24rpx; color: #475569; margin-bottom: 4rpx; }
.fb-err { font-size: 24rpx; color: #b45309; margin-bottom: 4rpx; }
.fb-review { font-size: 24rpx; color: #1f4e43; margin-top: 6rpx; }
.appeal-wrap { margin-top: 12rpx; }
.btn-appeal { font-size: 24rpx; padding: 8rpx 20rpx; min-height: 34px; width: fit-content; }
.appeal-box { display: flex; flex-direction: column; gap: 10rpx; margin-top: 8rpx; }
.appeal-input { background: #fff; }
</style>
