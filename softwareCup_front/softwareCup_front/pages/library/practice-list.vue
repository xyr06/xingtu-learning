<template>
	<view class="page-container a3-state-page" :class="{ 'sheet-open': dialogVisible }" :style="pageLockStyle">
		<AppDialogHost />
		<TimeBackground />

		<view class="sticky-header">
			<view class="top-bar">
				<view class="icon-button" @click="goBack">
					<up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon>
				</view>
				<view class="title-block">
					<text class="page-title">学习检测</text>
					<text class="page-subtitle">把每一次作答变成进步</text>
				</view>
				<view class="add-button" :class="{ disabled: loading || creating }" @click="openCreateDialog">
					<up-icon name="plus" size="16" color="#ffffff"></up-icon>
					<text>新建</text>
				</view>
			</view>
		</view>

		<view class="content a3-state-content">
			<view class="overview-card">
				<view class="overview-glow"></view>
				<view class="overview-copy">
					<text class="overview-kicker">KNOWLEDGE CHECK</text>
					<text class="overview-title">今天也来检验一下吧</text>
					<text class="overview-desc">从收藏或专属题集中选择内容，完成一次专注的小测验。</text>
				</view>
				<view class="stats-grid">
					<view class="stat-item">
						<text class="stat-value">{{ totalCount }}</text>
						<text class="stat-label">全部测验</text>
					</view>
					<view class="stat-divider"></view>
					<view class="stat-item">
						<text class="stat-value active">{{ activeCount }}</text>
						<text class="stat-label">进行中</text>
					</view>
					<view class="stat-divider"></view>
					<view class="stat-item">
						<text class="stat-value success">{{ completedCount }}</text>
						<text class="stat-label">已完成</text>
					</view>
				</view>
			</view>

			<view class="filter-tabs">
				<view v-for="tab in statusTabs" :key="tab.key" class="filter-tab"
					:class="{ active: statusFilter === tab.key }" @click="statusFilter = tab.key">
					<text>{{ tab.label }}</text>
					<text class="filter-count">{{ tab.count }}</text>
				</view>
			</view>

			<view v-if="loading && practiceList.length === 0" class="state-card a3-full-page-state">
				<AppLoadingState title="正在整理测验" description="同步你的题集与最近作答记录" />
			</view>
			<view v-else-if="loadFailed && practiceList.length === 0" class="state-card a3-full-page-state">
				<view class="state-icon error"><up-icon name="wifi-off" size="28" color="#d06955"></up-icon></view>
				<text class="state-title">暂时没有连接上</text>
				<text class="state-desc">网络开了个小差，稍后再试一次。</text>
				<view class="state-action" @click="loadData(true)">重新加载</view>
			</view>
			<view v-else-if="filteredPractices.length === 0" class="state-card empty-state">
				<view class="empty-illustration">
					<view class="empty-paper"><view class="paper-line"></view><view class="paper-line short"></view></view>
					<view class="empty-check"><up-icon name="checkmark" size="15" color="#ffffff"></up-icon></view>
				</view>
				<text class="state-title">{{ emptyTitle }}</text>
				<text class="state-desc">{{ emptyDescription }}</text>
				<view v-if="statusFilter === 'all'" class="state-action" @click="openCreateDialog">创建第一次检测</view>
			</view>
			<view v-else class="practice-list">
				<view v-for="item in filteredPractices" :key="item.sessionId" class="swipe-row"
					@touchstart="startSwipe($event, item.sessionId)" @touchmove="moveSwipe($event)"
					@touchend="endSwipe(item.sessionId)" @touchcancel="endSwipe(item.sessionId)">
					<view class="delete-action" :class="{
						disabled: deletingId === item.sessionId,
						revealed: swipedId === item.sessionId || (swipingId === item.sessionId && swipeAxis === 'horizontal')
					}"
						@click.stop="confirmDeletePractice(item)">
						<up-icon name="trash" size="20" color="#ffffff"></up-icon>
						<text>{{ deletingId === item.sessionId ? '删除中' : '删除' }}</text>
					</view>
					<view class="practice-card" :class="{ swiped: swipedId === item.sessionId }"
						:style="swipeCardStyle(item.sessionId)"
						@click="goPracticeDetail(item)">
						<view class="card-accent" :class="{ done: isCompleted(item) }"></view>
						<view class="card-head">
							<view class="practice-icon" :class="{ done: isCompleted(item) }">
								<up-icon :name="isCompleted(item) ? 'checkmark-circle' : 'edit-pen'" size="22"
									:color="isCompleted(item) ? '#39946c' : '#4f7df3'"></up-icon>
							</view>
							<view class="card-copy">
								<text class="practice-name">{{ item.title || '未命名测验' }}</text>
								<text class="practice-time">{{ formatTime(item.updateTime || item.createTime) }}</text>
							</view>
							<view class="status-pill" :class="statusClass(item.status)">{{ statusLabel(item.status) }}</view>
						</view>
						<view class="card-footer">
							<view class="course-chip"><up-icon name="bookmark" size="13" color="#667085"></up-icon><text>{{ item.courseName || '计算机网络' }}</text></view>
							<view class="result-copy" :class="{ done: isCompleted(item) }">
								<text>{{ isCompleted(item) ? `${formatScore(item.totalScore)} 分` : '继续作答' }}</text>
								<up-icon name="arrow-right" size="14" :color="isCompleted(item) ? '#39946c' : '#4f7df3'"></up-icon>
							</view>
						</view>
					</view>
				</view>
			</view>
		</view>

		<view v-if="dialogVisible" class="sheet-mask" @click.self="closeCreateDialog" @touchmove.stop.prevent>
			<view class="sheet-panel" @touchmove.stop>
				<view class="sheet-handle"></view>
				<view class="sheet-head">
					<view>
						<text class="sheet-title">创建新测验</text>
						<text class="sheet-subtitle">选择一套题集，马上开始</text>
					</view>
					<view class="sheet-close" @click="closeCreateDialog"><up-icon name="close" size="18" color="#657188"></up-icon></view>
				</view>

				<text class="field-label">选择题集</text>
				<scroll-view v-if="practiceSourceSets.length" class="source-scroll" scroll-y>
					<view v-for="item in practiceSourceSets" :key="item.setId" class="source-card"
						:class="{ selected: form.setId === item.setId }" @click="selectSourceSet(item)">
						<view class="source-radio"><view class="source-radio-dot"></view></view>
						<view class="source-copy">
							<view class="source-title-row">
								<text class="source-title">{{ item.title || '未命名题集' }}</text>
								<text class="source-type" :class="{ personal: item.setType === 'generated' }">{{ sourceTypeLabel(item) }}</text>
							</view>
							<text class="source-meta">{{ item.courseName || '计算机网络' }} · {{ item.questionCount || 0 }} 题</text>
						</view>
					</view>
				</scroll-view>
				<view v-else class="source-empty" @click="goBrowseSets">
					<up-icon name="bookmark" size="24" color="#8a95a8"></up-icon>
					<view><text class="source-empty-title">还没有可用题集</text><text class="source-empty-desc">先去收藏题集或生成专属资源</text></view>
					<up-icon name="arrow-right" size="15" color="#8a95a8"></up-icon>
				</view>

				<view class="form-field">
					<text class="field-label">测验名称</text>
					<view class="name-input-wrap">
						<up-icon name="edit-pen" size="16" color="#8b96a8"></up-icon>
						<input v-model="form.title" class="name-input" maxlength="40" placeholder="默认使用题集名称" />
						<text class="input-count">{{ form.title.length }}/40</text>
					</view>
				</view>

				<view class="sheet-actions">
					<view class="cancel-button" @click="closeCreateDialog">稍后再说</view>
					<view class="create-button" :class="{ disabled: creating || !form.setId }" @click="createPractice">
						<up-icon v-if="!creating" name="arrow-right" size="16" color="#ffffff"></up-icon>
						<text>{{ creating ? '正在创建...' : '开始检测' }}</text>
					</view>
				</view>
			</view>
		</view>
	</view>
