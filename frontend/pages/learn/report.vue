<template>
	<view class="native-page">
		<TimeBackground />
		<view class="native-topbar">
			<view class="nav-icon" @click="handleBack"><up-icon name="arrow-left" size="20" color="#1a1a1a" /></view>
			<text class="nav-title">学习总结</text>
			<view class="nav-icon" @click="goKnowledge"><up-icon name="list-dot" size="20" color="#1a1a1a" /></view>
		</view>

		<view class="page-inner">
			<view v-if="loading" class="native-card"><text class="meta">正在生成学习总结…</text></view>
			<view v-else-if="errorMsg" class="native-card">
				<text class="card-title">加载失败</text>
				<text class="meta">{{ errorMsg }}</text>
				<view class="primary-btn" @click="loadReport">重试</view>
			</view>

			<template v-else-if="report">
				<!-- 顶部总览：学习进度、检测状态、用时分离展示 -->
				<view class="native-card hero-card">
					<text class="meta">{{ report.projectTitle }}{{ report.date ? ` · ${formatMonthDay(report.date)}` : '' }}</text>
					<text class="hero-title">{{ report.title }}</text>

					<view class="stat-grid">
						<view class="stat-box">
							<text class="stat-label">学习进度</text>
							<text class="stat-val num">{{ report.unitsCompleted }} / {{ report.unitsTotal }} 单元</text>
							<text class="stat-sub">{{ report.unitsTotal > 0 && report.unitsCompleted >= report.unitsTotal ? '已完成全部单元' : '尚有未完成单元' }}</text>
						</view>

						<view class="stat-box">
							<text class="stat-label">检测状态</text>
							<text v-if="report.assessmentStatus === 'GRADED'" class="stat-val num">{{ report.score !== null && report.score !== undefined ? `${report.score} / ${report.totalScore || 100} 分` : '已判分' }}</text>
							<text v-else-if="report.assessmentStatus === 'REVIEW_PENDING'" class="stat-val stat-val--muted">待复核</text>
							<text v-else-if="report.assessmentStatus === 'SKIPPED'" class="stat-val stat-val--muted">未检测</text>
							<text v-else class="stat-val stat-val--muted">待检测</text>
							<text class="stat-sub">
								{{ report.assessmentStatus === 'GRADED'
									? '综合测试已判分'
									: report.assessmentStatus === 'REVIEW_PENDING'
										? (report.canRetryGrading ? '原答卷已保留，可重新评分' : '重评次数已用尽 · 只读查看')
										: (report.assessmentStatus === 'SKIPPED' ? '已跳过测验 · 不计掌握' : '可进入综合测试') }}
							</text>
						</view>
					</view>

					<view class="time-row">
						<text class="meta num">计划 {{ report.plannedMinutes }} 分钟 · 实际 {{ actualDurationLabel }}</text>
						<text class="meta num">{{ mistakeScopeLabel }} {{ report.mistakeCount }} 道</text>
					</view>

					<view v-if="report.assessmentStatus === 'REVIEW_PENDING'" class="skipped-cta-row">
						<view v-if="report.canRetryGrading" class="primary-btn primary-btn--full" @click="goPractice">
							前往原答卷重新评分 →
						</view>
						<view v-else class="ghost-btn primary-btn--full" @click="goPractice">
							只读查看待复核答卷 →
						</view>
						<text class="meta skipped-hint">
							{{ report.canRetryGrading
								? '当前答卷处于待复核状态，原答卷与附件已锁定保留，暂不计分。'
								: '待复核评分（自动重评次数已用尽），已保留原答卷与附件只读查看，不可修改作答，暂不计入掌握度。' }}
						</text>
					</view>
					<view v-else-if="canTakePractice" class="skipped-cta-row">
						<view class="primary-btn primary-btn--full" @click="goPractice">
							{{ report.assessmentStatus === 'IN_PROGRESS' ? '继续完成综合测试 →' : '进入综合测试 →' }}
						</view>
					</view>
					<text v-else-if="report.assessmentStatus === 'SKIPPED'" class="meta skipped-hint">
						本次综合测试已跳过，不计入知识点掌握度。
					</text>
				</view>

				<!-- 老师课后作业轻提醒（一次性、不增加学习单元、不影响完成度） -->
				<view v-if="report.teacherHomework && !hwDismissed" class="native-card hw-card">
					<view class="hw-head">
						<text class="hw-badge">课后作业轻提醒</text>
						<text class="meta">不计入星图完成度</text>
					</view>
					<text class="body-copy">{{ report.teacherHomework.summary }}</text>
					<view class="hw-actions">
						<view class="ghost-btn" @click="openHomeworkSource">查看课件原页 P{{ report.teacherHomework.page }}</view>
						<view class="text-btn" @click="dismissHomework">知道了</view>
					</view>
				</view>

				<!-- 学情复盘（基于真实作答证据、错题与预算差异） -->
				<view class="native-card review-card">
					<view class="group-head">
						<text class="group-title">{{ reviewScopeTitle }}</text>
						<text v-if="reviewView.headerMeta" class="meta num">{{ reviewView.headerMeta }}</text>
					</view>

					<view v-if="reviewView.hasContent" class="rf-flow">
						<view v-if="reviewView.rows.length" class="rf-list">
							<view
								v-for="(row, ri) in reviewView.rows"
								:key="row.key || ri"
								class="rf-row"
								:class="{ 'rf-row--first': ri === 0 }"
							>
								<view class="rf-dot" :class="`is-${row.dotTone || 'muted'}`" />

								<!-- 作答与重点诊断行 -->
								<view v-if="row.kind === 'evidence'" class="rf-row-body">
									<text v-if="row.emptyText" class="rf-sub-copy">{{ row.emptyText }}</text>
									<template v-else-if="row.focusNodes.length">
										<view class="rf-inline-flow">
											<text class="rf-copy">需重点复习</text>
											<text v-for="(nodeName, ni) in row.focusNodes" :key="ni" class="rf-focus-chip">{{ nodeName }}</text>
										</view>
										<text v-if="row.tailText" class="rf-tip-copy">{{ row.tailText }}</text>
									</template>
									<text v-else class="rf-copy">{{ row.plainText }}</text>
								</view>

								<!-- 时间预算行 -->
								<view v-else-if="row.kind === 'time'" class="rf-row-body">
									<view class="rf-time-line num">
										<text class="rf-copy">已记录 </text>
										<text class="rf-strong">{{ row.actual > 0 ? `${row.actual} / ${row.planned} 分钟` : (row.actualSeconds > 0 ? `${row.actualSeconds} 秒 / ${row.planned} 分钟` : `0 / ${row.planned} 分钟`) }}</text>
										<text class="rf-time-diff">{{ row.diffLabel }}</text>
									</view>
									<text v-if="row.tip" class="rf-tip-copy">{{ row.tip }}</text>
								</view>

								<!-- 兜底行 -->
								<view v-else class="rf-row-body">
									<text class="rf-copy">{{ row.text }}</text>
								</view>
							</view>
						</view>

						<!-- 下一步建议（底部轻行动条） -->
						<view v-if="reviewView.nextAction" class="rf-next-bar">
							<view class="rf-next-head">
								<text class="rf-next-label">下一步建议</text>
								<text v-if="reviewView.nextAction.dueDate" class="rf-next-date num">计划复测 {{ reviewView.nextAction.dueDate }}</text>
							</view>
							<text class="rf-next-body">{{ reviewView.nextAction.body }}</text>
						</view>
					</view>
					<text v-else class="body-copy">{{ report.summaryText || '暂无可复盘记录。' }}</text>
				</view>

				<!-- 知识点掌握等级（置顶优先复习区 + 5 阶极简刻度 + 折叠说明） -->
				<view class="native-card mastery-card">
					<view class="group-head">
						<text class="group-title">知识点掌握等级</text>
						<view class="legend-trigger" @click="showMasteryLegend = !showMasteryLegend">
							<text class="legend-trigger-text">等级说明</text>
							<text class="legend-trigger-icon" :class="{ 'is-open': showMasteryLegend }">?</text>
						</view>
					</view>

					<view v-if="showMasteryLegend" class="mastery-legend">
						<view class="legend-steps">
							<text class="legend-pill lvl-exposed">入门</text>
							<text class="legend-sep">›</text>
							<text class="legend-pill lvl-guided">跟学</text>
							<text class="legend-sep">›</text>
							<text class="legend-pill lvl-basic">会做</text>
							<text class="legend-sep">›</text>
							<text class="legend-pill lvl-transfer">活用</text>
							<text class="legend-sep">›</text>
							<text class="legend-pill lvl-stable">精通</text>
						</view>
						<text class="legend-note">无提示独立答对 ≥2 题为「会做」，做对变式题为「活用」，隔 ≥2 天再次独立答对为「精通」；出现错题将置顶至「需优先复习」。点击条目可查看作答证据。</text>
					</view>

					<text v-if="!report.masteryList || !report.masteryList.length" class="meta">暂无知识点记录。</text>

					<template v-else>
						<!-- 置顶轻分区：需优先复习 -->
						<view v-if="masteryGroups.reviewItems.length" class="mastery-review-zone">
							<view class="review-zone-head">
								<view class="review-zone-dot" />
								<text class="review-zone-title">需优先复习</text>
							</view>
							<view
								v-for="(item, idx) in masteryGroups.reviewItems"
								:key="item.nodeId"
								class="mastery-item mastery-item--review"
								:class="{ 'mastery-item--last': idx === masteryGroups.reviewItems.length - 1 }"
								@click="toggleMastery(item.nodeId)"
							>
								<view class="mastery-main">
									<text class="mastery-name">{{ item.title }}</text>
									<view class="mastery-right">
										<view class="mastery-dots">
											<view
												v-for="n in 5"
												:key="n"
												class="mastery-dot"
												:class="masteryDotClass(item.displayLevel, n)"
											/>
										</view>
										<text class="mastery-pill mastery-pill--on-tint" :class="`lvl-${String(item.displayLevel).toLowerCase()}`">
											{{ masteryLabel(item.displayLevel) }}
										</text>
										<view class="mastery-chevron" :class="{ 'is-open': expandedNodeId === item.nodeId }" />
									</view>
								</view>

								<view v-if="expandedNodeId === item.nodeId" class="mastery-detail mastery-detail--on-tint">
									<text class="meta num">最近证据日期：{{ item.evidenceDate || '暂无作答证据' }}</text>
									<text class="detail-reason">判定依据：{{ item.reason }}</text>
									<view v-if="item.evidences && item.evidences.length" class="ev-list">
										<view v-for="(ev, ei) in item.evidences" :key="ev.questionId || ev.instance || ei" class="ev-row">
											<view class="ev-row-head">
												<text class="ev-tag" :class="ev.disposition === 'VOID' || ev.correct === null ? 'ev-tag--muted' : (ev.correct ? 'ev-tag--ok' : 'ev-tag--err')">
													{{ ev.disposition === 'VOID' ? '作废' : (ev.correct === null ? '待复核' : (ev.correct ? '答对' : '答错')) }}
												</text>
												<text v-if="ev.score !== null && ev.score !== undefined" class="meta num">{{ ev.score }} 分</text>
												<text class="meta num">
													{{ formatEvTime(ev) }} · {{ ev.hints > 0 ? `${ev.hints} 级提示` : '0 提示独立' }}{{ ev.transfer ? ' · 变式题' : '' }}{{ ev.questionId ? ` · 题#${String(ev.questionId).slice(0, 6)}` : (ev.instance ? ` · #${String(ev.instance).slice(0, 6)}` : '') }}
												</text>
											</view>
											<text v-if="formatErrorType(ev.errorType)" class="ev-err-type">错因：{{ formatErrorType(ev.errorType) }}</text>
											<text v-if="ev.feedback" class="caption">{{ ev.feedback }}</text>
										</view>
									</view>
									<text v-if="item.nextStep" class="detail-next">下一步：{{ item.nextStep }}</text>
									<view class="detail-links">
										<text v-if="item.unitId" class="link-text" @click.stop="jumpNodeUnit(item.nodeId)">回到对应单元 ›</text>
										<text class="link-text" @click.stop="goMistakes">查看项目错题 ›</text>
									</view>
								</view>
							</view>
						</view>

						<!-- 正常进阶列表 -->
						<view
							v-for="(item, idx) in masteryGroups.normalItems"
							:key="item.nodeId"
							class="mastery-item"
							:class="{ 'mastery-item--last': idx === masteryGroups.normalItems.length - 1 }"
							@click="toggleMastery(item.nodeId)"
						>
							<view class="mastery-main">
								<text class="mastery-name">{{ item.title }}</text>
								<view class="mastery-right">
									<view class="mastery-dots">
										<view
											v-for="n in 5"
											:key="n"
											class="mastery-dot"
											:class="masteryDotClass(item.displayLevel, n)"
										/>
									</view>
									<text class="mastery-pill" :class="`lvl-${String(item.displayLevel).toLowerCase()}`">
										{{ masteryLabel(item.displayLevel) }}
									</text>
									<view class="mastery-chevron" :class="{ 'is-open': expandedNodeId === item.nodeId }" />
								</view>
							</view>

							<view v-if="expandedNodeId === item.nodeId" class="mastery-detail">
								<text class="meta num">最近证据日期：{{ item.evidenceDate || '暂无作答证据' }}</text>
								<text class="detail-reason">判定依据：{{ item.reason }}</text>
								<view v-if="item.evidences && item.evidences.length" class="ev-list">
									<view v-for="(ev, ei) in item.evidences" :key="ev.questionId || ev.instance || ei" class="ev-row">
										<view class="ev-row-head">
											<text class="ev-tag" :class="ev.disposition === 'VOID' || ev.correct === null ? 'ev-tag--muted' : (ev.correct ? 'ev-tag--ok' : 'ev-tag--err')">
												{{ ev.disposition === 'VOID' ? '作废' : (ev.correct === null ? '待复核' : (ev.correct ? '答对' : '答错')) }}
											</text>
											<text v-if="ev.score !== null && ev.score !== undefined" class="meta num">{{ ev.score }} 分</text>
											<text class="meta num">
												{{ formatEvTime(ev) }} · {{ ev.hints > 0 ? `${ev.hints} 级提示` : '0 提示独立' }}{{ ev.transfer ? ' · 变式题' : '' }}{{ ev.questionId ? ` · 题#${String(ev.questionId).slice(0, 6)}` : (ev.instance ? ` · #${String(ev.instance).slice(0, 6)}` : '') }}
											</text>
										</view>
										<text v-if="formatErrorType(ev.errorType)" class="ev-err-type">错因：{{ formatErrorType(ev.errorType) }}</text>
										<text v-if="ev.feedback" class="caption">{{ ev.feedback }}</text>
									</view>
								</view>
								<text v-if="item.nextStep" class="detail-next">下一步：{{ item.nextStep }}</text>
								<view class="detail-links">
									<text v-if="item.unitId" class="link-text" @click.stop="jumpNodeUnit(item.nodeId)">回到对应单元 ›</text>
									<text class="link-text" @click.stop="goMistakes">查看项目错题 ›</text>
								</view>
							</view>
						</view>
					</template>
				</view>

				<!-- 明日/后续动态调整（真实来自 report.adjustments[]，支持查看详情与撤销） -->
				<view v-if="adjustmentsList.length" class="native-card">
					<view class="group-head">
						<text class="group-title">次日复习与计划调整</text>
						<text class="meta num">共 {{ adjustmentsList.length }} 项</text>
					</view>

					<view v-for="adj in adjustmentsList" :key="adj.adjustmentId" class="adj-item-card">
						<view class="group-head">
							<text class="adj-item-title">{{ adj.kind === 'SHORT_REVIEW' ? '次日短复习微调' : '计划调整' }}</text>
							<text class="decision-badge">{{ adj.applied ? '已自动应用' : '待确认' }}</text>
						</view>
						<text class="body-copy">原因：{{ adj.reason || '根据本日错题安排针对性复习' }}</text>
						<text v-if="adj.topics && adj.topics.length" class="meta">涉及知识点：{{ adj.topics.join('、') }}</text>
						<text class="meta num">
							调整目标：{{ adj.targetDate ? `${formatMonthDay(adj.targetDate)}` : '下一学习日' }}{{ adj.targetDayIndex ? `（第 ${adj.targetDayIndex} 天）` : '' }}
							{{ adj.minutes ? ` · 占用原订正时间 ${adj.minutes} 分钟` : '' }}
						</text>
						<text class="caption num">
							总预算影响：{{ adj.budgetDeltaMinutes === 0 ? '总学时不变（+0 分钟，在原订正预算内）' : `总学时变化 ${adj.budgetDeltaMinutes > 0 ? '+' : ''}${adj.budgetDeltaMinutes} 分钟` }}
						</text>

						<view class="adj-done-row">
							<text class="link-text" @click="goCalendar">查看逐日计划 ›</text>
							<view v-if="adj.applied && adj.kind === 'SHORT_REVIEW'" class="ghost-btn" :class="{ disabled: adjBusyId === adj.adjustmentId }" @click="undoAdjItem(adj)">
								{{ adjBusyId === adj.adjustmentId ? '撤销中…' : '撤销此调整' }}
							</view>
							<view v-else-if="adj.requiresConfirmation && !adj.applied" class="primary-btn" :class="{ disabled: adjBusyId === adj.adjustmentId }" @click="confirmAdjItem(adj)">
								{{ adjBusyId === adj.adjustmentId ? '确认中…' : '确认并应用' }}
							</view>
						</view>
					</view>
				</view>

				<text v-if="report.__sample" class="sample-note">示例报告 · 真实接口待联调</text>
			</template>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import { getReport, confirmAdjustment, undoAdjustment } from '@/api/v2/index.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { formatMonthDay, formatErrorType, formatLocalDateTime } from '@/utils/format.js';
