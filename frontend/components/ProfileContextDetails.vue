<template>
    <view class="profile-context">
        <!-- 画像核心概览：拆分为课程标题、目标主区、基础水平与精简标签，不再堆成一整段文字 -->
        <view v-if="showSummary && hasSummaryHero" class="summary-hero">
            <view v-if="summaryInfo.course || summaryInfo.tags.length" class="hero-top">
                <view v-if="summaryInfo.course" class="course-badge">
                    <up-icon name="bookmark" size="13" color="#4560b5"></up-icon>
                    <text>{{ summaryInfo.course }}</text>
                </view>
                <text v-for="tag in summaryInfo.tags" :key="tag" class="hero-tag">{{ tag }}</text>
            </view>
            <view v-if="summaryInfo.goal" class="hero-goal">
                <text class="hero-kicker">学习目标</text>
                <text class="hero-goal-text">{{ summaryInfo.goal }}</text>
            </view>
            <view v-if="summaryInfo.foundation" class="hero-foundation">
                <text class="hero-kicker">当前基础</text>
                <text class="hero-foundation-text">{{ summaryInfo.foundation }}</text>
            </view>
            <text v-for="(note, idx) in summaryInfo.notes" :key="idx" class="hero-note">{{ note }}</text>
        </view>

        <!-- 核心时间与预算：按字段语义定制的 2x2 指标卡 -->
        <view class="metric-grid">
            <view class="metric-tile">
                <view class="tile-head">
                    <up-icon name="calendar" size="13" color="#526bc7"></up-icon>
                    <text class="tile-label">考试日期</text>
                </view>
                <text class="tile-value" :class="{ muted: examText === '未提供' }">{{ examText }}</text>
                <text v-if="scopeTag" class="tile-pill" :class="scopePending ? 'pill--warn' : 'pill--info'">{{ scopeTag }}</text>
            </view>

            <view class="metric-tile">
                <view class="tile-head">
                    <up-icon name="clock" size="13" color="#2b8a82"></up-icon>
                    <text class="tile-label">学习预算</text>
                </view>
                <text class="tile-value" :class="{ muted: !budgetHeadline }">{{ budgetHeadline || '待计算' }}</text>
                <text v-if="budgetSubline" class="tile-sub">{{ budgetSubline }}</text>
            </view>

            <view class="metric-tile">
                <view class="tile-head">
                    <up-icon name="calendar-fill" size="13" color="#6376a8"></up-icon>
                    <text class="tile-label">学习日期</text>
                </view>
                <view v-if="startDateDisplay || endDateDisplay" class="date-stack">
                    <view v-if="startDateDisplay" class="date-line">
                        <text class="date-tag date-tag--start">起</text>
                        <text class="date-val">{{ startDateDisplay }}</text>
                    </view>
                    <view v-if="endDateDisplay" class="date-line">
                        <text class="date-tag date-tag--end">止</text>
                        <text class="date-val" :class="{ muted: endDateDisplay === '待补充' }">{{ endDateDisplay }}</text>
                    </view>
                </view>
                <text v-else class="tile-value tile-value--sm muted">{{ missingText(profile, 'deadline') }}</text>
                <text v-if="periodNote" class="tile-sub">{{ periodNote }}</text>
            </view>

            <view class="metric-tile">
                <view class="tile-head">
                    <up-icon name="hourglass" size="13" color="#6d64c9"></up-icon>
                    <text class="tile-label">可投入时间</text>
                </view>
                <text class="tile-value tile-value--sm" :class="{ muted: budgetMissing }">{{ budgetState.weekday }}</text>
                <text v-if="budgetState.weekend" class="tile-pill"
                    :class="budgetState.weekendState === 'unknown' ? 'pill--warn' : 'pill--teal'">
                    {{ budgetState.weekend }}
                </text>
            </view>
        </view>

        <!-- 详细考试范围（仅当用户输入了较长具体范围时单独展示，短状态已并入考试日期卡） -->
        <view v-if="detailedScope" class="detail-strip">
            <text class="strip-label">考试与学习范围</text>
            <text class="strip-value">{{ detailedScope }}</text>
        </view>

        <!-- 未关联文件时的资料文字描述 -->
        <view v-if="description && !links.length" class="detail-strip">
            <text class="strip-label">资料说明（未关联文件）</text>
            <text class="strip-value">{{ description }}</text>
        </view>

        <!-- 已关联学习资料：默认折叠为精简摘要条，点击按钮展开或收起 -->
        <view v-if="links.length" class="materials-panel">
            <view class="materials-header" @click.stop="toggleMaterials">
                <view class="materials-header-left">
                    <view class="materials-icon">
                        <up-icon name="file-text" size="15" color="#4560b5"></up-icon>
                    </view>
                    <view class="materials-summary">
                        <text class="materials-title">已关联 {{ links.length }} 份学习资料</text>
                        <text v-if="materialTypeSummary" class="materials-meta">{{ materialTypeSummary }}</text>
                    </view>
                </view>
                <view class="materials-toggle">
                    <text>{{ materialsExpanded ? '收起' : '展开全部' }}</text>
                    <up-icon :name="materialsExpanded ? 'arrow-up' : 'arrow-down'" size="12" color="#4560b5"></up-icon>
                </view>
            </view>

            <view v-if="materialsExpanded" class="materials-list">
                <view v-for="(file, idx) in links" :key="file.materialId || idx" class="material-chip"
                    hover-class="material-chip--pressed" @click.stop="openFile(file)">
                    <text class="file-ext-tag" :class="extClass(file.title)">{{ extLabel(file.title) }}</text>
                    <text class="material-chip-title">{{ file.title }}</text>
                    <up-icon name="arrow-right" size="11" color="#8a97ad"></up-icon>
                </view>
            </view>
        </view>

        <!-- 实际学习记录 -->
        <view v-if="observations.length" class="detail-strip">
            <text class="strip-label">实际学习记录</text>
            <view class="obs-list">
                <text v-for="(item, index) in observations" :key="index" class="obs-item">
                    {{ item.date }} · {{ item.topic }} · 完成 {{ item.completionRate }}%
                </text>
            </view>
            <text class="context-note">完成记录用于调整安排，不代表已经掌握。</text>
        </view>

        <button v-if="editable" class="choose-materials" @click.stop="$emit('choose-materials')">
            {{ links.length ? '调整关联资料' : '关联已上传资料（可选）' }}
        </button>
    </view>
