<template>
	<view class="page-container a3-state-page" :class="{ 'sheet-open': activeSheet }">
		<AppDialogHost />
		<TimeBackground />

		<view class="page-header">
			<view class="headline-row">
				<text class="page-title">资源</text>
			</view>

			<view class="mode-tabs">
				<view
					v-for="item in modeTabs"
					:key="item.value"
					class="mode-tab"
					:class="{ active: currentScope === item.value }"
					hover-class="mode-tab-pressed"
					:hover-stay-time="80"
					@click="switchMode(item.value)"
				>
					<text>{{ item.name }}</text>
					<view v-if="item.value === 'mine' && draftStats.generating" class="tab-dot"></view>
				</view>
			</view>
		</view>

		<view v-if="!signedIn" class="state-panel a3-full-page-state">
            <text class="state-title">登录后查看题库和学习资源</text>
            <view class="state-button" @click="goPage('/pages/login/login')">去登录</view>
        </view>
        <view v-else class="content a3-state-content">
			<view class="generation-card manual-card" hover-class="card-pressed" @click="goPage('/pages/library/import-set')">
				<view class="generation-copy">
					<text class="generation-title">导入个人题集 / 体验示例</text>
					<text class="generation-desc">仅自己可见，确认后即可练习，无需审核。</text>
				</view>
				<up-icon name="arrow-right" size="18" color="#354f7e" />
			</view>
			<template v-if="currentScope === 'public'">
				<view class="search-shell">
					<input
						v-model="keyword"
						class="search-input"
						placeholder="搜索题集、章节或知识点"
						placeholder-class="input-placeholder"
						confirm-type="search"
						@confirm="loadPublicSets(true)"
					/>
					<view v-if="keyword" class="clear-search" @click="clearSearch">
						<up-icon name="close-circle-fill" size="17" color="#a4abb5"></up-icon>
					</view>
					<view class="search-action" :class="{ disabled: loading }" aria-label="搜索"
						hover-class="button-pressed" @click="loadPublicSets(true)">
						<up-icon name="search" size="21" color="#ffffff"></up-icon>
					</view>
				</view>

				<scroll-view class="category-scroll" scroll-x :show-scrollbar="false">
					<view class="category-list">
						<view
							v-for="(item, index) in tabList"
							:key="item.value"
							class="category-chip"
							:class="{ active: currentTab === index }"
							hover-class="chip-pressed"
							@click="handleTabChange({ index })"
						>
							{{ item.name }}
						</view>
					</view>
				</scroll-view>

				<view v-if="loading && publicSets.length === 0" class="state-panel a3-full-page-state">
					<AppLoadingState title="正在整理题库" description="为你同步最新的题集与知识点" />
				</view>
				<view v-else-if="publicLoadFailed && publicSets.length === 0" class="state-panel a3-full-page-state">
					<view class="state-icon error">
						<up-icon name="warning" size="29" color="#b5473c"></up-icon>
					</view>
					<text class="state-title">题库暂时没有响应</text>
					<text class="state-desc">可能是网络波动，稍后重试即可。</text>
					<view class="state-button" hover-class="button-pressed" @click="loadPublicSets(true)">重新加载</view>
				</view>
				<view v-else-if="publicSets.length === 0" class="state-panel a3-full-page-state">
					<view class="state-icon">
						<up-icon name="search" size="29" color="#667085"></up-icon>
					</view>
					<text class="state-title">没有找到匹配题集</text>
					<text class="state-desc">换个关键词，或切换上方分类试试。</text>
					<view v-if="keyword" class="state-button light" hover-class="button-pressed" @click="clearSearch">清除搜索</view>
				</view>
				<view v-else class="set-list">
					<view
						v-for="item in publicSets"
						:key="item.setId"
						class="set-card"
						hover-class="card-pressed"
						:hover-stay-time="80"
						@click="goDetail(item)"
					>
						<view class="set-card-top">
							<view class="set-icon" :class="'type-' + normalizeSetType(item.setType)">
								<image class="set-icon-image" :src="setTypeImage(item.setType)" mode="aspectFit"></image>
							</view>
							<view class="set-info">
								<view class="set-title-row">
									<text class="set-name">{{ item.title || '未命名题集' }}</text>
									<text class="format-pill" :class="formatPillClass(item)">{{ fileTypeLabel(item) }}</text>
								</view>
								<text v-if="item.summary" class="set-summary">{{ item.summary }}</text>
							</view>
						</view>

						<view class="set-meta-row">
							<view class="meta-item">
								<up-icon name="bookmark" size="13" color="#667085"></up-icon>
								<text>{{ item.courseName || currentCourse }}</text>
							</view>
							<view class="meta-divider"></view>
							<view class="meta-item">
								<up-icon :name="isVideoResource(item) ? 'play-right' : 'list'" size="13" color="#667085"></up-icon>
								<text>{{ isVideoResource(item) ? '学习视频' : `${item.questionCount || 0} 题` }}</text>
							</view>
							<view class="meta-divider"></view>
							<view class="meta-item"><text>{{ isVideoResource(item) ? formatFileSize(item.fileSize) : (item.difficulty || '综合') }}</text></view>
						</view>

						<view v-if="!isVideoResource(item) && visiblePoints(item, 3).length" class="knowledge-row">
							<text v-for="point in visiblePoints(item, 3)" :key="point" class="knowledge-tag">{{ point }}</text>
							<text v-if="hiddenPointCount(item, 3)" class="knowledge-tag more">+{{ hiddenPointCount(item, 3) }}</text>
						</view>

						<view class="card-footer" @click.stop>
							<view
								class="icon-button"
								:class="{ collected: item.collected, disabled: item.collecting }"
								hover-class="button-pressed"
								@click="collectSet(item)"
							>
								<up-icon :name="item.collected ? 'star-fill' : 'star'" size="17"
									:color="item.collected ? '#9a6500' : '#4f5968'"></up-icon>
							</view>
							<view class="detail-arrow" hover-class="button-pressed" @click="goDetail(item)">
								<up-icon name="arrow-right" size="17" color="#8a93a3"></up-icon>
							</view>
						</view>
					</view>
				</view>
			</template>

			<template v-else>
				<view class="section-heading mine-first-heading">
					<view>
						<text class="section-title">智能生成</text>
						<text class="section-desc">选择一种更适合你的组卷方式</text>
					</view>
					<view v-if="draftStats.generating" class="running-pill">
						<view class="running-dot"></view>
						<text>{{ draftStats.generating }} 份生成中</text>
					</view>
				</view>

				<view
					class="generation-card manual-card"
					hover-class="card-pressed"
					:hover-stay-time="80"
					@click="openPersonalDialog"
				>
					<view class="generation-icon manual-icon">
						<up-icon name="edit-pen" size="25" color="#354f7e"></up-icon>
					</view>
					<view class="generation-copy">
						<view class="generation-title-row">
							<text class="generation-title">按要求生成</text>
						</view>
						<text class="generation-desc">指定知识点、题型和题量，适合针对性巩固。</text>
					</view>
					<view class="round-arrow light-arrow">
						<up-icon name="arrow-right" size="16" color="#354f7e"></up-icon>
					</view>
				</view>

				<view
					class="generation-card auto-card"
					hover-class="card-pressed"
					:hover-stay-time="80"
					@click="openAutoDialog"
				>
					<view class="auto-grid" aria-hidden="true"></view>
					<view class="generation-icon auto-icon">
						<up-icon name="reload" size="25" color="#ffffff"></up-icon>
					</view>
					<view class="generation-copy">
						<view class="generation-title-row">
							<text class="generation-title auto-title">智能组卷</text>
						</view>
						<text class="generation-desc auto-desc">AI 读取近 5 天笔记与错题，按知识覆盖自主决定题量和题型结构。</text>
					</view>
					<view class="round-arrow dark-arrow">
						<up-icon name="arrow-right" size="16" color="#52778a"></up-icon>
					</view>
				</view>

				<view class="section-heading resources-heading">
					<view>
						<text class="section-title">我的资源</text>
						<text class="section-desc">管理生成内容与练习记录</text>
					</view>
				</view>

				<view class="entry-grid">
					<view class="entry-card" hover-class="card-pressed" @click="goPage('/pages/library/favorites')">
						<view class="entry-icon favorite">
							<up-icon name="star" size="22" color="#9a6500"></up-icon>
						</view>
						<text class="entry-title">我的收藏</text>
						<text class="entry-desc">公共题集</text>
						<view class="entry-link">
							<text>查看</text><up-icon name="arrow-right" size="13" color="#667085"></up-icon>
						</view>
					</view>
					<view class="entry-card" hover-class="card-pressed" @click="goPage('/pages/library/drafts')">
						<view class="entry-card-badge" v-if="draftStats.ready">{{ draftStats.ready }}</view>
						<view class="entry-icon draft">
							<up-icon name="edit-pen" size="22" color="#49653e"></up-icon>
						</view>
						<text class="entry-title">草稿箱</text>
						<text class="entry-desc">{{ draftEntryText }}</text>
						<view class="entry-link">
							<text>处理</text><up-icon name="arrow-right" size="13" color="#667085"></up-icon>
						</view>
					</view>
					<view class="entry-card" hover-class="card-pressed" @click="goPage('/pages/library/personal-resources')">
						<view class="entry-icon resource">
							<up-icon name="file-text" size="22" color="#3d5f92"></up-icon>
						</view>
						<text class="entry-title">专属资源</text>
						<text class="entry-desc">已导入题集</text>
						<view class="entry-link">
							<text>管理</text><up-icon name="arrow-right" size="13" color="#667085"></up-icon>
						</view>
					</view>
					<view class="entry-card" hover-class="card-pressed" @click="goPage('/pages/library/practice-list')">
						<view class="entry-icon practice">
							<up-icon name="checkmark-circle" size="22" color="#8a5532"></up-icon>
						</view>
						<text class="entry-title">检测练习</text>
						<text class="entry-desc">测验与结果</text>
						<view class="entry-link">
							<text>开始</text><up-icon name="arrow-right" size="13" color="#667085"></up-icon>
						</view>
					</view>
				</view>
			</template>
			<AppCopyright />
		</view>

		<view v-if="activeSheet" class="sheet-mask" @click="closeSheet" @touchmove.stop.prevent>
			<view class="bottom-sheet" @click.stop @touchmove.stop>
				<view class="sheet-handle"></view>

				<template v-if="activeSheet === 'manual'">
					<view class="sheet-header">
						<view class="sheet-heading-copy">
							<view class="sheet-icon manual-icon">
								<up-icon name="edit-pen" size="22" color="#354f7e"></up-icon>
							</view>
							<view>
								<text class="sheet-title">生成个性化资源</text>
								<text class="sheet-subtitle">按你的要求创建一份可修改的草稿</text>
							</view>
						</view>
						<view class="sheet-close" hover-class="button-pressed" @click="closeSheet">
							<up-icon name="close" size="18" color="#667085"></up-icon>
						</view>
					</view>

					<scroll-view class="sheet-body" scroll-y>
						<view class="read-only-course">
							<text class="field-label">当前科目</text>
							<text class="course-value">{{ personalForm.courseName }}</text>
						</view>

						<view class="form-field" :class="{ invalid: personalErrors.knowledgePoint }">
							<view class="field-head">
								<text class="field-label">知识点 <text class="required">*</text></text>
								<text class="field-count">{{ personalForm.knowledgePoint.length }}/40</text>
							</view>
							<view class="field-control">
								<input
									v-model="personalForm.knowledgePoint"
									maxlength="40"
									placeholder="例如：TCP 拥塞控制"
									placeholder-class="input-placeholder"
									@input="personalErrors.knowledgePoint = ''"
								/>
								<view v-if="personalForm.knowledgePoint" class="field-clear" @click="personalForm.knowledgePoint = ''">
									<up-icon name="close-circle-fill" size="16" color="#a4abb5"></up-icon>
								</view>
							</view>
							<text v-if="personalErrors.knowledgePoint" class="field-error">{{ personalErrors.knowledgePoint }}</text>
							<text v-else class="field-help">可填写一个具体知识点，生成结果会先进入草稿箱。</text>
						</view>

						<view class="form-field">
							<view class="field-head">
								<text class="field-label">题集名称</text>
								<text class="field-optional">选填</text>
							</view>
							<view class="field-control">
								<input v-model="personalForm.title" maxlength="30" placeholder="不填则自动命名"
									placeholder-class="input-placeholder" />
							</view>
						</view>

						<view class="form-field">
							<text class="field-label block-label">主要题型</text>
							<view class="choice-grid">
								<view
									v-for="type in questionTypeOptions"
									:key="type.value"
									class="choice-chip"
									:class="{ selected: personalForm.questionType === type.value }"
									hover-class="chip-pressed"
									@click="personalForm.questionType = type.value"
								>
									<view class="choice-check">
										<up-icon v-if="personalForm.questionType === type.value" name="checkmark" size="12" color="#fff"></up-icon>
									</view>
									<text>{{ type.label }}</text>
								</view>
							</view>
						</view>

						<view class="form-field">
							<view class="field-head">
								<text class="field-label">题目数量</text>
							</view>
							<view class="count-control">
								<view class="count-step" :class="{ disabled: personalForm.count <= 1 }" @click="changeCount(-1)">
									<up-icon name="minus" size="16" color="#303642"></up-icon>
								</view>
								<view class="count-value">
									<text>{{ personalForm.count }}</text><text class="count-unit">题</text>
								</view>
								<view class="count-step dark" @click="changeCount(1)">
									<up-icon name="plus" size="16" color="#fff"></up-icon>
								</view>
							</view>
						</view>

						<view class="form-field last-field">
							<view class="field-head">
								<text class="field-label">补充要求</text>
								<text class="field-count">{{ personalForm.need.length }}/120</text>
							</view>
							<textarea v-model="personalForm.need" class="field-textarea" maxlength="120"
								placeholder="例如：难度由浅入深，并给出详细解析" placeholder-class="input-placeholder" />
						</view>
					</scroll-view>

					<view class="sheet-footer">
						<view class="sheet-secondary" hover-class="button-pressed" @click="closeSheet">取消</view>
						<view class="sheet-primary" :class="{ disabled: submittingPersonal }"
							hover-class="dark-card-pressed" @click="submitPersonalDraft">
							<up-icon v-if="!submittingPersonal" name="plus" size="16" color="#fff"></up-icon>
							<text>{{ submittingPersonal ? '正在提交...' : '生成并进入草稿' }}</text>
						</view>
					</view>
				</template>

				<template v-else>
					<view class="sheet-header">
						<view class="sheet-heading-copy">
							<view class="sheet-icon auto-sheet-icon">
								<up-icon name="reload" size="22" color="#fff"></up-icon>
							</view>
							<view>
								<text class="sheet-title">智能组卷</text>
								<text class="sheet-subtitle">AI 将根据知识覆盖自主安排题量与题型</text>
							</view>
						</view>
						<view class="sheet-close" hover-class="button-pressed" @click="closeSheet">
							<up-icon name="close" size="18" color="#667085"></up-icon>
						</view>
					</view>

					<scroll-view class="sheet-body auto-sheet-body" scroll-y>
						<view v-if="autoContextLoading" class="context-state">
							<AppLoadingState title="正在分析近期学习记录" description="汇总近 5 天笔记与错题" />
						</view>
						<view v-else-if="autoContextFailed" class="context-state">
							<view class="state-icon error"><up-icon name="warning" size="28" color="#b5473c"></up-icon></view>
							<text class="context-state-title">学习记录读取失败</text>
							<text class="context-state-desc">请检查网络后重试。</text>
							<view class="small-retry" @click="loadAutoContext(true)">重新读取</view>
						</view>
						<template v-else>
							<view class="context-card" :class="{ empty: !canAutoGenerate }">
								<view class="context-card-head">
									<view>
										<text class="context-eyebrow">学习素材概览</text>
										<text class="context-range">{{ autoRangeText }}</text>
									</view>
									<view class="context-status" :class="{ ready: canAutoGenerate }">
										<view class="context-status-dot"></view>
										<text>{{ canAutoGenerate ? '可生成' : '素材不足' }}</text>
									</view>
								</view>
								<view class="context-metrics">
									<view class="context-metric">
										<view class="metric-icon notes"><up-icon name="file-text" size="18" color="#415f91"></up-icon></view>
										<view><text class="metric-number">{{ autoCounts.notes }}</text><text class="metric-label">篇笔记</text></view>
									</view>
									<view class="context-metric">
										<view class="metric-icon mistakes"><up-icon name="edit-pen" size="18" color="#a35d38"></up-icon></view>
										<view><text class="metric-number">{{ autoCounts.mistakes }}</text><text class="metric-label">道错题</text></view>
									</view>
									<view class="context-metric">
										<view class="metric-icon points"><up-icon name="bookmark" size="18" color="#4f7749"></up-icon></view>
										<view><text class="metric-number">{{ autoKnowledgeHints.length }}</text><text class="metric-label">条线索</text></view>
									</view>
								</view>
							</view>

							<view v-if="canAutoGenerate" class="auto-section">
								<view class="auto-section-head">
									<text class="field-label">识别到的知识线索</text>
									<text class="field-help-inline">生成时会再次归纳</text>
								</view>
								<view class="hint-tags">
									<text v-for="hint in autoKnowledgeHints.slice(0, 8)" :key="hint" class="hint-tag">{{ hint }}</text>
									<text v-if="autoKnowledgeHints.length > 8" class="hint-tag more">+{{ autoKnowledgeHints.length - 8 }}</text>
									<text v-if="autoKnowledgeHints.length === 0" class="hint-tag pending">等待模型提取</text>
								</view>
							</view>

							<view v-if="canAutoGenerate" class="auto-section">
								<text class="field-label block-label">智能题型结构</text>
								<view class="type-mix">
									<view class="mix-column objective">
										<view class="mix-head"><text>客观题</text><text>主要</text></view>
										<text class="mix-types">单选 · 多选 · 判断</text>
									</view>
									<view class="mix-column subjective">
										<view class="mix-head"><text>主观题</text><text>辅助</text></view>
										<text class="mix-types">填空 · 解答</text>
									</view>
								</view>
								<view class="ai-rule">
									<up-icon name="info-circle" size="15" color="#536a94"></up-icon>
									<text>题量不预设，由模型依据知识点数量与薄弱程度决定。</text>
								</view>
							</view>

							<template v-if="canAutoGenerate">
								<view class="form-field">
									<view class="field-head">
										<text class="field-label">题集名称</text><text class="field-optional">选填</text>
									</view>
									<view class="field-control">
										<input v-model="autoForm.title" maxlength="30" placeholder="默认：近 5 天学习智能组卷"
											placeholder-class="input-placeholder" />
									</view>
								</view>
								<view class="form-field last-field">
									<view class="field-head">
										<text class="field-label">本次侧重</text><text class="field-count">{{ autoForm.need.length }}/120</text>
									</view>
									<textarea v-model="autoForm.need" class="field-textarea" maxlength="120"
										placeholder="可补充要求，例如：重点考查反复出错的知识点" placeholder-class="input-placeholder" />
								</view>
							</template>

							<view v-else class="empty-context">
								<view class="empty-context-visual">
									<view class="empty-line line-one"></view>
									<view class="empty-line line-two"></view>
									<up-icon name="file-text" size="32" color="#6e7888"></up-icon>
								</view>
								<text class="empty-context-title">近 5 天还没有可用素材</text>
								<text class="empty-context-desc">先记录学习笔记或错题，系统才能分析知识覆盖并生成有针对性的试题。</text>
								<view class="record-actions">
									<view class="record-button light" @click="goLearningRecord('/pages/home/study-notes')">去记笔记</view>
									<view class="record-button" @click="goLearningRecord('/pages/home/mistake-book')">去录错题</view>
								</view>
							</view>
						</template>
					</scroll-view>

					<view v-if="!autoContextLoading && !autoContextFailed && canAutoGenerate" class="sheet-footer single-footer">
						<view class="sheet-primary auto-primary" :class="{ disabled: autoSubmitting }"
							hover-class="dark-card-pressed" @click="submitAutoDraft">
							<up-icon v-if="!autoSubmitting" name="reload" size="17" color="#fff"></up-icon>
							<text>{{ autoSubmitting ? '正在提交...' : '开始智能组卷' }}</text>
						</view>
					</view>
				</template>
			</view>
		</view>
	</view>
