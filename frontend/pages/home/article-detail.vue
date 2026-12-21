<template>
	<view class="article-page a3-state-page">
		<view class="reading-progress" :style="{ width: `${readingProgress}%` }"></view>
		<view class="top-bar">
			<view class="nav-button" @click="goBack">
				<up-icon name="arrow-left" size="20" color="#183842"></up-icon>
			</view>
			<text class="nav-title">阅读文章</text>
			<view class="nav-button" @click="shareArticle">
				<up-icon name="share-square" size="20" color="#183842"></up-icon>
			</view>
		</view>

		<view v-if="loading" class="state-panel a3-full-page-state">
			<view class="loading-orbit"><view class="loading-core"></view></view>
			<text class="state-title">正在准备阅读内容</text>
			<text class="state-desc">稍等一下，好内容马上就来</text>
		</view>

		<view v-else-if="errorMessage" class="state-panel a3-full-page-state">
			<view class="error-icon"><up-icon name="info-circle" size="28" color="#438f94"></up-icon></view>
			<text class="state-title">文章暂时无法打开</text>
			<text class="state-desc">{{ errorMessage }}</text>
			<view class="retry-button" @click="loadArticle">重新加载</view>
		</view>

		<template v-else>
			<view class="hero-card" :class="{ 'is-previewable': article.imageUrl }" @click="previewArticleImage(article.imageUrl)">
				<image v-if="article.imageUrl" class="hero-image" :src="article.imageUrl" mode="aspectFill"></image>
				<view v-else class="hero-placeholder">
					<view class="placeholder-book"><view></view><view></view></view>
					<text>LEARNING NOTES</text>
				</view>
				<view class="hero-shade"></view>
				<view v-if="article.imageUrl" class="image-preview-hint">
					<up-icon name="scan" size="15" color="#ffffff"></up-icon>
					<text>点击查看大图</text>
				</view>
				<view class="hero-content">
					<view class="article-type">{{ article.type || '学习精选' }}</view>
					<text class="article-title">{{ article.title }}</text>
					<view class="article-meta">
						<text>{{ formattedDate }}</text><view class="meta-dot"></view><text>约 {{ readingMinutes }} 分钟阅读</text>
					</view>
				</view>
			</view>

			<view class="reading-card">
				<view class="reading-intro">
					<view class="intro-mark">READ</view>
					<text>保持自己的节奏，带着一个问题开始阅读。</text>
				</view>
				<view class="article-markdown">
					<up-markdown :content="renderContent" :preview-img="true"></up-markdown>
				</view>
				<view class="article-end">
					<view class="end-line"></view><text>阅读完成</text><view class="end-line"></view>
				</view>
			</view>

			<view class="bottom-actions">
				<view class="secondary-action" @click="goBack"><up-icon name="arrow-left" size="17" color="#376d73"></up-icon><text>返回首页</text></view>
				<view class="primary-action" @click="scrollToTop"><up-icon name="arrow-up" size="17" color="#ffffff"></up-icon><text>回到顶部</text></view>
			</view>
		</template>
	</view>
</template>

