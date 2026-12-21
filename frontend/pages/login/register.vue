<template>
	<view class="login-page">
		<TimeBackground />
		<view class="custom-nav">
			<view class="back-button" @click="handleBack">
				<up-icon name="arrow-left" size="22" color="var(--a3-text-main)"></up-icon>
			</view>
			<text class="nav-title">注册</text>
		</view>

		<view class="auth-content">
			<view class="header">
				<text class="title">欢迎加入 星图！</text>
				<text class="subtitle">采用智能多智能体引擎，为您开启个性化学习之门</text>
			</view>

			<view class="login-card">
			<up-form ref="formRef" :model="registerForm" :rules="rules">

				<up-form-item prop="mobile">
					<view class="input-wrapper">
						<up-input v-model="registerForm.mobile" placeholder="请输入手机号" border="none" fontSize="16px"
							prefixIcon="phone" prefixIconStyle="color: var(--a3-text-placeholder); font-size: 22px; margin-right: 10px;"
							customStyle="height: 56px; width: 100%;"></up-input>
					</view>
				</up-form-item>

				<up-form-item prop="password">
					<view class="input-wrapper">
						<up-input v-model="registerForm.password" :type="showPassword ? 'text' : 'password'"
							placeholder="设置密码 (不少于6位)" border="none" fontSize="16px" prefixIcon="lock"
							prefixIconStyle="color: var(--a3-text-placeholder); font-size: 22px; margin-right: 10px;"
							customStyle="height: 56px; width: 100%;">
						</up-input>
					</view>
				</up-form-item>

				<up-form-item prop="confirmPassword">
					<view class="input-wrapper">
						<up-input v-model="registerForm.confirmPassword"
							:type="showConfirmPassword ? 'text' : 'password'" placeholder="再次输入密码" border="none"
							fontSize="16px" prefixIcon="lock"
							prefixIconStyle="color: var(--a3-text-placeholder); font-size: 22px; margin-right: 10px;"
							customStyle="height: 56px; width: 100%;">
						</up-input>
					</view>
				</up-form-item>

			</up-form>

			<view class="action-area">
				<up-button color="var(--a3-primary)" text="立即注册" shape="circle" :loading="submitting"
					:disabled="submitting"
					customStyle="height: 54px; font-weight: 700; font-size: 18px; margin-top: 30px;"
					@click="handleRegister"></up-button>

				<view class="footer-links">
					<text class="link-text" @click="goToLogin">已有账号？返回登录</text>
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
		registerApi
	} from '@/api/user.js'; // 请确保你在 api/user.js 导出了这个函数
	import TimeBackground from '@/components/TimeBackground.vue';

	const formRef = ref(null);
	const showPassword = ref(false);
	const showConfirmPassword = ref(false);

	// 严格对齐接口 3.2.1 的请求体参数
	const registerForm = reactive({
		mobile: '',
		password: '',
		confirmPassword: ''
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
				message: '请设置密码',
				trigger: ['blur', 'change']
			},
			{
				min: 6,
				message: '密码不能少于6位',
				trigger: ['blur', 'change']
			}
		],
		confirmPassword: [{
				required: true,
				message: '请再次输入密码',
				trigger: ['blur', 'change']
			},
			{
				validator: (rule, value, callback) => {
					return value === registerForm.password;
				},
				message: '两次输入的密码不一致',
				trigger: ['blur', 'change']
			}
		]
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

	const submitting = ref(false);
	const connectionFailed = ref(false);

	// 注册逻辑：严格对齐接口 3.2 规范
	const handleRegister = () => {
		formRef.value.validate().then(async valid => {
			if (!valid || submitting.value) return;

			submitting.value = true;
			connectionFailed.value = false;
			try {
				const res = await registerApi({
					mobile: registerForm.mobile,
					password: registerForm.password,
					confirmPassword: registerForm.confirmPassword
				});

				if (res.code === 200) {
					uni.showToast({
						title: '注册成功',
						icon: 'success'
					});

					// 注册成功后，根据文档 3.2.2 建议，带着手机号跳回登录页方便回填
					setTimeout(() => {
						uni.redirectTo({
							url: `/pages/login/login?mobile=${encodeURIComponent(res.data?.mobile || registerForm.mobile)}`
						});
					}, 1200);
					return;
				}

				uni.showToast({
					title: res.message || '注册失败',
					icon: 'none'
				});
			} catch (error) {
				// 请求封装已弹出错误提示；无响应码说明后端不可达，显示可进入设置的提示条。
				if (!error?.code) connectionFailed.value = true;
			} finally {
				submitting.value = false;
			}
		});
	};

	const goToLogin = () => {
		uni.navigateBack(); // 直接返回上一页即是登录页
	};

	const goToServerSettings = () => {
		uni.navigateTo({
			url: '/pages/profile/developer'
		});
	};
</script>

<style lang="scss" scoped>
	/* 样式与 login.vue 完全保持一致 */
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
