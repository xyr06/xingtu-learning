<template>
	<view class="developer-page">
		<TimeBackground />
		<AppDialogHost />
		<view class="page-content">
			<view class="top-bar">
				<view class="nav-button" @click="goBack"><up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon></view>
				<text class="nav-title">开发者</text>
				<view class="nav-spacer"></view>
			</view>
			<view class="intro">
				<text class="eyebrow">DEVELOPER CONSOLE</text>
				<text class="heading">让学习服务按你的方式运行</text>
				<text class="subheading">管理连接与星图资料。修改地址无需登录。</text>
			</view>

			<section class="panel address-panel">
				<view class="section-head">
					<view class="section-icon server"><up-icon name="server-fill" size="22" color="#486eb0"></up-icon></view>
					<view class="section-copy"><text class="section-title">后端地址</text><text class="section-description">当前生效：{{ BASE_URL }}</text></view>
					<text class="status-tag" :class="connectionState">{{ connectionLabel }}</text>
				</view>
				<label class="field-label" for="backend-address">服务地址</label>
				<input id="backend-address" v-model="serverUrl" class="text-field" :placeholder="addressPlaceholder" :maxlength="500" />
				<text class="field-hint">{{ addressHint }}</text>
				<text class="default-address">默认：{{ DEFAULT_BASE_URL }}</text>
				<view class="button-row address-actions">
					<button class="button secondary" :loading="checking" :disabled="checking" @click="checkServer">测试连接</button>
					<button class="button ghost" @click="restoreDefault">恢复默认地址</button>
					<button class="button primary" @click="saveServer">保存并重新登录</button>
				</view>
				<text class="safety-note"><up-icon name="info-circle" size="14" color="#8a7151"></up-icon> 保存新地址会清理登录态与账号缓存，并转到登录页。</text>
			</section>

			<view class="feature-grid">
				<section class="panel feature-panel" hover-class="panel-pressed" @click="openMaterials">
					<view class="feature-top"><view class="section-icon material"><up-icon name="folder" size="23" color="#2f8f7f"></up-icon></view><up-icon name="arrow-right" size="18" color="#8a93a3"></up-icon></view>
					<text class="feature-title">星图资料库</text>
					<text class="feature-description">上传课程资料，跟踪抽取与索引；就绪后供星图检索。</text>
					<view class="feature-footer"><text>{{ isLoggedIn ? 'PDF / DOCX / TXT / Markdown' : '登录后使用' }}</text><text class="feature-link">管理资料</text></view>
				</section>

			</view>

			<view class="general-link" @click="goSettings"><up-icon name="setting" size="17" color="#667085"></up-icon><text>账号与通用设置</text><up-icon name="arrow-right" size="15" color="#8a93a3"></up-icon></view>
			<view v-if="fixtureMode" class="fixture-banner">开发态确定性样例 · 不会上传文件</view>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import AppDialogHost from '@/components/AppDialogHost.vue';
import { showAppModal } from '@/utils/appModal.js';
import { BASE_URL, DEFAULT_BASE_URL, RELATIVE_ADDRESS_ALLOWED, isDefaultBackendAddress, resolveBackendAddress, setBackendBaseUrl } from '@/config/runtime.js';
import { clearRequestCache } from '@/api/request.js';

const serverUrl = ref(BASE_URL);
const checking = ref(false);
const isLoggedIn = ref(false);
const fixtureMode = ref(false);
const connectionState = ref('idle');
const connectionLabel = computed(() => ({ idle: '未检测', testing: '检测中', online: '连接正常', offline: '连接失败', abnormal: '响应异常' }[connectionState.value]));
const addressPlaceholder = RELATIVE_ADDRESS_ALLOWED ? 'http://电脑局域网IP:8080 或 /api' : 'http://电脑局域网IP:8080';
const addressHint = RELATIVE_ADDRESS_ALLOWED ? 'H5 支持完整 http(s) 地址或同源路径 /api；App 仅支持完整地址。' : '请填写完整的 http(s) 地址，可使用 USB 调试转发或电脑局域网地址。';
const usingDefault = computed(() => isDefaultBackendAddress(serverUrl.value));

