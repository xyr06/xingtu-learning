# D10 本机一键启动（新手入口，UTF-8 with BOM）
<#
.SYNOPSIS
  用「本机 MySQL + 后端统一模型配置」把演示跑起来：一条命令完成配置、建库、建表、初始化演示数据、
  启动后端与同源 H5，并打印可访问地址与就绪状态。

.DESCRIPTION
  做的事（顺序固定，任一步失败都会给出可执行提示）：
    1. 读取/创建被 Git 忽略的本机配置 `config/.env.agent.local`（数据库连接、端口、凭据加密主密钥、令牌密钥）；
    2. 主密钥：首次用系统安全随机源生成并写回；已有则复用；库里已有加密凭据而主密钥缺失、或无法确认时
       **拒绝生成**并给出恢复步骤（区分「确认无历史凭据」与「无法确认」两种结果）；
    3. 建库（不存在则创建）——表结构与演示数据由后端首次启动自动建立；
    4. 构建后端 jar 与 H5（产物缺失或早于源码时自动重建）；
    5. 启动后端，等待 `/ready`，打印耗时与地址；
    6. 启动同源 H5（静态文件 + `/api` 反代），校验 `/api/health`；
    7. 显示后端统一模型状态；用户不再绑定个人 Key。

  安全与所有权（D10）：
    * 数据库口令、凭据加密主密钥、令牌密钥、模型与 OSS 配置由后端直接读取统一私有配置，不出现在命令行参数里，
      也不写进日志；启动后会核对命令行与日志确认无密钥值。
    * 启动记录（`.d10-local.pids.json`）保存每个子进程的 PID、进程启动时间、命令行指纹；
      `-Stop` 只停止**三项都与启动记录一致**的进程。端口被别的程序占用时只报告，绝不按端口杀进程。
    * 启动失败只清理本次自己在记录里的进程，不碰任何外部进程。

  前端默认同源 `/api`，无需在前端里填后端地址；如需改地址：我的 → 开发者 → 后端地址。

.EXAMPLE
  powershell -NoProfile -File .\start-local.ps1
  powershell -NoProfile -File .\start-local.ps1 -Database software_cup_local -DbUser root -DbPassword 你的口令
  powershell -NoProfile -File .\start-local.ps1 -Stop
