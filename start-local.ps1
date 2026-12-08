# D13 本机一键启动（新手入口，UTF-8 with BOM）
<#
.SYNOPSIS
  用「本机 MySQL + 部署方注入的服务端 DeepSeek Key」把演示跑起来：一条命令完成配置、建库、建表、
  初始化演示数据、启动后端与同源 H5，并打印可访问地址与就绪状态。

.DESCRIPTION
  D13 口径（相对 D12 的两处收紧）：
    1. 服务端模型 Key **不落盘、也不外溢**：部署方通过 `$env:DEEPSEEK_API_KEY` 或
       `-ServerKeyFile` 指向的服务端私有配置文件注入；启动器取值后**立刻从自身进程环境清除**，
       只在拉起 java 后端的那一瞬间把 Key 放回自身环境（Start-Process 给子进程复制完环境块后
       立即删除），因此构建（mvn/npm）、mysql 客户端、H5 node、重启与失败清理这些子进程
       **都继承不到 Key**；`-ServerApiKey` 明文命令行入口已停用（命令行会进进程表与日志），
       只保留可读的拒绝提示，公开入口只用环境变量或私有 Key 文件；
    2. 服务端模型 Key **不再落盘**（D12 已收紧）：不写进 `.env.agent.local`，也不写进运行期属性文件；
    3. 必须落盘的密码与内部密钥（数据库口令、令牌密钥、归档主密钥）在写入前先落实并验证
       Windows 文件权限（`scripts/win-secret-file.ps1`：`icacls` + `Get-Acl` 双重核对，只允许当前用户），
       验证失败给出可读错误并停止，绝不把密钥写进其他账号可读的文件。

  做的事（顺序固定，任一步失败都会给出可执行提示）：
    1. 解析服务端 Key（Key 文件 → 环境变量 → 既有本机配置，兼容 D11 留下的旧配置），
       取值后立刻从自身进程环境清除（`-ServerApiKey` 已停用，只给拒绝提示）；
    2. 读取/创建被 Git 忽略的本机配置 `.env.agent.local`（数据库、端口、资料目录、内部密钥；
       不再把 Key 写进去），写入前落实并验证文件权限；
    3. 建库（不存在则创建）——表结构（含 V013 资料检索索引迁移）与演示数据由后端首次启动自动建立；
    4. 构建后端 jar（缺失时用 Maven Wrapper 或 mvn）与 H5 产物（缺失时用 npm 构建，默认同源 `/api`）；
    5. 生成运行期配置 `logs/d13-runtime/application-demo.properties`（只放必须落盘的密钥，Key 不在此）；
       写入前落实并验证文件权限；
    6. 启动后端（Key 只在拉起 java 的那一瞬间进入自身环境，随后立即删除），等待 `/ready`，打印耗时与地址；
    7. 读取服务端模型公开状态 `/agent/model/readiness`：`NOT_CONFIGURED` 只提示不阻塞（资料仍可用）；
    8. 启动同源 H5（静态文件 + `/api` 反代），校验 `/api/health`。

  安全与所有权：
    * 数据库口令、令牌密钥、归档主密钥只通过运行期配置文件传给后端，不出现在命令行参数里，
      也不写进日志；文件写入前先验证 ACL。
    * 服务端模型 Key 只经 java 后端子进程的环境变量交给后端：不落盘、不进命令行、
      不进任何日志；启动器自己的环境在取值后立即清除，构建/数据库客户端/H5/重启/失败清理
      这些子进程继承不到它，启动回执只报「是否注入 / 注入来源 / Key 作用域」。
    * 启动记录（`.d13-local.pids.json`）保存每个子进程的 PID、进程启动时间、命令行指纹；
      `-Stop` 只停止**三项都与启动记录一致**的进程。端口被别的程序占用时只报告，绝不按端口杀进程。
    * 启动失败只清理本次自己在记录里的进程，不碰任何外部进程。

  自定义后端地址（前端与后端不在同一源时）只有一处说明：见 README「自定义后端地址」一节；
  启动器只负责把默认值做成同源 `/api`。

.EXAMPLE
  $env:DEEPSEEK_API_KEY = '<服务端 Key>'; powershell -NoProfile -File .\start-local.ps1
  powershell -NoProfile -File .\start-local.ps1 -ServerKeyFile .\server-api-key.txt
  powershell -NoProfile -File .\start-local.ps1 -Database software_cup_local -DbUser root -DbPassword 你的口令
  powershell -NoProfile -File .\start-local.ps1 -Stop
#>
param(
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 3306,
    [string]$Database = 'software_cup_local',
    [string]$DbUser = 'root',
    [string]$DbPassword = '',
    [int]$BackendPort = 19280,
    [int]$H5Port = 19292,
    [string]$MysqlClient = '',
    [string]$ConfigPath = '',
    [string]$ServerApiKey = '',   # 已停用（D13）：命令行明文会进进程表与日志，传入即拒绝启动；保留参数只为给出可读提示
    [string]$ServerKeyFile = '',
    [string]$ServerBaseUrl = '',
    [string]$AgentModel = '',
    [switch]$SkipBuild,
    [switch]$SkipH5Build,
    [switch]$NoServeH5,
    [switch]$Stop,
    [int]$ReadyTimeoutSeconds = 180
)

$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$repo = $here
$utf8 = New-Object System.Text.UTF8Encoding($false)
$candidateId = 'D13-1'
$backendDir = Join-Path $repo 'softwareCup_backend/multi-agent-backend'
$frontendDir = Join-Path $repo 'softwareCup_front/softwareCup_front'
$jar = Join-Path $backendDir 'target/multi-agent-backend-0.0.1-SNAPSHOT.jar'
$h5Dir = Join-Path $frontendDir 'dist/build/h5'
$logDir = Join-Path $repo 'logs'
if (-not $ConfigPath) { $ConfigPath = Join-Path $repo '.env.agent.local' }
$pidFile = Join-Path $repo '.d13-local.pids.json'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$statusFile = Join-Path $logDir 'start-local.last.json'

