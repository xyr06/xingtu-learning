<template>
	<view class="page-container a3-state-page">
		<AppDialogHost />
		<TimeBackground />

		<view class="top-bar">
			<view class="back" hover-class="icon-pressed" @click="goBack">
				<up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon>
			</view>
			<view class="header-copy">
				<text class="title">我的收藏</text>
				<text class="subtitle">{{ headerSubtitle }}</text>
			</view>
			<view class="count-badge">{{ sets.length }}</view>
		</view>

		<view class="content a3-state-content">
			<view v-if="!loading || sets.length" class="search-card">
				<view class="search-box">
					<up-icon name="search" size="18" color="#8a93a3"></up-icon>
					<input
						v-model="keyword"
						class="search-input"
						placeholder="搜索资源、课程或知识点"
						placeholder-class="search-placeholder"
						confirm-type="search"
					/>
					<view v-if="keyword" class="clear-search" hover-class="icon-pressed" @click.stop="keyword = ''">
						<up-icon name="close-circle-fill" size="17" color="#a1a9b6"></up-icon>
					</view>
				</view>
				<view class="search-meta">
					<text>{{ keyword ? `找到 ${filteredSets.length} 份资源` : `共收藏 ${sets.length} 份资源` }}</text>
					<text v-if="keyword" class="reset-link" @click="keyword = ''">清除搜索</text>
				</view>
			</view>

			<view v-if="loading && sets.length === 0" class="state-shell loading-state">
				<AppLoadingState title="正在加载收藏" description="正在整理你收藏的资源" />
			</view>

			<view v-else-if="loadFailed && sets.length === 0" class="state-shell">
				<view class="state-icon error-icon">
					<up-icon name="warning" size="30" color="#b5473d"></up-icon>
				</view>
				<text class="empty-title">收藏暂时没有加载出来</text>
				<text class="empty-desc">网络可能开了个小差，重试后会继续同步你的收藏。</text>
				<view class="state-button" hover-class="button-pressed" @click="loadSets(true)">
					<up-icon name="reload" size="16" color="#ffffff"></up-icon>
					<text>重新加载</text>
				</view>
			</view>

			<view v-else-if="sets.length === 0" class="state-shell">
				<view class="state-icon favorite-icon">
					<up-icon name="star-fill" size="31" color="#4e8fd3"></up-icon>
				</view>
				<text class="empty-title">还没有收藏资源</text>
				<text class="empty-desc">收藏题集或视频后，就会出现在这里。</text>
				<view class="state-button" hover-class="button-pressed" @click="goLibrary">
					<text>去题库看看</text>
					<up-icon name="arrow-right" size="16" color="#ffffff"></up-icon>
				</view>
			</view>

			<view v-else-if="filteredSets.length === 0" class="state-shell search-empty">
				<view class="state-icon search-icon">
					<up-icon name="search" size="30" color="#4f7df3"></up-icon>
				</view>
				<text class="empty-title">没有找到相关资源</text>
				<text class="empty-desc">换一个资源名称、课程或知识点试试。</text>
				<view class="secondary-state-button" hover-class="soft-pressed" @click="keyword = ''">清除搜索</view>
			</view>

			<view v-else class="set-list">
				<view
					v-for="item in filteredSets"
					:key="item.setId"
					class="set-card"
					hover-class="card-pressed"
					@click="goDetail(item)"
				>
					<view class="card-main">
						<view class="set-icon" :class="'type-' + normalizeSetType(item.setType)">
							<image class="set-icon-image" :src="setTypeImage(item.setType)" mode="aspectFit"></image>
						</view>
						<view class="set-info">
							<view class="title-row">
								<text class="set-name">{{ item.title || '未命名资源' }}</text>
								<text class="format-pill" :class="formatPillClass(item)">{{ fileTypeLabel(item) }}</text>
							</view>
							<text class="set-meta">{{ item.courseName || '未分类' }} · {{ item.sourceName || '学习资源' }}</text>
							<view class="tag-row">
								<text class="tag type-tag">{{ typeLabel(item.setType) }}</text>
								<text v-if="item.setType !== 'video'" class="tag">{{ item.questionCount || 0 }} 题</text>
							</view>
						</view>
					</view>

					<text v-if="item.summary" class="summary">{{ item.summary }}</text>
					<view v-if="visiblePoints(item).length" class="knowledge-row">
						<text v-for="point in visiblePoints(item)" :key="point" class="knowledge-tag">{{ point }}</text>
						<text v-if="hiddenPointCount(item)" class="knowledge-tag more-tag">+{{ hiddenPointCount(item) }}</text>
					</view>

					<view class="action-row" @click.stop>
						<view
							class="favorite-button"
							:class="{ busy: item.collecting }"
							hover-class="soft-pressed"
							@click="cancelCollect(item)"
						>
							<up-icon name="star-fill" size="15" color="#a36a00"></up-icon>
							<text>{{ item.collecting ? '处理中' : '取消收藏' }}</text>
						</view>
						<view class="preview-button" hover-class="dark-pressed" @click="goDetail(item)">
							<text>查看资源</text>
							<up-icon name="arrow-right" size="14" color="#ffffff"></up-icon>
						</view>
					</view>
				</view>
			</view>
		</view>
	</view>
