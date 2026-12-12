# 发布检查

- 构建后端与 H5，运行单元、集成及前端回归测试。
- 在独立数据库验证初始化、登录、文件上传和账号隔离。
- 验证不接入 OSS 的本地部署；启用 OSS 时另行验证对象上传、访问和删除。
- 核对默认配置模板、部署命令和源码包中的文件路径。
- 仅提交源码、配置模板及项目文档；排除实际运行配置、数据库、上传内容、日志及评测输出。
- 保留项目许可证、第三方声明及随组件附带的许可证。

生成和验证源码包：

```powershell
pwsh -NoProfile -File ./scripts/package-agent-release.ps1 -Output deliverables/xingtu-source.zip
pwsh -NoProfile -File ./scripts/verify-release-package.ps1 -Package deliverables/xingtu-source.zip
```

包验证检查必需文件、逐文件哈希、配置排除规则及 Git 跟踪范围。Git 不可用时会返回未完成状态。持续集成结果见仓库 Actions。
