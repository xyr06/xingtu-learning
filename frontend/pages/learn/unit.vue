<template>
	<XtPage reader>
		<XtTopBar :title="currentUnit ? `单元 ${currentUnit.ordinal} / ${currentUnit.total}` : '学习单元'" @back="handleBack">
			<template #right>
				<view class="unit-top-tools">
					<text class="t-meta unit-tool-btn" role="button" @click="tocOpen = true">目录</text>
					<text class="t-action unit-tool-btn" role="button" @click="readerToolsOpen = true">Aa</text>
				</view>
			</template>
		</XtTopBar>

		<view v-if="loading" class="unit-main"><text>正在准备教学内容并核验例题，可以暂时返回，稍后继续。</text><XtState kind="skeleton" /></view>
		<XtState v-else-if="errorMsg" kind="error" :desc="errorMsg" primary-label="重试" @primary="loadInitialUnit" />

		<template v-else-if="loadedUnits.length">
			<view class="unit-main">
				<!-- 轻量计时与补录时间条 -->
				<view class="timer-bar">
					<view class="timer-bar__left">
						<view class="timer-bar__dot" :class="{ 'is-paused': timerPaused }"></view>
						<text class="t-caption t-num timer-bar__text">
							学习计时 {{ formattedElapsed }}{{ timerPaused ? '（已暂停）' : '' }}
						</text>
					</view>
					<view class="timer-bar__actions">
						<text class="t-caption timer-link" @click="toggleTimer">{{ timerPaused ? '继续计时' : '暂停' }}</text>
						<text class="t-caption timer-link" @click="openPaperLog">补录时间</text>
					</view>
				</view>

				<!-- 暖白书页主容器（切下一单元时平滑翻页进入新单元，不再垂直拼接） -->
				<view
					v-for="(u, uIdx) in loadedUnits"
					:key="u.unitId"
					class="unit-article unit-sheet"
					:class="pageTurnPhase ? `unit-sheet--${pageTurnPhase}` : ''"
				>
					<view v-if="uIdx > 0" class="unit-boundary">
						<view class="xt-divider"></view>
						<text class="t-caption unit-boundary__label">连续阅读 · 单元 {{ u.ordinal }} / {{ u.total }}</text>
					</view>

					<view class="unit-header">
						<text class="t-display unit-title">{{ u.title }}</text>
						<view class="unit-tags-row">
							<text v-if="u.minutes" class="unit-pill unit-pill--time t-num">{{ u.minutes }} 分钟</text>
							<text v-for="tg in (u.tags || [])" :key="tg" class="unit-pill">{{ tg }}</text>
						</view>
						<text v-if="u.sourcePages" class="unit-source-line">{{ u.sourcePages }}</text>
					</view>

					<view class="unit-blocks">
						<UnitBlockRenderer
							v-for="(blk, bIdx) in (u.blocks || [])"
							:key="blk.id"
							:block="blk"
							:project-id="u.projectId"
							:day-id="u.dayId"
							:unit-id="u.unitId"
							:folded-check="isVerificationBlock(u.blocks, bIdx)"
							:practice-submitted="Boolean(practiceSubmittedMap[u.unitId])"
							@ask="p => onOpenAsk({ ...p, unitId: u.unitId, projectId: u.projectId })"
							@open-source="p => onOpenSource({ ...p, unitId: u.unitId, projectId: u.projectId })"
							@practice-submitted="practiceSubmittedMap[u.unitId] = true"
						/>
					</view>

					<!-- 单元末尾操作：完成 / 跳过（读完不自动判掌握，跳过单独记） -->
					<view class="unit-end-actions">
						<text v-if="unitStatusMap[u.unitId] === 'COMPLETED'" class="t-meta unit-status-ok">✓ 已确认完成本单元（掌握等级以练习与检测为准）</text>
						<text v-else-if="unitStatusMap[u.unitId] === 'SKIPPED'" class="t-meta">已标记主动跳过（不计入掌握）</text>
						<view v-else class="unit-end-btns">
							<XtButton variant="secondary" label="标记跳过" @click="markSkipped(u)" />
						</view>

						<view v-if="uIdx === loadedUnits.length - 1 && u.next" class="next-boundary">
							<view class="next-boundary__copy">
								<text class="t-caption">下一单元</text>
								<text class="t-section">{{ u.next.title }}</text>
								<text class="t-meta t-num">预计 {{ u.next.minutes }} 分钟</text>
							</view>
							<XtButton variant="secondary" :loading="loadingNext" label="翻页进入下一单元 →" @click="appendNextUnit(u.next.unitId)" />
						</view>
					</view>
				</view>

				<text v-if="currentUnit?.__sample" class="t-caption unit-sample">示例内容 · 真实接口待联调</text>
			</view>

			<XtBottomBar :hidden="bottomHidden">
				<view class="ask-btn-wrap">
					<view v-if="showAskBubble" class="ask-bubble" @click="onOpenAsk({ blockId: activeBlockId, quote: '', defaultQuestion: '' })">
						<view class="ask-bubble__pulse" />
						<text class="ask-bubble__text">{{ currentAskTip }}</text>
						<text class="ask-bubble__close" @click.stop="dismissAskBubble">×</text>
						<view class="ask-bubble__arrow" />
					</view>
					<view
						class="ask-btn"
						role="button"
						aria-label="问星图"
						title="问星图"
						@click="onOpenAsk({ blockId: activeBlockId, quote: '', defaultQuestion: '' })"
					>
						<view class="ask-btn__ai-icon" />
					</view>
				</view>
				<view class="unit-cta">
					<XtButton
						variant="primary"
						block
						:arrow="isLastUnitDone"
						:label="bottomPrimaryLabel"
						@click="handlePrimaryBottom"
					/>
				</view>
			</XtBottomBar>
		</template>

		<!-- 左侧滑出目录菜单栏（右侧竖条支持左滑拖动关闭，点右侧遮罩也可关闭） -->
		<view
			class="toc-drawer-mask"
			:class="{ 'is-open': tocOpen }"
			@click="closeToc"
		>
			<view
				class="toc-drawer"
				:class="{ 'is-open': tocOpen, 'is-dragging': tocDragging }"
				:style="tocDrawerStyle"
				@click.stop
			>
				<view class="toc-drawer__head">
					<view class="toc-drawer__title-wrap">
						<text class="toc-drawer__eyebrow">学习导航</text>
						<text class="toc-drawer__title">本单元目录</text>
					</view>
					<text class="toc-drawer__count t-num">共 {{ tocHeadings.length }} 节</text>
				</view>

				<scroll-view scroll-y class="toc-drawer__body">
					<view class="toc-vlist">
						<view
							v-for="(h, idx) in tocHeadings"
							:key="h.id"
							class="toc-vitem"
							:class="{ 'is-active': activeBlockId === h.id }"
							role="button"
							@click="jumpToBlock(h.id)"
						>
							<text class="toc-vitem__idx t-num">{{ String(idx + 1).padStart(2, '0') }}</text>
							<text class="toc-vitem__text">{{ h.text }}</text>
						</view>
					</view>
				</scroll-view>

				<!-- 右侧边缘小竖条抓手（左拖关闭） -->
				<view
					class="toc-drawer__handle"
					@touchstart="onTocTouchStart"
					@touchmove.stop.prevent="onTocTouchMove"
					@touchend="onTocTouchEnd"
					@touchcancel="onTocTouchEnd"
					@mousedown="onTocMouseDown"
				>
					<view class="toc-drawer__handle-pill"></view>
				</view>
			</view>
		</view>

		<!-- Aa 阅读设置抽屉（字号、行距、纸色/护眼/夜间，调整后按语义锚点恢复位置） -->
		<XtSheet v-model="readerToolsOpen" title="阅读排版设置">
			<view class="tool-group">
				<view class="tool-head">
					<text class="t-meta">正文字号</text>
					<text class="t-meta t-num">{{ readerPrefs.size }} px</text>
				</view>
				<view class="tool-pills">
					<view
						v-for="sz in [15, 16, 17, 19, 21]"
						:key="sz"
						class="tool-pill"
						:class="{ 'tool-pill--active': readerPrefs.size === sz }"
						@click="changeFontSize(sz)"
					>
						<text class="t-num">{{ sz }}</text>
					</view>
				</view>
			</view>

			<view class="tool-group">
				<text class="t-meta">行间距</text>
				<view class="tool-pills">
					<view
						v-for="ld in [{ v: 1.6, l: '紧凑' }, { v: 1.72, l: '舒适' }, { v: 1.9, l: '宽松' }]"
						:key="ld.v"
						class="tool-pill"
						:class="{ 'tool-pill--active': readerPrefs.leading === ld.v }"
						@click="changeLeading(ld.v)"
					>
						<text>{{ ld.l }}</text>
					</view>
				</view>
			</view>

			<view class="tool-group">
				<text class="t-meta">书页底色（仅作用于沉浸阅读页）</text>
				<view class="tool-pills">
					<view
						v-for="th in [{ v: 'default', l: '暖白' }, { v: 'paper', l: '纸张' }, { v: 'eye', l: '护眼绿' }, { v: 'dark', l: '夜间' }]"
						:key="th.v"
						class="tool-pill"
						:class="{ 'tool-pill--active': readerPrefs.theme === th.v }"
						@click="updateReaderPrefs({ theme: th.v })"
					>
						<text>{{ th.l }}</text>
					</view>
				</view>
			</view>
		</XtSheet>

		<!-- 补录时间抽屉（自定义今日起止时间段，与已计时自动去重） -->
		<XtSheet v-model="timeLogOpen" title="补录学习时间" @close="timeLogRuleOpen = false">
			<template #head-actions>
				<view
					class="timelog-help-btn"
					:class="{ 'is-active': timeLogRuleOpen }"
					role="button"
					aria-label="补录时间规则"
					@click.stop="timeLogRuleOpen = !timeLogRuleOpen"
				>
					<text class="timelog-help-btn__q">?</text>
				</view>
			</template>

			<view class="timelog-panel">
				<view v-if="timeLogRuleOpen" class="timelog-rule-card">
					<view class="timelog-rule-card__head">
						<text class="timelog-rule-card__title">补录时间规则</text>
						<text class="timelog-rule-card__close" @click="timeLogRuleOpen = false">知道了</text>
					</view>
					<text class="timelog-rule-card__item">1. 支持补录过去 24 小时内已发生的学习时段（可跨午夜），不支持未来时间。</text>
					<text class="timelog-rule-card__item">2. 系统按起止时间戳与页面自动计时求并集，重叠部分只计一次、不重复累加。</text>
					<text class="timelog-rule-card__item">3. 确认后自动计入今日累计学习时长与「学习总结」用时统计。</text>
				</view>

				<view class="timelog-meta">
					<text class="timelog-date-pill t-num">今日 · {{ todayDateLabel }}</text>
				</view>

				<view class="timelog-pickers">
					<picker mode="time" :value="logStartTime" start="00:00" end="23:59" class="timelog-picker-wrap" @change="onLogStartChange">
						<view class="timelog-box">
							<text class="timelog-box__label">开始时间</text>
							<text class="timelog-box__val t-num">{{ logStartTime }}</text>
						</view>
					</picker>
					<text class="timelog-sep">至</text>
					<picker mode="time" :value="logEndTime" start="00:00" end="23:59" class="timelog-picker-wrap" @change="onLogEndChange">
						<view class="timelog-box">
							<text class="timelog-box__label">结束时间</text>
							<text class="timelog-box__val t-num">{{ logEndTime }}</text>
						</view>
					</picker>
				</view>

				<view class="timelog-presets">
					<text class="t-caption timelog-presets__label">快捷选择</text>
					<view class="timelog-preset-row">
						<view
							v-for="mins in [15, 30, 60]"
							:key="mins"
							class="timelog-preset-chip"
							@click="applyQuickRange(mins)"
						>
							<text class="t-num">刚过去 {{ mins === 60 ? '1 小时' : `${mins} 分钟` }}</text>
						</view>
					</view>
				</view>

				<view v-if="timeLogValidation.error" class="timelog-feedback is-error">
					<text>{{ timeLogValidation.error }}</text>
				</view>
				<view v-else class="timelog-feedback is-ok t-num">
					<text>{{ timeLogValidation.crossMidnight ? `跨午夜（昨日 ${logStartTime} 至 今日 ${logEndTime}） · 本次补录时长：${formatLogDuration(timeLogValidation.minutes)}` : `本次补录时长：${formatLogDuration(timeLogValidation.minutes)}` }}</text>
				</view>
			</view>

			<template #footer>
				<XtButton
					variant="primary"
					block
					:loading="timeLogSubmitting"
					:disabled="Boolean(timeLogValidation.error)"
					label="确认补录"
					@click="submitTimeLog"
				/>
			</template>
		</XtSheet>

		<!-- 问星图半屏/全屏抽屉 -->
		<AskSheet
			v-model="askOpen"
			:project-id="askContext.projectId || currentUnit?.projectId || ''"
			:unit-id="askContext.unitId || currentUnit?.unitId || ''"
			:block-id="askContext.blockId"
			:selected-cell="askContext.selectedCell"
			:quote="askContext.quote"
			:default-question="askContext.defaultQuestion"
		/>
	</XtPage>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, reactive, ref } from 'vue';
