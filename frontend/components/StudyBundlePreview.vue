<template>
	<view class="bundle-preview">
		<text class="bundle-goal">学习目标 {{ bundle.goal }}</text>
		<text v-if="bundle.resourceChoice">{{ bundle.resourceChoice }}</text>
		<view v-for="item in bundle.items" :key="item.kind" class="bundle-item">
			<text v-if="item.status === 'WITHDRAWN'" class="bundle-label">{{ item.title }} · 来源已撤回</text>
			<button v-else class="bundle-button" @click.stop="selected = selected === item.kind ? '' : item.kind">
				{{ selected === item.kind ? '收起' : '打开' }}{{ item.title }}
			</button>
			<template v-if="selected === item.kind && item.status !== 'WITHDRAWN'">
				<view v-if="item.graph" class="mind-map">
					<view v-for="node in item.graph.nodes" :key="node.id" class="mind-node"
						:class="{ root: node.id === item.graph.rootNodeId }">
						<text v-if="node.id === item.graph.rootNodeId" class="bundle-meta">当前主题</text>
						<StudyResource :resource="node" />
					</view>
					<text v-for="edge in item.graph.edges" :key="edge.from + ':' + edge.to" class="mind-edge">
						{{ nodeTitle(item.graph, edge.from) }} → {{ nodeTitle(item.graph, edge.to) }}
					</text>
				</view>
				<view v-for="section in item.sections" :key="section.label" class="bundle-section">
					<text class="bundle-label">{{ section.label }}</text>
					<text v-for="line in section.lines" :key="line">{{ line }}</text>
				</view>
				<StudyResource v-if="bundle.source" :resource="bundle.source" />
				<text v-if="bundle.source" class="bundle-meta">课程依据 · {{ bundle.courseName }} {{ bundle.source.courseVersion }}</text>
				<view v-for="step in item.readingOrder" :key="step.articleId || step.kind" class="bundle-section">
					<StudyResource v-if="step.source" :resource="step.source" />
					<button v-else-if="step.articleId" class="bundle-button" @click.stop="openArticle(step.articleId)">{{ step.title }}</button>
					<text class="bundle-meta">{{ step.reason }}</text>
				</view>
				<!-- #ifdef H5 -->
				<button v-if="bundleId" class="bundle-button" @click.stop="download(item.kind)">下载 Markdown</button>
				<!-- #endif -->
			</template>
		</view>
		<view v-if="bundleId" class="bundle-item">
			<text v-if="practice?.status === 'WITHDRAWN'">私人题集已不可用</text>
			<template v-else-if="practice?.setId">
				<button class="bundle-button" @click.stop="openPractice">打开{{ practice.title }}</button>
				<text class="bundle-meta">{{ practiceSources[practice.source] || '专项练习' }} · {{ practice.count }} 题<text v-if="practice.insufficient">（题量不足）</text></text>
			</template>
			<button v-else class="bundle-button" :disabled="practiceLoading" @click.stop="confirmPractice">
				{{ practiceLoading ? '正在组卷' : '确认生成专项练习' }}
			</button>
			<template v-if="practiceNotice">
				<text class="bundle-meta">{{ practiceNotice }}</text>
				<button class="bundle-button" @click.stop="openCourseQuestionSet">查看同课公开题集</button>
				<StudyResource v-if="bundle.source" :resource="bundle.source" />
			</template>
		</view>
	</view>
</template>

