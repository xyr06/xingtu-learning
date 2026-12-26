import request, { BASE_URL, clearRequestCache } from '@/api/request.js';

export const MATERIAL_ROOT = '/agent/materials';

export const getMaterialCapabilities = () => request({ url: `${MATERIAL_ROOT}/capabilities`, cache: false, hideToast: true });
export const listAgentMaterials = (params = {}) => request({ url: MATERIAL_ROOT, data: { page: 1, size: 30, ...params }, cache: false, hideToast: true });
export const getAgentMaterial = (id) => request({ url: `${MATERIAL_ROOT}/${encodeURIComponent(id)}`, cache: false, hideToast: true });
export const getAgentMaterialSegments = (id, page = 1) => request({ url: `${MATERIAL_ROOT}/${encodeURIComponent(id)}/segments`, data: { page, size: 20 }, cache: false, hideToast: true });
export const retryAgentMaterial = (id) => request({ url: `${MATERIAL_ROOT}/${encodeURIComponent(id)}/retry`, method: 'POST', hideToast: true });
export const deleteAgentMaterial = (id) => request({ url: `${MATERIAL_ROOT}/${encodeURIComponent(id)}`, method: 'DELETE', hideToast: true });

export const uploadAgentMaterial = ({ file, filePath, title = '', courseName = '' }) => new Promise((resolve, reject) => {
	const token = uni.getStorageSync('token') || '';
	if (!token) { reject(Object.assign(new Error('请先登录后上传'), { code: 401 })); return; }
	const backend = BASE_URL;
	// 上传可能挂起数秒：换号或换址后到达的旧响应不能写进新的上下文，
	// 尤其是迟到的 401 不能清掉当前账号的登录态。
	const isCurrent = () => token === (uni.getStorageSync('token') || '') && backend === BASE_URL;
	const staleError = () => Object.assign(new Error('登录账号或服务地址已变更，本次上传结果已忽略'), { code: 'STALE_REQUEST_CONTEXT' });
	uni.uploadFile({
		url: `${backend}${MATERIAL_ROOT}`,
		...(file ? { files: [{ name: 'file', file }] } : { filePath, name: 'file' }),
		formData: { title, courseName },
		header: { Token: token }, timeout: 60000,
		success: (response) => {
			if (!isCurrent()) { reject(staleError()); return; }
			let body;
			try { body = typeof response.data === 'string' ? JSON.parse(response.data) : response.data; }
			catch { reject(new Error('资料上传响应格式不正确')); return; }
			if (response.statusCode === 401 || body?.code === 401) {
				uni.removeStorageSync('token');
				uni.removeStorageSync('userId');
				clearRequestCache();
				reject(Object.assign(new Error('登录已失效，请重新登录'), { code: 401 }));
				return;
			}
			if (response.statusCode < 200 || response.statusCode >= 300 || body?.code !== 200) {
				reject(Object.assign(new Error(body?.message || '资料上传失败，请重试'), { code: body?.code || response.statusCode }));
				return;
			}
			clearRequestCache();
			resolve(body);
		},
		fail: (error) => {
			if (!isCurrent()) { reject(staleError()); return; }
			reject(new Error(error?.errMsg || '资料上传失败，请检查网络后重试'));
		}
	});
});

export const isStarModelRequired = error => Number(error?.code) === 40911;

export const isAuthenticationError = (error) => Number(error?.code) === 401 || Number(error?.statusCode) === 401;
export const materialErrorText = (error) => {
	if (isAuthenticationError(error)) return '登录已失效，请重新登录后查看。';
	if (['MATERIAL_UNSUPPORTED', 40031].includes(error?.code)) return '该文件格式暂不支持，请选择 PDF、PPTX、DOCX、TXT、Markdown 或常见图片格式。';
	if (['MATERIAL_LIMIT', 40032].includes(error?.code)) return '资料数量或文件大小超过当前账号配额。';
	return error?.message || '资料服务暂不可用，请检查后端地址或服务状态后重试。';
};

export const resolveQaCitation = citation => request({ url: '/chat/citations/source', method: 'POST', data: citation, cache: false, hideToast: true });
