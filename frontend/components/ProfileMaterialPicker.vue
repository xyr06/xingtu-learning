<template>
    <view v-if="open" class="material-mask" @click.self="close">
        <view class="material-sheet">
            <view class="sheet-head">
                <text class="sheet-title">选择学习资料</text>
                <button @click="close">关闭</button>
            </view>
            <text class="sheet-caption">选择已就绪并读到内容的资料用于画像和学习安排，最多 {{ MAX_SELECTION }} 份，也可以暂不关联。</text>
            <view class="sheet-tools">
                <button :disabled="uploading" @click="chooseUpload">{{ uploadLabel }}</button>
                <button v-if="readyItems.length" :disabled="loading || uploading" @click="toggleSelectAll">{{ allReadyChosen ? '清空已选' : `全选可用（${Math.min(readyItems.length, MAX_SELECTION)}）` }}</button>
                <button :disabled="loading" @click="load">刷新</button>
            </view>
            <view v-if="items.length" class="sheet-summary">
                <text>已选 {{ chosen.length }} / {{ MAX_SELECTION }}</text>
                <text>已就绪 {{ readyItems.length }}</text>
                <text v-if="processingCount" class="summary-processing">处理中 {{ processingCount }}</text>
                <text v-if="failedCount" class="summary-failed">失败 {{ failedCount }}</text>
            </view>
            <text v-if="error" class="sheet-error">{{ error }}</text>
            <scroll-view scroll-y class="material-list">
                <text v-if="loading && !items.length" class="sheet-empty">正在读取资料…</text>
                <text v-else-if="!items.length" class="sheet-empty">还没有资料。可以上传课件（PDF/PPTX/DOCX/TXT/图片），或关闭后直接描述手头的资料。</text>
                <view v-for="item in items" :key="item.id" class="file-entry">
                    <button class="file-row" :class="{ selected: chosen.includes(item.id), unavailable: !ready(item) }" @click="toggle(item)">
                        <text class="file-check">{{ chosen.includes(item.id) ? '✓' : ready(item) ? '○' : '·' }}</text>
                        <view class="file-copy">
                            <text class="file-title">{{ item.title || item.fileName }}</text>
                            <view class="file-meta">
                                <text class="file-badge" :class="`badge--${statusTone(item)}`">{{ statusLabel(item) }}</text>
                                <text v-if="metaText(item)" class="file-state">{{ metaText(item) }}</text>
                            </view>
                            <text v-if="detailNote(item)" class="file-note" :class="`note--${statusTone(item)}`">{{ detailNote(item) }}</text>
                        </view>
                    </button>
                    <button v-if="canRetry(item)" class="retry-btn" :disabled="retryingId === item.id" @click="retry(item)">
                        {{ retryingId === item.id ? '重试中…' : '重新处理' }}
                    </button>
                </view>
            </scroll-view>
            <button class="material-confirm" :disabled="loading || uploading" @click="confirm">
                {{ chosen.length ? `使用这 ${chosen.length} 份资料` : '暂不关联，继续' }}
            </button>
        </view>
    </view>
</template>
<script setup>
import { ref, computed, watch, onBeforeUnmount } from 'vue';
import { listAgentMaterials, uploadAgentMaterial, retryAgentMaterial, materialErrorText } from '@/api/developer.js';
import { BASE_URL } from '@/api/request.js';

const MAX_SELECTION = 12;
const props = defineProps({
    open: Boolean,
    courseName: { type: String, default: '' },
    selectedIds: { type: Array, default: () => [] }
});
const emit = defineEmits(['close', 'confirm']);

const items = ref([]);
const chosen = ref([]);
const loading = ref(false);
const uploading = ref(false);
const uploadProgress = ref({ done: 0, total: 0 });
const retryingId = ref('');
const error = ref('');

let generation = 0;
let timer = null;
let login = '';
let backend = '';

const stop = () => { if (timer) clearTimeout(timer); timer = null; };
const current = () => props.open && login === (uni.getStorageSync('token') || '') && backend === BASE_URL;

// 只有状态 READY、索引就绪且确认读到可引用片段（quotable !== false）时才允许勾选。
const ready = item => item.status === 'READY' && item.indexReady !== false && item.quotable !== false;
const isProcessing = item => item.status === 'PROCESSING' || (item.status === 'READY' && item.indexReady === false);
const isFailed = item => item.status === 'FAILED' || (item.status === 'READY' && item.indexReady !== false && item.quotable === false);
const canRetry = item => (item.status === 'FAILED' && item.retryable !== false)
    || (item.status === 'READY' && item.indexReady !== false && item.quotable === false);

