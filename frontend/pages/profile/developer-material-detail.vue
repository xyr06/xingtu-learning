<template>
	<view class="detail-page"><TimeBackground /><AppDialogHost /><view class="page-content">
		<view class="top-bar"><button class="nav-button" aria-label="返回" @click="goBack"><up-icon name="arrow-left" size="20" color="#1a1a1a"></up-icon></button><text class="nav-title">{{ reference ? '引用原文' : '资料详情' }}</text><view class="nav-button" @click="loadDetail"><up-icon name="reload" size="18" color="var(--a3-text-muted)"></up-icon></view></view>
		<view v-if="fixtureMode" class="fixture-banner">开发态样例 · 详情与操作不调用真实服务</view>
		<section v-if="reference && !loading" class="panel content-card citation-original" tabindex="-1">
            <template v-if="resolvedSource">
                <h1 class="source-title">{{ resolvedSource.title || resolvedSource.fileName }}</h1>
                <text class="location">{{ resolvedSource.courseName || '' }} {{ resolvedSource.courseVersion || '' }} {{ resolvedSource.locator || '' }} {{ resolvedSource.pageNo && !resolvedSource.locator ? '第 ' + resolvedSource.pageNo + ' 页' : '' }}</text>
                <text v-if="resolvedSource.version" class="body-text">版本 v{{ resolvedSource.version }}</text>
                <text class="body-text excerpt target-segment">{{ resolvedSource.text }}</text>
            </template>
            <template v-else><text class="state-title">{{ sourceStatus }}</text><text class="error-text">{{ loadError }}</text></template>
            <button class="button secondary" role="button" tabindex="0" @keydown.enter.stop.prevent="goBack" @keydown.space.stop.prevent="goBack" @click="goBack">返回星图</button>
        </section>
        <view v-else-if="loading && !material" class="panel state-panel"><up-icon name="reload" size="25" color="var(--a3-text-sub)"></up-icon><text class="muted">正在读取资料详情…</text></view>
		<view v-else-if="loadError && !material" class="panel state-panel"><view class="error-icon"><up-icon name="warning" size="29" color="var(--a3-danger)"></up-icon></view><text class="state-title">无法查看资料</text><text class="error-text">{{ loadError }}</text><button class="button primary" @click="loadDetail">重试</button><button class="button ghost" @click="goAddress">检查后端地址</button></view>
		<template v-else-if="material">
			<section class="panel identity-card"><view class="file-icon">{{ fileType }}</view><text class="file-title">{{ material.title || material.fileName }}</text><text class="file-name">{{ material.fileName }}</text><text class="status-pill" :class="statusClass">{{ statusText }}</text><view class="metadata-grid"><view><text class="meta-label">资料版本</text><text class="meta-value">v{{ material.version || 1 }}</text></view><view><text class="meta-label">文件大小</text><text class="meta-value">{{ formatSize(material.byteSize) }}</text></view><view><text class="meta-label">课程</text><text class="meta-value">{{ material.courseName || '未分类' }}</text></view><view><text class="meta-label">索引片段</text><text class="meta-value">{{ material.segmentCount || 0 }} 段</text></view></view></section>
			<section v-if="material.replacement" class="panel status-card replacement" :class="replacementClass">
				<view class="status-title"><up-icon :name="replacementClass === 'failed' ? 'warning' : 'reload'" size="21" :color="replacementClass === 'failed' ? 'var(--a3-danger)' : '#4f7df3'"></up-icon><text>{{ replacementTitle }}</text></view>
				<text>{{ replacementText }}</text>
				<button v-if="material.replacement.status === 'FAILED'" class="button secondary" @click="openReplacement">查看新版本并重试</button>
				<button v-else class="button secondary" @click="openReplacement">查看新版本处理状态</button>
			</section>
			<section v-if="material.status === 'PROCESSING'" class="panel status-card processing"><view class="status-title"><up-icon name="reload" size="21" color="#4f7df3"></up-icon><text>正在处理资料</text></view><text>系统正在抽取文本并建立索引。就绪前，这份资料不会被星图引用。</text><button class="button secondary" :loading="loading" @click="loadDetail">刷新处理状态</button></section>
			<section v-else-if="material.status === 'FAILED'" class="panel status-card failed"><view class="status-title"><up-icon name="warning" size="21" color="var(--a3-danger)"></up-icon><text>处理未完成</text></view><text>{{ material.failureMessage || '文件处理失败，请根据提示重试或更换支持视觉的资料解析模型。' }}</text><text class="failure-code">失败类别：{{ material.failureCode || 'UNKNOWN' }}</text><button v-if="material.retryable !== false" class="button danger-outline" :loading="retrying" @click="retryMaterial">重新处理</button></section>
			<template v-else-if="material.status === 'READY'">
				<section class="panel content-card"><view class="section-heading"><up-icon name="file-text" size="21" color="#387f71"></up-icon><text>处理概览</text></view><text class="body-text">{{ material.summary || '已完成文本抽取。' }}</text></section>
				<section class="panel content-card">
					<view class="section-heading"><up-icon name="bookmark" size="21" color="#5876a5"></up-icon><text>原文片段</text></view>
					<view v-for="segment in segments" :key="segment.id" class="source-segment">
						<text class="location">{{ segment.locator || (segment.pageNo ? `第 ${segment.pageNo} 页` : `片段 ${segment.seq}`) }}</text>
						<text class="body-text excerpt">{{ segment.text }}</text>
					</view>
					<text v-if="segmentError" class="error-text">{{ segmentError }}</text>
					<text v-else-if="!segments.length && !loadingSegments" class="body-text">暂无可展示片段。</text>
					<button v-if="segmentError || segments.length < segmentTotal" class="button secondary" :loading="loadingSegments" @click="loadSegments">{{ segmentError ? '重试读取' : '查看更多片段' }}</button>
					<view v-if="material.indexReady === false" class="ready-note"><text>原文可读，检索索引正在补建。</text><button class="button ghost" :loading="retrying" @click="retryMaterial">重试索引</button></view>
					<view v-else class="ready-note"><up-icon name="checkmark-circle" size="17" color="#31856a"></up-icon><text>索引已就绪，星图可在有依据时引用此版本。</text></view>
				</section>
			</template>
			<section v-else-if="material.status === 'SUPERSEDED'" class="panel status-card"><view class="status-title"><up-icon name="info-circle" size="21" color="#8a7151"></up-icon><text>此版本已被替换</text></view><text>{{ supersededText }}</text><text class="failure-code">版本 v{{ material.version || 1 }} · 可读片段 0 段（历史计数已失效）</text><button class="button secondary" @click="openReplacement">查看当前版本</button></section>
			<section v-else class="panel status-card"><text>此资料当前不可用于检索，可稍后刷新或重新上传。</text></section>
			<button class="button delete-button" :disabled="deleting" @click="confirmDelete">{{ deleting ? '正在删除…' : '删除这份资料' }}</button>
			<text class="delete-note">删除后不能继续检索；历史回答的引用按服务端撤回规则处理。</text>
		</template>
	</view></view>
