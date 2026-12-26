import request, {
	BASE_URL,
	clearRequestCache
} from '@/api/request.js';
import { resetAccountScopeState } from '@/utils/accountScope.js';

const v2Header = (useV2) => (useV2 ? { 'X-Xingtu-Version': '2' } : {});

export const getChatCoursesApi = () => request({ url: '/chat/courses', method: 'GET', cache: false });
export const getAgentCapabilitiesApi = () => request({ url: '/agent/capabilities', method: 'GET', cache: false, silent: true });

const runUrl = (id, action = '') => `/agent/runs/${encodeURIComponent(id)}${action}`;
export const listAgentRunsApi = () => request({ url: '/agent/runs', method: 'GET', cache: false });
export const createAgentRunApi = (data) => request({ url: '/agent/runs', method: 'POST', data });
export const getAgentRunApi = (id) => request({ url: runUrl(id), method: 'GET', cache: false, silent: true });
export const getAgentTimelineApi = (id, after) => request({
	url: runUrl(id, '/timeline'), method: 'GET', data: { after }, cache: false, silent: true
});
export const answerAgentInputApi = (id, data, options = {}) => request({ url: runUrl(id, '/input'), method: 'POST', data, header: v2Header(options.v2) });
export const confirmAgentDraftApi = (id, data, options = {}) => request({ url: runUrl(id, '/confirm'), method: 'POST', data, header: v2Header(options.v2) });
export const cancelAgentRunApi = (id, options = {}) => request({ url: runUrl(id, '/cancel'), method: 'POST', header: v2Header(options.v2) });
export const deleteAgentRunApi = (id) => request({ url: runUrl(id), method: 'DELETE', silent: true });

export const sendChatMessageApi = (data, options = {}) => {
	return request({
		url: '/chat/send',
		method: 'POST',
		data,
		header: v2Header(options.v2),
		timeout: 10 * 60 * 1000
	});
};

export const getChatSessionsApi = (params = {}, options = {}) => {
	return request({
		url: '/chat/sessions',
		method: 'GET',
		data: params,
		header: v2Header(options.v2),
		cache: false
	});
};

export const getChatPendingContextApi = sessionId => request({
	url: `/chat/sessions/${encodeURIComponent(sessionId)}/pending`, method: 'GET', cache: false, silent: true
});

export const deleteChatSessionApi = (sessionId, options = {}) => {
	return request({
		url: `/chat/sessions/${sessionId}`,
		method: 'DELETE',
		header: v2Header(options.v2)
	});
};

export const getChatMessagesApi = (params, options = {}) => {
	return request({
		url: '/chat/messages',
		method: 'GET',
		data: params,
		header: v2Header(options.v2),
		cache: false
	});
};

export const importChatArtifactApi = (artifactId) => {
	return request({
		url: `/chat/artifacts/${artifactId}/import`,
		method: 'POST',
		timeout: 10 * 60 * 1000
	});
};

export const generateDailyPlanDraftApi = (artifactId, userText = '') => {
	return request({
		url: `/chat/artifacts/${artifactId}/daily-plan`,
		method: 'POST',
		data: userText ? { userText } : {},
		timeout: 10 * 60 * 1000
	});
};

export const generateStudyResourceDraftApi = artifactId => request({
	url: `/chat/artifacts/${encodeURIComponent(artifactId)}/study-resources`,
	method: 'POST',
	timeout: 15000
});

const parseSseBlock = (block, onEvent) => {
	let eventName = 'message';
	const dataLines = [];
	block.split(/\r?\n/).forEach((line) => {
		if (!line || line.startsWith(':')) return;
		if (line.startsWith('event:')) {
			eventName = line.slice(6).trim() || 'message';
		} else if (line.startsWith('data:')) {
			dataLines.push(line.slice(5).trimStart());
		}
	});
	if (!dataLines.length) return;
	const rawData = dataLines.join('\n');
	let data = rawData;
	try {
		data = JSON.parse(rawData);
	} catch (error) {
		// Plain-text SSE data is valid and can still be forwarded to the caller.
	}
	onEvent(eventName, data);
};

