<template>
	<view v-if="detail?.blocks?.length" class="study-day-details">
		<button class="details-button" @click.stop="expanded = !expanded">
			{{ expanded ? '收起学习安排' : label }}
		</button>
		<view v-if="expanded" class="study-blocks">
            <text v-for="reason in detail.planningReasons || []" :key="reason">{{ reason }}</text>
            <MaterialSources :resources="detail.materialResources || []" />
			<text v-if="taskIndex === null">安排 {{ detail.plannedMinutes }} 分钟 · 缓冲 {{ detail.flexMinutes }} 分钟</text>
			<text v-if="detail.availableSlots">{{ detail.availableSlots }}</text>
			<view v-for="block in visibleBlocks" :key="block.startMinute" class="study-block">
				<text class="study-action">{{ block.action }} · {{ block.estimatedMinutes }} 分钟</text>
				<text v-for="criterion in block.completionCriteria" :key="criterion">{{ criterion }}</text>
				<StudyResource v-for="resource in block.resources" :key="resource.resourceId" :resource="resource" />
			</view>
		</view>
	</view>
</template>

<script setup>
	import { computed, ref, watch } from 'vue';
	import StudyResource from '@/components/StudyResource.vue';
    import MaterialSources from '@/components/MaterialSources.vue';

	const props = defineProps({
		detail: { type: Object, default: null },
		taskIndex: { type: Number, default: null },
		label: { type: String, default: '查看时间块' }
	});
	const expanded = ref(false);
	const visibleBlocks = computed(() => (props.detail?.blocks || []).filter(
		block => props.taskIndex === null || block.taskIndex === props.taskIndex
	));
	watch(() => [props.detail?.date, props.taskIndex], () => { expanded.value = false; });
</script>

<style scoped>
	.details-button {
		margin: 12rpx 0;
		padding: 5rpx 14rpx;
		width: fit-content;
		font-size: 24rpx;
		color: #245695;
		background: #edf5ff;
	}
	.study-blocks, .study-block {
		display: flex;
		flex-direction: column;
		gap: 8rpx;
		min-width: 0;
		overflow-wrap: anywhere;
		font-size: 24rpx;
	}
	.study-block {
		border-left: 3rpx solid #bcd4f4;
		padding: 8rpx 12rpx;
	}
	.study-action {
		font-weight: 600;
	}
</style>
