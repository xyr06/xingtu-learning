<template>
	<view class="page-container a3-state-page">
		<TimeBackground />
		<view class="top-bar">
			<view class="back-button" @click="goBack">
				<up-icon name="arrow-left" size="20" color="#253348"></up-icon>
			</view>
			<text class="page-title">学习视频</text>
			<view class="top-placeholder"></view>
		</view>

		<AppLoadingState v-if="loading" title="正在加载视频" description="正在获取学习资源信息" />
		<view v-else-if="loadFailed" class="state-card">
			<up-icon name="warning" size="34" color="#8b6458"></up-icon>
			<text class="state-title">视频加载失败</text>
			<text class="state-desc">请检查网络后重新加载</text>
			<view class="retry-button" @click="loadResource">重新加载</view>
		</view>
		<template v-else>
			<view class="video-card">
				<video
					class="video-player"
					:src="playbackUrl"
					controls
					show-center-play-btn
					enable-play-gesture
					object-fit="contain"
					@error="handleVideoError"
				></video>
			</view>

			<view class="info-card">
				<view class="title-row">
					<text class="resource-title">{{ resource.title || '未命名学习视频' }}</text>
					<text class="format-pill">MP4</text>
				</view>
				<view class="meta-row">
					<view class="meta-item">
						<up-icon name="bookmark" size="14" color="#667085"></up-icon>
						<text>{{ resource.courseName || '未分类科目' }}</text>
					</view>
					<view class="meta-dot"></view>
					<view class="meta-item">
						<up-icon name="play-right" size="14" color="#667085"></up-icon>
						<text>学习视频</text>
					</view>
					<view class="meta-dot"></view>
					<text class="file-size">{{ formatFileSize(resource.fileSize) }}</text>
				</view>
				<view class="file-row">
					<text class="file-label">视频文件</text>
					<text class="file-name">{{ resource.fileName || 'video.mp4' }}</text>
				</view>
				<view class="download-button" :class="{ disabled: downloading }" hover-class="download-pressed" @click="downloadVideo">
					<up-icon :name="downloading ? 'reload' : 'download'" size="18" color="#ffffff"></up-icon>
					<text>{{ downloading ? `正在下载 ${downloadProgress}%` : '下载视频文件' }}</text>
				</view>
			</view>
		</template>
	</view>
</template>

