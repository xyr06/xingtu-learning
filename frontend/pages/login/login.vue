<template>
	<view class="login-page">
		<TimeBackground />
		<view class="custom-nav">
			<view class="back-button" @click="handleBack">
				<up-icon name="arrow-left" size="22" color="var(--a3-text-main)"></up-icon>
			</view>
			<text class="nav-title">登录</text>
		</view>

		<view class="auth-content">
			<view class="header">
				<text class="title">欢迎回来</text>
				<text class="subtitle">登录以继续您的智能学习之旅</text>
			</view>

			<view class="login-card">
			<up-form ref="formRef" :model="loginForm" :rules="rules">
				<up-form-item prop="mobile">
					<view class="input-wrapper">
						<up-input v-model="loginForm.mobile" placeholder="请输入手机号" border="none" fontSize="16px"
							prefixIcon="phone" prefixIconStyle="color: var(--a3-text-placeholder); font-size: 22px; margin-right: 10px;"
							customStyle="height: 56px; width: 100%;"></up-input>
					</view>
				</up-form-item>

				<up-form-item prop="password">
					<view class="input-wrapper">
						<up-input v-model="loginForm.password" :type="showPassword ? 'text' : 'password'"
							placeholder="请输入密码" border="none" fontSize="16px" prefixIcon="lock"
							prefixIconStyle="color: var(--a3-text-placeholder); font-size: 22px; margin-right: 10px;"
							customStyle="height: 56px; width: 100%;">
						</up-input>
					</view>
				</up-form-item>
			</up-form>

			<view class="action-area">
				<up-button color="var(--a3-primary)" text="立即登录" shape="circle" :loading="submitting"
					:disabled="submitting"
					customStyle="height: 54px; font-weight: 700; font-size: 18px; margin-top: 30px;"
					@click="handleLogin"></up-button>

				<view v-if="connectionFailed" class="connect-notice">
					<text class="connect-notice-text">无法连接后端服务，请确认服务已启动，或检查服务地址。</text>
					<text class="connect-notice-action" @click="goToServerSettings">设置服务地址</text>
				</view>

				<view class="footer-links">
					<text class="link-text" @click="goToRegister">没有账号？点击注册</text>
					<text class="link-text muted" @click="goToServerSettings">后端服务地址</text>
				</view>
			</view>
			</view>
		</view>
	</view>
</template>

<script setup>
	import {
		ref,
		reactive
	} from 'vue';
	import {
		onLoad
	} from '@dcloudio/uni-app';

	import {
		loginApi
	} from '@/api/user.js';
	import TimeBackground from '@/components/TimeBackground.vue';
	import { clearChatHandoffs } from '@/utils/chatHandoff.js';
	import { startLoginSession } from '@/utils/chatRecovery.js';
	import { resetAccountScopeState } from '@/utils/accountScope.js';

	const formRef = ref(null);
	const submitting = ref(false);

	// 控制密码明文/密文的开关
	const showPassword = ref(false);

	// 严格对齐接口 3.1.1 的请求体参数
	const loginForm = reactive({
		mobile: '',
		password: ''
	});

	onLoad((options) => {
		if (options?.mobile) {
			loginForm.mobile = decodeURIComponent(options.mobile);
		}
	});

	// 校验规则
	const rules = {
		mobile: [{
				required: true,
				message: '请输入手机号',
				trigger: ['blur', 'change']
			},
			{
				pattern: /^1[3-9]\d{9}$/,
				message: '手机号格式不正确',
				trigger: ['blur', 'change']
			}
		],
		password: [{
			required: true,
			message: '请输入密码',
			trigger: ['blur', 'change']
		}]
	};

	const handleBack = () => {
		const pages = getCurrentPages();
		if (pages.length > 1) {
			uni.navigateBack();
			return;
		}

		uni.switchTab({
			url: '/pages/home/home'
		});
	};

	// 登录逻辑
	const connectionFailed = ref(false);
	const handleLogin = () => {
		formRef.value.validate().then(async valid => {
			if (!valid || submitting.value) return;

			submitting.value = true;
			connectionFailed.value = false;
			try {
				const res = await loginApi(loginForm);

				if (res.code === 200) {
					uni.showToast({
						title: '登录成功',
						icon: 'success'
					});

					clearChatHandoffs();
					resetAccountScopeState();
					uni.setStorageSync('token', res.data.token);
					uni.setStorageSync('userId', res.data.userId);
					// 新的一次登录：此前保留的会话恢复状态、待办重试队列不再沿用。
					startLoginSession();

					setTimeout(() => {
						uni.reLaunch({
							url: '/pages/home/home'
						});
					}, 1000);
				} else {
					uni.showToast({
						title: res.message || '登录失败',
						icon: 'none'
					});
				}
			} catch (error) {
			// 请求封装已对带响应码的错误弹出提示；无响应码说明后端不可达，保留入口去修改服务地址。
			if (!error?.code) connectionFailed.value = true;
			} finally {
				submitting.value = false;
			}
		});
	};

	const goToRegister = () => {
		uni.navigateTo({
			url: '/pages/login/register'
		});
	};

	// 登录前也能修改后端地址：首次使用 App 或地址填错时不必先登录。
	const goToServerSettings = () => {
		uni.navigateTo({
			url: '/pages/profile/developer'
		});
	};
