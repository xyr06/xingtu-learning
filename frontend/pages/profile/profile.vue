<template>
	<view class="page-container a3-state-page">
		<TimeBackground />
		<view class="user-profile-card">
			<view class="avatar-wrap" :class="{ uploading: avatarUploading }" @click="selectAvatar">
				<image v-if="avatarDisplayUrl" class="avatar-image" :src="avatarDisplayUrl" mode="aspectFill"></image>
				<up-icon v-else name="account-fill" size="50" color="var(--a3-primary)"></up-icon>
				<view class="avatar-edit-badge">
					<up-icon :name="avatarUploading ? 'reload' : 'camera-fill'" size="13" color="#ffffff"></up-icon>
				</view>
			</view>
			<view class="profile-content">
				<view class="user-info" @click="goToPersonalInfo">
					<text class="name">{{ userProfile.nickname || '星图用户' }}</text>
					<text class="meta">{{ profileMetaText }}</text>
				</view>
				<view class="profile-arrow" @click="goToPersonalInfo">
					<up-icon name="arrow-right" size="18" color="var(--a3-text-sub)"></up-icon>
				</view>
			</view>
		</view>

		<view class="stats-row">
			<view class="stat-box glass-card">
				<text class="num">{{ profileCompletion }}<text class="unit">%</text></text>
				<text class="label">任务完善度</text>
			</view>
			<view class="stat-box glass-card">
				<text class="num">{{ learningDays }}<text class="unit">天</text></text>
				<text class="label">坚持学习</text>
			</view>
			<view class="stat-box glass-card">
				<text class="num">{{ totalStudyTime.value }}<text class="unit">{{ totalStudyTime.unit }}</text></text>
				<text class="label">累计投入</text>
			</view>
		</view>

		<view class="section-block">
			<text class="section-title">阶段任务</text>
			<view v-if="activeTasks.length" class="task-list">
				<view v-for="task in activeTasks" :key="task.taskId" class="task-card"
					hover-class="task-card--pressed" @click="goToTaskDetail(task)">
					<view class="task-card-head">
						<view class="task-main">
							<view class="task-kicker">
								<view class="status-pill">
									<view class="active-dot"></view>
									<text>进行中</text>
								</view>
							</view>
							<text class="course-name">{{ task.courseName || task.title || '待确认课程' }}</text>
						</view>
						<view class="task-arrow"><up-icon name="arrow-right" size="17" color="#49657e"></up-icon></view>
					</view>
					<view class="task-insight-row">
						<view class="insight-item">
							<view class="insight-icon foundation">
								<up-icon name="bookmark" size="15" color="#4f7df3"></up-icon>
							</view>
							<view class="insight-copy">
								<text class="insight-label">当前基础</text>
								<text class="insight-value">{{ task.foundationLevel || '未知' }}</text>
							</view>
						</view>
						<view class="insight-divider"></view>
						<view class="insight-item">
							<view class="insight-icon duration">
								<up-icon name="clock" size="15" color="#c9783d"></up-icon>
							</view>
							<view class="insight-copy">
								<text class="insight-label">累计投入</text>
								<text class="insight-value">{{ formatDuration(task.totalActualMinutes) }}</text>
							</view>
						</view>
					</view>
					<view class="task-goal">
						<view class="goal-icon"><up-icon name="pushpin" size="15" color="#3d9985"></up-icon></view>
						<view class="goal-copy">
							<text class="goal-label">阶段目标</text>
							<text class="goal-text">{{ task.learningGoal || '暂未生成阶段目标' }}</text>
						</view>
					</view>
				</view>
			</view>
			<view v-else class="empty-card glass-card">
				<up-icon name="chat" size="36" color="var(--a3-text-sub)"></up-icon>
				<text class="empty-title">还没有阶段任务</text>
				<text class="empty-desc">去星图聊天中构建画像并确认导入后，系统会创建阶段任务。</text>
				<up-button color="var(--a3-primary)" text="去创建任务" shape="circle"
					customStyle="height: 44px; margin-top: 24rpx;" @click="goToStarChat"></up-button>
			</view>
		</view>

		<view class="menu-group glass-card">
			<up-cell-group :border="false">
				<up-cell title="历史计划" isLink :border="false" :titleStyle="{fontWeight: '700'}" @click="goToProfileHistory">
					<template #icon>
						<view class="menu-icon history"><up-icon name="grid" size="17" color="#4f7df3"></up-icon></view>
					</template>
				</up-cell>
				<up-cell title="错题" isLink :border="false" :titleStyle="{fontWeight: '700'}" @click="goToMistakeBook">
					<template #icon>
						<view class="menu-icon mistake"><up-icon name="edit-pen" size="17" color="#de7d3e"></up-icon></view>
					</template>
				</up-cell>
				<up-cell title="笔记" isLink :border="false" :titleStyle="{fontWeight: '700'}" @click="goToStudyNotes">
					<template #icon>
						<view class="menu-icon note"><up-icon name="file-text" size="17" color="#8a63d2"></up-icon></view>
					</template>
				</up-cell>
				<up-cell title="资料库" isLink :border="false" :titleStyle="{fontWeight: '700'}" @click="goToMaterials">
					<template #icon>
						<view class="menu-icon materials"><up-icon name="folder" size="17" color="#2a85b8"></up-icon></view>
					</template>
				</up-cell>
				<up-cell title="开发者" isLink :border="false" :titleStyle="{fontWeight: '700'}" @click="goToDeveloper">
					<template #icon>
						<view class="menu-icon developer"><up-icon name="server-fill" size="17" color="#5573a5"></up-icon></view>
					</template>
				</up-cell>
				<up-cell title="设置" isLink :border="false" :titleStyle="{fontWeight: '700'}" @click="goToSettings">
					<template #icon>
						<view class="menu-icon settings"><up-icon name="setting" size="17" color="#359d87"></up-icon></view>
					</template>
				</up-cell>
			</up-cell-group>
		</view>
		<AppCopyright />
	</view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue';
