<template>
    <view class="pac">
        <ArtifactCardHead :title="profile.courseName || '待确认课程'" tag="学习画像" icon="account" />

        <view class="pac-goal">
            <text class="pac-goal-label">学习目标</text>
            <text class="pac-goal-text" :class="{ 'pac-value--muted': !goalKnown }">{{ goalText }}</text>
        </view>

        <view class="pac-stats">
            <view class="pac-stat">
                <view class="pac-stat-label">
                    <up-icon name="level" size="13" color="#8794ab"></up-icon>
                    <text>基础水平</text>
                </view>
                <text class="pac-stat-value" :class="{ 'pac-value--muted': !foundationKnown }">{{ foundationText }}</text>
            </view>
            <view class="pac-stat">
                <view class="pac-stat-label">
                    <up-icon name="clock" size="13" color="#8794ab"></up-icon>
                    <text>可投入时间</text>
                </view>
                <text class="pac-stat-value" :class="{ 'pac-value--muted': budgetMissing }">{{ budget.weekday }}</text>
                <text v-if="budget.weekend" class="pac-stat-note" :class="{ 'pac-stat-note--pending': budget.weekendState === 'unknown' }">{{ budget.weekend }}</text>
            </view>
        </view>

        <view v-if="weakPoints.length" class="pac-weak">
            <view class="pac-section-label">
                <up-icon name="info-circle" size="13" color="#c4673f"></up-icon>
                <text>薄弱点</text>
            </view>
            <view v-for="(item,index) in weakPoints" :key="index" class="pac-weak-item">
                <text class="pac-weak-index">{{ index + 1 }}</text>
                <text class="pac-weak-text">{{ item }}</text>
            </view>
        </view>

        <view v-if="rows.length || links.length || observations.length" class="pac-rows">
            <view v-for="row in rows" :key="row.label" class="pac-row">
                <text class="pac-row-label">{{ row.label }}</text>
                <view class="pac-row-body">
                    <text :class="{ 'pac-value--muted': row.muted }">{{ row.value }}</text>
                    <text v-if="row.note" class="pac-pill">{{ row.note }}</text>
                    <text v-if="row.provenance" class="pac-source">{{ row.provenance }}</text>
                </view>
            </view>
            <view v-if="links.length" class="pac-row pac-row--materials">
                <view class="pac-materials-head" @click.stop="materialsExpanded = !materialsExpanded">
                    <text class="pac-row-label">学习资料（{{ links.length }}）</text>
                    <view class="pac-materials-toggle">
                        <text>{{ materialsExpanded ? '收起' : `展开全部 ${links.length} 份` }}</text>
                        <up-icon :name="materialsExpanded ? 'arrow-up' : 'arrow-down'" size="11" color="#3f609b"></up-icon>
                    </view>
                </view>
                <view v-if="materialsExpanded" class="pac-row-body pac-col">
                    <view v-for="file in links" :key="file.materialId" class="pac-file" hover-class="pac-file--pressed"
                        @click.stop="openFile(file)">
                        <up-icon name="file-text" size="14" color="#3f609b"></up-icon>
                        <text class="pac-file-name">{{ file.title }}</text>
                        <up-icon name="arrow-right" size="11" color="#8a97ad"></up-icon>
                    </view>
                </view>
            </view>
            <view v-if="observations.length" class="pac-row">
                <text class="pac-row-label">学习记录</text>
                <view class="pac-row-body pac-col">
                    <text v-for="(item,index) in observations" :key="index" class="pac-record">
                        {{ item.date }} · {{ item.topic }} · 完成 {{ item.completionRate }}%
                    </text>
                    <text class="pac-hint">完成记录用于调整安排，不代表已经掌握。</text>
                </view>
            </view>
        </view>

        <view v-if="editable" class="pac-link-button" hover-class="pac-link-button--pressed"
            @click.stop="$emit('choose-materials')">
            <up-icon name="edit-pen" size="14" color="#3f609b"></up-icon>
            <text>{{ links.length ? '调整关联资料' : '关联已上传资料（可选）' }}</text>
        </view>
    </view>
