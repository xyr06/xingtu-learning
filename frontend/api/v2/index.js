// 星图前端 v2 数据适配层：
// - 真实用户模式（live）彻底杜绝样例回退与假成功：能力未开放时明确抛 unavailable，异常抛真实错误，缺参数抛 missing_param。
// - 开发演示模式（仅 DEV 构建且显式 ds=mock）隔离在显式分支内。
// - 严格对齐后端 ProjectController.java / AgentMaterialController.java 真实接口契约。

import request, { BASE_URL } from '@/api/request.js';
import { V2_CAPABILITIES } from './capabilities.js';
import { getQueryFlags, isDevMockMode } from '@/utils/dataSource.js';
import { onAccountScopeReset } from '@/utils/accountScope.js';
import { OLS_DAY_META, getMockUnit, getMockPracticeVariant } from './mock/lesson-ols.js';
import { MOCK_PROJECTS, MOCK_PATH, MOCK_CALENDAR, MOCK_KNOWLEDGE, MOCK_REPORT, MOCK_ARTICLES } from './mock/projects.js';
import { buildInitialDrafts } from './mock/drafts.js';
import { loadLegacyDay } from './legacy.js';
import { expandRules } from '@/utils/calendar.js';
import { isValidPdfBuffer, sanitizeExportFileName } from '@/utils/mistakeExport.js';

const delay = (ms = 120) => new Promise(resolve => setTimeout(resolve, ms));
const clone = (v) => JSON.parse(JSON.stringify(v));
const V2_HEADERS = Object.freeze({ 'X-Xingtu-Version': '2' });

// 仅开发演示模式使用的内存状态；退出登录/切换账号时清空
let mockDraftStore = buildInitialDrafts();
const mockUnitStatus = new Map();
const mockPracticeAttempts = new Map();

export function resetV2MemoryState() {
	mockDraftStore = buildInitialDrafts();
	mockUnitStatus.clear();
	mockPracticeAttempts.clear();
}

onAccountScopeReset(resetV2MemoryState);

function makeRequestId(prefix = 'rq') {
	return `${prefix}-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 7)}`;
}

function cleanId(v) {
	if (v === null || v === undefined) return '';
	const s = String(v).trim();
	return s === 'undefined' || s === 'null' ? '' : s;
}

export function createUnavailableError(feature, customMessage) {
	const err = new Error(customMessage || '该功能当前服务暂未开放，请稍后再试。');
	err.code = 501;
	err.kind = 'unavailable';
	err.unavailable = true;
	err.feature = feature;
	return err;
}

export function createMissingParamError(message) {
	const err = new Error(message || '缺少必要参数，请返回上一页重新进入。');
	err.code = 400;
	err.kind = 'missing_param';
	return err;
}

export function createInvalidResponseError(feature) {
	const err = new Error('服务端返回数据结构异常，请稍后重试。');
	err.code = 502;
	err.kind = 'invalid_response';
	err.feature = feature;
	return err;
}

export function normalizeApiError(err, fallbackMsg = '请求失败，请稍后重试。') {
	if (!err) {
		const e = new Error(fallbackMsg);
		e.code = 500;
		e.kind = 'error';
		return e;
	}
	if (err instanceof Error && err.kind) return err;

	const code = Number(err.code || err.statusCode || err.status || 0);
	const message = err.message || err.errMsg || fallbackMsg;
	const normalized = new Error(message);
	normalized.code = code || 500;
	normalized.data = err.data;
	normalized.reason = err.reason || err.data?.reason || '';
	normalized.recovery = err.recovery || err.data?.recovery || '';
	normalized.latest = err.latest || err.data?.latest || null;
	normalized.deficitMinutes = err.deficitMinutes ?? err.data?.deficitMinutes ?? err.data?.minuteDifference;
	normalized.conflictDates = err.conflictDates || err.data?.conflictDates || err.data?.affected || [];

	if (code === 401) normalized.kind = 'unauthorized';
	else if (code === 403) normalized.kind = 'forbidden';
	else if (code === 404) normalized.kind = 'not_found';
	else if (code === 409) normalized.kind = 'conflict';
	else if (code === 422) normalized.kind = 'unprocessable';
	else if (code === 501) {
		normalized.kind = 'unavailable';
		normalized.unavailable = true;
	} else normalized.kind = 'error';
	return normalized;
}

function checkInjectedFailure(feature, opts = {}) {
	if (!isDevMockMode(opts)) return;
	const flags = getQueryFlags(opts);
	if (!flags.fail) return;
	if (flags.fail === feature || flags.fail === 'all') {
		const err = new Error('网络或服务暂时不可用，请稍后重试。');
		err.code = 503;
		err.kind = 'error';
		throw err;
	}
	if (flags.fail === '409' && (feature === 'confirmDraft' || feature === 'drafts')) {
		const err = new Error('计划已更新，请查看最新变更后再确认。');
		err.code = 409;
		err.kind = 'conflict';
		err.latest = {
			version: 4,
			changes: [
				'12 月 25 日请假已由对话同步排除，有效学习日更新为 15 天',
				'总预算重算为 1470 分钟（原草稿 1590 分钟）'
			]
		};
		throw err;
	}
	if (flags.fail === '422' && (feature === 'confirmDraft' || feature === 'drafts')) {
		const err = new Error('可用时间不足以覆盖全部必学内容：12 月 14 日–18 日缺口 180 分钟，请选择精简范围或延长周期。');
		err.code = 422;
		err.kind = 'unprocessable';
		err.deficitMinutes = 180;
		err.conflictDates = ['2026-12-14', '2026-12-15', '2026-12-16', '2026-12-17', '2026-12-18'];
		throw err;
	}
}

const STATUS_LABELS = {
	PROFILING: '完善画像中',
	PLANNING: '每日计划生成中',
	LEGACY: '历史项目',
	ACTIVE: '进行中',
	COMPLETED: '已完成',
	PAUSED: '已暂停',
	ARCHIVED: '已归档',
	DRAFT: '待确认',
	PROFILE_REVIEW: '画像待确认',
	MATERIALS: '待选资料',
	PATH_REVIEW: '路径待确认',
	PLAN_REVIEW: '计划待确认',
	DESIGNING: '规划生成中'
};

export function classifyProjectFilterGroup(status) {
	const upper = String(status || '').toUpperCase();
	if (upper === 'ACTIVE' || upper === 'LEGACY') return upper;
	if (upper === 'COMPLETED') return 'COMPLETED';
	if (upper === 'PAUSED' || upper === 'ARCHIVED') return 'PAUSED';
	return 'DRAFT';
}

export function adaptProjectView(raw = {}) {
	const status = String(raw.status || 'DRAFT').toUpperCase();
	const filterGroup = classifyProjectFilterGroup(status);
	const pending = raw.pending && typeof raw.pending === 'object' ? raw.pending : null;
	const hasTodayPlan = typeof raw.todayMinutesPlanned === 'number' && Number.isFinite(raw.todayMinutesPlanned);
	const hasOverallProgress = typeof raw.overallProgress === 'number' && Number.isFinite(raw.overallProgress);
	return {
		...raw,
		projectId: cleanId(raw.projectId || raw.id),
		title: raw.title || '未命名学习项目',
		status,
		filterGroup,
		statusLabel: STATUS_LABELS[status] || '学习项目',
		goal: raw.goal || '',
		stageTitle: raw.stageTitle || '',
		dayIndex: typeof raw.dayIndex === 'number' ? raw.dayIndex : null,
		totalDays: typeof raw.totalDays === 'number' ? raw.totalDays : null,
		overallProgress: hasOverallProgress ? raw.overallProgress : null,
		todayMinutesPlanned: hasTodayPlan ? raw.todayMinutesPlanned : null,
		todayMinutesDone: typeof raw.todayMinutesDone === 'number' ? raw.todayMinutesDone : null,
		todaySecondsDone: typeof raw.todaySecondsDone === 'number' ? raw.todaySecondsDone : null,
		todayCompletedUnits: typeof raw.todayCompletedUnits === 'number' ? raw.todayCompletedUnits : null,
		todayTotalUnits: typeof raw.todayTotalUnits === 'number' ? raw.todayTotalUnits : null,
		todayDayId: cleanId(raw.todayDayId || raw.dayId),
		todayDate: raw.todayDate || '',
		draftId: cleanId(pending?.draftId || raw.draftId),
		draftKind: cleanId(pending?.kind || raw.draftKind),
		pendingContentHash: cleanId(pending?.contentHash || raw.contentHash),
		version: typeof raw.version === 'number' ? raw.version : (typeof raw.revision === 'number' ? raw.revision : null)
	};
}