# 文件权限：先落实并验证 ACL，再写密钥（脚本单独一份，bootstrap 共用）。
$permissionScript = Join-Path $repo 'scripts/win-secret-file.ps1'
if (-not (Test-Path -LiteralPath $permissionScript)) { Write-Host "缺少文件权限脚本：$permissionScript"; exit 2 }
. $permissionScript

# 启动结果落盘（不含任何密钥值）：调用方（验证脚本 / 复验方）不依赖控制台编码与控制台是否连着，
# 也能判断「这次启动到底成功没有、停在哪一步」。Windows PowerShell 5.1 的 Start-Process -PassThru
# 拿不到子进程 ExitCode（实测），所以由启动器自己写状态，而不是让调用方猜。
$script:launcherStatus = 'running'
$script:launcherStage = 'init'
function Write-LauncherStatus {
    param([string]$status, [string]$stage = '', [string]$reason = '', $extra = $null)
    $payload = [ordered]@{
        candidateId = $candidateId
        launcher = 'start-local.ps1'
        status = $status
        stage = $stage
        reason = $reason
        updatedAt = (Get-Date).ToString('o')
        launcherPid = $PID
        backendPort = $BackendPort
        h5Port = $H5Port
        database = $Database
        configPath = $ConfigPath
        pidFile = $pidFile
    }
    if ($extra) { foreach ($key in $extra.Keys) { $payload[$key] = $extra[$key] } }
    try { [System.IO.File]::WriteAllText($statusFile, ($payload | ConvertTo-Json -Depth 6), $utf8) } catch { }
}
Write-LauncherStatus 'running' 'init'
# 任何异常退出都留下可读原因：调用方读 logs/start-local.last.json 就知道停在哪一步。
# 失败清理路径同样保证自身环境里没有 Key（D13：失败路径也纳入「无继承」断言）。
function Fail([int]$code = 2) {
    if (Get-Command Remove-ServerKeyFromEnvironment -ErrorAction SilentlyContinue) {
        $null = Remove-ServerKeyFromEnvironment
    } else {
        Remove-Item Env:\DEEPSEEK_API_KEY -ErrorAction SilentlyContinue
    }
    Write-LauncherStatus 'failed' $script:launcherStage 'launcher aborted before ready'
    exit $code
}

# ==================== 进程身份：PID + 启动时间 + 命令行指纹 ====================
# 只靠 PID 判断是不够的：PID 会被复用，按端口杀进程会关掉别人的进程。
# 身份三项：PID + 进程启动时间 + 实例身份（命令行指纹，取不到时退回可执行文件路径）。
function Get-ProcessIdentity([int]$processId) {
    $process = $null
    try { $process = Get-Process -Id $processId -ErrorAction Stop } catch { return $null }
    $startedAt = $null
    try { $startedAt = $process.StartTime.ToUniversalTime().ToString('o') } catch { $startedAt = $null }
    $executable = $null
    try { $executable = [string]$process.Path } catch { $executable = $null }
    $commandLine = $null
    try {
        $cim = Get-CimInstance -ClassName Win32_Process -Filter "ProcessId=$processId" -ErrorAction Stop
        $commandLine = [string]$cim.CommandLine
        if (-not $executable) { $executable = [string]$cim.ExecutablePath }
    } catch { }
    $fingerprint = $null
    if ($commandLine) {
        $sha = [System.Security.Cryptography.SHA256]::Create()
        try { $fingerprint = ([BitConverter]::ToString($sha.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($commandLine))) -replace '-', '').ToLowerInvariant() } finally { $sha.Dispose() }
    }
    $basis = if ($fingerprint) { 'start-time+command-line' } elseif ($executable) { 'start-time+image-path' } else { 'start-time-only' }
    return [pscustomobject]@{
        pid = $processId
        name = $process.ProcessName
        startTimeUtc = $startedAt
        commandLineFingerprint = $fingerprint
        commandLine = $commandLine
        executable = $executable
        identityBasis = $basis
    }
}

function Get-RecordedIdentity([int]$processId) {
    $identity = Get-ProcessIdentity $processId
    if (-not $identity) { return $null }
    return [ordered]@{
        pid = $identity.pid
        name = $identity.name
        startTimeUtc = $identity.startTimeUtc
        commandLineFingerprint = $identity.commandLineFingerprint
        executable = $identity.executable
        identityBasis = $identity.identityBasis
    }
}

# 所有权判定（保守）：
#   1) 记录里的 PID 必须还在；2) 启动时间必须一致（PID 复用的唯一硬判据）；
#   3) 实例身份：记录/当前都有命令行指纹 → 必须一致；只有一边有指纹 → 退回可执行文件路径比较；
#      两边都拿不到可比对的身份 → 判定「无法确认」，不停止。
function Test-ProcessOwnership($entry) {
    if (-not $entry -or -not $entry.pid) { return [pscustomobject]@{ owned = $false; reason = 'missing-record'; identity = $null; marker = $false } }
    $identity = Get-ProcessIdentity ([int]$entry.pid)
    if (-not $identity) { return [pscustomobject]@{ owned = $false; reason = 'not-running'; identity = $null; marker = $false } }
    $marker = $false
    if ($identity.commandLine) {
        $marker = ($identity.commandLine -like '*multi-agent-backend-0.0.1-SNAPSHOT.jar*') -or ($identity.commandLine -like '*serve-local-h5.cjs*')
    }
    if (-not $entry.startTimeUtc -or -not $identity.startTimeUtc) {
        return [pscustomobject]@{ owned = $false; reason = 'start-time-unknown'; identity = $identity; marker = $marker }
    }
    if ([string]$entry.startTimeUtc -ne [string]$identity.startTimeUtc) {
        return [pscustomobject]@{ owned = $false; reason = 'start-time-mismatch'; identity = $identity; marker = $marker }
    }
    if ($entry.commandLineFingerprint -and $identity.commandLineFingerprint) {
        if ([string]$entry.commandLineFingerprint -ne [string]$identity.commandLineFingerprint) {
            return [pscustomobject]@{ owned = $false; reason = 'command-line-mismatch'; identity = $identity; marker = $marker }
        }
        return [pscustomobject]@{ owned = $true; reason = 'owned'; identity = $identity; marker = $marker }
    }
    if ($entry.executable -and $identity.executable) {
        if ([string]$entry.executable -ne [string]$identity.executable) {
            return [pscustomobject]@{ owned = $false; reason = 'image-mismatch'; identity = $identity; marker = $marker }
        }
        return [pscustomobject]@{ owned = $true; reason = 'owned-image'; identity = $identity; marker = $marker }
    }
    return [pscustomobject]@{ owned = $false; reason = 'identity-unverifiable'; identity = $identity; marker = $marker }
}

