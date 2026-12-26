<template>
	<view class="native-page">
		<TimeBackground />
		<view class="native-topbar">
			<view class="nav-icon" @click="handleBack"><up-icon name="arrow-left" size="20" color="#1a1a1a" /></view>
			<text class="nav-title">{{ topTitle }}</text>
			<view class="nav-spacer"></view>
		</view>

		<view class="page-inner">
			<view v-if="loading" class="native-card"><text class="meta">正在读取草稿详情…</text></view>
			<view v-else-if="errorMsg" class="native-card">
				<text class="sec-title">读取失败</text>
				<text class="meta">{{ errorMsg }}</text>
				<view class="primary-btn" @click="loadDraft">重试</view>
			</view>

			<template v-else-if="draft">
				<view class="head-block">
					<view class="flow-stepper">
						<template v-for="(st, sIdx) in flowSteps" :key="st.key">
							<view v-if="sIdx > 0" class="flow-arrow">›</view>
							<view
								class="flow-step"
								:class="{ 'is-active': sIdx === currentStepIndex, 'is-done': sIdx < currentStepIndex }"
							>
								<text class="flow-step__num num">{{ sIdx < currentStepIndex ? '✓' : sIdx + 1 }}</text>
								<text class="flow-step__label">{{ st.label }}</text>
							</view>
						</template>
					</view>

					<view class="hero-row">
						<view class="hero-left">
							<text class="hero-subject">{{ projectSubject }}</text>
							<text v-if="projectGoalTag" class="hero-goal">{{ projectGoalTag }}</text>
						</view>
						<view class="hero-right">
							<view class="hero-status" :class="`is-${statusTone}`">
								<view class="hero-status__dot"></view>
								<text>{{ statusLabel }}</text>
							</view>
							<text class="hero-ver num">v{{ draft.version }}</text>
						</view>
					</view>
				</view>

				<view v-if="conflict409" class="alert-card alert-card--warn">
					<text class="alert-title">{{ conflict409.message }}</text>
					<text v-for="(c, idx) in conflict409.changes" :key="idx" class="alert-item">· {{ c }}</text>
					<view class="secondary-btn" @click="reloadLatest">载入最新版本{{ conflict409.latestVersion ? ` v${conflict409.latestVersion}` : '' }}</view>
				</view>

				<view v-if="deficit422" class="alert-card alert-card--danger">
					<text class="alert-title">时间预算存在缺口（差额 {{ deficit422.deficitMinutes }} 分钟）</text>
					<text class="alert-item">{{ deficit422.message }}</text>
					<text class="meta">涉及日期：{{ (deficit422.conflictDates || []).join('、') }}</text>
				</view>

				<view v-if="confirmedReceipt" class="alert-card alert-card--ok">
					<text class="alert-title">✓ 已确认 {{ confirmedReceipt.receiptId || "" }}</text>
					<text class="alert-item">{{ nextStepHint }}</text>
				</view>

				<view v-if="displayChanges.length" class="native-card block-card">
					<view class="cal-head">
						<text class="sec-title">本次变更</text>
						<text class="count-pill num">共 {{ displayChanges.length }} 项</text>
					</view>
					<view class="diff-list">
						<view v-for="(ch, i) in displayChanges" :key="i" class="diff-row">
							<text class="diff-tag" :class="`diff-tag--${normalizeDiffKind(ch.kind)}`">{{ diffLabel(ch.kind) }}</text>
							<text class="diff-text">{{ ch.text }}</text>
						</view>
					</view>
				</view>

				<!-- 画像草稿 -->
				<template v-if="kind === 'profile'">
					<view v-for="(group, gIdx) in displayProfileGroups" :key="group.groupId" class="native-card block-card">
						<view class="cal-head">
							<text class="sec-title">{{ group.title }}</text>
							<text v-if="gIdx === 0" class="group-hint">点卡片可编辑</text>
						</view>
						<view class="fact-tile-list">
							<view
								v-for="fact in group.facts"
								:key="fact.factId"
								class="fact-tile"
								:class="{ 'is-warn': factSourceTone(fact) === 'warn' }"
								@click="openEditFact(fact)"
							>
								<view class="fact-tile__main">
									<view class="fact-tile__top">
										<text class="fact-tile__label">{{ fact.label }}</text>
										<view class="fact-tile__pill" :class="`is-${factSourceTone(fact)}`">
											<view class="fact-tile__pill-icon" :class="`is-${factSourceTone(fact)}`" aria-hidden="true"></view>
											<text>{{ factSourceLabel(fact) }}</text>
										</view>
									</view>
									<text class="fact-tile__val num">{{ fact.typedValue }}</text>
									<text v-if="fact.impact" class="fact-tile__impact">{{ fact.impact }}</text>
								</view>
								<view class="fact-tile__edit" aria-hidden="true"></view>
							</view>
						</view>
					</view>

					<view v-if="draft.calendar?.expanded || calendarBudgetFacts.length" class="native-card block-card">
						<view class="cal-head">
							<view class="cal-title-col">
								<text class="sec-title">日历预算核对</text>
								<view v-if="draft.calendar?.expanded" class="cal-summary-row num">
									<text class="cal-summary-text">{{ draft.calendar.expanded.studyDays }} 个学习日 · 共 {{ formatBudgetHours(draft.calendar.expanded.totalMinutes) }}（{{ draft.calendar.expanded.totalMinutes }} 分钟）</text>
								</view>
							</view>
							<view v-if="draft.calendar?.expanded" class="cal-toggle-pill" @click="showCalDetail = !showCalDetail">
								<text>{{ showCalDetail ? '收起' : '明细' }}</text>
								<view class="cal-toggle-chevron" :class="{ 'is-open': showCalDetail }"></view>
							</view>
						</view>

						<!-- 每日可用时长等时间预算项归入日历卡内，支持直接点击编辑 -->
						<view v-if="calendarBudgetFacts.length" class="fact-tile-list">
							<view
								v-for="fact in calendarBudgetFacts"
								:key="fact.factId"
								class="fact-tile"
								:class="{ 'is-warn': factSourceTone(fact) === 'warn' }"
								@click="openEditFact(fact)"
							>
								<view class="fact-tile__main">
									<view class="fact-tile__top">
										<text class="fact-tile__label">{{ fact.label }}</text>
										<view class="fact-tile__pill" :class="`is-${factSourceTone(fact)}`">
											<view class="fact-tile__pill-icon" :class="`is-${factSourceTone(fact)}`" aria-hidden="true"></view>
											<text>{{ factSourceLabel(fact) }}</text>
										</view>
									</view>
									<text class="fact-tile__val num">{{ fact.typedValue }}</text>
								</view>
								<view class="fact-tile__edit" aria-hidden="true"></view>
							</view>
						</view>

						<view v-if="calStartDate || calEndDate" class="cal-deadline-row num">
							<view v-if="calStartDate" class="cal-range-pill is-start">
								<view class="cal-range-dot is-start"></view>
								<text>起始日 · {{ formatMonthDay(calStartDate) }}</text>
							</view>
							<view v-if="calEndDate" class="cal-range-pill is-exam">
								<view class="cal-range-dot is-exam"></view>
								<text>截止日 · {{ formatMonthDay(calEndDate) }}</text>
							</view>
						</view>

						<!-- 交互式逐日学时柱状节奏条（超出 9 天支持触控滑动、鼠标拖拽与滚轮横滑，起始日翠绿、截止日暖金） -->
						<view
							v-if="calChartDays.length"
							id="cal-chart-scroll"
							class="cal-chart-scroll"
							:class="{ 'is-scrollable': calChartDays.length > 9, 'is-grabbing': calChartDragging }"
							@mousedown="onChartMouseDown"
							@wheel="onChartWheel"
						>
							<view class="cal-chart" :class="{ 'cal-chart--scroll': calChartDays.length > 9 }">
								<view
									v-for="cd in calChartDays"
									:key="cd.date"
									class="cal-bar-col"
									:class="{ 'is-selected': cd.date === selectedCalDate, 'is-scroll': calChartDays.length > 9 }"
									@click="onSelectCalBar(cd.date)"
								>
									<view class="cal-bar-track">
										<view
											class="cal-bar"
											:class="{
												'is-off': cd.off,
												'is-start': !cd.off && cd.isStart,
												'is-exam': !cd.off && cd.isExam,
												'is-selected': cd.date === selectedCalDate
											}"
											:style="{ height: `${cd.barHeightRpx}rpx` }"
										></view>
									</view>
									<text
										class="cal-bar-day num"
										:class="{
											'is-off': cd.off,
											'is-start': cd.isStart,
											'is-exam': cd.isExam,
											'is-selected': cd.date === selectedCalDate
										}"
									>
										{{ cd.dayLabel }}
									</text>
								</view>
							</view>
						</view>

						<!-- 点击柱子后的当日具体时间预算提示条 -->
						<view v-if="selectedCalDay" class="cal-bar-readout num">
							<view class="cal-readout-left">
								<view
									class="cal-readout-dot"
									:class="{
										'is-off': selectedCalDay.off,
										'is-start': !selectedCalDay.off && selectedCalDay.isStart,
										'is-exam': !selectedCalDay.off && selectedCalDay.isExam
									}"
								></view>
								<text class="cal-readout-date">{{ formatDate(selectedCalDay.date) }}</text>
								<text v-if="selectedCalDay.isStart" class="cal-readout-tag is-start">起始日</text>
								<text v-if="selectedCalDay.isExam" class="cal-readout-tag is-exam">截止日</text>
							</view>
							<text class="cal-readout-val" :class="{ 'is-off': selectedCalDay.off }">
								{{ selectedCalDay.off ? `${selectedCalDay.reason || '休息'} · 0 分钟` : `计划学习 ${selectedCalDay.minutes} 分钟` }}
							</text>
						</view>

						<view v-if="showCalDetail" class="cal-detail-list">
							<view v-for="d in draft.calendar.expanded.days" :key="d.date" class="cal-detail-row">
								<text class="meta num">{{ formatDate(d.date) }}</text>
								<text class="meta num">{{ d.off ? (d.reason || '休息') : `${d.minutes} 分钟` }}</text>
							</view>
						</view>
					</view>
				</template>

				<!-- 路径草稿 -->
				<template v-else-if="kind === 'path'">
					<view class="native-card block-card">
						<text class="sec-title">总预算与资料范围</text>
						<text class="fact-val num">{{ draft.totalStudyDays }} 个学习日 · 共 {{ formatMinutes(draft.totalMinutes) }}（{{ draft.totalMinutes || 0 }} 分钟）</text>
						<text v-if="draft.dateRange" class="meta">{{ draft.dateRange }}</text>
						<text v-if="draft.minimumMinutes" class="meta num">
							最低建议学时：{{ draft.minimumMinutes }} 分钟{{ draft.deficitMinutes > 0 ? `（当前差额 ${draft.deficitMinutes} 分钟）` : '（当前预算可覆盖）' }}
						</text>
						<text v-if="draft.estimateBasis" class="caption">估算依据：{{ draft.estimateBasis }}</text>
						<text v-if="draft.materialScope" class="meta">资料范围：{{ formatMaterialScope(draft.materialScope) }}</text>
						<text v-if="draft.tradeoffNote" class="meta">取舍说明：{{ draft.tradeoffNote }}</text>
						<view v-if="draft.budgetOptions && draft.budgetOptions.length" class="budget-opt-list">
							<text class="caption" style="font-weight: 600;">预算调整备选：</text>
							<text v-for="(opt, oi) in draft.budgetOptions" :key="oi" class="caption">· {{ formatBudgetOption(opt) }}</text>
						</view>
						<view v-if="draft.alternatives && draft.alternatives.length" class="budget-opt-list">
							<text class="caption" style="font-weight: 600;">备选方案：</text>
							<text v-for="(alt, ai) in draft.alternatives" :key="ai" class="caption">· {{ formatAlternative(alt) }}</text>
						</view>
						<view v-for="(r, ri) in (draft.risks || [])" :key="ri" class="risk-note">
							<text class="caption">遗漏风险：{{ r }}</text>
						</view>
					</view>

					<view class="native-card block-card">
						<text class="sec-title">阶段详情与先修依赖</text>
						<view v-for="ph in (draft.phases || [])" :key="ph.phaseId" class="phase-row">
							<view class="fact-head">
								<text class="fact-val">{{ ph.title }}</text>
								<text class="caption num">{{ formatPhaseWeight(ph) }}</text>
							</view>
							<text v-if="ph.dateRange" class="caption num">周期：{{ ph.dateRange }}</text>
							<text class="meta">目标：{{ ph.goal }}</text>
							<text v-if="ph.strategy" class="meta">教学方式：{{ ph.strategy }}</text>
							<text v-if="ph.reason" class="caption">安排理由：{{ ph.reason }}</text>
							<text v-if="formatTextList(ph.dependencies)" class="caption">阶段依赖：{{ formatTextList(ph.dependencies) }}</text>
							<text v-if="formatTextList(ph.required)" class="caption">必学重点：{{ formatTextList(ph.required) }}</text>
							<text v-if="formatTextList(ph.optional)" class="caption">选学/可压缩：{{ formatTextList(ph.optional) }}</text>
							<text v-if="formatTextList(ph.materials)" class="caption">涉及资料：{{ formatTextList(ph.materials) }}</text>
							<text v-if="ph.acceptance" class="caption">验收标准：{{ ph.acceptance }}</text>
							<view v-if="ph.nodes && ph.nodes.length" class="phase-nodes">
								<view v-for="n in ph.nodes" :key="n.nodeId" class="phase-node-item">
									<text class="phase-node-title">· {{ n.title }}</text>
									<text v-if="n.goal" class="caption">{{ n.goal }}</text>
									<text v-if="n.requires && n.requires.length" class="caption">前置依赖：{{ resolveNodeNames(n.requires) }}</text>
								</view>
							</view>
						</view>
					</view>
				</template>

				<!-- 每日计划草稿 -->
				<template v-else>
					<view class="native-card block-card">
						<text class="sec-title">全周期逐日安排与时长核算</text>
						<text class="fact-val num">
							{{ draft.totalStudyDays || draft.studyDays || (draft.days || []).length }} 个学习日 · 共 {{ formatMinutes(draft.totalMinutes || 0) }}（{{ draft.totalMinutes || 0 }} 分钟）
						</text>
						<text v-if="planTotalCheckText" class="caption num">{{ planTotalCheckText }}</text>
						<view v-for="d in (draft.days || [])" :key="d.date" class="plan-day-row">
							<view class="fact-head">
								<text class="meta num">{{ formatDate(d.date) }}{{ d.dayIndex ? ` · 第 ${d.dayIndex} 天` : '' }}{{ d.stageTitle ? ` · ${d.stageTitle}` : '' }}</text>
								<text class="meta num">{{ d.off ? d.reason : `${d.minutes} 分` }}</text>
							</view>
							<text class="fact-val" :style="{ color: d.off ? '#8a93a3' : '' }">{{ d.title }}</text>
							<text v-if="d.objective" class="caption">当日目标：{{ d.objective }}</text>
							<text v-if="!d.off" class="budget-breakdown num">{{ formatDayBudget(d) }}</text>
							<view v-if="d.units && d.units.length" class="units-mini">
								<view v-for="(u, ui) in d.units" :key="u.unitId || ui" class="unit-mini-card">
									<view class="fact-head">
										<text class="unit-mini-title">{{ ui + 1 }}. {{ u.title }}</text>
										<text class="caption num">{{ u.minutes }} 分</text>
									</view>
									<text v-if="u.activities && u.activities.length" class="caption">活动：{{ u.activities.join('；') }}</text>
									<text v-if="u.materialScope" class="caption">资料/位置：{{ formatMaterialScope(u.materialScope) }}</text>
									<text v-if="u.criterion" class="caption">完成标准：{{ u.criterion }}</text>
									<text v-if="u.practiceType" class="caption">练习形式：{{ u.practiceType }}</text>
								</view>
							</view>
						</view>
					</view>
				</template>

				<text v-if="draft.__sample" class="sample-note">示例内容 · 真实接口待联调</text>
			</template>
		</view>

		<view v-if="confirmedReceipt" class="bottom-bar"><view class="bottom-bar__inner">
 <view class="primary-btn primary-btn--flex" @click="resume">{{ kind === 'profile' ? '选择学习资料' : kind === 'path' ? '查看计划生成进度' : '开始学习' }}</view>