</template>

<script setup>
import { showAppModal } from '@/utils/appModal.js';
import { computed, ref } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import { collectQuestionSetApi, getQuestionSetsApi, getLearningResourcesApi } from '@/api/library.js';
import { favoriteSetsCacheKey, getCachedData, removeCachedData, setCachedData, uniqueBy } from '@/utils/requestCache.js';
import AppLoadingState from '@/components/AppLoadingState.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const sets = ref([]);
const keyword = ref('');
const loading = ref(false);
const loadFailed = ref(false);
const initialLoaded = ref(false);

const filteredSets = computed(() => {
	const query = keyword.value.trim().toLowerCase();
	if (!query) return sets.value;
	return sets.value.filter((item) => {
		const searchable = [
			item?.title,
			item?.courseName,
			item?.sourceName,
			item?.summary,
			...(Array.isArray(item?.knowledgePoints) ? item.knowledgePoints : [])
		].filter(Boolean).join(' ').toLowerCase();
		return searchable.includes(query);
	});
});

const headerSubtitle = computed(() => {
	if (loading.value && sets.value.length === 0) return '正在同步你的资源';
	if (sets.value.length === 0) return '把喜欢的资源留在这里';
	return `${sets.value.length} 份资源，随时回来学习`;
});

onLoad(() => loadSets(true));
onShow(() => {
	if (initialLoaded.value) loadSets(true);
});

async function loadSets(force = false) {
	if (loading.value) return;
	const cacheKey = favoriteSetsCacheKey();
	if (force) removeCachedData('favoriteSets');
	const cached = !force ? getCachedData(cacheKey) : null;
	if (cached) {
		sets.value = cached;
		initialLoaded.value = true;
		return;
	}
	loading.value = true;
	loadFailed.value = false;
	try {
		const [favoriteRequest, publicRequest, videoRequest] = await Promise.allSettled([
			getQuestionSetsApi(
				{ courseName: '', scope: 'favorite', setType: 'all' },
				{ cache: false }
			),
			getQuestionSetsApi(
				{ courseName: '', scope: 'public', setType: 'all' },
				{ cache: false }
			),
			getLearningResourcesApi({}, { cache: false })
		]);
		if (favoriteRequest.status === 'rejected' && publicRequest.status === 'rejected' && videoRequest.status === 'rejected') {
			throw favoriteRequest.reason || publicRequest.reason;
		}
		const favoriteSets = favoriteRequest.status === 'fulfilled'
			? (favoriteRequest.value.data || [])
			: [];
		const collectedPublicSets = publicRequest.status === 'fulfilled'
			? (publicRequest.value.data || []).filter(item => item.collected)
			: [];
		const collectedVideos = videoRequest.status === 'fulfilled'
			? (videoRequest.value.data || []).filter(item => item.collected).map(item => ({ ...item, setId: item.resourceId, setType: 'video', fileType: 'mp4', sourceName: '学习视频' })) : [];
		const mergedSets = uniqueBy([...favoriteSets, ...collectedPublicSets, ...collectedVideos], 'setId')
			.filter(item => item.setType !== 'generated');
		sets.value = setCachedData(cacheKey, mergedSets);
		initialLoaded.value = true;
	} catch (error) {
		loadFailed.value = true;
	} finally {
		loading.value = false;
	}
}