import { createViewGuard } from '@/utils/viewGuard.js';
import { goBackOr, openCalendar, openKnowledge, openSource, openUnit } from '@/utils/nav.js';

const MASTERY_LABELS = {
	UNSEEN: '未学',
	EXPOSED: '入门',
	GUIDED: '跟学',
	BASIC: '会做',
	TRANSFER: '活用',
	STABLE: '精通',
	REVIEW: '需复习'
};

const MASTERY_STEPS = {
	UNSEEN: { count: 0, tone: 'muted' },
	EXPOSED: { count: 1, tone: 'slate' },
	GUIDED: { count: 2, tone: 'warn' },
	BASIC: { count: 3, tone: 'blue' },
	TRANSFER: { count: 4, tone: 'blue' },
	STABLE: { count: 5, tone: 'ok' },
	REVIEW: { count: 1, tone: 'danger' }
};

const routeOpts = ref({});
const loading = ref(true);
const errorMsg = ref('');
const report = ref(null);
const expandedNodeId = ref('');
const showMasteryLegend = ref(false);
const adjBusyId = ref('');
const hwDismissed = ref(false);
const guard = createViewGuard();

const actualDurationLabel = computed(() => {
	const r = report.value;
	if (!r) return '0 分钟';
	const mins = Number(r.actualMinutes || 0);
	const secs = Number(r.actualSeconds || 0);
	if (mins > 0) return `${mins} 分钟`;
	if (secs > 0) return `不足 1 分钟（${secs} 秒）`;
	return '0 分钟';
});