export async function getToday(opts = {}) {
	if (!isDevMockMode(opts)) {
		if (!V2_CAPABILITIES.today) {
			throw createUnavailableError('today', '新版今日学习汇总暂未开放，请稍后再试。');
		}
		try {
			const res = await request({ url: '/v2/today', method: 'GET', cache: false, hideToast: true });
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('today');
			const projects = Array.isArray(res.data.projects) ? res.data.projects.map(adaptProjectView) : [];
			return { ...res.data, projects };
		} catch (err) {
			throw normalizeApiError(err, '今日学习汇总读取失败，请重试。');
		}
	}

	checkInjectedFailure('today', opts);
	const flags = getQueryFlags(opts);
	if (flags.empty) {
		return {
			date: '2026-12-14',
			projects: [],
			totalMinutesPlanned: 0,
			totalMinutesDone: 0,
			continueItem: null,
			dueReviewCount: 0,
			mistakeCount: 0,
			articles: MOCK_ARTICLES,
			__sample: true
		};
	}

	await delay(120);
	const activeProjects = MOCK_PROJECTS.filter(p => p.status === 'ACTIVE').map(adaptProjectView);
	const totalMinutesPlanned = activeProjects.reduce((s, p) => s + (p.todayMinutesPlanned || 0), 0);
	const totalMinutesDone = activeProjects.reduce((s, p) => s + (p.todayMinutesDone || 0), 0);

	if (flags.state === 'completed') {
		return {
			date: '2026-12-14',
			allCompleted: true,
			projects: activeProjects.map(p => ({ ...p, todayMinutesDone: p.todayMinutesPlanned, todayCompletedUnits: p.todayTotalUnits })),
			totalMinutesPlanned,
			totalMinutesDone: totalMinutesPlanned,
			continueItem: null,
			tomorrowPreview: '明日安排：区间估计与单个系数 t 检验 · 计划 180 分钟',
			dueReviewCount: 2,
			mistakeCount: 2,
			articles: MOCK_ARTICLES,
			__sample: true
		};
	}

	return {
		date: '2026-12-14',
		allCompleted: false,
		projects: clone(activeProjects),
		totalMinutesPlanned,
		totalMinutesDone,
		continueItem: {
			projectId: 'metrics',
			projectTitle: '计量经济学',
			dayId: 'd4',
			dayIndex: 4,
			unitId: 'u3',
			unitTitle: '多元回归模型',
			unitOrdinal: 3,
			totalUnits: 6,
			minutes: 25
		},
		dueReviewCount: 3,
		mistakeCount: 5,
		articles: clone(MOCK_ARTICLES),
		__sample: true
	};
}

export async function listProjects(opts = {}) {
	if (!isDevMockMode(opts)) {
		if (!V2_CAPABILITIES.projects) {
			throw createUnavailableError('projects', '学习项目空间暂未开放，当前请从首页查看既有学习计划或前往星图对话。');
		}
		try {
			const query = opts?.cursor ? { cursor: opts.cursor } : {};
			const res = await request({ url: '/v2/projects', method: 'GET', data: query, cache: false, hideToast: true });
			if (!res?.data || !Array.isArray(res.data.items)) {
				throw createInvalidResponseError('projects');
			}
			return {
				items: res.data.items.map(adaptProjectView),
				cursor: cleanId(res.data.cursor)
			};
		} catch (err) {
			throw normalizeApiError(err, '学习项目列表读取失败，请重试。');
		}
	}

	checkInjectedFailure('projects', opts);
	const flags = getQueryFlags(opts);
	if (flags.empty) return { items: [], cursor: '', __sample: true };

	await delay(120);
	return { items: clone(MOCK_PROJECTS).map(adaptProjectView), cursor: '', __sample: true };
}

export async function getProject(projectId, opts = {}) {
	const pid = cleanId(projectId);
	if (!isDevMockMode(opts)) {
		if (!pid) throw createMissingParamError('缺少学习项目编号，请返回学习中心重新选择。');
		if (!V2_CAPABILITIES.project) {
			throw createUnavailableError('project', '学习项目详情暂未开放，请稍后再试。');
		}
		try {
			const res = await request({ url: `/v2/projects/${encodeURIComponent(pid)}`, method: 'GET', cache: false, hideToast: true });
			if (!res?.data || typeof res.data !== 'object' || !cleanId(res.data.projectId || res.data.id)) {
				throw createInvalidResponseError('project');
			}
			return adaptProjectView(res.data);
		} catch (err) {
			throw normalizeApiError(err, '学习项目详情读取失败，请重试。');
		}
	}

	checkInjectedFailure('project', opts);
	await delay(120);
	const found = MOCK_PROJECTS.find(p => p.projectId === pid) || MOCK_PROJECTS[0];
	return { ...adaptProjectView(clone(found)), __sample: true };
}

export async function changeProjectLifecycle({ projectId, action, title, expectedVersion, requestId } = {}, opts = {}) {
	const pid = cleanId(projectId);
	if (!pid) throw createMissingParamError('缺少学习项目编号。');
	if (!isDevMockMode(opts)) {
		if (!V2_CAPABILITIES.project) {
			throw createUnavailableError('project', '项目状态变更暂未开放，请稍后再试。');
		}
		try {
			const body = {
				action,
				expectedVersion,
				requestId: requestId || makeRequestId('life')
			};
			if (title) body.title = title;
			const res = await request({
				url: `/v2/projects/${encodeURIComponent(pid)}/lifecycle`,
				method: 'POST',
				data: body,
				hideToast: true
			});
			return res?.data || {};
		} catch (err) {
			throw normalizeApiError(err, '项目状态更新失败，请重试。');
		}
	}
	await delay(150);
	return { ok: true, projectId: pid, action, __sample: true };
}

export async function getDay(params = {}, opts = {}) {
	const mergedOpts = { ...opts, ...params };
	if (!isDevMockMode(mergedOpts)) {
		const dayId = cleanId(params.dayId);
		const hasLegacyKey = Boolean(cleanId(params.profileId) || cleanId(params.dailyPlanId) || cleanId(params.date));

		if (V2_CAPABILITIES.day && dayId) {
			try {
				const res = await request({ url: `/v2/days/${encodeURIComponent(dayId)}`, method: 'GET', cache: false, hideToast: true });
				if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('day');
				return res.data;
			} catch (err) {
				throw normalizeApiError(err, '学习日信息读取失败，请重试。');
			}
		}

		if (hasLegacyKey) {
			return loadLegacyDay(params);
		}

		if (!V2_CAPABILITIES.day) {
			throw createUnavailableError('day', '新版学习日视图暂未开放，请从首页已有计划卡片进入。');
		}
		throw createMissingParamError('缺少学习日参数，请从首页或学习项目重新进入。');
	}

	checkInjectedFailure('day', mergedOpts);
	const flags = getQueryFlags(mergedOpts);

	if (flags.state === 'forbidden') {
		const err = new Error('当前账号无权查看该学习日，或登录态已失效。');
		err.code = 403;
		err.kind = 'forbidden';
		throw err;
	}
	if (flags.state === 'legacy') {
		const err = new Error('旧版学习项链接已失效，你可以打开所属学习日目录继续学习。');
		err.code = 404;
		err.kind = 'legacy_unmapped';
		err.fallbackDayId = 'd4';
		err.projectId = 'metrics';
		throw err;
	}
	if (flags.empty) {
		return { ...clone(OLS_DAY_META), units: [], totalUnits: 0, completedUnits: 0, empty: true, __sample: true };
	}

	await delay(120);
	const isCet6Short = params.projectId === 'cet6' || params.dayId === 'cet6-d9';
	const data = isCet6Short
		? {
			projectId: 'cet6',
			projectTitle: '英语六级冲刺',
			stageTitle: '第二阶段 · 长篇阅读与同义替换',
			dayId: 'cet6-d9',
			date: '2026-12-19',
			dayIndex: 9,
			planRev: 1,
			title: '第9天 · 长篇阅读信息匹配与段落主旨快速定位',
			objective: '掌握段落信息匹配题的同义替换定位策略，完成 2 篇六级真题限时精读与长难句拆解。',
			minutesPlanned: 45,
			completedUnits: 0,
			totalUnits: 2,
			units: [
				{
					unitId: 'u1',
					ordinal: 1,
					title: '长篇阅读题干关键词提取与高干扰选项排除实战（2024 年 6 月真题卷一）',
					minutes: 25,
					status: 'IN_PROGRESS',
					kind: 'unit'
				},
				{
					unitId: 'u2',
					ordinal: 2,
					title: '学术类说明文复合从句拆解、指代还原与核心同义替换表达复盘',
					minutes: 20,
					status: 'NOT_STARTED',
					kind: 'unit'
				}
			],
			sources: []
		}
		: clone(OLS_DAY_META);
	if (flags.longTitle) {
		data.projectTitle = '应用计量经济学与微观面板数据因果推断综合专题研究及期末冲刺强化训练营';
		data.title = '普通最小二乘法、多元线性回归矩阵估计与经典线性回归模型基本假设及餐厅选址案例';
	}
	if (flags.state === 'preparing') {
		data.preparing = true;
		data.readyUnitsCount = 2;
		data.prepareProgress = 35;
	}
	let doneCount = 0;
	for (const u of data.units) {
		if (mockUnitStatus.has(u.unitId)) {
			u.status = mockUnitStatus.get(u.unitId);
		}
		if (u.kind === 'unit' && u.status === 'COMPLETED') doneCount += 1;
	}
	data.completedUnits = doneCount;
	return { ...data, __sample: true };
}

export async function getUnit(unitId, opts = {}) {
	const uid = cleanId(unitId);
	if (!isDevMockMode(opts)) {
		if (!uid) throw createMissingParamError('缺少学习单元编号，请返回学习日重新选择。');
		if (!V2_CAPABILITIES.unit) {
			throw createUnavailableError('unit', '互动讲义单元阅读暂未开放，请稍后再试。');
		}
		try {
			const res = await request({ url: `/v2/units/${encodeURIComponent(uid)}`, method: 'GET', cache: false, hideToast: true });
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('unit');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '单元内容读取失败，请重试。');
		}
	}

	checkInjectedFailure('unit', opts);
	await delay(120);
	const unit = clone(getMockUnit(uid));
	if (mockUnitStatus.has(unit.unitId)) {
		unit.status = mockUnitStatus.get(unit.unitId);
	}
	return { ...unit, __sample: true };
}