</template>

<script setup>
import { computed, ref, watch } from 'vue';
import { meaningful, timeBudget, scheduleRange, scheduleNote, examDateText, missingText, formatDate, toMinutes, parseProfileSummary } from '@/utils/profileSchedule.js';

const props = defineProps({
    profile: { type: Object, default: () => ({}) },
    showSummary: Boolean,
    editable: Boolean
});
defineEmits(['choose-materials']);

const links = computed(() => Array.isArray(props.profile.linkedMaterials) ? props.profile.linkedMaterials : []);
const summaryInfo = computed(() => parseProfileSummary(props.profile));
const hasSummaryHero = computed(() => Boolean(
    summaryInfo.value.course || summaryInfo.value.goal || summaryInfo.value.foundation
    || summaryInfo.value.tags.length || summaryInfo.value.notes.length
));
const materialsExpanded = ref(false);
watch(() => links.value.length, count => {
    // 超过 2 份默认收起，避免占满整屏；1–2 份也允许手动收起。
    materialsExpanded.value = count > 0 && count <= 2;
}, { immediate: true });
const toggleMaterials = () => { materialsExpanded.value = !materialsExpanded.value; };

const rawScope = computed(() => meaningful(props.profile.discoveryDetails?.examScope)
    ? props.profile.discoveryDetails.examScope.trim()
    : (props.profile.examDate ? '考试范围待确认' : ''));
const scopePending = computed(() => rawScope.value === '考试范围待确认');
const scopeTag = computed(() => rawScope.value && rawScope.value.length <= 12 ? rawScope.value : '');
const detailedScope = computed(() => rawScope.value && rawScope.value.length > 12 ? rawScope.value : '');

const description = computed(() => meaningful(props.profile.discoveryDetails?.materials) ? props.profile.discoveryDetails.materials : '');
const observations = computed(() => (props.profile.learningObservations || []).slice(0, 3));
const examText = computed(() => examDateText(props.profile));
const range = computed(() => scheduleRange(props.profile));
const period = computed(() => range.value ? range.value.text : '');
const learningDays = computed(() => toMinutes(props.profile.learningDays));
const totalBudget = computed(() => toMinutes(props.profile.totalBudgetMinutes));

