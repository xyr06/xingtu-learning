<template>
	<view class="workspace">
		<view v-if="engine === 'native'" class="surface">
			<text class="heading">开始学习任务</text>
			<view class="options">
				<button v-for="item in availableModes" :key="item.value" :class="{ selected: mode === item.value }"
					@click="mode = item.value">{{ item.label }}</button>
			</view>
			<picker v-if="needsCourse" :range="courses" range-key="label" :value="courseIndex"
				@change="courseIndex = Number($event.detail.value)">
				<view class="field">{{ courses[courseIndex]?.label || '请选择课程资料' }} <text>▾</text></view>
			</picker>
			<picker v-if="needsTask" :range="tasks" range-key="label" :value="taskIndex"
				@change="taskId = tasks[Number($event.detail.value)]?.taskId">
				<view class="field">{{ tasks[taskIndex]?.label || '请选择已确认的阶段任务' }} <text>▾</text></view>
			</picker>
			<textarea v-if="needsMessage" v-model="message" class="question"
				:placeholder="messagePlaceholders[mode]" maxlength="2000" />
			<text v-if="modelStatus === 'NOT_CONFIGURED'" class="meta">
				星图模型服务尚未启用，请联系管理员。
			</text>
			<picker v-if="mode === 'learning_path'" mode="date" :value="pathStart"
				@change="pathStart = $event.detail.value">
				<view class="field">{{ pathStart || '从今天开始' }} <text>▾</text></view>
			</picker>
			<view v-if="mode === 'feedback_adjustment'" class="inputs">
				<text v-if="tasks[taskIndex]?.pathEndDate" class="meta adjustment-help">
					当前路径至 {{ tasks[taskIndex].pathEndDate }}
				</text>
				<label>工作日上限（分钟）<input v-model="weekdayMinutes" type="number" placeholder="可选" /></label>
				<label>周末上限（分钟）<input v-model="weekendMinutes" type="number" placeholder="可选" /></label>
				<picker mode="date" :value="adjustedEnd" @change="adjustedEnd = $event.detail.value">
					<view class="slot">学习结束日期</view>
					<view class="field">{{ adjustedEnd || '保留原结束日期' }} <text>▾</text></view>
				</picker>
				<picker mode="date" :value="reviewFrom" @change="reviewFrom = $event.detail.value">
					<view class="slot">移出复习的日期</view>
					<view class="field">{{ reviewFrom || '可选' }} <text>▾</text></view>
				</picker>
				<picker mode="date" :value="reviewTo" @change="reviewTo = $event.detail.value">
					<view class="slot">移入复习的日期</view>
					<view class="field">{{ reviewTo || '可选' }} <text>▾</text></view>
				</picker>
				<button v-if="adjustedEnd || reviewFrom || reviewTo" class="small"
					@click="adjustedEnd = ''; reviewFrom = ''; reviewTo = ''">清除所选日期</button>
				<text class="meta adjustment-help">全部留空时，按最近七天的完成记录建议时间上限。</text>
			</view>
			<button class="primary" :disabled="busy || !canStart" @click="startRun">提交任务</button>
		</view>
		<view v-else class="surface">
			<text class="heading">原生运行记录</text>
			<text class="meta" v-if="engine === 'legacy'">新任务在星图提交。可继续处理这里已有的原生任务。</text>
			<text class="meta" v-else>{{ capabilitiesUnavailable ? '暂时无法确认部署模式。' : '正在核对学习 Agent 的部署模式。' }}</text>
			<button v-if="capabilitiesUnavailable" class="small" @click="loadDirectories">重试加载</button>
		</view>
		<text v-if="actionError" class="surface error" role="alert">{{ actionError }}</text>


		<view v-if="run" class="surface">
			<view class="section-head">
				<text class="heading">{{ statusLabels[run.status] || run.status }}</text>
				<view class="run-actions">
					<button v-if="cancellable" class="small" :disabled="busy" @click="cancelRun">取消任务</button>
					<button class="small" :disabled="busy" @click="deleteRun">删除任务</button>
				</view>
			</view>
			<text v-if="run.error" class="error" role="alert">{{ errorMessage(run.error, run.result) }}</text>
			<text v-if="connectionNotice" class="meta">{{ connectionNotice }}</text>

			<view v-if="run.nextAction" class="followup">
				<text>{{ run.nextAction.prompt }}</text>
				<view v-for="field in run.nextAction.fields" :key="field" class="slot">
					<text>{{ slotLabels[field] }}</text>
					<picker v-if="field === 'courseId'" :range="courses" range-key="label" :value="inputCourseIndex"
						@change="inputCourseIndex = Number($event.detail.value)">
						<view class="field">{{ courses[inputCourseIndex]?.label || '请选择课程' }} ▾</view>
					</picker>
					<view v-else-if="field === 'mode'" class="options">
						<button v-for="item in inputModes" :key="item.value" :class="{ selected: slots.mode === item.value }"
							@click="slots.mode = item.value">{{ item.label }}</button>
					</view>
					<picker v-else-if="field === 'targetTaskId'" :range="tasks" range-key="label"
						@change="slots.targetTaskId = tasks[Number($event.detail.value)]?.taskId">
						<view class="field">{{ tasks.find(item => item.taskId === slots.targetTaskId)?.label || '请选择阶段任务' }} ▾</view>
					</picker>
					<picker v-else-if="field === 'deadline'" mode="date" :value="slots.deadline"
						@change="slots.deadline = $event.detail.value">
						<view class="field">{{ slots.deadline || '请选择截止日期' }} ▾</view>
					</picker>
					<input v-else v-model="slots[field]" :type="field === 'dailyMinutes' ? 'number' : 'text'"
						:maxlength="field === 'foundation' ? 50 : 240" :placeholder="slotPlaceholders[field]" />
				</view>
				<button class="primary" :disabled="busy || !canAnswer" @click="answerInput">提交补充信息</button>
			</view>

			<template v-if="draft">
				<view v-if="draft.mode === 'profile'" class="preview">
					<text>{{ draft.preview.courseName }} · {{ draft.preview.courseVersion }}</text>
					<text>目标 {{ draft.preview.learningGoal }}</text>
					<text>基础 {{ draft.preview.foundationLevel }}</text>
					<text>{{ draft.preview.availableTime }} · 截止 {{ draft.preview.deadline }}</text>
				</view>
				<view v-if="draft.preview.learningPath" class="preview">
					<text>{{ draft.preview.learningPath.startDate }} 至 {{ draft.preview.learningPath.endDate }}</text>
					<view v-for="marker in draft.preview.learningPath.milestones" :key="marker.clientKey" class="entry">
						<text>{{ marker.planDate }} · {{ marker.title }}</text>
						<text class="meta">{{ marker.target }}</text>
					</view>
				</view>
				<view v-if="draft.preview.changes" class="preview">
					<text v-if="draft.preview.previousEndDate && draft.preview.previousEndDate !== draft.preview.endDate">
						结束日期 {{ draft.preview.previousEndDate }} → {{ draft.preview.endDate }}
					</text>
					<text v-if="draft.preview.profileDeadline && draft.preview.endDate > draft.preview.profileDeadline" class="meta">
						新安排晚于画像目标日期 {{ draft.preview.profileDeadline }}
					</text>
					<text>记录中完成率为 0 的天数 {{ draft.preview.recordedIncompleteDays }}</text>
					<view v-for="(change, index) in draft.preview.changes" :key="`${change.date}-${index}`" class="entry">
						<text v-if="change.kind === 'MOVE'">{{ change.date }} → {{ change.targetDate }} · 移动</text>
						<text v-else>{{ change.date }} · {{ changeLabels[change.kind] }}
							{{ change.beforeMinutes }} → {{ change.afterMinutes }} 分钟</text>
						<text v-if="change.kind === 'MOVE'" class="meta">{{ change.taskTitle }} · {{ change.movedMinutes }} 分钟</text>
						<text class="meta">{{ change.reason }}</text>
					</view>
				</view>
				<view v-else-if="draft.preview.dailyPlans" class="preview">
					<view v-for="day in draft.preview.dailyPlans" :key="day.date" class="entry">
						<text>{{ day.date }} · {{ day.estimatedMinutes }} 分钟</text>
						<text>{{ day.knowledgePoint }}</text>
						<text v-for="task in day.tasks" :key="task.type" class="meta">{{ task.title }} · {{ task.estimatedMinutes }} 分钟</text>
					</view>
				</view>
				<button v-if="run.status === 'WAITING_CONFIRMATION'" class="primary" :disabled="busy" @click="confirmDraft">确认并导入</button>
			</template>
			<text v-if="run.result?.committed" class="answer">已写入正式学习记录。</text>
			<text v-if="run.result?.answer" class="answer">{{ run.result.answer }}</text>
			<view v-if="engine === 'native' && run.result?.suggestedModes?.length" class="options">
				<button v-for="suggestion in run.result.suggestedModes" :key="suggestion" :disabled="busy"
					@click="chooseSuggestedMode(suggestion)">{{ modeLabel(suggestion) }}</button>
			</view>
			<view v-if="run.result?.citations?.length" class="preview">
				<button class="small" @click="showSources = !showSources">
					{{ showSources ? '收起引用' : '展开引用' }}（{{ run.result.citations.length }}）
				</button>
				<view v-for="citation in showSources ? run.result.citations : []" :key="citation.sourceId" class="entry">
					<text>[{{ citation.index }}] {{ citation.title }}</text>
					<text class="meta">{{ citation.courseName }} · {{ citation.courseVersion }} · {{ citation.chapterTitle }}</text>
					<text>{{ citation.excerpt }}</text>
				</view>
			</view>

			<view class="trace">
				<text class="subheading">执行记录</text>
				<text v-if="run.historyCleared || trace?.historyCleared" class="meta">执行记录已超过保留期限。</text>
				<text v-else-if="trace" class="meta">
					累计 {{ duration(trace.elapsedMs) }} · {{ trace.attempts }} 次执行
					{{ trace.firstStageMs == null ? '' : ' · 首阶段 ' + duration(trace.firstStageMs) }}
					{{ trace.modelCalls == null ? '' : ' · ' + trace.modelCalls + ' 次模型调用尝试' }}
				</text>
				<view v-for="event in events" :key="event.eventSeq" class="event">
					<text>{{ eventTitle(event) }}</text>
					<text class="meta">{{ formatTime(event.timestamp) }}</text>
				</view>
			</view>
		</view>

		<view v-if="history.length" class="surface">
			<text class="heading">最近任务</text>
			<button v-for="item in history" :key="item.runId" class="history-row" :disabled="busy"
				@click="showRun(item.runId)">
				<text>{{ modeLabel(item.mode) }} · {{ statusLabels[item.status] || item.status }}</text>
				<text class="meta">{{ formatTime(item.createdAt) }}</text>
			</button>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onHide, onLoad, onShow, onUnload } from '@dcloudio/uni-app';
