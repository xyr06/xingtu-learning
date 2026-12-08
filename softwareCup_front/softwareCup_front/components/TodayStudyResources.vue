<template>
	<view class="today-resources">
		<button class="resource-link" @click="toggle">{{ expanded ? '收起今日学习资料' : '查看今日学习资料' }}</button>
		<template v-if="expanded">
			<text v-if="loading">正在加载学习资料</text>
			<text v-else-if="error">学习资料暂不可用。可重试或打开学习路径。</text>
			<text v-else-if="!entries.length">当前路径还没有已保存的学习资料。</text>
			<button v-if="!entries.length && !loading" class="resource-link" @click="$emit('open-path')">打开学习路径</button>
			<view v-for="entry in entries" :key="entry.bundleId">
				<button class="resource-link" @click="openBundle(entry)">
					{{ openedId === entry.bundleId ? '收起' : '打开' }}{{ entry.topic }}学习资料
				</button>
				<StudyBundlePreview v-if="openedId === entry.bundleId && bundle" :bundle="bundle" :bundle-id="entry.bundleId" />
			</view>
			<StudyVideoRecommendation :profile-id="profileId" />
		</template>
	</view>
</template>

<script setup>
	import { ref } from 'vue';
	import StudyBundlePreview from '@/components/StudyBundlePreview.vue';
	import StudyVideoRecommendation from '@/components/StudyVideoRecommendation.vue';
	import { getStudyResourceBundleApi, getStudyResourceBundlesApi } from '@/api/path.js';

	const props = defineProps({
		profileId: { type: String, required: true },
		knowledgePoint: { type: String, default: '' }
	});
	defineEmits(['open-path']);
	const expanded = ref(false);
	const loading = ref(false);
	const error = ref(false);
	const entries = ref([]);
	const openedId = ref('');
	const bundle = ref(null);
	const toggle = async () => {
		expanded.value = !expanded.value;
		if (!expanded.value || loading.value) return;
		openedId.value = '';
		bundle.value = null;
		loading.value = true;
		error.value = false;
		try {
			const { data } = await getStudyResourceBundlesApi(props.profileId);
			entries.value = (data || []).filter(row => row.status === 'AVAILABLE');
			const match = entries.value.find(row => row.topic === props.knowledgePoint);
			if (match) await openBundle(match);
		} catch {
			entries.value = [];
			error.value = true;
		} finally {
			loading.value = false;
		}
	};
	const openBundle = async entry => {
		const id = entry.bundleId;
		openedId.value = openedId.value === id ? '' : id;
		bundle.value = null;
		if (!openedId.value) return;
		try {
			const { data } = await getStudyResourceBundleApi(id);
			if (openedId.value === id) bundle.value = data;
		} catch {
			if (openedId.value === id) openedId.value = '';
		}
	};
</script>

<style scoped>
	.today-resources { display: grid; gap: 10rpx; margin: 16rpx 0; min-width: 0; color: #25415f; font-size: 24rpx; }
	.resource-link { margin: 0; padding: 6rpx 12rpx; color: #245695; background: #edf5ff; font-size: 26rpx; white-space: normal; }
</style>