import { onShow, onTabItemTap } from '@dcloudio/uni-app';
import { getUserProfileApi, uploadUserAvatarApi } from '@/api/user.js';
import { BASE_URL } from '@/api/request.js';
import { getStageTasksApi, getStudyStatsApi } from '@/api/task.js';
import { getAvatarVersion, markAvatarUpdated } from '@/utils/avatar.js';
import { buildPersonalProfile } from '@/utils/profileMock.js';
import AppCopyright from '@/components/AppCopyright.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const isLoggedIn = ref(false);
const userProfile = reactive(buildPersonalProfile());
const activeTasks = ref([]);
const studyStats = ref({ averageActualMinutes: 0, totalActualMinutes: 0, recordedDays: 0, learningDays: 0 });
const avatarUploading = ref(false);
const avatarVersion = ref(getAvatarVersion());
let isRedirectingToLogin = false;

const profileMetaText = computed(() => {
	const parts = [userProfile.schoolName || userProfile.school, userProfile.grade].filter(Boolean);
	return parts.length ? parts.join(' · ') : '资料待完善';
});
const learningDays = computed(() => Math.max(
	0,
	Number(studyStats.value.learningDays ?? studyStats.value.recordedDays) || 0
));
const totalStudyTime = computed(() => {
	const minutes = Math.max(0, Number(studyStats.value.totalActualMinutes) || 0);
	if (minutes < 60) {
		return { value: Math.round(minutes), unit: '分钟' };
	}
	const hours = Math.round((minutes / 60) * 10) / 10;
	return {
		value: Number.isInteger(hours) ? String(hours) : hours.toFixed(1),
		unit: '小时'
	};
});
const avatarDisplayUrl = computed(() => {
	const value = String(userProfile.avatar || '').trim();
	if (!value) return '';
	const baseUrl = /^(https?:)?\/\//i.test(value)
		? value
		: `${BASE_URL.replace(/\/$/, '')}${value.startsWith('/') ? value : `/${value}`}`;
	return avatarVersion.value ? `${baseUrl}${baseUrl.includes('?') ? '&' : '?'}v=${avatarVersion.value}` : baseUrl;
});
const profileCompletion = computed(() => {
	if (!activeTasks.value.length) return 35;
	const completed = activeTasks.value.filter(item => item.hasPath).length;
	return Math.round(((activeTasks.value.length + completed) / (activeTasks.value.length * 2)) * 100);
});

