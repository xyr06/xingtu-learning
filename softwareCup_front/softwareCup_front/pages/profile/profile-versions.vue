<template>
	<view class="page a3-state-page">
		<view class="page-atmosphere" aria-hidden="true">
			<view class="archive-orbit orbit-one"></view>
			<view class="archive-orbit orbit-two"></view>
			<view class="archive-star star-one"></view>
			<view class="archive-star star-two"></view>
			<view class="archive-star star-three"></view>
		</view>
		<view class="custom-nav">
			<view class="nav-side nav-back" hover-class="nav-back--pressed" @click="goBack">
				<up-icon name="arrow-left" size="21" color="#1a1a1a"></up-icon>
			</view>
			<text class="nav-title">画像历史</text>
			<view class="nav-side"></view>
		</view>
		<view class="page-head">
			<view class="head-main">
				<view class="head-copy">
					<text class="title">画像历史</text>
					<text class="subtitle">这里只记录确认导入过的画像，未导出的对话草稿不会进入历史。</text>
				</view>
				<view v-if="versions.length" class="version-counter">
					<text class="counter-number">{{ versions.length }}</text>
					<text class="counter-label">个版本</text>
				</view>
			</view>
		</view>

		<view v-if="loading" class="empty-card a3-full-page-state">
			<AppLoadingState title="正在加载画像版本" description="正在同步已确认的画像记录" />
		</view>
		<view v-else-if="!versions.length" class="empty-card a3-full-page-state">暂无已确认的画像版本</view>

		<view v-else class="timeline">
			<view class="version-row" :class="{ current: item.isCurrent }"
				v-for="(item, index) in versions" :key="item.versionId">
				<view class="timeline-rail">
					<view class="dot" :class="{ current: item.isCurrent }">
						<text>{{ item.version }}</text>
					</view>
					<view class="line"></view>
				</view>
				<view class="version-content">
					<view class="version-card"
						:class="{ current: item.isCurrent, expanded: expandedVersionId === item.versionId }"
						@click="toggleVersion(item.versionId)">
					<view class="card-accent"></view>
					<view class="card-head">
						<view class="heading">
							<view class="source-chip">
								<up-icon :name="item.source === 'build' ? 'star' : 'reload'" size="12" color="#5c73aa"></up-icon>
								<text>{{ item.source === 'build' ? '首次确认' : '画像更新' }}</text>
							</view>
							<text class="version-title">{{ item.title }}</text>
							<view class="version-time-row">
								<up-icon name="clock" size="12" color="#8a93a3"></up-icon>
								<text class="version-time">{{ formatTime(item.createTime) }}</text>
							</view>
						</view>
						<view class="badges">
							<text class="badge">V{{ item.version }}</text>
							<text v-if="item.isCurrent" class="badge current">当前画像</text>
						</view>
					</view>

					<view class="goal-panel">
						<view class="goal-heading">
							<view class="goal-marker"></view>
							<text>阶段目标</text>
						</view>
						<text class="goal">{{ item.profile?.learningGoal || '暂无学习目标' }}</text>
					</view>

					<view v-if="expandedVersionId === item.versionId" class="detail">
						<view class="field foundation-field">
							<view class="field-heading">
								<view class="field-icon"><up-icon name="level" size="14" color="#4f7df3"></up-icon></view>
								<text class="label">基础水平</text>
							</view>
							<text class="field-value">{{ item.profile?.foundationLevel || '待补充' }}</text>
						</view>
						<view class="field history-field">
							<view class="field-heading">
								<view class="field-icon"><up-icon name="file-text" size="14" color="#8b66c9"></up-icon></view>
								<text class="label">学习经历</text>
							</view>
							<text class="field-value">{{ item.profile?.learningHistory || '待补充' }}</text>
						</view>
						<view class="field full weak-field">
							<view class="field-heading">
								<view class="field-icon"><up-icon name="warning" size="14" color="#c7863c"></up-icon></view>
								<text class="label">薄弱点</text>
							</view>
							<text class="field-value">{{ formatList(item.profile?.weakPoints) }}</text>
						</view>
						<view class="field full cognitive-field">
							<view class="field-heading">
								<view class="field-icon"><up-icon name="eye" size="14" color="#318577"></up-icon></view>
								<text class="label">认知风格</text>
							</view>
							<text class="field-value">{{ item.profile?.cognitiveStyle || '待补充' }}</text>
						</view>
						<view class="field error-field">
							<view class="field-heading">
								<view class="field-icon"><up-icon name="error-circle" size="14" color="#c05d68"></up-icon></view>
								<text class="label">易错偏好</text>
							</view>
							<text class="field-value">{{ formatList(item.profile?.errorPreference) }}</text>
						</view>
						<view class="field resource-field">
							<view class="field-heading">
								<view class="field-icon"><up-icon name="bookmark" size="14" color="#3976b5"></up-icon></view>
								<text class="label">资源偏好</text>
							</view>
							<text class="field-value">{{ formatList(item.profile?.resourcePreference) }}</text>
						</view>
						<view class="field full time-field">
							<view class="field-heading">
								<view class="field-icon"><up-icon name="clock" size="14" color="#4f7df3"></up-icon></view>
								<text class="label">可投入时间</text>
							</view>
							<text class="field-value">{{ item.profile?.availableTime || '待补充' }}</text>
						</view>
					</view>

						<view class="expand-row">
							<text>{{ expandedVersionId === item.versionId ? '收起详情' : '查看完整画像' }}</text>
							<view class="expand-icon">
								<up-icon :name="expandedVersionId === item.versionId ? 'arrow-up' : 'arrow-down'"
									size="13" color="#536ca7"></up-icon>
							</view>
						</view>
					</view>

					<view v-if="item.changeEvent && index < versions.length - 1" class="change-event">
						<view class="change-event-pin">
							<view class="pin-core"></view>
						</view>
						<view class="change-event-card">
							<view class="change-event-head">
								<view class="change-event-date">
									<up-icon name="clock" size="12" color="#667085"></up-icon>
									<text>{{ formatEventTime(item.changeEvent.requestedAt) }}</text>
								</view>
								<view class="planning-choice" :class="planningActionClass(item.changeEvent.planningAction)">
									<up-icon :name="planningActionIcon(item.changeEvent.planningAction)" size="12"
										:color="planningActionColor(item.changeEvent.planningAction)"></up-icon>
									<text>{{ item.changeEvent.planningActionLabel }}</text>
								</view>
							</view>
							<view class="request-row">
								<text class="request-label">用户原始要求</text>
								<text class="request-text">“{{ item.changeEvent.requestText }}”</text>
							</view>
							<text v-if="item.changeEvent.changeSummary" class="change-summary">
								{{ item.changeEvent.changeSummary }}
							</text>
						</view>
					</view>
				</view>
			</view>
		</view>
	</view>
