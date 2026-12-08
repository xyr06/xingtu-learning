<template>
	<view class="page-container">
		<TimeBackground />
		<view class="intro-card">
			<view class="intro-icon"><up-icon name="edit-pen" size="25" color="#cf704d"></up-icon></view>
			<view class="intro-copy">
				<text class="intro-kicker">{{ displayDate }}</text>
				<text class="intro-title">记录一道错题</text>
				<text class="intro-desc">把“为什么错”和“下次如何判断”写清楚，比只抄答案更有价值。</text>
			</view>
		</view>

		<view class="form-card">
			<view class="progress-row"><view class="progress-copy"><view class="progress-dot"></view><text>错题信息</text></view><text class="required-hint">所有文字项均需填写</text></view>

			<view class="field-group">
				<view class="field-head"><text class="field-label">对应知识点 <text class="required">*</text></text><text class="field-count">{{ form.knowledgePoint.length }}/100</text></view>
				<view class="input-shell" :class="{ focused: focusedField === 'knowledgePoint' }"><input v-model="form.knowledgePoint" maxlength="100" placeholder="例如：TCP 拥塞控制" placeholder-class="placeholder" @focus="focusedField='knowledgePoint'" @blur="focusedField=''" /></view>
			</view>

			<view class="field-group">
				<view class="field-head"><text class="field-label">易错点 <text class="required">*</text></text><text class="field-count">{{ form.errorPoint.length }}/500</text></view>
				<view class="textarea-shell compact" :class="{ focused: focusedField === 'errorPoint' }"><textarea v-model="form.errorPoint" maxlength="500" auto-height placeholder="这道题为什么容易做错？" placeholder-class="placeholder" @focus="focusedField='errorPoint'" @blur="focusedField=''" /></view>
			</view>

			<view class="field-group">
				<view class="field-head"><text class="field-label">题目 <text class="required">*</text></text><text class="field-count">{{ form.question.length }}/2000</text></view>
				<view class="textarea-shell" :class="{ focused: focusedField === 'question' }"><textarea v-model="form.question" maxlength="2000" auto-height placeholder="录入题目文字，也可以在下方添加题目图片……" placeholder-class="placeholder" @focus="focusedField='question'" @blur="focusedField=''" /></view>
			</view>

			<view class="field-group two-column">
				<view class="field-column"><view class="field-head"><text class="field-label">正确答案 <text class="required">*</text></text></view><view class="textarea-shell compact" :class="{ focused: focusedField === 'answer' }"><textarea v-model="form.answer" maxlength="3000" auto-height placeholder="正确结论或答案" placeholder-class="placeholder" @focus="focusedField='answer'" @blur="focusedField=''" /></view></view>
				<view class="field-column"><view class="field-head"><text class="field-label">解析 <text class="required">*</text></text></view><view class="textarea-shell compact analysis" :class="{ focused: focusedField === 'analysis' }"><textarea v-model="form.analysis" maxlength="3000" auto-height placeholder="关键步骤与判断方法" placeholder-class="placeholder" @focus="focusedField='analysis'" @blur="focusedField=''" /></view></view>
			</view>

			<view class="field-group">
				<view class="field-head"><text class="field-label">题目图片</text><text class="field-count">{{ form.images.length }}/6</text></view>
				<view class="image-grid">
					<view v-for="(image,index) in form.images" :key="image" class="image-wrap"><image class="record-image" :src="image" mode="aspectFill" @click="previewImages(index)" /><view class="remove-image" @click.stop="removeImage(index)"><up-icon name="close" size="11" color="#fff"></up-icon></view></view>
					<view v-if="form.images.length < 6" class="image-add" hover-class="add-pressed" @click="chooseImages"><view class="image-add-icon"><up-icon name="camera" size="23" color="#8b715f"></up-icon></view><text>{{ uploading ? '上传中' : '添加图片' }}</text></view>
				</view>
			</view>
		</view>

		<view class="save-button" :class="{ disabled: saving || uploading }" hover-class="save-pressed" @click="saveMistake"><up-icon :name="saving ? 'reload' : 'checkmark-circle'" size="18" color="#fff"></up-icon><text>{{ saving ? '正在保存...' : uploading ? '图片上传中...' : '保存到今日错题' }}</text></view>
	</view>
