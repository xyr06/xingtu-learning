<template>
	<view class="native-page">
		<TimeBackground />
		<view class="native-topbar">
			<view class="nav-icon" @click="handleBack"><up-icon name="arrow-left" size="20" color="#1a1a1a" /></view>
			<text class="nav-title">{{ knowledge?.projectTitle ? `${knowledge.projectTitle} · 知识目录` : '知识目录' }}</text>
			<view class="nav-icon"></view>
		</view>

		<view class="page-inner">
			<!-- 搜索与筛选条（单行平衡布局） -->
			<view class="native-card filter-card">
				<view class="search-box">
					<up-icon name="search" size="16" color="#8a93a3" />
					<input
						v-model="keyword"
						class="search-input"
						type="text"
						placeholder="搜索知识点名称或来源页码…"
					/>
					<text v-if="keyword" class="clear-btn" @click="keyword = ''">清除</text>
				</view>

				<view class="pill-bar">
					<view class="pill-group">
						<text class="pill num" :class="{ active: !onlyWeak }" @click="onlyWeak = false">全部 {{ totalNodes }}</text>
						<text class="pill num" :class="{ active: onlyWeak }" @click="onlyWeak = true">待巩固 {{ weakNodesCount }}</text>
					</view>
					<view class="mode-switch">
						<text class="mode-tab" :class="{ active: viewMode === 'tree' }" @click="viewMode = 'tree'">章节</text>
						<text class="mode-tab" :class="{ active: viewMode === 'deps' }" @click="viewMode = 'deps'">依赖</text>
					</view>
				</view>
			</view>

			<view v-if="loading" class="native-card"><text class="meta">正在读取知识目录…</text></view>
			<view v-else-if="errorMsg" class="native-card">
				<text class="card-title">加载失败</text>
				<text class="meta">{{ errorMsg }}</text>
				<view class="primary-btn" @click="loadKnowledge">重试</view>
			</view>

			<view v-else-if="filteredFlatNodes.length === 0" class="native-card empty-box">
				<text class="card-title">没有匹配的知识点</text>
				<text class="meta">可清空搜索词或切换回「全部知识点」查看完整目录。</text>
				<view class="ghost-btn" @click="resetFilters">重置筛选</view>
			</view>

			<!-- 视图 1：按章节折叠的知识目录树 -->
			<template v-else-if="viewMode === 'tree'">
				<view v-for="ch in filteredChapters" :key="ch.chapterId" class="native-card chapter-card">
					<view class="chapter-head" @click="toggleChapter(ch.chapterId)">
						<view class="chapter-copy">
							<text class="chapter-title">{{ ch.title }}</text>
							<view class="chapter-meta-row num">
								<text class="meta">{{ ch.nodes.length }} 个知识点</text>
								<text v-if="ch.reviewItems.length" class="chapter-stat is-danger">· {{ ch.reviewItems.length }} 项需复习</text>
								<text v-else-if="ch.stableCount > 0" class="chapter-stat is-ok">· {{ ch.stableCount }} 项已精通</text>
							</view>
						</view>
						<up-icon :name="collapsedChapters[ch.chapterId] ? 'arrow-down' : 'arrow-up'" size="16" color="#667085" />
					</view>

					<view v-if="!collapsedChapters[ch.chapterId]" class="node-list">
						<view
							v-for="(node, ni) in ch.nodes"
							:key="node.nodeId"
							class="node-row"
							:class="{
								'node-row--review-box': node.needsReview,
								'node-row--last': ni === ch.nodes.length - 1
							}"
							@click="toggleNode(node.nodeId)"
						>
							<view v-if="node.needsReview" class="review-zone-head">
								<view class="review-zone-dot" />
								<text class="review-zone-title">需优先复习</text>
							</view>
							<view class="node-top">
								<text class="node-name">{{ node.title }}</text>
								<view class="mastery-right">
									<view class="mastery-dots">
										<view
											v-for="n in 5"
											:key="n"
											class="mastery-dot"
											:class="masteryDotClass(node.displayLevel, n)"
										/>
									</view>
									<text
										class="mastery-pill"
										:class="[`lvl-${String(node.displayLevel).toLowerCase()}`, { 'mastery-pill--on-tint': node.needsReview }]"
									>
										{{ masteryLabel(node.displayLevel) }}
									</text>
									<view class="mastery-chevron" :class="{ 'is-open': expandedNodeId === node.nodeId }" />
								</view>
							</view>
							<text v-if="node.sourceRef" class="source-line">{{ node.sourceRef }}</text>
							<text v-if="node.dependencies?.length" class="dep-line">前置 · {{ node.dependencies.join('、') }}</text>

							<view v-if="expandedNodeId === node.nodeId" class="node-detail" :class="{ 'node-detail--on-tint': node.needsReview }">
								<template v-if="node.evidence?.length">
									<view v-for="(ev, ei) in node.evidence" :key="ei" class="ev-row">
										<text class="meta num">{{ ev.date }} · {{ ev.kind }}</text>
										<text class="ev-detail">{{ ev.detail }}</text>
									</view>
								</template>
								<text v-else class="meta">尚未产生练习或检测证据，完成对应单元后会实时写入。</text>

								<view class="node-actions">
									<text class="link-text" @click.stop="goUnit(node)">定位学习单元 ›</text>
									<text class="link-text" @click.stop="askAboutNode(node)">向星图提问 ›</text>
								</view>
							</view>
						</view>
					</view>
				</view>
			</template>

			<!-- 视图 2：等价依赖关系列表（替代手机小屏强行拖拽图谱） -->
			<template v-else>
				<view class="native-card">
					<text class="card-title">知识点前置依赖关系</text>
					<text class="meta">按学习先后顺序列出依赖链路，点击任意项可定位到学习单元。</text>

					<view
						v-for="(node, ni) in filteredFlatNodes"
						:key="node.nodeId"
						class="dep-item"
						:class="{ 'dep-item--last': ni === filteredFlatNodes.length - 1 }"
						@click="goUnit(node)"
					>
						<view class="node-top">
							<text class="node-name">{{ node.title }}</text>
							<view class="mastery-right">
								<view class="mastery-dots">
									<view
										v-for="n in 5"
										:key="n"
										class="mastery-dot"
										:class="masteryDotClass(node.displayLevel, n)"
									/>
								</view>
								<text class="mastery-pill" :class="`lvl-${String(node.displayLevel).toLowerCase()}`">
									{{ masteryLabel(node.displayLevel) }}
								</text>
							</view>
						</view>
						<text class="source-line">
							{{ node.dependencies?.length ? `${node.dependencies.join(' + ')} → 本知识点` : '基础起点（无前置依赖）' }}
						</text>
						<text class="link-text">进入对应单元（{{ node.sourceRef }}）›</text>
					</view>
				</view>
			</template>

			<!-- 页面底部常驻：掌握等级说明 -->
			<view v-if="!loading && !errorMsg" class="native-card legend-footer-card">
				<text class="legend-footer-title">掌握等级说明</text>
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
				<text class="legend-note">无提示独立答对 ≥2 题为「会做」，做对变式题为「活用」，隔 ≥2 天再次独立答对为「精通」；出现错题将标红提示「需优先复习」。点击条目可查看作答证据。</text>
			</view>

			<text v-if="knowledge?.__sample" class="sample-note">示例知识目录 · 真实接口待联调</text>
		</view>
	</view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import { getKnowledge } from '@/api/v2/index.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { createViewGuard } from '@/utils/viewGuard.js';
