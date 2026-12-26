// 确定性日历展开工具（无 uni 依赖，纯 ESM，可供 node --test 测试）
// 注意：仅用于联调样本与前端展示推演；真实联调模式下所有学习日数与总时长一律以后端返回为准，绝不回显模型自算数字。

function parseIsoDate(str) {
	const m = String(str || '').trim().match(/^(\d{4})-(\d{2})-(\d{2})$/);
	if (!m) return null;
	return Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
}

function formatIsoDate(utcMs) {
	const d = new Date(utcMs);
	const y = d.getUTCFullYear();
	const m = String(d.getUTCMonth() + 1).padStart(2, '0');
	const day = String(d.getUTCDate()).padStart(2, '0');
	return `${y}-${m}-${day}`;
}

/**
 * 展开时间规则：
 * @param {Object} params
 * @param {Array<{from:string, to:string, minutes:number, weekMask?:number[], priority?:number, sourceFactId?:string}>} params.rules
 * @param {string[]} [params.off] 请假/休息日列表（YYYY-MM-DD）
 * @param {string} [params.examDate] 考试日（不计入学习日，且之后的日期不排期）
 * @param {number[]} [params.weekMask] 可选全局星期掩码（0=周日..6=周六）
 * @returns {{ days: Array, studyDays: number, totalMinutes: number, offDays: string[] }}
 */
export function expandRules({ rules = [], off = [], examDate = '', weekMask = null } = {}) {
	const list = Array.isArray(rules) ? rules : [];
	if (!list.length) {
		return { days: [], studyDays: 0, totalMinutes: 0, offDays: [] };
	}

	const offSet = new Set((Array.isArray(off) ? off : []).map(s => String(s).slice(0, 10)));
	const examMs = examDate ? parseIsoDate(examDate) : null;

	// 计算日期跨度
	let minMs = Infinity;
	let maxMs = -Infinity;
	for (const r of list) {
		const s = parseIsoDate(r.from);
		const e = parseIsoDate(r.to);
		if (s !== null && s < minMs) minMs = s;
		if (e !== null && e > maxMs) maxMs = e;
	}
	if (!Number.isFinite(minMs) || !Number.isFinite(maxMs) || minMs > maxMs) {
		return { days: [], studyDays: 0, totalMinutes: 0, offDays: [] };
	}
	if (examMs !== null && maxMs >= examMs) {
		maxMs = examMs - 86400000;
	}
	if (minMs > maxMs) {
		return { days: [], studyDays: 0, totalMinutes: 0, offDays: [] };
	}

	// 按规则优先级/后写覆盖先写求每日有效分钟
	const days = [];
	const offDays = [];
	let studyDays = 0;
	let totalMinutes = 0;

	for (let ms = minMs; ms <= maxMs; ms += 86400000) {
		const dateStr = formatIsoDate(ms);
		const dow = new Date(ms).getUTCDay(); // 0=Sun..6=Sat

		if (offSet.has(dateStr)) {
			offDays.push(dateStr);
			days.push({ date: dateStr, weekday: dow, minutes: 0, off: true, reason: '请假', sourceFactId: null });
			continue;
		}

		// 匹配该日的所有规则，优先级高的胜出（相同优先级后出现的规则覆盖前者）
		let chosen = null;
		for (const r of list) {
			const s = parseIsoDate(r.from);
			const e = parseIsoDate(r.to);
			if (s === null || e === null || ms < s || ms > e) continue;
			const mask = Array.isArray(r.weekMask) ? r.weekMask : weekMask;
			if (Array.isArray(mask) && mask.length > 0 && !mask.includes(dow)) continue;
			const prio = Number(r.priority || 0);
			if (!chosen || prio >= chosen.prio) {
				chosen = {
					prio,
					minutes: Math.max(0, Math.round(Number(r.minutes) || 0)),
					sourceFactId: r.sourceFactId || null
				};
			}
		}

		if (chosen && chosen.minutes > 0) {
			studyDays += 1;
			totalMinutes += chosen.minutes;
			days.push({
				date: dateStr,
				weekday: dow,
				minutes: chosen.minutes,
				off: false,
				reason: '',
				sourceFactId: chosen.sourceFactId
			});
		} else {
			days.push({
				date: dateStr,
				weekday: dow,
				minutes: 0,
				off: true,
				reason: '休息',
				sourceFactId: null
			});
		}
	}

	return { days, studyDays, totalMinutes, offDays };
}