const readyItems = computed(() => items.value.filter(ready));
const processingCount = computed(() => items.value.filter(isProcessing).length);
const failedCount = computed(() => items.value.filter(isFailed).length);
const allReadyChosen = computed(() => {
    const cap = readyItems.value.slice(0, MAX_SELECTION);
    return cap.length > 0 && cap.every(item => chosen.value.includes(item.id));
});
const uploadLabel = computed(() => {
    if (!uploading.value) return '上传资料';
    const { done, total } = uploadProgress.value;
    return total > 1 ? `上传中（${done}/${total}）…` : '正在上传…';
});

const statusTone = item => {
    if (ready(item)) return 'ready';
    if (isProcessing(item)) return 'processing';
    if (isFailed(item)) return 'failed';
    return 'muted';
};

const statusLabel = item => {
    if (ready(item)) return '已就绪';
    if (item.status === 'PROCESSING') return '处理中';
    if (item.status === 'READY' && item.indexReady === false) return '索引中';
    if (item.status === 'READY' && item.quotable === false) return '暂无可读内容';
    if (item.status === 'FAILED') return '处理失败';
    if (item.status === 'SUPERSEDED') return '已替换';
    return '暂不可用';
};

const metaText = item => {
    const parts = [];
    if (item.fileType) parts.push(String(item.fileType).toUpperCase());
    if (Number(item.pageCount) > 0) parts.push(`${item.pageCount} 页`);
    if (ready(item) && Number(item.segmentCount) > 0) parts.push(`${item.segmentCount} 段可读`);
    return parts.join(' · ');
};

const detailNote = item => {
    if (ready(item)) return '';
    if (item.status === 'PROCESSING') return item.failureMessage || '正在解析与建立索引，完成后即可勾选';
    if (item.status === 'READY' && item.indexReady === false) return '文本已抽取，正在建立检索索引，稍后自动刷新';
    if (item.status === 'READY' && item.quotable === false) return '未提取到可引用文本，建议重新处理或更换清晰版本';
    if (item.status === 'FAILED') return item.failureMessage || '解析失败，可点击重新处理';
    if (item.status === 'SUPERSEDED') return '该版本已被替换，请选择最新就绪版本';
    return '';
};

const load = async () => {
    if (!current() || loading.value) return;
    const version = generation;
    loading.value = true;
    error.value = '';
    try {
        const response = await listAgentMaterials({ size: 50 });
        if (version !== generation || !current()) return;
        const data = response.data;
        items.value = Array.isArray(data) ? data : (data?.items || data?.records || data?.list || []);
        if (items.value.some(isProcessing)) {
            stop();
            timer = setTimeout(load, 1800);
        }
    } catch (e) {
        if (version === generation && current()) error.value = materialErrorText(e);
    } finally {
        if (version === generation) loading.value = false;
    }
};

const toggle = item => {
    if (!ready(item)) {
        if (isProcessing(item)) error.value = `「${item.title || item.fileName}」正在处理中，完成后即可勾选。`;
        else if (isFailed(item)) error.value = `「${item.title || item.fileName}」暂不可用：${detailNote(item)}`;
        else error.value = `「${item.title || item.fileName}」已替换或暂不可用，请选择已就绪版本。`;
        return;
    }
    error.value = '';
    if (chosen.value.includes(item.id)) {
        chosen.value = chosen.value.filter(id => id !== item.id);
    } else if (chosen.value.length < MAX_SELECTION) {
        chosen.value = [...chosen.value, item.id];
    } else {
        error.value = `最多选择 ${MAX_SELECTION} 份资料。`;
    }
};

const toggleSelectAll = () => {
    error.value = '';
    if (allReadyChosen.value) {
        chosen.value = [];
        return;
    }
    chosen.value = readyItems.value.slice(0, MAX_SELECTION).map(item => item.id);
    if (readyItems.value.length > MAX_SELECTION) {
        error.value = `已自动选择前 ${MAX_SELECTION} 份已就绪资料（单次最多 ${MAX_SELECTION} 份）。`;
    }
};

const close = () => { generation++; stop(); emit('close'); };

const confirm = () => {
    if (!current()) return close();
    const selected = items.value.filter(item => chosen.value.includes(item.id) && ready(item));
    if (selected.length !== chosen.value.length) {
        chosen.value = selected.map(item => item.id);
        error.value = '部分已选资料尚未就绪或已更新，已自动移除不可用项，请核对后再确认。';
        return;
    }
    stop();
    emit('confirm', {
        ids: selected.map(item => item.id),
        titles: selected.map(item => item.title || item.fileName)
    });
};

const retry = async item => {
    if (retryingId.value || !current()) return;
    retryingId.value = item.id;
    error.value = '';
    try {
        await retryAgentMaterial(item.id);
        await load();
    } catch (e) {
        if (current()) error.value = materialErrorText(e);
    } finally {
        retryingId.value = '';
    }
};