import {
	answerAgentInputApi, cancelAgentRunApi, confirmAgentDraftApi, createAgentRunApi, deleteAgentRunApi, getAgentRunApi,
	getAgentCapabilitiesApi, getAgentTimelineApi, getChatCoursesApi, listAgentRunsApi, streamAgentEvents
} from '@/api/agent.js';
import { getStageTasksApi } from '@/api/task.js';
import { BASE_URL } from '@/config/runtime.js';

const specificModes = [
	{ value: 'learning_qa', label: '课程答疑' }, { value: 'profile', label: '创建画像' },
	{ value: 'learning_path', label: '学习路径' }, { value: 'daily_plan', label: '每日计划' },
	{ value: 'feedback_adjustment', label: '反馈调整' }, { value: 'chat', label: '普通交流' }
];
const modes = [...specificModes, { value: 'auto', label: '自动选择' }];
const modeLabel = (value) => modes.find((item) => item.value === value)?.label || value;
const statusLabels = {
	QUEUED: '等待执行', RUNNING: '正在执行', WAITING_INPUT: '等待补充', WAITING_CONFIRMATION: '待确认草稿',
	SUCCEEDED: '已完成', FAILED: '执行失败', CANCELLED: '已取消', EXPIRED: '已过期'
};
const stageLabels = {
	RETRIEVING: '检索课程资料', GENERATING: '根据资料整理答案', VERIFYING: '独立核验证据',
	REVISING: '修订候选答案', PLANNING: '核对约束并生成草稿', GUIDANCE: '提供使用说明'
};
const eventLabels = {
	'run.accepted': '已受理', 'input.required': '发出追问', 'input.accepted': '已接收补充信息',
	'run.started': '开始执行', 'run.recovered': '恢复执行', 'draft.ready': '草稿待确认',
	'run.completed': '任务完成', 'run.failed': '执行失败', 'run.cancelled': '已取消', 'run.expired': '已过期'
};
const slotLabels = { mode: '任务类型', targetTaskId: '阶段任务', courseId: '课程资料', goal: '学习目标',
	foundation: '当前基础', deadline: '截止日期', dailyMinutes: '每天可学习分钟数' };
