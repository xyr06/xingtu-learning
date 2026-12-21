// 题库图片的受保护读取（D3）。
// 背景：私人题集的题目图片要求登录且仅本人可读，而 <image src> 无法携带 Token 请求头。
// 做法：对 /question-platform/question-images/** 统一用带 Token 的请求读取字节，转成 data URL 后渲染；
//       公开题集图片仍是普通 URL，直接返回，保持原有缓存与加载方式。
// 缓存按「Token + 地址」绑定，换号/换址时由 accountScope 注册的清理函数统一清空。
import { reactive } from 'vue';
import { BASE_URL } from '@/config/runtime.js';
import { onAccountScopeReset } from '@/utils/accountScope.js';

const IMAGE_PATH = '/question-platform/question-images/';
const sources = reactive(new Map());
const revocable = new Set();
const inflight = new Map();
const failures = reactive(new Map());

const absolute = (raw) => {
	const value = String(raw || '').trim();
	if (!value) return '';
	if (/^(https?:|data:image|blob:|file:|wxfile:|_doc\/)/i.test(value)) return value;
	return `${BASE_URL}${value.startsWith('/') ? '' : '/'}${value}`;
};

export const isProtectedQuestionImage = (raw) => String(raw || '').includes(IMAGE_PATH);

const toBase64 = (buffer) => {
	try {
		if (typeof uni !== 'undefined' && typeof uni.arrayBufferToBase64 === 'function') {
			return uni.arrayBufferToBase64(buffer);
		}
	} catch (error) {
		// 回退到下面的手动编码。
	}
	const bytes = new Uint8Array(buffer);
	let binary = '';
	const chunk = 0x8000;
	for (let index = 0; index < bytes.length; index += chunk) {
		binary += String.fromCharCode.apply(null, bytes.subarray(index, index + chunk));
	}
	return typeof btoa === 'function' ? btoa(binary) : '';
};

const readProtected = (raw, token) => {
	const url = absolute(raw);
	if (!url || !token) return Promise.resolve({ src: '', error: 'NO_TOKEN' });
	return new Promise((resolve) => {
		uni.request({
			url,
			method: 'GET',
			responseType: 'arraybuffer',
			header: { Token: token },
			timeout: 15000,
			success: (response) => {
				if (response.statusCode === 200 && response.data) {
					// #ifdef H5
					try {
						if (typeof Blob !== 'undefined' && typeof URL !== 'undefined' && typeof URL.createObjectURL === 'function') {
							const blob = new Blob([response.data], { type: 'image/png' });
							resolve({ src: URL.createObjectURL(blob), revoke: true });
							return;
						}
					} catch (error) {
						// 回退到 base64 data URL。
					}
					// #endif
					const base64 = toBase64(response.data);
					resolve(base64 ? { src: `data:image/png;base64,${base64}` } : { src: '', error: 'ENCODE_FAILED' });
					return;
				}
				resolve({ src: '', error: response.statusCode === 401 ? 'UNAUTHORIZED' : (response.statusCode === 403 ? 'FORBIDDEN' : `HTTP_${response.statusCode}`) });
			},
			fail: () => resolve({ src: '', error: 'NETWORK' })
		});
	});
};

/** 已解析的图片地址；未解析完成时返回空字符串。 */
export const questionImageSrc = (raw) => sources.get(String(raw || '')) || '';

/** 解析失败原因（'UNAUTHORIZED'、'FORBIDDEN'、'NETWORK' 等），供页面提示。 */
export const questionImageError = (raw) => failures.get(String(raw || '')) || '';

/** 批量解析一批原始图片地址；公开图片直接得到绝对 URL。 */
export async function hydrateQuestionImages(rawUrls = []) {
	const token = uni.getStorageSync('token') || '';
	const unique = Array.from(new Set(rawUrls.map((raw) => String(raw || '')).filter(Boolean)));
	await Promise.all(unique.map(async (raw) => {
		const key = `${token}|${raw}`;
		if (sources.has(raw) || failures.has(raw)) return;
		if (!isProtectedQuestionImage(raw)) {
			sources.set(raw, absolute(raw));
			return;
		}
		if (inflight.has(key)) return inflight.get(key);
		const task = readProtected(raw, token).then((result) => {
			if (result.src) {
				sources.set(raw, result.src);
				if (result.revoke) revocable.add(result.src);
				failures.delete(raw);
			} else {
				failures.set(raw, result.error || 'UNKNOWN');
			}
			inflight.delete(key);
		});
		inflight.set(key, task);
		return task;
	}));
}

/** 未加载时仍返回普通 URL（公开图片），供预览等场景作为兜底。 */
export const questionImageFallback = (raw) => absolute(raw);

export function clearQuestionImageCache() {
	// #ifdef H5
	revocable.forEach((src) => {
		try { URL.revokeObjectURL(src); } catch (error) { /* 已释放或无 Blob */ }
	});
	// #endif
	revocable.clear();
	sources.clear();
	failures.clear();
	inflight.clear();
}

onAccountScopeReset(clearQuestionImageCache);
