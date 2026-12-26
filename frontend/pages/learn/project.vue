<template>
	<view class="native-page">
		<TimeBackground />
		<view class="native-topbar">
			<view class="nav-icon" @click="handleBack"><up-icon name="arrow-left" size="20" color="#1a1a1a" /></view>
			<text class="nav-title">项目详情</text>
			<view class="nav-icon" @click="menuOpen = true"><up-icon name="more-dot-fill" size="20" color="#1a1a1a" /></view>
		</view>

		<view class="page-inner">
			<view v-if="loading" class="native-card"><text class="meta">正在读取项目详情…</text></view>
			<view v-else-if="errorMsg" class="native-card">
				<text class="card-title">{{ errorTitle }}</text>
				<text class="meta">{{ errorMsg }}</text>
				<view v-if="errorKind !== 'missing_param' && errorKind !== 'not_found' && errorKind !== 'forbidden'" class="primary-btn" @click="loadProject">重试</view>
				<view v-else class="primary-btn" @click="handleBack">返回学习中心</view>
			</view>

			<template v-else-if="project">
				<view class="native-card hero-card">
					<view class="hero-eyebrow">
						<text class="hero-goal-range num">{{ heroGoalRangeText }}</text>
						<text v-if="remainingBadge" class="hero-remain-pill num" :class="`is-${remainingBadge.tone}`">{{ remainingBadge.text }}</text>
					</view>
					<text class="hero-title">{{ project.title }}</text>
					<text v-if="project.stageTitle" class="hero-stage">{{ project.stageTitle }}</text>

					<view class="hero-progress-wrap">
						<view class="hero-progress-meta num">
							<text class="meta">第 {{ project.dayIndex || 1 }} / {{ project.totalDays || 1 }} 天{{ totalPhasesCount > 1 ? ` · 共 ${totalPhasesCount} 阶段` : '' }}</text>
							<text class="hero-progress-pct" :class="progressPctTone">{{ project.overallProgress ?? 0 }}%</text>
						</view>
						<view class="prog-segments">
							<view v-for="seg in progressSegments" :key="seg.idx" class="prog-seg-track">
								<view
									class="prog-seg-fill"
									:class="seg.done ? 'is-done' : 'is-active'"
									:style="{ width: `${seg.width}%` }"
								/>
							</view>
						</view>
					</view>

					<view v-if="['PAUSED','ARCHIVED'].includes(project.status)" class="primary-btn primary-btn--full" @click="restoreProject">恢复项目</view>
					<view v-else class="primary-btn primary-btn--full" @click="handleContinueDay">继续第 {{ project.dayIndex || 1 }} 天 →</view>
				</view>

				<!-- 2×2 快捷磁贴 -->
				<view class="tile-grid">
					<view class="native-card tile-card" @click="goKnowledge">
						<view class="tile-head">
							<view class="tile-title-wrap">
								<image class="tile-icon tile-icon--sm" src="/static/icons/project/knowledge.png" mode="aspectFit" />
								<text class="tile-title">知识目录</text>
							</view>
							<view v-if="project.weakCount" class="tile-alert-dot" />
						</view>
						<text class="tile-sub num" :class="{ 'is-danger': project.weakCount }">
							{{ project.weakCount ? `${project.weakCount} 项待巩固 ›` : '章节与掌握度 ›' }}
						</text>
					</view>

					<view class="native-card tile-card" @click="goMaterials">
						<view class="tile-title-wrap">
							<image class="tile-icon" src="/static/icons/project/materials.png" mode="aspectFit" />
							<text class="tile-title">项目资料</text>
						</view>
						<text class="tile-sub">课件与解析 ›</text>
					</view>

					<view class="native-card tile-card" @click="goMistakes">
						<view class="tile-title-wrap">
							<image class="tile-icon" src="/static/icons/project/mistakes.png" mode="aspectFit" />
							<text class="tile-title">错题本</text>
						</view>
						<text class="tile-sub">重做与问星图 ›</text>
					</view>

					<view class="native-card tile-card" @click="goNotes">
						<view class="tile-title-wrap">
							<image class="tile-icon" src="/static/icons/project/notes.png" mode="aspectFit" />
							<text class="tile-title">笔记</text>
						</view>
						<text class="tile-sub">要点与导出 ›</text>
					</view>
				</view>

				<!-- 精简进度与计划卡（方案 A：左文右数双行） -->
				<view class="native-card group-card">
					<text class="group-title">进度与计划</text>
					<view class="entry-row" @click="goPath">
						<view class="entry-copy">
							<text class="entry-name">学习路径</text>
							<text class="entry-sub">{{ project.stageTitle ? `当前：${project.stageTitle}` : '阶段目标与知识依赖' }}</text>
						</view>
						<text class="entry-val num">{{ pathProgressText }} ›</text>
					</view>
					<view class="entry-row" @click="goCalendar">
						<view class="entry-copy">
							<text class="entry-name">学习日历</text>
							<text class="entry-sub num">{{ calendarSubText }}</text>
						</view>
						<text class="entry-val num">{{ calendarProgressText }} ›</text>
					</view>
					<view class="entry-row entry-row--last" @click="goReport">
						<view class="entry-copy">
							<text class="entry-name">学习报告</text>
							<text class="entry-sub">学情复盘、用时与掌握度</text>
						</view>
						<text class="entry-val">›</text>
					</view>
				</view>

				<text v-if="project.__sample" class="sample-note">示例内容 · 真实接口待联调</text>
			</template>
		</view>

		<!-- 底部抽屉：顶部灰色抓手支持下滑关闭，点击上方遮罩也可关闭 -->
		<view v-if="menuOpen" class="sheet-mask" @click="closeMenu">
			<view
				class="sheet-panel"
				:class="{ 'is-dragging': sheetDragging }"
				:style="sheetPanelStyle"
				@click.stop
				@touchstart="onSheetTouchStart"
				@touchmove="onSheetTouchMove"
				@touchend="onSheetTouchEnd"
				@touchcancel="onSheetTouchEnd"
			>
				<view class="sheet-handle-bar" @mousedown="onSheetMouseDown">
					<view class="sheet-handle-pill" />
				</view>
				<text class="sheet-title">项目设置与历史</text>
				<view class="entry-row" @click="onViewProfileDraft">
					<view class="entry-copy"><text class="entry-name">查看项目画像与版本</text><text class="entry-sub">审阅当前有效画像字段与历史版本</text></view>
					<text class="entry-val">›</text>
				</view>
				<view class="entry-row" @click="onConfirmPause">
					<view class="entry-copy"><text class="entry-name">暂停本项目</text><text class="entry-sub">暂停后移出首页汇总，可随时恢复</text></view>
					<text class="entry-val">›</text>
				</view>
				<view class="entry-row entry-row--last" @click="onConfirmArchive">
					<view class="entry-copy"><text class="entry-name" style="color: #b5473d;">归档项目</text><text class="entry-sub">保留全部笔记、错题与学习报告供只读查阅</text></view>
					<text class="entry-val">›</text>
				</view>
			</view>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import { getProject, changeProjectLifecycle } from '@/api/v2/index.js';
