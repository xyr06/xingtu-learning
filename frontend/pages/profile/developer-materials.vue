<template>
	<view class="materials-page">
		<TimeBackground /><AppDialogHost />
		<view class="page-content">
			<view class="top-bar"><view class="nav-button" @click="goBack"><up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon></view><text class="nav-title">星图资料库</text><view class="nav-button refresh" @click="refreshList"><up-icon name="reload" size="19" color="var(--a3-text-muted)"></up-icon></view></view>
			<view class="intro"><text class="heading">你的私有知识依据</text><text class="subheading">资料按账号隔离，仅用于星图知识点检索。索引就绪后才能被引用。</text></view>
			<view v-if="fixtureMode" class="fixture-banner">开发态样例 · 未连接资料服务，文件不会实际上传</view>

			<view v-if="!isLoggedIn" class="panel auth-panel"><view class="empty-icon"><up-icon name="lock" size="30" color="#4f7df3"></up-icon></view><text class="panel-title">登录后管理资料</text><text class="muted">资料与处理记录仅对当前账号可见。</text><button class="button primary" @click="goLogin">去登录</button><button class="button ghost" @click="goAddress">修改后端地址</button></view>
			<template v-else>
				<section class="panel upload-panel">
					<view class="upload-copy"><view class="upload-icon"><up-icon name="plus-circle" size="29" color="var(--a3-primary)"></up-icon></view><view><text class="panel-title">添加课程资料</text><text class="upload-description">PDF、PPTX、DOCX、TXT、Markdown、图片 · 单文件不超过 {{ maxFileSize }}</text></view></view>
					<text v-if="capabilities && !capabilities.ocrSupported" class="ocr-note">当前资料解析模型不支持 OCR。扫描版 PDF 请转换为可提取文本的文件；如需识别扫描件，请由部署者更换支持视觉的模型。</text>
					<button class="button upload-button" :loading="uploading" :disabled="uploading" @click="chooseMaterial">{{ uploading ? '正在上传' : '选择文件并上传' }}</button>
					<view v-if="uploadError" class="inline-error"><text>{{ uploadError }}</text><text class="retry-link" @click="chooseMaterial">重新选择</text></view>
				</section>

				<view class="list-heading"><view><text class="list-title">我的资料</text><text v-if="!loadError" class="list-count">{{ materials.length }} 份</text></view><text class="list-caption">刷新以获取处理状态</text></view>
				<view v-if="loading && !materials.length" class="panel state-panel"><up-icon name="reload" size="25" color="var(--a3-text-sub)"></up-icon><text class="muted">正在读取资料状态…</text></view>
				<view v-else-if="loadError" class="panel state-panel error-state"><view class="empty-icon error"><up-icon name="warning" size="29" color="var(--a3-danger)"></up-icon></view><text class="panel-title">资料服务暂不可用</text><text class="error-text">{{ loadError }}</text><button class="button primary" @click="refreshList">重试</button><button class="button ghost" @click="goAddress">检查后端地址</button></view>
				<view v-else-if="!materials.length" class="panel state-panel"><view class="empty-icon"><up-icon name="folder" size="31" color="var(--a3-text-sub)"></up-icon></view><text class="panel-title">还没有星图资料</text><text class="muted">上传第一份课程资料，处理后可用于星图答疑。</text><text class="empty-note">这里不是个人题集；题集、视频与练习仍在「知识库」。</text></view>
				<view v-else class="material-list">
					<section v-for="item in materials" :key="item.id" class="panel material-card" @click="openDetail(item)">
						<view class="card-head"><view class="file-icon" :class="item.fileType">{{ fileExtension(item) }}</view><view class="file-copy"><text class="file-title">{{ item.title || item.fileName }}</text><text class="file-meta">{{ item.fileName }} · {{ formatSize(item.byteSize) }}</text></view><text class="status-pill" :class="statusClass(item.status)">{{ statusText(item) }}</text></view>
						<text v-if="item.summary" class="summary">{{ item.summary }}</text>
						<text v-else-if="item.status === 'PROCESSING'" class="processing-note">正在抽取文本并建立索引，就绪前不会被星图引用。</text>
						<text v-else-if="item.status === 'FAILED'" class="failure-note">{{ item.failureMessage || failureText(item.failureCode) }}</text>
						<view class="card-footer"><text>版本 v{{ item.version || 1 }}<text v-if="item.courseName"> · {{ item.courseName }}</text></text><view class="card-actions"><text v-if="item.status === 'FAILED' && item.retryable !== false" class="retry-action" @click.stop="retryItem(item)">{{ retryingId === item.id ? '重试中…' : '重试' }}</text><view class="detail-action"><text class="detail-action-text">查看详情</text><up-icon name="arrow-right" size="13" color="var(--a3-text-main)"></up-icon></view></view></view>
					</section>
				</view>
			</template>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import AppDialogHost from '@/components/AppDialogHost.vue';
