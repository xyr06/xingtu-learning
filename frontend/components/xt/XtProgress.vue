<template>
	<view class="xt-progress" :style="{ height: `${height}px` }">
		<view class="xt-progress__fill" :style="{ width: `${clamped}%` }"></view>
	</view>
</template>

<script setup>
import { computed } from 'vue';

const props = defineProps({
	value: { type: Number, default: 0 },
	max: { type: Number, default: 100 },
	height: { type: Number, default: 5 }
});

const clamped = computed(() => {
	const m = Number(props.max) || 100;
	const v = Number(props.value) || 0;
	if (m <= 0) return 0;
	return Math.max(0, Math.min(100, Math.round((v / m) * 100)));
});
</script>

<style lang="scss" scoped>
.xt-progress {
	width: 100%;
	background-color: var(--track);
	border-radius: 3px;
	overflow: hidden;
}

.xt-progress__fill {
	height: 100%;
	background-color: var(--brand);
	border-radius: 3px;
	transition: width 220ms ease;
}
</style>
