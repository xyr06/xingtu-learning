<template>
	<view class="import-page">
		<TimeBackground />
		<text class="heading">自己的题集，自己开始</text>
		<text class="description">上传 PDF、Word 自动识题，或粘贴 JSON、使用示例体验。核对后导入，仅自己可见，无需管理员审核。</text>
		<view class="document-panel">
			<text class="heading">文件自动识题</text>
			<text class="description">PDF / DOC / DOCX，单文件最多 10MB，PDF 最多 20 页。文件内容会发送至你配置的模型服务。</text>
			<input v-model="documentCourse" class="field" placeholder="课程名称" :maxlength="100" />
			<input v-model="documentTitle" class="field" placeholder="题集标题（可留空）" :maxlength="255" />
			<text v-if="capabilities && !capabilities.pdfConfigured" class="error">文件识题尚未启用，请配置模型服务并重启后端；仍可使用下方示例和 JSON 导入。</text>
			<!-- #ifdef H5 -->
			<button class="import-button" :disabled="uploading || !capabilities?.pdfConfigured" :loading="uploading" @click="chooseDocument">选择 PDF / Word 并识别</button>
			<!-- #endif -->
			<!-- #ifdef APP-PLUS -->
			<button class="import-button" :disabled="uploading || !capabilities?.pdfConfigured" :loading="uploading" @click="chooseNativeDocument">选择 PDF / Word 并识别</button>
			<!-- #endif -->
			<view v-if="jobs.length" class="job-list">
				<view v-for="item in jobs" :key="item.jobId" class="job" @click="selectJob(item.jobId)">
					<text>{{ item.fileName }} · {{ statusText(item.status) }}</text>
				</view>
			</view>
			<view v-if="job" class="job-detail">
				<text>{{ job.fileName }}：{{ job.message }}</text>
				<text v-if="job.status === 'ready'" class="description">识别结果已填入下方编辑区，可修改题干和补全答案后确认。题图请对照原文件核验。</text>
				<view class="actions">
					<button v-if="job.status !== 'imported'" class="import-chip" size="mini" :disabled="retrying" @click="retryJob">重新识别 / 恢复任务</button>
					<button v-if="!['queued', 'parsing'].includes(job.status)" class="import-chip" size="mini" @click="removeJob">删除原文件与识别记录</button>
				</view>
			</view>
		</view>
		<text class="heading">预览与编辑题目</text>
		<text class="description">识别完成后请核对答案。客观题可本地评分，主观题评分需要模型服务。</text>
		<view class="actions">
			<button class="import-chip" size="mini" @click="useExample">填入示例</button>
			<!-- #ifdef H5 -->
			<button class="import-chip" size="mini" @click="chooseJsonFile">选择 JSON 文件</button>
			<!-- #endif -->
		</view>
		<button v-if="job?.status === 'ready'" class="import-chip" size="mini" @click="showJson = !showJson">{{ showJson ? '收起 JSON 编辑' : '高级 JSON 编辑' }}</button>
		<textarea v-if="!job || showJson" v-model="source" class="editor" :maxlength="200000" placeholder="粘贴包含 courseName、title、questions 的 JSON。每道题包含 type、stem、options、answer、analysis、knowledgePoints。" />
		<text v-if="error" class="error">{{ error }}</text>
		<view v-if="preview" class="preview">
			<text class="heading">{{ preview.title || '个人题集' }}</text>
			<text>{{ preview.courseName || '计算机网络' }} · {{ preview.questions.length }} 道题</text>
			<view v-for="(question, index) in preview.questions" :key="index" class="question">
				<template v-if="job?.status === 'ready'">
					<text>第 {{ index + 1 }} 题</text>
					<picker :range="questionTypeNames" :value="questionTypes.indexOf(question.type || question.questionType)" @change="editQuestion(index, 'type', questionTypes[Number($event.detail.value)])">
						<view class="field">题型：{{ questionTypeNames[questionTypes.indexOf(question.type || question.questionType)] || '请选择' }}</view>
					</picker>
					<textarea class="question-field" :value="question.stem" :maxlength="10000" auto-height placeholder="题干" @input="editQuestion(index, 'stem', $event.detail.value)" />
					<textarea class="question-field" :value="(Array.isArray(question.options) ? question.options : []).join('\n')" :maxlength="10000" auto-height placeholder="选项，每行一个（非选择题可留空）" @input="editQuestion(index, 'options', $event.detail.value.split('\n').filter(line => line.trim()))" />
					<textarea class="question-field" :value="question.answer" :maxlength="10000" auto-height placeholder="答案（必填，缺失时请补全）" @input="editQuestion(index, 'answer', $event.detail.value)" />
					<textarea class="question-field" :value="question.analysis" :maxlength="10000" auto-height placeholder="解析（可选）" @input="editQuestion(index, 'analysis', $event.detail.value)" />
				</template>
				<text v-else>{{ index + 1 }}. {{ question.stem }}</text>
			</view>
		</view>
		<button class="import-button" type="primary" :disabled="!preview || !!error || saving" :loading="saving" @click="confirmImport">确认导入我的题集</button>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import TimeBackground from '@/components/TimeBackground.vue';