import { onLoad, onPageScroll, onUnload, onShow, onHide } from '@dcloudio/uni-app';
import XtPage from '@/components/xt/XtPage.vue';
import XtTopBar from '@/components/xt/XtTopBar.vue';
import XtButton from '@/components/xt/XtButton.vue';
import XtBottomBar from '@/components/xt/XtBottomBar.vue';
import XtState from '@/components/xt/XtState.vue';
import XtSheet from '@/components/xt/XtSheet.vue';
import UnitBlockRenderer from '@/components/reader/UnitBlockRenderer.vue';
import AskSheet from '@/components/reader/AskSheet.vue';
import { getUnit, postStudyEvent, prepareUnit, getJob, retryJob, getDay } from '@/api/v2/index.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { useReaderPrefs } from '@/utils/theme.js';
import { openSource, openDay, goBackOr } from '@/utils/nav.js';

const { readerPrefs, updateReaderPrefs } = useReaderPrefs();

const routeOptions = ref({});
const loadedUnits = ref([]);
const loading = ref(true);
const loadingNext = ref(false);
const pageTurnPhase = ref(''); // '' | 'turn-out' | 'turn-in'
const errorMsg = ref('');
const unitStatusMap = reactive({});
const practiceSubmittedMap = reactive({});

const tocOpen = ref(false);
const tocDragging = ref(false);
const tocDragX = ref(0);
let tocStartX = 0;