</view></view>
		<view v-else-if="draft" class="bottom-bar">
			<view class="bottom-bar__inner">
				<view class="ask-btn-wrap">
					<view v-if="showChatBubble" class="ask-bubble" @click="handleBackToChat">
						<view class="ask-bubble__pulse" />
						<text class="ask-bubble__text">{{ currentChatTip }}</text>
						<text class="ask-bubble__close" @click.stop="dismissChatBubble">×</text>
						<view class="ask-bubble__arrow" />
					</view>
					<view
						class="ask-btn"
						role="button"
						aria-label="回对话修改"
						title="回对话修改"
						@click="handleBackToChat"
					>
						<view class="ask-btn__ai-icon" />
					</view>
				</view>
				<view
					class="primary-btn primary-btn--flex"
					:class="{ disabled: submitting || Boolean(conflict409) || Boolean(confirmedReceipt) }"
					@click="handleConfirm"
				>{{ submitting ? '正在确认…' : confirmBtnLabel }}</view>
			</view>
		</view>

		<view v-if="editOpen" class="sheet-mask" @click.self="editOpen = false">
			<view class="sheet-panel">
				<text class="sec-title">修改「{{ editingFact?.label }}」</text>
				<text class="caption" style="margin: 8rpx 0 16rpx; display: block;">修改后将生成新的草稿版本，旧版本自动转为只读。</text>
				<textarea v-model="editValue" class="edit-textarea" auto-height maxlength="300" />
				<view class="primary-btn" style="margin-top: 20rpx;" @click="saveFactEdit">{{ savingEdit ? '保存中…' : '保存修改' }}</view>
			</view>
		</view>
	</view>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import { getDraft, patchDraft, confirmDraft } from '@/api/v2/index.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { formatDate, formatMinutes, formatMonthDay } from '@/utils/format.js';