const createSseParser = (onEvent) => {
	let buffer = '';
	return {
		push(text) {
			buffer += text || '';
			let separator = buffer.match(/\r?\n\r?\n/);
			while (separator && separator.index !== undefined) {
				const block = buffer.slice(0, separator.index);
				buffer = buffer.slice(separator.index + separator[0].length);
				parseSseBlock(block, onEvent);
				separator = buffer.match(/\r?\n\r?\n/);
			}
		},
		finish() {
			if (buffer.trim()) parseSseBlock(buffer, onEvent);
			buffer = '';
		}
	};
};

export const streamAgentEvents = async (id, after, signal, onEvent, options = {}) => {
	// #ifdef H5
	if (typeof fetch !== 'function' || typeof TextDecoder !== 'function') return false;
	const response = await fetch(`${BASE_URL}${runUrl(id, '/events')}`, {
		headers: { Accept: 'text/event-stream', Token: uni.getStorageSync('token') || '', 'Last-Event-ID': String(after), ...v2Header(options.v2) },
		signal
	});
	if (!response.ok || !response.body || !response.headers.get('content-type')?.includes('text/event-stream')) {
		return false;
	}
	const parser = createSseParser((_, event) => onEvent(event));
	const reader = response.body.getReader();
	const decoder = new TextDecoder();
	try {
		for (;;) {
			const { done, value } = await reader.read();
			if (done) break;
			parser.push(decoder.decode(value, { stream: true }));
		}
		parser.push(decoder.decode());
		parser.finish();
		return true;
	} finally {
		reader.releaseLock();
	}
	// #endif
	return false;
};

const replayCompletedResponse = async (response, handlers) => {
	handlers.onStatus?.({ stage: 'generating', message: '结果已生成，正在组织回复' });
	const content = response?.data?.assistantMessage?.content || response?.data?.message?.content || '';
	if (content) handlers.onDelta?.({ content });
	handlers.onResult?.(response?.data || null);
	return { ...response, streamed: false };
};

/**
 * H5 uses a real authenticated SSE connection. Other uni-app targets keep the
 * stable request path and replay the completed answer progressively because
 * chunked-request support differs between native runtimes.
 */