const adjustmentsList = computed(() => {
	if (Array.isArray(report.value?.adjustments) && report.value.adjustments.length) {
		return report.value.adjustments;
	}
	if (report.value?.adjustment) return [report.value.adjustment];
	return [];
});

function formatEvTime(ev) {
	if (ev?.submittedAt) {
		const formatted = formatLocalDateTime(ev.submittedAt, '', report.value?.timezone || 'Asia/Shanghai');
		if (formatted) {
			const m = formatted.match(/^\d{4}-(\d{2})-(\d{2}) (\d{2}:\d{2})$/);
			if (m) return `${Number(m[1])}/${Number(m[2])} ${m[3]}`;
			return formatted;
		}
	}
	return ev?.date || '未知时间';
}

const reviewScopeTitle = computed(() => {
	const sc = report.value?.scope || routeOpts.value?.scope || 'day';
	if (sc === 'final') return '结课学情复盘';
	if (sc === 'phase' || sc === 'stage') return '阶段学情复盘';
	return '今日学情复盘';
});

const mistakeScopeLabel = computed(() => {
	const sc = report.value?.scope || routeOpts.value?.scope || 'day';
	if (sc === 'final') return '累计错题';
	if (sc === 'phase' || sc === 'stage') return '阶段错题';
	return '今日错题';
});