const slotPlaceholders = { goal: '例如 复习传输层重点', foundation: '例如 基础一般', dailyMinutes: '5 至 240' };
const messagePlaceholders = {
	learning_qa: '输入需要查证的课程问题', auto: '描述你想完成的学习任务', chat: '例如 我该从哪里开始'
};
const mode = ref('learning_qa');
const message = ref('');
const courses = ref([]);
const tasks = ref([]);
const history = ref([]);
const modelStatus = ref('');
const engine = ref(null);
const offeredModes = ref(null);
const availableModes = computed(() => modes.filter(item => offeredModes.value
	? offeredModes.value.includes(item.value) : item.value !== 'chat'));
const inputModes = computed(() => engine.value === 'native'
	? availableModes.value.filter(item => item.value !== 'auto') : specificModes);
const capabilitiesUnavailable = ref(false);
const courseIndex = ref(0);
const taskId = ref(null);
const taskIndex = computed(() => taskId.value
	? tasks.value.findIndex(task => task.taskId === taskId.value) : 0);
const pathStart = ref('');
const weekdayMinutes = ref('');
const weekendMinutes = ref('');
const adjustedEnd = ref('');
const reviewFrom = ref('');
const reviewTo = ref('');
const changeLabels = { KEEP: '保留', SHRINK: '缩减', ADD: '新增' };
const run = ref(null);
const slots = ref({});
const inputCourseIndex = ref(0);
const events = ref([]);
const trace = ref(null);
const busy = ref(false);
const actionError = ref('');
const connectionNotice = ref('');
const showSources = ref(false);
const draft = computed(() => run.value?.result?.draft);
const needsCourse = computed(() => ['learning_qa', 'profile'].includes(mode.value));
const needsTask = computed(() => ['learning_path', 'daily_plan', 'feedback_adjustment'].includes(mode.value));
const needsMessage = computed(() => !!messagePlaceholders[mode.value]);
const active = computed(() => ['QUEUED', 'RUNNING'].includes(run.value?.status));
const cancellable = computed(() => active.value || ['WAITING_INPUT', 'WAITING_CONFIRMATION'].includes(run.value?.status));
const canStart = computed(() => {
	if (engine.value !== 'native') return false;
	if (mode.value === 'learning_qa') return !!courses.value[courseIndex.value] && !!message.value.trim();
	if (needsMessage.value) return !!message.value.trim();
	if (mode.value === 'profile') return !!courses.value[courseIndex.value];
	return !!tasks.value[taskIndex.value];
});
const canAnswer = computed(() => run.value?.nextAction?.fields?.every(field => field === 'courseId'
	? !!courses.value[inputCourseIndex.value] : !!String(slots.value[field] ?? '').trim()));

