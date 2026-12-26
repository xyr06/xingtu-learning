// F3 独立学习页统一跳转与定位规则。
// 前端路由参数只负责定位（profileId、dailyPlanId、date、可选 itemId），页面展示完全以服务端返回为准。

export const STUDY_DAY_PAGE = '/pages/profile/study-day';

const clean = value => {
	if (value === null || value === undefined) return '';
	const text = String(value).trim();
	return text === 'undefined' || text === 'null' ? '' : text;
};

const safeDecode = value => {
	const text = clean(value);
	if (!text) return '';
	try { return decodeURIComponent(text).trim(); }
	catch { return text; }
};

export const buildStudyDayUrl = ({ profileId, dailyPlanId, date, itemId } = {}) => {
	const pairs = [
		['profileId', clean(profileId)],
		['dailyPlanId', clean(dailyPlanId)],
		['date', clean(date)],
		['itemId', clean(itemId)]
	].filter(([, val]) => Boolean(val));
	if (!pairs.length) return STUDY_DAY_PAGE;
	return `${STUDY_DAY_PAGE}?${pairs.map(([k, v]) => `${k}=${encodeURIComponent(v)}`).join('&')}`;
};

export const openStudyDay = params => uni.navigateTo({ url: buildStudyDayUrl(params) });

export const parseStudyDayQuery = (options = {}) => ({
	profileId: safeDecode(options.profileId),
	dailyPlanId: safeDecode(options.dailyPlanId),
	date: safeDecode(options.date),
	itemId: safeDecode(options.itemId || options.learningItemId)
});

// 按日计划自身阶段字段或路径 milestones 日期区间解析所属阶段。
export const resolveStudyDayStage = (pathData, day) => {
	if (!day) return '';
	const direct = clean(day.stageTitle || day.phaseTitle || day.milestoneTitle || day.stage);
	if (direct) return direct;
	const milestones = Array.isArray(pathData?.milestones) ? pathData.milestones : [];
	if (!milestones.length) return '';
	const mid = clean(day.milestoneId);
	if (mid) {
		const byId = milestones.find(item => clean(item.milestoneId || item.id) === mid);
		if (byId) return clean(byId.title || byId.target || byId.stageTitle);
	}
	const date = clean(day.date);
	if (date) {
		const matched = milestones.find(item => {
			const start = clean(item.startDate || item.detail?.startDate);
			const end = clean(item.endDate || item.detail?.endDate);
			return start && end && date >= start && date <= end;
		});
		if (matched) return clean(matched.title || matched.target || matched.stageTitle);
	}
	if (Number.isInteger(day.stageIndex) && milestones[day.stageIndex]) {
		const m = milestones[day.stageIndex];
		return clean(m.title || m.target || m.stageTitle);
	}
	return '';
};

// 兼容未来独立 learningItems 与旧数据 tasks，无学习项时返回空数组而不阻断页面展示。
export const resolveStudyDayItems = day => {
	if (!day) return [];
	const raw = Array.isArray(day.learningItems) && day.learningItems.length
		? day.learningItems
		: Array.isArray(day.items) && day.items.length
			? day.items
			: Array.isArray(day.tasks) ? day.tasks : [];
	return raw.map((item, index) => ({
		...item,
		_index: index,
		_id: clean(item?.itemId || item?.learningItemId || item?.id) || String(index)
	}));
};

export const findStudyDayItemIndex = (items, itemId) => {
	const target = clean(itemId);
	if (!target || !Array.isArray(items) || !items.length) return -1;
	const exact = items.findIndex(item => clean(item?.itemId || item?.learningItemId || item?.id || item?._id) === target);
	if (exact >= 0) return exact;
	if (/^\d+$/.test(target)) {
		const idx = Number(target);
		if (idx >= 0 && idx < items.length) return idx;
	}
	return -1;
};

export const classifyStudyDayError = failure => {
	const code = Number(failure?.code || failure?.statusCode || 0);
	const message = clean(failure?.message || failure?.errMsg);
	if (code === 401 || code === 403 || /未登录|登录已失效|无权|没有权限|禁止访问/.test(message)) {
		return 'unauthorized';
	}
	if (code === 404 || /不存在|未找到/.test(message)) {
		return 'not_found';
	}
	return 'error';
};

export const resolveStudyDayViewState = ({ loading, errorKind, hasLocator, pathData, plans, day } = {}) => {
	if (loading) return 'loading';
	if (errorKind === 'unauthorized') return 'unauthorized';
	if (errorKind === 'not_found') return 'not_found';
	if (errorKind === 'error') return 'error';
	if (!hasLocator) return 'not_found';
	const list = Array.isArray(plans) ? plans : [];
	const status = clean(pathData?.dailyPlanStatus).toLowerCase();
	if (!list.length) {
		if (pathData && (status !== 'generated' || pathData.profileId || pathData.courseName)) return 'pending';
		return 'not_found';
	}
	if (!day) return 'not_found';
	return 'ready';
};