import { openChat, goBackOr } from '@/utils/nav.js';

const routeOptions = ref({});
const kind = ref('profile');
const draft = ref(null);
const loading = ref(true);
const errorMsg = ref('');
const submitting = ref(false);
const conflict409 = ref(null);
const deficit422 = ref(null);
const confirmedReceipt = ref(null);
const showCalDetail = ref(false);
const selectedCalDate = ref('');
const calChartDragging = ref(false);
let calChartDragged = false;
const editOpen = ref(false);
const editingFact = ref(null);
const editValue = ref('');
const savingEdit = ref(false);

const topTitle = computed(() => (kind.value === 'profile' ? '确认学习画像' : kind.value === 'path' ? '确认学习路径' : '确认每日计划'));
const pageTitle = computed(() => (kind.value === 'profile' ? '核对你的学习画像' : kind.value === 'path' ? '核对学习路径与阶段' : '核对全周期每日计划'));
const pageLead = computed(() => {
	if (kind.value === 'profile') return '点击任意一项即可修改，确认后进入资料选择。';
	if (kind.value === 'path') return '确认阶段顺序、资料范围与时间取舍后，星图将为你细化每一天的学习单元。';
	return '确认前可查看全部日期的单元安排；确认后将优先准备首日教学内容，并滚动准备后续 2–3 天。';
});
const confirmBtnLabel = computed(() => (kind.value === 'profile' ? '确认画像' : kind.value === 'path' ? '确认路径' : '确认计划'));
const statusLabel = computed(() => (confirmedReceipt.value ? '已确认' : conflict409.value ? '旧版本只读' : '待确认'));
const statusTone = computed(() => (confirmedReceipt.value ? 'ok' : conflict409.value ? 'danger' : 'pending'));
const currentStepIndex = computed(() => (kind.value === 'profile' ? 0 : kind.value === 'path' ? 1 : 2));
const flowSteps = computed(() => [
	{ key: 'profile', label: '核对画像' },
	{ key: 'material', label: kind.value === 'path' ? '定路径' : '选资料' },
	{ key: 'plan', label: '定计划' }
]);
const projectTitleParts = computed(() => {
	const raw = String(draft.value?.projectTitle || '').trim();
	if (!raw) return { subject: '', goal: '' };
	const parts = raw.split(/\s*[·•—|]\s*/).filter(Boolean);
	if (parts.length >= 2) {
		return { subject: parts[0], goal: parts.slice(1).join(' · ') };
	}
	return { subject: raw, goal: '' };
});
const projectSubject = computed(() => projectTitleParts.value.subject || pageTitle.value);
const projectGoalTag = computed(() => projectTitleParts.value.goal);
const nextStepHint = computed(() => {
	if (kind.value === 'profile') return '下一步：进入资料选择与上传环节，提前上传的文件已保留解析进度。';
	if (kind.value === 'path') return '下一步：星图正在按已确认路径生成全周期逐日计划草稿。';
	return '下一步：已开始后台准备第 1 天详细教学内容，可退出应用，稍后返回查看进度。';
});

function normalizeDiffKind(k) {
	const raw = String(k || '').toLowerCase();
	if (raw === 'add' || raw === 'added') return 'add';
	if (raw === 'modify' || raw === 'modified' || raw === 'update' || raw === 'updated') return 'modify';
	if (raw === 'remove' || raw === 'removed' || raw === 'delete' || raw === 'deleted') return 'remove';
	return 'keep';
}

const displayChanges = computed(() => (draft.value?.changes || []).filter(ch => normalizeDiffKind(ch?.kind) !== 'keep'));

const diffLabel = (k) => {
	const kindKey = normalizeDiffKind(k);
	return kindKey === 'add' ? '新增' : kindKey === 'remove' ? '排除' : kindKey === 'modify' ? '调整' : '保持';
};

const FACT_KIND_LABELS = {
	stated: '用户自述',
	inferred: '星图推断 · 请核对',
	default: '默认建议',
	material: '来自资料',
	confirmed: '已确认',
	unknown: '待补充'
};

function factSourceTone(fact) {
	const k = String(fact?.kind || '').toLowerCase();
	if (k === 'inferred' || k === 'unknown') return 'warn';
	if (k === 'material') return 'blue';
	return 'muted';
}

function factSourceLabel(fact) {
	if (!fact) return '';
	if (fact.kindLabel) return fact.kindLabel;
	const k = String(fact.kind || '').toLowerCase();
	return FACT_KIND_LABELS[k] || '待核对';
}

function isCalendarBudgetFact(fact) {
	const label = String(fact?.label || '');
	const id = String(fact?.factId || '').toLowerCase();
	return /可用时长|可用时间|每日时长|学习时长|每日学时|时间预算|排期/.test(label)
		|| /daily_?min|daily_?time|study_?time|time_?budget|available_?time/.test(id);
}

const calendarBudgetFacts = computed(() => {
	const out = [];
	for (const g of (draft.value?.groups || [])) {
		for (const f of (g.facts || [])) {
			if (isCalendarBudgetFact(f)) out.push(f);
		}
	}
	return out;
});

