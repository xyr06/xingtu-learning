// 旧版后端接口 -> v2 视图模型适配层（仅在 ds=live 且 V2_CAPABILITIES 对应开关未开启时启用）

import { getCurrentLearningPathApi, getTodayLearningPlanApi } from '@/api/path.js';
import { resolveStudyDayItems, resolveStudyDayStage, parseStudyDayQuery } from '@/utils/studyDayNav.js';

export async function loadLegacyDay(query = {}) {
	const parsed = parseStudyDayQuery(query);
	const profileId = parsed.profileId || query.projectId || '';
	const dailyPlanId = parsed.dailyPlanId || query.dayId || '';
	const date = parsed.date || '';

	if (!profileId && !dailyPlanId && !date) {
		const err = new Error('缺少日计划定位参数，请从首页、学习中心或学习路径进入。');
		err.code = 404;
		err.kind = 'legacy_missing';
		throw err;
	}

	const params = profileId ? { profileId } : {};
	const res = await getCurrentLearningPathApi(params, { cache: false, hideToast: true });
	const pathData = res?.data;
	if (!pathData) {
		const err = new Error('未找到对应的学习计划。');
		err.code = 404;
		err.kind = 'not_found';
		throw err;
	}

	const plans = [...(pathData.dailyPlans || [])].sort((a, b) =>
		String(a.date || '').localeCompare(String(b.date || ''))
	);
	if (!plans.length) {
		const err = new Error('当前项目的每日学习计划正在准备中。');
		err.code = 202;
		err.kind = 'preparing';
		err.projectTitle = pathData.courseName || '';
		throw err;
	}

	let idx = -1;
	if (dailyPlanId) idx = plans.findIndex(p => String(p.dailyPlanId) === String(dailyPlanId));
	if (idx < 0 && date) idx = plans.findIndex(p => String(p.date) === String(date));
	if (idx < 0 && !dailyPlanId && !date) idx = 0;

	if (idx < 0) {
		const err = new Error('该学习日链接已过期或无对应映射，可先返回所属项目日目录查看。');
		err.code = 404;
		err.kind = 'legacy_unmapped';
		err.projectTitle = pathData.courseName || '';
		err.fallbackDayId = plans[0]?.dailyPlanId || '';
		err.profileId = pathData.profileId || profileId;
		throw err;
	}

	const day = plans[idx];
	const items = resolveStudyDayItems(day);
	const completedIndexes = Array.isArray(day.completedTaskIndexes) ? day.completedTaskIndexes : [];
	const units = items.map((item, i) => {
		const done = completedIndexes.includes(i);
		return {
			unitId: item._id || `legacy-${i}`,
			ordinal: i + 1,
			title: item.title || `学习单元 ${i + 1}`,
			minutes: Number(item.estimatedMinutes || 20),
			status: done ? 'COMPLETED' : 'NOT_STARTED',
			kind: 'unit',
			criterion: item.goal || item.summary || ''
		};
	});

	// 将第一个未完成单元标为当前进行中
	const firstTodo = units.find(u => u.status === 'NOT_STARTED');
	if (firstTodo) firstTodo.status = 'IN_PROGRESS';

	const sources = (day.dayDetail?.materialResources || []).map((r, idx2) => ({
		materialId: r.materialId || `mat-${idx2}`,
		label: r.title || r.fileName || '关联课件',
		pages: Number(r.pageCount || r.pages || 0),
		defaultPage: Number(r.pageNo || 1)
	}));

	return {
		projectId: String(pathData.profileId || profileId),
		projectTitle: pathData.courseName || '学习项目',
		stageTitle: resolveStudyDayStage(pathData, day),
		dayId: String(day.dailyPlanId || ''),
		date: day.date || '',
		dayIndex: idx + 1,
		planRev: Number(pathData.version || 1),
		title: day.title || '今日学习',
		objective: day.expectedOutcome || day.knowledgePoint || '按下方学习安排逐步完成今天的核心单元与检测。',
		minutesPlanned: Number(day.estimatedMinutes || units.reduce((a, b) => a + b.minutes, 0)),
		completedUnits: completedIndexes.length,
		totalUnits: units.length,
		assessment: { minutes: 20, status: 'PENDING' },
		units,
		sources,
		revision: Number(pathData.version || 1),
		__legacy: true,
		__rawPathData: pathData,
		__rawDay: day
	};
}

export async function loadLegacyToday() {
	const res = await getTodayLearningPlanApi();
	const raw = res?.data;
	if (!raw) return null;
	const list = Array.isArray(raw.plans) ? raw.plans : (raw.dailyPlan ? [raw] : []);
	if (!list.length) return null;
	return {
		__legacy: true,
		raw
	};
}
