# Agent 工具契约

课程检索工具只读，读取服务器为本轮绑定的用户和课程范围。模型提供符合 JSON schema 的检索参数。`ToolRegistry` 先核对本轮白名单，再由工具检查参数和课程归属。请求 ID 和工具响应配对，重复调用和预算耗尽有明确终态。

持久原生答疑通过课程检索和独立核验阶段获取证据。模型候选声明不具备写入工具或确认权限。规划确认只接受服务端生成的草稿标识、草稿版本和基础版本，并核对关联业务归属。[M1 工具执行](../agent开发/m1/agent-execution.md) · [M2 核验契约](../agent开发/m2/verified-course-qa.md) · [M4 草稿确认](../agent开发/m4/native-study-planning.md)
