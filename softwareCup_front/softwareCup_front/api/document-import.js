import request, { BASE_URL, clearRequestCache } from '@/api/request.js';

const root = '/question-platform/personal-sets/document-imports';
export const getDocumentImportCapabilities = () => request({ url: `${root}/capabilities`, cache: false });
export const listDocumentImports = () => request({ url: root, cache: false });
export const getDocumentImport = (id) => request({ url: `${root}/${id}`, cache: false });
export const retryDocumentImport = (id) => request({ url: `${root}/${id}/retry`, method: 'POST' });
export const deleteDocumentImport = (id) => request({ url: `${root}/${id}`, method: 'DELETE' });
export const confirmDocumentImport = (id, data) => request({ url: `${root}/${id}/confirm`, method: 'POST', data });

// H5 passes a File object; uni-app platforms supporting a document picker can pass filePath.
export const uploadDocumentImport = ({ file, filePath, courseName, title }) => new Promise((resolve, reject) => {
	uni.uploadFile({
		url: `${BASE_URL}${root}`,
		...(file ? { files: [{ name: 'file', file }] } : { filePath, name: 'file' }),
		formData: { courseName, title },
		header: { Token: uni.getStorageSync('token') || '' }, timeout: 60000,
		success: (response) => {
			let body;
			try { body = typeof response.data === 'string' ? JSON.parse(response.data) : response.data; }
			catch { reject(new Error('文件上传响应异常')); return; }
			if (response.statusCode === 401 || body?.code === 401) {
				uni.removeStorageSync('token'); uni.removeStorageSync('userId');
				uni.reLaunch({ url: '/pages/login/login' });
				reject(new Error('请重新登录后上传')); return;
			}
			if (response.statusCode !== 200 || body?.code !== 200) {
				reject(new Error(body?.message || '文件上传失败')); return;
			}
			clearRequestCache(); resolve(body);
		},
		fail: (error) => reject(new Error(error.errMsg || '文件上传失败，请重试'))
	});
});
