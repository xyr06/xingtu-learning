<template>
	<view :id="`blk-${block.id}`" class="ub-wrap" @longpress="onLongPress">
		<!-- 章节小标题 -->
		<template v-if="block.type === 'heading'">
			<text class="t-section ub-heading">{{ block.body?.text }}</text>
		</template>

		<!-- 正文段落（支持自测核对块默认折叠） -->
		<template v-else-if="block.type === 'paragraph'">
			<view v-if="isBrokenCitation && block.sourceUnavailable" class="ub-broken-source">
				<text class="t-meta">{{ block.body?.text || '该资料已失效，原引用暂不可用' }}</text>
			</view>
			<view v-else-if="isFoldedCheck" class="ub-check-box">
				<view
					class="ub-check-head"
					role="button"
					:aria-label="`${checkLabel}，${checkExpanded ? '已展开，点击收起' : '已折叠，建议先独立作答再展开核对'}`"
					:aria-expanded="String(checkExpanded)"
					@click="checkExpanded = !checkExpanded"
				>
					<view class="ub-check-title-wrap">
						<text class="t-action">{{ checkLabel }}</text>
						<text class="t-caption">{{ checkExpanded ? '已展开参考核对' : (practiceSubmitted ? '已完成作答，可展开核对' : '建议先独立作答再展开核对') }}</text>
					</view>
					<text class="t-caption ub-tool-link">{{ checkExpanded ? '收起' : '展开核对 ›' }}</text>
				</view>
				<view v-if="checkExpanded" class="ub-check-body">
					<MathText :text="block.body?.text || ''" />
				</view>
			</view>
			<MathText v-else :text="block.body?.text || ''" />
		</template>

		<!-- 独立公式块：可横滑、点击放大、展开符号说明与推导、复制 LaTeX -->
		<template v-else-if="block.type === 'formula'">
			<view class="ub-formula-box" role="button" @click="zoomOpen = true">
				<scroll-view scroll-x class="ub-formula-scroll">
					<view class="ub-formula-inner">
						<MathText :latex="block.body?.latex || ''" block />
					</view>
				</scroll-view>
				<text v-if="block.body?.explain" class="t-meta ub-formula-explain">{{ block.body.explain }}</text>
				<view class="ub-formula-tools" @click.stop>
					<text class="t-caption ub-tool-link" @click="zoomOpen = true">放大查看</text>
					<text class="t-caption ub-tool-link" @click="copyTex(block.body?.latex)">复制 LaTeX</text>
					<text v-if="block.body?.symbols?.length" class="t-caption ub-tool-link" @click="showSymbols = !showSymbols">
						{{ showSymbols ? '收起符号' : '符号解释' }}
					</text>
					<text v-if="block.body?.derivation" class="t-caption ub-tool-link" @click="showDerivation = !showDerivation">
						{{ showDerivation ? '收起推导' : '查看推导' }}
					</text>
				</view>

				<view v-if="showSymbols && block.body?.symbols?.length" class="ub-expand-panel" @click.stop>
					<view v-for="(s, si) in block.body.symbols" :key="si" class="ub-sym-row">
						<MathText :latex="s.sym" />
						<text class="t-caption">{{ s.desc }}</text>
					</view>
				</view>

				<view v-if="showDerivation && block.body?.derivation" class="ub-expand-panel" @click.stop>
					<text class="t-meta ub-deriv-text">{{ block.body.derivation }}</text>
				</view>
			</view>

			<!-- 公式全屏放大灯箱（支持真实缩放 100%–240%、一键横屏看全式、按需展开 LaTeX 源码） -->
			<view v-if="zoomOpen" class="ub-zoom-mask" @click="closeZoom">
				<view class="ub-zoom-modal" :class="{ 'is-landscape': zoomLandscape }" @click.stop>
					<view class="ub-zoom-top">
						<text class="ub-zoom-title">公式放大查看</text>
						<view class="ub-zoom-controls">
							<view class="ub-zoom-chip" role="button" @click="stepZoom(-25)">−</view>
							<text class="ub-zoom-pct t-num" role="button" @click="resetZoom">{{ zoomScale }}%</text>
							<view class="ub-zoom-chip" role="button" @click="stepZoom(25)">+</view>
							<view
								class="ub-zoom-chip ub-zoom-chip--wide"
								:class="{ 'is-active': zoomLandscape }"
								role="button"
								@click="zoomLandscape = !zoomLandscape"
							>
								{{ zoomLandscape ? '竖屏' : '横屏看全式' }}
							</view>
						</view>
					</view>

					<scroll-view scroll-x scroll-y class="ub-zoom-stage">
						<view class="ub-zoom-stage-inner" :style="zoomStageStyle">
							<MathText :latex="block.body?.latex || ''" block />
						</view>
					</scroll-view>

					<text v-if="block.body?.explain && !zoomLandscape" class="ub-zoom-explain">{{ block.body.explain }}</text>

					<view v-if="showZoomTex" class="ub-zoom-tex-box">
						<text class="t-mono ub-tex-raw">{{ block.body?.latex }}</text>
					</view>

					<view class="ub-zoom-foot">
						<view class="ub-zoom-foot-left">
							<view class="ub-tool-link" role="button" @click="showZoomTex = !showZoomTex">
								{{ showZoomTex ? '收起源码' : 'LaTeX 源码' }}
							</view>
							<view class="ub-tool-link" role="button" @click="copyTex(block.body?.latex)">复制源码</view>
						</view>
						<view class="ub-zoom-done" role="button" @click="closeZoom">关闭</view>
					</view>
				</view>
			</view>
		</template>

		<!-- 表格：宽表独立横滑、等宽数字、负号 U+2212、点击单元格高亮并可问星图 -->
		<template v-else-if="block.type === 'table'">
			<view class="ub-table-block">
				<text v-if="block.body?.caption" class="t-caption ub-table-cap">{{ block.body.caption }}</text>
				<scroll-view scroll-x class="ub-table-scroll">
					<view class="ub-table">
						<view class="ub-tr ub-tr--head">
							<text
								v-for="(col, ci) in (block.body?.columns || [])"
								:key="ci"
								class="ub-th"
								:class="{ 'ub-th--num': isNumericCol(ci) }"
							>{{ col }}</text>
						</view>
						<view
							v-for="(row, ri) in (block.body?.rows || [])"
							:key="ri"
							class="ub-tr"
							:class="{ 'ub-tr--selected': selectedRowKey === String(row[0]) }"
							role="button"
							@click="onSelectTableRow(row)"
						>
							<text
								v-for="(cell, ci) in row"
								:key="ci"
								class="ub-td"
								:class="{ 't-num ub-td--num': typeof cell === 'number' || /^[-−+]?\d/.test(String(cell)) }"
							>{{ formatCell(cell) }}</text>
						</view>
					</view>
				</scroll-view>
				<view v-if="selectedRowKey" class="ub-cell-ask">
					<text class="t-caption">已选中变量「{{ selectedRowKey }}」</text>
					<text class="t-caption ub-tool-link" @click="askSelectedCell">向星图追问这一项 ›</text>
				</view>
			</view>
		</template>

		<!-- 案例 / 例题：兼容结构化字段与 body.text，按 origin 与可核验证据标注来源 -->
		<template v-else-if="block.type === 'case'">
			<view class="ub-case-box">
				<view class="ub-case-head">
					<text class="t-action">{{ caseTitle }}</text>
					<text class="t-caption ub-case-kind" :class="{ 'ub-case-kind--warn': isBrokenCitation }">{{ caseKindLabel }}</text>
				</view>
				<MathText v-if="block.body?.text" :text="block.body.text" />
				<text v-if="block.body?.condition" class="t-body">{{ block.body.condition }}</text>
				<text v-if="block.body?.question" class="t-body ub-case-q">问题：{{ block.body.question }}</text>
				<template v-if="block.body?.steps && block.body.steps.length">
					<view class="ub-case-toggle" role="button" @click="showSteps = !showSteps">
						<text class="ub-case-toggle-btn">{{ showSteps ? '收起解答步骤' : '查看解答步骤与结论' }}</text>
					</view>
					<view v-if="showSteps" class="ub-steps">
						<view
							v-for="(st, si) in block.body.steps"
							:key="si"
							class="ub-step-row"
							:class="{ 'ub-step-row--last': si === block.body.steps.length - 1 }"
						>
							<view class="ub-step-rail">
								<view class="ub-step-badge t-num">{{ si + 1 }}</view>
								<view v-if="si < block.body.steps.length - 1" class="ub-step-line"></view>
							</view>
							<view class="ub-step-content">
								<text v-if="parseStepParts(st).lead" class="ub-step-lead">{{ parseStepParts(st).lead }}</text>
								<text class="ub-step-text">{{ parseStepParts(st).body }}</text>
							</view>
						</view>
					</view>
				</template>
				<text v-if="!hasCaseContent" class="t-meta">本示例暂无可展示内容。</text>
			</view>
		</template>

		<!-- 引导思考 / 星图补充（补充可折叠，或作为折叠核对块零泄题保护） -->
		<template v-else-if="block.type === 'callout'">
			<view v-if="isFoldedCheck" class="ub-check-box">
				<view
					class="ub-check-head"
					role="button"
					:aria-label="`${checkLabel}，${checkExpanded ? '已展开，点击收起' : '已折叠，建议先独立作答再展开核对'}`"
					:aria-expanded="String(checkExpanded)"
					@click="checkExpanded = !checkExpanded"
				>
					<view class="ub-check-title-wrap">
						<text class="t-action">{{ checkLabel }}</text>
						<text class="t-caption">{{ checkExpanded ? '已展开参考核对' : (practiceSubmitted ? '已完成作答，可展开核对' : '建议先独立作答再展开核对') }}</text>
					</view>
					<text class="t-caption ub-tool-link">{{ checkExpanded ? '收起' : '展开核对 ›' }}</text>
				</view>
				<view v-if="checkExpanded" class="ub-check-body">
					<MathText :text="block.body?.text || ''" />
				</view>
			</view>
			<view v-else class="ub-callout">
				<view class="ub-callout-head" @click="block.body?.collapsible && (calloutOpen = !calloutOpen)">
					<text class="t-action">{{ block.body?.title || '要点提示' }}</text>
					<text v-if="block.body?.collapsible" class="t-caption ub-tool-link">
						{{ calloutOpen ? '收起' : '展开补充' }}
					</text>
				</view>
				<MathText v-if="!block.body?.collapsible || calloutOpen" :text="block.body?.text || ''" />
			</view>
		</template>

		<!-- 交互演示（散点回归） -->
		<template v-else-if="block.type === 'demo'">
			<ScatterRegression
				v-if="block.body?.component === 'scatterRegression'"
				:title="block.body.title"
				:caption="block.body.caption"
				:x="block.body.x"
				:y="block.body.y"
				:initial-a="block.body.initialA"
				:initial-b="block.body.initialB"
			/>
			<view v-else class="ub-fallback">
				<text class="t-meta">当前交互组件已降级为静态说明，不影响后续学习。</text>
			</view>
		</template>

		<!-- 随堂练习 -->
		<template v-else-if="block.type === 'practice'">
			<template v-if="!block.body?.practiceId">
                <MathText v-if="block.body?.text" :text="block.body.text" />
                <ProjectPractice
					:project-id="projectId"
					:day-id="dayId"
					:unit-id="unitId"
					@submitted="$emit('practice-submitted')"
				/>
            </template>
            <UnitPracticeBlock v-else
				:question="block.body"
				:project-id="projectId"
				:day-id="dayId"
				:unit-id="unitId"
				@ask="p => $emit('ask', { blockId: block.id, ...p })"
			/>
		</template>

		<!-- 本单元掌握标准（兼容 items 与 body.text） -->
		<template v-else-if="block.type === 'mastery'">
			<view class="ub-mastery">
				<text class="t-section ub-mastery__title">本单元掌握标准</text>
				<template v-if="block.body?.items && block.body.items.length">
					<view v-for="(item, mi) in block.body.items" :key="mi" class="ub-mastery-row">
						<text class="t-meta ub-mastery-dot">·</text>
						<text class="t-body ub-mastery-text">{{ item }}</text>
					</view>
				</template>
				<MathText v-else-if="block.body?.text" :text="block.body.text" />
			</view>
		</template>

		<!-- 未知组件安全降级 -->
		<template v-else>
			<view class="ub-fallback">
				<text class="t-meta">暂不支持此学习块类型（{{ block.type }}），请更新版本或重试。</text>
			</view>
		</template>

		<!-- 来源行与“引用此段”操作（无来源时不刷屏显示“未标注来源”） -->
		<view v-if="showFooterBar" class="ub-foot">
			<text
				v-if="sourceDisplayText"
				class="t-caption ub-source-link"
				:class="{ 'ub-source-link--clickable': canJumpSource, 'ub-source-link--warn': isBrokenCitation }"
				@click="canJumpSource && emitSource()"
			>{{ sourceDisplayText }}{{ canJumpSource ? ' ›' : '' }}</text>

			<text class="t-caption ub-cite-btn" role="button" @click="citeThisBlock">引用此段</text>
		</view>
	</view>