<script setup>
	import { ref, watch } from 'vue';
	import StudyResource from '@/components/StudyResource.vue';
	import { confirmStudyPracticeApi, getStudyResourceBundleApi, studyResourceDownloadUrl } from '@/api/path.js';
	import { getQuestionSetsApi } from '@/api/library.js';

	const props = defineProps({
		bundle: { type: Object, required: true },
		bundleId: { type: String, default: '' }
	});
	const selected = ref('');
	const practice = ref(null);
	const practiceLoading = ref(false);
	const practiceNotice = ref('');
	const practiceSources = { existing_bank: '复用同课题库', generated: '模型生成题目', mixed: '同课题库与模型生成' };
	const nodeTitle = (graph, id) => graph.nodes.find(node => node.id === id)?.title || '';
	const openArticle = id => uni.navigateTo({ url: `/pages/home/article-detail?articleId=${encodeURIComponent(id)}` });
	const openPractice = () => uni.navigateTo({ url: `/pages/library/question-set-detail?setId=${encodeURIComponent(practice.value.setId)}` });
	const openCourseQuestionSet = async () => {
		try {
			const { data } = await getQuestionSetsApi({ courseName: props.bundle.courseName, scope: 'public', setType: 'all' }, { cache: false });
			const candidates = data?.filter(item => item.courseName === props.bundle.courseName) || [];
			const set = candidates.find(item => item.parseStatus === 'parsed');
			if (set) uni.navigateTo({ url: `/pages/library/question-set-detail?setId=${encodeURIComponent(set.setId)}` });
			else practiceNotice.value = '当前课程暂无可用的公开题集。可以先读课程摘要完成自检。';
		} catch {
			// The request helper displays the server error.
		}
	};
	watch(() => props.bundleId, async id => {
		practice.value = props.bundle.practice || null;
		practiceNotice.value = '';
		if (!id || practice.value) return;
		try {
			const { data } = await getStudyResourceBundleApi(id);
			if (id === props.bundleId) practice.value = data?.practice || null;
		} catch {
			// The request helper displays server errors.
		}
	}, { immediate: true });
	const confirmPractice = async () => {
		if (practiceLoading.value || !props.bundleId) return;
		practiceLoading.value = true;
		practiceNotice.value = '';
		try {
			const { data } = await confirmStudyPracticeApi(props.bundleId);
			practice.value = data;
		} catch (error) {
			if (error.code === 40014) practiceNotice.value = error.message;
		} finally {
			practiceLoading.value = false;
		}
	};

	// #ifdef H5
	const download = async kind => {
		try {
			const token = uni.getStorageSync('token');
			const url = studyResourceDownloadUrl(props.bundleId, kind);
			const response = await fetch(url, { headers: { Token: token } });
			if (!response.ok || !response.headers.get('content-type')?.includes('text/markdown')) {
				throw new Error('资料暂不可下载，请重新打开后重试');
			}
			if (uni.getStorageSync('token') !== token || studyResourceDownloadUrl(props.bundleId, kind) !== url) return;
			const objectUrl = URL.createObjectURL(await response.blob());
			const anchor = document.createElement('a');
			anchor.href = objectUrl;
			anchor.download = kind.toLowerCase() + '.md';
			anchor.click();
			setTimeout(() => URL.revokeObjectURL(objectUrl), 60000);
		} catch (error) {
			uni.showToast({ title: error.message || '资料下载失败', icon: 'none' });
		}
	};
	// #endif
</script>

<style scoped>
	.bundle-preview, .bundle-item, .bundle-section {
		display: flex;
		flex-direction: column;
		gap: 10rpx;
		color: #25415f;
		font-size: 26rpx;
		min-width: 0;
		overflow-wrap: anywhere;
	}
	.bundle-item {
		background: #f5f8fc;
		padding: 12rpx;
		border-radius: 12rpx;
	}
	.bundle-button {
		margin: 0;
		padding: 4rpx 12rpx;
		max-width: 100%;
		font-size: 26rpx;
		color: #245695;
		background: #edf5ff;
	}
	.bundle-goal, .bundle-label {
		font-weight: 600;
	}
	.bundle-meta {
		color: #53667c;
		font-size: 22rpx;
	}
	.mind-map, .mind-node {
		display: flex;
		flex-direction: column;
		gap: 8rpx;
		min-width: 0;
	}
	.mind-node, .mind-edge {
		padding: 10rpx 12rpx;
		border-radius: 8rpx;
		background: #edf5ff;
	}
	.mind-node.root {
		border-left: 4rpx solid #4f7df3;
	}
</style>
