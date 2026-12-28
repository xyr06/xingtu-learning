<template>
	<view class="page-container a3-state-page">
		<view class="hero-card">
			<view class="hero-accent"></view>
			<view class="hero-bg one"></view>
			<view class="hero-bg two"></view>
			<view class="hero-spark"></view>
			<view class="hero-top">
				<view class="hero-icon">
					<up-icon name="edit-pen" size="24" color="#d26f4b"></up-icon>
				</view>
				<view class="hero-copy">
					<text class="hero-kicker">{{ isHistoryMode ? '复盘仓库' : displayDate }}</text>
					<text class="hero-title">{{ isHistoryMode ? '错题整理' : '记录今天的错题' }}</text>
					<text class="hero-desc">
						{{ isHistoryMode ? '按日期回看易错点、题目和解析，把错误变成下一次的提醒。' : '把错误原因、题目和正确思路放在一起，方便之后集中复盘。' }}
					</text>
				</view>
			</view>
			<view class="stat-row">
				<view class="stat-item">
					<view class="stat-icon"><up-icon name="edit-pen" size="15" color="#cf6946"></up-icon></view>
					<view class="stat-copy">
						<text class="stat-value">{{ allMistakes.length }}</text>
						<text class="stat-label">道错题</text>
					</view>
				</view>
				<view class="stat-item">
					<view class="stat-icon is-review"><up-icon name="reload" size="15" color="#b67a32"></up-icon></view>
					<view class="stat-copy">
						<text class="stat-value">{{ totalReviewCount }}</text>
						<text class="stat-label">次复盘</text>
					</view>
				</view>
			</view>
		</view>

		<view v-if="filterProjectId || currentMistakes.length" class="project-filter-bar">
			<text class="project-filter-text">
				{{ filterProjectId ? `当前按项目筛选：${filterProjectTitle || filterProjectId}` : `共 ${currentMistakes.length} 道错题` }}
			</text>
			<view class="project-filter-actions">
				<text v-if="currentMistakes.length" class="project-filter-clear" @click="exportMistakes('markdown')">{{ exportingMistakes === 'markdown' ? '导出中…' : '导出 MD' }}</text>
				<text v-if="currentMistakes.length && !isMockMode" class="project-filter-clear" @click="exportMistakes('pdf')">{{ exportingMistakes === 'pdf' ? '导出中…' : '导出 PDF' }}</text>
				<text v-if="filterProjectId" class="project-filter-clear" @click="clearProjectFilter">查看全部</text>
			</view>
		</view>

		<view v-if="exportNotice" class="export-notice-banner" :class="{ 'is-error': exportNotice.level === 'error' }">
			<text class="export-notice-title">{{ exportNotice.title }}</text>
			<text class="export-notice-desc">{{ exportNotice.message }}</text>
			<view class="export-notice-actions">
				<text v-if="exportNotice.offerMarkdown" class="export-notice-btn primary" @click="exportMistakes('markdown')">导出完整 Markdown</text>
				<text v-if="exportNotice.offerRetryPdf" class="export-notice-btn" @click="exportMistakes('pdf')">重试导出 PDF</text>
				<text class="export-notice-btn ghost" @click="exportNotice = null">知道了</text>
			</view>
		</view>

		<view v-if="!isHistoryMode" class="history-link" @click="goToHistory">
			<text>查看历史错题</text>
			<up-icon name="arrow-right" size="14" color="#8c6f62"></up-icon>
		</view>

		<view v-if="!isHistoryMode && currentMistakes.length" class="create-entry" hover-class="entry-pressed" @click="goToCreate">
			<view class="create-entry-icon"><up-icon name="plus" size="18" color="#ffffff"></up-icon></view>
			<view class="create-entry-copy">
				<text class="create-entry-title">记录一道新错题</text>
				<text class="create-entry-desc">趁记忆清晰，写下错误原因和正确思路</text>
			</view>
			<up-icon name="arrow-right" size="15" color="#8d786d"></up-icon>
		</view>

		<view v-if="currentMistakes.length" class="mistake-list">
			<view v-for="group in mistakeGroups" :key="group.date" class="date-group">
				<view class="date-line">
					<view class="date-heading">
						<view class="date-marker"><view class="date-marker-core"></view></view>
						<text class="date-title">{{ group.displayDate }}</text>
					</view>
					<text class="date-count">{{ group.items.length }} 题</text>
				</view>
				<view v-for="item in group.items" :key="item.id" class="mistake-card">
					<view class="card-accent"></view>
					<view class="mistake-head">
						<view class="mistake-meta">
							<text class="knowledge-tag">{{ item.knowledgePoint }}</text>
							<view class="mistake-time-row">
								<up-icon name="clock" size="12" color="#a2a9b4"></up-icon>
								<text class="mistake-time">{{ item.time || '未记录时间' }}</text>
							</view>
						</view>
						<view class="mistake-review">
							<view class="mistake-badge" :class="{ disabled: reviewingIds.has(item.id) }"
								hover-class="mistake-badge-pressed" @click="reviewMistake(item)">
								{{ reviewingIds.has(item.id) ? '记录中' : '复盘' }}
							</view>
							<text class="review-count">已复盘 {{ item.reviewCount }} 次</text>
						</view>
					</view>
					<view class="mistake-block">
						<view class="block-heading"><view class="block-dot"></view><text class="block-label">题目</text></view>
						<text class="block-text">{{ item.question }}</text>
					</view>
					<view class="mistake-block answer">
						<view class="block-heading"><view class="block-dot"></view><text class="block-label">答案</text></view>
						<text class="block-text">{{ item.answer || '暂无答案' }}</text>
					</view>
					<view class="mistake-block analysis">
						<view class="block-heading"><view class="block-dot"></view><text class="block-label">解析</text></view>
						<text class="block-text">{{ item.analysis }}</text>
					</view>
					<view class="mistake-block weak">
						<view class="block-heading"><view class="block-dot"></view><text class="block-label">易错点</text></view>
						<text class="block-text">{{ item.errorPoint }}</text>
					</view>
					<view v-if="item.images.length" class="image-grid">
						<image v-for="(image, index) in item.images" :key="image" class="mistake-image"
							:src="image" mode="aspectFill" @click="previewImages(item.images, index)" />
					</view>
				</view>
			</view>
		</view>

		<view v-else class="empty-card" :class="{ 'a3-full-page-state': isHistoryMode, actionable: !isHistoryMode }"
			hover-class="empty-card-pressed" @click="!isHistoryMode && goToCreate()">
			<view class="empty-icon">
				<up-icon name="checkmark-circle" size="30" color="#58ad84"></up-icon>
			</view>
			<text class="empty-title">{{ isHistoryMode ? '还没有历史错题' : '今日还没有错题' }}</text>
			<text class="empty-desc">{{ isHistoryMode ? '从每日记录进入某一天，就可以开始整理错题。' : '遇到值得复盘的题目时，再把它认真留下。' }}</text>
			<view v-if="!isHistoryMode" class="empty-action">
				<text>去记录今日错题</text><up-icon name="arrow-right" size="14" color="#ffffff"></up-icon>
			</view>
		</view>
	</view>
