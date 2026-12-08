# 星图学习 Agent 架构

星图 H5 工作台通过同源入口创建运行。Java 后端按登录账号与会话校验归属，从 MySQL 持久读取进度和事件。用户可以刷新页面，通过事件序号继续查看运行。

```mermaid
flowchart LR
    H5["星图 H5 工作台"] <-->|运行请求与 SSE| API["Agent 运行接口"]
    API <-->|状态、追问、草稿、回执| Runs[("MySQL 运行存储")]
    Runs -->|领取租约和恢复状态| Worker["持久运行 Worker"]
    Worker -->|课程答疑| Search["授权公开课程与 BM25"]
    Search --> QA["候选声明与独立证据核验"]
    QA <-->|生成与核验请求| Model["ModelGateway · DeepSeek"]
    Worker -->|画像、路径、每日计划、反馈| Planner["NativeStudyPlanner"]
    Planner -->|草稿与版本| Runs
    API -->|用户确认并检查版本| Service["学习业务服务"]
    Service <-->|同一事务保存结果与回执| Runs
    Tools["M1 课程工具调用入口"] --> Executor["AgentExecutor · 只读工具循环"]
    Executor <-->|工具会话| Model
```

## 三条业务路径

- **M1 只读工具调用**。受约束的执行器按调用 ID 关联工具结果，执行前检查白名单、参数和剩余预算。真实 DeepSeek 实测覆盖流式工具参数、双工具及失败续轮。[协议矩阵](../evals/reports/m0-protocol-matrix-v1.json)
- **M2 可信课程答疑**。所选公开课程版本限定检索，BM25 为候选模型提供原文。独立核验请求逐条对照声明与证据，服务端只发布核验通过的答复。读取历史答复时重新检查来源授权、版本和内容哈希。[答疑与引用协议](../agent开发/m2/verified-course-qa.md)
- **M4 原生规划**。根据画像、课程先修约束和完成记录产生可检查草稿。服务端在用户确认后检查基础版本，并在业务事务内保存正式结果与幂等回执。规划可在空模型 Key 的环境运行。[规划与确认协议](../agent开发/m4/native-study-planning.md)

默认部署使用原生引擎。旧版讯飞是部署者可选择的兼容模式，仍能继续已有的原生运行。定时任务从终态开始计时，默认 30 天后清理执行事件和详细检查点。引用、活动任务与正式学习记录各自遵循相应的数据边界。[引擎与保留配置](deployment.md) · [数据边界](security-and-data-boundaries.md)

[执行边界 ADR](adr/0001-agent-runtime-boundary.md) · [持久运行协议](agent-state-and-recovery.md) · [展示证据](showcase-evidence.md)
