<template>
	<view class="xt-state">
		<template v-if="kind === 'skeleton'">
			<view class="xt-skel xt-skel--meta"></view>
			<view class="xt-skel xt-skel--title"></view>
			<view class="xt-skel xt-skel--lead"></view>
			<view class="xt-skel xt-skel--lead xt-skel--short"></view>
			<view class="xt-skel-rows">
				<view v-for="n in 5" :key="n" class="xt-skel xt-skel--row"></view>
			</view>
		</template>

		<template v-else>
			<text class="t-section xt-state__title">{{ displayTitle }}</text>
			<text v-if="displayDesc" class="t-lead xt-state__desc">{{ displayDesc }}</text>
			<view class="xt-state__actions">
				<slot name="actions">
					<XtButton v-if="primaryLabel" variant="primary" :label="primaryLabel" @click="$emit('primary')" />
					<XtButton v-if="secondaryLabel" variant="text" :label="secondaryLabel" @click="$emit('secondary')" />
				</slot>
			</view>
		</template>
	</view>
</template>

<script setup>
import { computed } from 'vue';
import XtButton from './XtButton.vue';

const props = defineProps({
	kind: { type: String, default: 'empty' }, // skeleton | empty | error | forbidden | legacy-link
	title: { type: String, default: '' },
	desc: { type: String, default: '' },
	primaryLabel: { type: String, default: '' },
	secondaryLabel: { type: String, default: '' }
});

defineEmits(['primary', 'secondary']);

const DEFAULTS = {
	empty: { title: '暂无内容', desc: '当前还没有可展示的学习安排。' },
	error: { title: '内容暂时无法加载', desc: '网络或服务出现波动，你可以重试，已有输入不会被清空。' },
	forbidden: { title: '无权访问该内容', desc: '请确认已登录对应账号，或返回首页查看你的学习项目。' },
	'legacy-link': { title: '旧版链接已更新', desc: '该学习项已归并到最新学习目录，你可以打开所属学习日继续学习。' }
};

const displayTitle = computed(() => props.title || DEFAULTS[props.kind]?.title || '');
const displayDesc = computed(() => props.desc || DEFAULTS[props.kind]?.desc || '');
</script>

<style lang="scss" scoped>
.xt-state {
	padding: 36px var(--gutter);
	display: flex;
	flex-direction: column;
	gap: 12px;
}

.xt-state__title {
	color: var(--ink);
}

.xt-state__desc {
	color: var(--muted);
}

.xt-state__actions {
	margin-top: 12px;
	display: flex;
	flex-wrap: wrap;
	align-items: center;
	gap: 12px;
}

.xt-skel {
	background-color: var(--paper-sunk);
	border-radius: 6px;
}

.xt-skel--meta {
	width: 140px;
	height: 16px;
}

.xt-skel--title {
	width: 72%;
	height: 30px;
	margin-top: 4px;
}

.xt-skel--lead {
	width: 100%;
	height: 18px;
}

.xt-skel--short {
	width: 66%;
}

.xt-skel-rows {
	margin-top: 20px;
	display: flex;
	flex-direction: column;
	gap: 14px;
}

.xt-skel--row {
	width: 100%;
	height: 44px;
}
</style>
