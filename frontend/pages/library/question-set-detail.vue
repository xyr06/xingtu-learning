<template>
	<view class="page-container a3-state-page">
		<AppDialogHost />
		<TimeBackground />
		<view class="top-bar">
			<view class="back" hover-class="button-pressed" @click="goBack">
				<up-icon name="arrow-left" size="20" color="#28313d"></up-icon>
			</view>
			<view class="top-title-wrap">
				<text class="title">{{ isDraft ? '草稿预览' : '题集详情' }}</text>
			</view>
		</view>

		<view class="content a3-state-content" v-if="loading">
			<view class="hero state-card a3-full-page-state">
				<AppLoadingState title="正在加载题集" description="正在准备题目与知识点信息" />
			</view>
		</view>
		<view class="content a3-state-content" v-else-if="loadFailed">
			<view class="hero state-card a3-full-page-state">
				<up-icon name="warning" size="30" color="#8a8f99"></up-icon>
				<text class="set-title">题集加载失败</text>
				<text class="set-meta">网络较慢或后端未响应，请返回后重试。</text>
			</view>
		</view>
		<view v-else-if="setInfo" class="content">
			<view class="hero">
				<view class="hero-head">
					<view class="hero-icon" :class="setInfo.mode === 'auto' ? 'auto' : 'type-' + detailCategoryType">
						<up-icon v-if="setInfo.mode === 'auto'" name="reload" size="25" color="#ffffff"></up-icon>
						<image v-else class="hero-icon-image" :src="detailCategoryImage" mode="aspectFit"></image>
					</view>
					<view class="hero-copy">
						<view class="hero-badges">
							<text v-if="isDraft" class="hero-badge draft">待确认草稿</text>
							<text v-if="setInfo.mode === 'auto'" class="hero-badge auto">近 5 天智能组卷</text>
							<text v-else class="hero-badge">{{ typeLabel(setInfo.setType) }}</text>
						</view>
						<text class="set-title">{{ setInfo.title }}</text>
					</view>
				</view>
				<view class="hero-meta-grid">
					<view class="hero-meta-item">
						<text class="hero-meta-value">{{ setInfo.questionCount || questions.length }}</text>
						<text class="hero-meta-label">题目</text>
					</view>
					<view class="hero-meta-item">
						<text class="hero-meta-value">{{ allKnowledgePoints.length }}</text>
						<text class="hero-meta-label">知识点</text>
					</view>
					<view class="hero-meta-item wide">
						<text class="hero-meta-value small">{{ setInfo.courseName || '计算机网络' }}</text>
					</view>
				</view>
				<text v-if="setInfo.summary" class="summary" :class="{ expanded: summaryExpanded }">{{ setInfo.summary }}</text>
				<view v-if="hasLongSummary" class="summary-toggle" hover-class="button-pressed"
					@click="summaryExpanded = !summaryExpanded">
					<text>{{ summaryExpanded ? '收起简介' : '展开全文' }}</text>
					<up-icon :name="summaryExpanded ? 'arrow-up' : 'arrow-down'" size="12" color="#7d8795"></up-icon>
				</view>
				<view v-if="setInfo.mode === 'auto' && setInfo.sourceSummary" class="source-summary">
					<view class="source-summary-item">
						<up-icon name="file-text" size="14" color="#48618a"></up-icon>
						<text>{{ Number(setInfo.sourceSummary.noteCount || 0) }} 篇笔记</text>
					</view>
					<view class="source-summary-item">
						<up-icon name="edit-pen" size="14" color="#9a5e39"></up-icon>
						<text>{{ Number(setInfo.sourceSummary.mistakeCount || 0) }} 道错题</text>
					</view>
					<view class="source-summary-item">
						<up-icon name="calendar" size="14" color="#4e7651"></up-icon>
						<text>近 {{ Number(setInfo.sourceSummary.days || 5) }} 天</text>
					</view>
				</view>
				<view v-if="displayedKnowledgePoints.length" class="tag-row" :class="{ compact: !knowledgeExpanded }">
					<text v-for="point in displayedKnowledgePoints" :key="point" class="tag">{{ point }}</text>
					<text v-if="hiddenKnowledgeCount > 0 && !knowledgeExpanded" class="tag more"
						@click="knowledgeExpanded = true">展开全部（{{ allKnowledgePoints.length }}）</text>
					<text v-if="knowledgeExpanded && allKnowledgePoints.length > 5" class="tag more"
						@click="knowledgeExpanded = false">收起</text>
				</view>
			</view>

			<view v-if="questions.length === 0" class="empty-set-card">
				<view class="empty-set-icon">
					<up-icon name="file-text" size="30" color="#708097"></up-icon>
				</view>
				<text class="empty-set-title">这套题还没有可用内容</text>
				<text class="empty-set-desc">{{ isDraft ? '本次生成没有返回有效题目，请回到草稿箱重新生成。' : '该题集暂时无法用于练习，请稍后再试或选择其他题集。' }}</text>
				<view class="empty-set-action" hover-class="button-pressed" @click="goBack">
					<text>{{ isDraft ? '返回草稿箱' : '返回题库' }}</text>
					<up-icon name="arrow-right" size="15" color="#ffffff"></up-icon>
				</view>
			</view>

			<view v-if="isDraft && questions.length" class="draft-actions">
				<view class="draft-action-head">
					<view>
						<text class="draft-action-title">这套题符合预期吗？</text>
						<text class="draft-action-desc">可以直接通过，也可以告诉 AI 需要怎样调整。</text>
					</view>
				</view>
				<scroll-view class="suggestion-scroll" scroll-x :show-scrollbar="false">
					<view class="suggestion-list">
						<view v-for="suggestion in revisionSuggestions" :key="suggestion" class="suggestion-chip"
							hover-class="button-pressed" @click="applyRevisionSuggestion(suggestion)">
							{{ suggestion }}
						</view>
					</view>
				</scroll-view>
				<view class="revision-wrap">
					<textarea v-model="revisionText" class="revision-input" maxlength="160" auto-height
						placeholder="例如：完善题目解析、降低难度，或补充某个知识点。" />
					<text class="revision-count">{{ revisionText.length }}/160</text>
				</view>
				<view class="action-row">
					<view class="light-button" :class="{ disabled: draftBusy }" hover-class="button-pressed" @click="reviseDraft">
						<up-icon name="reload" size="15" color="#435675"></up-icon>
						<text>{{ draftBusy ? '处理中...' : '重新生成' }}</text>
					</view>
					<view class="dark-button" :class="{ disabled: draftBusy }" hover-class="dark-button-pressed" @click="importDraft">
						<up-icon name="checkmark-circle" size="16" color="#fff"></up-icon>
						<text>通过并导入</text>
					</view>
				</view>
			</view>

			<view class="question-card" v-for="(question, index) in questions" :key="question.questionItemId || index">
				<view class="q-head">
					<view class="q-number">{{ String(index + 1).padStart(2, '0') }}</view>
					<view class="q-heading-copy">
						<text class="q-index">第 {{ index + 1 }} 题</text>
						<text class="q-knowledge">{{ questionKnowledgeText(question) }}</text>
					</view>
					<text class="q-type">{{ typeLabel(question.questionType || question.type) }}</text>
				</view>
				<text class="stem">{{ displayStem(question) }}</text>
				<image v-for="(image, imageIndex) in displayImages(question)" :key="image" class="q-image"
					:src="image" mode="widthFix" @click="previewQuestionImages(question, imageIndex)" />
				<view v-if="displayOptions(question).length" class="option-list">
					<view v-for="option in displayOptions(question)" :key="option" class="option">
						<text class="option-label">{{ optionLabel(option) }}</text>
						<text class="option-text">{{ optionText(option) }}</text>
					</view>
				</view>
				<view class="answer-toggle" hover-class="button-pressed" @click="toggleAnswer(index)">
					<view>
						<text class="answer-toggle-title">{{ isAnswerExpanded(index) ? '收起答案与解析' : '查看答案与解析' }}</text>
						<text class="answer-toggle-hint">{{ isAnswerExpanded(index) ? '点击折叠' : '先独立思考，再核对答案' }}</text>
					</view>
					<view class="toggle-icon" :class="{ expanded: isAnswerExpanded(index) }">
						<up-icon name="arrow-down" size="15" color="#536073"></up-icon>
					</view>
				</view>
				<view v-if="isAnswerExpanded(index)" class="answer-content">
					<view class="answer-box correct-answer">
						<view class="answer-title-row">
							<view class="answer-dot"></view><text class="answer-title">参考答案</text>
						</view>
						<text class="answer-text">{{ question.answer || '暂无答案' }}</text>
					</view>
					<view class="answer-box">
						<view class="answer-title-row">
							<view class="answer-dot analysis"></view><text class="answer-title">题目解析</text>
						</view>
						<text class="answer-text">{{ question.analysis || '暂无解析' }}</text>
					</view>
				</view>
			</view>

			<view v-if="!isDraft && questions.length" class="bottom-spacer"></view>
		</view>

		<view v-if="setInfo && questions.length && !isDraft && !loading && !loadFailed" class="bottom-action-bar">
			<view class="bottom-tools">
				<view class="bottom-tool" hover-class="button-pressed" @click="previewOriginalFile">
					<up-icon name="eye" size="18" color="#4c5868"></up-icon><text>{{ originalFiles.length ? '原文件' : '预览' }}</text>
				</view>
				<view class="bottom-tool" hover-class="button-pressed" @click="downloadOriginalFile">
					<up-icon name="download" size="18" color="#4c5868"></up-icon><text>下载</text>
				</view>
				<view class="bottom-tool" :class="{ collected: setInfo.collected, disabled: collecting }"
					hover-class="button-pressed" @click="collectSet">
					<up-icon :name="setInfo.collected ? 'star-fill' : 'star'" size="18"
						:color="setInfo.collected ? '#9a6500' : '#4c5868'"></up-icon>
					<text>{{ setInfo.collected ? '已收藏' : '收藏' }}</text>
				</view>
			</view>
			<view class="practice-button" :class="{ disabled: creatingPractice }"
				hover-class="dark-button-pressed" @click="startPractice">
				<text>{{ creatingPractice ? '创建中...' : '开始练习' }}</text>
				<up-icon name="arrow-right" size="15" color="#fff"></up-icon>
			</view>
		</view>

		<!-- H5 没有 uni.openDocument，使用页面内预览器承载鉴权后取得的 Blob。 -->
		<!-- #ifdef H5 -->
		<view v-if="filePreview.visible" class="file-preview-mask">
			<view class="file-preview-panel">
				<view class="file-preview-header">
					<text class="file-preview-name">{{ filePreview.name }}</text>
					<view class="file-preview-actions">
						<view class="file-preview-action secondary" @click="openPreviewInNewTab">全屏打开</view>
						<view class="file-preview-action" @click="downloadPreviewedFile">下载</view>
						<view class="file-preview-close" @click="closeFilePreview">关闭</view>
					</view>
				</view>
				<view class="file-preview-body">
					<image
						v-if="filePreview.kind === 'image'"
						class="file-preview-image"
						:src="filePreview.url"
						mode="widthFix"
						@click="previewCurrentFileImage"
					/>
					<scroll-view v-else-if="filePreview.kind === 'markdown'" class="file-preview-text-scroll" scroll-y>
						<view class="file-preview-markdown">
							<up-markdown :content="filePreview.text" :preview-img="true"></up-markdown>
						</view>
					</scroll-view>
					<scroll-view v-else-if="filePreview.kind === 'text'" class="file-preview-text-scroll" scroll-y>
						<text class="file-preview-plain">{{ filePreview.text }}</text>
					</scroll-view>
					<iframe
						v-else-if="filePreview.kind === 'document'"
						class="file-preview-frame"
						:src="filePreview.url"
						title="原文件预览"
					></iframe>
					<view v-else class="file-preview-unsupported">
						<up-icon name="file-text" size="42" color="#8a93a3"></up-icon>
						<text>当前浏览器不能直接预览这种文件格式</text>
						<text class="file-preview-tip">文件已成功读取，可点击右上角“下载”后使用手机或电脑中的对应应用打开。</text>
					</view>
				</view>
			</view>
		</view>
		<!-- #endif -->
	</view>