</template>

<script setup>
	import { ref } from 'vue';
	import { onLoad } from '@dcloudio/uni-app';
	import { getProfileVersionsApi } from '@/api/profile.js';
	import AppLoadingState from '@/components/AppLoadingState.vue';

	const taskId = ref('');
	const loading = ref(false);
	const versions = ref([]);
	const expandedVersionId = ref('');
	const demoMode = ref(false);
	const goBack = () => uni.navigateBack();

	// 展示用画像历史：接口数据仍优先作为当前版本，其余记录用于预览多版本时间线效果。
	const showcaseVersions = [
		{
			versionId: 'showcase-profile-v4',
			version: 4,
			isCurrent: true,
			title: '计算机网络学习画像',
			createTime: '2026-07-12T23:11:00',
			source: 'update',
			changeEvent: {
				requestText: '每天可以投入 3 小时，希望继续补基础，并把网络层作为近期重点。',
				requestedAt: '2026-07-12T23:11:00',
				planningAction: 'REPLAN_DAILY_PLAN',
				planningActionLabel: '同步更新每日计划',
				changeSummary: '学习重点与可投入时间发生变化'
			},
			profile: {
				learningGoal: '补基础，建立完整的计算机网络知识框架',
				foundationLevel: '一般',
				learningHistory: '上过课，有基础概念印象',
				weakPoints: ['网络层', '物理链路层'],
				cognitiveStyle: '图示理解与动手练习都可以',
				errorPreference: ['概念边界混淆', '计算疏漏'],
				resourcePreference: ['练习题', '知识图谱'],
				availableTime: '每天 3 小时'
			}
		},
		{
			versionId: 'showcase-profile-v3',
			version: 3,
			isCurrent: false,
			title: '计算机网络学习画像',
			createTime: '2026-07-09T20:42:00',
			source: 'update',
			changeEvent: {
				requestText: '接下来想重点突破网络层和数据链路层，减少已经掌握内容的重复。',
				requestedAt: '2026-07-09T20:42:00',
				planningAction: 'REPLAN_PATH',
				planningActionLabel: '同步更新学习路径',
				changeSummary: '阶段目标与薄弱点发生变化'
			},
			profile: {
				learningGoal: '重点突破网络层与数据链路层',
				foundationLevel: '一般',
				learningHistory: '完成过基础课程，能说出 OSI 分层',
				weakPoints: ['IP 分片', '子网划分', '差错检测'],
				cognitiveStyle: '先看结构图，再用题目巩固',
				errorPreference: ['子网掩码计算', '协议层级混淆'],
				resourcePreference: ['专题讲解', '专项练习'],
				availableTime: '每天 2.5 小时'
			}
		},
		{
			versionId: 'showcase-profile-v2',
			version: 2,
			isCurrent: false,
			title: '计算机网络学习画像',
			createTime: '2026-07-03T18:26:00',
			source: 'update',
			changeEvent: {
				requestText: '先梳理 TCP/IP 体系，再补齐传输层和拥塞控制的核心概念。',
				requestedAt: '2026-07-03T18:26:00',
				planningAction: 'KEEP_CURRENT_PLAN',
				planningActionLabel: '继续原计划',
				changeSummary: '画像已更新，学习安排暂不联动'
			},
			profile: {
				learningGoal: '梳理 TCP/IP 体系并补齐核心概念',
				foundationLevel: '入门',
				learningHistory: '了解 OSI 与 TCP/IP 的基本分层',
				weakPoints: ['传输层', '拥塞控制', '路由算法'],
				cognitiveStyle: '偏好由案例反推原理',
				errorPreference: ['术语记忆不牢', '过程顺序遗漏'],
				resourcePreference: ['动画视频', '思维导图'],
				availableTime: '每天 2 小时'
			}
		},
		{
			versionId: 'showcase-profile-v1',
			version: 1,
			isCurrent: false,
			title: '计算机网络学习画像',
			createTime: '2026-06-28T14:08:00',
			source: 'build',
			profile: {
				learningGoal: '从零开始复习计算机网络',
				foundationLevel: '基础较弱',
				learningHistory: '学校课程接触过，尚未系统复习',
				weakPoints: ['知识点零散', '协议作用不清晰'],
				cognitiveStyle: '更容易通过图示和类比理解',
				errorPreference: ['概念混淆'],
				resourcePreference: ['基础讲解', '短视频'],
				availableTime: '每天 1.5 小时'
			}
		}
	];

	const planningActionMeta = {
		KEEP_CURRENT_PLAN: {
			label: '继续原计划',
			icon: 'pause-circle',
			color: '#758197',
			className: 'keep'
		},
		REPLAN_PATH: {
			label: '同步更新学习路径',
			icon: 'map',
			color: '#5c6fd0',
			className: 'path'
		},
		REPLAN_DAILY_PLAN: {
			label: '同步更新每日计划',
			icon: 'calendar',
			color: '#278d81',
			className: 'daily'
		},
		UNKNOWN: {
			label: '联动选择未记录',
			icon: 'info-circle',
			color: '#8993a4',
			className: 'unknown'
		}
	};

	const normalizePlanningAction = (value) => {
		const text = String(value || '').trim().toUpperCase();
		if (planningActionMeta[text]) return text;
		if (text.includes('DAILY') || text.includes('PLAN_UPDATE')) return 'REPLAN_DAILY_PLAN';
		if (text.includes('PATH')) return 'REPLAN_PATH';
		if (text.includes('KEEP') || text.includes('CURRENT')) return 'KEEP_CURRENT_PLAN';
		return 'UNKNOWN';
	};

	const normalizeChangeEvent = (item = {}) => {
		if (item.source === 'build') return null;
		const raw = item.changeEvent || item.change_event || item.updateEvent || {};
		const planningAction = normalizePlanningAction(
			raw.planningAction
			|| raw.planning_action
			|| item.planningAction
			|| item.adaptationChoice
			|| item.recommendedMode
		);
		const meta = planningActionMeta[planningAction];
		return {
			requestText: String(
				raw.requestText
				|| raw.request_text
				|| item.originalRequest
				|| item.userRequest
				|| item.updateRequest
				|| '旧版本未记录更新原文'
			).trim(),
			requestedAt: raw.requestedAt || raw.requested_at || item.requestedAt || item.createTime,
			planningAction,
			planningActionLabel: raw.planningActionLabel || raw.planning_action_label || meta.label,
			changeSummary: raw.changeSummary || raw.change_summary || item.changeSummary || ''
		};
	};

	const normalizeVersion = (item) => ({
		...item,
		changeEvent: normalizeChangeEvent(item)
	});

	const buildShowcaseHistory = (apiVersions = []) => {
		if (apiVersions.length >= showcaseVersions.length) return apiVersions;
		const current = apiVersions.find(item => item.isCurrent) || apiVersions[0];
		const realHistory = apiVersions
			.filter(item => item !== current)
			.sort((a, b) => String(b.createTime || '').localeCompare(String(a.createTime || '')));
		const previewCurrent = current ? {
			...showcaseVersions[0],
			...current,
			source: 'update',
			profile: {
				...showcaseVersions[0].profile,
				...(current.profile || {})
			}
		} : showcaseVersions[0];
		const merged = [previewCurrent, ...realHistory, ...showcaseVersions.slice(1)];
		const unique = merged.filter((item, index, list) =>
			list.findIndex(candidate => candidate.versionId === item.versionId) === index
		);
		return unique.slice(0, showcaseVersions.length).map((item, index) => ({
			...item,
			version: showcaseVersions.length - index,
			isCurrent: index === 0
		}));
	};

	const loadVersions = async () => {
		if (!taskId.value) return;
		loading.value = true;
		try {
			const res = await getProfileVersionsApi(taskId.value);
			const apiVersions = Array.isArray(res.data) ? res.data : [];
			const sourceVersions = demoMode.value ? buildShowcaseHistory(apiVersions) : apiVersions;
			versions.value = sourceVersions.map(normalizeVersion);
			expandedVersionId.value = versions.value.find(item => item.isCurrent)?.versionId
				|| versions.value[0]?.versionId
				|| '';
		} catch (error) {
			versions.value = demoMode.value ? buildShowcaseHistory().map(normalizeVersion) : [];
			expandedVersionId.value = versions.value[0]?.versionId || '';
		} finally {
			loading.value = false;
		}
	};

	const toggleVersion = (versionId) => {
		expandedVersionId.value = expandedVersionId.value === versionId ? '' : versionId;
	};
	const formatList = (items) => Array.isArray(items) && items.length ? items.join('、') : '待补充';
	const formatTime = (value) => {
		if (!value) return '时间未知';
		const text = String(value).replace('T', ' ');
		return text.length >= 16 ? text.slice(0, 16) : text;
	};
	const formatEventTime = (value) => {
		const text = formatTime(value);
		if (text === '时间未知') return '更新时间未知';
		const [date, time = ''] = text.split(' ');
		const parts = date.split('-');
		if (parts.length !== 3) return `更新于 ${text}`;
		return `更新于 ${parts[1]}月${parts[2]}日${time ? ` ${time}` : ''}`;
	};
	const planningActionClass = (action) => planningActionMeta[normalizePlanningAction(action)].className;
	const planningActionIcon = (action) => planningActionMeta[normalizePlanningAction(action)].icon;
	const planningActionColor = (action) => planningActionMeta[normalizePlanningAction(action)].color;

	onLoad((options) => {
		taskId.value = options?.taskId || '';
		demoMode.value = options?.demo === '1' || options?.demo === 'true';
		loadVersions();
	});
