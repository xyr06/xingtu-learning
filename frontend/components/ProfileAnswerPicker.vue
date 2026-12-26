<template>
  <view v-if="open" class="answer-mask" @click="$emit('close')" @touchmove.stop>
    <view class="answer-sheet" @click.stop>
      <view class="answer-head"><text>{{ isPeriod ? '选择学习周期' : field === 'weekendMinutes' ? '周末每天可学习时间' : '每天可学习时间' }}</text><button @click="$emit('close')">关闭</button></view>
      <text class="answer-help">{{ isPeriod ? '在画像中确认一次，学习路径直接沿用。最长 90 天。' : field === 'weekendMinutes' ? '选择 0 分钟表示周末不学习。' : '滑动选择小时和分钟，每天 5–240 分钟。' }}</text>
      <template v-if="isPeriod">
        <view class="answer-columns"><text>开始日期</text><text>结束日期</text></view>
        <picker-view class="answer-wheel" :value="dateValue" indicator-style="height:48px;background:rgba(117,121,220,.08);border-radius:14px" @change="dateChanged">
          <picker-view-column><view v-for="day in dates" :key="day" class="answer-option">{{ day }}</view></picker-view-column>
          <picker-view-column><view v-for="day in endDates" :key="day" class="answer-option">{{ day }}</view></picker-view-column>
        </picker-view>
        <text class="answer-selected">共 {{ dateValue[1] + 1 }} 天</text>
      </template>
      <template v-else>
        <picker-view class="answer-wheel" :value="timeValue" indicator-style="height:48px;background:rgba(117,121,220,.08);border-radius:14px" @change="timeValue=$event.detail.value">
          <picker-view-column><view v-for="hour in hours" :key="hour" class="answer-option">{{ hour }} 小时</view></picker-view-column>
          <picker-view-column><view v-for="minute in minutes" :key="minute" class="answer-option">{{ minute }} 分钟</view></picker-view-column>
        </picker-view>
        <text class="answer-selected">{{ selectedTimeLabel }}</text>
      </template>
      <button class="answer-confirm" :disabled="!isPeriod && !validMinutes" @click="confirm">确认并继续</button>
    </view>
  </view>
</template>
<script setup>
import { ref, computed, watch } from 'vue';
const props=defineProps({open:Boolean,field:String});
const emit=defineEmits(['close','confirm']);
const isPeriod=computed(()=>props.field==='deadline');
const localDate=d=>`${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`;
const dates=Array.from({length:90},(_,i)=>{const d=new Date();d.setDate(d.getDate()+i);return localDate(d);});
const dateValue=ref([0,13]);
const endDates=computed(()=>Array.from({length:90},(_,i)=>{const d=new Date();d.setDate(d.getDate()+dateValue.value[0]+i);return localDate(d);}));
const hours=[0,1,2,3,4];const minutes=Array.from({length:60},(_,i)=>i);
const timeValue=ref([0,45]);
const totalMinutes=computed(()=>timeValue.value[0]*60+timeValue.value[1]);
const selectedTimeLabel=computed(()=>props.field==='weekendMinutes'
  ? (totalMinutes.value===0 ? '周末不学习（0 分钟）' : `周末每天 ${totalMinutes.value} 分钟`)
  : `每天 ${totalMinutes.value} 分钟`);
const validMinutes=computed(()=>totalMinutes.value <= 240 && (totalMinutes.value >= 5 || props.field === "weekendMinutes" && totalMinutes.value === 0));
watch(()=>props.open,open=>{if(open){dateValue.value=[0,13];timeValue.value=[0,45];}});
const dateChanged=event=>{const [start,end]=event.detail.value;dateValue.value=[start,Math.min(end,89)];};
const confirm=()=>{
  if(isPeriod.value){const startDate=dates[dateValue.value[0]],deadline=endDates.value[dateValue.value[1]];emit('confirm',{content:`学习周期：${startDate} 至 ${deadline}`,planningInput:{startDate,deadline}});}
  else if(validMinutes.value) emit('confirm',{content:selectedTimeLabel.value,planningInput:{[props.field]:totalMinutes.value}});
};
</script>
<style scoped>
.answer-mask{position:fixed;inset:0;z-index:1200;background:rgba(34,44,64,.35);backdrop-filter:blur(7px);display:flex;align-items:center;justify-content:center;padding:24rpx}.answer-sheet{width:100%;max-width:540px;padding:36rpx;border-radius:36rpx;background:#fcfdff;box-shadow:0 24px 70px #26354e33;box-sizing:border-box}.answer-head{display:flex;align-items:center;justify-content:space-between;font-size:34rpx;font-weight:700;color:#28324b}.answer-head button{font-size:24rpx;background:#eff1f8;margin:0}.answer-help{display:block;color:#7c879e;font-size:24rpx;line-height:1.6;margin:20rpx 0}.answer-columns{display:flex;justify-content:space-around;color:#7c879e;font-size:24rpx}.answer-wheel{height:260px;width:100%;background:#f7f8fd;border-radius:24rpx}.answer-option{height:48px;display:flex;align-items:center;justify-content:center;font-size:28rpx;color:#34405b}.answer-selected{display:block;text-align:center;margin:26rpx 0;font-size:28rpx;color:#44546a}.answer-confirm{background:linear-gradient(110deg,#7874d8,#6da8af);color:white;font-weight:700;border-radius:22rpx;font-size:28rpx;padding:10rpx}
</style>