</template>

<script setup>
import { showAppModal } from '@/utils/appModal.js';
import { computed, ref } from 'vue';
import { onLoad, onUnload } from '@dcloudio/uni-app';
import { hydrateQuestionImages, isProtectedQuestionImage, questionImageSrc } from '@/utils/questionImages.js';
import { buildMaterialFileUrl, buildQuestionImageUrl, buildQuestionSetExportUrl, collectQuestionSetApi, createPracticeApi, getQuestionSetDetailApi, importPersonalSetApi, previewAutoPersonalSetApi, previewPersonalSetApi, recordQuestionSetDownloadApi } from '@/api/library.js';
import { BASE_URL } from '@/api/request.js';
import { completeQuestionDraft, getQuestionDraft, markQuestionDraftGenerating, markQuestionDraftViewed, removeQuestionDraft, updateQuestionDraft } from '@/utils/questionDrafts.js';
import { favoriteSetsCacheKey, removeCachedData } from '@/utils/requestCache.js';
import AppLoadingState from '@/components/AppLoadingState.vue';
import TimeBackground from '@/components/TimeBackground.vue';

const setId = ref('');
const draftId = ref('');
const setInfo = ref(null);
const questions = ref([]);
const isDraft = ref(false);
const revisionText = ref('');
const loading = ref(false);
const loadFailed = ref(false);
const draftBusy = ref(false);
const collecting = ref(false);
const creatingPractice = ref(false);
const expandedAnswers = ref([]);
const knowledgeExpanded = ref(false);
const summaryExpanded = ref(false);
const revisionSuggestions = ['降低整体难度', '解析更详细', '重点考查错题'];
const filePreview = ref({
	visible: false,
	url: '',
	name: '',
	kind: '',
	blob: null,
	text: ''
});