const displayProfileGroups = computed(() => {
	const out = [];
	for (const g of (draft.value?.groups || [])) {
		const facts = (g.facts || []).filter(f => !isCalendarBudgetFact(f));
		if (facts.length) out.push({ ...g, facts });
	}
	return out;
});

function formatBudgetHours(totalMinutes) {
	const m = Number(totalMinutes) || 0;
	if (m < 60) return `${m} 分钟`;
	const h = Math.round((m / 60) * 10) / 10;
	return `${Number.isInteger(h) ? h : h.toFixed(1)} 小时`;
}

const calStartDate = computed(() => {
	const list = draft.value?.calendar?.expanded?.days || [];
	const firstStudy = list.find(d => !d.off);
	return firstStudy?.date || list[0]?.date || '';
});

const calEndDate = computed(() => {
	if (draft.value?.examDate) return draft.value.examDate;
	const list = draft.value?.calendar?.expanded?.days || [];
	for (let i = list.length - 1; i >= 0; i--) {
		if (!list[i].off) return list[i].date;
	}
	return list[list.length - 1]?.date || '';
});

const calChartDays = computed(() => {
	const list = draft.value?.calendar?.expanded?.days || [];
	if (!list.length) return [];
	const maxMins = Math.max(30, ...list.map(d => (d.off ? 0 : Number(d.minutes || 0))));
	const startIso = calStartDate.value;
	const endIso = calEndDate.value;
	let prevMonth = '';
	return list.map((d, idx) => {
		const m = String(d.date || '').match(/^(\d{4})-(\d{1,2})-(\d{1,2})/);
		const monNum = m ? String(Number(m[2])) : '';
		const dayNum = m ? String(Number(m[3])) : String(d.date || '');
		const showMonth = idx > 0 && monNum && monNum !== prevMonth;
		prevMonth = monNum;
		const dayLabel = showMonth ? `${monNum}/${dayNum}` : dayNum;
		const mins = d.off ? 0 : Number(d.minutes || 0);
		const barHeightRpx = d.off ? 12 : Math.max(24, Math.round((mins / maxMins) * 76));
		return {
			...d,
			minutes: mins,
			dayNum,
			dayLabel,
			isStart: Boolean(startIso && d.date === startIso),
			isExam: Boolean(endIso && d.date === endIso),
			barHeightRpx
		};
	});
});

const selectedCalDay = computed(() => {
	if (!calChartDays.value.length) return null;
	return calChartDays.value.find(d => d.date === selectedCalDate.value)
		|| calChartDays.value.find(d => !d.off)
		|| calChartDays.value[0];
});

function onSelectCalBar(dateStr) {
	if (calChartDragged) {
		calChartDragged = false;
		return;
	}
	selectedCalDate.value = dateStr;
}

function getChartScrollEl() {
	// #ifdef H5
	if (typeof document !== 'undefined') {
		return document.getElementById('cal-chart-scroll');
	}
	// #endif
	return null;
}

function onChartMouseDown(e) {
	// #ifdef H5
	if (typeof window === 'undefined' || calChartDays.value.length <= 9) return;
	const el = getChartScrollEl();
	if (!el || el.scrollWidth <= el.clientWidth) return;
	const startX = e?.clientX ?? e?.detail?.x ?? 0;
	const startLeft = el.scrollLeft;
	calChartDragging.value = true;
	calChartDragged = false;
	const onMove = (ev) => {
		const dx = ev.clientX - startX;
		if (Math.abs(dx) > 4) calChartDragged = true;
		el.scrollLeft = startLeft - dx;
	};
	const onUp = () => {
		window.removeEventListener('mousemove', onMove);
		window.removeEventListener('mouseup', onUp);
		calChartDragging.value = false;
		if (calChartDragged) {
			setTimeout(() => { calChartDragged = false; }, 60);
		}
	};
	window.addEventListener('mousemove', onMove);
	window.addEventListener('mouseup', onUp);
	// #endif
}

function onChartWheel(e) {
	// #ifdef H5
	const el = getChartScrollEl();
	if (!el || el.scrollWidth <= el.clientWidth) return;
	const delta = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY;
	if (delta !== 0) {
		el.scrollLeft += delta;
		if (typeof e.preventDefault === 'function') e.preventDefault();
	}
	// #endif
}

function formatMaterialScope(text) {
	const raw = String(text || '').trim();
	if (!raw) return '';
	return raw
		.replace(/materials\s*为空/gi, '未上传学习资料')
		.replace(/outline\s*为空/gi, '无外部大纲')
		.replace(/coverage\s*为空/gi, '无资料覆盖范围')
		.replace(/conflicts\s*为空/gi, '无资料冲突');
}

function formatTextList(val) {
	if (!val) return '';
	if (Array.isArray(val)) return val.map(v => String(v || '').trim()).filter(Boolean).join('、');
	return String(val).trim();
}

function formatBudgetOption(opt) {
	if (!opt) return '';
	if (opt.kind === 'CORE') return `压缩到核心范围（${opt.minutes} 分钟）：${opt.risk || ''}`;
	if (opt.kind === 'INCREASE_DAILY') return `每日增加学时（总需增补 ${opt.additionalMinutes} 分钟，日均最多加 ${opt.dailyIncreaseCeiling} 分钟）`;
	if (opt.kind === 'EXTEND') return `延长学习周期（预计增补 ${opt.estimatedStudyDays} 个学习日，${opt.basis || ''}）`;
	return opt.label || opt.title || opt.risk || opt.basis || '';
}

function formatAlternative(alt) {
	if (!alt) return '';
	if (typeof alt === 'string') return alt;
	const head = alt.label || alt.title || alt.name || '';
	const mins = alt.minutes ? `${alt.minutes} 分钟` : '';
	const desc = alt.risk || alt.description || alt.basis || alt.strategy || '';
	const prefix = [head, mins].filter(Boolean).join(' · ');
	if (prefix && desc) return `${prefix}：${desc}`;
	return prefix || desc || '备选调整方案';
}

function formatPhaseWeight(ph) {
	const totalMins = Number(draft.value?.totalMinutes || 0);
	const mins = Number(ph?.minutes || 0);
	const pct = totalMins > 0 && mins > 0 ? Math.round((mins / totalMins) * 100) : null;
	const base = `${ph.daysCount} 天 · ${formatMinutes(mins)}`;
	return pct !== null ? `${base}（占 ${pct}%）` : base;
}

const nodeTitleMap = computed(() => {
	const map = {};
	for (const ph of (draft.value?.phases || [])) {
		for (const n of (ph.nodes || [])) {
			if (n?.nodeId) map[n.nodeId] = n.title || n.nodeId;
		}
	}
	return map;
});

function resolveNodeNames(ids) {
	if (!Array.isArray(ids) || !ids.length) return '';
	return ids.map(id => nodeTitleMap.value[id] || id).join('、');
}

function formatDayBudget(d) {
	const unitMins = (d.units || []).reduce((sum, u) => sum + Number(u.minutes || 0), 0);
	const assessMins = Number(d.assessment?.minutes || 0);
	const reviewMins = Number(d.reviewMinutes || 0);
	const scopeMap = { daily: '当日综合测评', phase: '阶段综合测评', final: '结课综合测评' };
	const assessName = scopeMap[d.assessment?.scope] || '综合测评';
	const totalAllocated = unitMins + assessMins + reviewMins;
	const dayTotal = Number(d.minutes || d.minutesPlanned || totalAllocated);
	const parts = [`单元学习 ${unitMins} 分`];
	if (assessMins > 0) parts.push(`${assessName} ${assessMins} 分`);
	if (reviewMins > 0) parts.push(`复习订正 ${reviewMins} 分`);
	const remainder = dayTotal - totalAllocated;
	if (remainder > 0) parts.push(`机动缓冲 ${remainder} 分`);
	return `时间核算：${parts.join(' + ')} = ${dayTotal} 分`;
}