export const sendChatMessageStreamApi = async (data, handlers = {}, options = {}) => {
	// #ifdef H5
	if (typeof fetch !== 'function') {
		return replayCompletedResponse(await sendChatMessageApi(data, options), handlers);
	}

	const controller = typeof AbortController === 'function' ? new AbortController() : null;
	const timeoutId = setTimeout(() => controller?.abort(), 10 * 60 * 1000);
	let finalResult = null;
	let streamError = null;
	const parser = createSseParser((eventName, payload) => {
		if (eventName === 'status' || eventName === 'accepted') handlers.onStatus?.(payload);
		if (eventName === 'run') handlers.onRun?.(payload);
		if (eventName === 'artifact') handlers.onArtifact?.(payload);
		if (eventName === 'delta') handlers.onDelta?.(payload);
		if (eventName === 'result') {
			finalResult = payload;
			handlers.onResult?.(payload);
		}
		if (eventName === 'done') {
			if (!finalResult && payload && typeof payload === 'object') {
				const unwrapped = payload.code === 200 && payload.data ? payload.data : payload;
				if (unwrapped && typeof unwrapped === 'object' && Object.keys(unwrapped).length > 0) {
					finalResult = unwrapped;
					handlers.onResult?.(unwrapped);
				}
			}
			handlers.onDone?.(payload);
		}
		if (eventName === 'error') {
			streamError = Object.assign(new Error(payload?.message || '流式回复失败'), {
				code: payload?.code,
				data: payload
			});
		}
	});

	try {
		const response = await fetch(`${BASE_URL}/chat/send/stream`, {
			method: 'POST',
			headers: {
				'Content-Type': 'application/json',
				'Token': uni.getStorageSync('token') || '',
				...v2Header(options.v2)
			},
			body: JSON.stringify(data),
			signal: controller?.signal
		});
		if (response.status === 401) {
			clearRequestCache();
			uni.removeStorageSync('token');
			uni.removeStorageSync('userId');
			resetAccountScopeState();
			setTimeout(() => uni.reLaunch({ url: '/pages/login/login' }), 300);
			throw new Error('登录已失效，请重新登录');
		}
		const contentType = response.headers.get('content-type') || '';
		if (!response.ok || !contentType.includes('text/event-stream')) {
			let errorBody = null;
			try {
				errorBody = await response.json();
			} catch (error) {
				// Keep a concise fallback message for non-JSON proxy responses.
			}
			throw Object.assign(new Error(errorBody?.message || `流式接口请求失败（${response.status}）`), {
				code: errorBody?.code || response.status,
				status: response.status,
				data: errorBody
			});
		}

		const reader = response.body?.getReader?.();
		if (!reader) {
			throw new Error('当前浏览器不支持流式读取');
		}
		const decoder = new TextDecoder('utf-8');
		while (true) {
			const { done, value } = await reader.read();
			if (done) break;
			parser.push(decoder.decode(value, { stream: true }));
			if (streamError) {
				await reader.cancel();
				break;
			}
		}
		parser.push(decoder.decode());
		parser.finish();
		if (streamError) throw streamError;
		if (!finalResult) throw new Error('流式连接已结束，但未收到完整结果');
		return { data: finalResult, streamed: true };
	} catch (error) {
		if (error?.name === 'AbortError') {
			throw new Error('智能体处理超时，请稍后重试');
		}
		throw error;
	} finally {
		clearTimeout(timeoutId);
	}
	// #endif

	// #ifndef H5
	handlers.onStatus?.({ stage: 'processing', message: '智能体正在分析并生成结果' });
	return replayCompletedResponse(await sendChatMessageApi(data, options), handlers);
	// #endif
};

export const sendPhotoQuestionApi = ({ filePath, sessionId }) => new Promise((resolve, reject) => {
	uni.uploadFile({
		url: `${BASE_URL}/chat/photo-qa`,
		filePath,
		name: 'file',
		formData: {
			sessionId: sessionId || ''
		},
		header: {
			Token: uni.getStorageSync('token') || ''
		},
		timeout: 10 * 60 * 1000,
		success: (response) => {
			let body = response.data;
			try {
				body = typeof body === 'string' ? JSON.parse(body) : body;
			} catch (error) {
				reject(new Error('拍照答疑响应格式错误'));
				return;
			}
			if (response.statusCode === 200 && body?.code === 200) {
				resolve(body);
				return;
			}
			reject(new Error(body?.message || '拍照答疑失败'));
		},
		fail: reject
	});
});

export async function getChatPhotoPreviewApi(imageId, token, signal) {
	const url = `${BASE_URL}/chat/photo-images/${encodeURIComponent(imageId)}`;
	if (!imageId || !token) throw new Error('原图不可用');
	// #ifdef H5
	const response = await fetch(url, { headers: { Token: token }, cache: 'no-store', signal });
	if (!response.ok || !response.headers.get('content-type')?.startsWith('image/')) {
		throw new Error('原图不可用');
	}
	return URL.createObjectURL(await response.blob());
	// #endif

	// #ifndef H5
	return new Promise((resolve, reject) => {
		uni.request({
			url,
			header: { Token: token },
			responseType: 'arraybuffer',
			success(response) {
				const contentType = response.header?.['Content-Type'] || response.header?.['content-type'] || '';
				if (response.statusCode !== 200 || !contentType.startsWith('image/')
					|| !(response.data instanceof ArrayBuffer)) {
					reject(new Error('原图不可用'));
					return;
				}
				resolve(`data:${contentType};base64,${uni.arrayBufferToBase64(response.data)}`);
			},
			fail: reject
		});
	});
	// #endif
}
