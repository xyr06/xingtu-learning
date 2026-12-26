import request, { BASE_URL } from '@/api/request.js';

export const getQuestionSetsApi = (params = {}, options = {}) => request({
	url: '/question-platform/sets',
	method: 'GET',
	data: params,
	cacheTtl: 60000,
	cache: options.cache !== false
});

export const getLearningResourcesApi = (params = {}, options = {}) => request({
	url: '/learning-resources',
	method: 'GET',
	data: params,
	cacheTtl: 60000,
	cache: options.cache !== false
});

export const getLearningResourceDetailApi = (resourceId) => request({
	url: `/learning-resources/${resourceId}`,
	method: 'GET',
	cacheTtl: 60000
});

export const getQuestionSetDetailApi = (setId) => request({
	url: `/question-platform/sets/${setId}`,
	method: 'GET',
	cacheTtl: 60000
});

export const collectQuestionSetApi = (setId, relationType = 'favorite') => request({
	url: `/question-platform/sets/${setId}/collect`,
	method: 'POST',
	data: { relationType }
});

export const recordQuestionSetDownloadApi = (setId) => request({
	url: `/question-platform/sets/${setId}/download-record`,
	method: 'POST'
});

export const generatePersonalSetApi = (data) => request({
	url: '/question-platform/personal-sets',
	method: 'POST',
	data,
	timeout: 10 * 60 * 1000
});

export const previewPersonalSetApi = (data) => request({
	url: '/question-platform/personal-sets/preview',
	method: 'POST',
	data,
	timeout: 10 * 60 * 1000
});

export const getAutoGenerationContextApi = (days = 5) => request({
	url: '/question-platform/personal-sets/auto-context',
	method: 'GET',
	data: { days },
	cache: false,
	timeout: 15000
});

export const previewAutoPersonalSetApi = (data = {}) => request({
	url: '/question-platform/personal-sets/auto-preview',
	method: 'POST',
	data,
	timeout: 10 * 60 * 1000
});

export const importPersonalSetApi = (data) => request({
	url: '/question-platform/personal-sets/import',
	method: 'POST',
	data,
	timeout: 10 * 60 * 1000
});

export const deletePersonalSetApi = (setId) => request({
	url: `/question-platform/personal-sets/${setId}`,
	method: 'DELETE'
});

export const generateStudyDaySetApi = ({ profileId, dailyPlanId, days = 1, shortPractice = false }) => request({
    url: '/question-platform/personal-sets/study-day?profileId=' + encodeURIComponent(profileId)
        + '&dailyPlanId=' + encodeURIComponent(dailyPlanId) + '&days=' + days + '&shortPractice=' + shortPractice,
    method: 'POST',
    timeout: 180000
});

export const getPracticeListApi = () => request({
	url: '/question-platform/practices',
	method: 'GET',
	cacheTtl: 15000
});

export const createPracticeApi = (data) => request({
	url: '/question-platform/practice',
	method: 'POST',
	data,
	timeout: 10 * 60 * 1000
});

export const getPracticeApi = (sessionId) => request({
	url: `/question-platform/practice/${sessionId}`,
	method: 'GET',
	cacheTtl: 15000
});

export const deletePracticeApi = (sessionId) => request({
	url: `/question-platform/practice/${sessionId}`,
	method: 'DELETE'
});

export const submitPracticeApi = (sessionId, answers) => request({
	url: `/question-platform/practice/${sessionId}/submit`,
	method: 'POST',
	data: { answers },
	timeout: 10 * 60 * 1000
});

export const importPracticeAnswerToMistakeApi = (answerId) => request({
	url: `/question-platform/practice/answers/${answerId}/mistake`,
	method: 'POST'
});

export const buildQuestionSetExportUrl = (setId, format = 'pdf') => {
	return `${BASE_URL}/question-platform/sets/${setId}/export?format=${encodeURIComponent(format)}`;
};

export const buildMaterialFileUrl = (materialId, download = false) => {
	return `${BASE_URL}/question-platform/materials/${materialId}/file?download=${download ? 'true' : 'false'}`;
};

export const buildQuestionImageUrl = (imageUrl) => {
	const value = String(imageUrl || '').trim();
	if (!value || /^(https?:|data:image|blob:|file:|wxfile:|_doc\/)/i.test(value)) return value;
	return `${BASE_URL}${value.startsWith('/') ? '' : '/'}${value}`;
};
