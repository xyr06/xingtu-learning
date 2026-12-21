<template>
	<view class="page-container">
		<TimeBackground />
		<AppDialogHost />
		<view class="top-bar">
			<view class="back" @click="goBack"><up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon></view>
			<text class="title">设置</text>
			<view class="back ghost"></view>
		</view>
		<view class="menu-group">
			<up-cell-group :border="false">
				<up-cell title="开发者" isLink :border="false" @click="goToDeveloper">
					<template #icon><view class="menu-icon developer"><up-icon name="server-fill" size="19" color="#5573a5"></up-icon></view></template>
				</up-cell>
				<up-cell title="关于星图系统" isLink :border="false" @click="goToAbout">
					<template #icon><view class="menu-icon about"><up-icon name="info-circle" size="19" color="#4776d9"></up-icon></view></template>
				</up-cell>
				<up-cell title="用户协议" isLink :border="false" @click="goToUserAgreement">
					<template #icon><view class="menu-icon agreement"><up-icon name="file-text" size="19" color="#8a63d2"></up-icon></view></template>
				</up-cell>
				<up-cell v-if="isLoggedIn" title="退出登录" isLink :border="false" @click="handleLogout">
					<template #icon><view class="menu-icon logout"><up-icon name="close-circle" size="19" color="#d85f68"></up-icon></view></template>
				</up-cell>
			</up-cell-group>
		</view>
		<text class="settings-note">后端服务地址已迁入「开发者」，未登录或后端不可达时也可修改。</text>
	</view>
</template>
<script setup>
import { ref } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import AppDialogHost from '@/components/AppDialogHost.vue';
import { showAppModal } from '@/utils/appModal.js';
import { resetAccountScopeState } from '@/utils/accountScope.js';
const goBack = () => uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/home/home' }) });
const goToDeveloper = () => uni.navigateTo({ url: '/pages/profile/developer' });
const goToAbout = () => uni.navigateTo({ url: '/pages/profile/about' });
const goToUserAgreement = () => uni.navigateTo({ url: '/pages/profile/user-agreement' });
const isLoggedIn = ref(false);
const syncLoginState = () => { isLoggedIn.value = Boolean(uni.getStorageSync('token')); };
onLoad(syncLoginState);
onShow(syncLoginState);
const handleLogout = () => {
	if (!isLoggedIn.value) return;
	showAppModal({ title: '提示', content: '确定要退出登录吗？', confirmColor: '#1a1a1a', success: (res) => {
		if (!res.confirm) return;
		const backendAddress = uni.getStorageSync('backendBaseUrl');
		uni.clearStorageSync();
		if (backendAddress) uni.setStorageSync('backendBaseUrl', backendAddress);
		// 退出登录 = 结束该账号的上下文：受保护题图缓存（blob URL）与请求缓存必须一起作废，
		// 否则同一页面会话里换账号登录后，旧账号的私人题图仍会从内存缓存里被直接取回。
		resetAccountScopeState();
		syncLoginState();
		uni.switchTab({ url: '/pages/home/home' });
	} });
};
</script>
<style lang="scss" scoped>
.page-container { position: relative; isolation: isolate; min-height: 100vh; background: transparent; }
.top-bar { height: 88rpx; padding: calc(var(--status-bar-height) + 8rpx) 28rpx 4rpx; box-sizing: content-box; display: flex; align-items: center; justify-content: space-between; position: relative; z-index: 10; @include a3-desktop-block($a3-reading-max); }
.back { width: 68rpx; height: 68rpx; border-radius: 20rpx; background: rgba(255,255,255,.54); border: 1rpx solid rgba(57,82,105,.07); box-shadow: 0 8rpx 22rpx rgba(36,55,73,.05); display: flex; align-items: center; justify-content: center; }.ghost { opacity: 0; }.title { font-size: 32rpx; font-weight: 700; color: $a3-text-main; }
.menu-group { margin: 24rpx 40rpx; padding: 10rpx 20rpx; background: #fff; border-radius: 28rpx; box-shadow: $a3-shadow-card; @include a3-desktop($a3-reading-max); }.menu-icon { width: 54rpx; height: 54rpx; margin-right: 8rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; border-radius: 16rpx; }.menu-icon.developer { background: #edf2fa; }.menu-icon.about { background: linear-gradient(135deg, #eaf1ff, #f2f6ff); }.menu-icon.agreement { background: linear-gradient(135deg, #f2ecfc, #f8f3ff); }.menu-icon.logout { background: linear-gradient(135deg, #fff0f1, #fff6f4); }.settings-note { display: block; margin: 26rpx 56rpx; text-align: center; color: $a3-text-sub; font-size: 22rpx; line-height: 1.6; @include a3-desktop($a3-reading-max); }
@media (min-width: 768px) { .menu-group { padding: 16rpx 20rpx; } }
</style>