const tocDrawerStyle = computed(() => {
	if (!tocDragging.value && tocDragX.value === 0) return {};
	return { transform: `translateX(${tocDragX.value}px)` };
});

function closeToc() {
	tocDragging.value = false;
	tocDragX.value = 0;
	tocOpen.value = false;
}

function startTocDrag(clientX) {
	if (typeof clientX !== 'number') return;
	tocStartX = clientX;
	tocDragging.value = true;
	tocDragX.value = 0;
}

function moveTocDrag(clientX) {
	if (!tocDragging.value || typeof clientX !== 'number') return;
	const delta = clientX - tocStartX;
	tocDragX.value = delta < 0 ? Math.max(delta, -280) : 0;
}

function endTocDrag() {
	if (!tocDragging.value) return;
	const offset = tocDragX.value;
	tocDragging.value = false;
	tocDragX.value = 0;
	if (offset <= -56) closeToc();
}

function onTocTouchStart(e) {
	startTocDrag(e?.touches?.[0]?.clientX);
}

function onTocTouchMove(e) {
	moveTocDrag(e?.touches?.[0]?.clientX);
}

function onTocTouchEnd() {
	endTocDrag();
}

function onTocMouseDown(e) {
	// #ifdef H5
	if (typeof window === 'undefined') return;
	startTocDrag(e?.clientX);
	const onMove = (ev) => moveTocDrag(ev?.clientX);
	const onUp = () => {
		window.removeEventListener('mousemove', onMove);
		window.removeEventListener('mouseup', onUp);
		endTocDrag();
	};
	window.addEventListener('mousemove', onMove);
	window.addEventListener('mouseup', onUp);
	// #endif
}
const readerToolsOpen = ref(false);
const askOpen = ref(false);
const askContext = ref({ projectId: '', unitId: '', blockId: '', selectedCell: '', quote: '', defaultQuestion: '' });
const activeBlockId = ref('');

function isVerificationBlock(blocks, idx) {
	if (!Array.isArray(blocks) || idx <= 0) return false;
	const cur = blocks[idx];
	const prev = blocks[idx - 1];
	if (!cur || cur.type !== 'paragraph') return false;
	if (cur.body?.collapsed === true || Boolean(cur.body?.checkFor)) return true;
	if (prev?.type === 'practice') return true;
	const txt = String(cur.body?.text || '').trim();
	return /^(?:【?核对】?|参考核对|核对参考)\s*[：:]/.test(txt);
}

// 滚动时轻收起底栏，向上滚动重新浮现
const bottomHidden = ref(false);
let lastScrollTop = 0;
onPageScroll((e) => {
	const top = Number(e?.scrollTop || 0);
	if (top > 120 && top - lastScrollTop > 18) bottomHidden.value = true;
	else if (lastScrollTop - top > 12 || top <= 40) bottomHidden.value = false;
	lastScrollTop = top;
});

// 学习计时器（非重叠区间累计，切单元时严格归属原单元）
const elapsedSeconds = ref(0);
const timerPaused = ref(false);
let visible = true, startedAt = 0, activeTimerUnit = null, lastFlushedEndMs = 0;
onShow(() => { visible = true; });
onHide(() => { visible = false; void flushTime(); });
onBeforeUnmount(() => { void flushTime(); });
function toggleTimer() {
	timerPaused.value = !timerPaused.value;
	if (timerPaused.value) void flushTime();
}
async function saveInterval(u, start, end) {
	return postStudyEvent({
		projectId: u.projectId,
		dayId: u.dayId,
		unitId: u.unitId,
		kind: 'EXTERNAL_TIME',
		payload: { start: new Date(start).toISOString(), end: new Date(end).toISOString() }
	}, routeOptions.value);
}
async function flushTime(targetUnit = null) {
	const u = targetUnit || activeTimerUnit || currentUnit.value;
	if (!startedAt || !u) return;
	const start = Math.max(startedAt, lastFlushedEndMs);
	const end = Date.now();
	startedAt = 0;
	if (end - start < 1000) return;
	lastFlushedEndMs = end;
	try {
		await saveInterval(u, start, end);
	} catch (e) {
		uni.showToast({ title: '本段计时未同步，请补录', icon: 'none' });
	}
}
const timerHandle = setInterval(() => {
	if (visible && !timerPaused.value && !loading.value && !loadingNext.value && currentUnit.value) {
		if (!startedAt) {
			startedAt = Math.max(Date.now(), lastFlushedEndMs);
			activeTimerUnit = currentUnit.value;
		}
		elapsedSeconds.value += 1;
	}
}, 1000);
const ASK_TIPS = [
	'哪步推导没看懂？点我随时拆解',
	'想看同款例题或口诀？点这里问我',
	'对当前公式有疑问，随时问星图'
];
const showAskBubble = ref(true);
const askTipIdx = ref(0);
const currentAskTip = computed(() => ASK_TIPS[askTipIdx.value % ASK_TIPS.length]);
const askTipHandle = setInterval(() => {
	if (showAskBubble.value) {
		askTipIdx.value = (askTipIdx.value + 1) % ASK_TIPS.length;
	}
}, 3600);

function dismissAskBubble() {
	showAskBubble.value = false;
	clearInterval(askTipHandle);
}

onBeforeUnmount(() => {
	clearInterval(timerHandle);
	clearInterval(askTipHandle);
});

const formattedElapsed = computed(() => {
	const m = Math.floor(elapsedSeconds.value / 60);
	const s = elapsedSeconds.value % 60;
	return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
});

const currentUnit = computed(() => loadedUnits.value[loadedUnits.value.length - 1] || null);
const isLastUnitDone = computed(() => Boolean(currentUnit.value && unitStatusMap[currentUnit.value.unitId] === 'COMPLETED'));

const bottomPrimaryLabel = computed(() => {
	if (!currentUnit.value) return '完成本单元';
	if (isLastUnitDone.value) {
		return currentUnit.value.next ? '下一单元' : '返回今日概览';
	}
	return '完成本单元';
});

const tocHeadings = computed(() => {
	const list = [];
	for (const u of loadedUnits.value) {
		for (const b of (u.blocks || [])) {
			if (b.type === 'heading' && b.body?.text) {
				list.push({ id: b.id, text: b.body.text });
			}
		}
	}
	return list;
});

