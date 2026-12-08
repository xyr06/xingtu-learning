import { BASE_URL } from '@/config/runtime.js';

const cacheStore = new Map();

export const getCachedData = (key, maxAge = 30000) => {
	const cached = cacheStore.get(key);
	if (!cached) return null;
	if (Date.now() - cached.time > maxAge) return null;
	return cached.data;
};

export const setCachedData = (key, data) => {
	cacheStore.set(key, {
		time: Date.now(),
		data
	});
	return data;
};

export const removeCachedData = (key) => {
	for (const cacheKey of cacheStore.keys()) {
		if (cacheKey === key || cacheKey.startsWith(`${key}:`)) {
			cacheStore.delete(cacheKey);
		}
	}
};

// 页面级缓存按「后端地址 + 账号」隔离：换了后端后，即使用户 id 相同也不会读到旧后端的数据。
const backendScope = () => String(BASE_URL || '').trim().replace(/\/+$/, '') || 'default';

export const userScopedCacheKey = (key) => {
	const userId = uni.getStorageSync('userId') || 'anonymous';
	return `${key}:${backendScope()}:${userId}`;
};

export const favoriteSetsCacheKey = () => {
	return userScopedCacheKey('favoriteSets');
};

export const uniqueBy = (list, key) => {
	const seen = new Set();
	return (Array.isArray(list) ? list : []).filter((item) => {
		const value = item?.[key];
		if (!value || seen.has(value)) return false;
		seen.add(value);
		return true;
	});
};
