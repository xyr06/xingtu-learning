<template>
	<view
		class="xt-btn"
		:class="[
			`xt-btn--${variant}`,
			{ 'xt-btn--block': block, 'xt-btn--disabled': disabled || loading }
		]"
		role="button"
		:aria-disabled="disabled || loading"
		@click="onTap"
	>
		<text v-if="loading" class="xt-btn__text">{{ loadingText || '处理中…' }}</text>
		<template v-else>
			<text class="xt-btn__text"><slot>{{ label }}</slot></text>
			<text v-if="arrow" class="xt-btn__arrow">→</text>
		</template>
	</view>
</template>

<script setup>
const props = defineProps({
	variant: { type: String, default: 'primary' }, // primary | secondary | text | danger
	label: { type: String, default: '' },
	arrow: { type: Boolean, default: false },
	block: { type: Boolean, default: false },
	loading: { type: Boolean, default: false },
	loadingText: { type: String, default: '' },
	disabled: { type: Boolean, default: false }
});

const emit = defineEmits(['click']);

function onTap() {
	if (props.disabled || props.loading) return;
	emit('click');
}
</script>

<style lang="scss" scoped>
.xt-btn {
	display: inline-flex;
	align-items: center;
	justify-content: center;
	gap: 8px;
	box-sizing: border-box;
	font-family: var(--font-ui);
	font-size: 16px;
	line-height: 24px;
	font-weight: 600;
	border-radius: var(--r-btn);
	padding: 0 18px;
	user-select: none;
	cursor: pointer;
	transition: transform 100ms ease, background-color 100ms ease, opacity 100ms ease;
}

.xt-btn--block {
	display: flex;
	width: 100%;
}

.xt-btn--primary {
	min-height: 50px;
	background-color: var(--brand);
	color: var(--on-brand);
}

.xt-btn--primary:active {
	background-color: var(--brand-press);
	transform: scale(0.98);
}

.xt-btn--secondary {
	min-height: 44px;
	background-color: var(--brand-soft);
	color: var(--brand);
}

.xt-btn--secondary:active {
	opacity: 0.85;
	transform: scale(0.98);
}

.xt-btn--text {
	min-height: 44px;
	padding: 0 10px;
	background-color: transparent;
	color: var(--brand);
	font-weight: 500;
}

.xt-btn--text:active {
	opacity: 0.72;
}

.xt-btn--danger {
	min-height: 44px;
	background-color: var(--danger-soft);
	color: var(--danger);
}

.xt-btn--danger:active {
	opacity: 0.85;
	transform: scale(0.98);
}

.xt-btn--disabled {
	opacity: 0.48;
	pointer-events: none;
}

.xt-btn__text {
	color: inherit;
	font-size: inherit;
	font-weight: inherit;
	line-height: inherit;
}

.xt-btn__arrow {
	color: inherit;
	font-size: 17px;
	line-height: 1;
}
</style>
