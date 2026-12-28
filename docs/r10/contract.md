# R10 错题导出契约

POST /v2/mistakes/exports，沿用 Token 和 X-Xingtu-Version 2。请求 application/json，响应为文件流，不包 data。

    {"format":"pdf","recordIds":["EX001","EX042"],"title":"学习错题整理","projectId":"项目ID","date":"2026-12-28","archived":false}

必填 format 为 pdf、md 或 markdown，recordIds（也兼容 ids，两者同时提供必须相同）取 GET /learning-records/mistakes 中当前筛选的完整有序 id 数组，不能只传可见页。projectId、date 和 archived 可省略，含义与列表一致。服务端按登录用户及范围重新读取，严格按 ids 顺序，缺失、换号或越界时整批拒绝。附件列记录 ID 与第几张，回到原题按顺序查看，不下载或暴露签名 URL。无临时笔记。每次最多 100 题，完整正文最多 300000 个 UTF-16 单位。超限返回 422，按提示缩小日期或按原顺序分卷。空、重复、非法参数 422，不可见 HTTP 409（避免前端将 404 当作旧服务），标题可选且限单行 100 字，字体缺字 422。

成功 HTTP 200，application/pdf 或 text/markdown，Cache-Control private, no-store，X-Export-Count 与 X-Record-Count 均为实际题数，X-Export-Truncated 恒为 false，X-First-Id、X-Last-Id 对应实际首尾，文件头尾含总数。校验媒体类型、非空、总数及首尾再提示成功。错误按 JSON code/message 处理。中断后丢弃不完整文件，可原参数重试，换号丢弃旧结果并重新查询。无此接口的旧服务只允许提示并完整输出 Markdown，禁止借用用户笔记。

## 前端 ee2e263 与隔离服务联调

取同一日期的合成数据，由 EX001 至 EX042 顺序构成 recordIds，标题为学习错题整理，项目 ID 用合成账号实际查询值。下面省略请求中的中间项，不能直接把省略号发给接口。

    POST /v2/mistakes/exports
    Content-Type: application/json
    X-Xingtu-Version: 2
    Token: <当前会话>

    {"format":"pdf","recordIds":["EX001","EX002","…","EX042"],"title":"学习错题整理","date":"2026-12-27","projectId":"<projectId>"}

    HTTP 200
    Content-Type: application/pdf
    Cache-Control: private, no-store
    X-Export-Count: 42
    X-Export-Truncated: false
    X-Record-Count: 42
    X-First-Id: EX001
    X-Last-Id: EX042

隔离服务实测文件 116237 字节。旧账号传入的不可见编号返回 HTTP 409，响应 code 为 409，data.reason 为 OTHER_CONFLICT，data.recovery 为 STOP。客户端应刷新列表，不得触发旧接口逻辑。客户端本地 Markdown 仍需自行处理附件链接隐私。无直出接口时，ee2e263 对小文件仍有临时笔记回退，建议移除。

## 独立复验

使用独立源码副本和空闲测试端口，在副本根目录运行以下命令。Config 指向项目根的私有配置，仅取模型项。每条命令使用独立临时 MySQL，相同端口按顺序执行。每次先保留上一轮 target 中的脱敏结果。projects 依赖本机 OCR 和 Node 环境。

    pwsh -NoProfile -File docs/r6/replay.ps1 -Config <配置绝对路径> -Mode all
    pwsh -NoProfile -File docs/r6/replay.ps1 -Config <配置绝对路径> -Mode r10
    pwsh -NoProfile -File docs/r6/replay.ps1 -Config <配置绝对路径> -Mode export
    pwsh -NoProfile -File docs/r6/replay.ps1 -Config <配置绝对路径> -Mode projects
    $env:XINGTU_NEW_CASES='1'
    pwsh -NoProfile -File docs/r6/replay.ps1 -Config <配置绝对路径> -Mode projects

r10 包括历史边界、评分、三类错因、未见学科和导出。r9-transfer 动态建表，r9-frozen 与 r9-corrected 共用复验原量表。r9-repair 仅注入一次错误模型依据，修复和独立复核都走真实模型。r9-history 和 r9-ORDER 受控首交待复核，重评读取已锁定原答。r10-export 验证 PATCH、下载、PDF 正文、范围拒绝、断流重试与账号隔离。上述名称对应 backend/target 下的 JSON 文件，仅合成测试记录模型片段。