const budgetHeadline = computed(() => {
    if (totalBudget.value !== null && totalBudget.value > 0) {
        const hours = totalBudget.value / 60;
        return Number.isInteger(hours) ? `${hours} 小时` : `${totalBudget.value} 分钟`;
    }
    if (learningDays.value !== null) return `${learningDays.value} 个学习日`;
    return '';
});
const budgetSubline = computed(() => {
    if (learningDays.value !== null && totalBudget.value !== null) {
        return `${learningDays.value} 个学习日 · ${totalBudget.value} 分钟`;
    }
    return '';
});

const periodNote = computed(() => learningDays.value !== null ? '' : scheduleNote(props.profile));
const startDateDisplay = computed(() => {
    if (range.value?.start) return formatDate(range.value.start);
    return meaningful(props.profile.startDate) ? formatDate(props.profile.startDate) : '';
});
const endDateDisplay = computed(() => {
    if (range.value?.end) return formatDate(range.value.end);
    return startDateDisplay.value ? '待补充' : '';
});

const budgetState = computed(() => timeBudget(props.profile));
const budgetMissing = computed(() => budgetState.value.fallback && !budgetState.value.weekend
    && (budgetState.value.weekday === '待补充' || budgetState.value.weekday === '暂不确定'));

const extLabel = (title = '') => {
    const m = /\.([a-z0-9]+)$/i.exec(String(title || '').trim());
    return m ? m[1].toUpperCase() : 'FILE';
};
const extClass = (title = '') => {
    const ext = extLabel(title);
    if (ext === 'PDF') return 'ext--pdf';
    if (ext === 'PPTX' || ext === 'PPT') return 'ext--pptx';
    return 'ext--other';
};
const materialTypeSummary = computed(() => {
    if (!links.value.length) return '';
    const counts = {};
    links.value.forEach(file => {
        const ext = extLabel(file.title);
        counts[ext] = (counts[ext] || 0) + 1;
    });
    return Object.entries(counts).map(([ext, n]) => `${n} ${ext}`).join(' · ');
});

const openFile = file => uni.navigateTo({ url: `/pages/profile/developer-material-detail?id=${encodeURIComponent(file.materialId)}` });
</script>

<style scoped>
.profile-context { display: flex; flex-direction: column; gap: 20rpx; margin-top: 16rpx; min-width: 0; overflow-wrap: anywhere; }

