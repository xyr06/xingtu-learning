<template>
	<view class="app-copyright" :class="{ compact }" aria-label="版权信息">
		<text>© 2026 星图系统团队</text>
	</view>
</template>

<script setup>
defineProps({
	compact: {
		type: Boolean,
		default: false
	}
});
</script>

<style scoped>
.app-copyright {
	width: 100%;
	margin-top: auto;
	padding-top: 56rpx;
	flex-shrink: 0;
	color: #8994a3;
	font-size: 22rpx;
	line-height: 1.7;
	text-align: center;
}

.app-copyright.compact {
	margin-top: 8rpx;
	padding-top: 0;
}
</style>