function anchorStorageKey(unit) {
	const uid = uni.getStorageSync('userId') || 'guest';
	return `xt:anchor:${uid}:${unit.unitId}:${unit.revision || 1}`;
}

function saveAnchor(blockId) {
	if (!blockId || !currentUnit.value) return;
	activeBlockId.value = blockId;
	try {
		uni.setStorageSync(anchorStorageKey(currentUnit.value), { blockId, savedAt: Date.now() });
	} catch (e) {}
}

function restoreAnchor(unit, explicitBlockId) {
	let targetId = explicitBlockId;
	if (!targetId) {
		try {
			const saved = uni.getStorageSync(anchorStorageKey(unit));
			if (saved?.blockId) targetId = saved.blockId;
		} catch (e) {}
	}
	if (!targetId) return;
	activeBlockId.value = targetId;
	nextTick(() => {
		setTimeout(() => {
			uni.pageScrollTo({ selector: `#blk-${targetId}`, duration: 160, fail: () => {} });
		}, 120);
	});
}

const pendingEventIds = new Map();
function getStableEventId(unitId, kind) {
	const key = `${unitId}:${kind}`;
	if (!pendingEventIds.has(key)) {
		pendingEventIds.set(key, `evt-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 7)}`);
	}
	return pendingEventIds.get(key);
}

let disposed=false, failedJob=null;
onUnload(()=>{disposed=true});
async function loadInitialUnit() {
	loading.value = true;
	errorMsg.value = '';
	try {
		const id = routeOptions.value.unitId || (isDevMockMode(routeOptions.value) ? 'u3' : '');
		if (!id) {
			throw new Error('缺少学习单元编号，请返回学习日重新选择。');
		}
		if(failedJob){await retryJob(failedJob);failedJob=null;}
        let unit = await getUnit(id, routeOptions.value);
        if(unit.generationState==='NOT_READY'){
            const job=await prepareUnit({projectId:unit.projectId,unitId:id});
            for(let i=0;i<100 && !disposed;i++){
                const progress=await getJob(job.jobId);
                if(progress.state==='READY')break;
                if(progress.canRetry){failedJob=job.jobId;throw Error('教学内容未通过核验，请重试。');}
                await new Promise(done=>setTimeout(done,3000));
            }
            if(disposed)return;
            unit=await getUnit(id, routeOptions.value);
            if(unit.generationState!=='READY')throw Error('教学内容仍在准备，请稍后重试。');
        }
		if(!unit.__sample){
            const day=await getDay({projectId:unit.projectId,dayId:unit.dayId});
            unit.total=day.units.length;
            unit.status=day.units.find(u=>u.unitId===id)?.status;
        }
        loadedUnits.value = [unit];
        activeTimerUnit = unit;
		if (unit.status) unitStatusMap[unit.unitId] = unit.status;
		activeBlockId.value = unit.blocks?.[0]?.id || '';
		postStudyEvent(
			{ projectId: unit.projectId, dayId: unit.dayId, unitId: unit.unitId, kind: 'START_UNIT', eventId: getStableEventId(unit.unitId, 'START_UNIT') },
			routeOptions.value
		).catch(() => {});
		restoreAnchor(unit, routeOptions.value.blockId);
	} catch (e) {
		loadedUnits.value = [];
		errorMsg.value = e?.message || '单元内容读取失败。';
	} finally {
		loading.value = false;
	}
}

onLoad((opts) => {
	routeOptions.value = opts || {};
	if (opts?.readerTheme) updateReaderPrefs({ theme: opts.readerTheme });
	if (opts?.readerSize) updateReaderPrefs({ size: Number(opts.readerSize) });
	loadInitialUnit();
});

function jumpToBlock(blockId) {
	tocOpen.value = false;
	saveAnchor(blockId);
	nextTick(() => {
		// #ifdef H5
		if (typeof document !== 'undefined') {
			const el = document.getElementById(`blk-${blockId}`);
			if (el && typeof el.scrollIntoView === 'function') {
				el.scrollIntoView({ behavior: 'smooth', block: 'start' });
				return;
			}
		}
		// #endif
		uni.pageScrollTo({ selector: `#blk-${blockId}`, duration: 220, fail: () => {} });
	});
}

function changeFontSize(sz) {
	const anchor = activeBlockId.value;
	updateReaderPrefs({ size: sz });
	if (anchor) {
		nextTick(() => uni.pageScrollTo({ selector: `#blk-${anchor}`, duration: 0, fail: () => {} }));
	}
}

function changeLeading(ld) {
	const anchor = activeBlockId.value;
	updateReaderPrefs({ leading: ld });
	if (anchor) {
		nextTick(() => uni.pageScrollTo({ selector: `#blk-${anchor}`, duration: 0, fail: () => {} }));
	}
}

async function appendNextUnit(nextId) {
	if (!nextId || loadingNext.value || currentUnit.value?.unitId === nextId) return;
	loadingNext.value = true;
	try {
		await flushTime(activeTimerUnit || currentUnit.value);
		let nextUnit = await getUnit(nextId, routeOptions.value);
		if (nextUnit.generationState === 'NOT_READY') {
			const job = await prepareUnit({ projectId: nextUnit.projectId, unitId: nextId });
			for (let i = 0; i < 60 && !disposed; i++) {
				const progress = await getJob(job.jobId);
				if (progress.state === 'READY') break;
				if (progress.canRetry) throw new Error('下一单元内容未通过核验，请稍后重试。');
				await new Promise(done => setTimeout(done, 3000));
			}
			if (disposed) return;
			nextUnit = await getUnit(nextId, routeOptions.value);
			if (nextUnit.generationState !== 'READY') throw new Error('下一单元仍在准备中，请稍后再试。');
		}
		if (!nextUnit.__sample && !nextUnit.total && currentUnit.value?.total) {
			nextUnit.total = currentUnit.value.total;
		}
		// 翻页动画：当前书页向左翻出 → 切换为新单元并回到顶部 → 新书页从右侧平滑翻入
		pageTurnPhase.value = 'turn-out';
		await new Promise(done => setTimeout(done, 220));
		if (disposed) return;
		loadedUnits.value = [nextUnit];
		activeTimerUnit = nextUnit;
		if (nextUnit.status) unitStatusMap[nextUnit.unitId] = nextUnit.status;
		const firstBlockId = nextUnit.blocks?.[0]?.id || '';
		activeBlockId.value = firstBlockId;
		if (askOpen.value) {
			askContext.value = {
				projectId: nextUnit.projectId,
				unitId: nextUnit.unitId,
				blockId: firstBlockId,
				selectedCell: '',
				quote: '',
				defaultQuestion: ''
			};
		}
		bottomHidden.value = false;
		tocOpen.value = false;
		postStudyEvent(
			{ projectId: nextUnit.projectId, dayId: nextUnit.dayId, unitId: nextUnit.unitId, kind: 'START_UNIT', eventId: getStableEventId(nextUnit.unitId, 'START_UNIT') },
			routeOptions.value
		).catch(() => {});
		await nextTick();
		// #ifdef H5
		if (typeof window !== 'undefined') window.scrollTo({ top: 0, behavior: 'auto' });
		// #endif
		uni.pageScrollTo({ scrollTop: 0, duration: 0, fail: () => {} });
		pageTurnPhase.value = 'turn-in';
		setTimeout(() => {
			if (pageTurnPhase.value === 'turn-in') pageTurnPhase.value = '';
		}, 320);
	} catch (e) {
		pageTurnPhase.value = '';
		uni.showToast({ title: e?.message || '下一单元加载失败，请重试', icon: 'none' });
	} finally {
		loadingNext.value = false;
	}
}

