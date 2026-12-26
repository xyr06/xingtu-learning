// 三次确认草稿样本（画像 / 学习路径 / 每日计划），严格依据 联调样本.json profileCase

import jointSample from './joint-sample.v1.json';
import { expandRules } from '@/utils/calendar.js';
import { MOCK_PATH } from './projects.js';

const pc = jointSample.profileCase;

const SOURCE_KIND_LABELS = {
	stated: '你提供',
	assumed: '暂按此安排',
	inferred: '星图推断',
	observed: '学习表现',
	suggested: '教学建议'
};

export function sourceKindLabel(kind) {
	return SOURCE_KIND_LABELS[kind] || '你提供';
}

export function buildInitialDrafts() {
	const cal = expandRules({
		rules: pc.calendar.rules,
		off: pc.calendar.off,
		examDate: pc.examDate
	});

	return {
		profile: {
			draftId: pc.draftId,
			kind: 'profile',
			projectId: pc.projectId,
			projectTitle: '会计学',
			version: pc.expectedVersion,
			status: 'PENDING_CONFIRM',
			timezone: pc.timezone,
			examDate: pc.examDate,
			groups: [
				{
					groupId: 'basic',
					title: '学习目标与起点',
					facts: pc.facts.slice(0, 3).map(f => ({
						...f,
						kindLabel: sourceKindLabel(f.kind)
					}))
				},
				{
					groupId: 'schedule',
					title: '时间安排与例外日期',
					facts: [
						{
							...pc.facts[3],
							kindLabel: sourceKindLabel(pc.facts[3].kind)
						},
						{
							factId: 'f5',
							label: '考试日期',
							typedValue: '2026-12-30（考试日不安排常规学习）',
							kind: 'stated',
							kindLabel: sourceKindLabel('stated'),
							sourceRef: 'msg3',
							impact: '确定倒计时截止日'
						},
						{
							factId: 'f6',
							label: '教学节奏建议',
							typedValue: '零基础先讲生活化分录案例，再引入资产负债表与利润表勾稽',
							kind: 'assumed',
							kindLabel: sourceKindLabel('assumed'),
							sourceRef: 'sys-init',
							impact: '决定讲解深度与例题顺序'
						}
					]
				}
			],
			calendar: {
				rules: pc.calendar.rules,
				off: pc.calendar.off,
				examDate: pc.examDate,
				expanded: cal
			}
		},
		path: {
			draftId: 'path-v2',
			kind: 'path',
			projectId: 'metrics',
			projectTitle: '计量经济学',
			version: 2,
			status: 'PENDING_CONFIRM',
			totalStudyDays: MOCK_PATH.totalStudyDays,
			totalMinutes: MOCK_PATH.totalMinutes,
			dateRange: MOCK_PATH.dateRange,
			materialScope: MOCK_PATH.materialScope,
			tradeoffNote: MOCK_PATH.tradeoffNote,
			risks: [
				'尚未上传教材第三章课后题原文，第 48 页作业仅做提醒，不自动编造原题。'
			],
			changes: [
				{ kind: 'modify', text: '将“多元回归与案例解读”权重由 15% 提升至 22%（+60 分钟）' },
				{ kind: 'keep', text: '其余 12 个学习日保持不变' }
			],
			phases: MOCK_PATH.phases
		},
		plan: {
			draftId: 'plan-v2',
			kind: 'plan',
			projectId: pc.projectId,
			projectTitle: '会计学',
			version: 2,
			status: 'PENDING_CONFIRM',
			studyDays: cal.studyDays,
			totalMinutes: cal.totalMinutes,
			examDate: pc.examDate,
			changes: [
				{ kind: 'remove', text: '已排除请假日 12 月 25 日（0 分钟）与考试日 12 月 30 日' },
				{ kind: 'modify', text: '12 月 21 日起每日预算调整为 120 分钟（共 8 个学习日）' }
			],
			days: cal.days.map((d, idx) => {
				const studyOrder = cal.days.slice(0, idx + 1).filter(x => !x.off).length;
				return {
					...d,
					dayId: `acct-d${studyOrder || 0}`,
					dayIndex: d.off ? 0 : studyOrder,
					title: d.off
						? (d.reason === '请假' ? '请假不排课' : '休息日')
						: ACC_TITLES[(studyOrder - 1) % ACC_TITLES.length],
					units: d.off
						? []
						: buildAccountingUnits(d.minutes, studyOrder)
				};
			})
		}
	};
}

const ACC_TITLES = [
	'会计基本假设与会计等式',
	'会计科目与借贷记账法',
	'筹资与采购业务分录',
	'生产与成本归集核算',
	'销售收入确认与结转',
	'期末调账与试算平衡',
	'第一阶段综合测评与订正',
	'货币资金与应收款项',
	'存货计价方法对比',
	'固定资产折旧计算',
	'负债与所有者权益',
	'资产负债表编制实务',
	'利润表与现金流量表',
	'财务比率与综合案例',
	'考前全真模拟与错题复盘'
];

function buildAccountingUnits(totalMinutes, dayOrder) {
	if (totalMinutes <= 30) {
		return [
			{ title: '核心概念精讲与图示', minutes: 15, criterion: '能用生活例子复述定义' },
			{ title: '随堂分录练习与订正', minutes: 15, criterion: '独立完成 3 道借贷分录' }
		];
	}
	const testMin = totalMinutes >= 120 ? 25 : 20;
	const reviewMin = 10;
	const studyMin = totalMinutes - testMin - reviewMin;
	const u1 = Math.round(studyMin * 0.45);
	const u2 = studyMin - u1;
	return [
		{ title: `核心原理与例题（第 ${dayOrder} 天上）`, minutes: u1, criterion: '掌握会计分录方向与科目' },
		{ title: `实务案例拆解（第 ${dayOrder} 天下）`, minutes: u2, criterion: '独立辨析易错会计处理' },
		{ title: '当日综合测试', minutes: testMin, criterion: '达到 80% 正确率' },
		{ title: '错题订正与总结', minutes: reviewMin, criterion: '归类错因并记录薄弱项' }
	];
}
