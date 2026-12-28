<template>
	<view ref="chatRoot" class="starchat-container" :class="{ 'operation-open': showOperationPanel }">
		<AppDialogHost />
		<TimeBackground />

		<view class="chat-header">
			<view class="header-icon" @click="openHistory">
				<up-icon name="list" size="24" color="#1a1a1a"></up-icon>
			</view>
			<text class="header-title">{{ currentSessionTitle }}</text>
		</view>

		<scroll-view ref="chatScroll" :style="{bottom: inputHeight + 'px'}" class="chat-scroll-area" scroll-y="true" :scroll-into-view="scrollToViewId"
			:scroll-with-animation="scrollWithAnimation" :lower-threshold="80"
			@scroll="handleChatScroll" @scrolltolower="handleChatScrollToLower" @wheel.passive="handleChatWheel"
			@touchstart="handleChatTouchStart"
			@touchmove="handleChatTouchMove" @touchend="handleChatTouchEnd"
			@touchcancel="handleChatTouchEnd" @click="closeOperationPanel">
            <view v-if="isLoadingSession" class="session-loading">正在加载对话…</view>
			<view v-if="!isLoadingSession && messageList.length === 0" class="empty-animation-area">
				<view class="loader-wrapper">
					<view class="loader"></view>
					<view class="text-wrapper">
						<text class="loader-letter">欢</text>
						<text class="loader-letter">迎</text>
						<text class="loader-letter">使</text>
						<text class="loader-letter">用</text>
						<text class="loader-letter">星</text>
						<text class="loader-letter">图</text>
						<text class="loader-letter">智</text>
						<text class="loader-letter">能</text>
						<text class="loader-letter">体</text>
					</view>
				</view>

				<text class="guide-text">您好，我是您的专属学习智能体。</text>
				<text class="guide-sub-text">请在下方输入您的学习现状或目标，我们开始构建画像。</text>
				<view class="quick-entry-pills">
					<text class="quick-entry-pill" @click="startQuickShortcut('plan')">制定计划</text>
					<text class="quick-entry-pill" @click="startQuickShortcut('materials')">分析资料</text>
					<text class="quick-entry-pill" @click="openPhotoQaCamera">拍照答疑</text>
					<text class="quick-entry-pill" @click="startQuickShortcut('practice')">专项练习</text>
				</view>
			</view>

			<view v-else-if="messageList.length" class="message-list">
				<view class="message-item" v-for="(msg, index) in messageList" :key="msg.id || msg.localId || index" :id="'msg-' + index"
					:class="msg.role === 'user' ? 'msg-right' : 'msg-left'">
					<view class="bubble" :class="{
						'photo-image-bubble': isPhotoQaUserMessage(msg),
						'photo-result-bubble': msg.artifact?.type === 'photo_qa',
						'citation-result-bubble': msg.artifact?.type === 'source_citations',
						'artifact-result-bubble': msg.artifact && !['photo_qa', 'photo_qa_image', 'source_citations'].includes(msg.artifact.type)
					}">
						<view v-if="qaSourceLabel(msg) || qaStatusLabel(msg)" class="qa-badges">
							<text v-if="qaSourceLabel(msg)" class="qa-source">{{ qaSourceLabel(msg) }}</text>
							<text v-if="qaStatusLabel(msg)" class="qa-status">{{ qaStatusLabel(msg) }}</text>
						</view>
						<ChatPhotoImage v-if="isPhotoQaUserMessage(msg)" :image-id="msg.artifact.payload.imageId"
							:local-path="msg.artifact.status === 'local' ? msg.artifact.payload.imageUrl : ''"
							:active="isPageVisible" />
						<view v-else-if="msg.pending && msg.pendingType === 'photo_qa'" class="photo-qa-thinking">
							<view class="thinking-orbit"><view class="thinking-core"></view></view>
							<view class="thinking-copy">
								<text class="thinking-title">大模型正在思考</text>
								<text class="thinking-subtitle">正在识别题目并组织答案解析</text>
							</view>
							<view class="thinking-dots"><text></text><text></text><text></text></view>
						</view>
						<view v-else-if="msg.pending && !msg.streaming" class="agent-thinking-state">
							<text class="agent-thinking-label">{{ msg.stageMessage || '智能体正在分析' }}</text>
							<view class="agent-thinking-dots" aria-hidden="true">
								<text></text><text></text><text></text>
							</view>
						</view>
						<text v-else-if="msg.artifact?.type !== 'photo_qa'" class="msg-text"
							:class="{ 'local-notice': msg.localNotice }"
							style="white-space: pre-wrap;">{{ msg.content }}</text>
						<text v-if="msg.streaming" class="streaming-cursor">▋</text>
                        <button v-if="msg.role==='assistant' && index===messageList.length-1 && !msg.pending && !msg.localNotice && currentEventId && pendingAnswerField==='profileDetail'"
                            class="profile-skip-button" :disabled="isSending" hover-class="profile-skip-button--pressed"
                            @click.stop="sendTaskControl('跳过这题')">跳过这题</button>
						<view v-if="msg.artifact && msg.artifact.type !== 'photo_qa_image'" class="artifact-card"
							:class="{
								'photo-qa-artifact': msg.artifact.type === 'photo_qa',
								'citation-artifact': msg.artifact.type === 'source_citations'
							}">
							<template v-if="msg.artifact.type === 'photo_qa'">
								<view class="photo-qa-head">
									<view class="photo-qa-symbol">
										<up-icon name="camera" size="19" color="#ffffff"></up-icon>
									</view>
									<view class="photo-qa-heading">
										<text class="photo-qa-kicker">智能识题</text>
										<text class="photo-qa-title">拍照答疑结果</text>
									</view>
									<text class="photo-qa-status"
										:class="{ warning: msg.artifact.payload.needsRetake }">
										{{ msg.artifact.payload.needsRetake ? '需重拍' : '已识别' }}
									</text>
								</view>

								<view v-if="msg.artifact.payload.needsRetake" class="photo-qa-retake">
									<view class="photo-qa-retake-icon">
										<up-icon name="info-circle" size="18" color="#cf704f"></up-icon>
									</view>
									<view class="photo-qa-retake-copy">
										<text class="photo-qa-section-title">暂时无法可靠识别</text>
										<text class="photo-qa-section-text">
											{{ msg.artifact.payload.retakeReason || '请保持题目完整、文字清晰后重新拍摄。' }}
										</text>
										<view class="photo-qa-retake-button" hover-class="photo-qa-retake-button--pressed"
											@click.stop="openPhotoQaCamera">
											<up-icon name="camera" size="17" color="#ffffff"></up-icon>
											<text>重新拍摄</text>
										</view>
									</view>
								</view>

								<template v-else>
									<view class="photo-qa-section question">
										<view class="photo-qa-section-label"><view class="photo-qa-dot"></view><text>识别题目</text></view>
										<text class="photo-qa-section-text">{{ msg.artifact.payload.question }}</text>
									</view>
									<view class="photo-qa-section answer">
										<view class="photo-qa-section-label"><view class="photo-qa-dot"></view><text>答案</text></view>
										<text class="photo-qa-section-text strong">{{ msg.artifact.payload.answer }}</text>
									</view>
									<view v-if="msg.artifact.payload.analysis" class="photo-qa-section analysis">
										<view class="photo-qa-section-label"><view class="photo-qa-dot"></view><text>分步解析</text></view>
										<text class="photo-qa-section-text">{{ msg.artifact.payload.analysis }}</text>
									</view>
									<view v-if="msg.artifact.payload.knowledgePoints?.length" class="photo-qa-points">
										<text v-for="point in msg.artifact.payload.knowledgePoints" :key="point"
											class="photo-qa-point">{{ point }}</text>
									</view>
								</template>

								<view class="photo-qa-foot">
									<text>识别可信度</text>
									<text>{{ formatPhotoConfidence(msg.artifact.payload.confidence) }}</text>
								</view>
							</template>
							<template v-else-if="msg.artifact.type === 'source_citations'">
								<view class="citation-head" @click.stop="toggleCitations(msg.artifact.artifactId)">
									<view class="citation-heading">
										<view class="citation-symbol">
											<up-icon name="file-text" size="17" color="#ffffff"></up-icon>
										</view>
										<view>
											<text class="citation-title">来源引用（{{ msg.artifact.payload?.citations?.length || 0 }}）</text>
										</view>
									</view>
									<text class="citation-status">{{ expandedCitations[msg.artifact.artifactId] ? '收起' : '展开' }}</text>
								</view>
								<view v-if="expandedCitations[msg.artifact.artifactId]" class="citation-list">
									<view v-for="(citation, citationIndex) in (msg.artifact.payload?.citations || [])"
										:key="citation.sourceId || citationIndex" class="citation-item">
										<text class="citation-index">{{ citation.index || citationIndex + 1 }}</text>
										<view class="citation-copy">
											<button class="citation-source-title citation-source-link" role="button" tabindex="0" @keydown.enter.stop.prevent="openCitation(citation)" @keydown.space.stop.prevent="openCitation(citation)" :aria-label="'查看原文：' + (citation.title || '引用')" @click.stop="openCitation(citation)">{{ citation.title || citation.sourceId }}<text class="citation-open">查看原文</text></button>
										<text v-if="citation.locator || citation.chapterTitle || citation.chapterNo" class="citation-location">
											{{ citation.locator || citation.chapterTitle || `第 ${citation.chapterNo} 章` }}
											</text>
											<text v-if="citation.courseVersion" class="citation-location">
												{{ citation.courseName }} · {{ citation.courseVersion }}
											</text>
											<text v-if="citation.excerpt" class="citation-excerpt">{{ citation.excerpt }}</text>
										</view>
									</view>
								</view>
								<view v-if="msg.artifact.payload?.trust?.method === 'independent_claim_verification'
									&& msg.artifact.payload?.trust?.passed === true" class="citation-foot">
									<text>{{ msg.artifact.payload.trust.claimCount }} 条声明已核验</text>
								</view>
							</template>
						<template v-else-if="msg.artifact.type === 'profile'">
							<ProfileArtifactCard :profile="msg.artifact.payload" :editable="msg.artifact.status==='draft'" @choose-materials="openProfileMaterials(msg)" />
						</template>
							<template v-else-if="msg.artifact.type === 'path'">
								<PathArtifactCard :payload="msg.artifact.payload"
									:operation="msg.artifact.operation || msg.artifact.operationType || ''" />
							</template>
							<template v-else-if="msg.artifact.type === 'daily_plan'">
								<view class="artifact-head">
									<text class="artifact-title">{{ msg.artifact.payload.courseName || '每日学习计划' }}</text>
									<text class="artifact-tag">每日计划</text>
								</view>
								<view class="artifact-row">
					<text class="artifact-label">计划周期</text>
					<text class="artifact-value artifact-date-range">
						{{ dailyPlanLifecycleRange(msg.artifact.payload) }}
					</text>
								</view>
								<view v-if="isDailyPlanAdjustment(msg.artifact)" class="daily-segment-overview">
									<view v-for="segment in dailyPlanSegments(msg.artifact)" :key="segment.type"
										class="daily-segment-card" :class="segment.type">
										<view class="daily-segment-symbol">
											<up-icon :name="segment.type === 'retained' ? 'checkmark' : 'reload'" size="13"
												:color="segment.type === 'retained' ? '#748095' : '#ffffff'"></up-icon>
										</view>
										<view class="daily-segment-copy">
											<text class="daily-segment-kicker">{{ segment.kicker }}</text>
											<text class="daily-segment-title">{{ segment.title }}</text>
											<text v-if="segment.period" class="daily-segment-period">{{ segment.period }}</text>
										</view>
									</view>
								</view>
								<view class="path-preview-list" :class="{ segmented: isDailyPlanAdjustment(msg.artifact) }">
									<view v-for="segment in dailyPlanSegments(msg.artifact)" :key="`plans-${segment.type}`"
										class="daily-plan-segment" :class="segment.type">
										<view v-if="isDailyPlanAdjustment(msg.artifact)" class="daily-plan-segment-head">
											<view class="daily-plan-segment-mark"></view>
											<view class="daily-plan-segment-heading">
												<text>{{ segment.type === 'retained' ? '过去计划保留' : '今日起调整' }}</text>
												<text>{{ segment.plans.length }} 天</text>
											</view>
										</view>
										<view class="path-preview-item" :class="segment.type"
											v-for="(item, planIndex) in visibleDays(msg.artifact, segment)"
											:key="item.dailyPlanId || item.date || `${segment.type}-${planIndex}`">
											<view class="path-preview-date-wrap">
												<text class="path-preview-date">{{ item.date || item.planDate }}</text>
												<text v-if="isDailyPlanAdjustment(msg.artifact)" class="path-preview-status">
													{{ segment.type === 'retained' ? '保留' : '新规划' }}
												</text>
											</view>
											<view class="path-preview-copy">
												<text class="path-preview-title">{{ item.title }}</text>
												<text class="path-preview-target">
													{{ item.knowledgePoint || item.expectedOutcome }}
												</text>
												<StudyDayDetails :detail="item.dayDetail" />
                                                <button v-if="canOpenArtifactStudyDay(msg.artifact, item)"
                                                    class="answer-reopen" @click.stop="openArtifactStudyDay(msg.artifact, item)">打开当天学习</button>
                                                <text v-else-if="msg.artifact.status === 'imported'" class="artifact-legacy-hint">旧计划卡片缺少定位标识，请在首页或学习路径打开</text>
											</view>
										</view>
										<view v-if="segment.plans.length > 3" class="artifact-action secondary"
											@click.stop="toggleDays(msg.artifact, segment)">
											{{ expandedDays[dayGroupKey(msg.artifact, segment)] ? '收起日期' : `查看全部 ${segment.plans.length} 天` }}
										</view>
									</view>
								</view>
							</template>
							<template v-else-if="msg.artifact.type === 'study_resources'">
								<text v-if="msg.artifact.status === 'withdrawn'" class="artifact-value">课程依据已失效，资料已撤回。</text>
								<StudyBundlePreview v-else :bundle="msg.artifact.payload" :bundle-id="msg.artifact.importedEntityId || ''" />
							</template>
							<view v-if="!['photo_qa', 'source_citations'].includes(msg.artifact.type) && msg.artifact.status !== 'withdrawn'"
								class="artifact-actions">
								<view v-if="['profile', 'path', 'daily_plan'].includes(msg.artifact.type)"
									class="artifact-action secondary" @click.stop="openArtifactReview(msg.artifact)">
									查看完整详情
								</view>
								<view v-if="msg.artifact.type === 'profile' && msg.artifact.status === 'draft'"
									class="artifact-action secondary" @click.stop="reviseArtifact(msg)">
									修改或补充（可选）
								</view>
								<view v-if="msg.artifact.type === 'path' && msg.artifact.status === 'imported'"
									class="artifact-action" @click.stop="confirmGenerateDailyPlan(msg)">
									生成每日计划
								</view>
								<view v-else class="artifact-action"
									:class="{ disabled: msg.artifact.status !== 'draft' }"
									@click.stop="importArtifact(msg)">
									{{ artifactButtonText(msg.artifact) }}
								</view>
								<view v-if="['path', 'daily_plan'].includes(msg.artifact.type) && msg.artifact.status === 'imported'"
									class="artifact-action secondary" @click.stop="generateStudyResources(msg)">
									生成学习资料
								</view>
								<view v-if="msg.artifact.type === 'study_resources' && msg.artifact.status === 'imported'"
									class="artifact-action secondary" @click.stop="openCoursePractice(msg.artifact.payload.courseName)">
									打开同课题库
								</view>
							</view>
						</view>
					</view>
				</view>
			</view>

			<ProjectChat v-if="projectMode" :key="projectEpoch" ref="projectChat" :entry="projectEntry"
                @messages="restoreProjectMessages" @ready="isLoadingSession=false" @scroll="scrollToBottom()" />
            <view :id="scrollAnchorId" class="scroll-bottom-anchor"></view>
		</scroll-view>

		<view v-if="hasUnseenReply && !atChatBottom" :style="{bottom: (inputHeight + 12) + 'px'}" class="latest-message-button"
			@click.stop="resumeLatestMessage">
			<up-icon name="arrow-downward" size="14" color="#ffffff"></up-icon>
			<text>查看最新回复</text>
		</view>

		<view ref="inputWrapper" class="bottom-input-wrapper">
            <view v-if="relatedProfileTasks.length && dismissedRelatedSession!==currentSessionId" class="related-tasks-notice">
                <text>你已有这门课的任务，可以继续学习或更新画像，也可以继续创建新任务。</text>
                <view v-for="task in relatedProfileTasks" :key="task.taskId"><text>{{ task.learningGoal }}</text>
                    <button :disabled="isSending" @click="continueRelatedTask(task)">继续已有任务</button>
                    <button :disabled="isSending" @click="updateRelatedTask(task)">更新已有画像</button>
                </view>
                <button :disabled="isSending" @click="dismissedRelatedSession=currentSessionId">仍然新建</button>
            </view>

			<view v-if="activeRunConflict" class="active-run-conflict-banner">
				<view class="conflict-head">
					<text class="conflict-title">进行中任务已满（{{ activeRunConflict.activeCount }}/{{ activeRunConflict.activeLimit }}）</text>
					<text class="conflict-dismiss" @click="activeRunConflict = null">收起</text>
				</view>
				<text class="conflict-desc">{{ activeRunConflict.message }}</text>
				<view v-if="activeRunConflict.activeRuns.length" class="conflict-runs">
					<view v-for="run in activeRunConflict.activeRuns" :key="run.runId" class="conflict-run-item">
						<view class="conflict-run-copy">
							<text class="conflict-run-title">{{ run.title }}</text>
							<text class="conflict-run-status">{{ conflictRunStatusLabel(run.status) }}</text>
						</view>
						<button class="conflict-cancel-btn" :disabled="Boolean(cancellingConflictRunId)"
							@click="cancelConflictRun(run.runId)">
							{{ cancellingConflictRunId === run.runId ? '取消中…' : '取消任务' }}
						</button>
					</view>
				</view>
			</view>

			<view v-if="!projectMode && (activeRunId || waitingNative || asideSessionId || isSending)" class="native-task-actions">
				<text v-if="isSending">星图正在回复</text>
				<button v-if="isSending" @click="stopCurrentOutput">停止输出</button>
				<button v-if="activeRunId" :disabled="cancellingRun" @click="cancelActiveRun">{{ cancellingRun ? '正在取消' : '取消任务' }}</button>
				<button v-else-if="waitingNative" :disabled="isSending" @click="sendTaskControl('取消当前任务')">取消任务</button>
				<button v-if="waitingProfile && !asideSessionId" :disabled="isSending" @click="startQaAside">暂去答疑</button>
                <button v-if="waitingProfile && currentEventId && ['materials', 'profileDetail'].includes(pendingAnswerField)" :disabled="isSending" @click="openProfileMaterials()">关联学习资料</button>
                <button v-if="pendingAnswerField==='profileDetail' && waitingNative" :disabled="isSending" @click="sendTaskControl('跳过这题')">跳过这题</button>
				<button v-if="asideSessionId" :disabled="isSending" @click="returnToProfile">返回画像</button>
			</view>
			<view v-if="currentMode === 'learning_qa' && selectedQaCourse" class="selected-task-strip">
				<picker :range="qaCourses" range-key="label" :value="qaCourseIndex" :disabled="isSending"
					@change="qaCourseIndex = Number($event.detail.value)">
					<text>课程资料：{{ selectedQaCourse.label }} ▾</text>
				</picker>
				<text class="reselect-link" @click="clearSelectedContext">取消</text>
			</view>
			<button v-if="currentEventId && ['deadline','dailyMinutes','weekendMinutes'].includes(pendingAnswerField)" class="answer-reopen" @click="showAnswerPicker=true">{{ pendingAnswerField==='deadline' ? '选择学习周期' : '选择学习时间' }}</button>
			<view v-if="selectedTask || draftBeingEdited" class="selected-task-strip">
				<text v-if="draftBeingEdited">继续修改草稿：{{ draftBeingEdited.courseName || '待确认课程' }}</text>
				<text v-else>{{ modeLabel(currentMode) }}：{{ selectedTask.courseName || selectedTask.title }}</text>
				<text class="reselect-link" @click="clearSelectedContext">取消</text>
			</view>
			<view class="container-chat-bot">
				<view class="container-chat-options">
					<view class="chat-inline">
						<textarea class="chat-auto-input" v-model="inputText"
							:placeholder="canEnterText ? '请输入学习诉求，或点击 + 选择智能体操作' : '请点击右侧 + 选择操作'"
							:disabled="!canEnterText || isSending" confirm-type="send" @confirm="sendMessage" :maxlength="projectMode ? 12000 : -1"
							:show-confirm-bar="false" auto-height />

						<view v-if="!inputText.trim()" class="btn-submit plus-button"
							:class="{ active: showOperationPanel && !isSending }" @click="toggleOperationPanel">
							<view class="submit-icon">
								<up-icon name="plus" size="22"
									:color="showOperationPanel && !isSending ? '#ffffff' : '#333333'"></up-icon>
							</view>
						</view>
						<view v-else class="btn-submit active" @click="sendMessage">
							<view class="submit-icon">
								<up-icon name="arrow-upward" size="18"
									:color="!isSending ? '#ffffff' : '#8b8b8b'"></up-icon>
							</view>
						</view>
					</view>
				</view>
				<view v-if="showOperationPanel" class="operation-panel">
					<swiper class="operation-swiper" :current="operationPageIndex" :duration="260"
						@change="handleOperationPageChange">
						<swiper-item v-for="(page, pageIndex) in operationPages" :key="pageIndex">
							<view class="operation-grid">
								<view class="operation-item" v-for="item in page" :key="item.value"
									:class="{ disabled: item.disabled, retry: item.value === 'path_build' && pendingPathDateTask }"
									@click="selectOperation(item)">
									<view class="operation-icon">
										<up-icon :name="item.icon" size="28"
											:color="item.value === 'path_build' && pendingPathDateTask ? '#5c70cf' : '#333333'"></up-icon>
									</view>
									<text class="operation-label">{{ item.label }}</text>
									<text v-if="item.disabled" class="operation-status">开发中</text>
									<view v-else-if="item.value === 'path_build' && pendingPathDateTask"
										class="operation-status retry-status">
										<up-icon name="reload" size="11" color="#ffffff"></up-icon>
										<text>重新</text>
									</view>
								</view>
							</view>
						</swiper-item>
					</swiper>
					<view class="operation-pagination">
						<view v-for="(_, index) in operationPages" :key="index" class="operation-dot"
							:class="{ active: operationPageIndex === index }" @click.stop="setOperationPage(index)"></view>
					</view>
				</view>
			</view>
		</view>
		<view v-if="showTaskPicker" class="task-picker-mask" @click="closeTaskPicker">
			<view class="task-picker-panel" @click.stop>
				<view class="task-picker-handle"></view>
				<view class="task-picker-head">
					<view class="task-picker-heading">
						<view class="task-picker-heading-icon">
							<up-icon name="bookmark" size="19" color="#4774bd"></up-icon>
						</view>
						<view class="task-picker-heading-copy">
							<view class="task-picker-title-row">
								<text class="task-picker-title">选择阶段任务</text>
								<text v-if="selectableTasks.length" class="task-picker-count">{{ selectableTasks.length }}</text>
							</view>
							<text class="task-picker-sub">{{ taskPickerHint }}</text>
						</view>
					</view>
					<view class="task-picker-close" hover-class="task-picker-close--pressed" @click="closeTaskPicker">
						<up-icon name="close" size="18" color="#667386"></up-icon>
					</view>
				</view>
				<scroll-view class="task-picker-scroll" scroll-y>
					<view v-if="taskPickerLoading" class="task-picker-empty">
						<text class="task-picker-empty-title">正在读取学习画像与项目…</text>
					</view>
					<view v-else-if="taskPickerError && !selectableTasks.length" class="task-picker-empty">
						<text class="task-picker-empty-title">读取失败</text>
						<text class="task-picker-empty-desc">{{ taskPickerError }}</text>
						<view class="task-picker-retry" @click="openTaskPicker(pendingMode, { force: true })">重试</view>
					</view>
					<view v-else-if="selectableTasks.length" class="task-option-grid">
						<view v-if="taskPickerError" class="task-picker-warn">
							<text>{{ taskPickerError }}</text>
							<text class="task-picker-warn-retry" @click="openTaskPicker(pendingMode, { force: true })">重试</text>
						</view>
						<view class="task-option" v-for="task in selectableTasks" :key="task._pickerKey || task.projectId || task.taskId"
							hover-class="task-option--pressed" @click="chooseTask(task)">
							<view class="task-option-icon">
								<up-icon name="file-text" size="22" color="#4774bd"></up-icon>
							</view>
							<view class="task-option-copy">
								<view class="task-option-top">
									<text class="task-option-title">{{ task.courseName || task.title }}</text>
									<view class="task-option-state">
										<view class="task-state-dot"></view>
										<text>{{ taskStateText(task) }}</text>
									</view>
								</view>
								<view class="task-option-meta">
									<up-icon name="clock" size="12" color="#919bab"></up-icon>
									<text>{{ task._source === 'v2' ? '更新于 ' : '创建于 ' }}{{ formatTaskTime(task.updateTime || task.createTime, task.timezone || task.timeZone) }}</text>
									<text v-if="task._distinguishTag" class="task-option-id-tag"> · {{ task._distinguishTag }}</text>
								</view>
							</view>
							<view class="task-option-arrow">
								<up-icon name="arrow-right" size="16" color="#7e8a9c"></up-icon>
							</view>
						</view>
					</view>
					<view v-else class="task-picker-empty">
						<view class="task-picker-empty-icon">
							<up-icon name="file-text" size="27" color="#7790b4"></up-icon>
						</view>
						<text class="task-picker-empty-title">暂无可选的学习画像或项目</text>
						<text class="task-picker-empty-desc">你可以先在星图发起一次学习规划对话，生成学习画像后再继续</text>
						<view class="task-picker-retry" @click="startNewProfileFromPicker">去构建学习画像</view>
					</view>
				</scroll-view>
			</view>
		</view>

        <ProfileMaterialPicker :open="showProfileMaterials" :course-name="profileMaterialCourse" :selected-ids="profileMaterialIds" @close="closeProfileMaterials" @confirm="submitProfileMaterials" />
		<ProfileAnswerPicker :open="showAnswerPicker" :field="pendingAnswerField" @close="closeAnswerPicker" @confirm="submitPickerAnswer" />
		<view v-if="pendingAdaptation" class="adaptation-mask" @touchmove.stop>
			<view class="adaptation-sheet" @click.stop>
				<view class="adaptation-aurora aurora-one"></view>
				<view class="adaptation-aurora aurora-two"></view>
				<view class="adaptation-handle"></view>

				<scroll-view class="adaptation-scroll" scroll-y>
					<view class="adaptation-content">
						<view class="adaptation-head">
							<view class="adaptation-symbol">
								<view class="adaptation-symbol-core">
									<up-icon name="reload" size="24" color="#ffffff"></up-icon>
								</view>
								<view class="adaptation-spark spark-one"></view>
								<view class="adaptation-spark spark-two"></view>
							</view>
							<view class="adaptation-head-copy">
								<text class="adaptation-eyebrow">画像联动分析完成</text>
								<text class="adaptation-title">
									{{ adaptationRequiresAdjustment ? '学习安排需要同步吗？' : '当前学习安排仍然适合你' }}
								</text>
							</view>
							<view class="adaptation-impact" :class="`level-${pendingAdaptation.impactLevel || 'none'}`">
								{{ adaptationImpactText }}
							</view>
						</view>

						<text class="adaptation-summary">{{ pendingAdaptation.summary || '画像已更新，当前安排可以继续使用。' }}</text>

						<view v-if="adaptationChangedLabels.length" class="adaptation-change-block">
							<view class="adaptation-section-head">
								<text class="adaptation-section-title">本次画像变化</text>
								<text class="adaptation-section-count">{{ adaptationChangedLabels.length }} 项</text>
							</view>
							<view class="adaptation-chips">
								<view v-for="label in adaptationChangedLabels" :key="label" class="adaptation-chip">
									<view class="adaptation-chip-dot"></view>
									<text>{{ label }}</text>
								</view>
							</view>
						</view>

						<view v-if="adaptationRequiresAdjustment" class="adaptation-action-card">
							<view class="adaptation-action-icon">
								<up-icon :name="adaptationActionMeta.icon" size="25" color="#526cd8"></up-icon>
							</view>
							<view class="adaptation-action-copy">
								<text class="adaptation-action-kicker">智能体建议</text>
								<text class="adaptation-action-title">{{ adaptationActionMeta.title }}</text>
								<text class="adaptation-action-desc">{{ adaptationActionMeta.description }}</text>
							</view>
							<view class="adaptation-action-badge">推荐</view>
						</view>

						<view class="adaptation-safety">
							<view class="adaptation-safety-icon">
								<up-icon name="checkmark" size="17" color="#1f9b78"></up-icon>
							</view>
							<view class="adaptation-safety-copy">
								<text class="adaptation-safety-title">学习成果会被完整保留</text>
								<text class="adaptation-safety-desc">
									{{ pendingAdaptation.preserveNotice || '已完成计划、学习反馈、笔记和错题不会被覆盖' }}
								</text>
							</view>
						</view>
					</view>
				</scroll-view>

				<view class="adaptation-actions" :class="{ single: !adaptationRequiresAdjustment }">
					<view v-if="adaptationRequiresAdjustment" class="adaptation-button secondary"
						:class="{ disabled: adaptationSubmitting }" @click="dismissAdaptation">
						暂不调整
					</view>
					<view class="adaptation-button primary" :class="{ disabled: adaptationSubmitting }"
						@click="confirmAdaptiveAdjustment">
						<view v-if="adaptationSubmitting" class="adaptation-button-loader"></view>
						<up-icon v-else :name="adaptationRequiresAdjustment ? 'arrow-right' : 'checkmark'" size="18"
							color="#ffffff"></up-icon>
						<text>{{ adaptationSubmitting ? '正在准备...' : adaptationPrimaryText }}</text>
					</view>
				</view>
			</view>
		</view>

		<up-popup :show="showDrawer" mode="left" @close="showDrawer = false">
			<view class="drawer-container">
				<view class="drawer-header">
					<text class="drawer-title">历史会话</text>
				</view>

				<view class="new-chat-btn" @click="startProject()">
					<up-icon name="plus" color="#1a1a1a" size="18"></up-icon>
					<text class="new-chat-text">开启新对话</text>
				</view>

				<scroll-view class="session-list" scroll-y="true">
					<view class="session-item" v-for="session in allSessions" :key="session.id"
						:class="{ 'active': currentSessionId === session.id }" @click="openHistoryItem(session)">
						<up-icon name="chat" :color="currentSessionId === session.id ? '#1a1a1a' : '#888'"
							size="20"></up-icon>
						<view class="session-main">
							<view class="session-title">{{ session.title }}</view>
							<text v-if="session.updatedAt || session.updated" class="session-time">{{ formatTaskTime(session.updatedAt || session.updated, session.timezone || session.timeZone) }}</text>
						</view>
						<view class="session-delete" @click.stop="confirmDeleteSession(session)">
							<up-icon name="trash" size="17" color="#a0a0a0"></up-icon>
						</view>
					</view>
				</scroll-view>
			</view>
		</up-popup>

		<view v-if="deleteSessionTarget" class="delete-confirm-mask" @click="cancelDeleteSession">
			<view class="delete-confirm-dialog" @click.stop>
				<text class="delete-confirm-title">删除对话</text>
				<text class="delete-confirm-content">
					确定删除“{{ deleteSessionTitle }}”吗？对话内容也会一并删除。
				</text>
				<view class="delete-confirm-actions">
					<view class="delete-confirm-button secondary" @click="cancelDeleteSession">取消</view>
					<view class="delete-confirm-button danger" :class="{ disabled: deleteSessionSubmitting }"
						@click="submitDeleteSession">
						{{ deleteSessionSubmitting ? '删除中...' : '删除' }}
					</view>
				</view>
			</view>
		</view>

	</view>
