<template>
	<view class="xt-text-row" :class="{ 'xt-text-row--bordered': bordered }" role="button" @click="$emit('click')">
		<view class="xt-text-row__left">
			<text class="t-row xt-text-row__title">{{ title }}</text>
			<text v-if="subtitle" class="t-caption xt-text-row__sub">{{ subtitle }}</text>
		</view>
		<view class="xt-text-row__right">
			<text v-if="value" class="t-meta t-num xt-text-row__val">{{ value }}</text>
			<text v-if="showArrow" class="xt-text-row__chev">›</text>
		</view>
	</view>
</template>

<script setup>
defineProps({
	title: { type: String, default: '' },
	subtitle: { type: String, default: '' },
	value: { type: String, default: '' },
	showArrow: { type: Boolean, default: true },
	bordered: { type: Boolean, default: true }
});

defineEmits(['click']);
</script>

<style lang="scss" scoped>
.xt-text-row {
	min-height: 52px;
	padding: 12px 0;
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 12px;
	box-sizing: border-box;
	cursor: pointer;
	transition: opacity 100ms ease;
}

.xt-text-row:active {
	opacity: 0.7;
}

.xt-text-row--bordered {
	border-bottom: 1px solid var(--line-soft);
}

.xt-text-row__left {
	flex: 1;
	min-width: 0;
	display: flex;
	flex-direction: column;
	gap: 2px;
}

.xt-text-row__right {
	display: flex;
	align-items: center;
	gap: 6px;
	flex-shrink: 0;
}

.xt-text-row__chev {
	font-size: 18px;
	line-height: 1;
	color: var(--faint);
}
</style>
