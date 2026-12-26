<template>
	<view class="native-learn-page">
		<TimeBackground />
		<view class="learn-inner">
			<view class="learn-header">
				<text class="learn-title">学习</text>
				<text class="learn-sub">全部学习项目与进度空间</text>
			</view>

			<view class="filter-tabs" role="tablist">
				<view
					v-for="tab in filterTabs"
					:key="tab.key"
					class="filter-tab"
					:class="{ active: activeFilter === tab.key }"
					role="tab"
					@click="activeFilter = tab.key"
				>
					<text class="filter-tab__text">{{ tab.label }}</text>
					<text v-if="countFor(tab.key) > 0" class="filter-tab__count">{{ countFor(tab.key) }}</text>
				</view>
			</view>

			<view v-if="legacyError" class="native-card state-box" @click="loadProjects">旧计划读取失败，点此重试</view>
            <view v-if="loading" class="native-card state-box">
				<text class="state-title">正在读取学习项目…</text>
				<text class="state-desc">正在同步你的学习进度与待确认草稿。</text>
			</view>

			<view v-else-if="viewKind === 'unavailable'" class="native-card state-box">
				<text class="state-title">学习项目空间暂不可用</text>
				<text class="state-desc">{{ errorMsg || '当前服务尚未开放学习项目列表，请稍后重试或前往星图对话。' }}</text>
				<view class="state-actions">
					<view class="primary-btn" @click="loadProjects()">重试</view>
					<view class="ghost-btn" @click="handleNewProject">去星图对话</view>
				</view>
			</view>

			<view v-else-if="viewKind === 'forbidden'" class="native-card state-box">
				<text class="state-title">暂无访问权限</text>
				<text class="state-desc">{{ errorMsg || '当前账号无权查看学习项目，请重新登录或切换账号。' }}</text>
				<view class="primary-btn" @click="goLogin">去登录</view>
			</view>

			<view v-else-if="errorMsg" class="native-card state-box">
				<text class="state-title">项目列表读取失败</text>
				<text class="state-desc">{{ errorMsg }}</text>
				<view class="primary-btn" @click="loadProjects()">重试</view>
			</view>

			<view v-else-if="!filteredProjects.length" class="native-card state-box">
				<text class="state-title">{{ emptyTitle }}</text>
				<text class="state-desc">告诉星图你的课程目标、基础与可用时间，即可开始独立学习规划。</text>
				<view class="primary-btn" @click="handleNewProject">去星图新建项目</view>
			</view>

			<view v-else class="project-list">
				<view
					v-for="proj in filteredProjects"
					:key="proj.projectId"
					class="native-card proj-card"
					role="button"
					@click="handleOpenProject(proj)"
				>
					<view class="proj-card__top">
						<text class="proj-card__title">{{ proj.title }}</text>
						<text class="proj-badge" :class="`proj-badge--${(proj.filterGroup || proj.status || 'draft').toLowerCase()}`">{{ proj.statusLabel }}</text>
					</view>
					<text v-if="proj.stageTitle || (proj.totalDays && proj.filterGroup !== 'DRAFT')" class="proj-card__stage">
						{{ proj.stageTitle || '当前阶段' }}
						<text v-if="proj.totalDays && proj.filterGroup !== 'DRAFT'"> · 第 {{ proj.dayIndex || 1 }} / {{ proj.totalDays }} 天</text>
					</text>
					<text v-if="proj.goal" class="proj-card__goal">{{ proj.goal }}</text>

					<view v-if="proj.filterGroup === 'ACTIVE' || proj.filterGroup === 'COMPLETED'" class="proj-prog">
						<view v-if="proj.overallProgress !== null" class="prog-track">
							<view class="prog-fill" :style="{ width: `${proj.overallProgress}%` }"></view>
						</view>
						<view class="proj-prog__foot">
							<text v-if="proj.todayMinutesPlanned !== null && proj.todayMinutesPlanned > 0" class="proj-meta">
								今日计划 {{ formatMinutes(proj.todayMinutesPlanned) }}
								<text v-if="proj.todayTotalUnits !== null"> · 已完成 {{ proj.todayCompletedUnits ?? 0 }}/{{ proj.todayTotalUnits }} 单元</text>
							</text>
							<text v-else-if="proj.status === 'COMPLETED'" class="proj-meta">已完成全部阶段任务</text>
							<text v-else class="proj-meta">今日暂无已排定计划</text>
							<text v-if="proj.overallProgress !== null" class="proj-pct">{{ proj.overallProgress }}%</text>
						</view>
					</view>
				</view>
			</view>

			<view class="create-wrap">
				<view class="secondary-btn" @click="handleNewProject">＋ 新建学习项目</view>
				<text v-if="isSample" class="sample-note">示例内容 · 真实接口待联调</text>
			</view>
		</view>
	</view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import TimeBackground from '@/components/TimeBackground.vue';
