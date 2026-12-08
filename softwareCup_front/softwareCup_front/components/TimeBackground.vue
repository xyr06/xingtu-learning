<template>
	<view class="time-background" :class="timeTheme" aria-hidden="true">
		<view class="time-scene">
			<view class="scene-sun"></view>
			<view class="scene-moon"></view>
			<view class="scene-star star-1"></view>
			<view class="scene-star star-2"></view>
			<view class="scene-star star-3"></view>
			<view class="scene-star star-4"></view>
			<view class="scene-star star-5"></view>
			<view class="scene-cloud cloud-1"></view>
			<view class="scene-cloud cloud-2"></view>
			<view class="scene-horizon horizon-back"></view>
			<view class="scene-horizon horizon-front"></view>
			<view class="sport-track"></view>
			<image class="morning-runner" src="/static/time-background/runner.svg" mode="aspectFit"></image>
		</view>
	</view>
</template>

<script setup>
	import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

	const currentHour = ref(new Date().getHours());
	let refreshTimer = null;

	const timeTheme = computed(() => {
		const hour = currentHour.value;
		if (hour >= 5 && hour < 10) return 'time-morning';
		if (hour >= 10 && hour < 17) return 'time-noon';
		if (hour >= 17 && hour < 20) return 'time-evening';
		return 'time-night';
	});

	onMounted(() => {
		refreshTimer = setInterval(() => {
			currentHour.value = new Date().getHours();
		}, 60000);
	});

	onBeforeUnmount(() => {
		if (refreshTimer) clearInterval(refreshTimer);
	});
</script>