</template>

<script setup>
import {saveExcerpt} from '@/api/v2/index.js';
import ProjectPractice from './ProjectPractice.vue';
import { computed, ref } from 'vue';
import MathText from './MathText.vue';
import ScatterRegression from './ScatterRegression.vue';
import UnitPracticeBlock from './UnitPracticeBlock.vue';
import XtSheet from '@/components/xt/XtSheet.vue';
import XtButton from '@/components/xt/XtButton.vue';
import { formatSignedNumber } from '@/utils/format.js';

const props = defineProps({
	block: { type: Object, required: true },
	projectId: { type: String, default: '' },
	dayId: { type: String, default: '' },
	unitId: { type: String, default: '' },
	materialMap: { type: Object, default: () => ({}) },
	duplicateFileNames: { type: Array, default: () => [] },
	foldedCheck: { type: Boolean, default: false },
	checkOrdinal: { type: Number, default: 0 },
	practiceSubmitted: { type: Boolean, default: false }
});

const emit = defineEmits(['ask', 'open-source', 'practice-submitted']);

const zoomOpen = ref(false);
const zoomScale = ref(150);
const zoomLandscape = ref(false);
const showZoomTex = ref(false);
const showSymbols = ref(false);

const zoomStageStyle = computed(() => {
	const px = Math.round((17 * zoomScale.value) / 100);
	return {
		'--reader-size': `${px}px`,
		fontSize: `${px}px`
	};
});