import { listProjects, classifyProjectFilterGroup } from '@/api/v2/index.js';
import { formatMinutes } from '@/utils/format.js';
import { createViewGuard } from '@/utils/viewGuard.js';
import { isDevMockMode } from '@/utils/dataSource.js';
import { mergeLegacyProjects } from '@/api/v2/legacyProjects.js';
import { openDay, openProject, openReview, openReport, openChat } from '@/utils/nav.js';

const filterTabs = computed(() => [
	{ key: 'ACTIVE', label: '进行中' },
	{ key: 'DRAFT', label: '草稿' },
	{ key: 'PAUSED', label: '暂停' },
	{ key: 'COMPLETED', label: '已完成' },
    ...(countFor('LEGACY') ? [{key:'LEGACY',label:'历史'}] : [])
]);

const routeOptions = ref({});
const activeFilter = ref('ACTIVE');
const projects = ref([]);
const loading = ref(true);
const viewKind = ref('ready'); // ready | unavailable | forbidden | error
const errorMsg = ref('');
const isSample = ref(false);
const legacyError = ref(false);
const guard = createViewGuard();

const groupOf = (p) => p?.filterGroup || classifyProjectFilterGroup(p?.status);
const countFor = (status) => projects.value.filter(p => groupOf(p) === status).length;
const filteredProjects = computed(() => projects.value.filter(p => groupOf(p) === activeFilter.value));

const emptyTitle = computed(() => ({
	ACTIVE: '还没有进行中的项目',
	DRAFT: '暂无待确认草稿',
	PAUSED: '暂无暂停的项目',
	COMPLETED: '还没有已完成的项目'
}[activeFilter.value] || '暂无项目'));

async function loadProjects() {
	const token = guard.begin({ userId: uni.getStorageSync('userId') || '' });
	loading.value = true;
	errorMsg.value = '';
	viewKind.value = 'ready';
    legacyError.value=false;
	try {
		if (!uni.getStorageSync('token') && !isDevMockMode(routeOptions.value)) throw {code:401,message:'登录后查看你的学习项目。'};
        const res = await listProjects(routeOptions.value);
        if (!res.__sample) {
            const cursors=new Set();
            while(res.cursor && token.isValid()){
                if (cursors.has(res.cursor)) throw Error('项目分页异常，请刷新。');
                cursors.add(res.cursor);
                const page=await listProjects({...routeOptions.value,cursor:res.cursor});
                res.items.push(...page.items);
                res.cursor=page.cursor;
            }
            if (!token.isValid()) return;
            try {
                res.items = await mergeLegacyProjects(res.items);
            } catch (e) {
                if (!token.isValid()) return;
                if (e.code === 401 || !res.items.some(p=>p.status!=='LEGACY')) throw e;
                legacyError.value=true;
                res.items=res.items.filter(p=>p.status!=='LEGACY');
            }
        }
		if (!token.isValid()) return;
		projects.value = Array.isArray(res?.items) ? res.items : [];
		if(activeFilter.value==='LEGACY' && !countFor('LEGACY'))activeFilter.value='ACTIVE';
		isSample.value = Boolean(res?.__sample);
	} catch (err) {
		if (!token.isValid()) return;
		projects.value = [];
		isSample.value = false;
		if (err?.kind === 'unavailable' || err?.code === 501) {
			viewKind.value = 'unavailable';
		} else if (err?.kind === 'forbidden' || err?.kind === 'unauthorized' || err?.code === 401 || err?.code === 403) {
			viewKind.value = 'forbidden';
		} else {
			viewKind.value = 'error';
		}
		errorMsg.value = err?.message || '学习项目读取失败，请重试。';
	} finally {
		if (token.isValid()) loading.value = false;
	}
}

onLoad((opts) => {
	routeOptions.value = opts || {};
	if (opts?.tab && filterTabs.value.some(t => t.key === opts.tab)) activeFilter.value = opts.tab;
});
onShow(() => { loadProjects(); });

function handleOpenProject(proj) {
    if (proj.status === 'LEGACY') {
        if(proj.dailyPlanId)openDay({profileId:proj.profileId,dailyPlanId:proj.dailyPlanId,date:proj.date});
        else uni.navigateTo({url:'/pages/profile/profile-detail?profileId='+encodeURIComponent(proj.profileId)});
        return;
    }
	const group = groupOf(proj);
	if (group === 'DRAFT') {
		if (proj.draftId && proj.draftKind) {
			openReview({ projectId: proj.projectId, draftId: proj.draftId, kind: proj.draftKind });
		} else {
			openChat({ intent: 'resume_profile', projectId: proj.projectId, projectTitle: proj.title, sessionId: proj.sessionId || '' });
		}
		return;
	}
	if (group === 'COMPLETED') {
		openReport({ projectId: proj.projectId, scope: 'final' });
		return;
	}
	openProject({ projectId: proj.projectId });
}

