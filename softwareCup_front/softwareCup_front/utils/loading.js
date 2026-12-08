// uni-h5 的 hideLoading 不识别 noConflict：只要当前弹层不是 loading（例如已被请求层的 toast 顶替），
// 再调用 hideLoading 就会在控制台输出「showLoading 与 hideLoading 必须配对使用」。
// loading 与 toast 共用同一个弹层实例，所以：
// - 弹层内容已不是 loading（已被 toast 顶替）：不再隐藏。
// - 其余情况（loading 显示中、尚未渲染，或请求失败得太快 loading 没来得及显示）：正常隐藏，避免遮罩残留。
// - 非 H5 端：直接隐藏（App 运行时支持 noConflict）。
// toast 顶替 loading 后，DOM 要到下一个宏任务才更新，所以先等一拍再判断。调用方需要 await。
const nextFrame = () => new Promise((resolve) => setTimeout(resolve, 0));

export const hideLoadingIfShown = async () => {
	// #ifdef H5
	if (typeof document !== 'undefined') {
		await nextFrame();
		const popup = document.querySelector('uni-toast');
		if (popup && !popup.querySelector('.uni-loading')) return;
	}
	// #endif
	uni.hideLoading({ noConflict: true });
};
