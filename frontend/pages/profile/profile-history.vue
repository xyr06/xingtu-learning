<template>
	<view class="page-container a3-state-page">
		<TimeBackground />
		<AppDialogHost />
		<view class="custom-nav">
			<view class="nav-side nav-back" hover-class="nav-back--pressed" @click="goBack">
				<up-icon name="arrow-left" size="21" color="#1a1a1a"></up-icon>
			</view>
			<text class="nav-title">我的学习任务</text>
			<view class="nav-side"></view>
		</view>
		<view class="page-header">
			<view class="title-area">
				<view class="page-kicker">
					<view class="kicker-dot"></view>
					<text>学习档案</text>
				</view>
				<text class="page-title">我的学习任务</text>
				<text class="page-subtitle">{{ loading ? '正在同步阶段记录' : '课程与阶段记录' }}</text>
			</view>
			<view v-if="!loading" class="header-count">
				<text class="header-count-value">{{ historyProfiles.length + otherActiveProfiles.length + (currentProfile ? 1 : 0) }}</text>
				<text class="header-count-label">个阶段</text>
			</view>
		</view>

		<up-swipe-action v-if="currentProfile">
			<up-swipe-action-item class="current-swipe-item" :name="currentProfile.taskId"
				:options="deleteOptions" :disabled="!currentProfile.taskId"
				@click="handleDeleteAction($event, currentProfile)">
				<view class="current-card profile-card glass-card active"
					hover-class="profile-card--pressed" @click="goToProfileDetail(currentProfile.profileId)">
					<view class="card-top">
						<view class="course-area">
							<text class="card-eyebrow">当前学习阶段</text>
							<text class="course-name">{{ currentProfile.courseName }}</text>
						</view>
						<view class="status-pill">
							<view class="status-dot"></view>
							<text class="status-text">当前</text>
						</view>
					</view>
					<view class="profile-meta-grid">
						<view class="profile-meta-item">
							<view class="meta-icon foundation"><up-icon name="bookmark" size="15" color="#4f7df3"></up-icon></view>
							<view class="meta-copy">
								<text class="meta-label">当前基础</text>
								<text class="meta-value">{{ currentProfile.foundationLevel }}</text>
							</view>
						</view>
						<view class="meta-grid-divider"></view>
						<view class="profile-meta-item">
							<view class="meta-icon time"><up-icon name="clock" size="15" color="#c9783d"></up-icon></view>
							<view class="meta-copy">
								<text class="meta-label">可用时间</text>
								<text class="meta-value">{{ currentProfile.availableTime }}</text>
							</view>
						</view>
					</view>
					<view class="goal-panel">
						<view class="goal-panel-icon"><up-icon name="pushpin" size="15" color="#3d9985"></up-icon></view>
						<view class="goal-panel-copy">
							<text class="goal-label">阶段目标</text>
							<text class="goal-text">{{ currentProfile.learningGoal }}</text>
						</view>
					</view>
					<view v-if="currentProfile.weakPoints.length" class="weak-section">
						<view class="weak-heading">
							<up-icon name="tags" size="14" color="#7e6bb5"></up-icon>
							<text>重点提升</text>
						</view>
						<view class="tag-row compact-tags">
							<text class="tag" v-for="item in currentProfile.weakPoints.slice(0, 3)" :key="item">{{ item }}</text>
						</view>
					</view>
				</view>
			</up-swipe-action-item>
		</up-swipe-action>

		<view v-if="otherActiveProfiles.length" class="other-active-tasks">
            <text>同时进行的课程</text>
            <view v-for="profile in otherActiveProfiles" :key="profile.taskId" class="other-task-card">
                <view @click="goToProfileDetail(profile.profileId)"><text>{{ profile.courseName }}</text><text>{{ profile.learningGoal }}</text></view>
                <button @click="selectProfile(profile)">设为当前</button>
            </view>
        </view>
        <view class="history-section a3-state-content">
			<view class="section-header">
				<view class="section-heading-copy">
					<text class="section-title">过往阶段</text>
					<text v-if="historyProfiles.length" class="section-count">{{ historyProfiles.length }}</text>
				</view>
				<view class="section-action" @click="toggleHistory" v-if="historyProfiles.length">
					<text>{{ historyExpanded ? '收起' : '展开' }}</text>
					<up-icon :name="historyExpanded ? 'arrow-up' : 'arrow-down'" size="18"
						color="#667085"></up-icon>
				</view>
			</view>

			<view v-if="loading" class="empty-card glass-card a3-full-page-state">
				<AppLoadingState title="正在加载阶段记录" description="正在同步你的阶段目标" />
			</view>

			<view v-else-if="!historyProfiles.length" class="empty-card glass-card a3-full-page-state">
				<view class="empty-icon"><up-icon name="folder" size="25" color="#7890a4"></up-icon></view>
					<text class="empty-title">暂无过往阶段</text>
				<text class="empty-desc">新的阶段目标会在画像更新或重新规划后沉淀到这里。</text>
			</view>

			<view v-else-if="!historyExpanded" class="stack-wrap" @click="toggleHistory">
				<view class="stack-card stack-card-back"></view>
				<view class="stack-card stack-card-mid"></view>
				<view class="stack-card stack-card-front">
					<view class="stack-icon"><up-icon name="folder" size="20" color="#5d7fcf"></up-icon></view>
					<view class="stack-main">
						<text class="stack-title">{{ historyProfiles[0]?.courseName || '暂无历史目标' }}</text>
						<text class="stack-meta">共 {{ historyProfiles.length }} 个过往阶段</text>
					</view>
				</view>
			</view>

			<view v-else class="history-list">
				<up-swipe-action>
					<up-swipe-action-item class="history-swipe-item" v-for="item in historyProfiles"
						:key="item.profileId" :name="item.taskId" :options="deleteOptions"
						:disabled="!item.taskId" @click="handleDeleteAction($event, item)">
						<view class="profile-card glass-card history-card"
							hover-class="profile-card--pressed" @click="goToProfileDetail(item.profileId)">
							<view class="card-top">
								<view class="course-area">
									<text class="card-eyebrow history">过往学习阶段</text>
									<text class="course-name">{{ item.courseName }}</text>
								</view>
								<view class="status-pill muted">
									<text class="status-text">历史</text>
								</view>
							</view>
							<view class="history-meta-row">
								<view class="history-meta-chip completion">
									<up-icon name="checkmark-circle" size="13" color="#449b7b"></up-icon>
									<text v-if="item.totalTaskCount">完成 {{ item.completedTaskCount }} / {{ item.totalTaskCount }}</text>
									<text v-else>暂无任务统计</text>
								</view>
								<view class="history-meta-chip">
									<up-icon name="calendar" size="13" color="#667085"></up-icon>
									<text>{{ item.createTime || '日期未知' }}</text>
								</view>
							</view>
							<view class="history-goal-panel">
								<text class="history-goal-label">阶段目标</text>
								<text class="history-goal">{{ item.learningGoal }}</text>
							</view>
						</view>
					</up-swipe-action-item>
				</up-swipe-action>
			</view>
		</view>
	</view>