export async function prepareUnit(params = {}, opts = {}) {
	const normalized = typeof params === 'string' ? { unitId: params } : (params || {});
	const uid = cleanId(normalized.unitId);
	const pid = cleanId(normalized.projectId);
	if (!isDevMockMode(opts)) {
		if (!uid || !pid) throw createMissingParamError('缺少单元或项目编号，无法发起准备任务。');
		if (!V2_CAPABILITIES.unit) {
			throw createUnavailableError('unit', '单元预备任务暂未开放，请稍后再试。');
		}
		try {
			const body = {
				projectId: pid,
				requestId: normalized.requestId || makeRequestId('prep')
			};
			if (normalized.unitRev !== undefined) body.unitRev = normalized.unitRev;
			if (normalized.dayRev !== undefined) body.dayRev = normalized.dayRev;
			const res = await request({
				url: `/v2/units/${encodeURIComponent(uid)}/prepare`,
				method: 'POST',
				data: body,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('prepareUnit');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '单元准备任务发起失败，请重试。');
		}
	}
	await delay(150);
	return { jobId: `job-${uid}`, state: 'READY', readyUnits: ['u1', 'u2', 'u3', 'u4', 'u5', 'u6'], __sample: true };
}

export async function getDraft({ projectId, draftId, kind = 'profile', revision } = {}, opts = {}) {
	const pid = cleanId(projectId);
	const did = cleanId(draftId);
	if (!isDevMockMode(opts)) {
		if (!pid || !did) throw createMissingParamError('缺少项目或草稿编号，请从星图对话或学习中心重新进入。');
		if (!V2_CAPABILITIES.drafts) {
			throw createUnavailableError('drafts', '学习草稿核对暂未开放，请稍后再试。');
		}
		try {
			const query = revision !== undefined && revision !== null ? { revision } : {};
			const res = await request({
				url: `/v2/projects/${encodeURIComponent(pid)}/drafts/${encodeURIComponent(did)}`,
				method: 'GET',
				data: query,
				cache: false,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('drafts');
            const draft = res.data;
            const cal = draft.calendar;
            if (cal?.dates && !cal.expanded) cal.expanded = {studyDays:cal.days, totalMinutes:cal.minutes, days:cal.dates};
            return draft;
		} catch (err) {
			throw normalizeApiError(err, '草稿读取失败，请重试。');
		}
	}

	checkInjectedFailure('drafts', opts);
	await delay(120);
	const target = mockDraftStore[kind] || mockDraftStore.profile;
	return { ...clone(target), __sample: true };
}

export async function patchDraft({ projectId, draftId, kind = 'profile', factId, value, calendar, expectedVersion, requestId } = {}, opts = {}) {
	const pid = cleanId(projectId);
	const did = cleanId(draftId);
	if (!isDevMockMode(opts)) {
		if (!pid || !did) throw createMissingParamError('缺少项目或草稿编号，无法保存修改。');
		if (!V2_CAPABILITIES.drafts) {
			throw createUnavailableError('drafts', '草稿修改暂未开放，请稍后再试。');
		}
		try {
			const patch = { typedValue: value };
			if (calendar) patch.calendar = calendar;
			const res = await request({
				url: `/v2/projects/${encodeURIComponent(pid)}/drafts/${encodeURIComponent(did)}`,
				method: 'PATCH',
				data: {
					factId,
					patch,
					expectedVersion,
					requestId: requestId || makeRequestId('patch')
				},
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('drafts');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '草稿修改保存失败，请重试。');
		}
	}

	checkInjectedFailure('drafts', opts);
	await delay(150);
	const target = mockDraftStore[kind] || mockDraftStore.profile;
	if (kind === 'profile' && factId) {
		for (const g of target.groups) {
			const f = g.facts.find(x => x.factId === factId);
			if (f) {
				f.typedValue = value;
				f.kind = 'stated';
				f.kindLabel = '你提供（已修改）';
			}
		}
		target.version += 1;
		target.calendar.expanded = expandRules({
			rules: target.calendar.rules,
			off: target.calendar.off,
			examDate: target.examDate
		});
	}
	return { ...clone(target), __sample: true };
}

export async function confirmDraft({ projectId, draftId, kind = 'profile', expectedVersion, contentHash, requestId } = {}, opts = {}) {
	const pid = cleanId(projectId);
	const did = cleanId(draftId);
	if (!isDevMockMode(opts)) {
		if (!pid || !did) throw createMissingParamError('缺少项目或草稿编号，无法确认。');
		if (!V2_CAPABILITIES.drafts) {
			throw createUnavailableError('drafts', '草稿确认暂未开放，请稍后再试。');
		}
		try {
			const payload = {
				projectId: pid,
				draftId: did,
				kind,
				expectedVersion,
				requestId: requestId || makeRequestId('cfm')
			};
			if (contentHash) payload.contentHash = contentHash;
			const res = await request({
				url: `/agent/runs/${encodeURIComponent(did)}/confirm`,
				method: 'POST',
				header: V2_HEADERS,
				data: payload,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('confirmDraft');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '草稿确认失败，请重试。');
		}
	}

	checkInjectedFailure('confirmDraft', opts);
	await delay(220);
	const target = mockDraftStore[kind] || mockDraftStore.profile;
	if (expectedVersion && target.version !== expectedVersion) {
		const err = new Error('计划已更新，请查看最新变更后再确认。');
		err.code = 409;
		err.kind = 'conflict';
		err.latest = { version: target.version, changes: ['草稿版本已在其他会话更新，请核对后再确认。'] };
		throw err;
	}
	target.status = 'CONFIRMED';
	return {
		confirmed: true,
		kind,
		version: target.version,
		receiptId: makeRequestId('rcpt'),
		nextStep: kind === 'profile' ? 'materials' : kind === 'path' ? 'plan' : 'prepare_day1',
		__sample: true
	};
}

export async function getPath(projectId, opts = {}) {
	const pid = cleanId(projectId);
	if (!isDevMockMode(opts)) {
		if (!pid) throw createMissingParamError('缺少学习项目编号，无法读取学习路径。');
		if (!V2_CAPABILITIES.path) {
			throw createUnavailableError('path', '新版学习路径暂未开放，请稍后再试。');
		}
		try {
			const res = await request({ url: `/v2/projects/${encodeURIComponent(pid)}/path`, method: 'GET', cache: false, hideToast: true });
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('path');
			return {
				...res.data,
				projectId: cleanId(res.data.projectId) || pid,
				projectTitle: res.data.projectTitle || res.data.title || '',
				phases: Array.isArray(res.data.phases) ? res.data.phases : []
			};
		} catch (err) {
			throw normalizeApiError(err, '学习路径读取失败，请重试。');
		}
	}

	checkInjectedFailure('path', opts);
	await delay(120);
	return { ...clone(MOCK_PATH), __sample: true };
}

export async function getCalendar(projectId, opts = {}) {
	const pid = cleanId(projectId);
	if (!isDevMockMode(opts)) {
		if (!pid) throw createMissingParamError('缺少学习项目编号，无法读取学习日历。');
		if (!V2_CAPABILITIES.calendar) {
			throw createUnavailableError('calendar', '逐日学习日历暂未开放，请稍后再试。');
		}
		try {
			const res = await request({ url: `/v2/projects/${encodeURIComponent(pid)}/calendar`, method: 'GET', cache: false, hideToast: true });
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('calendar');
			const days = Array.isArray(res.data.days) ? res.data.days : [];
			const firstDate = String(days[0]?.date || '');
			const [yStr, mStr] = firstDate.split('-');
			const now = new Date();
			return {
				...res.data,
				projectId: cleanId(res.data.projectId) || pid,
				projectTitle: res.data.projectTitle || res.data.title || '',
				year: Number(res.data.year || yStr || now.getFullYear()),
				month: Number(res.data.month || mStr || (now.getMonth() + 1)),
				days,
				offDays: res.data.offDays || {}
			};
		} catch (err) {
			throw normalizeApiError(err, '学习日历读取失败，请重试。');
		}
	}

	checkInjectedFailure('calendar', opts);
	await delay(120);
	return { ...clone(MOCK_CALENDAR), __sample: true };
}

export async function getKnowledge(projectId, opts = {}) {
	const pid = cleanId(projectId);
	if (!isDevMockMode(opts)) {
		if (!pid) throw createMissingParamError('缺少学习项目编号，无法读取知识目录。');
		if (!V2_CAPABILITIES.knowledge) {
			throw createUnavailableError('knowledge', '知识目录暂未开放，请稍后再试。');
		}
		try {
			const res = await request({ url: `/v2/projects/${encodeURIComponent(pid)}/knowledge`, method: 'GET', cache: false, hideToast: true });
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('knowledge');
			let chapters = Array.isArray(res.data.chapters) ? res.data.chapters : null;
			if (!chapters && Array.isArray(res.data.nodes)) {
				chapters = res.data.nodes.length
					? [{ chapterId: 'all', title: res.data.title || '全部知识点', nodes: res.data.nodes }]
					: [];
			}
			return {
				...res.data,
				projectId: cleanId(res.data.projectId) || pid,
				projectTitle: res.data.projectTitle || res.data.title || '',
				chapters: chapters || []
			};
		} catch (err) {
			throw normalizeApiError(err, '知识目录读取失败，请重试。');
		}
	}

	checkInjectedFailure('knowledge', opts);
	await delay(120);
	return { ...clone(MOCK_KNOWLEDGE), __sample: true };
}

export async function getReport({ projectId, dayId, scope = 'day' } = {}, opts = {}) {
	const pid = cleanId(projectId);
	const did = cleanId(dayId);
	if (!isDevMockMode(opts)) {
		if (!pid) throw createMissingParamError('缺少学习项目编号，无法读取学习报告。');
		if (!V2_CAPABILITIES.report) {
			throw createUnavailableError('report', '学习报告暂未开放，请稍后再试。');
		}
		try {
			const query = { scope };
			if (did) query.dayId = did;
			const res = await request({
				url: `/v2/projects/${encodeURIComponent(pid)}/report`,
				method: 'GET',
				data: query,
				cache: false,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('report');
			const r = res.data;
			const days = Array.isArray(r.days) ? r.days : [];
			const effectiveScope = r.scope || scope || 'day';
			const day = effectiveScope === 'day' ? (days.find(d => d.dayId === did) || days[0] || null) : null;
			const assessment = day?.assessment || null;
			let practiceDoc = null;
			if (assessment?.practiceId && (assessment.status === 'GRADED' || assessment.status === 'IN_PROGRESS' || assessment.status === 'REVIEW_PENDING' || !assessment.gradingStatus)) {
				try {
					practiceDoc = await getV2Practice(assessment.practiceId, opts);
				} catch (_) {
					practiceDoc = null;
				}
			}
			const graded = practiceDoc?.state === 'GRADED' || assessment?.status === 'GRADED' ? practiceDoc : null;
			const gradedAssessments = Number(r.gradedAssessments ?? 0);
			const gradingStatus = String(practiceDoc?.gradingStatus || assessment?.gradingStatus || '').toUpperCase();
			const isReviewPending = gradingStatus === 'REVIEW_PENDING' || String(assessment?.status || '').toUpperCase() === 'REVIEW_PENDING';
			const canRetryGrading = Boolean(practiceDoc?.canRetry ?? assessment?.canRetry ?? false);
			const reviewAttempts = Number(practiceDoc?.reviewAttempts ?? practiceDoc?.attempts ?? assessment?.reviewAttempts ?? 0);
			const rawAssessStatus = String(assessment?.status || '').toUpperCase();
			const effectiveAssessmentStatus = isReviewPending
				? 'REVIEW_PENDING'
				: (practiceDoc?.state === 'GRADED'
					? 'GRADED'
					: (rawAssessStatus === 'NOT_SUBMITTED'
						? 'IN_PROGRESS'
						: (rawAssessStatus || (gradedAssessments > 0 ? 'GRADED' : 'PENDING'))));
			const allUnits = days.flatMap(d => (Array.isArray(d.units) ? d.units : []));
			const unitByNode = {};
			for (const u of allUnits) {
				for (const nid of (u.nodeIds || [])) {
					if (nid && !unitByNode[nid]) unitByNode[nid] = u.unitId;
				}
			}
			let names = { nodes: [], chapters: [] };
			try {
				names = await getKnowledge(pid, opts);
			} catch (_) {
				names = { nodes: [], chapters: [] };
			}
			const rawKnowledgeNodes = Array.isArray(names.nodes) && names.nodes.length
				? names.nodes
				: (Array.isArray(names.chapters) ? names.chapters.flatMap(c => (Array.isArray(c.nodes) ? c.nodes : [])) : []);

			const evidenceList = Array.isArray(r.evidence) ? r.evidence : [];
			const ERROR_TYPE_LABELS = {
				NONE: '',
				无: '',
				INVALID_QUESTION: '',
				CHECK_REQUIRED: '需核对步骤与验算',
				CONCEPT: '概念理解偏差',
				CALCULATION: '计算过程失误',
				CARELESS: '审题或书写疏漏',
				INCOMPLETE: '作答不完整',
				METHOD: '方法选用不当',
				TRANSFER: '迁移应用受阻'
			};
			const formatErrorType = (et) => {
				const raw = String(et || '').trim();
				if (!raw || raw === 'NONE' || raw === '无' || raw === 'INVALID_QUESTION') return '';
				return ERROR_TYPE_LABELS[raw.toUpperCase()] || ERROR_TYPE_LABELS[raw] || raw;
			};
			const evidenceByNode = {};
			for (const ev of evidenceList) {
				const nid = cleanId(ev?.nodeId);
				if (!nid) continue;
				if (!evidenceByNode[nid]) evidenceByNode[nid] = [];
				const isVoid = ev.disposition === 'VOID';
				const hasBoolCorrect = typeof ev.correct === 'boolean';
				evidenceByNode[nid].push({
					instance: cleanId(ev.instance || ev.practiceId),
					questionId: cleanId(ev.questionId),
					dayId: cleanId(ev.dayId),
					date: ev.date || '',
					submittedAt: ev.submittedAt || '',
					correct: isVoid ? null : (hasBoolCorrect ? ev.correct : null),
					transfer: Boolean(ev.transfer),
					hints: Number.isFinite(Number(ev.hints)) ? Number(ev.hints) : 0,
					score: ev.score !== undefined && ev.score !== null ? Number(ev.score) : null,
					rawScore: ev.rawScore !== undefined && ev.rawScore !== null ? Number(ev.rawScore) : null,
					maxScore: ev.maxScore !== undefined && ev.maxScore !== null ? Number(ev.maxScore) : null,
					feedback: ev.feedback || '',
					errorType: formatErrorType(ev.errorType),
					disposition: ev.disposition || '',
					nextStep: ev.nextStep || '',
					attachmentHash: ev.attachmentHash || ''
				});
			}

			const allRecords = Array.isArray(r.records) ? r.records : [];
			const mistakeRecords = allRecords.filter(x => x?.recordType === 'mistake');
			const mistakesByNode = {};
			for (const m of mistakeRecords) {
				const nid = cleanId(m.nodeId);
				if (!nid) continue;
				if (!mistakesByNode[nid]) mistakesByNode[nid] = [];
				mistakesByNode[nid].push(m);
			}

			const masteryMap = (r.mastery && typeof r.mastery === 'object') ? r.mastery : {};
			const seenNodeIds = new Set();
			const nodeEntries = [];
			for (const n of rawKnowledgeNodes) {
				const nid = cleanId(n?.nodeId);
				if (!nid || seenNodeIds.has(nid)) continue;
				seenNodeIds.add(nid);
				nodeEntries.push(n);
			}
			for (const nid of [...Object.keys(masteryMap), ...Object.keys(evidenceByNode)]) {
				if (!nid || seenNodeIds.has(nid)) continue;
				seenNodeIds.add(nid);
				nodeEntries.push({ nodeId: nid, title: nid });
			}

			const describeNodeEvidence = (evidences, level, activeMistakeCount, assessStatus) => {
				const validEvidences = evidences.filter(e => e.disposition !== 'VOID');
				if (!validEvidences.length) {
					if (evidences.some(e => e.disposition === 'VOID')) {
						return '原测试题目已作废，不计入掌握度';
					}
					if (level === 'EXPOSED') {
						return assessStatus === 'SKIPPED'
							? '已学习相关单元，但综合测试已跳过，暂无作答证据'
							: '已学习相关单元，暂无作答证据';
					}
					return '暂无作答证据';
				}
				const total = validEvidences.length;
				const wrongCount = validEvidences.filter(e => e.correct === false).length;
				const last = validEvidences[total - 1];
				const lastHintText = last.hints > 0 ? `经 ${last.hints} 级提示` : '独立作答（0 级提示）';
				const lastModeText = last.transfer ? '迁移题' : '练习题';
				const parts = [`共 ${total} 次有效作答记录`];
				if (last.correct === null) {
					parts.push(`最近一次于 ${last.date || '未知日期'} 处于待复核状态`);
				} else if (wrongCount > 0 && last.correct) {
					parts.push(`先错后对（曾答错 ${wrongCount} 次，最近一次于 ${last.date || '未知日期'} ${lastHintText}答对${lastModeText}）`);
				} else if (last.correct) {
					parts.push(`最近一次于 ${last.date || '未知日期'} ${lastHintText}答对${lastModeText}`);
				} else {
					parts.push(`最近一次于 ${last.date || '未知日期'} 答错（累计答错 ${wrongCount} 次）`);
				}
				if (last.errorType) parts.push(`主要错因：${last.errorType}`);
				if (activeMistakeCount > 0) parts.push(`关联待复习错题 ${activeMistakeCount} 条`);
				return parts.join('；');
			};

			const buildNextStep = (level, evidences, activeMistakeCount, assessStatus) => {
				const lastEv = evidences.length ? evidences[evidences.length - 1] : null;
				if (lastEv?.nextStep) return lastEv.nextStep;
				if (level === 'REVIEW' || activeMistakeCount > 0) {
					return '先回看项目错题并定位错因，再独立完成同类变式题（不使用提示）';
				}
				if (level === 'GUIDED') {
					return '本次依赖提示完成，下一步在不看提示的情况下独立重做一题';
				}
				if (level === 'BASIC') {
					return '已独立完成基础题，下一步通过跨情境迁移题检验掌握度';
				}
				if (level === 'TRANSFER') {
					return '已完成迁移应用，间隔复习后再独立复测一次可进入稳定掌握';
				}
				if (level === 'STABLE') {
					return '当前状态稳定，可按计划进入后续知识点';
				}
				if (assessStatus === 'SKIPPED') {
					return '本日综合测试已跳过，建议后续通过随堂练习建立掌握证据';
				}
				if (!evidences.length) {
					return '完成对应单元随堂练习或综合测试以产生掌握证据';
				}
				return '结合最近一次作答反馈继续巩固';
			};

			let calDays = [];
			try {
				const cal = await getCalendar(pid, opts);
				calDays = Array.isArray(cal?.days) ? cal.days : [];
			} catch (_) {
				calDays = [];
			}
			const dayLookup = {};
			for (const d of [...days, ...calDays]) {
				const k = cleanId(d?.dayId);
				if (k && !dayLookup[k]) dayLookup[k] = d;
			}
			const rawAdjustments = Array.isArray(r.adjustments)
				? r.adjustments
				: (r.adjustment ? [r.adjustment] : []);
			const adjustmentsList = rawAdjustments.map((adj) => {
				const targetDay = dayLookup[cleanId(adj.dayId)] || null;
				const sourceDay = dayLookup[cleanId(adj.sourceDayId)] || null;
				const newObj = adj.new || {};
				const topics = Array.isArray(newObj.topics) ? newObj.topics.filter(Boolean) : [];
				const mins = Number(newObj.minutes ?? adj.minutes ?? 0);
				const deltaMins = Number(adj.budgetDeltaMinutes ?? 0);
				return {
					...adj,
					adjustmentId: cleanId(adj.adjustmentId || adj.id),
					targetDate: targetDay?.date || '',
					targetDayIndex: targetDay?.dayIndex ?? null,
					targetTitle: targetDay?.title || '',
					sourceDate: sourceDay?.date || '',
					topics,
					minutes: mins,
					withinReviewBudget: Boolean(newObj.withinReviewBudget),
					budgetDeltaMinutes: deltaMins,
					applied: Boolean(adj.applied),
					requiresConfirmation: Boolean(adj.requiresConfirmation)
				};
			});

			const masteryList = nodeEntries.map((n) => {
				const nid = cleanId(n.nodeId);
				const level = masteryMap[nid] || n.mastery || 'UNSEEN';
				const evidences = evidenceByNode[nid] || [];
				const lastEv = evidences.length ? evidences[evidences.length - 1] : null;
				const nodeMistakes = mistakesByNode[nid] || [];
				const activeMistakes = nodeMistakes.filter(m => !m.archived);
				return {
					nodeId: nid,
					title: n.title || nid,
					level,
					unitId: unitByNode[nid] || n.unitId || '',
					evidenceDate: lastEv?.date || '',
					evidences,
					mistakeCount: activeMistakes.length,
					reason: describeNodeEvidence(evidences, level, activeMistakes.length, assessment?.status),
					nextStep: buildNextStep(level, evidences, activeMistakes.length, assessment?.status)
				};
			});

			const completedUnits = Number(r.completedUnits ?? 0);
			const skippedUnits = Number(r.skippedUnits ?? 0);
			const plannedMinutes = Number(r.minutesPlanned ?? day?.minutesPlanned ?? 0);
			const actualMinutes = Number(r.minutesDone ?? day?.minutesDone ?? 0);
			const actualSeconds = Number(r.secondsDone ?? day?.secondsDone ?? (actualMinutes * 60));
			const budgetDiffMinutes = actualMinutes - plannedMinutes;
			const nodesWithEvidence = masteryList.filter(m => m.evidences.length > 0);
			const reviewNodes = masteryList.filter(m => m.level === 'REVIEW' || m.mistakeCount > 0);
			const guidedNodes = masteryList.filter(m => m.level === 'GUIDED');
			const recoveredNodes = masteryList.filter(m => m.evidences.some(e => !e.correct) && m.evidences[m.evidences.length - 1]?.correct);

			const reviewFacts = [];
			if (effectiveAssessmentStatus === 'REVIEW_PENDING') {
				reviewFacts.push(
					canRetryGrading
						? `单元完成 ${completedUnits}/${allUnits.length}（跳过 ${skippedUnits}），综合测试处于待复核状态，原答卷已保留，可前往原卷重新评分。`
						: `单元完成 ${completedUnits}/${allUnits.length}（跳过 ${skippedUnits}），综合测试待复核且自动重评次数已用尽，原答卷只读保留，暂不计分。`
				);
			} else if (effectiveAssessmentStatus === 'GRADED') {
				const sc = graded?.result?.score;
				reviewFacts.push(`单元完成 ${completedUnits}/${allUnits.length}（跳过 ${skippedUnits}），综合测试已判分${sc !== undefined && sc !== null ? `（${sc} 分）` : ''}。`);
			} else if (effectiveAssessmentStatus === 'SKIPPED') {
				reviewFacts.push(`单元完成 ${completedUnits}/${allUnits.length}（跳过 ${skippedUnits}），综合测试已跳过（不作为掌握证据）。`);
			} else {
				reviewFacts.push(`单元完成 ${completedUnits}/${allUnits.length}（跳过 ${skippedUnits}），已判分测验 ${gradedAssessments} 次。`);
			}

			if (evidenceList.length > 0) {
				const evParts = [`共记录 ${evidenceList.length} 条作答证据，覆盖 ${nodesWithEvidence.length} 个知识点`];
				if (recoveredNodes.length > 0) evParts.push(`其中 ${recoveredNodes.length} 个知识点先错后对`);
				if (guidedNodes.length > 0) evParts.push(`${guidedNodes.length} 个仅在提示下完成`);
				if (reviewNodes.length > 0) evParts.push(`${reviewNodes.length} 个需重点复习（${reviewNodes.map(x => x.title).join('、')}）`);
				reviewFacts.push(`${evParts.join('，')}。`);
			} else {
				reviewFacts.push('当前范围内暂无作答证据，知识点掌握等级尚未通过做题验证。');
			}

			if (plannedMinutes > 0) {
				const diffLabel = budgetDiffMinutes === 0
					? '与计划持平'
					: budgetDiffMinutes > 0
						? `超出计划 ${budgetDiffMinutes} 分钟`
						: `低于计划 ${Math.abs(budgetDiffMinutes)} 分钟`;
				const recordedLabel = actualMinutes > 0
					? `${actualMinutes} 分钟`
					: actualSeconds > 0
						? `不足 1 分钟（${actualSeconds} 秒）`
						: '0 分钟';
				const zeroTip = actualMinutes === 0 && actualSeconds === 0 ? '（暂未记录有效计时，可在阅读页自动计时或补录纸笔时长）' : '';
				reviewFacts.push(`时间预算对比：计划 ${plannedMinutes} 分钟，已记录 ${recordedLabel}，${diffLabel}${zeroTip}。`);
			}

			const dueMistakes = mistakeRecords.filter(m => !m.archived && m.dueOn);
			if (reviewNodes.length > 0 || dueMistakes.length > 0) {
				const dueDates = [...new Set(dueMistakes.map(m => m.dueOn))].slice(0, 3).join('、');
				reviewFacts.push(`下一步建议：优先复习「${reviewNodes.map(x => x.title).join('、') || '错题对应知识点'}」${dueDates ? `（计划复测日期：${dueDates}）` : ''}，再独立完成无提示变式题。`);
			} else if (assessment?.status === 'PENDING') {
				reviewFacts.push('下一步建议：完成综合测试以生成可核验的掌握证据。');
			}

			return {
				...r,
				scope: effectiveScope,
				unitsTotal: allUnits.length,
				unitsCompleted: completedUnits,
				title: day?.title || (effectiveScope === 'final' ? '结课报告' : effectiveScope === 'phase' ? '阶段报告' : '学习总结'),
				date: day?.date || '',
				plannedMinutes,
				actualMinutes,
				actualSeconds,
				timezone: res.data.timezone || r.timezone || day?.timezone || 'Asia/Shanghai',
				budgetDiffMinutes,
				assessmentStatus: effectiveAssessmentStatus,
				gradingStatus,
				isReviewPending,
				canRetryGrading,
				reviewAttempts,
				practiceId: assessment?.practiceId || practiceDoc?.practiceId || '',
				score: isReviewPending ? null : (graded?.result?.score ?? null),
				mistakeCount: mistakeRecords.length,
				evidenceCount: evidenceList.length,
				reviewFacts,
				summaryText: reviewFacts.join('\n'),
				masteryList,
				adjustments: adjustmentsList,
				projectId: cleanId(res.data.projectId) || pid,
				dayId: cleanId(res.data.dayId) || did,
				projectTitle: res.data.projectTitle || res.data.title || ''
			};
		} catch (err) {
			throw normalizeApiError(err, '学习总结读取失败，请重试。');
		}
	}

	checkInjectedFailure('report', opts);
	const flags = getQueryFlags(opts);
	await delay(120);
	const rep = clone(MOCK_REPORT);
	if (flags.state === 'skipped') {
		rep.assessmentStatus = 'SKIPPED';
		rep.score = null;
	}
	return { ...rep, __sample: true };
}

export async function createPractice({ projectId, dayId, unitId, nodeIds, intent = 'similar', scope = 'unit', previousId, exclude = [], requestId } = {}, opts = {}) {
	const rqId = requestId || makeRequestId('prac');
	if (!isDevMockMode(opts)) {
		if (!cleanId(projectId)) throw createMissingParamError('缺少项目编号，无法创建练习。');
		if (!V2_CAPABILITIES.practices) {
			throw createUnavailableError('practices', '随堂练习与日测服务暂未开放，请稍后再试。');
		}
		try {
			const res = await request({
				url: '/v2/practices', timeout: 300000,
				method: 'POST',
				data: { projectId, dayId, unitId, nodeIds, intent, scope, previousId, exclude, requestId: rqId },
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('practices');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '练习题生成失败，请重试。');
		}
	}

	checkInjectedFailure('practices', opts);
	await delay(200);
	return { ...clone(getMockPracticeVariant(unitId, previousId, intent)), requestId: rqId, __sample: true };
}

export async function getV2Practice(practiceId, opts = {}) {
	const pid = cleanId(practiceId);
	if (!pid) throw createMissingParamError('缺少练习编号。');
	if (!V2_CAPABILITIES.practices) {
		throw createUnavailableError('practices', '练习服务暂未开放，请稍后再试。');
	}
	try {
		const res = await request({
			url: `/v2/practices/${encodeURIComponent(pid)}`,
			method: 'GET',
			cache: false,
			hideToast: true
		});
		if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('practices');
		return res.data;
	} catch (err) {
		throw normalizeApiError(err, '练习读取失败，请重试。');
	}
}

export async function submitAnswer({ practiceId, question, answer, answers, usedHints, practiceRevision, attachmentIds, attachmentHash, requestId, regradeOnly = false } = {}, opts = {}) {
	const rqId = requestId || makeRequestId('sub');
	if (!isDevMockMode(opts)) {
		const pid = cleanId(practiceId);
		if (!pid) throw createMissingParamError('缺少练习编号，无法提交作答。');
		if (!V2_CAPABILITIES.practices) {
			throw createUnavailableError('practices', '练习批改服务暂未开放，暂不计入掌握度。');
		}
		try {
			const payload = { requestId: rqId };
			if (!regradeOnly) {
				if (usedHints !== undefined) payload.usedHints = usedHints;
				if (answers !== undefined) payload.answers = answers;
				else if (answer !== undefined) payload.answer = answer;
				if (Array.isArray(attachmentIds) && attachmentIds.length) {
					payload.attachmentIds = attachmentIds;
					if (attachmentHash) payload.attachmentHash = attachmentHash;
				}
			}
			if (practiceRevision !== undefined) payload.practiceRevision = practiceRevision;
			const res = await request({
				url: `/v2/practices/${encodeURIComponent(pid)}/submit`, timeout: 150000,
				method: 'POST',
				data: payload,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('practices');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '提交批改失败，已保留你的作答，请重试。');
		}
	}

	checkInjectedFailure('practices', opts);
	await delay(180);
	let correct = false;
	const qType = question?.questionType || 'numeric';
	if (qType === 'numeric') {
		const normalized = String(answer ?? '').replace(/\u2212/g, '-').trim();
		const num = Number(normalized);
		const exp = Number(question?.expectedAnswer);
		const tol = Number(question?.tolerance ?? 0.01);
		correct = Number.isFinite(num) && Math.abs(num - exp) <= tol;
	} else if (qType === 'single' || qType === 'judge') {
		correct = String(answer || '').trim().toUpperCase() === String(question?.expectedAnswer || '').trim().toUpperCase();
	} else {
		const text = String(answer || '').trim();
		const kws = Array.isArray(question?.expectedKeywords) ? question.expectedKeywords : [];
		const hit = kws.filter(k => text.includes(k)).length;
		correct = text.length >= 6 && (kws.length === 0 || hit >= Math.ceil(kws.length * 0.5));
	}
	const result = {
		practiceId,
		correct,
		usedHints,
		masteryTag: correct ? (usedHints > 0 ? '提示后答对' : '独立答对') : '已练 · 待复盘',
		expectedAnswer: question?.sampleAnswer || question?.expectedAnswer,
		explanation: question?.explanation || '请核对核心推导步骤与前提条件。',
		requestId: rqId,
		__sample: true
	};
	mockPracticeAttempts.set(practiceId, { answer, result });
	return result;
}

export async function savePracticeAnswers({ practiceId, answers, attachmentIds, attachmentHash, practiceRevision, requestId } = {}, opts = {}) {
	const rqId = requestId || makeRequestId('ans');
	if (!isDevMockMode(opts)) {
		const pid = cleanId(practiceId);
		if (!pid) throw createMissingParamError('缺少练习编号，无法暂存作答。');
		if (!V2_CAPABILITIES.practices) {
			throw createUnavailableError('practices', '作答暂存暂未开放，请稍后再试。');
		}
		try {
			const payload = { answers, requestId: rqId };
			if (practiceRevision !== undefined) payload.practiceRevision = practiceRevision;
			if (Array.isArray(attachmentIds)) {
				payload.attachmentIds = attachmentIds;
				if (attachmentHash) payload.attachmentHash = attachmentHash;
			}
			const res = await request({
				url: `/v2/practices/${encodeURIComponent(pid)}/answers`,
				method: 'POST',
				data: payload,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('practices');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '暂存作答失败，请重试。');
		}
	}
	await delay(100);
	return { practiceId, practiceRevision: Number(practiceRevision || 1) + 1, state: 'IN_PROGRESS', __sample: true };
}

export async function appealPractice({ practiceId, questionId, reason, practiceRevision, requestId } = {}, opts = {}) {
	const rqId = requestId || makeRequestId('apl');
	if (!isDevMockMode(opts)) {
		const pid = cleanId(practiceId);
		const qid = cleanId(questionId);
		const text = String(reason || '').trim();
		if (!pid || !qid) throw createMissingParamError('缺少练习或题目编号，无法提交复核。');
		if (!text) throw createMissingParamError('请填写复核理由后再提交。');
		if (!V2_CAPABILITIES.practices) {
			throw createUnavailableError('practices', '评分复核暂未开放，请稍后再试。');
		}
		try {
			const payload = { questionId: qid, reason: text, requestId: rqId };
			if (practiceRevision !== undefined) payload.practiceRevision = practiceRevision;
			const res = await request({
				url: `/v2/practices/${encodeURIComponent(pid)}/appeal`,
				timeout: 150000,
				method: 'POST',
				data: payload,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('practices');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '评分复核提交失败，请重试。');
		}
	}
	await delay(150);
	return { practiceId, questionId, disposition: 'KEEP', feedback: '示例模式：已保留原评分。', __sample: true };
}

export async function skipPractice({ practiceId, practiceRevision, requestId } = {}, opts = {}) {
	const pid = cleanId(practiceId);
	if (!pid) throw createMissingParamError('缺少练习编号。');
	if (!V2_CAPABILITIES.practices) {
		throw createUnavailableError('practices', '跳过测验暂未开放。');
	}
	try {
		const payload = { requestId: requestId || makeRequestId('skip') };
		if (practiceRevision !== undefined) payload.practiceRevision = practiceRevision;
		const res = await request({
			url: `/v2/practices/${encodeURIComponent(pid)}/skip`,
			method: 'POST',
			data: payload,
			hideToast: true
		});
		return res?.data || {};
	} catch (err) {
		throw normalizeApiError(err, '跳过测验失败，请重试。');
	}
}

export async function getHint({ practiceId, question, level = 1, practiceRevision, requestId } = {}, opts = {}) {
	if (!isDevMockMode(opts)) {
		const pid = cleanId(practiceId);
		if (!pid) throw createMissingParamError('缺少练习编号，无法获取提示。');
		if (!V2_CAPABILITIES.practices) {
			throw createUnavailableError('practices', '分级提示暂未开放，请稍后再试。');
		}
		try {
			const payload = { level, requestId: requestId || makeRequestId('hint') };
			if (practiceRevision !== undefined) payload.practiceRevision = practiceRevision;
			const res = await request({
				url: `/v2/practices/${encodeURIComponent(pid)}/hints`,
				method: 'POST',
				data: payload,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('practices');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '获取提示失败，请重试。');
		}
	}

	await delay(100);
	const hints = Array.isArray(question?.hints) ? question.hints : [];
	const idx = Math.min(Math.max(0, level - 1), Math.max(0, hints.length - 1));
	return {
		level,
		totalLevels: hints.length || 1,
		text: hints[idx] || '先回顾本单元核心公式中各符号的定义，再代入题目给定的条件。',
		__sample: true
	};
}

export async function postStudyEvent({ projectId, dayId, unitId, kind, payload = {}, eventId } = {}, opts = {}) {
	const stableEventId = cleanId(eventId) || makeRequestId('evt');
	if (!isDevMockMode(opts)) {
		if (!V2_CAPABILITIES.studyEvents) {
			throw createUnavailableError('studyEvents', '学习进度同步暂未开放，当前操作不会写入记录。');
		}
		if (!cleanId(unitId) || !cleanId(kind)) {
			throw createMissingParamError('缺少学习事件参数。');
		}
		try {
			const res = await request({
				url: '/v2/study-events',
				method: 'POST',
				data: { projectId, dayId, unitId, kind, payload, eventId: stableEventId },
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('studyEvents');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '学习进度同步失败，请重试。');
		}
	}

	if (kind === 'COMPLETE_UNIT' && unitId) mockUnitStatus.set(unitId, 'COMPLETED');
	if (kind === 'SKIP_UNIT' && unitId) mockUnitStatus.set(unitId, 'SKIPPED');
	if (kind === 'START_UNIT' && unitId && !mockUnitStatus.has(unitId)) mockUnitStatus.set(unitId, 'IN_PROGRESS');
	return { ok: true, unitId, kind, eventId: stableEventId, __sample: true };
}

export async function saveExcerpt({projectId,unitId,title,content}){
    if(!projectId||!unitId||!content)throw createMissingParamError('缺少笔记来源或内容');
    const res=await request({url:'/v2/projects/'+encodeURIComponent(projectId)+'/notes',
        method:'POST',data:{unitId,title,content,requestId:makeRequestId('note')},hideToast:true});
    if(!res.data?.noteId)throw createInvalidResponseError('notes');
    return res.data;
}

export async function askInContext({ projectId, dayId, unitId, unitRev, expectedVersion, blockId, selectedCell, quote, question, sessionId, requestId } = {}, opts = {}) {
	const q = String(question || '').trim();
	if (!q) throw createMissingParamError('请输入你的问题。');

	if (!isDevMockMode(opts)) {
		try {
			const useV2 = Boolean(V2_CAPABILITIES.conversation);
			const contextRef = {
				projectId,
				unitId,
				blockId,
				selectedCell: selectedCell || undefined,
				quote: quote || undefined
			};
			if (dayId) contextRef.dayId = dayId;
			if (unitRev !== undefined && unitRev !== null && unitRev !== '') contextRef.unitRev = unitRev;
			const body = {
				content: q,
				contextRef
			};
			if (sessionId) body.sessionId = sessionId;
			if (useV2 && projectId) body.projectId = projectId;
			if (useV2 && expectedVersion !== undefined && expectedVersion !== null && expectedVersion !== '' && Number.isFinite(Number(expectedVersion))) {
				body.expectedVersion = Number(expectedVersion);
			}
			if (useV2) body.requestId = requestId || makeRequestId('ask');

			const res = await request({
				url: '/chat/send',
				method: 'POST',
				header: useV2 ? V2_HEADERS : {},
				data: body,
				hideToast: true,
				timeout: 90000
			});
			const data = res?.data || {};
			const reply = data?.message?.content
				|| (typeof data?.message === 'string' ? data.message : '')
                || data?.assistantMessage?.content
				|| data?.reply
				|| data?.content
				|| '';
			if (!String(reply).trim()) {
				throw createInvalidResponseError('askInContext');
			}
			const sourceRef = data?.sourceRef
				|| (Array.isArray(data?.citations) && data.citations.length
					? data.citations.map(c => c.label || c.title || (c.page ? `P${c.page}` : '')).filter(Boolean).join(' · ')
					: '');
			return {
				reply: String(reply),
				sourceRef,
				sessionId: data?.sessionId || sessionId || '',
				projectVersion: data?.version ?? data?.projectVersion ?? null,
				__live: true
			};
		} catch (err) {
			throw normalizeApiError(err, '提问失败，请检查网络或登录状态后重试。');
		}
	}

	await delay(260);
	if (selectedCell === 'N' || /负|竞争|9074/.test(q)) {
		return {
			reply: '在课件 P40 的肯德基选址回归中，变量 N 表示周边直接竞争对手数量，估计系数为 −9074.674。\n\n之所以为负，是因为在**保持周边居住人口（P）和居民平均收入（I）不变**的前提下，每多出 1 家直接竞争对手，会分流同一商圈的客群，从而使该门店的预测销售量平均减少约 9074.674 个销售单位。注意这是控制其他变量后的条件统计关联，而不是脱离商圈环境的孤立结论。',
			sourceRef: '课件 P40 · 回归结果表',
			__sample: true
		};
	}
	return {
		reply: `结合当前单元与你选中的内容「${String(quote || '本段知识点').slice(0, 28)}」，核心要点是先明确前提条件与变量含义，再区分样本估计与总体参数。\n\n你可以继续追问具体推导步骤，或点击右上角「展开完整对话」进入星图主线程深入讨论。`,
		sourceRef: '基于当前学习单元上下文',
		__sample: true
	};
}

export async function getMaterialPage({ materialId, page, fileRev } = {}, opts = {}) {
	const mid = cleanId(materialId);
	const pageNo = Number(page);
	if (!isDevMockMode(opts)) {
		if (!mid || !Number.isInteger(pageNo) || pageNo < 1) {
			throw createMissingParamError('缺少有效的资料编号或页码，无法预览课件原页。');
		}
		if (!V2_CAPABILITIES.materialPages) {
			throw createUnavailableError('materialPages', '课件原页预览暂未开放，请稍后再试。');
		}
		try {
			const res = await request({
				url: `/agent/materials/${encodeURIComponent(mid)}/pages/${encodeURIComponent(pageNo)}`,
				method: 'GET',
				data: fileRev ? { fileRev } : undefined,
				cache: false,
				hideToast: true
			});
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('materialPages');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '课件原页读取失败，请重试。');
		}
	}
	await delay(100);
	return { materialId: mid || 'm1', page: Number.isInteger(pageNo) && pageNo >= 1 ? pageNo : 40, __sample: true };
}

export async function confirmAdjustment({ adjustmentId, projectId, expectedVersion, contentHash, requestId } = {}, opts = {}) {
	const aid = cleanId(adjustmentId);
	const pid = cleanId(projectId);
	if (!isDevMockMode(opts)) {
		if (!aid || !pid) throw createMissingParamError('缺少调整编号或项目编号。');
		if (!V2_CAPABILITIES.adjustments) {
			throw createUnavailableError('adjustments', '明日计划微调暂未开放，请稍后再试。');
		}
		try {
			const res = await request({
				url: `/v2/adjustments/${encodeURIComponent(aid)}/confirm`,
				method: 'POST',
				data: {
					projectId: pid,
					expectedVersion,
					contentHash,
					requestId: requestId || makeRequestId('adj')
				},
				hideToast: true
			});
			return res?.data || {};
		} catch (err) {
			throw normalizeApiError(err, '计划调整确认失败，请重试。');
		}
	}
	await delay(120);
	return { ok: true, adjustmentId: aid, __sample: true };
}

export async function undoAdjustment({ adjustmentId, projectId, expectedVersion, requestId } = {}, opts = {}) {
	const aid = cleanId(adjustmentId);
	const pid = cleanId(projectId);
	if (!isDevMockMode(opts)) {
		if (!aid || !pid) throw createMissingParamError('缺少调整编号或项目编号。');
		if (!V2_CAPABILITIES.adjustments) {
			throw createUnavailableError('adjustments', '撤销计划微调暂未开放，请稍后再试。');
		}
		try {
			const res = await request({
				url: `/v2/adjustments/${encodeURIComponent(aid)}/undo`,
				method: 'POST',
				data: {
					projectId: pid,
					expectedVersion,
					requestId: requestId || makeRequestId('undo')
				},
				hideToast: true
			});
			return res?.data || {};
		} catch (err) {
			throw normalizeApiError(err, '撤销调整失败，请重试。');
		}
	}
	await delay(120);
	return { ok: true, adjustmentId: aid, __sample: true };
}

export async function retryJob(jobId, payload = {}) {
	const jid = cleanId(jobId);
	if (!jid) throw createMissingParamError('缺少任务编号');
	const body = {};
	if (payload && typeof payload === 'object') {
		if (payload.revision !== undefined && payload.revision !== null && Number.isFinite(Number(payload.revision))) {
			body.revision = Number(payload.revision);
		}
		if (payload.manualRetries !== undefined && payload.manualRetries !== null && Number.isFinite(Number(payload.manualRetries))) {
			body.manualRetries = Number(payload.manualRetries);
		}
	}
	try {
		const res = await request({
			url: '/v2/jobs/' + encodeURIComponent(jid) + '/retry',
			method: 'POST',
			data: body,
			hideToast: true
		});
		return res?.data || {};
	} catch (err) {
		throw normalizeApiError(err, '重试任务发起失败，请稍后再试。');
	}
}
export async function getJob(jobId, opts = {}) {
	const jid = cleanId(jobId);
	if (!isDevMockMode(opts)) {
		if (!jid) throw createMissingParamError('缺少任务编号。');
		if (!V2_CAPABILITIES.jobs) {
			throw createUnavailableError('jobs', '任务进度查询暂未开放，请稍后再试。');
		}
		try {
			const res = await request({ url: `/v2/jobs/${encodeURIComponent(jid)}`, method: 'GET', cache: false, hideToast: true });
			if (!res?.data || typeof res.data !== 'object') throw createInvalidResponseError('jobs');
			return res.data;
		} catch (err) {
			throw normalizeApiError(err, '任务状态读取失败，请重试。');
		}
	}

	await delay(100);
	return { jobId: jid, state: 'READY', done: 6, total: 6, failedUnits: [], canRetry: false, __sample: true };
}

export async function exportNoteFile(noteId, format = 'markdown', fileTitle = 'study-note') {
	const nid = cleanId(noteId);
	const fmt = format === 'pdf' ? 'pdf' : 'markdown';
	if (!nid) throw createMissingParamError('缺少笔记编号。');
	const token = uni.getStorageSync('token') || '';
	if (!token) throw createUnavailableError('auth', '登录状态已失效，请重新登录后再导出。');
	const exportUrl = `${BASE_URL}/v2/notes/${encodeURIComponent(nid)}/exports?format=${encodeURIComponent(fmt)}`;
	const ext = fmt === 'pdf' ? 'pdf' : 'md';
	const safeTitle = sanitizeExportFileName(fileTitle, 'study-note');

	const parseArrayBufferError = (buf) => {
		try {
			if (!buf || typeof TextDecoder === 'undefined') return null;
			const text = new TextDecoder('utf-8').decode(buf);
			const parsed = JSON.parse(text);
			return parsed && typeof parsed === 'object' ? parsed : null;
		} catch (e) {
			return null;
		}
	};

	const readHeaderIgnoreCase = (headers, key) => {
		if (!headers || typeof headers !== 'object') return '';
		const target = String(key || '').toLowerCase();
		for (const [k, v] of Object.entries(headers)) {
			if (String(k).toLowerCase() === target) return String(v ?? '');
		}
		return '';
	};

	if (typeof window !== 'undefined' && typeof document !== 'undefined' && typeof Blob !== 'undefined') {
		const res = await new Promise((resolve, reject) => {
			uni.request({
				url: exportUrl,
				method: 'GET',
				responseType: 'arraybuffer',
				timeout: 60000,
				header: {
					...V2_HEADERS,
					Token: token
				},
				success: resolve,
				fail: reject
			});
		});
		const status = Number(res?.statusCode || 0);
		const jsonErr = parseArrayBufferError(res?.data);
		if (status === 401 || jsonErr?.code === 401) {
			throw normalizeApiError({ statusCode: 401, data: jsonErr || { code: 401, message: '登录已失效，请重新登录' } }, '登录已失效，请重新登录');
		}
		if (status < 200 || status >= 300 || !res?.data || (jsonErr && jsonErr.code && jsonErr.code !== 200)) {
			throw normalizeApiError({ statusCode: status, data: jsonErr || res?.data }, jsonErr?.message || '笔记导出失败，请重试。');
		}
		if (fmt === 'pdf' && !isValidPdfBuffer(res.data)) {
			const invalidErr = new Error('服务端返回的 PDF 文件内容无效或不完整，未执行下载。');
			invalidErr.code = 502;
			throw invalidErr;
		}
		const truncatedFlag = readHeaderIgnoreCase(res?.header, 'x-export-truncated').toLowerCase();
		if (truncatedFlag === 'true' || truncatedFlag === '1') {
			const truncErr = new Error('服务端标记导出内容已被截断，未按完整导出处理。');
			truncErr.code = 422;
			truncErr.truncated = true;
			throw truncErr;
		}
		const byteLength = res.data?.byteLength || res.data?.length || 0;
		if (byteLength <= 0) {
			const emptyErr = new Error('导出文件内容为空，请重试。');
			emptyErr.code = 502;
			throw emptyErr;
		}
		const mime = fmt === 'pdf' ? 'application/pdf' : 'text/markdown;charset=utf-8';
		const blob = new Blob([res.data], { type: mime });
		const blobUrl = window.URL.createObjectURL(blob);
		const a = document.createElement('a');
		a.href = blobUrl;
		a.download = `${safeTitle}.${ext}`;
		document.body.appendChild(a);
		a.click();
		document.body.removeChild(a);
		setTimeout(() => window.URL.revokeObjectURL(blobUrl), 1500);
		return { ok: true, format: fmt, fileName: `${safeTitle}.${ext}`, byteLength };
	}

	const dlRes = await new Promise((resolve, reject) => {
		uni.downloadFile({
			url: exportUrl,
			header: {
				...V2_HEADERS,
				Token: token
			},
			success: resolve,
			fail: reject
		});
	});
	const dlStatus = Number(dlRes?.statusCode || 0);
	if (dlStatus === 401) {
		throw normalizeApiError({ statusCode: 401, data: { code: 401, message: '登录已失效，请重新登录' } }, '登录已失效，请重新登录');
	}
	if (dlStatus !== 200 || !dlRes?.tempFilePath) {
		throw normalizeApiError(dlRes, '笔记导出失败，请重试。');
	}
	let targetPath = dlRes.tempFilePath;
	const targetFileName = `${safeTitle}.${ext}`;
	// #ifdef APP-PLUS
	if (typeof plus !== 'undefined' && plus.io) {
		try {
			targetPath = await new Promise((resolve) => {
				plus.io.resolveLocalFileSystemURL(dlRes.tempFilePath, (srcEntry) => {
					plus.io.resolveLocalFileSystemURL('_doc/', (docDir) => {
						docDir.getDirectory('exports', { create: true }, (exportDir) => {
							const copyNow = () => {
								srcEntry.copyTo(exportDir, targetFileName, (copied) => {
									resolve(copied.toLocalURL ? copied.toLocalURL() : `_doc/exports/${targetFileName}`);
								}, () => resolve(dlRes.tempFilePath));
							};
							exportDir.getFile(targetFileName, { create: false }, (existing) => {
								existing.remove(copyNow, copyNow);
							}, copyNow);
						}, () => resolve(dlRes.tempFilePath));
					}, () => resolve(dlRes.tempFilePath));
				}, () => resolve(dlRes.tempFilePath));
			});
		} catch (_) {
			targetPath = dlRes.tempFilePath;
		}
	}
	// #endif
	if (typeof uni.openDocument === 'function') {
		uni.openDocument({
			filePath: targetPath,
			fileType: fmt === 'pdf' ? 'pdf' : undefined,
			showMenu: true,
			fail: () => {
				// #ifdef APP-PLUS
				try {
					if (typeof plus !== 'undefined' && plus.runtime) {
						plus.runtime.openFile(targetPath, {}, () => {});
					}
				} catch (_) {}
				// #endif
			}
		});
	}
	return { ok: true, format: fmt, fileName: targetFileName, tempFilePath: targetPath };
}

/**
 * 专用错题导出契约（POST /v2/mistakes/exports，无需创建临时用户可见笔记）。
 * 若后端尚未部署该接口（404/405/501），抛出带 endpointUnavailable=true 的错误由调用方显式降级或提示。
 */
export async function exportMistakesFile({
	format = 'pdf',
	date = '',
	projectId = '',
	recordIds = [],
	title = '星图错题整理',
	expectedCount = 0
} = {}) {
	const fmt = format === 'markdown' ? 'markdown' : 'pdf';
	const token = uni.getStorageSync('token') || '';
	if (!token) throw createUnavailableError('auth', '登录状态已失效，请重新登录后再导出。');
	const safeTitle = sanitizeExportFileName(title, 'mistake-book');
	const ext = fmt === 'pdf' ? 'pdf' : 'md';
	const exportUrl = `${BASE_URL}/v2/mistakes/exports`;
	const payload = {
		format: fmt,
		title: String(title || '星图错题整理').slice(0, 96)
	};
	if (date) payload.date = date;
	if (projectId) payload.projectId = projectId;
	if (Array.isArray(recordIds) && recordIds.length) payload.recordIds = recordIds;

	const parseArrayBufferError = (buf) => {
		try {
			if (!buf || typeof TextDecoder === 'undefined') return null;
			const text = new TextDecoder('utf-8').decode(buf);
			const parsed = JSON.parse(text);
			return parsed && typeof parsed === 'object' ? parsed : null;
		} catch (_) {
			return null;
		}
	};

	const readHeaderIgnoreCase = (headers, key) => {
		if (!headers || typeof headers !== 'object') return '';
		const target = String(key || '').toLowerCase();
		for (const [k, v] of Object.entries(headers)) {
			if (String(k).toLowerCase() === target) return String(v ?? '');
		}
		return '';
	};

	const res = await new Promise((resolve, reject) => {
		uni.request({
			url: exportUrl,
			method: 'POST',
			data: payload,
			responseType: 'arraybuffer',
			timeout: 60000,
			header: {
				...V2_HEADERS,
				'Content-Type': 'application/json',
				Token: token
			},
			success: resolve,
			fail: reject
		});
	});
	const status = Number(res?.statusCode || 0);
	const jsonErr = parseArrayBufferError(res?.data);
	if (status === 404 || status === 405 || status === 501) {
		const err = new Error('专用错题导出接口尚未就绪');
		err.code = status;
		err.statusCode = status;
		err.endpointUnavailable = true;
		throw err;
	}
	if (status === 401 || jsonErr?.code === 401) {
		throw normalizeApiError({ statusCode: 401, data: jsonErr || { code: 401, message: '登录已失效，请重新登录' } }, '登录已失效，请重新登录');
	}
	if (status === 413 || status === 422 || jsonErr?.code === 413 || jsonErr?.code === 422) {
		const err = normalizeApiError({ statusCode: status, data: jsonErr || res?.data }, jsonErr?.message || '当前错题内容超出单次 PDF 导出上限，请分卷或改用完整 Markdown 导出。');
		err.overLimit = true;
		throw err;
	}
	if (status < 200 || status >= 300 || !res?.data || (jsonErr && jsonErr.code && jsonErr.code !== 200)) {
		throw normalizeApiError({ statusCode: status, data: jsonErr || res?.data }, jsonErr?.message || '错题导出失败，请重试。');
	}
	if (fmt === 'pdf' && !isValidPdfBuffer(res.data)) {
		const err = new Error('服务端返回的错题 PDF 内容无效或不完整，未执行下载。');
		err.code = 502;
		throw err;
	}
	const truncatedFlag = readHeaderIgnoreCase(res?.header, 'x-export-truncated').toLowerCase();
	const exportedCountRaw = readHeaderIgnoreCase(res?.header, 'x-export-count');
	const exportedCount = exportedCountRaw ? Number(exportedCountRaw) : null;
	if (truncatedFlag === 'true' || truncatedFlag === '1'
		|| (Number.isFinite(exportedCount) && expectedCount > 0 && exportedCount < expectedCount)) {
		const err = new Error(`导出结果不完整（仅包含 ${exportedCount ?? '部分'} / ${expectedCount} 题），已中止标记为完整成功。`);
		err.code = 422;
		err.truncated = true;
		err.overLimit = true;
		throw err;
	}
	const byteLength = res.data?.byteLength || res.data?.length || 0;
	if (byteLength <= 0) {
		const err = new Error('错题导出文件为空，请重试。');
		err.code = 502;
		throw err;
	}

	if (typeof window !== 'undefined' && typeof document !== 'undefined' && typeof Blob !== 'undefined') {
		const mime = fmt === 'pdf' ? 'application/pdf' : 'text/markdown;charset=utf-8';
		const blob = new Blob([res.data], { type: mime });
		const blobUrl = window.URL.createObjectURL(blob);
		const a = document.createElement('a');
		a.href = blobUrl;
		a.download = `${safeTitle}.${ext}`;
		document.body.appendChild(a);
		a.click();
		document.body.removeChild(a);
		setTimeout(() => window.URL.revokeObjectURL(blobUrl), 1500);
		return { ok: true, mode: 'dedicated', format: fmt, fileName: `${safeTitle}.${ext}`, byteLength, exportedCount: exportedCount ?? expectedCount };
	}

	// 非 H5（如 App）：将 arraybuffer 写入 _doc/exports 并打开
	const targetFileName = `${safeTitle}.${ext}`;
	let savedPath = '';
	// #ifdef APP-PLUS
	if (typeof plus !== 'undefined' && plus.io && typeof uni.arrayBufferToBase64 === 'function') {
		try {
			const b64 = uni.arrayBufferToBase64(res.data);
			savedPath = await new Promise((resolve) => {
				plus.io.resolveLocalFileSystemURL('_doc/', (docDir) => {
					docDir.getDirectory('exports', { create: true }, (exportDir) => {
						exportDir.getFile(targetFileName, { create: true }, (entry) => {
							entry.createWriter((writer) => {
								writer.onwriteend = () => resolve(entry.toLocalURL ? entry.toLocalURL() : `_doc/exports/${targetFileName}`);
								writer.onerror = () => resolve('');
								writer.truncate(0);
								writer.write(b64);
							}, () => resolve(''));
						}, () => resolve(''));
					}, () => resolve(''));
				}, () => resolve(''));
			});
		} catch (_) {
			savedPath = '';
		}
	}
	// #endif
	return { ok: true, mode: 'dedicated', format: fmt, fileName: targetFileName, byteLength, tempFilePath: savedPath, exportedCount: exportedCount ?? expectedCount };
}
