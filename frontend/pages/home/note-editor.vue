<template>
	<view class="page-container">
		<TimeBackground />
		<view class="intro-card">
			<view class="intro-icon"><up-icon name="file-text" size="25" color="#5479d6"></up-icon></view>
			<view class="intro-copy">
				<text class="intro-kicker">{{ displayDate }}</text>
				<text class="intro-title">记录一条学习笔记</text>
				<text class="intro-desc">不必写得很长，把真正理解的内容和以后需要复习的线索留下来即可。</text>
			</view>
		</view>

		<view class="form-card">
			<view class="progress-row">
				<view class="progress-copy"><view class="progress-dot"></view><text>笔记内容</text></view>
				<text class="required-hint">标记 * 为必填</text>
			</view>

			<view class="field-group">
				<view class="field-head"><text class="field-label">标题 / 知识点 <text class="required">*</text></text><text class="field-count">{{ form.title.length }}/100</text></view>
				<view class="input-shell" :class="{ focused: focusedField === 'title' }">
					<input v-model="form.title" maxlength="100" placeholder="例如：TCP 拥塞控制" placeholder-class="placeholder"
						@focus="focusedField = 'title'" @blur="focusedField = ''" />
				</view>
			</view>

			<view class="field-group">
				<view class="field-head"><text class="field-label">笔记正文 <text class="required">*</text></text><text class="field-count">{{ form.content.length }}/3000</text></view>
				<view class="textarea-shell" :class="{ focused: focusedField === 'content' }">
					<textarea v-model="form.content" maxlength="3000" auto-height
						placeholder="可以记录定义、自己的理解、例子、易混淆点或复习提醒……" placeholder-class="placeholder"
						@focus="focusedField = 'content'" @blur="focusedField = ''" />
				</view>
				<text class="field-tip">建议用自己的话表达，之后复习会更容易重新理解。</text>
			</view>

			<view class="field-group image-field">
				<view class="field-head"><text class="field-label">相关图片</text><text class="field-count">{{ form.images.length }}/6</text></view>
				<view class="image-grid">
					<view v-for="(image, index) in form.images" :key="image" class="image-wrap">
						<image class="record-image" :src="image" mode="aspectFill" @click="previewImages(index)" />
						<view class="remove-image" hover-class="remove-pressed" @click.stop="removeImage(index)"><up-icon name="close" size="11" color="#fff"></up-icon></view>
					</view>
					<view v-if="form.images.length < 6" class="image-add" hover-class="add-pressed" @click="chooseImages">
						<view class="image-add-icon"><up-icon name="photo" size="23" color="#5d7193"></up-icon></view>
						<text>{{ uploading ? '上传中' : '添加图片' }}</text>
					</view>
				</view>
			</view>
		</view>

		<view class="save-bar">
			<view class="save-button" :class="{ disabled: saving || uploading }" hover-class="save-pressed" @click="saveNote">
				<up-icon :name="saving ? 'reload' : 'checkmark-circle'" size="18" color="#fff"></up-icon>
				<text>{{ saving ? '正在保存...' : uploading ? '图片上传中...' : '保存学习笔记' }}</text>
			</view>
		</view>
	</view>
</template>