<script setup>
import { ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { getLearningResourceDetailApi } from '@/api/library.js';
import { BASE_URL } from '@/api/request.js';
import AppLoadingState from '@/components/AppLoadingState.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const resourceId = ref('');
const resource = ref({});
const playbackUrl = ref('');
const loading = ref(true);
const loadFailed = ref(false);
const downloading = ref(false);
const downloadProgress = ref(0);
const compatibilityFallbackUsed = ref(false);

const normalizeMediaUrl = (value) => {
	const url = String(value || '').trim();
	if (!url) return '';
	if (/^(https?:|file:|blob:|_doc\/|_downloads\/)/i.test(url)) return url;
	if (url.startsWith('//')) return `https:${url}`;
	if (url.startsWith('/')) return `${BASE_URL}${url}`;
	return `https://${url.replace(/^\/+/, '')}`;
};

const loadResource = async () => {
	if (!resourceId.value) {
		loading.value = false;
		loadFailed.value = true;
		return;
	}
	loading.value = true;
	loadFailed.value = false;
	try {
		const result = await getLearningResourceDetailApi(resourceId.value);
		resource.value = result.data || {};
		playbackUrl.value = normalizeMediaUrl(resource.value.fileUrl);
		compatibilityFallbackUsed.value = false;
	} catch (error) {
		loadFailed.value = true;
	} finally {
		loading.value = false;
	}
};

const formatFileSize = (value) => {
	const bytes = Math.max(0, Number(value) || 0);
	if (!bytes) return '未知大小';
	if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
	return `${(bytes / 1024 / 1024).toFixed(bytes >= 100 * 1024 * 1024 ? 0 : 1)} MB`;
};

const handleVideoError = () => {
	const remoteUrl = normalizeMediaUrl(resource.value.fileUrl);
	// #ifdef APP-PLUS
	if (remoteUrl && !compatibilityFallbackUsed.value) {
		compatibilityFallbackUsed.value = true;
		uni.showLoading({ title: '正在切换兼容播放' });
		uni.downloadFile({
			url: remoteUrl,
			timeout: 120000,
			success: ({ statusCode, tempFilePath }) => {
				if (statusCode === 200 && tempFilePath) {
					playbackUrl.value = tempFilePath;
					uni.showToast({ title: '已切换兼容播放', icon: 'none' });
					return;
				}
				uni.showToast({ title: '视频下载失败，请检查资源地址', icon: 'none' });
			},
			fail: () => uni.showToast({ title: '视频暂时无法播放', icon: 'none' }),
			complete: () => uni.hideLoading()
		});
		return;
	}
	// #endif
	uni.showToast({ title: '视频暂时无法播放，请确认视频为 H.264 MP4', icon: 'none' });
};
const downloadVideo = async () => {
	const url = normalizeMediaUrl(resource.value.fileUrl);
	if (!url || downloading.value) {
		if (!url) uni.showToast({ title: '视频地址不存在', icon: 'none' });
		return;
	}
	downloading.value = true;
	downloadProgress.value = 0;
	// #ifdef H5
	try {
		const response = await fetch(url);
		if (!response.ok) throw new Error('download failed');
		const blob = await response.blob();
		const objectUrl = URL.createObjectURL(blob);
		const anchor = document.createElement('a');
		anchor.href = objectUrl;
		anchor.download = String(resource.value.fileName || '学习视频.mp4');
		anchor.rel = 'noopener';
		document.body.appendChild(anchor);
		anchor.click();
		anchor.remove();
		setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
		downloadProgress.value = 100;
		uni.showToast({ title: '已开始下载', icon: 'success' });
	} catch (error) {
		window.open(url, '_blank', 'noopener,noreferrer');
		uni.showToast({ title: '已打开视频，请使用浏览器保存', icon: 'none' });
	} finally {
		downloading.value = false;
	}
	return;
	// #endif
	const task = uni.downloadFile({
		url,
		success: ({ statusCode, tempFilePath }) => {
			if (statusCode !== 200 || !tempFilePath) {
				uni.showToast({ title: '视频下载失败', icon: 'none' });
				return;
			}
			uni.saveVideoToPhotosAlbum({
				filePath: tempFilePath,
				success: () => uni.showToast({ title: '视频已保存到相册', icon: 'success' }),
				fail: () => uni.saveFile({
					tempFilePath,
					success: () => uni.showToast({ title: '视频文件已保存', icon: 'success' }),
					fail: () => uni.showToast({ title: '保存失败，请检查存储权限', icon: 'none' })
				})
			});
		},
		fail: () => uni.showToast({ title: '视频下载失败', icon: 'none' }),
		complete: () => { downloading.value = false; }
	});
	task?.onProgressUpdate?.(({ progress }) => { downloadProgress.value = Number(progress) || 0; });
};
const goBack = () => uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/library/library' }) });

onLoad((options) => {
	resourceId.value = String(options?.resourceId || '').trim();
	loadResource();
});
</script>

<style lang="scss" scoped>
.page-container { position: relative; isolation: isolate; min-height: 100vh; padding: calc(22rpx + var(--status-bar-height)) 28rpx calc(80rpx + env(safe-area-inset-bottom)); box-sizing: border-box; background: transparent; }
.top-bar { height: 76rpx; display: flex; align-items: center; justify-content: space-between; margin-bottom: 26rpx; }
.back-button,.top-placeholder { width: 68rpx; height: 68rpx; }
.back-button { display: flex; align-items: center; justify-content: center; border-radius: 20rpx; background: rgba(255,255,255,.86); box-shadow: 0 10rpx 28rpx rgba(35,50,73,.08); }
.page-title { color: #202a37; font-size: 32rpx; font-weight: 700; }
.video-card { padding: 12rpx; border: 1rpx solid rgba(51,80,93,.08); border-radius: 28rpx; background: rgba(255,255,255,.92); box-shadow: 0 18rpx 48rpx rgba(34,50,72,.1); }
.video-player { display: block; width: 100%; height: 390rpx; border-radius: 20rpx; background: #111820; overflow: hidden; }
.info-card { margin-top: 24rpx; padding: 30rpx; border: 1rpx solid rgba(51,80,93,.07); border-radius: 28rpx; background: rgba(255,255,255,.92); box-shadow: 0 16rpx 42rpx rgba(34,50,72,.065); }
.title-row { display: flex; align-items: flex-start; gap: 18rpx; }
.resource-title { flex: 1; color: #202936; font-size: 36rpx; line-height: 1.42; font-weight: 700; }
.format-pill { flex-shrink: 0; padding: 7rpx 13rpx; border-radius: 12rpx; background: #2f9f75; color: #fff; font-size: 20rpx; line-height: 1; font-weight: 700; }
.meta-row { display: flex; align-items: center; flex-wrap: wrap; gap: 12rpx; margin-top: 24rpx; color: #667085; font-size: 22rpx; }
.meta-item { display: flex; align-items: center; gap: 7rpx; }
.meta-dot { width: 6rpx; height: 6rpx; border-radius: 50%; background: #c3cad3; }
.file-size { color: #667486; }
.file-row { display: flex; align-items: center; gap: 20rpx; margin-top: 28rpx; padding-top: 24rpx; border-top: 1rpx solid rgba(77,91,112,.09); }
.file-label { flex-shrink: 0; color: #8a949f; font-size: 22rpx; }
.file-name { min-width: 0; color: #4b5868; font-size: 22rpx; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.download-button { height: 84rpx; margin-top: 26rpx; display: flex; align-items: center; justify-content: center; gap: 10rpx; border-radius: 20rpx; background: linear-gradient(135deg, #278f70, #35aa7d); color: #fff; font-size: 26rpx; font-weight: 700; box-shadow: 0 14rpx 30rpx rgba(38,143,103,.2); transition: transform .16s ease, opacity .16s ease; }
.download-button.disabled { opacity: .62; pointer-events: none; }
.download-pressed { transform: scale(.985); }
.state-card { min-height: 430rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; border-radius: 28rpx; background: rgba(255,255,255,.88); }
.state-title { margin-top: 18rpx; color: #293440; font-size: 30rpx; font-weight: 700; }
.state-desc { margin-top: 10rpx; color: #87919e; font-size: 22rpx; }
.retry-button { margin-top: 24rpx; padding: 17rpx 30rpx; border-radius: 20rpx; background: #273343; color: #fff; font-size: 22rpx; font-weight: 700; }

/* 电脑与平板：内容列居中 */
.top-bar { @include a3-desktop-block($a3-reading-max); }
.video-card, .info-card, .state-card { @include a3-desktop($a3-reading-max); }
</style>