</template>

<script setup>
import { showAppModal } from '@/utils/appModal.js';
import { computed, ref } from 'vue';
import { onHide, onLoad, onShow } from '@dcloudio/uni-app';
import {
	collectQuestionSetApi,
	getAutoGenerationContextApi,
	getLearningResourcesApi,
	getQuestionSetsApi,
	previewAutoPersonalSetApi,
	previewPersonalSetApi
} from '@/api/library.js';
import {
	completeQuestionDraft,
	createQuestionDraft,
	listQuestionDrafts,
	updateQuestionDraft
} from '@/utils/questionDrafts.js';
import { favoriteSetsCacheKey, getCachedData, removeCachedData, setCachedData, userScopedCacheKey } from '@/utils/requestCache.js';
import AppCopyright from '@/components/AppCopyright.vue';
import AppLoadingState from '@/components/AppLoadingState.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const currentCourse = '计算机网络';
const modeTabs = [
	{ name: '公共题库', value: 'public' },
	{ name: '我的题库', value: 'mine' }
];
const tabList = [
	{ name: '全部', value: 'all' },
	{ name: '考研真题', value: 'postgraduate' },
	{ name: '名校期末', value: 'final' },
	{ name: '专项练习', value: 'special' },
	{ name: '综合练习', value: 'comprehensive' },
	{ name: '学习视频', value: 'video' }
];
const questionTypeOptions = [
	{ label: '单选题', value: 'single' },
	{ label: '多选题', value: 'multiple' },
	{ label: '判断题', value: 'judge' },
	{ label: '填空题', value: 'fill' },
	{ label: '解答题', value: 'subjective' }
];