/* 画像核心概览卡 */
.summary-hero { display: flex; flex-direction: column; gap: 14rpx; padding: 20rpx 22rpx; border-radius: 20rpx; background: linear-gradient(135deg, rgba(98, 117, 214, .09), rgba(71, 173, 165, .05)); border: 1rpx solid rgba(98, 117, 214, .14); }
.hero-top { display: flex; flex-wrap: wrap; align-items: center; gap: 10rpx; }
.course-badge { display: inline-flex; align-items: center; gap: 6rpx; padding: 5rpx 14rpx; border-radius: 999rpx; background: #ffffff; color: #3952a3; font-size: 23rpx; font-weight: 700; box-shadow: 0 2rpx 8rpx rgba(57, 82, 163, .08); }
.hero-tag { padding: 4rpx 14rpx; border-radius: 999rpx; background: rgba(43, 138, 130, .12); color: #247b74; font-size: 21rpx; font-weight: 600; }
.hero-goal { display: flex; flex-direction: column; gap: 4rpx; }
.hero-kicker { font-size: 20rpx; font-weight: 600; color: #7c8aa5; }
.hero-goal-text { font-size: 30rpx; font-weight: 700; line-height: 1.45; color: #22304a; }
.hero-foundation { display: flex; flex-direction: column; gap: 4rpx; padding-top: 10rpx; border-top: 1rpx dashed rgba(82, 107, 199, .16); }
.hero-foundation-text { font-size: 25rpx; line-height: 1.55; color: #34435d; }
.hero-note { font-size: 23rpx; line-height: 1.55; color: #5f708d; }

/* 2x2 指标卡网格 */
.metric-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14rpx; }
.metric-tile { display: flex; flex-direction: column; gap: 8rpx; padding: 18rpx 20rpx; border-radius: 20rpx; background: #f7f9fe; border: 1rpx solid rgba(82, 107, 199, .10); min-width: 0; }
.tile-head { display: flex; align-items: center; gap: 8rpx; }
.tile-label { font-size: 22rpx; color: #7e8ca6; }
.tile-value { font-size: 30rpx; font-weight: 700; color: #22304a; line-height: 1.35; }
.tile-value--sm { font-size: 26rpx; }
.tile-value.muted { color: #9aa6ba; font-weight: 500; }
.date-stack { display: flex; flex-direction: column; gap: 8rpx; margin-top: 2rpx; }
.date-line { display: flex; align-items: center; gap: 10rpx; }
.date-tag { flex-shrink: 0; width: 34rpx; height: 34rpx; border-radius: 10rpx; font-size: 20rpx; font-weight: 700; line-height: 34rpx; text-align: center; }
.date-tag--start { background: rgba(43, 138, 130, .14); color: #247b74; }
.date-tag--end { background: rgba(82, 107, 199, .14); color: #3d58a8; }
.date-val { font-size: 26rpx; font-weight: 700; color: #22304a; line-height: 1.3; }
.date-val.muted { color: #9aa6ba; font-weight: 500; }
.tile-sub { font-size: 21rpx; color: #6c7d99; line-height: 1.4; }
.tile-pill { align-self: flex-start; padding: 3rpx 12rpx; border-radius: 999rpx; font-size: 20rpx; font-weight: 600; line-height: 1.45; }
.pill--warn { background: rgba(204, 132, 46, .13); color: #a46418; }
.pill--teal { background: rgba(43, 138, 130, .13); color: #247b74; }
.pill--info { background: rgba(82, 107, 199, .12); color: #3d58a8; }

/* 补充明细条 */
.detail-strip { display: flex; flex-direction: column; gap: 8rpx; padding: 16rpx 20rpx; border-radius: 18rpx; background: #f8fafd; border: 1rpx solid rgba(76, 91, 123, .08); }
.strip-label { font-size: 22rpx; color: #7e8ca6; font-weight: 600; }
.strip-value { font-size: 25rpx; color: #2c3a52; line-height: 1.6; }
.obs-list { display: flex; flex-direction: column; gap: 6rpx; }
.obs-item { font-size: 24rpx; color: #34435d; line-height: 1.5; }
.context-note { font-size: 21rpx; color: #8c99b0; }

/* 关联资料折叠面板 */
.materials-panel { border-radius: 20rpx; background: #f5f8ff; border: 1rpx solid rgba(69, 96, 181, .12); overflow: hidden; }
.materials-header { display: flex; align-items: center; justify-content: space-between; gap: 14rpx; padding: 18rpx 20rpx; cursor: pointer; }
.materials-header-left { display: flex; align-items: center; gap: 14rpx; min-width: 0; flex: 1; }
.materials-icon { flex-shrink: 0; width: 56rpx; height: 56rpx; border-radius: 16rpx; background: rgba(69, 96, 181, .12); display: flex; align-items: center; justify-content: center; }
.materials-summary { display: flex; flex-direction: column; gap: 2rpx; min-width: 0; }
.materials-title { font-size: 26rpx; font-weight: 700; color: #263654; }
.materials-meta { font-size: 21rpx; color: #6e7f9d; }
.materials-toggle { flex-shrink: 0; display: flex; align-items: center; gap: 6rpx; padding: 8rpx 16rpx; border-radius: 999rpx; background: #ffffff; color: #4560b5; font-size: 22rpx; font-weight: 600; border: 1rpx solid rgba(69, 96, 181, .16); }

.materials-list { display: flex; flex-direction: column; gap: 10rpx; padding: 4rpx 18rpx 18rpx; border-top: 1rpx solid rgba(69, 96, 181, .08); }
.material-chip { display: flex; align-items: center; gap: 12rpx; padding: 14rpx 16rpx; border-radius: 14rpx; background: #ffffff; border: 1rpx solid rgba(69, 96, 181, .09); cursor: pointer; }
.material-chip--pressed { background: #eaf0fd; }
.file-ext-tag { flex-shrink: 0; padding: 2rpx 10rpx; border-radius: 8rpx; font-size: 19rpx; font-weight: 700; letter-spacing: 0.5rpx; }
.ext--pdf { background: rgba(196, 86, 86, .12); color: #b24141; }
.ext--pptx { background: rgba(209, 122, 46, .14); color: #ad611c; }
.ext--other { background: rgba(69, 96, 181, .12); color: #3f5aa8; }
.material-chip-title { flex: 1; min-width: 0; font-size: 24rpx; color: #2c3c58; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.choose-materials { margin: 0; min-height: 44px; padding: 12rpx 18rpx; border-radius: 16rpx; background: #edf2fb; color: #3f609b; font-size: 25rpx; font-weight: 600; text-align: center; }
.choose-materials::after { border: 0; }
</style>