const allKnowledgePoints = computed(() => {
	const points = Array.isArray(setInfo.value?.knowledgePoints) ? setInfo.value.knowledgePoints : [];
	return [...new Set(points.map(point => String(point || '').trim()).filter(Boolean))];
});

const displayedKnowledgePoints = computed(() => {
	return knowledgeExpanded.value ? allKnowledgePoints.value : allKnowledgePoints.value.slice(0, 5);
});

const hiddenKnowledgeCount = computed(() => {
	return Math.max(0, allKnowledgePoints.value.length - 5);
});

const hasLongSummary = computed(() => String(setInfo.value?.summary || '').trim().length > 100);

const normalizeSetType = (type) => ({
	exam: 'postgraduate',
	postgraduate: 'postgraduate',
	'考研真题': 'postgraduate',
	final: 'final',
	'名校期末': 'final',
	chapter: 'special',
	special: 'special',
	'专项练习': 'special',
	paper: 'comprehensive',
	document: 'comprehensive',
	comprehensive: 'comprehensive',
	'综合练习': 'comprehensive',
	video: 'video',
	'学习视频': 'video'
}[type] || 'comprehensive');

const setTypeImage = (type) => ({
	postgraduate: '/static/set-types/postgraduate.svg',
	final: '/static/set-types/final.svg',
	special: '/static/set-types/special.svg',
	comprehensive: '/static/set-types/comprehensive.svg',
	video: '/static/set-types/video.svg'
}[normalizeSetType(type)] || '/static/set-types/comprehensive.svg');

const detailCategorySource = computed(() => setInfo.value?.categoryPrimary || setInfo.value?.setType);
const detailCategoryType = computed(() => normalizeSetType(detailCategorySource.value));
const detailCategoryImage = computed(() => setTypeImage(detailCategorySource.value));

const originalFiles = computed(() => {
	const files = Array.isArray(setInfo.value?.files) ? setInfo.value.files : [];
	return files.filter(file => file?.materialId || file?.fileUrl);
});

onLoad((options = {}) => {
	setId.value = options.setId || '';
	draftId.value = options.draftId || '';
	loadDetail();
});

const loadDetail = async () => {
	loading.value = true;
	loadFailed.value = false;
	if (draftId.value) {
		const draft = getQuestionDraft(draftId.value);
		if (!draft || draft.status !== 'ready') {
			uni.showToast({ title: '草稿暂不可查看', icon: 'none' });
			loading.value = false;
			goBack();
			return;
		}
		isDraft.value = true;
		markQuestionDraftViewed(draftId.value);
		setInfo.value = normalizeDraftDetail(draft);
		questions.value = setInfo.value.questions || [];
		loading.value = false;
		return;
	}
	try {
		const result = await getQuestionSetDetailApi(setId.value);
		setInfo.value = result.data;
		questions.value = result.data?.questions || [];
	} catch (error) {
		loadFailed.value = true;
	} finally {
		loading.value = false;
	}
};

const normalizeDraftDetail = (draft) => ({
	...draft,
	title: draft.title || '未命名草稿',
	courseName: draft.courseName || '计算机网络',
	questionCount: draft.questionCount || draft.questions?.length || 0,
	knowledgePoints: Array.isArray(draft.knowledgePoints) ? draft.knowledgePoints : [],
	summary: draft.summary || '根据用户填写的科目、知识点和题型要求生成的个性化资源。'
});

const collectSet = async () => {
	if (collecting.value) return;
	collecting.value = true;
	try {
		const result = await collectQuestionSetApi(setId.value, 'favorite');
		if (setInfo.value) setInfo.value.collected = !!result.data?.collected;
		removeCachedData('publicSets');
		removeCachedData('favoriteSets');
		removeCachedData(favoriteSetsCacheKey());
		uni.showToast({ title: setInfo.value?.collected ? '已收藏' : '已取消收藏', icon: 'success' });
	} finally {
		collecting.value = false;
	}
};

const startPractice = async () => {
	if (creatingPractice.value || !questions.value.length) {
		if (!questions.value.length) uni.showToast({ title: '该题集暂无可练习题目', icon: 'none' });
		return;
	}
	creatingPractice.value = true;
	uni.showLoading({ title: '创建中...', mask: true });
	try {
		if (setInfo.value?.setType !== 'generated' && !setInfo.value?.collected) {
			const collectResult = await collectQuestionSetApi(setId.value, 'favorite');
			setInfo.value.collected = !!collectResult.data?.collected;
			removeCachedData('publicSets');
			removeCachedData('favoriteSets');
			removeCachedData(favoriteSetsCacheKey());
		}
		const result = await createPracticeApi({
			setId: setId.value,
			title: setInfo.value?.title || '题集练习'
		});
		uni.navigateTo({ url: `/pages/library/practice?sessionId=${result.data.sessionId}` });
	} finally {
		creatingPractice.value = false;
		uni.hideLoading();
	}
};