</template>

<script setup>
	import {
		computed,
		reactive,
		ref
	} from 'vue';
	import {
		onLoad,
		onShow,
		onUnload
	} from '@dcloudio/uni-app';
	import {
		createMistakeRecordApi,
		createStudyNoteApi,
		deleteStudyNoteApi,
		getMistakeRecordsApi,
		reviewMistakeRecordApi,
		uploadLearningImageApi
	} from '@/api/learning-record.js';
	import { exportMistakesFile, exportNoteFile } from '@/api/v2/index.js';
	import request, { BASE_URL } from '@/api/request.js';
	import { isDevMockMode } from '@/utils/dataSource.js';
	import { onAccountScopeReset } from '@/utils/accountScope.js';
	import {
		MISTAKE_NOTE_CREATE_LIMIT,
		MISTAKE_NOTE_PATCH_LIMIT,
		buildMistakesMarkdownDocument,
		planLegacyNotePdfFallback,
		sanitizeExportFileName
	} from '@/utils/mistakeExport.js';

	const date = ref('');
	const displayDate = ref('全部历史');
	const dailyPlanId = ref('');
	const filterProjectId = ref('');
	const filterProjectTitle = ref('');
	const isMockMode = ref(false);
	const allMistakes = ref([]);

	const SAMPLE_PROJECT_MISTAKES = [
		{
			id: 'mock-m-1',
			date: '2026-12-14',
			time: '20:18',
			knowledgePoint: 'OLS 基本假设 · 异方差对无偏性的影响（示例）',
			question: '当多元线性回归模型存在异方差（误差项方差随 X 变化）但仍满足零条件均值假设时，OLS 估计量是否仍然无偏？',
			answer: '仍然无偏、一致，但不再有效（不再满足 BLUE），且常规标准误与 t 检验失效。',
			analysis: '无偏性仅依赖线性模型、随机抽样、无完全共线性与零条件均值 E(ε|X)=0；同方差性影响的是方差最小性（有效性）与标准误计算。',
			errorPoint: '容易把“不再 BLUE / t 检验失效”误记为“估计量有偏”。',
			reviewCount: 1,
			images: []
		},
		{
			id: 'mock-m-2',
			date: '2026-12-14',
			time: '20:35',
			knowledgePoint: '偏回归系数 · 控制变量前提（示例）',
			question: '在肯德基选址回归（P40）中，如何规范解读 N 的系数 −9074.674？',
			answer: '在保持周边居住人口 P 和居民平均收入 I 不变的条件下，周边直接竞争对手数量 N 每增加 1 家，餐厅预测销售额平均减少 9074.674 个单位。',
			analysis: '多元回归系数描述的是控制其他解释变量后的条件平均关联，不可省略“保持其他变量不变”前提，也不应直接表述为必然因果。',
			errorPoint: '作答时遗漏了控制变量前提（P 与 I 保持不变）。',
			reviewCount: 0,
			images: []
		}
	];
	const saving = ref(false);
	const uploading = ref(false);
	const reviewingIds = reactive(new Set());
	const form = reactive({
		knowledgePoint: '',
		errorPoint: '',
		question: '',
		answer: '',
		analysis: '',
		images: []
	});
	let mistakesRequest = null;
	let lastLoadAt = 0;
	const LOAD_DEDUP_MS = 1500;

	const isHistoryMode = computed(() => !date.value);
	const currentMistakes = computed(() => {
		if (isHistoryMode.value) return allMistakes.value;
		return allMistakes.value.filter(item => item.date === date.value);
	});
	const totalReviewCount = computed(() => allMistakes.value.reduce(
		(total, item) => total + Math.max(0, Number(item.reviewCount) || 0),
		0
	));
	const mistakeGroups = computed(() => {
		const groups = [];
		currentMistakes.value.forEach(item => {
			let group = groups.find(groupItem => groupItem.date === item.date);
			if (!group) {
				group = {
					date: item.date,
					displayDate: formatChineseDate(item.date),
					items: []
				};
				groups.push(group);
			}
			group.items.push(item);
		});
		return groups;
	});

	onLoad((options = {}) => {
		date.value = options.date || '';
		dailyPlanId.value = options.dailyPlanId || '';
		filterProjectId.value = safeDecode(options.projectId || '');
		filterProjectTitle.value = safeDecode(options.projectTitle || '');
		isMockMode.value = isDevMockMode(options);
		displayDate.value = date.value ? formatChineseDate(date.value) : '全部历史';
		form.knowledgePoint = safeDecode(options.knowledgePoint || '');
		loadMistakes();
	});

	const clearProjectFilter = () => {
		filterProjectId.value = '';
		filterProjectTitle.value = '';
		loadMistakes({ force: true });
	};

	const exportingMistakes = ref('');
	const exportNotice = ref(null);
	let exportEpoch = 0;

	const currentAccountKey = () => {
		try {
			return `${uni.getStorageSync('userId') || ''}:${uni.getStorageSync('token') || ''}`;
		} catch (_) {
			return '';
		}
	};

	const resetPageAccountState = () => {
		exportEpoch += 1;
		allMistakes.value = [];
		exportNotice.value = null;
		exportingMistakes.value = '';
		mistakesRequest = null;
		lastLoadAt = 0;
	};
	const unsubscribeAccountReset = onAccountScopeReset(resetPageAccountState);
	onUnload(() => {
		exportEpoch += 1;
		if (typeof unsubscribeAccountReset === 'function') unsubscribeAccountReset();
	});

	const cleanupTempNote = async (noteId, capturedToken) => {
		if (!noteId) return true;
		const tryDelete = async () => {
			if (!capturedToken || capturedToken === (uni.getStorageSync('token') || '')) {
				await deleteStudyNoteApi(noteId);
				return true;
			}
			// 若导出中途已切号，仍使用创建时的原 token 清理临时笔记，确保原账号无残留
			await new Promise((resolve, reject) => {
				uni.request({
					url: `${BASE_URL}/learning-records/notes/${encodeURIComponent(noteId)}`,
					method: 'DELETE',
					header: { Token: capturedToken },
					timeout: 10000,
					success: (res) => {
						const st = Number(res?.statusCode || 0);
						if ((st >= 200 && st < 300) || st === 404) resolve(true);
						else reject(new Error(`HTTP ${st}`));
					},
					fail: reject
				});
			});
			return true;
		};
		try {
			return await tryDelete();
		} catch (_) {
			try {
				return await tryDelete();
			} catch (__) {
				return false;
			}
		}
	};

	const deliverMarkdownText = async (markdownText, safeTitle, totalCount) => {
		if (typeof window !== 'undefined' && typeof document !== 'undefined' && typeof Blob !== 'undefined') {
			const blob = new Blob([markdownText], { type: 'text/markdown; charset=utf-8' });
			const blobUrl = URL.createObjectURL(blob);
			const a = document.createElement('a');
			a.href = blobUrl;
			a.download = `${safeTitle}.md`;
			document.body.appendChild(a);
			a.click();
			document.body.removeChild(a);
			setTimeout(() => URL.revokeObjectURL(blobUrl), 1500);
			uni.showToast({ title: `已导出完整 Markdown（共 ${totalCount} 题）`, icon: 'none' });
			return;
		}
		let savedToDoc = false;
		// #ifdef APP-PLUS
		if (typeof plus !== 'undefined' && plus.io) {
			try {
				savedToDoc = await new Promise((resolve) => {
					plus.io.resolveLocalFileSystemURL('_doc/', (docDir) => {
						docDir.getDirectory('exports', { create: true }, (exportDir) => {
							const fileName = `${safeTitle}.md`;
							exportDir.getFile(fileName, { create: true }, (fileEntry) => {
								fileEntry.createWriter((writer) => {
									writer.onwriteend = () => resolve(true);
									writer.onerror = () => resolve(false);
									writer.truncate(0);
									writer.write(markdownText);
								}, () => resolve(false));
							}, () => resolve(false));
						}, () => resolve(false));
					}, () => resolve(false));
				});
			} catch (_) {
				savedToDoc = false;
			}
		}
		// #endif
		uni.setClipboardData({
			data: markdownText,
			success: () => uni.showToast({
				title: savedToDoc ? `已导出 ${safeTitle}.md（共 ${totalCount} 题）并复制` : `已复制完整 Markdown（共 ${totalCount} 题）`,
				icon: 'none',
				duration: 2400
			})
		});
	};

	const promptFallbackToMarkdown = ({ title, message, markdownText, safeTitle, totalCount, offerRetryPdf = false }) => {
		exportNotice.value = {
			level: 'error',
			title,
			message,
			offerMarkdown: true,
			offerRetryPdf
		};
		uni.showModal({
			title,
			content: message,
			confirmText: '导出完整MD',
			cancelText: '取消',
			success: (res) => {
				if (res.confirm) {
					exportNotice.value = null;
					void deliverMarkdownText(markdownText, safeTitle, totalCount);
				}
			}
		});
	};

	const buildMistakesMarkdown = () => {
		return buildMistakesMarkdownDocument({
			mistakes: currentMistakes.value,
			filterProjectId: filterProjectId.value,
			filterProjectTitle: filterProjectTitle.value,
			date: date.value,
			exportedAt: new Date().toISOString().slice(0, 16).replace('T', ' ')
		});
	};

	const exportMistakes = async (format = 'markdown') => {
		if (exportingMistakes.value) return;
		if (!currentMistakes.value.length) {
			uni.showToast({ title: '暂无可导出的错题', icon: 'none' });
			return;
		}
		const fmt = format === 'pdf' ? 'pdf' : 'markdown';
		const exportTitle = filterProjectTitle.value ? `${filterProjectTitle.value}-错题整理` : '星图错题整理';
		const safeTitle = sanitizeExportFileName(exportTitle, 'mistake-book');
		const doc = buildMistakesMarkdown();
		const markdownText = doc.markdown;
		const totalCount = doc.totalCount;
		const recordIds = currentMistakes.value.map(item => String(item?.id || '').trim()).filter(Boolean);
		const reqEpoch = ++exportEpoch;
		const reqAccount = currentAccountKey();
		const reqToken = uni.getStorageSync('token') || '';
		const isAborted = () => reqEpoch !== exportEpoch || reqAccount !== currentAccountKey();

		exportNotice.value = null;
		exportingMistakes.value = fmt;
		try {
			if (fmt === 'markdown') {
				await deliverMarkdownText(markdownText, safeTitle, totalCount);
				return;
			}

			// 1. 优先走后端专用错题导出契约（POST /v2/mistakes/exports），不创建任何用户可见临时笔记
			try {
				const dedicatedRes = await exportMistakesFile({
					format: 'pdf',
					date: date.value || '',
					projectId: filterProjectId.value || '',
					recordIds,
					title: exportTitle,
					expectedCount: totalCount
				});
				if (isAborted()) return;
				if (dedicatedRes?.ok) {
					uni.showToast({ title: `已导出完整 PDF（共 ${totalCount} 题）`, icon: 'none' });
					return;
				}
			} catch (dedicatedErr) {
				if (isAborted()) return;
				if (dedicatedErr?.overLimit || dedicatedErr?.truncated) {
					promptFallbackToMarkdown({
						title: 'PDF 导出超出限制',
						message: dedicatedErr?.message || `当前共 ${totalCount} 道错题（${doc.charLength} 字符），超出单次 PDF 导出上限。为避免内容截断未生成残缺 PDF，可改为导出完整 Markdown。`,
						markdownText,
						safeTitle,
						totalCount,
						offerRetryPdf: false
					});
					return;
				}
				if (!dedicatedErr?.endpointUnavailable) {
					exportNotice.value = {
						level: 'error',
						title: '错题 PDF 导出失败',
						message: dedicatedErr?.message || '导出中断或网络异常，未生成残缺文件，可重试或改为导出完整 Markdown。',
						offerMarkdown: true,
						offerRetryPdf: true
					};
					uni.showToast({ title: dedicatedErr?.message || '错题 PDF 导出失败，请重试', icon: 'none' });
					return;
				}
			}

			// 2. 专用接口尚未就绪（404/405/501）：严格按字符上限判定，禁止任何静默 slice 截断
			const fallbackPlan = planLegacyNotePdfFallback(doc.charLength);
			if (!fallbackPlan.allowed) {
				promptFallbackToMarkdown({
					title: '暂无法直接导出完整 PDF',
					message: `当前共 ${totalCount} 道错题（共 ${doc.charLength} 字符），已超过临时 PDF 导出上限（${MISTAKE_NOTE_PATCH_LIMIT} 字符），且专用错题导出接口尚未就绪。为防止内容被截断，本次未新建临时笔记也未生成残缺 PDF，请改为导出完整 Markdown（包含全部 ${totalCount} 题）。`,
					markdownText,
					safeTitle,
					totalCount,
					offerRetryPdf: false
				});
				return;
			}

			const todayIso = new Date().toISOString().slice(0, 10);
			const initialContent = fallbackPlan.needsPatch
				? markdownText.slice(0, MISTAKE_NOTE_CREATE_LIMIT)
				: markdownText;
			const created = await createStudyNoteApi({
				recordDate: date.value || todayIso,
				title: exportTitle.slice(0, 96),
				content: initialContent,
				images: []
			});
			const tempNoteId = created?.data?.id || created?.data?.noteId || '';
			if (!tempNoteId) {
				throw new Error('临时错题导出任务创建失败，未生成 PDF。');
			}

			let cleanupOk = true;
			try {
				if (isAborted()) return;
				if (fallbackPlan.needsPatch) {
					const patchRes = await request({
						url: `/v2/notes/${encodeURIComponent(tempNoteId)}`,
						method: 'PATCH',
						header: { 'X-Xingtu-Version': '2' },
						data: {
							title: exportTitle.slice(0, 96),
							content: markdownText
						},
						timeout: 30000,
						hideToast: true
					});
					if (isAborted()) return;
					if (!patchRes || Number(patchRes?.code) !== 200) {
						const patchErr = new Error(patchRes?.message || '完整错题内容写入失败，已中止 PDF 导出以防内容截断。');
						patchErr.patchFailed = true;
						throw patchErr;
					}
				}
				if (isAborted()) return;
				const fileRes = await exportNoteFile(tempNoteId, 'pdf', safeTitle);
				if (isAborted()) return;
				if (!fileRes?.ok) {
					throw new Error('PDF 文件校验未通过，未确认导出成功。');
				}
				uni.showToast({ title: `已导出完整 PDF（共 ${totalCount} 题）`, icon: 'none' });
			} catch (fallbackErr) {
				if (isAborted()) return;
				const errMsg = fallbackErr?.message || 'PDF 导出失败，已中止导出以避免生成残缺文件。';
				promptFallbackToMarkdown({
					title: fallbackErr?.patchFailed ? '完整内容写入失败' : '错题 PDF 导出失败',
					message: `${errMsg} 已清理临时记录，可重试或改为导出完整 Markdown（共 ${totalCount} 题）。`,
					markdownText,
					safeTitle,
					totalCount,
					offerRetryPdf: true
				});
			} finally {
				cleanupOk = await cleanupTempNote(tempNoteId, reqToken);
				if (!cleanupOk && !isAborted()) {
					uni.showToast({ title: '临时导出记录自动清理失败，请在学习笔记中检查删除', icon: 'none', duration: 2800 });
				}
			}
		} catch (err) {
			if (isAborted()) return;
			exportNotice.value = {
				level: 'error',
				title: '错题导出失败',
				message: err?.message || '导出失败，请重试或改用完整 Markdown 导出。',
				offerMarkdown: fmt === 'pdf',
				offerRetryPdf: fmt === 'pdf'
			};
			uni.showToast({ title: err?.message || '错题导出失败，请重试', icon: 'none' });
		} finally {
			if (reqEpoch === exportEpoch) {
				exportingMistakes.value = '';
			}
		}
	};

	onShow(() => {
		loadMistakes({ force: true });
	});

	const loadMistakes = async ({ force = false } = {}) => {
		if (isMockMode.value && filterProjectId.value) {
			allMistakes.value = SAMPLE_PROJECT_MISTAKES.map(item => ({ ...item }));
			return Promise.resolve();
		}
		if (mistakesRequest) return mistakesRequest;
		if (!force && Date.now() - lastLoadAt < LOAD_DEDUP_MS) return Promise.resolve();
		lastLoadAt = Date.now();
		const params = {};
		if (date.value) params.date = date.value;
		if (filterProjectId.value) params.projectId = filterProjectId.value;
		mistakesRequest = getMistakeRecordsApi(params)
			.then(result => {
				const rows = (result.data || []).map(item => ({
					...item,
					answer: item.answer || '',
					reviewCount: Math.max(0, Number(item.reviewCount) || 0),
					images: Array.isArray(item.images) ? item.images : []
				}));
				allMistakes.value = rows;
			})
			.catch((err) => {
				allMistakes.value = [];
				uni.showToast({ title: err?.message || '错题记录读取失败，请重试', icon: 'none' });
			})
			.finally(() => {
				mistakesRequest = null;
			});
		return mistakesRequest;
	};

	const reloadMistakes = async () => {
		try {
			const params = {};
			if (date.value) params.date = date.value;
			if (filterProjectId.value) params.projectId = filterProjectId.value;
			const result = await getMistakeRecordsApi(params);
			allMistakes.value = (result.data || []).map(item => ({
				...item,
				answer: item.answer || '',
				reviewCount: Math.max(0, Number(item.reviewCount) || 0),
				images: Array.isArray(item.images) ? item.images : []
			}));
		} catch (error) {
			allMistakes.value = [];
		}
	};

	const chooseImages = () => {
		if (uploading.value) return;
		uni.chooseImage({
			count: 6 - form.images.length,
			sizeType: ['compressed'],
			success: async ({ tempFilePaths = [] }) => {
				uploading.value = true;
				uni.showLoading({ title: '上传图片中' });
				try {
					for (const filePath of tempFilePaths) {
						const url = await uploadLearningImageApi(filePath);
						form.images = [...form.images, url].slice(0, 6);
					}
				} catch (error) {
					uni.showToast({ title: error?.message || '图片上传失败', icon: 'none' });
				} finally {
					uploading.value = false;
					uni.hideLoading();
				}
			}
		});
	};

	const removeImage = (index) => {
		form.images = form.images.filter((_, imageIndex) => imageIndex !== index);
	};

	const previewImages = (images, index) => {
		uni.previewImage({ urls: images, current: images[index] });
	};

	const reviewMistake = async (item) => {
		if (!item?.id || reviewingIds.has(item.id)) return;
		if (String(item.id).startsWith('mock-')) {
			item.reviewCount = Math.max(0, Number(item.reviewCount) || 0) + 1;
			uni.showToast({ title: '已记录示例复盘 +1', icon: 'none' });
			return;
		}
		reviewingIds.add(item.id);
		try {
			const result = await reviewMistakeRecordApi(item.id);
			item.reviewCount = Number(result?.data?.reviewCount ?? item.reviewCount ?? 0);
			uni.showToast({ title: '已完成一次复盘', icon: 'success' });
		} catch (error) {
			uni.showToast({ title: error?.message || '复盘记录失败', icon: 'none' });
		} finally {
			reviewingIds.delete(item.id);
		}
	};

	const saveMistake = async () => {
		if (saving.value || uploading.value) return;
		if (!form.knowledgePoint.trim() || !form.errorPoint.trim()
			|| !form.question.trim() || !form.answer.trim() || !form.analysis.trim()) {
			uni.showToast({ title: '请完整填写知识点、易错点、题目、答案和解析', icon: 'none' });
			return;
		}
		saving.value = true;
		try {
			await createMistakeRecordApi({
				dailyPlanId: dailyPlanId.value || null,
				recordDate: date.value,
				knowledgePoint: form.knowledgePoint.trim(),
				errorPoint: form.errorPoint.trim(),
				question: form.question.trim(),
				answer: form.answer.trim(),
				analysis: form.analysis.trim(),
				images: [...form.images]
			});
			form.knowledgePoint = '';
			form.errorPoint = '';
			form.question = '';
			form.answer = '';
			form.analysis = '';
			form.images = [];
			await reloadMistakes();
			uni.showToast({ title: '错题已保存', icon: 'success' });
		} finally {
			saving.value = false;
		}
	};

	const goToHistory = () => {
		uni.navigateTo({ url: '/pages/home/mistake-book' });
	};

	const goToCreate = () => {
		uni.navigateTo({
			url: `/pages/home/mistake-editor?date=${date.value}&dailyPlanId=${dailyPlanId.value}&knowledgePoint=${encodeURIComponent(form.knowledgePoint || '')}`
		});
	};

	function formatChineseDate(dateString) {
		if (!dateString) return '未选择日期';
		const [year, month, day] = dateString.split('-');
		return `${year}年${Number(month)}月${Number(day)}日`;
	}

	function safeDecode(value) {
		try {
			return decodeURIComponent(value);
		} catch (error) {
			return value;
		}
	}