onLoad((options) => {
	// #ifdef H5
	fixtureMode.value = import.meta.env.DEV && options?.fixture === '1';
	// #endif
});
onShow(() => { isLoggedIn.value = Boolean(uni.getStorageSync('token')); serverUrl.value = BASE_URL; connectionState.value = 'idle'; });
const readAddress = () => {
	try { return resolveBackendAddress(serverUrl.value); }
	catch (error) { uni.showToast({ title: error.message, icon: 'none' }); return null; }
};
const checkServer = () => {
	const address = readAddress();
	if (!address || checking.value) return;
	checking.value = true; connectionState.value = 'testing';
	uni.request({ url: `${address}/health`, timeout: 10000,
		success: (response) => {
			const healthy = response.statusCode === 200 && response.data?.code === 200;
			connectionState.value = healthy ? 'online' : 'abnormal';
			uni.showToast({ title: healthy ? '服务连接正常' : '服务响应异常', icon: 'none' });
		},
		fail: () => { connectionState.value = 'offline'; uni.showToast({ title: '无法连接，请检查地址与网络', icon: 'none' }); },
		complete: () => { checking.value = false; }
	});
};
const restoreDefault = () => {
	if (usingDefault.value) { uni.showToast({ title: '当前已是默认地址', icon: 'none' }); return; }
	serverUrl.value = DEFAULT_BASE_URL; connectionState.value = 'idle';
	uni.showToast({ title: '已填入默认地址，请点击“保存并重新登录”', icon: 'none' });
};
const persistAddress = (address) => {
	try {
		setBackendBaseUrl(address); clearRequestCache();
		uni.reLaunch({ url: '/pages/login/login' });
	} catch (error) { uni.showToast({ title: error.message || '保存失败', icon: 'none' }); }
};
const saveServer = async () => {
	const address = readAddress();
	if (!address) return;
	if (!isLoggedIn.value) { persistAddress(address); return; }
	const result = await showAppModal({ title: '更换后端地址？', content: '将清除当前登录态、聊天恢复和账号缓存，其他账号数据不会迁移。', confirmText: '保存并重新登录', confirmColor: '#344a68' });
	if (result.confirm) persistAddress(address);
};
const suffix = () => fixtureMode.value ? '?fixture=1' : '';
const requireLogin = () => {
	if (isLoggedIn.value) return true;
	showAppModal({ title: '请先登录', content: '星图资料库按账号隔离，登录后即可使用。后端地址无需登录即可修改。', confirmText: '去登录', confirmColor: '#344a68' }).then(result => { if (result.confirm) uni.reLaunch({ url: '/pages/login/login' }); });
	return false;
};
const openMaterials = () => { if (requireLogin()) uni.navigateTo({ url: `/pages/profile/developer-materials${suffix()}` }); };
const goBack = () => uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/home/home' }) });
const goSettings = () => uni.navigateTo({ url: '/pages/profile/settings' });
</script>

