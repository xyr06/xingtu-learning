// 学习项目列表、项目概览、路径、日历、知识树与学习报告联调样本

import jointSample from './joint-sample.v1.json';
import { expandRules } from '@/utils/calendar.js';

const acctCal = expandRules({
	rules: jointSample.profileCase.calendar.rules,
	off: jointSample.profileCase.calendar.off,
	examDate: jointSample.profileCase.examDate
});

export const MOCK_PROJECTS = [
	{
		projectId: 'metrics',
		title: '计量经济学',
		goal: '期末备考 · 掌握经典线性回归与回归报告解读',
		status: 'ACTIVE', // ACTIVE | DRAFT | PAUSED | COMPLETED
		statusLabel: '进行中',
		stageTitle: '第一阶段 · 经典线性回归模型',
		examDate: '2026-12-30',
		dayIndex: 4,
		totalDays: 14,
		todayDate: '2026-12-14',
		todayDayId: 'd4',
		todayTitle: '普通最小二乘法',
		todayMinutesPlanned: 180,
		todayMinutesDone: 40,
		todayCompletedUnits: 2,
		todayTotalUnits: 6,
		nextUnitId: 'u3',
		nextUnitTitle: '多元回归模型',
		nextUnitOrdinal: 3,
		nextUnitMinutes: 25,
		overallProgress: 29,
		weakCount: 2,
		assessmentStatus: 'PENDING'
	},
	{
		projectId: 'acct',
		title: '会计学',
		goal: '通过期末考试 · 零基础入门会计分录与三大报表',
		status: 'ACTIVE',
		statusLabel: '进行中',
		stageTitle: '第一阶段 · 会计要素与复式记账',
		examDate: '2026-12-30',
		dayIndex: 1,
		totalDays: acctCal.studyDays,
		todayDate: '2026-12-14',
		todayDayId: 'acct-d1',
		todayTitle: '会计等式与借贷记账法',
		todayMinutesPlanned: 120,
		todayMinutesDone: 0,
		todayCompletedUnits: 0,
		todayTotalUnits: 4,
		nextUnitId: 'u1',
		nextUnitTitle: '资产负债表恒等式',
		nextUnitOrdinal: 1,
		nextUnitMinutes: 30,
		overallProgress: 7,
		weakCount: 0,
		assessmentStatus: 'NOT_DUE'
	},
	{
		projectId: 'py-excel',
		title: 'Python 分析 Excel 实战',
		goal: '无固定截止日 · 按阶段滚动推进日常报表自动化',
		status: 'DRAFT',
		statusLabel: '待确认画像',
		draftKind: 'profile',
		draftId: 'p1',
		stageTitle: '画像草稿待确认',
		examDate: '',
		dayIndex: 0,
		totalDays: 15,
		todayMinutesPlanned: 0,
		todayMinutesDone: 0,
		overallProgress: 0,
		weakCount: 0
	},
	{
		projectId: 'prob-review',
		title: '概率论与数理统计',
		goal: '已完成全部 10 个学习日与最终综合测评',
		status: 'COMPLETED',
		statusLabel: '已完成',
		stageTitle: '最终阶段 · 综合复盘',
		examDate: '2026-12-08',
		dayIndex: 10,
		totalDays: 10,
		todayMinutesPlanned: 0,
		todayMinutesDone: 0,
		overallProgress: 100,
		weakCount: 1
	}
];

