import request, { clearRequestCache } from '@/api/request.js';

export const getStageTasksApi = (params = {}) => {
	return request({
		url: '/tasks',
		method: 'GET',
		data: params,
		cache: false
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

export const selectStageTaskApi = async taskId => {
 const result=await request({url:`/tasks/${encodeURIComponent(taskId)}/select`,method:'POST'});
 clearRequestCache();
 return result;
};
