# 发布检查

- 构建后端与 H5，运行单元、集成及前端回归测试。
- 在独立数据库验证初始化、登录、文件上传和账号隔离。
- 验证不接入 OSS 的本地部署；启用 OSS 时另行验证对象上传、访问和删除。
- 核对默认配置模板、部署命令和源码包中的文件路径。
- 仅提交源码、配置模板及项目文档；排除实际运行配置、数据库、上传内容、日志及评测输出。
- 保留项目许可证、第三方声明及随组件附带的许可证，核对发布使用的素材。 [前端素材来源](frontend-asset-sources.md)

生成和验证源码包：

```powershell
pwsh -NoProfile -File ./scripts/package-agent-release.ps1 -Output deliverables/xingtu-source.zip
pwsh -NoProfile -File ./scripts/verify-release-package.ps1 -Package deliverables/xingtu-source.zip
```

包验证检查必需文件、逐文件哈希、配置排除规则及 Git 跟踪范围。Git 不可用时会返回未完成状态。持续集成结果见仓库 Actions。

## 候选版本的环境验证

- Linux 运行 [空库冒烟脚本](../scripts/smoke-clean-install.ps1) 或 CI `clean-compose`。从隔离空库检查同源代理、登录、规划确认及重试。在有 Docker 的环境记录实际结果。
- Windows 用根目录当前启动命令复现，核对配置端口上的 `/ready`、H5 和 `/api/health`。使用 [原生 Agent 冒烟脚本](../scripts/verify-native-agent.ps1) 时显式传入当前环境同源 API 地址。对无模型配置、本机 401 替身和真实模型分别记结果。
- 在隔离数据库验证跨进程恢复、旧版本数据和重复确认。SSE 首阶段统计与答疑端到端统计分别记录。
- 桌面和移动 H5 验证长内容、输入框、文件选择、网络中断后的恢复与重复提交。对照同一源码版本的前端产物和后端。
- Android 交付需用当前源码构建 APK 并在真机验证安装、登录、权限、文件选择和相机。记录软键盘、系统返回、后台恢复、网络切换与视频播放结果。

## 已有验收记录

| 范围 | 历史结果 |
| --- | --- |
| Windows 空库与同源 H5 | 从候选源码解压重建，使用 Windows MySQL 8.4 及 Nginx，分别验证空 Key、本机 401 和真实 DeepSeek。该轮 30 次 SSE 首阶段 p95 为 666 毫秒。 |
| 运行恢复与隐私 | 双 JVM 恢复追问，三次进程引擎切换期间续办和重放，历史引用撤回、会话删除并发、原图鉴权、换号和私有缓存均有隔离验证。视觉服务与历史 OSS 清理的部分验证使用替身。 |
| 2026-12-12 源码同步 | 同步记录记载后端 368 项、359 通过、9 项条件跳过、0 项失败或错误。JVM 使用 UTC 时全量回归也通过。H5 在公开源码快照独立安装后完成构建。首次同步提交的 Linux Compose 空库检查通过。OSS 和 Android 真机按各自部署或发布版本独立验收。 |

每份验收结果绑定当时的候选版本。当前执行结果以实际提交的 CI 记录和独立环境验证为准。课程评测口径见[测试与评测](evaluation-methodology.md)。
