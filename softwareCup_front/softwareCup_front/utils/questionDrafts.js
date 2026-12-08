const STORAGE_KEY_PREFIX = 'a3_question_set_drafts';
const MAX_DRAFTS = 20;

const storageKey = () => {
	const userId = uni.getStorageSync('userId') || 'anonymous';
	return `${STORAGE_KEY_PREFIX}:${userId}`;
};

const readDrafts = () => {
	try {
		const drafts = uni.getStorageSync(storageKey());
		return Array.isArray(drafts) ? drafts : [];
	} catch (error) {
		return [];
	}
};

const writeDrafts = (drafts) => {
	uni.setStorageSync(storageKey(), (Array.isArray(drafts) ? drafts : []).slice(0, MAX_DRAFTS));
};

const buildDraftId = () => `DRAFT_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;

export const listQuestionDrafts = () => readDrafts()
	.filter(item => !item.imported)
	.sort((left, right) => Number(right.updatedAt || 0) - Number(left.updatedAt || 0));

export const getQuestionDraft = (draftId) => readDrafts().find(item => item.draftId === draftId && !item.imported) || null;

export const createQuestionDraft = (form) => {
	const now = Date.now();
	const isAuto = form.mode === 'auto';
	const sourceSummary = form.sourceSummary && typeof form.sourceSummary === 'object'
		? { ...form.sourceSummary }
		: null;
	const draft = {
		draftId: buildDraftId(),
		status: 'generating',
		viewed: false,
		imported: false,
		form: { ...form },
		mode: isAuto ? 'auto' : 'manual',
		title: form.title || (isAuto ? '近 5 天学习智能组卷' : `${form.knowledgePoint || '个性化'}题集`),
		courseName: form.courseName || '计算机网络',
		knowledgePoint: form.knowledgePoint || '',
		questionType: form.questionType || (isAuto ? 'mixed' : 'single'),
		questionCount: Number(form.count) || 0,
		questions: [],
		knowledgePoints: form.knowledgePoint ? [form.knowledgePoint] : [],
		sourceSummary,
		summary: isAuto
			? '正在分析近 5 天的学习笔记与错题，并按知识覆盖智能组卷。'
			: '大模型正在根据填写内容生成草稿。',
		createdAt: now,
		updatedAt: now
	};
	writeDrafts([draft, ...readDrafts()]);
	return draft;
};

export const updateQuestionDraft = (draftId, patch) => {
	let updated = null;
	const now = Date.now();
	const drafts = readDrafts().map((draft) => {
		if (draft.draftId !== draftId) return draft;
		updated = { ...draft, ...patch, updatedAt: now };
		return updated;
	});
	writeDrafts(drafts);
	return updated;
};

export const completeQuestionDraft = (draftId, preview) => {
	const questions = (Array.isArray(preview?.questions) ? preview.questions : []).map((question) => ({
		...question,
		questionType: question?.questionType || question?.type || 'single',
		type: question?.type || question?.questionType || 'single'
	}));
	const previewKnowledgePoints = Array.isArray(preview?.knowledgePoints)
		? preview.knowledgePoints
		: [];
	const questionKnowledgePoints = questions.reduce((points, question) => {
		if (Array.isArray(question?.knowledgePoints)) points.push(...question.knowledgePoints);
		if (question?.knowledgePoint) points.push(question.knowledgePoint);
		return points;
	}, []);
	const knowledgePoints = [...new Set([
		...previewKnowledgePoints,
		...(preview?.knowledgePoint ? [preview.knowledgePoint] : []),
		...questionKnowledgePoints
	].map(point => String(point || '').trim()).filter(Boolean))];
	const currentDraft = getQuestionDraft(draftId);
	const isAuto = preview?.mode === 'auto' || currentDraft?.mode === 'auto';
	const previewSourceSummary = preview?.sourceSummary && typeof preview.sourceSummary === 'object'
		? preview.sourceSummary
		: null;
	const sourceContext = preview?.sourceContext && typeof preview.sourceContext === 'object'
		? preview.sourceContext
		: null;
	return updateQuestionDraft(draftId, {
		...preview,
		mode: isAuto ? 'auto' : (currentDraft?.mode || 'manual'),
		status: 'ready',
		viewed: false,
		imported: false,
		sourceName: 'DeepSeek-R1',
		setType: 'generated',
		questionCount: questions.length || preview?.count || 0,
		knowledgePoints,
		sourceSummary: previewSourceSummary || sourceContext || currentDraft?.sourceSummary || null,
		typeDistribution: preview?.typeDistribution || null,
		summary: preview?.summary || (isAuto
			? '根据近 5 天学习笔记与错题中的知识覆盖自动生成。'
			: '根据用户填写的科目、知识点和题型要求生成的个性化资源。'),
		questions
	});
};

export const markQuestionDraftViewed = (draftId) => updateQuestionDraft(draftId, { viewed: true });

export const markQuestionDraftGenerating = (draftId, patch = {}) => updateQuestionDraft(draftId, {
	...patch,
	status: 'generating',
	viewed: true,
	summary: patch.summary || '大模型正在根据修改建议重新生成草稿。'
});

export const removeQuestionDraft = (draftId) => {
	writeDrafts(readDrafts().filter(item => item.draftId !== draftId));
};

export const deleteQuestionDraft = (draftId) => {
	writeDrafts(readDrafts().filter(item => item.draftId !== draftId));
};
