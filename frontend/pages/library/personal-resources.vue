<template>
	<view class="page-container a3-state-page">
		<AppDialogHost />
		<TimeBackground />

		<view class="top-bar">
			<view class="back" hover-class="icon-pressed" @click="goBack">
				<up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon>
			</view>
			<view class="header-copy">
				<text class="title">个性化资源</text>
				<text class="subtitle">{{ headerSubtitle }}</text>
			</view>
			<view class="add-button" hover-class="icon-pressed" @click="goCreate">
				<up-icon name="plus" size="19" color="#ffffff"></up-icon>
			</view>
		</view>

		<view class="content a3-state-content">
			<button @click="goImport">导入个人题集 / 体验示例</button>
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
				<view class="resource-summary">
					<view>
						<text class="summary-number">{{ keyword ? filteredSets.length : sets.length }}</text>
						<text class="summary-label">{{ keyword ? ' 个匹配结果' : ' 份专属题集' }}</text>
					</view>
					<text class="summary-total">共 {{ totalQuestionCount }} 题</text>
				</view>
			</view>

			<view v-if="loading && sets.length === 0" class="state-shell loading-state">
				<AppLoadingState title="正在加载个人题库" description="正在同步你的专属题集资源" />
			</view>

			<view v-else-if="loadFailed && sets.length === 0" class="state-shell">
				<view class="state-icon error-icon">
					<up-icon name="warning" size="30" color="#b5473d"></up-icon>
				</view>
				<text class="empty-title">资源暂时没有加载出来</text>
				<text class="empty-desc">网络可能开了个小差，重新加载即可继续同步。</text>
				<view class="state-button" hover-class="button-pressed" @click="loadSets(true)">
					<up-icon name="reload" size="16" color="#ffffff"></up-icon>
					<text>重新加载</text>
				</view>
			</view>

			<view v-else-if="sets.length === 0" class="state-shell">
				<view class="state-icon resource-icon">
					<view class="resource-spark spark-one"></view>
					<view class="resource-spark spark-two"></view>
					<up-icon name="edit-pen" size="31" color="#397a91"></up-icon>
				</view>
				<text class="empty-title">创建第一份专属题集</text>
				<text class="empty-desc">导入自己的题集或示例即可练习，也可以配置 AI 后生成。</text>
				<view class="state-button" hover-class="button-pressed" @click="goCreate">
					<up-icon name="plus" size="16" color="#ffffff"></up-icon>
					<text>生成新资源</text>
				</view>
			</view>

			<view v-else-if="filteredSets.length === 0" class="state-shell search-empty">
				<view class="state-icon search-icon">
					<up-icon name="search" size="30" color="#4f7df3"></up-icon>
				</view>
				<text class="empty-title">没有找到相关资源</text>
				<text class="empty-desc">换一个题集名称、课程或知识点试试。</text>
				<view class="secondary-state-button" hover-class="soft-pressed" @click="keyword = ''">清除搜索</view>
			</view>

			<view v-else class="set-list">
				<view
					v-for="item in filteredSets"
					:key="item.setId"
					class="swipe-row"
					@touchstart="startSwipe($event, item.setId)"
					@touchmove="moveSwipe($event)"
					@touchend="endSwipe(item.setId)"
					@touchcancel="cancelSwipe"
				>
					<view
						class="delete-action"
						:class="{
							disabled: deletingId === item.setId,
							revealed: swipedId === item.setId || (swipingId === item.setId && swipeAxis === 'horizontal')
						}"
						hover-class="delete-pressed"
						@click.stop="confirmDeleteSet(item)"
					>
						<up-icon name="trash" size="19" color="#ffffff"></up-icon>
						<text>{{ deletingId === item.setId ? '删除中' : '删除' }}</text>
					</view>

					<view
						class="set-card"
						:class="{ swiped: swipedId === item.setId }"
						:style="swipeCardStyle(item.setId)"
						hover-class="card-pressed"
						@click="goDetail(item)"
					>
						<view class="card-main">
							<view class="set-icon">
								<view class="set-icon-orbit"></view>
								<up-icon name="edit-pen" size="27" color="#397a91"></up-icon>
							</view>
							<view class="set-info">
								<view class="title-row">
									<text class="set-name">{{ item.title || '未命名个性化题集' }}</text>
									<text class="ai-pill">私人题集</text>
								</view>
								<text class="set-meta">{{ item.courseName || '计算机网络' }} · {{ formatUpdatedTime(item.updateTime || item.updatedAt || item.createTime) }}</text>
								<view class="metric-row">
									<view class="metric-chip">
										<up-icon name="file-text" size="13" color="#4e6f88"></up-icon>
										<text>{{ item.questionCount || 0 }} 题</text>
									</view>
									<view class="metric-chip knowledge-count">
										<view class="metric-dot"></view>
										<text>{{ knowledgeCount(item) }} 个知识点</text>
									</view>
								</view>
							</view>
						</view>

						<text v-if="item.summary" class="summary">{{ item.summary }}</text>
						<view v-if="visiblePoints(item).length" class="knowledge-row">
							<text v-for="point in visiblePoints(item)" :key="point" class="knowledge-tag">{{ point }}</text>
							<text v-if="hiddenPointCount(item)" class="knowledge-tag more-tag">+{{ hiddenPointCount(item) }}</text>
						</view>

						<view class="action-row" @click.stop>
							<view class="resource-status">
								<view class="status-dot"></view>
								<text>已导入</text>
							</view>
							<view class="card-actions">
								<view class="detail-button" hover-class="soft-pressed" @click="goDetail(item)">查看</view>
								<view
									class="practice-button"
									:class="{ busy: creatingId === item.setId }"
									hover-class="dark-pressed"
									@click="startPractice(item)"
								>
									<text>{{ creatingId === item.setId ? '创建中' : '开始练习' }}</text>
									<up-icon name="arrow-right" size="14" color="#ffffff"></up-icon>
								</view>
							</view>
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
import { onLoad, onShow, onUnload } from '@dcloudio/uni-app';
import { createPracticeApi, deletePersonalSetApi, getQuestionSetsApi } from '@/api/library.js';
import { getCachedData, removeCachedData, setCachedData, userScopedCacheKey } from '@/utils/requestCache.js';
import AppLoadingState from '@/components/AppLoadingState.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const sets = ref([]);
const goImport = () => uni.navigateTo({ url: '/pages/library/import-set' });
const keyword = ref('');
const loading = ref(false);
const loadFailed = ref(false);
const initialLoaded = ref(false);
const deletingId = ref('');
const creatingId = ref('');
const swipedId = ref('');
const swipingId = ref('');
const touchStartX = ref(0);
const touchStartY = ref(0);
const touchDeltaX = ref(0);
const swipeAxis = ref('');
const swipeJustEnded = ref(false);
const swipeRpxRatio = 750 / (Number(uni.getSystemInfoSync?.().windowWidth) || 375);
let swipeResetTimer = null;

