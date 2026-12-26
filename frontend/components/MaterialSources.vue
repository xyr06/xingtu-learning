<template>
    <view v-if="resources?.length" class="material-sources">
        <text v-if="label" class="source-label">{{ label }}</text>
        <view v-for="(source, index) in resources" :key="source.sourceId || source.materialId || index" class="source-wrap">
            <view v-if="isSourceWithdrawn(source)" class="source-item source-item--withdrawn">
                <view class="source-icon"><up-icon name="info-circle" size="13" color="#a15763"></up-icon></view>
                <view class="source-copy">
                    <view class="source-head">
                        <text class="source-title">{{ source.title || '原关联课件' }}</text>
                        <text class="source-origin source-origin--withdrawn">来源已撤回</text>
                    </view>
                    <text class="source-locator">该课件已撤回或版本失效，原文暂不可查看。</text>
                </view>
            </view>
            <button v-else class="source-item" hover-class="source-item--pressed" @click.stop="open(source)">
                <view class="source-icon"><up-icon name="file-text" size="13" color="#3f609b"></up-icon></view>
                <view class="source-copy">
                    <view class="source-head">
                        <text class="source-title">{{ source.title || '课程资料' }}</text>
                        <text class="source-origin" :class="{ 'source-origin--derived': sourceOriginLabel(source) === '据课件生成' }">
                            {{ sourceOriginLabel(source) }}
                        </text>
                    </view>
                    <text v-if="formatSourceLocator(source)" class="source-locator">{{ formatSourceLocator(source) }}</text>
                </view>
                <up-icon name="arrow-right" size="11" color="#8a97ad"></up-icon>
            </button>
        </view>
    </view>
</template>
<script setup>
import { isSourceWithdrawn, formatSourceLocator, sourceOriginLabel } from '@/utils/studyDayNav.js';
defineProps({
    resources: { type: Array, default: () => [] },
    label: { type: String, default: '关联资料片段' }
});
const open = source => {
    if (isSourceWithdrawn(source)) return;
    uni.navigateTo({
        url: '/pages/profile/developer-material-detail?reference=' + encodeURIComponent(JSON.stringify({
            sourceType: 'material_segment',
            materialId: source.materialId,
            version: source.version,
            segmentId: source.segmentId,
            contentHash: source.contentHash
        }))
    });
};
</script>
<style scoped>
.material-sources{display:flex;flex-direction:column;gap:10rpx;min-width:0}
.source-label{font-size:22rpx;color:#8794ab;line-height:1.6}
.source-wrap{min-width:0}
.source-item{display:flex;align-items:center;gap:10rpx;width:fit-content;max-width:100%;min-height:44px;box-sizing:border-box;margin:0;padding:10rpx 18rpx;border-radius:14rpx;text-align:left;white-space:normal;overflow-wrap:anywhere;line-height:1.5;color:#3f609b;background:#edf2fb;font-size:24rpx}
.source-item::after{border:0}
.source-item--pressed{background:#dfe8f8}
.source-item--withdrawn{background:#f8eff1;color:#8c4a55;border:1px dashed #dfbcc3}
.source-icon{flex-shrink:0;display:flex;align-items:center}
.source-copy{flex:1;min-width:0;display:flex;flex-direction:column;gap:4rpx}
.source-head{display:flex;flex-wrap:wrap;align-items:center;gap:8rpx}
.source-title{font-weight:600;overflow-wrap:anywhere}
.source-origin{padding:2rpx 10rpx;border-radius:999rpx;background:rgba(63,96,155,.12);color:#35558e;font-size:19rpx;font-weight:600;line-height:1.4}
.source-origin--derived{background:rgba(47,143,136,.14);color:#247b74}
.source-origin--withdrawn{background:rgba(161,87,99,.14);color:#a15763}
.source-locator{display:block;color:#6c7b96;font-size:21rpx;overflow-wrap:anywhere}
</style>
