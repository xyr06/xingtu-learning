import request, {
	BASE_URL
} from '@/api/request.js';

export const getStudyNotesApi = (params = {}) => request({
	url: '/learning-records/notes',
	method: 'GET',
	data: params,
	cacheTtl: 15000
});

export const createStudyNoteApi = (data) => request({
	url: '/learning-records/notes',
	method: 'POST',
	data
});

export const deleteStudyNoteApi = (noteId) => request({
	url: `/learning-records/notes/${noteId}`,
	method: 'DELETE'
});

export const getMistakeRecordsApi = (params = {}) => request({
	url: '/learning-records/mistakes',
	method: 'GET',
	data: params,
	cacheTtl: 15000
});

export const createMistakeRecordApi = (data) => request({
	url: '/learning-records/mistakes',
	method: 'POST',
	data
});

export const deleteMistakeRecordApi = (mistakeId) => request({
	url: `/learning-records/mistakes/${mistakeId}`,
	method: 'DELETE'
});

export const reviewMistakeRecordApi = (mistakeId) => request({
	url: `/learning-records/mistakes/${mistakeId}/review`,
	method: 'POST'
});

export const uploadLearningImageApi = (filePath) => new Promise((resolve, reject) => {
	uni.uploadFile({
		url: `${BASE_URL}/files/upload-image`,
		filePath,
		name: 'file',
		header: {
			Token: uni.getStorageSync('token') || ''
		},
		success: (response) => {
			let body = response.data;
			try {
				body = typeof body === 'string' ? JSON.parse(body) : body;
			} catch (error) {
				reject(new Error('图片上传响应格式错误'));
				return;
			}
			if (response.statusCode === 200 && body?.code === 200 && body?.data?.url) {
				resolve(body.data.url);
				return;
			}
			reject(new Error(body?.message || '图片上传失败'));
		},
		fail: reject
	});
});
