# ADR 0001 供应商无关的 Agent 执行边界

状态为已采纳，2026 年 12 月 2 日。

星图后端以 Java 17 和 Spring Boot 3.5.13 构建。Agent 核心放在同一 Java 后端，便于接入现有用户授权、课程查询和业务事务。模型通过 `ModelGateway` 端口提供每次运行的会话，Qwen 或其他供应商适配器可在会话中处理自己的协议字段。应用按需组合 `AgentExecutor`、`ToolRegistry` 和端口实现。

- 执行器维护本轮对话历史，顺序执行完成的工具调用，以调用 ID 关联结果。批次中有重复或空 ID 时整批失败。
- 应用创建 `ExecutionContext`，传入已鉴权的用户和工具白名单。工具列表和执行时均检查白名单，业务工具在查询时继续校验记录归属。注册的 JSON Schema 用于工具描述，`ReadOnlyTool.accepts` 与 JSON 对象解析负责执行前检查。
- 本轮仅注册只读工具。单次运行默认 8 次模型调用、8 次工具尝试、120 秒。参数和返回值分别限制为 16,384 个字符。预算在执行前检查，模型与工具适配器通过 `RunControl` 获取剩余时间并协作取消。
- 事件包括受理、模型调用、工具调用和终态，只携带类型、计数和错误枚举。供应商协议文本与业务正文由各自的调用路径处理。
- 当前执行在调用线程内完成，时间限制在调用边界检查。接入真实依赖时由适配器落实网络超时、流取消和重试计数。

M0 工具会话的协议历史限于本次调用内存。持久化阶段由数据库迁移管理 Agent 表，星图前端通过运行接口读取追问和草稿。正式提交进入现有业务事务。[M0 兼容基线](../../agent开发/m0/agent-baseline.md)

## 实施记录

项目适配采用 Java 17 HTTP 客户端和仓库既有 Spring Boot 3.5.13 依赖。M1 验证了 DeepSeek 的非思考工具往返，M2 独立使用 JSON 输出接口。运行时通过 `ModelGateway` 绑定部署者配置的模型。[M1 验收](../../agent开发/m1/agent-execution.md) · [M2 验收](../../agent开发/m2/verified-course-qa.md)

M0 的独立兼容试验使用 Java 17、Spring Boot 3.5.13 和 Spring AI 1.1.8。对本机替身回放时，框架能读出 `reasoning_content` 并保留工具标识，但普通工具续轮的请求体没有回传该字段。维持 Java HTTP 适配器能让字段生命周期只限于所属工具会话，并复用原有 `ModelGateway`、预算和业务权限。Java HTTP 适配器随后通过了真实 DeepSeek 的思考模式加流式工具往返。[独立试验](../../agent开发/m0/spring-ai-spike/pom.xml) · [DeepSeek 思考模式与工具协议](https://api-docs.deepseek.com/guides/thinking_mode/)

M3 将已授权输入、业务状态和事件序号持久化到 MySQL。M4 将草稿确认与现有业务导入纳入同一事务。实时协议、业务状态和长期画像的持久化边界分别记录在对应阶段文档。[M3 恢复协议](../../agent开发/m3/durable-agent-runs.md) · [M4 确认协议](../../agent开发/m4/native-study-planning.md)

原生规划由约束规则与业务数据生成。M2 执行候选生成与独立证据核验，M1 执行器负责已注册的独立只读工具路径。日常部署以 Java HTTP 适配器运行。部署者可显式切换到旧版，旧版兼容模式仍能续办现有原生运行。[架构图](../architecture.md) · [三次 JVM 切换](../../evals/reports/m7-engine-switch-v1.json)