</template>

<script setup>
import { reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { createMistakeRecordApi, uploadLearningImageApi } from '@/api/learning-record.js';
import TimeBackground from '@/components/TimeBackground.vue';

const date=ref(''); const displayDate=ref(''); const dailyPlanId=ref(''); const saving=ref(false); const uploading=ref(false); const focusedField=ref('');
const form=reactive({ knowledgePoint:'', errorPoint:'', question:'', answer:'', analysis:'', images:[] });
onLoad((options={})=>{ date.value=options.date||formatDate(new Date()); displayDate.value=formatChineseDate(date.value); dailyPlanId.value=options.dailyPlanId||''; form.knowledgePoint=safeDecode(options.knowledgePoint||''); });

const chooseImages=()=>{ if(uploading.value)return; uni.chooseImage({ count:6-form.images.length,sizeType:['compressed'],success:async({tempFilePaths=[]})=>{ uploading.value=true; uni.showLoading({title:'上传图片中',mask:true}); try{ for(const filePath of tempFilePaths) form.images.push(await uploadLearningImageApi(filePath)); form.images=form.images.slice(0,6); }catch(error){ uni.showToast({title:error?.message||'图片上传失败',icon:'none'}); }finally{ uploading.value=false; uni.hideLoading(); } } }); };
const removeImage=(index)=>form.images.splice(index,1);
const previewImages=(index)=>uni.previewImage({urls:form.images,current:form.images[index]});
const saveMistake=async()=>{ if(saving.value||uploading.value)return; const required=[form.knowledgePoint,form.errorPoint,form.question,form.answer,form.analysis]; if(required.some(value=>!value.trim())){ uni.showToast({title:'请完整填写知识点、易错点、题目、答案和解析',icon:'none'}); return; } saving.value=true; try{ await createMistakeRecordApi({dailyPlanId:dailyPlanId.value||null,recordDate:date.value,knowledgePoint:form.knowledgePoint.trim(),errorPoint:form.errorPoint.trim(),question:form.question.trim(),answer:form.answer.trim(),analysis:form.analysis.trim(),images:[...form.images]}); uni.showToast({title:'错题已保存',icon:'success'}); setTimeout(()=>uni.navigateBack(),450); }finally{ saving.value=false; } };
function formatDate(value){return `${value.getFullYear()}-${String(value.getMonth()+1).padStart(2,'0')}-${String(value.getDate()).padStart(2,'0')}`;}
function formatChineseDate(value){const [year,month,day]=value.split('-');return `${year}年${Number(month)}月${Number(day)}日`;}
function safeDecode(value){try{return decodeURIComponent(value);}catch(error){return value;}}
</script>

<style lang="scss" scoped>
.page-container{position:relative;isolation:isolate;min-height:100vh;padding:calc(28rpx + var(--status-bar-height,0px)) 32rpx calc(120rpx + env(safe-area-inset-bottom));box-sizing:border-box;background:transparent;@include a3-desktop($a3-reading-max)}.intro-card{position:relative;display:flex;gap:20rpx;padding:29rpx;overflow:hidden;border:1rpx solid rgba(210,111,75,.1);border-radius:28rpx;background:linear-gradient(140deg,rgba(255,255,255,.96),rgba(255,242,234,.93));box-shadow:0 16rpx 42rpx rgba(92,57,39,.07)}.intro-card:after{content:'';position:absolute;width:180rpx;height:180rpx;right:-65rpx;top:-75rpx;border-radius:50%;background:rgba(210,111,75,.08)}.intro-icon{position:relative;z-index:1;width:76rpx;height:76rpx;flex-shrink:0;border-radius:24rpx;background:#fff0e9;display:flex;align-items:center;justify-content:center}.intro-copy{position:relative;z-index:1;flex:1;min-width:0}.intro-kicker{display:block;color:#91796c;font-size:20rpx;font-weight:700}.intro-title{display:block;margin-top:5rpx;color:#332b27;font-size:32rpx;font-weight:700}.intro-desc{display:block;margin-top:8rpx;color:#887a72;font-size:22rpx;line-height:1.5}.form-card{margin-top:21rpx;padding:28rpx;border:1rpx solid rgba(73,55,45,.07);border-radius:28rpx;background:rgba(255,255,255,.94);box-shadow:0 16rpx 42rpx rgba(55,41,34,.055)}.progress-row,.field-head{display:flex;align-items:center;justify-content:space-between;gap:16rpx}.progress-row{padding-bottom:22rpx;border-bottom:1rpx solid rgba(99,72,58,.08)}.progress-copy{display:flex;align-items:center;gap:9rpx;color:#443831;font-size:24rpx;font-weight:700}.progress-dot{width:10rpx;height:10rpx;border-radius:50%;background:#d37a56;box-shadow:0 0 0 7rpx rgba(211,122,86,.1)}.required-hint,.field-count{color:#9b918b;font-size:20rpx}.field-group{margin-top:25rpx}.field-label{color:#4b4039;font-size:22rpx;font-weight:700}.required{color:#d05e52}.input-shell,.textarea-shell{margin-top:11rpx;border:2rpx solid transparent;border-radius:var(--a3-radius-md);background:#f6f3f1;transition:border-color .18s ease,background-color .18s ease,box-shadow .18s ease}.input-shell.focused,.textarea-shell.focused{border-color:#d28a6d;background:#fff;box-shadow:0 0 0 6rpx rgba(200,119,84,.07)}.input-shell input{height:84rpx;padding:0 22rpx;color:$a3-text-main;font-size:26rpx}.textarea-shell{min-height:180rpx;padding:18rpx 20rpx}.textarea-shell.compact{min-height:125rpx}.textarea-shell textarea{width:100%;min-height:145rpx;color:$a3-text-main;font-size:26rpx;line-height:1.6}.textarea-shell.compact textarea{min-height:90rpx}.textarea-shell.analysis{background:#f3f6fb}.placeholder{color:$a3-text-placeholder}.two-column{display:flex;gap:14rpx}.field-column{flex:1;min-width:0}.image-grid{display:flex;flex-wrap:wrap;gap:13rpx;margin-top:13rpx}.image-wrap{position:relative}.record-image,.image-add{width:176rpx;height:176rpx;border-radius:20rpx}.record-image{display:block}.image-add{border:2rpx dashed rgba(145,104,78,.2);background:#f8f3ef;color:#8e7c70;font-size:20rpx;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:9rpx}.image-add-icon{width:54rpx;height:54rpx;border-radius:20rpx;background:#eee5df;display:flex;align-items:center;justify-content:center}.remove-image{position:absolute;top:-9rpx;right:-9rpx;width:36rpx;height:36rpx;border:4rpx solid #fff;border-radius:50%;background:#d65d57;display:flex;align-items:center;justify-content:center}.add-pressed{transform:scale(.97);opacity:.85}.save-button{height:88rpx;margin-top:22rpx;border-radius:var(--a3-radius-md);background:$a3-primary;color:#fff;display:flex;align-items:center;justify-content:center;gap:10rpx;font-size:28rpx;font-weight:600;box-shadow:0 10rpx 24rpx rgba(26,26,26,.14);transition:transform .16s ease}.save-button.disabled{opacity:.55;pointer-events:none}.save-pressed{transform:scale(.985)}
@media(max-width:380px){.two-column{display:block}.field-column+.field-column{margin-top:22rpx}}
</style>
