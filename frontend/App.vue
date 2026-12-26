<script>
	import { clearLegacyChatHandoffs } from '@/utils/chatHandoff.js';

	export default {
		onLaunch: function() {
			clearLegacyChatHandoffs();
			console.log('App Launch')
		},
		onShow: function() {
			console.log('App Show')
			const unread = Number(uni.getStorageSync('starChatUnreadCount') || 0)
			if (unread > 0) {
				uni.setTabBarBadge({
					index: 2,
					text: String(Math.min(unread, 99)),
					fail: () => {}
				})
			}
		},
		onHide: function() {
			console.log('App Hide')
		}
	}
</script>

<style lang="scss">
/* 1. 先引入主题变量库打底 */
@import "@/uni_modules/uview-plus/theme.scss";
/* 2. 再引入核心样式库 */
@import "@/uni_modules/uview-plus/index.scss";
/* 2.5 沉浸书页局部样式（严格限定在 .xt-book-scope 内，不影响全站默认背景与字体） */
@import "@/styles/book-scope.scss";
@import "katex/dist/katex.min.css";

/* 3. A3 全站设计令牌：颜色 / 字号 / 间距 / 圆角 / 阴影（页面样式一律引用这些变量） */
:root,
page {
	/* 品牌黑白灰 */
	--a3-primary: #1a1a1a;
	--a3-primary-dark: #000000;
	--a3-primary-disabled: #999999;
	--a3-primary-light: #f5f5f5;
	/* 页面 / 卡片 / 输入 */
	--a3-bg-page: #fafafa;
	--a3-bg-card: #ffffff;
	--a3-bg-input: #f5f7fa;
	--a3-bg-hover: #f0f2f5;
	/* 文字层级：主文字 / 次级文字 / 辅助文字 / 占位 */
	--a3-text-main: #1a1a1a;
	--a3-text-muted: #667085;
	--a3-text-sub: #8a93a3;
	--a3-text-placeholder: #9aa3af;
	--a3-text-inverse: #ffffff;
	/* 强调色：沿用首页与知识库现有的青蓝，只用于主操作、选中态与关键数字 */
	--a3-accent: #4f7df3;
	--a3-accent-soft: #edf2ff;
	/* 语义色 */
	--a3-success: #42a77a;
	--a3-warning: #9a6500;
	--a3-danger: #b5473d;
	--a3-danger-soft: #fff0ed;
	/* 边框与阴影层级 */
	--a3-border: #e6eaf0;
	--a3-border-light: #eef1f5;
	--a3-shadow-card: 0 8rpx 30rpx rgba(31, 41, 55, 0.04);
	--a3-shadow-float: 0 16rpx 48rpx rgba(31, 41, 55, 0.12);
	/* 圆角阶梯：小元素 12 / 控件 20 / 卡片 28 / 大卡片 36 */
	--a3-radius-sm: 12rpx;
	--a3-radius-md: 20rpx;
	--a3-radius-lg: 28rpx;
	--a3-radius-xl: 36rpx;
	/* 字号阶梯（rpx）：辅助 20 / 22，正文 24 / 26 / 28，标题 30 / 32 / 36 / 40 / 44 / 52 */
	--a3-fs-xs: 20rpx;
	--a3-fs-sm: 22rpx;
	--a3-fs-base: 24rpx;
	--a3-fs-md: 26rpx;
	--a3-fs-body: 28rpx;
	--a3-fs-lg: 30rpx;
	--a3-fs-title: 32rpx;
	--a3-fs-xl: 36rpx;
	--a3-fs-2xl: 40rpx;
	--a3-fs-3xl: 44rpx;
	--a3-lh-tight: 1.3;
	--a3-lh-base: 1.5;
	--a3-lh-loose: 1.7;
	/* 间距与容器 */
	--a3-gutter: 32rpx;
	--a3-gap: 24rpx;
	--a3-content-max: 1120px;
	--a3-reading-max: 760px;

	/* uView Plus 组件主题对齐到同一套令牌 */
	--up-primary: var(--a3-primary);
	--up-primary-dark: var(--a3-primary-dark);
	--up-primary-disabled: var(--a3-primary-disabled);
	--up-primary-light: var(--a3-primary-light);
	--up-main-color: var(--a3-text-main);
	--up-content-color: var(--a3-text-muted);
	--up-tips-color: var(--a3-text-sub);
	--up-border-color: var(--a3-border);
	--up-bg-color: var(--a3-bg-hover);
	--up-success: var(--a3-success);
	--up-warning: var(--a3-warning);
	--up-error: var(--a3-danger);
}

page {
	background-color: var(--a3-bg-page);
	color: var(--a3-text-main);
	/* 全站统一无衬线字体栈：中英文与数字同一字族，避免数字回落到衬线字体 */
	font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "HarmonyOS Sans SC", "Microsoft YaHei", "Helvetica Neue", Arial, sans-serif;
	-webkit-font-smoothing: antialiased;
	-webkit-text-size-adjust: 100%;
}

/* 全站通用视觉类：卡片 / 分组标题 / 辅助文字 / 主次按钮，页面可按需复用 */
.a3-card {
	background: var(--a3-bg-card);
	border: 1rpx solid var(--a3-border-light);
	border-radius: var(--a3-radius-lg);
	box-shadow: var(--a3-shadow-card);
	box-sizing: border-box;
}

.a3-section-title {
	font-size: var(--a3-fs-lg);
	font-weight: 700;
	line-height: var(--a3-lh-tight);
	color: var(--a3-text-main);
}

.a3-caption {
	font-size: var(--a3-fs-xs);
	line-height: var(--a3-lh-base);
	color: var(--a3-text-sub);
}

/* #ifdef H5 */
/* 电脑与平板：底部导航项不再铺满整屏，收敛为居中的等宽一组 */
@media (min-width: 768px) {
	.uni-tabbar {
		justify-content: center;
	}

	.uni-tabbar__item {
		flex: 0 1 160px;
	}
}

.uni-scroll-view::-webkit-scrollbar,
uni-scroll-view::-webkit-scrollbar {
	width: 6px;
	height: 6px;
}

.uni-scroll-view::-webkit-scrollbar-thumb,
uni-scroll-view::-webkit-scrollbar-thumb {
	background: rgba(26, 26, 26, 0.16);
	border-radius: 999px;
}

.uni-scroll-view::-webkit-scrollbar-track,
uni-scroll-view::-webkit-scrollbar-track {
	background: transparent;
}
/* #endif */

/* 页面级加载、失败、空数据等状态统一占满手机当前可用视口。 */
.a3-state-page {
	min-height: 100vh !important;
	display: flex !important;
	flex-direction: column !important;
	box-sizing: border-box;
}

.a3-state-content {
	flex: 1 1 auto !important;
	min-height: 0;
	display: flex !important;
	flex-direction: column !important;
	box-sizing: border-box;
}

.a3-full-page-state {
	flex: 1 1 auto !important;
	width: 100%;
	min-height: calc(100vh - var(--status-bar-height, 0px) - 220rpx) !important;
	box-sizing: border-box;
	display: flex !important;
	flex-direction: column !important;
	align-items: center !important;
	justify-content: center !important;
	text-align: center;
}

.a3-state-content > .a3-full-page-state {
	min-height: 0 !important;
}
</style>