</script>

<style lang="scss" scoped>
	.page-container {
		min-height: 100vh;
		box-sizing: border-box;
		padding: 28rpx 28rpx 90rpx;
		background:
			radial-gradient(circle at 88% 0, rgba(210, 111, 75, 0.12), transparent 230rpx),
			#f4f6f9;
	}

	.hero-card,
	.mistake-card,
	.empty-card,
	.editor-card {
		background: #fff;
		border: 2rpx solid rgba(25, 31, 43, 0.05);
		border-radius: 28rpx;
		box-shadow: 0 16rpx 42rpx rgba(36, 45, 66, 0.055);
	}

	.hero-card {
		position: relative;
		overflow: hidden;
		padding: 30rpx;
		background: linear-gradient(145deg, #ffffff, #fff4ee);
	}

	.hero-bg {
		position: absolute;
		border-radius: 50%;
		background: rgba(210, 111, 75, 0.1);
	}

	.hero-bg.one {
		width: 180rpx;
		height: 180rpx;
		right: -60rpx;
		top: -70rpx;
	}

	.hero-bg.two {
		width: 120rpx;
		height: 120rpx;
		right: 74rpx;
		bottom: -54rpx;
		background: rgba(255, 197, 133, 0.16);
	}

	.hero-top {
		position: relative;
		z-index: 1;
		display: flex;
		gap: 20rpx;
	}

	.hero-icon {
		width: 76rpx;
		height: 76rpx;
		border-radius: 24rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #fff0e9;
		flex-shrink: 0;
	}

	.hero-copy {
		flex: 1;
		min-width: 0;
	}

	.hero-kicker,
	.hero-title,
	.hero-desc {
		display: block;
	}

	.hero-kicker {
		font-size: 20rpx;
		font-weight: 700;
		color: #8c6f62;
	}

	.hero-title {
		margin-top: 6rpx;
		font-size: 40rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.hero-desc {
		margin-top: 10rpx;
		font-size: 22rpx;
		line-height: 1.5;
		color: #81766f;
	}

	.stat-row {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		margin-top: 24rpx;
		padding: 20rpx 24rpx;
		border-radius: 24rpx;
		background: rgba(255, 255, 255, 0.74);
	}

	.stat-item {
		flex: 1;
	}

	.stat-value,
	.stat-label {
		display: block;
		text-align: center;
	}

	.stat-value {
		font-size: 36rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.stat-label {
		margin-top: 4rpx;
		font-size: 20rpx;
		color: #8f837c;
	}

	.stat-line {
		width: 2rpx;
		height: 44rpx;
		background: #efe3dc;
	}

	.mistake-list,
	.editor-card,
	.empty-card {
		margin-top: 22rpx;
	}

	.history-link {
		height: 70rpx;
		margin-top: 18rpx;
		padding: 0 24rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: space-between;
		background: rgba(255, 255, 255, 0.8);
		color: #8c6f62;
		font-size: 22rpx;
		font-weight: 700;
	}

	.create-entry { margin-top: 18rpx; padding: 20rpx 22rpx; border: 2rpx solid rgba(210,111,75,.09); border-radius: 24rpx; background: linear-gradient(135deg,#fff,#fff5ee); display: flex; align-items: center; gap: 16rpx; box-shadow: 0 12rpx 30rpx rgba(112,70,47,.05); transition: transform .16s ease; }
	.create-entry-icon { width: 58rpx; height: 58rpx; border-radius: 20rpx; background: linear-gradient(135deg,#df8059,#d3a14f); display: flex; align-items: center; justify-content: center; box-shadow: 0 8rpx 18rpx rgba(190,105,65,.18); }
	.create-entry-copy { flex: 1; min-width: 0; }
	.create-entry-title { display: block; color: #3c332e; font-size: 24rpx; font-weight: 700; }
	.create-entry-desc { display: block; margin-top: 4rpx; color: #95877e; font-size: 20rpx; }
	.entry-pressed { transform: scale(.985); }

	.date-line {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin: 26rpx 4rpx 14rpx;
	}

	.date-title {
		font-size: 26rpx;
		font-weight: 700;
		color: #303746;
	}

	.date-count {
		font-size: 20rpx;
		color: #9a8d85;
	}

	.mistake-card {
		margin-bottom: 16rpx;
		padding: 26rpx;
	}

	.mistake-head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 20rpx;
	}

	.knowledge-tag {
		display: inline-flex;
		padding: 8rpx 14rpx;
		border-radius: 999rpx;
		background: #fff0e9;
		color: #b65d3c;
		font-size: 20rpx;
		font-weight: 700;
	}

	.mistake-time {
		display: block;
		margin-top: 8rpx;
		font-size: 20rpx;
		color: #8a93a3;
	}

	.mistake-review {
		display: flex;
		flex-direction: column;
		align-items: flex-end;
		gap: 8rpx;
		flex-shrink: 0;
	}

	.mistake-badge {
		padding: 8rpx 14rpx;
		border-radius: 999rpx;
		background: linear-gradient(135deg, #db805d 0%, #c76547 100%);
		color: #fff;
		font-size: 20rpx;
		font-weight: 700;
		box-shadow: 0 6rpx 14rpx rgba(190, 91, 59, .2);
		transition: transform .15s ease, opacity .15s ease, box-shadow .15s ease;
	}

	.mistake-badge-pressed { transform: scale(.92); opacity: .86; box-shadow: 0 3rpx 8rpx rgba(190, 91, 59, .16); }
	.mistake-badge.disabled { opacity: .58; }

	.review-count {
		font-size: 20rpx;
		color: #a17868;
		white-space: nowrap;
	}

	.mistake-block {
		margin-top: 18rpx;
		padding: 18rpx 20rpx;
		border-radius: 20rpx;
		background: #f7f8fb;
	}

	.mistake-block.weak {
		background: #fff6ef;
	}

	.mistake-block.answer {
		background: #f0faf5;
	}

	.mistake-block.analysis {
		background: #f4f7ff;
	}

	.block-label {
		display: block;
		font-size: 20rpx;
		font-weight: 700;
		color: #3d4552;
	}

	.block-text {
		display: block;
		margin-top: 8rpx;
		font-size: 22rpx;
		line-height: 1.6;
		color: #626c7b;
		white-space: pre-wrap;
	}

	.empty-card {
		padding: 54rpx 42rpx;
		text-align: center;
	}

	.empty-icon {
		width: 82rpx;
		height: 82rpx;
		margin: 0 auto;
		border-radius: 24rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #edf8f3;
	}

	.empty-title {
		display: block;
		margin-top: 18rpx;
		font-size: 28rpx;
		font-weight: 700;
		color: #343b47;
	}

	.empty-desc {
		display: block;
		margin-top: 9rpx;
		font-size: 22rpx;
		line-height: 1.5;
		color: #8a93a3;
	}

	.empty-card.actionable { cursor: pointer; transition: transform .16s ease, box-shadow .16s ease; }
	.empty-card-pressed { transform: scale(.988); box-shadow: 0 8rpx 24rpx rgba(36,45,66,.04); }
	.empty-action { min-width: 230rpx; height: 72rpx; margin: 25rpx auto 0; padding: 0 22rpx; box-sizing: border-box; border-radius: 20rpx; background: linear-gradient(135deg,#d97850,#ca9948); color: #fff; display: flex; align-items: center; justify-content: center; gap: 8rpx; font-size: 22rpx; font-weight: 700; box-shadow: 0 12rpx 24rpx rgba(177,100,59,.18); }

	.editor-card {
		padding: 30rpx;
	}

	.section-title {
		display: block;
		font-size: 30rpx;
		font-weight: 700;
		color: #1a1a1a;
	}

	.section-subtitle {
		display: block;
		margin-top: 6rpx;
		font-size: 22rpx;
		color: #8a93a3;
	}

	.field-label {
		display: block;
		margin: 26rpx 0 12rpx;
		font-size: 22rpx;
		font-weight: 700;
		color: #3d4552;
	}

	.field-input,
	.field-textarea {
		width: 100%;
		box-sizing: border-box;
		padding: 20rpx 22rpx;
		border-radius: 20rpx;
		background: #f5f7fa;
		font-size: 22rpx;
		color: #1a1a1a;
	}

	.field-input {
		height: 78rpx;
	}

	.field-textarea {
		height: 190rpx;
		line-height: 1.55;
	}

	.field-textarea.compact {
		height: 140rpx;
	}

	.image-grid {
		display: flex;
		flex-wrap: wrap;
		gap: 12rpx;
		margin-top: 18rpx;
	}

	.editor-images {
		margin-top: 0;
	}

	.image-wrap {
		position: relative;
	}

	.mistake-image,
	.image-add {
		width: 178rpx;
		height: 178rpx;
		border-radius: 16rpx;
	}

	.image-add {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		gap: 8rpx;
		background: #f2f5fa;
		color: #7e8898;
		font-size: 20rpx;
	}

	.remove-image {
		position: absolute;
		top: -8rpx;
		right: -8rpx;
		width: 34rpx;
		height: 34rpx;
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #e06464;
	}

	.save-button {
		height: 84rpx;
		margin-top: 30rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 10rpx;
		background: #1a1a1a;
		color: #fff;
		font-size: 24rpx;
		font-weight: 700;
	}

	.save-button.disabled {
		opacity: 0.55;
	}

	/* 2026 visual refresh: warmer review theme, clearer long-form reading rhythm. */
	.page-container {
		padding: 30rpx 28rpx 110rpx;
		background:
			radial-gradient(circle at 105% 4%, rgba(226, 127, 82, .15) 0, rgba(226, 127, 82, 0) 285rpx),
			radial-gradient(circle at -8% 38%, rgba(234, 183, 95, .08) 0, rgba(234, 183, 95, 0) 260rpx),
			linear-gradient(180deg, #f8f6f4 0%, #f7f8fa 44%, #f5f6f9 100%);
	}

	.hero-card,
	.mistake-card,
	.empty-card {
		border: 2rpx solid rgba(255, 255, 255, .94);
		box-shadow: 0 18rpx 54rpx rgba(72, 52, 42, .085);
	}

	.hero-card {
		padding: 36rpx 34rpx 32rpx;
		border-radius: 36rpx;
		background: linear-gradient(138deg, #ffffff 0%, #fffaf7 54%, #fff1e9 100%);
		box-shadow: 0 24rpx 64rpx rgba(119, 72, 48, .12);
	}

	.hero-accent,
	.card-accent {
		position: absolute;
		left: 0;
		top: 0;
		height: 7rpx;
		background: linear-gradient(90deg, #db7651 0%, #e99a52 52%, #d5ac55 100%);
	}

	.hero-accent { width: 100%; }
	.card-accent { width: 144rpx; border-radius: 0 0 12rpx 0; }

	.hero-bg.one {
		width: 210rpx;
		height: 210rpx;
		right: -72rpx;
		top: -82rpx;
		background: linear-gradient(145deg, rgba(224, 120, 78, .12), rgba(235, 166, 83, .06));
		box-shadow: inset 0 0 0 2rpx rgba(255, 255, 255, .42);
	}

	.hero-bg.two {
		width: 134rpx;
		height: 134rpx;
		right: 82rpx;
		bottom: -68rpx;
		background: rgba(229, 177, 88, .1);
	}

	.hero-spark {
		position: absolute;
		right: 128rpx;
		top: 48rpx;
		width: 13rpx;
		height: 13rpx;
		border-radius: 50%;
		background: #df7e57;
		box-shadow: 0 0 0 10rpx rgba(223, 126, 87, .08);
		animation: mistake-spark 3.2s ease-in-out infinite;
	}

	@keyframes mistake-spark {
		0%, 100% { transform: translateY(0); opacity: .75; }
		50% { transform: translateY(-8rpx); opacity: 1; }
	}

	.hero-top { gap: 22rpx; }

	.hero-icon {
		width: 84rpx;
		height: 84rpx;
		border: 2rpx solid rgba(213, 110, 70, .1);
		border-radius: 24rpx;
		background: linear-gradient(145deg, #fff2eb, #ffebe2);
		box-shadow: 0 12rpx 24rpx rgba(205, 107, 68, .13);
	}

	.hero-kicker {
		display: inline-flex;
		width: fit-content;
		padding: 7rpx 14rpx;
		border-radius: 999rpx;
		background: rgba(215, 112, 72, .09);
		color: #aa6044;
		font-size: 20rpx;
		letter-spacing: 1rpx;
	}

	.hero-title {
		margin-top: 10rpx;
		font-size: 40rpx;
		line-height: 1.18;
		color: #241d1a;
		letter-spacing: -.5rpx;
	}

	.hero-desc {
		max-width: 510rpx;
		margin-top: 12rpx;
		font-size: 22rpx;
		line-height: 1.65;
		color: #84736a;
	}

	.stat-row {
		gap: 16rpx;
		margin-top: 28rpx;
		padding: 0;
		background: transparent;
	}

	.stat-item {
		display: flex;
		align-items: center;
		gap: 14rpx;
		padding: 18rpx;
		border: 2rpx solid rgba(190, 111, 70, .07);
		border-radius: 20rpx;
		background: rgba(255, 255, 255, .8);
		box-shadow: 0 8rpx 24rpx rgba(102, 68, 50, .05);
	}

	.stat-icon {
		width: 52rpx;
		height: 52rpx;
		border-radius: 16rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #fff0e9;
		flex-shrink: 0;
	}

	.stat-icon.is-review { background: #fff5df; }
	.stat-copy { min-width: 0; }

	.stat-value,
	.stat-label { text-align: left; }

	.stat-value {
		font-size: 30rpx;
		line-height: 1;
		color: #2a211d;
	}

	.stat-label {
		margin-top: 7rpx;
		font-size: 20rpx;
		white-space: nowrap;
		color: #94847a;
	}

	.mistake-list { margin-top: 28rpx; }

	.date-line { margin: 34rpx 4rpx 16rpx; }

	.date-heading {
		display: flex;
		align-items: center;
		gap: 12rpx;
	}

	.date-marker {
		width: 24rpx;
		height: 24rpx;
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		background: rgba(218, 115, 76, .13);
	}

	.date-marker-core {
		width: 10rpx;
		height: 10rpx;
		border-radius: 50%;
		background: #d9744f;
		box-shadow: 0 4rpx 10rpx rgba(185, 87, 52, .28);
	}

	.date-title {
		font-size: 28rpx;
		color: #302722;
		letter-spacing: .3rpx;
	}

	.date-count {
		padding: 7rpx 13rpx;
		border-radius: 999rpx;
		background: rgba(255, 255, 255, .84);
		box-shadow: inset 0 0 0 2rpx rgba(93, 68, 54, .05);
		font-size: 20rpx;
		color: #927d71;
	}

	.mistake-card {
		position: relative;
		overflow: hidden;
		margin-bottom: 20rpx;
		padding: 30rpx;
		border-radius: 28rpx;
		background: rgba(255, 255, 255, .97);
		transition: transform .2s ease, box-shadow .2s ease;
	}

	.mistake-meta { min-width: 0; }

	.knowledge-tag {
		padding: 9rpx 16rpx;
		border: 2rpx solid rgba(203, 100, 61, .08);
		background: linear-gradient(135deg, #fff1e9, #fff6ef);
		color: #b35d3d;
		box-shadow: 0 5rpx 14rpx rgba(170, 87, 53, .06);
	}

	.mistake-time-row {
		display: flex;
		align-items: center;
		gap: 7rpx;
		margin-top: 10rpx;
	}

	.mistake-time { margin-top: 0; }

	.mistake-badge {
		min-width: 68rpx;
		padding: 10rpx 17rpx;
		box-sizing: border-box;
		text-align: center;
		background: linear-gradient(135deg, #df7d57 0%, #c95e3e 100%);
		box-shadow: 0 9rpx 20rpx rgba(190, 91, 59, .22);
	}

	.review-count {
		padding-right: 2rpx;
		color: #9c7564;
	}

	.mistake-block {
		margin-top: 16rpx;
		padding: 20rpx 22rpx;
		border: 2rpx solid rgba(63, 75, 99, .035);
		border-radius: 20rpx;
		background: #f7f8fb;
	}

	.mistake-block.answer { background: linear-gradient(135deg, #f0faf5, #f5fbf8); }
	.mistake-block.analysis { background: linear-gradient(135deg, #f3f6ff, #f7f8fd); }
	.mistake-block.weak { background: linear-gradient(135deg, #fff6ef, #fff9f4); }

	.block-heading {
		display: flex;
		align-items: center;
		gap: 9rpx;
	}

	.block-dot {
		width: 9rpx;
		height: 9rpx;
		border-radius: 50%;
		background: #8290a6;
	}

	.answer .block-dot { background: #58a87f; }
	.analysis .block-dot { background: #6c82d6; }
	.weak .block-dot { background: #dc815c; }

	.block-label {
		font-size: 20rpx;
		color: #344054;
	}

	.block-text {
		margin-top: 10rpx;
		font-size: 22rpx;
		line-height: 1.68;
		color: #5e6a7c;
	}

	.image-grid { gap: 14rpx; margin-top: 20rpx; }

	.mistake-image {
		width: 180rpx;
		height: 180rpx;
		border: 2rpx solid rgba(62, 46, 38, .06);
		border-radius: 20rpx;
		box-shadow: 0 8rpx 22rpx rgba(64, 45, 36, .1);
	}

	.empty-card {
		margin-top: 28rpx;
		border-radius: 28rpx;
		background: rgba(255, 255, 255, .92);
	}

	@media (hover: hover) {
		.mistake-card:hover {
			transform: translateY(-3rpx);
			box-shadow: 0 24rpx 62rpx rgba(77, 52, 40, .13);
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.hero-spark { animation: none; }
		.mistake-card { transition: none; }
	}

.project-filter-bar {
	margin-top: 20rpx;
	padding: 18rpx 24rpx;
	border-radius: 22rpx;
	background: rgba(255, 255, 255, .92);
	border: 1rpx solid rgba(210, 111, 75, .18);
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 16rpx;
}

.project-filter-text {
	font-size: 24rpx;
	font-weight: 600;
	color: #5b4338;
}

.project-filter-actions {
	display: flex;
	align-items: center;
	gap: 18rpx;
	flex-shrink: 0;
}

.project-filter-clear {
	font-size: 24rpx;
	font-weight: 600;
	color: #d26f4b;
	flex-shrink: 0;
	cursor: pointer;
}

.export-notice-banner {
	margin-top: 16rpx;
	padding: 20rpx 24rpx;
	border-radius: 22rpx;
	background: #fff7f2;
	border: 1rpx solid rgba(210, 111, 75, .28);
	display: flex;
	flex-direction: column;
	gap: 10rpx;
}

.export-notice-banner.is-error {
	background: #fff3f0;
	border-color: rgba(181, 71, 61, .32);
}

.export-notice-title {
	font-size: 25rpx;
	font-weight: 700;
	color: #9f3d32;
}

.export-notice-desc {
	font-size: 22rpx;
	line-height: 1.55;
	color: #5d4740;
}

.export-notice-actions {
	display: flex;
	align-items: center;
	flex-wrap: wrap;
	gap: 14rpx;
	margin-top: 4rpx;
}

.export-notice-btn {
	padding: 10rpx 20rpx;
	border-radius: 999rpx;
	font-size: 22rpx;
	font-weight: 600;
	color: #9f3d32;
	background: rgba(210, 111, 75, .12);
	cursor: pointer;
}

.export-notice-btn.primary {
	background: #d26f4b;
	color: #ffffff;
}

.export-notice-btn.ghost {
	background: transparent;
	color: #7d6a62;
}

/* 电脑与平板：内容列居中 */
.hero-card, .project-filter-bar, .export-notice-banner, .mistake-list, .empty-card, .history-link, .create-entry, .summary-row { @include a3-desktop($a3-reading-max); }
</style>
