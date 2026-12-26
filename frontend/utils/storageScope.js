// 与「当前登录账号 + 当前后端」绑定的本地存储清理。
// 不依赖 runtime，避免与 config/runtime.js 形成循环引用。
//
// 注意（D3 修复）：H5 生产构建里全局 `uni` 不提供 getStorageInfoSync（仅 request/存取的子集），
// 只依赖它会导致换址清理静默失效、旧 token/userId 残留。这里改为：
//   1) 优先用 storage.getStorageInfoSync()；
//   2) 不可用时在 H5 直接枚举 localStorage；
//   3) 两者都不可用才放弃（返回空列表，不影响调用方）。
// 删除同样优先用 storage.removeStorageSync，缺失时回退 localStorage.removeItem。

// 这些键保存的是某个账号在某个后端下的数据或待恢复状态。
// 换后端地址时账号必然登出，因此整组移除；界面上与账号无关的偏好不在此列。
export const ACCOUNT_SCOPED_STORAGE_PREFIXES = [
	'token',
	'userId',
	'loginSessionId',
	'starchatRecovery',
	'starChatUnreadCount',
	'homeSnapshot:',
	'homeTweets:',
	'personalProfile',
	'pendingProfilePlanningActions',
	'handledProfileAdaptationArtifacts',
	'a3_question_set_drafts:',
	'avatarResourceVersion',
	'xingtu.theme',
	'xingtu.reader',
	'xingtu.dataSource',
	'xt:anchor:',
	'xt:draft:',
	// 旧版交接数据（utils/chatHandoff.clearLegacyChatHandoffs 的另一条路径）
	'pendingChatContext',
	'pendingPhotoQaSubmission',
	'pendingPhotoQaResult'
];

const readKeys = (storage) => {
	try {
		const info = typeof storage?.getStorageInfoSync === 'function' ? storage.getStorageInfoSync() : null;
		if (info && Array.isArray(info.keys) && info.keys.length) return info.keys;
	} catch (error) {
		// 继续走平台回退。
	}
	// #ifdef H5
	try {
		const keys = [];
		for (let index = 0; index < localStorage.length; index += 1) keys.push(localStorage.key(index));
		return keys.filter(Boolean);
	} catch (error) {
		return [];
	}
	// #endif
	return [];
};

const removeKey = (storage, key) => {
	const target = storage || (typeof uni !== 'undefined' ? uni : null);
	if (target && typeof target.removeStorageSync === 'function') {
		target.removeStorageSync(key);
		return;
	}
	// #ifdef H5
	localStorage.removeItem(key);
	// #endif
};

export function removeStorageByPrefixes(prefixes, storage = typeof uni !== 'undefined' ? uni : null) {
	const removed = [];
	const keys = readKeys(storage);
	keys.forEach((key) => {
		if (!prefixes.some(prefix => key === prefix || key.startsWith(prefix))) return;
		try {
			removeKey(storage, key);
			removed.push(key);
		} catch (error) {
			// 单个键删除失败不影响其余键。
		}
	});
	return removed;
}

/** 供调试与证据脚本使用：判断某组前缀是否还有残留键。 */
export function findScopedStorageLeftovers(prefixes = ACCOUNT_SCOPED_STORAGE_PREFIXES, storage = typeof uni !== 'undefined' ? uni : null) {
	return readKeys(storage).filter(key => prefixes.some(prefix => key === prefix || key.startsWith(prefix)));
}