</template>

<script setup>
import ProjectChat from './ProjectChat.vue';
import { hasChatHandoff } from '@/utils/chatHandoff.js';
import { listProjects, getProject } from '@/api/v2/index.js';
import { openReview, openProject, openReport, consumeChatHandoff } from '@/utils/nav.js';
import { formatLocalDateTime } from '@/utils/format.js';
const projectMode=ref(true), projectEntry=ref({}), projectEpoch=ref(0), projectChat=ref(null);
const openCitation = citation => {
	const reference = citation.sourceType === 'course_knowledge_point' ? citation : {
		sourceType: citation.sourceType, materialId: citation.materialId, version: citation.version,
		segmentId: citation.segmentId, contentHash: citation.contentHash
	};
	uni.navigateTo({ url: '/pages/profile/developer-material-detail?reference=' + encodeURIComponent(JSON.stringify(reference)) });
};

import { showAppModal } from '@/utils/appModal.js';
import { isStarModelRequired } from '@/api/developer.js';
import { getChatHandoffSession, putChatHandoff, takeChatHandoff } from '@/utils/chatHandoff.js';
import { hideLoadingIfShown } from '@/utils/loading.js';
import {
	RECOVERY_WAIT_WINDOW_MS,
	clearChatRecovery,
	lastMessageOf,
	locatePendingSession,
	readAccountList,
	readChatRecovery,
	waitForRecoveredReply,
	writeAccountList,
	writeChatRecovery
} from '@/utils/chatRecovery.js';
	import {
		ref,
		onMounted,
		nextTick,
		computed,
		watch
	} from 'vue';
	import {
		onLoad,
		onShow,
		onHide,
		onUnload
	} from '@dcloudio/uni-app';
	import {
		sendChatMessageStreamApi,
		getAgentCapabilitiesApi,
		getChatCoursesApi,
		getChatSessionsApi,
		getChatPendingContextApi,
		getChatMessagesApi,
		deleteChatSessionApi,
		importChatArtifactApi,
		generateDailyPlanDraftApi,
		generateStudyResourceDraftApi,
		cancelAgentRunApi,
		sendPhotoQuestionApi
	} from '@/api/agent.js';
	import {
		getStageTasksApi, selectStageTaskApi,
		getStageTaskDetailApi
	} from '@/api/task.js';
	import { recordProfileVersionPlanningActionApi } from '@/api/profile.js';
	import PathArtifactCard from '@/components/PathArtifactCard.vue';
	import StudyDayDetails from '@/components/StudyDayDetails.vue';
	import StudyBundlePreview from '@/components/StudyBundlePreview.vue';
	import { getQuestionSetsApi } from '@/api/library.js';
	import ChatPhotoImage from '@/components/ChatPhotoImage.vue';
	import ProfileAnswerPicker from '@/components/ProfileAnswerPicker.vue';
    import ProfileArtifactCard from '@/components/ProfileArtifactCard.vue';
    import ProfileMaterialPicker from '@/components/ProfileMaterialPicker.vue';
	import TimeBackground from '@/components/TimeBackground.vue';
	import {
		openStudyDay as navigateToStudyDay,
		parseChatSessionQuery,
		shouldAppendFollowUpMessage,
		extractActiveRunsConflict
	} from '@/utils/studyDayNav.js';
	import { onAccountScopeReset } from '@/utils/accountScope.js';

	// --- UI 状态控制 ---
	const showDrawer = ref(false);
	const deleteSessionTarget = ref(null);
	const deleteSessionSubmitting = ref(false);
	const inputText = ref('');
	const isSending = ref(false);
	const activeRunId = ref('');
	const cancellingRun = ref(false);
	const activeRunConflict = ref(null);
	const cancellingConflictRunId = ref('');
	const pendingRouteSessionId = ref('');
	let lastHandledRouteSessionId = '';
	const asideSessionId = ref('');
	const qaSourceLabels = { MATERIAL_LIBRARY: '资料库依据', COURSE_MATERIAL: '课程资料依据', MODEL_UNGROUNDED: '模型回答 · 无资料依据' };
	const qaStatusLabels = { PARTIAL: '部分支持', INSUFFICIENT: '资料不足', CONFLICT: '资料有冲突', PROCESSING: '资料处理中', WITHDRAWN: '已撤回', CANCELLED: '已取消' };

	const qaErrorLabels = { MODEL_NOT_CONFIGURED: '模型未配置', MODEL_UNAUTHORIZED: '模型认证失败', MODEL_UNAVAILABLE: '型号不可用', MODEL_RATE_LIMITED: '模型限流', MODEL_UNREACHABLE: '模型服务不可达', MODEL_TIMEOUT: '模型超时', DEADLINE_EXCEEDED: '答疑超时' };
	const qaSourceLabel = msg => qaSourceLabels[msg.answerSource]
		|| (!msg.answerStatus && msg.artifact?.type === 'source_citations' ? '课程资料依据' : '');
	const qaStatusLabel = msg => qaStatusLabels[msg.answerStatus]
		|| (msg.answerStatus === 'UNAVAILABLE' ? qaErrorLabels[msg.answerErrorCode] || '暂无法答疑' : '');
	const showOperationPanel = ref(false);
	const showTaskPicker = ref(false);
	const taskPickerLoading = ref(false);
	const taskPickerError = ref('');
	const showPathDatePicker = ref(false);
	const pendingAdaptation = ref(null);
	const pendingAdaptationTaskId = ref('');
	const pendingAdaptationArtifactId = ref('');
	const pendingAdaptationVersionId = ref('');
	const pendingPathSourceProfileVersionId = ref('');
	const currentSourceProfileVersionId = ref('');
	const adaptationSubmitting = ref(false);
	const selectableTasks = ref([]);
	const selectedTask = ref(null);
	const pendingPathDateTask = ref(null);
	const draftBeingEdited = ref(null);
	const currentDraftArtifactId = ref('');
	const pendingMode = ref('');
	const isPageVisible = ref(true);
	const scrollToViewId = ref('');
	const scrollAnchorVersion = ref(0);
	const scrollAnchorId = computed(() => `scroll-bottom-anchor-${scrollAnchorVersion.value}`);
	const autoFollowMessages = ref(true);
    const chatRoot=ref(null), chatScroll=ref(null), inputWrapper=ref(null);
    const inputHeight=ref(90), atChatBottom=ref(true), hasUnseenReply=ref(false);
    let layoutObserver=null, contentObserver=null, layoutFrame=null;
    const element=refValue=>refValue?.$el || refValue;
    const syncChatGeometry=()=>{
        layoutFrame=null;
        const root=element(chatScroll.value), input=element(inputWrapper.value);
        if(input?.getBoundingClientRect) inputHeight.value=Math.ceil(input.getBoundingClientRect().height);
        // H5 的 scroll-view 有两层同名容器，只有设置 overflow 的内层真正滚动。
        const viewport=Array.from(root?.querySelectorAll?.('.uni-scroll-view') || [])
            .find(el=>typeof window!=='undefined' && /^(auto|scroll)$/.test(window.getComputedStyle(el).overflowY)) || root;
        if(!viewport?.clientHeight) return;
        if(autoFollowMessages.value && chatTouchStartY===null) viewport.scrollTop=viewport.scrollHeight;
        const remaining=Math.max(0,viewport.scrollHeight-viewport.clientHeight-viewport.scrollTop);
        atChatBottom.value=remaining<=24;
        if(atChatBottom.value) {
            hasUnseenReply.value=false;
            if(chatTouchStartY===null) autoFollowMessages.value=true;
        }
    };
    const scheduleChatGeometry=()=>{
        if(layoutFrame!==null)return;
        layoutFrame=setTimeout(syncChatGeometry,16);
    };
    onMounted(()=>nextTick(()=>{
        if(typeof ResizeObserver!=='undefined'){
            layoutObserver=new ResizeObserver(scheduleChatGeometry);
            [element(inputWrapper.value),element(chatScroll.value)].filter(Boolean).forEach(el=>layoutObserver.observe(el));
        }
        if(typeof MutationObserver!=='undefined' && element(chatRoot.value)){
            contentObserver=new MutationObserver(scheduleChatGeometry);
            contentObserver.observe(element(chatRoot.value),{childList:true,subtree:true,characterData:true});
        }
        scheduleChatGeometry();
    }));
    onUnload(()=>{layoutObserver?.disconnect();contentObserver?.disconnect();if(layoutFrame!==null)clearTimeout(layoutFrame);});
    const hasProfileField=(profile,key)=>{
        const value=profile?.[key];
        return Array.isArray(value) ? value.length>0 || profile.fieldProvenance?.[key]==='USER_UNSPECIFIED'
            : value!==null && value!==undefined && String(value).trim()!=='';
    };

	const scrollWithAnimation = ref(true);
	let chatTouchStartY = null;
	let chatTouchStartScrollTop = 0;
	let chatLastScrollTop = 0;
	let chatTouchMoved = false;
	let chatPhysicalGestureDetected = false;
	let chatGestureDirection = 0;
	let chatReachedLowerDuringTouch = false;
	let autoFollowBeforeTouch = true;
	let ignoreChatLowerUntil = 0;
	let programmaticChatScrollUntil = 0;
	const deleteSessionTitle = computed(() => deleteSessionTarget.value?.title || '该对话');
	const today = new Date();
	const dateYears = Array.from({ length: 6 }, (_, index) => today.getFullYear() + index);
	const dateMonths = Array.from({ length: 12 }, (_, index) => index + 1);
	const startPickerValue = ref([0, today.getMonth(), today.getDate() - 1]);
	const defaultEndDate = new Date(today.getFullYear(), today.getMonth(), today.getDate() + 13);
	const endPickerValue = ref([
		Math.max(0, dateYears.indexOf(defaultEndDate.getFullYear())),
		defaultEndDate.getMonth(),
		defaultEndDate.getDate() - 1
	]);
	const daysInMonth = (year, month) => new Date(year, month, 0).getDate();
	const pickerDays = (value) => {
		const year = dateYears[value[0]] || dateYears[0];
		const month = dateMonths[value[1]] || 1;
		return Array.from({ length: daysInMonth(year, month) }, (_, index) => index + 1);
	};
	const startDateDays = computed(() => pickerDays(startPickerValue.value));
	const endDateDays = computed(() => pickerDays(endPickerValue.value));

	// --- 快捷操作状态 ---
	const currentMode = ref('');
	const qaCourses = ref([]);
	const qaCourseIndex = ref(0);
	const selectedQaCourse = computed(() => qaCourses.value[qaCourseIndex.value]);
	const expandedCitations = ref({});
	const expandedDays = ref({});
	const dayGroupKey = (artifact, segment) => `${artifact.artifactId}:${segment.type}`;
	const toggleDays = (artifact, segment) => {
		const key = dayGroupKey(artifact, segment);
		expandedDays.value[key] = !expandedDays.value[key];
	};
	const visibleDays = (artifact, segment) => expandedDays.value[dayGroupKey(artifact, segment)]
		? segment.plans : segment.plans.slice(0, 3);
	const profilePlanningFields = [
		{ key: 'deadline', label: '截止日' },
		{ key: 'availableSlots', label: '可用时段' },
		{ key: 'resourcePreference', label: '资源偏好' },
		{ key: 'learningHistory', label: '学习经历' }
	];
	const provenanceLabels = {
		USER_REPORTED: '用户自述', USER_UNSPECIFIED: '用户暂未确定', ACTIVITY: '学习记录', INFERRED: '推断', UNKNOWN: '未知'
	};
	const toggleCitations = (id) => {
		expandedCitations.value[id] = !expandedCitations.value[id];
	};
	const operationPageIndex = ref(0);
	const operationOptions = [{
			label: '构建画像',
			value: 'profile_build',
			icon: 'account'
		},
		{
			label: '构建学习路径',
			value: 'path_build',
			icon: 'map'
		},
		{
			label: '构建每日计划',
			value: 'daily_plan_build',
			icon: 'calendar'
		},
		{
			label: '更新画像',
			value: 'profile_update',
			icon: 'edit-pen'
		},
		{
			label: '更新路径',
			value: 'path_update',
			icon: 'reload'
		},
		{
			label: '更新每日计划',
			value: 'daily_plan_update',
			icon: 'edit-pen'
		},
		{
			label: '课程资料答疑',
			value: 'learning_qa',
			icon: 'file-text'
		},
		{
			label: '拍照答疑',
			value: 'photo_qa',
			icon: 'camera'
		}
	];
	const operationPages = [operationOptions.slice(0, 6), operationOptions.slice(6)];

	const taskModes = ['profile_update', 'path_build', 'path_update', 'daily_plan_build', 'daily_plan_update'];
	const taskPickerHint = computed(() => {
		if (pendingMode.value === 'path_build') return '选择学习画像或项目，继续核对画像、选资料或构建路径';
		if (pendingMode.value === 'path_update') return '选择需要调整学习路径的项目';
		if (pendingMode.value === 'daily_plan_build') return '选择已确认路径的项目，生成或核对每日计划';
		if (pendingMode.value === 'daily_plan_update') return '选择需要调整每日计划的项目';
		return '选择需要补充或修改画像的项目';
	});
	const adaptationActionMap = {
		path_build: {
			icon: 'map',
			title: '构建与新画像匹配的学习路径',
			description: '选择学习周期后，智能体会生成一份全新的路径草稿供你确认。',
			primaryText: '选择周期并生成'
		},
		path_update: {
			icon: 'reload',
			title: '重新规划未开始的学习路径',
			description: '智能体只调整尚未开始的内容，并生成新版路径草稿供你确认。',
			primaryText: '一键生成调整草稿'
		},
		daily_plan_build: {
			icon: 'calendar',
			title: '生成适配新画像的每日计划',
			description: '保留当前学习路径，按最新画像拆分后续每日学习任务。',
			primaryText: '一键生成每日计划'
		},
		daily_plan_update: {
			icon: 'edit-pen',
			title: '智能调整未来每日计划',
			description: '已完成任务保持不变，只重新安排尚未开始的每日计划。',
			primaryText: '一键生成调整草稿'
		}
	};
	const adaptationActionMeta = computed(() => (
		adaptationActionMap[pendingAdaptation.value?.recommendedMode]
		|| {
			icon: 'checkmark-circle',
			title: '继续沿用当前学习安排',
			description: '本次画像变化不影响现有路径与每日计划。',
			primaryText: '完成'
		}
	));
	const adaptationRequiresAdjustment = computed(() => (
		pendingAdaptation.value?.requiresAdjustment !== false
		&& !!adaptationActionMap[pendingAdaptation.value?.recommendedMode]
	));
	const adaptationChangedLabels = computed(() => {
		const lockedLabels = new Set(['课程名称', '课程', '学科', '科目']);
		const directLabels = pendingAdaptation.value?.changedLabels;
		if (Array.isArray(directLabels)) {
			return [...new Set(directLabels
				.filter(Boolean)
				.map(item => String(item))
				.filter(label => !lockedLabels.has(label)))];
		}
		const fields = pendingAdaptation.value?.changedFields;
		if (!Array.isArray(fields)) return [];
		return [...new Set(fields
			.filter(item => item?.field !== 'courseName')
			.map(item => item?.label)
			.filter(Boolean)
			.map(item => String(item))
			.filter(label => !lockedLabels.has(label)))];
	});
	const adaptationImpactText = computed(() => {
		if (!adaptationRequiresAdjustment.value) return '无需调整';
		return pendingAdaptation.value?.impactLevel === 'path' ? '路径级影响' : '计划级影响';
	});
	const adaptationPrimaryText = computed(() => (
		adaptationRequiresAdjustment.value ? adaptationActionMeta.value.primaryText : '保持当前安排'
	));

	const toggleOperationPanel = () => {
		if (isSending.value) {
			uni.showToast({
				title: '智能体正在处理中',
				icon: 'none'
			});
			return;
		}
		showOperationPanel.value = !showOperationPanel.value;
		if (showOperationPanel.value) {
			operationPageIndex.value = 0;
			uni.hideKeyboard();
		}
	};

	const handleOperationPageChange = (event) => {
		operationPageIndex.value = Number(event.detail?.current || 0);
	};

	const setOperationPage = (index) => {
		operationPageIndex.value = index;
	};

	const closeOperationPanel = () => {
		if (showOperationPanel.value) {
			showOperationPanel.value = false;
		}
	};

	const selectOperation = (option) => {
		if (isSending.value) return;
		if (option.disabled) {
			uni.showToast({
				title: '更新每日计划智能体正在开发中',
				icon: 'none'
			});
			return;
		}
		const modeValue = option.value;
        if(modeValue==='profile_build'){
            startProject();
            startQuickShortcut('plan');
            return;
        }
        if(projectMode.value)createNewSession();
		showOperationPanel.value = false;
		currentEventId.value = null;
		if (modeValue === 'learning_qa') {
			openCourseQa();
			return;
		}
		if (modeValue === 'photo_qa') {
			openPhotoQaCamera();
			return;
		}
		if (taskModes.includes(modeValue)) {
			openTaskPicker(modeValue);
			return;
		}
		sendOperationCommand(modeValue);
	};

	const openCourseQa = async () => {
		try {
			const res = await getChatCoursesApi();
			const courses = (res.data || []).map(course => ({
				...course,
				label: `${course.courseName} · ${course.courseVersion}`
			}));
			if (!courses.length) {
				uni.showToast({ title: '暂无可用课程资料', icon: 'none' });
				return;
			}
			qaCourses.value = courses;
			qaCourseIndex.value = 0;
			currentSourceProfileVersionId.value = '';
			currentMode.value = 'learning_qa';
		} catch (error) {
			uni.showToast({ title: error?.message || '课程列表加载失败', icon: 'none' });
		}
	};

	// --- 数据状态 ---
	const messageList = ref([]);
    const isLoadingSession = ref(false);
    watch(()=>messageList.value.filter(m=>m.role==='assistant').map(m=>String(m.content||'')+JSON.stringify(m.artifact||null)).join('\n'),()=>{
        if(!atChatBottom.value) hasUnseenReply.value=true;
        nextTick(scheduleChatGeometry);
    },{flush:'post'});

	const currentSessionId = ref(null);
	const currentEventId = ref(null);
    const relatedProfileTasks=ref([]), dismissedRelatedSession=ref('');
    const continueRelatedTask=async task=>{await selectStageTaskApi(task.taskId);uni.navigateTo({url:`/pages/profile/profile-detail?profileId=${encodeURIComponent(task.profileId)}`});};
    const updateRelatedTask=async task=>{if(isSending.value)return;createNewSession();await sendOperationCommand('profile_update',task);};
    const showProfileMaterials=ref(false), profileMaterialIds=ref([]), profileMaterialCourse=ref(''), profileMaterialArtifact=ref(null);
    const resetProfileMaterials=()=>{
        showProfileMaterials.value=false;
        profileMaterialIds.value=[];
        profileMaterialCourse.value='';
        profileMaterialArtifact.value=null;
    };
    const closeProfileMaterials=()=>{
        if(!showProfileMaterials.value)return;
        showProfileMaterials.value=false;
        if(!showAnswerPicker.value && !showTaskPicker.value && !pendingAdaptation.value){
            uni.showTabBar({animation:true,fail:()=>{}});
        }
    };
    const openProfileMaterials=(message=null)=>{
        if(isSending.value)return;
        closeAnswerPicker();
        profileMaterialArtifact.value=message?.artifact?.artifactId || null;
        if(message?.artifact?.payload){
            profileMaterialCourse.value=message.artifact.payload.courseName || '';
            profileMaterialIds.value=(message.artifact.payload.linkedMaterials || []).map(item=>item.materialId);
        }
        showProfileMaterials.value=true;
        uni.hideTabBar({animation:true,fail:()=>{}});
    };
    const submitProfileMaterials=async({ids,titles})=>{
        const sourceArtifactId=profileMaterialArtifact.value;
        closeProfileMaterials();
        const content=ids.length?`使用我选的学习资料：${titles.join('、')}`:'暂时不关联资料，先根据我的描述继续。';
        const mode=sourceArtifactId?'profile_update':currentMode.value;
        await dispatchMessage({content,mode,startOperation:false,profileMaterialIds:ids,sourceArtifactId});
        profileMaterialArtifact.value=null;
    };
	const pendingAnswerField = ref('');
	const showAnswerPicker = ref(false);
	const syncAnswerControl = (context) => {
		pendingAnswerField.value = context?.field || '';
        profileMaterialCourse.value=context?.courseName || '';
        try{profileMaterialIds.value=JSON.parse(context?.linkedMaterialIds || '[]');}catch{profileMaterialIds.value=[];}
        if(!context?.eventId)showProfileMaterials.value=false;
        try{relatedProfileTasks.value=JSON.parse(context?.relatedTasks || '[]');}catch{relatedProfileTasks.value=[];}
		showAnswerPicker.value = Boolean(context?.eventId && ['deadline','dailyMinutes','weekendMinutes'].includes(context?.field));
		if(showAnswerPicker.value) { uni.hideKeyboard(); uni.hideTabBar({fail:()=>{}}); }
	};
	const closeAnswerPicker = () => { showAnswerPicker.value=false; uni.showTabBar({fail:()=>{}}); };
	const submitPickerAnswer = async ({content,planningInput}) => {
		if(isSending.value) return;
		closeAnswerPicker();
		await dispatchMessage({content,planningInput,mode:currentMode.value,startOperation:false,targetTask:selectedTask.value});
	};

	const waitingNative = computed(() => currentMode.value !== 'auto' && /^native-(?:chat|wait):/.test(currentEventId.value || ''));
	const waitingProfile = computed(() => waitingNative.value && ['profile_build', 'profile_update'].includes(currentMode.value));
	const canEnterText = computed(() => true);

	const sessionList = ref([]);
	const pageLoginSession = getChatHandoffSession();

	// 计算当前显示的标题
	const projectSessions = ref([]);
    const allSessions = computed(() => [...projectSessions.value,...sessionList.value]);
    const projectTitle = ref('');
    function startProject(entry={}) {
        if (isSending.value) return;
        createNewSession();
        projectTitle.value=entry.projectTitle || entry.title || '';
        projectMode.value=true;
        projectEntry.value=entry;
        projectEpoch.value++;
        inputText.value=entry.question || '';
        isLoadingSession.value=Boolean(entry.projectId || entry.sessionId);
    }
    function restoreProjectMessages({sid,turns}) {
        if(!projectMode.value)return;
        currentSessionId.value=sid;
        messageList.value=turns.flatMap(t=>[
            {role:'user',content:t.user},
            {role:'assistant',content:t.assistant}
        ]);
        scrollToBottom({force:true,animated:false});
    }
    async function openHistory(){
        showDrawer.value=true;
        if(!getChatHandoffSession())return;
        void fetchSessionList();
        try{
            const res=await getChatSessionsApi({}, {v2:true});
            projectSessions.value=res.data.map(s=>({...s,id:s.sessionId,title:s.title||'学习对话',updatedAt:s.updatedAt||s.updated||'',timezone:s.timezone||'Asia/Shanghai',v2:true}));
        }catch(e){
            uni.showToast({title:e.message||'读取学习会话失败',icon:'none'});
        }
    }
    function openHistoryItem(session){
        if(isSending.value||isLoadingSession.value)return;
        if(session.v2)startProject(session);
        else switchSession(session);
    }
    async function sendProjectMessage(content){
        if(!getChatHandoffSession()){uni.navigateTo({url:'/pages/login/login'});return;}
        if(isLoadingSession.value || !projectChat.value || projectChat.value.busy)return;
        isSending.value=true;
        inputText.value='';
        showOperationPanel.value=false;
        const pos=messageList.value.length;
        messageList.value.push({role:'user',content},{role:'assistant',pending:true,content:''});
        scrollToBottom({force:true});
        try{
            const result=await projectChat.value.send(content);
            if(!result || !projectMode.value)return;
            currentSessionId.value=result.sessionId;
            projectTitle.value=result.pending?.projectTitle || projectTitle.value || content.slice(0,18);
            messageList.value[pos+1]={role:'assistant',content:result.message};
        }catch(e){
            messageList.value.splice(pos,2);
            inputText.value=content;
            uni.showToast({title:e.message||'消息发送失败，请重试',icon:'none'});
        }finally{
            isSending.value=false;
            scrollToBottom();
        }
    }
    const currentSessionTitle = computed(() => {
        if(projectMode.value)return projectTitle.value;
		if (!currentSessionId.value) return '';
		const session = sessionList.value.find(s => s.id === currentSessionId.value);
		return session ? session.title : 'Intelli-Agent';
	});

	// 页面加载
	onMounted(async () => {
		if(projectMode.value) return;
        const openedFromRoute = await openRouteSessionIfNeeded();
		if (openedFromRoute) return;
		fetchSessionList();
		void restoreAfterReload();
	});

	// --- 刷新 / 重载恢复 ---
	// 会话与回复由后端持久化。恢复记录按「账号 + 后端地址 + 本次登录」隔离（utils/chatRecovery.js），
	// 退出、换账号、换后端后旧记录自动失效。
	// 重载后回到上次的会话；若重载时有任务在处理，则等待后端写入回复。等待有上限：
	// 超时、找不到会话或读取失败时明确提示“结果未确认”，不把未确认的任务当作已完成。
	let recoveryInFlight = false;
	let recoverySentContent = '';
	let recoverySentAt = 0;
	// 页面正在卸载（浏览器刷新、关闭、reLaunch）时不再改写恢复记录：
	// 此时未完成的请求会被中断并走失败分支，不能让这个分支把“处理中”的记录抹掉。
	let pageUnloading = false;
	const markPageUnloading = () => { pageUnloading = true; };
	onUnload(markPageUnloading);
	// #ifdef H5
	if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') {
		window.addEventListener('pagehide', markPageUnloading);
	}
	// #endif
	const syncRecoveryRecord = () => {
		// 恢复等待期间保留原始记录，再次刷新仍按原记录恢复。
		if (recoveryInFlight || pageUnloading) return;
		writeChatRecovery({
			sessionId: currentSessionId.value,
			pending: isSending.value,
			sentContent: recoverySentContent,
			sentAt: recoverySentAt,
			runId: activeRunId.value,
			returnSessionId: asideSessionId.value
		});
	};
	watch([currentSessionId, isSending], syncRecoveryRecord, { flush: 'sync' });

	const loadSessionMessages = async (sessionId) => {
		const res = await getChatMessagesApi({ sessionId, limit: 20 });
		return res.data || [];
	};

	const appendRecoveryNotice = (text) => {
		messageList.value.push({ role: 'assistant', content: text, eventId: null, localNotice: true });
		scrollToBottom();
	};

	const confirmInterruptedReply = async (sessionId) => {
		const loginSession = getChatHandoffSession();
		const isCurrent = () => loginSession === getChatHandoffSession() && currentSessionId.value === sessionId;
		const placeholder = {
			role: 'assistant',
			content: '',
			pending: true,
			stageMessage: '正在确认上次任务的处理结果',
			localId: 'recovery-wait'
		};
		isSending.value = true;
		messageList.value.push(placeholder);
		scrollToBottom({ force: true, animated: false });
		let outcome;
		try {
			outcome = await waitForRecoveredReply({ sessionId, loadMessages: loadSessionMessages, isCurrent });
		} catch (error) {
			outcome = { status: 'failed' };
		} finally {
			recoveryInFlight = false;
			activeRunId.value = '';
			isSending.value = false;
			removePendingMessage(placeholder);
		}
		if (outcome.status === 'aborted') return;
		if (outcome.status === 'replied') {
			messageList.value = outcome.messages;
			await restoreSessionContext(sessionId, outcome.last?.eventId);
			restorePendingAdaptationFromMessages();
			scrollToBottom({ force: true, animated: false });
			return;
		}
		if (outcome.status === 'unconfirmed') {
			appendRecoveryNotice(`上次任务已等待约 ${Math.round(RECOVERY_WAIT_WINDOW_MS / 1000)} 秒，仍未确认到处理结果。页面刷新可能中断了这次任务，可以重新发送；如果任务其实已经完成，回复会出现在这条会话里，重新打开即可看到。`);
			return;
		}
		appendRecoveryNotice('恢复上次任务失败：暂时无法读取会话消息。请检查网络或服务地址后，从历史会话重新打开。');
	};

	const restoreAfterReload = async () => {
		const recovery = readChatRecovery();
		if (!recovery) return;
		asideSessionId.value = recovery.returnSessionId || '';
		if (asideSessionId.value && !recovery.sessionId && !recovery.pending) {
			await openCourseQa();
			return;
		}
		const loginSession = getChatHandoffSession();
		const isCurrent = () => loginSession === getChatHandoffSession();
		const listed = await fetchSessionList();
		if (!isCurrent()) return;
		if (!listed) {
			// 会话列表读取失败：保留恢复记录，下次重载再试。
			if (recovery.pending) {
				appendRecoveryNotice('恢复上次会话失败：暂时无法获取会话列表。请检查网络或服务地址后重试。');
			}
			return;
		}
		const waiting = recovery.pending === true;
		let target = recovery.sessionId
			? sessionList.value.find(item => item.id === recovery.sessionId) || null
			: null;
		let preloaded = null;
		let settled = false;
		if (!target && waiting && !recovery.sessionId) {
			// 新会话的首条消息发送后被重载：当时还没有 sessionId。
			// 逐个核对最近会话的最后一步，不默认把最近一条会话当成正确的任务。
			const located = await locatePendingSession({
				sessions: sessionList.value,
				sentContent: recovery.sentContent,
				loadMessages: loadSessionMessages,
				isCurrent
			});
			if (!isCurrent()) return;
			if (located) {
				target = located.session;
				preloaded = located.messages;
				// 回复在重载前已经写入：回到这个会话即可，不需要等待。
				settled = located.state === 'replied';
			}
		}
		if (!target) {
			// 会话已被删除，或找不到与那条消息对应的会话。
			clearChatRecovery();
			if (waiting) {
				appendRecoveryNotice('上次发送的内容没有找到对应的会话，无法确认处理结果。请重新发送。');
			}
			return;
		}
		if (waiting && !settled) recoveryInFlight = true;
		await switchSession(target, { preloaded });
		if (!isCurrent() || !waiting || settled) return;
		if (lastMessageOf(messageList.value)?.role === 'assistant') {
			// 回复在重载前已经写入，不需要等待。
			recoveryInFlight = false;
			syncRecoveryRecord();
			return;
		}
		activeRunId.value = recovery.runId || '';
		await confirmInterruptedReply(target.id);
	};

	const sendTaskControl = content => dispatchMessage({ content, startOperation: false });
	const cancelActiveRun = async () => {
		const runId = activeRunId.value;
		if (!runId || cancellingRun.value) return;
		cancellingRun.value = true;
		try {
			const { data } = await cancelAgentRunApi(runId);
			if (data?.status !== 'CANCELLED') uni.showToast({ title: '任务已结束', icon: 'none' });
			if (activeRunId.value === runId) activeRunId.value = '';
		} catch {
			// The request layer shows the error. Keep the button available for retry.
		} finally {
			cancellingRun.value = false;
		}
	};
	const startQaAside = async () => {
		if (!waitingProfile.value || isSending.value) return;
		asideSessionId.value = currentSessionId.value;
		createNewSession();
		await openCourseQa();
	};
	const returnToProfile = async () => {
		if (!asideSessionId.value || isSending.value) return;
		const profileSession = asideSessionId.value;
		if (!await fetchSessionList()) return;
		const session = sessionList.value.find(item => item.id === profileSession);
		if (!session) return;
		asideSessionId.value = '';
		await switchSession(session);
	};

	const conflictRunStatusLabel = status => ({
		RUNNING: '运行中',
		QUEUED: '排队中',
		PENDING: '处理中',
		WAITING_INPUT: '等待输入',
		WAITING_CONFIRMATION: '待确认',
		PAUSED: '已暂停'
	}[String(status || '').toUpperCase()] || '进行中');

	const cancelConflictRun = async (runId) => {
		if (!runId || cancellingConflictRunId.value) return;
		cancellingConflictRunId.value = runId;
		try {
			await cancelAgentRunApi(runId);
			if (activeRunConflict.value) {
				const remaining = activeRunConflict.value.activeRuns.filter(item => item.runId !== runId);
				const nextCount = Math.max(0, Math.min(remaining.length, (activeRunConflict.value.activeCount || 1) - 1));
				if (!remaining.length || nextCount < activeRunConflict.value.activeLimit) {
					activeRunConflict.value = null;
					uni.showToast({ title: '已取消占用任务，可继续对话', icon: 'none' });
				} else {
					activeRunConflict.value = {
						...activeRunConflict.value,
						activeCount: nextCount,
						activeRuns: remaining
					};
					uni.showToast({ title: '已取消该任务，请继续释放槽位', icon: 'none' });
				}
			}
		} catch {
			// request layer handles error toast
		} finally {
			cancellingConflictRunId.value = '';
		}
	};

	const openRouteSessionIfNeeded = async () => {
		const targetSessionId = pendingRouteSessionId.value;
		if (!targetSessionId) return false;
		pendingRouteSessionId.value = '';
		lastHandledRouteSessionId = targetSessionId;
		const loginSession = getChatHandoffSession();
		const listed = await fetchSessionList();
		if (loginSession !== getChatHandoffSession()) return true;
		if (!listed) {
			createNewSession();
			uni.showToast({ title: '会话列表读取失败，已为你新建对话', icon: 'none' });
			return true;
		}
		const target = sessionList.value.find(item => item.id === targetSessionId);
		if (!target) {
			createNewSession();
			uni.showToast({ title: '未找到指定会话或无权访问，已为你新建对话', icon: 'none' });
			return true;
		}
		await switchSession(target);
		return true;
	};

	onLoad((options) => {
		if (options?.mode && options?.taskId) putChatHandoff('task', { mode: options.mode, taskId: options.taskId });
		const href = typeof window !== 'undefined' ? window.location.href : '';
		const sid = parseChatSessionQuery(options, href);
		if (sid) { pendingRouteSessionId.value = sid; projectMode.value=false; }
	});

	onShow(() => {
		if (pageLoginSession !== getChatHandoffSession()) {
			messageList.value = [];
			sessionList.value = [];
			uni.reLaunch({ url: '/pages/starchat/starchat' });
			return;
		}
		isPageVisible.value = true;
        clearStarChatBadge();
        const handoff = consumeChatHandoff();
        if (handoff) {
            startProject(handoff);
        } else if(hasChatHandoff() || pendingRouteSessionId.value) {
            if(projectMode.value)createNewSession();
        }
        if (projectMode.value) {
            if(!handoff) projectChat.value?.refresh();
            return;
        }
		if (pendingAdaptation.value || showProfileMaterials.value) {
			uni.hideTabBar({ animation: true, fail: () => {} });
		}
		// #ifdef H5
		if (typeof window !== 'undefined') {
			const sid = parseChatSessionQuery({}, window.location.href);
			if (sid && sid !== lastHandledRouteSessionId && sid !== currentSessionId.value) {
				pendingRouteSessionId.value = sid;
				void openRouteSessionIfNeeded();
			}
		}
		// #endif
		applyPendingPhotoQaSubmission();
		restorePendingAdaptationFromMessages();
		void applyPendingChatContext();
		startHandoffOperation();
		void flushPendingPlanningActions();
		if (messageList.value.length) {
			scrollToBottom();
		}
	});

	onHide(() => {
		isPageVisible.value = false;
		if (pendingAdaptation.value || showProfileMaterials.value) {
			uni.showTabBar({ animation: true, fail: () => {} });
		}
	});

	// 其他页面（首页「去星图制定学习计划」）交代的操作：进入页面后直接发起，等同于在「+」里选择该操作。
	const startHandoffOperation = () => {
		const loginSession = getChatHandoffSession();
		const handoff = takeChatHandoff('operation');
		if (!handoff?.mode || isSending.value || recoveryInFlight) return;
		if (loginSession !== getChatHandoffSession()) return;
		void sendOperationCommand(handoff.mode);
	};

	const applyPendingChatContext = async () => {
		const loginSession = getChatHandoffSession();
		const context = takeChatHandoff('task');
		if (!context?.mode || !context?.taskId) return;
		try {
			const res = await getStageTaskDetailApi(context.taskId);
			if (loginSession !== getChatHandoffSession() || !res.data) return;
			if (context.mode === 'path_build') {
				openPathDatePicker(res.data);
			} else {
				await sendOperationCommand(context.mode, res.data);
			}
		} catch (error) {
			selectedTask.value = null;
		}
	};

	// --- 核心交互逻辑 ---

	// 1. 新建对话
	const createNewSession = () => {
        if(!isSending.value){projectMode.value=false;isLoadingSession.value=false;}
		if (isSending.value) {
			uni.showToast({
				title: '智能体正在处理中',
				icon: 'none'
			});
			return;
		}
		currentSessionId.value = null;
		currentEventId.value = null;
		currentMode.value = '';
		selectedTask.value = null;
		pendingPathDateTask.value = null;
		pendingPathSourceProfileVersionId.value = '';
		currentSourceProfileVersionId.value = '';
		currentDraftArtifactId.value = '';
		draftBeingEdited.value = null;
		resetProfileMaterials();
		showOperationPanel.value = false;
		inputText.value = '';
		autoFollowMessages.value = true;
		messageList.value = []; // 清空屏幕，触发出现 Uiverse 动画
		showDrawer.value = false;
	};

		// 2. 切换历史会话（preloaded：恢复流程已取回的消息，不再重复请求）
	const switchSession = async (session, options = {}) => {
		if (isLoadingSession.value) return;
		if (isSending.value) {
			uni.showToast({
				title: '智能体正在处理中',
				icon: 'none'
			});
			return;
		}
		projectMode.value=false;
        currentSessionId.value = session.id;
		currentEventId.value = null;
		currentMode.value = '';
		selectedTask.value = null;
		pendingPathDateTask.value = null;
		pendingPathSourceProfileVersionId.value = '';
		currentSourceProfileVersionId.value = '';
		activeRunConflict.value = null;
		resetProfileMaterials();
		showOperationPanel.value = false;
		showDrawer.value = false;
		autoFollowMessages.value = true;

		isLoadingSession.value = true;

		try {
			const res = options.preloaded
				? { data: options.preloaded }
				: await getChatMessagesApi({
					sessionId: session.id,
					limit: 20
				});
			messageList.value = res.data || [];
			const lastMessage = messageList.value[messageList.value.length - 1];
			const eventId = lastMessage?.role === 'assistant' ? lastMessage?.eventId : null;
			await restoreSessionContext(session.id, eventId);
			restorePendingAdaptationFromMessages();
			scrollToBottom({ force: true, animated: false });
		} catch (error) {
			uni.showToast({
				title: getErrorMessage(error) || '加载失败',
				icon: 'none'
			});
		} finally {
			isLoadingSession.value = false;
		}
	};

	// 3. 发送消息
	const applyPendingPhotoQaSubmission = () => {
		const submission = takeChatHandoff('photo');
		if (!submission?.filePath) return;
		handlePhotoQaSubmission(submission);
	};

	const sendMessage = async () => {
		if (!inputText.value.trim() || isSending.value) return;
		const userMsg = inputText.value.trim();
        if(projectMode.value)return sendProjectMessage(userMsg);
		if (currentMode.value === 'learning_qa' && selectedQaCourse.value) {
			inputText.value = '';
			return await dispatchMessage({
				content: userMsg,
				mode: 'learning_qa',
				startOperation: false,
				courseKnowledgeId: selectedQaCourse.value.id
			});
		}
		const revisingDraft = currentMode.value === 'profile_update' && currentDraftArtifactId.value;
		if (!currentEventId.value && !revisingDraft && currentMode.value) {
			uni.showToast({
				title: '请先点击 + 选择要执行的操作',
				icon: 'none'
			});
			return;
		}
		inputText.value = '';
		return await dispatchMessage({
			content: userMsg,
			mode: currentMode.value,
			startOperation: false,
			targetTask: selectedTask.value,
			sourceArtifactId: currentDraftArtifactId.value || null,
			revisingDraft
		});
	};

	const confirmDeleteSession = (session) => {
		if (isSending.value || deleteSessionSubmitting.value) return;
		deleteSessionTarget.value = session;
	};

	const cancelDeleteSession = () => {
		if (deleteSessionSubmitting.value) return;
		deleteSessionTarget.value = null;
	};

	const submitDeleteSession = async () => {
		const session = deleteSessionTarget.value;
		if (!session || deleteSessionSubmitting.value) return;
		deleteSessionSubmitting.value = true;
		try {
			await deleteChatSessionApi(session.id,{v2:!!session.v2});
            projectSessions.value=projectSessions.value.filter(s=>s.id!==session.id);
			sessionList.value = sessionList.value.filter(item => item.id !== session.id);
			deleteSessionTarget.value = null;
			if (currentSessionId.value === session.id) {
                startProject();
			}
			uni.showToast({ title: '已删除', icon: 'success' });
		} catch (error) {
			uni.showToast({
				title: error?.message || '删除失败',
				icon: 'none'
			});
		} finally {
			deleteSessionSubmitting.value = false;
		}
	};

	const sendOperationCommand = async (mode, task = null, schedule = null, context = {}) => {
		const option = operationOptions.find(item => item.value === mode);
		if (!option || isSending.value) return;
		showOperationPanel.value = false;
		currentEventId.value = null;
		currentMode.value = mode;
		selectedTask.value = task;
		currentDraftArtifactId.value = '';
		draftBeingEdited.value = null;
		resetProfileMaterials();
		currentSourceProfileVersionId.value = context?.sourceProfileVersionId || '';
		return await dispatchMessage({
			content: schedule
				? `${option.label}：${schedule.pathStartDate} 至 ${schedule.pathEndDate}`
				: option.label,
			mode,
			startOperation: true,
			targetTask: task,
			pathStartDate: schedule?.pathStartDate || null,
			pathEndDate: schedule?.pathEndDate || null,
			autoAdjust: context?.autoAdjust === true,
			sourceProfileVersionId: context?.sourceProfileVersionId || null
		});
	};

	const navigateToPhotoQaCamera = (imagePath = '') => {
		const imageQuery = imagePath ? `&imagePath=${encodeURIComponent(imagePath)}` : '';
		uni.navigateTo({
			url: `/pages/starchat/photo-qa-camera?sessionId=${encodeURIComponent(currentSessionId.value || '')}${imageQuery}`
		});
	};

	const isPhotoQaUserMessage = (message) => (
		message?.role === 'user'
		&& message?.artifact?.type === 'photo_qa_image'
		&& (!!message.artifact.payload?.imageId || message.artifact.status === 'local')
	);

	const handlePhotoQaSubmission = (submission) => {
		const localId = `photo-qa-${submission.createdAt || Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
		const sourceSessionId = submission.sessionId || currentSessionId.value || '';
		const userMessage = {
			localId: `${localId}-user`,
			role: 'user',
			content: '',
			artifact: {
				type: 'photo_qa_image',
				status: 'local',
				payload: { imageUrl: submission.filePath }
			}
		};
		const pendingMessage = {
			localId: `${localId}-thinking`,
			role: 'assistant',
			content: '',
			pending: true,
			pendingType: 'photo_qa'
		};
		messageList.value.push(userMessage, pendingMessage);
		scrollToBottom();
		void processPhotoQaSubmission({ ...submission, sessionId: sourceSessionId }, userMessage, pendingMessage);
	};

	const processPhotoQaSubmission = async (submission, localUserMessage, pendingMessage) => {
		const loginSession = getChatHandoffSession();
		try {
			const result = await sendPhotoQuestionApi({
				filePath: submission.filePath,
				sessionId: submission.sessionId
			});
			if (loginSession !== getChatHandoffSession()) return;
			const data = result.data || {};
			const userIndex = messageList.value.indexOf(localUserMessage);
			const pendingIndex = messageList.value.indexOf(pendingMessage);
			if (userIndex >= 0 && data.userMessage) {
				messageList.value.splice(userIndex, 1, {
					...data.userMessage,
					artifact: data.userMessage.artifact || localUserMessage.artifact
				});
			}
			if (pendingIndex >= 0 && data.assistantMessage) {
				messageList.value.splice(pendingIndex, 1, data.assistantMessage);
			}
			if (!currentSessionId.value && !submission.sessionId && data.sessionId) {
				currentSessionId.value = data.sessionId;
			}
			currentEventId.value = null;
			currentMode.value = '';
			selectedTask.value = null;
			if (pendingIndex >= 0) scrollToBottom();
			fetchSessionList();
			notifyResultReady();
		} catch (error) {
			if (loginSession !== getChatHandoffSession()) return;
			const pendingIndex = messageList.value.indexOf(pendingMessage);
			if (pendingIndex >= 0) {
				messageList.value.splice(pendingIndex, 1, {
					role: 'assistant',
					content: `图片识别失败：${getErrorMessage(error) || '请检查网络后重新拍摄'}`,
					eventId: null
				});
				scrollToBottom();
			}
			uni.showToast({
				title: getErrorMessage(error) || '拍照答疑失败',
				icon: 'none'
			});
		}
	};

	const openPhotoQaCamera = async () => {
		if (isSending.value) return;
		try {
			const {data}=await getAgentCapabilitiesApi();
			if(!data?.starAgent?.visionSupported) { await showAppModal({title:'当前模型不支持图片',content:'当前星图模型未启用视觉识别，请输入文字，或由部署者更换支持视觉的模型。',showCancel:false});return; }
		} catch(error) { uni.showToast({title:'暂时无法确认图片识别能力，请稍后重试',icon:'none'});return; }
		const loginSession = getChatHandoffSession();
		if (loginSession !== pageLoginSession) return;
		if (!loginSession) {
			uni.navigateTo({ url: '/pages/login/login' });
			return;
		}
		currentEventId.value = null;
		selectedTask.value = null;
		currentDraftArtifactId.value = '';
		draftBeingEdited.value = null;
		resetProfileMaterials();
		showOperationPanel.value = false;

		// #ifdef APP-PLUS
		// App 端不支持页面内嵌 camera：先直接打开一次系统相机，拍完再进入确认页。
		uni.chooseImage({
			count: 1,
			sizeType: ['compressed'],
			sourceType: ['camera'],
			success: (res) => {
				const imagePath = res.tempFilePaths?.[0] || '';
				if (imagePath && loginSession === getChatHandoffSession()) navigateToPhotoQaCamera(imagePath);
			},
			fail: (error) => {
				const message = String(error?.errMsg || '').toLowerCase();
				if (message.includes('cancel')) return;
				uni.showToast({
					title: '无法打开相机，请检查相机权限',
					icon: 'none'
				});
			}
		});
		return;
		// #endif

		// #ifndef APP-PLUS
		navigateToPhotoQaCamera();
		// #endif
	};

	const formatPhotoConfidence = (value) => {
		const confidence = Math.max(0, Math.min(1, Number(value) || 0));
		return `${Math.round(confidence * 100)}%`;
	};

	const dispatchMessage = async ({
		content,
		mode,
		startOperation,
		targetTask = null,
		sourceArtifactId = null,
		revisingDraft = false,
		pathStartDate = null,
		pathEndDate = null,
		autoAdjust = false,
		sourceProfileVersionId = null,
		courseKnowledgeId = null,
		planningInput = null,
        profileMaterialIds = null
	}) => {
		if (!content?.trim() || isSending.value) return false;
		const eventId = startOperation ? null : currentEventId.value;
		const pendingMessage = {
			role: 'assistant',
			content: '',
			pending: true
		};
		// 记录这条已发出的消息：若在拿到 sessionId 前页面被重载，恢复时用它核对是哪个会话。
		recoverySentContent = String(content).trim();
		recoverySentAt = Date.now();
		isSending.value = true;
		autoFollowMessages.value = true;
		const userMessage = {
			role: 'user',
			content
		};
		messageList.value.push(userMessage);
		messageList.value.push(pendingMessage);
		scrollToBottom({ force: true, animated: true });
		let streamedContent = '';
		let typingQueue = [];
		let typingTimer = null;
		let typingRunning = false;
		let typingResolvers = [];
		let lastStreamScrollAt = 0;
		const updatePendingMessage = (patch) => {
			const index = messageList.value.indexOf(pendingMessage);
			if (index >= 0) Object.assign(messageList.value[index], patch);
		};
		const resolveTypingWaiters = () => {
			const resolvers = typingResolvers;
			typingResolvers = [];
			resolvers.forEach(resolve => resolve());
		};
		const typingDelay = (character) => {
			const backlog = typingQueue.length;
			if (character === '\n') return 150;
			if (/[。！？!?]/.test(character)) return 120;
			if (/[，、；：,;:]/.test(character)) return 72;
			if (backlog > 300) return 22;
			if (backlog > 160) return 28;
			return 38 + ((character.codePointAt(0) || 0) % 9);
		};
		const typeNextCharacter = () => {
			if (!typingQueue.length) {
				typingRunning = false;
				typingTimer = null;
				resolveTypingWaiters();
				return;
			}
			typingRunning = true;
			const character = typingQueue.shift();
			streamedContent += character;
			updatePendingMessage({ content: streamedContent, streaming: true });
			const now = Date.now();
			if (now - lastStreamScrollAt > 240) {
				lastStreamScrollAt = now;
				scrollToBottom({ animated: false });
			}
			typingTimer = setTimeout(typeNextCharacter, typingDelay(character));
		};
		const enqueueTypingContent = (contentDelta) => {
			if (!contentDelta) return;
			typingQueue.push(...Array.from(contentDelta));
			if (!typingRunning && !typingTimer) typeNextCharacter();
		};
		const waitForTyping = () => {
			if (!typingRunning && !typingQueue.length) return Promise.resolve();
			return new Promise(resolve => typingResolvers.push(resolve));
		};
		const stopTyping = () => {
			if (typingTimer) clearTimeout(typingTimer);
			typingTimer = null;
			typingRunning = false;
			typingQueue = [];
			resolveTypingWaiters();
		};

		try {
			const linkedProfileVersionId = sourceProfileVersionId
				|| (!startOperation ? currentSourceProfileVersionId.value : null)
				|| null;
			const res = await sendChatMessageStreamApi({
				sessionId: currentSessionId.value,
				eventId,
				content,
				mode,
				courseKnowledgeId,
				startOperation,
				targetTaskId: targetTask?.taskId || null,
				sourceArtifactId,
				pathStartDate,
				pathEndDate,
				planningInput,
                profileMaterialIds,
				autoAdjust,
				sourceProfileVersionId: linkedProfileVersionId
			}, {
				onRun: run => {
					activeRunId.value = run.runId || '';
					if (run.sessionId) currentSessionId.value = run.sessionId;
					syncRecoveryRecord();
				},
				onStatus: (status) => {
					if (['retrieving', 'generating', 'verifying', 'revising'].includes(status?.stage)) {
						updatePendingMessage({ stageMessage: status.message });
					}
				},
				onDelta: (delta) => {
					const contentDelta = delta?.content || '';
					enqueueTypingContent(contentDelta);
				}
			});
			await waitForTyping();

			const data = res.data || {};
			activeRunConflict.value = null;
			if(inputText.value===content)inputText.value='';

			if (data.sessionId) {
				currentSessionId.value = data.sessionId;
			}
			currentEventId.value = data.pendingContext?.eventId || (data.needReply ? data.eventId : null);
			syncAnswerControl(data.pendingContext);
			const actualMode = data.mode || mode;
			currentMode.value = data.pendingContext?.mode || (data.needReply || courseKnowledgeId ? actualMode : '');

			if (data.assistantMessage?.artifact && linkedProfileVersionId) {
				data.assistantMessage.artifact.sourceProfileVersionId = linkedProfileVersionId;
				data.assistantMessage.artifact.payload = {
					...(data.assistantMessage.artifact.payload || {}),
					sourceProfileVersionId: linkedProfileVersionId
				};
			}
			if (data.assistantMessage) {
				const pendingIndex = messageList.value.indexOf(pendingMessage);
				if (pendingIndex >= 0) {
					messageList.value.splice(pendingIndex, 1, data.assistantMessage);
				} else {
					messageList.value.push(data.assistantMessage);
				}
				scrollToBottom();
			} else {
				removePendingMessage(pendingMessage);
			}
			currentSourceProfileVersionId.value = data.needReply ? (linkedProfileVersionId || '') : '';
			if (data.needReply && data.eventId?.startsWith('local-path-build-task:')) {
				currentEventId.value = null;
				currentMode.value = 'path_build';
				selectedTask.value = null;
				await openTaskPicker('path_build', { force: true });
			} else if (data.needReply && data.eventId?.startsWith('local-path-build-time:')) {
				await restoreEventContext(data.eventId);
			}
			notifyResultReady();
			if ((revisingDraft || profileMaterialIds!==null) && sourceArtifactId && (data.needReply || data.assistantMessage?.artifact)) {
				const sourceMessage = messageList.value.find(item =>
					item.artifact?.artifactId === sourceArtifactId
				);
				if (sourceMessage?.artifact) sourceMessage.artifact.status = 'superseded';
				currentDraftArtifactId.value = '';
				draftBeingEdited.value = null;
			}
			if (!data.needReply) {
				selectedTask.value = null;
			}
			fetchSessionList();
			return true;
		} catch (error) {
			stopTyping();
			removePendingMessage(pendingMessage);
			if (isStarModelRequired(error)) {
				const index = messageList.value.indexOf(userMessage);
				if (index >= 0) messageList.value.splice(index, 1);
			}
			const conflict = extractActiveRunsConflict(error);
			if (conflict) {
				activeRunConflict.value = conflict;
			}
			const errorMessage = conflict?.message || getErrorMessage(error);
			if (!startOperation) {
				inputText.value = content;
			} else {
				selectedTask.value = null;
				currentMode.value = '';
			}
			if (errorMessage.includes('timed out') || errorMessage.includes('does not exist')
				|| errorMessage.includes('会话超时') || errorMessage.includes('会话已过期')) {
				currentEventId.value = null;
			}
			appendAssistantErrorMessage(errorMessage || '智能体处理失败，请重新尝试');
			uni.showToast({
				title: errorMessage || '智能体处理失败',
				icon: 'none'
			});
			return false;
		} finally {
			activeRunId.value = '';
			isSending.value = false;
		}
	};

	const V2_PICKER_ACTION_HINTS = {
		PROFILING: '画像采集中 · 继续对话',
		PROFILE_REVIEW: '画像待确认 · 去核对',
		MATERIALS: '画像已确认 · 选资料/生成路径',
		DESIGNING: '路径生成中 · 查看进度',
		PATH_REVIEW: '路径待确认 · 去核对',
		PLANNING: '每日计划生成中 · 查看进度',
		PLAN_REVIEW: '计划待确认 · 去核对',
		ACTIVE: '进行中 · 查看或调整',
		PAUSED: '已暂停 · 去恢复',
		ARCHIVED: '已归档 · 只读查看',
		COMPLETED: '已完成 · 查看总结'
	};

	const V2_MODE_PRIORITY = {
		path_build: { PROFILE_REVIEW: 1, MATERIALS: 2, PROFILING: 3, DESIGNING: 4, PATH_REVIEW: 5, PLANNING: 6, PLAN_REVIEW: 7, ACTIVE: 8, PAUSED: 9, COMPLETED: 10, ARCHIVED: 11 },
		profile_update: { PROFILING: 1, PROFILE_REVIEW: 2, MATERIALS: 3, ACTIVE: 4, PATH_REVIEW: 5, PLAN_REVIEW: 6, DESIGNING: 7, PLANNING: 8, PAUSED: 9, COMPLETED: 10, ARCHIVED: 11 },
		path_update: { PATH_REVIEW: 1, ACTIVE: 2, PLAN_REVIEW: 3, PLANNING: 4, MATERIALS: 5, PROFILE_REVIEW: 6, PROFILING: 7, DESIGNING: 8, PAUSED: 9, COMPLETED: 10, ARCHIVED: 11 },
		daily_plan_build: { PATH_REVIEW: 1, PLANNING: 2, PLAN_REVIEW: 3, MATERIALS: 4, DESIGNING: 5, PROFILE_REVIEW: 6, PROFILING: 7, ACTIVE: 8, PAUSED: 9, COMPLETED: 10, ARCHIVED: 11 },
		daily_plan_update: { PLAN_REVIEW: 1, ACTIVE: 2, PLANNING: 3, PATH_REVIEW: 4, MATERIALS: 5, PROFILE_REVIEW: 6, PROFILING: 7, DESIGNING: 8, PAUSED: 9, COMPLETED: 10, ARCHIVED: 11 }
	};

	const currentPickerAccountKey = () => {
		try {
			return `${uni.getStorageSync('userId') || ''}:${uni.getStorageSync('token') || ''}`;
		} catch (_) {
			return '';
		}
	};

	onAccountScopeReset(() => {
		showTaskPicker.value = false;
		taskPickerLoading.value = false;
		taskPickerError.value = '';
		pendingMode.value = '';
		selectableTasks.value = [];
	});

	const openTaskPicker = async (mode, options = {}) => {
		if (isSending.value && !options.force) return;
		const reqAccount = currentPickerAccountKey();
		pendingMode.value = mode;
		showTaskPicker.value = true;
		taskPickerLoading.value = true;
		taskPickerError.value = '';
		uni.hideTabBar({ animation: true, fail: () => {} });
		selectableTasks.value = [];

		const [v2Res, legacyRes] = await Promise.allSettled([
			listProjects(),
			getStageTasksApi({ purpose: mode })
		]);
		if (reqAccount !== currentPickerAccountKey()) return;

		const items = [];
		const errors = [];
		const shadowLegacyFromV2 = [];

		if (v2Res.status === 'fulfilled') {
			const priMap = V2_MODE_PRIORITY[mode] || V2_MODE_PRIORITY.path_build;
			const v2Items = [];
			for (const p of (v2Res.value?.items || [])) {
				const st = String(p?.status || '').toUpperCase();
				const pidStr = String(p?.projectId || '');
				if (st === 'LEGACY' || pidStr.startsWith('legacy-')) {
					shadowLegacyFromV2.push(p);
					continue;
				}
				v2Items.push({
					...p,
					_source: 'v2',
					_pickerKey: `v2:${pidStr}:${p?.version ?? ''}`,
					_priority: priMap[st] || 50,
					actionHint: V2_PICKER_ACTION_HINTS[st] || p.statusLabel || '继续学习'
				});
			}
			v2Items.sort((a, b) => a._priority - b._priority);
			items.push(...v2Items);
		} else {
			errors.push('新版学习项目读取失败');
		}

		// 严格按 ID（及版本号）保留独立历史画像，绝不按标题合并同名异 ID 画像
		const seenLegacyIds = new Set();
		const seenLegacyVersionKeys = new Set();
		if (legacyRes.status === 'fulfilled') {
			const legacyItems = [];
			for (const t of (legacyRes.value?.data || [])) {
				const lid = String(t?.profileId || t?.taskId || '').trim();
				const ver = String(t?.profileVersionId || t?.versionNo || t?.version || '').trim();
				const vKey = `${lid}::${ver}`;
				if (lid && seenLegacyVersionKeys.has(vKey)) continue;
				if (lid) {
					seenLegacyIds.add(lid);
					seenLegacyVersionKeys.add(vKey);
				}
				legacyItems.push({
					...t,
					_source: 'legacy',
					_pickerKey: `legacy:${lid || 'anon'}:${ver || legacyItems.length}`
				});
			}
			items.push(...legacyItems);
		} else if (v2Res.status !== 'fulfilled') {
			errors.push('历史任务读取失败');
		}

		for (const p of shadowLegacyFromV2) {
			const lid = String(p?.legacyProfileId || p?.profileId || String(p?.projectId || '').replace(/^legacy-/, '')).trim();
			if (!lid || seenLegacyIds.has(lid)) continue;
			seenLegacyIds.add(lid);
			items.push({
				taskId: lid,
				profileId: lid,
				courseName: p.title || '历史学习画像',
				learningGoal: p.goal || '',
				updateTime: p.updateTime || '',
				version: p.version ?? '',
				status: 'LEGACY',
				_source: 'legacy',
				_pickerKey: `legacy-shadow:${lid}:${p?.version ?? ''}`
			});
		}

		// 对同名异 ID 或带版本号的条目附加只读区分标识（不改原数据）
		const titleCounts = new Map();
		for (const item of items) {
			const normTitle = String(item.courseName || item.title || '').trim();
			if (normTitle) titleCounts.set(normTitle, (titleCounts.get(normTitle) || 0) + 1);
		}
		for (const item of items) {
			const normTitle = String(item.courseName || item.title || '').trim();
			const dup = (titleCounts.get(normTitle) || 0) > 1;
			const verVal = item.versionNo ?? item.profileVersion ?? item.version;
			const verTag = verVal !== undefined && verVal !== null && String(verVal).trim() !== ''
				? `v${String(verVal).replace(/^v/i, '')}`
				: '';
			const rawId = String(item.projectId || item.profileId || item.taskId || '').trim();
			const idTag = dup && rawId ? `#${rawId.slice(-6)}` : '';
			const parts = [verTag, idTag].filter(Boolean);
			item._distinguishTag = parts.join(' ');
		}

		selectableTasks.value = items;
		if (errors.length) {
			taskPickerError.value = errors.join('；') + '，请点击重试';
		}
		taskPickerLoading.value = false;
	};

	const closeTaskPicker = () => {
		showTaskPicker.value = false;
		pendingMode.value = '';
		taskPickerError.value = '';
		uni.showTabBar({ animation: true, fail: () => {} });
	};

	const startNewProfileFromPicker = () => {
		closeTaskPicker();
		startProject();
		startQuickShortcut('plan');
	};

	const chooseTask = async (task) => {
		const mode = pendingMode.value;
		closeTaskPicker();
		const isLegacyShadow = String(task?.status || '').toUpperCase() === 'LEGACY' || String(task?.projectId || '').startsWith('legacy-');
		if (task?._source === 'v2' && task?.projectId && !isLegacyShadow) {
			uni.showLoading({ title: '同步项目状态…', mask: true });
			try {
				const latest = await getProject(task.projectId);
				uni.hideLoading();
				const status = String(latest.status || '').toUpperCase();
				if (status === 'PAUSED' || status === 'ARCHIVED') {
					openProject({ projectId: latest.projectId });
					return;
				}
				if (status === 'COMPLETED') {
					if (mode === 'profile_update' || mode === 'path_update' || mode === 'daily_plan_update') {
						openProject({ projectId: latest.projectId });
					} else {
						openReport({ projectId: latest.projectId, scope: 'final' });
					}
					return;
				}
				if (['PROFILE_REVIEW', 'PATH_REVIEW', 'PLAN_REVIEW'].includes(status)) {
					if (latest.pending?.draftId && latest.pending?.kind) {
						openReview({
							projectId: latest.projectId,
							draftId: latest.pending.draftId,
							kind: latest.pending.kind
						});
						return;
					}
				}
				if (status === 'ACTIVE' && (mode === 'path_build' || mode === 'daily_plan_build')) {
					openProject({ projectId: latest.projectId });
					return;
				}
				startProject({
					projectId: latest.projectId,
					sessionId: latest.sessionId || '',
					projectTitle: latest.title || task.title || '',
					intentMode: mode
				});
			} catch (err) {
				uni.hideLoading();
				uni.showToast({ title: err?.message || '项目状态同步失败，请重试', icon: 'none' });
			}
			return;
		}
		projectMode.value = false;
		const legacyTask = isLegacyShadow
			? {
				...task,
				_source: 'legacy',
				taskId: task.taskId || task.legacyProfileId || String(task.projectId || '').replace(/^legacy-/, '')
			}
			: task;
		if (mode === 'path_build') {
			openPathDatePicker(legacyTask);
			return;
		}
		sendOperationCommand(mode, legacyTask);
	};

	const normalizePickerValue = (rawValue) => {
		const value = Array.isArray(rawValue) ? [...rawValue] : [0, 0, 0];
		const yearIndex = Math.min(dateYears.length - 1, Math.max(0, Number(value[0]) || 0));
		const monthIndex = Math.min(11, Math.max(0, Number(value[1]) || 0));
		const maxDayIndex = daysInMonth(dateYears[yearIndex], dateMonths[monthIndex]) - 1;
		const dayIndex = Math.min(maxDayIndex, Math.max(0, Number(value[2]) || 0));
		return [yearIndex, monthIndex, dayIndex];
	};

	const formatPickerDate = (value) => {
		const normalized = normalizePickerValue(value);
		const year = dateYears[normalized[0]];
		const month = String(dateMonths[normalized[1]]).padStart(2, '0');
		const day = String(normalized[2] + 1).padStart(2, '0');
		return `${year}-${month}-${day}`;
	};

	const resetPathDatePicker = () => {
		const start = new Date();
		const end = new Date(start.getFullYear(), start.getMonth(), start.getDate() + 13);
		startPickerValue.value = [
			Math.max(0, dateYears.indexOf(start.getFullYear())),
			start.getMonth(),
			start.getDate() - 1
		];
		endPickerValue.value = [
			Math.max(0, dateYears.indexOf(end.getFullYear())),
			end.getMonth(),
			end.getDate() - 1
		];
	};

	const openPathDatePicker = (task, options = {}) => {
		showPathDatePicker.value=false;
		void sendOperationCommand('path_build',task,null,{sourceProfileVersionId:options.sourceProfileVersionId});
	};

	const closePathDatePicker = () => {
		showPathDatePicker.value = false;
		if (!isSending.value) {
			pendingPathDateTask.value = selectedTask.value || pendingPathDateTask.value;
			selectedTask.value = null;
			currentMode.value = '';
			showOperationPanel.value = true;
			operationPageIndex.value = 0;
		}
		uni.showTabBar({ animation: true, fail: () => {} });
	};

	const handleStartDateChange = (event) => {
		startPickerValue.value = normalizePickerValue(event.detail.value);
	};

	const handleEndDateChange = (event) => {
		endPickerValue.value = normalizePickerValue(event.detail.value);
	};

	const parseLocalDate = (dateText) => {
		const [year, month, day] = dateText.split('-').map(Number);
		return new Date(year, month - 1, day);
	};

	const confirmPathDates = async () => {
		const pathStartDate = formatPickerDate(startPickerValue.value);
		const pathEndDate = formatPickerDate(endPickerValue.value);
		const start = parseLocalDate(pathStartDate);
		const end = parseLocalDate(pathEndDate);
		const current = new Date();
		current.setHours(0, 0, 0, 0);
		if (start < current) {
			uni.showToast({ title: '开始日期不能早于今天', icon: 'none' });
			return;
		}
		const plannedDays = Math.round((end - start) / 86400000) + 1;
		if (plannedDays <= 0) {
			uni.showToast({ title: '结束日期不能早于开始日期', icon: 'none' });
			return;
		}
		if (plannedDays > 90) {
			uni.showToast({ title: '学习周期不能超过 90 天', icon: 'none' });
			return;
		}

		const task = selectedTask.value || pendingPathDateTask.value;
		const sourceProfileVersionId = pendingPathSourceProfileVersionId.value;
		showPathDatePicker.value = false;
		uni.showTabBar({ animation: true, fail: () => {} });
		const success = await sendOperationCommand(
			'path_build',
			task,
			{ pathStartDate, pathEndDate },
			{ sourceProfileVersionId, autoAdjust: Boolean(sourceProfileVersionId) }
		);
		if (success) {
			pendingPathDateTask.value = null;
			pendingPathSourceProfileVersionId.value = '';
		} else {
			pendingPathDateTask.value = task;
			showOperationPanel.value = true;
			operationPageIndex.value = 0;
		}
	};

	const restoreEventContext = async (eventId) => {
		currentEventId.value = eventId || null;
		if (!eventId) return;
		let taskId = '';
		if (eventId.startsWith('local-profile-update:')) {
			currentMode.value = 'profile_update';
			taskId = eventId.slice('local-profile-update:'.length);
		} else if (eventId.startsWith('local-path-update:')) {
			currentMode.value = 'path_update';
			taskId = eventId.slice('local-path-update:'.length);
		} else if (eventId.startsWith('local-daily-plan-update:')) {
			currentMode.value = 'daily_plan_update';
			taskId = eventId.slice('local-daily-plan-update:'.length);
		} else if (eventId.startsWith('local-path-build-task:')) {
			currentEventId.value = null;
			currentMode.value = 'path_build';
			selectedTask.value = null;
			await openTaskPicker('path_build', { force: true });
			return;
		} else if (eventId.startsWith('local-path-build-time:')) {
			currentEventId.value = null;
			currentMode.value = 'path_build';
			taskId = eventId.slice('local-path-build-time:'.length);
		} else {
			currentMode.value = 'profile_build';
		}
		if (!taskId) return;
		try {
			const res = await getStageTaskDetailApi(taskId);
			selectedTask.value = res.data || null;
			if (currentMode.value === 'path_build' && selectedTask.value) {
				openPathDatePicker(selectedTask.value);
			}
		} catch (error) {
			selectedTask.value = null;
		}
	};

	const restoreSessionContext = async (sessionId, eventId) => {
		try {
			const { data } = await getChatPendingContextApi(sessionId);
			if (currentSessionId.value !== sessionId) return;
			if (data?.nativeEngine === true) {
				currentMode.value = data.mode || '';
				currentEventId.value = data.eventId || null;
				syncAnswerControl(data);
				return;
			}
		} catch {
			if (currentSessionId.value !== sessionId) return;
		}
		await restoreEventContext(eventId);
	};

	// 这两份列表都与账号绑定，按「账号 + 后端」隔离存放，不会带到其他账号或其他后端。
	const ADAPTATION_HANDLED_STORAGE = 'handledProfileAdaptationArtifacts';
	const PLANNING_ACTION_RETRY_STORAGE = 'pendingProfilePlanningActions';
	const getPendingPlanningActions = () => readAccountList(PLANNING_ACTION_RETRY_STORAGE)
		.filter(item => item?.versionId && item?.planningAction);
	const queuePlanningAction = (versionId, planningAction) => {
		if (!versionId || !planningAction) return;
		const queue = getPendingPlanningActions().filter(item => String(item.versionId) !== String(versionId));
		queue.push({ versionId: String(versionId), planningAction, queuedAt: Date.now() });
		writeAccountList(PLANNING_ACTION_RETRY_STORAGE, queue.slice(-20));
	};
	const recordPlanningAction = async (versionId, planningAction) => {
		if (!versionId || !planningAction) return false;
		try {
			await recordProfileVersionPlanningActionApi(versionId, planningAction);
			const rest = getPendingPlanningActions().filter(item => String(item.versionId) !== String(versionId));
			writeAccountList(PLANNING_ACTION_RETRY_STORAGE, rest);
			return true;
		} catch (error) {
			queuePlanningAction(versionId, planningAction);
			return false;
		}
	};
	const flushPendingPlanningActions = async () => {
		const queue = getPendingPlanningActions();
		for (const item of queue) {
			await recordPlanningAction(item.versionId, item.planningAction);
		}
	};
	const getHandledAdaptationIds = () => readAccountList(ADAPTATION_HANDLED_STORAGE).map(String);

	const markAdaptationHandled = (artifactId = pendingAdaptationArtifactId.value) => {
		if (!artifactId) return;
		const ids = getHandledAdaptationIds().filter(id => id !== artifactId);
		ids.push(artifactId);
		writeAccountList(ADAPTATION_HANDLED_STORAGE, ids.slice(-100));
	};

	const openAdaptationPanel = (adaptation, importData, artifact) => {
		if (!adaptation || typeof adaptation !== 'object') return;
		pendingAdaptation.value = { ...adaptation };
		pendingAdaptationTaskId.value = String(importData?.taskId || artifact?.targetTaskId || '');
		pendingAdaptationArtifactId.value = String(artifact?.artifactId || '');
		pendingAdaptationVersionId.value = String(
			importData?.profileVersionId
			|| importData?.profile_version_id
			|| artifact?.sourceProfileVersionId
			|| artifact?.payload?.sourceProfileVersionId
			|| artifact?.payload?.profileVersionId
			|| ''
		);
		adaptationSubmitting.value = false;
		uni.hideTabBar({ animation: true, fail: () => {} });
	};

	const restorePendingAdaptationFromMessages = () => {
		if (pendingAdaptation.value) return;
		const handledIds = new Set(getHandledAdaptationIds());
		const candidate = [...messageList.value].reverse().find(message => {
			const artifact = message?.artifact;
			const operation = artifact?.operation || artifact?.operationType;
			return artifact?.type === 'profile'
				&& artifact?.status === 'imported'
				&& operation === 'update'
				&& artifact?.payload?.adaptation
				&& artifact?.payload?.adaptationStatus !== 'handled'
				&& !handledIds.has(String(artifact.artifactId || ''));
		});
		if (candidate?.artifact) {
			openAdaptationPanel(
				candidate.artifact.payload.adaptation,
				{
					taskId: candidate.artifact.targetTaskId,
					profileVersionId: candidate.artifact.payload.profileVersionId
				},
				candidate.artifact
			);
		}
	};

	const closeAdaptationPanel = () => {
		pendingAdaptation.value = null;
		pendingAdaptationTaskId.value = '';
		pendingAdaptationArtifactId.value = '';
		pendingAdaptationVersionId.value = '';
		uni.showTabBar({ animation: true, fail: () => {} });
	};

	const dismissAdaptation = async () => {
		if (adaptationSubmitting.value) return;
		const keptExistingSchedule = adaptationRequiresAdjustment.value;
		const profileVersionId = pendingAdaptationVersionId.value;
		markAdaptationHandled();
		closeAdaptationPanel();
		const recorded = profileVersionId
			? await recordPlanningAction(profileVersionId, 'KEEP_CURRENT_PLAN')
			: true;
		uni.showToast({
			title: recorded
				? (keptExistingSchedule ? '已保留原学习安排' : '当前安排保持不变')
				: '已保留原安排，联动记录稍后重试',
			icon: 'none'
		});
	};

	const confirmAdaptiveAdjustment = async () => {
		if (adaptationSubmitting.value) return;
		if (!adaptationRequiresAdjustment.value) {
			dismissAdaptation();
			return;
		}
		if (isSending.value) {
			uni.showToast({ title: '智能体正在处理中', icon: 'none' });
			return;
		}

		const recommendation = { ...pendingAdaptation.value };
		const taskId = pendingAdaptationTaskId.value;
		const sourceArtifactId = pendingAdaptationArtifactId.value;
		const sourceProfileVersionId = pendingAdaptationVersionId.value;
		const mode = recommendation.recommendedMode;
		if (!taskId) {
			uni.showToast({ title: '未找到对应阶段任务，请稍后重试', icon: 'none' });
			return;
		}

		adaptationSubmitting.value = true;
		try {
			const taskRes = await getStageTaskDetailApi(taskId);
			const task = taskRes.data;
			if (!task) throw new Error('未找到对应阶段任务');

			if (mode === 'path_build') {
				markAdaptationHandled(sourceArtifactId);
				closeAdaptationPanel();
				openPathDatePicker(task, { sourceProfileVersionId, autoAdjust: true });
				return;
			}
			if (mode === 'daily_plan_build') {
				closeAdaptationPanel();
				const success = await sendOperationCommand(mode, task, null, {
					sourceProfileVersionId,
					autoAdjust: true
				});
				if (success) {
					markAdaptationHandled(sourceArtifactId);
				} else {
					openAdaptationPanel(recommendation, { taskId, profileVersionId: sourceProfileVersionId }, {
						artifactId: sourceArtifactId,
						targetTaskId: taskId
					});
				}
				return;
			}

			showOperationPanel.value = false;
			currentEventId.value = null;
			currentMode.value = mode;
			selectedTask.value = task;
			currentDraftArtifactId.value = '';
			draftBeingEdited.value = null;
			const option = operationOptions.find(item => item.value === mode);
			const instruction = String(recommendation.agentInstruction || '').trim()
				|| `${option?.label || '智能调整学习安排'}：根据最新学习画像调整尚未开始的内容，并保留所有已完成记录。`;
			closeAdaptationPanel();
			const success = await dispatchMessage({
				content: instruction,
				mode,
				startOperation: true,
				targetTask: task,
				autoAdjust: true,
				sourceProfileVersionId
			});
			if (success) {
				markAdaptationHandled(sourceArtifactId);
			} else {
				openAdaptationPanel(recommendation, { taskId, profileVersionId: sourceProfileVersionId }, {
					artifactId: sourceArtifactId,
					targetTaskId: taskId
				});
			}
		} catch (error) {
			const errorMessage = getErrorMessage(error) || '暂时无法发起智能调整，请稍后重试';
			uni.showToast({ title: errorMessage, icon: 'none' });
		} finally {
			adaptationSubmitting.value = false;
		}
	};

	const importArtifact = async (message) => {
		const artifact = message.artifact;
		if (!artifact || artifact.status !== 'draft' || isSending.value) return;
		let adaptationContext = null;
		isSending.value = true;
		uni.showLoading({
			title: '正在导入...',
			mask: true
		});
		try {
			const res = await importChatArtifactApi(artifact.artifactId);
			// loading 与 toast 共用同一个实例：先关 loading，再弹结果提示，保证两者配对。
			await hideLoadingIfShown();
			const importData = res.data || {};
			artifact.status = 'imported';
			if (importData.bundleId) artifact.importedEntityId = importData.bundleId;
			const isProfileUpdate = artifact.type === 'profile'
				&& (artifact.operation === 'update' || artifact.operationType === 'update');
			if (isProfileUpdate && importData.profileVersionId) {
				artifact.payload = {
					...(artifact.payload || {}),
					profileVersionId: importData.profileVersionId
				};
			}
			if (isProfileUpdate && importData.adaptation) {
				artifact.payload = {
					...(artifact.payload || {}),
					adaptation: importData.adaptation,
					adaptationStatus: 'pending'
				};
				adaptationContext = {
					recommendation: importData.adaptation,
					importData
				};
			}
			const linkedProfileVersionId = artifact.sourceProfileVersionId
				|| artifact.payload?.sourceProfileVersionId
				|| importData.sourceProfileVersionId
				|| importData.source_profile_version_id;
			const backendManagedPlanningLink = artifact.payload?.profileLinkedAdjustment === true
				|| artifact.payload?.profile_linked_adjustment === true;
			if (linkedProfileVersionId
				&& !backendManagedPlanningLink
				&& (artifact.type === 'path' || artifact.type === 'daily_plan')) {
				await recordPlanningAction(
					linkedProfileVersionId,
					artifact.type === 'path' ? 'REPLAN_PATH' : 'REPLAN_DAILY_PLAN'
				);
			}
			if (shouldAppendFollowUpMessage(messageList.value, importData)) {
				messageList.value.push(importData.followUpMessage);
				scrollToBottom();
			}
			const importToastTitle = importData.reused === true
				? '该内容已导入，已为你复用'
				: artifact.type === 'study_resources' ? '已保存到学习路径' : artifact.type === 'profile'
					? '已导入阶段任务'
					: artifact.type === 'daily_plan'
						? '已导入每日计划'
						: '已导入学习路径';
			uni.showToast({
				title: importToastTitle,
				icon: 'success'
			});
		} catch (error) {
			await hideLoadingIfShown();
			const conflict = extractActiveRunsConflict(error);
			if (conflict) {
				activeRunConflict.value = conflict;
			}
			const errorMessage = conflict?.message || getErrorMessage(error);
			appendAssistantErrorMessage(errorMessage || '导入失败，请重新尝试');
			uni.showToast({
				title: errorMessage || '导入失败',
				icon: 'none'
			});
		} finally {
			isSending.value = false;
		}
		if (adaptationContext) {
			openAdaptationPanel(adaptationContext.recommendation, adaptationContext.importData, artifact);
		}
	};

    const canOpenArtifactStudyDay = (artifact, plan) => {
        if (!artifact || artifact.status !== 'imported' || !plan) return false;
        const hasPlanLocator = Boolean(plan.dailyPlanId || plan.id || plan.date || plan.planDate);
        const hasProfileLocator = Boolean(artifact.payload?.profileId || artifact.targetTaskId);
        return hasPlanLocator && hasProfileLocator;
    };

    const openArtifactStudyDay = async (artifact, plan, itemId = '') => {
        try {
            const dailyPlanId = plan?.dailyPlanId || plan?.id || '';
            const date = plan?.date || plan?.planDate || '';
            let profileId = artifact?.payload?.profileId || '';
            if (!profileId && artifact?.targetTaskId) {
                profileId = (await getStageTaskDetailApi(artifact.targetTaskId)).data?.profileId || '';
            }
            if (!profileId || (!dailyPlanId && !date)) {
                uni.showToast({ title: '该计划缺少定位标识，请在学习路径中打开', icon: 'none' });
                return;
            }
            navigateToStudyDay({
                profileId,
                dailyPlanId,
                date,
                itemId: itemId || plan?.itemId || plan?.learningItemId || ''
            });
        } catch (error) {
            uni.showToast({ title: error?.message || '无法打开该学习日，请检查权限或重试', icon: 'none' });
        }
    };

	const confirmGenerateDailyPlan = (message) => {
		const artifact = message.artifact;
		if (!artifact || artifact.type !== 'path' || artifact.status !== 'imported') return;
		showAppModal({
			title: '生成每日计划',
			content: '生成可能需要 3-5 分钟。你可以暂时离开当前页面，完成后“星图”会显示数字提醒。',
			confirmText: '开始生成',
			success: (res) => {
				if (res.confirm) generateDailyPlan(message);
			}
		});
	};

	const generateStudyResources = async message => {
		if (isSending.value) return;
		const sessionId = currentSessionId.value;
		isSending.value = true;
		const pending = { role: 'assistant', content: '正在根据画像和正式路径生成资料…', pending: true };
		messageList.value.push(pending);
		scrollToBottom();
		try {
			const { data } = await generateStudyResourceDraftApi(message.artifact.artifactId);
			if (currentSessionId.value !== sessionId || !data) return;
			const { userMessage, ...reply } = data;
			if (userMessage) messageList.value.push(userMessage);
			messageList.value.push(reply);
			scrollToBottom();
			fetchSessionList();
		} catch {
			// The shared request helper displays a retryable error.
		} finally {
			removePendingMessage(pending);
			isSending.value = false;
		}
	};

	const openCoursePractice = async courseName => {
		try {
			const { data = [] } = await getQuestionSetsApi({ courseName, scope: 'public', setType: 'all' }, { cache: false });
			const set = data.find(item => item.courseName === courseName && item.setId);
			if (set) {
				uni.navigateTo({ url: `/pages/library/question-set-detail?setId=${encodeURIComponent(set.setId)}` });
			} else {
				uni.showToast({ title: '当前课程暂无已发布题库', icon: 'none' });
			}
		} catch {
			// The shared request helper renders errors.
		}
	};

	const generateDailyPlan = async (message) => {
		if (isSending.value) return;
		isSending.value = true;
		const pendingMessage = {
			role: 'assistant',
			content: '每日计划正在生成，预计需要 3-5 分钟。你可以暂时离开当前页面。',
			pending: true
		};
		messageList.value.push(pendingMessage);
		scrollToBottom();
		try {
			const res = await generateDailyPlanDraftApi(message.artifact.artifactId);
			removePendingMessage(pendingMessage);
			if (res.data) {
				messageList.value.push(res.data);
				scrollToBottom();
			}
			notifyResultReady();
			fetchSessionList();
		} catch (error) {
			removePendingMessage(pendingMessage);
			const conflict = extractActiveRunsConflict(error);
			if (conflict) {
				activeRunConflict.value = conflict;
			}
			const errorMessage = conflict?.message || getErrorMessage(error);
			appendAssistantErrorMessage(errorMessage || '每日计划生成失败，请重新尝试');
			uni.showToast({
				title: errorMessage || '每日计划生成失败',
				icon: 'none'
			});
		} finally {
			isSending.value = false;
		}
	};

	const reviseArtifact = (message) => {
		const artifact = message.artifact;
		if (!artifact || artifact.type !== 'profile' || artifact.status !== 'draft'
			|| isSending.value) return;
		currentMode.value = 'profile_update';
		selectedTask.value = null;
		currentDraftArtifactId.value = artifact.artifactId;
		draftBeingEdited.value = artifact.payload || {};
		inputText.value = '';
		uni.showToast({
			title: '请描述需要补充或修改的内容',
			icon: 'none'
		});
	};

	const clearSelectedContext = () => {
		selectedTask.value = null;
		pendingPathDateTask.value = null;
		pendingPathSourceProfileVersionId.value = '';
		currentSourceProfileVersionId.value = '';
		currentDraftArtifactId.value = '';
		draftBeingEdited.value = null;
		resetProfileMaterials();
		currentEventId.value = null;
		currentMode.value = '';
		inputText.value = '';
	};

	const artifactButtonText = (artifact) => {
		if (artifact.status === 'imported') return '已导入';
		if (artifact.status === 'superseded') return '已有新版本';
		if (artifact.type === 'profile') return '导入到我的画像';
		if (artifact.type === 'daily_plan') return '导入每日计划';
		if (artifact.type === 'study_resources') return '保存到学习路径';
		return '导入学习路径';
	};

	const clearStarChatBadge = () => {
		uni.removeStorageSync('starChatUnreadCount');
		uni.removeTabBarBadge({
			index: 2,
			fail: () => {}
		});
	};

	const notifyResultReady = () => {
		if (isPageVisible.value) return;
		const unread = Number(uni.getStorageSync('starChatUnreadCount') || 0) + 1;
		uni.setStorageSync('starChatUnreadCount', unread);
		uni.setTabBarBadge({
			index: 2,
			text: String(Math.min(unread, 99)),
			fail: () => {}
		});
	};

	const formatList = (items) => Array.isArray(items) ? (items.length ? items.join('、') : '暂未明确') : '尚未填写';
	const modeLabel = (mode) => operationOptions.find(item => item.value === mode)?.label || '当前任务';
	const taskStateText = (task) => {
		if (task?._source === 'v2') return task.actionHint || task.statusLabel || '学习项目';
		if (task.hasDailyPlan) return '已有每日计划';
		if (task.hasPath) return '已有路径';
		return '仅有画像';
	};
	const formatTaskTime = (value, tz) => formatLocalDateTime(value, '时间未知', tz || 'Asia/Shanghai');

	const formatDateValue = (value) => {
		if (!value) return '';
		if (Array.isArray(value)) {
			const [year, month, day] = value;
			if (year && month && day) {
				return `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
			}
			return value.filter(item => item !== null && item !== undefined && item !== '').join('-');
		}
		if (typeof value === 'object') {
			const year = value.year;
			const month = value.monthValue || value.month;
			const day = value.dayOfMonth || value.day;
			if (year && month && day) {
				return `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
			}
		}
		const text = String(value);
		return text.includes('T') ? text.slice(0, 10) : text;
	};

	const formatDateRange = (start, end) => {
		const startText = formatDateValue(start);
		const endText = formatDateValue(end);
		if (startText && endText) return `${startText} 至 ${endText}`;
		return startText || endText || '待确认';
	};

	const todayText = (() => {
		const date = new Date();
		return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
	})();

	const dailyTimelineContract = (payload = {}) => {
		const direct = payload.displayTimeline || payload.display_timeline
			|| payload.timelineSegment || payload.timeline_segment;
		if (direct) return direct;
		const flat = Array.isArray(payload.timelineSegments)
			? payload.timelineSegments
			: Array.isArray(payload.timeline_segments) ? payload.timeline_segments : [];
		if (!flat.length) return null;
		return {
			cutoverDate: payload.changeBoundaryDate || payload.change_boundary_date,
			retained: flat.find(item => String(item?.segmentType || item?.segment_type) === 'retained') || {},
			replanned: flat.find(item => String(item?.segmentType || item?.segment_type) === 'replanned') || {}
		};
	};

	const dailyPlanDisplayItems = (payload = {}) => {
		if (Array.isArray(payload.displayDailyPlans)) return payload.displayDailyPlans;
		if (Array.isArray(payload.display_daily_plans)) return payload.display_daily_plans;
		const timeline = dailyTimelineContract(payload);
		if (timeline) {
			const retained = Array.isArray(timeline.retained?.dailyPlans)
				? timeline.retained.dailyPlans
				: Array.isArray(timeline.retained?.daily_plans) ? timeline.retained.daily_plans : [];
			const replanned = Array.isArray(timeline.replanned?.dailyPlans)
				? timeline.replanned.dailyPlans
				: Array.isArray(timeline.replanned?.daily_plans) ? timeline.replanned.daily_plans : [];
			if (retained.length || replanned.length) {
				return [
					...retained.map(item => ({ ...item, adjustmentStatus: 'retained' })),
					...replanned.map(item => ({ ...item, adjustmentStatus: 'replanned' }))
				];
			}
		}
		return Array.isArray(payload.dailyPlans)
			? payload.dailyPlans
			: Array.isArray(payload.daily_plans) ? payload.daily_plans : [];
	};

	const dailyPlanLifecycleRange = (payload = {}) => {
		const timeline = dailyTimelineContract(payload) || {};
		const retained = timeline.retained || timeline.preserved || {};
		const replanned = timeline.replanned || timeline.newPlan || {};
		const start = payload.lifecycleStartDate || payload.lifecycle_start_date
			|| retained.startDate || retained.start_date
			|| replanned.startDate || replanned.start_date
			|| payload.startDate || payload.start_date;
		const end = payload.lifecycleEndDate || payload.lifecycle_end_date
			|| replanned.endDate || replanned.end_date
			|| retained.endDate || retained.end_date
			|| payload.endDate || payload.end_date;
		return formatDateRange(start, end);
	};

	const isDailyPlanAdjustment = (artifact = {}) => {
		const payload = artifact.payload || {};
		return artifact.operation === 'update'
			|| artifact.operationType === 'update'
			|| payload.updateMode === true
			|| payload.update_mode === true
			|| !!dailyTimelineContract(payload);
	};

	const dailyPlanSegments = (artifact = {}) => {
		const payload = artifact.payload || {};
		const plans = dailyPlanDisplayItems(payload)
			.map(item => ({ ...item, date: formatDateValue(item.date || item.planDate || item.plan_date) }))
			.filter(item => item.date)
			.sort((a, b) => a.date.localeCompare(b.date));
		if (!isDailyPlanAdjustment(artifact)) {
			return [{ type: 'standard', kicker: '', title: '', period: '', plans }];
		}

		const timeline = dailyTimelineContract(payload) || {};
		const cutoverDate = formatDateValue(
			timeline.cutoverDate || timeline.cutover_date
			|| payload.changeBoundaryDate || payload.change_boundary_date
		) || todayText;
		const retainedPlans = [];
		const replannedPlans = [];
		plans.forEach(plan => {
			const explicit = String(
				plan.adjustmentStatus || plan.adjustment_status || plan.segmentType || plan.segment_type || ''
			).toLowerCase();
			const retained = explicit === 'retained' || explicit === 'preserved'
				|| (!explicit && plan.date < cutoverDate);
			(retained ? retainedPlans : replannedPlans).push(plan);
		});

		const buildSegment = (type, source, items) => {
			const start = formatDateValue(source?.startDate || source?.start_date) || items[0]?.date || '';
			const end = formatDateValue(source?.endDate || source?.end_date) || items[items.length - 1]?.date || '';
			const cutoverLabel = cutoverDate === todayText
				? '今日起'
				: `${Number(cutoverDate.slice(5, 7))}月${Number(cutoverDate.slice(8, 10))}日起`;
			return {
				type,
				kicker: type === 'retained' ? '已走过' : cutoverLabel,
				title: type === 'retained' ? '原计划保留' : '本次新规划',
				period: formatDateRange(start, end),
				plans: items,
				visible: items.length > 0 || !!start || !!end
			};
		};
		const retained = buildSegment('retained', timeline.retained || timeline.preserved || {}, retainedPlans);
		const replanned = buildSegment('replanned', timeline.replanned || timeline.newPlan || {}, replannedPlans);
		return [retained, replanned].filter(segment => segment.visible);
	};

	// 浏览器/原生运行时在网络中断时抛出的是英文 TypeError，这里统一换成用户能理解的提示。
	const getErrorMessage = (error) => {

		const raw = error?.message || error?.data?.message || error?.errMsg || error?.msg || '';
		if (!raw) return error ? '网络连接中断，请检查网络或服务地址后重试' : '';
		if (/failed to fetch|networkerror|network request failed|load failed|networkerror when attempting|ERR_NETWORK|ERR_CONNECTION|ERR_INTERNET_DISCONNECTED|ERR_ADDRESS_UNREACHABLE/i.test(raw)) {
			return '网络连接中断，请检查网络或服务地址后重试';
		}
		return raw;
	};

	const appendAssistantErrorMessage = (message) => {
		messageList.value.push({
			role: 'assistant',
			content: `处理失败：${message}\n请重新点击 + 选择操作后再试。`,
			eventId: null
		});
		scrollToBottom();
	};

	const removePendingMessage = (pendingMessage) => {
		const index = messageList.value.indexOf(pendingMessage);
		if (index >= 0) {
			messageList.value.splice(index, 1);
		}
	};

	// 返回是否读取成功；失败时保留空列表，由调用方决定如何提示。
	const fetchSessionList = async () => {
		try {
			const res = await getChatSessionsApi();
			sessionList.value = disambiguateLegacySessionTitles(res.data || []);
			return true;
		} catch (error) {
			sessionList.value = [];
			return false;
		}
	};

	const disambiguateLegacySessionTitles = (sessions) => {
		const titleCounts = sessions.reduce((counts, session) => {
			const title = session?.title || '新的对话';
			counts.set(title, (counts.get(title) || 0) + 1);
			return counts;
		}, new Map());
		const titleIndexes = new Map();
		return sessions.map(session => {
			const title = session?.title || '新的对话';
			if ((titleCounts.get(title) || 0) <= 1) return session;
			const titleIndex = (titleIndexes.get(title) || 0) + 1;
			titleIndexes.set(title, titleIndex);
			const suffix = `（${titleIndex}）`;
			const availableLength = Math.max(1, 20 - suffix.length);
			return {
				...session,
				title: `${title.slice(0, availableLength)}${suffix}`
			};
		});
	};

	const touchClientY = (event) => {
		const point = event?.touches?.[0] || event?.changedTouches?.[0];
		return Number(point?.clientY ?? point?.pageY ?? 0);
	};

	const handleChatTouchStart = (event) => {
		chatTouchStartY = touchClientY(event);
		chatTouchStartScrollTop = chatLastScrollTop;
		chatTouchMoved = false;
		chatPhysicalGestureDetected = false;
		chatGestureDirection = 0;
		chatReachedLowerDuringTouch = false;
		autoFollowBeforeTouch = autoFollowMessages.value;
		// 手指一按下就先关掉自动跟随，避免上一次滚底事件在手势期间把页面抢回去。
		autoFollowMessages.value = false;
		programmaticChatScrollUntil = 0;
	};

	const handleChatTouchMove = (event) => {
		if (chatTouchStartY === null) return;
		const currentY = touchClientY(event);
		const touchDelta = currentY - chatTouchStartY;
		if (Math.abs(touchDelta) > 10) {
			chatTouchMoved = true;
			chatPhysicalGestureDetected = true;
			// 手指向下拖代表查看更早内容；向上推代表接近最新内容。
			chatGestureDirection = touchDelta > 0 ? -1 : 1;
			if (chatGestureDirection < 0) chatReachedLowerDuringTouch = false;
			autoFollowMessages.value = false;
			ignoreChatLowerUntil = Date.now() + 700;
		}
	};

	const handleChatTouchEnd = () => {
		if (chatTouchStartY === null) return;
		if (!chatTouchMoved) {
			autoFollowMessages.value = autoFollowBeforeTouch;
		} else {
			autoFollowMessages.value = chatReachedLowerDuringTouch && chatGestureDirection > 0;
		}
		chatTouchStartY = null;
        scheduleChatGeometry();
	};

    const handleChatWheel = (event) => {
        if (event.deltaY < 0) {
            autoFollowMessages.value=false;
            programmaticChatScrollUntil=0;
        }
    };
	const handleChatScroll = (event) => {
		const nextScrollTop = Number(event?.detail?.scrollTop ?? chatLastScrollTop);
		const scrollDelta = nextScrollTop - chatLastScrollTop;
		if (chatTouchStartY !== null) {
			const gestureScrollDelta = nextScrollTop - chatTouchStartScrollTop;
			if (Math.abs(gestureScrollDelta) > 2) {
				chatTouchMoved = true;
				if (!chatPhysicalGestureDetected) {
					chatGestureDirection = gestureScrollDelta > 0 ? 1 : -1;
				}
				autoFollowMessages.value = false;
				ignoreChatLowerUntil = Date.now() + 700;
			}
		} else if (Date.now() > programmaticChatScrollUntil && scrollDelta < -2) {
			// 兼容部分端不派发 touchmove 的情况：检测到页面向旧消息方向移动，同样锁住阅读位置。
			chatGestureDirection = -1;
			autoFollowMessages.value = false;
			ignoreChatLowerUntil = Date.now() + 700;
		}
		chatLastScrollTop = nextScrollTop;
        syncChatGeometry();
	};

	const handleChatScrollToLower = () => {
        chatReachedLowerDuringTouch=true;
        scheduleChatGeometry();
    };

	const resumeLatestMessage = () => {
        hasUnseenReply.value=false;atChatBottom.value=true;
		autoFollowMessages.value = true;
		chatGestureDirection = 0;
		ignoreChatLowerUntil = 0;
		scrollToBottom({ force: true, animated: true });
	};

	// 只在用户停留于底部时跟随新内容；打字期间关闭滚动动画，避免动画互相打断。
	const scrollToBottom = ({ force = false, animated = true } = {}) => {
		if (!force && !autoFollowMessages.value) return;
		programmaticChatScrollUntil = Date.now() + (animated ? 700 : 220);
		scrollWithAnimation.value = animated;
		scrollToViewId.value = '';
		scrollAnchorVersion.value += 1;
		nextTick(() => {
			scrollToViewId.value = scrollAnchorId.value;
            scheduleChatGeometry();
		});
	};

	const openArtifactReview = (artifact) => {
		const kind = artifact?.type === 'path' ? 'path' : artifact?.type === 'daily_plan' ? 'plan' : 'profile';
		const projectId = artifact?.payload?.projectId || artifact?.projectId || '';
		const draftId = artifact?.draftId || artifact?.artifactId || '';
		if (!projectId || !draftId) {
			uni.showToast({ title: '该草稿缺少项目或草稿编号，请先刷新对话', icon: 'none' });
			return;
		}
		openReview({ kind, projectId, draftId });
	};

	const stopCurrentOutput = () => {
		isSending.value = false;
		messageList.value.forEach((m) => {
			if (m.streaming || m.pending) {
				m.streaming = false;
				m.pending = false;
				if (!m.content) m.content = '已停止本次输出，当前学习项目与草稿未受影响。';
			}
		});
	};

	const startQuickShortcut = (kind) => {
		if (kind === 'plan') {
            if(!projectMode.value)startProject();
			inputText.value = '我想制定一份学习计划，请帮我建立学习画像。';
			return;
		}
		if (kind === 'materials') {
			inputText.value = '我想上传并分析课程资料，请帮我提炼重点章节。';
			return;
		}
		if (kind === 'practice') {
			uni.switchTab({ url: '/pages/library/library' });
		}
	};