import { goBackOr, openChat, openUnit } from '@/utils/nav.js';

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

const WEAK_LEVELS = new Set(['REVIEW', 'GUIDED', 'EXPOSED', 'UNSEEN']);

const routeOpts = ref({});
const loading = ref(true);
const errorMsg = ref('');
const knowledge = ref(null);
const keyword = ref('');
const onlyWeak = ref(false);
const viewMode = ref('tree'); // tree | deps
const expandedNodeId = ref('');
const collapsedChapters = reactive({});
const guard = createViewGuard();

function resolveDisplayLevel(node) {
	const lvl = String(node?.mastery || 'UNSEEN').toUpperCase();
	if (lvl !== 'REVIEW') return lvl;
	const rawEvs = Array.isArray(node?.evidence) ? node.evidence : (Array.isArray(node?.evidences) ? node.evidences : []);
	const validEvs = rawEvs.filter(ev => ev && ev.disposition !== 'VOID' && ev.correct !== null);
	return validEvs.length > 0 ? 'EXPOSED' : 'UNSEEN';
}

function enrichNode(node, chapterTitle = '') {
	return {
		...node,
		chapterTitle,
		displayLevel: resolveDisplayLevel(node),
		needsReview: String(node?.mastery || '').toUpperCase() === 'REVIEW'
	};
}