<style lang="scss" scoped>
.developer-page { position: relative; isolation: isolate; min-height: 100vh; background: transparent; color: #1a1a1a; }
.page-content { position: relative; z-index: 1; width: 100%; max-width: 1120px; margin: 0 auto; padding: 0 40rpx 70rpx; box-sizing: border-box; }
.top-bar { min-height: 88rpx; padding-top: calc(var(--status-bar-height) + 10rpx); display: flex; align-items: center; justify-content: space-between; }
.nav-button, .nav-spacer { width: 68rpx; height: 68rpx; flex-shrink: 0; }
.nav-button { border-radius: 20rpx; background: rgba(255,255,255,.65); border: 1rpx solid rgba(55,78,104,.08); display: flex; align-items: center; justify-content: center; }
.nav-title { font-size: 32rpx; font-weight: 700; }
.intro { padding: 40rpx 4rpx 38rpx; display: flex; flex-direction: column; }
.eyebrow { font-size: 20rpx; color: #567199; letter-spacing: 4rpx; font-weight: 700; }
.heading { margin-top: 16rpx; font-size: 44rpx; line-height: 1.3; font-weight: 700; letter-spacing: -1rpx; }
.subheading { margin-top: 14rpx; color: var(--a3-text-muted); font-size: 26rpx; line-height: 1.6; }
.panel { border: 1rpx solid rgba(60,85,113,.08); border-radius: 28rpx; background: rgba(255,255,255,.92); box-shadow: 0 16rpx 42rpx rgba(40,61,82,.065); box-sizing: border-box; }
.address-panel { padding: 34rpx; }
.section-head { display: flex; align-items: center; gap: 20rpx; }
.section-icon { width: 72rpx; height: 72rpx; flex-shrink: 0; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; }
.section-icon.server { background: #edf3ff; }.section-icon.material { background: #e8f6f1; }.section-icon.model { background: #f1ebf8; }
.section-copy { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 6rpx; }
.section-title { font-size: 32rpx; font-weight: 700; }
.section-description { color: var(--a3-text-sub); font-size: 22rpx; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.status-tag { flex-shrink: 0; padding: 8rpx 14rpx; border-radius: 36rpx; font-size: 20rpx; color: var(--a3-text-muted); background: var(--a3-bg-hover); }
.status-tag.online { color: #237b63; background: #e5f5ed; }.status-tag.offline,.status-tag.abnormal { color: var(--a3-danger); background: var(--a3-danger-soft); }.status-tag.testing { color: #4f7df3; background: var(--a3-accent-soft); }
.field-label { display: block; margin: 32rpx 0 12rpx; font-size: 22rpx; color: var(--a3-text-muted); font-weight: 700; }
.text-field { width: 100%; height: 86rpx; padding: 0 24rpx; border: 1rpx solid var(--a3-border); border-radius: 20rpx; background: var(--a3-bg-input); box-sizing: border-box; font-size: 26rpx; color: var(--a3-text-main); }
.field-hint,.default-address { display: block; margin-top: 13rpx; font-size: 22rpx; line-height: 1.55; color: var(--a3-text-sub); }.default-address { color: #8a93a3; word-break: break-all; }
.button-row { display: flex; flex-wrap: wrap; gap: 16rpx; margin-top: 26rpx; }
.button { height: 76rpx; padding: 0 22rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; font-size: 24rpx; font-weight: 700; line-height: 1.2; }
.button::after { border: none; }.button.primary { background: var(--a3-primary); color: #fff; }.button.secondary { background: var(--a3-bg-hover); color: var(--a3-text-muted); }.button.ghost { background: var(--a3-bg-hover); color: var(--a3-text-muted); }
.address-actions .button { flex: 1; min-width: 185rpx; margin: 0; }
.address-actions .button.primary { flex-basis: 100%; }
.safety-note { display: flex; align-items: flex-start; gap: 8rpx; margin-top: 24rpx; font-size: 22rpx; color: #947b57; line-height: 1.5; }
.feature-grid { display: grid; grid-template-columns: 1fr; gap: 24rpx; margin-top: 24rpx; }
.feature-panel { padding: 32rpx; transition: transform .16s ease; }.panel-pressed { transform: scale(.99); }
.feature-top { display: flex; align-items: center; justify-content: space-between; }
.feature-title { display: block; margin-top: 28rpx; font-size: 36rpx; font-weight: 700; }.feature-description { display: block; margin-top: 13rpx; min-height: 74rpx; color: var(--a3-text-muted); font-size: 24rpx; line-height: 1.6; }
.feature-footer { display: flex; justify-content: space-between; gap: 12rpx; align-items: center; border-top: 1rpx solid var(--a3-border-light); margin-top: 24rpx; padding-top: 22rpx; color: var(--a3-text-sub); font-size: 20rpx; }.feature-link { color: var(--a3-text-main); font-weight: 700; white-space: nowrap; }
.general-link { display: flex; align-items: center; justify-content: center; gap: 12rpx; margin-top: 36rpx; color: var(--a3-text-muted); font-size: 24rpx; }
.fixture-banner { margin-top: 28rpx; padding: 20rpx; border-radius: 20rpx; background: #fff7e7; color: #966c31; font-size: 22rpx; text-align: center; }
@media (min-width: 768px) { .page-content { padding: 0 36px 48px; }.top-bar { padding-top: 22px; }.intro { padding: 34px 4px 30px; }.heading { font-size: 34px; }.feature-grid { grid-template-columns: repeat(2,minmax(0,1fr)); gap: 20px; margin-top: 20px; }.address-panel { padding: 30px; }.address-actions .button.primary { flex-basis: auto; }.feature-panel { padding: 28px; }.feature-description { min-height: 48px; }.button-row { max-width: 660px; }.button { cursor: pointer; } }
</style>