</template>
<script setup>
import { computed, ref, watch } from 'vue';
import ArtifactCardHead from '@/components/ArtifactCardHead.vue';
import { meaningful, timeBudget, scheduleRange, scheduleNote, examDateText, missingText, displayField, formatDate } from '@/utils/profileSchedule.js';
const props = defineProps({ profile: { type: Object, default: () => ({}) }, editable: Boolean });
defineEmits(['choose-materials']);

const provenanceLabels = {
    USER_REPORTED: '用户自述', USER_UNSPECIFIED: '用户暂未确定', ACTIVITY: '学习记录', INFERRED: '推断'
};
const provenanceOf = key => provenanceLabels[props.profile.fieldProvenance?.[key]] || '';

const weakPoints = computed(() => {
    const value = props.profile.weakPoints;
    if (Array.isArray(value)) return value.filter(Boolean);
    return meaningful(value) ? [value] : [];
});
const links = computed(() => Array.isArray(props.profile.linkedMaterials) ? props.profile.linkedMaterials : []);
const materialsExpanded = ref(false);
watch(() => links.value.length, count => { materialsExpanded.value = count > 0 && count <= 2; }, { immediate: true });
const observations = computed(() => (props.profile.learningObservations || []).slice(0, 3));
const goalKnown = computed(() => meaningful(props.profile.learningGoal));
const foundationKnown = computed(() => meaningful(props.profile.foundationLevel));
const goalText = computed(() => displayField(props.profile, 'learningGoal'));
const foundationText = computed(() => displayField(props.profile, 'foundationLevel'));
const budget = computed(() => timeBudget(props.profile));
const budgetMissing = computed(() => budget.value.fallback && !budget.value.weekend && (budget.value.weekday === '待补充' || budget.value.weekday === '暂不确定'));

const hasField = key => {
    const value = props.profile?.[key];
    return Array.isArray(value) ? value.length > 0 || props.profile.fieldProvenance?.[key] === 'USER_UNSPECIFIED'
        : value !== null && value !== undefined && String(value).trim() !== '';
};

// 左标签右内容的短字段；空字段不占位。
const rows = computed(() => {
    const list = [];
    const range = scheduleRange(props.profile);
    if (range) {
        list.push({ label: '学习日期', value: range.text, note: scheduleNote(props.profile) });
    } else if (meaningful(props.profile.startDate)) {
        list.push({ label: '学习日期', value: `${formatDate(props.profile.startDate)} 起（截止日待补充）`, muted: true });
    } else {
        list.push({ label: '学习日期', value: missingText(props.profile, 'deadline'), muted: true });
    }
    // 考试日与计划截止分开显示；deadline 不是考试日，不能互相顶替。
    const exam = examDateText(props.profile);
    list.push({ label: '考试日期', value: exam, muted: exam === '未提供' });
    const scope = props.profile.discoveryDetails?.examScope;
    if (meaningful(scope)) list.push({ label: '考试与范围', value: scope.trim() });
    const materials = props.profile.discoveryDetails?.materials;
    if (meaningful(materials) && !links.value.length) list.push({ label: '资料说明', value: materials.trim() });
    const extra = [
        { key: 'availableSlots', label: '可用时段' },
        { key: 'resourcePreference', label: '资源偏好' },
        { key: 'learningHistory', label: '学习经历' }
    ];
    extra.forEach(field => {
        if (hasField(field.key)) {
            const value = props.profile[field.key];
            list.push({
                label: field.label,
                value: Array.isArray(value) ? (value.length ? value.join('、') : '待补充') : (value || '待补充'),
                provenance: provenanceOf(field.key)
            });
        }
    });
    return list;
});

const openFile = file => uni.navigateTo({ url: `/pages/profile/developer-material-detail?id=${encodeURIComponent(file.materialId)}` });
</script>
<style scoped>
.pac { display: flex; flex-direction: column; gap: 22rpx; min-width: 0; }