import { getMaterialCapabilities, listAgentMaterials, uploadAgentMaterial, retryAgentMaterial, isAuthenticationError, materialErrorText } from '@/api/developer.js';
import { fixtureCapabilities, fixtureMaterialList, fixtureMaterialUpload, fixtureMaterialRetry, fixtureAdvanceProcessing, fixtureUnavailable } from '@/api/developerFixture.js';

const fixtureMode = ref(false);
const fixtureFailure = ref(false);
const isLoggedIn = ref(false);
const materials = ref([]);
const capabilities = ref(null);
const loading = ref(false);
const uploading = ref(false);
const loadError = ref('');
const uploadError = ref('');
const retryingId = ref('');
const maxFileSize = computed(() => `${Math.floor(Number(capabilities.value?.maxBytes || 10485760) / 1024 / 1024)}MB`);
onLoad((options) => {
	// #ifdef H5
	fixtureMode.value = import.meta.env.DEV && options?.fixture === '1';
	fixtureFailure.value = fixtureMode.value && options?.scenario === 'unavailable';
	// #endif
});
onShow(() => { isLoggedIn.value = Boolean(uni.getStorageSync('token')); if (isLoggedIn.value) loadMaterials(); });
const normalizeList = (response) => { const data = response?.data; return Array.isArray(data) ? data : (data?.list || data?.records || []); };
const loadMaterials = async (advanceFixture = false) => {
	if (loading.value || !isLoggedIn.value) return;
	loading.value = true; loadError.value = '';
	try {
		if (fixtureFailure.value) await fixtureUnavailable();
		if (fixtureMode.value && advanceFixture) fixtureAdvanceProcessing();
		const [listResponse, capabilityResponse] = await Promise.all([
			fixtureMode.value ? fixtureMaterialList() : listAgentMaterials(),
			fixtureMode.value ? fixtureCapabilities() : getMaterialCapabilities().catch(() => null)
		]);
		materials.value = normalizeList(listResponse);
		capabilities.value = capabilityResponse?.data || capabilities.value;
	} catch (error) {
		loadError.value = materialErrorText(error);
		if (isAuthenticationError(error)) isLoggedIn.value = false;
	} finally { loading.value = false; }
};
const refreshList = () => { if (!isLoggedIn.value) { loadError.value = ''; return; } loadMaterials(true); };
const chooseMaterial = () => {
	if (uploading.value || !isLoggedIn.value) return;
	uploadError.value = '';
	// #ifdef H5
	const input = document.createElement('input');
	input.type = 'file'; input.accept = '.pdf,.pptx,.docx,.txt,.md,.markdown,.png,.jpg,.jpeg,.webp';
	input.onchange = async () => {
		const file = input.files?.[0];
		if (!file) return;
		const extension = file.name.split('.').pop()?.toLowerCase();
		if (!['pdf', 'pptx', 'docx', 'txt', 'md', 'markdown', 'png','jpg','jpeg','webp'].includes(extension)) { uploadError.value = '支持 PDF、PPTX、DOCX、TXT、Markdown 或图片文件。'; return; }
		if (!file.size || file.size > Number(capabilities.value?.maxBytes || 10485760)) { uploadError.value = `文件为空或超过 ${maxFileSize.value}，请重新选择。`; return; }
		uploading.value = true;
		try {
			const response = fixtureMode.value ? await fixtureMaterialUpload({ file }) : await uploadAgentMaterial({ file });
			uni.showToast({ title: response.data?.duplicate ? '相同资料已存在' : '上传成功，等待索引', icon: 'none' });
			await loadMaterials();
		} catch (error) { uploadError.value = materialErrorText(error); if (isAuthenticationError(error)) isLoggedIn.value = false; }
		finally { uploading.value = false; input.value = ''; }
	};
	input.click();
	return;
	// #endif
	uni.showToast({ title: 'App 文件选择尚未完成真机联调，请先使用 H5', icon: 'none' });
};
const statusText = (item) => item.status === 'READY' && item.indexReady === false ? '索引补建中'
	: ({ PROCESSING: '处理中', READY: '索引就绪', FAILED: '处理失败', SUPERSEDED: '已被替换', DELETED: '已删除' }[item.status] || '未知状态');
