<template>
	<view class="app-loading-state" role="status">
		<view class="loading-balls" aria-hidden="true">
			<view class="loading-ball ball-one"></view>
			<view class="loading-ball ball-two"></view>
			<view class="loading-ball ball-three"></view>
			<view class="ball-shadow shadow-one"></view>
			<view class="ball-shadow shadow-two"></view>
			<view class="ball-shadow shadow-three"></view>
		</view>
		<text class="loading-title">{{ title }}</text>
		<text v-if="description" class="loading-description">{{ description }}</text>
	</view>
</template>

<script setup>
	defineProps({
		title: {
			type: String,
			default: '正在加载'
		},
		description: {
			type: String,
			default: ''
		}
	});
</script>

<style lang="scss" scoped>
	.app-loading-state {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		width: 100%;
		transform: translateY(-46rpx);
		text-align: center;
	}

	.loading-balls {
		position: relative;
		z-index: 1;
		width: 260rpx;
		height: 92rpx;
	}

	.loading-ball {
		position: absolute;
		left: 15%;
		top: 0;
		width: 28rpx;
		height: 28rpx;
		border-radius: 50%;
		background: #55c8ba;
		box-shadow: 0 5rpx 15rpx rgba(70, 168, 158, 0.2);
		transform-origin: 50%;
		animation: loading-ball-bounce 0.55s alternate infinite ease;
	}

	.ball-two {
		left: 45%;
		background: #6ea5e8;
		box-shadow: 0 5rpx 15rpx rgba(83, 137, 205, 0.2);
		animation-delay: 0.2s;
	}

	.ball-three {
		left: auto;
		right: 15%;
		background: #91d9cf;
		animation-delay: 0.3s;
	}

	.ball-shadow {
		position: absolute;
		z-index: -1;
		left: 15%;
		top: 86rpx;
		width: 28rpx;
		height: 6rpx;
		border-radius: 50%;
		background: rgba(59, 94, 124, 0.18);
		filter: blur(2rpx);
		transform-origin: 50%;
		animation: loading-ball-shadow 0.55s alternate infinite ease;
	}

	.shadow-two { left: 45%; animation-delay: 0.2s; }
	.shadow-three { left: auto; right: 15%; animation-delay: 0.3s; }

	.loading-title {
		display: block;
		margin-top: 34rpx;
		font-size: 30rpx;
		font-weight: 700;
		line-height: 1.35;
		color: #1a1a1a;
	}

	.loading-description {
		display: block;
		max-width: 520rpx;
		margin-top: 12rpx;
		font-size: 22rpx;
		line-height: 1.55;
		color: #8a93a3;
	}

	@keyframes loading-ball-bounce {
		0% {
			top: 72rpx;
			height: 8rpx;
			border-radius: 50rpx 50rpx 24rpx 24rpx;
			transform: scaleX(1.7);
		}
		40% {
			height: 28rpx;
			border-radius: 50%;
			transform: scaleX(1);
		}
		100% { top: 0; }
	}

	@keyframes loading-ball-shadow {
		0% { transform: scaleX(1.5); }
		40% { transform: scaleX(1); opacity: 0.7; }
		100% { transform: scaleX(0.2); opacity: 0.35; }
	}

	@media (prefers-reduced-motion: reduce) {
		.loading-ball,
		.ball-shadow { animation: none; }
		.loading-ball { top: 30rpx; }
	}
</style>