/* 学习目标：整卡最重的一句 */
.pac-goal { display: flex; flex-direction: column; gap: 4rpx; padding: 18rpx 22rpx; border-radius: 0 18rpx 18rpx 0; border-left: 6rpx solid #6678d9; background: linear-gradient(90deg, rgba(102, 120, 217, .11), rgba(83, 185, 177, .07)); }
.pac-goal-label { color: #7f8ca6; font-size: 21rpx; }
.pac-goal-text { font-size: 30rpx; font-weight: 700; line-height: 1.45; color: #22304a; overflow-wrap: anywhere; }

/* 两个核心指标 */
.pac-stats { display: flex; gap: 14rpx; }
.pac-stat { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 6rpx; padding: 16rpx 20rpx; border-radius: 18rpx; background: #ffffff; border: 1rpx solid rgba(76, 91, 123, .08); }
.pac-stat-label { display: flex; align-items: center; gap: 6rpx; color: #8794ab; font-size: 22rpx; }
.pac-stat-value { font-size: 27rpx; font-weight: 700; line-height: 1.4; color: #22304a; overflow-wrap: anywhere; }
.pac-stat-note { font-size: 22rpx; line-height: 1.5; color: #2f8f88; }
.pac-stat-note--pending { color: #b06a48; }

/* 薄弱点：编号列表 */
.pac-weak { display: flex; flex-direction: column; gap: 10rpx; }
.pac-section-label { display: flex; align-items: center; gap: 8rpx; color: #b06a48; font-size: 22rpx; font-weight: 600; }
.pac-weak-item { display: flex; align-items: flex-start; gap: 12rpx; }
.pac-weak-index { flex-shrink: 0; min-width: 32rpx; height: 32rpx; padding: 0 8rpx; box-sizing: border-box; border-radius: 999rpx; background: rgba(196, 103, 63, .12); color: #c4673f; font-size: 20rpx; font-weight: 700; line-height: 32rpx; text-align: center; }
.pac-weak-text { flex: 1; min-width: 0; font-size: 26rpx; line-height: 1.6; color: #2b3850; overflow-wrap: anywhere; }

/* 明细：左标签右内容，细分隔线 */
.pac-rows { border-top: 1rpx solid rgba(76, 91, 123, .09); }
.pac-row { display: flex; align-items: flex-start; gap: 16rpx; padding: 16rpx 0; border-bottom: 1rpx solid rgba(76, 91, 123, .07); }
.pac-row:last-child { border-bottom: 0; padding-bottom: 4rpx; }
.pac-row-label { flex-shrink: 0; width: 160rpx; color: #8794ab; font-size: 23rpx; line-height: 1.6; }
.pac-row-body { flex: 1; min-width: 0; display: flex; flex-wrap: wrap; align-items: center; gap: 8rpx 12rpx; font-size: 26rpx; line-height: 1.6; color: #2b3850; overflow-wrap: anywhere; }
.pac-col { flex-direction: column; align-items: stretch; gap: 10rpx; }
.pac-value--muted { color: #9aa5b7; font-weight: 400; }
.pac-pill { padding: 2rpx 14rpx; border-radius: 999rpx; background: rgba(83, 185, 177, .14); color: #2f8f88; font-size: 21rpx; font-weight: 600; line-height: 1.5; }
.pac-source { padding: 2rpx 12rpx; border-radius: 999rpx; background: #f0f3f8; color: #8794ab; font-size: 20rpx; line-height: 1.5; }
.pac-record { color: #2b3850; }
.pac-hint { color: #9aa5b7; font-size: 22rpx; }

/* 资料：可折叠文件条 */
.pac-row--materials { flex-direction: column; gap: 12rpx; }
.pac-materials-head { width: 100%; display: flex; align-items: center; justify-content: space-between; gap: 12rpx; cursor: pointer; }
.pac-materials-toggle { display: flex; align-items: center; gap: 6rpx; padding: 6rpx 14rpx; border-radius: 999rpx; background: #edf2fb; color: #3f609b; font-size: 21rpx; font-weight: 600; }
.pac-file { display: flex; align-items: center; gap: 10rpx; align-self: stretch; max-width: 100%; box-sizing: border-box; padding: 10rpx 16rpx; border-radius: 14rpx; background: #edf2fb; color: #3f609b; font-size: 24rpx; line-height: 1.5; }
.pac-file--pressed { background: #dfe8f8; }
.pac-file-name { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

/* 关联资料入口 */
.pac-link-button { display: flex; align-items: center; justify-content: center; gap: 8rpx; min-height: 44px; box-sizing: border-box; padding: 12rpx 18rpx; border-radius: 16rpx; border: 1rpx dashed rgba(63, 96, 155, .35); background: #ffffff; color: #3f609b; font-size: 25rpx; font-weight: 600; }
.pac-link-button--pressed { background: #edf2fb; }
</style>