const filteredSets = computed(() => {
	const query = keyword.value.trim().toLowerCase();
	if (!query) return sets.value;
	return sets.value.filter((item) => {
		const searchable = [
			item?.title,
			item?.courseName,
			item?.summary,
			...(Array.isArray(item?.knowledgePoints) ? item.knowledgePoints : [])
		].filter(Boolean).join(' ').toLowerCase();
		return searchable.includes(query);
	});
});

const totalQuestionCount = computed(() => sets.value.reduce((total, item) => total + Number(item?.questionCount || 0), 0));
const headerSubtitle = computed(() => {
	if (loading.value && sets.value.length === 0) return '正在同步你的专属题集';
	if (sets.value.length === 0) return '导入自己的题集，即可开始练习';
	return `${sets.value.length} 份资源，共 ${totalQuestionCount.value} 题`;
});

onLoad(loadSets);
onShow(() => {
	if (initialLoaded.value) loadSets(true);
});
onUnload(() => {
	if (swipeResetTimer) clearTimeout(swipeResetTimer);
});

async function loadSets(force = false) {
	if (loading.value) return;
	const cacheKey = userScopedCacheKey('personalSets');
	const cached = !force ? getCachedData(cacheKey) : null;
	if (cached) {
		sets.value = cached;
		initialLoaded.value = true;
		return;
	}
	loading.value = true;
	loadFailed.value = false;
	try {
		const result = await getQuestionSetsApi({ scope: 'mine', setType: 'all' });
		sets.value = setCachedData(cacheKey, (result.data || []).filter(item => item.setType === 'generated'));
		initialLoaded.value = true;
	} catch (error) {
		loadFailed.value = true;
	} finally {
		loading.value = false;
	}
}

