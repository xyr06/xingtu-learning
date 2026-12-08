// api/user.js
import request, { BASE_URL, clearRequestCache } from '@/api/request.js' 

/**
 * 用户登录接口 (对应文档 3.1)
 * @param {Object} data {mobile, password}
 */
export const loginApi = (data) => {
	return request({
		url: '/user/login',
		method: 'POST',
		data
	})
}

/**
 * 用户注册接口 (对应文档 3.2)
 * @param {Object} data {mobile, password, confirmPassword}
 */
export const registerApi = (data) => {
	return request({
		url: '/user/register',
		method: 'POST',
		data
	})
}

/**
 * 获取用户信息 (对应文档 3.4)
 */
export const getUserProfileApi = () => {
	return request({
		url: '/user/profile',
		method: 'GET',
		cache: false
	})
}

/**
 * 更新当前用户个人资料
 * @param {Object} data {nickname, avatar, birthDate, gender, province, city, schoolStage, schoolName, grade, major, availableStudyHours, availableStudyMinutes, learningPreference}
 */
export const updateUserProfileApi = (data) => {
	return request({
		url: '/user/profile',
		method: 'PUT',
		data
	})
}

/** 上传当前用户头像。 */
export const uploadUserAvatarApi = (filePath) => new Promise((resolve, reject) => {
	const token = uni.getStorageSync('token') || '';
	uni.uploadFile({
		url: `${BASE_URL}/user/avatar`,
		filePath,
		name: 'avatar',
		header: token ? { Token: token } : {},
		timeout: 30000,
		success: (response) => {
			let body;
			try {
				body = JSON.parse(response.data || '{}');
			} catch (error) {
				reject({ message: '头像上传响应格式异常' });
				return;
			}
			if (response.statusCode === 200 && body?.code === 200) {
				clearRequestCache('/user/profile');
				resolve(body);
				return;
			}
			reject(body || { message: '头像上传失败' });
		},
		fail: (error) => reject({ ...error, message: error?.errMsg || '头像上传失败' })
	});
});
