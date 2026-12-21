<template>
	<text v-if="!resource.courseId">{{ resource.title }}</text>
	<button v-else class="resource-button" :disabled="loading" @click.stop="open">{{ resource.title }}</button>
	<text v-if="resource.reason" class="resource-reason">{{ resource.reason }}</text>
	<view v-if="flow.length" class="resource-flow">
		<view v-for="(step, index) in flow" :key="step" class="flow-row">
			<text v-if="index" class="flow-arrow" aria-hidden="true">↓</text>
			<text class="flow-step">{{ step }}</text>
		</view>
	</view>
</template>

<script setup>
	import { ref, watch } from 'vue';
	import { getPlanningResourceApi } from '@/api/path.js';

	const props = defineProps({ resource: { type: Object, required: true } });
	const loading = ref(false);
	const flow = ref([]);
	watch(() => [props.resource.courseId, props.resource.resourceId, props.resource.variant], () => { flow.value = []; });
	const open = async () => {
		if (flow.value.length) {
			flow.value = [];
			return;
		}
		loading.value = true;
		try {
			const { data } = await getPlanningResourceApi({
				courseId: props.resource.courseId, resourceId: props.resource.resourceId,
				variant: props.resource.variant || 'TEXT_SUMMARY'
			});
			if (Array.isArray(data?.flow)) flow.value = data.flow;
			else if (data?.summary) uni.showModal({ title: data.title, content: data.summary, showCancel: false });
		} catch {
			// The request helper displays the service error.
		} finally {
			loading.value = false;
		}
	};
</script>

<style scoped>
	.resource-button {
		width: fit-content;
		max-width: 100%;
		margin: 0;
		padding: 4rpx 12rpx;
		color: #245695;
		background: #edf5ff;
		font-size: 24rpx;
		overflow-wrap: anywhere;
	}
	.resource-reason {
		color: #53667c;
		font-size: 22rpx;
	}
	.resource-flow, .flow-row {
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 6rpx;
		min-width: 0;
	}
	.flow-arrow {
		margin-left: 16rpx;
		color: #315d89;
	}
	.flow-step {
		padding: 8rpx 12rpx;
		border-radius: 8rpx;
		background: #eef5fd;
		color: #224e78;
	}
</style>