function stepZoom(delta) {
	zoomScale.value = Math.max(100, Math.min(240, zoomScale.value + delta));
}

function resetZoom() {
	zoomScale.value = 150;
}

function closeZoom() {
	zoomOpen.value = false;
	zoomLandscape.value = false;
	showZoomTex.value = false;
}
const showDerivation = ref(false);
const showSteps = ref(false);
const calloutOpen = ref(false);
const checkExpanded = ref(false);
const selectedRowKey = ref('');
const selectedRowSummary = ref('');

const showFooterBar = computed(() => !['heading', 'mastery', 'practice'].includes(props.block.type));
const normalizedOrigin = computed(() => String(props.block.origin || '').toLowerCase());
const isSourceUnavailable = computed(() => Boolean(props.block.sourceUnavailable || props.block.body?.sourceUnavailable));
const hasEvidenceIds = computed(() => Array.isArray(props.block.evidenceIds) && props.block.evidenceIds.length > 0);
const hasSourceLocation = computed(() => Boolean(props.block.body?.materialId && props.block.body?.sourcePage));
const hasVerifiedEvidence = computed(() => !isSourceUnavailable.value && (hasEvidenceIds.value || hasSourceLocation.value));
const isBrokenCitation = computed(() => (
	isSourceUnavailable.value
	|| ((normalizedOrigin.value === 'original' || normalizedOrigin.value === 'explained') && !hasVerifiedEvidence.value)
));
const canJumpSource = computed(() => !isBrokenCitation.value && hasSourceLocation.value);

