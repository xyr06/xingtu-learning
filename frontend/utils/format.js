// 日期、时长与数值显示格式化工具（无 uni 依赖，纯 ESM，可供 node --test 测试）

const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];

export const MINUS_SIGN = '\u2212'; // U+2212 数学负号

/**
 * 将 YYYY-MM-DD 转为 "12 月 14 日 周一"
 */
export function formatDate(dateStr) {
	if (!dateStr) return '';
	const match = String(dateStr).trim().match(/^(\d{4})-(\d{1,2})-(\d{1,2})/);
	if (!match) return String(dateStr);
	const y = Number(match[1]);
	const m = Number(match[2]);
	const d = Number(match[3]);
	const dt = new Date(Date.UTC(y, m - 1, d));
	const wd = WEEKDAYS[dt.getUTCDay()] || '';
	return `${m} 月 ${d} 日  ${wd}`;
}

/**
 * 紧凑中文日期（不含星期），如 "12 月 30 日"
 */
export function formatMonthDay(dateStr) {
	if (!dateStr) return '';
	const match = String(dateStr).trim().match(/^(\d{4})-(\d{1,2})-(\d{1,2})/);
	if (!match) return String(dateStr);
	return `${Number(match[2])} 月 ${Number(match[3])} 日`;
}

/**
 * 格式化分钟数：
 * - < 60: "n 分钟"
 * - 整小时: "n 小时"
 * - 其余: "x 小时 y 分"
 */
export function formatMinutes(total) {
	const n = Math.max(0, Math.round(Number(total) || 0));
	if (n < 60) return `${n} 分钟`;
	const h = Math.floor(n / 60);
	const m = n % 60;
	if (m === 0) return `${h} 小时`;
	return `${h} 小时 ${m} 分`;
}

/**
 * 列表行右侧短分钟，如 "15 分"
 */
export function formatShortMinutes(total) {
	const n = Math.max(0, Math.round(Number(total) || 0));
	return `${n} 分`;
}

/**
 * 合计多项目分钟数，返回 { totalMinutes, label }，如 { totalMinutes: 300, label: '共 5 小时' }
 */
export function sumMinutes(list) {
	const items = Array.isArray(list) ? list : [];
	const totalMinutes = items.reduce((acc, item) => {
		const v = typeof item === 'number'
			? item
			: Number(item?.minutesPlanned ?? item?.minutes ?? item?.estimatedMinutes ?? 0);
		return acc + (Number.isFinite(v) && v > 0 ? Math.round(v) : 0);
	}, 0);
	return {
		totalMinutes,
		label: `共 ${formatMinutes(totalMinutes)}`
	};
}

/**
 * 数值与数学负号标准化（将 ASCII '-' 替换为 U+2212 '−'）
 */
export function formatSignedNumber(val, decimals = null) {
	if (val === null || val === undefined || val === '') return '';
	if (typeof val === 'number') {
		if (!Number.isFinite(val)) return String(val);
		const text = typeof decimals === 'number' ? val.toFixed(decimals) : String(val);
		return text.replace(/^-/, MINUS_SIGN);
	}
	return String(val).replace(/(^|[\s(,=])-(?=\d)/g, `$1${MINUS_SIGN}`);
}

const ERROR_TYPE_MAP = {
	NONE: '',
	无: '',
	INVALID_QUESTION: '',
	CRITERIA: '部分评分要点未达标',
	CHECK_REQUIRED: '需核对步骤与验算',
	CONCEPT: '概念理解偏差',
	CALCULATION: '计算过程失误',
	CARELESS: '审题或书写疏漏',
	INCOMPLETE: '作答不完整',
	METHOD: '方法选用不当',
	TRANSFER: '迁移应用受阻',
	EXPRESSION: '表述不够规范',
	LOGIC: '推理过程存在断点'
};

export function formatErrorType(rawError) {
	const raw = String(rawError || '').trim();
	if (!raw) return '';
	const upper = raw.toUpperCase();
	if (upper in ERROR_TYPE_MAP) return ERROR_TYPE_MAP[upper];
	if (raw in ERROR_TYPE_MAP) return ERROR_TYPE_MAP[raw];
	if (/^[A-Z][A-Z0-9_]{2,}$/.test(raw)) return '作答尚有待完善之处';
	return raw;
}

/**
 * 统一格式化后端时间：
 * - 带 Z 或时区偏移（如 +08:00）的 UTC/ISO 时间按目标项目 timezone（默认 Asia/Shanghai / 设备本地）转换
 * - 不带时区的旧本地时间串或纯日期 date 直接保留墙钟时间（禁止二次转换或固定加 8 小时）
 */
export function formatLocalDateTime(value, fallback = '时间未知', timeZone = 'Asia/Shanghai') {
	if (!value) return fallback;
	if (Array.isArray(value)) {
		const [y, m, d, hh = 0, mm = 0] = value;
		if (y && m && d) {
			return `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')} ${String(hh).padStart(2, '0')}:${String(mm).padStart(2, '0')}`;
		}
		return fallback;
	}
	const raw = String(value).trim();
	if (!raw) return fallback;
	const hasTimezone = /(?:[Zz]|[+-]\d{2}:?\d{2})$/.test(raw);
	if (hasTimezone) {
		const dt = new Date(raw);
		if (!Number.isNaN(dt.getTime())) {
			if (timeZone && typeof Intl !== 'undefined' && typeof Intl.DateTimeFormat === 'function') {
				try {
					const parts = new Intl.DateTimeFormat('en-CA', {
						timeZone,
						year: 'numeric',
						month: '2-digit',
						day: '2-digit',
						hour: '2-digit',
						minute: '2-digit',
						hourCycle: 'h23'
					}).formatToParts(dt);
					const get = (t) => parts.find(p => p.type === t)?.value || '';
					const y = get('year'), m = get('month'), d = get('day'), hh = get('hour'), mm = get('minute');
					if (y && m && d && hh && mm) return `${y}-${m}-${d} ${hh}:${mm}`;
				} catch (_) {}
			}
			const y = dt.getFullYear();
			const m = String(dt.getMonth() + 1).padStart(2, '0');
			const d = String(dt.getDate()).padStart(2, '0');
			const hh = String(dt.getHours()).padStart(2, '0');
			const mm = String(dt.getMinutes()).padStart(2, '0');
			return `${y}-${m}-${d} ${hh}:${mm}`;
		}
	}
	const normalized = raw.replace('T', ' ');
	return normalized.length >= 16 ? normalized.slice(0, 16) : normalized;
}
