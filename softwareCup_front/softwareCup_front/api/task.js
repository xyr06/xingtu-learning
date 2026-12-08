import request from '@/api/request.js';

export const getStageTasksApi = (params = {}) => {
	return request({
		url: '/tasks',
		method: 'GET',
		data: params,
		cacheTtl: 15000
	});
};

export const getStageTaskDetailApi = (params = {}) => {
	const { taskId, profileId } = typeof params === 'string'
		? { taskId: params, profileId: '' }
		: params;
	return request({
		url: '/tasks/detail',
		method: 'GET',
		data: {
			...(taskId ? { taskId } : {}),
			...(profileId ? { profileId } : {})
		},
		cacheTtl: 30000
	});
};

export const getStudyStatsApi = () => {
	return request({
		url: '/tasks/study-stats',
		method: 'GET',
		cacheTtl: 30000
	});
};

export const deleteStageTaskApi = (taskId) => {
	return request({
		url: `/tasks/${taskId}`,
		method: 'DELETE'
	});
};
