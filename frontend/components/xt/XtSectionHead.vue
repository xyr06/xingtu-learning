<template>
	<view class="xt-section-head">
		<text class="t-section xt-section-head__title">{{ title }}</text>
		<text v-if="note" class="t-meta xt-section-head__note">{{ note }}</text>
		<slot name="right" />
	</view>
</template>

<script setup>
defineProps({
	title: { type: String, default: '' },
	note: { type: String, default: '' }
});
</script>

<style lang="scss" scoped>
.xt-section-head {
	display: flex;
	align-items: baseline;
	justify-content: space-between;
	gap: 12px;
	padding: 0 var(--gutter);
}

.xt-section-head__title {
	flex: 1;
	min-width: 0;
}

.xt-section-head__note {
	flex-shrink: 0;
}
</style>
