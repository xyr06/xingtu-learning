import request from '@/api/request.js';

export const getProfileHistoryApi = () => {
	return request({
		url: '/profile/history',
		method: 'GET',
		cacheTtl: 30000
	});
};

export const getProfileDetailApi = (params = {}) => {
	return request({
		url: '/profile/detail',
		method: 'GET',
		data: params,
		cacheTtl: 30000
	});
};

export const getProfileVersionsApi = (taskId) => {
	return request({
		url: '/profile/versions',
		method: 'GET',
		data: { taskId },
		cacheTtl: 30000
	});
};

export const recordProfileVersionPlanningActionApi = (versionId, planningAction) => {
	return request({
		url: `/profile/versions/${versionId}/planning-action`,
		method: 'POST',
		data: { planningAction }
	});
};