function Read-PidRecord {
    param([string]$Path = $pidFile)
    if (-not (Test-Path -LiteralPath $Path)) { return $null }
    try { return Get-Content -LiteralPath $Path -Raw -Encoding UTF8 | ConvertFrom-Json } catch { return $null }
}

function Write-PidRecord($record) {
    [System.IO.File]::WriteAllText($pidFile, ($record | ConvertTo-Json -Depth 6), $utf8)
}

# 启动记录文件：本次（D13）一份；旧版本（D12/D11）留下的记录也读一遍，
# 这样升级后 `-Stop` 仍能清掉上一版启动器拉起的进程（归属仍按三项身份判定，不会误杀）。
function Get-PidRecordPaths {
    $paths = New-Object System.Collections.Generic.List[string]
    foreach ($path in @($pidFile, (Join-Path $repo '.d12-local.pids.json'), (Join-Path $repo '.d11-local.pids.json'))) {
        if (Test-Path -LiteralPath $path) { $paths.Add($path) }
    }
    return $paths.ToArray()
}

# 停止本机启动记录里的进程：只停身份三项全中的，其余原样保留并解释原因。
function Stop-OwnedProcesses {
    $stopped = New-Object System.Collections.Generic.List[object]
    $skipped = New-Object System.Collections.Generic.List[object]
    $recordFound = $false
    foreach ($recordPath in (Get-PidRecordPaths)) {
        $recorded = Read-PidRecord $recordPath
        if (-not $recorded) { continue }
        $recordFound = $true
        foreach ($entry in @($recorded.processes)) {
            if (-not $entry) { continue }
            $verdict = Test-ProcessOwnership $entry
            if ($verdict.reason -eq 'not-running') {
                Write-Host ("{0} (PID {1}) 已不在运行" -f $entry.role, $entry.pid)
                continue
            }
            if (-not $verdict.owned) {
                $detail = $verdict.reason
                if ($verdict.reason -eq 'start-time-mismatch') { $detail = 'PID 已被其他进程复用（启动时间不符）' }
                elseif ($verdict.reason -eq 'command-line-mismatch') { $detail = '命令行与启动记录不符' }
                elseif ($verdict.reason -eq 'image-mismatch') { $detail = '可执行文件与启动记录不符' }
                elseif ($verdict.reason -eq 'start-time-unknown') { $detail = '读不到进程启动时间，无法确认归属' }
                elseif ($verdict.reason -eq 'identity-unverifiable') { $detail = '拿不到可比对的实例身份，无法确认归属' }
                Write-Host ("{0} (PID {1}) 不是本次启动的进程，未停止：{2}" -f $entry.role, $entry.pid, $detail)
                Write-Host ("      如确认要停止，请手动执行：Stop-Process -Id {0}" -f $entry.pid)
                $skipped.Add([pscustomobject]@{ role = $entry.role; pid = $entry.pid; reason = $verdict.reason })
                continue
            }
            try {
                Stop-Process -Id $entry.pid -Force -ErrorAction Stop
                Write-Host ("已停止 {0} (PID {1}，启动时间 {2})" -f $entry.role, $entry.pid, $entry.startTimeUtc)
                $stopped.Add([pscustomobject]@{ role = $entry.role; pid = $entry.pid; startTimeUtc = $entry.startTimeUtc })
            } catch {
                Write-Host ("停止 {0} (PID {1}) 失败：{2}" -f $entry.role, $entry.pid, $_.Exception.Message)
                $skipped.Add([pscustomobject]@{ role = $entry.role; pid = $entry.pid; reason = 'stop-failed' })
            }
        }
        Remove-Item -LiteralPath $recordPath -Force -ErrorAction SilentlyContinue
    }
    if (-not $recordFound) { Write-Host '没有找到本机启动记录，可能已经停止。' }
    return [pscustomobject]@{ stopped = $stopped.ToArray(); skipped = $skipped.ToArray(); recordFound = $recordFound }
}

# 端口占用只做「报告」，不按端口杀进程。
function Get-PortOwner([int]$port) {
    $lines = netstat -ano | Select-String -Pattern "127.0.0.1:$port\s+.*LISTENING"
    if (-not $lines) { return $null }
    return [int](($lines | Select-Object -First 1).Line -split '\s+' | Select-Object -Last 1)
}

function Describe-PortOwner([int]$port) {
    $owner = Get-PortOwner $port
    if (-not $owner) { return $null }
    $name = 'unknown'
    try { $name = (Get-Process -Id $owner).ProcessName } catch { }
    $listed = $false
    foreach ($recordPath in (Get-PidRecordPaths)) {
        $recorded = Read-PidRecord $recordPath
        if (-not $recorded) { continue }
        foreach ($entry in @($recorded.processes)) { if ($entry -and [int]$entry.pid -eq $owner) { $listed = $true } }
    }
    return [pscustomobject]@{ port = $port; pid = $owner; name = $name; inStartRecord = $listed }
}

if ($Stop) {
    $script:launcherStage = 'stop'
    $outcome = Stop-OwnedProcesses
    if (-not $outcome.recordFound) { $script:launcherStatus = 'stopped' }
    foreach ($port in @($BackendPort, $H5Port)) {
        $occupied = Describe-PortOwner $port
        if ($occupied) {
            Write-Host ("提示：端口 {0} 仍由 {1} (PID {2}) 占用，但它不在本机启动记录里，未停止。" -f $port, $occupied.name, $occupied.pid)
            Write-Host ("      确认那是你自己要停的进程后，请手动执行：Stop-Process -Id {0}" -f $occupied.pid)
        }
    }
    if (-not $outcome.recordFound) { Write-Host '（重复停止是安全的：没有记录时不做任何操作。）' }
    $script:launcherStatus = 'stopped'
    Write-LauncherStatus 'stopped' 'stop' '' ([ordered]@{ stopped = $outcome.stopped; skipped = $outcome.skipped; recordFound = $outcome.recordFound })
    return
}