</script>

<style lang="scss" scoped>
	.page {
		position: relative;
		isolation: isolate;
		overflow: hidden;
		min-height: 100vh;
		padding: 0 28rpx 110rpx;
		background:
			radial-gradient(circle at 8% 2%, rgba(88, 176, 205, 0.1), transparent 23%),
			radial-gradient(circle at 94% 12%, rgba(93, 111, 199, 0.09), transparent 27%),
			linear-gradient(180deg, #f8fbff 0%, #f6f8fb 34%, #f7f9fc 100%);
		box-sizing: border-box;
	}

	.custom-nav {
		position: relative;
		z-index: 20;
		display: flex;
		align-items: center;
		justify-content: space-between;
		height: 88rpx;
		box-sizing: content-box;
		padding-top: calc(var(--status-bar-height) + 8rpx);
		margin-bottom: 22rpx;
		background: transparent;
	}

	.nav-side { width: 68rpx; height: 68rpx; border-radius: 20rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
	.nav-back { background: rgba(255,255,255,.54); border: 1rpx solid rgba(57,82,105,.07); box-shadow: 0 8rpx 22rpx rgba(36,55,73,.05); transition: transform .18s ease, background .18s ease; }
	.nav-back:active,
	.nav-back--pressed { transform: scale(.92); background: rgba(255,255,255,.7); }
	.nav-title { color: #1a1a1a; font-size: 32rpx; font-weight: 700; letter-spacing: 1rpx; }

	.page > :not(.page-atmosphere) {
		position: relative;
		z-index: 1;
	}

	.page-atmosphere {
		position: absolute;
		z-index: 0;
		top: 0;
		right: 0;
		left: 0;
		height: 520rpx;
		overflow: hidden;
		pointer-events: none;
		-webkit-mask-image: linear-gradient(to bottom, #000 0%, #000 64%, transparent 100%);
		mask-image: linear-gradient(to bottom, #000 0%, #000 64%, transparent 100%);
	}

	.archive-orbit {
		position: absolute;
		border: 2rpx solid rgba(81, 112, 184, 0.11);
		border-radius: 50%;
		transform: rotate(-22deg);
	}

	.orbit-one {
		top: -210rpx;
		right: -96rpx;
		width: 480rpx;
		height: 480rpx;
	}

	.orbit-two {
		top: 84rpx;
		left: -170rpx;
		width: 350rpx;
		height: 350rpx;
		border-color: rgba(67, 159, 151, 0.09);
	}

	.archive-star {
		position: absolute;
		width: 9rpx;
		height: 9rpx;
		border-radius: 3rpx;
		background: rgba(82, 111, 185, 0.35);
		transform: rotate(45deg);
		box-shadow: 0 0 16rpx rgba(82, 111, 185, 0.18);
	}

	.star-one {
		top: 86rpx;
		right: 136rpx;
	}

	.star-two {
		top: 228rpx;
		left: 58rpx;
		width: 6rpx;
		height: 6rpx;
		background: rgba(57, 146, 137, 0.38);
	}

	.star-three {
		top: 306rpx;
		right: 66rpx;
		width: 7rpx;
		height: 7rpx;
	}

	.page-head {
		display: flex;
		flex-direction: column;
		margin-bottom: 32rpx;
		padding: 8rpx 4rpx 0;
	}

	.head-main {
		display: flex;
		align-items: flex-end;
		justify-content: space-between;
		gap: 24rpx;
	}

	.head-copy {
		min-width: 0;
		flex: 1;
		display: flex;
		flex-direction: column;
	}

	.title {
		font-size: 44rpx;
		line-height: 1.18;
		font-weight: 700;
		letter-spacing: -1rpx;
		color: #162039;
	}

	.subtitle {
		margin-top: 13rpx;
		font-size: 24rpx;
		line-height: 1.55;
		color: #8a93a3;
	}

	.version-counter {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		width: 100rpx;
		height: 100rpx;
		flex-shrink: 0;
		border: 1rpx solid rgba(81, 111, 184, 0.13);
		border-radius: 28rpx;
		background: rgba(255, 255, 255, 0.74);
		box-shadow:
			0 14rpx 34rpx rgba(57, 76, 117, 0.08),
			inset 0 1rpx 0 rgba(255, 255, 255, 0.95);
	}

	.counter-number {
		font-size: 36rpx;
		line-height: 1;
		font-weight: 700;
		color: #2a3b64;
	}

	.counter-label {
		margin-top: 8rpx;
		font-size: 20rpx;
		font-weight: 700;
		color: #8490a4;
	}

	.empty-card {
		padding: 42rpx;
		border: 1rpx solid rgba(81, 111, 184, 0.1);
		border-radius: 28rpx;
		background: rgba(255, 255, 255, 0.88);
		color: #8a93a3;
		box-shadow: 0 18rpx 48rpx rgba(46, 65, 104, 0.07);
	}

	.timeline {
		padding-top: 2rpx;
	}

	.version-row {
		display: flex;
		align-items: stretch;
	}

	.version-content {
		min-width: 0;
		flex: 1;
	}

	.timeline-rail {
		width: 58rpx;
		display: flex;
		flex-direction: column;
		align-items: center;
		flex-shrink: 0;
	}

	.dot {
		position: relative;
		z-index: 2;
		display: flex;
		align-items: center;
		justify-content: center;
		width: 42rpx;
		height: 42rpx;
		margin-top: 29rpx;
		border: 5rpx solid #ffffff;
		border-radius: 50%;
		background: #dbe2f0;
		box-shadow: 0 8rpx 20rpx rgba(61, 79, 121, 0.14);
		box-sizing: border-box;
		font-size: 20rpx;
		font-weight: 700;
		color: #64738f;

		&.current {
			border-color: #ffffff;
			background: linear-gradient(145deg, #31436f, #617ac2);
			color: #ffffff;
			box-shadow:
				0 8rpx 22rpx rgba(49, 67, 111, 0.24),
				0 0 0 8rpx rgba(87, 113, 184, 0.09);
		}
	}

	.line {
		width: 4rpx;
		flex: 1;
		min-height: 34rpx;
		margin-top: 4rpx;
		border-radius: 999rpx;
		background: linear-gradient(180deg, #b9c6e2, #dfe5f1);
	}

	.version-row:last-child .line {
		background: transparent;
	}

	.version-card {
		position: relative;
		isolation: isolate;
		overflow: hidden;
		flex: 1;
		width: 100%;
		min-width: 0;
		margin-bottom: 24rpx;
		padding: 30rpx;
		border: 1rpx solid rgba(76, 102, 159, 0.1);
		border-radius: 28rpx;
		background: rgba(255, 255, 255, 0.92);
		box-shadow:
			0 18rpx 46rpx rgba(45, 63, 101, 0.075),
			inset 0 1rpx 0 rgba(255, 255, 255, 0.96);
		transition: transform 0.18s ease, box-shadow 0.18s ease;
		box-sizing: border-box;

		&:active {
			transform: scale(0.992);
		}

		&.current {
			border-color: rgba(78, 109, 184, 0.16);
			background:
				radial-gradient(circle at 98% 0%, rgba(88, 110, 197, 0.12), transparent 29%),
				radial-gradient(circle at 4% 96%, rgba(65, 167, 149, 0.07), transparent 26%),
				linear-gradient(145deg, #ffffff, #f7faff);
			box-shadow:
				0 22rpx 54rpx rgba(45, 65, 111, 0.11),
				inset 0 1rpx 0 rgba(255, 255, 255, 0.98);
		}
	}

	.change-event {
		position: relative;
		display: flex;
		align-items: stretch;
		gap: 14rpx;
		margin: -8rpx 4rpx 28rpx -43rpx;
	}

	.change-event-pin {
		position: relative;
		z-index: 3;
		width: 28rpx;
		flex: 0 0 28rpx;
		display: flex;
		align-items: flex-start;
		justify-content: center;
		padding-top: 28rpx;
	}

	.change-event-pin::before,
	.change-event-pin::after {
		position: absolute;
		left: 50%;
		width: 2rpx;
		content: '';
		transform: translateX(-50%);
		background: #c9d3e8;
	}

	.change-event-pin::before {
		top: -17rpx;
		height: 42rpx;
	}

	.change-event-pin::after {
		top: 51rpx;
		bottom: -29rpx;
	}

	.pin-core {
		position: relative;
		z-index: 2;
		width: 13rpx;
		height: 13rpx;
		border: 4rpx solid #f8faff;
		border-radius: 50%;
		background: linear-gradient(135deg, #687bd3, #45aa9a);
		box-shadow: 0 0 0 5rpx rgba(91, 116, 193, .08);
	}

	.change-event-card {
		min-width: 0;
		flex: 1;
		padding: 20rpx 21rpx;
		border: 1rpx solid rgba(82, 108, 174, .11);
		border-radius: 20rpx;
		background:
			linear-gradient(135deg, rgba(243, 246, 255, .93), rgba(240, 250, 248, .85));
		box-shadow: 0 10rpx 28rpx rgba(48, 67, 111, .055), inset 0 1rpx 0 rgba(255, 255, 255, .9);
	}

	.change-event-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12rpx;
		flex-wrap: wrap;
	}

	.change-event-date {
		display: flex;
		align-items: center;
		gap: 7rpx;
		color: #758199;
		font-size: 20rpx;
		font-weight: 700;
	}

	.planning-choice {
		display: flex;
		align-items: center;
		gap: 7rpx;
		padding: 7rpx 12rpx;
		border: 1rpx solid rgba(111, 124, 152, .1);
		border-radius: 999rpx;
		background: rgba(245, 247, 250, .9);
		color: #758197;
		font-size: 20rpx;
		font-weight: 700;
	}

	.planning-choice.path {
		border-color: rgba(92, 111, 208, .12);
		background: rgba(237, 240, 255, .88);
		color: #5c6fd0;
	}

	.planning-choice.daily {
		border-color: rgba(39, 141, 129, .12);
		background: rgba(232, 248, 244, .9);
		color: #278d81;
	}

	.planning-choice.unknown {
		border-color: rgba(137, 147, 164, .13);
		background: rgba(244, 246, 249, .92);
		color: #8a93a3;
	}

	.request-row {
		display: flex;
		align-items: flex-start;
		gap: 13rpx;
		margin-top: 16rpx;
	}

	.request-label {
		flex: 0 0 auto;
		padding-top: 2rpx;
		color: #8a93a3;
		font-size: 20rpx;
		font-weight: 700;
	}

	.request-text {
		min-width: 0;
		color: #35415b;
		font-size: 22rpx;
		font-weight: 700;
		line-height: 1.55;
		display: -webkit-box;
		-webkit-box-orient: vertical;
		-webkit-line-clamp: 2;
		overflow: hidden;
		word-break: break-word;
	}

	.change-summary {
		display: block;
		margin-top: 10rpx;
		overflow: hidden;
		color: #8a94a7;
		font-size: 20rpx;
		line-height: 1.45;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.card-accent {
		position: absolute;
		z-index: 0;
		top: 0;
		left: 52rpx;
		right: 52rpx;
		height: 3rpx;
		border-radius: 0 0 999rpx 999rpx;
		background: linear-gradient(90deg, transparent, rgba(90, 115, 183, 0.36), transparent);
	}

	.version-card.current .card-accent {
		height: 4rpx;
		background: linear-gradient(90deg, transparent, #6683d0, #5ab8a2, transparent);
	}

	.version-row:nth-child(2) .card-accent {
		background: linear-gradient(90deg, transparent, rgba(139, 102, 201, 0.45), transparent);
	}

	.version-row:nth-child(3) .card-accent {
		background: linear-gradient(90deg, transparent, rgba(199, 134, 60, 0.42), transparent);
	}

	.version-row:nth-child(4) .card-accent {
		background: linear-gradient(90deg, transparent, rgba(49, 133, 119, 0.4), transparent);
	}

	.version-card > :not(.card-accent) {
		position: relative;
		z-index: 1;
	}

	.card-head {
		display: flex;
		justify-content: space-between;
		align-items: flex-start;
		gap: 18rpx;
	}

	.heading {
		min-width: 0;
		flex: 1;
		display: flex;
		flex-direction: column;
	}

	.source-chip {
		align-self: flex-start;
		display: flex;
		align-items: center;
		gap: 7rpx;
		margin-bottom: 12rpx;
		padding: 7rpx 12rpx;
		border: 1rpx solid rgba(84, 111, 172, 0.1);
		border-radius: 999rpx;
		background: rgba(240, 244, 253, 0.86);
		font-size: 20rpx;
		font-weight: 700;
		color: #667696;
	}

	.version-title {
		display: block;
		font-size: 30rpx;
		line-height: 1.35;
		font-weight: 700;
		color: #18233b;
	}

	.version-time-row {
		display: flex;
		align-items: center;
		gap: 7rpx;
		margin-top: 10rpx;
	}

	.version-time {
		font-size: 20rpx;
		color: #8995a8;
	}

	.badges {
		display: flex;
		align-items: flex-start;
		gap: 8rpx;
		flex-shrink: 0;
	}

	.badge {
		padding: 8rpx 13rpx;
		border: 1rpx solid rgba(83, 104, 150, 0.08);
		border-radius: 999rpx;
		background: rgba(246, 247, 250, 0.9);
		font-size: 20rpx;
		font-weight: 700;
		color: #69758a;

		&.current {
			border-color: rgba(255, 255, 255, 0.2);
			background: linear-gradient(135deg, #253553, #425a88);
			color: #ffffff;
			box-shadow: 0 8rpx 18rpx rgba(39, 55, 87, 0.17);
		}
	}

	.goal-panel {
		margin-top: 24rpx;
		padding: 20rpx 22rpx 22rpx;
		border: 1rpx solid rgba(81, 111, 184, 0.1);
		border-radius: 20rpx;
		background: linear-gradient(145deg, rgba(248, 250, 255, 0.96), rgba(244, 248, 255, 0.9));
	}

	.goal-heading {
		display: flex;
		align-items: center;
		gap: 9rpx;
		font-size: 20rpx;
		font-weight: 700;
		color: #7b889e;
	}

	.goal-marker {
		width: 7rpx;
		height: 22rpx;
		border-radius: 999rpx;
		background: linear-gradient(180deg, #5979ca, #53ad9b);
		box-shadow: 0 4rpx 12rpx rgba(79, 111, 190, 0.18);
	}

	.goal {
		display: block;
		margin-top: 10rpx;
		font-size: 26rpx;
		font-weight: 700;
		line-height: 1.5;
		color: #253149;
	}

	.detail {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 14rpx;
		margin-top: 26rpx;
		padding-top: 26rpx;
		border-top: 1rpx solid rgba(81, 111, 184, 0.1);
		animation: detail-reveal 0.2s ease-out;
	}

	.field {
		position: relative;
		overflow: hidden;
		display: flex;
		flex-direction: column;
		padding: 20rpx;
		border: 1rpx solid rgba(79, 111, 190, 0.09);
		border-radius: 20rpx;
		background: linear-gradient(145deg, #f8faff, #f4f7fd);
		font-size: 22rpx;
		line-height: 1.5;
		color: #29364d;
		box-shadow: inset 0 1rpx 0 rgba(255, 255, 255, 0.92);

		&.full {
			grid-column: 1 / -1;
		}
	}

	.field::after {
		content: '';
		position: absolute;
		right: -34rpx;
		bottom: -42rpx;
		width: 92rpx;
		height: 92rpx;
		border-radius: 50%;
		background: rgba(79, 111, 190, 0.04);
		pointer-events: none;
	}

	.history-field {
		border-color: rgba(139, 102, 201, 0.1);
		background: linear-gradient(145deg, #fbf9ff, #f6f4fb);
	}

	.weak-field {
		border-color: rgba(199, 134, 60, 0.11);
		background: linear-gradient(145deg, #fffcf8, #faf6ef);
	}

	.cognitive-field {
		border-color: rgba(49, 133, 119, 0.1);
		background: linear-gradient(145deg, #f8fcfb, #f2f8f7);
	}

	.error-field {
		border-color: rgba(192, 93, 104, 0.09);
		background: linear-gradient(145deg, #fffafa, #fbf5f6);
	}

	.resource-field {
		border-color: rgba(57, 118, 181, 0.09);
		background: linear-gradient(145deg, #f9fcff, #f3f8fc);
	}

	.time-field {
		background: linear-gradient(145deg, #fafbff, #f4f7fd);
	}

	.field-heading {
		display: flex;
		align-items: center;
		gap: 9rpx;
		min-width: 0;
	}

	.field-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 37rpx;
		height: 37rpx;
		flex-shrink: 0;
		border-radius: 12rpx;
		background: rgba(255, 255, 255, 0.86);
		box-shadow: 0 5rpx 13rpx rgba(62, 80, 119, 0.075);
	}

	.label {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-size: 20rpx;
		font-weight: 700;
		color: #7c899f;
	}

	.field-value {
		position: relative;
		z-index: 1;
		display: block;
		margin-top: 12rpx;
		font-size: 22rpx;
		line-height: 1.5;
		font-weight: 700;
		color: #29364d;
	}

	.expand-row {
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 10rpx;
		margin-top: 20rpx;
		padding-top: 17rpx;
		border-top: 1rpx solid rgba(81, 111, 184, 0.08);
		font-size: 22rpx;
		font-weight: 700;
		color: #697895;
	}

	.expand-icon {
		display: flex;
		align-items: center;
		justify-content: center;
		width: 33rpx;
		height: 33rpx;
		border-radius: 50%;
		background: #f0f4fc;
	}

	@keyframes detail-reveal {
		from {
			opacity: 0;
			transform: translateY(-8rpx);
		}

		to {
			opacity: 1;
			transform: translateY(0);
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.detail {
			animation: none;
		}
	}

/* 电脑与平板：内容列居中 */
.custom-nav { @include a3-desktop-block($a3-reading-max); }
.page-head, .timeline, .empty-card { @include a3-desktop($a3-reading-max); }
</style>