const statusClass = (status) => String(status || '').toLowerCase();
const fileExtension = (item) => String(item.fileType || item.fileName?.split('.').pop() || '文件').toUpperCase();
const formatSize = (bytes) => { const size = Number(bytes) || 0; return size >= 1024 * 1024 ? `${(size / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(size / 1024))} KB`; };
const failureText = (code) => ['OCR_REQUIRED', 'NO_TEXT_FOUND'].includes(code) ? '当前资料解析模型无法识别扫描件，请更换支持视觉的模型后重试。' : '处理未完成，可重试或重新上传文本文件。';
const retryItem = async (item) => {
	if (retryingId.value) return;
	retryingId.value = item.id;
	try {
		fixtureMode.value ? await fixtureMaterialRetry(item.id) : await retryAgentMaterial(item.id);
		uni.showToast({ title: '已重新提交处理', icon: 'none' }); await loadMaterials();
	} catch (error) { uni.showToast({ title: materialErrorText(error), icon: 'none' }); }
	finally { retryingId.value = ''; }
};
const openDetail = (item) => uni.navigateTo({ url: `/pages/profile/developer-material-detail?id=${encodeURIComponent(item.id)}${fixtureMode.value ? '&fixture=1' : ''}` });
const goBack = () => uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/profile' }) });
const goAddress = () => uni.navigateTo({ url: '/pages/profile/developer' });
const goLogin = () => uni.reLaunch({ url: '/pages/login/login' });
</script>