function Read-LocalConfig([string]$path) {
    $map = [ordered]@{}
    if (-not (Test-Path -LiteralPath $path)) { return $map }
    foreach ($line in [System.IO.File]::ReadAllLines($path, $utf8)) {
        $trimmed = $line.Trim()
        if (-not $trimmed -or $trimmed.StartsWith('#')) { continue }
        $index = $trimmed.IndexOf('=')
        if ($index -lt 1) { continue }
        $map[$trimmed.Substring(0, $index).Trim()] = $trimmed.Substring($index + 1).Trim()
    }
    return $map
}

function Wait-Http([string]$url, [int]$TimeoutSeconds, [string]$label) {
    $startedAt = Get-Date
    $deadline = $startedAt.AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $response = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3
            if ($response.StatusCode -eq 200) {
                return [pscustomobject]@{ ok = $true; elapsedMs = [math]::Round(((Get-Date) - $startedAt).TotalMilliseconds) }
            }
        } catch { }
        Start-Sleep -Milliseconds 700
    }
    Write-Host "  等待 $label 超时（${TimeoutSeconds}s）：$url"
    return [pscustomobject]@{ ok = $false; elapsedMs = $null }
}

# 用当前宿主执行子脚本；参数以「干净的元素」传递，不再手工加引号。
function Invoke-ChildScript([string]$scriptPath, [string[]]$scriptArgs) {
    $hostExe = (Get-Process -Id $PID).Path
    if (-not $hostExe) { $hostExe = 'powershell.exe' }
    & $hostExe -NoProfile -ExecutionPolicy Bypass -File $scriptPath @scriptArgs | Out-Host
    return $LASTEXITCODE
}

# ==================== 服务端模型 Key：只注入 java 子进程，不落盘、不外溢 ====================
# 取值顺序：Key 文件（部署方的服务端私有配置）→ 环境变量 → 既有本机配置（兼容 D11 旧配置）。
# 取值后**立刻从本进程环境删除**，因此本进程后续拉起的任何子进程（mvn/npm 构建、mysql 客户端、
# H5 node、重启、失败清理）都拿不到 Key；只有拉起 java 的那一刻才短暂放回并立刻删除。
# 不写 .env.agent.local，也不写 logs/ 下的运行期属性文件。
function Remove-ServerKeyFromEnvironment {
    $present = -not [string]::IsNullOrEmpty([string]$env:DEEPSEEK_API_KEY)
    Remove-Item Env:\DEEPSEEK_API_KEY -ErrorAction SilentlyContinue
    return $present
}

$resolvedKey = ''
$keySource = 'none'
# -ServerApiKey 已停用：命令行明文会进进程表、日志与 shell 历史，只保留可读的拒绝提示。
if ($PSBoundParameters.ContainsKey('ServerApiKey')) {
    Write-Host '  -ServerApiKey 明文命令行入口已停用（D13）：命令行里的 Key 会进进程表与日志。'
    Write-Host '  请改用服务端环境变量 $env:DEEPSEEK_API_KEY = ''<Key>''，或用 -ServerKeyFile 指向服务端私有 Key 文件。'
    $script:launcherStage = 'config'
    Fail
}
if (-not [string]::IsNullOrWhiteSpace($ServerKeyFile)) {
    if (-not (Test-Path -LiteralPath $ServerKeyFile)) {
        Write-Host ("  指定的服务端 Key 文件不存在：{0}；已停止。" -f $ServerKeyFile)
        Fail
    }
    $rawKey = ([System.IO.File]::ReadAllLines((Resolve-Path -LiteralPath $ServerKeyFile).Path, $utf8) |
        Where-Object { $_.Trim() } | Select-Object -First 1)
    if ($rawKey) {
        $resolvedKey = [string]$rawKey
        $resolvedKey = $resolvedKey.Trim()
        if ($resolvedKey -match '^(?i)DEEPSEEK_API_KEY\s*=\s*(.*)$') { $resolvedKey = $Matches[1].Trim() }
        $keySource = 'key-file'
    }
} elseif (-not [string]::IsNullOrWhiteSpace([string]$env:DEEPSEEK_API_KEY)) {
    $resolvedKey = ([string]$env:DEEPSEEK_API_KEY).Trim()
    $keySource = 'environment'
}
# 关键一步：取值之后立刻清空自身环境（含部署方在 shell 里 export 的那一份），
# 这样「构建 / 数据库客户端 / H5 / 重启 / 失败清理」都没有继承的来源。
$environmentKeyScrubbed = Remove-ServerKeyFromEnvironment
# Key 卫生回执的默认值（各阶段进入后各自覆盖；没走到的阶段保持 false/null，避免回执撒谎）。
$keyAbsentBeforeDbClient = $false
$keyAbsentBeforeBuild = $false
$keyAbsentBeforeH5 = $null
$keyInLauncherEnvironmentAfterSpawn = $null
$keyInjectedIntoBackendEnv = $false

$script:launcherStage = 'config'
Write-Host '== 1) 本机配置、服务端模型 Key 与内部密钥 =='
$bootstrap = Join-Path $repo 'scripts/bootstrap-local-config.ps1'
$bootstrapArgs = @(
    '-ConfigPath', $ConfigPath,
    '-DbHost', $DbHost, '-DbPort', "$DbPort", '-Database', $Database, '-DbUser', $DbUser,
    '-BackendPort', "$BackendPort", '-H5Port', "$H5Port"
)
if ($DbPassword) { $bootstrapArgs += @('-DbPassword', $DbPassword) }
if ($MysqlClient) { $bootstrapArgs += @('-MysqlClient', $MysqlClient) }
if ($ServerBaseUrl) { $bootstrapArgs += @('-ServerBaseUrl', $ServerBaseUrl) }
if ($AgentModel) { $bootstrapArgs += @('-AgentModel', $AgentModel) }
$bootstrapExit = Invoke-ChildScript $bootstrap $bootstrapArgs
if ($bootstrapExit -ne 0) { Write-Host "配置引导失败（exit $bootstrapExit），已停止。"; Fail }