function handleNewProject() {
	openChat({ intent: 'plan' });
}

function goLogin() {
	uni.navigateTo({ url: '/pages/login/login' });
}
</script>

<style lang="scss" scoped>
.native-learn-page { position: relative; isolation: isolate; min-height: 100vh; }
.learn-inner { position: relative; z-index: 1; padding: calc(var(--status-bar-height, 0px) + 28rpx) 28rpx 120rpx; max-width: 760px; margin: 0 auto; box-sizing: border-box; }
.learn-header { display: flex; flex-direction: column; gap: 6rpx; margin-bottom: 20rpx; }
.learn-title { font-size: 44rpx; font-weight: 700; color: var(--a3-text-main); }
.learn-sub { font-size: 24rpx; color: var(--a3-text-muted); }
.filter-tabs { display: flex; align-items: center; gap: 22rpx; flex-wrap:wrap; margin-bottom: 22rpx; border-bottom: 1rpx solid var(--a3-border); }
.filter-tab { position: relative; padding: 14rpx 4rpx 16rpx; display: flex; align-items: baseline; gap: 6rpx; cursor: pointer; }
.filter-tab__text { font-size: 28rpx; color: var(--a3-text-muted); }
.filter-tab.active .filter-tab__text { color: var(--a3-text-main); font-weight: 700; }
.filter-tab.active::after { content: ''; position: absolute; left: 0; right: 0; bottom: -1rpx; height: 4rpx; border-radius: 999rpx; background: var(--a3-accent); }
.filter-tab__count { font-size: 22rpx; color: var(--a3-text-sub); }
.native-card { background: rgba(255, 255, 255, 0.88); border: 1rpx solid var(--a3-border-light); border-radius: 26rpx; box-shadow: var(--a3-shadow-card); padding: 28rpx; box-sizing: border-box; }
.state-box { display: flex; flex-direction: column; gap: 14rpx; align-items: flex-start; }
.state-title { font-size: 32rpx; font-weight: 700; color: var(--a3-text-main); }
.state-desc { font-size: 25rpx; line-height: 1.6; color: var(--a3-text-muted); }
.project-list { display: flex; flex-direction: column; gap: 20rpx; }
.proj-card { display: flex; flex-direction: column; gap: 10rpx; cursor: pointer; }
.proj-card:active { opacity: 0.85; }
.proj-card__top { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; }
.proj-card__title { font-size: 34rpx; font-weight: 700; color: var(--a3-text-main); flex: 1; min-width: 0; }
.proj-badge { padding: 4rpx 16rpx; border-radius: 999rpx; font-size: 22rpx; font-weight: 600; flex-shrink: 0; }
.proj-badge--active { background: var(--a3-accent-soft); color: var(--a3-accent); }
.proj-badge--draft { background: #fff4df; color: #9a6500; }
.proj-badge--completed { background: #e8f7f0; color: #2d8560; }
.proj-badge--paused { background: #f2f4f7; color: #667085; }
.proj-card__stage { font-size: 25rpx; color: #36455d; font-weight: 500; }
.proj-card__goal { font-size: 24rpx; color: var(--a3-text-muted); line-height: 1.5; }
.proj-prog { margin-top: 8rpx; display: flex; flex-direction: column; gap: 10rpx; }
.prog-track { height: 10rpx; border-radius: 999rpx; background: #e9eef5; overflow: hidden; }
.prog-fill { height: 100%; border-radius: 999rpx; background: var(--a3-accent); }
.proj-prog__foot { display: flex; justify-content: space-between; align-items: center; gap: 10rpx; }
.proj-meta { font-size: 22rpx; color: var(--a3-text-sub); }
.proj-pct { font-size: 23rpx; font-weight: 700; color: var(--a3-text-main); font-variant-numeric: tabular-nums; }
.create-wrap { margin-top: 28rpx; display: flex; flex-direction: column; gap: 14rpx; align-items: center; }
.primary-btn { min-height: 44px; padding: 0 32rpx; border-radius: 20rpx; background: var(--a3-primary); color: #ffffff; font-size: 26rpx; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; cursor: pointer; }
.ghost-btn { min-height: 44px; padding: 0 28rpx; border-radius: 20rpx; background: rgba(255, 255, 255, 0.9); border: 1rpx solid var(--a3-border); color: var(--a3-text-main); font-size: 26rpx; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; cursor: pointer; }
.state-actions { display: flex; align-items: center; gap: 16rpx; flex-wrap: wrap; }
.secondary-btn { width: 100%; min-height: 46px; border-radius: 22rpx; background: rgba(255, 255, 255, 0.85); border: 1rpx solid var(--a3-border); color: var(--a3-text-main); font-size: 27rpx; font-weight: 600; display: flex; align-items: center; justify-content: center; cursor: pointer; }
.sample-note { font-size: 22rpx; color: var(--a3-text-sub); }
</style>
