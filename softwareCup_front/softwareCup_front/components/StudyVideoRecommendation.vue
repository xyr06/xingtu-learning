<template>
	<view v-if="recommendation" class="study-video">
		<template v-if="recommendation.status === 'AVAILABLE'">
			<text class="video-note">同课已发布视频 · {{ recommendation.courseName }}</text>
			<button class="video-link" @click="openVideo">{{ recommendation.title }}</button>
		</template>
		<text v-else class="video-note">{{ recommendation.status === 'NO_MATCH' ? '当前课程暂无已发布视频' : '视频推荐暂不可用' }}</text>
	</view>
</template>

<script setup>
	import { ref, watch } from 'vue';
	import { getStudyVideoApi } from '@/api/path.js';

	const props = defineProps({ profileId: { type: String, required: true } });
	const recommendation = ref(null);
	watch(() => props.profileId, async (id, _, onCleanup) => {
		recommendation.value = null;
		if (!id) return;
		let active = true;
		onCleanup(() => { active = false; });
		try {
			const { data } = await getStudyVideoApi(id);
			if (active) recommendation.value = data;
		} catch {
			if (active) recommendation.value = { status: 'UNAVAILABLE' };
		}
	}, { immediate: true });
	const openVideo = () => uni.navigateTo({
		url: `/pages/library/video-detail?resourceId=${encodeURIComponent(recommendation.value.resourceId)}`
	});
</script>

<style scoped>
	.study-video { display: grid; gap: 8rpx; margin: 16rpx 0; min-width: 0; }
	.video-note { color: #53667c; font-size: 24rpx; overflow-wrap: anywhere; }
	.video-link { margin: 0; padding: 6rpx 12rpx; color: #245695; background: #edf5ff; font-size: 26rpx; white-space: normal; }
</style>