$config = Read-LocalConfig $ConfigPath
$DbHost = $config['DB_HOST']; $DbPort = [int]$config['DB_PORT']; $Database = $config['DB_NAME']
$DbUser = $config['DB_USER']; $DbPassword = $config['DB_PASSWORD']
$BackendPort = [int]$config['BACKEND_PORT']; $H5Port = [int]$config['H5_PORT']
$masterKey = $config['AGENT_CREDENTIAL_MASTER_KEY']
$jwtSecret = $config['JWT_SECRET']
$serverBaseUrl = if ($config['DEEPSEEK_BASE_URL']) { $config['DEEPSEEK_BASE_URL'] } else { 'https://api.deepseek.com' }
$agentModel = if ($config['AGENT_DEEPSEEK_MODEL']) { $config['AGENT_DEEPSEEK_MODEL'] } else { 'deepseek-flash' }
$agentEngine = if ($config['AGENT_ENGINE']) { $config['AGENT_ENGINE'] } else { 'native' }
$materialKeywords = if ($config['AGENT_MATERIAL_MODEL_KEYWORDS_ENABLED']) { $config['AGENT_MATERIAL_MODEL_KEYWORDS_ENABLED'] } else { 'false' }
$uploadDir = if ($config['UPLOAD_DIR']) { $config['UPLOAD_DIR'] } else { './uploads-local' }
if (-not $jwtSecret) { Write-Host '令牌密钥为空，停止。'; Fail }
# 兼容 D11 留下的本机配置：它可能把 Key 存在 DEEPSEEK_API_KEY 里。这里只读不写（不删除部署方原有文件）。
if (-not $resolvedKey) {
    $legacyKey = [string]$config['DEEPSEEK_API_KEY']
    if (-not [string]::IsNullOrWhiteSpace($legacyKey)) {
        $resolvedKey = $legacyKey.Trim()
        $keySource = 'existing-config'
        Write-Host '  提示：Key 来自既有 .env.agent.local（兼容 D11 旧配置）；建议改用环境变量注入，配置里的旧值不会被删除。'
    }
}
if ($keySource -eq 'none') { $keySource = 'missing' }
$serverKeyPresent = -not [string]::IsNullOrWhiteSpace([string]$resolvedKey)
# 旧配置兜底取到的 Key 同样只留在内存变量里：再清一次自身环境（防御性，正常路径此时已经是空的）。
$null = Remove-ServerKeyFromEnvironment
if (-not $serverKeyPresent) {
    Write-Host '  服务端模型 Key 未提供：本次启动后模型状态为 NOT_CONFIGURED（答疑/规划入口 40911），资料原文与历史仍可用。'
    Write-Host '  注入方式：$env:DEEPSEEK_API_KEY = ''<服务端 Key>'' 后重跑，或用 -ServerKeyFile <服务端私有 Key 文件>。'
} else {
    Write-Host ("  服务端模型 Key：已注入（来源={0}；只进 java 后端子进程的环境变量，启动器自身环境已清空，不落盘、不进命令行）" -f $keySource)
}

$script:launcherStage = 'database'
Write-Host '== 2) 数据库 =='
# Key 卫生（D13）：数据库客户端是外部子进程，先清一次自身环境（正常路径此时已经是空的）。
$null = Remove-ServerKeyFromEnvironment; $keyAbsentBeforeDbClient = [string]::IsNullOrEmpty([string]$env:DEEPSEEK_API_KEY)
$client = $config['MYSQL_CLIENT']
if (-not $client) { $client = $MysqlClient }
if (-not $client -or -not (Test-Path -LiteralPath $client)) {
    $onPath = Get-Command mysql -ErrorAction SilentlyContinue
    if ($onPath) { $client = $onPath.Source }
}
if ($client -and (Test-Path -LiteralPath $client)) {
    $saved = $env:MYSQL_PWD
    $env:MYSQL_PWD = $DbPassword
    $exists = (& $client "--host=$DbHost" "--port=$DbPort" "--user=$DbUser" -B -N -e "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='$Database';" 2>&1 | Out-String).Trim()
    if ($exists -eq $Database) {
        Write-Host "  数据库已存在：$DbHost`:$DbPort/$Database（表结构含 V013 资料检索索引迁移，由后端首次启动自动建立/补齐）"
    } else {
        $create = & $client "--host=$DbHost" "--port=$DbPort" "--user=$DbUser" -e "CREATE DATABASE $Database CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;" 2>&1
        $createExit = $LASTEXITCODE
        if ($createExit -ne 0) {
            $env:MYSQL_PWD = $saved
            Write-Host "  建库失败（exit $createExit）：$create"
            Write-Host "  请先用管理员账号创建空库 $Database（utf8mb4），或换用有 CREATE 权限的账号后重跑。"
            Fail
        }
        Write-Host "  已创建空库：$DbHost`:$DbPort/$Database"
    }
    $env:MYSQL_PWD = $saved
} else {
    Write-Host "  未找到 mysql 客户端：请自行创建空库 $Database（utf8mb4）后重跑；表与演示数据仍由后端自动建立。"
}

