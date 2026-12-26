// 接口地址集中配置，开源演示默认连接本机。
export { BASE_URL } from '@/config/runtime.js';
import { BASE_URL } from '@/config/runtime.js';
import { resetAccountScopeState } from '@/utils/accountScope.js';

const DEFAULT_TIMEOUT = 10000;
const DEFAULT_GET_CACHE_TTL = 30000;
const responseCache = new Map();
const inflightRequests = new Map();
let redirectingToLogin = false;

const safeClone = (value) => {
	try {
		return JSON.parse(JSON.stringify(value));
	} catch (error) {
		return value;
	}
};

const stableStringify = (value) => {
	if (value === null || typeof value !== 'object') return JSON.stringify(value);
	if (Array.isArray(value)) return `[${value.map(stableStringify).join(',')}]`;
	return `{${Object.keys(value).sort().map(key => `${JSON.stringify(key)}:${stableStringify(value[key])}`).join(',')}}`;
};

const buildCacheKey = (url, data, token) => (
	`GET:${url}:${stableStringify(data || {})}:token=${token}`
);

const getCachedResponse = (key, maxAge) => {
	const cached = responseCache.get(key);
	if (!cached) return null;
	if (Date.now() - cached.time > maxAge) {
		responseCache.delete(key);
		return null;
	}
	return safeClone(cached.data);
};

const setCachedResponse = (key, data) => {
	responseCache.set(key, {
		time: Date.now(),
		data: safeClone(data)
	});
};

export const clearRequestCache = (matcher = null) => {
	for (const cache of [responseCache, inflightRequests]) {
		if (!matcher) {
			cache.clear();
			continue;
		}
		for (const key of cache.keys()) {
			if (typeof matcher === 'string' ? key.includes(matcher) : matcher(key)) cache.delete(key);
		}
	}
};

const mayStore = (headers) => !Object.entries(headers || {}).some(([name, value]) =>
	name.toLowerCase() === 'cache-control' && /(?:^|,)\s*(?:no-store|no-cache)\s*(?:,|=|$)/i.test(String(value))
);

const readToken = () => uni.getStorageSync('token') || '';

const showToast = (options, title) => {
	if (options.silent || options.hideToast) return;
	uni.showToast({ title, icon: 'none' });
};

const handleUnauthorized = (data, reject, backend) => {
	clearRequestCache();
	uni.removeStorageSync('token');
	uni.removeStorageSync('userId');
	resetAccountScopeState();
	if (!redirectingToLogin) {
		redirectingToLogin = true;
		uni.showToast({
			title: data?.message || '登录已失效，请重新登录',
			icon: 'none',
			duration: 1500
		});
		setTimeout(() => {
			if (BASE_URL !== backend || readToken()) {
				redirectingToLogin = false;
				return;
			}
			uni.reLaunch({
				url: '/pages/login/login',
				complete: () => { redirectingToLogin = false; }
			});
		}, 800);
	}
	reject(data || { code: 401, message: '登录已失效' });
};

const request = (options = {}) => {
	const method = String(options.method || 'GET').toUpperCase();
	const data = options.data || {};
	const token = readToken();
	const backend = BASE_URL;
	const url = backend + options.url;
	const isCurrent = () => token === readToken() && backend === BASE_URL;
	const staleRequest = () => ({ code: 'STALE_REQUEST_CONTEXT', message: '登录状态或服务地址已变更，请重试' });
	const isGet = method === 'GET';
	const useCache = isGet && options.cache !== false;
	const cacheTtl = Number(options.cacheTtl || DEFAULT_GET_CACHE_TTL);
	const cacheKey = useCache ? buildCacheKey(url, data, token) : '';

	if (useCache) {
		const cached = getCachedResponse(cacheKey, cacheTtl);
		if (cached) return Promise.resolve(cached);
		const pending = inflightRequests.get(cacheKey);
		if (pending) return pending.promise.then(safeClone);
	} else if (!isGet) {
		clearRequestCache();
	}

	const headers = {
		'Content-Type': 'application/json',
		...(options.header || {})
	};
	if (token) headers.Token = token;

	const flight = useCache ? {} : null;
	const requestPromise = new Promise((resolve, reject) => {
		uni.request({
			url,
			method,
			data,
			header: headers,
			timeout: options.timeout || DEFAULT_TIMEOUT,
			success: (res) => {
				if (!isCurrent()) {
					reject(staleRequest());
					return;
				}
				const { statusCode, data: body } = res;
				if (statusCode === 401 || body?.code === 401) {
					handleUnauthorized(body, reject, backend);
					return;
				}

				if (statusCode >= 200 && statusCode < 300 && body?.code === 200) {
					if (!isGet) clearRequestCache();
					if (useCache && inflightRequests.get(cacheKey) === flight && mayStore(res.header)) {
						setCachedResponse(cacheKey, body);
					}
					resolve(body);
					return;
				}

				const message = body?.message || (statusCode >= 500 ? '服务器开小差了，请稍后再试' : '操作失败');
				showToast(options, message);
				reject(body || res);
			},
			fail: (err) => {
				if (!isCurrent()) {
					reject(staleRequest());
					return;
				}
				const detail = err?.errMsg || err?.message || '未知网络错误';
				showToast(options, detail.includes('timeout')
					? '请求超时，请确认后端仍在运行'
					: '无法连接后端服务，请确认后端已启动');
				reject({
					...err,
					message: detail
				});
			}
		});
	});

	if (!useCache) return requestPromise;

	flight.promise = requestPromise.finally(() => {
		if (inflightRequests.get(cacheKey) === flight) inflightRequests.delete(cacheKey);
	});
	inflightRequests.set(cacheKey, flight);
	return flight.promise.then(safeClone);
};

export default request;
