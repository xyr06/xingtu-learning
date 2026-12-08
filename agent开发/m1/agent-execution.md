# M1 最小 Agent 执行

本阶段把 M0 的供应商无关执行器接到项目已有课程知识库，以 DeepSeek 验证只读工具往返。课程入口为 `CourseQuestionAgent.answer`，用于后端集成和显式启动的冒烟测试。

## 执行契约

1. 调用方从已鉴权身份与课程授权构造 `CourseAccess(userId, courseName, courseVersion)`。
2. 执行器给模型提供 `search_course_material`。模型可以提出查询词和结果数量，课程名、版本、用户身份从服务端授权获得。工具复用 `CourseEvidenceService`，返回本次课程版本的公开知识点摘要和来源 ID。
3. DeepSeek 适配器在非思考模式下接收完整的 `tool_calls`，下一轮携带原调用及对应的 `tool_call_id` 和工具结果。运行事件提供受理、模型调用、工具调用与终态。
4. 返回的是内部候选答案。后续 M2 会增加独立证据核验及发布控制。

重复调用 ID 视为无效模型响应。同名且原始参数完全相同的重复调用触发 `TOOL_LOOP_DETECTED`，参数不同的持续循环仍受 8 次模型请求和 8 次工具尝试限制。执行器在调用边界检查 120 秒运行预算，单次 DeepSeek 请求等待最长 30 秒，课程查询沿用现有 JDBC 超时配置。取消会中止正在等待的模型请求。缺少配置、鉴权失败、限流和超时对应明确的失败码。模型适配器每轮最多发送一次请求。

当前数据查询仅接通共享的课程知识点表，授权由调用方核定，私有题集和个人学习数据留到后续能力。现有星图 HTTP 与 SSE 入口沿用既有实现。

## 验证方法

在后端目录运行离线测试。用例覆盖协议字段、工具结果关联、原始 provider 错误隔离、取消、越权、重复与预算终止。

```powershell
mvn test '-Dtest=AgentExecutorTest,CourseQuestionAgentTest,DeepSeekModelGatewayTest'
```

真实冒烟使用隔离演示 MySQL，`demo` profile 从项目内原创 JSON 初始化课程资料。可使用仓库的 Compose 数据库，也可把 `DEMO_DB_URL`、`DEMO_DB_USERNAME` 和 `DEMO_DB_PASSWORD` 指向自己的隔离库。请在当前 PowerShell 会话注入已有的 `DEEPSEEK_API_KEY`，然后在后端目录执行：

```powershell
$env:AGENT_M1_LIVE = '1'
mvn test '-Dtest=CourseQuestionAgentLiveTest'
Remove-Item Env:AGENT_M1_LIVE
```

普通回归默认跳过这条用例。冒烟固定使用官方 DeepSeek 端点，模型由 `AGENT_DEEPSEEK_MODEL` 决定，默认为 `deepseek-flash`。用例要求至少两轮模型请求、一次真实数据库检索、完整执行事件，以及候选答案引用原创知识点 `knowledge-point:DEMO_KP_4_1`。

## 验收记录

2026 年 12 月 2 日，在隔离 MySQL 9.4 演示库验证。后端回归共 134 项，129 项通过、5 项跳过。15 项 Agent 离线测试全部通过，真实冒烟作为单独任务运行。

真实冒烟使用项目已有 DeepSeek 凭据与 `deepseek-flash`。TCP 可靠传输样例以 2 次模型请求和 2 次工具尝试完成，运行耗时 5,022 毫秒。候选答案包含序号、确认、重传与预期来源 ID。事件顺序为 `ACCEPTED → MODEL_CALL → TOOL_CALL → TOOL_CALL → MODEL_CALL → SUCCEEDED`。这是单条冒烟样例的观测值。

[DeepSeek 工具调用协议](https://api-docs.deepseek.com/guides/tool_calls/) · [Chat Completions 请求字段](https://api-docs.deepseek.com/api/create-chat-completion/)