$script:launcherStage = 'build'
Write-Host '== 3) 后端 jar 与 H5 产物 =='
# Key 卫生（D13）：构建会派生子进程（mvn→java、npm→node）。进入构建前再清一次自身环境，
# 保证构建链拿不到服务端 Key（回执里 byBuild/byDbClient/byH5 三处都据此断言）。
$null = Remove-ServerKeyFromEnvironment; $keyAbsentBeforeBuild = [string]::IsNullOrEmpty([string]$env:DEEPSEEK_API_KEY)
# mvn / npm 会把进度和弃用警告写到 stderr；$ErrorActionPreference='Stop' 下这些会被当成终止错误，
# 让构建「看起来失败但产物其实已经生成」。构建期间临时放宽，并显式检查退出码。
$previousEap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try {
    if (-not (Test-Path -LiteralPath $jar)) {
        if ($SkipBuild) { Write-Host "缺失 $jar 且指定了 -SkipBuild，停止。"; Fail }
        Write-Host '  构建后端（首次需要下载依赖，几分钟）…'
        Push-Location $backendDir
        try {
            $mvn = Get-Command mvn -ErrorAction SilentlyContinue
            if ($mvn) {
                & $mvn.Source '-B' 'package' '-DskipTests' 2>&1 | Select-Object -Last 5 | ForEach-Object { "    $_" }
                $buildExit = $LASTEXITCODE
            } elseif (Test-Path (Join-Path $backendDir 'mvnw.cmd')) {
                & (Join-Path $backendDir 'mvnw.cmd') '-B' 'package' '-DskipTests' 2>&1 | Select-Object -Last 5 | ForEach-Object { "    $_" }
                $buildExit = $LASTEXITCODE
            } else {
                Write-Host '  既没有 mvn，也没有 mvnw.cmd：请安装 Maven 3.9+ 或使用候选包里的 mvnw.cmd。'; Fail
            }
        } finally { Pop-Location }
        if ($buildExit -ne 0) { Write-Host "  后端构建失败（exit $buildExit），停止。"; Fail }
        if (-not (Test-Path -LiteralPath $jar)) { Write-Host '  构建后仍找不到 jar，停止。'; Fail }
    } else {
        Write-Host "  后端 jar 已存在"
    }
    if (-not (Test-Path -LiteralPath (Join-Path $h5Dir 'index.html'))) {
        if ($SkipH5Build) { Write-Host "缺失 H5 产物且指定了 -SkipH5Build，跳过前端。" }
        else {
            Write-Host '  构建 H5（首次需要 npm 依赖，几分钟；默认同源 /api）…'
            Push-Location $frontendDir
            try {
                if (-not (Test-Path 'node_modules')) {
                    & npm 'ci' 2>&1 | Select-Object -Last 3 | ForEach-Object { "    $_" }
                    $npmExit = $LASTEXITCODE
                    if ($npmExit -ne 0) { Write-Host "  npm ci 失败（exit $npmExit，缺依赖时请检查网络或 npm 缓存），停止。"; Fail }
                }
                $env:VITE_API_BASE_URL = '/api'
                & npm 'run' 'build:h5' 2>&1 | Select-Object -Last 3 | ForEach-Object { "    $_" }
                $h5Exit = $LASTEXITCODE
            } finally { Pop-Location }
            if ($h5Exit -ne 0) { Write-Host "  H5 构建失败（exit $h5Exit），停止。"; Fail }
        }
    }
} finally {
    $ErrorActionPreference = $previousEap
}
$h5ReadyDir = Test-Path -LiteralPath (Join-Path $h5Dir 'index.html')

$script:launcherStage = 'backend'
Write-Host '== 4) 启动后端 =='
# 端口被别的进程占着时不「假装启动成功」：新手最容易踩的坑是上次没停干净或另有一个旧后端。
foreach ($port in @($BackendPort, $H5Port)) {
    $occupied = Describe-PortOwner $port
    if ($occupied) {
        Write-Host "  端口 $port 已被占用：$($occupied.name) (PID $($occupied.pid))"
        if ($occupied.inStartRecord) {
            Write-Host "  这是上一次启动留下的进程，请先运行：powershell -NoProfile -File .\start-local.ps1 -Stop"
        } else {
            Write-Host '  该进程不在本机启动记录里：本脚本不会停止它，请自行确认后处理。'
        }
        Write-Host "  或者换端口重跑：-BackendPort 19281 -H5Port 19293"
        Fail
    }
}

# ==================== 必须落盘的密钥：先验证文件权限，再写入 ====================
$jdbc = "jdbc:mysql://${DbHost}:${DbPort}/${Database}?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"

# 空口令没法用环境变量表达（PowerShell 里 $env:X = '' 等于删除该变量，Spring 会退回 yaml 里的默认口令），
# 所以运行期配置写进一个本机文件，再通过 --spring.config.additional-location 指过去：
#   * 命令行只剩路径，不含任何密钥值；
#   * 空口令、含空格的口令都能正确表达；
#   * 文件在 logs/ 下，被 .gitignore 忽略，不进源码、候选包与快照；
#   * 写入前先落实并验证 ACL（只允许当前用户），失败则停止，不留下可被其他账号读取的密钥。
#   * 服务端模型 Key **不在**这里：它只经后端子进程环境变量传入。
$runtimeDir = Join-Path $logDir 'd13-runtime'
New-Item -ItemType Directory -Force -Path $runtimeDir | Out-Null
$runtimeFile = Join-Path $runtimeDir 'application-demo.properties'
function ConvertTo-PropertiesValue([string]$value) {
    if ($null -eq $value) { return '' }
    # .properties 里反斜杠是转义符：Windows 路径必须成对写。
    return ($value -replace '\\', '\\\\')
}
$runtimeLines = @(
    '# D12 本地运行期配置（由 start-local.ps1 生成；含必须落盘的密钥，禁止提交或外传）',
    '# 服务端模型 Key 不在本文件：由部署方通过环境变量注入后端子进程。',
    ('spring.datasource.url=' + (ConvertTo-PropertiesValue $jdbc)),
    ('spring.datasource.username=' + (ConvertTo-PropertiesValue $DbUser)),
    ('spring.datasource.password=' + (ConvertTo-PropertiesValue $DbPassword)),
    ('security.jwt.secret=' + (ConvertTo-PropertiesValue $jwtSecret)),
    ('agent.credential.master-key=' + (ConvertTo-PropertiesValue $masterKey)),
    ('app.upload-dir=' + (ConvertTo-PropertiesValue $uploadDir)),
    ('agent.engine=' + (ConvertTo-PropertiesValue $agentEngine)),
    ('agent.native.deepseek.model=' + (ConvertTo-PropertiesValue $agentModel)),
    ('agent.material.model-keywords-enabled=' + (ConvertTo-PropertiesValue $materialKeywords)),
    ('model.deepseek.base-url=' + (ConvertTo-PropertiesValue $serverBaseUrl))
)
try {
    $runtimeAcl = Protect-SecretFile -Path $runtimeFile
} catch {
    Write-Host ''
    Write-Host ("  运行期配置的文件权限未落实，已停止：{0}" -f $runtimeFile)
    Write-Host ("  " + $_.Exception.Message)
    Fail
}
try {
    [System.IO.File]::WriteAllText($runtimeFile, (($runtimeLines -join "`r`n") + "`r`n"), $utf8)
} catch {
    Write-Host ("  写运行期配置失败：{0}；已停止。" -f $_.Exception.Message)
    Fail
}