export const MOCK_PATH = {
	projectId: 'metrics',
	projectTitle: '计量经济学',
	totalStudyDays: 14,
	totalMinutes: 2220,
	dateRange: '12 月 11 日 — 12 月 29 日（12 月 30 日考试不排课）',
	materialScope: '主课件《第 1–5 讲计量经济学讲义》（优先级 1），辅助参考《计量经济学导论》对应章节',
	tradeoffNote: '按期末考试目标组织，将矩阵推导列为可选展开项，优先确保 OLS 性质、回归表解读与经典假设检验的熟练度。',
	phases: [
		{
			phaseId: 'ph1',
			ordinal: 1,
			title: '第一阶段 · 经典线性回归模型',
			dateRange: '12 月 11 日 — 12 月 17 日',
			daysCount: 6,
			minutes: 1020,
			status: 'CURRENT',
			goal: '理解最小二乘原理、一元与多元估计、CLRM 六项基本假设、BLUE 与回归报告完整解读。',
			dependencies: '前置：概率论中的期望、方差、协方差基础',
			materials: '第 1 讲 导论（P1–28）、第 2 讲 普通最小二乘法（P1–48）',
			reason: '期末计算题与简答题占比超过 45%，先夯实 OLS 核心概念能大幅降低后续假设检验的学习阻力。',
			required: ['残差平方和与 OLS 估计', '偏回归系数解读', 'CLRM 六大假设与 BLUE', '拟合优度与调整后 R²'],
			optional: ['矩阵求导完整证明', '高斯—马尔可夫定理代数证明'],
			acceptance: '阶段末综合测评 ≥ 80 分，能独立解读真实回归表并回答 P47 六个思考问题。',
			days: [
				{ dayId: 'd1', date: '2026-12-11', dayIndex: 1, title: '计量经济学导论与数据类型', minutes: 120, status: 'COMPLETED' },
				{ dayId: 'd2', date: '2026-12-12', dayIndex: 2, title: '总体回归函数与样本回归函数', minutes: 180, status: 'COMPLETED' },
				{ dayId: 'd3', date: '2026-12-13', dayIndex: 3, title: '一元回归推导与残差性质', minutes: 180, status: 'COMPLETED' },
				{ dayId: 'd4', date: '2026-12-14', dayIndex: 4, title: '普通最小二乘法', minutes: 180, status: 'IN_PROGRESS' },
				{ dayId: 'd5', date: '2026-12-15', dayIndex: 5, title: '区间估计与单个系数 t 检验', minutes: 180, status: 'NOT_STARTED' },
				{ dayId: 'd6', date: '2026-12-17', dayIndex: 6, title: '第一阶段综合测评与复盘', minutes: 180, status: 'NOT_STARTED', isPhaseExam: true }
			]
		},
		{
			phaseId: 'ph2',
			ordinal: 2,
			title: '第二阶段 · 放宽基本假设与诊断修正',
			dateRange: '12 月 18 日 — 12 月 24 日',
			daysCount: 5,
			minutes: 780,
			status: 'UPCOMING',
			goal: '识别并处理异方差、序列相关与多重共线性，掌握 WLS、稳健标准误与 VIF 诊断。',
			dependencies: '依赖第一阶段：CLRM 假设与 OLS 方差推导',
			materials: '第 3 讲 异方差、第 4 讲 序列相关、第 5 讲 多重共线性',
			reason: '紧跟第一阶段假设清单逐项“破案”，保持概念连贯。',
			required: ['异方差后果与 White 检验', 'DW 检验与序列相关', '多重共线性识别与缓解'],
			optional: ['GLS 矩阵变换推导'],
			acceptance: '能根据回归诊断输出指出违背的假设并给出正确修正手段。',
			days: [
				{ dayId: 'd7', date: '2026-12-18', dayIndex: 7, title: '异方差的后果与检验', minutes: 150, status: 'NOT_STARTED' },
				{ dayId: 'd8', date: '2026-12-19', dayIndex: 8, title: '加权最小二乘与稳健标准误', minutes: 180, status: 'NOT_STARTED' },
				{ dayId: 'd9', date: '2026-12-21', dayIndex: 9, title: '序列相关识别与修正', minutes: 150, status: 'NOT_STARTED' },
				{ dayId: 'd10', date: '2026-12-22', dayIndex: 10, title: '多重共线性与模型设定偏误', minutes: 150, status: 'NOT_STARTED' },
				{ dayId: 'd11', date: '2026-12-24', dayIndex: 11, title: '第二阶段综合测评', minutes: 150, status: 'NOT_STARTED', isPhaseExam: true }
			]
		},
		{
			phaseId: 'ph3',
			ordinal: 3,
			title: '第三阶段 · 考前冲刺与真题套卷',
			dateRange: '12 月 26 日 — 12 月 29 日',
			daysCount: 3,
			minutes: 420,
			status: 'UPCOMING',
			goal: '针对薄弱知识点查漏补缺，完成 2 套全真模拟卷与最终综合测评。',
			dependencies: '依赖前两阶段全部核心知识点',
			materials: '历年期末真题与个人错题本',
			reason: '预留 25 日请假休息，考前集中训练审题速度与规范表达。',
			required: ['薄弱知识点回顾', '全真限时模拟', '考前易错清单复盘'],
			optional: ['拓展案例阅读'],
			acceptance: '最终综合测评达到目标分数并清空高危错题。',
			days: [
				{ dayId: 'd12', date: '2026-12-26', dayIndex: 12, title: '薄弱点专项突破', minutes: 150, status: 'NOT_STARTED' },
				{ dayId: 'd13', date: '2026-12-28', dayIndex: 13, title: '全真模拟测试与订正', minutes: 150, status: 'NOT_STARTED' },
				{ dayId: 'd14', date: '2026-12-29', dayIndex: 14, title: '最终综合测评与考前总览', minutes: 120, status: 'NOT_STARTED', isPhaseExam: true }
			]
		}
	]
};