import { formatMonthDay } from '@/utils/format.js';
import { createViewGuard } from '@/utils/viewGuard.js';
import { openDay, openPath, openCalendar, openKnowledge, openReport, openReview, goBackOr } from '@/utils/nav.js';

const routeOptions = ref({});
const project = ref(null);
const loading = ref(true);
const errorMsg = ref('');
const errorKind = ref('');
const menuOpen = ref(false);
const sheetDragY = ref(0);
const sheetDragging = ref(false);
let sheetStartY = 0;

const sheetPanelStyle = computed(() => (
	sheetDragY.value > 0 ? { transform: `translateY(${sheetDragY.value}px)` } : {}
));

function closeMenu() {
	sheetDragging.value = false;
	sheetDragY.value = 0;
	menuOpen.value = false;
}

function startSheetDrag(clientY) {
	sheetStartY = Number(clientY || 0);
	sheetDragging.value = true;
	sheetDragY.value = 0;
}

function moveSheetDrag(clientY) {
	if (!sheetDragging.value) return;
	const delta = Number(clientY || 0) - sheetStartY;
	sheetDragY.value = delta > 0 ? delta : 0;
}

function endSheetDrag() {
	if (!sheetDragging.value) return;
	const shouldClose = sheetDragY.value >= 64;
	sheetDragging.value = false;
	sheetDragY.value = 0;
	if (shouldClose) menuOpen.value = false;
}

