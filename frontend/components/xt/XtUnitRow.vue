<template>
	<view>
		<view v-if="dividerTop" class="xt-unit-sep"></view>
		<view
			class="xt-unit-row"
			:class="{
				'xt-unit-row--active': status === 'IN_PROGRESS',
				'xt-unit-row--done': status === 'COMPLETED',
				'xt-unit-row--skipped': status === 'SKIPPED'
			}"
			role="button"
			@click="$emit('click')"
		>
			<view class="xt-unit-row__marker">
				<text v-if="status === 'COMPLETED'" class="xt-marker-done">✓</text>
				<text v-else-if="status === 'IN_PROGRESS'" class="xt-marker-play">▶</text>
				<text v-else class="xt-marker-num t-num">{{ ordinal }}</text>
			</view>

			<view class="xt-unit-row__main">
				<text class="t-row xt-unit-row__title" :class="{ 't-row--active': status === 'IN_PROGRESS' }">{{ title }}</text>
				<text v-if="status === 'SKIPPED'" class="t-caption xt-unit-row__skip">已跳过</text>
			</view>

			<text class="xt-unit-row__mins t-num" :class="{ 'xt-unit-row__mins--active': status === 'IN_PROGRESS' }">
				{{ minutesText }}
			</text>
		</view>
	</view>
</template>

<script setup>
import { computed } from 'vue';
import { formatShortMinutes } from '@/utils/format.js';

const props = defineProps({
	ordinal: { type: [Number, String], default: 1 },
	title: { type: String, default: '' },
	minutes: { type: Number, default: 0 },
	status: { type: String, default: 'NOT_STARTED' }, // COMPLETED | IN_PROGRESS | NOT_STARTED | SKIPPED
	dividerTop: { type: Boolean, default: false }
});

defineEmits(['click']);

const minutesText = computed(() => (props.minutes > 0 ? formatShortMinutes(props.minutes) : ''));
</script>

<style lang="scss" scoped>
.xt-unit-sep {
	height: 1px;
	background-color: var(--line);
	margin: 6px var(--gutter);
}

.xt-unit-row {
	min-height: 49px;
	padding: 8px var(--gutter);
	display: flex;
	align-items: center;
	gap: 10px;
	box-sizing: border-box;
	cursor: pointer;
	transition: background-color 100ms ease;
}

.xt-unit-row:active {
	background-color: var(--paper-sunk);
}

.xt-unit-row--active {
	background-color: var(--brand-soft);
	border-left: 3px solid var(--brand);
	padding-left: calc(var(--gutter) - 3px);
}

.xt-unit-row--active:active {
	background-color: var(--brand-soft);
}

.xt-unit-row__marker {
	width: 24px;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
}

.xt-marker-done {
	font-size: 15px;
	font-weight: 600;
	color: var(--done);
	line-height: 1;
}

.xt-marker-play {
	font-size: 11px;
	color: var(--brand-press);
	line-height: 1;
}

.xt-marker-num {
	font-size: 14px;
	color: var(--muted);
	line-height: 1;
}

.xt-unit-row__main {
	flex: 1;
	min-width: 0;
	display: flex;
	align-items: baseline;
	gap: 8px;
}

.xt-unit-row__title {
	flex: 1;
	min-width: 0;
}

.xt-unit-row--skipped .xt-unit-row__title {
	color: var(--muted);
}

.xt-unit-row__skip {
	flex-shrink: 0;
	color: var(--muted);
}

.xt-unit-row__mins {
	font-family: var(--font-ui);
	font-size: 14px;
	line-height: 20px;
	color: var(--muted);
	flex-shrink: 0;
	text-align: right;
}

.xt-unit-row__mins--active {
	font-weight: 600;
	color: var(--brand-press);
}
</style>
