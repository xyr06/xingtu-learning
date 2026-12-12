# 统一配置

脚本、IDE、Maven 默认共同读取本目录的 `.env.agent.local`。本机与独立部署运行同一份代码，区别仅在配置由谁提供。

| 文件 | 作用 | 可公开提交 |
| --- | --- | --- |
| `.env.agent.local` | 部署者自己的数据库、模型 Key、OSS、端口及内部密钥 | 否 |
| `.env.example` | 唯一公开配置模板，不含真实密钥和作者资源地址 | 是 |
| `compose.yaml` | 按统一配置创建 MySQL 容器，需额外填写 `DB_ROOT_PASSWORD` | 是 |
| `compose.agent.yaml` | 同一配置下编排数据库、后端和 H5 | 是 |
| `deploy/` | Dockerfile、Nginx 和构建排除规则 | 是 |
| `private-backup/` | 迁移时保留的旧配置备份；程序不读取，打包也不包含 | 否 |

首次部署：复制 `.env.example` 为 `.env.agent.local`，填写自己的服务配置，再从项目根目录运行 `powershell -NoProfile -File .\start-local.ps1`。详细说明见根目录 README。

修改配置后重启对应服务。旧后端 `.env` 不再作为配置来源；本机启动器也不再生成额外的数据库/模型属性文件或强制关闭 OSS。