const formatDuration = (minutesValue) => {
	const minutes = Math.max(0, Number(minutesValue) || 0);
	if (!minutes) return '0m';
	const hours = Math.floor(minutes / 60);
	const rest = minutes % 60;
	return hours ? (rest ? `${hours}h${rest}m` : `${hours}h`) : `${rest}m`;
};

const applyUserProfile = (data) => {
	const nextProfile = buildPersonalProfile(data);
	Object.keys(nextProfile).forEach(key => { userProfile[key] = nextProfile[key]; });
};
const resetUserProfile = () => {
	isLoggedIn.value = false;
	userProfile.mobile = '';
	userProfile.nickname = '';
};
const goToLogin = () => {
	if (isRedirectingToLogin) return;
	isRedirectingToLogin = true;
	uni.reLaunch({ url: '/pages/login/login', complete: () => { isRedirectingToLogin = false; } });
};
const loadUserProfile = async () => {
	try {
		const res = await getUserProfileApi();
		if (res.code !== 200) throw new Error('profile failed');
		isLoggedIn.value = true;
		applyUserProfile(res.data || {});
	} catch (error) {
		resetUserProfile();
		// 只有请求层确认登录失效（401）并清除 token 后才跳转登录。
		// 后端暂时不可达时保留登录态，本页仍可进入「设置」修改服务地址。
		if (!uni.getStorageSync('token')) goToLogin();
	}
};
const loadStageTasks = async () => {
	try {
		const res = await getStageTasksApi({ purpose: 'active' });
		activeTasks.value = (res.data || []).slice(0, 3);
	} catch (error) {
		activeTasks.value = [];
	}
};
const loadStudyStats = async () => {
	try {
		const res = await getStudyStatsApi();
		studyStats.value = res.data || studyStats.value;
	} catch (error) {
		studyStats.value = { averageActualMinutes: 0, totalActualMinutes: 0, recordedDays: 0, learningDays: 0 };
	}
};

const selectAvatar = () => {
	if (avatarUploading.value) return;
	uni.chooseImage({
		count: 1,
		sizeType: ['compressed'],
		sourceType: ['album', 'camera'],
		success: async (result) => {
			const file = result.tempFiles?.[0];
			const filePath = result.tempFilePaths?.[0];
			if (!filePath) return;
			if (Number(file?.size || 0) > 8 * 1024 * 1024) {
				uni.showToast({ title: '头像图片不能超过 8MB', icon: 'none' });
				return;
			}
			avatarUploading.value = true;
			uni.showLoading({ title: '上传头像中...' });
			try {
				const response = await uploadUserAvatarApi(filePath);
				applyUserProfile(response.data || {});
				avatarVersion.value = markAvatarUpdated();
				uni.setStorageSync('personalProfile', JSON.parse(JSON.stringify(userProfile)));
				uni.hideLoading();
				uni.showToast({ title: '头像已更新', icon: 'success' });
			} catch (error) {
				uni.hideLoading();
				uni.showToast({ title: error?.message || '头像上传失败', icon: 'none' });
			} finally {
				avatarUploading.value = false;
			}
		}
	});
};

onShow(() => {
	if (!uni.getStorageSync('token')) {
		goToLogin();
		return;
	}
	avatarVersion.value = getAvatarVersion();
	loadUserProfile();
	loadStageTasks();
	loadStudyStats();
});
onTabItemTap(() => {
	if (!uni.getStorageSync('token')) {
		resetUserProfile();
		goToLogin();
	}
});

