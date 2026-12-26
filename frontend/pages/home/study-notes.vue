<template>
	<view class="page-container a3-state-page">
		<view class="hero-card">
			<view class="hero-accent"></view>
			<view class="hero-bg one"></view>
			<view class="hero-bg two"></view>
			<view class="hero-spark"></view>
			<view class="hero-top">
				<view class="hero-icon">
					<up-icon name="file-text" size="24" color="#4f7df3"></up-icon>
				</view>
				<view class="hero-copy">
					<text class="hero-kicker">{{ isHistoryMode ? '学习沉淀' : displayDate }}</text>
					<text class="hero-title">{{ isHistoryMode ? '学习笔记' : '记录今天的理解' }}</text>
					<text class="hero-desc">
						{{ isHistoryMode ? '按日期回看已经整理过的知识点、例子和复习线索。' : '把今天真正想明白的内容写下来，之后复习会轻松很多。' }}
					</text>
				</view>
			</view>
			<view class="stat-row">
				<view class="stat-item">
					<view class="stat-icon"><up-icon name="bookmark" size="15" color="#536ff1"></up-icon></view>
					<view class="stat-copy">
						<text class="stat-value">{{ allNotes.length }}</text>
						<text class="stat-label">篇学习笔记</text>
					</view>
				</view>
				<view class="stat-item">
					<view class="stat-icon is-calendar"><up-icon name="calendar" size="15" color="#7958cf"></up-icon></view>
					<view class="stat-copy">
						<text class="stat-value">{{ noteDateCount }}</text>
						<text class="stat-label">个记录日</text>
					</view>
				</view>
			</view>
		</view>

		<view v-if="filterProjectId || currentNotes.length" class="project-filter-bar">
			<text class="project-filter-text">
				{{ filterProjectId ? `当前按项目筛选：${filterProjectTitle || filterProjectId}` : `共 ${currentNotes.length} 篇学习笔记` }}
			</text>
			<view class="project-filter-actions">
				<text v-if="currentNotes.length" class="project-filter-link" @click="exportNotesMarkdown">复制 Markdown</text>
				<text v-if="filterProjectId" class="project-filter-link" @click="clearProjectFilter">查看全部</text>
			</view>
		</view>

		<view v-if="!isHistoryMode" class="history-link" @click="goToHistory">
			<text>查看历史笔记</text>
			<up-icon name="arrow-right" size="14" color="#667085"></up-icon>
		</view>

		<view v-if="!isHistoryMode && currentNotes.length" class="create-entry" hover-class="entry-pressed" @click="goToCreate">
			<view class="create-entry-icon"><up-icon name="plus" size="18" color="#ffffff"></up-icon></view>
			<view class="create-entry-copy">
				<text class="create-entry-title">新增一条学习笔记</text>
				<text class="create-entry-desc">把刚刚理解的内容趁热记录下来</text>
			</view>
			<up-icon name="arrow-right" size="15" color="#74829a"></up-icon>
		</view>

		<view v-if="currentNotes.length" class="note-list">
			<view v-for="group in noteGroups" :key="group.date" class="date-group">
				<view class="date-line">
					<view class="date-heading">
						<view class="date-marker"><view class="date-marker-core"></view></view>
						<text class="date-title">{{ group.displayDate }}</text>
					</view>
					<text class="date-count">{{ group.items.length }} 条</text>
				</view>
				<view v-for="note in group.items" :key="note.id" class="note-card">
					<view class="card-accent"></view>
					<view class="note-head">
						<view class="note-title-group">
							<view class="note-type-icon"><up-icon name="file-text" size="16" color="#536ff1"></up-icon></view>
							<view class="note-title-copy">
							<text class="note-title">{{ note.title }}</text>
								<view class="note-time-row">
									<up-icon name="clock" size="12" color="#9aa5b7"></up-icon>
									<text class="note-time">{{ note.time || '未记录时间' }}</text>
								</view>
							</view>
						</view>
						<view class="note-head-actions">
							<template v-if="!isMockMode && note.id && !String(note.id).startsWith('mock-')">
								<text class="note-export-link" @click.stop="exportSingleNote(note, 'markdown')">导出 MD</text>
								<text class="note-export-link" @click.stop="exportSingleNote(note, 'pdf')">导出 PDF</text>
							</template>
							<view class="note-dot"></view>
						</view>
					</view>
					<view class="note-content">
						<view class="content-rail"></view>
						<text class="note-body">{{ note.content }}</text>
					</view>
					<view v-if="note.images.length" class="image-grid">
						<image v-for="(image, index) in note.images" :key="image" class="note-image"
							:src="image" mode="aspectFill" @click="previewImages(note.images, index)" />
					</view>
				</view>
			</view>
		</view>

		<view v-else class="empty-card" :class="{ 'a3-full-page-state': isHistoryMode, actionable: !isHistoryMode }"
			hover-class="empty-card-pressed" @click="!isHistoryMode && goToCreate()">
			<view class="empty-icon">
				<up-icon name="bookmark" size="30" color="#8ca7e9"></up-icon>
			</view>
			<text class="empty-title">{{ isHistoryMode ? '还没有历史笔记' : '今日还没有学习笔记' }}</text>
			<text class="empty-desc">{{ isHistoryMode ? '从每日记录进入某一天，就可以开始沉淀笔记。' : '把当天掌握的知识留下来，复习时会感谢现在的自己。' }}</text>
			<view v-if="!isHistoryMode" class="empty-action">
				<text>去记录今日笔记</text><up-icon name="arrow-right" size="14" color="#ffffff"></up-icon>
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
		onShow
	} from '@dcloudio/uni-app';
	import {
		createStudyNoteApi,
		getStudyNotesApi,
		uploadLearningImageApi
	} from '@/api/learning-record.js';
	import { isDevMockMode } from '@/utils/dataSource.js';
	import { exportNoteFile } from '@/api/v2/index.js';

	const date = ref('');
	const displayDate = ref('全部历史');
	const dailyPlanId = ref('');
	const filterProjectId = ref('');
	const filterProjectTitle = ref('');
	const isMockMode = ref(false);
	const allNotes = ref([]);

	const SAMPLE_PROJECT_NOTES = [
		{
			id: 'mock-n-1',
			date: '2026-12-14',
			time: '19:40',
			title: '第 2 讲 OLS 核心公式与几何直觉（示例）',
			content: 'OLS 的目标是最小化残差平方和 SSE = Σ(Yᵢ − Ŷᵢ)²。不直接求残差之和是为了避免正负误差相互抵消；矩阵解 β̂ = (XᵀX)⁻¹XᵀY 成立的关键前提是 X 列满秩（无完全多重共线性）。',
			images: []
		},
		{
			id: 'mock-n-2',
			date: '2026-12-14',
			time: '20:25',
			title: '肯德基选址 P40 回归系数解读要点（示例）',
			content: '控制周边人口 P 与居民收入 I 不变，竞争对手 N 的偏回归系数 −9074.674 表示每增加 1 家直接竞争对手，门店预测销售额平均下降 9074.674。同时注意调整后 R²（0.578653）与普通 R²（0.618154）的区别。',
			images: []
		}
	];
	const saving = ref(false);
	const uploading = ref(false);
	const form = reactive({
		title: '',
		content: '',
		images: []
	});
	let notesRequest = null;
	let lastLoadAt = 0;
	const LOAD_DEDUP_MS = 1500;
	const normalizeStudyNote = (note = {}) => ({
		...note,
		title: typeof note.title === 'string' ? note.title.trim() : '',
		content: typeof note.content === 'string' ? note.content.trim() : '',
		images: Array.isArray(note.images) ? note.images : []
	});

	const isHistoryMode = computed(() => !date.value);
	const currentNotes = computed(() => {
		if (isHistoryMode.value) return allNotes.value;
		return allNotes.value.filter(note => note.date === date.value);
	});
	const noteDateCount = computed(() => new Set(allNotes.value.map(note => note.date).filter(Boolean)).size);
	const noteGroups = computed(() => {
		const groups = [];
		currentNotes.value.forEach(note => {
			let group = groups.find(item => item.date === note.date);
			if (!group) {
				group = {
					date: note.date,
					displayDate: formatChineseDate(note.date),
					items: []
				};
				groups.push(group);
			}
			group.items.push(note);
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
		form.title = safeDecode(options.knowledgePoint || '');
		loadNotes();
	});

	const clearProjectFilter = () => {
		filterProjectId.value = '';
		filterProjectTitle.value = '';
		loadNotes({ force: true });
	};

	const exportNotesMarkdown = () => {
		if (!currentNotes.value.length) return;
		const title = filterProjectTitle.value ? `# ${filterProjectTitle.value} · 学习笔记` : '# 学习笔记';
		const lines = [title, ''];
		noteGroups.value.forEach((group) => {
			lines.push(`## ${group.displayDate || group.date || '未标注日期'}`);
			group.items.forEach((note) => {
				lines.push(`### ${note.title || '未命名笔记'}`);
				lines.push(note.content || '');
				lines.push('');
			});
		});
		uni.setClipboardData({
			data: lines.join('\n').trim(),
			success: () => uni.showToast({ title: '已复制 Markdown 笔记', icon: 'none' })
		});
	};

	const exportingKey = ref('');
	const exportSingleNote = async (note, format) => {
		if (!note?.id || exportingKey.value) return;
		const key = `${note.id}:${format}`;
		exportingKey.value = key;
		try {
			await exportNoteFile(note.id, format, note.title || '学习笔记');
			uni.showToast({ title: format === 'pdf' ? '已导出 PDF' : '已导出 Markdown', icon: 'none' });
		} catch (err) {
			uni.showToast({ title: err?.message || '笔记导出失败，请重试', icon: 'none' });
		} finally {
			exportingKey.value = '';
		}
	};

	onShow(() => {
		loadNotes({ force: true });
	});

	const loadNotes = async ({ force = false } = {}) => {
		if (isMockMode.value && filterProjectId.value) {
			allNotes.value = SAMPLE_PROJECT_NOTES.map(normalizeStudyNote);
			return Promise.resolve();
		}
		if (notesRequest) return notesRequest;
		if (!force && Date.now() - lastLoadAt < LOAD_DEDUP_MS) return Promise.resolve();
		lastLoadAt = Date.now();
		const params = {};
		if (date.value) params.date = date.value;
		if (filterProjectId.value) params.projectId = filterProjectId.value;
		notesRequest = getStudyNotesApi(params)
			.then(result => {
				const rows = (result.data || []).map(normalizeStudyNote);
				allNotes.value = rows;
			})
			.catch((err) => {
				allNotes.value = [];
				uni.showToast({ title: err?.message || '学习笔记读取失败，请重试', icon: 'none' });
			})
			.finally(() => {
				notesRequest = null;
			});
		return notesRequest;
	};

	const reloadNotes = async () => {
		try {
			const params = {};
			if (date.value) params.date = date.value;
			if (filterProjectId.value) params.projectId = filterProjectId.value;
			const result = await getStudyNotesApi(params);
			allNotes.value = (result.data || []).map(normalizeStudyNote);
		} catch (error) {
			allNotes.value = [];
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
		uni.previewImage({
			urls: images,
			current: images[index]
		});
	};

	const saveNote = async () => {
		if (saving.value || uploading.value) return;
		if (!form.title.trim() || !form.content.trim()) {
			uni.showToast({ title: '请填写知识点和笔记正文', icon: 'none' });
			return;
		}
		saving.value = true;
		try {
			await createStudyNoteApi({
				dailyPlanId: dailyPlanId.value || null,
				recordDate: date.value,
				title: form.title.trim(),
				content: form.content.trim(),
				images: [...form.images]
			});
			form.title = '';
			form.content = '';
			form.images = [];
			await reloadNotes();
			uni.showToast({ title: '笔记已保存', icon: 'success' });
		} finally {
			saving.value = false;
		}
	};

	const goToHistory = () => {
		uni.navigateTo({ url: '/pages/home/study-notes' });
	};

	const goToCreate = () => {
		uni.navigateTo({
			url: `/pages/home/note-editor?date=${date.value}&dailyPlanId=${dailyPlanId.value}&knowledgePoint=${encodeURIComponent(form.title || '')}`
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
			radial-gradient(circle at 90% 0, rgba(79, 125, 243, 0.11), transparent 230rpx),
			#f4f6f9;
	}

	.hero-card,
	.note-card,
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
		background: linear-gradient(145deg, #ffffff, #f0f5ff);
	}

	.hero-bg {
		position: absolute;
		border-radius: 50%;
		background: rgba(79, 125, 243, 0.09);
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
		background: rgba(138, 99, 210, 0.08);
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
		background: #eaf0ff;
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
		color: #667085;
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
		color: #778294;
	}

	.stat-row {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		margin-top: 24rpx;
		padding: 20rpx 24rpx;
		border-radius: 24rpx;
		background: rgba(255, 255, 255, 0.72);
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
		color: #858f9f;
	}

	.stat-line {
		width: 2rpx;
		height: 44rpx;
		background: #e5e9f2;
	}

	.note-list,
	.editor-card,
	.empty-card {
		margin-top: 22rpx;
	}

	.note-head-actions {
		display: flex;
		align-items: center;
		gap: 12rpx;
		flex-shrink: 0;
	}

	.note-export-link {
		font-size: 20rpx;
		font-weight: 600;
		color: #4f7df3;
		padding: 4rpx 10rpx;
		border-radius: 999rpx;
		background: rgba(79, 125, 243, 0.08);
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
		color: #667085;
		font-size: 22rpx;
		font-weight: 700;
	}

	.create-entry { margin-top: 18rpx; padding: 20rpx 22rpx; border: 2rpx solid rgba(79,125,243,.08); border-radius: 24rpx; background: linear-gradient(135deg,#fff,#f2f6ff); display: flex; align-items: center; gap: 16rpx; box-shadow: 0 12rpx 30rpx rgba(55,78,120,.05); transition: transform .16s ease; }
	.create-entry-icon { width: 58rpx; height: 58rpx; border-radius: 20rpx; background: linear-gradient(135deg,#667fe0,#57aaa9); display: flex; align-items: center; justify-content: center; box-shadow: 0 8rpx 18rpx rgba(79,125,190,.18); }
	.create-entry-copy { flex: 1; min-width: 0; }
	.create-entry-title { display: block; color: #2c3544; font-size: 24rpx; font-weight: 700; }
	.create-entry-desc { display: block; margin-top: 4rpx; color: #8791a1; font-size: 20rpx; }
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
		color: #8993a5;
	}

	.note-card {
		margin-bottom: 16rpx;
		padding: 26rpx;
	}

	.note-head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 20rpx;
	}

	.note-title {
		display: block;
		font-size: 28rpx;
		font-weight: 700;
		color: #28303d;
	}

	.note-time {
		display: block;
		margin-top: 6rpx;
		font-size: 20rpx;
		color: #8a93a3;
	}

	.note-dot {
		width: 16rpx;
		height: 16rpx;
		margin-top: 8rpx;
		border-radius: 50%;
		background: #8a63d2;
		box-shadow: 0 0 0 8rpx rgba(138, 99, 210, 0.1);
	}

	.note-body {
		display: block;
		margin-top: 15rpx;
		font-size: 22rpx;
		line-height: 1.65;
		color: #5f6979;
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
		background: #edf3ff;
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
	.empty-action { min-width: 230rpx; height: 72rpx; margin: 25rpx auto 0; padding: 0 22rpx; box-sizing: border-box; border-radius: 20rpx; background: linear-gradient(135deg,#607edb,#4c9fa6); color: #fff; display: flex; align-items: center; justify-content: center; gap: 8rpx; font-size: 22rpx; font-weight: 700; box-shadow: 0 12rpx 24rpx rgba(66,110,168,.18); }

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
		height: 210rpx;
		line-height: 1.55;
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

	.note-image,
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

	/* 2026 visual refresh: keep the page lightweight while strengthening hierarchy. */
	.page-container {
		padding: 30rpx 28rpx 110rpx;
		background:
			radial-gradient(circle at 105% 4%, rgba(99, 102, 241, .14) 0, rgba(99, 102, 241, 0) 280rpx),
			radial-gradient(circle at -8% 34%, rgba(62, 191, 188, .08) 0, rgba(62, 191, 188, 0) 260rpx),
			linear-gradient(180deg, #f5f7fc 0%, #f7f8fb 44%, #f4f6fa 100%);
	}

	.hero-card,
	.note-card,
	.empty-card {
		border: 2rpx solid rgba(255, 255, 255, .92);
		box-shadow: 0 18rpx 54rpx rgba(45, 58, 92, .09);
	}

	.hero-card {
		padding: 36rpx 34rpx 32rpx;
		border-radius: 36rpx;
		background: linear-gradient(138deg, #ffffff 0%, #f8f9ff 52%, #eef2ff 100%);
		box-shadow: 0 24rpx 64rpx rgba(58, 72, 122, .12);
	}

	.hero-accent,
	.card-accent {
		position: absolute;
		left: 0;
		top: 0;
		height: 7rpx;
		background: linear-gradient(90deg, #596ff0 0%, #7b5bd6 52%, #4bb5b0 100%);
	}

	.hero-accent { width: 100%; }
	.card-accent { width: 144rpx; border-radius: 0 0 12rpx 0; }

	.hero-bg.one {
		width: 210rpx;
		height: 210rpx;
		right: -72rpx;
		top: -82rpx;
		background: linear-gradient(145deg, rgba(104, 117, 242, .11), rgba(129, 83, 210, .05));
		box-shadow: inset 0 0 0 2rpx rgba(255, 255, 255, .4);
	}

	.hero-bg.two {
		width: 134rpx;
		height: 134rpx;
		right: 82rpx;
		bottom: -68rpx;
		background: rgba(75, 181, 176, .08);
	}

	.hero-spark {
		position: absolute;
		right: 128rpx;
		top: 48rpx;
		width: 13rpx;
		height: 13rpx;
		border-radius: 50%;
		background: #6b7bf2;
		box-shadow: 0 0 0 10rpx rgba(107, 123, 242, .08);
		animation: note-spark 3.2s ease-in-out infinite;
	}

	@keyframes note-spark {
		0%, 100% { transform: translateY(0); opacity: .75; }
		50% { transform: translateY(-8rpx); opacity: 1; }
	}

	.hero-top { gap: 22rpx; }

	.hero-icon {
		width: 84rpx;
		height: 84rpx;
		border: 2rpx solid rgba(99, 112, 238, .1);
		border-radius: 24rpx;
		background: linear-gradient(145deg, #edf1ff, #e8edff);
		box-shadow: 0 12rpx 24rpx rgba(83, 111, 241, .13);
	}

	.hero-kicker {
		display: inline-flex;
		width: fit-content;
		padding: 7rpx 14rpx;
		border-radius: 999rpx;
		background: rgba(91, 111, 238, .09);
		color: #5263c7;
		font-size: 20rpx;
		letter-spacing: 1rpx;
	}

	.hero-title {
		margin-top: 10rpx;
		font-size: 40rpx;
		line-height: 1.18;
		color: #172033;
		letter-spacing: -.5rpx;
	}

	.hero-desc {
		max-width: 510rpx;
		margin-top: 12rpx;
		font-size: 22rpx;
		line-height: 1.65;
		color: #738099;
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
		border: 2rpx solid rgba(92, 108, 210, .07);
		border-radius: 20rpx;
		background: rgba(255, 255, 255, .78);
		box-shadow: 0 8rpx 24rpx rgba(70, 81, 120, .05);
	}

	.stat-icon {
		width: 52rpx;
		height: 52rpx;
		border-radius: 16rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #edf1ff;
		flex-shrink: 0;
	}

	.stat-icon.is-calendar { background: #f1edfb; }
	.stat-copy { min-width: 0; }

	.stat-value,
	.stat-label { text-align: left; }

	.stat-value {
		font-size: 30rpx;
		line-height: 1;
		color: #1c263b;
	}

	.stat-label {
		margin-top: 7rpx;
		font-size: 20rpx;
		white-space: nowrap;
		color: #8792a7;
	}

	.note-list { margin-top: 28rpx; }

	.date-line {
		margin: 34rpx 4rpx 16rpx;
	}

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
		background: rgba(83, 111, 241, .13);
	}

	.date-marker-core {
		width: 10rpx;
		height: 10rpx;
		border-radius: 50%;
		background: #5b70ee;
		box-shadow: 0 4rpx 10rpx rgba(70, 89, 211, .28);
	}

	.date-title {
		font-size: 28rpx;
		color: #202b40;
		letter-spacing: .3rpx;
	}

	.date-count {
		padding: 7rpx 13rpx;
		border-radius: 999rpx;
		background: rgba(255, 255, 255, .82);
		box-shadow: inset 0 0 0 2rpx rgba(75, 88, 119, .05);
		font-size: 20rpx;
		color: #7e8ba2;
	}

	.note-card {
		position: relative;
		overflow: hidden;
		margin-bottom: 20rpx;
		padding: 30rpx;
		border-radius: 28rpx;
		background: rgba(255, 255, 255, .96);
		transition: transform .2s ease, box-shadow .2s ease;
	}

	.note-title-group {
		display: flex;
		align-items: flex-start;
		gap: 14rpx;
		min-width: 0;
	}

	.note-type-icon {
		width: 48rpx;
		height: 48rpx;
		border-radius: 16rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		background: #eff2ff;
		flex-shrink: 0;
	}

	.note-title-copy { min-width: 0; }

	.note-title {
		font-size: 28rpx;
		line-height: 1.35;
		color: #1d293d;
	}

	.note-time-row {
		display: flex;
		align-items: center;
		gap: 7rpx;
		margin-top: 8rpx;
	}

	.note-time { margin-top: 0; }

	.note-dot {
		width: 12rpx;
		height: 12rpx;
		margin: 12rpx 4rpx 0 0;
		background: #63b3ae;
		box-shadow: 0 0 0 8rpx rgba(75, 181, 176, .1);
		flex-shrink: 0;
	}

	.note-content {
		display: flex;
		align-items: stretch;
		gap: 16rpx;
		margin-top: 22rpx;
		padding: 20rpx 22rpx;
		border-radius: 20rpx;
		background: linear-gradient(135deg, #f8f9fc, #f5f7fc);
	}

	.content-rail {
		width: 5rpx;
		border-radius: 999rpx;
		background: linear-gradient(180deg, #5d72ef, #8b69d6);
		flex-shrink: 0;
	}

	.note-body {
		flex: 1;
		margin-top: 0;
		font-size: 22rpx;
		line-height: 1.72;
		color: #586579;
	}

	.image-grid { gap: 14rpx; margin-top: 20rpx; }

	.note-image {
		width: 180rpx;
		height: 180rpx;
		border: 2rpx solid rgba(38, 52, 85, .06);
		border-radius: 20rpx;
		box-shadow: 0 8rpx 22rpx rgba(35, 48, 78, .1);
	}

	.empty-card {
		margin-top: 28rpx;
		border-radius: 28rpx;
		background: rgba(255, 255, 255, .92);
	}

	@media (hover: hover) {
		.note-card:hover {
			transform: translateY(-3rpx);
			box-shadow: 0 24rpx 62rpx rgba(43, 56, 92, .13);
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.hero-spark { animation: none; }
		.note-card { transition: none; }
	}

.project-filter-bar {
	margin-top: 20rpx;
	padding: 18rpx 24rpx;
	border-radius: 22rpx;
	background: rgba(255, 255, 255, .92);
	border: 1rpx solid rgba(79, 125, 243, .16);
	display: flex;
	align-items: center;
	justify-content: space-between;
	gap: 16rpx;
	flex-wrap: wrap;
}

.project-filter-text {
	font-size: 24rpx;
	font-weight: 600;
	color: #36455d;
}

.project-filter-actions {
	display: flex;
	align-items: center;
	gap: 20rpx;
	flex-shrink: 0;
}

.project-filter-link {
	font-size: 24rpx;
	font-weight: 600;
	color: #4f7df3;
}

/* 电脑与平板：内容列居中 */
.hero-card, .project-filter-bar, .note-list, .empty-card, .history-link, .create-entry, .summary-row { @include a3-desktop($a3-reading-max); }
</style>