export const MOCK_CALENDAR = {
	projectId: 'metrics',
	projectTitle: '计量经济学',
	year: 2026,
	month: 12,
	examDate: '2026-12-30',
	offDays: {
		'2026-12-16': '休息',
		'2026-12-20': '休息',
		'2026-12-23': '休息',
		'2026-12-25': '请假',
		'2026-12-27': '休息'
	},
	days: MOCK_PATH.phases.flatMap(ph => ph.days.map(d => ({ ...d, phaseId: ph.phaseId, phaseTitle: ph.title })))
};

export const MOCK_KNOWLEDGE = {
	projectId: 'metrics',
	projectTitle: '计量经济学',
	chapters: [
		{
			chapterId: 'ch1',
			title: '第 1 讲 · 导论与回归基础',
			nodes: [
				{
					nodeId: 'prfSrf',
					title: '总体回归函数与样本回归函数',
					mastery: 'STABLE',
					unitId: 'u1',
					dayId: 'd2',
					dependencies: [],
					sourceRef: '第 1 讲 P12–18',
					evidence: [
						{ date: '2026-12-12', kind: '独立答对', detail: '随堂练习与日测全部独立作答正确' }
					]
				}
			]
		},
		{
			chapterId: 'ch2',
			title: '第 2 讲 · 普通最小二乘法（OLS）',
			nodes: [
				{
					nodeId: 'olsPrinciple',
					title: '普通最小二乘法原理与残差平方和',
					mastery: 'STABLE',
					unitId: 'u1',
					dayId: 'd4',
					dependencies: ['总体回归函数与样本回归函数'],
					sourceRef: '第 2 讲 P5–7',
					evidence: [
						{ date: '2026-12-14', kind: '独立答对', detail: '独立算对残差平方和 SSE = 14，并完成散点交互演示' }
					]
				},
				{
					nodeId: 'simpleOls',
					title: '一元回归模型计算与预测',
					mastery: 'TRANSFER',
					unitId: 'u2',
					dayId: 'd4',
					dependencies: ['普通最小二乘法原理与残差平方和'],
					sourceRef: '第 2 讲 P8–16',
					evidence: [
						{ date: '2026-12-14', kind: '迁移应用', detail: '独立完成身高体重预测计算并指出外推局限' }
					]
				},
				{
					nodeId: 'partialCoefficient',
					title: '多元回归与偏回归系数',
					mastery: 'GUIDED',
					unitId: 'u5',
					dayId: 'd4',
					dependencies: ['一元回归模型计算与预测'],
					sourceRef: '第 2 讲 P17–22, P40',
					evidence: [
						{ date: '2026-12-14', kind: '提示后完成', detail: '在提示下补全了“保持其他变量不变”前提，需再做独立变式巩固' }
					]
				},
				{
					nodeId: 'olsAssumptions',
					title: '经典线性回归模型基本假设',
					mastery: 'REVIEW',
					unitId: 'u4',
					dayId: 'd4',
					dependencies: ['多元回归与偏回归系数'],
					sourceRef: '第 2 讲 P28–30',
					evidence: [
						{ date: '2026-12-14', kind: '概念混淆', detail: '异方差对无偏性的影响答错 1 次，建议明日安排 10 分钟辨析' }
					]
				},
				{
					nodeId: 'blueProperty',
					title: 'OLS 统计性质与 BLUE',
					mastery: 'BASIC',
					unitId: 'u4',
					dayId: 'd4',
					dependencies: ['经典线性回归模型基本假设'],
					sourceRef: '第 2 讲 P31–35',
					evidence: [
						{ date: '2026-12-14', kind: '独立完成', detail: '准确复述 BLUE 定义，尚未完成跨题型迁移检测' }
					]
				},
				{
					nodeId: 'goodnessOfFit',
					title: '拟合优度 R² 与调整后的 R²',
					mastery: 'EXPOSED',
					unitId: 'u6',
					dayId: 'd4',
					dependencies: ['多元回归与偏回归系数'],
					sourceRef: '第 2 讲 P42–46',
					evidence: [
						{ date: '2026-12-14', kind: '已接触', detail: '待完成本单元随堂练习' }
					]
				}
			]
		},
		{
			chapterId: 'ch3',
			title: '第 3 讲 · 异方差与诊断',
			nodes: [
				{
					nodeId: 'heteroscedasticity',
					title: '异方差检验与稳健标准误',
					mastery: 'UNSEEN',
					unitId: 'u4',
					dayId: 'd7',
					dependencies: ['经典线性回归模型基本假设', 'OLS 统计性质与 BLUE'],
					sourceRef: '第 3 讲 P1–26',
					evidence: []
				}
			]
		}
	]
};