<style lang="scss" scoped>
	.time-background {
		position: absolute;
		z-index: -1;
		top: 0;
		right: 0;
		bottom: 0;
		left: 0;
		min-height: 100%;
		overflow: hidden;
		pointer-events: none;
		background: #f7f9fb;
		transition: background 0.8s ease;
	}

	.time-morning { background: linear-gradient(180deg, #fffaf2 0%, #f8fbf8 32%, #f5f8fa 70%); }
	.time-noon { background: linear-gradient(180deg, #f6fbff 0%, #fafcf8 34%, #f5f8fa 72%); }
	.time-evening { background: linear-gradient(180deg, #fff7f2 0%, #faf6f7 34%, #f5f7fa 72%); }
	.time-night { background: linear-gradient(180deg, #f2f5fb 0%, #f6f7fb 36%, #f5f7fa 72%); }

	.time-scene {
		position: absolute;
		left: 0;
		top: 0;
		width: 100%;
		height: 570rpx;
		overflow: hidden;
		-webkit-mask-image: linear-gradient(to bottom, #000 0%, #000 68%, transparent 100%);
		mask-image: linear-gradient(to bottom, #000 0%, #000 68%, transparent 100%);
	}

	.scene-sun, .scene-moon, .scene-star, .scene-cloud, .scene-horizon, .sport-track, .morning-runner { position: absolute; }

	.scene-sun {
		width: 112rpx;
		height: 112rpx;
		border-radius: 50%;
		transition: all 0.8s ease;
	}

	.time-morning .scene-sun {
		left: 54rpx;
		top: 132rpx;
		background: rgba(255, 190, 86, 0.16);
		box-shadow: 0 0 0 30rpx rgba(255, 203, 112, 0.07), 0 0 76rpx 36rpx rgba(255, 192, 95, 0.1);
	}

	.time-noon .scene-sun {
		right: 62rpx;
		top: 64rpx;
		background: rgba(255, 205, 74, 0.15);
		box-shadow: 0 0 0 34rpx rgba(255, 218, 114, 0.055), 0 0 86rpx 42rpx rgba(255, 214, 97, 0.08);
	}

	.time-evening .scene-sun {
		left: 50%;
		top: 190rpx;
		width: 134rpx;
		height: 134rpx;
		transform: translateX(-50%);
		background: rgba(240, 137, 90, 0.14);
		box-shadow: 0 0 74rpx 30rpx rgba(239, 145, 103, 0.09);
	}

	.time-night .scene-sun,
	.time-morning .scene-moon,
	.time-noon .scene-moon,
	.time-evening .scene-moon { display: none; }

	.scene-moon {
		right: 72rpx;
		top: 86rpx;
		width: 92rpx;
		height: 92rpx;
		border-radius: 50%;
		background: rgba(255, 252, 219, 0.44);
		box-shadow: 0 0 48rpx 15rpx rgba(225, 231, 252, 0.28);
	}

	.scene-moon::after {
		content: '';
		position: absolute;
		left: 25rpx;
		top: -8rpx;
		width: 82rpx;
		height: 82rpx;
		border-radius: 50%;
		background: #f2f5fb;
	}

	.scene-star {
		display: none;
		width: 6rpx;
		height: 6rpx;
		border-radius: 50%;
		background: rgba(126, 145, 190, 0.34);
		box-shadow: 0 0 12rpx rgba(137, 154, 194, 0.22);
	}

	.time-night .scene-star { display: block; animation: scene-twinkle 3.2s ease-in-out infinite; }
	.star-1 { left: 10%; top: 92rpx; }
	.star-2 { left: 29%; top: 148rpx; width: 4rpx; height: 4rpx; animation-delay: 0.7s !important; }
	.star-3 { left: 48%; top: 74rpx; animation-delay: 1.4s !important; }
	.star-4 { left: 68%; top: 186rpx; width: 5rpx; height: 5rpx; animation-delay: 2.1s !important; }
	.star-5 { right: 8%; top: 244rpx; animation-delay: 1s !important; }

	.scene-cloud {
		height: 24rpx;
		border-radius: 999rpx;
		background: rgba(255, 255, 255, 0.46);
		filter: blur(1rpx);
	}

	.scene-cloud::before, .scene-cloud::after {
		content: '';
		position: absolute;
		bottom: 0;
		border-radius: 50%;
		background: inherit;
	}

	.scene-cloud::before { left: 22%; width: 48rpx; height: 48rpx; }
	.scene-cloud::after { right: 18%; width: 66rpx; height: 66rpx; }
	.cloud-1 { width: 178rpx; left: 43%; top: 174rpx; }
	.cloud-2 { width: 138rpx; left: 12%; top: 282rpx; opacity: 0.72; }
	.time-night .scene-cloud { display: none; }
	.time-evening .scene-cloud { background: rgba(255, 229, 221, 0.32); }

	.scene-horizon { left: -8%; bottom: 30rpx; width: 116%; border-radius: 50% 50% 0 0; }
	.horizon-back { height: 174rpx; bottom: 8rpx; background: rgba(126, 184, 164, 0.055); transform: rotate(-3deg); }
	.horizon-front { height: 112rpx; left: -16%; width: 132%; background: rgba(105, 164, 146, 0.06); transform: rotate(2deg); }
	.time-evening .horizon-back { background: rgba(188, 137, 145, 0.055); }
	.time-evening .horizon-front { background: rgba(157, 130, 151, 0.06); }
	.time-night .horizon-back { background: rgba(105, 122, 165, 0.055); }
	.time-night .horizon-front { background: rgba(83, 105, 146, 0.06); }

	.sport-track, .morning-runner { display: none; }
	.time-morning .sport-track, .time-morning .morning-runner { display: block; }

	.sport-track {
		left: 34rpx;
		right: 34rpx;
		top: 270rpx;
		height: 2rpx;
		background: linear-gradient(90deg, transparent, rgba(80, 155, 143, 0.16), transparent);
		transform: rotate(-2deg);
	}

	.morning-runner {
		right: 112rpx;
		top: 152rpx;
		width: 76rpx;
		height: 116rpx;
		opacity: 0.18;
		transform: rotate(-4deg);
	}

	@keyframes scene-twinkle {
		0%, 100% { opacity: 0.34; transform: scale(0.8); }
		50% { opacity: 0.8; transform: scale(1.25); }
	}

	@media (prefers-reduced-motion: reduce) {
		.scene-star { animation: none !important; }
	}
</style>
