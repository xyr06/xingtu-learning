<template>
	<view v-if="modelValue" class="xt-sheet-mask" @click="close">
		<view
			class="xt-sheet"
			:class="{ 'xt-sheet--full': expanded, 'xt-sheet--dragging': dragging }"
			:style="sheetStyle"
			@click.stop
		>
			<view
				class="xt-sheet__handle-bar"
				@click="onHandleClick"
				@touchstart="onTouchStart"
				@touchmove.stop.prevent="onTouchMove"
				@touchend="onTouchEnd"
				@touchcancel="onTouchEnd"
				@mousedown="onMouseDown"
			>
				<view class="xt-sheet__pill"></view>
			</view>
			<view class="xt-sheet__head">
				<text class="t-section xt-sheet__title">{{ title }}</text>
				<view v-if="expandable || $slots['head-actions']" class="xt-sheet__head-actions">
					<slot name="head-actions" />
					<view v-if="expandable" class="xt-sheet__icon-btn" role="button" @click="toggleExpand">
						<text class="t-meta">{{ expanded ? '收起' : '全屏' }}</text>
					</view>
				</view>
			</view>
			<scroll-view scroll-y class="xt-sheet__body">
				<slot />
			</scroll-view>
			<view v-if="$slots.footer" class="xt-sheet__footer">
				<slot name="footer" />
			</view>
		</view>
	</view>
</template>

<script setup>
import { computed, ref, watch } from 'vue';

const props = defineProps({
	modelValue: { type: Boolean, default: false },
	title: { type: String, default: '' },
	expandable: { type: Boolean, default: false },
	initialExpanded: { type: Boolean, default: false }
});

const emit = defineEmits(['update:modelValue', 'close']);
const expanded = ref(props.initialExpanded);
const dragging = ref(false);
const dragOffsetY = ref(0);
let startY = 0;
let movedEnough = false;

const sheetStyle = computed(() => {
	if (!dragOffsetY.value) return {};
	return { transform: `translateY(${dragOffsetY.value}px)` };
});

watch(() => props.modelValue, (open) => {
	if (open) {
		expanded.value = props.initialExpanded;
		dragging.value = false;
		dragOffsetY.value = 0;
	}
});

function startDrag(clientY) {
	if (typeof clientY !== 'number') return;
	startY = clientY;
	dragging.value = true;
	dragOffsetY.value = 0;
	movedEnough = false;
}

function moveDrag(clientY) {
	if (!dragging.value || typeof clientY !== 'number') return;
	const delta = clientY - startY;
	if (Math.abs(delta) > 6) movedEnough = true;
	if (delta > 0) {
		dragOffsetY.value = Math.min(delta, 360);
	} else if (props.expandable && !expanded.value && delta < -48) {
		expanded.value = true;
		dragging.value = false;
		dragOffsetY.value = 0;
	} else {
		dragOffsetY.value = 0;
	}
}

function endDrag() {
	if (!dragging.value) return;
	const offset = dragOffsetY.value;
	dragging.value = false;
	dragOffsetY.value = 0;
	if (offset >= 56) {
		if (props.expandable && expanded.value && offset < 140) {
			expanded.value = false;
		} else {
			close();
		}
	}
}

function onTouchStart(e) {
	startDrag(e?.touches?.[0]?.clientY);
}

function onTouchMove(e) {
	moveDrag(e?.touches?.[0]?.clientY);
}

function onTouchEnd() {
	endDrag();
}

function onMouseDown(e) {
	// #ifdef H5
	if (typeof window === 'undefined') return;
	startDrag(e?.clientY);
	const onMove = (ev) => moveDrag(ev?.clientY);
	const onUp = () => {
		window.removeEventListener('mousemove', onMove);
		window.removeEventListener('mouseup', onUp);
		endDrag();
	};
	window.addEventListener('mousemove', onMove);
	window.addEventListener('mouseup', onUp);
	// #endif
}

function onHandleClick() {
	if (movedEnough) {
		movedEnough = false;
		return;
	}
	toggleExpand();
}

function toggleExpand() {
	if (!props.expandable) return;
	expanded.value = !expanded.value;
}

function close() {
	dragging.value = false;
	dragOffsetY.value = 0;
	emit('update:modelValue', false);
	emit('close');
}
</script>

<style lang="scss" scoped>
.xt-sheet-mask {
	position: fixed;
	inset: 0;
	z-index: 120;
	background-color: rgba(20, 30, 27, 0.42);
	display: flex;
	flex-direction: column;
	justify-content: flex-end;
}

.xt-sheet {
	width: 100%;
	max-width: var(--reading-max);
	margin: 0 auto;
	max-height: 76vh;
	background-color: var(--paper);
	color: var(--ink);
	border-top-left-radius: var(--r-sheet);
	border-top-right-radius: var(--r-sheet);
	display: flex;
	flex-direction: column;
	box-sizing: border-box;
	transition: max-height 200ms ease, height 200ms ease, transform 200ms ease;
	padding-bottom: env(safe-area-inset-bottom, 0px);
}

.xt-sheet--dragging {
	transition: none;
}

.xt-sheet--full {
	height: 94vh;
	max-height: 94vh;
}

.xt-sheet__handle-bar {
	padding: 12px 0 6px;
	display: flex;
	justify-content: center;
	cursor: grab;
	touch-action: none;
	user-select: none;
}

.xt-sheet__handle-bar:active {
	cursor: grabbing;
}

.xt-sheet__pill {
	width: 38px;
	height: 4px;
	border-radius: 999px;
	background-color: #cbd5e1;
}

.xt-sheet__head {
	padding: 8px var(--gutter) 12px;
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 12px;
	border-bottom: 1px solid var(--line-soft);
}

.xt-sheet__title {
	flex: 1;
	min-width: 0;
}

.xt-sheet__head-actions {
	display: flex;
	align-items: center;
	gap: 6px;
	flex-shrink: 0;
}

.xt-sheet__icon-btn {
	min-width: 36px;
	height: 36px;
	padding: 0 8px;
	display: flex;
	align-items: center;
	justify-content: center;
	cursor: pointer;
}

.xt-sheet__body {
	flex: 1;
	min-height: 120px;
	padding: 16px var(--gutter);
	box-sizing: border-box;
}

.xt-sheet__footer {
	padding: 12px var(--gutter) 14px;
	border-top: 1px solid var(--line-soft);
	background-color: var(--paper);
}
</style>