// ===== F6 阅读区：PDF/PPTX 定位、来源标识、撤回态与例题分步 =====
export const isSourceWithdrawn = source => {
	if (!source) return true;
	const status = clean(source.status).toUpperCase();
	return source.withdrawn === true || ['WITHDRAWN', 'DELETED', 'INVALID', 'UNAVAILABLE', 'REVOKED'].includes(status);
};

export const formatSourceLocator = source => {
	if (!source) return '';
	const locator = clean(source.locator);
	const title = clean(source.title || source.fileName);
	const ext = clean(source.fileType || source.fileExt).toLowerCase()
		|| (/\.pptx$/i.test(title) ? 'pptx' : /\.pdf$/i.test(title) ? 'pdf' : '');
	const pageNo = Number(source.pageNo || source.page || source.slideNo || 0);
	if (locator) {
		if (ext === 'pptx' && /^第?\s*\d+\s*页/.test(locator)) {
			return locator.replace(/^第?\s*(\d+)\s*页/, '第 $1 张幻灯片');
		}
		return locator;
	}
	if (pageNo > 0) {
		return ext === 'pptx' ? `第 ${pageNo} 张幻灯片` : `第 ${pageNo} 页`;
	}
	return ext ? ext.toUpperCase() : '';
};

export const sourceOriginLabel = source => {
	if (!source) return '';
	if (isSourceWithdrawn(source)) return '来源已撤回';
	const origin = clean(source.origin || source.sourceKind || source.generationSource).toUpperCase();
	if (origin === 'GENERATED' || origin === 'MODEL_ASSISTED' || origin === 'DERIVED') return '据课件生成';
	return '用户课件原文';
};

export const splitExampleSteps = example => {
	const raw = clean(example);
	if (!raw) return [];
	return raw.split(/\r?\n+/).map(line => line.trim()).filter(Boolean);
};

// ===== F8b 练习状态标签：区分独立答对、提示后答对、已练 =====
export const practiceMasteryLabel = ({ resultState, usedHint } = {}) => {
	if (resultState === 'correct') return usedHint ? '提示后答对' : '独立答对';
	if (resultState === 'wrong') return '已练 · 待复盘';
	if (resultState === 'graded') return '已练';
	return '';
};

// ===== F10 整卷报告按知识点聚合表现 =====
export const summarizeKnowledgePerformance = (resultItems = []) => {
	if (!Array.isArray(resultItems) || !resultItems.length) return [];
	const groups = new Map();
	for (const item of resultItems) {
		const q = item?.question || {};
		const rawList = Array.isArray(q.knowledgePoints) && q.knowledgePoints.length
			? q.knowledgePoints
			: [q.knowledgePoint || q.topic || q.chapterTitle];
		const names = [...new Set(rawList.map(clean).filter(Boolean))];
		if (!names.length) continue;
		const full = Number(q.questionScore || 0);
		const score = Number(item?.answer?.score || 0);
		const passed = full > 0 ? score >= full - 0.01 : Boolean(item?.answer?.isCorrect);
		for (const name of names) {
			const current = groups.get(name) || { name, total: 0, correct: 0, needsReview: 0 };
			current.total += 1;
			if (passed) current.correct += 1;
			else current.needsReview += 1;
			groups.set(name, current);
		}
	}
	return Array.from(groups.values()).map(g => ({
		...g,
		rate: g.total ? Math.round((g.correct * 100) / g.total) : 0
	}));
};

// ===== F11 收口：检测报告逐题复盘进度口径（按当前激活标签明确区分全卷与错题） =====
export const computePracticeReviewProgress = ({
	resultItems = [],
	reviewedMap = {},
	filter = 'all',
	isReviewCandidate = () => false,
	itemKey = (item) => item?.question?.questionItemId || `question-${item?.index || 0}`
} = {}) => {
	const items = Array.isArray(resultItems) ? resultItems : [];
	const reviewed = reviewedMap && typeof reviewedMap === 'object' ? reviewedMap : {};
	const targetItems = filter === 'review' ? items.filter(isReviewCandidate) : items;
	const total = targetItems.length;
	const readCount = targetItems.filter(item => Boolean(reviewed[itemKey(item)])).length;
	const percent = total ? Math.round((readCount * 100) / total) : 100;
	if (filter === 'review') {
		return {
			total,
			readCount,
			percent,
			label: total ? `错题已读 ${readCount}/${total}` : '暂无错题'
		};
	}
	return {
		total,
		readCount,
		percent,
		label: total ? `全卷已读 ${readCount}/${total}` : '复盘完成'
	};
};