import { onShow, onHide, onUnload } from '@dcloudio/uni-app';
import { importPersonalSetApi } from '@/api/library.js';
import { getDocumentImportCapabilities, listDocumentImports, getDocumentImport, retryDocumentImport,
	deleteDocumentImport, confirmDocumentImport, uploadDocumentImport } from '@/api/document-import.js';
import example from '@/static/demo-question-set.json';
import { removeCachedData, userScopedCacheKey } from '@/utils/requestCache.js';
import { chooseAndroidQuestionDocument } from '@/utils/documentPicker.js';

const source = ref('');
const saving = ref(false);
const showJson = ref(false);
const questionTypes = ['single', 'multiple', 'judge', 'fill', 'subjective'];
const questionTypeNames = ['单选', '多选', '判断', '填空', '主观题'];
function editQuestion(index, key, value) {
	try {
		const edited = JSON.parse(source.value);
		edited.questions[index][key] = value;
		source.value = JSON.stringify(edited, null, 2);
	} catch { /* JSON 错误会在下方显示。 */ }
}
const capabilities = ref(null);
const documentCourse = ref('计算机网络');
const documentTitle = ref('');
const uploading = ref(false);
const retrying = ref(false);
const jobs = ref([]);
const job = ref(null);
let polling = null;
let visible = true;
let selection = 0;
const statusText = (status) => ({ queued: '等待识别', parsing: '正在识别', ready: '待你确认', failed: '识别失败', imported: '已导入' }[status] || status);
async function chooseNativeDocument() {
	let selected;
	try {
		selected = await chooseAndroidQuestionDocument();
		if (selected.extension !== 'pdf' && !capabilities.value?.textConfigured) throw new Error('Word 识题尚未配置文本模型服务');
		uploading.value = true;
		const result = await uploadDocumentImport({ filePath: selected.filePath, courseName: documentCourse.value, title: documentTitle.value || selected.name });
		source.value = '';
		await refreshJobs(); await selectJob(result.data.jobId);
	} catch (error) { if (!error.cancelled) uni.showToast({ title: error.message || '文件选择失败', icon: 'none' }); }
	finally { uploading.value = false; selected?.cleanup(); }
}
const stopPolling = () => { if (polling) clearTimeout(polling); polling = null; };

onShow(async () => {
	visible = true;
	try {
		capabilities.value = (await getDocumentImportCapabilities()).data;
		await refreshJobs();
		if (job.value) await selectJob(job.value.jobId, false);
	} catch { /* 请求层显示错误。 */ }
});
onHide(() => { visible = false; stopPolling(); selection++; });
onUnload(() => { visible = false; stopPolling(); selection++; });

