# 隔离版面转换

在后端模块根目录构建镜像。构建上下文只使用此目录，避免将业务代码、私有配置或用户文件发送给 Docker。

```powershell
docker build -t xingtu-office:local .\office-renderer
$env:XINGTU_OFFICE_TEST_IMAGE='xingtu-office:local'
mvn "-Dtest=OfficeRendererTest,DocumentLayoutTest" test
```

启动前将 Spring 属性 `agent.material.office-image` 设置为已验证的镜像名和版本，生产部署可使用本机已拉取的镜像摘要。后端账号需要连接专用 Docker 守护进程，避免把共享主机的 Docker 管理权限授予应用进程。服务端不会自动拉取镜像。

运行时由 OfficePages 注入命令。转换进程以无特权用户运行，禁用网络、主机目录挂载和宏，限制内存、进程数、CPU 与执行时间。输入走标准输入，输出为 PDF 字节。工作目录在容器的临时文件系统，退出即销毁。

集成测试使用自动生成的两页中文 DOCX 和两张幻灯片的 PPTX，检查 PDF 页数、文字顺序和逐页 OCR 调用。OCR 调用采用测试替身，生产 OCR 识别质量另验。未设置测试镜像时跳过该项，不能据此认定版面验收通过。镜像缺失或转换失败时应提示渲染服务不可用，不回退为直接读取文档 XML。
