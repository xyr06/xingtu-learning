// 画像草稿与正式画像的时间、日期回显。
// 只依据接口实际返回的字段判断：dailyMinutes（工作日分钟数）、weekendMinutes（仅在后端有值时出现）、
// weekdaysOnly（用户只说了工作日）、startDate、deadline（计划截止）、examDate（仅在已知时出现）、
// learningDays 与 totalBudgetMinutes（后端算好的学习日与总分钟）、availableTime（后端拼好的文字，仅作兜底）。
// 周末预算有三种互不相同的已知状态：未填（字段缺失）、明确不学习（0）、有分钟数（大于 0）。

const PLACEHOLDER = /^(暂未提供|暂不确定|暂未关联资料|待补充|未知|没有|暂无)$/;

export const meaningful = value => typeof value === 'string' && value.trim()
	&& !PLACEHOLDER.test(value.trim());

// 分钟数只接受非负数；空字符串、null、非数字一律视为缺失，不能把 0 当成缺失。
export const toMinutes = value => {
	if (typeof value === 'number') return Number.isFinite(value) && value >= 0 ? Math.round(value) : null;
	if (typeof value === 'string' && /^\d+(\.0+)?$/.test(value.trim())) return Number(value.trim());
	return null;
};

const parseDate = value => {
	const match = /^(\d{4})-(\d{1,2})-(\d{1,2})/.exec(String(value || ''));
	return match ? { year: +match[1], month: +match[2], day: +match[3] } : null;
};

export const formatDate = value => {
	const date = parseDate(value);
	return date ? `${date.month}月${date.day}日` : String(value || '').trim();
};

const DAY = 86400000;
const utc = date => Date.UTC(date.year, date.month - 1, date.day);
const validDate = date => {
	const time = utc(date);
	return new Date(time).getUTCFullYear() === date.year && new Date(time).getUTCMonth() === date.month - 1
		&& new Date(time).getUTCDate() === date.day ? time : NaN;
};

export const scheduleRange = profile => {
	const { startDate, deadline } = profile || {};
	const end = parseDate(deadline);
	if (!end) return null;
	if (!meaningful(startDate)) return { start: '', end: formatDate(deadline), days: 0, weekdays: 0, text: `截止 ${formatDate(deadline)}`, note: '' };
	const start = parseDate(startDate);
	if (!start) return { start: '', end: formatDate(deadline), days: 0, weekdays: 0, text: `截止 ${formatDate(deadline)}`, note: '' };
	const from = validDate(start), to = validDate(end);
	if (!Number.isFinite(from) || !Number.isFinite(to) || to < from || to - from > 3660 * DAY) {
		return { start: String(startDate), end: String(deadline), days: 0, weekdays: 0, text: `${startDate} 至 ${deadline}`, note: '' };
	}
	const days = Math.round((to - from) / DAY) + 1;
	let weekdays = 0;
	for (let time = from; time <= to; time += DAY) {
		const weekday = new Date(time).getUTCDay();
		if (weekday !== 0 && weekday !== 6) weekdays += 1;
	}
	const text = start.year === end.year
		? `${formatDate(startDate)} → ${formatDate(deadline)}`
		: `${startDate} 至 ${deadline}`;
	return { start: startDate, end: deadline, days, weekdays, text, note: '' };
};

// weekendState：missing 工作日与周末都未填；unknown 工作日已填、周末未填；
// zero 周末明确不学习；minutes 周末有分钟数；uniform 周末与工作日相同。
// 周末未填时后端有两种安排：weekdaysOnly 为 true 时周末暂不安排，否则按工作日时长安排。前端照此显示，不自行推断。
export const timeBudget = profile => {
	const source = profile || {};
	const weekday = toMinutes(source.dailyMinutes);
	const weekend = toMinutes(source.weekendMinutes);
	if (weekday === null) {
		const fallback = meaningful(source.availableTime)
			? source.availableTime.trim()
			: missingText(source, 'availableTime');
		const weekendText = weekend === null
			? (source.weekdaysOnly === true ? '周末未填（暂不安排）' : '')
			: weekend === 0 ? '周末不学习' : `周末每天 ${weekend} 分钟`;
		const weekendState = weekend === null
			? (source.weekdaysOnly === true ? 'unknown' : 'missing')
			: weekend === 0 ? 'zero' : 'minutes';
		return { weekday: fallback, weekend: weekendText, weekendState, fallback: true, weekdayMinutes: null, weekendMinutes: weekend };
	}
	const weekdaysOnly = source.weekdaysOnly === true;
	if (weekend === null) {
		return weekdaysOnly
			? { weekday: `工作日每天 ${weekday} 分钟`, weekend: '周末未填（暂不安排）', weekendState: 'unknown', fallback: false, weekdayMinutes: weekday, weekendMinutes: null }
			: { weekday: `每天 ${weekday} 分钟`, weekend: '周末待确认', weekendState: 'unknown', fallback: false, weekdayMinutes: weekday, weekendMinutes: null };
	}
	if (weekend === 0) return { weekday: `工作日每天 ${weekday} 分钟`, weekend: '周末不学习', weekendState: 'zero', fallback: false, weekdayMinutes: weekday, weekendMinutes: 0 };
	if (weekend === weekday) return { weekday: `每天 ${weekday} 分钟`, weekend: '', weekendState: 'uniform', fallback: false, weekdayMinutes: weekday, weekendMinutes: weekend };
	return { weekday: `工作日每天 ${weekday} 分钟`, weekend: `周末每天 ${weekend} 分钟`, weekendState: 'minutes', fallback: false, weekdayMinutes: weekday, weekendMinutes: weekend };
};