async function refreshJobs() { jobs.value = (await listDocumentImports()).data || []; }
async function selectJob(id, replaceEditor = true) {
	stopPolling();
	const version = ++selection;
	try {
		const current = (await getDocumentImport(id)).data;
		if (!visible || version !== selection) return;
		const becameReady = job.value?.status !== 'ready' && current.status === 'ready';
		job.value = current;
		if (current.preview && (replaceEditor || becameReady)) source.value = JSON.stringify(current.preview, null, 2);
		if (['queued', 'parsing'].includes(current.status)) {
			polling = setTimeout(() => selectJob(id, false), 2500);
		} else await refreshJobs();
	} catch { /* 保留当前输入，允许用户手动恢复任务。 */ }
}
async function retryJob() {
	if (!job.value || retrying.value) return;
	retrying.value = true;
	try {
		await retryDocumentImport(job.value.jobId);
		await selectJob(job.value.jobId, false);
	} catch { /* 请求层显示错误。 */ }
	finally { retrying.value = false; }
}
async function removeJob() {
	if (!job.value) return;
	try {
		await deleteDocumentImport(job.value.jobId);
		stopPolling(); selection++; job.value = null;
		await refreshJobs();
	} catch { /* 请求层显示错误。 */ }
}
const parsed = computed(() => {
	if (!source.value.trim()) return { error: '' };
	try {
		const value = JSON.parse(source.value);
		if (!value || !Array.isArray(value.questions) || !value.questions.length || value.questions.length > 100) {
			return { error: '请提供 1 至 100 道题目。' };
		}
		if (value.questions.some(item => !item || typeof item !== 'object' || Array.isArray(item))) return { error: '题目格式不正确。' };
		if (value.questions.some(item => !String(item.stem || '').trim() || !String(item.answer || '').trim() || !questionTypes.includes(item.type || item.questionType))) {
			return { value, error: '请补全每道题的题干、答案和有效题型，再确认导入。' };
		}
		return { value };
	} catch {
		return { error: 'JSON 格式不正确，请检查引号和逗号，或先填入示例。' };
	}
});
const preview = computed(() => parsed.value.value);
const error = computed(() => parsed.value.error);
const detachJob = () => { stopPolling(); selection++; job.value = null; };
const useExample = () => { detachJob(); source.value = JSON.stringify(example, null, 2); };

// #ifdef H5
function chooseDocument() {
	const input = document.createElement('input');
	input.type = 'file'; input.accept = '.pdf,.doc,.docx';
	input.onchange = async () => {
		const file = input.files?.[0];
		if (!file) return;
		if (!/\.(pdf|docx?)$/i.test(file.name) || file.size > 10 * 1024 * 1024) {
			uni.showToast({ title: '请选择不超过 10MB 的 PDF 或 Word 文件', icon: 'none' }); return;
		}
		if (!/\.pdf$/i.test(file.name) && !capabilities.value?.textConfigured) {
			uni.showToast({ title: 'Word 识题尚未配置文本模型服务', icon: 'none' }); return;
		}
		uploading.value = true;
		try {
			const result = await uploadDocumentImport({ file, courseName: documentCourse.value, title: documentTitle.value });
			source.value = '';
			await refreshJobs();
			await selectJob(result.data.jobId);
		} catch (error) { uni.showToast({ title: error.message || '上传失败', icon: 'none' }); }
		finally { uploading.value = false; }
	};
	input.click();
}

function chooseJsonFile() {
	const input = document.createElement('input');
	input.type = 'file';
	input.accept = '.json,application/json';
	input.onchange = async () => {
		const file = input.files?.[0];
		if (!file) return;
		if (file.size > 200000) {
			uni.showToast({ title: 'JSON 文件不能超过 200KB', icon: 'none' });
			return;
		}
		try { const text = await file.text(); detachJob(); source.value = text; }
		catch { uni.showToast({ title: '文件读取失败', icon: 'none' }); }
	};
	input.click();
}
// #endif

async function confirmImport() {
	if (!preview.value || error.value || saving.value) return;
	saving.value = true;
	try {
		if (job.value) {
			if (job.value.status !== 'ready' && job.value.status !== 'imported') {
				uni.showToast({ title: '请等待识别完成，或切换到示例 / JSON 导入', icon: 'none' }); return;
			}
			await confirmDocumentImport(job.value.jobId, preview.value);
		} else await importPersonalSetApi(preview.value);
		removeCachedData(userScopedCacheKey('personalSets'));
		uni.redirectTo({ url: '/pages/library/personal-resources' });
	} catch {
		// 请求层显示服务端错误，保留输入方便修改或重试。
	} finally { saving.value = false; }
}
</script>

