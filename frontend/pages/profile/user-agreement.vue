<template>
	<view class="page-container">
		<TimeBackground />
		<view class="top-bar">
			<view class="back" @click="goBack"><up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon></view>
			<text class="title">用户协议</text>
			<view class="back ghost"></view>
		</view>

		<view class="agreement-card">
			<view class="agreement-head">
				<text class="agreement-title">星图系统用户协议</text>
				<text class="update-time">更新日期：2026年7月13日</text>
				<text class="effective-time">生效日期：2026年7月13日</text>
			</view>

			<view class="intro">欢迎使用星图系统。请您在注册、登录或使用本系统前认真阅读本协议。您开始使用星图系统，即表示您已理解并同意本协议的相关约定。</view>

			<view v-for="section in sections" :key="section.title" class="section">
				<text class="section-title">{{ section.title }}</text>
				<text v-for="(paragraph, index) in section.paragraphs" :key="index" class="paragraph">{{ paragraph }}</text>
			</view>

			<view class="agreement-footer">
				<view class="footer-line"></view>
				<text>星图系统团队</text>
			</view>
		</view>
	</view>
</template>

<script setup>
import TimeBackground from '@/components/TimeBackground.vue';

const goBack = () => uni.navigateBack();

const sections = [
	{
		title: '一、服务说明',
		paragraphs: [
			'1. 星图系统是一款面向高校学习场景的智能学习应用，为用户提供学习画像构建、个性化学习路径、智能答疑、学习资源推荐与生成、练习检测及学习效果追踪等服务。',
			'2. 部分服务由人工智能模型生成或辅助完成。受技术特性影响，相关内容可能存在不准确、不完整或时效性不足的情况，仅供学习参考，不能替代教师指导、权威教材或专业意见。'
		]
	},
	{
		title: '二、账号注册与使用',
		paragraphs: [
			'1. 您应使用真实、合法、有效的信息注册账号，并妥善保管账号与登录凭证。因您主动泄露、转让账号或保管不当造成的损失，由您自行承担。',
			'2. 您不得冒用他人身份，不得利用本系统从事违法违规活动，也不得以任何方式干扰系统正常运行、绕过安全措施或批量获取系统数据。',
			'3. 如发现账号存在异常使用或安全风险，请及时停止使用并联系系统维护人员。'
		]
	},
	{
		title: '三、用户行为规范',
		paragraphs: [
			'1. 您上传、输入或发布的文字、图片、文档等内容应来源合法，不得侵犯他人的著作权、隐私权、名誉权及其他合法权益。',
			'2. 禁止发布违法、有害、虚假、侮辱、歧视、暴力或其他不适宜内容；禁止利用本系统实施作弊、代写、侵入系统或传播恶意程序等行为。',
			'3. 对违反本协议或法律法规的行为，系统有权视情况采取提示、限制功能、暂停或终止服务等措施。'
		]
	},
	{
		title: '四、数据与隐私保护',
		paragraphs: [
			'1. 为提供个性化学习服务，系统可能处理您的账号资料、学习目标、对话内容、学习记录、练习结果、收藏及上传资源等必要信息。',
			'2. 上述信息主要用于身份验证、学习画像分析、路径规划、资源推荐、服务优化和安全保障。我们将采取合理措施保护数据安全，不会将您的个人信息用于与本服务无关的目的。',
			'3. 请勿在对话或上传内容中提供身份证号码、银行卡信息、账号密码等不必要的敏感信息。'
		]
	},
	{
		title: '五、知识产权',
		paragraphs: [
			'1. 星图系统的软件界面、程序、标识及相关设计的知识产权归其合法权利人所有。未经许可，不得复制、修改、反向工程或用于商业传播。',
			'2. 您对自行上传的合法内容保留相应权利，并授权系统在提供和改进学习服务所必需的范围内处理该内容。人工智能生成内容的使用还应遵守法律法规及所引用资料的许可要求。'
		]
	},
	{
		title: '六、服务变更与免责说明',
		paragraphs: [
			'1. 系统可能因维护升级、网络故障、第三方服务调整或不可抗力而暂停或变更部分服务，我们会在合理范围内尽力保障服务连续性。',
			'2. 您应对人工智能生成的答案、学习计划和资源进行独立判断与必要核验。因用户不当使用、第三方原因或超出合理控制范围的情形造成的损失，系统在法律允许的范围内不承担责任。'
		]
	},
	{
		title: '七、协议更新与其他',
		paragraphs: [
			'1. 我们可能根据功能变化或法律法规要求更新本协议，并通过页面提示等合理方式告知。更新后的协议公布并生效后，您继续使用服务即视为接受更新内容。',
			'2. 本协议的订立、履行与解释适用中华人民共和国法律。如发生争议，双方应首先友好协商解决。'
		]
	}
];
</script>

<style lang="scss" scoped>
.page-container { position: relative; isolation: isolate; min-height: 100vh; background: transparent; padding-bottom: calc(64rpx + env(safe-area-inset-bottom)); box-sizing: border-box; }
.top-bar { height: 88rpx; padding: calc(var(--status-bar-height) + 8rpx) 28rpx 4rpx; box-sizing: content-box; display: flex; align-items: center; justify-content: space-between; background: transparent; position: relative; z-index: 10; @include a3-desktop-block($a3-reading-max); }
.back { width: 68rpx; height: 68rpx; border-radius: 20rpx; background: rgba(255,255,255,.54); border: 1rpx solid rgba(57,82,105,.07); box-shadow: 0 8rpx 22rpx rgba(36,55,73,.05); display: flex; align-items: center; justify-content: center; }
.ghost { opacity: 0; }
.title { font-size: 32rpx; font-weight: 700; color: $a3-text-main; }
.agreement-card { margin: 24rpx 40rpx 0; padding: 44rpx 36rpx 52rpx; background: $a3-bg-card; border-radius: 28rpx; box-shadow: $a3-shadow-card; @include a3-desktop($a3-reading-max); }
.agreement-head { display: flex; flex-direction: column; align-items: center; padding-bottom: 34rpx; border-bottom: 2rpx solid $a3-border; }
.agreement-title { font-size: 40rpx; line-height: 1.4; font-weight: 700; color: $a3-text-main; }
.update-time, .effective-time { margin-top: 12rpx; font-size: 22rpx; color: $a3-text-sub; }
.effective-time { margin-top: 4rpx; }
.intro { padding: 34rpx 0 8rpx; font-size: 28rpx; line-height: 1.85; color: $a3-text-muted; text-align: justify; }
.section { padding-top: 32rpx; }
.section-title { display: block; margin-bottom: 18rpx; font-size: 30rpx; line-height: 1.5; font-weight: 700; color: $a3-text-main; }
.paragraph { display: block; margin-top: 14rpx; font-size: 26rpx; line-height: 1.9; color: $a3-text-muted; text-align: justify; }
.agreement-footer { display: flex; flex-direction: column; align-items: center; margin-top: 48rpx; font-size: 22rpx; color: $a3-text-sub; }
.footer-line { width: 64rpx; height: 4rpx; margin-bottom: 20rpx; border-radius: 4rpx; background: $a3-text-main; }
</style>
