<template>
	<view class="page-container a3-state-page">
		<AppDialogHost />
		<TimeBackground />

		<view class="top-bar">
			<view class="back" hover-class="icon-pressed" @click="goBack">
				<up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon>
			</view>
			<view class="header-copy">
				<text class="title">草稿箱</text>
				<text class="subtitle">{{ headerSubtitle }}</text>
			</view>
			<view class="count-badge">{{ sets.length }}</view>
		</view>

		<view class="content a3-state-content" :class="{ 'empty-content': sets.length === 0 }">
			<view v-if="sets.length" class="filter-card">
				<scroll-view class="filter-scroll" scroll-x :show-scrollbar="false">
					<view class="filter-row">
						<view
							v-for="tab in filterTabs"
							:key="tab.value"
							class="filter-chip"
							:class="{ active: currentFilter === tab.value }"
							hover-class="soft-pressed"
							@click="currentFilter = tab.value"
						>
							<text>{{ tab.label }}</text>
							<text class="filter-count">{{ filterCount(tab.value) }}</text>
						</view>
					</view>
				</scroll-view>
			</view>

			<view v-if="sets.length === 0" class="state-shell">
				<view class="state-icon">
					<view class="paper-line line-one"></view>
					<view class="paper-line line-two"></view>
					<up-icon name="edit-pen" size="31" color="#477f9c"></up-icon>
				</view>
				<text class="empty-title">草稿箱还是空的</text>
				<text class="empty-desc">生成个性化资源后，AI 会先把结果放在这里，方便你预览和调整。</text>
				<view class="state-button" hover-class="button-pressed" @click="goCreate">
					<up-icon name="plus" size="16" color="#ffffff"></up-icon>
					<text>生成新资源</text>
				</view>
			</view>

			<view v-else-if="filteredSets.length === 0" class="state-shell filtered-empty">
				<view class="state-icon filter-empty-icon">
					<up-icon name="search" size="30" color="#4f7df3"></up-icon>
				</view>
				<text class="empty-title">这个分类还没有草稿</text>
				<text class="empty-desc">切换到“全部”查看其他生成任务。</text>
				<view class="secondary-state-button" hover-class="soft-pressed" @click="currentFilter = 'all'">查看全部草稿</view>
			</view>

			<view v-else class="set-list">
				<view
					v-for="item in filteredSets"
					:key="item.draftId"
					class="swipe-row"
					@touchstart="startSwipe($event, item.draftId)"
					@touchmove="moveSwipe($event)"
					@touchend="endSwipe(item.draftId)"
					@touchcancel="cancelSwipe"
				>
					<view class="delete-action" hover-class="delete-pressed" @click.stop="confirmDeleteDraft(item)">
						<up-icon name="trash" size="19" color="#ffffff"></up-icon>
						<text>删除</text>
					</view>

					<view
						class="set-card"
						:class="[
							`status-${item.status || 'ready'}`,
							{ swiped: swipedId === item.draftId }
						]"
						:style="swipeCardStyle(item.draftId)"
						hover-class="card-pressed"
						@click="goDetail(item)"
					>
						<view class="card-main">
							<view class="set-icon" :class="statusClass(item)">
								<up-icon :name="statusIcon(item)" size="27" :color="statusIconColor(item)"></up-icon>
							</view>
							<view class="set-info">
								<view class="title-row">
									<text class="set-name">{{ item.title || '未命名草稿' }}</text>
									<text v-if="item.status === 'ready' && item.viewed === false" class="new-pill">新</text>
								</view>
								<text class="set-meta">{{ item.courseName || '计算机网络' }} · {{ modeLabel(item) }} · {{ item.questionCount || 0 }} 题</text>
								<view class="status-row">
									<text class="status-pill" :class="statusClass(item)">{{ statusLabel(item) }}</text>
									<text class="updated-time">{{ formatUpdatedTime(item.updatedAt || item.createdAt) }}</text>
								</view>
							</view>
						</view>

						<view class="progress-panel" :class="statusClass(item)">
							<view class="progress-copy">
								<text class="progress-title">{{ progressTitle(item) }}</text>
								<text class="progress-hint">{{ progressHint(item) }}</text>
							</view>
							<view class="progress-track">
								<view class="progress-fill" :class="statusClass(item)"></view>
							</view>
						</view>

						<text v-if="item.summary" class="summary">{{ item.summary }}</text>
						<view v-if="visiblePoints(item).length" class="knowledge-row">
							<text v-for="point in visiblePoints(item)" :key="point" class="knowledge-tag">{{ point }}</text>
							<text v-if="hiddenPointCount(item)" class="knowledge-tag more-tag">+{{ hiddenPointCount(item) }}</text>
						</view>

						<view class="action-row" @click.stop>
							<text class="swipe-hint">左滑可删除</text>
							<view
								v-if="item.status === 'failed'"
								class="retry-button"
								:class="{ busy: retryingId === item.draftId }"
								hover-class="soft-pressed"
								@click="retryDraft(item)"
							>
								<up-icon name="reload" size="15" color="#b5473d"></up-icon>
								<text>{{ retryingId === item.draftId ? '重试中' : '重新生成' }}</text>
							</view>
							<view v-else-if="item.status === 'ready'" class="preview-button" hover-class="dark-pressed" @click="goDetail(item)">
								<text>预览草稿</text>
								<up-icon name="arrow-right" size="14" color="#ffffff"></up-icon>
							</view>
							<view v-else class="generating-button">
								<view class="generating-dot"></view>
								<text>生成中</text>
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
import { onHide, onLoad, onShow, onUnload } from '@dcloudio/uni-app';
import { previewAutoPersonalSetApi, previewPersonalSetApi } from '@/api/library.js';
import {
	completeQuestionDraft,
	deleteQuestionDraft,
	listQuestionDrafts,
	markQuestionDraftGenerating,
	updateQuestionDraft
} from '@/utils/questionDrafts.js';
import TimeBackground from '@/components/TimeBackground.vue';

