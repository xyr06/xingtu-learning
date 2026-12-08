const AVATAR_VERSION_STORAGE_KEY = 'avatarResourceVersion';

export const getAvatarVersion = () => {
	const value = Number(uni.getStorageSync(AVATAR_VERSION_STORAGE_KEY));
	return Number.isFinite(value) && value > 0 ? value : 0;
};

export const markAvatarUpdated = () => {
	const previous = getAvatarVersion();
	const version = Math.max(Date.now(), previous + 1);
	uni.setStorageSync(AVATAR_VERSION_STORAGE_KEY, version);
	return version;
};