</template>

<script setup>
import { showAppModal } from '@/utils/appModal.js';
	import {
		ref
	} from 'vue';
	import {
		onShow
	} from '@dcloudio/uni-app';
	import {
		getProfileHistoryApi
	} from '@/api/profile.js';
	import {
		deleteStageTaskApi, selectStageTaskApi
	} from '@/api/task.js';
	import AppLoadingState from '@/components/AppLoadingState.vue';
	import TimeBackground from '@/components/TimeBackground.vue';

	const historyExpanded = ref(false);
	const loading = ref(false);
	const deletingTaskId = ref('');
	const currentProfile = ref(null);
	const historyProfiles = ref([]);
    const otherActiveProfiles=ref([]);
    const selectProfile=async profile=>{
        await selectStageTaskApi(profile.taskId);
        await loadProfileHistory();
    };
	const deleteOptions = [{
		text: '删除',
		style: {
			backgroundColor: '#D93025',
			color: '#FFFFFF',
			fontSize: '28rpx',
			borderRadius: '20rpx',
			height: 'calc(100% - 24rpx)',
			margin: '12rpx 8rpx 12rpx 0',
			padding: '0 26rpx'
		}
	}];

	const goToLogin = () => {
		uni.reLaunch({
			url: '/pages/login/login'
		});
	};

	const goBack = () => {
		uni.navigateBack();
	};

	const toggleHistory = () => {
		historyExpanded.value = !historyExpanded.value;
	};

	const goToProfileDetail = (profileId) => {
		uni.navigateTo({
			url: `/pages/profile/profile-detail?profileId=${profileId}`
		});
	};

	const confirmDelete = (item) => new Promise((resolve) => {
		showAppModal({
			title: '确认删除任务',
			content: `确定删除“${item.courseName}”吗？相关阶段任务和学习画像将一并删除，且无法恢复。`,
			confirmText: '删除',
			confirmColor: '#D93025',
			cancelText: '取消',
			success: (res) => resolve(res.confirm),
			fail: () => resolve(false)
		});
	});

	const handleDeleteAction = async (event, item) => {
		if (event?.index !== 0 || deletingTaskId.value) {
			return;
		}
		if (!item.taskId) {
			uni.showToast({
				title: '该画像未关联任务',
				icon: 'none'
			});
			return;
		}
		if (!await confirmDelete(item)) {
			return;
		}

		deletingTaskId.value = item.taskId;
		uni.showLoading({
			title: '正在删除',
			mask: true
		});
		let toastTitle = '删除成功';
		let toastIcon = 'success';
		try {
			await deleteStageTaskApi(item.taskId);
			await loadProfileHistory();
		} catch (error) {
			toastTitle = error?.message || '删除失败，请稍后重试';
			toastIcon = 'none';
		} finally {
			deletingTaskId.value = '';
			uni.hideLoading();
		}
		uni.showToast({
			title: toastTitle,
			icon: toastIcon
		});
	};

	const normalizeProfile = (profile = {}) => {
		const totalTaskCount = Math.max(0, Number(profile.totalTaskCount) || 0);
		const completedTaskCount = Math.min(
			totalTaskCount,
			Math.max(0, Number(profile.completedTaskCount) || 0)
		);
		return {
			profileId: profile.profileId,
			taskId: profile.taskId || '',
			courseName: profile.courseName || '未指定课程',
			foundationLevel: profile.foundationLevel || '基础未知',
			availableTime: profile.availableTime || '时间未填写',
			learningGoal: profile.learningGoal || '暂未生成阶段目标',
			weakPoints: Array.isArray(profile.weakPoints) ? profile.weakPoints : [],
			status: profile.status || 'archived',
			createTime: profile.createTime || '',
			completedTaskCount,
			totalTaskCount,
			taskCompletionRate: totalTaskCount
				? Math.round((completedTaskCount / totalTaskCount) * 100)
				: 0
		};
	};

	const loadProfileHistory = async () => {
		loading.value = true;
		try {
			const res = await getProfileHistoryApi();
			const data = res.data || {};
			currentProfile.value = data.currentProfile ? normalizeProfile(data.currentProfile) : null;
            otherActiveProfiles.value=(data.activeProfiles || []).filter(p=>p.profileId!==data.currentProfile?.profileId).map(normalizeProfile);
			historyProfiles.value = Array.isArray(data.historyProfiles)
				? data.historyProfiles.map(normalizeProfile)
				: [];
			if (!historyProfiles.value.length) {
				historyExpanded.value = false;
			}
		} finally {
			loading.value = false;
		}
	};

	onShow(() => {
		if (!uni.getStorageSync('token')) {
			goToLogin();
			return;
		}
		loadProfileHistory();
	});