async function markCompleted(u) {
	const prev = unitStatusMap[u.unitId];
	const eventId = getStableEventId(u.unitId, 'COMPLETE_UNIT');
	try {
		await postStudyEvent({ projectId: u.projectId, dayId: u.dayId, unitId: u.unitId, kind: 'COMPLETE_UNIT', eventId }, routeOptions.value);
		pendingEventIds.delete(`${u.unitId}:COMPLETE_UNIT`);
		unitStatusMap[u.unitId] = 'COMPLETED';
		uni.showToast({ title: '已完成本单元', icon: 'none' });
	} catch (e) {
		if (prev !== undefined) unitStatusMap[u.unitId] = prev;
		else delete unitStatusMap[u.unitId];
		uni.showToast({ title: e?.message || '进度同步失败，请稍后重试', icon: 'none' });
	}
}

async function markSkipped(u) {
	const prev = unitStatusMap[u.unitId];
	const eventId = getStableEventId(u.unitId, 'SKIP_UNIT');
	try {
		await postStudyEvent({ projectId: u.projectId, dayId: u.dayId, unitId: u.unitId, kind: 'SKIP_UNIT', eventId }, routeOptions.value);
		pendingEventIds.delete(`${u.unitId}:SKIP_UNIT`);
		unitStatusMap[u.unitId] = 'SKIPPED';
		uni.showToast({ title: '已标记跳过（不计入掌握）', icon: 'none' });
	} catch (e) {
		if (prev !== undefined) unitStatusMap[u.unitId] = prev;
		else delete unitStatusMap[u.unitId];
		uni.showToast({ title: e?.message || '进度同步失败，请稍后重试', icon: 'none' });
	}
}

async function handlePrimaryBottom() {
	const u = currentUnit.value;
	if (!u) return;
	if (!isLastUnitDone.value) {
		await flushTime();
        await markCompleted(u);
		return;
	}
	if (u.next) {
		await appendNextUnit(u.next.unitId);
	} else {
		const stack=getCurrentPages();
        if(stack[stack.length-2]?.route==='pages/profile/study-day')uni.navigateBack();
        else openDay({ projectId: u.projectId, dayId: u.dayId });
	}
}

function onOpenAsk(payload) {
	if (payload?.blockId) saveAnchor(payload.blockId);
	const targetUnit = loadedUnits.value.find(u => u.unitId === payload?.unitId) || currentUnit.value;
	const targetBlockId = payload?.blockId || activeBlockId.value;
	const targetBlock = targetUnit?.blocks?.find(b => b.id === targetBlockId);
	const rawQuote = String(payload?.quote || '');
	const blockText = String(targetBlock?.body?.text || targetBlock?.body?.title || targetBlock?.body?.caption || '');
	askContext.value = {
		projectId: payload?.projectId || targetUnit?.projectId || '',
		unitId: payload?.unitId || targetUnit?.unitId || '',
		blockId: targetBlockId,
		selectedCell: payload?.selectedCell || '',
		quote: rawQuote && (!blockText || blockText.includes(rawQuote) || payload?.selectedCell) ? rawQuote : '',
		defaultQuestion: payload?.defaultQuestion || ''
	};
	askOpen.value = true;
}

function onOpenSource(payload) {
	if (payload?.blockId) saveAnchor(payload.blockId);
	openSource({
		materialId: payload.materialId,
		page: payload.page,
		label: payload.label,
		projectId: payload.projectId || currentUnit.value?.projectId,
		unitId: payload.unitId || currentUnit.value?.unitId,
		blockId: payload.blockId
	});
}

const timeLogOpen = ref(false);
const timeLogRuleOpen = ref(false);
const timeLogSubmitting = ref(false);
const logStartTime = ref('00:00');
const logEndTime = ref('00:00');
const todayNowHm = ref('23:59');
const todayDateLabel = ref('');
const unitTimeZone = computed(() => currentUnit.value?.timezone || 'Asia/Shanghai');

function getZonedParts(epochMs, tz) {
	const dt = new Date(epochMs);
	if (tz && typeof Intl !== 'undefined' && typeof Intl.DateTimeFormat === 'function') {
		try {
			const parts = new Intl.DateTimeFormat('en-CA', {
				timeZone: tz,
				year: 'numeric',
				month: '2-digit',
				day: '2-digit',
				hour: '2-digit',
				minute: '2-digit',
				second: '2-digit',
				hourCycle: 'h23'
			}).formatToParts(dt);
			const get = (t) => Number(parts.find(p => p.type === t)?.value);
			const y = get('year'), m = get('month'), d = get('day');
			const hh = get('hour'), mm = get('minute'), ss = get('second');
			if ([y, m, d, hh, mm, ss].every(Number.isFinite)) {
				return { y, m, d, hh, mm, ss };
			}
		} catch (_) {}
	}
	return {
		y: dt.getFullYear(),
		m: dt.getMonth() + 1,
		d: dt.getDate(),
		hh: dt.getHours(),
		mm: dt.getMinutes(),
		ss: dt.getSeconds()
	};
}

function formatZonedHm(epochMs, tz) {
	const p = getZonedParts(epochMs, tz);
	return `${String(p.hh).padStart(2, '0')}:${String(p.mm).padStart(2, '0')}`;
}

function zonedDateHmToEpochMs(y, m, d, hh, mm, tz) {
	const targetUtc = Date.UTC(y, m - 1, d, hh, mm, 0, 0);
	let guess = targetUtc;
	for (let i = 0; i < 2; i++) {
		const gp = getZonedParts(guess, tz);
		const gpUtc = Date.UTC(gp.y, gp.m - 1, gp.d, gp.hh, gp.mm, gp.ss, 0);
		guess += (targetUtc - gpUtc);
	}
	return guess;
}

function parseHmPair(hmStr) {
	const m = String(hmStr || '').match(/^(\d{1,2}):(\d{2})$/);
	if (!m) return null;
	const hh = Number(m[1]), mm = Number(m[2]);
	if (hh < 0 || hh > 23 || mm < 0 || mm > 59) return null;
	return { hh, mm };
}

function formatLogDuration(mins) {
	const m = Math.max(0, Math.round(Number(mins) || 0));
	if (m < 60) return `${m} 分钟`;
	const h = Math.floor(m / 60);
	const rem = m % 60;
	return rem ? `${h} 小时 ${rem} 分钟` : `${h} 小时`;
}

