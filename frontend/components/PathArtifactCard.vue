<template>
    <view class="ptc">
        <ArtifactCardHead :title="payload.phaseGoal?.title || '学习路径方案'" tag="学习路径" icon="list" />
        <view class="ptc-overview">
            <text class="ptc-overview-label">路线摘要</text>
            <text class="ptc-overview-text">{{ payload.learningPath?.overview || '待补充' }}</text>
        </view>
        <view v-if="coverage.length" class="ptc-coverage">
            <button class="ptc-coverage-toggle" @click.stop="showCoverage = !showCoverage">
                {{ showCoverage ? '收起' : '查看' }}课件覆盖（{{ coverage.length }} 份）
            </button>
            <view v-if="showCoverage" class="ptc-coverage-list">
                <text>考试范围待用户核对。可读页数包含有索引文本的页或幻灯片。</text>
                <view v-for="file in coverage" :key="file.materialId" class="ptc-coverage-file">
                    <text>{{ file.chapter || file.title }} · v{{ file.version }}</text>
                    <text>{{ file.pageCount ? `${file.readablePages}/${file.pageCount} ${file.fileType === 'pptx' ? '张幻灯片' : '页'}可读` : `${file.segmentCount} 个可读片段` }}</text>
                </view>
            </view>
        </view>
        <LearningPathTimeline :payload="payload" :operation="operation" />
        <view v-for="note in notes" :key="note" class="ptc-note">
            <up-icon name="info-circle" size="13" color="#8794ab"></up-icon>
            <text>{{ note }}</text>
        </view>
    </view>
</template>
<script setup>
import { computed, ref } from 'vue';
import ArtifactCardHead from '@/components/ArtifactCardHead.vue';
import LearningPathTimeline from '@/components/LearningPathTimeline.vue';
const props = defineProps({ payload: { type: Object, default: () => ({}) }, operation: { type: String, default: '' } });
const showCoverage = ref(false);
const coverage = computed(() => props.payload.learningPath?.materialCoverage || []);
const notes = computed(() => (Array.isArray(props.payload.personalizationNotes) ? props.payload.personalizationNotes : []).filter(Boolean));
</script>
<style scoped>
.ptc { display: flex; flex-direction: column; gap: 22rpx; min-width: 0; }
/* 与学习画像卡的目标块同一造型 */
.ptc-overview { display: flex; flex-direction: column; gap: 4rpx; padding: 18rpx 22rpx; border-radius: 0 18rpx 18rpx 0; border-left: 6rpx solid #6678d9; background: linear-gradient(90deg, rgba(102, 120, 217, .11), rgba(83, 185, 177, .07)); }
.ptc-overview-label { color: #7f8ca6; font-size: 21rpx; }
.ptc-overview-text { font-size: 27rpx; font-weight: 600; line-height: 1.55; color: #22304a; overflow-wrap: anywhere; }
.ptc-note { display: flex; align-items: flex-start; gap: 8rpx; font-size: 23rpx; line-height: 1.6; color: #6f7c94; overflow-wrap: anywhere; }
.ptc-coverage, .ptc-coverage-list { display: flex; flex-direction: column; gap: 12rpx; }
.ptc-coverage-toggle { margin: 0; min-height: 44px; width: fit-content; font-size: 25rpx; color: #3f609b; background: #edf2fb; }
.ptc-coverage-list { padding: 16rpx; font-size: 24rpx; color: #50627a; }
.ptc-coverage-file { display: flex; gap: 12rpx; flex-wrap: wrap; justify-content: space-between; }
</style>