// 学习日期的补充说明。学习日与总分钟数优先用后端算好的 learningDays、totalBudgetMinutes；
// 旧记录没有这两个字段时，只有周末明确不学习才把工作日当作学习日，其余只报日历天数。
export const scheduleNote = profile => {
	const source = profile || {};
	const range = scheduleRange(source);
	if (!range) return '';
	const learningDays = toMinutes(source.learningDays);
	if (learningDays !== null) {
		const total = toMinutes(source.totalBudgetMinutes);
		return `共 ${learningDays} 个学习日${total !== null ? ` · ${total} 分钟` : ''}`;
	}
	if (!range.days) return '';
	if (timeBudget(source).weekendState === 'zero' && range.weekdays) return `共 ${range.weekdays} 个学习日`;
	return `共 ${range.days} 天`;
};

// 考试日期：只在后端返回 examDate 时显示日期，否则显示未提供，不从 deadline 反推。
export const examDateText = profile => {
	const value = (profile || {}).examDate;
	return parseDate(value) ? formatDate(value) : '未提供';
};

// 字段缺失时按来源状态显示：用户明确说暂不确定，与从未提供分开。
export const missingText = (profile, key) => (profile || {}).fieldProvenance?.[key] === 'USER_UNSPECIFIED' ? '暂不确定' : '待补充';

// 非空且非占位文本时返回去首尾空白的原值，否则按来源状态返回缺失文案。
export const displayField = (profile, key) => {
	const raw = (profile || {})[key];
	return meaningful(raw) ? raw.trim() : missingText(profile, key);
};

// 将后端拼成一整句的 profileSummary（如「课程：会计学。目标：…。当前基础：…。学习范围…。考试范围待确认。」）
// 拆成结构化字段与补充说明，避免把多个不同语义的字段挤在同一段纯文本里。
export const parseProfileSummary = profile => {
	const source = profile || {};
	const raw = typeof source.profileSummary === 'string' ? source.profileSummary.trim() : '';
	let course = meaningful(source.courseName) ? source.courseName.trim() : '';
	let goal = meaningful(source.learningGoal) ? source.learningGoal.trim() : '';
	let foundation = meaningful(source.foundationLevel) ? source.foundationLevel.trim() : '';
	const tags = [];
	const notes = [];
	if (raw) {
		const parts = raw.split(/[。；;\n]+/).map(s => s.trim()).filter(Boolean);
		for (const part of parts) {
			const mCourse = /^课程[：:]\s*(.+)$/.exec(part);
			if (mCourse) { if (!course) course = mCourse[1].trim(); continue; }
			const mGoal = /^(?:学习)?目标[：:]\s*(.+)$/.exec(part);
			if (mGoal) { if (!goal) goal = mGoal[1].trim(); continue; }
			const mFound = /^(?:当前)?基础(?:水平)?[：:]\s*(.+)$/.exec(part);
			if (mFound) { if (!foundation) foundation = mFound[1].trim(); continue; }
			if (/^考试范围待确认$/.test(part)) continue; // 已在考试日期卡内用胶囊展示，不重复
			const mRef = /^学习范围参考已选的\s*(\d+)\s*份资料$/.exec(part);
			if (mRef) { tags.push(`参考 ${mRef[1]} 份资料`); continue; }
			notes.push(part);
		}
	}
	return { course, goal, foundation, tags, notes };
};