</script>

<style lang="scss" scoped>
	.login-page {
		min-height: 100vh;
		isolation: isolate;
		background-color: transparent;
		box-sizing: border-box;
		padding: calc(100rpx + var(--status-bar-height)) 50rpx 40rpx;
		display: flex;
		flex-direction: column;
		justify-content: center;
		position: relative;
	}

	.auth-content {
		position: relative;
		z-index: 1;
		width: 100%;
		transform: translateY(-3vh);
		@include a3-desktop(440px);
	}

	.custom-nav {
		position: fixed;
		top: 0;
		left: 0;
		right: 0;
		height: calc(88rpx + var(--status-bar-height));
		padding-top: var(--status-bar-height);
		box-sizing: border-box;
		background-color: transparent;
		display: flex;
		align-items: center;
		justify-content: center;
		z-index: 999;
	}

	.back-button {
		position: absolute;
		left: 24rpx;
		width: 64rpx;
		height: 64rpx;
		display: flex;
		align-items: center;
		justify-content: center;

		&:active {
			opacity: 0.75;
		}
	}

	.nav-title {
		font-size: 32rpx;
		font-weight: 700;
		color: $a3-text-main;
	}

	.header {
		margin-top: 0;
		margin-bottom: 32rpx;

		.title {
			font-size: 52rpx;
			font-weight: 700;
			color: $a3-primary;
			display: block;
			margin-bottom: 12rpx;
			line-height: 1.2;
			white-space: nowrap;
		}

		.subtitle {
			display: block;
			font-size: 24rpx;
			color: $a3-text-sub;
			line-height: 1.4;
			letter-spacing: 1rpx;
			white-space: nowrap;
			overflow: hidden;
			text-overflow: ellipsis;
		}
	}

	.login-card {
		background-color: $a3-bg-card;
		padding: 50rpx 40rpx;
		border-radius: 36rpx;
		border: 1rpx solid $a3-border-light;
		box-shadow: $a3-shadow-card;
	}

	.input-wrapper {
		background-color: $a3-bg-input;
		border-radius: 28rpx;
		padding: 0 30rpx;
		margin-bottom: 16rpx;
		width: 100%;
		box-sizing: border-box;
		display: flex;
		align-items: center;
	}

	.action-area {
		margin-top: 20rpx;
	}

	.footer-links {
		margin-top: 50rpx;
		display: flex;
		justify-content: center;
		align-items: center;
		flex-wrap: wrap;
		gap: 8rpx 40rpx;
		text-align: center;

		.link-text {
			font-size: 28rpx;
			color: $a3-text-muted;
			text-decoration: none;
		}

		.link-text.muted {
			font-size: 24rpx;
			color: $a3-text-sub;
		}
	}

	.connect-notice {
		margin-top: 28rpx;
		padding: 20rpx 24rpx;
		border-radius: 20rpx;
		background-color: #fff4ef;
		display: flex;
		flex-direction: column;
		gap: 10rpx;

		.connect-notice-text {
			font-size: 24rpx;
			line-height: 1.6;
			color: #a8503f;
		}

		.connect-notice-action {
			font-size: 26rpx;
			font-weight: 700;
			color: #a8503f;
			text-decoration: underline;
		}
	}
</style>
