// F3 核对：node scripts/check-study-day-nav.mjs
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const source = readFileSync(fileURLToPath(new URL('../utils/studyDayNav.js', import.meta.url)), 'utf8');
const {
	buildStudyDayUrl, parseStudyDayQuery, resolveStudyDayStage,
	resolveStudyDayItems, findStudyDayItemIndex, classifyStudyDayError, resolveStudyDayViewState,
	isSourceWithdrawn, formatSourceLocator, sourceOriginLabel, splitExampleSteps, practiceMasteryLabel,
	summarizeKnowledgePerformance, computePracticeReviewProgress, resolvePathPeriodSummary,
	parseChatSessionQuery, shouldAppendFollowUpMessage, extractActiveRunsConflict
} = await import(`data:text/javascript;base64,${Buffer.from(source).toString('base64')}`);

let failed = 0;
const check = (name, actual, expected) => {
	const ok = JSON.stringify(actual) === JSON.stringify(expected);
	if (!ok) failed += 1;
	console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${ok ? '' : ` -> 期望 ${JSON.stringify(expected)}，实际 ${JSON.stringify(actual)}`}`);
};

check('构建带学习项的统一跳转链接',
	buildStudyDayUrl({ profileId: 'P1', dailyPlanId: 'DP1', itemId: 'ITEM-2' }),
	'/pages/profile/study-day?profileId=P1&dailyPlanId=DP1&itemId=ITEM-2');

check('构建仅日计划 ID 链接并忽略空值',
	buildStudyDayUrl({ profileId: '', dailyPlanId: 'DP1', date: undefined, itemId: null }),
	'/pages/profile/study-day?dailyPlanId=DP1');

check('解析并解码路由参数',
	parseStudyDayQuery({ profileId: 'P%201', dailyPlanId: 'DP1', learningItemId: 'ITEM-3' }),
	{ profileId: 'P 1', dailyPlanId: 'DP1', date: '', itemId: 'ITEM-3' });

const pathData = {
	profileId: 'P1', courseName: '会计学', dailyPlanStatus: 'generated',
	milestones: [
		{ title: '第一阶段 · 会计入门与会计循环', startDate: '2026-12-14', endDate: '2026-12-16' },
		{ title: '第二阶段 · 存货与金融资产', startDate: '2026-12-17', endDate: '2026-12-18' }
	]
};
check('按日期区间匹配所属阶段',
	resolveStudyDayStage(pathData, { date: '2026-12-14' }),
	'第一阶段 · 会计入门与会计循环');

check('按 milestoneId 匹配所属阶段',
	resolveStudyDayStage({ milestones: [{ milestoneId: 'M1', title: '第 1 章 · 总论' }] }, { milestoneId: 'M1', date: '2026-12-14' }),
	'第 1 章 · 总论');

check('旧数据无 learningItems 时兼容 tasks 并可按索引定位',
	findStudyDayItemIndex(resolveStudyDayItems({ tasks: [{ title: '要素' }, { title: '等式' }] }), '1'),
	1);

check('新数据按显式 itemId 定位',
	findStudyDayItemIndex(resolveStudyDayItems({ learningItems: [{ itemId: 'kp-1', title: '要素' }, { itemId: 'kp-2', title: '等式' }] }), 'kp-2'),
	1);

check('错误分类：403 归为无权访问', classifyStudyDayError({ code: 403, message: '无权访问' }), 'unauthorized');
check('错误分类：404 归为计划不存在', classifyStudyDayError({ code: 404, message: '不存在' }), 'not_found');
check('错误分类：500 归为普通错误', classifyStudyDayError({ code: 500, message: '服务异常' }), 'error');

check('视图状态：加载中', resolveStudyDayViewState({ loading: true }), 'loading');
check('视图状态：无权访问', resolveStudyDayViewState({ loading: false, errorKind: 'unauthorized', hasLocator: true }), 'unauthorized');
check('视图状态：每日计划待生成', resolveStudyDayViewState({ loading: false, errorKind: '', hasLocator: true, pathData: { profileId: 'P1', dailyPlanStatus: 'pending' }, plans: [] }), 'pending');
check('视图状态：计划不存在（无匹配日计划）', resolveStudyDayViewState({ loading: false, errorKind: '', hasLocator: true, pathData, plans: [{ dailyPlanId: 'DP1' }], day: null }), 'not_found');
check('视图状态：缺少定位参数', resolveStudyDayViewState({ loading: false, errorKind: '', hasLocator: false, pathData, plans: [{ dailyPlanId: 'DP1' }], day: null }), 'not_found');
check('视图状态：正常就绪', resolveStudyDayViewState({ loading: false, errorKind: '', hasLocator: true, pathData, plans: [{ dailyPlanId: 'DP1' }], day: { dailyPlanId: 'DP1' } }), 'ready');

check('F6 PDF 来源显示页码', formatSourceLocator({ title: 'ch1_总论.pdf', pageNo: 6 }), '第 6 页');
check('F6 PPTX 来源显示幻灯片定位', formatSourceLocator({ title: 'ch5_金融资产.pptx', pageNo: 12 }), '第 12 张幻灯片');
check('F6 PPTX 文本页码归一为幻灯片', formatSourceLocator({ fileType: 'pptx', locator: '第 8 页' }), '第 8 张幻灯片');
check('F6 用户课件与生成讲解来源标识区分', [
	sourceOriginLabel({ title: 'ch1_总论.pdf' }),
	sourceOriginLabel({ title: 'ch1_总论.pdf', origin: 'GENERATED' }),
	sourceOriginLabel({ title: 'ch1_总论.pdf', status: 'WITHDRAWN' })
], ['用户课件原文', '据课件生成', '来源已撤回']);
check('F6 撤回来源判定', isSourceWithdrawn({ status: 'WITHDRAWN' }), true);
check('F6 例题分步拆行', splitExampleSteps('第一步：辨认科目\n第二步：判断借贷\n\n第三步：核对平衡'), ['第一步：辨认科目', '第二步：判断借贷', '第三步：核对平衡']);
check('F8b 练习状态标签区分', [
	practiceMasteryLabel({ resultState: 'correct', usedHint: false }),
	practiceMasteryLabel({ resultState: 'correct', usedHint: true }),
	practiceMasteryLabel({ resultState: 'wrong', usedHint: false }),
	practiceMasteryLabel({ resultState: 'graded', usedHint: false })
], ['独立答对', '提示后答对', '已练 · 待复盘', '已练']);
check('F10 按知识点聚合整卷表现（兼容数组 knowledgePoints）', summarizeKnowledgePerformance([
	{ question: { knowledgePoints: ['会计要素', '会计等式'], questionScore: 10 }, answer: { score: 10 } },
	{ question: { knowledgePoint: '会计要素', questionScore: 10 }, answer: { score: 5 } },
	{ question: { knowledgePoint: '借贷记账法', questionScore: 10 }, answer: { score: 10 } }
]), [
	{ name: '会计要素', total: 2, correct: 1, needsReview: 1, rate: 50 },
	{ name: '会计等式', total: 1, correct: 1, needsReview: 0, rate: 100 },
	{ name: '借贷记账法', total: 1, correct: 1, needsReview: 0, rate: 100 }
]);

// ===== F11 视觉与后端适配收口用例 =====
const samplePracticeItems = [
	{ index: 0, question: { questionItemId: 'q1', questionScore: 25 }, answer: { score: 25 } },
	{ index: 1, question: { questionItemId: 'q2', questionScore: 25 }, answer: { score: 0 } },
	{ index: 2, question: { questionItemId: 'q3', questionScore: 25 }, answer: { score: 25 } },
	{ index: 3, question: { questionItemId: 'q4', questionScore: 25 }, answer: { score: 25 } }
];
const isWrong = item => Number(item?.answer?.score || 0) < Number(item?.question?.questionScore || 0);
check('DEF-21 全部题目标签下按全卷总题数计分母', computePracticeReviewProgress({
	resultItems: samplePracticeItems,
	reviewedMap: { q2: true },
	filter: 'all',
	isReviewCandidate: isWrong
}), { total: 4, readCount: 1, percent: 25, label: '全卷已读 1/4' });

check('DEF-21 错题标签下明确标注错题已读与错题分母', computePracticeReviewProgress({
	resultItems: samplePracticeItems,
	reviewedMap: { q2: true },
	filter: 'review',
	isReviewCandidate: isWrong
}), { total: 1, readCount: 1, percent: 100, label: '错题已读 1/1' });

check('DEF-21 满分无错题时错题标签显示暂无错题', computePracticeReviewProgress({
	resultItems: [samplePracticeItems[0]],
	reviewedMap: { q1: true },
	filter: 'review',
	isReviewCandidate: isWrong
}), { total: 0, readCount: 0, percent: 100, label: '暂无错题' });

check('DEF-24 路径周期胶囊优先展示有效学习日数（plannedDays/learningDays）', resolvePathPeriodSummary({
	payload: { phaseGoal: { plannedDays: 12 }, learningPath: { startDate: '2026-12-14', endDate: '2026-12-29' } },
	startDate: '2026-12-14',
	endDate: '2026-12-29',
	range: '12月14日 → 12月29日'
}), { range: '12月14日 → 12月29日', days: 12, isLearningDays: true, pillText: '共 12 个学习日' });

check('DEF-24 路径周期无有效学习日字段时回退自然日天数', resolvePathPeriodSummary({
	payload: { learningPath: { startDate: '2026-12-14', endDate: '2026-12-29' } },
	startDate: '2026-12-14',
	endDate: '2026-12-29',
	range: '12月14日 → 12月29日'
}), { range: '12月14日 → 12月29日', days: 16, isLearningDays: false, pillText: '共 16 天' });

check('DEF-22 解析路由 query 与 H5 hash 中的 sessionId', [
	parseChatSessionQuery({ sessionId: 'sess-001' }),
	parseChatSessionQuery({}, 'http://127.0.0.1:19292/#/pages/starchat/starchat?sessionId=sess%20002&foo=1'),
	parseChatSessionQuery({}, 'http://127.0.0.1:19292/#/pages/starchat/starchat')
], ['sess-001', 'sess 002', '']);

check('重复导入 reused=true 或消息 ID 已存在时不重复追加消息', [
	shouldAppendFollowUpMessage([], { reused: false, followUpMessage: { id: 'm-1', content: '已导入' } }),
	shouldAppendFollowUpMessage([], { reused: true, followUpMessage: { id: 'm-1', content: '已导入' } }),
	shouldAppendFollowUpMessage([{ id: 'm-1', content: '已导入' }], { reused: false, followUpMessage: { id: 'm-1', content: '已导入' } }),
	shouldAppendFollowUpMessage([{ artifact: { artifactId: 'a-1' } }], { followUpMessage: { artifact: { artifactId: 'a-1' } } })
], [true, false, false, false]);

check('429 活动任务满额响应提取 activeCount/activeLimit/activeRuns', extractActiveRunsConflict({
	code: 429,
	message: '当前进行中任务已达上限',
	data: {
		code: 429,
		message: '当前进行中任务已达上限（3/3）',
		data: {
			activeCount: 3,
			activeLimit: 3,
			activeRuns: [
				{ runId: 'run-1', title: '构建会计学画像', status: 'WAITING_INPUT' },
				{ runId: 'run-2', title: '学习答疑', status: 'RUNNING' }
			]
		}
	}
}), {
	activeCount: 3,
	activeLimit: 3,
	activeRuns: [
		{ runId: 'run-1', title: '构建会计学画像', status: 'WAITING_INPUT' },
		{ runId: 'run-2', title: '学习答疑', status: 'RUNNING' }
	],
	message: '当前进行中任务已达上限（3/3）'
});

check('非 429 普通错误不触发活动任务冲突横幅', extractActiveRunsConflict({ code: 500, message: '服务异常' }), null);

const totalCount = 33;
console.log(failed ? `\n${failed} 项未通过` : `\n全部通过（${totalCount} 项）`);
process.exit(failed ? 1 : 0);