</script>

<style lang="scss" scoped>
.citation-source-link { padding: 0; margin: 0; background: transparent; text-align: left; line-height: 1.6; border-radius: 4px; cursor: pointer; }
.citation-source-link::after { border: none; }
.citation-source-link:focus-visible { outline: 2px solid #4f7df3; outline-offset: 3px; }
.citation-open { margin-left: 12rpx; font-size: 20rpx; font-weight: 400; color: #4f7df3; }
	/* 整个页面绝对定位铺满 */
	.starchat-container {
		position: absolute;
		isolation: isolate;
		top: 0;
		bottom: 0;
		left: 0;
		right: 0;
		background-color: transparent;
	}

	/* ================= 自定义顶部导航栏 ================= */
	.chat-header {
		position: absolute;
		top: 0;
		left: 0;
		right: 0;
		height: calc(88rpx + var(--status-bar-height));
		padding-top: var(--status-bar-height);
		box-sizing: border-box;
		background: linear-gradient(180deg, rgba(247, 249, 252, 0.24), rgba(247, 249, 252, 0.06));
		backdrop-filter: blur(4rpx);
		display: flex;
		align-items: center;
		justify-content: space-between;
		padding-left: 30rpx;
		padding-right: 30rpx;
		z-index: 50;
		box-shadow: 0 2rpx 10rpx rgba(0, 0, 0, 0.02);

		.header-title {
			position: absolute;
			left: 50%;
			transform: translateX(-50%);
			font-size: 36rpx;
			font-weight: 700;
			color: #1a1a1a;
			max-width: 60%;
			white-space: nowrap;
			overflow: hidden;
			text-overflow: ellipsis;
		}

		.header-icon {
			width: 60rpx;
			height: 60rpx;
			display: flex;
			align-items: center;
			justify-content: center;

			&:active {
				opacity: 0.6;
			}
		}
	}

	/* ================= 滚动区与底栏 ================= */
	.chat-scroll-area {
		position: absolute;
		top: calc(88rpx + var(--status-bar-height));
		bottom: 140rpx;
		left: 0;
		right: 0;
		box-sizing: border-box;
		padding: 30rpx 40rpx;
	}

	.starchat-container.operation-open .chat-scroll-area {
		bottom: 560rpx;
	}

	.scroll-bottom-anchor {
		height: 96rpx;
	}

	.latest-message-button {
		position: absolute;
		right: 40rpx;
		bottom: calc(164rpx + env(safe-area-inset-bottom));
		z-index: 20;
		display: flex;
		align-items: center;
		gap: 8rpx;
		padding: 13rpx 20rpx;
		border-radius: 999rpx;
		background: rgba(43, 48, 59, 0.92);
		box-shadow: 0 8rpx 24rpx rgba(31, 35, 43, 0.2);
		color: #ffffff;
		font-size: 22rpx;
		line-height: 1;
	}

	.starchat-container.operation-open .latest-message-button {
		bottom: calc(584rpx + env(safe-area-inset-bottom));
	}

	/* ================= Uiverse 风格底部输入区 ================= */
	.bottom-input-wrapper {
		position: absolute;
		bottom: 0;
		left: 0;
		right: 0;
		background-color: #fafafa;
		padding: 0 30rpx calc(20rpx + env(safe-area-inset-bottom));
		z-index: 10;
		box-sizing: border-box;
	}

	.selected-task-strip {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 20rpx;
		margin-bottom: 8rpx;
		padding: 12rpx 20rpx;
		border-radius: 20rpx;
		background: #eef2f8;
		color: #4c5668;
		font-size: 22rpx;
	}

	.reselect-link {
		color: #1a1a1a;
		font-weight: 700;
		flex-shrink: 0;
	}

	.container-chat-bot {
		display: flex;
		flex-direction: column;
		width: 100%;
	}

	.container-chat-options {
		position: relative;
		display: flex;
		background: linear-gradient(to bottom right, #ffffff, #e8e8e8, #d7d7d7, #f7f7f7);
		border-radius: 28rpx;
		padding: 3rpx;
		overflow: hidden;
		box-shadow: 0 18rpx 40rpx rgba(0, 0, 0, 0.08);

		&::after {
			position: absolute;
			content: "";
			top: -20rpx;
			left: -20rpx;
			background: radial-gradient(ellipse at center, #ffffff, rgba(255, 255, 255, 0.75), rgba(255, 255, 255, 0.25), rgba(0, 0, 0, 0));
			width: 60rpx;
			height: 60rpx;
			filter: blur(2rpx);
		}
	}

	.chat-inline {
		display: flex;
		align-items: flex-end;
		background-color: rgba(255, 255, 255, 0.82);
		border-radius: 28rpx;
		width: 100%;
		overflow: hidden;
		position: relative;
		z-index: 1;
		min-height: 86rpx;
		padding: 10rpx 12rpx 10rpx 16rpx;
		box-sizing: border-box;
	}

	.chat-auto-input {
		flex: 1;
		min-width: 0;
		background-color: transparent;
		border: none;
		min-height: 52rpx;
		max-height: 160rpx;
		line-height: 1.4;
		color: #1a1a1a;
		font-size: 28rpx;
		font-weight: 400;
		padding: 12rpx 18rpx 4rpx;
		box-sizing: border-box;
		outline: none;

		&[disabled] {
			color: #8b8b8b;
		}
	}

	.btn-submit {
		display: flex;
		padding: 4rpx;
		background-image: linear-gradient(to top, #ececec, #ffffff, #dcdcdc);
		border-radius: 20rpx;
		box-shadow: inset 0 12rpx 4rpx -8rpx rgba(255, 255, 255, 0.9);
		transition: all 0.15s ease;
		margin-bottom: 0;

		&.active .submit-icon {
			background: linear-gradient(135deg, #6678d9 0%, #53b9b1 100%);
			box-shadow: 0 6rpx 16rpx rgba(85, 112, 190, 0.24);
		}

		&:active {
			transform: scale(0.92);
		}
	}

	.plus-button .submit-icon {
		background-color: #ffffff;
		border: 2rpx solid #dddddd;
		box-sizing: border-box;
	}

	.plus-button.active .submit-icon {
		background: linear-gradient(135deg, #6678d9 0%, #53b9b1 100%);
		border-color: rgba(91, 117, 199, 0.32);
	}

	.submit-icon {
		width: 60rpx;
		height: 60rpx;
		background-color: rgba(0, 0, 0, 0.06);
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		backdrop-filter: blur(6rpx);
	}

	.operation-panel {
		padding: 28rpx 8rpx 10rpx;
	}

	.operation-swiper {
		height: 336rpx;
	}

	.operation-grid {
		display: grid;
		grid-template-columns: repeat(3, 1fr);
		grid-template-rows: repeat(2, 1fr);
		column-gap: 24rpx;
		row-gap: 20rpx;
		height: 100%;
	}

	.operation-item {
		display: flex;
		flex-direction: column;
		align-items: center;
		min-width: 0;
		position: relative;

		&:active {
			opacity: 0.65;
		}

		&.disabled {
			opacity: 0.48;
		}

		&.retry .operation-icon {
			background: linear-gradient(145deg, #eef0ff, #e5f5f2);
			box-shadow: 0 8rpx 24rpx rgba(82, 105, 184, 0.14), inset 0 0 0 1rpx rgba(102, 120, 217, 0.1);
		}

		&.retry .operation-label {
			color: #5364b7;
			font-weight: 700;
		}
	}

	.operation-icon {
		width: 108rpx;
		height: 108rpx;
		border-radius: 24rpx;
		background: #ffffff;
		display: flex;
		align-items: center;
		justify-content: center;
		box-shadow: 0 4rpx 16rpx rgba(0, 0, 0, 0.04);
	}

	.operation-label {
		margin-top: 14rpx;
		font-size: 22rpx;
		color: #555555;
		text-align: center;
		white-space: nowrap;
	}

	.operation-status {
		position: absolute;
		top: 86rpx;
		right: 2rpx;
		padding: 3rpx 9rpx;
		border-radius: 999rpx;
		background: #eceff4;
		color: #778091;
		font-size: 16rpx;
		font-weight: 700;
	}

	.retry-status {
		display: flex;
		align-items: center;
		gap: 4rpx;
		top: 80rpx;
		right: -2rpx;
		padding: 5rpx 11rpx;
		background: linear-gradient(135deg, #6678d9, #53b9b1);
		color: #ffffff;
		box-shadow: 0 5rpx 13rpx rgba(84, 111, 188, 0.24);
	}

	.operation-pagination {
		height: 34rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 14rpx;
		margin-top: 10rpx;
	}

	.operation-dot {
		width: 10rpx;
		height: 10rpx;
		border-radius: 50%;
		background: #c7ced7;
		transition: transform 0.2s ease, background 0.2s ease;
	}

	.operation-dot.active {
		background: #3f5369;
		transform: scale(1.28);
		box-shadow: 0 0 0 5rpx rgba(63, 83, 105, 0.08);
	}

	/* ================= 侧滑抽屉样式 ================= */
	.drawer-container {
		width: 65vw;
		height: 100vh;
		background-color: #fafafa;
		display: flex;
		flex-direction: column;
		padding-top: var(--status-bar-height);
	}

	.drawer-header {
		padding: 40rpx 40rpx 20rpx;

		.drawer-title {
			font-size: 40rpx;
			font-weight: 700;
			color: #1a1a1a;
		}
	}

	.new-chat-btn {
		margin: 20rpx 40rpx;
		padding: 24rpx;
		background-color: #ffffff;
		border: 2rpx solid #eaeaea;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		box-shadow: 0 4rpx 12rpx rgba(0, 0, 0, 0.02);

		&:active {
			background-color: #f7f7f7;
		}

		.new-chat-text {
			font-size: 28rpx;
			font-weight: 700;
			color: #1a1a1a;
			margin-left: 12rpx;
		}
	}

	.session-list {
		flex: 1;
		height: 0;
		padding: 10rpx 20rpx;

		.session-item {
			display: flex;
			align-items: center;
			min-height: 80rpx;
			padding: 16rpx 30rpx;
			margin-bottom: 6rpx;
			border-radius: 20rpx;
			transition: background-color 0.2s;

			.session-title {
				font-size: 28rpx;
				color: #333;
				margin-left: 20rpx;
				line-height: 38rpx;
				white-space: nowrap;
				overflow: hidden;
				text-overflow: ellipsis;
				flex: 1;
			}

			&.active .session-title {
				white-space: normal;
				text-overflow: clip;
				display: -webkit-box;
				-webkit-box-orient: vertical;
				-webkit-line-clamp: 2;
			}

			.session-delete {
				width: 48rpx;
				height: 48rpx;
				margin-left: 8rpx;
				display: flex;
				align-items: center;
				justify-content: center;
				border-radius: 16rpx;
				flex-shrink: 0;

				&:active {
					background: #ececec;
				}
			}

			&.active {
				background-color: #eaeaea;

				.session-title {
					font-weight: 700;
					color: #1a1a1a;
				}
			}

			&:active:not(.active) {
				background-color: #f1f1f1;
			}
		}
	}

	.delete-confirm-mask {
		position: fixed;
		left: 0;
		right: 0;
		top: 0;
		bottom: 0;
		z-index: 2147483647;
		background: rgba(0, 0, 0, 0.48);
		display: flex;
		align-items: center;
		justify-content: center;
		padding: 40rpx;
		box-sizing: border-box;
	}

	.delete-confirm-dialog {
		width: 560rpx;
		max-width: 86vw;
		background: #ffffff;
		border-radius: 24rpx;
		padding: 34rpx 34rpx 26rpx;
		box-shadow: 0 28rpx 80rpx rgba(0, 0, 0, 0.24);
		display: flex;
		flex-direction: column;
		box-sizing: border-box;
	}

	.delete-confirm-title {
		font-size: 36rpx;
		font-weight: 700;
		color: #1a1a1a;
		line-height: 1.35;
	}

	.delete-confirm-content {
		margin-top: 18rpx;
		font-size: 28rpx;
		color: #4a4a4a;
		line-height: 1.55;
		word-break: break-word;
	}

	.delete-confirm-actions {
		display: flex;
		justify-content: flex-end;
		margin-top: 34rpx;
	}

	.delete-confirm-button {
		min-width: 132rpx;
		height: 72rpx;
		padding: 0 26rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 28rpx;
		font-weight: 700;
		box-sizing: border-box;
	}

	.delete-confirm-button.secondary {
		background: #f3f4f6;
		color: #333333;
	}

	.delete-confirm-button.danger {
		background: #d93025;
		color: #ffffff;
		margin-left: 18rpx;
	}

	.delete-confirm-button.disabled {
		opacity: 0.62;
	}

	/* ================= 初始状态动画区 ================= */
	.empty-animation-area {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		height: 100%;

		.guide-text {
			font-size: 32rpx;
			font-weight: 700;
			color: #1a1a1a;
			margin-top: 80rpx;
		}

		.guide-sub-text {
			font-size: 24rpx;
			color: #888;
			margin-top: 20rpx;
			text-align: center;
		}
	}

	/* ================= Uiverse 动画 ================= */
	.loader-wrapper {
		position: relative;
		display: flex;
		align-items: center;
		justify-content: center;
		width: 180px;
		height: 180px;
		font-family: "Inter", sans-serif;
		font-size: 1.2em;
		font-weight: 300;
		color: #52677b;
		border-radius: 50%;
		background-color: transparent;
		user-select: none;
	}

	.loader {
		position: absolute;
		top: 0;
		left: 0;
		width: 100%;
		aspect-ratio: 1 / 1;
		border-radius: 50%;
		background-color: transparent;
		animation: loader-rotate 2s linear infinite;
		border: 1px solid rgba(72, 132, 171, 0.18);
		box-shadow: 0 20px 38px rgba(64, 124, 161, 0.19);
		z-index: 0;
	}

	@keyframes loader-rotate {
		0% {
			transform: rotate(90deg);
			box-shadow:
				0 10px 24px 0 #ffffff inset,
				0 24px 38px 0 #82bfea inset,
				0 62px 70px 0 #6b71d6 inset,
				0 20px 38px rgba(64, 124, 161, 0.19);
		}

		50% {
			transform: rotate(270deg);
			box-shadow:
				0 10px 24px 0 #ffffff inset,
				0 22px 34px 0 #8ccfe1 inset,
				0 54px 68px 0 #755fc7 inset,
				0 20px 38px rgba(53, 125, 150, 0.21);
		}

		100% {
			transform: rotate(450deg);
			box-shadow:
				0 10px 24px 0 #ffffff inset,
				0 24px 38px 0 #82bfea inset,
				0 62px 70px 0 #6b71d6 inset,
				0 20px 38px rgba(64, 124, 161, 0.19);
		}
	}

	.text-wrapper {
		position: relative;
		z-index: 10;
	}

	.loader-letter {
		display: inline-block;
		opacity: 0.4;
		transform: translateY(0);
		animation: loader-letter-anim 2s infinite;
		z-index: 1;
		border-radius: 50ch;
		border: none;
	}

	.loader-letter:nth-child(1) {
		animation-delay: 0s;
	}

	.loader-letter:nth-child(2) {
		animation-delay: 0.1s;
	}

	.loader-letter:nth-child(3) {
		animation-delay: 0.2s;
	}

	.loader-letter:nth-child(4) {
		animation-delay: 0.3s;
	}

	.loader-letter:nth-child(5) {
		animation-delay: 0.4s;
	}

	.loader-letter:nth-child(6) {
		animation-delay: 0.5s;
	}

	.loader-letter:nth-child(7) {
		animation-delay: 0.6s;
	}

	.loader-letter:nth-child(8) {
		animation-delay: 0.7s;
	}

	.loader-letter:nth-child(9) {
		animation-delay: 0.8s;
	}

	.loader-letter:nth-child(10) {
		animation-delay: 0.9s;
	}

	@keyframes loader-letter-anim {

		0%,
		100% {
			opacity: 0.4;
			transform: translateY(0);
		}

		20% {
			opacity: 1;
			transform: scale(1.15);
		}

		40% {
			opacity: 0.7;
			transform: translateY(0);
		}
	}

	/* ================= 聊天气泡样式 ================= */
	.message-list {
		padding-bottom: 20rpx;
	}

	.message-item {
		display: flex;
		align-items: flex-start;
		margin-bottom: 40rpx;

		.bubble {
			max-width: 100%;
			padding: 24rpx 32rpx;
			border-radius: 24rpx;
			line-height: 1.5;
		}

		// 画像 / 路径 / 每日计划等产物卡片：脱离窄气泡，加宽展示。
		.bubble.artifact-result-bubble {
			width: min(660rpx, calc(100vw - 96rpx));
			box-sizing: border-box;
		}

		.msg-text {
			font-size: 28rpx;
		}

		// 恢复流程给出的本地提示，不是模型回复。
		.msg-text.local-notice {
			color: #667085;
			font-size: 26rpx;
		}

		.streaming-cursor {
			display: inline;
			margin-left: 3rpx;
			font-size: 26rpx;
			color: #667085;
			animation: streaming-cursor-blink 0.9s steps(2, end) infinite;
		}

		.artifact-card {
			margin-top: 22rpx;
			padding: 28rpx 26rpx;
			border: 1rpx solid rgba(75, 104, 163, .1);
			border-radius: 24rpx;
			background:
				radial-gradient(circle at 100% 0%, rgba(102, 120, 217, .08), transparent 44%),
				radial-gradient(circle at 0% 100%, rgba(83, 185, 177, .07), transparent 40%),
				linear-gradient(160deg, #fafbfe 0%, #f6f8fc 100%);
			color: #1a1a1a;
			box-shadow: 0 12rpx 32rpx rgba(47, 67, 108, .07);
		}

		.artifact-head {
			display: flex;
			align-items: center;
			justify-content: space-between;
			gap: 16rpx;
			margin-bottom: 8rpx;
			padding-bottom: 18rpx;
			border-bottom: 1rpx solid rgba(76, 91, 123, .09);
		}

		.artifact-title {
			font-size: 34rpx;
			font-weight: 800;
			letter-spacing: .5rpx;
			color: #22304a;
		}

		.artifact-tag {
			padding: 8rpx 18rpx;
			border-radius: 999rpx;
			background: linear-gradient(135deg, rgba(102, 120, 217, .13), rgba(83, 185, 177, .15));
			color: #5566c4;
			font-size: 20rpx;
			font-weight: 700;
		}

		.artifact-card.citation-artifact {
			width: min(620rpx, calc(100vw - 112rpx));
			box-sizing: border-box;
			padding: 0;
			overflow: hidden;
			border: 1rpx solid rgba(75, 104, 163, .12);
			border-radius: 24rpx;
			background: linear-gradient(155deg, #fbfcff 0%, #f5f8fd 58%, #f4faf8 100%);
			box-shadow: 0 14rpx 38rpx rgba(47, 67, 108, .08);
		}

		.citation-head {
			display: flex;
			align-items: center;
			justify-content: space-between;
			gap: 18rpx;
			padding: 22rpx 22rpx 18rpx;
		}

		.citation-heading {
			display: flex;
			align-items: center;
			gap: 14rpx;
			min-width: 0;
		}

		.citation-symbol {
			display: flex;
			align-items: center;
			justify-content: center;
			width: 54rpx;
			height: 54rpx;
			border-radius: 16rpx;
			background: linear-gradient(145deg, #6275d2, #4774bd 58%, #42a49b);
			box-shadow: 0 8rpx 18rpx rgba(70, 98, 178, .2);
			flex-shrink: 0;
		}

		.citation-kicker,
		.citation-title,
		.citation-source-title,
		.citation-location,
		.citation-excerpt {
			display: block;
		}

		.citation-kicker {
			color: #7a86a9;
			font-size: 20rpx;
			font-weight: 700;
			letter-spacing: 1rpx;
		}

		.citation-title {
			margin-top: 2rpx;
			color: #26324a;
			font-size: 28rpx;
			font-weight: 700;
		}

		.citation-status {
			padding: 7rpx 13rpx;
			border-radius: 999rpx;
			background: #e7f5ef;
			color: #2d8067;
			font-size: 20rpx;
			font-weight: 700;
			white-space: nowrap;
		}

		.citation-status.warning {
			background: #fff0e8;
			color: #bd6547;
		}

		.citation-list {
			padding: 0 22rpx 4rpx;
		}

		.citation-item {
			display: flex;
			align-items: flex-start;
			gap: 13rpx;
			padding: 17rpx 0;
			border-top: 1rpx solid rgba(86, 103, 140, .1);
		}

		.citation-index {
			display: flex;
			align-items: center;
			justify-content: center;
			width: 34rpx;
			height: 34rpx;
			margin-top: 1rpx;
			border-radius: 12rpx;
			background: #e8edf9;
			color: #536ab5;
			font-size: 20rpx;
			font-weight: 700;
			flex-shrink: 0;
		}

		.citation-copy {
			min-width: 0;
			flex: 1;
		}

		.citation-source-title {
			color: #2b3549;
			font-size: 22rpx;
			font-weight: 700;
			line-height: 1.4;
		}

		.citation-location {
			margin-top: 4rpx;
			color: #71809b;
			font-size: 20rpx;
			font-weight: 700;
		}

		.citation-excerpt {
			margin-top: 8rpx;
			color: #657083;
			font-size: 22rpx;
			line-height: 1.55;
		}

		.citation-foot {
			display: flex;
			align-items: center;
			justify-content: space-between;
			padding: 16rpx 22rpx 18rpx;
			background: rgba(232, 238, 248, .55);
			color: #71809b;
			font-size: 20rpx;
			font-weight: 700;
		}

		.artifact-card.photo-qa-artifact {
			width: min(620rpx, calc(100vw - 112rpx));
			box-sizing: border-box;
			margin-top: 0;
			padding: 0;
			overflow: hidden;
			border: 1rpx solid rgba(81, 101, 158, .1);
			border-radius: 28rpx;
			background: linear-gradient(155deg, #fbfcff 0%, #f6f8fc 58%, #f5faf9 100%);
			box-shadow: 0 16rpx 42rpx rgba(42, 58, 94, .09);
		}

		.photo-qa-head {
			display: flex;
			align-items: center;
			gap: 14rpx;
			padding: 22rpx 22rpx 18rpx;
		}

		.photo-qa-symbol {
			width: 58rpx;
			height: 58rpx;
			border-radius: 20rpx;
			display: flex;
			align-items: center;
			justify-content: center;
			background: linear-gradient(145deg, #6f7cda, #5666c7 58%, #47a9a5);
			box-shadow: 0 9rpx 20rpx rgba(77, 96, 182, .22);
			flex-shrink: 0;
		}

		.photo-qa-heading {
			min-width: 0;
			flex: 1;
		}

		.photo-qa-kicker,
		.photo-qa-title,
		.photo-qa-section-title,
		.photo-qa-section-text {
			display: block;
		}

		.photo-qa-kicker {
			color: #7985ad;
			font-size: 20rpx;
			font-weight: 700;
			letter-spacing: 1rpx;
		}

		.photo-qa-title {
			margin-top: 3rpx;
			color: #26314a;
			font-size: 26rpx;
			font-weight: 700;
		}

		.photo-qa-status {
			padding: 7rpx 13rpx;
			border-radius: 999rpx;
			background: #e8f6f1;
			color: #31866b;
			font-size: 20rpx;
			font-weight: 700;
			white-space: nowrap;
		}

		.photo-qa-status.warning {
			background: #fff0e8;
			color: #c26746;
		}

		.photo-qa-image {
			width: calc(100% - 44rpx);
			height: 330rpx;
			margin: 0 22rpx;
			border-radius: 20rpx;
			background: #e9edf4;
			box-shadow: inset 0 0 0 1rpx rgba(53, 66, 95, .05);
		}

		.photo-qa-thinking {
			display: flex;
			align-items: center;
			gap: 16rpx;
			min-width: 400rpx;
			padding: 2rpx 0;
		}

		.thinking-orbit {
			width: 42rpx;
			height: 42rpx;
			box-sizing: border-box;
			border: 4rpx solid rgba(100, 119, 210, .18);
			border-top-color: #6678d9;
			border-radius: 50%;
			display: flex;
			align-items: center;
			justify-content: center;
			animation: photo-thinking-spin .9s linear infinite;
			flex-shrink: 0;
		}

		.thinking-core {
			width: 10rpx;
			height: 10rpx;
			border-radius: 50%;
			background: #53aaa5;
		}

		.thinking-copy {
			min-width: 0;
			flex: 1;
		}

		.thinking-title,
		.thinking-subtitle {
			display: block;
		}

		.thinking-title {
			color: #33405b;
			font-size: 26rpx;
			font-weight: 700;
		}

		.thinking-subtitle {
			margin-top: 4rpx;
			color: #8b95a8;
			font-size: 20rpx;
		}

		.thinking-dots {
			display: flex;
			align-items: center;
			gap: 5rpx;
		}

		.thinking-dots text {
			width: 7rpx;
			height: 7rpx;
			border-radius: 50%;
			background: #7280c8;
			animation: photo-thinking-dot 1.2s ease-in-out infinite;
		}

		.thinking-dots text:nth-child(2) { animation-delay: .16s; }
		.thinking-dots text:nth-child(3) { animation-delay: .32s; }

		.agent-thinking-state {
			display: flex;
			align-items: center;
			gap: 12rpx;
			min-height: 42rpx;
			padding: 2rpx 0;
		}

		.agent-thinking-label {
			color: #354056;
			font-size: 28rpx;
			font-weight: 600;
			letter-spacing: 1rpx;
		}

		.agent-thinking-dots {
			display: flex;
			align-items: center;
			gap: 7rpx;
			padding-top: 7rpx;
		}

		.agent-thinking-dots text {
			display: block;
			width: 8rpx;
			height: 8rpx;
			border-radius: 50%;
			background: #6877aa;
			animation: agent-thinking-dot 1.05s ease-in-out infinite;
		}

		.agent-thinking-dots text:nth-child(2) { animation-delay: .14s; }
		.agent-thinking-dots text:nth-child(3) { animation-delay: .28s; }

		@keyframes photo-thinking-spin {
			to { transform: rotate(360deg); }
		}

		@keyframes photo-thinking-dot {
			0%, 70%, 100% { opacity: .28; transform: translateY(0); }
			35% { opacity: 1; transform: translateY(-5rpx); }
		}

		@keyframes agent-thinking-dot {
			0%, 65%, 100% { opacity: .3; transform: translateY(0) scale(.82); }
			32% { opacity: 1; transform: translateY(-6rpx) scale(1); }
		}

		.photo-qa-retake {
			display: flex;
			align-items: flex-start;
			gap: 14rpx;
			margin: 20rpx 22rpx 0;
			padding: 20rpx;
			border: 1rpx solid rgba(205, 105, 68, .11);
			border-radius: 20rpx;
			background: linear-gradient(135deg, #fff4ed, #fff8f3);
		}

		.photo-qa-retake-icon {
			width: 42rpx;
			height: 42rpx;
			border-radius: 16rpx;
			display: flex;
			align-items: center;
			justify-content: center;
			background: rgba(255, 255, 255, .8);
			flex-shrink: 0;
		}

		.photo-qa-retake-copy {
			min-width: 0;
			flex: 1;
		}

		.photo-qa-retake-button {
			width: 190rpx;
			box-sizing: border-box;
			margin-top: 18rpx;
			padding: 14rpx 22rpx;
			border-radius: 20rpx;
			display: flex;
			align-items: center;
			justify-content: center;
			gap: 9rpx;
			background: linear-gradient(135deg, #d87853, #c75e45);
			color: #ffffff;
			box-shadow: 0 8rpx 18rpx rgba(190, 85, 57, .2);
			font-size: 22rpx;
			font-weight: 700;
		}

		.photo-qa-retake-button--pressed {
			opacity: .82;
			transform: scale(.98);
		}

		.photo-qa-section {
			margin: 16rpx 22rpx 0;
			padding: 19rpx 20rpx;
			border: 1rpx solid rgba(66, 82, 115, .05);
			border-radius: 20rpx;
			background: rgba(255, 255, 255, .82);
		}

		.photo-qa-section.answer {
			background: linear-gradient(135deg, #edf9f4, #f4fbf8);
		}

		.photo-qa-section.analysis {
			background: linear-gradient(135deg, #f0f3ff, #f7f8fd);
		}

		.photo-qa-section-label {
			display: flex;
			align-items: center;
			gap: 9rpx;
			color: #526078;
			font-size: 20rpx;
			font-weight: 700;
		}

		.photo-qa-dot {
			width: 9rpx;
			height: 9rpx;
			border-radius: 50%;
			background: #7787bd;
		}

		.answer .photo-qa-dot { background: #52a27c; }
		.analysis .photo-qa-dot { background: #7181cd; }

		.photo-qa-section-title {
			color: #9f573e;
			font-size: 22rpx;
			font-weight: 700;
		}

		.photo-qa-section-text {
			margin-top: 9rpx;
			color: #58657a;
			font-size: 22rpx;
			line-height: 1.68;
			white-space: pre-wrap;
		}

		.photo-qa-section-text.strong {
			color: #284b3e;
			font-weight: 700;
		}

		.photo-qa-points {
			display: flex;
			flex-wrap: wrap;
			gap: 9rpx;
			margin: 17rpx 22rpx 0;
		}

		.photo-qa-point {
			padding: 7rpx 13rpx;
			border: 1rpx solid rgba(91, 110, 191, .09);
			border-radius: 999rpx;
			background: #edf0fb;
			color: #6673aa;
			font-size: 20rpx;
			font-weight: 700;
		}

		.photo-qa-foot {
			display: flex;
			align-items: center;
			justify-content: space-between;
			margin-top: 19rpx;
			padding: 16rpx 22rpx 18rpx;
			border-top: 1rpx solid rgba(76, 91, 123, .07);
			color: #8d97aa;
			font-size: 20rpx;
			font-weight: 700;
		}

		.artifact-row {
			margin-top: 18rpx;
		}

		.artifact-label {
			display: block;
			margin-bottom: 7rpx;
			color: #8590a6;
			font-size: 20rpx;
			font-weight: 600;
			letter-spacing: 1rpx;
		}

		.artifact-value {
			display: block;
			color: #25324c;
			font-size: 26rpx;
			line-height: 1.6;
			font-weight: 600;
		}

		.artifact-date-range {
			white-space: nowrap;
		}

		.artifact-grid {
			display: grid;
			grid-template-columns: repeat(2, minmax(0, 1fr));
			gap: 12rpx;
			margin-top: 18rpx;
		}

		.artifact-mini {
			padding: 18rpx;
			border: 1rpx solid rgba(76, 91, 123, .09);
			border-radius: 18rpx;
			background: linear-gradient(165deg, #ffffff 0%, #fbfcff 100%);
			box-shadow: 0 4rpx 14rpx rgba(47, 67, 108, .04);
			color: #25324c;
			font-size: 24rpx;
			font-weight: 600;
		}

		.artifact-provenance {
			display: inline-block;
			margin-top: 10rpx;
			padding: 4rpx 14rpx;
			border-radius: 999rpx;
			background: rgba(133, 144, 166, .12);
			color: #7c87a0;
			font-size: 18rpx;
			font-weight: 600;
			letter-spacing: .5rpx;
		}

		.path-preview-list {
			margin-top: 18rpx;
			border-left: 4rpx solid #cbd4e5;
		}

		.daily-segment-overview {
			display: grid;
			grid-template-columns: repeat(2, minmax(0, 1fr));
			gap: 12rpx;
			margin-top: 20rpx;
		}

		.daily-segment-card {
			position: relative;
			display: flex;
			align-items: flex-start;
			gap: 12rpx;
			min-width: 0;
			padding: 17rpx 16rpx;
			border: 1rpx solid rgba(113, 126, 151, .1);
			border-radius: 20rpx;
			background: linear-gradient(145deg, #f6f7fa, #f1f4f7);
		}

		.daily-segment-card.replanned {
			border-color: rgba(91, 111, 207, .14);
			background: linear-gradient(145deg, rgba(238, 241, 255, .96), rgba(234, 248, 247, .94));
			box-shadow: 0 9rpx 22rpx rgba(72, 92, 156, .08);
		}

		.daily-segment-symbol {
			width: 37rpx;
			height: 37rpx;
			flex: 0 0 37rpx;
			display: flex;
			align-items: center;
			justify-content: center;
			border-radius: 12rpx;
			background: #e5e9ef;
		}

		.daily-segment-card.replanned .daily-segment-symbol {
			background: linear-gradient(135deg, #6878d8, #4eb8af);
			box-shadow: 0 6rpx 14rpx rgba(82, 109, 190, .2);
		}

		.daily-segment-copy,
		.daily-segment-kicker,
		.daily-segment-title,
		.daily-segment-period {
			display: block;
		}

		.daily-segment-copy {
			min-width: 0;
		}

		.daily-segment-kicker {
			color: #8a94a5;
			font-size: 20rpx;
			font-weight: 700;
		}

		.daily-segment-title {
			margin-top: 3rpx;
			color: #465064;
			font-size: 22rpx;
			font-weight: 700;
			line-height: 1.32;
		}

		.daily-segment-card.replanned .daily-segment-title {
			color: #34487c;
		}

		.daily-segment-period {
			margin-top: 5rpx;
			overflow: hidden;
			color: #8a93a3;
			font-size: 16rpx;
			text-overflow: ellipsis;
			white-space: nowrap;
		}

		.path-preview-list.segmented {
			padding: 4rpx 0 2rpx;
			border-left: 0;
		}

		.daily-plan-segment + .daily-plan-segment {
			margin-top: 17rpx;
		}

		.daily-plan-segment-head {
			display: flex;
			align-items: center;
			gap: 11rpx;
			margin: 0 2rpx 9rpx;
		}

		.daily-plan-segment-mark {
			width: 8rpx;
			height: 30rpx;
			border-radius: 999rpx;
			background: #cbd2de;
		}

		.daily-plan-segment.replanned .daily-plan-segment-mark {
			background: linear-gradient(180deg, #7180df, #4db8ae);
			box-shadow: 0 4rpx 10rpx rgba(89, 113, 194, .18);
		}

		.daily-plan-segment-heading {
			flex: 1;
			display: flex;
			align-items: center;
			justify-content: space-between;
			gap: 12rpx;
			color: #6f7a8e;
			font-size: 20rpx;
			font-weight: 700;
		}

		.daily-plan-segment.replanned .daily-plan-segment-heading {
			color: #5267bd;
		}

		.path-preview-item {
			display: flex;
			gap: 14rpx;
			padding: 12rpx 0 12rpx 18rpx;
		}

		.path-preview-list.segmented .path-preview-item {
			margin-bottom: 9rpx;
			padding: 16rpx 17rpx;
			border: 1rpx solid rgba(114, 127, 151, .08);
			border-radius: 16rpx;
			background: rgba(246, 247, 249, .88);
		}

		.path-preview-list.segmented .path-preview-item.replanned {
			border-color: rgba(90, 112, 205, .12);
			background: linear-gradient(135deg, rgba(242, 244, 255, .92), rgba(239, 249, 248, .9));
		}

		.path-preview-date-wrap {
			width: 130rpx;
			flex-shrink: 0;
		}

		.path-preview-date {
			display: block;
			color: #8a93a3;
			font-size: 20rpx;
			font-weight: 700;
		}

		.path-preview-status {
			display: inline-flex;
			margin-top: 7rpx;
			padding: 4rpx 9rpx;
			border-radius: 999rpx;
			background: #e7eaf0;
			color: #7b8596;
			font-size: 16rpx;
			font-weight: 700;
		}

		.path-preview-item.replanned .path-preview-status {
			background: linear-gradient(135deg, rgba(106, 120, 216, .13), rgba(77, 183, 173, .14));
			color: #5267bd;
		}

		.path-preview-copy {
			flex: 1;
			min-width: 0;
		}

		.path-preview-title,
		.path-preview-target {
			display: block;
		}

		.path-preview-title {
			font-size: 22rpx;
			font-weight: 700;
		}

		.path-preview-target {
			margin-top: 4rpx;
			color: #7c8594;
			font-size: 20rpx;
			line-height: 1.4;
		}

		.artifact-actions {
			display: flex;
			gap: 14rpx;
			margin-top: 26rpx;
		}

		.artifact-action {
			flex: 1;
			padding: 16rpx 12rpx;
			border-radius: 18rpx;
			background: linear-gradient(135deg, #6678d9 0%, #53b9b1 100%);
			color: #fff;
			box-shadow: 0 10rpx 24rpx rgba(85, 112, 190, 0.22);
			text-align: center;
			font-size: 24rpx;
			font-weight: 700;
			letter-spacing: .5rpx;
			white-space: nowrap;
		}

		.artifact-action.secondary {
			background: #ffffff;
			color: #465063;
			border: 1rpx solid rgba(76, 91, 123, .18);
			box-shadow: none;
		}

		.artifact-action.disabled {
			background: #e8edf3;
			color: #8490a1;
			box-shadow: none;
		}

		&.msg-left {
			justify-content: flex-start;

			.bubble {
				background-color: #ffffff;
				border-top-left-radius: 4rpx;
				color: #1a1a1a;
				box-shadow: 0 4rpx 20rpx rgba(0, 0, 0, 0.05);
			}
		}

		&.msg-right {
			justify-content: flex-end;

			.bubble {
				background: linear-gradient(135deg, #e8ecfb 0%, #e1f1f0 100%);
				border: 1rpx solid rgba(102, 120, 217, 0.12);
				border-top-right-radius: 4rpx;
				color: #29354d;
				box-shadow: 0 6rpx 22rpx rgba(69, 91, 135, 0.1);
			}

			.bubble.photo-image-bubble {
				padding: 8rpx;
				background: linear-gradient(135deg, #e8ecfb 0%, #e1f1f0 100%);
			}

			.bubble.photo-result-bubble {
				padding: 0;
				border-radius: 0;
				background: transparent;
				box-shadow: none;
			}
		}
	}

	.task-picker-mask {
		position: fixed;
		inset: 0;
		z-index: 100;
		background: rgba(25, 34, 46, 0.38);
		backdrop-filter: blur(5rpx);
		-webkit-backdrop-filter: blur(5rpx);
		animation: task-mask-in 0.2s ease-out;
	}

	@keyframes streaming-cursor-blink {
		0%, 45% { opacity: 1; }
		46%, 100% { opacity: 0; }
	}

	.task-picker-panel {
		position: absolute;
		left: 0;
		right: 0;
		bottom: 0;
		max-height: 76vh;
		box-sizing: border-box;
		padding: 18rpx 28rpx calc(34rpx + env(safe-area-inset-bottom));
		border: 1rpx solid rgba(82, 105, 137, 0.08);
		border-bottom: 0;
		border-radius: 36rpx 36rpx 0 0;
		background:
			radial-gradient(circle at 8% 0%, rgba(93, 165, 191, 0.1), transparent 28%),
			linear-gradient(180deg, #fbfcfe 0%, #f4f7fa 100%);
		box-shadow: 0 -18rpx 56rpx rgba(34, 48, 67, 0.13);
		animation: task-sheet-in 0.24s cubic-bezier(0.22, 0.75, 0.25, 1);
	}

	.task-picker-handle {
		width: 70rpx;
		height: 7rpx;
		margin: 0 auto 22rpx;
		border-radius: 999rpx;
		background: #d2d9e2;
	}

	.task-picker-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 20rpx;
		margin: 0 4rpx 28rpx;
	}

	.task-picker-heading {
		display: flex;
		align-items: center;
		gap: 18rpx;
		min-width: 0;
		flex: 1;
	}

	.task-picker-heading-icon {
		width: 70rpx;
		height: 70rpx;
		border-radius: 20rpx;
		background: linear-gradient(145deg, #e8f3f4, #e9eefb);
		box-shadow: inset 0 0 0 1rpx rgba(74, 111, 170, 0.07);
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.task-picker-heading-copy {
		min-width: 0;
		flex: 1;
	}

	.task-picker-title-row {
		display: flex;
		align-items: center;
		gap: 12rpx;
	}

	.task-picker-count {
		min-width: 34rpx;
		height: 34rpx;
		padding: 0 9rpx;
		border-radius: 999rpx;
		background: #e8eef7;
		color: #57719b;
		font-size: 20rpx;
		font-weight: 700;
		line-height: 34rpx;
		text-align: center;
		box-sizing: border-box;
	}

	.task-picker-title,
	.task-picker-sub {
		display: block;
	}

	.task-picker-title {
		font-size: 32rpx;
		font-weight: 700;
		color: #202a36;
		letter-spacing: 0.5rpx;
	}

	.task-picker-sub {
		margin-top: 7rpx;
		font-size: 22rpx;
		line-height: 1.4;
		color: #8490a1;
	}

	.task-picker-close {
		width: 64rpx;
		height: 64rpx;
		border: 1rpx solid rgba(81, 101, 130, 0.08);
		border-radius: 20rpx;
		background: rgba(255, 255, 255, 0.72);
		box-shadow: 0 7rpx 20rpx rgba(44, 59, 80, 0.05);
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		transition: transform 0.18s ease, background 0.18s ease;
	}

	.task-picker-close:active,
	.task-picker-close--pressed {
		transform: scale(0.92);
		background: rgba(237, 241, 246, 0.9);
	}

	.task-picker-scroll {
		max-height: 570rpx;
	}

	.task-option-grid {
		display: flex;
		flex-direction: column;
		gap: 14rpx;
		padding: 2rpx 2rpx 6rpx;
	}

	.task-option {
		display: flex;
		align-items: center;
		gap: 17rpx;
		min-width: 0;
		padding: 19rpx 16rpx 19rpx 19rpx;
		border: 1rpx solid rgba(70, 94, 126, 0.075);
		border-radius: 24rpx;
		background: rgba(255, 255, 255, 0.84);
		box-shadow: 0 10rpx 28rpx rgba(42, 58, 79, 0.055);
		transition: transform 0.18s ease, background 0.18s ease, box-shadow 0.18s ease;
	}

	.task-option:active,
	.task-option--pressed {
		transform: scale(0.985);
		background: rgba(246, 250, 252, 0.96);
		box-shadow: 0 6rpx 18rpx rgba(42, 58, 79, 0.045);
	}

	.task-option-icon {
		width: 76rpx;
		height: 76rpx;
		border-radius: 20rpx;
		background: linear-gradient(145deg, #e9f6f3, #e8eefb);
		display: flex;
		align-items: center;
		justify-content: center;
		box-shadow: inset 0 0 0 1rpx rgba(66, 112, 168, 0.07);
		flex-shrink: 0;
	}

	.task-option-copy {
		min-width: 0;
		flex: 1;
	}

	.task-option-top {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 12rpx;
	}

	.task-option-title {
		min-width: 0;
		flex: 1;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
		font-size: 28rpx;
		font-weight: 700;
		color: #283443;
	}

	.task-option-meta {
		display: flex;
		align-items: center;
		gap: 7rpx;
		margin-top: 10rpx;
		font-size: 20rpx;
		color: #919bab;
	}

	.task-option-state {
		display: flex;
		align-items: center;
		gap: 7rpx;
		padding: 6rpx 10rpx;
		border-radius: 999rpx;
		background: #edf7f3;
		color: #458276;
		font-size: 20rpx;
		font-weight: 700;
		white-space: nowrap;
		flex-shrink: 0;
	}

	.task-state-dot {
		width: 8rpx;
		height: 8rpx;
		border-radius: 50%;
		background: #54aa96;
		box-shadow: 0 0 0 4rpx rgba(84, 170, 150, 0.1);
	}

	.task-option-arrow {
		width: 50rpx;
		height: 50rpx;
		border-radius: 20rpx;
		background: #f1f4f7;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.task-picker-empty {
		padding: 54rpx 20rpx 58rpx;
		display: flex;
		flex-direction: column;
		align-items: center;
		text-align: center;
	}

	.task-picker-empty-icon {
		width: 92rpx;
		height: 92rpx;
		margin-bottom: 20rpx;
		border-radius: 29rpx;
		background: linear-gradient(145deg, #eaf3f5, #edf0f8);
		display: flex;
		align-items: center;
		justify-content: center;
	}

	.task-picker-empty-title {
		font-size: 26rpx;
		font-weight: 700;
		color: #435064;
	}

	.task-picker-empty-desc {
		margin-top: 9rpx;
		font-size: 22rpx;
		color: #929cab;
	}

	.task-picker-retry {
		margin-top: 20rpx;
		padding: 12rpx 32rpx;
		border-radius: 999rpx;
		background: #4774bd;
		color: #ffffff;
		font-size: 24rpx;
		font-weight: 600;
		cursor: pointer;
	}

	.task-picker-warn {
		display: flex;
		align-items: center;
		justify-content: space-between;
		padding: 14rpx 20rpx;
		border-radius: 16rpx;
		background: #fff7e6;
		border: 1rpx solid #f1d8a7;
		font-size: 22rpx;
		color: #9a6500;
	}

	.task-picker-warn-retry {
		color: #4774bd;
		font-weight: 600;
		margin-left: 16rpx;
		cursor: pointer;
	}

	@keyframes task-mask-in {
		from { opacity: 0; }
		to { opacity: 1; }
	}

	@keyframes task-sheet-in {
		from { transform: translateY(36rpx); opacity: 0.6; }
		to { transform: translateY(0); opacity: 1; }
	}

	.date-picker-mask {
		position: fixed;
		inset: 0;
		z-index: 120;
		display: flex;
		align-items: center;
		justify-content: center;
		box-sizing: border-box;
		padding: 44rpx;
		background: rgba(34, 45, 65, 0.3);
		backdrop-filter: blur(8rpx);
		-webkit-backdrop-filter: blur(8rpx);
		animation: date-mask-in 0.22s ease-out;
	}

	.date-picker-panel {
		position: relative;
		width: 100%;
		max-width: 660rpx;
		max-height: calc(100vh - 88rpx);
		overflow: hidden;
		box-sizing: border-box;
		padding: 30rpx;
		border: 1rpx solid rgba(102, 120, 217, 0.1);
		border-radius: 36rpx;
		background:
			radial-gradient(circle at 5% 0%, rgba(112, 126, 218, 0.12), transparent 30%),
			radial-gradient(circle at 98% 16%, rgba(83, 185, 177, 0.1), transparent 28%),
			linear-gradient(155deg, rgba(255, 255, 255, 0.98), rgba(247, 249, 253, 0.98));
		box-shadow: 0 32rpx 90rpx rgba(31, 43, 67, 0.24);
		animation: date-dialog-in 0.28s cubic-bezier(0.2, 0.9, 0.3, 1.08);
	}

	.date-picker-glow {
		position: absolute;
		width: 180rpx;
		height: 180rpx;
		border-radius: 50%;
		filter: blur(8rpx);
		pointer-events: none;
	}

	.date-picker-glow.glow-left {
		left: -92rpx;
		top: -104rpx;
		background: rgba(114, 130, 223, 0.12);
	}

	.date-picker-glow.glow-right {
		right: -104rpx;
		top: 148rpx;
		background: rgba(83, 185, 177, 0.1);
	}

	.date-picker-head {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		gap: 18rpx;
		margin-bottom: 22rpx;
	}

	.date-picker-brand-icon {
		width: 64rpx;
		height: 64rpx;
		border-radius: 20rpx;
		background: linear-gradient(145deg, #7282df, #5666cb 58%, #3da6ae);
		display: flex;
		align-items: center;
		justify-content: center;
		box-shadow: 0 10rpx 24rpx rgba(82, 102, 190, 0.24);
		flex-shrink: 0;
	}

	.date-picker-title-wrap {
		flex: 1;
		min-width: 0;
	}

	.date-picker-title,
	.date-picker-sub {
		display: block;
	}

	.date-picker-title {
		font-size: 32rpx;
		font-weight: 700;
		color: #25324a;
		letter-spacing: 1rpx;
	}

	.date-picker-sub {
		margin-top: 6rpx;
		overflow: hidden;
		color: #8893a7;
		font-size: 20rpx;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.date-picker-close {
		width: 58rpx;
		height: 58rpx;
		border: 1rpx solid rgba(93, 108, 132, 0.08);
		border-radius: 20rpx;
		background: rgba(238, 241, 247, 0.82);
		display: flex;
		align-items: center;
		justify-content: center;
		transition: transform 0.18s ease, background 0.18s ease;
		flex-shrink: 0;
	}

	.date-picker-close:active,
	.date-picker-close--pressed {
		transform: scale(0.92) rotate(4deg);
		background: rgba(226, 231, 241, 0.95);
	}

	.date-range-preview {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		gap: 18rpx;
		margin-bottom: 20rpx;
		padding: 19rpx 22rpx;
		border: 1rpx solid rgba(102, 120, 217, 0.1);
		border-radius: 24rpx;
		background: linear-gradient(135deg, rgba(238, 240, 255, 0.92), rgba(232, 248, 245, 0.88));
		box-shadow: inset 0 1rpx 0 rgba(255, 255, 255, 0.86);
	}

	.date-range-value {
		display: flex;
		flex: 1;
		flex-direction: column;
		gap: 5rpx;
		min-width: 0;
		color: #34425e;
		font-size: 26rpx;
		font-weight: 700;
	}

	.date-range-value.end {
		align-items: flex-end;
	}

	.date-range-caption {
		color: #8b96ab;
		font-size: 20rpx;
		font-weight: 700;
	}

	.date-range-arrow {
		display: flex;
		align-items: center;
		width: 62rpx;
	}

	.date-range-line {
		width: 40rpx;
		height: 2rpx;
		background: linear-gradient(90deg, rgba(113, 128, 201, 0.18), #7180c9);
	}

	.date-picker-block {
		position: relative;
		z-index: 1;
		margin-top: 16rpx;
		padding: 20rpx 20rpx 10rpx;
		border: 1rpx solid rgba(73, 91, 120, 0.075);
		border-radius: 24rpx;
		background: rgba(255, 255, 255, 0.86);
		box-shadow: 0 8rpx 26rpx rgba(45, 59, 81, 0.055);
	}

	.date-picker-label-row {
		display: flex;
		align-items: center;
		gap: 10rpx;
		min-height: 36rpx;
	}

	.date-picker-step {
		width: 32rpx;
		height: 32rpx;
		border-radius: 12rpx;
		background: #e9ecff;
		color: #6272c9;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 20rpx;
		font-weight: 700;
	}

	.date-picker-step.end {
		background: #e5f5f1;
		color: #45968c;
	}

	.date-picker-label {
		font-size: 22rpx;
		font-weight: 700;
		color: #3d4960;
	}

	.date-picker-hint {
		margin-left: auto;
		color: #98a2b3;
		font-size: 20rpx;
	}

	.date-picker-view {
		width: 100%;
		height: 232rpx;
		margin-top: 4rpx;
		-webkit-mask-image: linear-gradient(to bottom, transparent 0%, #000 24%, #000 76%, transparent 100%);
		mask-image: linear-gradient(to bottom, transparent 0%, #000 24%, #000 76%, transparent 100%);
	}

	.date-picker-item {
		height: 68rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		color: #2e3a51;
		font-size: 26rpx;
		font-weight: 700;
	}

	.date-picker-tip {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 8rpx;
		margin-top: 18rpx;
		color: #8490a4;
		font-size: 20rpx;
	}

	.date-picker-confirm {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 14rpx;
		height: 84rpx;
		margin-top: 22rpx;
		border-radius: 24rpx;
		background: linear-gradient(135deg, #6678d9 0%, #6670c6 52%, #49a9a5 100%);
		color: #ffffff;
		font-size: 26rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
		box-shadow: 0 14rpx 30rpx rgba(83, 105, 188, 0.26);
		transition: transform 0.18s ease, box-shadow 0.18s ease;
	}

	.date-picker-confirm:active,
	.date-picker-confirm--pressed {
		transform: scale(0.985);
		box-shadow: 0 8rpx 20rpx rgba(83, 105, 188, 0.2);
	}

	.date-picker-confirm-icon {
		width: 38rpx;
		height: 38rpx;
		border-radius: 16rpx;
		background: rgba(255, 255, 255, 0.16);
		display: flex;
		align-items: center;
		justify-content: center;
	}

	@keyframes date-mask-in {
		from { opacity: 0; }
		to { opacity: 1; }
	}

	@keyframes date-dialog-in {
		from { opacity: 0; transform: translateY(20rpx) scale(0.94); }
		to { opacity: 1; transform: translateY(0) scale(1); }
	}

	/* ================= 画像更新后的智能联动面板 ================= */
	.adaptation-mask {
		position: fixed;
		inset: 0;
		z-index: 2147482000;
		display: flex;
		align-items: flex-end;
		justify-content: center;
		box-sizing: border-box;
		padding-top: calc(48rpx + env(safe-area-inset-top));
		background:
			radial-gradient(circle at 18% 18%, rgba(111, 128, 224, .18), transparent 38%),
			rgba(18, 25, 43, .52);
		backdrop-filter: blur(16rpx);
		animation: adaptation-mask-in .24s ease both;
	}

	.adaptation-sheet {
		position: relative;
		width: 100%;
		max-width: 760rpx;
		height: 940rpx;
		max-height: calc(100vh - 64rpx - env(safe-area-inset-top));
		display: flex;
		flex-direction: column;
		box-sizing: border-box;
		overflow: hidden;
		border: 1rpx solid rgba(255, 255, 255, .88);
		border-bottom: 0;
		border-radius: 36rpx 36rpx 0 0;
		background:
			linear-gradient(155deg, rgba(248, 250, 255, .99), rgba(244, 248, 252, .99) 58%, rgba(249, 252, 252, .99));
		box-shadow: 0 -30rpx 90rpx rgba(19, 30, 60, .23);
		animation: adaptation-sheet-in .32s cubic-bezier(.2, .82, .2, 1) both;
	}

	.adaptation-aurora {
		position: absolute;
		z-index: 0;
		border-radius: 50%;
		filter: blur(4rpx);
		pointer-events: none;
	}

	.aurora-one {
		top: -190rpx;
		right: -120rpx;
		width: 470rpx;
		height: 390rpx;
		background: radial-gradient(circle, rgba(108, 102, 224, .22), rgba(116, 159, 230, .08) 55%, transparent 72%);
	}

	.aurora-two {
		top: 220rpx;
		left: -220rpx;
		width: 430rpx;
		height: 430rpx;
		background: radial-gradient(circle, rgba(68, 199, 185, .15), transparent 70%);
	}

	.adaptation-handle {
		position: relative;
		z-index: 3;
		width: 70rpx;
		height: 8rpx;
		margin: 17rpx auto 4rpx;
		border-radius: 999rpx;
		background: rgba(74, 86, 112, .16);
		flex-shrink: 0;
	}

	.adaptation-scroll {
		position: relative;
		z-index: 2;
		height: 0;
		min-height: 0;
		flex: 1;
	}

	.adaptation-content {
		padding: 28rpx 36rpx 30rpx;
		box-sizing: border-box;
	}

	.adaptation-head {
		display: flex;
		align-items: center;
		gap: 20rpx;
	}

	.adaptation-symbol {
		position: relative;
		width: 82rpx;
		height: 82rpx;
		flex: 0 0 82rpx;
	}

	.adaptation-symbol-core {
		position: absolute;
		inset: 0;
		display: flex;
		align-items: center;
		justify-content: center;
		border: 1rpx solid rgba(255, 255, 255, .7);
		border-radius: 24rpx;
		background: linear-gradient(145deg, #7282df, #5666cb 58%, #3da6ae);
		box-shadow: 0 16rpx 34rpx rgba(76, 91, 190, .28), inset 0 2rpx 0 rgba(255, 255, 255, .3);
	}

	.adaptation-spark {
		position: absolute;
		border-radius: 50%;
		background: #77d5cf;
		box-shadow: 0 0 0 5rpx rgba(119, 213, 207, .13);
	}

	.spark-one {
		top: -7rpx;
		right: -8rpx;
		width: 12rpx;
		height: 12rpx;
	}

	.spark-two {
		bottom: 1rpx;
		left: -5rpx;
		width: 8rpx;
		height: 8rpx;
		background: #9a94ea;
		box-shadow: 0 0 0 5rpx rgba(154, 148, 234, .12);
	}

	.adaptation-head-copy {
		min-width: 0;
		flex: 1;
	}

	.adaptation-eyebrow,
	.adaptation-title,
	.adaptation-summary,
	.adaptation-section-title,
	.adaptation-action-kicker,
	.adaptation-action-title,
	.adaptation-action-desc,
	.adaptation-safety-title,
	.adaptation-safety-desc {
		display: block;
	}

	.adaptation-eyebrow {
		color: #6574c9;
		font-size: 22rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
	}

	.adaptation-title {
		margin-top: 7rpx;
		color: #17213a;
		font-size: 36rpx;
		font-weight: 700;
		line-height: 1.28;
		letter-spacing: -.5rpx;
	}

	.adaptation-impact {
		align-self: flex-start;
		flex-shrink: 0;
		padding: 9rpx 15rpx;
		border: 1rpx solid rgba(97, 110, 204, .13);
		border-radius: 999rpx;
		background: rgba(238, 240, 255, .84);
		color: #5968bd;
		font-size: 20rpx;
		font-weight: 700;
		white-space: nowrap;
	}

	.adaptation-impact.level-daily_plan {
		border-color: rgba(38, 153, 142, .13);
		background: rgba(231, 248, 244, .88);
		color: #218f82;
	}

	.adaptation-impact.level-none {
		border-color: rgba(42, 157, 116, .14);
		background: rgba(232, 248, 240, .9);
		color: #258c68;
	}

	.adaptation-summary {
		margin-top: 26rpx;
		padding: 22rpx 24rpx;
		border: 1rpx solid rgba(115, 128, 172, .1);
		border-radius: 24rpx;
		background: rgba(255, 255, 255, .65);
		color: #566177;
		font-size: 26rpx;
		line-height: 1.65;
		box-shadow: inset 0 1rpx 0 rgba(255, 255, 255, .9);
	}

	.adaptation-change-block {
		margin-top: 28rpx;
	}

	.adaptation-section-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 20rpx;
	}

	.adaptation-section-title {
		color: #27324a;
		font-size: 24rpx;
		font-weight: 700;
	}

	.adaptation-section-count {
		color: #8b95a8;
		font-size: 20rpx;
		font-weight: 700;
	}

	.adaptation-chips {
		display: flex;
		flex-wrap: wrap;
		gap: 12rpx;
		margin-top: 16rpx;
	}

	.adaptation-chip {
		display: flex;
		align-items: center;
		gap: 10rpx;
		padding: 11rpx 17rpx;
		border: 1rpx solid rgba(97, 113, 199, .12);
		border-radius: 999rpx;
		background: linear-gradient(135deg, rgba(238, 240, 255, .9), rgba(235, 248, 248, .85));
		color: #59647f;
		font-size: 22rpx;
		font-weight: 700;
	}

	.adaptation-chip-dot {
		width: 9rpx;
		height: 9rpx;
		border-radius: 50%;
		background: linear-gradient(135deg, #7579db, #53b9b1);
		box-shadow: 0 0 0 5rpx rgba(103, 120, 211, .08);
	}

	.adaptation-action-card {
		position: relative;
		display: flex;
		align-items: flex-start;
		gap: 18rpx;
		margin-top: 28rpx;
		padding: 25rpx 24rpx;
		overflow: hidden;
		border: 1rpx solid rgba(106, 115, 211, .16);
		border-radius: 28rpx;
		background:
			linear-gradient(135deg, rgba(240, 241, 255, .96), rgba(241, 249, 250, .95));
		box-shadow: 0 15rpx 38rpx rgba(64, 76, 143, .08);
	}

	.adaptation-action-card::after {
		position: absolute;
		content: '';
		right: -54rpx;
		bottom: -72rpx;
		width: 180rpx;
		height: 180rpx;
		border: 28rpx solid rgba(92, 126, 211, .05);
		border-radius: 50%;
	}

	.adaptation-action-icon {
		position: relative;
		z-index: 1;
		width: 72rpx;
		height: 72rpx;
		flex: 0 0 72rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		border: 1rpx solid rgba(255, 255, 255, .9);
		border-radius: 20rpx;
		background: rgba(255, 255, 255, .76);
		box-shadow: 0 9rpx 22rpx rgba(67, 79, 154, .1);
	}

	.adaptation-action-copy {
		position: relative;
		z-index: 1;
		min-width: 0;
		flex: 1;
	}

	.adaptation-action-kicker {
		color: #737fc7;
		font-size: 20rpx;
		font-weight: 700;
	}

	.adaptation-action-title {
		margin-top: 5rpx;
		padding-right: 68rpx;
		color: #252f49;
		font-size: 26rpx;
		font-weight: 700;
		line-height: 1.4;
	}

	.adaptation-action-desc {
		margin-top: 8rpx;
		color: #748096;
		font-size: 22rpx;
		line-height: 1.55;
	}

	.adaptation-action-badge {
		position: absolute;
		z-index: 2;
		top: 24rpx;
		right: 22rpx;
		padding: 6rpx 12rpx;
		border-radius: 999rpx;
		background: linear-gradient(135deg, #6678d9, #6670c6);
		color: #fff;
		font-size: 20rpx;
		font-weight: 700;
		box-shadow: 0 7rpx 16rpx rgba(70, 82, 173, .18);
	}

	.adaptation-safety {
		display: flex;
		align-items: flex-start;
		gap: 15rpx;
		margin-top: 22rpx;
		padding: 19rpx 21rpx;
		border: 1rpx solid rgba(42, 157, 121, .12);
		border-radius: 20rpx;
		background: rgba(235, 249, 244, .7);
	}

	.adaptation-safety-icon {
		width: 38rpx;
		height: 38rpx;
		flex: 0 0 38rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		border-radius: 12rpx;
		background: rgba(255, 255, 255, .82);
		box-shadow: 0 6rpx 14rpx rgba(40, 139, 106, .09);
	}

	.adaptation-safety-copy {
		min-width: 0;
		flex: 1;
	}

	.adaptation-safety-title {
		color: #287e66;
		font-size: 22rpx;
		font-weight: 700;
	}

	.adaptation-safety-desc {
		margin-top: 5rpx;
		color: #689082;
		font-size: 20rpx;
		line-height: 1.5;
	}

	.adaptation-actions {
		position: relative;
		z-index: 3;
		display: flex;
		gap: 15rpx;
		padding: 20rpx 30rpx calc(22rpx + env(safe-area-inset-bottom));
		border-top: 1rpx solid rgba(111, 122, 154, .09);
		background: rgba(248, 250, 253, .92);
		backdrop-filter: blur(16rpx);
		box-shadow: 0 -12rpx 32rpx rgba(30, 43, 76, .05);
		flex-shrink: 0;
	}

	.adaptation-actions.single .adaptation-button {
		flex-basis: 100%;
	}

	.adaptation-button {
		height: 88rpx;
		flex: 1;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 11rpx;
		border-radius: 24rpx;
		font-size: 26rpx;
		font-weight: 700;
		transition: transform .16s ease, opacity .16s ease;
	}

	.adaptation-button:active {
		transform: scale(.975);
	}

	.adaptation-button.secondary {
		max-width: 200rpx;
		background: rgba(231, 235, 243, .88);
		color: #697489;
	}

	.adaptation-button.primary {
		background: linear-gradient(135deg, #6679dc, #5968c9 55%, #3e99a3);
		color: #fff;
		box-shadow: 0 15rpx 32rpx rgba(75, 88, 186, .25), inset 0 2rpx 0 rgba(255, 255, 255, .2);
	}

	.adaptation-button.disabled {
		opacity: .64;
		pointer-events: none;
	}

	.adaptation-button-loader {
		width: 24rpx;
		height: 24rpx;
		box-sizing: border-box;
		border: 3rpx solid rgba(255, 255, 255, .38);
		border-top-color: #fff;
		border-radius: 50%;
		animation: adaptation-loader-spin .75s linear infinite;
	}

	@keyframes adaptation-mask-in {
		from { opacity: 0; }
	}

	@keyframes adaptation-sheet-in {
		from { opacity: 0; transform: translateY(42rpx) scale(.985); }
	}

	@keyframes adaptation-loader-spin {
		to { transform: rotate(360deg); }
	}

	@media screen and (max-width: 360px) {
		.adaptation-content {
			padding-right: 26rpx;
			padding-left: 26rpx;
		}

		.adaptation-head {
			gap: 15rpx;
		}

		.adaptation-symbol {
			width: 70rpx;
			height: 70rpx;
			flex-basis: 70rpx;
		}

		.adaptation-title {
			font-size: 30rpx;
		}

		.adaptation-impact {
			padding-right: 11rpx;
			padding-left: 11rpx;
			font-size: 20rpx;
		}

		.adaptation-actions {
			padding-right: 22rpx;
			padding-left: 22rpx;
		}

		.adaptation-button.secondary {
			max-width: 170rpx;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.adaptation-mask,
		.adaptation-sheet,
		.adaptation-button-loader {
			animation: none;
		}
	}

.qa-badges, .native-task-actions {
	display: flex;
	align-items: center;
	gap: 6px 10px;
	flex-wrap: wrap;
	font-size: 12px;
}
.qa-badges { margin-bottom: 6px; }
.qa-source, .qa-status {
	border-radius: 8px;
	padding: 3px 8px;
	line-height: 1.4;
}
.qa-source { background: #e8f3ee; color: #245947; }
.qa-status { background: #f8eee4; color: #764323; }
.native-task-actions { padding: 0 8px 6px; color: #52617a; }
.native-task-actions button {
	margin: 0;
	padding: 0 10px;
	font-size: 12px;
	line-height: 2.3;
	color: #374580;
	background: #edf0fa;
}
.native-task-actions button::after { border: 0; }
.citation-copy, .citation-source-title, .citation-excerpt { overflow-wrap: anywhere; }

/* 电脑与平板：消息列与输入栏收敛到居中内容列，吸顶栏与底栏背景保持通栏 */
.chat-header, .chat-scroll-area, .bottom-input-wrapper { @include a3-desktop-inset(880px); }
.latest-message-button { @media (min-width: 768px) { right: calc((100% - 880px) / 2 + 40rpx); } }
</style>

<style scoped>
.related-tasks-notice{padding:18rpx 20rpx;margin:12rpx 0;background:#eef2fa;border-radius:20rpx;font-size:24rpx;color:#455671;max-height:240px;overflow:auto}.related-tasks-notice button{display:inline-flex;font-size:22rpx;margin:8rpx;padding:0 16rpx}.answer-reopen{font-size:24rpx;color:#536b9d}
.profile-skip-button{display:flex;width:fit-content;align-items:center;justify-content:center;min-height:44px;margin:16rpx 0 0;padding:0 18px;border:1px solid #dbe3f4;border-radius:12px;background:#eef2fa;color:#455d8b;font-size:26rpx;line-height:1.4}.profile-skip-button::after{border:none}.profile-skip-button--pressed{background:#dde6f7;transform:scale(.98)}.profile-skip-button[disabled]{opacity:.55}
.artifact-legacy-hint{display:block;margin-top:8rpx;font-size:22rpx;color:#8794ab;line-height:1.5}
.active-run-conflict-banner{margin:0 8px 10px;padding:18rpx 20rpx;border-radius:18rpx;background:#fff5f2;border:1px solid #f2cfc6;color:#6c342b;display:flex;flex-direction:column;gap:12rpx}
.conflict-head{display:flex;align-items:center;justify-content:space-between;gap:12rpx}
.conflict-title{font-size:25rpx;font-weight:700;color:#9d382a}
.conflict-dismiss{font-size:22rpx;color:#8c5a52;cursor:pointer}
.conflict-desc{font-size:23rpx;line-height:1.5;color:#6c342b}
.conflict-runs{display:flex;flex-direction:column;gap:10rpx}
.conflict-run-item{display:flex;align-items:center;justify-content:space-between;gap:14rpx;padding:12rpx 14rpx;border-radius:14rpx;background:#ffffff;border:1px solid #f1d9d2}
.conflict-run-copy{flex:1;min-width:0;display:flex;flex-direction:column;gap:4rpx}
.conflict-run-title{font-size:24rpx;font-weight:600;color:#2b3850;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.conflict-run-status{font-size:21rpx;color:#8d6c65}
.conflict-cancel-btn{flex-shrink:0;margin:0;min-height:32px;padding:4rpx 18rpx;border-radius:12rpx;background:#fae4df;color:#9d382a;font-size:22rpx;font-weight:600;line-height:2.1}
.conflict-cancel-btn::after{border:0}
.conflict-cancel-btn[disabled]{opacity:.55}
.quick-entry-pills{display:flex;flex-wrap:wrap;justify-content:center;gap:14rpx;margin-top:34rpx;padding:0 24rpx}
.quick-entry-pill{padding:12rpx 24rpx;border-radius:999rpx;background:rgba(255,255,255,.78);border:1rpx solid rgba(57,82,105,.1);color:#3a4a63;font-size:24rpx;font-weight:500;box-shadow:0 6rpx 18rpx rgba(36,55,73,.05);cursor:pointer}
.quick-entry-pill:active{opacity:.75}
</style>