const currentScope = ref('public');
const currentTab = ref(0);
const keyword = ref('');
const publicSets = ref([]);
const loading = ref(false);
const publicLoadFailed = ref(false);
const signedIn = ref(false);
const initialLoaded = ref(false);
const activeSheet = ref('');
const submittingPersonal = ref(false);
const autoSubmitting = ref(false);
const autoContextLoading = ref(false);
const autoContextFailed = ref(false);
const autoContextLoaded = ref(false);
const autoContext = ref({});
const drafts = ref([]);
const personalErrors = ref({ knowledgePoint: '' });
const personalForm = ref({
	courseName: currentCourse,
	knowledgePoint: '',
	count: 5,
	title: '',
	questionType: 'single',
	need: ''
});
const autoForm = ref({
	title: '',
	need: ''
});

const currentSetType = computed(() => tabList[currentTab.value]?.value || 'all');
const draftStats = computed(() => ({
	total: drafts.value.length,
	generating: drafts.value.filter(item => item.status === 'generating').length,
	ready: drafts.value.filter(item => item.status === 'ready' && item.viewed === false).length,
	failed: drafts.value.filter(item => item.status === 'failed').length
}));
const draftEntryText = computed(() => {
	if (draftStats.value.generating) return draftStats.value.generating + ' 份生成中';
	if (draftStats.value.ready) return draftStats.value.ready + ' 份待确认';
	if (draftStats.value.failed) return draftStats.value.failed + ' 份需处理';
	return '生成与修改';
});
const autoCounts = computed(() => {
	const sourceSummary = autoContext.value?.sourceSummary;
	const source = sourceSummary && typeof sourceSummary === 'object'
		? sourceSummary
		: (autoContext.value || {});
	return {
		notes: Number(source.noteCount ?? source.notesCount ?? 0) || 0,
		mistakes: Number(source.mistakeCount ?? source.mistakesCount ?? 0) || 0
	};
});
const autoKnowledgeHints = computed(() => {
	const value = autoContext.value?.knowledgeHints
		|| autoContext.value?.knowledgeClues
		|| autoContext.value?.knowledgePoints
		|| autoContext.value?.sourceSummary?.knowledgeHints
		|| [];
	return [...new Set((Array.isArray(value) ? value : []).map(item => String(item || '').trim()).filter(Boolean))];
});
const canAutoGenerate = computed(() => {
	if (typeof autoContext.value?.canGenerate === 'boolean') return autoContext.value.canGenerate;
	return autoCounts.value.notes + autoCounts.value.mistakes > 0;
});
const autoRangeText = computed(() => {
	const start = autoContext.value?.startDate || autoContext.value?.sourceSummary?.startDate;
	const end = autoContext.value?.endDate || autoContext.value?.sourceSummary?.endDate;
	if (!start || !end) return '最近 5 个自然日';
	return formatShortDate(start) + ' — ' + formatShortDate(end);
});