export const MOCK_REPORT = {
	projectId: 'metrics',
	projectTitle: '计量经济学',
	dayId: 'd4',
	date: '2026-12-14',
	dayIndex: 4,
	title: '第 4 天学习总结 · 普通最小二乘法',
	plannedMinutes: 180,
	actualMinutes: 162,
	unitsCompleted: 6,
	unitsTotal: 6,
	assessmentStatus: 'GRADED', // GRADED | SKIPPED | PENDING
	score: 78,
	totalScore: 100,
	mistakeCount: 2,
	summaryText: '你已经能够独立完成回归系数计算和回归报告解读。今天主要的问题集中在异方差对 OLS 估计的影响，以及无偏性与有效性的区别。',
	masteryList: [
		{ nodeId: 'olsPrinciple', title: 'OLS 基本原理', level: 'STABLE', evidenceDate: '2026-12-14', reason: '随堂与日测均独立答对（3/3）' },
		{ nodeId: 'simpleOls', title: '一元回归计算', level: 'TRANSFER', evidenceDate: '2026-12-14', reason: '手算预测与案例迁移全部正确' },
		{ nodeId: 'partialCoefficient', title: '偏回归系数', level: 'GUIDED', evidenceDate: '2026-12-14', reason: '使用 1 次提示后补全控制变量前提' },
		{ nodeId: 'olsAssumptions', title: 'OLS 基本假设', level: 'REVIEW', evidenceDate: '2026-12-14', reason: '异方差是否导致有偏判断失误，需复习' },
		{ nodeId: 'blueProperty', title: 'BLUE 性质', level: 'BASIC', evidenceDate: '2026-12-14', reason: '基础概念题正确，辨析题待加强' },
		{ nodeId: 'goodnessOfFit', title: '拟合优度 R²', level: 'STABLE', evidenceDate: '2026-12-14', reason: '新增无关变量辨析独立答对' }
	],
	adjustment: {
		id: 'adj-d5-1',
		title: '明日预算内微调建议',
		description: '建议明天正式学习前，在既有 180 分钟内安排 15 分钟针对性复习（包含 1 个概念辨析和 3 道练习题），并相应精简明日例题重复部分，不延长总学时。',
		diff: [
			{ kind: 'add', text: '新增 15 分钟：异方差与无偏性辨析 + 3 题巩固' },
			{ kind: 'modify', text: '第 5 天例题演练由 35 分钟精简至 20 分钟（保持总计 180 分钟）' }
		],
		status: 'PENDING'
	},
	teacherHomework: {
		page: 48,
		materialId: 'm1',
		summary: '课件 P48 布置了教材第三章自学及 P34 习题 3、4、P62 习题 6（不计入星图完成度）。'
	}
};

export const MOCK_ARTICLES = [
	{
		id: 'art-1',
		title: '如何在期末前两周高效梳理计量经济学回归报告',
		summary: '从系数符号、标准误到调整后 R²，建立一套可直接复用的五步读表框架，避免只背公式不看经济含义。',
		readMinutes: 6,
		tag: '学习方法'
	},
	{
		id: 'art-2',
		title: '为什么“控制其他变量不变”是理解多元回归的分水岭',
		summary: '结合肯德基选址与收入研究案例，拆解遗漏变量偏误的直觉来源，以及相关性与因果推断的边界。',
		readMinutes: 5,
		tag: '计量专题'
	}
];