# 服务端 Key 的注入窗口（D13 的核心修复）：
# 只把 Key 放进**本次 java 子进程**的环境。做法是先把 Key 放回启动器自身环境，紧接着 Start-Process
# 创建进程（Windows 在 CreateProcess 时把环境块复制一份给子进程），然后立刻删除自身环境里的 Key。
# 于是：java 拿得到 Key；启动器之后拉起的任何进程（H5 node、重启、失败清理）都拿不到。
# 这个窗口里不做任何别的事（不写文件、不调外部命令），窗口之外自身环境始终没有 Key。
$keyInjectedIntoBackendEnv = $false
try {
    if ($serverKeyPresent) { $env:DEEPSEEK_API_KEY = $resolvedKey; $keyInjectedIntoBackendEnv = $true }

    # Start-Process 会把数组元素用空格拼成一个命令行，因此**只对含空格的路径**加引号；
    # 密钥类参数不走这里（全部由环境变量 / 运行期配置文件传递）。
    $backendArgs = @(
        '-jar', ('"' + $jar + '"'),
        "--server.port=$BackendPort",
        '--spring.profiles.active=demo',
        '--spring.config.additional-location=optional:file:./logs/d13-runtime/',
        '--app.env-imports=optional:file:./.env.disabled[.properties]',
        '--oss.enabled=false',
        ('--logging.file.name="' + $logDir + '\local-backend.log"')
    )
    $backendProcess = Start-Process -FilePath 'java' -PassThru -WindowStyle Hidden -WorkingDirectory $repo `
        -ArgumentList $backendArgs `
        -RedirectStandardOutput (Join-Path $logDir 'local-backend.out') `
        -RedirectStandardError (Join-Path $logDir 'local-backend.err')
} finally {
    # 无论 Start-Process 成功与否，都立刻清掉自身环境里的 Key，并核对「清干净了」。
    $null = Remove-ServerKeyFromEnvironment
    $keyInLauncherEnvironmentAfterSpawn = -not [string]::IsNullOrEmpty([string]$env:DEEPSEEK_API_KEY)
}

# 先落记录再等就绪：即使本次启动中途失败，-Stop 也能只清掉自己启动的进程。
$record = [ordered]@{
    candidate = $candidateId
    startedAt = (Get-Date).ToString('o')
    launcher = 'start-local.ps1'
    backendPort = $BackendPort
    h5Port = if ($h5ReadyDir -and -not $NoServeH5) { $H5Port } else { $null }
    database = $Database
    processes = @()
}
$backendIdentity = Get-RecordedIdentity $backendProcess.Id
if ($backendIdentity) {
    $backendIdentity.role = 'backend'
    $record.processes += $backendIdentity
}
Write-PidRecord $record

$health = Wait-Http "http://127.0.0.1:$BackendPort/health" 90 'health'
$ready = Wait-Http "http://127.0.0.1:$BackendPort/ready" $ReadyTimeoutSeconds 'ready'
if (-not $ready.ok) {
    Write-Host "  后端未就绪，已停止。日志：$logDir\local-backend.log"
    Stop-OwnedProcesses | Out-Null
    Fail
}
Write-Host ("  后端就绪：http://127.0.0.1:{0}  （/ready {1} ms）" -f $BackendPort, $ready.elapsedMs)

$script:launcherStage = 'server-model'
Write-Host '== 5) 服务端模型公开状态 =='
# D12 口径：读状态不会调用供应商；缺 Key 只提示，不阻塞启动（资料原文与历史仍可用）。
$readiness = $null
try { $readiness = Invoke-RestMethod -Uri "http://127.0.0.1:$BackendPort/agent/model/readiness" -TimeoutSec 10 } catch { }
$serverModelStatus = $null
$serverModelUsable = $null
$serverModelError = $null
if ($readiness -and $readiness.data) {
    $serverModelStatus = [string]$readiness.data.status
    $serverModelUsable = [bool]$readiness.data.usable
    $serverModelError = $readiness.data.error
    Write-Host ("  status={0} usable={1} error={2}" -f $serverModelStatus, $serverModelUsable, $(if ($serverModelError) { $serverModelError } else { 'null' }))
    if ($serverModelStatus -eq 'NOT_CONFIGURED') {
        Write-Host '  提示：未配置服务端模型 Key 或型号/端点无效 —— 答疑与规划入口返回 40911。'
        Write-Host '        资料库上传与原文查看、历史记录、练习不受影响；注入 Key 后重启即可恢复。'
    } elseif ($serverModelStatus -eq 'UNAVAILABLE') {
        Write-Host ("  提示：最近一次生成失败（{0}）。可重新提交请求，成功后恢复。" -f $serverModelError)
    }
} else {
    Write-Host '  读取 /agent/model/readiness 失败：不影响资料与历史，但模型状态未知。'
}

$script:launcherStage = 'h5'
Write-Host '== 6) 同源 H5 =='
$h5Process = $null
$apiProbe = $null
if ($NoServeH5 -or -not $h5ReadyDir) {
    Write-Host '  未启动 H5（-NoServeH5 或缺少产物）。后端地址：http://127.0.0.1:' + $BackendPort
} else {
    # Key 卫生（D13）：H5 是 node 子进程，绝不能继承服务端 Key（它只需要端口与静态目录）。
    $null = Remove-ServerKeyFromEnvironment; $keyAbsentBeforeH5 = [string]::IsNullOrEmpty([string]$env:DEEPSEEK_API_KEY)
    $env:H5_DIR = $h5Dir; $env:H5_PORT = "$H5Port"; $env:BACKEND_PORT = "$BackendPort"
    $h5Process = Start-Process -FilePath 'node' -PassThru -WindowStyle Hidden -WorkingDirectory $repo `
        -ArgumentList @('scripts/serve-local-h5.cjs') `
        -RedirectStandardOutput (Join-Path $logDir 'local-h5.out') `
        -RedirectStandardError (Join-Path $logDir 'local-h5.err')
    $h5Identity = Get-RecordedIdentity $h5Process.Id
    if ($h5Identity) {
        $h5Identity.role = 'h5'
        $record.processes += $h5Identity
        Write-PidRecord $record
    }
    $h5Ready = Wait-Http "http://127.0.0.1:$H5Port/" 60 'h5'
    if (-not $h5Ready.ok) {
        Write-Host '  H5 未就绪，已停止。'
        Stop-OwnedProcesses | Out-Null
        Fail
    }
    try { $apiProbe = Invoke-RestMethod -Uri "http://127.0.0.1:$H5Port/api/health" -TimeoutSec 10 } catch { }
    Write-Host ("  H5 就绪：http://127.0.0.1:{0}   （同源 /api/health code={1}）" -f $H5Port, $(if ($apiProbe) { $apiProbe.code } else { 'n/a' }))
}