// ===== F11 收口：路径草稿周期胶囊优先展示有效学习日数 =====
const positiveInt = value => {
	const n = Number(value);
	return Number.isFinite(n) && n > 0 ? Math.round(n) : 0;
};

const inclusiveCalendarDays = (startDate, endDate) => {
	if (!startDate || !endDate) return 0;
	const start = new Date(`${String(startDate).slice(0, 10)}T00:00:00Z`);
	const end = new Date(`${String(endDate).slice(0, 10)}T00:00:00Z`);
	if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || start > end) return 0;
	return Math.round((end - start) / 86400000) + 1;
};

export const resolvePathPeriodSummary = ({ payload = {}, startDate = '', endDate = '', range = '' } = {}) => {
	const lp = payload?.learningPath || payload?.learning_path || {};
	const pg = payload?.phaseGoal || payload?.phase_goal || {};
	const dailyPlans = Array.isArray(lp.dailyPlans) ? lp.dailyPlans : Array.isArray(lp.daily_plans) ? lp.daily_plans : [];
	const effectiveDays = positiveInt(lp.learningDays ?? lp.learning_days)
		|| positiveInt(payload?.learningDays ?? payload?.learning_days)
		|| positiveInt(pg.learningDays ?? pg.learning_days)
		|| (dailyPlans.length > 0 ? dailyPlans.length : 0)
		|| positiveInt(pg.plannedDays ?? pg.planned_days)
		|| positiveInt(lp.plannedDays ?? lp.planned_days);
	if (effectiveDays > 0) {
		return {
			range,
			days: effectiveDays,
			isLearningDays: true,
			pillText: `${range ? '共 ' : ''}${effectiveDays} 个学习日`
		};
	}
	const calendarDays = inclusiveCalendarDays(startDate, endDate);
	return {
		range,
		days: calendarDays,
		isLearningDays: false,
		pillText: calendarDays > 0 ? `${range ? '共 ' : ''}${calendarDays} 天` : ''
	};
};

// ===== F11 收口：星图聊天页 ?sessionId=... 参数解析 =====
export const parseChatSessionQuery = (options = {}, href = '') => {
	const direct = safeDecode(options?.sessionId || options?.session_id);
	if (direct) return direct;
	const rawHref = clean(href);
	if (!rawHref) return '';
	const match = /[?&#](?:sessionId|session_id)=([^&#]+)/i.exec(rawHref);
	return match ? safeDecode(match[1]) : '';
};

// ===== F11 收口：重复导入（reused=true 或消息 ID 已存在）不重复追加消息 =====
const messageIdentity = msg => {
	if (!msg || typeof msg !== 'object') return '';
	return clean(msg.id || msg.messageId || msg.eventId);
};

export const shouldAppendFollowUpMessage = (existingMessages = [], importData = {}) => {
	const followUp = importData?.followUpMessage;
	if (!followUp || typeof followUp !== 'object') return false;
	if (importData?.reused === true) return false;
	const list = Array.isArray(existingMessages) ? existingMessages : [];
	const followUpId = messageIdentity(followUp);
	if (followUpId && list.some(item => messageIdentity(item) === followUpId)) {
		return false;
	}
	const followUpArtifactId = clean(followUp?.artifact?.artifactId);
	if (followUpArtifactId && list.some(item => clean(item?.artifact?.artifactId) === followUpArtifactId)) {
		return false;
	}
	return true;
};

// ===== F11 收口：429 活动任务满额冲突数据提取 =====
export const extractActiveRunsConflict = error => {
	if (!error || typeof error !== 'object') return null;
	const candidates = [error?.data?.data, error?.data, error];
	const code = Number(error?.code || error?.status || error?.statusCode || error?.data?.code || 0);
	for (const candidate of candidates) {
		if (!candidate || typeof candidate !== 'object') continue;
		const runs = Array.isArray(candidate.activeRuns) ? candidate.activeRuns : null;
		const hasQuota = candidate.activeCount !== undefined || candidate.activeLimit !== undefined;
		if (runs || (code === 429 && hasQuota)) {
			const normalizedRuns = (runs || [])
				.filter(item => item && clean(item.runId || item.id))
				.map(item => ({
					runId: clean(item.runId || item.id),
					title: clean(item.title || item.goal || item.mode) || '进行中任务',
					status: clean(item.status).toUpperCase() || 'RUNNING'
				}));
			const activeCount = Number(candidate.activeCount ?? normalizedRuns.length) || normalizedRuns.length;
			const activeLimit = Number(candidate.activeLimit ?? activeCount) || activeCount;
			return {
				activeCount,
				activeLimit,
				activeRuns: normalizedRuns,
				message: clean(error?.data?.message || error?.message)
					|| `当前进行中任务已达上限（${activeCount}/${activeLimit}），请先取消占用任务后继续对话。`
			};
		}
	}
	return null;
};



