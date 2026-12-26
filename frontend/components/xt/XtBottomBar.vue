<template>
	<view class="xt-bottom-bar" :class="{ 'xt-bottom-bar--hidden': hidden }">
		<view class="xt-bottom-bar__inner">
			<slot />
		</view>
	</view>
</template>

<script setup>
defineProps({
	spacer: { type: Boolean, default: true },
	hidden: { type: Boolean, default: false }
});
</script>

<style lang="scss" scoped>
.xt-bottom-bar {
	position: sticky;
	bottom: 0;
	margin-top: auto;
	width: 100%;
	z-index: 40;
	background-color: var(--chrome-bg, var(--paper));
	backdrop-filter: blur(12px);
	-webkit-backdrop-filter: blur(12px);
	border-top: 1px solid var(--line-soft);
	padding: 10px var(--gutter) calc(14px + env(safe-area-inset-bottom, 0px));
	box-sizing: border-box;
	transition: transform 200ms ease, opacity 200ms ease;
}

.xt-bottom-bar--hidden {
	transform: translateY(100%);
	opacity: 0;
	pointer-events: none;
}

.xt-bottom-bar__inner {
	max-width: var(--reading-max);
	margin: 0 auto;
	display: flex;
	align-items: center;
	gap: 12px;
}
</style>