function onSheetTouchStart(e) {
	const touch = e?.touches?.[0];
	if (touch) startSheetDrag(touch.clientY);
}

function onSheetTouchMove(e) {
	const touch = e?.touches?.[0];
	if (touch) moveSheetDrag(touch.clientY);
}

function onSheetTouchEnd() {
	endSheetDrag();
}

function onSheetMouseDown(e) {
	// #ifdef H5
	if (typeof window === 'undefined') return;
	startSheetDrag(e?.clientY);
	const onMove = (ev) => moveSheetDrag(ev?.clientY);
	const onUp = () => {
		window.removeEventListener('mousemove', onMove);
		window.removeEventListener('mouseup', onUp);
		endSheetDrag();
	};
	window.addEventListener('mousemove', onMove);
	window.addEventListener('mouseup', onUp);
	// #endif
}

function parseYmd(str) {
	if (!str) return null;
	const m = String(str).trim().match(/^(\d{4})-(\d{1,2})-(\d{1,2})/);
	if (!m) return null;
	return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
}

function formatCompactMd(str) {
	if (!str) return '';
	const m = String(str).trim().match(/^(\d{4})-(\d{1,2})-(\d{1,2})/);
	if (m) return `${Number(m[2])}月${Number(m[3])}日`;
	return String(str).replace(/\s+/g, '');
}

const heroGoalRangeText = computed(() => {
	const p = project.value || {};
	const goalText = String(p.goal || '').trim() || '阶段学习';
	const startRaw = p.startDate || p.createdDate || (p.createdAt ? String(p.createdAt).slice(0, 10) : '') || p.todayDate || '';
	const endRaw = p.examDate || p.endDate || p.targetDate || '';
	const startMd = formatCompactMd(startRaw);
	const endMd = formatCompactMd(endRaw);
	if (startMd && endMd) return `${goalText} · ${startMd} 至 ${endMd}`;
	if (endMd) return `${goalText} · 至 ${endMd}`;
	if (startMd) return `${goalText} · ${startMd} 起`;
	return goalText;
});

const remainingBadge = computed(() => {
	const p = project.value || {};
	const endDate = parseYmd(p.examDate || p.endDate || p.targetDate || '');
	if (!endDate) return null;
	const now = new Date();
	const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
	const diff = Math.round((endDate.getTime() - today.getTime()) / 86400000);
	if (diff > 0) return { text: `还剩 ${diff} 天`, tone: 'blue' };
	if (diff === 0) return { text: '今天截止', tone: 'warn' };
	return { text: `已过 ${Math.abs(diff)} 天`, tone: 'muted' };
});

const totalPhasesCount = computed(() => {
	const p = project.value || {};
	const n = Number(p.totalPhases || p.phaseCount || 0);
	return n > 1 ? Math.min(n, 8) : 1;
});

const progressSegments = computed(() => {
	const count = totalPhasesCount.value;
	const pct = Math.max(0, Math.min(100, Number(project.value?.overallProgress ?? 0)));
	const step = 100 / count;
	return Array.from({ length: count }, (_, idx) => {
		const raw = ((pct - idx * step) / step) * 100;
		const width = Math.max(0, Math.min(100, Math.round(raw * 10) / 10));
		return { idx, width, done: width >= 99.5 };
	});
});

const progressPctTone = computed(() => {
	const pct = Number(project.value?.overallProgress ?? 0);
	if (pct >= 100) return 'is-done';
	if (pct > 0) return 'is-active';
	return '';
});