const sets = ref([]);
const currentFilter = ref('all');
const retryingId = ref('');
const swipedId = ref('');
const swipingId = ref('');
const touchStartX = ref(0);
const touchStartY = ref(0);
const touchDeltaX = ref(0);
const swipeAxis = ref('');
const swipeJustEnded = ref(false);
const swipeRpxRatio = 750 / (Number(uni.getSystemInfoSync?.().windowWidth) || 375);
let refreshTimer = null;
let swipeResetTimer = null;

const filterTabs = [
	{ label: '全部', value: 'all' },
	{ label: '生成中', value: 'generating' },
	{ label: '可预览', value: 'ready' },
	{ label: '失败', value: 'failed' }
];

const filteredSets = computed(() => (
	currentFilter.value === 'all'
		? sets.value
		: sets.value.filter(item => item.status === currentFilter.value)
));

const headerSubtitle = computed(() => {
	const generating = filterCount('generating');
	const ready = filterCount('ready');
	if (generating) return `${generating} 份生成中，完成后会自动更新`;
	if (ready) return `${ready} 份草稿已准备好`;
	return '预览、修改并导入你的专属题集';
});

onLoad(loadSets);
onShow(() => {
	loadSets();
	stopRefresh();
	refreshTimer = setInterval(loadSets, 2000);
});
onHide(stopRefresh);
onUnload(() => {
	stopRefresh();
	if (swipeResetTimer) clearTimeout(swipeResetTimer);
});

function loadSets() {
	const staleBefore = Date.now() - 11 * 60 * 1000;
	listQuestionDrafts().forEach((item) => {
		if (item.status === 'generating' && Number(item.updatedAt || 0) < staleBefore) {
			updateQuestionDraft(item.draftId, {
				status: 'failed',
				summary: '生成任务已中断，可点击重新生成继续。'
			});
		}
	});
	sets.value = listQuestionDrafts();
}

function stopRefresh() {
	if (!refreshTimer) return;
	clearInterval(refreshTimer);
	refreshTimer = null;
}

