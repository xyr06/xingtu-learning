import { reactive } from 'vue';

export const appModalState = reactive({
	visible: false,
	title: '',
	content: '',
	showCancel: true,
	cancelText: '取消',
	confirmText: '确定',
	confirmColor: '#344a68'
});

let pendingDialog = null;
let restoreTabBarAfterClose = false;
const TAB_ROUTES = new Set([
	'pages/home/home',
	'pages/starchat/starchat',
	'pages/library/library',
	'pages/profile/profile'
]);

const currentRoute = () => {
	const pages = typeof getCurrentPages === 'function' ? getCurrentPages() : [];
	return String(pages[pages.length - 1]?.route || '');
};

const finishDialog = (confirm) => {
	if (!pendingDialog) return;
	const current = pendingDialog;
	pendingDialog = null;
	appModalState.visible = false;
	if (restoreTabBarAfterClose) {
		uni.showTabBar({ animation: true, fail: () => {} });
	}
	restoreTabBarAfterClose = false;
	const result = { confirm: !!confirm, cancel: !confirm };
	try {
		current.options.success?.(result);
	} finally {
		current.options.complete?.(result);
		current.resolve(result);
	}
};

export const confirmAppModal = () => finishDialog(true);
export const cancelAppModal = () => finishDialog(false);

export const showAppModal = (options = {}) => new Promise((resolve) => {
	if (pendingDialog) {
		finishDialog(false);
	}
	pendingDialog = { options, resolve };
	appModalState.title = String(options.title || '提示');
	appModalState.content = String(options.content || '');
	appModalState.showCancel = options.showCancel !== false;
	appModalState.cancelText = String(options.cancelText || '取消');
	appModalState.confirmText = String(options.confirmText || '确定');
	appModalState.confirmColor = String(options.confirmColor || '#344a68');
	const route = currentRoute();
	if (TAB_ROUTES.has(route)) {
		uni.hideTabBar({ animation: true, fail: () => {} });
		// 题库数量上限弹窗位于已经隐藏 tabBar 的生成面板内，由面板关闭时负责恢复。
		restoreTabBarAfterClose = route !== 'pages/library/library';
	}
	appModalState.visible = true;
});