const pathProgressText = computed(() => {
	const p = project.value || {};
	const totalPhases = Number(p.totalPhases || p.phaseCount || 0);
	const phaseIndex = Number(p.phaseIndex || 0);
	if (totalPhases > 0 && phaseIndex > 0) return `第 ${phaseIndex} / ${totalPhases} 阶段`;
	if (totalPhases > 0) return `共 ${totalPhases} 阶段`;
	if (Number(p.totalDays || 0) > 0) return `${p.totalDays} 个学习日`;
	return '查看路径';
});

const calendarSubText = computed(() => {
	const p = project.value || {};
	const parts = [];
	if (p.todayDate) parts.push(p.todayDate);
	const phaseDay = Number(p.phaseDayIndex || 0);
	if (phaseDay > 0) {
		parts.push(`本阶段第 ${phaseDay} 天`);
	} else if (!parts.length) {
		parts.push('按日历查看每日安排');
	}
	return parts.join(' · ');
});

const calendarProgressText = computed(() => {
	const p = project.value || {};
	const total = Number(p.totalDays || 0);
	const idx = Number(p.dayIndex || 0);
	if (total > 0 && idx > 0) return `第 ${idx} / ${total} 天`;
	if (total > 0) return `共 ${total} 天`;
	return '';
});

const guard = createViewGuard();

const errorTitle = computed(() => ({
	unavailable: '项目详情暂不可用',
	forbidden: '无权查看该项目',
	not_found: '学习项目不存在',
	missing_param: '缺少项目参数'
}[errorKind.value] || '加载失败'));

async function loadProject() {
	const pid = String(routeOptions.value.projectId || '').trim();
	const token = guard.begin({ userId: uni.getStorageSync('userId') || '', projectId: pid });
	loading.value = true;
	errorMsg.value = '';
	errorKind.value = '';
	try {
		const data = await getProject(pid, routeOptions.value);
		if (!token.isValid()) return;
		project.value = data;
	} catch (err) {
		if (!token.isValid()) return;
		project.value = null;
		errorKind.value = err?.kind || 'error';
		errorMsg.value = err?.message || '项目详情读取失败。';
	} finally {
		if (token.isValid()) loading.value = false;
	}
}

onLoad((opts) => { routeOptions.value = opts || {}; });
onShow(() => { loadProject(); });

const handleBack = () => goBackOr(() => uni.switchTab({ url: '/pages/learn/index' }));
const handleContinueDay = () => {
	if (!project.value?.projectId) return;
	if (!project.value.todayDayId) {
		openCalendar({ projectId: project.value.projectId });
		return;
	}
	openDay({ projectId: project.value.projectId, dayId: project.value.todayDayId });
};
const goPath = () => project.value?.projectId && openPath({ projectId: project.value.projectId });
const goCalendar = () => project.value?.projectId && openCalendar({ projectId: project.value.projectId });
const goReport = () => project.value?.projectId && openReport({ projectId: project.value.projectId, dayId: project.value.todayDayId || '' });
const goKnowledge = () => project.value?.projectId && openKnowledge({ projectId: project.value.projectId });
const goMaterials = () => project.value?.projectId && uni.navigateTo({ url: `/pages/library/personal-resources?projectId=${encodeURIComponent(project.value.projectId)}` });
const goMistakes = () => project.value?.projectId && uni.navigateTo({ url: `/pages/home/mistake-book?projectId=${encodeURIComponent(project.value.projectId)}&projectTitle=${encodeURIComponent(project.value.title)}` });
const goNotes = () => project.value?.projectId && uni.navigateTo({ url: `/pages/home/study-notes?projectId=${encodeURIComponent(project.value.projectId)}&projectTitle=${encodeURIComponent(project.value.title)}` });

function onViewProfileDraft() {
	menuOpen.value = false;
	if (!project.value?.projectId || !project.value?.draftId) {
		uni.showToast({ title: '当前没有可查看的画像草稿', icon: 'none' });
		return;
	}
	openReview({ projectId: project.value.projectId, draftId: project.value.draftId, kind: project.value.draftKind || 'profile' });
}

