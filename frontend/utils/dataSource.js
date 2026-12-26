// 数据源与状态注入控制：严格隔离到开发预览模式，生产环境永远强制 live 且忽略所有演示/注入参数。

import { onAccountScopeReset } from '@/utils/accountScope.js';

const DS_KEY_PREFIX = 'xingtu.dataSource';

export function isDevPreviewEnabled() {
	try {
		return Boolean(import.meta.env?.DEV);
	} catch (e) {
		return false;
	}
}

function currentUserScope() {
	try {
		const uid = String(uni.getStorageSync('userId') || '').trim();
		return uid || 'guest';
	} catch (e) {
		return 'guest';
	}
}

function scopedDsKey() {
	return `${DS_KEY_PREFIX}:${currentUserScope()}`;
}

function readHashQuery() {
	const params = {};
	// #ifdef H5
	try {
		if (typeof window !== 'undefined') {
			const sources = [window.location.search || ''];
			const hash = window.location.hash || '';
			const qIdx = hash.indexOf('?');
			if (qIdx >= 0) sources.push(hash.slice(qIdx));
			for (const src of sources) {
				if (!src) continue;
				const sp = new URLSearchParams(src.startsWith('?') ? src : `?${src}`);
				for (const [k, v] of sp.entries()) {
					params[k] = v;
				}
			}
		}
	} catch (e) {
		// 忽略解析异常
	}
	// #endif
	return params;
}

const EMPTY_FLAGS = Object.freeze({
	ds: '',
	fail: '',
	empty: false,
	state: '',
	longTitle: false
});

export function getQueryFlags(pageOptions = {}) {
	if (!isDevPreviewEnabled()) {
		return { ...EMPTY_FLAGS };
	}
	const hashParams = readHashQuery();
	const merged = { ...hashParams, ...(pageOptions || {}) };
	return {
		ds: merged.ds === 'mock' || merged.ds === 'live' ? merged.ds : '',
		fail: String(merged.fail || '').trim(),
		empty: merged.empty === '1' || merged.empty === 'true',
		state: String(merged.state || '').trim(),
		longTitle: merged.longTitle === '1' || merged.longTitle === 'true'
	};
}

export function getDataSource(pageOptions = {}) {
	if (!isDevPreviewEnabled()) {
		return 'live';
	}
	const flags = getQueryFlags(pageOptions);
	if (flags.ds === 'mock' || flags.ds === 'live') {
		return flags.ds;
	}
	try {
		const saved = uni.getStorageSync(scopedDsKey());
		if (saved === 'mock' || saved === 'live') return saved;
	} catch (e) {
		// 忽略
	}
	return 'live';
}

export function isDevMockMode(pageOptions = {}) {
	return isDevPreviewEnabled() && getDataSource(pageOptions) === 'mock';
}

export function setDataSource(mode) {
	if (!isDevPreviewEnabled()) {
		return 'live';
	}
	const next = mode === 'mock' ? 'mock' : 'live';
	try {
		uni.setStorageSync(scopedDsKey(), next);
	} catch (e) {
		// 忽略
	}
	return next;
}

export function clearDataSourcePreference() {
	try {
		uni.removeStorageSync(DS_KEY_PREFIX);
		uni.removeStorageSync(scopedDsKey());
	} catch (e) {
		// 忽略
	}
}

onAccountScopeReset(clearDataSourcePreference);