const reviseDraft = () => {
	if (draftBusy.value) return;
	const revision = revisionText.value.trim();
	if (!revision) {
		uni.showToast({ title: '请先填写修改建议', icon: 'none' });
		return;
	}
	const currentDraft = getQuestionDraft(draftId.value);
	const form = currentDraft?.form || {};
	const previousQuestions = questions.value;
	const isAutoDraft = currentDraft?.mode === 'auto' || setInfo.value?.mode === 'auto';
	draftBusy.value = true;
	markQuestionDraftGenerating(draftId.value, {
		revision,
		summary: isAutoDraft
			? '正在结合近 5 天学习记录与修改建议重新组卷。'
			: '大模型正在根据修改建议重新生成草稿。'
	});
	showAppModal({
		title: '已提交修改',
		content: '大模型正在根据修改建议重新生成，请回到草稿箱查看。',
		showCancel: false,
		success: () => uni.redirectTo({ url: '/pages/library/drafts' })
	});
	const request = isAutoDraft
		? previewAutoPersonalSetApi({
			days: form.days || form.sourceSummary?.days || 5,
			courseName: form.courseName || setInfo.value?.courseName || '计算机网络',
			title: form.title || setInfo.value?.title || '近 5 天学习智能组卷',
			need: form.need || '',
			previousQuestions,
			revision
		})
		: previewPersonalSetApi({
			...form,
			count: form.count || previousQuestions.length || 5,
			previousQuestions,
			revision
		});
	request
		.then(result => completeQuestionDraft(draftId.value, result.data))
		.catch(() => updateQuestionDraft(draftId.value, {
			status: 'failed',
			summary: '重新生成失败，请返回重新生成。'
		}))
		.finally(() => {
			draftBusy.value = false;
		});
};

const importDraft = async () => {
	if (draftBusy.value || !questions.value.length) {
		if (!questions.value.length) uni.showToast({ title: '空草稿不能导入', icon: 'none' });
		return;
	}
	draftBusy.value = true;
	try {
		await importPersonalSetApi({
			...setInfo.value,
			questions: questions.value
		});
		removeCachedData('personalSets');
		removeCachedData('practiceListData');
		removeQuestionDraft(draftId.value);
		uni.showToast({ title: '已导入', icon: 'success' });
		setTimeout(() => {
			uni.redirectTo({ url: '/pages/library/personal-resources' });
		}, 500);
	} finally {
		draftBusy.value = false;
	}
};

const chooseOriginalFile = (download = false) => new Promise((resolve) => {
	const files = [...originalFiles.value];
	if (!files.length || download) {
		for (const format of (download ? ['pdf', 'docx'] : ['pdf'])) files.push({
			fileName: `${setInfo.value?.title || '题集'}.${format}`,
			fileUrl: buildQuestionSetExportUrl(setId.value, format)
		});
	}
	if (files.length === 1) {
		resolve(files[0]);
		return;
	}
	uni.showActionSheet({
		itemList: files.map((file, index) => file.fileName || file.title || `原文件 ${index + 1}`),
		success: ({ tapIndex }) => resolve(files[tapIndex]),
		fail: () => resolve(null)
	});
});

const resolveOriginalFileUrl = (file, download = false) => {
	if (file?.materialId) return buildMaterialFileUrl(file.materialId, download);
	const directUrl = String(file?.fileUrl || '').trim();
	if (/^https?:\/\//i.test(directUrl)) return directUrl;
	return directUrl ? `${BASE_URL}${directUrl.startsWith('/') ? '' : '/'}${directUrl}` : '';
};

const fileNameOf = (file) => String(file?.fileName || file?.title || '原文件').trim() || '原文件';

const inferPreviewKind = (fileName, contentType = '') => {
	const mime = String(contentType).toLowerCase();
	const extension = String(fileName).toLowerCase().split('.').pop();
	if (mime.startsWith('image/') || ['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp', 'svg'].includes(extension)) {
		return 'image';
	}
	if (mime.includes('markdown') || ['md', 'markdown'].includes(extension)) {
		return 'markdown';
	}
	if (mime.includes('pdf') || extension === 'pdf') {
		return 'document';
	}
	if (mime.startsWith('text/') || ['txt', 'html', 'htm', 'json', 'xml', 'csv'].includes(extension)) {
		return 'text';
	}
	return 'unsupported';
};

// #ifdef H5
const fetchOriginalFile = async (url, authenticated = true) => {
	const token = uni.getStorageSync('token') || '';
	const response = await fetch(url, {
		method: 'GET',
		headers: authenticated && token ? { Token: token } : {}
	});
	if (response.status === 401) {
		throw new Error('登录已失效，请重新登录');
	}
	if (!response.ok) {
		throw new Error(response.status === 404 ? '原文件不存在或已被移除' : `文件读取失败（${response.status}）`);
	}
	return {
		blob: await response.blob(),
		contentType: response.headers.get('Content-Type') || ''
	};
};

const triggerBrowserDownload = (blob, fileName) => {
	const objectUrl = URL.createObjectURL(blob);
	const anchor = document.createElement('a');
	anchor.href = objectUrl;
	anchor.download = fileName;
	anchor.rel = 'noopener';
	document.body.appendChild(anchor);
	anchor.click();
	anchor.remove();
	setTimeout(() => URL.revokeObjectURL(objectUrl), 60 * 1000);
};

const closeFilePreview = () => {
	if (filePreview.value.url) URL.revokeObjectURL(filePreview.value.url);
	filePreview.value = { visible: false, url: '', name: '', kind: '', blob: null, text: '' };
};

const downloadPreviewedFile = () => {
	if (!filePreview.value.blob) return;
	triggerBrowserDownload(filePreview.value.blob, filePreview.value.name);
};

const openPreviewInNewTab = () => {
	if (!filePreview.value.url) return;
	const opened = window.open(filePreview.value.url, '_blank', 'noopener,noreferrer');
	if (!opened) uni.showToast({ title: '请允许浏览器打开新窗口', icon: 'none' });
};

const previewCurrentFileImage = () => {
	if (!filePreview.value.url) return;
	uni.previewImage({ current: filePreview.value.url, urls: [filePreview.value.url] });
};
// #endif

const openOriginalFile = async (file, download = false) => {
	const url = resolveOriginalFileUrl(file, download);
	if (!url) {
		uni.showToast({ title: '文件地址不存在', icon: 'none' });
		return;
	}
	// #ifdef H5
	uni.showLoading({ title: download ? '正在下载...' : '正在读取...', mask: true });
	let notice = null;
	try {
		const authenticated = !!file?.materialId || url.startsWith(BASE_URL);
		const { blob, contentType } = await fetchOriginalFile(url, authenticated);
		const fileName = fileNameOf(file);
		if (download) {
			triggerBrowserDownload(blob, fileName);
			notice = { title: '已开始下载', icon: 'success' };
		} else {
			closeFilePreview();
			const kind = inferPreviewKind(fileName, contentType || blob.type);
			filePreview.value = {
				visible: true,
				url: URL.createObjectURL(blob),
				name: fileName,
				kind,
				blob,
				text: ['markdown', 'text'].includes(kind) ? await blob.text() : ''
			};
		}
	} catch (error) {
		notice = { title: error?.message || '文件读取失败', icon: 'none' };
	} finally {
		uni.hideLoading();
	}
	if (notice) uni.showToast(notice);
	return;
	// #endif
	uni.downloadFile({
		url,
		header: { Token: uni.getStorageSync('token') || '' },
		success: ({ tempFilePath }) => {
			if (!download) {
				uni.openDocument({
					filePath: tempFilePath,
					showMenu: true,
					fail: () => uni.showToast({ title: '当前设备无法预览此格式', icon: 'none' })
				});
				return;
			}
			uni.saveFile({
				tempFilePath,
				success: ({ savedFilePath }) => {
					uni.showToast({ title: '文件已保存', icon: 'success' });
					uni.openDocument({ filePath: savedFilePath, showMenu: true });
				},
				fail: () => {
					// 部分小程序不允许永久保存该格式，临时文件仍可通过系统菜单另存。
					uni.openDocument({ filePath: tempFilePath, showMenu: true });
				}
			});
		},
		fail: () => {
			uni.showToast({ title: download ? '文件下载失败' : '文件打开失败', icon: 'none' });
		}
	});
};

const previewOriginalFile = async () => {
	const file = await chooseOriginalFile();
	if (file) openOriginalFile(file, false);
};

const downloadOriginalFile = async () => {
	const file = await chooseOriginalFile(true);
	if (!file) return;
	recordQuestionSetDownloadApi(setId.value).catch(() => null);
	openOriginalFile(file, true);
};

const typeLabel = (type) => ({
	single: '单选题',
	multiple: '多选题',
	judge: '判断题',
	fill: '填空题',
	subjective: '解答题',
	generated: '个性化题集',
	postgraduate: '考研真题',
	final: '名校期末',
	special: '专项练习',
	comprehensive: '综合练习'
}[type] || '题集');
const toggleAnswer = (index) => {
	expandedAnswers.value = expandedAnswers.value.includes(index)
		? expandedAnswers.value.filter(item => item !== index)
		: [...expandedAnswers.value, index];
};
const isAnswerExpanded = (index) => expandedAnswers.value.includes(index);
const applyRevisionSuggestion = (suggestion) => {
	const current = revisionText.value.trim();
	revisionText.value = (current ? current + '；' + suggestion : suggestion).slice(0, 160);
};
const questionKnowledgeText = (question) => {
	const points = Array.isArray(question?.knowledgePoints) ? question.knowledgePoints.filter(Boolean) : [];
	return points.slice(0, 2).join(' · ') || '知识点练习';
};
const optionLabel = (option) => {
	const match = String(option || '').trim().match(/^([A-Ha-h])\s*[.．、)]?\s*/);
	return match ? match[1].toUpperCase() : '·';
};
const optionText = (option) => String(option || '').trim().replace(/^([A-Ha-h])\s*[.．、)]?\s*/, '') || String(option || '');
const compactText = (value) => String(value ?? '')
	.replace(/[\s\u00a0\u3000]+/g, ' ')
	.trim();