let sessionId;
let ticket = 0;
let historyRevision = 0;
let controller;
let timer;
let rememberedRequest;
const historyKey = () => {
	const owner = uni.getStorageSync('userId');
	return owner ? `agent-run:${BASE_URL}:${owner}` : null;
};
const formatTime = (time) => time ? new Date(time).toLocaleString('zh-CN', { hour12: false }) : '';
const duration = (ms) => ms >= 1000 ? `${(ms / 1000).toFixed(1)} 秒` : `${ms} 毫秒`;
const errorMessage = (code, result) => result?.message || ({
	MODEL_NOT_CONFIGURED: '星图模型服务尚未启用，请联系管理员。',
	MODEL_UNAUTHORIZED: '星图模型服务认证失败，请联系管理员。',
	MODEL_RATE_LIMITED: '模型服务限流，请稍后重试。',
	MODEL_UNREACHABLE: '暂时无法连接星图模型服务，请稍后重试。',
	INVALID_MODEL_RESPONSE: '模型返回的格式无效，本次答案没有发布。',
	DEADLINE_EXCEEDED: '本次任务超过执行时限，已停止。',
	COURSE_UNAVAILABLE: '课程资料已下架或不在当前目录。',
	RECOVERY_BUDGET_EXCEEDED: '任务已达到可恢复次数上限。'
})[code] || `执行中止（${code}）`;
const eventTitle = (event) => event.type === 'step.started'
	? (stageLabels[event.payload?.stage] || event.payload?.stage)
	: (eventLabels[event.type] || event.type);