</template>
<script setup>
import { computed, ref, nextTick } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import AppDialogHost from '@/components/AppDialogHost.vue';
import { showAppModal } from '@/utils/appModal.js';
import { resolveQaCitation, getAgentMaterial, getAgentMaterialSegments, retryAgentMaterial, deleteAgentMaterial, materialErrorText } from '@/api/developer.js';
import { fixtureMaterialDetail, fixtureMaterialRetry, fixtureMaterialDelete, fixtureUnavailable } from '@/api/developerFixture.js';
const reference = ref(null);
const resolvedSource = ref(null);
const sourceStatus = ref('原文暂不可用');
const materialId = ref('');
const fixtureMode = ref(false);
const fixtureFailure = ref(false);
const material = ref(null);
const loading = ref(false);
const retrying = ref(false);
const deleting = ref(false);
const loadError = ref('');
const segmentError = ref('');
const segments = ref([]);
const segmentTotal = ref(0);
const loadingSegments = ref(false);
let segmentPage = 0;
onLoad((options) => { materialId.value = options?.id || '';
    if (options?.reference) {
        try { reference.value = JSON.parse(options.reference); }
        catch {
            try { reference.value = JSON.parse(decodeURIComponent(options.reference)); }
            catch { reference.value = {}; }
        }
    }
	// #ifdef H5
	fixtureMode.value = import.meta.env.DEV && options?.fixture === '1'; fixtureFailure.value = fixtureMode.value && options?.scenario === 'unavailable';
	// #endif
	loadDetail();
});
const statusText = computed(() => material.value?.status === 'READY' && material.value.indexReady === false
	? '索引补建中' : ({ PROCESSING: '处理中', READY: '索引就绪', FAILED: '处理失败', SUPERSEDED: '已被替换' }[material.value?.status] || '未知状态'));