function applyQuickRange(mins) {
	const nowMs = Date.now();
	const tz = unitTimeZone.value;
	todayNowHm.value = formatZonedHm(nowMs, tz);
	logEndTime.value = formatZonedHm(nowMs, tz);
	logStartTime.value = formatZonedHm(nowMs - mins * 60000, tz);
}

const timeLogValidation = computed(() => {
	const sp = parseHmPair(logStartTime.value);
	const ep = parseHmPair(logEndTime.value);
	if (!sp || !ep) {
		return { error: '请选择有效的起止时间', minutes: 0, startMs: 0, endMs: 0, crossMidnight: false };
	}
	if (sp.hh === ep.hh && sp.mm === ep.mm) {
		return { error: '结束时间需要晚于开始时间', minutes: 0, startMs: 0, endMs: 0, crossMidnight: false };
	}
	const nowMs = Date.now();
	const tz = unitTimeZone.value;
	const np = getZonedParts(nowMs, tz);
	const endTodayMs = zonedDateHmToEpochMs(np.y, np.m, np.d, ep.hh, ep.mm, tz);
	if (endTodayMs > nowMs + 59000) {
		return { error: '结束时间不能晚于当前时间（不支持未来时段）', minutes: 0, startMs: 0, endMs: 0, crossMidnight: false };
	}
	const safeEndMs = Math.min(endTodayMs, nowMs);
	const crossMidnight = (sp.hh * 60 + sp.mm) > (ep.hh * 60 + ep.mm);
	let sy = np.y, smo = np.m, sd = np.d;
	if (crossMidnight) {
		const yd = new Date(Date.UTC(np.y, np.m - 1, np.d - 1));
		sy = yd.getUTCFullYear();
		smo = yd.getUTCMonth() + 1;
		sd = yd.getUTCDate();
	}
	const startMs = zonedDateHmToEpochMs(sy, smo, sd, sp.hh, sp.mm, tz);
	if (startMs >= safeEndMs) {
		return { error: '结束时间需要晚于开始时间', minutes: 0, startMs, endMs: safeEndMs, crossMidnight };
	}
	if (safeEndMs - startMs > 86400000 || nowMs - startMs > 86400000) {
		return { error: '仅支持补录过去 24 小时内的学习时段', minutes: 0, startMs, endMs: safeEndMs, crossMidnight };
	}
	const minutes = Math.max(1, Math.round((safeEndMs - startMs) / 60000));
	return { error: '', minutes, startMs, endMs: safeEndMs, crossMidnight };
});

function onLogStartChange(e) {
	if (e?.detail?.value) logStartTime.value = e.detail.value;
}

function onLogEndChange(e) {
	if (e?.detail?.value) logEndTime.value = e.detail.value;
}

function openPaperLog() {
	if (!currentUnit.value) return;
	const tz = unitTimeZone.value;
	const np = getZonedParts(Date.now(), tz);
	todayDateLabel.value = `${np.m} 月 ${np.d} 日`;
	applyQuickRange(15);
	timeLogRuleOpen.value = false;
	timeLogOpen.value = true;
}

async function submitTimeLog() {
	const u = currentUnit.value;
	if (!u || timeLogSubmitting.value) return;
	const check = timeLogValidation.value;
	if (check.error) {
		uni.showToast({ title: check.error, icon: 'none' });
		return;
	}
	timeLogSubmitting.value = true;
	try {
		await flushTime();
		const saved = await saveInterval(u, check.startMs, check.endMs);
		const mins = saved?.day?.minutesDone;
		const secs = saved?.day?.secondsDone;
		timeLogOpen.value = false;
		const toastTitle = typeof mins === 'number' && mins > 0
			? `补录成功，今日累计 ${mins} 分钟`
			: typeof secs === 'number' && secs > 0
				? `补录成功，今日累计不足 1 分钟（${secs} 秒）`
				: `已补录 ${formatLogDuration(check.minutes)}`;
		uni.showToast({ title: toastTitle, icon: 'none' });
	} catch (e) {
		uni.showToast({ title: e?.message || '时间补录暂不可用', icon: 'none' });
	} finally {
		timeLogSubmitting.value = false;
	}
}

function handleBack() {
	goBackOr(() => {
		if (currentUnit.value?.projectId && currentUnit.value?.dayId) {
			openDay({ projectId: currentUnit.value.projectId, dayId: currentUnit.value.dayId });
		} else {
			uni.switchTab({ url: '/pages/learn/index' });
		}
	});
}
</script>

<style lang="scss" scoped>
.unit-top-tools {
	display: flex;
	align-items: center;
	gap: 6px;
}

.unit-tool-btn {
	min-width: 36px;
	height: 36px;
	padding: 0 10px;
	border-radius: 10px;
	background-color: var(--chrome-btn-bg, rgba(255, 255, 255, 0.78));
	border: 1px solid var(--chrome-btn-border, rgba(32, 56, 48, 0.09));
	box-sizing: border-box;
	display: flex;
	align-items: center;
	justify-content: center;
	cursor: pointer;
	transition: opacity 100ms ease, background-color 100ms ease, transform 100ms ease;
}

.unit-tool-btn:active {
	background-color: var(--brand-soft);
	opacity: 0.85;
	transform: scale(0.96);
}

.unit-main {
	flex: 1;
	padding: 10px 14px 36px;
	display: flex;
	flex-direction: column;
	gap: 14px;
	background-color: #f1ece2;
	box-sizing: border-box;
}

.timer-bar {
	display: flex;
	align-items: center;
	justify-content: space-between;
	padding: 10px 14px;
	border-radius: 14px;
	background-color: #faf7f0;
	border: 1px solid #e6dfd1;
}

.timer-bar__left {
	display: flex;
	align-items: center;
	gap: 8px;
}

.timer-bar__dot {
	width: 7px;
	height: 7px;
	border-radius: 50%;
	background-color: #2f4f44;
	flex-shrink: 0;
}

.timer-bar__dot.is-paused {
	background-color: #a8a092;
}

.timer-bar__text {
	color: #5c574d;
	font-weight: 500;
}

.timer-bar__actions {
	display: flex;
	align-items: center;
	gap: 14px;
}

.timer-link {
	color: #2f4f44;
	font-weight: 600;
	cursor: pointer;
}

/* 方案 C：暖白精装书页主容器 */
.unit-sheet {
	background-color: #fffdf9;
	border: 1px solid #e5decb;
	border-radius: 20px;
	box-shadow: 0 6px 24px rgba(45, 39, 28, 0.055);
	padding: 22px 18px 24px;
	box-sizing: border-box;
	transform-origin: left center;
	transition: transform 220ms cubic-bezier(0.4, 0, 0.2, 1), opacity 220ms ease;
}

.unit-sheet--turn-out {
	transform: perspective(1200px) translateX(-16%) rotateY(-10deg) scale(0.97);
	opacity: 0;
}

