<template>
	<view v-if="state.visible" class="app-dialog-mask" @touchmove.stop.prevent>
		<view class="app-dialog" @click.stop>
			<view class="dialog-icon" :class="{ danger: isDanger }">
				<up-icon :name="isDanger ? 'warning' : 'info-circle'" size="27"
					:color="isDanger ? '#c55348' : '#4b6489'"></up-icon>
			</view>
			<text class="dialog-title">{{ state.title }}</text>
			<text v-if="state.content" class="dialog-content">{{ state.content }}</text>
			<view class="dialog-actions" :class="{ single: !state.showCancel }">
				<view v-if="state.showCancel" class="dialog-button cancel" hover-class="dialog-button-pressed"
					@click="cancelAppModal">{{ state.cancelText }}</view>
				<view class="dialog-button confirm" :class="{ danger: isDanger }" :style="confirmStyle"
					hover-class="dialog-button-pressed" @click="confirmAppModal">{{ state.confirmText }}</view>
			</view>
		</view>
	</view>
</template>

<script setup>
import { computed } from 'vue';
import { appModalState as state, cancelAppModal, confirmAppModal } from '@/utils/appModal.js';

const isDanger = computed(() => {
	const value = String(state.confirmColor || '').toLowerCase();
	return /#(?:d9|d7|d0|c6|c5|b5|e5)|red|rgb\(\s*(?:1[8-9]\d|2\d\d)/.test(value)
		|| /删除|退出|离开|取消收藏/.test(`${state.title}${state.confirmText}`);
});
const confirmStyle = computed(() => ({
	background: isDanger.value ? '#c8564b' : (state.confirmColor || '#344a68')
}));
</script>

<style lang="scss" scoped>
.app-dialog-mask {
	position: fixed;
	z-index: 2147483000;
	inset: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	padding: 44rpx;
	box-sizing: border-box;
	background: rgba(18, 24, 33, .54);
	backdrop-filter: blur(8rpx);
	animation: dialog-mask-in .2s ease both;
}
.app-dialog {
	width: 100%;
	max-width: 570rpx;
	padding: 40rpx 34rpx 32rpx;
	box-sizing: border-box;
	border: 1rpx solid rgba(255,255,255,.8);
	border-radius: 28rpx;
	background: rgba(252,253,254,.98);
	box-shadow: 0 28rpx 90rpx rgba(15,24,38,.25);
	text-align: center;
	animation: dialog-card-in .22s cubic-bezier(.2,.8,.2,1) both;
}
.dialog-icon {
	width: 82rpx;
	height: 82rpx;
	margin: 0 auto;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 24rpx;
	background: linear-gradient(145deg, #eef3fa, #e5ecf6);
}
.dialog-icon.danger { background: linear-gradient(145deg, #fff1ef, #f9e5e2); }
.dialog-title { display: block; margin-top: 24rpx; color: #202936; font-size: 32rpx; font-weight: 700; line-height: 1.4; }
.dialog-content { display: block; margin-top: 13rpx; color: #778291; font-size: 24rpx; line-height: 1.65; word-break: break-word; }
.dialog-actions { display: flex; gap: 14rpx; margin-top: 30rpx; }
.dialog-button {
	height: 82rpx;
	flex: 1;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 20rpx;
	font-size: 26rpx;
	font-weight: 700;
	transition: transform .15s ease, opacity .15s ease;
}
.dialog-button.cancel { background: #edf0f4; color: #596575; }
.dialog-button.confirm { color: #fff; box-shadow: 0 11rpx 26rpx rgba(48,66,93,.18); }
.dialog-button.confirm.danger { box-shadow: 0 11rpx 26rpx rgba(173,62,51,.18); }
.dialog-actions.single .dialog-button { width: 100%; }
.dialog-button-pressed { transform: scale(.975); opacity: .88; }
@keyframes dialog-mask-in { from { opacity: 0; } }
@keyframes dialog-card-in { from { opacity: 0; transform: translateY(18rpx) scale(.96); } }
@media (prefers-reduced-motion: reduce) {
	.app-dialog-mask, .app-dialog { animation: none; }
}
</style>
