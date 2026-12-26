<template>
    <view class="ach">
        <view class="ach-symbol">
            <up-icon :name="icon" size="16" color="#ffffff"></up-icon>
        </view>
        <text class="ach-title">{{ title }}</text>
        <text class="ach-tag">{{ tag }}</text>
    </view>
</template>
<script setup>
defineProps({ title: { type: String, default: '' }, tag: { type: String, default: '' }, icon: { type: String, default: 'account' } });
</script>
<style scoped>
.ach { display: flex; align-items: center; gap: 14rpx; min-width: 0; }
.ach-symbol { flex-shrink: 0; width: 52rpx; height: 52rpx; border-radius: 16rpx; display: flex; align-items: center; justify-content: center; background: linear-gradient(135deg, #6678d9 0%, #53b9b1 100%); box-shadow: 0 6rpx 14rpx rgba(102, 120, 217, .28); }
.ach-title { flex: 1; min-width: 0; font-size: 34rpx; font-weight: 800; letter-spacing: .5rpx; color: #22304a; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ach-tag { flex-shrink: 0; padding: 6rpx 16rpx; border-radius: 999rpx; background: rgba(102, 120, 217, .12); color: #5566c4; font-size: 20rpx; font-weight: 700; }
</style>