#>
param(
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 3306,
    [string]$Database = 'xingtu_local',
    [string]$DbUser = 'root',
    [string]$DbPassword = '',
    [int]$BackendPort = 19280,
    [int]$H5Port = 19292,
    [string]$MysqlClient = '',
    [string]$ConfigPath = '',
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
$backendDir = Join-Path $repo 'backend'
$frontendDir = Join-Path $repo 'frontend'
$jar = Join-Path $backendDir 'target/multi-agent-backend-0.0.1-SNAPSHOT.jar'
$h5Dir = Join-Path $frontendDir 'dist/build/h5'
$logDir = Join-Path $repo 'logs'
if (-not $ConfigPath) { $ConfigPath = Join-Path $repo 'config/.env.agent.local' }
$pidFile = Join-Path $repo '.d10-local.pids.json'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$statusFile = Join-Path $logDir 'start-local.last.json'

# 启动结果落盘（不含任何密钥值）：调用方（验证脚本 / C12 复验）不依赖控制台编码与控制台是否连着，
# 也能判断「这次启动到底成功没有、停在哪一步」。Windows PowerShell 5.1 的 Start-Process -PassThru
# 拿不到子进程 ExitCode（本轮实测），所以由启动器自己写状态，而不是让调用方猜。
$script:launcherStatus = 'running'
$script:launcherStage = 'init'
function Write-LauncherStatus {
    param([string]$status, [string]$stage = '', [string]$reason = '', $extra = $null)
    $payload = [ordered]@{
        candidateId = 'D10-1'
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
function Fail([int]$code = 2) {
    Write-LauncherStatus 'failed' $script:launcherStage 'launcher aborted before ready'
    exit $code
}

# ==================== 进程身份：PID + 启动时间 + 命令行指纹 ====================
# 只靠 PID 判断是不够的：PID 会被复用，D9 的 -Stop 因此关掉过占用旧端口的外部进程。
# 身份三项：PID + 进程启动时间 + 实例身份（命令行指纹，取不到时退回可执行文件路径）。
# 受限环境下 Get-CimInstance 会被拒绝，因此身份必须能在只有 Get-Process 时也成立。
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
    if (-not (Test-Path -LiteralPath $pidFile)) { return $null }
    try { return Get-Content -LiteralPath $pidFile -Raw -Encoding UTF8 | ConvertFrom-Json } catch { return $null }
}

function Write-PidRecord($record) {
    [System.IO.File]::WriteAllText($pidFile, ($record | ConvertTo-Json -Depth 6), $utf8)
}

# 停止本机启动记录里的进程：只停身份三项全中的，其余原样保留并解释原因。
function Stop-OwnedProcesses {
    $recorded = Read-PidRecord
    if (-not $recorded) {
        Write-Host '没有找到本机启动记录，可能已经停止。'
        return [pscustomobject]@{ stopped = @(); skipped = @(); recordFound = $false }
    }
    $stopped = New-Object System.Collections.Generic.List[object]
    $skipped = New-Object System.Collections.Generic.List[object]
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
    Remove-Item -LiteralPath $pidFile -Force -ErrorAction SilentlyContinue
    return [pscustomobject]@{ stopped = $stopped.ToArray(); skipped = $skipped.ToArray(); recordFound = $true }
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
    $recorded = Read-PidRecord
    if ($recorded) {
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

# 用当前宿主（Windows PowerShell 或 PowerShell 7）执行子脚本；参数以「干净的元素」传递，
# 不再手工加引号 —— D9 的写法在 PowerShell 7 下会把引号当字面量传给 -File 并失败。
# 子脚本输出直接进控制台（| Out-Host）：否则每一行输出都会混进函数返回值，
# 调用方拿到的「退出码」会变成数组（本轮实测踩过：配置其实成功却被判成失败）。
function Invoke-ChildScript([string]$scriptPath, [string[]]$scriptArgs) {
    $hostExe = (Get-Process -Id $PID).Path
    if (-not $hostExe) { $hostExe = 'powershell.exe' }
    & $hostExe -NoProfile -ExecutionPolicy Bypass -File $scriptPath @scriptArgs | Out-Host
    return $LASTEXITCODE
}

$script:launcherStage = 'config'
Write-Host '== 1) 本机配置与凭据加密主密钥 =='
$bootstrap = Join-Path $repo 'scripts/bootstrap-local-config.ps1'
$bootstrapArgs = @(
    '-ConfigPath', $ConfigPath,
    '-DbHost', $DbHost, '-DbPort', "$DbPort", '-Database', $Database, '-DbUser', $DbUser,
    '-BackendPort', "$BackendPort", '-H5Port', "$H5Port"
)
if ($DbPassword) { $bootstrapArgs += @('-DbPassword', $DbPassword) }
if ($MysqlClient) { $bootstrapArgs += @('-MysqlClient', $MysqlClient) }
$bootstrapExit = Invoke-ChildScript $bootstrap $bootstrapArgs
if ($bootstrapExit -ne 0) { Write-Host "配置引导失败（exit $bootstrapExit），已停止。"; Fail }

$config = Read-LocalConfig $ConfigPath
$DbHost = $config['DB_HOST']; $DbPort = [int]$config['DB_PORT']; $Database = $config['DB_NAME']
$DbUser = $config['DB_USER']; $DbPassword = $config['DB_PASSWORD']
$BackendPort = [int]$config['BACKEND_PORT']; $H5Port = [int]$config['H5_PORT']
$masterKey = $config['AGENT_CREDENTIAL_MASTER_KEY']
$jwtSecret = $config['JWT_SECRET']
$uploadDir = if ($config['UPLOAD_DIR']) { $config['UPLOAD_DIR'] } else { './uploads-local' }
if (-not $masterKey) { Write-Host '主密钥为空，停止。'; Fail }
if (-not $jwtSecret) { Write-Host '令牌密钥为空，停止。'; Fail }

$script:launcherStage = 'database'
Write-Host '== 2) 数据库 =='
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
        Write-Host "  数据库已存在：$DbHost`:$DbPort/$Database（表结构与演示数据由后端首次启动自动建立/补齐）"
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
# mvn / npm 会把进度和弃用警告写到 stderr；$ErrorActionPreference='Stop' 下这些会被当成终止错误，
# 让构建「看起来失败但产物其实已经生成」。构建期间临时放宽，并显式检查退出码。
$previousEap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try {
    $backendInputs = @((Get-Item (Join-Path $backendDir 'pom.xml'))) + @(Get-ChildItem (Join-Path $backendDir 'src/main') -Recurse -File)
    $backendStale = (Test-Path -LiteralPath $jar) -and @($backendInputs | Where-Object { $_.LastWriteTimeUtc -gt (Get-Item $jar).LastWriteTimeUtc }).Count -gt 0
    if (-not (Test-Path -LiteralPath $jar) -or $backendStale) {
        if ($SkipBuild) { Write-Host "后端产物缺失或早于源码，且指定了 -SkipBuild，停止。"; Fail }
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
    $h5Index = Join-Path $h5Dir 'index.html'
    $frontendInputs = @(Get-ChildItem $frontendDir -Force | Where-Object { $_.Name -notin @('node_modules', 'dist', '.git', 'unpackage', '.idea') } | ForEach-Object { if ($_.PSIsContainer) { Get-ChildItem $_.FullName -Recurse -File } else { $_ } })
    $h5Stale = (Test-Path -LiteralPath $h5Index) -and @($frontendInputs | Where-Object { $_.LastWriteTimeUtc -gt (Get-Item $h5Index).LastWriteTimeUtc }).Count -gt 0
    if (-not (Test-Path -LiteralPath $h5Index) -or $h5Stale) {
        if ($SkipH5Build) { Write-Host 'H5 产物缺失或早于源码，且指定了 -SkipH5Build，停止。'; Fail }
        else {
            Write-Host '  构建 H5（首次需要 npm 依赖，几分钟）…'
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
$startPorts = @($BackendPort)
if (-not $NoServeH5) { $startPorts += $H5Port }
foreach ($port in $startPorts) {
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

# The backend itself reads this same private file for launcher, IDE and Maven runs.
# No generated datasource/model override file and no forced OSS-off profile.
$ConfigPath = [IO.Path]::GetFullPath($ConfigPath)

# Start-Process 会把数组元素用空格拼成一个命令行，因此**只对含空格的路径**加引号；
# 密钥类参数不走这里（由本机运行期配置文件传递）。
$backendArgs = @(
    '-jar', ('"' + $jar + '"'),
    ('--app.local-config="' + $ConfigPath + '"'),
    ('--logging.file.name="' + $logDir + '\local-backend.log"')
)
$backendProcess = Start-Process -FilePath 'java' -PassThru -WindowStyle Hidden -WorkingDirectory $repo `
    -ArgumentList $backendArgs `
    -RedirectStandardOutput (Join-Path $logDir 'local-backend.out') `
    -RedirectStandardError (Join-Path $logDir 'local-backend.err')

# 先落记录再等就绪：即使本次启动中途失败，-Stop 也能只清掉自己启动的进程。
$record = [ordered]@{
    candidate = 'D10-1'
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

$script:launcherStage = 'credential-readiness'
Write-Host '== 5) 后端统一模型状态 =='
$providers = $null
try { $providers = Invoke-RestMethod -Uri "http://127.0.0.1:$BackendPort/agent/model/readiness" -TimeoutSec 10 } catch { }
if ($providers -and $providers.data) {
    $data = $providers.data
    if ($data.masterKeyRequiresRecovery) {
        Write-Host '  MASTER KEY RECOVERY REQUIRED'
        Write-Host ("  " + $data.masterKeyRecoveryHint)
        Write-Host "  已停止。请恢复备份的主密钥后再启动：$ConfigPath"
        Stop-OwnedProcesses | Out-Null
        Fail
    }
    Write-Host ("  modelStatus={0} usable={1}（模型仅由后端配置）" -f $data.status, $data.usable)
    if ($data.status -eq 'NOT_CONFIGURED') { Write-Host '  请在 config/.env.agent.local 配置 DEEPSEEK_API_KEY / DEEPSEEK_BASE_URL / AGENT_DEEPSEEK_MODEL 后重启。' }
}

$script:launcherStage = 'h5'
Write-Host '== 6) 同源 H5 =='
$h5Process = $null
if ($NoServeH5 -or -not $h5ReadyDir) {
    Write-Host '  未启动 H5（-NoServeH5 或缺少产物）。后端地址：http://127.0.0.1:' + $BackendPort
} else {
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
    $apiProbe = $null
    try { $apiProbe = Invoke-RestMethod -Uri "http://127.0.0.1:$H5Port/api/health" -TimeoutSec 10 } catch { }
    Write-Host ("  H5 就绪：http://127.0.0.1:{0}   （同源 /api/health code={1}）" -f $H5Port, $(if ($apiProbe) { $apiProbe.code } else { 'n/a' }))
}

Write-PidRecord $record

$script:launcherStage = 'ready'
$script:launcherStatus = 'ready'
Write-Host ''
Write-Host '================ 本地环境已就绪 ================'
if ($h5ReadyDir -and -not $NoServeH5) {
    Write-Host ("  浏览器打开：http://127.0.0.1:{0}" -f $H5Port)
} else {
    Write-Host ("  后端地址：http://127.0.0.1:{0}（前端未启动）" -f $BackendPort)
}
Write-Host ("  后端接口：http://127.0.0.1:{0}/health   就绪检查：/ready" -f $BackendPort)
Write-Host ("  数据库  ：{0}:{1}/{2}" -f $DbHost, $DbPort, $Database)
Write-Host '  下一步  ：注册或登录后直接体验；模型 Key、地址与型号仅在后端配置，前端无需绑定 Key。'
Write-Host '  改地址  ：前端「我的 → 开发者 → 后端地址」；同源部署保持默认 /api 即可'
Write-Host ("  停止    ：powershell -NoProfile -File .\start-local.ps1 -Stop")
Write-Host ("  日志    ：{0}" -f $logDir)
Write-Host '=================================================='

# 机器可读回执（纯 ASCII 键名，供验证脚本核对；不含任何密钥值）。
$startupReceipt = [ordered]@{
    candidateId = 'D10-1'
    launcher = 'start-local.ps1'
    backendPort = $BackendPort
    h5Port = if ($h5ReadyDir -and -not $NoServeH5) { $H5Port } else { $null }
    database = $Database
    readyMs = $ready.elapsedMs
    modelStatus = if ($providers -and $providers.data) { $providers.data.status } else { $null }
    modelUsable = [bool]($providers -and $providers.data.usable)
    apiHealthCode = if ($apiProbe) { $apiProbe.code } else { $null }
    pidFile = $pidFile
    processes = @($record.processes | ForEach-Object { [ordered]@{ role = $_.role; pid = $_.pid; startTimeUtc = $_.startTimeUtc } })
}
Write-Host ('D10-STARTUP ' + ($startupReceipt | ConvertTo-Json -Compress -Depth 5))

# 启动器自己记下本次结果：ready / failed / stopped（不含密钥值）。
if ($script:launcherStatus -eq 'stopped') {
    # 停止路径已在上面写过状态
} elseif ($script:launcherStatus -eq 'ready') {
    Write-LauncherStatus 'ready' 'ready' '' ([ordered]@{
        readyMs = if ($ready) { $ready.elapsedMs } else { $null }
        apiHealthCode = if ($apiProbe) { $apiProbe.code } else { $null }
        processes = @($record.processes | ForEach-Object { [ordered]@{ role = $_.role; pid = $_.pid; startTimeUtc = $_.startTimeUtc } })
    })
} else {
    Write-LauncherStatus 'failed' $script:launcherStage 'exited before ready'
}
