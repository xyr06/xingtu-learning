// 账号范围状态重置的注册表。
// 目的：换后端地址/换账号时，各模块（请求缓存、图片缓存等）都能在不需要互相 import 的前提下清理自己的内存状态。
// runtime.js 只依赖本模块，本模块不依赖 runtime/request，避免循环引用。

const cleanups = new Set();

export function onAccountScopeReset(cleanup) {
	if (typeof cleanup !== 'function') return () => {};
	cleanups.add(cleanup);
	return () => cleanups.delete(cleanup);
}

/** 清理所有已注册的账号范围内存状态；单个失败不影响其余。 */
export function resetAccountScopeState() {
	const failed = [];
	cleanups.forEach((cleanup) => {
		try {
			cleanup();
		} catch (error) {
			failed.push(String(error?.message || error));
		}
	});
	return failed;
}