const resolvedMaterialMeta = computed(() => {
	const mid = String(props.block.body?.materialId || '').trim();
	const meta = mid && props.materialMap ? props.materialMap[mid] : null;
	const rawName = String(
		props.block.body?.fileName
		|| props.block.body?.sourceFile
		|| props.block.body?.materialTitle
		|| meta?.title
		|| ''
	).trim();
	const rawMaterialVersion = String(
		props.block.body?.materialVersion
		|| props.block.body?.version
		|| meta?.materialVersion
		|| ''
	).trim();
	const versionTag = rawMaterialVersion
		? (/^v/i.test(rawMaterialVersion)
			? rawMaterialVersion
			: (/^\d+(\.\d+)*$/.test(rawMaterialVersion) ? `v${rawMaterialVersion}` : rawMaterialVersion))
		: '';
	const rawFileRev = String(props.block.body?.fileRev || meta?.fileRev || '').trim();
	const shortRev = rawFileRev.length > 8 ? rawFileRev.slice(0, 8) : rawFileRev;
	const rawSourceLabel = String(props.block.body?.sourceLabel || '').trim();
	const idTail = mid.slice(-8);
	const isDefaultBackendIdLabel = Boolean(
		rawName
		&& idTail
		&& rawSourceLabel
		&& rawSourceLabel.toLowerCase() === `${rawName} · ${idTail}`.toLowerCase()
	);
	let sameNameCount = 0;
	if (rawName && mid && props.materialMap) {
		sameNameCount = Object.entries(props.materialMap).filter(([, v]) => String(v?.title || '').trim() === rawName).length;
	}
	const isDuplicateName = sameNameCount > 1 || (rawName && Array.isArray(props.duplicateFileNames) && props.duplicateFileNames.includes(rawName));
	let displayFileName = rawName;
	if (rawSourceLabel && !(isDefaultBackendIdLabel && !isDuplicateName)) {
		displayFileName = (rawName && !rawSourceLabel.includes(rawName))
			? `${rawName} · ${rawSourceLabel}`
			: rawSourceLabel;
	} else if (rawName && isDuplicateName) {
		const suffix = versionTag || shortRev || mid.slice(-4);
		displayFileName = `${rawName} (${suffix})`;
	} else if (!displayFileName && mid) {
		displayFileName = `资料#${mid.slice(-4)}`;
	}
	const rawRegion = props.block.body?.region ?? props.block.body?.section ?? '';
	const regionText = String(rawRegion).trim();
	const displayRegion = /^\d+$/.test(regionText) ? `第${regionText}段` : regionText;
	return { mid, fileName: displayFileName, rawName, rawSourceLabel, versionTag, rawFileRev, shortRev, displayRegion };
});