<style lang="scss" scoped>
.materials-page { position: relative; isolation: isolate; min-height: 100vh; background: transparent; color: #1a1a1a; }.page-content { position: relative; z-index: 1; width: 100%; max-width: 1040px; margin: 0 auto; padding: 0 40rpx 80rpx; box-sizing: border-box; }
.top-bar { min-height: 88rpx; padding-top: calc(var(--status-bar-height) + 10rpx); display: flex; align-items: center; justify-content: space-between; }.nav-button { width: 68rpx; height: 68rpx; border-radius: 20rpx; background: rgba(255,255,255,.65); border: 1rpx solid rgba(55,78,104,.08); display: flex; align-items: center; justify-content: center; }.nav-title { font-size: 32rpx; font-weight: 700; }.intro { display: flex; flex-direction: column; padding: 38rpx 4rpx 30rpx; }.heading { font-size: 40rpx; font-weight: 700; }.subheading { margin-top: 13rpx; color: var(--a3-text-muted); font-size: 24rpx; line-height: 1.6; }.fixture-banner { margin-bottom: 24rpx; padding: 18rpx 22rpx; background: #fff5e3; color: #936b34; border-radius: 20rpx; font-size: 22rpx; text-align: center; }
.panel { border: 1rpx solid rgba(60,85,113,.08); border-radius: 28rpx; background: rgba(255,255,255,.93); box-shadow: 0 14rpx 38rpx rgba(40,61,82,.055); box-sizing: border-box; }.upload-panel { padding: 30rpx; }.upload-copy { display: flex; align-items: center; gap: 20rpx; }.upload-icon { width: 76rpx; height: 76rpx; border-radius: 24rpx; background: #e7f5f0; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }.panel-title { display: block; font-size: 30rpx; font-weight: 700; }.upload-description { display: block; margin-top: 8rpx; color: var(--a3-text-sub); font-size: 20rpx; line-height: 1.5; }.ocr-note { display: block; margin-top: 20rpx; color: #8d7b62; font-size: 22rpx; line-height: 1.55; }
.button { height: 74rpx; padding: 0 26rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; font-size: 24rpx; font-weight: 700; }.button::after { border: none; }.button.primary { background: var(--a3-primary); color: #fff; }.button.ghost { background: var(--a3-bg-hover); color: var(--a3-text-muted); }.upload-button { width: 100%; margin-top: 24rpx; background: var(--a3-primary); color: #fff; }.inline-error { margin-top: 20rpx; padding: 18rpx; border-radius: 16rpx; background: var(--a3-danger-soft); color: var(--a3-danger); font-size: 22rpx; line-height: 1.5; display: flex; justify-content: space-between; gap: 16rpx; }.retry-link { flex-shrink: 0; text-decoration: underline; }
.list-heading { margin: 38rpx 4rpx 20rpx; display: flex; align-items: flex-end; justify-content: space-between; }.list-title { font-size: 32rpx; font-weight: 700; }.list-count { margin-left: 12rpx; color: var(--a3-text-sub); font-size: 22rpx; }.list-caption { color: #8a93a3; font-size: 20rpx; }.material-list { display: flex; flex-direction: column; gap: 22rpx; }.material-card { padding: 28rpx; }.card-head { display: flex; align-items: center; gap: 18rpx; }.file-icon { width: 66rpx; height: 72rpx; border-radius: 16rpx; display: flex; align-items: center; justify-content: center; background: #edf2fa; color: #4f7df3; font-size: 20rpx; font-weight: 700; flex-shrink: 0; }.file-icon.pdf { background: var(--a3-danger-soft); color: var(--a3-danger); }.file-icon.md,.file-icon.txt { background: #eaf5f0; color: #3d8270; }.file-copy { flex: 1; min-width: 0; }.file-title { display: block; font-size: 28rpx; font-weight: 700; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }.file-meta { display: block; margin-top: 8rpx; font-size: 20rpx; color: var(--a3-text-sub); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.status-pill { padding: 8rpx 13rpx; border-radius: 36rpx; font-size: 20rpx; white-space: nowrap; flex-shrink: 0; }.status-pill.ready { background: #e7f5ed; color: #2c8264; }.status-pill.processing { background: var(--a3-accent-soft); color: #4f7df3; }.status-pill.failed { background: var(--a3-danger-soft); color: var(--a3-danger); }.status-pill.superseded { background: #f0f1f3; color: var(--a3-text-sub); }.summary,.processing-note,.failure-note { display: block; margin: 22rpx 0 0 84rpx; color: var(--a3-text-muted); font-size: 22rpx; line-height: 1.65; }.processing-note { color: var(--a3-text-muted); }.failure-note { color: #ae6558; }.card-footer { margin-top: 24rpx; padding-top: 20rpx; border-top: 1rpx solid var(--a3-border-light); display: flex; justify-content: space-between; align-items: center; gap: 12rpx; color: var(--a3-text-sub); font-size: 20rpx; }.card-actions { display: flex; align-items: center; gap: 20rpx; }.retry-action { color: var(--a3-danger); font-weight: 700; }.detail-action { color: var(--a3-text-main); font-weight: 700; display: flex; align-items: center; gap: 5rpx; white-space: nowrap; flex-shrink: 0; }
.state-panel,.auth-panel { padding: 48rpx 34rpx; display: flex; flex-direction: column; align-items: center; text-align: center; gap: 20rpx; }.empty-icon { width: 88rpx; height: 88rpx; border-radius: 28rpx; display: flex; align-items: center; justify-content: center; background: #edf3f7; }.empty-icon.error { background: var(--a3-danger-soft); }.muted { color: #8a93a3; font-size: 22rpx; line-height: 1.6; }.state-panel .button,.auth-panel .button { width: 100%; margin: 0; }.error-text { color: var(--a3-danger); font-size: 22rpx; line-height: 1.6; word-break: break-word; }.empty-note { padding-top: 18rpx; border-top: 1rpx solid var(--a3-border-light); color: var(--a3-text-sub); font-size: 22rpx; line-height: 1.6; }
@media (min-width: 768px) { .page-content { padding: 0 36px 60px; }.top-bar { padding-top: 22px; }.intro { padding: 30px 4px 24px; }.heading { font-size: 32px; }.upload-panel { padding: 28px; }.material-list { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 18px; }.material-card { padding: 24px; }.summary,.processing-note,.failure-note { margin-left: 0; }.button { cursor: pointer; }.state-panel,.auth-panel { max-width: 560px; margin: 0 auto; } }
</style>