const displayOptions = (question) => {
	const options = Array.isArray(question?.options) ? question.options : [];
	return options.map(option => compactText(option)).filter(Boolean);
};

const displayImages = (question) => {
	const images = Array.isArray(question?.imageUrls) ? question.imageUrls : [];
	const raws = images
		.map(image => String(image ?? '').trim())
		.filter((image) => {
			const lower = image.toLowerCase();
			if (!image || ['null', 'undefined', '[]', '{}', '[object object]'].includes(lower)) return false;
			return /^(https?:|data:image|blob:|file:|wxfile:|_doc\/|\/|\.\/|\.\.\/)/i.test(image);
		});
	// 私人题集图片需要带 Token 读取（D3）：先触发解析，已解析好的直接使用。
	hydrateQuestionImages(raws);
	return raws
		.map(raw => questionImageSrc(raw) || (isProtectedQuestionImage(raw) ? '' : buildQuestionImageUrl(raw)))
		.filter(Boolean);
};

const previewQuestionImages = (question, imageIndex = 0) => {
	const urls = displayImages(question);
	if (!urls.length) return;
	const currentIndex = Math.min(Math.max(Number(imageIndex) || 0, 0), urls.length - 1);
	uni.previewImage({
		urls,
		current: urls[currentIndex]
	});
};

const displayStem = (question) => {
	let text = compactText(question?.stem);
	const options = displayOptions(question);
	if (!text || !options.length) return text;

	const firstOption = options[0].replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
	text = text.replace(new RegExp(`\\s*${firstOption}[\\s\\S]*$`), '').trim();
	const firstLabel = options[0].match(/^([A-Ha-h])\s*[.．、]/)?.[1];
	if (firstLabel) {
		text = text.replace(new RegExp(`\\s*${firstLabel}\\s*[.．、][\\s\\S]*$`, 'i'), '').trim();
	}
	return text || compactText(question?.stem);
};

const goBack = () => {
	const pages = getCurrentPages();
	if (pages.length > 1) {
		uni.navigateBack();
		return;
	}
	uni.switchTab({
		url: '/pages/library/library',
		fail: () => uni.reLaunch({ url: '/pages/library/library' })
	});
};

onUnload(() => {
	// #ifdef H5
	closeFilePreview();
	// #endif
});
</script>