async function restoreProject(){
    const p=project.value;
    try{
        await changeProjectLifecycle({projectId:p.projectId,action:p.status==='ARCHIVED'?'RESTORE':'RESUME',expectedVersion:p.version});
        await loadProject();
    }catch(e){uni.showToast({title:e.message||'恢复失败',icon:'none'})}
}
function onConfirmPause() {
	menuOpen.value = false;
	if (!project.value?.projectId) return;
	uni.showModal({
		title: `暂停「${project.value?.title}」`,
		content: '暂停后该项目将移出首页今日汇总，已有进度、笔记与错题全部保留，可随时在学习中心恢复。',
		confirmText: '确认暂停',
		confirmColor: '#b5473d',
		success: async (res) => {
			if (!res.confirm) return;
			try {
				await changeProjectLifecycle({
					projectId: project.value.projectId,
					action: 'PAUSE',
					expectedVersion: project.value.version
				}, routeOptions.value);
				uni.showToast({ title: '已暂停项目', icon: 'none' });
				loadProject();
			} catch (err) {
				uni.showToast({ title: err?.message || '暂停操作暂不可用', icon: 'none' });
			}
		}
	});
}

function onConfirmArchive() {
	menuOpen.value = false;
	if (!project.value?.projectId) return;
	uni.showModal({
		title: `归档「${project.value?.title}」`,
		content: '归档后项目转为只读历史记录，不再推送每日安排，原错题与笔记可继续全局检索。',
		confirmText: '确认归档',
		confirmColor: '#b5473d',
		success: async (res) => {
			if (!res.confirm) return;
			try {
				await changeProjectLifecycle({
					projectId: project.value.projectId,
					action: 'ARCHIVE',
					expectedVersion: project.value.version
				}, routeOptions.value);
				uni.showToast({ title: '项目已归档', icon: 'none' });
				loadProject();
			} catch (err) {
				uni.showToast({ title: err?.message || '归档操作暂不可用', icon: 'none' });
			}
		}
	});
}
</script>