const statusClass = computed(() => String(material.value?.status || '').toLowerCase());
const fileType = computed(() => String(material.value?.fileType || 'FILE').toUpperCase());
// D3：被替换版本在新版本就绪前仍是当前可用版本；新版本失败时旧版本继续可用。
const replacementClass = computed(() => {
	const status = material.value?.replacement?.status;
	if (status === 'FAILED') return 'failed';
	if (status === 'READY') return 'ready';
	return 'processing';
});
const replacementTitle = computed(() => {
	const status = material.value?.replacement?.status;
	if (status === 'FAILED') return '新版本处理失败，当前版本仍可用';
	if (status === 'READY') return '新版本已就绪';
	return '新版本处理中，当前版本仍可用';
});
const replacementText = computed(() => {
	const replacement = material.value?.replacement || {};
	const version = replacement.version ? `v${replacement.version}` : '新版本';
	if (replacement.status === 'FAILED') {
		return `${version} 处理失败（${replacement.failureCode || 'UNKNOWN'}）。在重新处理成功前，星图仍会引用当前可用版本。`;
	}
	if (replacement.status === 'READY') {
		return `${version} 已就绪，当前版本已被替换，历史引用会按撤回规则处理。`;
	}
	return `${version} 正在抽取与建索引。就绪前，星图继续使用当前版本，不会出现检索中断。`;
});
const supersededText = computed(() => {
	const target = material.value?.supersededBy ? `已被新版本（${String(material.value.supersededBy).slice(0, 12)}…）替换` : '已被新版本替换';
	return `${target}，旧片段已清理，历史回答的引用会按服务端撤回规则处理。`;
});
const openReplacement = () => {
	const id = material.value?.replacement?.id || material.value?.supersededBy;
	if (!id) { uni.showToast({ title: '暂无可打开的新版本', icon: 'none' }); return; }
	uni.redirectTo({ url: `/pages/profile/developer-material-detail?id=${id}${fixtureMode.value ? '&fixture=1' : ''}` });
};
const loadSegments = async () => {
	if (loadingSegments.value || material.value?.status !== 'READY') return;
	loadingSegments.value = true;
	segmentError.value = '';
	const page = segmentPage + 1;
	try {
		const response = await getAgentMaterialSegments(materialId.value, page);
		const data = response.data;
		segments.value = [...segments.value, ...(data?.segments || [])];
		segmentTotal.value = Number(data?.total || 0);
		segmentPage = page;
	} catch (error) {
		segmentError.value = materialErrorText(error);
	} finally {
		loadingSegments.value = false;
	}
};
const loadDetail = async () => {
    if (reference.value) {
        if (loading.value) return;
        loading.value = true; resolvedSource.value = null; loadError.value = '';
        try {
            const result = (await resolveQaCitation(reference.value)).data;
            if (result?.status === 'VALID') resolvedSource.value = result.source;
            else {
                sourceStatus.value = ({ NOT_OWNED: '无访问权限', WITHDRAWN: '资料已撤回', MATERIAL_NOT_FOUND: '资料不存在', VERSION_SUPERSEDED: '引用版本已被替换', INVALID_REQUEST: '引用定位缺失', EVIDENCE_CHANGED: '课程资料已更新或下架', SEGMENT_GONE: '原文片段已失效', CONTENT_CHANGED: '原文内容已变化', NOT_READY: '资料尚未就绪' })[result?.status] || '原文暂不可用';
                loadError.value = result?.message || '无法核对原引用，请重新提问。';
            }
        } catch (error) { loadError.value = materialErrorText(error); }
        finally { loading.value = false; await nextTick();
            // #ifdef H5
            document.querySelector('.citation-original')?.focus();
            // #endif
        }
        return;
    }
	if (!materialId.value || loading.value || loadingSegments.value) return;
	loading.value = true; loadError.value = '';
	segments.value = [];
	segmentTotal.value = 0;
	segmentPage = 0;
	try {
		if (fixtureFailure.value) await fixtureUnavailable();
		const response = fixtureMode.value ? await fixtureMaterialDetail(materialId.value) : await getAgentMaterial(materialId.value);
		material.value = response.data || null;
		if (!material.value) throw new Error('资料详情为空');
		segmentError.value = '';
		if (material.value.status === 'READY') {
			if (fixtureMode.value) {
				segments.value = [{ id: 'preview', text: material.value.snippet, locator: material.value.location }];
			} else {
				await loadSegments();
			}
		}
	} catch (error) { material.value = null; loadError.value = materialErrorText(error); }
	finally { loading.value = false; }
};
const retryMaterial = async () => {
	if (retrying.value) return; retrying.value = true;
	try { fixtureMode.value ? await fixtureMaterialRetry(materialId.value) : await retryAgentMaterial(materialId.value); material.value = null; await loadDetail(); uni.showToast({ title: '已重新提交处理', icon: 'none' }); }
	catch (error) { uni.showToast({ title: materialErrorText(error), icon: 'none' }); }
	finally { retrying.value = false; }
};
const confirmDelete = async () => {
	const result = await showAppModal({ title: '删除资料？', content: `将删除“${material.value?.title || material.value?.fileName}”及其索引。此操作不可撤销。`, confirmText: '删除资料', confirmColor: '#c8564b' });
	if (!result.confirm || deleting.value) return;
	deleting.value = true;
	try { fixtureMode.value ? await fixtureMaterialDelete(materialId.value) : await deleteAgentMaterial(materialId.value); uni.showToast({ title: '资料已删除', icon: 'none' }); setTimeout(goBack, 600); }
	catch (error) { uni.showToast({ title: materialErrorText(error), icon: 'none' }); }
	finally { deleting.value = false; }
};
const formatSize = (bytes) => { const size = Number(bytes) || 0; return size >= 1024 * 1024 ? `${(size / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(size / 1024))} KB`; };
const goBack = () => uni.navigateBack({ fail: () => uni.navigateTo({ url: reference.value ? '/pages/starchat/starchat' : `/pages/profile/developer-materials${fixtureMode.value ? '?fixture=1' : ''}` }) });
const goAddress = () => uni.navigateTo({ url: '/pages/profile/developer' });
</script>
<style lang="scss" scoped>
.source-title { font-size: 30rpx; color: #31445c; overflow-wrap: anywhere; }
.citation-original { outline: none; }
.target-segment { margin-top: 24rpx; white-space: pre-wrap; }
button.nav-button { padding: 0; margin: 0; }
button.nav-button::after { border: none; }
button:focus-visible { outline: 2px solid #4f7df3; outline-offset: 2px; }
.source-segment { margin-bottom: 22rpx; overflow-wrap: anywhere; white-space: pre-wrap; }
.detail-page { position: relative; isolation: isolate; min-height: 100vh; background: transparent; color: #1a1a1a; }.page-content { position: relative; z-index: 1; width: 100%; max-width: 880px; margin: 0 auto; padding: 0 40rpx 80rpx; box-sizing: border-box; }.top-bar { min-height: 88rpx; padding-top: calc(var(--status-bar-height) + 10rpx); display: flex; align-items: center; justify-content: space-between; }.nav-button { width: 68rpx; height: 68rpx; border-radius: 20rpx; background: rgba(255,255,255,.65); border: 1rpx solid rgba(55,78,104,.08); display: flex; align-items: center; justify-content: center; }.nav-title { font-size: 32rpx; font-weight: 700; }.fixture-banner { margin: 24rpx 0; padding: 18rpx; background: #fff5e3; color: #936b34; border-radius: 20rpx; font-size: 22rpx; text-align: center; }.panel { border: 1rpx solid rgba(60,85,113,.08); border-radius: 28rpx; background: rgba(255,255,255,.94); box-shadow: 0 14rpx 38rpx rgba(40,61,82,.055); box-sizing: border-box; }.identity-card { margin-top: 36rpx; padding: 38rpx 32rpx; display: flex; flex-direction: column; align-items: center; text-align: center; }.file-icon { width: 84rpx; height: 92rpx; display: flex; align-items: center; justify-content: center; border-radius: 24rpx; background: #edf3fa; color: #4f7df3; font-size: 22rpx; font-weight: 700; }.file-title { margin-top: 24rpx; font-size: 36rpx; font-weight: 700; line-height: 1.45; word-break: break-word; }.file-name { margin-top: 8rpx; max-width: 100%; font-size: 22rpx; color: #8a95a3; word-break: break-all; }.status-pill { margin-top: 20rpx; padding: 9rpx 18rpx; border-radius: 50rpx; font-size: 22rpx; }.status-pill.ready { background: #e7f5ed; color: #2c8264; }.status-pill.processing { background: var(--a3-accent-soft); color: #4f7df3; }.status-pill.failed { background: var(--a3-danger-soft); color: var(--a3-danger); }.status-pill.superseded { background: #f0f1f3; color: var(--a3-text-sub); }.metadata-grid { width: 100%; margin-top: 34rpx; padding-top: 26rpx; border-top: 1rpx solid var(--a3-border-light); display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 24rpx 16rpx; }.metadata-grid>view { display: flex; flex-direction: column; gap: 8rpx; }.meta-label { font-size: 20rpx; color: #919ba8; }.meta-value { font-size: 24rpx; font-weight: 700; color: #435269; }.status-card,.content-card { margin-top: 24rpx; padding: 30rpx; color: var(--a3-text-muted); font-size: 24rpx; line-height: 1.7; }.status-title,.section-heading { display: flex; align-items: center; gap: 12rpx; margin-bottom: 14rpx; color: #31445c; font-size: 28rpx; font-weight: 700; }.status-card.failed { color: #a25f52; background: #fffaf7; }.failure-code { display: block; margin-top: 14rpx; font-size: 20rpx; color: #b2877b; word-break: break-all; }.button { height: 76rpx; padding: 0 26rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; font-size: 24rpx; font-weight: 700; }.button::after { border: none; }.button.primary { background: var(--a3-primary); color: #fff; }.button.ghost { background: var(--a3-bg-hover); color: var(--a3-text-muted); }.button.secondary { margin-top: 22rpx; background: var(--a3-accent-soft); color: var(--a3-text-muted); }.danger-outline { margin-top: 22rpx; background: var(--a3-danger-soft); color: var(--a3-danger); }.body-text { display: block; color: #576a7f; font-size: 26rpx; line-height: 1.8; }.location { display: inline-block; margin-bottom: 16rpx; padding: 7rpx 14rpx; border-radius: 12rpx; background: #edf3fa; color: #57769c; font-size: 20rpx; }.excerpt { padding-left: 20rpx; border-left: 4rpx solid #b6c8db; }.ready-note { display: flex; align-items: flex-start; gap: 10rpx; margin-top: 24rpx; padding: 18rpx; border-radius: 16rpx; background: #edf7f2; color: #3b7f69; font-size: 22rpx; line-height: 1.55; }.delete-button { width: 100%; margin-top: 36rpx; background: var(--a3-danger-soft); color: #b1574b; }.delete-note { display: block; margin: 18rpx 14rpx 0; color: #959daa; font-size: 20rpx; line-height: 1.6; text-align: center; }.state-panel { margin-top: 50rpx; padding: 50rpx 34rpx; display: flex; flex-direction: column; align-items: center; gap: 20rpx; text-align: center; }.state-title { font-size: 30rpx; font-weight: 700; }.muted { color: #8a93a3; font-size: 22rpx; }.error-text { color: var(--a3-danger); font-size: 22rpx; line-height: 1.6; word-break: break-word; }.error-icon { width: 88rpx; height: 88rpx; border-radius: 28rpx; display: flex; align-items: center; justify-content: center; background: var(--a3-danger-soft); }.state-panel .button { width: 100%; margin: 0; }
@media (min-width: 768px) { .page-content { padding: 0 36px 60px; }.top-bar { padding-top: 22px; }.identity-card { margin-top: 30px; }.button { cursor: pointer; }.state-panel { max-width: 560px; margin: 42px auto 0; } }
</style>