const visiblePoints = (item) => (Array.isArray(item?.knowledgePoints) ? item.knowledgePoints : []).slice(0, 3);
const knowledgeCount = (item) => Array.isArray(item?.knowledgePoints) ? item.knowledgePoints.length : 0;
const hiddenPointCount = (item) => Math.max(0, knowledgeCount(item) - 3);
const formatUpdatedTime = (value) => {
	if (!value) return '专属资源';
	const date = new Date(Number(value) || value);
	if (Number.isNaN(date.getTime())) return String(value).replace('T', ' ').slice(0, 10);
	return `${date.getMonth() + 1}月${date.getDate()}日更新`;
};

const goDetail = (item) => {
	if (swipeJustEnded.value) return;
	if (swipedId.value === item.setId) {
		swipedId.value = '';
		return;
	}
	uni.navigateTo({ url: `/pages/library/question-set-detail?setId=${item.setId}` });
};

const startPractice = async (item) => {
	if (creatingId.value) return;
	creatingId.value = item.setId;
	uni.showLoading({ title: '正在创建测验...', mask: true });
	try {
		const result = await createPracticeApi({
			setId: item.setId,
			title: item.title || '个性化题集练习'
		});
		removeCachedData('practiceListData');
		uni.navigateTo({ url: `/pages/library/practice?sessionId=${result.data.sessionId}` });
	} finally {
		creatingId.value = '';
		uni.hideLoading();
	}
};

const startSwipe = (event, id) => {
	touchStartX.value = event.touches?.[0]?.clientX || 0;
	touchStartY.value = event.touches?.[0]?.clientY || 0;
	touchDeltaX.value = 0;
	swipeAxis.value = '';
	swipingId.value = id;
	if (swipedId.value && swipedId.value !== id) swipedId.value = '';
};

const moveSwipe = (event) => {
	const point = event.touches?.[0];
	if (!point || !swipingId.value) return;
	const deltaX = point.clientX - touchStartX.value;
	const deltaY = point.clientY - touchStartY.value;
	if (!swipeAxis.value && Math.max(Math.abs(deltaX), Math.abs(deltaY)) > 7) {
		swipeAxis.value = Math.abs(deltaX) > Math.abs(deltaY) * 1.15 ? 'horizontal' : 'vertical';
	}
	if (swipeAxis.value !== 'horizontal') return;
	event.preventDefault?.();
	touchDeltaX.value = deltaX * swipeRpxRatio;
};

const swipeCardStyle = (id) => {
	if (swipingId.value !== id || swipeAxis.value !== 'horizontal') return {};
	const base = swipedId.value === id ? -150 : 0;
	const offset = Math.max(-150, Math.min(0, base + touchDeltaX.value));
	return { transform: `translateX(${offset}rpx)`, transition: 'none' };
};