const canTakePractice = computed(() => Boolean(
	report.value?.dayId
	&& (report.value?.assessmentStatus === 'PENDING' || report.value?.assessmentStatus === 'IN_PROGRESS')
));

const reviewView = computed(() => {
	const r = report.value;
	if (!r) return { hasContent: false, headerMeta: '', rows: [], nextAction: null };
	const facts = Array.isArray(r.reviewFacts) ? r.reviewFacts.filter(Boolean).map(s => String(s).trim()) : [];
	if (!facts.length) {
		return { hasContent: false, headerMeta: '', rows: [], nextAction: null };
	}

	let headerMeta = '';
	let evidenceRow = null;
	let timeRow = null;
	let nextAction = null;
	const extraRows = [];

	for (const fact of facts) {
		// 单元进度与综合测试已在顶部总览卡展示，此处不再重复呈现
		if (fact.startsWith('单元完成')) {
			continue;
		}

		if (!evidenceRow && (fact.startsWith('共记录') || fact.includes('暂无作答证据'))) {
			if (fact.includes('暂无作答证据')) {
				headerMeta = '0 条证据';
				evidenceRow = {
					key: 'evidence',
					kind: 'evidence',
					dotTone: 'muted',
					emptyText: '当前范围内暂无作答证据，知识点掌握等级尚未通过做题验证。',
					focusNodes: [],
					tailText: '',
					plainText: ''
				};
			} else {
				const evMatch = fact.match(/共记录\s*(\d+)\s*条作答证据/);
				const kpMatch = fact.match(/覆盖\s*(\d+)\s*个知识点/);
				const recMatch = fact.match(/(\d+)\s*个知识点先错后对/);
				const guidedMatch = fact.match(/(\d+)\s*个仅在提示下完成/);
				const revMatch = fact.match(/(\d+)\s*个需重点复习(?:[（(]([^）)]+)[）)])?/);

				const metaParts = [];
				if (evMatch) metaParts.push(`${evMatch[1]} 条证据`);
				if (kpMatch) metaParts.push(`${kpMatch[1]} 知识点`);
				headerMeta = metaParts.join(' · ');

				const focusNodes = revMatch && revMatch[2]
					? revMatch[2].split(/[、,，]/).map(x => x.trim()).filter(Boolean)
					: [];

				const secondaryParts = [];
				if (recMatch && Number(recMatch[1]) > 0) {
					secondaryParts.push(`${recMatch[1]} 个知识点先错后对`);
				}
				if (guidedMatch && Number(guidedMatch[1]) > 0) {
					secondaryParts.push(`${guidedMatch[1]} 个仅在提示下完成`);
				}

				let dotTone = 'ok';
				let tailText = '';
				let plainText = '';
				if (focusNodes.length > 0) {
					dotTone = 'danger';
					tailText = secondaryParts.length ? `另有 ${secondaryParts.join('、')}` : '';
				} else if (secondaryParts.length > 0) {
					dotTone = 'warn';
					plainText = `本次有 ${secondaryParts.join('、')}，暂无待重点复习知识点。`;
				} else {
					dotTone = 'ok';
					plainText = '本次作答表现稳定，暂无待重点复习知识点。';
				}

				evidenceRow = {
					key: 'evidence',
					kind: 'evidence',
					dotTone,
					emptyText: '',
					focusNodes,
					tailText,
					plainText
				};
			}
			continue;
		}

		if (!timeRow && fact.startsWith('时间预算对比')) {
			const planMatch = fact.match(/计划\s*(\d+)\s*分钟/);
			const planned = planMatch ? Number(planMatch[1]) : Number(r.plannedMinutes ?? 0);
			const actual = Number(r.actualMinutes ?? 0);
			const actualSeconds = Number(r.actualSeconds ?? 0);

			let diffLabel = '与计划持平';
			if (fact.includes('超出计划')) {
				const overMatch = fact.match(/超出计划\s*(\d+)\s*分钟/);
				diffLabel = overMatch ? `超出计划 ${overMatch[1]} 分钟` : '超出计划';
			} else if (fact.includes('低于计划')) {
				const underMatch = fact.match(/低于计划\s*(\d+)\s*分钟/);
				diffLabel = underMatch ? `低于计划 ${underMatch[1]} 分钟` : '低于计划';
			}

			const tip = actual === 0 && actualSeconds === 0
				? '暂未记录有效计时，可在阅读页自动计时或补录学习时间'
				: '';

			timeRow = {
				key: 'time',
				kind: 'time',
				dotTone: 'muted',
				planned,
				actual,
				actualSeconds,
				diffLabel,
				tip
			};
			continue;
		}

		if (!nextAction && fact.startsWith('下一步建议')) {
			const content = fact.replace(/^下一步建议[：:]\s*/, '');
			const dueMatch = content.match(/[（(]计划复测日期[：:]\s*([^）)]+)[）)]/);
			let body = content;
			if (dueMatch) {
				body = body.replace(dueMatch[0], '');
			}
			body = body.replace(/\s+/g, ' ').trim();

			nextAction = {
				dueDate: dueMatch ? dueMatch[1].trim() : '',
				body
			};
			continue;
		}

		extraRows.push({
			key: `extra-${extraRows.length}`,
			kind: 'extra',
			dotTone: 'muted',
			text: fact
		});
	}

	const rows = [
		...(evidenceRow ? [evidenceRow] : []),
		...(timeRow ? [timeRow] : []),
		...extraRows
	];

	return {
		hasContent: Boolean(rows.length || nextAction),
		headerMeta,
		rows,
		nextAction
	};
});

