# M0 Agent 基线与兼容契约

本轮先交付供应商无关的 Agent 执行核心。实现放在后端的 `com.a3.multi_agent_backend.agent` 包，默认验证使用测试替身。原计划中的供应商调用矩阵、框架 spike 与模型版本锁定移到供应商接入任务。

## 本地验证

使用 Java 17 和 Maven，在 `softwareCup_backend/multi-agent-backend` 运行 Agent 测试。该用例直接构造执行器，无需启动 Spring 应用、数据库或外部服务。

```powershell
mvn test '-Dtest=AgentExecutorTest'
```

现有全站演示见 [根目录 README](../../README.md)。在自己的本地演示数据库上使用 `demo` profile。默认 Compose 启动 MySQL 8.4 并将端口映射到本机 3307，`DEMO_DB_URL`、`DEMO_DB_USERNAME`、`DEMO_DB_PASSWORD` 可覆盖连接设置。后端默认可用 `scripts/start-demo.ps1` 启动，前端在项目目录执行 `npm ci` 和 `npm run dev:h5`。

| 检查 | 操作 |
| --- | --- |
| 后端回归 | 在隔离演示库上运行 `mvn test '-Dspring.profiles.active=demo' '-Dapp.env-imports=optional:file:./.env.demo[.properties]'` |
| 基础业务冒烟 | 确认演示后端健康后运行 `./scripts/smoke-demo.ps1`，覆盖注册、题集隔离、练习和错题 |
| 前端构建 | 在前端项目目录执行 `npm run build:h5` |
| 开发样例 | [15 条开发样例](../../evals/datasets/m0-development.jsonl) 与 [原创证据夹具](../../evals/fixtures/m0-course-evidence.json) |

本轮使用 Java 17、Maven 3.9.11 和隔离的本机 MySQL 9.4。后端回归共 125 项，121 项通过、4 项跳过，其中新增 Agent 测试 7 项全部通过。H5 生产构建通过。15 条开发样例完成格式、ID 和证据权限校验，业务效果留待接入执行器后的评测。

## DeepSeek 协议补充验收

Spring AI 1.1.8 与现有 Spring Boot 3.5.13 的独立 Maven 试验已运行。试验确认普通工具续轮能回传工具调用及结果标识，但会漏掉已解析的 `reasoning_content`。正式运行使用 Java 17 HTTP 适配器。复跑框架试验可从仓库根目录执行 `mvn -f agent开发/m0/spring-ai-spike/pom.xml test`，只连接本机 HTTP 替身。[执行边界 ADR](../../docs/adr/0001-agent-runtime-boundary.md)

Java 17 原生 HTTP 适配器通过了真实 `deepseek-flash` 协议往返。两条实测共 5 次请求，覆盖普通两轮对话、结构化 JSON、思考模式和流式参数。在工具实测中，模型第一轮请求两个只读工具，接收一个成功和一个失败结果后正常结束。真实 M1、M2 冒烟随后分别通过。401、429、超时和取消使用本机替身验证。[协议矩阵](../../evals/reports/m0-protocol-matrix-v1.json)