const allFlatNodes = computed(() => {
	const chapters = knowledge.value?.chapters || [];
	return chapters.flatMap(ch => (ch.nodes || []).map(n => enrichNode(n, ch.title)));
});

const totalNodes = computed(() => allFlatNodes.value.length);
const weakNodesCount = computed(() => allFlatNodes.value.filter(n => WEAK_LEVELS.has(n.mastery)).length);

function matchesNode(node) {
	if (onlyWeak.value && !WEAK_LEVELS.has(node.mastery)) return false;
	const q = keyword.value.trim().toLowerCase();
	if (!q) return true;
	return String(node.title || '').toLowerCase().includes(q)
		|| String(node.sourceRef || '').toLowerCase().includes(q);
}

const filteredChapters = computed(() => {
	return (knowledge.value?.chapters || [])
		.map((ch) => {
			const nodes = (ch.nodes || []).filter(matchesNode).map(n => enrichNode(n, ch.title));
			const reviewItems = nodes.filter(n => n.needsReview);
			const normalItems = nodes.filter(n => !n.needsReview);
			const stableCount = nodes.filter(n => n.displayLevel === 'STABLE').length;
			return { ...ch, nodes, reviewItems, normalItems, stableCount };
		})
		.filter(ch => ch.nodes.length > 0);
});

const filteredFlatNodes = computed(() => allFlatNodes.value.filter(matchesNode));

function masteryLabel(level) {
	return MASTERY_LABELS[level] || '入门';
}

function masteryDotClass(level, index) {
	const cfg = MASTERY_STEPS[level] || MASTERY_STEPS.UNSEEN;
	return index <= cfg.count ? `is-${cfg.tone}` : 'is-empty';
}

async function loadKnowledge() {
	const opts = routeOpts.value || {};
	const pid = opts.projectId || (isDevMockMode(opts) ? 'metrics' : '');
	const token = guard.begin({ userId: uni.getStorageSync('userId') || '', projectId: pid });
	loading.value = true;
	errorMsg.value = '';
	try {
		const data = await getKnowledge(pid, opts);
		if (!token.isValid()) return;
		knowledge.value = data;
	} catch (e) {
		if (!token.isValid()) return;
		knowledge.value = null;
		errorMsg.value = e?.message || '读取知识目录失败，请重试。';
	} finally {
		if (token.isValid()) loading.value = false;
	}
}

onLoad((opts = {}) => {
	routeOpts.value = opts;
	if (opts.filter === 'weak') onlyWeak.value = true;
	loadKnowledge();
});

function toggleChapter(id) {
	collapsedChapters[id] = !collapsedChapters[id];
}

function toggleNode(id) {
	expandedNodeId.value = expandedNodeId.value === id ? '' : id;
}

function resetFilters() {
	keyword.value = '';
	onlyWeak.value = false;
}

function goUnit(node) {
	if (!knowledge.value?.projectId || !node?.unitId) {
		uni.showToast({ title: '该知识点暂无关联学习单元', icon: 'none' });
		return;
	}
	openUnit({
		projectId: knowledge.value.projectId,
		dayId: node.dayId || '',
		unitId: node.unitId
	});
}