.unit-sheet--turn-in {
	animation: unitPageTurnIn 300ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

@keyframes unitPageTurnIn {
	0% {
		transform: perspective(1200px) translateX(14%) rotateY(8deg) scale(0.98);
		opacity: 0;
	}
	100% {
		transform: perspective(1200px) translateX(0) rotateY(0deg) scale(1);
		opacity: 1;
	}
}

.unit-article {
	display: flex;
	flex-direction: column;
	gap: 20px;
}

.unit-boundary {
	padding: 12px 0 4px;
	display: flex;
	flex-direction: column;
	gap: 8px;
}

.unit-boundary__label {
	color: var(--brand);
	font-weight: 600;
}

.unit-header {
	display: flex;
	flex-direction: column;
	gap: 10px;
	padding-bottom: 16px;
	border-bottom: 1px solid #efe9dc;
}

.unit-title {
	color: #1f2421;
	line-height: 1.32;
}

.unit-tags-row {
	display: flex;
	flex-wrap: wrap;
	align-items: center;
	gap: 8px;
}

.unit-pill {
	font-size: 12px;
	font-weight: 500;
	color: #6b6355;
	background-color: #f5f0e5;
	padding: 3px 10px;
	border-radius: 8px;
	line-height: 1.4;
}

.unit-pill--time {
	color: #2f4f44;
	background-color: #eef4f1;
	font-weight: 600;
}

.unit-source-line {
	font-size: 12px;
	color: #8c8475;
	line-height: 1.45;
}

.unit-blocks {
	display: flex;
	flex-direction: column;
	gap: 20px;
}

.unit-end-actions {
	padding-top: 12px;
	display: flex;
	flex-direction: column;
	gap: 14px;
}

.unit-status-ok {
	color: var(--done);
	font-weight: 500;
}

.unit-end-btns {
	display: flex;
	align-items: center;
	gap: 10px;
}

.next-boundary {
	margin-top: 6px;
	padding: 16px;
	border-radius: 10px;
	background-color: var(--paper-sunk);
	border: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 10px;
}

.next-boundary__copy {
	display: flex;
	flex-direction: column;
	gap: 4px;
}

.unit-sample {
	text-align: center;
}

.unit-cta {
	flex: 1;
	min-width: 0;
}

.ask-btn-wrap {
	position: relative;
	flex-shrink: 0;
	display: inline-flex;
	align-items: center;
}

.ask-bubble {
	position: absolute;
	left: 0;
	bottom: calc(100% + 12px);
	z-index: 45;
	width: max-content;
	max-width: calc(100vw - 32px);
	display: inline-flex;
	align-items: center;
	gap: 7px;
	padding: 8px 11px 8px 10px;
	border-radius: 14px;
	background: rgba(255, 255, 255, 0.97);
	border: 1px solid rgba(79, 125, 243, 0.24);
	box-shadow: 0 8px 22px rgba(47, 90, 199, 0.14), 0 2px 6px rgba(15, 23, 42, 0.05);
	white-space: nowrap;
	cursor: pointer;
	transform-origin: 22px bottom;
	animation: askBubbleIn 0.35s cubic-bezier(0.22, 1, 0.36, 1) both, askBubbleFloat 2.8s ease-in-out 0.35s infinite;
}

.ask-bubble__pulse {
	width: 7px;
	height: 7px;
	border-radius: 999px;
	background: #4f7df3;
	box-shadow: 0 0 0 3px rgba(79, 125, 243, 0.18);
	flex-shrink: 0;
	animation: askPulse 2s ease-in-out infinite;
}

.ask-bubble__text {
	font-size: 12px;
	font-weight: 500;
	line-height: 16px;
	color: #1f2937;
	white-space: nowrap;
}

.ask-bubble__close {
	font-size: 14px;
	line-height: 14px;
	color: #9aa3af;
	padding: 2px 2px 2px 4px;
	flex-shrink: 0;
}

.ask-bubble__arrow {
	position: absolute;
	left: 18px;
	bottom: -5px;
	width: 9px;
	height: 9px;
	background: rgba(255, 255, 255, 0.97);
	border-right: 1px solid rgba(79, 125, 243, 0.24);
	border-bottom: 1px solid rgba(79, 125, 243, 0.24);
	transform: rotate(45deg);
}

@keyframes askBubbleIn {
	0% {
		opacity: 0;
		transform: translateY(6px) scale(0.92);
	}
	100% {
		opacity: 1;
		transform: translateY(0) scale(1);
	}
}

@keyframes askBubbleFloat {
	0%, 100% {
		transform: translateY(0);
	}
	50% {
		transform: translateY(-4px);
	}
}

@keyframes askPulse {
	0%, 100% {
		box-shadow: 0 0 0 2px rgba(79, 125, 243, 0.16);
		opacity: 1;
	}
	50% {
		box-shadow: 0 0 0 5px rgba(79, 125, 243, 0.06);
		opacity: 0.8;
	}
}

.ask-btn {
	width: 46px;
	height: 46px;
	padding: 0;
	border-radius: 12px;
	background: #f2f6ff;
	border: 1px solid rgba(79, 125, 243, 0.24);
	display: inline-flex;
	align-items: center;
	justify-content: center;
	flex-shrink: 0;
	box-sizing: border-box;
	cursor: pointer;
	transition: opacity 120ms ease, transform 120ms ease;
}

.ask-btn__ai-icon {
	width: 22px;
	height: 22px;
	background-repeat: no-repeat;
	background-position: center;
	background-size: contain;
	background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none'%3E%3Cg stroke='%234f7df3' stroke-width='1.45' stroke-linejoin='round' stroke-linecap='round'%3E%3Cpath d='M5 16.5 9.6 5.4l7.6 2.4 2.3 9.2-7.3 3.1Z'/%3E%3Cpath d='M9.6 5.4 12.2 20.1M5 16.5 17.2 7.8' opacity='.72'/%3E%3C/g%3E%3Cg fill='%234f7df3'%3E%3Ccircle cx='5' cy='16.5' r='1.85'/%3E%3Ccircle cx='9.6' cy='5.4' r='1.95'/%3E%3Ccircle cx='17.2' cy='7.8' r='1.85'/%3E%3Ccircle cx='19.5' cy='17' r='1.85'/%3E%3Ccircle cx='12.2' cy='20.1' r='1.85'/%3E%3C/g%3E%3C/svg%3E");
}

.ask-btn:active {
	opacity: 0.78;
	transform: scale(0.98);
}

/* 左侧滑出目录菜单栏 */
.toc-drawer-mask {
	position: fixed;
	inset: 0;
	z-index: 130;
	background-color: rgba(20, 30, 27, 0);
	pointer-events: none;
	transition: background-color 220ms ease;
}

.toc-drawer-mask.is-open {
	background-color: rgba(20, 30, 27, 0.42);
	pointer-events: auto;
}

.toc-drawer {
	position: relative;
	width: 276px;
	max-width: 78vw;
	height: 100%;
	background-color: var(--paper);
	color: var(--ink);
	border-top-right-radius: 20px;
	border-bottom-right-radius: 20px;
	box-shadow: 10px 0 32px rgba(15, 23, 42, 0.14);
	display: flex;
	flex-direction: column;
	box-sizing: border-box;
	padding-top: calc(var(--status-bar-height, 0px) + 18px);
	padding-right: 12px;
	padding-bottom: env(safe-area-inset-bottom, 16px);
	transform: translateX(-104%);
	transition: transform 240ms cubic-bezier(0.22, 1, 0.36, 1);
}

.toc-drawer.is-open {
	transform: translateX(0);
}

.toc-drawer.is-dragging {
	transition: none;
}

.toc-drawer__handle {
	position: absolute;
	right: 0;
	top: 50%;
	transform: translateY(-50%);
	width: 22px;
	height: 96px;
	display: flex;
	align-items: center;
	justify-content: center;
	cursor: grab;
	touch-action: none;
	user-select: none;
	z-index: 5;
}

.toc-drawer__handle:active {
	cursor: grabbing;
}

.toc-drawer__handle-pill {
	width: 4px;
	height: 40px;
	border-radius: 999px;
	background-color: #cbd5e1;
}

.toc-drawer__head {
	padding: 6px 20px 16px;
	border-bottom: 1px solid var(--line-soft);
	display: flex;
	align-items: flex-end;
	justify-content: space-between;
	gap: 10px;
}

.toc-drawer__title-wrap {
	display: flex;
	flex-direction: column;
	gap: 2px;
}

.toc-drawer__eyebrow {
	font-size: 11px;
	font-weight: 600;
	color: #3b5ec9;
	letter-spacing: 0.4px;
}

.toc-drawer__title {
	font-size: 18px;
	font-weight: 700;
	color: var(--ink);
	line-height: 1.3;
}

.toc-drawer__count {
	font-size: 12px;
	color: var(--ink-mute);
	padding: 2px 8px;
	border-radius: 999px;
	background: var(--paper-sunk);
}

.toc-drawer__body {
	flex: 1;
	min-height: 0;
	padding: 12px 12px 24px;
	box-sizing: border-box;
}

.toc-vlist {
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.toc-vitem {
	position: relative;
	display: flex;
	align-items: flex-start;
	gap: 10px;
	padding: 12px 12px 12px 14px;
	border-radius: 12px;
	cursor: pointer;
	transition: background-color 150ms ease;
}

.toc-vitem:active {
	background-color: var(--paper-sunk);
}

.toc-vitem.is-active {
	background-color: #eef3ff;
}

.toc-vitem.is-active::before {
	content: '';
	position: absolute;
	left: 0;
	top: 10px;
	bottom: 10px;
	width: 3.5px;
	border-radius: 0 999px 999px 0;
	background-color: #4f7df3;
}

.toc-vitem__idx {
	font-size: 12px;
	font-weight: 700;
	color: #94a3b8;
	line-height: 1.5;
	flex-shrink: 0;
}

.toc-vitem.is-active .toc-vitem__idx {
	color: #3b5ec9;
}

.toc-vitem__text {
	flex: 1;
	font-size: 14px;
	font-weight: 500;
	line-height: 1.5;
	color: var(--ink);
}

.toc-vitem.is-active .toc-vitem__text {
	color: #1e3a8a;
	font-weight: 600;
}

.tool-group {
	display: flex;
	flex-direction: column;
	gap: 8px;
	margin-bottom: 18px;
}

.tool-head {
	display: flex;
	justify-content: space-between;
}

.tool-pills {
	display: flex;
	gap: 8px;
	flex-wrap: wrap;
}

.tool-pill {
	flex: 1;
	min-width: 54px;
	min-height: 40px;
	border-radius: 8px;
	border: 1px solid var(--line);
	background-color: var(--paper-raised);
	color: var(--ink);
	font-size: 14px;
	display: flex;
	align-items: center;
	justify-content: center;
	cursor: pointer;
}

.tool-pill--active {
	background-color: var(--brand);
	border-color: var(--brand);
	color: var(--on-brand);
	font-weight: 600;
}

/* 补录时间抽屉 */
.timelog-help-btn {
	width: 24px;
	height: 24px;
	border-radius: 50%;
	border: 1.5px solid #94a3b8;
	display: flex;
	align-items: center;
	justify-content: center;
	cursor: pointer;
	transition: border-color 150ms ease, background-color 150ms ease;
}

.timelog-help-btn.is-active {
	border-color: #4f7df3;
	background-color: #eef3ff;
}

.timelog-help-btn__q {
	font-size: 13px;
	font-weight: 700;
	color: #64748b;
	line-height: 1;
}

.timelog-help-btn.is-active .timelog-help-btn__q {
	color: #3b5ec9;
}

.timelog-rule-card {
	padding: 12px 14px;
	border-radius: 12px;
	background: #f5f8ff;
	border: 1px solid rgba(79, 125, 243, 0.2);
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.timelog-rule-card__head {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 8px;
}

.timelog-rule-card__title {
	font-size: 13px;
	font-weight: 700;
	color: #2f5ac7;
}

.timelog-rule-card__close {
	font-size: 12px;
	font-weight: 600;
	color: #4f7df3;
	cursor: pointer;
}

.timelog-rule-card__item {
	font-size: 12px;
	line-height: 1.55;
	color: #334155;
}

.timelog-panel {
	display: flex;
	flex-direction: column;
	gap: 16px;
}

.timelog-meta {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 10px;
	flex-wrap: wrap;
}

.timelog-date-pill {
	font-size: 12px;
	font-weight: 600;
	color: #2f5ac7;
	background: #eef3ff;
	padding: 3px 10px;
	border-radius: 999px;
}

.timelog-pickers {
	display: flex;
	align-items: center;
	gap: 10px;
}

.timelog-picker-wrap {
	flex: 1;
	min-width: 0;
}

.timelog-box {
	padding: 12px 14px;
	border-radius: 12px;
	background-color: var(--paper-raised);
	border: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 4px;
	cursor: pointer;
}

.timelog-box__label {
	font-size: 12px;
	color: var(--ink-mute);
}

.timelog-box__val {
	font-size: 20px;
	font-weight: 700;
	color: var(--ink);
	line-height: 1.2;
}

.timelog-sep {
	font-size: 13px;
	color: var(--ink-mute);
	flex-shrink: 0;
}

.timelog-presets {
	display: flex;
	flex-direction: column;
	gap: 8px;
}

.timelog-presets__label {
	color: var(--ink-mute);
}

.timelog-preset-row {
	display: flex;
	align-items: center;
	gap: 8px;
	flex-wrap: wrap;
}

.timelog-preset-chip {
	padding: 6px 12px;
	border-radius: 999px;
	background: var(--paper-sunk);
	border: 1px solid var(--line-soft);
	font-size: 12px;
	color: var(--ink-soft);
	cursor: pointer;
}

.timelog-preset-chip:active {
	background: #eef3ff;
	color: #2f5ac7;
}

.timelog-feedback {
	padding: 10px 12px;
	border-radius: 10px;
	font-size: 13px;
	font-weight: 500;
}

.timelog-feedback.is-ok {
	background: #f1faf6;
	color: #1f6b4e;
}

.timelog-feedback.is-error {
	background: #fff1f2;
	color: #be364e;
}
</style>