const sourceDisplayText = computed(() => {
	const { fileName, rawSourceLabel, versionTag, displayRegion } = resolvedMaterialMeta.value;
	const pageTag = hasSourceLocation.value ? `P${props.block.body.sourcePage}` : '';
	const extraParts = [];
	if (fileName) extraParts.push(fileName);
	if (versionTag && !fileName.includes(versionTag)) extraParts.push(versionTag);
	if (pageTag && !fileName.includes(pageTag)) extraParts.push(pageTag);
	if (displayRegion && !fileName.includes(displayRegion)) extraParts.push(displayRegion);
	const detailTag = extraParts.join(' · ');
	if (isBrokenCitation.value) return '来源不可查（原引用已失效）';
	if (normalizedOrigin.value === 'supplement') {
		return rawSourceLabel && !/课件|原例|原文/.test(rawSourceLabel) ? rawSourceLabel : '星图补充';
	}
	if (normalizedOrigin.value === 'external') {
		return rawSourceLabel ? `外部参考 · ${rawSourceLabel}` : '外部参考';
	}
	if (normalizedOrigin.value === 'original') {
		return detailTag || '课件原文';
	}
	if (normalizedOrigin.value === 'explained') {
		return detailTag || '基于资料讲解';
	}
	if (hasVerifiedEvidence.value) {
		return detailTag || '来源已核验';
	}
	return '';
});

const caseTitle = computed(() => {
	const t = String(props.block.body?.title || '').trim();
	if (t) return t;
	if (normalizedOrigin.value === 'supplement') return '示范示例';
	if (normalizedOrigin.value === 'original' && hasVerifiedEvidence.value) return '课件原例';
	if (normalizedOrigin.value === 'explained' && hasVerifiedEvidence.value) return '资料例题讲解';
	if (normalizedOrigin.value === 'external') return '外部示例';
	return '例题示范';
});

const caseKindLabel = computed(() => {
	const rawKind = String(props.block.body?.kind || '').trim();
	if (isBrokenCitation.value) return '出处不可查';
	if (normalizedOrigin.value === 'supplement') {
		return rawKind && !/课件|原例|原文/.test(rawKind) ? rawKind : '星图补充 · 自拟示例';
	}
	if (normalizedOrigin.value === 'original') {
		return rawKind || '课件原例';
	}
	if (normalizedOrigin.value === 'explained') {
		return rawKind || '基于资料讲解';
	}
	if (normalizedOrigin.value === 'external') {
		return rawKind || '外部参考';
	}
	return rawKind && !/课件|原例|原文/.test(rawKind) ? rawKind : '学习示例';
});

const hasCaseContent = computed(() => {
	const b = props.block.body || {};
	return Boolean(
		String(b.text || '').trim()
		|| String(b.condition || '').trim()
		|| String(b.question || '').trim()
		|| (Array.isArray(b.steps) && b.steps.length)
	);
});

const isFoldedCheck = computed(() => {
	if (props.block.body?.collapsed === true || Boolean(props.block.body?.checkFor)) return true;
	if (props.block.type !== 'paragraph') return false;
	if (props.foldedCheck) return true;
	const txt = String(props.block.body?.text || '').trim();
	return /^(?:【?核对】?|参考核对|核对参考|参考答案|做完再核对)\s*[：: ]?/.test(txt);
});

const checkLabel = computed(() => (props.checkOrdinal > 0 ? `第 ${props.checkOrdinal} 题核对与错因` : '自测核对与错因'));

function formatCell(cell) {
	if (typeof cell === 'number') return formatSignedNumber(cell);
	return formatSignedNumber(String(cell ?? ''));
}

function parseStepParts(stepText) {
	const raw = String(stepText || '').trim();
	const m = raw.match(/^([^：:]{2,20})[：:]\s*(.+)$/);
	if (m) {
		return { lead: m[1].trim(), body: m[2].trim() };
	}
	return { lead: '', body: raw };
}