function stopFollowing() {
	ticket++;
	clearTimeout(timer);
	controller?.abort();
	controller = undefined;
}

function display(next) {
	if (run.value?.runId === next.runId && next.version < run.value.version) return;
	if (next.nextAction?.questionId !== run.value?.nextAction?.questionId) slots.value = {};
	run.value = next;
	history.value = withSelectedRunStatus(history.value);
	const key = historyKey();
	if (key) uni.setStorageSync(key, next.runId);
}

function withSelectedRunStatus(items) {
	const selected = run.value;
	return selected ? items.map(item => item.runId === selected.runId ? { ...item, status: selected.status } : item) : items;
}

async function loadDirectories() {
	const revision = ++historyRevision;
	const [c, t, h, capability] = await Promise.allSettled([
		getChatCoursesApi(), getStageTasksApi(), listAgentRunsApi(), getAgentCapabilitiesApi()
	]);
	if (c.status === 'fulfilled') {
		courses.value = (c.value.data || []).map(item => ({ ...item, label: `${item.courseName} · ${item.courseVersion}` }));
	}
	if (t.status === 'fulfilled') {
		tasks.value = (t.value.data || []).filter(item => item.status === 'active').map(item => ({
			...item, label: item.title || item.courseName || item.taskId
		}));
	}
	if (revision === historyRevision && h.status === 'fulfilled') history.value = withSelectedRunStatus(h.value.data || []);
	const settings = capability.status === 'fulfilled' ? capability.value.data : null;
	engine.value = ['native', 'legacy'].includes(settings?.engine) ? settings.engine : null;
	offeredModes.value = Array.isArray(settings?.modes) ? settings.modes : null;
	if (engine.value === 'native' && !availableModes.value.some(item => item.value === mode.value)) {
		mode.value = availableModes.value[0]?.value ?? 'learning_qa';
	}
	capabilitiesUnavailable.value = !engine.value;
	modelStatus.value = settings?.modelStatus || '';
}

function addEvents(incoming) {
	const known = new Set(events.value.map(event => event.eventSeq));
	events.value = [...events.value, ...incoming.filter(event => !known.has(event.eventSeq))]
		.sort((left, right) => left.eventSeq - right.eventSeq);
}

async function refresh(id, turn) {
	const cursor = events.value.at(-1)?.eventSeq || 0;
	const [state, timeline] = await Promise.all([getAgentRunApi(id), getAgentTimelineApi(id, cursor)]);
	if (turn !== ticket) return;
	display(state.data);
	trace.value = timeline.data;
	if (state.data.historyCleared || timeline.data.historyCleared) {
		events.value = [];
	} else {
		addEvents(timeline.data.events || []);
	}
	connectionNotice.value = '';
}

async function follow(id, turn) {
	try {
		await refresh(id, turn);
		if (turn !== ticket || !active.value) return;
		if (typeof AbortController === 'function') {
			controller = new AbortController();
			await streamAgentEvents(id, events.value.at(-1)?.eventSeq || 0, controller.signal, event => {
				if (turn !== ticket || event.runId !== id) return;
				addEvents([event]);
				if (event.type === 'run.started' && run.value?.status === 'QUEUED') {
					run.value = { ...run.value, status: 'RUNNING' };
				}
			});
		}
		if (turn === ticket) timer = setTimeout(() => follow(id, turn), 1000);
	} catch (error) {
		if (turn !== ticket) return;
		if (error?.code === 404) {
			forgetRun(id);
			actionError.value = '任务已不存在。';
			return;
		}
		connectionNotice.value = '连接暂时中断，正在从最近事件继续。';
		timer = setTimeout(() => follow(id, turn), 3000);
	}
}

