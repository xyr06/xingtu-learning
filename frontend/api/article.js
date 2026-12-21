import request from '@/api/request.js';

export const getRecommendedArticlesApi = (limit = 3) => request({
	url: '/articles/recommendations',
	method: 'GET',
	data: { limit },
	cache: false,
	timeout: 6000
});

export const getArticleDetailApi = (articleId) => request({
	url: `/articles/${encodeURIComponent(articleId)}`,
	method: 'GET',
	timeout: 6000
});