const visiblePoints = (item) => (Array.isArray(item?.knowledgePoints) ? item.knowledgePoints : []).slice(0, 3);
const hiddenPointCount = (item) => Math.max(0, (Array.isArray(item?.knowledgePoints) ? item.knowledgePoints.length : 0) - 3);
const normalizeFileType = (item = {}) => {
	const rawType = String(item.fileType || item.materialType || item.extension || item.format || 'pdf').toLowerCase().replace(/^\./, '');
	if (rawType.includes('pdf')) return 'pdf';
	if (rawType === 'doc') return 'doc';
	if (['docx', 'word'].some(type => rawType.includes(type))) return 'docx';
	if (['md', 'markdown'].some(type => rawType.includes(type))) return 'md';
	return rawType || 'file';
};
const fileTypeLabel = (item) => normalizeFileType(item).toUpperCase();
const formatPillClass = (item) => `format-${normalizeFileType(item)}`;
const typeLabel = (type) => ({
	postgraduate: '考研真题',
	final: '名校期末',
	special: '专项练习',
	comprehensive: '综合练习',
	chapter: '名校期末',
	paper: '综合练习',
	document: '资料',
	video: '学习视频'
}[type] || '题集');
const normalizeSetType = (type) => ({
	postgraduate: 'postgraduate',
	'考研真题': 'postgraduate',
	final: 'final',
	'名校期末': 'final',
	special: 'special',
	'专项练习': 'special',
	comprehensive: 'comprehensive',
	'综合练习': 'comprehensive',
	chapter: 'final',
	paper: 'comprehensive',
	video: 'video'
}[type] || 'comprehensive');
const setTypeImage = (type) => ({
	postgraduate: '/static/set-types/postgraduate.svg',
	final: '/static/set-types/final.svg',
	special: '/static/set-types/special.svg',
	comprehensive: '/static/set-types/comprehensive.svg',
	video: '/static/set-types/video.svg'
}[normalizeSetType(type)]);

const goDetail = (item) => uni.navigateTo({ url: item.setType === 'video' ? `/pages/library/video-detail?resourceId=${item.setId}` : `/pages/library/question-set-detail?setId=${item.setId}` });

const cancelCollect = (item) => {
	if (item.collecting) return;
	showAppModal({
		title: '取消收藏？',
		content: `“${item.title || '未命名题集'}”将从收藏列表移除。`,
		cancelText: '保留',
		confirmText: '取消收藏',
		confirmColor: '#c66852',
		success: async ({ confirm }) => {
			if (!confirm) return;
			item.collecting = true;
			try {
				const result = await collectQuestionSetApi(item.setId, 'favorite');
				item.collected = !!result.data?.collected;
				removeCachedData('publicSets');
				if (!item.collected) {
					sets.value = sets.value.filter(set => set.setId !== item.setId);
					setCachedData(favoriteSetsCacheKey(), sets.value);
				}
				uni.showToast({ title: item.collected ? '仍保留在收藏' : '已移出收藏', icon: 'success' });
			} finally {
				item.collecting = false;
			}
		}
	});
};

const goLibrary = () => {
	uni.setStorageSync('libraryPreferredScope', 'public');
	uni.switchTab({ url: '/pages/library/library' });
};
const goBack = () => uni.navigateBack({ fail: goLibrary });
</script>

<style lang="scss" scoped>
.page-container {
	position: relative;
	isolation: isolate;
	min-height: 100vh;
	background: transparent;
	display: flex;
	flex-direction: column;
}

.top-bar {
	position: sticky;
	top: 0;
	z-index: 20 !important;
	display: flex;
	align-items: center;
	gap: 18rpx;
	padding: calc(22rpx + var(--status-bar-height)) 28rpx 18rpx;
	background: linear-gradient(180deg, rgba(247, 249, 252, .88), rgba(247, 249, 252, .62));
	border-bottom: 1rpx solid rgba(58, 73, 92, .06);
	backdrop-filter: blur(18rpx);
	-webkit-backdrop-filter: blur(18rpx);
}

.back {
	width: 76rpx;
	height: 76rpx;
	border: 1rpx solid rgba(37, 48, 68, .08);
	border-radius: 24rpx;
	background: rgba(255, 255, 255, .72);
	box-shadow: 0 8rpx 22rpx rgba(41, 54, 78, .05);
	display: flex;
	align-items: center;
	justify-content: center;
	flex-shrink: 0;
}