</template>

<script setup>
import { showAppModal } from '@/utils/appModal.js';
import { computed, nextTick, ref } from 'vue';
import { onLoad, onPageScroll, onShow } from '@dcloudio/uni-app';
import { createPracticeApi, deletePracticeApi, getPracticeListApi, getQuestionSetsApi } from '@/api/library.js';
import { getCachedData, setCachedData, uniqueBy, userScopedCacheKey } from '@/utils/requestCache.js';
import AppLoadingState from '@/components/AppLoadingState.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const practiceList = ref([]);
const sourceSets = ref([]);
const statusFilter = ref('all');
const dialogVisible = ref(false);
const form = ref({ title: '', setId: '' });
const loading = ref(false);
const creating = ref(false);
const loadFailed = ref(false);
const initialLoaded = ref(false);
const deletingId = ref('');
const swipedId = ref('');
const swipingId = ref('');
const touchStartX = ref(0);
const touchStartY = ref(0);
const touchDeltaX = ref(0);
const swipeAxis = ref('');
const swipeJustEnded = ref(false);
const swipeRpxRatio = 750 / (Number(uni.getSystemInfoSync?.().windowWidth) || 375);
let swipeResetTimer = null;
const pageScrollTop = ref(0);
const lockedScrollTop = ref(0);