Write-PidRecord $record

$script:launcherStage = 'ready'
$script:launcherStatus = 'ready'
Write-Host ''
Write-Host '================ D13 本地演示已就绪 ================'
if ($h5ReadyDir -and -not $NoServeH5) {
    Write-Host ("  浏览器打开：http://127.0.0.1:{0}" -f $H5Port)
} else {
    Write-Host ("  后端地址：http://127.0.0.1:{0}（前端未启动）" -f $BackendPort)
}
Write-Host ("  后端接口：http://127.0.0.1:{0}/health   就绪检查：/ready" -f $BackendPort)
Write-Host ("  服务端模型：{0}（型号 {1}，整台实例共用；{2}）" -f $(if ($serverModelStatus) { $serverModelStatus } else { 'unknown' }), $agentModel, $(if ($serverKeyPresent) { 'Key 已注入 java 后端子进程（不落盘、不外溢）' } else { '未注入 Key' }))
Write-Host ("  数据库  ：{0}:{1}/{2}   资料目录：{3}" -f $DbHost, $DbPort, $Database, $uploadDir)
Write-Host '  下一步  ：注册账号（手机号格式即可，不发短信）→ 星图答疑 / 我的 → 开发者 → 星图资料库（上传并查看原文）'
Write-Host '  自定义后端地址：只在 README「自定义后端地址」一节说明；同源部署保持默认 /api 即可'
Write-Host ("  停止    ：powershell -NoProfile -File .\start-local.ps1 -Stop")
Write-Host ("  日志    ：{0}" -f $logDir)
Write-Host '=================================================='

# 机器可读回执（纯 ASCII 键名，供验证脚本核对；不含任何密钥值）。
$startupReceipt = [ordered]@{
    candidateId = $candidateId
    launcher = 'start-local.ps1'
    backendPort = $BackendPort
    h5Port = if ($h5ReadyDir -and -not $NoServeH5) { $H5Port } else { $null }
    database = $Database
    uploadDir = $uploadDir
    agentEngine = $agentEngine
    agentModel = $agentModel
    serverKeyPresent = $serverKeyPresent
    serverKeySource = $keySource
    serverKeyPersisted = $false
    keyInEnvironmentOnly = $true
    # D13：Key 作用域与继承证据（全部是布尔值，不含 Key 值本身）。
    serverKeyScope = 'backend-java-process-only'
    serverKeyInjectedIntoBackendEnv = [bool]$keyInjectedIntoBackendEnv
    serverKeyInLauncherEnvAfterSpawn = [bool]$keyInLauncherEnvironmentAfterSpawn
    serverKeyScrubbedAtSource = [bool]$environmentKeyScrubbed
    serverKeyAbsentBeforeDbClient = [bool]$keyAbsentBeforeDbClient
    serverKeyAbsentBeforeBuild = [bool]$keyAbsentBeforeBuild
    serverKeyAbsentBeforeH5 = $keyAbsentBeforeH5
    serverKeyRejectedFromCommandLine = $false
    runtimeConfigFile = 'logs/d13-runtime/application-demo.properties'
    runtimeFileCarriesServerKey = $false
    configFileCarriesServerKey = [bool]$config['DEEPSEEK_API_KEY']
    configAclOk = $null
    runtimeAclOk = [bool]$runtimeAcl.ok
    serverModelStatus = $serverModelStatus
    serverModelUsable = $serverModelUsable
    serverModelError = $serverModelError
    readyMs = $ready.elapsedMs
    apiHealthCode = if ($apiProbe) { $apiProbe.code } else { $null }
    pidFile = $pidFile
    processes = @($record.processes | ForEach-Object { [ordered]@{ role = $_.role; pid = $_.pid; startTimeUtc = $_.startTimeUtc } })
}
Write-Host ('D13-STARTUP ' + ($startupReceipt | ConvertTo-Json -Compress -Depth 5))

# 启动器自己记下本次结果：ready / failed / stopped（不含密钥值）。
if ($script:launcherStatus -eq 'stopped') {
    # 停止路径已在上面写过状态
} elseif ($script:launcherStatus -eq 'ready') {
    Write-LauncherStatus 'ready' 'ready' '' ([ordered]@{
        readyMs = if ($ready) { $ready.elapsedMs } else { $null }
        apiHealthCode = if ($apiProbe) { $apiProbe.code } else { $null }
        serverKeyPresent = $serverKeyPresent
        serverKeySource = $keySource
        serverKeyPersisted = $false
        serverKeyScope = 'backend-java-process-only'
        serverKeyInLauncherEnvAfterSpawn = [bool]$keyInLauncherEnvironmentAfterSpawn
        serverModelStatus = $serverModelStatus
        serverModelError = $serverModelError
        runtimeAclOk = [bool]$runtimeAcl.ok
        processes = @($record.processes | ForEach-Object { [ordered]@{ role = $_.role; pid = $_.pid; startTimeUtc = $_.startTimeUtc } })
    })
} else {
    Write-LauncherStatus 'failed' $script:launcherStage 'exited before ready'
}