<style lang="scss" scoped>
.import-page { position: relative; isolation: isolate; min-height: 100vh; padding: calc(32rpx + var(--status-bar-height, 0px)) 32rpx calc(60rpx + env(safe-area-inset-bottom)); display: flex; flex-direction: column; gap: 28rpx; background: transparent; box-sizing: border-box; @include a3-desktop($a3-reading-max); }
.heading { display: block; font-size: 36rpx; font-weight: 700; line-height: 1.3; color: $a3-text-main; }
.document-panel .heading, .preview .heading { font-size: 30rpx; }
.description { color: $a3-text-muted; line-height: 1.7; font-size: 26rpx; }
.actions { display: flex; flex-wrap: wrap; gap: 16rpx; }
.actions button { margin: 0; }
.document-panel { display: flex; flex-direction: column; gap: 20rpx; padding: 32rpx 28rpx; background: $a3-bg-card; border: 1rpx solid $a3-border-light; border-radius: var(--a3-radius-lg); box-shadow: $a3-shadow-card; }
.field { height: 84rpx; padding: 0 24rpx; border: 1rpx solid $a3-border; border-radius: var(--a3-radius-md); background: $a3-bg-input; font-size: 26rpx; color: $a3-text-main; box-sizing: border-box; }
.job { padding: 20rpx 0; border-bottom: 1rpx solid $a3-border-light; color: $a3-accent; font-size: 26rpx; line-height: 1.5; }
.job:last-child { border-bottom: none; padding-bottom: 0; }
.job-detail { display: flex; flex-direction: column; gap: 16rpx; padding: 20rpx 24rpx; border-radius: var(--a3-radius-md); background: $a3-bg-input; font-size: 26rpx; line-height: 1.6; color: $a3-text-muted; }
.editor { box-sizing: border-box; width: 100%; height: 460rpx; padding: 24rpx; background: $a3-bg-input; border: 1rpx solid $a3-border; border-radius: var(--a3-radius-md); font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 24rpx; line-height: 1.6; color: $a3-text-main; }
.error { color: $a3-danger; font-size: 24rpx; line-height: 1.6; }
.preview { display: flex; flex-direction: column; gap: 16rpx; padding: 28rpx; background: $a3-bg-card; border: 1rpx solid $a3-border-light; border-radius: var(--a3-radius-lg); box-shadow: $a3-shadow-card; font-size: 26rpx; line-height: 1.7; color: $a3-text-muted; }
.question { padding-top: 20rpx; border-top: 1rpx solid $a3-border-light; line-height: 1.6; color: $a3-text-main; }
.question-field { box-sizing: border-box; width: 100%; margin-top: 16rpx; padding: 20rpx; min-height: 90rpx; border: 1rpx solid $a3-border; border-radius: var(--a3-radius-md); background: $a3-bg-input; font-size: 26rpx; color: $a3-text-main; }
button { width: 100%; margin: 0; }
.import-button { height: 88rpx; display: flex; align-items: center; justify-content: center; border-radius: var(--a3-radius-md); background: $a3-primary; color: #fff; font-size: 28rpx; font-weight: 600; line-height: 1; border: none; transition: opacity .15s ease, transform .15s ease; }
.import-button::after { border: none; }
.import-button[disabled] { background: $a3-bg-hover; color: $a3-text-sub; }
.import-chip { width: auto; margin: 0; padding: 0 28rpx; height: 64rpx; display: inline-flex; align-items: center; justify-content: center; border-radius: var(--a3-radius-md); background: $a3-bg-hover; color: $a3-text-main; font-size: 24rpx; line-height: 1; border: none; }
.import-chip::after { border: none; }
.import-chip[disabled] { color: $a3-text-sub; opacity: .6; }
@media (min-width: 768px) { .import-page { padding-top: 32px; gap: 24px; } .import-button { cursor: pointer; } .import-chip { cursor: pointer; } }
</style>