const onlyParsedSets = (sets) => (Array.isArray(sets) ? sets : [])
	.filter(item => item?.parseStatus === 'parsed');
const mapLearningResources = (resources) => (Array.isArray(resources) ? resources : []).map(item => {
	const fileName = String(item.fileName || '学习视频');
	return {
		...item,
		setId: item.resourceId,
		setType: 'video',
		resourceKind: 'video',
		fileType: 'mp4',
		summary: `学习视频 · ${fileName}`,
		knowledgePoints: []
	};
});

const loadPublicSets = async (force = false) => {
	if (!signedIn.value || loading.value) return;
	const cacheKey = userScopedCacheKey('publicSets:v5') + ':' + currentSetType.value + ':' + keyword.value.trim();
	const cached = !force ? getCachedData(cacheKey) : null;
	if (cached) {
		publicSets.value = currentSetType.value === 'video'
			? mapLearningResources(cached)
			: currentSetType.value === 'all'
				? (Array.isArray(cached) ? cached : []).filter(item => isVideoResource(item) || item?.parseStatus === 'parsed')
				: onlyParsedSets(cached);
		initialLoaded.value = true;
		return;
	}
	loading.value = true;
	publicLoadFailed.value = false;
	try {
		const isVideo = currentSetType.value === 'video';
		const isAll = currentSetType.value === 'all';
		const query = { courseName: currentCourse, keyword: keyword.value.trim() };
		let nextItems;
		if (isAll) {
			const [setResult, videoResult] = await Promise.all([
				getQuestionSetsApi({ ...query, scope: 'public', setType: 'all' }, { cache: !force }),
				getLearningResourcesApi(query, { cache: !force })
			]);
			nextItems = [...onlyParsedSets(setResult.data), ...mapLearningResources(videoResult.data)];
		} else if (isVideo) {
			const result = await getLearningResourcesApi(query, { cache: !force });
			nextItems = mapLearningResources(result.data);
		} else {
			const result = await getQuestionSetsApi({
				courseName: currentCourse,
				scope: 'public',
				setType: currentSetType.value,
				keyword: keyword.value.trim()
			}, { cache: !force });
			nextItems = onlyParsedSets(result.data);
		}
		publicSets.value = setCachedData(cacheKey, nextItems);
		initialLoaded.value = true;
	} catch (error) {
		publicLoadFailed.value = true;
		if (!initialLoaded.value) publicSets.value = [];
	} finally {
		loading.value = false;
	}
};

const loadAutoContext = async (force = false) => {
    if (!signedIn.value) return;
	if (autoContextLoading.value || (autoContextLoaded.value && !force)) return;
	autoContextLoading.value = true;
	autoContextFailed.value = false;
	try {
		const result = await getAutoGenerationContextApi(5);
		autoContext.value = result.data || {};
		autoContextLoaded.value = true;
	} catch (error) {
		autoContextFailed.value = true;
	} finally {
		autoContextLoading.value = false;
	}
};

const refreshDrafts = () => {
	drafts.value = listQuestionDrafts();
};

onLoad((options = {}) => {
	if (options.scope === 'mine') currentScope.value = 'mine';
});
onShow(() => {
    signedIn.value=Boolean(uni.getStorageSync('token'));
    if(!signedIn.value){
        publicSets.value=[];
        initialLoaded.value=false;
        return;
    }
    refreshDrafts();
	const preferredScope = uni.getStorageSync('libraryPreferredScope');
	if (preferredScope === 'mine' || preferredScope === 'public') {
		currentScope.value = preferredScope;
		uni.removeStorageSync('libraryPreferredScope');
	}
	const generationIntent = uni.getStorageSync('libraryOpenGeneration');
	if (generationIntent === 'manual' || generationIntent === 'auto') {
		currentScope.value = 'mine';
		uni.removeStorageSync('libraryOpenGeneration');
		setTimeout(() => {
			if (generationIntent === 'auto') openAutoDialog();
			else openPersonalDialog();
		}, 0);
	}
	if (currentScope.value === 'mine') loadAutoContext();
	else if (!initialLoaded.value) loadPublicSets();
});

onHide(() => {
	if (!activeSheet.value) return;
	activeSheet.value = '';
	uni.showTabBar({ animation: false, fail: () => {} });
});

const switchMode = (scope) => {
	if (currentScope.value === scope) return;
	currentScope.value = scope;
	if (scope === 'public') loadPublicSets();
	else {
		refreshDrafts();
		loadAutoContext();
	}
};

const handleTabChange = (item) => {
	const next = typeof item?.index === 'number' ? item.index : 0;
	if (currentTab.value === next) return;
	currentTab.value = next;
	loadPublicSets();
};

const clearSearch = () => {
	if (!keyword.value) return;
	keyword.value = '';
	loadPublicSets(true);
};