function resolveDisplayLevel(item) {
	const lvl = String(item?.level || 'UNSEEN').toUpperCase();
	if (lvl !== 'REVIEW') return lvl;
	const evs = Array.isArray(item?.evidences) ? item.evidences : [];
	const validEvs = evs.filter(ev => ev && ev.disposition !== 'VOID' && ev.correct !== null);
	let indepCount = 0;
	let hasTransfer = false;
	let hasGuided = false;
	for (const ev of validEvs) {
		if (!ev.correct) continue;
		if (Number(ev.hints || 0) > 0) {
			hasGuided = true;
		} else {
			indepCount += 1;
			if (ev.transfer) hasTransfer = true;
		}
	}
	if (hasTransfer) return 'TRANSFER';
	if (indepCount >= 2) return 'BASIC';
	if (hasGuided) return 'GUIDED';
	if (indepCount >= 1 || validEvs.length > 0) return 'EXPOSED';
	return 'UNSEEN';
}

const masteryGroups = computed(() => {
	const list = Array.isArray(report.value?.masteryList) ? report.value.masteryList : [];
	const reviewItems = [];
	const normalItems = [];
	for (const item of list) {
		const enriched = {
			...item,
			displayLevel: resolveDisplayLevel(item)
		};
		if (item?.level === 'REVIEW' || Number(item?.mistakeCount || 0) > 0) {
			reviewItems.push(enriched);
		} else {
			normalItems.push(enriched);
		}
	}
	return { reviewItems, normalItems };
});

function masteryLabel(level) {
	return MASTERY_LABELS[level] || '入门';
}

function masteryDotClass(level, index) {
	const cfg = MASTERY_STEPS[level] || MASTERY_STEPS.UNSEEN;
	return index <= cfg.count ? `is-${cfg.tone}` : 'is-empty';
}

function currentUserScope() {
	try {
		return String(uni.getStorageSync('userId') || '').trim() || 'guest';
	} catch (e) {
		return 'guest';
	}
}

function hwKey(pid, did) {
	return `xt:draft:hw-ack:${currentUserScope()}:${pid || 'unknown'}:${did || 'all'}`;
}

async function loadReport() {
	const opts = routeOpts.value || {};
	const devMock = isDevMockMode(opts);
	const pid = opts.projectId || (devMock ? 'metrics' : '');
	const did = opts.dayId || (devMock ? 'd4' : '');
	const token = guard.begin({ userId: currentUserScope(), projectId: pid, dayId: did });
	loading.value = true;
	errorMsg.value = '';
	try {
		const data = await getReport({ projectId: pid, dayId: did, scope: opts.scope || 'day' }, opts);
		if (!token.isValid()) return;
		report.value = data;
		try {
			hwDismissed.value = Boolean(uni.getStorageSync(hwKey(data?.projectId || pid, data?.dayId || did)));
		} catch (e) {
			hwDismissed.value = false;
		}
	} catch (e) {
		if (!token.isValid()) return;
		report.value = null;
		errorMsg.value = e?.message || '读取学习总结失败，请重试。';
	} finally {
		if (token.isValid()) loading.value = false;
	}
}

let hasLoadedOnce = false;
onLoad((opts = {}) => {
	routeOpts.value = opts;
	hasLoadedOnce = true;
	loadReport();
});
onShow(() => {
	if (hasLoadedOnce && !loading.value) loadReport();
});

function toggleMastery(nodeId) {
	expandedNodeId.value = expandedNodeId.value === nodeId ? '' : nodeId;
}

async function confirmAdjItem(adj) {
	if (!adj?.adjustmentId || adjBusyId.value) return;
	adjBusyId.value = adj.adjustmentId;
	try {
		await confirmAdjustment({
			adjustmentId: adj.adjustmentId,
			projectId: report.value?.projectId,
			expectedVersion: adj.version ?? report.value?.version,
			contentHash: adj.contentHash
		}, routeOpts.value);
		uni.showToast({ title: '已确认并应用调整', icon: 'none' });
		await loadReport();
	} catch (e) {
		uni.showToast({ title: e?.message || '调整确认失败', icon: 'none' });
	} finally {
		adjBusyId.value = '';
	}
}