<script setup>
import { reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { createStudyNoteApi, uploadLearningImageApi } from '@/api/learning-record.js';
import TimeBackground from '@/components/TimeBackground.vue';

const date = ref('');
const displayDate = ref('');
const dailyPlanId = ref('');
const saving = ref(false);
const uploading = ref(false);
const focusedField = ref('');
const form = reactive({ title: '', content: '', images: [] });

onLoad((options = {}) => {
	date.value = options.date || formatDate(new Date());
	displayDate.value = formatChineseDate(date.value);
	dailyPlanId.value = options.dailyPlanId || '';
	form.title = safeDecode(options.knowledgePoint || '');
});

const chooseImages = () => {
	if (uploading.value) return;
	uni.chooseImage({
		count: 6 - form.images.length,
		sizeType: ['compressed'],
		success: async ({ tempFilePaths = [] }) => {
			uploading.value = true;
			uni.showLoading({ title: '上传图片中', mask: true });
			try {
				for (const filePath of tempFilePaths) {
					form.images.push(await uploadLearningImageApi(filePath));
				}
				form.images = form.images.slice(0, 6);
			} catch (error) {
				uni.showToast({ title: error?.message || '图片上传失败', icon: 'none' });
			} finally {
				uploading.value = false;
				uni.hideLoading();
			}
		}
	});
};

const removeImage = (index) => { form.images.splice(index, 1); };
const previewImages = (index) => uni.previewImage({ urls: form.images, current: form.images[index] });

const saveNote = async () => {
	if (saving.value || uploading.value) return;
	if (!form.title.trim()) {
		uni.showToast({ title: '请填写标题或知识点', icon: 'none' });
		return;
	}
	if (!form.content.trim()) {
		uni.showToast({ title: '请填写笔记正文', icon: 'none' });
		return;
	}
	saving.value = true;
	try {
		await createStudyNoteApi({ dailyPlanId: dailyPlanId.value || null, recordDate: date.value, title: form.title.trim(), content: form.content.trim(), images: [...form.images] });
		uni.showToast({ title: '笔记已保存', icon: 'success' });
		setTimeout(() => uni.navigateBack(), 450);
	} finally {
		saving.value = false;
	}
};

function formatDate(value) {
	const year = value.getFullYear();
	const month = String(value.getMonth() + 1).padStart(2, '0');
	const day = String(value.getDate()).padStart(2, '0');
	return `${year}-${month}-${day}`;
}
function formatChineseDate(value) {
	const [year, month, day] = value.split('-');
	return `${year}年${Number(month)}月${Number(day)}日`;
}
function safeDecode(value) {
	try { return decodeURIComponent(value); } catch (error) { return value; }
}
</script>

<style lang="scss" scoped>
.page-container { position: relative; isolation: isolate; min-height: 100vh; padding: calc(28rpx + var(--status-bar-height, 0px)) 32rpx calc(120rpx + env(safe-area-inset-bottom)); box-sizing: border-box; background: transparent; @include a3-desktop($a3-reading-max); }
.intro-card { position: relative; display: flex; gap: 20rpx; padding: 29rpx; overflow: hidden; border: 1rpx solid rgba(79,125,243,.1); border-radius: 28rpx; background: linear-gradient(140deg,rgba(255,255,255,.95),rgba(235,242,255,.92)); box-shadow: 0 16rpx 42rpx rgba(45,68,110,.07); }
.intro-card::after { content: ''; position: absolute; width: 180rpx; height: 180rpx; right: -65rpx; top: -75rpx; border-radius: 50%; background: rgba(79,125,243,.08); }
.intro-icon { position: relative; z-index: 1; width: 76rpx; height: 76rpx; flex-shrink: 0; border-radius: 24rpx; background: #e8efff; display: flex; align-items: center; justify-content: center; }
.intro-copy { position: relative; z-index: 1; flex: 1; min-width: 0; }
.intro-kicker { display: block; color: #66789a; font-size: 20rpx; font-weight: 700; }
.intro-title { display: block; margin-top: 5rpx; color: #222b38; font-size: 32rpx; font-weight: 700; }
.intro-desc { display: block; margin-top: 8rpx; color: #788497; font-size: 22rpx; line-height: 1.5; }
.form-card { margin-top: 21rpx; padding: 28rpx; border: 1rpx solid rgba(49,65,91,.07); border-radius: 28rpx; background: rgba(255,255,255,.92); box-shadow: 0 16rpx 42rpx rgba(36,45,66,.055); }
.progress-row,.field-head { display: flex; align-items: center; justify-content: space-between; gap: 16rpx; }
.progress-row { padding-bottom: 22rpx; border-bottom: 1rpx solid rgba(65,81,108,.08); }
.progress-copy { display: flex; align-items: center; gap: 9rpx; color: #344054; font-size: 24rpx; font-weight: 700; }
.progress-dot { width: 10rpx; height: 10rpx; border-radius: 50%; background: #5ca5a5; box-shadow: 0 0 0 7rpx rgba(92,165,165,.1); }
.required-hint,.field-count,.field-tip { color: #929ba9; font-size: 20rpx; }
.field-group { margin-top: 25rpx; }
.field-label { color: #364152; font-size: 22rpx; font-weight: 700; }
.required { color: #d05e52; }
.input-shell,.textarea-shell { margin-top: 12rpx; border: 2rpx solid transparent; border-radius: var(--a3-radius-md); background: $a3-bg-input; transition: border-color .18s ease, background-color .18s ease, box-shadow .18s ease; }
.input-shell.focused,.textarea-shell.focused { border-color: #728bd0; background: #fff; box-shadow: 0 0 0 6rpx rgba(89,118,191,.07); }
.input-shell input { height: 84rpx; padding: 0 22rpx; color: $a3-text-main; font-size: 26rpx; }
.textarea-shell { min-height: 210rpx; padding: 18rpx 20rpx; }
.textarea-shell textarea { width: 100%; min-height: 174rpx; color: $a3-text-main; font-size: 26rpx; line-height: 1.6; }
.placeholder { color: $a3-text-placeholder; }
.field-tip { display: block; margin-top: 9rpx; line-height: 1.45; }
.image-grid { display: flex; flex-wrap: wrap; gap: 13rpx; margin-top: 13rpx; }
.image-wrap { position: relative; }
.record-image,.image-add { width: 176rpx; height: 176rpx; border-radius: 20rpx; }
.record-image { display: block; }
.image-add { border: 2rpx dashed rgba(84,110,151,.18); background: #f3f6fa; color: #667085; font-size: 20rpx; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 9rpx; }
.image-add-icon { width: 54rpx; height: 54rpx; border-radius: 20rpx; background: #e7edf6; display: flex; align-items: center; justify-content: center; }
.remove-image { position: absolute; top: -9rpx; right: -9rpx; width: 36rpx; height: 36rpx; border: 4rpx solid #fff; border-radius: 50%; background: #d65d57; display: flex; align-items: center; justify-content: center; }
.add-pressed,.remove-pressed { transform: scale(.96); opacity: .85; }
.save-bar { margin-top: 22rpx; }
.save-button { height: 88rpx; border-radius: var(--a3-radius-md); background: $a3-primary; color: #fff; display: flex; align-items: center; justify-content: center; gap: 10rpx; font-size: 28rpx; font-weight: 600; box-shadow: 0 10rpx 24rpx rgba(26,26,26,.14); transition: transform .16s ease; }
.save-button.disabled { opacity: .55; pointer-events: none; }
.save-pressed { transform: scale(.985); }
</style>