function showRun(id, known) {
	stopFollowing();
	actionError.value = '';
	if (run.value?.runId !== id) {
		run.value = null;
		events.value = [];
		trace.value = null;
		showSources.value = false;
	}
	if (known) display(known);
	follow(id, ticket);
}

async function perform(action) {
	if (busy.value) return;
	busy.value = true;
	actionError.value = '';
	try {
		const response = await action();
		showRun(response.data.runId, response.data);
		loadDirectories();
		return true;
	} catch (error) {

		actionError.value = error?.message || '操作失败，请重试。';
		return false;
	} finally {
		busy.value = false;
	}
}

function minutes(value) {
	if (!String(value).trim()) return undefined;
	const number = Number(value);
	if (!Number.isInteger(number) || number < 5 || number > 240) throw new Error('分钟数须为 5 至 240 的整数。');
	return number;
}

function startRun() {
	return perform(async () => {
		const body = {
			mode: mode.value, message: needsMessage.value ? message.value.trim() : modeLabel(mode.value),
			...(sessionId ? { sessionId } : {}),
			...(needsCourse.value ? { courseId: courses.value[courseIndex.value]?.id } : {}),
			...(needsTask.value ? { targetTaskId: tasks.value[taskIndex.value]?.taskId } : {})
		};
		if (mode.value === 'learning_path' && pathStart.value) body.planning = { startDate: pathStart.value };
		if (mode.value === 'feedback_adjustment') {
			if (!!reviewFrom.value !== !!reviewTo.value) throw new Error('移动复习任务时，请填写移出和移入日期。');
			if (reviewFrom.value && reviewTo.value <= reviewFrom.value) throw new Error('移入日期须晚于移出日期。');
			body.planning = {
				dailyMinutes: minutes(weekdayMinutes.value), weekendMinutes: minutes(weekendMinutes.value),
				deadline: adjustedEnd.value || undefined,
				reviewMove: reviewFrom.value ? { from: reviewFrom.value, to: reviewTo.value } : undefined
			};
		}
		const serialized = JSON.stringify(body);
		if (rememberedRequest?.serialized !== serialized) {
			rememberedRequest = { serialized, id: `run-${Date.now()}-${Math.random().toString(36).slice(2)}` };
		}
		try {
			const response = await createAgentRunApi({ ...body, clientRequestId: rememberedRequest.id });
			rememberedRequest = undefined;
			if (needsMessage.value && message.value.trim() === body.message) message.value = '';
			return response;
		} catch (error) {
			if (error?.code === 410) rememberedRequest = undefined;
			throw error;
		}
	});
}

function answerInput() {
	return perform(() => {
		const waiting = run.value;
		const fields = waiting.nextAction.fields;
		const planning = Object.fromEntries(fields.filter(field => !['courseId', 'mode', 'targetTaskId'].includes(field))
			.map(field => [field, field === 'dailyMinutes' ? minutes(slots.value[field]) : String(slots.value[field]).trim()]));
		return answerAgentInputApi(waiting.runId, { questionId: waiting.nextAction.questionId, expectedVersion: waiting.version,
			courseId: fields.includes('courseId') ? courses.value[inputCourseIndex.value].id : undefined,
			mode: fields.includes('mode') ? slots.value.mode : undefined,
			targetTaskId: fields.includes('targetTaskId') ? slots.value.targetTaskId : undefined,
			planning: Object.keys(planning).length ? planning : undefined });
	});
}

function confirmDraft() {
	const { draftId, draftVersion, baseVersion } = draft.value;
	return perform(() => confirmAgentDraftApi(run.value.runId, { draftId, draftVersion, baseVersion }));
}

function cancelRun() {
	return perform(() => cancelAgentRunApi(run.value.runId));
}

