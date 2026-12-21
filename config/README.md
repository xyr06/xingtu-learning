# 配置

复制 `.env.example` 为 `.env.agent.local`，填写数据库、模型服务及可选 OSS 参数。脚本、IDE 和 Maven 默认使用 `local`，读取该配置文件。

| 文件 | 用途 |
| --- | --- |
| `.env.example` | 配置模板 |
| `.env.agent.local` | 实际运行配置，不提交 Git |
| `compose.yaml` | MySQL 容器 |
| `compose.agent.yaml` | MySQL、后端和 H5 容器 |
| `deploy/` | Dockerfile、Nginx 和构建规则 |

不使用 OSS 时设 `OSS_ENABLED=false`，文件写入 `UPLOAD_DIR`。使用 OSS 时配置桶名、Endpoint 和访问凭据。修改配置后重启服务。

完整步骤见 [部署文档](../docs/deployment.md)。
