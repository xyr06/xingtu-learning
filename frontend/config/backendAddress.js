// 后端地址规则。纯函数，不依赖 uni / import.meta，便于在 Node 中直接回归。
//
// - 绝对地址：http:// 或 https:// 开头，必须带主机，可带端口与路径。
// - 同源相对路径：仅 H5 允许，形如 /api。必须以单个 / 开头，不允许协议、查询串、
//   片段、空白、空白字符、. / .. 段以及 //。App（非 H5）没有“同源”概念，不能使用。

const ABSOLUTE_ADDRESS = /^https?:\/\/[^\s/?#@]+(?:\/[^\s?#@]*)?$/i;
const HAS_SCHEME = /^[a-z][a-z0-9+.-]*:/i;
const HTTP_SCHEME = /^https?:/i;

const MESSAGES = {
	empty: '请输入后端服务地址',
	scheme: '地址需要以 http:// 或 https:// 开头',
	protocolRelative: '不支持 // 开头的地址，请填写完整的 http:// 或 https:// 地址',
	appRelative: 'App 需要填写 http:// 或 https:// 开头的完整服务地址（如 http://192.168.1.8:8080）',
	invalidPath: '同源路径需要以 / 开头，例如 /api',
	invalid: '服务地址格式不正确'
};

const clipTrailingSlashes = (value) => value.replace(/\/+$/, '');

const isSafeRelativePath = (value) => {
	if (!value.startsWith('/') || value.startsWith('//')) return false;
	if (/[\s?#@]/.test(value)) return false;
	const segments = value.slice(1).split('/');
	return segments.every(segment => segment !== '' && segment !== '.' && segment !== '..');
};

/**
 * 校验并规范化后端地址，非法时抛出 Error（message 可直接展示给用户）。
 * @param {string} value 用户输入或已保存的地址
 * @param {{ allowRelative?: boolean }} options allowRelative 仅在 H5 为 true
 * @returns {string} 去掉末尾斜杠的地址
 */
export function normalizeBackendAddress(value, options = {}) {
	const allowRelative = options.allowRelative === true;
	const normalized = clipTrailingSlashes(String(value ?? '').trim());

	if (!normalized) throw new Error(MESSAGES.empty);
	if (normalized.startsWith('//')) throw new Error(MESSAGES.protocolRelative);
	if (HAS_SCHEME.test(normalized) && !HTTP_SCHEME.test(normalized)) throw new Error(MESSAGES.scheme);
	if (ABSOLUTE_ADDRESS.test(normalized)) return normalized;

	if (normalized.startsWith('/')) {
		if (!allowRelative) throw new Error(MESSAGES.appRelative);
		if (!isSafeRelativePath(normalized)) throw new Error(MESSAGES.invalidPath);
		return normalized;
	}
	if (/[\s?#@]/.test(normalized) || normalized.includes('//')) throw new Error(MESSAGES.invalid);
	throw new Error(allowRelative
		? '请输入 http:// 或 https:// 开头的完整服务地址，或以 / 开头的同源路径（如 /api）'
		: '请输入 http:// 或 https:// 开头的完整服务地址');
}

/** 仅判断是否为合法地址，不抛错。 */
export function isBackendAddress(value, options = {}) {
	try {
		normalizeBackendAddress(value, options);
		return true;
	} catch (error) {
		return false;
	}
}

/** 地址是否为同源相对路径（以 / 开头且不含协议）。 */
export function isRelativeBackendAddress(value) {
	return /^\/(?!\/)/.test(String(value ?? '').trim());
}