async function undoAdjItem(adj) {
	if (!adj?.adjustmentId || adjBusyId.value) return;
	adjBusyId.value = adj.adjustmentId;
	try {
		await undoAdjustment({
			adjustmentId: adj.adjustmentId,
			projectId: report.value?.projectId,
			expectedVersion: adj.version ?? report.value?.version
		}, routeOpts.value);
		uni.showToast({ title: '已撤销次日复习调整', icon: 'none' });
		await loadReport();
	} catch (e) {
		uni.showToast({ title: e?.message || '撤销调整失败，可能已开始该日学习', icon: 'none' });
	} finally {
		adjBusyId.value = '';
	}
}

function dismissHomework() {
	hwDismissed.value = true;
	try {
		uni.setStorageSync(hwKey(report.value?.projectId, report.value?.dayId), 1);
	} catch (e) {}
}

function openHomeworkSource() {
	const hw = report.value?.teacherHomework;
	if (!hw || !hw.materialId) {
		uni.showToast({ title: '缺少课件资料编号，暂不可预览', icon: 'none' });
		return;
	}
	openSource({ materialId: hw.materialId, page: hw.page || 1 });
}

function jumpNodeUnit(nodeId) {
	const item = (report.value?.masteryList || []).find(x => x.nodeId === nodeId);
	if (!report.value?.projectId || !item?.unitId) {
		uni.showToast({ title: '该知识点暂无对应学习单元', icon: 'none' });
		return;
	}
	openUnit({
		projectId: report.value.projectId,
		dayId: item.dayId || report.value.dayId || '',
		unitId: item.unitId
	});
}

function goPractice() {
	const pid = encodeURIComponent(report.value?.projectId || '');
	const did = encodeURIComponent(report.value?.dayId || '');
	if (!pid || !did) return;
	uni.navigateTo({ url: `/pages/library/practice?projectId=${pid}&dayId=${did}` });
}

function goMistakes() {
	const pid = encodeURIComponent(report.value?.projectId || '');
	const title = encodeURIComponent(report.value?.projectTitle || '');
	if (!pid) return;
	uni.navigateTo({ url: `/pages/home/mistake-book?projectId=${pid}&projectTitle=${title}` });
}

function goKnowledge() {
	if (!report.value?.projectId) return;
	openKnowledge({ projectId: report.value.projectId });
}

function goCalendar() {
	if (!report.value?.projectId) return;
	openCalendar({ projectId: report.value.projectId });
}

function handleBack() {
	goBackOr(() => uni.switchTab({ url: '/pages/learn/index' }));
}
</script>

<style lang="scss" scoped>
.native-page {
	position: relative;
	isolation: isolate;
	min-height: 100vh;
	background: transparent;
	padding-bottom: calc(28px + env(safe-area-inset-bottom));
	box-sizing: border-box;
}

.native-topbar {
	position: sticky;
	top: 0;
	z-index: 20;
	padding: calc(var(--status-bar-height, 0px) + 10px) 16px 10px;
	display: flex;
	align-items: center;
	justify-content: space-between;
	background: rgba(255, 255, 255, 0.76);
	backdrop-filter: blur(14px);
	border-bottom: 1px solid rgba(15, 23, 42, 0.06);
}

.nav-icon {
	width: 36px;
	height: 36px;
	border-radius: 999px;
	display: flex;
	align-items: center;
	justify-content: center;
}

.nav-title {
	font-size: 16px;
	font-weight: 600;
	color: var(--a3-ink-primary);
}

.page-inner {
	padding: 14px 16px 24px;
	display: flex;
	flex-direction: column;
	gap: 12px;
}

.native-card {
	background: rgba(255, 255, 255, 0.88);
	backdrop-filter: blur(16px);
	border: 1px solid rgba(255, 255, 255, 0.94);
	border-radius: 18px;
	padding: 16px;
	box-shadow: 0 8px 24px rgba(15, 23, 42, 0.06);
	display: flex;
	flex-direction: column;
	gap: 10px;
}

.hero-title {
	font-size: 20px;
	line-height: 28px;
	font-weight: 700;
	color: var(--a3-ink-primary);
}

.meta {
	font-size: 13px;
	line-height: 19px;
	color: var(--a3-ink-secondary);
}

.num {
	font-variant-numeric: tabular-nums;
}

.stat-grid {
	display: flex;
	gap: 10px;
}

.stat-box {
	flex: 1;
	padding: 12px;
	border-radius: 14px;
	background: rgba(244, 247, 252, 0.9);
	border: 1px solid rgba(79, 125, 243, 0.1);
	display: flex;
	flex-direction: column;
	gap: 4px;
}

.stat-label {
	font-size: 12px;
	color: var(--a3-ink-tertiary);
}

.stat-val {
	font-size: 20px;
	line-height: 26px;
	font-weight: 700;
	color: var(--a3-ink-primary);
}

.stat-val--muted {
	color: #7a6024;
}

.stat-sub {
	font-size: 12px;
	color: var(--a3-ink-secondary);
}

.time-row {
	display: flex;
	align-items: center;
	justify-content: space-between;
	flex-wrap: wrap;
	gap: 6px;
	padding-top: 8px;
	border-top: 1px solid rgba(15, 23, 42, 0.06);
}

.skipped-cta-row {
	margin-top: 4px;
}

.hw-card {
	background: rgba(255, 250, 238, 0.92);
	border-color: rgba(182, 122, 50, 0.25);
}

.hw-head {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 8px;
}

.hw-badge {
	font-size: 12px;
	font-weight: 600;
	color: #8a5b14;
	background: rgba(182, 122, 50, 0.14);
	padding: 3px 8px;
	border-radius: 999px;
}

.hw-actions {
	display: flex;
	align-items: center;
	gap: 12px;
	flex-wrap: wrap;
}

.group-head {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 8px;
}

.group-title,
.card-title {
	font-size: 15px;
	font-weight: 600;
	color: var(--a3-ink-primary);
}

.body-copy {
	font-size: 14px;
	line-height: 22px;
	color: var(--a3-ink-primary);
}

.mastery-card {
	gap: 8px;
}

.legend-trigger {
	display: flex;
	align-items: center;
	gap: 5px;
	padding: 2px 0;
}