const planTotalCheckText = computed(() => {
	const days = draft.value?.days || [];
	if (!days.length) return '';
	const activeDays = days.filter(d => !d.off);
	const sumMins = activeDays.reduce((s, d) => s + Number(d.minutes || 0), 0);
	const sumUnits = activeDays.reduce((s, d) => s + (d.units?.length || 0), 0);
	return `逐日核算：共 ${activeDays.length} 个学习日、${sumUnits} 个学习单元，各日合计 ${sumMins} 分钟`;
});

async function loadDraft() {
	loading.value = true;
	errorMsg.value = '';
	conflict409.value = null;
	deficit422.value = null;
	try {
		const opts = routeOptions.value;
		const devMock = isDevMockMode(opts);
		draft.value = await getDraft(
			{
				projectId: opts.projectId || (devMock ? 'acct' : ''),
				draftId: opts.draftId || (devMock ? 'p1' : ''),
				kind: kind.value
			},
			devMock ? { ...opts, fail: '' } : opts
		);
		const firstCalDay = draft.value?.calendar?.expanded?.days?.find(d => !d.off) || draft.value?.calendar?.expanded?.days?.[0];
		selectedCalDate.value = firstCalDay?.date || '';
		if (devMock && opts.fail === '409') {
			conflict409.value = {
				latestVersion: 4,
				message: '计划已更新，请查看两处变化',
				changes: [
					'12 月 25 日请假已由对话同步排除，有效学习日更新为 15 天',
					'总预算重算为 1470 分钟（原草稿 1590 分钟）'
				]
			};
		} else if (devMock && opts.fail === '422') {
			deficit422.value = {
				message: '可用时间不足以覆盖全部必学内容，建议精简选修推导或延长学习周期。',
				deficitMinutes: 180,
				conflictDates: ['2026-12-14', '2026-12-15', '2026-12-16', '2026-12-17', '2026-12-18']
			};
		}
	} catch (err) {
		draft.value = null;
		errorMsg.value = err?.message || '草稿读取失败。';
	} finally {
		loading.value = false;
	}
}

onLoad((opts) => {
	routeOptions.value = opts || {};
	if (['profile', 'path', 'plan'].includes(opts?.kind)) kind.value = opts.kind;
	loadDraft();
});

function openEditFact(fact) {
	if (conflict409.value || confirmedReceipt.value) return;
	editingFact.value = fact;
	editValue.value = fact.typedValue || '';
	editOpen.value = true;
}

async function saveFactEdit() {
	if (!editingFact.value || savingEdit.value) return;
	const trimmed = String(editValue.value || '').trim();
	if (!trimmed) {
		uni.showToast({ title: '请输入有效的修改内容', icon: 'none' });
		return;
	}
	savingEdit.value = true;
	try {
		const updated = await patchDraft({
			projectId: draft.value.projectId || routeOptions.value.projectId,
			draftId: draft.value.draftId || routeOptions.value.draftId,
			kind: kind.value,
			factId: editingFact.value.factId,
			value: trimmed,
			expectedVersion: draft.value.version
		}, routeOptions.value);
		draft.value = updated;
		editOpen.value = false;
		uni.showToast({ title: `已更新至 v${updated.version}`, icon: 'none' });
	} catch (err) {
		uni.showToast({ title: err?.message || '修改失败', icon: 'none' });
	} finally {
		savingEdit.value = false;
	}
}

async function handleConfirm() {
	if (submitting.value || !draft.value || conflict409.value || confirmedReceipt.value) return;
	submitting.value = true;
	deficit422.value = null;
	try {
		const res = await confirmDraft({
			projectId: draft.value.projectId || routeOptions.value.projectId,
			draftId: draft.value.draftId || routeOptions.value.draftId,
			kind: kind.value,
			expectedVersion: draft.value.version,
			contentHash: draft.value.contentHash || ''
		}, routeOptions.value);
		if (!res || (!res.confirmed && !res.receiptId && !res.version)) {
			throw new Error('服务端未返回有效确认回执，请重试。');
		}
		confirmedReceipt.value = res;
	} catch (err) {
		if (err?.code === 409) {
			conflict409.value = {
				latestVersion: err.latest?.version || '',
				message: err.message || '草稿已更新，请先载入最新版本再确认。',
				changes: err.latest?.changes || []
			};
		} else if (err?.code === 422) {
			deficit422.value = { message: err.message, deficitMinutes: err.deficitMinutes || 0, conflictDates: err.conflictDates || [] };
		} else {
			uni.showToast({ title: err?.message || '确认失败，请重试', icon: 'none' });
		}
	} finally {
		submitting.value = false;
	}
}

function resume() {
 const projectId = draft.value.projectId || routeOptions.value.projectId;
 if (kind.value === 'plan') uni.redirectTo({url:'/pages/learn/project?projectId='+encodeURIComponent(projectId)});
 else openChat({intent: kind.value === 'path' ? 'resume_path' : 'resume_profile', projectId});
}
function reloadLatest() {
	routeOptions.value = { ...routeOptions.value, fail: '' };
	loadDraft();
}

const handleBackToChat = () => openChat({ intent: `revise_${kind.value}`, projectId: draft.value?.projectId, draftId: draft.value?.draftId });
const handleBack = () => goBackOr(() => uni.switchTab({ url: '/pages/learn/index' }));

const chatTips = computed(() => {
	if (kind.value === 'path') {
		return ['想调整阶段顺序或重点？点我回对话', '对路径安排有想法，随时回对话重排'];
	}
	if (kind.value === 'plan') {
		return ['想微调每日负荷或休息日？点我回对话', '对逐日排期有新安排，随时回对话修改'];
	}
	return [
		'想用对话补充或重调画像？点我回对话',
		'多项内容要一起改？回对话告诉星图',
		'对学习节奏有新想法，随时回对话调整'
	];
});
const showChatBubble = ref(true);
const chatTipIdx = ref(0);
const currentChatTip = computed(() => chatTips.value[chatTipIdx.value % chatTips.value.length]);
const chatTipHandle = setInterval(() => {
	if (showChatBubble.value) {
		chatTipIdx.value = (chatTipIdx.value + 1) % chatTips.value.length;
	}
}, 3600);
function dismissChatBubble() {
	showChatBubble.value = false;
	clearInterval(chatTipHandle);
}
onBeforeUnmount(() => {
	clearInterval(chatTipHandle);
});
</script>