function chooseSuggestedMode(suggestion) {
	mode.value = suggestion;
	message.value = '';
	uni.pageScrollTo({ scrollTop: 0, duration: 200 });
}

function forgetRun(id) {
	historyRevision++;
	history.value = history.value.filter(item => item.runId !== id);
	const key = historyKey();
	if (key && uni.getStorageSync(key) === id) uni.removeStorageSync(key);
	stopFollowing();
	run.value = null;
	slots.value = {};
	events.value = [];
	trace.value = null;
	showSources.value = false;
	connectionNotice.value = '';
	loadDirectories();
}

async function deleteRun() {
	if (busy.value || !run.value) return;
	const id = run.value.runId;
	busy.value = true;
	actionError.value = '';
	try {
		const { confirm } = await uni.showModal({
			title: '删除任务',
			content: '此操作会停止任务并删除输入、结果和执行记录。已确认的学习计划仍可在阶段任务中查看。',
			confirmText: '删除'
		});
		if (!confirm) return;
		await deleteAgentRunApi(id);
		forgetRun(id);
		uni.showToast({ title: '任务已删除', icon: 'success' });
	} catch (error) {
		if (error?.code === 404) forgetRun(id);
		else actionError.value = error?.message || '删除失败，请重试。';
	} finally {
		busy.value = false;
	}
}

onLoad((options) => {
	sessionId = options?.sessionId || null;
	if (modes.some(item => item.value === options?.mode)) mode.value = options.mode;
	taskId.value = options?.taskId || null;
});
onShow(() => {
	loadDirectories();
	const key = historyKey();
	const last = run.value?.runId || (key ? uni.getStorageSync(key) : null);
	if (last) showRun(last);
});
onHide(stopFollowing);
onUnload(stopFollowing);
</script>

<style scoped lang="scss">
.workspace { min-height: 100vh; background: #eef3f9; padding: 26rpx; box-sizing: border-box; color: #142945; }
.surface { margin: 0 auto 22rpx; max-width: 900rpx; padding: 28rpx; background: #fff; border: 1px solid #d7e2ee; border-radius: 20rpx; }
.heading { display: block; font-size: 36rpx; font-weight: 700; }
.subheading { display: block; font-size: 30rpx; font-weight: 700; }
.section-head, .event, .field, .history-row { display: flex; align-items: center; justify-content: space-between; gap: 16rpx; }
.run-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 12rpx; }
.options { display: flex; flex-wrap: wrap; gap: 10rpx; margin: 20rpx 0; }
.options button, .small { margin: 0; line-height: 58rpx; font-size: 24rpx; padding: 0 18rpx; border-radius: 12rpx; color: #244782; background: #edf3ff; }
.options button.selected, .primary { background: #254b91; color: #fff; }
.primary { margin: 20rpx 0 0; font-size: 28rpx; line-height: 70rpx; border-radius: 12rpx; }
.field, .question, input { box-sizing: border-box; padding: 14rpx; margin: 12rpx 0; border-radius: 12rpx; background: #f1f5fa; color: #142945; }
.question { width: 100%; height: 130rpx; }
input { min-height: 65rpx; }
.inputs { display: grid; grid-template-columns: repeat(auto-fit,minmax(200rpx,1fr)); gap: 14rpx; }
.inputs label, .slot { color: #3f5473; font-size: 26rpx; }
.adjustment-help { grid-column: 1 / -1; }
.error { display: block; color: #9b2532; margin-top: 18rpx; }
.meta { font-size: 22rpx; color: #516987; }
.followup, .preview, .trace { margin: 22rpx 0 0; display: grid; gap: 10rpx; }
.entry { padding: 12rpx 0; display: grid; gap: 4rpx; border-bottom: 1px solid #dde7f1; }
.event { padding: 9rpx 0; }
.answer { display: block; margin: 20rpx 0 0; line-height: 1.7; white-space: pre-wrap; }
.history-row { width: 100%; margin: 14rpx 0 0; padding: 12rpx; border-radius: 12rpx; background: #f1f5fa; line-height: 1.5; text-align: left; font-size: 26rpx; color: #142945; }
</style>