</script>

<style lang="scss" scoped>
	.page-container {
		position: relative;
		isolation: isolate;
		min-height: 100vh;
		background-color: transparent;
		padding: 0 40rpx 100rpx;
	}

	.custom-nav {
		position: relative;
		z-index: 20;
		display: flex;
		align-items: center;
		justify-content: space-between;
		height: 88rpx;
		box-sizing: content-box;
		margin: 0 -12rpx 22rpx;
		padding-top: calc(var(--status-bar-height) + 8rpx);
		background: transparent;
	}

	.nav-side {
		width: 68rpx;
		height: 68rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.nav-back {
		background: rgba(255, 255, 255, 0.54);
		border: 1rpx solid rgba(57, 82, 105, 0.07);
		box-shadow: 0 8rpx 22rpx rgba(36, 55, 73, 0.05);
		transition: transform 0.18s ease, background 0.18s ease;
	}

	.nav-back:active,
	.nav-back--pressed {
		transform: scale(0.92);
		background: rgba(255, 255, 255, 0.7);
	}

	.nav-title {
		color: #1a1a1a;
		font-size: 32rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
	}

	.glass-card {
		background-color: $a3-bg-card;
		border-radius: 28rpx;
		box-shadow: $a3-shadow-card;
	}

	.page-header {
		display: flex;
		align-items: center;
		margin-bottom: 40rpx;
	}

	.title-area {
		display: flex;
		flex-direction: column;

		.page-title {
			font-size: 44rpx;
			font-weight: 700;
			color: $a3-text-main;
			margin-bottom: 8rpx;
		}

		.page-subtitle {
			font-size: 26rpx;
			color: $a3-text-sub;
		}
	}

	.profile-card {
		padding: 36rpx;
		border: 2rpx solid transparent;

		&:active {
			opacity: 0.88;
		}

		&.active {
			border-color: $a3-primary;
		}
	}

	.current-card {
		margin-bottom: 0;
	}

	.current-swipe-item {
		margin-bottom: 44rpx;
		border-radius: 28rpx;
		overflow: hidden;
	}

	.empty-card {
		padding: 44rpx 36rpx;
		margin-bottom: 24rpx;
		display: flex;
		flex-direction: column;

		.empty-title {
			font-size: 32rpx;
			font-weight: 700;
			color: $a3-text-main;
			margin-bottom: 12rpx;
		}

		.empty-desc {
			font-size: 26rpx;
			line-height: 1.5;
			color: $a3-text-sub;
		}
	}

	.card-top {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		margin-bottom: 24rpx;
	}

	.course-area {
		flex: 1;
		min-width: 0;

		.course-name {
			font-size: 40rpx;
			font-weight: 700;
			color: $a3-text-main;
			display: block;
			margin-bottom: 10rpx;
		}

		.course-meta {
			font-size: 24rpx;
			color: $a3-text-sub;
		}
	}

	.status-pill {
		background-color: $a3-primary;
		border-radius: 999rpx;
		padding: 8rpx 18rpx;
		margin-left: 20rpx;
		flex-shrink: 0;

		&.muted {
			background-color: $a3-bg-input;

			.status-text {
				color: $a3-text-muted;
			}
		}

		.status-text {
			font-size: 22rpx;
			color: $a3-text-inverse;
			font-weight: 700;
		}
	}

	.goal-text {
		font-size: 30rpx;
		line-height: 1.5;
		font-weight: 700;
		color: $a3-text-main;
	}

	.compact-tags {
		margin-top: 24rpx;
	}

	.history-section {
		margin-top: 8rpx;
	}

	.section-header {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-bottom: 22rpx;

		.section-title {
			font-size: 36rpx;
			font-weight: 700;
			color: $a3-text-main;
		}

		.section-action {
			width: 58rpx;
			height: 58rpx;
			display: flex;
			align-items: center;
			justify-content: center;
		}
	}

	.stack-wrap {
		position: relative;
		height: 220rpx;
		margin-bottom: 20rpx;
	}

	.stack-card {
		position: absolute;
		left: 0;
		right: 0;
		border-radius: 28rpx;
		background-color: $a3-bg-card;
		box-shadow: 0 18rpx 40rpx rgba(0, 0, 0, 0.07);
		border: 2rpx solid $a3-border;
	}

	.stack-card-back {
		top: 34rpx;
		height: 150rpx;
		transform: scale(0.92);
		opacity: 0.55;
	}

	.stack-card-mid {
		top: 18rpx;
		height: 160rpx;
		transform: scale(0.96);
		opacity: 0.75;
	}

	.stack-card-front {
		top: 0;
		min-height: 170rpx;
		padding: 34rpx;
		display: flex;
		align-items: center;
		justify-content: space-between;
		box-sizing: border-box;
	}

	.stack-main {
		display: flex;
		flex-direction: column;

		.stack-title {
			font-size: 36rpx;
			font-weight: 700;
			color: $a3-text-main;
			margin-bottom: 12rpx;
		}

		.stack-meta {
			font-size: 26rpx;
			color: $a3-text-sub;
		}
	}

	.history-list {
		padding-bottom: 20rpx;
	}

	.history-card {
		margin-bottom: 0;
		box-shadow: 0 18rpx 40rpx rgba(0, 0, 0, 0.07);
	}

	.history-swipe-item {
		margin-bottom: 26rpx;
		border-radius: 28rpx;
		overflow: hidden;
	}

	.history-goal {
		font-size: 28rpx;
		line-height: 1.45;
		color: $a3-text-main;
		display: -webkit-box;
		-webkit-line-clamp: 2;
		-webkit-box-orient: vertical;
		overflow: hidden;
	}

	.tag-row {
		display: flex;
		flex-wrap: wrap;
		gap: 14rpx;
	}

	.tag {
		font-size: 22rpx;
		color: $a3-text-muted;
		background-color: $a3-bg-input;
		border-radius: 999rpx;
		padding: 10rpx 18rpx;
		line-height: 1.2;

		&.dark {
			color: $a3-text-inverse;
			background-color: $a3-primary;
		}
	}

	/* Page refresh: keep the existing data/actions and strengthen the visual hierarchy. */
	.page-container {
		position: relative;
		isolation: isolate;
		box-sizing: border-box;
		padding: 36rpx 40rpx 110rpx;
		background: transparent;
	}

	.page-header {
		align-items: flex-end;
		justify-content: space-between;
		gap: 28rpx;
		margin-bottom: 32rpx;
	}

	.page-kicker {
		display: flex;
		align-items: center;
		gap: 10rpx;
		margin-bottom: 12rpx;
		color: #4f8d85;
		font-size: 20rpx;
		font-weight: 700;
		letter-spacing: 2rpx;
	}

	.kicker-dot {
		width: 10rpx;
		height: 10rpx;
		border-radius: 50%;
		background: #45a18e;
		box-shadow: 0 0 0 6rpx rgba(69, 161, 142, 0.11);
	}

	.title-area .page-title {
		margin-bottom: 7rpx;
		font-size: 44rpx;
		line-height: 1.2;
		letter-spacing: -1rpx;
	}

	.title-area .page-subtitle {
		font-size: 22rpx;
		color: #8893a2;
	}

	.header-count {
		min-width: 100rpx;
		box-sizing: border-box;
		padding: 15rpx 17rpx;
		border: 2rpx solid rgba(67, 94, 122, 0.07);
		border-radius: 20rpx;
		background: rgba(255, 255, 255, 0.78);
		box-shadow: 0 8rpx 22rpx rgba(31, 53, 73, 0.055);
		text-align: center;
		flex-shrink: 0;
	}

	.header-count-value,
	.header-count-label {
		display: block;
	}

	.header-count-value {
		color: #1a1a1a;
		font-size: 30rpx;
		font-weight: 700;
		line-height: 1;
	}

	.header-count-label {
		margin-top: 6rpx;
		color: #8b96a4;
		font-size: 20rpx;
	}

	.profile-card {
		position: relative;
		overflow: hidden;
		padding: 30rpx;
		border: 2rpx solid rgba(67, 97, 123, 0.08);
		background: linear-gradient(150deg, #ffffff 0%, #fbfdff 57%, #f1f8f7 100%);
		box-shadow: 0 18rpx 46rpx rgba(27, 47, 66, 0.07);
		transition: transform 0.18s, box-shadow 0.18s;
	}

	.profile-card::before {
		content: '';
		position: absolute;
		top: -120rpx;
		right: -92rpx;
		width: 290rpx;
		height: 290rpx;
		border-radius: 50%;
		background: radial-gradient(circle, rgba(68, 158, 143, 0.12) 0%, rgba(78, 123, 203, 0.045) 46%, rgba(78, 123, 203, 0) 72%);
		pointer-events: none;
	}

	.profile-card.active {
		border-color: rgba(60, 151, 132, 0.2);
	}

	.profile-card:active,
	.profile-card--pressed {
		opacity: 1;
		transform: scale(0.985);
		box-shadow: 0 10rpx 30rpx rgba(27, 47, 66, 0.055);
	}

	.current-swipe-item {
		margin-bottom: 38rpx;
	}

	.card-top {
		position: relative;
		z-index: 1;
		align-items: center;
		margin-bottom: 22rpx;
	}

	.card-eyebrow {
		display: block;
		margin-bottom: 8rpx;
		color: #6c9a90;
		font-size: 20rpx;
		font-weight: 700;
	}

	.card-eyebrow.history {
		color: #8d96a3;
	}

	.course-area .course-name {
		margin-bottom: 0;
		color: #1a1a1a;
		font-size: 40rpx;
		line-height: 1.25;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.status-pill {
		display: flex;
		align-items: center;
		gap: 8rpx;
		margin-left: 18rpx;
		padding: 9rpx 16rpx;
		background: #e7f6f0;
		box-shadow: inset 0 0 0 2rpx rgba(54, 154, 119, 0.06);
	}

	.status-dot {
		width: 9rpx;
		height: 9rpx;
		border-radius: 50%;
		background: #38a77b;
		box-shadow: 0 0 0 5rpx rgba(56, 167, 123, 0.1);
	}

	.status-pill .status-text {
		color: #318563;
		font-size: 20rpx;
		font-weight: 700;
	}

	.status-pill.muted {
		background: #f1f3f6;
		box-shadow: none;
	}

	.status-pill.muted .status-text {
		color: #7e8997;
	}

	.profile-meta-grid {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		padding: 18rpx 20rpx;
		border: 2rpx solid rgba(64, 87, 112, 0.06);
		border-radius: 20rpx;
		background: rgba(247, 249, 252, 0.9);
	}

	.profile-meta-item {
		flex: 1;
		min-width: 0;
		display: flex;
		align-items: center;
		gap: 12rpx;
	}

	.meta-icon {
		width: 46rpx;
		height: 46rpx;
		border-radius: 16rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.meta-icon.foundation {
		background: #eaf0ff;
	}

	.meta-icon.time {
		background: #fff0e6;
	}

	.meta-copy {
		min-width: 0;
	}

	.meta-label,
	.meta-value {
		display: block;
	}

	.meta-label {
		margin-bottom: 3rpx;
		color: #8a93a3;
		font-size: 20rpx;
	}

	.meta-value {
		color: #394653;
		font-size: 22rpx;
		font-weight: 700;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.meta-grid-divider {
		width: 2rpx;
		height: 48rpx;
		margin: 0 20rpx;
		background: #e4e8ee;
		flex-shrink: 0;
	}

	.goal-panel {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: flex-start;
		gap: 14rpx;
		margin-top: 16rpx;
		padding: 18rpx 20rpx;
		border-radius: 20rpx;
		background: linear-gradient(135deg, #eaf7f3 0%, #f3f9f7 100%);
	}

	.goal-panel-icon {
		width: 42rpx;
		height: 42rpx;
		border-radius: 12rpx;
		background: #ffffff;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		box-shadow: 0 4rpx 12rpx rgba(61, 153, 133, 0.08);
	}

	.goal-panel-copy {
		flex: 1;
		min-width: 0;
	}

	.goal-label {
		display: block;
		margin-bottom: 4rpx;
		color: #5e9589;
		font-size: 20rpx;
		font-weight: 700;
	}

	.goal-text {
		display: block;
		color: #31453f;
		font-size: 24rpx;
		font-weight: 700;
		line-height: 1.45;
	}

	.weak-section {
		position: relative;
		z-index: 1;
		margin-top: 19rpx;
		padding-top: 19rpx;
		border-top: 2rpx solid rgba(64, 87, 112, 0.07);
	}

	.weak-heading {
		display: flex;
		align-items: center;
		gap: 8rpx;
		margin-bottom: 13rpx;
		color: #80749f;
		font-size: 20rpx;
		font-weight: 700;
	}

	.compact-tags {
		margin-top: 0;
	}

	.tag {
		padding: 9rpx 16rpx;
		border: 2rpx solid rgba(128, 105, 184, 0.08);
		background: #f1edfa;
		color: #74639f;
		font-size: 22rpx;
		font-weight: 700;
	}

	.history-section {
		margin-top: 0;
	}

	.section-header {
		margin-bottom: 20rpx;
	}

	.section-heading-copy {
		display: flex;
		align-items: center;
		gap: 12rpx;
	}

	.section-header .section-title {
		font-size: 32rpx;
	}

	.section-count {
		min-width: 38rpx;
		height: 38rpx;
		box-sizing: border-box;
		padding: 0 10rpx;
		border-radius: 999rpx;
		background: #eaf0f7;
		color: #62778b;
		font-size: 20rpx;
		font-weight: 700;
		line-height: 38rpx;
		text-align: center;
	}

	.section-header .section-action {
		width: auto;
		height: 52rpx;
		box-sizing: border-box;
		padding: 0 15rpx;
		gap: 5rpx;
		border: 2rpx solid rgba(68, 90, 114, 0.06);
		border-radius: 999rpx;
		background: rgba(255, 255, 255, 0.72);
		color: #667085;
		font-size: 20rpx;
		font-weight: 700;
	}

	.empty-card {
		align-items: center;
		padding: 52rpx 38rpx;
		border: 2rpx solid rgba(67, 97, 123, 0.07);
		background: rgba(255, 255, 255, 0.82);
		text-align: center;
	}

	.empty-icon {
		width: 74rpx;
		height: 74rpx;
		margin-bottom: 20rpx;
		border-radius: 20rpx;
		background: #edf2f6;
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.stack-wrap {
		height: 214rpx;
	}

	.stack-card {
		border-color: rgba(67, 97, 123, 0.08);
		box-shadow: 0 16rpx 40rpx rgba(27, 47, 66, 0.065);
	}

	.stack-card-back {
		background: #e9eff4;
	}

	.stack-card-mid {
		background: #f3f6f9;
	}

	.stack-card-front {
		gap: 18rpx;
		padding: 30rpx;
		background: linear-gradient(145deg, #ffffff 0%, #f7faff 100%);
	}

	.stack-icon {
		width: 62rpx;
		height: 62rpx;
		border-radius: 20rpx;
		background: #eaf0ff;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.stack-main {
		flex: 1;
		min-width: 0;
	}

	.stack-main .stack-title {
		font-size: 32rpx;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.stack-main .stack-meta {
		font-size: 22rpx;
	}

	.history-card {
		border-color: rgba(67, 97, 123, 0.07);
		background: linear-gradient(150deg, #ffffff 0%, #fbfcfe 100%);
		box-shadow: 0 16rpx 40rpx rgba(27, 47, 66, 0.06);
	}

	.history-card::before {
		background: radial-gradient(circle, rgba(103, 125, 159, 0.08) 0%, rgba(103, 125, 159, 0) 70%);
	}

	.history-meta-row {
		position: relative;
		z-index: 1;
		display: flex;
		flex-wrap: wrap;
		gap: 10rpx;
		margin-top: -2rpx;
	}

	.history-meta-chip {
		display: flex;
		align-items: center;
		gap: 7rpx;
		padding: 8rpx 13rpx;
		border-radius: 999rpx;
		background: #f1f4f7;
		color: #667085;
		font-size: 20rpx;
	}

	.history-meta-chip.completion {
		background: #eaf6f1;
		color: #43856d;
		font-weight: 700;
	}

	.history-goal-panel {
		position: relative;
		z-index: 1;
		margin-top: 16rpx;
		padding: 17rpx 19rpx;
		border-radius: 20rpx;
		background: #f7f9fb;
	}

	.history-goal-label {
		display: block;
		margin-bottom: 5rpx;
		color: #929ca8;
		font-size: 20rpx;
	}

	.history-goal {
		color: #394653;
		font-size: 22rpx;
		font-weight: 700;
	}

	.current-swipe-item,
	.history-swipe-item {
		background: #ffffff;
	}

/* 电脑与平板：内容列居中 */
.custom-nav { @include a3-desktop-block($a3-reading-max); }
.page-header, .history-section { @include a3-desktop($a3-reading-max); }
</style>

<style scoped>
.other-active-tasks{margin:24rpx 0;color:#435672}.other-task-card{display:flex;align-items:center;justify-content:space-between;gap:16rpx;background:#ffffffdd;border-radius:24rpx;padding:26rpx;margin-top:18rpx}.other-task-card text{display:block;margin-bottom:8rpx}.other-task-card button{font-size:24rpx;flex-shrink:0;margin:0;background:#edf0fa;color:#555fa0}
</style>
