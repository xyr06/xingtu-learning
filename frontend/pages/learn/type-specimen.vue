<template>
	<XtPage>
		<view class="specimen-page">
			<view class="specimen-head">
				<text class="t-meta">星图字体与字号层级样板 · 开发验收用</text>
				<text class="t-display spec-display">普通最小二乘法</text>
				<text class="t-title spec-title">计量经济学 · 期末备考与回归解读</text>
				<text class="t-section spec-section">学习安排与章节标题（星图宋 19 / 28）</text>
			</view>

			<view class="xt-divider"></view>

			<view class="specimen-block">
				<text class="t-meta">核验测试字串（宋体标题）</text>
				<text class="t-title spec-test-serif">计量经济学、普通最小二乘法、β、收益率、−9074.674</text>
				<text class="t-section spec-rare">生僻字回退测试：龑䶮堃（缺字时回退系统宋体）</text>
			</view>

			<view class="xt-divider"></view>

			<view class="specimen-block">
				<text class="t-meta">界面黑体与正文层级</text>
				<text class="t-lead spec-lead">从散点图理解残差，独立计算回归系数，再用餐厅选址案例解读回归结果。</text>
				<text class="t-body spec-body">正文 17/29（系统黑体）：给定样本观测值，普通最小二乘法通过最小化残差平方和，寻找截距与斜率的最优线性无偏估计量（BLUE）。竞争对手系数为 −9074.674，收入系数为 1.287923。</text>
				<view class="row-demo">
					<text class="t-row spec-row">多元回归模型（列表行 16 / 24）</text>
					<text class="t-meta t-num spec-num">25 分</text>
				</view>
				<view class="row-demo row-demo--active">
					<text class="t-row t-row--active">当前进行单元（600 加粗）</text>
					<text class="t-meta t-num" style="color: var(--brand-press); font-weight: 600;">180 分</text>
				</view>
				<text class="t-action">顶栏与主操作（界面黑体 16 / 24 / 600）</text>
				<text class="t-meta">12 月 14 日  周一  /  第 4 天 · 已完成 2 / 6 单元</text>
				<text class="t-caption">课件原文 · 第 2 讲 · 普通最小二乘法 · P40</text>
				<text class="t-mono spec-mono">SSE = sum((y_i - (a + b * x_i))^2)  // −9074.674</text>
			</view>

			<view class="xt-divider"></view>

			<view class="specimen-block">
				<text class="t-meta">40 字超长课程名自然换行测试</text>
				<text class="t-title">应用计量经济学与微观面板数据因果推断综合专题研究及期末冲刺强化训练营第一阶段</text>
			</view>
		</view>
	</XtPage>
</template>

<script setup>
import XtPage from '@/components/xt/XtPage.vue';
</script>

<style lang="scss" scoped>
.specimen-page {
	padding: 24px var(--gutter) 48px;
	display: flex;
	flex-direction: column;
	gap: 20px;
}

.specimen-head,
.specimen-block {
	display: flex;
	flex-direction: column;
	gap: 10px;
}

.row-demo {
	display: flex;
	align-items: center;
	justify-content: space-between;
	min-height: 48px;
	padding: 0 12px;
}

.row-demo--active {
	background-color: var(--brand-soft);
	border-left: 3px solid var(--brand);
}
</style>