const visiblePoints = (item, count) => (Array.isArray(item?.knowledgePoints) ? item.knowledgePoints : []).slice(0, count);
const hiddenPointCount = (item, count) => Math.max(0, (Array.isArray(item?.knowledgePoints) ? item.knowledgePoints.length : 0) - count);
const isVideoResource = (item) => item?.resourceKind === 'video' || item?.setType === 'video';
const formatFileSize = (value) => {
	const bytes = Math.max(0, Number(value) || 0);
	if (!bytes) return '视频';
	if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))}KB`;
	return `${(bytes / 1024 / 1024).toFixed(bytes >= 100 * 1024 * 1024 ? 0 : 1)}MB`;
};

const normalizeFileType = (item = {}) => {
	const rawType = String(item.fileType || item.materialType || item.extension || item.format || 'pdf').toLowerCase().replace(/^\./, '');
	if (rawType.includes('pdf')) return 'pdf';
	if (rawType === 'doc') return 'doc';
	if (['docx', 'word'].some(type => rawType.includes(type))) return 'docx';
	if (['md', 'markdown'].some(type => rawType.includes(type))) return 'md';
	if (['ppt', 'pptx'].some(type => rawType.includes(type))) return 'ppt';
	if (['mp4', 'mov', 'm4v', 'webm'].includes(rawType)) return rawType;
	return 'file';
};

const fileTypeLabel = (item) => normalizeFileType(item).toUpperCase();
const formatPillClass = (item) => 'format-' + normalizeFileType(item);
const normalizeSetType = (type) => ({
	postgraduate: 'postgraduate',
	'考研真题': 'postgraduate',
	final: 'final',
	'名校期末': 'final',
	special: 'special',
	'专项练习': 'special',
	comprehensive: 'comprehensive',
	'综合练习': 'comprehensive',
	video: 'video',
	'学习视频': 'video'
}[type] || 'default');
const setTypeImage = (type) => ({
	postgraduate: '/static/set-types/postgraduate.svg',
	final: '/static/set-types/final.svg',
	special: '/static/set-types/special.svg',
	comprehensive: '/static/set-types/comprehensive.svg',
	video: '/static/set-types/video.svg'
}[normalizeSetType(type)] || '/static/set-types/comprehensive.svg');
const typeLabel = (type) => ({
	postgraduate: '考研真题',
	final: '名校期末',
	special: '专项练习',
	comprehensive: '综合练习',
	video: '学习视频',
	document: '学习资料',
	generated: '个性化'
}[type] || '题集');

const collectSet = async (item) => {
	if (item.collecting) return;
	item.collecting = true;
	try {
		const result = await collectQuestionSetApi(item.setId, 'favorite');
		item.collected = !!result.data?.collected;
		removeCachedData('publicSets');
		removeCachedData('favoriteSets');
		removeCachedData(favoriteSetsCacheKey());
		uni.showToast({ title: item.collected ? '已加入收藏' : '已取消收藏', icon: 'success' });
	} finally {
		item.collecting = false;
	}
};

const setActiveSheet = (value = '') => {
	activeSheet.value = value;
	if (value) {
		uni.hideTabBar({ animation: true, fail: () => {} });
	} else {
		uni.showTabBar({ animation: true, fail: () => {} });
	}
};

const openPersonalDialog = () => {
	personalErrors.value = { knowledgePoint: '' };
	setActiveSheet('manual');
};

const openAutoDialog = () => {
	setActiveSheet('auto');
	loadAutoContext(true);
};

const closeSheet = () => {
	if (submittingPersonal.value || autoSubmitting.value) return;
	setActiveSheet();
};

const changeCount = (delta) => {
	const current = Math.min(20, Math.max(1, Number(personalForm.value.count || 1)));
	if (delta > 0 && current >= 20) {
		showAppModal({
			title: '题目数量上限',
			content: '每次最多生成 20 题。',
			showCancel: false,
			confirmText: '知道了',
			confirmColor: '#40577e'
		});
		return;
	}
	personalForm.value.count = Math.min(20, Math.max(1, current + delta));
};

const startDraftRequest = (draft, requestPromise, failedSummary) => {
	requestPromise
		.then(result => {
			completeQuestionDraft(draft.draftId, result.data);
			refreshDrafts();
		})
		.catch(() => updateQuestionDraft(draft.draftId, {
			status: 'failed',
			summary: failedSummary
		}))
		.finally(refreshDrafts);
};

const submitPersonalDraft = () => {
	if (submittingPersonal.value) return;
	const knowledgePoint = personalForm.value.knowledgePoint.trim();
	if (!knowledgePoint) {
		personalErrors.value.knowledgePoint = '请填写要练习的知识点';
		return;
	}
	submittingPersonal.value = true;
	const payload = {
		...personalForm.value,
		mode: 'manual',
		knowledgePoint,
		title: personalForm.value.title.trim(),
		need: personalForm.value.need.trim(),
		count: Math.min(20, Math.max(1, Number(personalForm.value.count) || 5))
	};
	const draft = createQuestionDraft(payload);
	startDraftRequest(
		draft,
		previewPersonalSetApi(payload),
		'生成失败，请检查网络后在草稿箱重试。'
	);
	setActiveSheet();
	uni.showToast({ title: '已进入草稿箱', icon: 'success' });
	uni.navigateTo({ url: '/pages/library/drafts' });
	setTimeout(() => {
		submittingPersonal.value = false;
		personalForm.value = {
			courseName: currentCourse,
			knowledgePoint: '',
			count: 5,
			title: '',
			questionType: 'single',
			need: ''
		};
	}, 300);
};

const submitAutoDraft = () => {
	if (autoSubmitting.value || !canAutoGenerate.value) return;
	autoSubmitting.value = true;
	const sourceSummary = {
		days: 5,
		startDate: autoContext.value?.startDate || '',
		endDate: autoContext.value?.endDate || '',
		noteCount: autoCounts.value.notes,
		mistakeCount: autoCounts.value.mistakes,
		knowledgeHints: autoKnowledgeHints.value
	};
	const payload = {
		mode: 'auto',
		days: 5,
		courseName: currentCourse,
		title: autoForm.value.title.trim() || '近 5 天学习智能组卷',
		need: autoForm.value.need.trim(),
		knowledgePoint: autoKnowledgeHints.value.join('、'),
		questionType: 'mixed',
		count: 0,
		sourceSummary
	};
	const draft = createQuestionDraft(payload);
	startDraftRequest(
		draft,
		previewAutoPersonalSetApi({
			days: 5,
			courseName: currentCourse,
			title: payload.title,
			need: payload.need
		}),
		'智能组卷失败，请保留近期学习记录后在草稿箱重试。'
	);
	setActiveSheet();
	uni.showToast({ title: 'AI 已开始组卷', icon: 'success' });
	uni.navigateTo({ url: '/pages/library/drafts' });
	setTimeout(() => {
		autoSubmitting.value = false;
		autoForm.value = { title: '', need: '' };
	}, 300);
};

const goLearningRecord = (url) => {
	setActiveSheet();
	uni.navigateTo({ url });
};
const goDetail = (item) => uni.navigateTo({
	url: isVideoResource(item)
		? '/pages/library/video-detail?resourceId=' + item.resourceId
		: '/pages/library/question-set-detail?setId=' + item.setId
});
const goPage = (url) => uni.navigateTo({ url });
const formatShortDate = (value) => {
	const match = String(value || '').match(/^\d{4}-(\d{2})-(\d{2})/);
	return match ? Number(match[1]) + '月' + Number(match[2]) + '日' : String(value || '');
};
</script>

<style lang="scss" scoped>
.page-container {
	position: relative;
	isolation: isolate;
	display: flex;
	flex-direction: column;
	min-height: 100vh;
	overflow-x: hidden;
	background: transparent !important;
}

.page-container.sheet-open {
	height: 100vh;
	overflow: hidden;
}

.page-header {
	position: relative;
	z-index: 5;
	padding: calc(32rpx + var(--status-bar-height)) 32rpx 14rpx;
}

.headline-row {
	display: flex;
	align-items: center;
}

.page-title {
	font-size: 44rpx;
	line-height: 1.12;
	font-weight: 700;
	letter-spacing: -2rpx;
	color: #18202b;
}

.mode-tabs {
	position: relative;
	display: flex;
	padding: 8rpx;
	margin-top: 22rpx;
	border: 1rpx solid rgba(74, 88, 112, .08);
	border-radius: 20rpx;
	background: rgba(232, 235, 239, .72);
	box-shadow: inset 0 1rpx 3rpx rgba(44, 55, 74, .05);
	backdrop-filter: blur(18rpx);
}

.mode-tab {
	position: relative;
	flex: 1;
	height: 74rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	gap: 10rpx;
	border-radius: 16rpx;
	color: #727a86;
	font-size: 28rpx;
	font-weight: 700;
	transition: transform .18s ease, color .18s ease, background .18s ease, box-shadow .18s ease;
}

.mode-tab.active {
	color: #285f70;
	background: linear-gradient(135deg, #dff7f3 0%, #dfeaff 100%);
	box-shadow: 0 8rpx 22rpx rgba(55, 132, 151, .14), inset 0 0 0 1rpx rgba(68, 151, 166, .1);
}

.mode-tab-pressed { transform: scale(.985); opacity: .9; }
.tab-dot { width: 12rpx; height: 12rpx; border-radius: 50%; background: #e76e5b; }

.content {
	display: flex;
	flex: 1;
	flex-direction: column;
	padding: 16rpx 32rpx calc(140rpx + env(safe-area-inset-bottom));
	box-sizing: border-box;
}

.search-shell {
	height: 88rpx;
	display: flex;
	align-items: center;
	gap: 14rpx;
	padding-left: 24rpx;
	border: 1rpx solid rgba(68, 83, 108, .1);
	border-radius: 24rpx;
	background: rgba(255, 255, 255, .86);
	box-shadow: 0 14rpx 40rpx rgba(35, 48, 72, .055);
	backdrop-filter: blur(18rpx);
	overflow: hidden;
}

.search-input { flex: 1; height: 86rpx; color: #1a1a1a; font-size: 28rpx; }
.input-placeholder { color: #8a93a3; }
.clear-search { width: 48rpx; height: 70rpx; display: flex; align-items: center; justify-content: center; }
.search-action {
	align-self: stretch;
	width: 96rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	background: linear-gradient(135deg, #587fe0, #4ea9a5);
	box-shadow: -6rpx 0 20rpx rgba(69, 137, 168, .1);
}
.disabled { opacity: .5; pointer-events: none; }

.category-scroll { width: 100%; margin-top: 20rpx; white-space: nowrap; }
.category-list { display: inline-flex; gap: 12rpx; padding: 2rpx 2rpx 8rpx; }
.category-chip {
	height: 60rpx;
	padding: 0 24rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	border: 1rpx solid rgba(86, 101, 124, .1);
	border-radius: 999rpx;
	background: rgba(255, 255, 255, .68);
	color: #667085;
	font-size: 24rpx;
	font-weight: 700;
	transition: transform .2s cubic-bezier(.2,.8,.2,1), background .2s ease, color .2s ease, box-shadow .2s ease;
}
.category-chip.active {
	z-index: 2;
	border-color: rgba(67, 151, 166, .28);
	background: linear-gradient(135deg, #5c87e4 0%, #4fb5ad 100%);
	color: #fff;
	box-shadow: 0 10rpx 24rpx rgba(63, 137, 161, .24);
	transform: scale(1.05);
}
.chip-pressed { transform: scale(.97); opacity: .88; }
.category-chip.active.chip-pressed { transform: scale(1.015); }

.section-heading {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 20rpx;
	margin: 28rpx 2rpx 20rpx;
}
.section-title { display: block; color: #1d2530; font-size: 32rpx; font-weight: 700; line-height: 1.25; }
.section-desc, .result-count { display: block; margin-top: 7rpx; color: #8a93a3; font-size: 22rpx; }
.result-refresh {
	width: 64rpx;
	height: 64rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	border: 1rpx solid rgba(79, 94, 116, .1);
	border-radius: 20rpx;
	background: rgba(255, 255, 255, .72);
}
.result-refresh.rotating { animation: spin 1s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }

.state-panel {
	min-height: calc(100vh - 590rpx - var(--status-bar-height));
	gap: 16rpx;
	background: transparent !important;
}
.state-icon {
	width: 92rpx;
	height: 92rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	margin-bottom: 8rpx;
	border-radius: 28rpx;
	background: rgba(255,255,255,.85);
	box-shadow: 0 16rpx 40rpx rgba(42,54,75,.08);
}
.state-icon.error { background: #fff0ed; }
.state-title { color: #1a1a1a; font-size: 30rpx; font-weight: 700; }
.state-desc { max-width: 480rpx; color: #7d8693; font-size: 24rpx; line-height: 1.55; text-align: center; }
.state-button {
	height: 70rpx;
	padding: 0 30rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	margin-top: 12rpx;
	border-radius: 20rpx;
	background: #1a1a1a;
	color: #fff;
	font-size: 26rpx;
	font-weight: 700;
}
.state-button.light { background: #edf0f4; color: #303845; }

.set-list { display: flex; flex-direction: column; gap: 20rpx; margin-top: 16rpx; }
.set-card {
	padding: 27rpx;
	border: 1rpx solid rgba(68, 84, 108, .08);
	border-radius: 24rpx;
	background: rgba(255, 255, 255, .9);
	box-shadow: 0 16rpx 46rpx rgba(36, 49, 72, .06);
	backdrop-filter: blur(18rpx);
	transition: transform .18s ease, box-shadow .18s ease;
}
.card-pressed { transform: scale(.985); box-shadow: 0 7rpx 20rpx rgba(36,49,72,.05); }
.dark-card-pressed { transform: scale(.985); opacity: .93; }
.button-pressed { transform: scale(.96); opacity: .84; }
.set-card-top { display: flex; align-items: flex-start; gap: 21rpx; }
.set-icon {
	width: 82rpx;
	height: 82rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 20rpx;
	background: #eaf2ff;
}
.set-icon.type-postgraduate { background: #fff0ed; }
.set-icon.type-final { background: #fff5df; }
.set-icon.type-special { background: #e8f7f2; }
.set-icon.type-comprehensive { background: #eeeefe; }
.set-icon.type-video { background: #e8f7f2; }
.set-icon-image { width: 62rpx; height: 62rpx; }
.set-info { flex: 1; min-width: 0; }
.set-title-row { display: flex; align-items: flex-start; gap: 12rpx; }
.set-name {
	flex: 1;
	color: #1d2530;
	font-size: 30rpx;
	font-weight: 700;
	line-height: 1.38;
}
.format-pill {
	flex-shrink: 0;
	padding: 6rpx 11rpx;
	border-radius: 9rpx;
	background: #374151;
	color: #fff;
	font-size: 20rpx;
	font-weight: 700;
	line-height: 1;
	letter-spacing: .5rpx;
}
.format-pdf { background: #d34b40; }
.format-doc, .format-docx { background: #3971cf; }
.format-ppt { background: #e5783f; }
.format-md { background: #343a43; }
.format-mp4 { background: #2f9f75; color: #fff; }
.set-summary {
	display: -webkit-box;
	margin-top: 9rpx;
	overflow: hidden;
	color: #747e8d;
	font-size: 24rpx;
	line-height: 1.52;
	-webkit-line-clamp: 2;
	-webkit-box-orient: vertical;
}
.set-meta-row { display: flex; align-items: center; flex-wrap: wrap; gap: 12rpx; margin-top: 20rpx; }
.meta-item { display: flex; align-items: center; gap: 7rpx; color: #667085; font-size: 22rpx; }
.meta-divider { width: 5rpx; height: 5rpx; border-radius: 50%; background: #c0c6cf; }
.knowledge-row {
	display: flex;
	flex-wrap: nowrap;
	align-items: center;
	gap: 9rpx;
	height: 44rpx;
	margin-top: 17rpx;
	overflow: hidden;
}
.knowledge-tag, .hint-tag {
	min-width: 0;
	max-width: 250rpx;
	padding: 8rpx 14rpx;
	overflow: hidden;
	border-radius: 999rpx;
	background: #f0f3f6;
	color: #5e6876;
	font-size: 22rpx;
	line-height: 1.2;
	text-overflow: ellipsis;
	white-space: nowrap;
}
.knowledge-row .knowledge-tag { flex: 0 1 auto; box-sizing: border-box; }
.knowledge-tag.more, .hint-tag.more { flex-shrink: 0; background: #e5eaf0; color: #3f4854; font-weight: 700; }
.card-footer {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 16rpx;
	margin-top: 22rpx;
	padding-top: 20rpx;
	border-top: 1rpx solid rgba(77, 91, 112, .09);
}
.icon-button {
	width: 64rpx;
	height: 64rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 20rpx;
	background: #f0f2f5;
}
.icon-button.collected { background: #fff1c9; }
.detail-arrow {
	width: 64rpx;
	height: 64rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	background: transparent;
}

.learning-overview {
	position: relative;
	overflow: hidden;
	padding: 31rpx;
	border-radius: 28rpx;
	background: linear-gradient(135deg, #202937 0%, #33445e 55%, #4c6893 100%);
	box-shadow: 0 22rpx 56rpx rgba(32, 45, 65, .2);
	color: #fff;
	transition: transform .18s ease, box-shadow .18s ease;
}
.overview-pressed { transform: scale(.988); box-shadow: 0 14rpx 38rpx rgba(32, 45, 65, .16); }
.overview-orb { position: absolute; border-radius: 50%; pointer-events: none; }
.orb-one { right: -70rpx; top: -90rpx; width: 240rpx; height: 240rpx; background: rgba(127, 180, 255, .13); }
.orb-two { left: 46%; bottom: -120rpx; width: 260rpx; height: 260rpx; background: rgba(78, 210, 188, .09); }
.overview-head { position: relative; display: flex; align-items: center; justify-content: space-between; }
.overview-badge {
	height: 47rpx;
	padding: 0 15rpx;
	display: flex;
	align-items: center;
	gap: 9rpx;
	border: 1rpx solid rgba(255,255,255,.13);
	border-radius: 999rpx;
	background: rgba(255,255,255,.09);
	color: rgba(255,255,255,.84);
	font-size: 22rpx;
	font-weight: 700;
}
.pulse-dot { width: 10rpx; height: 10rpx; border-radius: 50%; background: #77dfca; box-shadow: 0 0 0 7rpx rgba(119,223,202,.12); }
.overview-title { position: relative; display: block; margin-top: 23rpx; font-size: 36rpx; font-weight: 700; line-height: 1.35; }
.overview-desc { position: relative; display: block; margin-top: 11rpx; color: rgba(255,255,255,.69); font-size: 22rpx; line-height: 1.58; }
.overview-stats {
	position: relative;
	display: flex;
	margin-top: 25rpx;
	padding-top: 21rpx;
	border-top: 1rpx solid rgba(255,255,255,.13);
}
.overview-stat { flex: 1; display: flex; align-items: baseline; justify-content: center; gap: 7rpx; }
.overview-stat + .overview-stat { border-left: 1rpx solid rgba(255,255,255,.12); }
.stat-number { font-size: 32rpx; font-weight: 700; }
.stat-label { color: rgba(255,255,255,.62); font-size: 20rpx; }

.section-heading { margin-top: 33rpx; }
.mine-first-heading { margin-top: 0; }
.resources-heading { margin-top: 37rpx; }
.running-pill {
	height: 48rpx;
	padding: 0 15rpx;
	display: flex;
	align-items: center;
	gap: 8rpx;
	border-radius: 999rpx;
	background: #fff5df;
	color: #946220;
	font-size: 20rpx;
	font-weight: 700;
}
.running-dot { width: 9rpx; height: 9rpx; border-radius: 50%; background: #e0a13b; animation: pulse 1.3s ease-in-out infinite; }
@keyframes pulse { 50% { opacity: .35; transform: scale(.75); } }

.generation-card {
	position: relative;
	display: flex;
	align-items: center;
	gap: 20rpx;
	padding: 25rpx;
	margin-bottom: 17rpx;
	overflow: hidden;
	border: 1rpx solid rgba(70, 87, 113, .08);
	border-radius: 24rpx;
	background: rgba(255,255,255,.9);
	box-shadow: 0 15rpx 42rpx rgba(36,49,72,.06);
	transition: transform .18s ease, box-shadow .18s ease;
}
.manual-card { background: linear-gradient(135deg, rgba(255,255,255,.94), rgba(239,245,255,.92)); }
.auto-card {
	border-color: rgba(73,145,158,.15);
	background: linear-gradient(135deg, rgba(240,250,248,.98), rgba(234,242,253,.98));
	box-shadow: 0 17rpx 44rpx rgba(59,112,139,.1);
}
.auto-grid {
	position: absolute;
	inset: 0;
	opacity: .34;
	background-image: linear-gradient(rgba(72,145,156,.1) 1rpx, transparent 1rpx), linear-gradient(90deg, rgba(81,126,184,.08) 1rpx, transparent 1rpx);
	background-size: 34rpx 34rpx;
	mask-image: linear-gradient(90deg, transparent, #000);
}
.generation-icon, .sheet-icon {
	position: relative;
	width: 78rpx;
	height: 78rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 20rpx;
}
.manual-icon { background: #e7effd; }
.auto-sheet-icon { background: linear-gradient(145deg, #617eab, #779bca); box-shadow: 0 9rpx 24rpx rgba(8,18,36,.18); }
.auto-icon { background: linear-gradient(145deg, #6f91dd, #58b5ac); box-shadow: 0 9rpx 24rpx rgba(69,137,159,.2); }
.generation-copy { position: relative; flex: 1; min-width: 0; }
.generation-title-row { display: flex; align-items: center; flex-wrap: wrap; gap: 10rpx; }
.generation-title { color: #1a1a1a; font-size: 30rpx; font-weight: 700; }
.auto-title { color: #24384b; }
.generation-desc { display: block; margin-top: 8rpx; color: #748091; font-size: 22rpx; line-height: 1.48; }
.auto-desc { color: #697b8d; }
.round-arrow {
	position: relative;
	width: 58rpx;
	height: 58rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 50%;
}
.light-arrow { background: rgba(69,93,133,.08); }
.dark-arrow { border: 1rpx solid rgba(72,129,151,.15); background: rgba(255,255,255,.72); box-shadow: 0 7rpx 18rpx rgba(69,113,137,.08); }

.entry-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 17rpx; }
.entry-card {
	position: relative;
	min-height: 245rpx;
	display: flex;
	flex-direction: column;
	padding: 23rpx;
	border: 1rpx solid rgba(70,86,110,.08);
	border-radius: 24rpx;
	background: rgba(255,255,255,.87);
	box-shadow: 0 14rpx 38rpx rgba(36,49,72,.055);
	transition: transform .18s ease;
}
.entry-icon {
	width: 66rpx;
	height: 66rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	margin-bottom: 19rpx;
	border-radius: 20rpx;
}
.entry-icon.favorite { background: #fff3d3; }
.entry-icon.draft { background: #eaf4e7; }
.entry-icon.resource { background: #e8f0fc; }
.entry-icon.practice { background: #faece3; }
.entry-title { color: #1a1a1a; font-size: 28rpx; font-weight: 700; }
.entry-desc { margin-top: 6rpx; color: #838b96; font-size: 22rpx; }
.entry-link { display: flex; align-items: center; gap: 5rpx; margin-top: auto; color: #667085; font-size: 22rpx; font-weight: 700; }
.entry-card-badge {
	position: absolute;
	right: 17rpx;
	top: 17rpx;
	min-width: 35rpx;
	height: 35rpx;
	padding: 0 8rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	box-sizing: border-box;
	border-radius: 999rpx;
	background: #e86c5b;
	color: #fff;
	font-size: 20rpx;
	font-weight: 700;
}

.sheet-mask {
	position: fixed;
	z-index: 999;
	inset: 0;
	display: flex;
	align-items: flex-end;
	justify-content: center;
	background: rgba(19, 25, 34, .48);
	backdrop-filter: blur(5rpx);
	animation: mask-in .22s ease both;
}
.bottom-sheet {
	width: 100%;
	max-height: 92vh;
	display: flex;
	flex-direction: column;
	overflow: hidden;
	border-radius: 28rpx 28rpx 0 0;
	background: #fbfcfd;
	box-shadow: 0 -20rpx 70rpx rgba(15,23,36,.2);
	animation: sheet-in .26s cubic-bezier(.2,.8,.2,1) both;
}
@keyframes mask-in { from { opacity: 0; } }
@keyframes sheet-in { from { transform: translateY(100%); } }
.sheet-handle { width: 76rpx; height: 8rpx; flex-shrink: 0; margin: 14rpx auto 4rpx; border-radius: 999rpx; background: #d6dae0; }
.sheet-header {
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 18rpx;
	padding: 20rpx 30rpx 22rpx;
	border-bottom: 1rpx solid rgba(75,89,109,.08);
}
.sheet-heading-copy { flex: 1; min-width: 0; display: flex; align-items: center; gap: 17rpx; }
.sheet-icon { width: 70rpx; height: 70rpx; border-radius: 20rpx; }
.sheet-title { display: block; color: #1f2732; font-size: 32rpx; font-weight: 700; line-height: 1.3; }
.sheet-subtitle { display: block; margin-top: 5rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.35; }
.sheet-close {
	width: 64rpx;
	height: 64rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 50%;
	background: #eff1f4;
}
.sheet-body { flex: 0 1 auto; width: 100%; height: auto; min-height: 0; max-height: calc(92vh - 246rpx); padding: 24rpx 30rpx 18rpx; box-sizing: border-box; }
.read-only-course {
	display: flex;
	align-items: center;
	justify-content: space-between;
	padding: 21rpx 22rpx;
	margin-bottom: 23rpx;
	border: 1rpx solid rgba(71,91,123,.09);
	border-radius: 20rpx;
	background: #f0f4fa;
}
.course-value { color: #2e3d54; font-size: 28rpx; font-weight: 700; }
.form-field { margin-bottom: 25rpx; }
.last-field { padding-bottom: 22rpx; }
.field-head, .auto-section-head { display: flex; align-items: center; justify-content: space-between; gap: 16rpx; margin-bottom: 11rpx; }
.field-label { color: #303946; font-size: 24rpx; font-weight: 700; }
.block-label { display: block; margin-bottom: 13rpx; }
.required { color: #d6574a; }
.field-count, .field-optional, .field-help-inline { color: #939ba7; font-size: 20rpx; font-weight: 500; }
.field-control {
	height: 84rpx;
	display: flex;
	align-items: center;
	padding: 0 20rpx;
	border: 2rpx solid transparent;
	border-radius: 20rpx;
	background: #f0f2f5;
	transition: border .18s ease, background .18s ease;
}
.field-control:focus-within { border-color: #6b83ad; background: #fff; }
.field-control input { flex: 1; height: 80rpx; color: #1a1a1a; font-size: 26rpx; }
.field-clear { width: 48rpx; height: 70rpx; display: flex; align-items: center; justify-content: center; }
.field-help, .field-error { display: block; margin-top: 8rpx; color: #8a93a3; font-size: 20rpx; line-height: 1.45; }
.field-error { color: #c2483d; }
.form-field.invalid .field-control { border-color: #d75c50; background: #fff8f7; }
.choice-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 8rpx; }
.choice-chip {
	height: 60rpx;
	min-width: 0;
	padding: 0 5rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	gap: 8rpx;
	border: 1rpx solid rgba(73,86,105,.1);
	border-radius: 16rpx;
	background: #f2f4f6;
	color: #5e6875;
	font-size: 20rpx;
	font-weight: 700;
}
.choice-chip text { white-space: nowrap; }
.choice-chip.selected { border-color: #344a70; background: #e9eff8; color: #344a70; }
.choice-check { width: 24rpx; height: 24rpx; display: flex; align-items: center; justify-content: center; border: 1rpx solid #aab1ba; border-radius: 50%; }
.choice-chip.selected .choice-check { border-color: #40577e; background: #40577e; }
.count-control { display: flex; align-items: center; justify-content: center; gap: 28rpx; padding: 15rpx; border-radius: 20rpx; background: #f2f4f6; }
.count-step { width: 66rpx; height: 66rpx; display: flex; align-items: center; justify-content: center; border-radius: 20rpx; background: #fff; box-shadow: 0 6rpx 17rpx rgba(39,49,65,.06); }
.count-step.dark { background: #283242; }
.count-value { min-width: 120rpx; text-align: center; color: #1a1a1a; font-size: 36rpx; font-weight: 700; }
.count-unit { margin-left: 6rpx; color: #78818e; font-size: 22rpx; font-weight: 600; }
.field-textarea {
	width: 100%;
	height: 170rpx;
	min-height: 170rpx;
	padding: 18rpx 20rpx;
	box-sizing: border-box;
	border: 2rpx solid transparent;
	border-radius: 20rpx;
	background: #f0f2f5;
	color: #1a1a1a;
	font-size: 26rpx;
	line-height: 1.55;
}
.field-textarea:focus { border-color: #6b83ad; background: #fff; }
.sheet-footer {
	position: relative;
	z-index: 3;
	flex-shrink: 0;
	display: flex;
	gap: 14rpx;
	padding: 18rpx 30rpx calc(20rpx + env(safe-area-inset-bottom));
	border-top: 1rpx solid rgba(75,89,109,.08);
	background: rgba(251,252,253,.96);
}
.sheet-secondary, .sheet-primary {
	height: 88rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	gap: 9rpx;
	border-radius: 20rpx;
	font-size: 26rpx;
	font-weight: 700;
}
.sheet-secondary { width: 150rpx; background: #edf0f3; color: #4f5967; }
.sheet-primary { flex: 1; background: #253040; color: #fff; box-shadow: 0 12rpx 30rpx rgba(37,48,64,.18); }
.single-footer .sheet-primary { width: 100%; }
.auto-primary { background: linear-gradient(100deg, #31435f, #5877a5); }

.context-state { min-height: 500rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 13rpx; }
.context-state-title { color: #28313e; font-size: 28rpx; font-weight: 700; }
.context-state-desc { color: #858d99; font-size: 22rpx; }
.small-retry { height: 65rpx; padding: 0 25rpx; display: flex; align-items: center; margin-top: 10rpx; border-radius: 20rpx; background: #1a1a1a; color: #fff; font-size: 22rpx; font-weight: 700; }
.context-card {
	padding: 23rpx;
	margin-bottom: 24rpx;
	border: 1rpx solid rgba(75,100,141,.1);
	border-radius: 24rpx;
	background: linear-gradient(135deg, #eef4fb, #f3f8f5);
}
.context-card.empty { background: #f3f4f6; }
.context-card-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16rpx; }
.context-eyebrow { display: block; color: #617089; font-size: 20rpx; font-weight: 700; }
.context-range { display: block; margin-top: 5rpx; color: #263448; font-size: 28rpx; font-weight: 700; }
.context-status { height: 43rpx; padding: 0 13rpx; display: flex; align-items: center; gap: 7rpx; border-radius: 999rpx; background: #e5e8ec; color: #727b87; font-size: 20rpx; font-weight: 700; }
.context-status.ready { background: #dff3ea; color: #32745e; }
.context-status-dot { width: 8rpx; height: 8rpx; border-radius: 50%; background: currentColor; }
.context-metrics { display: flex; gap: 9rpx; margin-top: 22rpx; }
.context-metric { flex: 1; display: flex; align-items: center; gap: 10rpx; padding: 12rpx; border-radius: 20rpx; background: rgba(255,255,255,.72); }
.metric-icon { width: 48rpx; height: 48rpx; flex-shrink: 0; display: flex; align-items: center; justify-content: center; border-radius: 16rpx; }
.metric-icon.notes { background: #e4edfa; }
.metric-icon.mistakes { background: #fae8df; }
.metric-icon.points { background: #e6f1e4; }
.metric-number { color: #28313e; font-size: 26rpx; font-weight: 700; }
.metric-label { display: block; margin-top: 1rpx; color: #7e8794; font-size: 20rpx; }
.auto-section { margin-bottom: 25rpx; }
.hint-tags { display: flex; flex-wrap: wrap; gap: 9rpx; }
.hint-tag { max-width: 280rpx; padding: 9rpx 15rpx; background: #edf1f6; color: #526176; }
.hint-tag.pending { color: #818996; font-style: italic; }
.type-mix { display: flex; gap: 12rpx; }
.mix-column { flex: 1; padding: 19rpx; border-radius: 20rpx; }
.mix-column.objective { background: #eaf1fb; }
.mix-column.subjective { background: #edf4e9; }
.mix-head { display: flex; align-items: center; justify-content: space-between; color: #34465f; font-size: 22rpx; font-weight: 700; }
.mix-head text:last-child { color: #738096; font-size: 20rpx; font-weight: 600; }
.mix-types { display: block; margin-top: 9rpx; color: #667287; font-size: 20rpx; }
.ai-rule { display: flex; align-items: flex-start; gap: 8rpx; margin-top: 12rpx; color: #6b7688; font-size: 20rpx; line-height: 1.45; }
.empty-context { display: flex; flex-direction: column; align-items: center; padding: 34rpx 18rpx 40rpx; text-align: center; }
.empty-context-visual { position: relative; width: 126rpx; height: 116rpx; display: flex; align-items: center; justify-content: center; margin-bottom: 22rpx; border-radius: 28rpx; background: #edf0f4; }
.empty-line { position: absolute; height: 5rpx; border-radius: 999rpx; background: #c8ced7; }
.line-one { width: 34rpx; left: 14rpx; top: 27rpx; }
.line-two { width: 25rpx; right: 16rpx; bottom: 27rpx; }
.empty-context-title { color: #27303d; font-size: 30rpx; font-weight: 700; }
.empty-context-desc { max-width: 520rpx; margin-top: 10rpx; color: #7d8693; font-size: 22rpx; line-height: 1.55; }
.record-actions { display: flex; gap: 12rpx; width: 100%; margin-top: 24rpx; }
.record-button { flex: 1; height: 76rpx; display: flex; align-items: center; justify-content: center; border-radius: 20rpx; background: #1a1a1a; color: #fff; font-size: 24rpx; font-weight: 700; }
.record-button.light { background: #e9edf2; color: #4c5665; }

.format-pill, .entry-card-badge, .context-status, .metric-label,
.mix-head text:last-child, .mix-types { font-size: 20rpx; }

@media (prefers-reduced-motion: reduce) {
	.mode-tab, .set-card, .generation-card, .entry-card, .sheet-mask, .bottom-sheet, .running-dot { animation: none; transition: none; }
}

/* 电脑与平板：内容列居中 */
.page-header, .content > * { @include a3-desktop(880px); }
.sheet-panel, .bottom-sheet { @include a3-desktop-sheet; }
</style>
