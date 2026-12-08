# M7 发布候选与纯净安装验证

## 候选交付

Compose 包含 MySQL、Java 后端与 H5。后端使用就绪状态和数据库检查，Nginx 提供同源 API 与 SSE。GitHub Actions 包含独立数据库回归、数据集校验、跟踪源码扫描及干净 Compose 冒烟。Docker 构建上下文和候选包都有明确文件清单。

Compose 和 CI 使用同一 MySQL 8.4 官方镜像摘要。前后端构建和运行镜像也固定到已经从官方 registry 核对的 OCI 摘要。五个镜像的共同 Linux 架构为 amd64。

H5 锁定文件将依赖来源切换至公共 npm registry。507 项依赖的版本与完整性摘要保持原值。新目录从公共仓库运行 `npm ci` 安装成功，随后 H5 与 App 资源均构建通过。依赖代码和字体、图标的公开授权按发布检查记录复核。

[Compose 使用说明](../../docs/deployment.md) · [发布检查](../../docs/release-checklist.md) · [演示步骤](../../docs/demo-script.md)

## 本机运行证据

2026-12-03，Windows 上从内部候选归档解压出新的源码目录，逐条核对清单 SHA-256。Java 17 后端重新构建为 JAR。使用新的空 MySQL 9.4 库、生成的测试 JWT 密钥和本机同源代理启动 H5。注册、登录、私人题集导入与隔离、客观题评分和错题保存通过。

原生规划从自动识别画像到路径、每日计划和反馈调整均能确认。同一确认请求重试返回原回执，其他账号不能确认。缺少 DeepSeek Key 时，课程答疑明确进入 `MODEL_NOT_CONFIGURED`。

两次空库冒烟各记录 30 个 SSE 首阶段事件，p95 为 652 和 654 毫秒。对最终后端构建执行同样检查，p95 为 649 毫秒。JFR 在最终运行记录 3,356 次 socket 写入，网络目的地址均为本机回环，并观察到进程内部的本机 Unix socket。该检查覆盖无 Key 的原生规划、课程答疑失败路径和私人练习流程。

Edge 在移动视口加载生产 H5，通过同源 API 注册测试账号，提交模糊任务并在刷新后继续选择意图和课程。复验使用页面上的直接选择按钮，浏览器交互通过。Android 已验证 App 资源构建，真机安装与系统权限仍待验收。[本机冒烟数据](../../evals/reports/m7-local-smoke-v1.json)

补齐反馈调整和能力查询后，使用最新 JAR 与另一空 MySQL 9.4 库复验。203 项后端测试通过，7 项跳过。H5 与 App 资源重新构建成功。浏览器显示了延期和移动日期入口、缺少 Key 提示，并通过刷新恢复测试。空库 API 冒烟确认了四种反馈差异和确认幂等。30 次同源 SSE 测量 p95 为 647 毫秒，JFR 记录 3,482 次 socket 写入，网络目的地址均为本机回环。[延期与能力查询复验数据](../../evals/reports/m4-rescheduling-and-capabilities-v1.json)

另在 Windows Edge 中用隔离空 MySQL 9.4、合成账号和原创建例录制了约 60 秒的 H5 演示。录像覆盖刷新后继续画像追问、画像和规划的四次草稿确认、反馈缩减预览、真实 DeepSeek 引用与缺证答复。自动化脚本使用正常 API 注册合成账号、补交画像的日期和时长，并重放一次确认请求，对比两次回执。录像有中文字幕，独立于源码候选包。文件名为 `deliverables/learning-agent-h5-demo.mp4`，SHA-256 为 `eed2b6837339f79e85d62c31924dd730c0a3f89b2ebd2f04ec8b615018b79366`。

带解说的 `deliverables/learning-agent-walkthrough.mp4` 长 5 分 49 秒，沿用上述 H5 操作录像，补充架构、部署、运行恢复和评测口径。普通话合成解说、视频及中文字幕轨均通过检查。SHA-256 为 `6a52d2ae0a6919417eb56b9e98441f727be8a821e755d2121d27b75479957dd9`。[章节与复现](../../docs/demo-script.md) · [指标证据](../../docs/showcase-evidence.md)

## 发布状态

带真实 DeepSeek Key 的空库冒烟也已通过。一次运行验证注册、私人练习、原生规划和一条带引用的可信答疑，工作台查询返回模型协议已验证状态。JFR 观察到 1,184 次 socket 写入，8 次发往按 DNS 解析得到的 DeepSeek 官方 HTTPS 地址，其他写入为回环或本机通信。未观察到额外网络目的地址。此运行与此前无 Key 的样本分别记录。[真实模型空库与出站审计](../../evals/reports/m7-empty-db-configured-model-v1.json)

后续从新的源码归档重建 Java 后端和 H5。使用本机依赖缓存，Java 打包用时 19.76 秒，H5 安装依赖及构建用时 37.01 秒。三个隔离空库分别验证空 Key、本地 401 和真实 DeepSeek。空 Key 环境在后端启动后 30.83 秒内完成规划及练习，30 个首阶段事件 p95 为 640 毫秒。相同归档对应的 Java 运行依赖、npm 锁定依赖和静态资产也已清点。[部署保留用例](../../evals/reports/m7-clean-archive-v2.json) · [发行清单](../../evals/reports/m7-release-inventory-v1.json)

R14 从新解压目录复建 Java 和 H5，使用 Windows MySQL 8.4.13 与 Nginx 1.30.8。数据库涉及的三项 Oracle 可执行文件签名有效，Nginx ZIP 的官方分离签名通过。Nginx 复用仓库配置的位置规则，替换本机端口、静态目录和后端地址。Docker Hub 元数据显示，项目锁定的 Linux 镜像采用同一 MySQL 发布包版本和 Nginx 版本。[本机与镜像元数据](../../evals/reports/m7-clean-archive-win84-v1.json) · [MySQL 官方下载](https://dev.mysql.com/downloads/mysql/8.4.html?os=3) · [Nginx 官方下载](https://nginx.org/en/download.html)

后端完整回归 223 项通过、9 项跳过。空 Key、本地 401 和已配置 DeepSeek 分别用新库复验。空 Key 模式在后端启动后 30.06 秒内跑完规划与练习，30 次 SSE 首阶段 p95 为 666 毫秒。主机使用 Edge 检查了反馈调整、缺少 Key 提示和刷新续办。JFR 在真实模型环节观察到 8 次 DeepSeek 官方地址写入，其他通信均在本机。[原始测量与运行报告](../../evals/reports/m7-clean-archive-win84-v1.json)

当前主机缺少 Docker Engine 和 WSL 发行版，Linux 镜像构建、Compose 空库端到端以及远程 CI 仍待执行。公开发布还需核实项目级开源许可、静态素材来源及独立证据复核。