.legend-trigger-text {
	font-size: 12px;
	color: var(--a3-ink-secondary);
}

.legend-trigger-icon {
	width: 16px;
	height: 16px;
	border-radius: 999px;
	border: 1px solid rgba(100, 116, 139, 0.35);
	font-size: 11px;
	line-height: 14px;
	text-align: center;
	color: var(--a3-ink-secondary);
	box-sizing: border-box;
}

.legend-trigger-icon.is-open {
	border-color: var(--a3-accent);
	color: var(--a3-accent);
	background: rgba(79, 125, 243, 0.08);
}

.mastery-legend {
	padding: 10px 12px;
	border-radius: 12px;
	background: #f7f9fc;
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.legend-steps {
	display: flex;
	align-items: center;
	flex-wrap: wrap;
	gap: 4px;
}

.legend-pill {
	font-size: 11px;
	font-weight: 600;
	padding: 2px 7px;
	border-radius: 5px;
	line-height: 16px;
}

.legend-sep {
	font-size: 12px;
	color: #cbd5e1;
}

.legend-note {
	font-size: 12px;
	line-height: 18px;
	color: var(--a3-ink-tertiary, #8a93a3);
}

.mastery-review-zone {
	margin: 2px -10px 2px;
	padding: 8px 10px;
	border-radius: 12px;
	background: #fff7f6;
	border: 1px solid #fde4e1;
	display: flex;
	flex-direction: column;
}

.review-zone-head {
	display: flex;
	align-items: center;
	gap: 6px;
	margin-bottom: 4px;
}

.review-zone-dot {
	width: 6px;
	height: 6px;
	border-radius: 999px;
	background: #c24135;
	flex-shrink: 0;
}

.review-zone-title {
	font-size: 11px;
	font-weight: 600;
	color: #b5473d;
	line-height: 16px;
}

.mastery-item {
	padding: 11px 0;
	border-bottom: 1px solid rgba(15, 23, 42, 0.06);
	display: flex;
	flex-direction: column;
	gap: 8px;
}

.mastery-item--review {
	padding: 8px 0;
	border-bottom-color: rgba(194, 65, 53, 0.1);
}

.mastery-item--last {
	border-bottom: none;
	padding-bottom: 2px;
}

.mastery-pill--on-tint.lvl-exposed,
.mastery-pill--on-tint.lvl-unseen {
	background: rgba(255, 255, 255, 0.9);
}

.mastery-detail--on-tint {
	background: rgba(255, 255, 255, 0.88);
}

.mastery-main {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 10px;
}

.mastery-name {
	font-size: 14px;
	font-weight: 500;
	color: var(--a3-ink-primary);
	flex: 1;
	min-width: 0;
}

.mastery-right {
	display: flex;
	align-items: center;
	gap: 8px;
	flex-shrink: 0;
}

.mastery-dots {
	display: flex;
	align-items: center;
	gap: 3px;
}

.mastery-dot {
	width: 5px;
	height: 5px;
	border-radius: 999px;
}

.mastery-dot.is-empty {
	background: #e2e8f0;
}

.mastery-dot.is-slate {
	background: #94a3b8;
}

.mastery-dot.is-warn {
	background: #c58a2e;
}

.mastery-dot.is-blue {
	background: #4f7df3;
}

.mastery-dot.is-ok {
	background: #2b8a66;
}

.mastery-dot.is-danger {
	background: #c24135;
}

.mastery-pill {
	font-size: 12px;
	font-weight: 600;
	padding: 3px 9px;
	border-radius: 999px;
	min-width: 44px;
	text-align: center;
	box-sizing: border-box;
	flex-shrink: 0;
}

.mastery-chevron {
	width: 6px;
	height: 6px;
	border-right: 1.5px solid #94a3b8;
	border-bottom: 1.5px solid #94a3b8;
	transform: rotate(45deg);
	margin-top: -2px;
	margin-right: 2px;
	transition: transform 0.18s ease;
	flex-shrink: 0;
}

.mastery-chevron.is-open {
	transform: rotate(-135deg);
	margin-top: 2px;
}

.lvl-stable { background: rgba(43, 138, 102, 0.13); color: #1f6b4e; }
.lvl-transfer { background: rgba(79, 125, 243, 0.13); color: #2f5ac7; }
.lvl-basic { background: rgba(79, 125, 243, 0.09); color: #4064be; }
.lvl-guided { background: rgba(182, 122, 50, 0.14); color: #8a5b14; }
.lvl-review { background: rgba(208, 105, 85, 0.14); color: #a84032; }
.lvl-exposed,
.lvl-unseen { background: rgba(100, 116, 139, 0.12); color: #526072; }

.mastery-detail {
	padding: 10px 12px;
	border-radius: 12px;
	background: rgba(244, 247, 252, 0.85);
	display: flex;
	flex-direction: column;
	gap: 5px;
}

.detail-reason {
	font-size: 13px;
	line-height: 20px;
	color: var(--a3-ink-primary);
}

.detail-links {
	display: flex;
	align-items: center;
	gap: 16px;
	margin-top: 2px;
}

.link-text {
	font-size: 13px;
	font-weight: 500;
	color: var(--a3-accent);
}

.diff-list {
	display: flex;
	flex-direction: column;
	gap: 6px;
	padding: 10px 12px;
	border-radius: 12px;
	background: rgba(244, 247, 252, 0.85);
}

.diff-row {
	display: flex;
	align-items: flex-start;
	gap: 8px;
}

.diff-mark {
	width: 18px;
	height: 18px;
	border-radius: 6px;
	font-size: 12px;
	font-weight: 700;
	display: flex;
	align-items: center;
	justify-content: center;
	flex-shrink: 0;
	margin-top: 2px;
}

.diff-mark.is-add {
	background: rgba(43, 138, 102, 0.14);
	color: #1f6b4e;
}

.diff-mark.is-mod {
	background: rgba(79, 125, 243, 0.14);
	color: #2f5ac7;
}

.diff-text {
	flex: 1;
	font-size: 13px;
	line-height: 20px;
	color: var(--a3-ink-primary);
}

.adj-actions {
	display: flex;
	flex-direction: column;
	gap: 8px;
	margin-top: 2px;
}

.adj-sub-row {
	display: flex;
	gap: 8px;
}

.adj-half {
	flex: 1;
	text-align: center;
}

.adj-done-row {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 8px;
	flex-wrap: wrap;
}

.decision-badge {
	font-size: 12px;
	font-weight: 600;
	color: #1f6b4e;
	background: rgba(43, 138, 102, 0.12);
	padding: 3px 9px;
	border-radius: 999px;
}

.primary-btn {
	height: 44px;
	padding: 0 16px;
	border-radius: 12px;
	background: var(--a3-accent);
	color: #ffffff;
	font-size: 14px;
	font-weight: 600;
	display: flex;
	align-items: center;
	justify-content: center;
}

.primary-btn--full {
	width: 100%;
	box-sizing: border-box;
}

.ghost-btn {
	height: 38px;
	padding: 0 12px;
	border-radius: 10px;
	background: rgba(255, 255, 255, 0.9);
	border: 1px solid rgba(15, 23, 42, 0.12);
	color: var(--a3-ink-primary);
	font-size: 13px;
	font-weight: 500;
	display: flex;
	align-items: center;
	justify-content: center;
	box-sizing: border-box;
}

.text-btn {
	padding: 6px 8px;
	font-size: 13px;
	font-weight: 500;
	color: var(--a3-ink-secondary);
}

.sample-note {
	text-align: center;
	font-size: 12px;
	color: var(--a3-ink-tertiary);
	padding: 4px 0;
}

.skipped-hint {
	margin-top: 8px;
	display: block;
}

.review-card {
	gap: 10px;
}

.rf-flow {
	display: flex;
	flex-direction: column;
	gap: 10px;
}

.rf-list {
	display: flex;
	flex-direction: column;
}

.rf-row {
	display: flex;
	align-items: flex-start;
	gap: 10px;
	padding: 10px 0;
	border-top: 1px solid rgba(15, 23, 42, 0.06);
}

.rf-row--first {
	padding-top: 2px;
	border-top: none;
}

.rf-dot {
	width: 6px;
	height: 6px;
	border-radius: 999px;
	margin-top: 8px;
	flex-shrink: 0;
}

.rf-dot.is-danger {
	background: #c24135;
}

.rf-dot.is-warn {
	background: #b67a32;
}

.rf-dot.is-ok {
	background: #2b8a66;
}

.rf-dot.is-muted {
	background: #cbd5e1;
}

.rf-row-body {
	flex: 1;
	min-width: 0;
	display: flex;
	flex-direction: column;
	gap: 3px;
}

.rf-inline-flow {
	display: flex;
	align-items: center;
	flex-wrap: wrap;
	gap: 5px;
	line-height: 22px;
}

.rf-copy {
	font-size: 13.5px;
	line-height: 22px;
	color: var(--a3-ink-primary);
}

.rf-sub-copy {
	font-size: 13.5px;
	line-height: 22px;
	color: var(--a3-ink-secondary);
}

.rf-focus-chip {
	font-size: 12px;
	font-weight: 600;
	line-height: 18px;
	color: #b5473d;
	background: #fff0ed;
	padding: 2px 8px;
	border-radius: 6px;
}

.rf-time-line {
	display: flex;
	align-items: baseline;
	flex-wrap: wrap;
	gap: 6px;
	line-height: 21px;
}

.rf-strong {
	font-size: 13.5px;
	font-weight: 600;
	color: var(--a3-ink-primary);
}

.rf-time-diff {
	font-size: 12px;
	color: var(--a3-ink-tertiary, #8a93a3);
}

.rf-tip-copy {
	font-size: 12px;
	line-height: 18px;
	color: var(--a3-ink-tertiary, #8a93a3);
}

.rf-next-bar {
	padding: 11px 12px;
	border-radius: 12px;
	background: #f5f8ff;
	display: flex;
	flex-direction: column;
	gap: 4px;
}

.rf-next-head {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 8px;
	flex-wrap: wrap;
}

.rf-next-label {
	font-size: 12px;
	font-weight: 600;
	color: #2f5ac7;
}

.rf-next-date {
	font-size: 12px;
	color: var(--a3-accent);
}

.rf-next-body {
	font-size: 13px;
	line-height: 20px;
	color: var(--a3-ink-primary);
}

.ev-list {
	display: flex;
	flex-direction: column;
	gap: 6px;
	margin: 6px 0;
	padding: 8px 10px;
	border-radius: 8px;
	background: rgba(15, 23, 42, 0.03);
}

.ev-row {
	display: flex;
	flex-direction: column;
	gap: 4px;
}

.ev-row-head {
	display: flex;
	align-items: center;
	gap: 8px;
	flex-wrap: wrap;
}

.ev-err-type {
	font-size: 12px;
	color: #b45309;
	font-weight: 500;
}

.caption {
	font-size: 12px;
	line-height: 18px;
	color: var(--a3-ink-secondary);
}

.adj-item-card {
	display: flex;
	flex-direction: column;
	gap: 6px;
	padding: 12px 14px;
	border-radius: 12px;
	background: rgba(248, 250, 252, 0.9);
	border: 1px solid rgba(15, 23, 42, 0.06);
	margin-top: 8px;
}

.adj-item-title {
	font-size: 14px;
	font-weight: 700;
	color: var(--a3-ink-primary);
}

.ghost-btn.disabled,
.primary-btn.disabled {
	opacity: 0.45;
	pointer-events: none;
}

.ev-tag {
	font-size: 11px;
	font-weight: 600;
	padding: 2px 6px;
	border-radius: 4px;
}

.ev-tag--ok {
	background: rgba(22, 163, 74, 0.12);
	color: #15803d;
}

.ev-tag--err {
	background: rgba(220, 38, 38, 0.1);
	color: #b91c1c;
}

.ev-tag--muted {
	background: rgba(100, 116, 139, 0.14);
	color: #475569;
}

.detail-next {
	font-size: 13px;
	line-height: 1.5;
	color: #1f4e43;
	margin-top: 4px;
}

.adj-done-links {
	display: flex;
	align-items: center;
	gap: 14px;
}
</style>