<script setup>
	import { computed, nextTick, ref } from 'vue';
	import { onLoad, onPageScroll } from '@dcloudio/uni-app';
	import { getArticleDetailApi } from '@/api/article.js';
	import { BASE_URL } from '@/api/request.js';

	const articleId = ref('');
	const article = ref({});
	const loading = ref(true);
	const errorMessage = ref('');
	const readingProgress = ref(0);
	const contentHeight = ref(0);

	const normalizeImageUrl = (url) => {
		const rawUrl = String(url || '').trim();
		if (!rawUrl) return '';
		if (/^(https?:)?\/\//i.test(rawUrl) || rawUrl.startsWith('data:image')) return rawUrl;
		const publicPath = rawUrl.replace(/^\/admin\/articles\//, '/articles/');
		const prefix = BASE_URL.replace(/\/$/, '');
		return publicPath.startsWith('/') ? `${prefix}${publicPath}` : `${prefix}/${publicPath}`;
	};

	const renderContent = computed(() => {
		const content = String(article.value.content || '').trim();
		if (!content) return '> 这篇文章暂时还没有正文。';
		const hasMarkdownStructure = /(^|\n)\s{0,3}(#{1,6}\s|[-*+]\s|\d+\.\s|>\s|```)|\*\*[^*]+\*\*/m.test(content);
		const structured = hasMarkdownStructure
			? content
			: content.split(/\n+/).map(line => line.trim()).filter(Boolean).join('\n\n');
		return structured.replace(/(!\[[^\]]*\]\()([^)]+)(\))/g, (match, prefix, url, suffix) => {
			return `${prefix}${normalizeImageUrl(url)}${suffix}`;
		});
	});

	const plainText = computed(() => renderContent.value
		.replace(/!\[[^\]]*\]\([^)]*\)/g, '')
		.replace(/[#>*_`\[\]()-]/g, '')
	);
	const readingMinutes = computed(() => Math.max(1, Math.ceil(plainText.value.length / 500)));
	const formattedDate = computed(() => {
		const value = article.value.updateTime || article.value.createTime;
		if (!value) return '近期更新';
		const date = new Date(value);
		if (Number.isNaN(date.getTime())) return String(value).slice(0, 10);
		return `${date.getFullYear()}.${String(date.getMonth() + 1).padStart(2, '0')}.${String(date.getDate()).padStart(2, '0')}`;
	});

	const measureContent = () => nextTick(() => {
		uni.createSelectorQuery().select('.article-page').boundingClientRect(rect => {
			contentHeight.value = Number(rect?.height || 0);
		}).exec();
	});

	const loadArticle = async () => {
		if (!articleId.value) {
			errorMessage.value = '缺少文章编号';
			loading.value = false;
			return;
		}
		loading.value = true;
		errorMessage.value = '';
		try {
			const result = await getArticleDetailApi(articleId.value);
			const data = result.data || {};
			article.value = { ...data, imageUrl: normalizeImageUrl(data.imageUrl) };
			measureContent();
		} catch (error) {
			errorMessage.value = error?.message || '请检查网络后重试';
		} finally {
			loading.value = false;
		}
	};

	const goBack = () => uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/home/home' }) });
	const scrollToTop = () => uni.pageScrollTo({ scrollTop: 0, duration: 300 });
	const shareArticle = () => uni.showToast({ title: '可通过右上角菜单分享文章', icon: 'none' });
	const previewArticleImage = (url) => {
		if (!url) return;
		uni.previewImage({ current: url, urls: [url] });
	};

	onLoad(options => {
		articleId.value = decodeURIComponent(options?.articleId || '');
		loadArticle();
	});

	onPageScroll(event => {
		const windowHeight = uni.getSystemInfoSync().windowHeight || 1;
		const scrollable = Math.max(contentHeight.value - windowHeight, 1);
		readingProgress.value = Math.min(100, Math.max(0, Math.round((event.scrollTop / scrollable) * 100)));
	});
</script>

<style lang="scss" scoped>
	.article-page {
		min-height: 100vh;
		box-sizing: border-box;
		padding: calc(var(--status-bar-height) + 22rpx) 26rpx 74rpx;
		background:
			radial-gradient(circle at 100% 4%, rgba(80, 205, 190, .16), transparent 24%),
			linear-gradient(180deg, #f1fbfa 0%, #f5f7fa 34%, #f6f8fb 100%);
	}
	.reading-progress { position: fixed; z-index: 20; left: 0; top: 0; height: 6rpx; border-radius: 0 999rpx 999rpx 0; background: linear-gradient(90deg, #4fc7b5, #4d95df); transition: width .12s linear; }
	.top-bar { height: 76rpx; display: flex; align-items: center; justify-content: space-between; margin-bottom: 24rpx; }
	.nav-button { width: 68rpx; height: 68rpx; display: flex; align-items: center; justify-content: center; border: 1rpx solid rgba(58, 135, 137, .15); border-radius: 20rpx; background: rgba(255,255,255,.82); box-shadow: 0 8rpx 24rpx rgba(48, 111, 121, .08); }
	.nav-title { font-size: 28rpx; font-weight: 700; color: #27434b; letter-spacing: 2rpx; }
	.state-panel { min-height: 680rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; border-radius: 28rpx; background: rgba(255,255,255,.82); }
	.loading-orbit { width: 84rpx; height: 84rpx; padding: 13rpx; box-sizing: border-box; border: 4rpx solid #d5efeb; border-top-color: #4ab9ab; border-radius: 50%; animation: loading-spin 1.2s linear infinite; }
	.loading-core { width: 100%; height: 100%; border-radius: 50%; background: linear-gradient(135deg, #8ee0d3, #87b9eb); }
	.error-icon { width: 88rpx; height: 88rpx; display: flex; align-items: center; justify-content: center; border-radius: 28rpx; background: #e4f5f2; }
	.state-title { margin-top: 28rpx; font-size: 30rpx; font-weight: 700; color: #223940; }
	.state-desc { max-width: 500rpx; margin-top: 12rpx; text-align: center; font-size: 22rpx; line-height: 1.6; color: #849198; }
	.retry-button { margin-top: 30rpx; padding: 16rpx 32rpx; border-radius: 999rpx; color: #fff; font-size: 22rpx; font-weight: 700; background: linear-gradient(110deg, #3ba99c, #448fd1); }
	.hero-card { position: relative; height: 560rpx; overflow: hidden; border-radius: 36rpx; background: #b9dbd7; box-shadow: 0 22rpx 54rpx rgba(36, 89, 98, .16); }
	.hero-card.is-previewable { cursor: zoom-in; }
	.hero-image, .hero-placeholder { width: 100%; height: 100%; }
	.hero-placeholder { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 26rpx; background: linear-gradient(135deg, #8bd9cd, #73a9dc); color: rgba(255,255,255,.78); font-size: 20rpx; letter-spacing: 5rpx; }
	.placeholder-book { width: 140rpx; height: 82rpx; display: flex; filter: drop-shadow(0 12rpx 16rpx rgba(29,80,91,.18)); }
	.placeholder-book view { flex: 1; border: 3rpx solid rgba(255,255,255,.88); background: rgba(255,255,255,.28); }
	.placeholder-book view:first-child { border-radius: 16rpx 3rpx 3rpx 20rpx; transform: skewY(7deg); }
	.placeholder-book view:last-child { border-radius: 3rpx 16rpx 20rpx 3rpx; transform: skewY(-7deg); }
	.hero-shade { position: absolute; inset: 0; background: linear-gradient(180deg, rgba(10,32,38,.02) 18%, rgba(12,35,43,.82) 100%); }
	.image-preview-hint { position: absolute; z-index: 3; top: 22rpx; right: 22rpx; display: flex; align-items: center; gap: 8rpx; padding: 9rpx 14rpx; border: 1rpx solid rgba(255,255,255,.28); border-radius: 999rpx; background: rgba(14,37,44,.42); color: #fff; font-size: 20rpx; backdrop-filter: blur(8rpx); }
	.hero-content { position: absolute; z-index: 2; left: 34rpx; right: 34rpx; bottom: 36rpx; }
	.article-type { display: inline-flex; padding: 8rpx 18rpx; border: 1rpx solid rgba(255,255,255,.3); border-radius: 999rpx; background: rgba(80,202,187,.78); color: #fff; font-size: 20rpx; font-weight: 700; backdrop-filter: blur(8rpx); }
	.article-title { display: block; margin-top: 20rpx; color: #fff; font-size: 40rpx; line-height: 1.28; font-weight: 700; text-shadow: 0 4rpx 12rpx rgba(0,0,0,.22); }
	.article-meta { display: flex; align-items: center; gap: 12rpx; margin-top: 20rpx; color: rgba(255,255,255,.82); font-size: 22rpx; }
	.meta-dot { width: 6rpx; height: 6rpx; border-radius: 50%; background: rgba(255,255,255,.7); }
	.reading-card { position: relative; margin-top: -4rpx; padding: 42rpx 30rpx 34rpx; border: 1rpx solid rgba(54,132,137,.1); border-radius: 0 0 28rpx 28rpx; background: #fff; box-shadow: 0 20rpx 54rpx rgba(44,72,83,.08); }
	.reading-intro { display: flex; align-items: center; gap: 18rpx; margin-bottom: 28rpx; padding: 22rpx 24rpx; border-radius: 20rpx; background: linear-gradient(110deg, #e7f8f4, #edf5ff); color: #56727a; font-size: 22rpx; line-height: 1.55; }
	.intro-mark { flex-shrink: 0; padding: 7rpx 10rpx; border-radius: 8rpx; color: #fff; font-size: 16rpx; font-weight: 700; letter-spacing: 2rpx; background: #50ad9f; }
	.article-markdown :deep(.up-markdown) { padding: 0; color: #263b42; font-size: 30rpx; line-height: 1.9; }
	.article-markdown :deep(h1) { margin: 36rpx 0 20rpx; font-size: 40rpx; line-height: 1.35; color: #18383e; }
	.article-markdown :deep(h2) { position: relative; margin: 44rpx 0 20rpx; padding-left: 22rpx; font-size: 36rpx; line-height: 1.4; color: #18383e; }
	.article-markdown :deep(h2::before) { content: ''; position: absolute; left: 0; top: 8rpx; bottom: 8rpx; width: 7rpx; border-radius: 999rpx; background: linear-gradient(#4bc0ae, #5599df); }
	.article-markdown :deep(h3) { margin: 32rpx 0 16rpx; font-size: 32rpx; color: #28616a; }
	.article-markdown :deep(p) { margin: 22rpx 0; text-align: justify; }
	.article-markdown :deep(blockquote) { margin: 28rpx 0; padding: 22rpx 24rpx; border-left: 7rpx solid #58b8ad; border-radius: 0 20rpx 20rpx 0; background: #f0f9f7; color: #4c676d; }
	.article-markdown :deep(img) { max-width: 100%; height: auto; margin: 24rpx auto; border-radius: 20rpx; cursor: zoom-in; }
	.article-end { display: flex; align-items: center; gap: 18rpx; margin-top: 48rpx; color: #93a3a7; font-size: 20rpx; letter-spacing: 3rpx; }
	.end-line { flex: 1; height: 1rpx; background: #deeaeb; }
	.bottom-actions { display: flex; gap: 18rpx; margin-top: 28rpx; }
	.secondary-action, .primary-action { flex: 1; height: 88rpx; display: flex; align-items: center; justify-content: center; gap: 10rpx; border-radius: 24rpx; font-size: 24rpx; font-weight: 700; }
	.secondary-action { border: 1rpx solid #cfe3e3; background: #fff; color: #376d73; }
	.primary-action { color: #fff; background: linear-gradient(110deg, #3ba99c, #448fd1); box-shadow: 0 12rpx 28rpx rgba(53,137,153,.2); }
	@keyframes loading-spin { to { transform: rotate(360deg); } }

/* 电脑与平板：阅读列居中 */
.top-bar { @include a3-desktop-block($a3-reading-max); }
.hero-card, .reading-card, .bottom-actions, .state-panel { @include a3-desktop($a3-reading-max); }
</style>