function isNumericCol(colIdx) {
	const rows = props.block.body?.rows || [];
	if (!rows.length) return false;
	return rows.every((r) => {
		const cell = r?.[colIdx];
		return typeof cell === 'number' || /^[-−+]?\d/.test(String(cell ?? '').trim());
	});
}

function blockPlainSummary() {
	if (isFoldedCheck.value && !checkExpanded.value) {
		return `${checkLabel.value}（请先独立作答并展开核对）`;
	}
	const b = props.block.body || {};
	if (b.text) return String(b.text).replace(/\*\*/g, '').slice(0, 72);
	if (b.latex) return `公式：${b.latex}`;
	if (b.caption) return b.caption;
	if (b.title) return b.title;
	return '当前学习段落';
}

function onSelectTableRow(row) {
	if (!Array.isArray(row) || !row.length) return;
	selectedRowKey.value = String(row[0]);
	selectedRowSummary.value = row.map(formatCell).join(' = ');
}

function askSelectedCell() {
	const key = selectedRowKey.value;
	const isNeg = selectedRowSummary.value.includes('−') || selectedRowSummary.value.includes('-');
	emit('ask', {
		blockId: props.block.id,
		selectedCell: key,
		quote: `${props.block.body?.caption || '回归系数表'}：${selectedRowSummary.value}`,
		defaultQuestion: isNeg ? `这里 ${key} 的系数为什么是负的？该怎么解释？` : `表格中 ${key} 这一项系数应该如何解读？`
	});
}

function citeThisBlock() {
	const hidden = isFoldedCheck.value && !checkExpanded.value;
	emit('ask', {
		blockId: props.block.id,
		selectedCell: selectedRowKey.value,
		quote: hidden ? '' : blockPlainSummary(),
		checkExpanded: checkExpanded.value,
		defaultQuestion: ''
	});
}

function onLongPress() {
	uni.showActionSheet({
		itemList: ['问星图', '复制本段内容', '加入学习笔记'],
		success: async (res) => {
			if (res.tapIndex === 0) citeThisBlock();
			else if (res.tapIndex === 1) {
				if (isFoldedCheck.value && !checkExpanded.value) {
					uni.showToast({ title: '请先展开核对后再复制内容', icon: 'none' });
					return;
				}
				uni.setClipboardData({ data: blockPlainSummary() });
			} else if (res.tapIndex === 2) {
				if (isFoldedCheck.value && !checkExpanded.value) {
					uni.showToast({ title: '请先展开核对后再加入笔记', icon: 'none' });
					return;
				}
				try{
                    await saveExcerpt({projectId:props.projectId,unitId:props.unitId,title:'学习摘录',content:props.block.body?.text||blockPlainSummary()});
                    uni.showToast({title:'已保存到项目笔记',icon:'none'});
                }catch(e){uni.showToast({title:e.message||'保存笔记失败',icon:'none'})}
			}
		}
	});
}

function copyTex(tex) {
	if (!tex) return;
	uni.setClipboardData({ data: String(tex) });
}

function emitSource() {
	const { fileName, rawName, versionTag, rawFileRev, displayRegion } = resolvedMaterialMeta.value;
	emit('open-source', {
		materialId: props.block.body.materialId,
		fileRev: rawFileRev || '',
		page: props.block.body.sourcePage,
		blockId: props.block.id,
		label: fileName || rawName || sourceDisplayText.value || props.block.body.sourceLabel,
		region: displayRegion || '',
		quote: props.block.body.quote || '',
		version: versionTag || ''
	});
}
</script>

<style lang="scss" scoped>
.ub-wrap {
	display: flex;
	flex-direction: column;
	gap: 8px;
}

.ub-heading {
	margin-top: 8px;
}

.ub-formula-box {
	padding: 14px 14px 12px;
	border-radius: 14px;
	background-color: #f7f3ea;
	border: 1px solid #e6decb;
	display: flex;
	flex-direction: column;
	gap: 10px;
}

.ub-formula-scroll {
	width: 100%;
	overflow-x: auto;
	white-space: nowrap;
}

.ub-formula-inner {
	display: inline-block;
	min-width: 100%;
	text-align: center;
	font-size: 14.5px;
	padding: 2px 4px;
	box-sizing: border-box;
}

.ub-formula-tools {
	display: flex;
	align-items: center;
	gap: 8px;
	flex-wrap: wrap;
	margin-top: 2px;
}

.ub-tool-link {
	color: #5c564b;
	background-color: #fffdf9;
	border: 1px solid #e3dac7;
	border-radius: 8px;
	padding: 4px 10px;
	font-size: 11.5px;
	font-weight: 500;
	line-height: 1.3;
	cursor: pointer;
}

