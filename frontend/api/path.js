import request from '@/api/request.js';
import { BASE_URL } from '@/api/request.js';

export const getPlanningResourceApi = (data) => request({ url: '/path/resource', method: 'GET', data, cache: false });

export const getStudyResourceBundlesApi = profileId => request({
	url: '/path/study-resources', method: 'GET', data: { profileId }, cache: false
});
export const getStudyVideoApi = profileId => request({
	url: '/path/study-video', method: 'GET', data: { profileId }, cache: false, silent: true
});

const bundlePath = bundleId => `/path/study-resources/${encodeURIComponent(bundleId)}`;
export const getStudyResourceBundleApi = bundleId => request({ url: bundlePath(bundleId), method: 'GET', cache: false });
export const confirmStudyPracticeApi = bundleId => request({
	url: bundlePath(bundleId) + '/practice', method: 'POST', timeout: 20000
});
export const studyResourceDownloadUrl = (bundleId, kind) =>
	BASE_URL + bundlePath(bundleId) + `/${encodeURIComponent(kind)}/download`;

export const prepareStudyDayGuideApi = (profileId, dailyPlanId) => request({
    url: '/path/study-day/guide?profileId=' + encodeURIComponent(profileId) + '&dailyPlanId=' + encodeURIComponent(dailyPlanId),
    method: 'POST',
    timeout: 100000
});

export const generateLearningPathApi = (data) => {
	return request({
		url: '/path/generate',
		method: 'POST',
		data
	});
};

export const getCurrentLearningPathApi = (params = {}, options = {}) => {
	return request({
		url: '/path/current',
		method: 'GET',
		data: params,
		cacheTtl: 15000,
        ...options
	});
};

export const getTodayLearningPlanApi = (params = {}) => {
	return request({
		url: '/path/today',
		method: 'GET',
		data: params,
		timeout: 6000,
		cache: false
	});
};

export const submitDailyPlanFeedbackApi = (data) => {
	return request({
		url: '/path/daily-feedback',
		method: 'POST',
		data
	});
};

export const generateLearningAssessmentApi = (data) => {
	return request({
		url: '/path/learning-assessment',
		method: 'POST',
		data,
		timeout: 10 * 60 * 1000
	});
};
