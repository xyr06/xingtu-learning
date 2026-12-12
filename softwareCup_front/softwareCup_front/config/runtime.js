// 后端地址集中配置。
// - H5：可用完整的 http(s) 地址，也可用同源相对路径（如 /api，由网站服务器转发到后端）。
// - App：只接受完整的 http(s) 地址。安装后的应用没有“同源”可言，相对地址无意义。
import { clearChatHandoffs, clearLegacyChatHandoffs } from '@/utils/chatHandoff.js';
import { isBackendAddress, normalizeBackendAddress } from './backendAddress.js';
import { removeStorageByPrefixes, ACCOUNT_SCOPED_STORAGE_PREFIXES } from '@/utils/storageScope.js';
import { resetAccountScopeState } from '@/utils/accountScope.js';

let relativeAddressAllowed = false;
// #ifdef H5
relativeAddressAllowed = true;
// #endif

export const RELATIVE_ADDRESS_ALLOWED = relativeAddressAllowed;
const FALLBACK_BASE_URL = relativeAddressAllowed ? '/api' : 'http://127.0.0.1:19280';

const buildDefaultBaseUrl = () => {
	const configured = String(import.meta.env.VITE_API_BASE_URL || '').trim().replace(/\/+$/, '');
	// 构建期给 App 配了相对路径时不采用，避免装到手机上却指向不存在的地址。
	return isBackendAddress(configured, { allowRelative: relativeAddressAllowed }) ? configured : FALLBACK_BASE_URL;
};

export const DEFAULT_BASE_URL = buildDefaultBaseUrl();

const readSavedUrl = () => {
	let saved = '';
	try {
		saved = String(uni.getStorageSync('backendBaseUrl') || '').trim().replace(/\/+$/, '');
	} catch (error) {
		return '';
	}
	// 已保存的地址在当前平台不合法（例如 H5 的 /api 被带进 App）时回到默认地址。
	return isBackendAddress(saved, { allowRelative: relativeAddressAllowed }) ? saved : '';
};

export let BASE_URL = readSavedUrl() || DEFAULT_BASE_URL;

/** 校验用户输入的后端地址；非法时抛出 Error，message 可直接展示。 */
export const resolveBackendAddress = (value) => normalizeBackendAddress(value, { allowRelative: relativeAddressAllowed });

/** 是否已是默认地址（用于设置页的“恢复默认地址”）。 */
export const isDefaultBackendAddress = (value) => {
	try {
		return resolveBackendAddress(value) === DEFAULT_BASE_URL;
	} catch (error) {
		return false;
	}
};

export function setBackendBaseUrl(value) {
	const normalized = resolveBackendAddress(value);
	uni.setStorageSync('backendBaseUrl', normalized);
	clearChatHandoffs();
	clearLegacyChatHandoffs();
	// 换后端 = 换了一套数据：旧后端下的登录态、缓存快照和待恢复状态全部作废。
	// 即使地址没变也按重新绑定处理，调用方会回到登录页。
	const removed = removeStorageByPrefixes(ACCOUNT_SCOPED_STORAGE_PREFIXES, uni);
	// 内存中的账号范围状态（请求缓存、受保护图片缓存等）同步作废。
	const scopeResetFailures = resetAccountScopeState();
	BASE_URL = normalized;
	return { address: normalized, removedKeys: removed, scopeResetFailures };
}