.ub-tool-link:active {
	background-color: #efe9dc;
}

.ub-expand-panel {
	margin-top: 6px;
	padding-top: 8px;
	border-top: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.ub-sym-row {
	display: flex;
	align-items: baseline;
	gap: 10px;
}

.ub-deriv-text {
	white-space: pre-wrap;
	line-height: 24px;
}

/* 公式全屏放大灯箱 */
.ub-zoom-mask {
	position: fixed;
	inset: 0;
	z-index: 160;
	background-color: rgba(20, 26, 23, 0.56);
	backdrop-filter: blur(4px);
	-webkit-backdrop-filter: blur(4px);
	display: flex;
	align-items: center;
	justify-content: center;
	padding: 16px;
	box-sizing: border-box;
}

.ub-zoom-modal {
	width: 100%;
	max-width: 460px;
	background-color: #fffdf9;
	border: 1px solid #e5decb;
	border-radius: 20px;
	box-shadow: 0 18px 48px rgba(15, 23, 42, 0.24);
	padding: 16px;
	box-sizing: border-box;
	display: flex;
	flex-direction: column;
	gap: 12px;
	transition: transform 220ms ease;
}

.ub-zoom-modal.is-landscape {
	width: 82vh;
	max-width: 680px;
	transform: rotate(90deg);
}

.ub-zoom-top {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 8px;
	flex-wrap: wrap;
}

.ub-zoom-title {
	font-size: 15px;
	font-weight: 700;
	color: #1f2421;
}

.ub-zoom-controls {
	display: flex;
	align-items: center;
	gap: 6px;
}

.ub-zoom-chip {
	min-width: 28px;
	height: 28px;
	padding: 0 8px;
	border-radius: 8px;
	background-color: #f5f0e5;
	border: 1px solid #e3dac7;
	color: #3f4440;
	font-size: 13px;
	font-weight: 600;
	display: inline-flex;
	align-items: center;
	justify-content: center;
	cursor: pointer;
	box-sizing: border-box;
}

.ub-zoom-chip--wide {
	font-size: 11.5px;
	padding: 0 10px;
}

.ub-zoom-chip.is-active {
	background-color: #2f4f44;
	border-color: #2f4f44;
	color: #ffffff;
}

.ub-zoom-pct {
	min-width: 42px;
	text-align: center;
	font-size: 12px;
	font-weight: 700;
	color: #2f4f44;
	cursor: pointer;
}

.ub-zoom-stage {
	width: 100%;
	min-height: 140px;
	max-height: 44vh;
	border-radius: 14px;
	background-color: #f7f3ea;
	border: 1px solid #e6decb;
	box-sizing: border-box;
}

.ub-zoom-stage-inner {
	min-width: 100%;
	min-height: 140px;
	padding: 24px 20px;
	display: inline-flex;
	align-items: center;
	justify-content: center;
	white-space: nowrap;
	box-sizing: border-box;
	color: #1f2421;
}

.ub-zoom-explain {
	font-size: 12.5px;
	line-height: 1.55;
	color: #5c574d;
}

.ub-zoom-tex-box {
	max-height: 92px;
	overflow-y: auto;
}

.ub-tex-raw {
	display: block;
	padding: 10px 12px;
	background-color: #f5f0e5;
	border-radius: 10px;
	font-size: 12px;
	color: #4a453c;
	overflow-wrap: anywhere;
}

.ub-zoom-foot {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 10px;
	padding-top: 4px;
	border-top: 1px solid #efe9dc;
}

.ub-zoom-foot-left {
	display: flex;
	align-items: center;
	gap: 8px;
}

.ub-zoom-done {
	padding: 6px 16px;
	border-radius: 10px;
	background-color: #2f4f44;
	color: #ffffff;
	font-size: 12.5px;
	font-weight: 600;
	cursor: pointer;
}

.ub-table-block {
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.ub-table-scroll {
	width: 100%;
}

.ub-table {
	min-width: 100%;
	border: 1px solid var(--line);
	border-radius: 8px;
	overflow: hidden;
	display: table;
	border-collapse: collapse;
}

.ub-tr {
	display: table-row;
	border-bottom: 1px solid var(--line-soft);
}

.ub-tr:last-child {
	border-bottom: none;
}

.ub-tr--head {
	background-color: var(--paper-sunk);
}

.ub-tr--selected {
	background-color: var(--brand-soft);
}

.ub-th,
.ub-td {
	display: table-cell;
	padding: 10px 12px;
	font-size: 14px;
	line-height: 21px;
	color: var(--ink);
	vertical-align: top;
}

.ub-th {
	font-weight: 600;
	color: var(--muted);
}

.ub-th--num,
.ub-td--num {
	text-align: right;
}

.ub-td--num {
	font-weight: 500;
}

.ub-cell-ask {
	display: flex;
	align-items: center;
	justify-content: space-between;
	padding: 8px 10px;
	border-radius: 6px;
	background-color: var(--brand-soft);
}

.ub-case-box {
	padding: 14px 16px;
	border-radius: 8px;
	background-color: var(--paper-raised);
	border: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 8px;
}

.ub-case-head {
	display: flex;
	align-items: baseline;
	justify-content: space-between;
	gap: 8px;
}

.ub-case-kind {
	color: var(--brand);
	flex-shrink: 0;
}

.ub-case-kind--warn,
.ub-source-link--warn {
	color: #b45309;
}

.ub-broken-source {
	padding: 10px 12px;
	border-radius: 8px;
	background-color: rgba(180, 83, 9, 0.06);
	border: 1px dashed rgba(180, 83, 9, 0.25);
}

.ub-check-box {
	padding: 12px 14px;
	border-radius: 10px;
	background-color: var(--paper-sunk);
	border: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 10px;
}

.ub-check-head {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 10px;
	cursor: pointer;
}

.ub-check-title-wrap {
	display: flex;
	flex-direction: column;
	gap: 2px;
	flex: 1;
	min-width: 0;
}

.ub-check-body {
	padding-top: 10px;
	border-top: 1px solid var(--line-soft);
}

.ub-case-q {
	color: var(--ink);
	font-weight: 500;
}

.ub-case-toggle {
	margin-top: 2px;
	display: flex;
	align-items: center;
}

.ub-case-toggle-btn {
	font-size: 12px;
	font-weight: 600;
	color: #2f4f44;
	background-color: #eef4f1;
	border: 1px solid #d5e5dd;
	padding: 5px 12px;
	border-radius: 999px;
	line-height: 1.3;
	cursor: pointer;
}

.ub-steps {
	margin-top: 4px;
	padding: 14px 14px 12px;
	border-radius: 12px;
	background-color: #faf7f0;
	border: 1px solid #ece5d5;
	display: flex;
	flex-direction: column;
}

.ub-step-row {
	display: flex;
	align-items: stretch;
	gap: 12px;
}

.ub-step-rail {
	width: 22px;
	display: flex;
	flex-direction: column;
	align-items: center;
	flex-shrink: 0;
}

.ub-step-badge {
	width: 22px;
	height: 22px;
	border-radius: 50%;
	background-color: #eef4f1;
	border: 1px solid #cfe2d8;
	color: #2f4f44;
	font-size: 11.5px;
	font-weight: 700;
	display: flex;
	align-items: center;
	justify-content: center;
	flex-shrink: 0;
}

.ub-step-line {
	width: 1.5px;
	flex: 1;
	background-color: #e2dac8;
	margin: 4px 0;
	border-radius: 999px;
}

.ub-step-content {
	flex: 1;
	min-width: 0;
	display: flex;
	flex-direction: column;
	gap: 4px;
	padding-bottom: 14px;
}

.ub-step-row--last .ub-step-content {
	padding-bottom: 2px;
}

.ub-step-lead {
	font-size: 13.5px;
	font-weight: 700;
	color: #1f2421;
	line-height: 1.45;
}

.ub-step-text {
	font-size: 14px;
	line-height: 1.65;
	color: #3f4440;
}

.ub-callout {
	padding: 12px 14px;
	border-left: 3px solid var(--line);
	background-color: var(--paper-sunk);
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.ub-callout-head {
	display: flex;
	align-items: baseline;
	justify-content: space-between;
	gap: 10px;
	cursor: pointer;
}

.ub-mastery {
	padding-top: 14px;
	border-top: 1px solid var(--line);
	display: flex;
	flex-direction: column;
	gap: 6px;
}

.ub-mastery-row {
	display: flex;
	align-items: flex-start;
	gap: 6px;
}

.ub-mastery-dot {
	color: var(--brand);
	font-weight: 700;
}

.ub-mastery-text {
	flex: 1;
}

.ub-fallback {
	padding: 12px 14px;
	border-radius: 8px;
	background-color: var(--paper-sunk);
}

.ub-foot {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 10px;
	margin-top: 4px;
}

.ub-source-link--clickable {
	color: var(--brand);
	cursor: pointer;
}

.ub-cite-btn {
	margin-left: auto;
	color: #9b9282;
	font-size: 11.5px;
	cursor: pointer;
	flex-shrink: 0;
}
</style>