const isCompleted = (item) => item?.status === 'submitted';
const totalCount = computed(() => practiceList.value.length);
const completedCount = computed(() => practiceList.value.filter(isCompleted).length);
const activeCount = computed(() => Math.max(0, totalCount.value - completedCount.value));
const statusTabs = computed(() => [
	{ key: 'all', label: '全部', count: totalCount.value },
	{ key: 'active', label: '进行中', count: activeCount.value },
	{ key: 'completed', label: '已完成', count: completedCount.value }
]);
const filteredPractices = computed(() => {
	if (statusFilter.value === 'completed') return practiceList.value.filter(isCompleted);
	if (statusFilter.value === 'active') return practiceList.value.filter(item => !isCompleted(item));
	return practiceList.value;
});
const practiceSourceSets = computed(() => sourceSets.value.filter(item => Number(item.questionCount || 0) > 0));
const pageLockStyle = computed(() => dialogVisible.value ? { top: `-${lockedScrollTop.value}px` } : {});
const emptyTitle = computed(() => ({
	all: '还没有检测记录',
	active: '没有进行中的检测',
	completed: '还没有完成检测'
}[statusFilter.value] || '暂无记录'));
const emptyDescription = computed(() => ({
	all: '从一套小测开始，看看知识掌握得怎么样。',
	active: '新的测验会出现在这里，随时可以继续。',
	completed: '完成测验后，可以在这里回顾答案和解析。'
}[statusFilter.value] || ''));

onLoad(() => loadData());
onShow(() => {
	if (initialLoaded.value) loadData(true);
});
onPageScroll(({ scrollTop = 0 }) => {
	if (!dialogVisible.value) pageScrollTop.value = Math.max(0, Number(scrollTop) || 0);
});

const practiceCacheKey = () => userScopedCacheKey('practiceListData:v2');

const updatePracticeCache = () => setCachedData(practiceCacheKey(), {
	sourceSets: [...sourceSets.value],
	practiceList: [...practiceList.value]
});

async function loadData(force = false) {
	if (loading.value) return;
	const cacheKey = practiceCacheKey();
	const cached = !force ? getCachedData(cacheKey) : null;
	if (cached) {
		sourceSets.value = Array.isArray(cached.sourceSets) ? cached.sourceSets : [];
		practiceList.value = Array.isArray(cached.practiceList) ? cached.practiceList : [];
		initialLoaded.value = true;
		return;
	}
	loading.value = true;
	loadFailed.value = false;
	try {
		const [mineResult, favoriteResult, practiceResult] = await Promise.all([
			getQuestionSetsApi({ courseName: '', scope: 'mine', setType: 'all' }, { cache: false }),
			getQuestionSetsApi({ courseName: '', scope: 'favorite', setType: 'all' }, { cache: false }),
			getPracticeListApi()
		]);
		const mineSets = (mineResult.data || []).filter(item => item.setType === 'generated');
		const favoriteSets = (favoriteResult.data || []).map(item => ({ ...item, collected: true }));
		const data = {
			sourceSets: uniqueBy([...mineSets, ...favoriteSets], 'setId'),
			practiceList: dedupePracticeList(practiceResult.data || [])
		};
		sourceSets.value = data.sourceSets;
		practiceList.value = data.practiceList;
		setCachedData(cacheKey, data);
		initialLoaded.value = true;
	} catch (error) {
		loadFailed.value = true;
	} finally {
		loading.value = false;
	}
}