const goToStarChat = () => uni.switchTab({ url: '/pages/starchat/starchat' });
const goToPersonalInfo = () => uni.navigateTo({ url: '/pages/profile/personal-info' });
const goToTaskDetail = (task) => uni.navigateTo({ url: `/pages/profile/profile-detail?taskId=${task.taskId}` });
const goToProfileHistory = () => uni.navigateTo({ url: '/pages/profile/profile-history' });
const goToMistakeBook = () => uni.navigateTo({ url: '/pages/home/mistake-book' });
const goToStudyNotes = () => uni.navigateTo({ url: '/pages/home/study-notes' });
const goToMaterials = () => uni.navigateTo({ url: '/pages/profile/developer-materials' });
const goToDeveloper = () => uni.navigateTo({ url: '/pages/profile/developer' });
const goToSettings = () => uni.navigateTo({ url: '/pages/profile/settings' });
</script>

<style lang="scss" scoped>
.page-container { position: relative; isolation: isolate; display: flex; flex-direction: column; min-height: 100vh; overflow: hidden; background-color: transparent; padding: calc(60rpx + var(--status-bar-height)) 32rpx 100rpx; box-sizing: border-box; }
.glass-card { background-color: $a3-bg-card; border-radius: 28rpx; box-shadow: $a3-shadow-card; }
.user-profile-card { display: flex; align-items: center; margin-bottom: 48rpx; }
.avatar-wrap { position: relative; width: 130rpx; height: 130rpx; background-color: $a3-bg-input; border-radius: 50%; display: flex; align-items: center; justify-content: center; margin-right: 32rpx; border: 4rpx solid $a3-bg-card; box-shadow: 0 10rpx 20rpx rgba(0,0,0,.05); flex-shrink: 0; }
.avatar-wrap.uploading { opacity: .72; }
.avatar-image { width: 100%; height: 100%; border-radius: 50%; }
.avatar-edit-badge { position: absolute; right: -2rpx; bottom: 2rpx; width: 40rpx; height: 40rpx; display: flex; align-items: center; justify-content: center; border: 4rpx solid $a3-bg-page; border-radius: 50%; background: linear-gradient(135deg, #3ca99d, #438fd0); box-shadow: 0 6rpx 14rpx rgba(48,130,148,.22); }
.profile-content { flex: 1; display: flex; justify-content: space-between; align-items: center; min-width: 0; }
.user-info { flex: 1; display: flex; flex-direction: column; min-width: 0; }
.name { font-size: 44rpx; font-weight: 700; color: $a3-text-main; margin-bottom: 12rpx; }
.meta { font-size: 26rpx; color: $a3-text-sub; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 460rpx; }
.profile-arrow { width: 56rpx; height: 56rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.stats-row { display: flex; justify-content: space-between; margin-bottom: 44rpx; }
.stat-box { flex: 1; margin: 0 10rpx; padding: 30rpx 0; display: flex; flex-direction: column; align-items: center; justify-content: center; min-width: 0; }
.stat-box:first-child { margin-left: 0; }
.stat-box:last-child { margin-right: 0; }
.num { font-size: 40rpx; font-weight: 700; color: $a3-text-main; margin-bottom: 10rpx; white-space: nowrap; }
.unit { font-size: 24rpx; font-weight: normal; margin-left: 4rpx; }
.label { font-size: 24rpx; color: $a3-text-sub; }
.section-block { margin-bottom: 42rpx; }
/* 电脑与平板：内容列居中，时段背景仍铺满整屏 */
.user-profile-card, .stats-row, .section-block, .menu-group, .app-copyright { @include a3-desktop($a3-reading-max); }
.section-title { font-size: 36rpx; font-weight: 700; color: $a3-text-main; display: block; margin-bottom: 20rpx; }
.task-list { display: flex; flex-direction: column; gap: 22rpx; }
.task-card { position: relative; overflow: hidden; padding: 30rpx; background: linear-gradient(150deg, #ffffff 0%, #fbfcff 58%, #f5f9fc 100%); border: 2rpx solid rgba(72,98,128,.09); border-radius: 28rpx; box-shadow: 0 16rpx 42rpx rgba(22,38,58,.065); transition: transform .18s, box-shadow .18s; }
.task-card::before { content: ''; position: absolute; right: -96rpx; top: -118rpx; width: 270rpx; height: 270rpx; border-radius: 50%; background: radial-gradient(circle, rgba(82,139,167,.1) 0%, rgba(82,139,167,0) 70%); pointer-events: none; }
.task-card:active, .task-card--pressed { transform: scale(.985); box-shadow: 0 9rpx 28rpx rgba(22,38,58,.055); }
.task-card-head { position: relative; z-index: 1; display: flex; align-items: center; justify-content: space-between; gap: 24rpx; margin-bottom: 24rpx; }
.task-main { flex: 1; min-width: 0; }
.task-kicker { display: flex; align-items: center; gap: 12rpx; margin-bottom: 14rpx; font-size: 20rpx; font-weight: 700; }
.status-pill { display: inline-flex; align-items: center; padding: 7rpx 14rpx; border-radius: 999rpx; background: #eaf7f1; color: #2f946d; }
.active-dot { width: 10rpx; height: 10rpx; border-radius: 50%; background-color: #35ad7b; box-shadow: 0 0 0 5rpx rgba(53,173,123,.12); margin-right: 9rpx; }
.course-name { display: block; font-size: 36rpx; font-weight: 700; line-height: 1.25; color: #1a1a1a; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.task-arrow { width: 64rpx; height: 64rpx; margin-left: 12rpx; border: 2rpx solid rgba(73,101,126,.08); border-radius: 20rpx; background: rgba(244,247,250,.9); box-shadow: 0 6rpx 16rpx rgba(41,65,86,.06); display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.task-insight-row { position: relative; z-index: 1; display: flex; align-items: center; padding: 18rpx 20rpx; border: 2rpx solid rgba(67,88,115,.06); border-radius: 20rpx; background: rgba(247,249,252,.88); }
.insight-item { flex: 1; min-width: 0; display: flex; align-items: center; gap: 12rpx; }
.insight-icon { width: 46rpx; height: 46rpx; border-radius: 16rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.insight-icon.foundation { background: #eaf0ff; }
.insight-icon.duration { background: #fff0e6; }
.insight-copy { min-width: 0; }
.insight-label { display: block; margin-bottom: 3rpx; font-size: 20rpx; color: #8a93a3; }
.insight-value { display: block; font-size: 22rpx; font-weight: 700; color: #394653; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.insight-divider { width: 2rpx; height: 48rpx; margin: 0 20rpx; background: #e4e8ee; flex-shrink: 0; }
.task-goal { position: relative; z-index: 1; display: flex; align-items: flex-start; gap: 14rpx; margin-top: 16rpx; padding: 18rpx 20rpx; border-radius: 20rpx; background: linear-gradient(135deg, #edf8f5 0%, #f4f9f8 100%); }
.goal-icon { width: 42rpx; height: 42rpx; border-radius: 12rpx; background: #ffffff; display: flex; align-items: center; justify-content: center; flex-shrink: 0; box-shadow: 0 4rpx 12rpx rgba(61,153,133,.08); }
.goal-copy { flex: 1; min-width: 0; }
.goal-label { display: block; margin-bottom: 4rpx; font-size: 20rpx; font-weight: 700; color: #5e9589; line-height: 1.35; }
.goal-text { display: -webkit-box; overflow: hidden; color: #31453f; font-size: 22rpx; font-weight: 700; line-height: 1.45; -webkit-line-clamp: 1; -webkit-box-orient: vertical; }
.empty-card { padding: 44rpx 36rpx; display: flex; flex-direction: column; align-items: center; text-align: center; }
.empty-title { font-size: 32rpx; font-weight: 700; color: $a3-text-main; margin-top: 22rpx; }
.empty-desc { font-size: 26rpx; line-height: 1.55; color: $a3-text-sub; margin-top: 14rpx; }
.menu-group { padding: 10rpx 20rpx; }
.menu-icon { width: 52rpx; height: 52rpx; margin-right: 8rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; border-radius: 16rpx; }
.menu-icon.history { background: #edf2ff; }
.menu-icon.mistake { background: #fff1e8; }
.menu-icon.note { background: #f3edfc; }
.menu-icon.materials { background: #e8f4fb; }
.menu-icon.developer { background: #edf2fa; }
.menu-icon.settings { background: #e9f7f2; }
</style>