<style lang="scss" scoped>
.native-page { position: relative; isolation: isolate; min-height: 100vh; }
.native-topbar { position: sticky; top: 0; z-index: 20; height: 88rpx; padding: calc(var(--status-bar-height, 0px) + 8rpx) 24rpx 8rpx; display: flex; align-items: center; justify-content: space-between; max-width: 760px; margin: 0 auto; box-sizing: content-box; }
.nav-icon { width: 68rpx; height: 68rpx; border-radius: 20rpx; background: rgba(255,255,255,.72); border: 1rpx solid rgba(57,82,105,.08); display: flex; align-items: center; justify-content: center; cursor: pointer; }
.nav-title { font-size: 32rpx; font-weight: 700; color: var(--a3-text-main); }
.page-inner { position: relative; z-index: 1; padding: 12rpx 28rpx 64rpx; max-width: 760px; margin: 0 auto; display: flex; flex-direction: column; gap: 22rpx; box-sizing: border-box; }
.native-card { background: rgba(255,255,255,.9); border: 1rpx solid var(--a3-border-light); border-radius: 26rpx; box-shadow: var(--a3-shadow-card); padding: 28rpx; box-sizing: border-box; }
.hero-card { display: flex; flex-direction: column; gap: 12rpx; }
.hero-eyebrow { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; }
.hero-goal-range { flex: 1; min-width: 0; font-size: 24rpx; color: var(--a3-text-muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.hero-remain-pill { font-size: 21rpx; font-weight: 600; padding: 4rpx 14rpx; border-radius: 999rpx; flex-shrink: 0; }
.hero-remain-pill.is-blue { background: #edf2ff; color: #2f5ac7; }
.hero-remain-pill.is-warn { background: #fef6e7; color: #9a6500; }
.hero-remain-pill.is-muted { background: #f1f5f9; color: #64748b; }
.hero-title { font-size: 38rpx; line-height: 1.3; font-weight: 700; color: var(--a3-text-main); }
.hero-stage { font-size: 26rpx; color: #526072; }
.hero-progress-wrap { display: flex; flex-direction: column; gap: 8rpx; margin-top: 4rpx; }
.hero-progress-meta { display: flex; align-items: center; justify-content: space-between; }
.hero-progress-pct { font-size: 24rpx; font-weight: 700; color: var(--a3-text-main); }
.hero-progress-pct.is-active { color: #2f5ac7; }
.hero-progress-pct.is-done { color: #1f6b4e; }
.meta { font-size: 24rpx; color: var(--a3-text-muted); }
.num { font-variant-numeric: tabular-nums; }
.prog-segments { display: flex; align-items: center; gap: 10rpx; }
.prog-seg-track { flex: 1; height: 12rpx; border-radius: 999rpx; background: #edf1f7; overflow: hidden; }
.prog-seg-fill { height: 100%; border-radius: 999rpx; transition: width 0.25s cubic-bezier(0.22, 1, 0.36, 1); }
.prog-seg-fill.is-active { background: linear-gradient(90deg, #6d95f8 0%, #4f7df3 100%); }
.prog-seg-fill.is-done { background: #2b8a66; }
.primary-btn { min-height: 46px; border-radius: 20rpx; background: var(--a3-primary); color: #ffffff; font-size: 28rpx; font-weight: 600; display: flex; align-items: center; justify-content: center; margin-top: 8rpx; cursor: pointer; }
.tile-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18rpx; }
.tile-card { padding: 24rpx; display: flex; flex-direction: column; justify-content: space-between; gap: 14rpx; cursor: pointer; }
.tile-head { display: flex; align-items: center; justify-content: space-between; gap: 8rpx; }
.tile-title-wrap { display: flex; align-items: center; gap: 12rpx; min-width: 0; }
.tile-icon { width: 38rpx; height: 38rpx; flex-shrink: 0; }
.tile-icon--sm { transform: scale(0.84); }
.tile-title { font-size: 28rpx; font-weight: 600; color: var(--a3-text-main); }
.tile-alert-dot { width: 12rpx; height: 12rpx; border-radius: 999rpx; background: #c24135; flex-shrink: 0; }
.tile-sub { font-size: 23rpx; color: var(--a3-text-sub); }
.tile-sub.is-danger { color: #b5473d; font-weight: 600; }
.group-card { display: flex; flex-direction: column; padding: 24rpx 28rpx 16rpx; }
.group-title { font-size: 24rpx; font-weight: 600; color: var(--a3-text-sub); margin-bottom: 6rpx; }
.entry-row { display: flex; align-items: center; justify-content: space-between; gap: 16rpx; padding: 20rpx 0; border-bottom: 1rpx solid var(--a3-border-light); cursor: pointer; }
.entry-row--last { border-bottom: none; padding-bottom: 6rpx; }
.entry-copy { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4rpx; }
.entry-name { font-size: 28rpx; font-weight: 500; color: var(--a3-text-main); }
.entry-sub { font-size: 23rpx; color: var(--a3-text-sub); }
.entry-val { font-size: 25rpx; color: var(--a3-text-muted); flex-shrink: 0; }
.sample-note { text-align: center; font-size: 22rpx; color: var(--a3-text-sub); }
.sheet-mask { position: fixed; inset: 0; z-index: 120; background: rgba(26,32,44,.42); display: flex; flex-direction: column; justify-content: flex-end; }
.sheet-panel { background: #ffffff; border-radius: 30rpx 30rpx 0 0; padding: 12rpx 32rpx calc(30rpx + env(safe-area-inset-bottom, 0px)); max-width: 760px; width: 100%; margin: 0 auto; box-sizing: border-box; transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1); }
.sheet-panel.is-dragging { transition: none; }
.sheet-handle-bar { width: 100%; padding: 8rpx 0 22rpx; display: flex; align-items: center; justify-content: center; cursor: grab; }
.sheet-handle-pill { width: 72rpx; height: 8rpx; border-radius: 999px; background: #d5dbe3; }
.sheet-title { font-size: 32rpx; font-weight: 700; color: var(--a3-text-main); margin-bottom: 12rpx; display: block; }
</style>