const openCreateDialog = () => {
	if (loading.value || creating.value) return;
	form.value = { title: '', setId: '' };
	lockedScrollTop.value = pageScrollTop.value;
	dialogVisible.value = true;
};

const hideCreateDialog = (restoreScroll = true) => {
	if (!dialogVisible.value) return;
	const scrollTop = lockedScrollTop.value;
	dialogVisible.value = false;
	if (restoreScroll) {
		nextTick(() => uni.pageScrollTo({ scrollTop, duration: 0 }));
	}
};

const closeCreateDialog = () => {
	if (creating.value) return;
	hideCreateDialog();
};

const selectSourceSet = (item) => {
	form.value.setId = item?.setId || '';
	form.value.title = item?.title || '';
};

const createPractice = async () => {
	if (creating.value || !form.value.setId) {
		if (!form.value.setId) uni.showToast({ title: '请选择一套题集', icon: 'none' });
		return;
	}
	creating.value = true;
	try {
		const result = await createPracticeApi({
			setId: form.value.setId,
			title: form.value.title.trim() || practiceSourceSets.value.find(item => item.setId === form.value.setId)?.title || '知识检测'
		});
		hideCreateDialog();
		await loadData(true);
		uni.navigateTo({ url: `/pages/library/practice?sessionId=${result.data.sessionId}` });
	} catch (error) {
		uni.showToast({ title: error?.message || '创建失败，请稍后重试', icon: 'none' });
	} finally {
		creating.value = false;
	}
};