const endSwipe = (id) => {
	const delta = touchDeltaX.value;
	const opened = swipedId.value === id;
	if (swipeAxis.value === 'horizontal' && opened && delta > 45) {
		swipedId.value = '';
	} else if (swipeAxis.value === 'horizontal' && !opened && delta < -60) {
		swipedId.value = id;
	}
	if (swipeAxis.value === 'horizontal' && Math.abs(delta) > 16) {
		swipeJustEnded.value = true;
		if (swipeResetTimer) clearTimeout(swipeResetTimer);
		swipeResetTimer = setTimeout(() => { swipeJustEnded.value = false; }, 180);
	}
	touchDeltaX.value = 0;
	swipingId.value = '';
	swipeAxis.value = '';
};

const cancelSwipe = () => {
	touchDeltaX.value = 0;
	swipingId.value = '';
	swipeAxis.value = '';
};

const confirmDeleteSet = (item) => {
	if (deletingId.value) return;
	showAppModal({
		title: '删除资源',
		content: `确定删除“${item.title || '未命名个性化题集'}”？删除后无法恢复。`,
		confirmColor: '#d92d20',
		success: async ({ confirm }) => {
			if (!confirm) return;
			deletingId.value = item.setId;
			try {
				await deletePersonalSetApi(item.setId);
				sets.value = sets.value.filter(row => row.setId !== item.setId);
				setCachedData(userScopedCacheKey('personalSets'), sets.value);
				removeCachedData('practiceListData');
				swipedId.value = '';
				uni.showToast({ title: '资源已删除', icon: 'success' });
			} finally {
				deletingId.value = '';
			}
		}
	});
};

const goCreate = () => {
	uni.setStorageSync('libraryPreferredScope', 'mine');
	uni.setStorageSync('libraryOpenGeneration', 'manual');
	uni.switchTab({ url: '/pages/library/library' });
};

const goBack = () => uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/library/library' }) });
</script>