<style lang="scss" scoped>
.page-container { min-height: 100vh; background: $a3-bg-page; }
.top-bar { padding: calc(28rpx + var(--status-bar-height)) 28rpx 18rpx; display: flex; align-items: center; justify-content: space-between; background: rgba(250,250,250,.96); position: sticky; top: 0; z-index: 10; }
.back { width: 64rpx; height: 64rpx; display: flex; align-items: center; justify-content: center; }
.ghost { opacity: 0; }
.title { font-size: 32rpx; font-weight: 700; color: $a3-text-main; }
.content { padding: 18rpx 28rpx 104rpx; }
.hero, .question-card { background: #fff; border-radius: 20rpx; box-shadow: $a3-shadow-card; padding: 24rpx; margin-bottom: 18rpx; }
.state-card { min-height: 280rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 18rpx; text-align: center; }
.set-title { font-size: 36rpx; font-weight: 700; color: $a3-text-main; line-height: 1.32; display: block; }
.set-meta, .summary { margin-top: 10rpx; font-size: 24rpx; color: $a3-text-sub; line-height: 1.48; display: block; }
.summary { display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
.tag-row { display: flex; flex-wrap: wrap; gap: 8rpx; margin-top: 14rpx; }
.tag-row.compact { max-height: 90rpx; overflow: hidden; align-content: flex-start; }
.tag, .q-type { border-radius: 999rpx; background: #f3f4f6; color: $a3-text-muted; font-size: 22rpx; padding: 6rpx 14rpx; }
.tag-row.compact .tag { height: 40rpx; box-sizing: border-box; display: inline-block; max-width: 100%; line-height: 28rpx; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.tag.more { background: #1a1a1a; color: #fff; }
.tag.draft { background: #eaf7ef; color: #216e39; }
.draft-actions { background: #fff; border-radius: 20rpx; box-shadow: $a3-shadow-card; padding: 24rpx; margin-bottom: 18rpx; }
.draft-action-title { font-size: 28rpx; font-weight: 700; color: #1a1a1a; display: block; }
.draft-action-desc { margin-top: 8rpx; font-size: 24rpx; color: $a3-text-sub; line-height: 1.5; display: block; }
.revision-input { margin-top: 18rpx; width: 100%; min-height: 82rpx; box-sizing: border-box; padding: 20rpx; border-radius: 16rpx; background: #f7f8fa; font-size: 26rpx; color: #1a1a1a; }
.action-row { display: flex; gap: 16rpx; margin-bottom: 16rpx; }
.light-button, .dark-button { flex: 1; height: 76rpx; border-radius: 16rpx; display: flex; align-items: center; justify-content: center; font-size: 26rpx; font-weight: 700; }
.light-button { background: #fff; color: #1a1a1a; border: 1rpx solid $a3-border; }
.light-button.collected { background: #fff3c4; color: #9a6500; border-color: #fff3c4; }
.light-button.disabled, .dark-button.disabled { opacity: .55; }
.dark-button { background: #1a1a1a; color: #fff; }
.q-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 14rpx; }
.q-index { font-size: 28rpx; font-weight: 700; color: #1a1a1a; }
.stem { font-size: 28rpx; color: #222; line-height: 1.58; display: block; }
.q-image { width: 100%; margin-top: 16rpx; border-radius: 16rpx; cursor: zoom-in; transition: opacity .15s ease; }
.q-image:active { opacity: .82; }
.option-list { margin-top: 14rpx; display: flex; flex-direction: column; gap: 10rpx; }
.option { padding: 16rpx; border-radius: 16rpx; background: #f7f7f7; font-size: 26rpx; color: #333; }
.answer-box { margin-top: 14rpx; padding: 18rpx; border-radius: 16rpx; background: #f8fafc; }
.answer-title { font-size: 24rpx; font-weight: 700; color: #1a1a1a; display: block; margin-bottom: 8rpx; }
.answer-text { font-size: 26rpx; color: #4f5967; line-height: 1.6; display: block; }
.file-preview-mask { position: fixed; z-index: 1000; inset: 0; padding: max(20rpx, env(safe-area-inset-top)) 20rpx max(20rpx, env(safe-area-inset-bottom)); box-sizing: border-box; background: rgba(12,16,22,.72); }
.file-preview-panel { width: 100%; height: 100%; overflow: hidden; display: flex; flex-direction: column; border-radius: 20rpx; background: #fff; box-shadow: 0 20rpx 80rpx rgba(0,0,0,.3); }
.file-preview-header { flex-shrink: 0; min-height: 88rpx; padding: 14rpx 20rpx; display: flex; align-items: center; gap: 20rpx; box-sizing: border-box; border-bottom: 1rpx solid #e7e9ed; }
.file-preview-name { flex: 1; min-width: 0; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; font-size: 26rpx; font-weight: 700; color: #20242a; }
.file-preview-actions { display: flex; align-items: center; gap: 12rpx; }
.file-preview-action, .file-preview-close { padding: 12rpx 20rpx; border-radius: 12rpx; font-size: 22rpx; font-weight: 700; }
.file-preview-action { background: #1a1a1a; color: #fff; }
.file-preview-action.secondary { background: #e8edf3; color: #2e3742; }
.file-preview-close { background: #f0f2f5; color: #333; }
.file-preview-body { flex: 1; min-height: 0; overflow: auto; background: #eef0f3; -webkit-overflow-scrolling: touch; }
.file-preview-frame { width: 100%; height: 100%; display: block; border: 0; background: #fff; }
.file-preview-image { width: 100%; display: block; }
.file-preview-text-scroll { width: 100%; height: 100%; background: #fff; }
.file-preview-markdown { min-height: 100%; padding: 30rpx 34rpx 60rpx; box-sizing: border-box; color: #20242a; }
.file-preview-plain { display: block; min-height: 100%; padding: 30rpx 34rpx 60rpx; box-sizing: border-box; white-space: pre-wrap; word-break: break-word; font-size: 26rpx; line-height: 1.7; color: #20242a; }
.file-preview-unsupported { min-height: 100%; padding: 40rpx; box-sizing: border-box; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 20rpx; text-align: center; color: #48505b; font-size: 28rpx; }
.file-preview-tip { max-width: 560rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.6; }

/* 题库子页视觉升级：延续首页的分时背景、柔和浮层与墨色主操作。 */
.page-container {
	position: relative;
	isolation: isolate;
	overflow-x: hidden;
	background: transparent !important;
}
.top-bar {
	position: sticky;
	top: 0;
	z-index: 20;
	padding: calc(20rpx + var(--status-bar-height)) 28rpx 16rpx;
	border-bottom: 1rpx solid rgba(74,88,110,.07);
	background: rgba(247,249,251,.72);
	backdrop-filter: blur(24rpx);
}
.top-bar::after { content: ''; width: 70rpx; height: 70rpx; flex-shrink: 0; }
.back {
	width: 70rpx;
	height: 70rpx;
	border: 1rpx solid rgba(73,87,108,.09);
	border-radius: 20rpx;
	background: rgba(255,255,255,.78);
	box-shadow: 0 8rpx 22rpx rgba(38,49,68,.05);
}
.top-title-wrap { flex: 1; min-width: 0; text-align: center; }
.title { display: block; color: #202833; font-size: 30rpx; font-weight: 700; }
.content { padding: 22rpx 30rpx 120rpx; }
.hero, .question-card, .draft-actions {
	border: 1rpx solid rgba(70,85,108,.08);
	border-radius: 28rpx;
	background: rgba(255,255,255,.9);
	box-shadow: 0 16rpx 46rpx rgba(36,49,72,.06);
	backdrop-filter: blur(18rpx);
}
.hero { padding: 28rpx; margin-bottom: 20rpx; }
.empty-set-card {
	min-height: 390rpx;
	padding: 48rpx 32rpx;
	margin-bottom: 20rpx;
	box-sizing: border-box;
	border: 1rpx solid rgba(70,85,108,.08);
	border-radius: 28rpx;
	background: rgba(255,255,255,.88);
	box-shadow: 0 16rpx 46rpx rgba(36,49,72,.06);
	display: flex;
	flex-direction: column;
	align-items: center;
	justify-content: center;
	text-align: center;
}
.empty-set-icon { width: 86rpx; height: 86rpx; border-radius: 28rpx; display: flex; align-items: center; justify-content: center; background: #edf2f7; }
.empty-set-title { margin-top: 23rpx; color: #283241; font-size: 30rpx; font-weight: 700; }
.empty-set-desc { max-width: 540rpx; margin-top: 10rpx; color: #7e8999; font-size: 22rpx; line-height: 1.6; }
.empty-set-action { height: 76rpx; margin-top: 25rpx; padding: 0 27rpx; border-radius: 20rpx; display: flex; align-items: center; gap: 8rpx; color: #fff; font-size: 22rpx; font-weight: 700; background: #2d394a; box-shadow: 0 10rpx 24rpx rgba(42,55,74,.16); }
.hero-head { display: flex; align-items: flex-start; gap: 20rpx; }
.hero-icon {
	width: 78rpx;
	height: 78rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 20rpx;
	background: #e8effa;
}
.hero-icon.auto {
	background: linear-gradient(145deg, #3f536f, #6b8ab5);
	box-shadow: 0 10rpx 25rpx rgba(49,68,94,.18);
}
.hero-icon.type-postgraduate { background: #fff0ed; }
.hero-icon.type-final { background: #fff5df; }
.hero-icon.type-special { background: #e8f7f2; }
.hero-icon.type-comprehensive { background: #eeeefe; }
.hero-icon.type-video { background: #e8f7f2; }
.hero-icon-image { width: 62rpx; height: 62rpx; }
.hero-copy { flex: 1; min-width: 0; }
.hero-badges { display: flex; flex-wrap: wrap; gap: 8rpx; margin-bottom: 8rpx; }
.hero-badge {
	padding: 6rpx 12rpx;
	border-radius: 999rpx;
	background: #eef1f5;
	color: #667085;
	font-size: 20rpx;
	font-weight: 700;
}
.hero-badge.draft { background: #e6f4ec; color: #34705b; }
.hero-badge.auto { background: #e8effb; color: #45628f; }
.set-title { color: #1e2631; font-size: 36rpx; font-weight: 700; line-height: 1.38; }
.hero-meta-grid {
	display: grid;
	grid-template-columns: 1fr 1fr 2fr;
	margin-top: 25rpx;
	padding: 18rpx 0;
	border-top: 1rpx solid rgba(76,90,110,.08);
	border-bottom: 1rpx solid rgba(76,90,110,.08);
}
.hero-meta-item { min-width: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 0 12rpx; }
.hero-meta-item + .hero-meta-item { border-left: 1rpx solid rgba(76,90,110,.09); }
.hero-meta-value { color: #283241; font-size: 30rpx; font-weight: 700; line-height: 1.25; }
.hero-meta-value.small { max-width: 100%; overflow: hidden; font-size: 22rpx; text-overflow: ellipsis; white-space: nowrap; }
.hero-meta-label { margin-top: 4rpx; color: #8a929f; font-size: 20rpx; }
.summary {
	margin-top: 19rpx;
	color: #6f7988;
	font-size: 24rpx;
	line-height: 1.58;
	word-break: break-word;
}
.summary:not(.expanded) {
	display: -webkit-box;
	-webkit-box-orient: vertical;
	-webkit-line-clamp: 4;
	overflow: hidden;
}
.summary.expanded { display: block; }
.summary-toggle {
	width: fit-content;
	margin-top: 9rpx;
	display: flex;
	align-items: center;
	gap: 6rpx;
	color: #7d8795;
	font-size: 22rpx;
	font-weight: 700;
}
.source-summary {
	display: flex;
	flex-wrap: wrap;
	gap: 9rpx;
	margin-top: 17rpx;
	padding: 15rpx;
	border-radius: 20rpx;
	background: linear-gradient(100deg, #edf3fb, #eff6f1);
}
.source-summary-item {
	display: flex;
	align-items: center;
	gap: 6rpx;
	padding: 7rpx 11rpx;
	border-radius: 999rpx;
	background: rgba(255,255,255,.7);
	color: #5f6c7f;
	font-size: 20rpx;
}
.tag-row { margin-top: 17rpx; gap: 9rpx; }
.tag-row.compact { max-height: none; overflow: visible; }
.tag {
	height: auto;
	max-width: 280rpx;
	padding: 8rpx 14rpx;
	overflow: hidden;
	border-radius: 999rpx;
	background: #eff2f5;
	color: #606b79;
	font-size: 20rpx;
	line-height: 1.25;
	text-overflow: ellipsis;
	white-space: nowrap;
}
.tag.more { background: #334154; color: #fff; }

.draft-actions { padding: 27rpx; margin-bottom: 20rpx; }
.draft-action-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16rpx; }
.draft-action-title { color: #202833; font-size: 30rpx; font-weight: 700; }
.draft-action-desc { max-width: 490rpx; color: #8a93a3; font-size: 22rpx; line-height: 1.48; }
.suggestion-scroll { width: 100%; margin-top: 19rpx; white-space: nowrap; }
.suggestion-list { display: inline-flex; gap: 9rpx; padding: 2rpx 2rpx 7rpx; }
.suggestion-chip {
	height: 53rpx;
	padding: 0 17rpx;
	display: flex;
	align-items: center;
	border: 1rpx solid rgba(74,89,111,.1);
	border-radius: 999rpx;
	background: #f0f3f6;
	color: #647083;
	font-size: 22rpx;
}
.revision-wrap { position: relative; margin-top: 13rpx; }
.revision-input {
	min-height: 82rpx;
	margin: 0;
	padding: 19rpx 20rpx 42rpx;
	border: 2rpx solid transparent;
	border-radius: 20rpx;
	background: #f0f2f5;
	color: #27303c;
	font-size: 24rpx;
	line-height: 1.55;
}
.revision-input:focus { border-color: #6c83a8; background: #fff; }
.revision-count { position: absolute; right: 17rpx; bottom: 13rpx; color: #9aa1ab; font-size: 20rpx; }
.draft-actions .action-row { margin: 16rpx 0 0; }
.light-button, .dark-button {
	height: 82rpx;
	gap: 8rpx;
	border-radius: 20rpx;
	font-size: 24rpx;
}
.light-button { border: 0; background: #e9edf3; color: #435675; }
.dark-button { background: #1a1a1a; box-shadow: 0 12rpx 28rpx rgba(39,50,67,.18); }
.dark-button-pressed { transform: scale(.975); opacity: .9; }
.button-pressed { transform: scale(.96); opacity: .84; }

.question-card { padding: 27rpx; margin-bottom: 19rpx; }
.q-head { justify-content: flex-start; gap: 13rpx; margin-bottom: 19rpx; }
.q-number {
	width: 58rpx;
	height: 58rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 20rpx;
	background: #293648;
	color: #fff;
	font-size: 22rpx;
	font-weight: 700;
	letter-spacing: 1rpx;
}
.q-heading-copy { flex: 1; min-width: 0; }
.q-index { color: #222b37; font-size: 26rpx; font-weight: 700; }
.q-knowledge { display: block; max-width: 360rpx; margin-top: 3rpx; overflow: hidden; color: #8a93a3; font-size: 20rpx; text-overflow: ellipsis; white-space: nowrap; }
.q-type { flex-shrink: 0; padding: 7rpx 13rpx; background: #edf1f6; color: #59677b; font-size: 20rpx; font-weight: 700; }
.stem { color: #252d38; font-size: 28rpx; line-height: 1.67; }
.q-image { border: 1rpx solid rgba(75,88,108,.08); border-radius: 20rpx; }
.option-list { gap: 11rpx; margin-top: 18rpx; }
.option {
	display: flex;
	align-items: flex-start;
	gap: 13rpx;
	padding: 16rpx 17rpx;
	border: 1rpx solid rgba(76,90,111,.07);
	border-radius: 16rpx;
	background: #f5f7f9;
}
.option-label {
	width: 40rpx;
	height: 40rpx;
	flex-shrink: 0;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 12rpx;
	background: #e4e9f0;
	color: #4b586b;
	font-size: 20rpx;
	font-weight: 700;
}
.option-text { flex: 1; padding-top: 3rpx; color: #3c4654; font-size: 24rpx; line-height: 1.5; }
.answer-toggle {
	display: flex;
	align-items: center;
	justify-content: space-between;
	margin-top: 20rpx;
	padding: 17rpx 18rpx;
	border-radius: 20rpx;
	background: linear-gradient(100deg, #edf2f8, #f1f5f1);
}
.answer-toggle-title { display: block; color: #42536c; font-size: 22rpx; font-weight: 700; }
.answer-toggle-hint { display: block; margin-top: 3rpx; color: #89919d; font-size: 20rpx; }
.toggle-icon {
	width: 48rpx;
	height: 48rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	border-radius: 16rpx;
	background: rgba(255,255,255,.72);
	transition: transform .2s ease;
}
.toggle-icon.expanded { transform: rotate(180deg); }
.answer-content { animation: answer-in .2s ease both; }
@keyframes answer-in { from { opacity: 0; transform: translateY(-8rpx); } }
.answer-box { margin-top: 13rpx; padding: 19rpx; border-radius: 20rpx; background: #f5f7f9; }
.answer-box.correct-answer { background: #eef7f2; }
.answer-title-row { display: flex; align-items: center; gap: 9rpx; margin-bottom: 8rpx; }
.answer-dot { width: 10rpx; height: 10rpx; border-radius: 50%; background: #4c9a78; }
.answer-dot.analysis { background: #5576aa; }
.answer-title { margin: 0; color: #303b49; font-size: 22rpx; }
.answer-text { color: #536071; font-size: 24rpx; line-height: 1.62; }
.bottom-spacer { height: 130rpx; }

.bottom-action-bar {
	position: fixed;
	z-index: 100;
	right: 20rpx;
	bottom: calc(18rpx + env(safe-area-inset-bottom));
	left: 20rpx;
	display: flex;
	align-items: center;
	gap: 14rpx;
	padding: 13rpx;
	border: 1rpx solid rgba(255,255,255,.8);
	border-radius: 24rpx;
	background: rgba(255,255,255,.9);
	box-shadow: 0 18rpx 55rpx rgba(25,36,54,.18);
	backdrop-filter: blur(24rpx);
}
.bottom-tools { flex: 1; display: flex; align-items: center; justify-content: space-around; min-width: 0; }
.bottom-tool {
	min-width: 80rpx;
	display: flex;
	flex-direction: column;
	align-items: center;
	gap: 4rpx;
	color: #657080;
	font-size: 20rpx;
}
.bottom-tool.collected { color: #9a6500; }
.practice-button {
	height: 78rpx;
	min-width: 210rpx;
	padding: 0 24rpx;
	display: flex;
	align-items: center;
	justify-content: center;
	gap: 9rpx;
	border-radius: 20rpx;
	background: #1a1a1a;
	box-shadow: 0 10rpx 27rpx rgba(39,50,67,.18);
	color: #fff;
	font-size: 24rpx;
	font-weight: 700;
}

.file-preview-mask { background: rgba(15,21,31,.72); backdrop-filter: blur(8rpx); }
.file-preview-panel { border-radius: 24rpx; }
.file-preview-header { flex-wrap: wrap; }
.file-preview-actions { flex-wrap: wrap; justify-content: flex-end; }

.hero-badge, .hero-meta-label, .revision-count,
.q-knowledge, .q-type, .answer-toggle-hint, .bottom-tool { font-size: 20rpx; }

@media (prefers-reduced-motion: reduce) {
	.toggle-icon, .answer-content, .bottom-action-bar { animation: none; transition: none; }
}

/* 电脑与平板：内容列居中，吸顶栏与底部操作区对齐到内容列 */
.content { @include a3-desktop(880px); }
.top-bar { @include a3-desktop-inset(880px); }
.bottom-action-bar { @include a3-desktop-fixed(920px); }
</style>