const goPracticeDetail = (item) => {
	if (swipeJustEnded.value) return;
	if (swipedId.value === item.sessionId) {
		swipedId.value = '';
		return;
	}
	const url = isCompleted(item)
		? `/pages/library/practice-result?sessionId=${item.sessionId}`
		: `/pages/library/practice?sessionId=${item.sessionId}`;
	uni.navigateTo({ url });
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
	const base = swipedId.value === id ? -140 : 0;
	const offset = Math.max(-140, Math.min(0, base + touchDeltaX.value));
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

const confirmDeletePractice = (item) => {
	if (deletingId.value) return;
	showAppModal({
		title: '删除这次检测？',
		content: `“${item.title || '未命名测验'}”的作答记录和结果会一起删除。`,
		confirmText: '删除',
		confirmColor: '#d75f52',
		success: async ({ confirm }) => {
			if (!confirm) return;
			deletingId.value = item.sessionId;
			try {
				await deletePracticeApi(item.sessionId);
				practiceList.value = practiceList.value.filter(row => row.sessionId !== item.sessionId);
				updatePracticeCache();
				swipedId.value = '';
				uni.showToast({ title: '已删除', icon: 'success' });
			} catch (error) {
				uni.showToast({ title: error?.message || '删除失败', icon: 'none' });
			} finally {
				deletingId.value = '';
			}
		}
	});
};

const dedupePracticeList = (list) => {
	const seen = new Set();
	return uniqueBy(list, 'sessionId').filter((item) => {
		const key = `${item.title || ''}|${item.createTime || ''}|${item.status || ''}`;
		if (seen.has(key)) return false;
		seen.add(key);
		return true;
	});
};

const statusLabel = (status) => ({
	not_started: '待开始',
	in_progress: '进行中',
	judging: '判分中',
	submitted: '已完成',
	failed: '需重试'
}[status] || '待开始');
const statusClass = (status) => ({
	not_started: 'waiting',
	in_progress: 'active',
	judging: 'active',
	submitted: 'done',
	failed: 'failed'
}[status] || 'waiting');
const sourceTypeLabel = (item) => item?.setType === 'generated' ? '专属' : '收藏';
const formatScore = (value) => Number(value || 0).toFixed(Number(value || 0) % 1 ? 1 : 0);
const formatTime = (value) => {
	const text = String(value || '').replace('T', ' ').slice(0, 16);
	return text || '刚刚创建';
};
const goBrowseSets = () => {
	hideCreateDialog(false);
	uni.switchTab({ url: '/pages/library/library' });
};
const goBack = () => uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/library/library' }) });
</script>

<style lang="scss" scoped>
.page-container {
	position: relative;
	isolation: isolate;
	min-height: 100vh;
	padding-bottom: calc(44rpx + env(safe-area-inset-bottom));
	box-sizing: border-box;
	overflow-x: hidden;
	background: transparent;
	display: flex;
	flex-direction: column;
}
.page-container.sheet-open {
	position: fixed;
	left: 0;
	right: 0;
	width: 100%;
	height: 100vh;
	min-height: 100vh;
	overflow: hidden;
}

.sticky-header {
	position: sticky;
	z-index: 30;
	top: 0;
	padding-top: var(--status-bar-height);
	background: rgba(249, 251, 253, 0.72);
	border-bottom: 1rpx solid rgba(91, 111, 151, 0.07);
	box-shadow: 0 10rpx 30rpx rgba(50, 72, 112, 0.035);
	backdrop-filter: blur(24rpx) saturate(1.25);
	-webkit-backdrop-filter: blur(24rpx) saturate(1.25);
}

.top-bar {
	height: 104rpx;
	padding: 0 30rpx;
	display: flex;
	align-items: center;
	gap: 20rpx;
}

.icon-button,
.sheet-close {
	width: 68rpx;
	height: 68rpx;
	border-radius: 20rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	background: rgba(255, 255, 255, 0.76);
	border: 1rpx solid rgba(83, 109, 153, 0.1);
	box-shadow: 0 8rpx 22rpx rgba(43, 62, 94, 0.06);
}

.icon-button:active,
.add-button:active,
.filter-tab:active,
.practice-card:active,
.source-card:active,
.state-action:active,
.cancel-button:active,
.create-button:active { transform: scale(0.975); }

.title-block { flex: 1; min-width: 0; }
.page-title { display: block; font-size: 36rpx; font-weight: 700; line-height: 1.2; color: #202a3b; letter-spacing: 1rpx; }
.page-subtitle { display: block; margin-top: 5rpx; font-size: 20rpx; color: #8893a5; }

.add-button {
	height: 64rpx;
	padding: 0 23rpx;
	border-radius: 20rpx;
	display: flex;
	align-items: center;
	gap: 8rpx;
	font-size: 24rpx;
	font-weight: 700;
	color: #fff;
	background: linear-gradient(135deg, #4f79df, #4b9ca3);
	box-shadow: 0 10rpx 24rpx rgba(69, 116, 179, 0.22);
	transition: transform 0.18s ease, opacity 0.18s ease;
}
.disabled { opacity: 0.5; pointer-events: none; }

.content { flex: 1; padding: 28rpx 28rpx 0; box-sizing: border-box; display: flex; flex-direction: column; }

.overview-card {
	position: relative;
	overflow: hidden;
	padding: 29rpx 32rpx 24rpx;
	border-radius: 28rpx;
	background: linear-gradient(145deg, rgba(255, 255, 255, 0.92), rgba(241, 247, 255, 0.84));
	border: 1rpx solid rgba(83, 109, 153, 0.1);
	box-shadow: 0 18rpx 48rpx rgba(42, 65, 105, 0.08);
}
.overview-glow { position: absolute; right: -54rpx; top: -76rpx; width: 260rpx; height: 260rpx; border-radius: 50%; background: rgba(95, 156, 224, 0.12); filter: blur(6rpx); }
.overview-copy { position: relative; z-index: 1; }
.overview-kicker { display: block; font-size: 20rpx; font-weight: 700; letter-spacing: 3rpx; color: #5e81bf; }
.overview-title { display: block; margin-top: 10rpx; font-size: 36rpx; font-weight: 700; color: #263247; }
.overview-desc { display: block; width: 100%; margin-top: 8rpx; font-size: 22rpx; line-height: 1.4; color: #718098; white-space: nowrap; }

.stats-grid { position: relative; z-index: 1; display: flex; align-items: center; margin-top: 23rpx; padding: 18rpx 12rpx; border-radius: 24rpx; background: rgba(255, 255, 255, 0.62); border: 1rpx solid rgba(91, 111, 151, 0.07); }
.stat-item { flex: 1; text-align: center; }
.stat-value { display: block; font-size: 36rpx; font-weight: 700; color: #28364f; }
.stat-value.active { color: #5479d5; }
.stat-value.success { color: #39946c; }
.stat-label { display: block; margin-top: 5rpx; font-size: 20rpx; color: #8994a6; }
.stat-divider { width: 1rpx; height: 48rpx; background: rgba(91, 111, 151, 0.12); }

.filter-tabs { display: flex; gap: 10rpx; margin: 28rpx 0 22rpx; padding: 8rpx; border-radius: 24rpx; background: rgba(229, 235, 244, 0.68); border: 1rpx solid rgba(91, 111, 151, 0.06); }
.filter-tab { flex: 1; height: 66rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; gap: 8rpx; font-size: 24rpx; font-weight: 700; color: #7c8799; transition: all 0.2s ease; }
.filter-tab.active { color: #2a374c; background: rgba(255, 255, 255, 0.92); box-shadow: 0 7rpx 20rpx rgba(53, 72, 105, 0.08); }
.filter-count { min-width: 30rpx; height: 30rpx; padding: 0 7rpx; border-radius: 999rpx; display: flex; align-items: center; justify-content: center; box-sizing: border-box; font-size: 20rpx; background: rgba(108, 124, 150, 0.1); }
.filter-tab.active .filter-count { color: #5075cf; background: rgba(79, 125, 243, 0.11); }

.state-card { flex: 1; min-height: 570rpx; padding: 58rpx 34rpx; border-radius: 28rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; box-sizing: border-box; background: rgba(255, 255, 255, 0.8); border: 1rpx solid rgba(83, 109, 153, 0.08); box-shadow: 0 16rpx 40rpx rgba(45, 64, 96, 0.06); }
.empty-state { min-height: 520rpx; }
.state-icon { width: 88rpx; height: 88rpx; border-radius: 28rpx; display: flex; align-items: center; justify-content: center; background: #eef3fb; }
.state-icon.error { background: #fff0ec; }
.state-title { display: block; margin-top: 26rpx; font-size: 30rpx; font-weight: 700; color: #1a1a1a; }
.state-desc { display: block; max-width: 500rpx; margin-top: 12rpx; text-align: center; font-size: 22rpx; line-height: 1.6; color: #8a93a3; }
.state-action { margin-top: 30rpx; padding: 18rpx 34rpx; border-radius: 20rpx; font-size: 22rpx; font-weight: 700; color: #fff; background: linear-gradient(135deg, #547cdf, #4f9a9d); box-shadow: 0 10rpx 22rpx rgba(66, 111, 174, 0.18); }
.empty-illustration { position: relative; width: 150rpx; height: 130rpx; }
.empty-paper { position: absolute; left: 20rpx; top: 5rpx; width: 104rpx; height: 122rpx; padding: 34rpx 18rpx; box-sizing: border-box; border-radius: 20rpx; background: linear-gradient(145deg, #fff, #edf3ff); border: 2rpx solid rgba(80, 117, 180, 0.13); transform: rotate(-5deg); box-shadow: 0 12rpx 30rpx rgba(51, 76, 116, 0.1); }
.paper-line { height: 7rpx; border-radius: 999rpx; background: #c8d5eb; margin-bottom: 14rpx; }
.paper-line.short { width: 62%; }
.empty-check { position: absolute; right: 0; bottom: 3rpx; width: 50rpx; height: 50rpx; border-radius: 50%; display: flex; align-items: center; justify-content: center; background: linear-gradient(135deg, #55c4b2, #4d9e8b); border: 6rpx solid #f7f9fc; box-shadow: 0 8rpx 20rpx rgba(61, 148, 120, 0.18); }

.practice-list { display: flex; flex-direction: column; gap: 20rpx; }
.swipe-row { position: relative; overflow: hidden; border-radius: 28rpx; }
.delete-action { position: absolute; z-index: 0; top: 0; right: 0; bottom: 0; width: 140rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 8rpx; font-size: 22rpx; font-weight: 700; color: #fff; background: linear-gradient(145deg, #e66e62, #c9514c); opacity: 0; transition: opacity .12s ease; }
.delete-action.revealed { opacity: 1; }
.practice-card { position: relative; z-index: 1; overflow: hidden; padding: 27rpx 28rpx 24rpx; border-radius: 28rpx; background: #fff; border: 1rpx solid rgba(83, 109, 153, 0.085); box-shadow: 0 14rpx 38rpx rgba(43, 62, 94, 0.065); transform: translateX(0); transition: transform 0.22s cubic-bezier(.2,.75,.25,1), box-shadow 0.18s ease; }
.practice-card.swiped { transform: translateX(-140rpx); }
.card-accent { position: absolute; left: 0; top: 0; bottom: 0; width: 7rpx; background: linear-gradient(180deg, #668bea, #62b4c6); }
.card-accent.done { background: linear-gradient(180deg, #5fc2a0, #3b9470); }
.card-head { display: flex; align-items: center; gap: 18rpx; }
.practice-icon { flex: 0 0 auto; width: 72rpx; height: 72rpx; border-radius: 24rpx; display: flex; align-items: center; justify-content: center; background: linear-gradient(145deg, #edf3ff, #f7f9ff); border: 1rpx solid rgba(79, 125, 243, 0.1); }
.practice-icon.done { background: linear-gradient(145deg, #e9f8f1, #f4fbf8); border-color: rgba(57, 148, 108, 0.1); }
.card-copy { flex: 1; min-width: 0; }
.practice-name { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 28rpx; font-weight: 700; color: #283448; }
.practice-time { display: block; margin-top: 8rpx; font-size: 20rpx; color: #929bad; }
.status-pill { flex: 0 0 auto; padding: 10rpx 16rpx; border-radius: 999rpx; font-size: 20rpx; font-weight: 700; }
.status-pill.waiting { color: #61749b; background: #eef2f9; }
.status-pill.active { color: #4f7df3; background: #edf2ff; }
.status-pill.done { color: #31845f; background: #e8f6ef; }
.status-pill.failed { color: #c35f50; background: #fff0ec; }
.card-footer { display: flex; align-items: center; justify-content: space-between; margin-top: 23rpx; padding-top: 20rpx; border-top: 1rpx solid rgba(86, 108, 145, 0.08); }
.course-chip { display: flex; align-items: center; gap: 8rpx; font-size: 20rpx; color: #667085; }
.result-copy { display: flex; align-items: center; gap: 6rpx; font-size: 22rpx; font-weight: 700; color: #4f7df3; }
.result-copy.done { color: #39946c; }

.sheet-mask { position: fixed; z-index: 100; inset: 0; display: flex; align-items: flex-end; background: rgba(23, 31, 45, 0.38); backdrop-filter: blur(8rpx); -webkit-backdrop-filter: blur(8rpx); }
.sheet-panel { width: 100%; max-height: 88vh; padding: 15rpx 30rpx calc(28rpx + env(safe-area-inset-bottom)); box-sizing: border-box; overflow: hidden; border-radius: 36rpx 36rpx 0 0; background: rgba(249, 251, 253, 0.98); box-shadow: 0 -20rpx 60rpx rgba(26, 37, 56, 0.18); display: flex; flex-direction: column; animation: sheet-up 0.28s cubic-bezier(.2,.75,.25,1); }
.sheet-handle { width: 74rpx; height: 8rpx; margin: 0 auto 22rpx; border-radius: 999rpx; background: #d2d9e5; }
.sheet-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 26rpx; }
.sheet-title { display: block; font-size: 36rpx; font-weight: 700; color: #263247; }
.sheet-subtitle { display: block; margin-top: 6rpx; font-size: 22rpx; color: #8a93a3; }
.sheet-close { width: 62rpx; height: 62rpx; box-shadow: none; }
.field-label { display: block; margin-bottom: 13rpx; font-size: 22rpx; font-weight: 700; color: #4b576c; }
.source-scroll { flex: 1; min-height: 170rpx; max-height: 430rpx; margin-bottom: 25rpx; }
.source-card { display: flex; align-items: center; gap: 18rpx; margin-bottom: 13rpx; padding: 22rpx; border-radius: 24rpx; background: #fff; border: 2rpx solid transparent; box-shadow: 0 8rpx 24rpx rgba(52, 70, 101, 0.055); transition: all 0.18s ease; }
.source-card.selected { border-color: rgba(79, 125, 243, 0.48); background: linear-gradient(135deg, #f5f8ff, #f2fbfa); box-shadow: 0 10rpx 28rpx rgba(69, 111, 178, 0.1); }
.source-radio { flex: 0 0 auto; width: 34rpx; height: 34rpx; border-radius: 50%; display: flex; align-items: center; justify-content: center; border: 3rpx solid #c4ccda; box-sizing: border-box; }
.source-card.selected .source-radio { border-color: #587fdf; }
.source-radio-dot { width: 16rpx; height: 16rpx; border-radius: 50%; background: transparent; }
.source-card.selected .source-radio-dot { background: #587fdf; }
.source-copy { flex: 1; min-width: 0; }
.source-title-row { display: flex; align-items: center; gap: 12rpx; }
.source-title { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 26rpx; font-weight: 700; color: #2d394d; }
.source-type { flex: 0 0 auto; padding: 6rpx 12rpx; border-radius: 999rpx; font-size: 20rpx; font-weight: 700; color: #9b6d27; background: #fff5df; }
.source-type.personal { color: #4e73cc; background: #edf2ff; }
.source-meta { display: block; margin-top: 8rpx; font-size: 20rpx; color: #929bad; }
.source-empty { display: flex; align-items: center; gap: 18rpx; padding: 25rpx 22rpx; margin-bottom: 25rpx; border-radius: 24rpx; border: 2rpx dashed rgba(99, 119, 151, 0.2); background: rgba(255, 255, 255, 0.58); }
.source-empty > view { flex: 1; }
.source-empty-title { display: block; font-size: 24rpx; font-weight: 700; color: #4c586c; }
.source-empty-desc { display: block; margin-top: 6rpx; font-size: 20rpx; color: #939cad; }
.form-field { margin-top: 5rpx; }
.name-input-wrap { height: 88rpx; padding: 0 22rpx; border-radius: 20rpx; display: flex; align-items: center; gap: 13rpx; background: #fff; border: 2rpx solid rgba(90, 111, 147, 0.1); box-sizing: border-box; }
.name-input { flex: 1; min-width: 0; height: 100%; font-size: 24rpx; color: #2b374b; }
.input-count { flex: 0 0 auto; font-size: 20rpx; color: #a1a9b7; }
.sheet-actions { display: flex; gap: 16rpx; margin-top: 27rpx; }
.cancel-button, .create-button { height: 88rpx; border-radius: 24rpx; display: flex; align-items: center; justify-content: center; font-size: 26rpx; font-weight: 700; transition: transform 0.18s ease; }
.cancel-button { flex: 0.72; color: #66748a; background: #edf1f6; }
.create-button { flex: 1.28; gap: 10rpx; color: #fff; background: linear-gradient(135deg, #547cdf, #4e9d9f); box-shadow: 0 12rpx 28rpx rgba(66, 111, 174, 0.2); }
.overview-kicker, .filter-count, .status-pill, .source-type, .input-count { font-size: 20rpx; }

@keyframes sheet-up { from { transform: translateY(100%); opacity: 0.5; } to { transform: translateY(0); opacity: 1; } }

@media (prefers-reduced-motion: reduce) {
	.sheet-panel { animation: none; }
	.practice-card, .filter-tab, .source-card { transition: none; }
}

/* 电脑与平板：内容列居中，吸顶栏保持通栏 */
.content { @include a3-desktop(880px); }
.sticky-header .top-bar { @include a3-desktop-inset(880px); }
.sheet-panel { @include a3-desktop-sheet; }
</style>