<style lang="scss" scoped>
.page-container { position: relative; isolation: isolate; min-height: 100vh; background: transparent; display: flex; flex-direction: column; }
.top-bar { position: sticky; top: 0; z-index: 20 !important; display: flex; align-items: center; gap: 18rpx; padding: calc(22rpx + var(--status-bar-height)) 28rpx 18rpx; background: linear-gradient(180deg, rgba(247,249,252,.88), rgba(247,249,252,.62)); border-bottom: 1rpx solid rgba(58,73,92,.06); backdrop-filter: blur(18rpx); -webkit-backdrop-filter: blur(18rpx); }
.back { width: 76rpx; height: 76rpx; border: 1rpx solid rgba(37,48,68,.08); border-radius: 24rpx; background: rgba(255,255,255,.72); box-shadow: 0 8rpx 22rpx rgba(41,54,78,.05); display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.header-copy { flex: 1; min-width: 0; }
.title { display: block; color: #1a1a1a; font-size: 36rpx; font-weight: 700; line-height: 1.2; }
.subtitle { display: block; margin-top: 7rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.35; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.add-button { width: 64rpx; height: 64rpx; border-radius: 20rpx; background: linear-gradient(135deg, #55bfb1, #4f86df); box-shadow: 0 12rpx 25rpx rgba(65,134,171,.22); display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.content { flex: 1; padding: 20rpx 28rpx calc(24rpx + env(safe-area-inset-bottom)); display: flex; flex-direction: column; }

.search-card { margin-bottom: 22rpx; padding: 16rpx; border: 1rpx solid rgba(48,64,89,.07); border-radius: 24rpx; background: rgba(255,255,255,.82); box-shadow: 0 14rpx 40rpx rgba(43,58,85,.055); backdrop-filter: blur(14rpx); }
.search-box { height: 76rpx; padding: 0 22rpx; border-radius: 20rpx; background: rgba(244,247,250,.92); display: flex; align-items: center; gap: 14rpx; }
.search-input { flex: 1; height: 72rpx; color: #1a1a1a; font-size: 26rpx; }
.search-placeholder { color: #8a93a3; }
.clear-search { width: 50rpx; height: 50rpx; display: flex; align-items: center; justify-content: center; }
.resource-summary { padding: 14rpx 8rpx 0; color: #8a93a3; display: flex; align-items: center; justify-content: space-between; }
.summary-number { color: #315c70; font-size: 26rpx; font-weight: 700; }
.summary-label, .summary-total { font-size: 22rpx; }

.state-shell { flex: 1; min-height: 0; padding: 58rpx 38rpx; box-sizing: border-box; border: 1rpx solid rgba(48,64,89,.06); border-radius: 28rpx; background: rgba(255,255,255,.8); box-shadow: 0 16rpx 48rpx rgba(36,45,66,.055); backdrop-filter: blur(14rpx); display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; }
.loading-state { padding-top: 100rpx; }
.search-empty { min-height: 430rpx; }
.state-icon { position: relative; width: 116rpx; height: 116rpx; margin-bottom: 28rpx; overflow: hidden; border-radius: 36rpx; display: flex; align-items: center; justify-content: center; box-shadow: 0 16rpx 30rpx rgba(74,125,154,.12); }
.resource-icon { background: linear-gradient(145deg, #e5faf5, #e9f1ff); transform: rotate(-3deg); }
.search-icon { background: linear-gradient(145deg, #edf2ff, #eafaf6); }
.error-icon { background: linear-gradient(145deg, #fff1ef, #fff8f2); box-shadow: 0 16rpx 30rpx rgba(181,71,61,.09); }
.resource-spark { position: absolute; width: 9rpx; height: 9rpx; border-radius: 50%; background: #55c8ba; box-shadow: 0 0 0 6rpx rgba(85,200,186,.12); }
.spark-one { left: 22rpx; top: 25rpx; }
.spark-two { right: 20rpx; bottom: 22rpx; background: #6e9de8; box-shadow: 0 0 0 6rpx rgba(110,157,232,.12); }
.empty-title { color: #1a1a1a; font-size: 32rpx; font-weight: 700; line-height: 1.35; }
.empty-desc { max-width: 510rpx; margin-top: 14rpx; color: #8a93a3; font-size: 26rpx; line-height: 1.65; }
.state-button, .secondary-state-button { min-width: 250rpx; height: 80rpx; margin-top: 30rpx; padding: 0 28rpx; box-sizing: border-box; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; gap: 10rpx; font-size: 26rpx; font-weight: 700; }
.state-button { background: #1a1a1a; color: #fff; box-shadow: 0 14rpx 28rpx rgba(32,36,44,.18); }
.secondary-state-button { background: #eef3f7; color: #45566a; }

.set-list { display: flex; flex-direction: column; gap: 22rpx; }
.swipe-row { position: relative; overflow: hidden; border-radius: 28rpx; }
.delete-action { position: absolute; z-index: 0; top: 0; right: 0; bottom: 0; width: 150rpx; border-radius: 0 28rpx 28rpx 0; background: linear-gradient(145deg, #e45b50, #c9362b); color: #fff; font-size: 22rpx; font-weight: 700; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 9rpx; opacity: 0; transition: opacity .12s ease; }
.delete-action.revealed { opacity: 1; }
.delete-action.disabled { opacity: .62; }
.set-card { position: relative; z-index: 1; padding: 28rpx; border: 1rpx solid rgba(37,48,68,.06); border-radius: 28rpx; background: #fff; box-shadow: 0 16rpx 44rpx rgba(36,45,66,.06); transition: transform .2s ease, box-shadow .18s ease, background-color .18s ease; }
.set-card.swiped { transform: translateX(-150rpx); }
.card-main { display: flex; align-items: flex-start; }
.set-icon { position: relative; width: 88rpx; height: 88rpx; margin-right: 22rpx; overflow: hidden; border: 1rpx solid rgba(70,156,156,.1); border-radius: 24rpx; background: linear-gradient(145deg, #e4f8f3, #edf3ff); display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.set-icon-orbit { position: absolute; width: 62rpx; height: 62rpx; right: -26rpx; top: -26rpx; border: 7rpx solid rgba(80,169,205,.1); border-radius: 50%; }
.set-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: flex-start; gap: 10rpx; }
.set-name { flex: 1; color: #1a1a1a; font-size: 30rpx; font-weight: 700; line-height: 1.38; }
.ai-pill { flex-shrink: 0; padding: 6rpx 10rpx; border-radius: 999rpx; background: linear-gradient(135deg, #e3f8f4, #e9f0ff); color: #39778e; font-size: 20rpx; font-weight: 700; line-height: 1; }
.set-meta { display: block; margin-top: 9rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.45; }
.metric-row { display: flex; flex-wrap: wrap; gap: 9rpx; margin-top: 14rpx; }
.metric-chip { height: 42rpx; padding: 0 13rpx; border-radius: 999rpx; background: #eef3f7; color: #526b80; font-size: 20rpx; display: flex; align-items: center; gap: 7rpx; }
.knowledge-count { background: #eaf7f4; color: #39796f; }
.metric-dot { width: 7rpx; height: 7rpx; border-radius: 50%; background: #55b7a9; }
.summary { display: -webkit-box; margin-top: 18rpx; overflow: hidden; color: #667085; font-size: 24rpx; line-height: 1.58; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.knowledge-row { display: flex; flex-wrap: wrap; gap: 9rpx; max-height: 78rpx; margin-top: 15rpx; overflow: hidden; }
.knowledge-tag { max-width: 240rpx; padding: 7rpx 14rpx; border-radius: 999rpx; background: #f3f6f8; color: #667085; font-size: 22rpx; line-height: 1.2; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.more-tag { background: #eaf0f6; color: #50708d; font-weight: 700; }
.action-row { margin-top: 22rpx; padding-top: 20rpx; border-top: 1rpx solid rgba(63,78,101,.08); display: flex; align-items: center; justify-content: space-between; gap: 14rpx; }
.resource-status { color: #4c8276; font-size: 22rpx; font-weight: 700; display: flex; align-items: center; gap: 9rpx; }
.status-dot { width: 9rpx; height: 9rpx; border-radius: 50%; background: #55b7a9; box-shadow: 0 0 0 6rpx rgba(85,183,169,.1); }
.card-actions { display: flex; align-items: center; gap: 10rpx; }
.detail-button, .practice-button { height: 62rpx; padding: 0 20rpx; border-radius: 20rpx; font-size: 22rpx; font-weight: 700; display: flex; align-items: center; justify-content: center; gap: 8rpx; transition: transform .16s ease, opacity .16s ease; }
.detail-button { background: #eef3f7; color: #52657a; }
.practice-button { min-width: 170rpx; background: #1a1a1a; color: #fff; box-shadow: 0 10rpx 20rpx rgba(32,36,44,.14); }
.practice-button.busy { opacity: .58; }

.card-pressed { background: rgba(250,252,253,.96); box-shadow: 0 8rpx 22rpx rgba(36,45,66,.05); }
.icon-pressed, .soft-pressed { transform: scale(.94); opacity: .72; }
.button-pressed, .dark-pressed { transform: scale(.97); opacity: .86; }
.delete-pressed { filter: brightness(.92); }
.ai-pill { font-size: 20rpx; }
@media (hover: hover) {
	.set-card:not(.swiped):hover { box-shadow: 0 20rpx 50rpx rgba(36,45,66,.085); }
	.practice-button:hover, .state-button:hover { background: #1a1a1a; }
}
@media (prefers-reduced-motion: reduce) {
	.set-card, .detail-button, .practice-button { transition: none; }
}

/* 电脑与平板：内容列居中，吸顶栏保持通栏 */
.content { @include a3-desktop(880px); }
.top-bar { @include a3-desktop-inset(880px); }
</style>
