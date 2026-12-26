<template>
	<view class="xt-topbar-wrap" :class="{ 'xt-topbar-wrap--sticky': sticky }">
		<view class="xt-topbar-status"></view>
		<view class="xt-topbar">
			<view v-if="showBack" class="xt-topbar__btn" role="button" aria-label="返回" @click="$emit('back')">
				<svg width="22" height="22" viewBox="0 0 24 24" fill="none" aria-hidden="true">
					<path d="M15 18L9 12L15 6" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
				</svg>
			</view>
			<view v-else class="xt-topbar__spacer"></view>

			<text class="xt-topbar__title t-action">{{ title }}</text>

			<view class="xt-topbar__right">
				<slot name="right">
					<view v-if="showMore" class="xt-topbar__btn" role="button" aria-label="更多" @click="$emit('more')">
						<svg width="22" height="22" viewBox="0 0 24 24" fill="none" aria-hidden="true">
							<circle cx="5" cy="12" r="1.7" fill="currentColor" />
							<circle cx="12" cy="12" r="1.7" fill="currentColor" />
							<circle cx="19" cy="12" r="1.7" fill="currentColor" />
						</svg>
					</view>
					<view v-else class="xt-topbar__spacer"></view>
				</slot>
			</view>
		</view>
	</view>
</template>

<script setup>
defineProps({
	title: { type: String, default: '' },
	showBack: { type: Boolean, default: true },
	showMore: { type: Boolean, default: false },
	sticky: { type: Boolean, default: true }
});

defineEmits(['back', 'more']);
</script>

<style lang="scss" scoped>
.xt-topbar-wrap {
	background-color: var(--chrome-bg, var(--paper));
	backdrop-filter: blur(12px);
	-webkit-backdrop-filter: blur(12px);
	width: 100%;
	box-sizing: border-box;
}

.xt-topbar-wrap--sticky {
	position: sticky;
	top: 0;
	z-index: 30;
}

.xt-topbar-status {
	height: var(--status-bar-height, 0px);
}

.xt-topbar {
	height: 48px;
	padding: 4px 14px;
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 8px;
	box-sizing: border-box;
}

.xt-topbar__btn {
	width: 36px;
	height: 36px;
	display: flex;
	align-items: center;
	justify-content: center;
	color: var(--ink);
	background-color: var(--chrome-btn-bg, rgba(255, 255, 255, 0.78));
	border: 1px solid var(--chrome-btn-border, rgba(32, 56, 48, 0.09));
	flex-shrink: 0;
	border-radius: 10px;
	box-sizing: border-box;
	transition: opacity 100ms ease, background-color 100ms ease, transform 100ms ease;
	cursor: pointer;
}

.xt-topbar__btn:active {
	background-color: var(--brand-soft);
	opacity: 0.85;
	transform: scale(0.96);
}

.xt-topbar__spacer {
	width: 36px;
	height: 36px;
	flex-shrink: 0;
}

.xt-topbar__title {
	flex: 1;
	min-width: 0;
	text-align: center;
	font-size: 16px;
	font-weight: 700;
	overflow: hidden;
	text-overflow: ellipsis;
	white-space: nowrap;
}

.xt-topbar__right {
	display: flex;
	align-items: center;
	justify-content: flex-end;
	min-width: 36px;
	flex-shrink: 0;
}
</style>
