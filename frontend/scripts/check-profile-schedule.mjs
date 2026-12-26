// F1a 回显核对：node scripts/check-profile-schedule.mjs
// 用会计样例及缺字段变体核对 utils/profileSchedule.js 的输出，不依赖后端。
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const source = readFileSync(fileURLToPath(new URL('../utils/profileSchedule.js', import.meta.url)), 'utf8');
const { timeBudget, scheduleRange, scheduleNote, examDateText, missingText, displayField, parseProfileSummary } =
	await import(`data:text/javascript;base64,${Buffer.from(source).toString('base64')}`);

const base = {
	courseName: '会计学', learningGoal: '备战期末考试并顺利通过', foundationLevel: '零基础，刚开始接触这门课',
	startDate: '2026-12-14', deadline: '2026-12-29', dailyMinutes: 120
};
const sample = { ...base, weekdaysOnly: true, examDate: '2026-12-30', learningDays: 12, totalBudgetMinutes: 1440 };
const cases = [
	['会计样例 · 周末未填（只说了工作日，带后端学习日）', { ...sample, availableTime: '工作日每天 120 分钟，周末未填（暂不安排）' },
		{ weekday: '工作日每天 120 分钟', weekend: '周末未填（暂不安排）', weekendState: 'unknown', note: '共 12 个学习日 · 1440 分钟', range: '12月14日 → 12月29日', days: 16, weekdays: 12 }],
	['会计样例 · 周末明确不学习', { ...base, weekendMinutes: 0, availableTime: '工作日每天 120 分钟，周末不学习' },
		{ weekday: '工作日每天 120 分钟', weekend: '周末不学习', weekendState: 'zero', note: '共 12 个学习日', range: '12月14日 → 12月29日', days: 16, weekdays: 12 }],
	['会计样例 · 周末明确不学习（带后端学习日）', { ...base, weekendMinutes: 0, examDate: '2026-12-30', learningDays: 12, totalBudgetMinutes: 1440 },
		{ weekday: '工作日每天 120 分钟', weekend: '周末不学习', weekendState: 'zero', note: '共 12 个学习日 · 1440 分钟', range: '12月14日 → 12月29日', days: 16, weekdays: 12 }],
	['周末未填且没有声明只学工作日', { ...base, availableTime: '每天 120 分钟' },
		{ weekday: '每天 120 分钟', weekend: '周末待确认', weekendState: 'unknown', note: '共 16 天', range: '12月14日 → 12月29日', days: 16, weekdays: 12 }],
	['周末有分钟数', { ...base, weekendMinutes: 60, availableTime: '工作日每天 120 分钟，周末每天 60 分钟' },
		{ weekday: '工作日每天 120 分钟', weekend: '周末每天 60 分钟', weekendState: 'minutes', note: '共 16 天', range: '12月14日 → 12月29日', days: 16, weekdays: 12 }],
	['每天相同', { ...base, weekendMinutes: 120, availableTime: '每天 120 分钟' },
		{ weekday: '每天 120 分钟', weekend: '', weekendState: 'uniform', note: '共 16 天', range: '12月14日 → 12月29日', days: 16, weekdays: 12 }],
	['只有文字兜底', { courseName: '数据结构', availableTime: '每天 1-2 小时', deadline: '2026-06-09' },
		{ weekday: '每天 1-2 小时', weekend: '', weekendState: 'missing', note: '', range: '截止 6月9日', days: 0, weekdays: 0 }],
	['时间全部缺失', { courseName: '会计学', availableTime: '' },
		{ weekday: '待补充', weekend: '', weekendState: 'missing', note: '', range: '', days: 0, weekdays: 0 }],
	['工作日缺失但周末明确不学习', { courseName: '会计学', weekendMinutes: 0 },
		{ weekday: '待补充', weekend: '周末不学习', weekendState: 'zero', note: '', range: '', days: 0, weekdays: 0 }],
	['工作日缺失且仅说工作日', { courseName: '会计学', weekdaysOnly: true },
		{ weekday: '待补充', weekend: '周末未填（暂不安排）', weekendState: 'unknown', note: '', range: '', days: 0, weekdays: 0 }],
	['周末 0 是字符串', { ...base, weekendMinutes: '0' },
		{ weekday: '工作日每天 120 分钟', weekend: '周末不学习', weekendState: 'zero', note: '共 12 个学习日', range: '12月14日 → 12月29日', days: 16, weekdays: 12 }],
	['跨年范围', { ...base, startDate: '2026-12-28', deadline: '2027-01-08' },
		{ weekday: '每天 120 分钟', weekend: '周末待确认', weekendState: 'unknown', note: '共 12 天', range: '2026-12-28 至 2027-01-08', days: 12, weekdays: 10 }]
];

let failed = 0;
for (const [name, profile, expected] of cases) {
	const budget = timeBudget(profile), range = scheduleRange(profile);
	const actual = {
		weekday: budget.weekday, weekend: budget.weekend, weekendState: budget.weekendState, note: scheduleNote(profile),
		range: range ? range.text : '', days: range ? range.days : 0, weekdays: range ? range.weekdays : 0
	};
	const diff = Object.keys(expected).filter(key => actual[key] !== expected[key]);
	if (diff.length) failed += 1;
	console.log(`${diff.length ? 'FAIL' : 'ok  '} ${name}${diff.length ? ' -> ' + diff.map(key => `${key}: 期望 ${JSON.stringify(expected[key])}，实际 ${JSON.stringify(actual[key])}`).join('；') : ''}`);
}

const extra = [
	['考试日期缺失显示未提供', examDateText(base), '未提供'],
	['考试日期有值时显示', examDateText({ ...base, examDate: '2026-12-30' }), '12月30日'],
	['目标缺失', missingText(base, 'learningGoal'), '待补充'],
	['用户说暂不确定', missingText({ fieldProvenance: { learningGoal: 'USER_UNSPECIFIED' } }, 'learningGoal'), '暂不确定'],
	['目标为占位文本且来源待确认', displayField({ learningGoal: '暂无', fieldProvenance: { learningGoal: 'USER_UNSPECIFIED' } }, 'learningGoal'), '暂不确定'],
	['目标为空白串时回退待补充', displayField({ learningGoal: '   ' }, 'learningGoal'), '待补充'],
	['摘要拆解课程/目标/基础并去重考试待确认', JSON.stringify(parseProfileSummary({
		profileSummary: '课程：会计学。目标：备战期末考试并顺利通过。当前基础：零基础，刚开始接触这门课。学习范围参考已选的 11 份资料。考试范围待确认。'
	})), JSON.stringify({
		course: '会计学',
		goal: '备战期末考试并顺利通过',
		foundation: '零基础，刚开始接触这门课',
		tags: ['参考 11 份资料'],
		notes: []
	})]
];
for (const [name, actual, expected] of extra) {
	const pass = actual === expected;
	if (!pass) failed += 1;
	console.log(`${pass ? 'ok  ' : 'FAIL'} ${name}: ${actual}`);
}
console.log(failed ? `\n${failed} 项未通过` : `\n全部通过（${cases.length + extra.length} 项）`);
process.exit(failed ? 1 : 0);
