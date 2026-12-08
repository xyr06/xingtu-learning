<template>
	<image v-if="source" class="chat-photo" :src="source" mode="widthFix" @click.stop="preview" />
	<button v-else-if="failed" class="photo-retry" @click.stop="retry++">原图加载失败，点击重试</button>
	<text v-else class="photo-status">正在加载原图</text>
</template>

<script setup>
import { ref, watch } from 'vue';
import { getChatPhotoPreviewApi } from '@/api/agent.js';

const props = defineProps({
	imageId: String,
	localPath: String,
	active: Boolean
});
const source = ref('');
const failed = ref(false);
const retry = ref(0);

function release(url) {
	// #ifdef H5
	if (url.startsWith('blob:')) URL.revokeObjectURL(url);
	// #endif
}

watch(() => [props.imageId, props.localPath, props.active, retry.value], async ([id, local, active], _, onCleanup) => {
	source.value = '';
	failed.value = false;
	if (!active) return;
	if (local) {
		source.value = local;
		return;
	}

	const token = uni.getStorageSync('token') || '';
	const controller = typeof AbortController === 'function' ? new AbortController() : null;
	let live = true;
	let previewUrl = '';
	onCleanup(() => {
		live = false;
		controller?.abort();
		release(previewUrl);
	});
	try {
		const url = await getChatPhotoPreviewApi(id, token, controller?.signal);
		if (!live || uni.getStorageSync('token') !== token) {
			release(url);
			return;
		}
		previewUrl = url;
		source.value = url;
	} catch (error) {
		if (live) failed.value = true;
	}
}, { immediate: true });

function preview() {
	if (source.value) uni.previewImage({ current: source.value, urls: [source.value] });
}
</script>

<style scoped>
.chat-photo {
	display: block;
	width: min(430rpx, calc(100vw - 190rpx));
	max-height: 560rpx;
	border-radius: 20rpx;
	background: #e9edf4;
}
.photo-status, .photo-retry {
	color: #4c5668;
	font-size: 24rpx;
}
.photo-retry {
	margin: 0;
	line-height: 2;
	background: transparent;
}
</style>