const filterCount = (status) => status === 'all'
	? sets.value.length
	: sets.value.filter(item => item.status === status).length;

const visiblePoints = (item) => (Array.isArray(item?.knowledgePoints) ? item.knowledgePoints : []).slice(0, 3);
const hiddenPointCount = (item) => Math.max(0, (Array.isArray(item?.knowledgePoints) ? item.knowledgePoints.length : 0) - 3);
const modeLabel = (item) => item?.mode === 'auto' || item?.form?.mode === 'auto' ? '智能组卷' : '个性化生成';
const statusLabel = (item) => ({ generating: '生成中', failed: '生成失败', ready: '可预览' }[item?.status] || '可预览');
const statusClass = (item) => ({ generating: 'generating', failed: 'failed', ready: 'ready' }[item?.status] || 'ready');
const statusIcon = (item) => ({ generating: 'reload', failed: 'warning', ready: 'checkmark' }[item?.status] || 'edit-pen');
const statusIconColor = (item) => ({ generating: '#9a6500', failed: '#b5473d', ready: '#34796f' }[item?.status] || '#477f9c');
const progressTitle = (item) => ({
	generating: 'AI 正在整理题目与解析',
	failed: '生成过程遇到问题',
	ready: '题集内容已经准备好'
}[item?.status] || '题集内容已经准备好');
const progressHint = (item) => ({
	generating: '可以先离开此页，完成后会自动出现',
	failed: '检查生成条件后可以再次尝试',
	ready: '预览后可修改，满意即可导入资源库'
}[item?.status] || '预览后可修改，满意即可导入资源库');