function askAboutNode(node) {
	openChat({
		intent: 'ask_node',
		projectId: knowledge.value?.projectId || '',
		projectTitle: knowledge.value?.projectTitle || '',
		unitId: node.unitId || '',
		quote: `${node.title}${node.sourceRef ? `（${node.sourceRef}）` : ''}`
	});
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
	overflow: hidden;
	text-overflow: ellipsis;
	white-space: nowrap;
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

.filter-card {
	padding: 12px 14px;
}

.search-box {
	height: 38px;
	padding: 0 12px;
	border-radius: 11px;
	background: rgba(244, 247, 252, 0.92);
	border: 1px solid rgba(15, 23, 42, 0.08);
	display: flex;
	align-items: center;
	gap: 8px;
}

.search-input {
	flex: 1;
	font-size: 14px;
	color: var(--a3-ink-primary);
}

.clear-btn {
	font-size: 12px;
	color: var(--a3-accent);
}

.pill-bar {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 8px;
	flex-wrap: wrap;
}

.pill-group {
	display: flex;
	align-items: center;
	gap: 6px;
	flex-wrap: wrap;
}

.pill {
	font-size: 12px;
	padding: 5px 10px;
	border-radius: 999px;
	background: rgba(15, 23, 42, 0.05);
	color: var(--a3-ink-secondary);
}

.pill.active {
	background: var(--a3-accent);
	color: #ffffff;
	font-weight: 600;
}

.mode-switch {
	display: flex;
	padding: 2px;
	border-radius: 10px;
	background: rgba(15, 23, 42, 0.06);
}

.mode-tab {
	font-size: 12px;
	padding: 4px 10px;
	border-radius: 8px;
	color: var(--a3-ink-secondary);
}

.mode-tab.active {
	background: #ffffff;
	color: var(--a3-ink-primary);
	font-weight: 600;
}

.chapter-head {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 10px;
}

.chapter-copy {
	display: flex;
	flex-direction: column;
	gap: 2px;
}

.chapter-title,
.card-title {
	font-size: 15px;
	font-weight: 600;
	color: var(--a3-ink-primary);
}

.meta {
	font-size: 12px;
	line-height: 18px;
	color: var(--a3-ink-secondary);
}

.num {
	font-variant-numeric: tabular-nums;
}

.legend-footer-card {
	padding: 14px 16px;
	gap: 8px;
	background: rgba(255, 255, 255, 0.78);
}

.legend-footer-title {
	font-size: 13px;
	font-weight: 600;
	color: var(--a3-ink-secondary, #667085);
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

.chapter-meta-row {
	display: flex;
	align-items: center;
	gap: 6px;
	flex-wrap: wrap;
}

.chapter-stat {
	font-size: 12px;
	line-height: 18px;
	font-weight: 500;
}

.chapter-stat.is-danger {
	color: #b5473d;
}

.chapter-stat.is-ok {
	color: #1f6b4e;
}

.node-list {
	display: flex;
	flex-direction: column;
	border-top: 1px solid rgba(15, 23, 42, 0.06);
	padding-top: 4px;
}

.mastery-review-zone {
	margin: 4px -10px 4px;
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

.node-row,
.dep-item {
	padding: 11px 0;
	border-bottom: 1px solid rgba(15, 23, 42, 0.06);
	display: flex;
	flex-direction: column;
	gap: 4px;
}

.node-row--review-box {
	margin: 4px -10px;
	padding: 9px 10px;
	border-radius: 12px;
	background: #fff7f6;
	border: 1px solid #fde4e1;
}

.node-row--last,
.dep-item--last {
	border-bottom: none;
	padding-bottom: 2px;
}

.node-row--review-box.node-row--last {
	border-bottom: 1px solid #fde4e1;
	padding-bottom: 9px;
	margin-bottom: 0;
}

.node-top {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 10px;
}

.node-name {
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

.source-line {
	font-size: 12px;
	line-height: 17px;
	color: var(--a3-ink-secondary, #667085);
}

.dep-line {
	font-size: 12px;
	line-height: 17px;
	color: #9aa3af;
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

.mastery-pill--on-tint.lvl-exposed,
.mastery-pill--on-tint.lvl-unseen {
	background: rgba(255, 255, 255, 0.9);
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

.node-detail {
	margin-top: 4px;
	padding: 10px 12px;
	border-radius: 12px;
	background: rgba(244, 247, 252, 0.86);
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.node-detail--on-tint {
	background: rgba(255, 255, 255, 0.88);
}

.ev-row {
	display: flex;
	flex-direction: column;
	gap: 2px;
}

.ev-detail {
	font-size: 13px;
	line-height: 20px;
	color: var(--a3-ink-primary);
}

.node-actions {
	display: flex;
	align-items: center;
	gap: 18px;
	margin-top: 2px;
}

.link-text {
	font-size: 13px;
	font-weight: 500;
	color: var(--a3-accent);
}

.empty-box {
	align-items: center;
	text-align: center;
	padding: 28px 16px;
}

.primary-btn {
	height: 42px;
	padding: 0 18px;
	border-radius: 12px;
	background: var(--a3-accent);
	color: #ffffff;
	font-size: 14px;
	font-weight: 600;
	display: flex;
	align-items: center;
	justify-content: center;
}

.ghost-btn {
	height: 36px;
	padding: 0 16px;
	border-radius: 10px;
	background: #ffffff;
	border: 1px solid rgba(15, 23, 42, 0.12);
	color: var(--a3-ink-primary);
	font-size: 13px;
	display: flex;
	align-items: center;
	justify-content: center;
}

.sample-note {
	text-align: center;
	font-size: 12px;
	color: var(--a3-ink-tertiary);
	padding: 4px 0;
}
</style>