默认工具会话保留现有行为。配置 `AGENT_DEEPSEEK_SESSION_THINKING=true` 或 `AGENT_DEEPSEEK_SESSION_STREAMING=true` 可以分别启用对应能力。工具参数按索引合并，响应收到终止事件且通过校验后才交给工具执行器。思考模式的协议字段只保存在所属会话的内存中，并在需要时原样发送给供应商。课程答疑的独立生成和核验 JSON 请求沿用其原有配置。[DeepSeek 思考模式与工具协议](https://api-docs.deepseek.com/guides/thinking_mode/)

复跑时在后端目录设置部署者自己的 Key，再启用真实测试。测试固定使用官方端点和合成问题，最多发起七次请求。

```powershell
$env:AGENT_DEEPSEEK_PROTOCOL_LIVE = '1'
mvn test '-Dtest=DeepSeekProtocolLiveTest'
Remove-Item Env:AGENT_DEEPSEEK_PROTOCOL_LIVE
```

## 现有讯飞依赖

以下是调用方和环境变量名称。画像构建和路径生成使用各自的 HTTP 客户端，其他行经共享的 `XfyunWorkflowClient` 调用。共享鉴权变量为 `XFYUN_AGENT_API_KEY`、`XFYUN_AGENT_API_SECRET`，流程配置位于后端 `application.yaml`。

| 能力 | 原有入口与调用链 | Flow ID 环境变量 | 后续迁移归属 |
| --- | --- | --- | --- |
| 自动路由 | `ChatServiceImpl → BusinessWorkflowAgentClient.route` | `XFYUN_ROUTER_FLOW_ID` | 本地意图与范围判断 |
| 学习答疑 | `ChatServiceImpl → BusinessWorkflowAgentClient.invokeTarget(learning_qa)`，另有本地证据和模型补救路径 | `XFYUN_LEARNING_QA_FLOW_ID` | 授权检索、候选答案和独立核验 |
| 画像采集与追问 | 星图和 `/profile/build`、`/profile/resume → LearningProfileServiceImpl → ProfileAgentClient.buildProfile/resumeProfile`，续跑使用外部 `event_id` | `XFYUN_PROFILE_BUILD_FLOW_ID` | 本地槽位与检查点 |
| 画像更新 | 星图和 `/profile/update → LearningProfileServiceImpl → ProfileAgentClient.updateProfile`，也用于编辑未导入草稿 | `XFYUN_PROFILE_UPDATE_FLOW_ID` | 画像版本与授权草稿 |
| 路径生成 | 星图和 `/path/generate → LearningPathServiceImpl → LearningPathAgentClient.generatePath`，供正式生成与草稿预览共用 | `XFYUN_PATH_GENERATE_FLOW_ID` | 路径草稿与确定性校验 |
| 路径调整 | 星图 `path_update → BusinessWorkflowAgentClient.invokeTarget` | `XFYUN_LEARNING_PATH_UPDATE_FLOW_ID` | 基础版本与调整差异 |
| 每日计划生成 | 导入路径后的每日计划预览等入口 `→ LearningPathServiceImpl → DailyPlanAgentClient.generate` | `XFYUN_DAILY_PLAN_FLOW_ID` | 路径拆分与时长校验 |
| 每日计划调整 | 星图 `daily_plan_update → BusinessWorkflowAgentClient.invokeTarget` | `XFYUN_DAILY_PLAN_UPDATE_FLOW_ID` | 以完成记录生成调整草稿 |
| 学习评估 | 星图和 `/path/learning-assessment → LearningPathServiceImpl → LearningAssessmentAgentClient.generate` | `XFYUN_LEARNING_ASSESSMENT_FLOW_ID` | 先保留统计数据读取，报告生成单独迁移 |
| 课程知识 | `CourseInitController → CourseInitializationServiceImpl → CourseKnowledgeAgentClient.run` | `XFYUN_COURSE_KNOWLEDGE_FLOW_ID` | 课程管理能力，核心答疑可用预置资料 |
| 题目映射 | `CourseInitController → CourseInitializationServiceImpl → QuestionMappingAgentClient.run` | `XFYUN_QUESTION_MAPPING_FLOW_ID` | 课程管理能力，单独迁移 |

## 星图兼容字段

兼容入口由 `ChatController` 保留，未来由集成层映射内部 Agent 输出。字段基线来自 `ChatSendDTO`、`ChatSendVO`、`ChatMessageVO`、`ChatArtifactServiceImpl` 和前端 `pages/starchat/starchat.vue`。

| 对象 | 已有契约 |
| --- | --- |
| 消息请求 | `/chat/send`、`/chat/send/stream` 消费 `sessionId`、`eventId`、`content`、`mode`、`startOperation`、`targetTaskId`、`pathStartDate`、`pathEndDate`、`autoAdjust`、`sourceProfileVersionId`、`sourceArtifactId` |
| 响应与历史 | `sessionId`、`sessionTitle`、`mode`、`resultType`、`needReply`、`eventId`、`profile`、`artifact`、`userMessage`、`assistantMessage`、`safety`、`trust`。历史消息含 `id`、`sessionId`、`role`、`content`、`eventId`、`createTime`、`artifact` |
| 卡片外层 | `artifactId`、`type`、`operation`、`targetTaskId`、`status`、`payload`、`importedEntityId`。前端接受 `operationType`，按 `draft`、`imported`、`superseded` 控制交互，画像联动消费 `sourceProfileVersionId` |
| 画像 | `BuildProfileDTO`、`ProfileResumeDTO`、`UpdateProfileDTO`。卡片读取 `courseName`、`learningGoal`、`foundationLevel`、`availableTime`、`weakPoints`。其余 `ProfileAgentResultVO` 字段供资料与版本页使用 |
| 路径 | `PathGenerateDTO`。卡片读取 `phaseGoal`、`learningPath`，时间线消费 `overview`、日期、`milestones` 及调整分段。旧返回契约见 `PathAgentResultVO` |
| 每日计划与反馈 | `DailyPlanAgentResultVO`、`DailyPlanFeedbackDTO`。消费 `dailyPlans`、`date/planDate`、`title`、`knowledgePoint`、`tasks`、`estimatedMinutes`、`expectedOutcome`、`milestoneKey`，更新卡片支持保留与重排数据 |
| 引用 | `source_citations` 卡片读取 `payload.citations` 中的 `sourceId`、`index`、`title`、`chapterTitle/chapterNo`、`excerpt`。现有 `payload.trust.passed` 与 `score` 直接影响核验标签，接入前须映射实际核验结果 |
| 确认与后续操作 | `/chat/artifacts/{artifactId}/import` 返回 `artifactId`、`artifactStatus` 及按类型提供的业务信息，可能含 `followUpMessage`。`/chat/artifacts/{artifactId}/daily-plan` 从已导入路径发起每日计划草稿 |
| SSE | `status` 含 `stage`、`message`、`elapsedSeconds`，`delta` 含 `content`，`result` 含常规响应，结尾为 `done` 或 `error`。旧文本 delta 在完整结果生成后发送 |

## 下一张任务卡

将现有课程检索封装为授权只读工具。为一次星图调用绑定经过鉴权的用户、课程、版本和工具白名单，通过替身验证检索回合、访问拒绝、预算终止和事件映射。课程事实发布接独立核验，失败结果映射回现有对话错误语义。接入时让部署配置选择完整运行链，回退至现有星图入口由部署者显式选择。

业务状态表在进入恢复阶段时由版本化 SQL 管理。当前启动初始化负责现有业务表和演示数据。数据库或供应商中断时用隔离数据库、替身和同一输入复现，确认既有草稿与正式业务数据保持一致。