<style lang="scss" scoped>
.native-page { position: relative; isolation: isolate; min-height: 100vh; display: flex; flex-direction: column; }
.native-topbar { position: sticky; top: 0; z-index: 20; height: 88rpx; padding: calc(var(--status-bar-height, 0px) + 8rpx) 24rpx 8rpx; display: flex; align-items: center; justify-content: space-between; max-width: 760px; width: 100%; margin: 0 auto; box-sizing: border-box; background: rgba(255,255,255,.86); backdrop-filter: blur(16px); -webkit-backdrop-filter: blur(16px); border-bottom: 1rpx solid rgba(15,23,42,.05); }
.nav-icon { width: 68rpx; height: 68rpx; border-radius: 20rpx; background: rgba(255,255,255,.78); border: 1rpx solid rgba(57,82,105,.08); display: flex; align-items: center; justify-content: center; cursor: pointer; }
.nav-spacer { width: 68rpx; }
.nav-title { font-size: 32rpx; font-weight: 700; color: var(--a3-text-main); }
.page-inner { position: relative; z-index: 1; flex: 1; padding: 12rpx 28rpx 40rpx; max-width: 760px; width: 100%; margin: 0 auto; display: flex; flex-direction: column; gap: 22rpx; box-sizing: border-box; }
.head-block { display: flex; flex-direction: column; gap: 18rpx; padding: 2rpx 4rpx 0; }
.flow-stepper { display: flex; align-items: center; justify-content: space-between; gap: 8rpx; background: rgba(255,255,255,.82); border: 1rpx solid rgba(15,23,42,.06); border-radius: 999rpx; padding: 7rpx 20rpx 7rpx 8rpx; box-shadow: 0 4rpx 16rpx rgba(15,23,42,.035); }
.flow-step { display: inline-flex; align-items: center; gap: 8rpx; font-size: 21rpx; font-weight: 600; color: #94a3b8; white-space: nowrap; }
.flow-step__num { width: 28rpx; height: 28rpx; border-radius: 50%; border: 1.5rpx solid #cbd5e1; color: #94a3b8; font-size: 18rpx; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; box-sizing: border-box; }
.flow-step.is-active { padding: 6rpx 20rpx 6rpx 10rpx; border-radius: 999rpx; background: linear-gradient(135deg, #3b6ef0 0%, #2952cc 100%); color: #ffffff; font-weight: 700; box-shadow: 0 4rpx 12rpx rgba(47,95,227,.26); }
.flow-step.is-active .flow-step__num { width: 30rpx; height: 30rpx; border: none; background: rgba(255,255,255,.22); color: #ffffff; font-size: 19rpx; font-weight: 800; }
.flow-step.is-done { color: #2f5fe3; }
.flow-step.is-done .flow-step__num { border: none; background: rgba(51,102,235,.12); color: #2f5fe3; }
.flow-arrow { font-size: 22rpx; color: #cbd5e1; line-height: 1; }
.hero-row { display: flex; align-items: center; justify-content: space-between; gap: 14rpx; padding: 0 4rpx; }
.hero-left { display: flex; align-items: center; gap: 12rpx; min-width: 0; flex-wrap: wrap; }
.hero-subject { font-size: 40rpx; font-weight: 800; color: #0f172a; letter-spacing: -0.4rpx; line-height: 1.2; }
.hero-goal { display: inline-flex; align-items: center; padding: 5rpx 14rpx; border-radius: 12rpx; background: rgba(51,102,235,.09); color: #2f5fe3; font-size: 21rpx; font-weight: 700; line-height: 1.25; flex-shrink: 0; }
.hero-right { display: inline-flex; align-items: center; gap: 10rpx; flex-shrink: 0; }
.hero-status { display: inline-flex; align-items: center; gap: 8rpx; padding: 5rpx 15rpx; border-radius: 999rpx; font-size: 20.5rpx; font-weight: 700; line-height: 1.3; }
.hero-status.is-pending { background: rgba(245,158,11,.12); border: 1rpx solid rgba(245,158,11,.24); color: #b45309; }
.hero-status.is-ok { background: #ecfdf5; border: 1rpx solid #a7f3d0; color: #059669; }
.hero-status.is-danger { background: #fff1f2; border: 1rpx solid #fecdd3; color: #be123c; }
.hero-status__dot { width: 10rpx; height: 10rpx; border-radius: 50%; background: currentColor; box-shadow: 0 0 0 4rpx rgba(245,158,11,.18); }
.hero-status.is-ok .hero-status__dot { box-shadow: 0 0 0 4rpx rgba(5,150,105,.16); }
.hero-status.is-danger .hero-status__dot { box-shadow: 0 0 0 4rpx rgba(190,18,60,.16); }
.hero-ver { font-size: 20.5rpx; font-weight: 700; color: #64748b; background: rgba(15,23,42,.05); padding: 5rpx 12rpx; border-radius: 10rpx; line-height: 1.3; }
.native-card { background: rgba(255,255,255,.9); border: 1rpx solid var(--a3-border-light); border-radius: 26rpx; box-shadow: var(--a3-shadow-card); padding: 26rpx; box-sizing: border-box; }
.block-card { display: flex; flex-direction: column; gap: 14rpx; }
.sec-title { font-size: 30rpx; font-weight: 700; color: var(--a3-text-main); }
.count-pill { font-size: 21rpx; color: #7c8798; background: #f4f6fa; padding: 4rpx 14rpx; border-radius: 999rpx; }
.meta { font-size: 24rpx; color: var(--a3-text-muted); line-height: 1.5; }
.caption { font-size: 22rpx; color: var(--a3-text-sub); line-height: 1.5; }
.num { font-variant-numeric: tabular-nums; }
.alert-card { padding: 22rpx 24rpx; border-radius: 22rpx; display: flex; flex-direction: column; gap: 10rpx; }
.alert-card--warn { background: #fff7e6; border: 1rpx solid #f1d8a7; }
.alert-card--danger { background: #fff0ed; border: 1rpx solid #f0c7be; }
.alert-card--ok { background: #eaf7f0; border: 1rpx solid #bde2ce; }
.alert-title { font-size: 28rpx; font-weight: 700; color: var(--a3-text-main); }
.alert-item { font-size: 24rpx; color: #475467; line-height: 1.5; }
.diff-list { display: flex; flex-direction: column; gap: 12rpx; }
.diff-row { display: flex; align-items: flex-start; gap: 14rpx; }
.diff-tag { padding: 4rpx 14rpx; border-radius: 10rpx; font-size: 21rpx; font-weight: 600; line-height: 1.35; flex-shrink: 0; margin-top: 2rpx; }
.diff-tag--add { background: #e9f7f0; color: #1f6b4e; }
.diff-tag--modify { background: #edf2ff; color: #2f5ac7; }
.diff-tag--remove { background: #fff1f2; color: #be364e; }
.diff-tag--keep { background: #f1f4f9; color: #64748b; }
.diff-text { flex: 1; font-size: 24.5rpx; color: #334155; line-height: 1.55; }
.fact-row, .phase-row, .plan-day-row { padding: 14rpx 0; border-bottom: 1rpx solid var(--a3-border-light); display: flex; flex-direction: column; gap: 6rpx; }
.fact-row:last-child, .phase-row:last-child, .plan-day-row:last-child { border-bottom: none; padding-bottom: 0; }
.fact-head, .cal-head { display: flex; justify-content: space-between; align-items: center; gap: 12rpx; }
.group-hint { font-size: 21rpx; color: #94a3b8; }
.fact-tile-list { display: flex; flex-direction: column; gap: 14rpx; }
.fact-tile { display: flex; align-items: flex-start; gap: 16rpx; padding: 20rpx 22rpx; border-radius: 22rpx; background: #f7f9fc; border: 1rpx solid #e9eef6; cursor: pointer; transition: background 0.15s ease, transform 0.12s ease; }
.fact-tile:active { transform: scale(0.99); background: #eff4fb; }
.fact-tile.is-warn { background: #fffbf2; border-color: #f5dfa9; }
.fact-tile.is-warn:active { background: #fff6e0; }
.fact-tile__main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 8rpx; }
.fact-tile__top { display: flex; align-items: center; gap: 10rpx; flex-wrap: wrap; }
.fact-tile__label { font-size: 22rpx; font-weight: 500; color: #64748b; }
.fact-tile.is-warn .fact-tile__label { color: #92400e; }
.fact-tile__pill { display: inline-flex; align-items: center; gap: 6rpx; font-size: 19.5rpx; font-weight: 600; padding: 4rpx 14rpx 4rpx 10rpx; border-radius: 999rpx; line-height: 1.3; letter-spacing: 0.2rpx; }
.fact-tile__pill.is-muted { background: linear-gradient(180deg, #ffffff 0%, #f3f6fb 100%); color: #475569; border: 1rpx solid #dde5f2; box-shadow: 0 2rpx 4rpx rgba(15,23,42,.035); font-weight: 500; }
.fact-tile__pill.is-blue { background: linear-gradient(135deg, #eef4ff 0%, #e4edff 100%); color: #2f5ac7; border: 1rpx solid #c9dafc; box-shadow: 0 2rpx 6rpx rgba(79,125,243,.08); }
.fact-tile__pill.is-warn { background: linear-gradient(135deg, #fff5d9 0%, #ffe9b8 100%); color: #9a4a06; border: 1rpx solid #f3cd7e; box-shadow: 0 2rpx 6rpx rgba(217,119,6,.10); }
.fact-tile__pill-icon { width: 20rpx; height: 20rpx; flex-shrink: 0; background-repeat: no-repeat; background-position: center; background-size: contain; }
.fact-tile__pill-icon.is-muted { background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%2364748b' stroke-width='2.1' stroke-linecap='round' stroke-linejoin='round'%3E%3Ccircle cx='12' cy='8' r='4'/%3E%3Cpath d='M5 20c0-3.6 3.1-6 7-6s7 2.4 7 6'/%3E%3C/svg%3E"); }
.fact-tile__pill-icon.is-warn { background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none'%3E%3Cg stroke='%23b45309' stroke-width='1.7' stroke-linejoin='round' stroke-linecap='round'%3E%3Cpath d='M5 16.5 9.6 5.4l7.6 2.4 2.3 9.2-7.3 3.1Z'/%3E%3Cpath d='M9.6 5.4 12.2 20.1M5 16.5 17.2 7.8' opacity='.7'/%3E%3C/g%3E%3Cg fill='%23b45309'%3E%3Ccircle cx='5' cy='16.5' r='2'/%3E%3Ccircle cx='9.6' cy='5.4' r='2.1'/%3E%3Ccircle cx='17.2' cy='7.8' r='2'/%3E%3Ccircle cx='19.5' cy='17' r='2'/%3E%3Ccircle cx='12.2' cy='20.1' r='2'/%3E%3C/g%3E%3C/svg%3E"); }
.fact-tile__pill-icon.is-blue { background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%232f5ac7' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z'/%3E%3Cpath d='M14 2v6h6'/%3E%3C/svg%3E"); }
.fact-tile__val { font-size: 26.5rpx; font-weight: 600; color: #0f172a; line-height: 1.48; }
.fact-tile__impact { font-size: 21rpx; color: #8b97a8; line-height: 1.45; }
.fact-tile.is-warn .fact-tile__impact { color: #9a7b4f; }
.fact-tile__edit { width: 28rpx; height: 28rpx; margin-top: 4rpx; flex-shrink: 0; background-repeat: no-repeat; background-position: center; background-size: contain; background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%2394a3b8' stroke-width='1.9' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M12 20h9'/%3E%3Cpath d='M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z'/%3E%3C/svg%3E"); }
.fact-tile.is-warn .fact-tile__edit { background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23d97706' stroke-width='1.9' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='M12 20h9'/%3E%3Cpath d='M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z'/%3E%3C/svg%3E"); }

/* 方案 C 日历预算节奏柱状图 */
.cal-title-col { display: flex; flex-direction: column; gap: 4rpx; flex: 1; min-width: 0; }
.cal-summary-row { display: flex; align-items: center; gap: 8rpx; flex-wrap: wrap; }
.cal-summary-text { font-size: 22.5rpx; color: #64748b; }
.cal-toggle-pill { display: inline-flex; align-items: center; gap: 8rpx; font-size: 22rpx; font-weight: 600; color: #3b5ec9; background: #eef3ff; padding: 6rpx 16rpx; border-radius: 999rpx; cursor: pointer; flex-shrink: 0; }
.cal-toggle-chevron { width: 9rpx; height: 9rpx; border-right: 2.4rpx solid #3b5ec9; border-bottom: 2.4rpx solid #3b5ec9; transform: rotate(45deg); margin-top: -3rpx; transition: transform 0.18s ease; }
.cal-toggle-chevron.is-open { transform: rotate(-135deg); margin-top: 3rpx; }
.cal-deadline-row { display: flex; align-items: center; gap: 12rpx; flex-wrap: wrap; }
.cal-range-pill { display: inline-flex; align-items: center; gap: 8rpx; padding: 5rpx 14rpx; border-radius: 999rpx; font-size: 21rpx; font-weight: 600; }
.cal-range-pill.is-start { background: #e9f7f0; border: 1rpx solid #bce6d0; color: #1f6b4e; }
.cal-range-pill.is-exam { background: #fff7e0; border: 1rpx solid #f6dca0; color: #9a5b00; }
.cal-range-dot { width: 10rpx; height: 10rpx; border-radius: 50%; }
.cal-range-dot.is-start { background: #2b8a66; }
.cal-range-dot.is-exam { background: #d97706; }
.cal-chart-scroll { width: 100%; overflow-x: auto; -webkit-overflow-scrolling: touch; scrollbar-width: none; }
.cal-chart-scroll::-webkit-scrollbar { display: none; }
.cal-chart-scroll.is-scrollable { cursor: grab; user-select: none; }
.cal-chart-scroll.is-grabbing { cursor: grabbing; }
.cal-chart { display: flex; flex-wrap: nowrap; align-items: flex-end; gap: 8rpx; padding: 12rpx 4rpx 6rpx; min-width: 100%; box-sizing: border-box; }
.cal-chart--scroll { width: max-content; }
.cal-bar-col { flex: 1; min-width: 52rpx; display: flex; flex-direction: column; align-items: center; gap: 8rpx; padding: 8rpx 4rpx 6rpx; border-radius: 14rpx; cursor: pointer; transition: background 0.15s ease; flex-shrink: 0; }
.cal-bar-col.is-scroll { flex: 0 0 66rpx; width: 66rpx; }
.cal-bar-col.is-selected { background: #f1f5ff; }
.cal-bar-track { height: 80rpx; display: flex; align-items: flex-end; justify-content: center; }
.cal-bar { width: 26rpx; border-radius: 10rpx 10rpx 4rpx 4rpx; background: #7aa0fb; transition: all 0.18s ease; }
.cal-bar.is-selected { background: #3b69ea; box-shadow: 0 4rpx 12rpx rgba(79,125,243,.32); }
.cal-bar.is-start { background: #34a077; }
.cal-bar.is-start.is-selected { background: #1f7a57; box-shadow: 0 4rpx 12rpx rgba(43,138,102,.32); }
.cal-bar.is-exam { background: #f59e0b; }
.cal-bar.is-exam.is-selected { background: #d97706; box-shadow: 0 4rpx 12rpx rgba(217,119,6,.32); }
.cal-bar.is-off { background: #e2e8f0; border-radius: 6rpx; }
.cal-bar.is-off.is-selected { background: #94a3b8; box-shadow: none; }
.cal-bar-day { font-size: 20rpx; font-weight: 500; color: #64748b; line-height: 1; white-space: nowrap; }
.cal-bar-day.is-off { color: #a1acb9; }
.cal-bar-day.is-start { color: #1f6b4e; font-weight: 700; }
.cal-bar-day.is-exam { color: #b45309; font-weight: 700; }
.cal-bar-day.is-selected { color: #2f5ac7; font-weight: 700; }
.cal-bar-readout { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; padding: 14rpx 18rpx; border-radius: 16rpx; background: #f7f9fc; border: 1rpx solid #e9eef6; }
.cal-readout-left { display: flex; align-items: center; gap: 10rpx; }
.cal-readout-dot { width: 12rpx; height: 12rpx; border-radius: 50%; background: #4f7df3; flex-shrink: 0; }
.cal-readout-dot.is-start { background: #2b8a66; }
.cal-readout-dot.is-exam { background: #d97706; }
.cal-readout-dot.is-off { background: #cbd5e1; }
.cal-readout-date { font-size: 23rpx; font-weight: 600; color: #1e293b; }
.cal-readout-tag { font-size: 19rpx; font-weight: 600; padding: 2rpx 10rpx; border-radius: 999rpx; }
.cal-readout-tag.is-start { color: #1f6b4e; background: #e9f7f0; }
.cal-readout-tag.is-exam { color: #9a5b00; background: #fff4d8; }
.cal-readout-val { font-size: 23rpx; font-weight: 600; color: #2f5ac7; }
.cal-readout-val.is-off { color: #94a3b8; font-weight: 500; }
.fact-source, .link-text { font-size: 22rpx; color: var(--a3-accent); font-weight: 600; cursor: pointer; }
.fact-val { font-size: 28rpx; font-weight: 600; color: var(--a3-text-main); line-height: 1.45; }
.cal-detail-list { margin-top: 8rpx; border-top: 1rpx solid var(--a3-border-light); }
.cal-detail-row { display: flex; justify-content: space-between; padding: 10rpx 0; border-bottom: 1rpx solid var(--a3-border-light); }
.risk-note { padding: 12rpx 16rpx; border-radius: 14rpx; background: #fff7e6; }
.units-mini { display: flex; flex-direction: column; gap: 10rpx; margin-top: 8rpx; }
.unit-mini-card { padding: 14rpx 16rpx; border-radius: 14rpx; background: #f8fafc; border: 1rpx solid rgba(15, 23, 42, 0.06); display: flex; flex-direction: column; gap: 4rpx; }
.unit-mini-title { font-size: 25rpx; font-weight: 600; color: var(--a3-text-main); }
.budget-breakdown { font-size: 22rpx; color: #1f4e43; background: rgba(31, 78, 67, 0.08); padding: 8rpx 12rpx; border-radius: 10rpx; margin-top: 4rpx; }
.budget-opt-list { display: flex; flex-direction: column; gap: 4rpx; padding: 10rpx 14rpx; border-radius: 12rpx; background: #f8fafc; }
.phase-nodes { margin-top: 8rpx; padding-top: 8rpx; border-top: 1rpx dashed var(--a3-border-light); display: flex; flex-direction: column; gap: 8rpx; }
.phase-node-item { display: flex; flex-direction: column; gap: 2rpx; padding-left: 8rpx; }
.phase-node-title { font-size: 24rpx; font-weight: 600; color: var(--a3-text-main); }
.sample-note { text-align: center; font-size: 22rpx; color: var(--a3-text-sub); }
.bottom-bar { position: sticky; bottom: 0; z-index: 30; background: rgba(255,255,255,.94); border-top: 1rpx solid var(--a3-border); padding: 18rpx 28rpx calc(20rpx + env(safe-area-inset-bottom, 0px)); }
.bottom-bar__inner { max-width: 760px; margin: 0 auto; display: flex; align-items: center; gap: 20rpx; }
.ask-btn-wrap { position: relative; flex-shrink: 0; display: inline-flex; align-items: center; }
.ask-bubble { position: absolute; left: 0; bottom: calc(100% + 12px); z-index: 45; width: max-content; max-width: calc(100vw - 32px); display: inline-flex; align-items: center; gap: 7px; padding: 8px 11px 8px 10px; border-radius: 14px; background: rgba(255, 255, 255, 0.97); border: 1px solid rgba(79, 125, 243, 0.24); box-shadow: 0 8px 22px rgba(47, 90, 199, 0.14), 0 2px 6px rgba(15, 23, 42, 0.05); white-space: nowrap; cursor: pointer; transform-origin: 22px bottom; animation: askBubbleIn 0.35s cubic-bezier(0.22, 1, 0.36, 1) both, askBubbleFloat 2.8s ease-in-out 0.35s infinite; }
.ask-bubble__pulse { width: 7px; height: 7px; border-radius: 999px; background: #4f7df3; box-shadow: 0 0 0 3px rgba(79, 125, 243, 0.18); flex-shrink: 0; animation: askPulse 2s ease-in-out infinite; }
.ask-bubble__text { font-size: 12px; font-weight: 500; line-height: 16px; color: #1f2937; white-space: nowrap; }
.ask-bubble__close { font-size: 14px; line-height: 14px; color: #9aa3af; padding: 2px 2px 2px 4px; flex-shrink: 0; }
.ask-bubble__arrow { position: absolute; left: 18px; bottom: -5px; width: 9px; height: 9px; background: rgba(255, 255, 255, 0.97); border-right: 1px solid rgba(79, 125, 243, 0.24); border-bottom: 1px solid rgba(79, 125, 243, 0.24); transform: rotate(45deg); }
@keyframes askBubbleIn { 0% { opacity: 0; transform: translateY(6px) scale(0.92); } 100% { opacity: 1; transform: translateY(0) scale(1); } }
@keyframes askBubbleFloat { 0%, 100% { transform: translateY(0); } 50% { transform: translateY(-4px); } }
@keyframes askPulse { 0%, 100% { box-shadow: 0 0 0 2px rgba(79, 125, 243, 0.16); opacity: 1; } 50% { box-shadow: 0 0 0 5px rgba(79, 125, 243, 0.06); opacity: 0.8; } }
.ask-btn { width: 46px; height: 46px; padding: 0; border-radius: 12px; background: #f2f6ff; border: 1px solid rgba(79, 125, 243, 0.24); display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; box-sizing: border-box; cursor: pointer; transition: opacity 120ms ease, transform 120ms ease; }
.ask-btn:active { opacity: 0.78; transform: scale(0.98); }
.ask-btn__ai-icon { width: 22px; height: 22px; background-repeat: no-repeat; background-position: center; background-size: contain; background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none'%3E%3Cg stroke='%234f7df3' stroke-width='1.45' stroke-linejoin='round' stroke-linecap='round'%3E%3Cpath d='M5 16.5 9.6 5.4l7.6 2.4 2.3 9.2-7.3 3.1Z'/%3E%3Cpath d='M9.6 5.4 12.2 20.1M5 16.5 17.2 7.8' opacity='.72'/%3E%3C/g%3E%3Cg fill='%234f7df3'%3E%3Ccircle cx='5' cy='16.5' r='1.85'/%3E%3Ccircle cx='9.6' cy='5.4' r='1.95'/%3E%3Ccircle cx='17.2' cy='7.8' r='1.85'/%3E%3Ccircle cx='19.5' cy='17' r='1.85'/%3E%3Ccircle cx='12.2' cy='20.1' r='1.85'/%3E%3C/g%3E%3C/svg%3E"); }
.primary-btn { min-height: 46px; padding: 0 28rpx; border-radius: 20rpx; background: var(--a3-primary); color: #ffffff; font-size: 28rpx; font-weight: 600; display: flex; align-items: center; justify-content: center; cursor: pointer; }
.primary-btn--flex { flex: 1; }
.primary-btn.disabled { opacity: 0.45; pointer-events: none; }
.secondary-btn { min-height: 40px; padding: 0 24rpx; border-radius: 16rpx; background: #ffffff; border: 1rpx solid var(--a3-border); color: var(--a3-text-main); font-size: 25rpx; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; width: fit-content; cursor: pointer; }
.sheet-mask { position: fixed; inset: 0; z-index: 120; background: rgba(26,32,44,.42); display: flex; flex-direction: column; justify-content: flex-end; }
.sheet-panel { background: #ffffff; border-radius: 30rpx 30rpx 0 0; padding: 30rpx 32rpx calc(30rpx + env(safe-area-inset-bottom, 0px)); max-width: 760px; width: 100%; margin: 0 auto; box-sizing: border-box; }
.edit-textarea { width: 100%; min-height: 140rpx; padding: 18rpx; border-radius: 16rpx; border: 1rpx solid var(--a3-border); background: #f8fafc; font-size: 28rpx; box-sizing: border-box; }
</style>
