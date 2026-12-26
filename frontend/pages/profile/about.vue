<template>
	<view class="page-container">
		<TimeBackground />
		<view class="top-bar">
			<view class="back" @click="goBack"><up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon></view>
			<text class="title">关于星图系统</text>
			<view class="back ghost"></view>
		</view>

		<view class="hero">
			<view class="logo-wrap"><image class="logo" src="/static/app-icons/192x192.png" mode="aspectFit"></image></view>
			<text class="product-name">星图系统</text>
			<text class="slogan">让每一条学习路径，都因你而不同</text>
			<view class="version-pill">v{{ appVersion }}</view>
		</view>

		<view class="content-card intro-card">
			<text class="eyebrow">ABOUT STARMAP</text>
			<text class="card-title">懂你的个性化学习伙伴</text>
			<text class="card-copy">星图系统面向高校学习场景，以学习者为中心，通过大模型与多智能体协同技术，把分散的目标、资源和学习记录连接起来，为不同基础、节奏与偏好的学习者提供更清晰、更适合自己的学习方案。</text>
		</view>

		<view class="section-block">
			<text class="section-heading">我们能为你做什么</text>
			<view class="feature-grid">
				<view v-for="feature in features" :key="feature.title" class="feature-card">
					<view class="feature-icon"><up-icon :name="feature.icon" size="23" color="#1a1a1a"></up-icon></view>
					<text class="feature-title">{{ feature.title }}</text>
					<text class="feature-desc">{{ feature.description }}</text>
				</view>
			</view>
		</view>

		<view class="content-card vision-card">
			<view class="vision-mark">“</view>
			<text class="vision-copy">我们希望学习不再是一张统一的课表，而是一幅持续生长的个人星图：每一次提问、练习与复盘，都会让下一步更准确。</text>
			<text class="vision-sign">— 星图系统团队</text>
		</view>

		<view class="footer">
			<text>基于大模型的个性化资源生成与学习多智能体系统</text>
			<AppCopyright compact />
		</view>
	</view>
</template>

<script setup>
import { version as appVersion } from '../../package.json';
import AppCopyright from '@/components/AppCopyright.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const goBack = () => uni.navigateBack();

const features = [
	{ icon: 'account', title: '动态学习画像', description: '通过自然对话理解你的基础、目标、偏好与学习节奏，并随学习过程持续更新。' },
	{ icon: 'map', title: '个性化学习路径', description: '结合画像与阶段目标规划学习顺序，让每一步都有清晰方向和合适资源。' },
	{ icon: 'chat', title: '星图智能辅导', description: '支持文字交流与拍照答疑，在遇到问题时提供有针对性的讲解与引导。' },
	{ icon: 'file-text', title: '多类型学习资源', description: '汇集课程资料、题集、拓展阅读与个性化内容，帮助知识从理解走向应用。' },
	{ icon: 'checkmark-circle', title: '练习检测反馈', description: '通过针对性练习发现薄弱点，结合结果调整后续学习重点。' },
	{ icon: 'clock', title: '学习过程沉淀', description: '记录任务进度、投入时间、笔记与错题，让成长轨迹清晰可见。' }
];
</script>

<style lang="scss" scoped>
.page-container { position: relative; isolation: isolate; min-height: 100vh; background: transparent; padding-bottom: calc(70rpx + env(safe-area-inset-bottom)); box-sizing: border-box; }
.top-bar { height: 88rpx; padding: calc(var(--status-bar-height) + 8rpx) 28rpx 4rpx; box-sizing: content-box; display: flex; align-items: center; justify-content: space-between; background: transparent; position: relative; z-index: 10; @include a3-desktop-block($a3-reading-max); }
.back { width: 68rpx; height: 68rpx; border-radius: 20rpx; background: rgba(255,255,255,.54); border: 1rpx solid rgba(57,82,105,.07); box-shadow: 0 8rpx 22rpx rgba(36,55,73,.05); display: flex; align-items: center; justify-content: center; }
.ghost { opacity: 0; }
.title { font-size: 32rpx; font-weight: 700; color: $a3-text-main; }
.hero { padding: 48rpx 40rpx 58rpx; display: flex; flex-direction: column; align-items: center; text-align: center; }
.logo-wrap { width: 146rpx; height: 146rpx; display: flex; align-items: center; justify-content: center; overflow: hidden; background: #fff; border-radius: 36rpx; box-shadow: 0 18rpx 50rpx rgba(0,0,0,.09); }
.logo { width: 100%; height: 100%; border-radius: 36rpx; }
.product-name { margin-top: 26rpx; font-size: 44rpx; line-height: 1.3; font-weight: 700; letter-spacing: 3rpx; color: $a3-text-main; }
.slogan { margin-top: 12rpx; font-size: 24rpx; color: $a3-text-sub; }
.version-pill { margin-top: 22rpx; padding: 9rpx 22rpx; border: 2rpx solid $a3-border; border-radius: 999rpx; font-size: 20rpx; color: $a3-text-sub; background: rgba(255,255,255,.7); }
.content-card { margin: 0 40rpx; padding: 38rpx 36rpx; background: $a3-bg-card; border-radius: 28rpx; box-shadow: $a3-shadow-card; @include a3-desktop($a3-reading-max); }
.eyebrow { display: block; font-size: 20rpx; font-weight: 700; letter-spacing: 3rpx; color: $a3-text-sub; }
.card-title { display: block; margin-top: 14rpx; font-size: 36rpx; line-height: 1.45; font-weight: 700; color: $a3-text-main; }
.card-copy { display: block; margin-top: 22rpx; font-size: 26rpx; line-height: 1.85; color: $a3-text-muted; text-align: justify; }
.section-block { margin-top: 54rpx; padding: 0 40rpx; @include a3-desktop($a3-reading-max); }
.section-heading { display: block; margin-bottom: 24rpx; font-size: 32rpx; font-weight: 700; color: $a3-text-main; }
.feature-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 20rpx; }
.feature-card { min-height: 260rpx; padding: 28rpx 24rpx; display: flex; flex-direction: column; box-sizing: border-box; background: #fff; border-radius: 28rpx; box-shadow: $a3-shadow-card; }
.feature-icon { width: 68rpx; height: 68rpx; display: flex; align-items: center; justify-content: center; border-radius: 20rpx; background: $a3-bg-input; }
.feature-title { margin-top: 22rpx; font-size: 26rpx; line-height: 1.4; font-weight: 700; color: $a3-text-main; }
.feature-desc { margin-top: 12rpx; font-size: 22rpx; line-height: 1.65; color: $a3-text-sub; }
.vision-card { position: relative; margin-top: 54rpx; overflow: hidden; background: linear-gradient(135deg, #edf5fb 0%, #f7f3fb 100%); border: 2rpx solid rgba(92,126,158,.08); }
.vision-mark { position: absolute; right: 24rpx; top: -32rpx; font-size: 180rpx; line-height: 1; font-family: serif; color: rgba(67,99,130,.09); }
.vision-copy { position: relative; display: block; font-size: 28rpx; line-height: 1.85; font-weight: 700; color: $a3-text-main; }
.vision-sign { position: relative; display: block; margin-top: 24rpx; font-size: 22rpx; color: $a3-text-sub; text-align: right; }
.footer { padding: 58rpx 40rpx 0; display: flex; flex-direction: column; align-items: center; text-align: center; font-size: 22rpx; line-height: 1.7; color: $a3-text-sub; }
@media (min-width: 768px) { .feature-card { min-height: 200px; } }
</style>