const chooseUpload = () => {
    if (uploading.value || !current()) return;
    // #ifdef H5
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = '.pdf,.pptx,.docx,.txt,.md,.markdown,.png,.jpg,.jpeg,.webp';
    input.multiple = true;
    input.onchange = async () => {
        const files = Array.from(input.files || []);
        if (!files.length) return;
        const version = generation;
        uploading.value = true;
        uploadProgress.value = { done: 0, total: files.length };
        error.value = '';
        const failures = [];
        try {
            for (const file of files) {
                if (version !== generation || !current()) break;
                try {
                    await uploadAgentMaterial({ file, courseName: props.courseName });
                } catch (e) {
                    failures.push(`${file.name}：${materialErrorText(e)}`);
                }
                uploadProgress.value = { done: uploadProgress.value.done + 1, total: files.length };
            }
            if (version === generation && current()) {
                await load();
                if (failures.length) error.value = failures.join('；');
            }
        } finally {
            if (version === generation) {
                uploading.value = false;
                uploadProgress.value = { done: 0, total: 0 };
            }
            input.value = '';
        }
    };
    input.click();
    return;
    // #endif
    error.value = '请先在 H5 上传资料，再回到这里选择。';
};

watch(() => props.open, open => {
    generation++;
    stop();
    loading.value = false;
    uploading.value = false;
    uploadProgress.value = { done: 0, total: 0 };
    retryingId.value = '';
    if (open) {
        login = uni.getStorageSync('token') || '';
        backend = BASE_URL;
        items.value = [];
        chosen.value = [...new Set(Array.isArray(props.selectedIds) ? props.selectedIds : [])];
        error.value = '';
        void load();
    }
});

onBeforeUnmount(() => { generation++; stop(); });
</script>
<style scoped>
.material-mask{position:fixed;inset:0;z-index:9999;background:rgba(28,38,59,.38);display:flex;align-items:flex-end;justify-content:center;padding:20px 12px calc(24px + var(--window-bottom, 0px) + env(safe-area-inset-bottom));box-sizing:border-box;backdrop-filter:blur(4px)}
.material-sheet{width:100%;max-width:600px;max-height:calc(100vh - 44px - var(--window-bottom, 0px));display:flex;flex-direction:column;gap:16rpx;border-radius:32rpx;padding:28rpx;box-sizing:border-box;background:#fcfdff;color:#26354c}
.sheet-head,.sheet-tools{display:flex;align-items:center;justify-content:space-between;gap:12rpx;flex-wrap:wrap}
.sheet-title{font-size:32rpx;font-weight:700}
.sheet-caption,.sheet-empty{font-size:24rpx;line-height:1.65;color:#7a89a1}
.sheet-summary{display:flex;flex-wrap:wrap;gap:10rpx 18rpx;padding:12rpx 16rpx;border-radius:14rpx;background:#f3f6fb;font-size:23rpx;color:#4a5a75}
.summary-processing{color:#a86b24}
.summary-failed{color:#af5261}
.material-sheet button{font-size:25rpx;margin:0;min-height:44px}
.sheet-head button,.sheet-tools button{padding:8rpx 20rpx}
.material-list{max-height:45vh;min-height:100px;flex:1}
.file-entry{display:flex;align-items:center;gap:10rpx;margin-bottom:14rpx}
.file-row{flex:1;min-width:0;display:flex;align-items:flex-start;gap:16rpx;padding:16rpx 18rpx;text-align:left;border-radius:18rpx;background:#f3f5fa;white-space:normal;line-height:1.55}
.file-row.selected{background:#e8edff;color:#3d4fa6}
.file-row.unavailable{background:#f7f8fb;color:#78859b}
.file-copy{flex:1;min-width:0;display:flex;flex-direction:column;gap:6rpx;overflow-wrap:anywhere}
.file-title{font-size:26rpx;font-weight:600;color:inherit}
.file-meta{display:flex;flex-wrap:wrap;align-items:center;gap:8rpx 12rpx}
.file-badge{padding:2rpx 12rpx;border-radius:999rpx;font-size:20rpx;font-weight:600;line-height:1.5}
.badge--ready{background:rgba(47,143,136,.14);color:#247b74}
.badge--processing{background:rgba(205,137,43,.15);color:#9f641c}
.badge--failed{background:rgba(175,82,97,.14);color:#af5261}
.badge--muted{background:#e8edf5;color:#7a89a1}
.file-state{font-size:22rpx;color:#7a89a1}
.file-note{font-size:22rpx;line-height:1.45;color:#7a89a1}
.note--processing{color:#9f641c}
.note--failed{color:#af5261}
.file-check{font-size:28rpx;line-height:1.3;flex-shrink:0}
.retry-btn{flex-shrink:0;padding:8rpx 16rpx;border-radius:14rpx;background:#fff0f2;color:#af5261;font-size:23rpx}
.sheet-error{font-size:24rpx;color:#af5261;line-height:1.55}
.material-confirm{flex-shrink:0;padding:16rpx;background:linear-gradient(110deg,#7771d6,#73afb1);color:#fff;font-weight:600;border-radius:20rpx}
.material-sheet button::after{border:0}
</style>
