<template>
	<view class="xt-math-text" :class="{ 'xt-math-text--block': block }">
		<rich-text v-if="!isH5" :nodes="renderedHtml" />
		<view v-else class="xt-math-html" v-html="renderedHtml" />
	</view>
</template>

<script setup>
import { computed } from 'vue';
import katex from 'katex';
import { renderRestrictedMarkdown, escapeHtml } from '@/utils/richText.js';

const props = defineProps({
	text: { type: String, default: '' },
	latex: { type: String, default: '' },
	block: { type: Boolean, default: false }
});

let isH5Flag = false;
// #ifdef H5
isH5Flag = true;
// #endif
const isH5 = isH5Flag;

function renderKaTeX(tex, displayMode) {
	try {
		return katex.renderToString(String(tex || ''), {
			displayMode: Boolean(displayMode),
			throwOnError: false,
			strict: 'ignore',
			output: 'html'
		});
	} catch (e) {
		return `<span class="xt-math-fallback">${escapeHtml(tex)}</span>`;
	}
}

const renderedHtml = computed(() => {
	if (props.latex) {
		return renderKaTeX(props.latex, props.block);
	}
	return renderRestrictedMarkdown(props.text, renderKaTeX);
});
</script>

<style lang="scss" scoped>
.xt-math-text {
	color: var(--body);
	font-family: var(--font-ui);
	font-size: var(--reader-size, 17px);
	line-height: var(--reader-leading, 1.72);
	overflow-wrap: anywhere;
}

.xt-math-text--block {
	overflow-x: auto;
	padding: 6px 0;
}

.xt-math-html :deep(p) {
	margin: 0 0 12px;
}

.xt-math-html :deep(p:last-child) {
	margin-bottom: 0;
}

.xt-math-html :deep(strong) {
	color: var(--ink);
	font-weight: 600;
}

.xt-math-html :deep(ul),
.xt-math-html :deep(ol) {
	margin: 0 0 12px;
	padding-left: 20px;
}

.xt-math-html :deep(li) {
	margin-bottom: 4px;
}

.xt-math-html :deep(blockquote) {
	margin: 10px 0;
	padding: 8px 12px;
	border-left: 3px solid var(--brand);
	background-color: var(--paper-sunk);
	color: var(--ink);
}

.xt-math-html :deep(.xt-inline-code) {
	font-family: var(--font-mono);
	font-size: 0.9em;
	padding: 1px 5px;
	border-radius: 4px;
	background-color: var(--paper-sunk);
}

.xt-math-html :deep(.katex-display) {
	margin: 8px 0;
	overflow-x: auto;
	overflow-y: hidden;
	padding-bottom: 4px;
}
</style>