.header-copy { flex: 1; min-width: 0; }
.title { display: block; color: #1a1a1a; font-size: 36rpx; font-weight: 700; line-height: 1.2; }
.subtitle { display: block; margin-top: 7rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.35; }
.count-badge {
	min-width: 58rpx;
	height: 58rpx;
	padding: 0 14rpx;
	box-sizing: border-box;
	border-radius: 20rpx;
	background: linear-gradient(135deg, #e6f8f4, #eaf1ff);
	color: #39778e;
	font-size: 26rpx;
	font-weight: 700;
	display: flex;
	align-items: center;
	justify-content: center;
}

.content { flex: 1; padding: 20rpx 28rpx calc(24rpx + env(safe-area-inset-bottom)); display: flex; flex-direction: column; }

.search-card {
	margin-bottom: 22rpx;
	padding: 16rpx;
	border: 1rpx solid rgba(48, 64, 89, .07);
	border-radius: 24rpx;
	background: rgba(255, 255, 255, .82);
	box-shadow: 0 14rpx 40rpx rgba(43, 58, 85, .055);
	backdrop-filter: blur(14rpx);
}

.search-box {
	height: 76rpx;
	padding: 0 22rpx;
	border-radius: 20rpx;
	background: rgba(244, 247, 250, .92);
	display: flex;
	align-items: center;
	gap: 14rpx;
}

.search-input { flex: 1; height: 72rpx; color: #1a1a1a; font-size: 26rpx; }
.search-placeholder { color: #8a93a3; }
.clear-search { width: 50rpx; height: 50rpx; display: flex; align-items: center; justify-content: center; }
.search-meta { padding: 14rpx 8rpx 0; color: #8a93a3; font-size: 22rpx; display: flex; justify-content: space-between; align-items: center; }
.reset-link { color: #477a9b; font-weight: 700; }

.state-shell {
	flex: 1;
	min-height: calc(100vh - 330rpx - var(--status-bar-height));
	padding: 58rpx 38rpx;
	box-sizing: border-box;
	border: 1rpx solid rgba(48, 64, 89, .06);
	border-radius: 28rpx;
	background: rgba(255, 255, 255, .8);
	box-shadow: 0 16rpx 48rpx rgba(36, 45, 66, .055);
	backdrop-filter: blur(14rpx);
	display: flex;
	flex-direction: column;
	align-items: center;
	justify-content: center;
	text-align: center;
}

.content > .state-shell { min-height: 0; }

.loading-state { padding-top: 100rpx; }
.search-empty { min-height: 430rpx; }
.state-icon {
	width: 112rpx;
	height: 112rpx;
	margin-bottom: 28rpx;
	border-radius: 36rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	box-shadow: 0 16rpx 30rpx rgba(74, 125, 154, .12);
}
.favorite-icon { background: linear-gradient(145deg, #e5faf5, #e9f1ff); transform: rotate(-4deg); }
.search-icon { background: linear-gradient(145deg, #edf2ff, #eafaf6); }
.error-icon { background: linear-gradient(145deg, #fff1ef, #fff8f2); box-shadow: 0 16rpx 30rpx rgba(181, 71, 61, .09); }
.empty-title { color: #1a1a1a; font-size: 32rpx; font-weight: 700; line-height: 1.35; }
.empty-desc { max-width: 500rpx; margin-top: 14rpx; color: #8a93a3; font-size: 26rpx; line-height: 1.65; }
.state-button, .secondary-state-button {
	min-width: 250rpx;
	height: 80rpx;
	margin-top: 30rpx;
	padding: 0 28rpx;
	box-sizing: border-box;
	border-radius: 20rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	gap: 10rpx;
	font-size: 26rpx;
	font-weight: 700;
}
.state-button { background: #1a1a1a; color: #fff; box-shadow: 0 14rpx 28rpx rgba(32, 36, 44, .18); }
.secondary-state-button { background: #eef3f7; color: #45566a; }

.set-list { display: flex; flex-direction: column; gap: 22rpx; }
.set-card {
	padding: 28rpx;
	border: 1rpx solid rgba(37, 48, 68, .06);
	border-radius: 28rpx;
	background: rgba(255, 255, 255, .9);
	box-shadow: 0 16rpx 44rpx rgba(36, 45, 66, .06);
	backdrop-filter: blur(12rpx);
	transition: transform .18s ease, box-shadow .18s ease, background-color .18s ease;
}
.card-main { display: flex; align-items: flex-start; }
.set-icon {
	position: relative;
	width: 88rpx;
	height: 88rpx;
	margin-right: 22rpx;
	border: 1rpx solid rgba(70, 156, 156, .1);
	border-radius: 24rpx;
	background: linear-gradient(145deg, #e4f8f3, #edf3ff);
	display: flex;
	align-items: center;
	justify-content: center;
	flex-shrink: 0;
	overflow: hidden;
}
.set-icon.type-postgraduate { background: #fff0ed; }
.set-icon.type-final { background: #fff5df; }
.set-icon.type-special { background: #e8f7f2; }
.set-icon.type-comprehensive { background: #eeeefe; }
.set-icon-image { width: 66rpx; height: 66rpx; }
.set-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: flex-start; gap: 12rpx; }
.set-name { flex: 1; color: #1a1a1a; font-size: 30rpx; font-weight: 700; line-height: 1.38; }
.format-pill { padding: 6rpx 10rpx; border-radius: 12rpx; background: #eef1f5; color: #606b79; font-size: 20rpx; font-weight: 700; line-height: 1; }
.format-pdf { background: #fff0ee; color: #b5473d; }
.format-doc, .format-docx { background: #edf3ff; color: #3568d4; }
.format-md { background: #edf0f3; color: #333b46; }
.set-meta { display: block; margin-top: 9rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.4; }
.tag-row, .knowledge-row { display: flex; flex-wrap: wrap; gap: 9rpx; }
.tag-row { margin-top: 14rpx; }
.tag, .knowledge-tag { padding: 7rpx 14rpx; border-radius: 999rpx; background: #f2f4f7; color: #667085; font-size: 22rpx; line-height: 1.2; }
.type-tag { background: #eaf7f4; color: #34796f; }
.summary { display: -webkit-box; margin-top: 18rpx; overflow: hidden; color: #667085; font-size: 24rpx; line-height: 1.58; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.knowledge-row { margin-top: 16rpx; max-height: 78rpx; overflow: hidden; }
.knowledge-tag { max-width: 240rpx; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; background: #f6f8fa; }
.more-tag { background: #ebf1f7; color: #50708d; font-weight: 700; }
.action-row {
	margin-top: 22rpx;
	padding-top: 20rpx;
	border-top: 1rpx solid rgba(63, 78, 101, .08);
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 14rpx;
}
.favorite-button, .preview-button {
	height: 62rpx;
	padding: 0 20rpx;
	border-radius: 20rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	gap: 8rpx;
	font-size: 22rpx;
	font-weight: 700;
	transition: transform .16s ease, opacity .16s ease;
}
.favorite-button { background: #fff5d7; color: #966300; }
.favorite-button.busy { opacity: .58; }
.preview-button { min-width: 162rpx; background: #1a1a1a; color: #fff; box-shadow: 0 10rpx 20rpx rgba(32, 36, 44, .14); }

.card-pressed { transform: scale(.985); background: rgba(250, 252, 253, .96); box-shadow: 0 8rpx 22rpx rgba(36, 45, 66, .05); }
.icon-pressed, .soft-pressed { transform: scale(.94); opacity: .72; }
.button-pressed, .dark-pressed { transform: scale(.97); opacity: .86; }
.format-pill { font-size: 20rpx; }

@media (hover: hover) {
	.set-card:hover { transform: translateY(-2rpx); box-shadow: 0 20rpx 50rpx rgba(36, 45, 66, .085); }
	.favorite-button:hover, .secondary-state-button:hover { filter: brightness(.98); }
	.preview-button:hover, .state-button:hover { background: #1a1a1a; }
}

@media (prefers-reduced-motion: reduce) {
	.set-card, .favorite-button, .preview-button { transition: none; }
}

/* 电脑与平板：内容列居中，吸顶栏保持通栏 */
.content { @include a3-desktop(880px); }
.top-bar { @include a3-desktop-inset(880px); }
</style>