const formatUpdatedTime = (value) => {
	if (!value) return '刚刚更新';
	const date = new Date(Number(value) || value || 0);
	if (Number.isNaN(date.getTime())) return '刚刚更新';
	const now = new Date();
	const time = `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
	if (date.toDateString() === now.toDateString()) return `今天 ${time}`;
	return `${date.getMonth() + 1}月${date.getDate()}日 ${time}`;
};

const goDetail = (item) => {
	if (swipeJustEnded.value) return;
	if (swipedId.value === item.draftId) {
		swipedId.value = '';
		return;
	}
	if (item.status === 'generating') {
		uni.showToast({ title: '大模型正在生成，完成后可查看', icon: 'none' });
		return;
	}
	if (item.status === 'failed') {
		uni.showToast({ title: '可点击“重新生成”再次尝试', icon: 'none' });
		return;
	}
	uni.navigateTo({ url: `/pages/library/question-set-detail?draftId=${item.draftId}` });
};

const retryDraft = async (item) => {
	if (retryingId.value) return;
	const form = item?.form || {};
	const isAuto = item?.mode === 'auto' || form?.mode === 'auto';
	if (!isAuto && !form.knowledgePoint && !item.knowledgePoint) {
		uni.showToast({ title: '草稿缺少生成条件，请重新创建', icon: 'none' });
		return;
	}
	retryingId.value = item.draftId;
	markQuestionDraftGenerating(item.draftId, {
		summary: isAuto
			? '正在重新分析近 5 天学习记录并智能组卷。'
			: '正在重新生成草稿，请稍候。'
	});
	loadSets();
	try {
		const result = isAuto
			? await previewAutoPersonalSetApi({
				days: form.days || form.sourceSummary?.days || item.sourceSummary?.days || 5,
				courseName: form.courseName || item.courseName || '计算机网络',
				title: form.title || item.title || '近 5 天学习智能组卷',
				need: form.need || ''
			})
			: await previewPersonalSetApi({
				...form,
				knowledgePoint: form.knowledgePoint || item.knowledgePoint,
				count: Number(form.count || item.questionCount) || 5
			});
		completeQuestionDraft(item.draftId, result.data);
		loadSets();
		uni.showToast({ title: '草稿已重新生成', icon: 'success' });
	} catch (error) {
		updateQuestionDraft(item.draftId, {
			status: 'failed',
			summary: '重新生成失败，请检查网络后再试。'
		});
		loadSets();
		uni.showToast({ title: '重新生成失败，请稍后再试', icon: 'none' });
	} finally {
		retryingId.value = '';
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

const confirmDeleteDraft = (item) => {
	showAppModal({
		title: '删除草稿',
		content: `确定删除“${item.title || '未命名草稿'}”？删除后无法恢复。`,
		confirmColor: '#d92d20',
		success: ({ confirm }) => {
			if (!confirm) return;
			deleteQuestionDraft(item.draftId);
			swipedId.value = '';
			loadSets();
			uni.showToast({ title: '草稿已删除', icon: 'success' });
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
.top-bar {
	position: sticky;
	top: 0;
	z-index: 20 !important;
	display: flex;
	align-items: center;
	gap: 18rpx;
	padding: calc(22rpx + var(--status-bar-height)) 28rpx 18rpx;
	background: linear-gradient(180deg, rgba(247,249,252,.88), rgba(247,249,252,.62));
	border-bottom: 1rpx solid rgba(58,73,92,.06);
	backdrop-filter: blur(18rpx);
	-webkit-backdrop-filter: blur(18rpx);
}
.back { width: 76rpx; height: 76rpx; border: 1rpx solid rgba(37,48,68,.08); border-radius: 24rpx; background: rgba(255,255,255,.72); box-shadow: 0 8rpx 22rpx rgba(41,54,78,.05); display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.header-copy { flex: 1; min-width: 0; }
.title { display: block; color: #1a1a1a; font-size: 36rpx; font-weight: 700; line-height: 1.2; }
.subtitle { display: block; margin-top: 7rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.35; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.count-badge { min-width: 58rpx; height: 58rpx; padding: 0 14rpx; box-sizing: border-box; border-radius: 20rpx; background: linear-gradient(135deg, #e6f8f4, #eaf1ff); color: #39778e; font-size: 26rpx; font-weight: 700; display: flex; align-items: center; justify-content: center; }
.content { flex: 1; padding: 20rpx 28rpx calc(120rpx + env(safe-area-inset-bottom)); }
.content.empty-content { display: flex; padding-bottom: calc(24rpx + env(safe-area-inset-bottom)); }

.filter-card { margin-bottom: 22rpx; padding: 10rpx; border: 1rpx solid rgba(48,64,89,.07); border-radius: 24rpx; background: rgba(255,255,255,.78); box-shadow: 0 14rpx 40rpx rgba(43,58,85,.05); backdrop-filter: blur(14rpx); }
.filter-scroll { width: 100%; white-space: nowrap; }
.filter-row { display: inline-flex; gap: 10rpx; min-width: 100%; }
.filter-chip { height: 64rpx; padding: 0 18rpx; border-radius: 20rpx; color: #667085; font-size: 22rpx; font-weight: 700; display: inline-flex; align-items: center; gap: 9rpx; transition: background-color .18s ease, color .18s ease, transform .18s ease; }
.filter-chip.active { background: #1a1a1a; color: #fff; box-shadow: 0 10rpx 22rpx rgba(32,36,44,.16); }
.filter-count { min-width: 30rpx; height: 30rpx; padding: 0 7rpx; box-sizing: border-box; border-radius: 999rpx; background: rgba(98,112,132,.1); color: inherit; font-size: 20rpx; display: flex; align-items: center; justify-content: center; }
.filter-chip.active .filter-count { background: rgba(255,255,255,.16); }

.state-shell { min-height: calc(100vh - 270rpx - var(--status-bar-height)); padding: 58rpx 38rpx; box-sizing: border-box; border: 1rpx solid rgba(48,64,89,.06); border-radius: 28rpx; background: rgba(255,255,255,.8); box-shadow: 0 16rpx 48rpx rgba(36,45,66,.055); backdrop-filter: blur(14rpx); display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; }
.empty-content .state-shell { flex: 1; width: 100%; min-height: 0; }
.filtered-empty { min-height: 430rpx; }
.state-icon { position: relative; width: 116rpx; height: 116rpx; margin-bottom: 28rpx; overflow: hidden; border-radius: 36rpx; background: linear-gradient(145deg, #e6faf5, #eaf1ff); box-shadow: 0 16rpx 30rpx rgba(74,125,154,.12); display: flex; align-items: center; justify-content: center; }
.filter-empty-icon { background: linear-gradient(145deg, #edf2ff, #eafaf6); }
.paper-line { position: absolute; left: 20rpx; height: 4rpx; border-radius: 999rpx; background: rgba(76,138,160,.16); }
.line-one { width: 46rpx; top: 24rpx; }
.line-two { width: 30rpx; top: 36rpx; }
.empty-title { color: #1a1a1a; font-size: 32rpx; font-weight: 700; line-height: 1.35; }
.empty-desc { max-width: 510rpx; margin-top: 14rpx; color: #8a93a3; font-size: 26rpx; line-height: 1.65; }
.state-button, .secondary-state-button { min-width: 250rpx; height: 80rpx; margin-top: 30rpx; padding: 0 28rpx; box-sizing: border-box; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; gap: 10rpx; font-size: 26rpx; font-weight: 700; }
.state-button { background: #1a1a1a; color: #fff; box-shadow: 0 14rpx 28rpx rgba(32,36,44,.18); }
.secondary-state-button { background: #eef3f7; color: #45566a; }

.set-list { display: flex; flex-direction: column; gap: 22rpx; }
.swipe-row { position: relative; overflow: hidden; border-radius: 28rpx; }
.delete-action { position: absolute; z-index: 0; top: 0; right: 0; bottom: 0; width: 150rpx; border-radius: 0 28rpx 28rpx 0; background: linear-gradient(145deg, #e45b50, #c9362b); color: #fff; font-size: 24rpx; font-weight: 700; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 9rpx; }
.set-card { position: relative; z-index: 1; padding: 28rpx; border: 1rpx solid rgba(37,48,68,.06); border-radius: 28rpx; background: rgba(255,255,255,.92); box-shadow: 0 16rpx 44rpx rgba(36,45,66,.06); backdrop-filter: blur(12rpx); transition: transform .2s ease, box-shadow .18s ease, background-color .18s ease; }
.set-card.swiped { transform: translateX(-150rpx); }
.card-main { display: flex; align-items: flex-start; }
.set-icon { width: 88rpx; height: 88rpx; margin-right: 22rpx; border-radius: 24rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.set-icon.ready { background: linear-gradient(145deg, #e5f9f3, #eaf3ff); }
.set-icon.generating { background: linear-gradient(145deg, #fff5d8, #fff9eb); }
.set-icon.failed { background: linear-gradient(145deg, #fff0ee, #fff7f2); }
.set-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: flex-start; gap: 10rpx; }
.set-name { flex: 1; color: #1a1a1a; font-size: 30rpx; font-weight: 700; line-height: 1.38; }
.new-pill { flex-shrink: 0; padding: 5rpx 10rpx; border-radius: 999rpx; background: linear-gradient(135deg, #55c8ba, #4f93da); color: #fff; font-size: 20rpx; font-weight: 700; line-height: 1; box-shadow: 0 6rpx 14rpx rgba(72,153,172,.2); }
.set-meta { display: block; margin-top: 9rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.45; }
.status-row { display: flex; align-items: center; gap: 12rpx; margin-top: 14rpx; }
.status-pill { padding: 7rpx 14rpx; border-radius: 999rpx; font-size: 22rpx; font-weight: 700; line-height: 1.2; }
.status-pill.ready { background: #e8f7f1; color: #34796f; }
.status-pill.generating { background: #fff3cf; color: #956500; }
.status-pill.failed { background: #ffebe8; color: #b5473d; }
.updated-time { color: #98a1ad; font-size: 20rpx; }

.progress-panel { margin-top: 20rpx; padding: 18rpx 20rpx; border-radius: 20rpx; }
.progress-panel.ready { background: rgba(232,247,241,.75); }
.progress-panel.generating { background: rgba(255,247,220,.78); }
.progress-panel.failed { background: rgba(255,238,235,.76); }
.progress-copy { display: flex; align-items: center; justify-content: space-between; gap: 18rpx; }
.progress-title { color: #334155; font-size: 22rpx; font-weight: 700; }
.progress-hint { max-width: 310rpx; color: #7c8795; font-size: 20rpx; line-height: 1.35; text-align: right; }
.progress-track { position: relative; height: 8rpx; margin-top: 15rpx; overflow: hidden; border-radius: 999rpx; background: rgba(72,88,110,.09); }
.progress-fill { height: 100%; border-radius: inherit; }
.progress-fill.ready { width: 100%; background: linear-gradient(90deg, #55c8ba, #4f9bd9); }
.progress-fill.failed { width: 100%; background: #df6b60; }
.progress-fill.generating { width: 42%; background: linear-gradient(90deg, #e9b343, #f2cf72); animation: progress-slide 1.6s ease-in-out infinite; }
@keyframes progress-slide { 0% { transform: translateX(-105%); } 100% { transform: translateX(245%); } }

.summary { display: -webkit-box; margin-top: 17rpx; overflow: hidden; color: #667085; font-size: 24rpx; line-height: 1.58; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.knowledge-row { display: flex; flex-wrap: wrap; gap: 9rpx; max-height: 78rpx; margin-top: 15rpx; overflow: hidden; }
.knowledge-tag { max-width: 240rpx; padding: 7rpx 14rpx; border-radius: 999rpx; background: #f3f6f8; color: #667085; font-size: 22rpx; line-height: 1.2; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.more-tag { background: #eaf0f6; color: #50708d; font-weight: 700; }
.action-row { margin-top: 22rpx; padding-top: 20rpx; border-top: 1rpx solid rgba(63,78,101,.08); display: flex; align-items: center; justify-content: space-between; gap: 14rpx; }
.swipe-hint { color: #a0a8b3; font-size: 20rpx; }
.retry-button, .preview-button, .generating-button { height: 62rpx; padding: 0 20rpx; border-radius: 20rpx; font-size: 22rpx; font-weight: 700; display: flex; align-items: center; justify-content: center; gap: 8rpx; transition: transform .16s ease, opacity .16s ease; }
.retry-button { background: #fff0ee; color: #b5473d; }
.retry-button.busy { opacity: .58; }
.preview-button { min-width: 170rpx; background: #1a1a1a; color: #fff; box-shadow: 0 10rpx 20rpx rgba(32,36,44,.14); }
.generating-button { background: #fff3cf; color: #956500; }
.generating-dot { width: 9rpx; height: 9rpx; border-radius: 50%; background: #d59d2b; box-shadow: 0 0 0 6rpx rgba(213,157,43,.11); animation: dot-pulse 1.4s ease-in-out infinite; }
@keyframes dot-pulse { 0%,100% { opacity: .45; transform: scale(.8); } 50% { opacity: 1; transform: scale(1.15); } }

.card-pressed { background: rgba(250,252,253,.96); box-shadow: 0 8rpx 22rpx rgba(36,45,66,.05); }
.icon-pressed, .soft-pressed { transform: scale(.94); opacity: .72; }
.button-pressed, .dark-pressed { transform: scale(.97); opacity: .86; }
.delete-pressed { filter: brightness(.92); }
.filter-count, .new-pill, .progress-hint { font-size: 20rpx; }

@media (hover: hover) {
	.set-card:not(.swiped):hover { box-shadow: 0 20rpx 50rpx rgba(36,45,66,.085); }
	.preview-button:hover, .state-button:hover { background: #1a1a1a; }
}
@media (prefers-reduced-motion: reduce) {
	.set-card, .filter-chip, .retry-button, .preview-button { transition: none; }
	.progress-fill.generating, .generating-dot { animation: none; }
}

/* 电脑与平板：内容列居中，吸顶栏保持通栏 */
.content { @include a3-desktop(880px); }
.top-bar { @include a3-desktop-inset(880px); }
</style>
