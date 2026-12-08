# D12 本机配置引导：数据库 + 内部密钥（UTF-8 with BOM）
<#
.SYNOPSIS
  创建/补全被 Git 忽略的本机配置文件 `.env.agent.local`：数据库连接、端口、资料目录、
  内部密钥（令牌密钥、归档用主密钥），并在写入前落实并验证 Windows 文件权限。

.DESCRIPTION
  D12 口径（相对 D11 的变化）：
    * **不写服务端模型 Key**：DEEPSEEK_API_KEY 由部署方通过环境变量（或 Key 文件）注入，
      由 start-local.ps1 在拉起后端时交给后端子进程；本配置只保留 D11 遗留的旧值（不删除、不改写），
      没有旧值就不新增该行。
    * 本机配置仍被 `.gitignore` 的 `.env.*` 规则忽略，不进源码、候选包与快照。

  做的事：
    1. 配置项缺失就用默认值补齐（数据库连接、端口、资料目录、型号/引擎）；
    2. 内部密钥缺失就用系统安全随机源生成并写回：`JWT_SECRET`（登录令牌）、
       `AGENT_CREDENTIAL_MASTER_KEY`（仅用于离线核对历史归档密文）；
    3. 写入前先落实并验证文件权限（scripts/win-secret-file.ps1）；验证失败给出可读错误并退出，
       不把密钥写进其他账号可读的文件。

  无论成功失败，最后都会打印一行机器可读结果（不含任何密钥值）：
    D12-CONFIG {"masterKeyState":"generated|reused","jwtKeyState":"generated|reused",
                "serverKeyState":"existing-config|missing","aclState":"verified|failed",
                "configPath":"...","hasMasterKey":true}

.EXAMPLE
  powershell -NoProfile -File ./scripts/bootstrap-local-config.ps1
  powershell -NoProfile -File ./scripts/bootstrap-local-config.ps1 -Database software_cup_local -DbUser root
#>
param(
    [string]$ConfigPath = '',
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 3306,
    [string]$Database = 'software_cup_local',
    [string]$DbUser = 'root',
    [string]$DbPassword = '',
    [int]$BackendPort = 19280,
    [int]$H5Port = 19292,
    [string]$MysqlClient = '',
    [string]$ServerBaseUrl = '',
    [string]$AgentModel = '',
    [switch]$NoPrompt
)

$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$repo = (Resolve-Path (Join-Path $here '..')).Path
if (-not $ConfigPath) { $ConfigPath = Join-Path $repo '.env.agent.local' }
$utf8 = New-Object System.Text.UTF8Encoding($false)

$permissionScript = Join-Path $PSScriptRoot 'win-secret-file.ps1'
if (-not (Test-Path -LiteralPath $permissionScript)) { Write-Host "缺少文件权限脚本：$permissionScript"; exit 2 }
. $permissionScript

$masterKeyState = 'not-run'
$jwtKeyState = 'not-run'
$serverKeyState = 'not-run'
$aclState = 'not-run'

function Write-Outcome {
    param([hashtable]$config)
    $payload = [ordered]@{
        masterKeyState = $masterKeyState
        jwtKeyState = $jwtKeyState
        serverKeyState = $serverKeyState
        aclState = $aclState
        configPath = $ConfigPath
        agentEngine = [string]$config['AGENT_ENGINE']
        agentModel = [string]$config['AGENT_DEEPSEEK_MODEL']
        probeState = 'not-run'
        hasMasterKey = -not [string]::IsNullOrWhiteSpace([string]$config['AGENT_CREDENTIAL_MASTER_KEY'])
    }
    Write-Host ('D12-CONFIG ' + ($payload | ConvertTo-Json -Compress))
}

function Read-Config([string]$path) {
    $map = [ordered]@{}
    if (-not (Test-Path -LiteralPath $path)) { return $map }
    foreach ($line in [System.IO.File]::ReadAllLines($path, $utf8)) {
        $trimmed = $line.Trim()
        if (-not $trimmed -or $trimmed.StartsWith('#')) { continue }
        $index = $trimmed.IndexOf('=')
        if ($index -lt 1) { continue }
        $key = $trimmed.Substring(0, $index).Trim()
        $value = $trimmed.Substring($index + 1).Trim()
        $map[$key] = $value
    }
    return $map
}

function Write-Config([string]$path, $map) {
    $lines = @(
        '# D12 本机配置（被 .gitignore 的 .env.* 规则忽略；不要提交，也不要写进源码）',
        '# 备份：数据库 + 资料目录 + 本文件里的内部密钥（令牌密钥、归档主密钥）必须一起备份。',
        '# 服务端模型 Key 不写在本文件：由部署方通过环境变量或 Key 文件注入（见 README「服务端模型 Key」）。',
        ''
    )
    foreach ($key in $map.Keys) {
        $value = $map[$key]
        if ($null -eq $value) { $value = '' }
        $lines += "$key=$value"
    }
    # 先落实并验证文件权限，再写入密钥内容；验证失败直接抛出可读错误，调用方停止。
    $script:aclState = 'failed'
    try {
        $null = Protect-SecretFile -Path $path
    } catch {
        throw ("本机配置文件权限未落实：" + $path + "`r`n" + $_.Exception.Message)
    }
    $script:aclState = 'verified'
    [System.IO.File]::WriteAllText($path, (($lines -join "`r`n") + "`r`n"), $utf8)
}

function Find-MysqlClient([string]$explicit) {
    if ($explicit -and (Test-Path -LiteralPath $explicit)) { return $explicit }
    $onPath = Get-Command mysql -ErrorAction SilentlyContinue
    if ($onPath) { return $onPath.Source }
    $candidates = Get-ChildItem 'C:\Program Files\MySQL' -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending |
        ForEach-Object { Join-Path $_.FullName 'bin\mysql.exe' }
    foreach ($candidate in $candidates) { if (Test-Path -LiteralPath $candidate) { return $candidate } }
    return $null
}

function New-RandomSecret {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [Convert]::ToBase64String($bytes)
}

function Get-Masked([string]$value) {
    if ([string]::IsNullOrWhiteSpace($value)) { return '（空）' }
    if ($value.Length -lt 12) { return '***' }
    return $value.Substring(0, 4) + '…' + $value.Substring($value.Length - 4)
}

$config = Read-Config $ConfigPath
if (-not $config.Contains('DB_HOST')) { $config['DB_HOST'] = $DbHost }
if (-not $config.Contains('DB_PORT')) { $config['DB_PORT'] = "$DbPort" }
if (-not $config.Contains('DB_NAME')) { $config['DB_NAME'] = $Database }
if (-not $config.Contains('DB_USER')) { $config['DB_USER'] = $DbUser }
if ($config.Contains('DB_PASSWORD') -and $DbPassword) { $config['DB_PASSWORD'] = $DbPassword }
if (-not $config.Contains('DB_PASSWORD')) { $config['DB_PASSWORD'] = $DbPassword }
if (-not $config.Contains('BACKEND_PORT')) { $config['BACKEND_PORT'] = "$BackendPort" }
if (-not $config.Contains('H5_PORT')) { $config['H5_PORT'] = "$H5Port" }
if (-not $config.Contains('UPLOAD_DIR')) { $config['UPLOAD_DIR'] = './uploads-local' }
if (-not $config.Contains('AGENT_ENGINE')) { $config['AGENT_ENGINE'] = 'native' }
if (-not $config.Contains('AGENT_DEEPSEEK_MODEL')) { $config['AGENT_DEEPSEEK_MODEL'] = 'deepseek-flash' }
if (-not $config.Contains('AGENT_DEEPSEEK_SESSION_THINKING')) { $config['AGENT_DEEPSEEK_SESSION_THINKING'] = 'false' }
if (-not $config.Contains('AGENT_DEEPSEEK_SESSION_STREAMING')) { $config['AGENT_DEEPSEEK_SESSION_STREAMING'] = 'false' }
if (-not $config.Contains('AGENT_MATERIAL_MODEL_KEYWORDS_ENABLED')) { $config['AGENT_MATERIAL_MODEL_KEYWORDS_ENABLED'] = 'false' }
if (-not $config.Contains('DEEPSEEK_BASE_URL')) { $config['DEEPSEEK_BASE_URL'] = 'https://api.deepseek.com' }
# 兼容 D11 遗留：旧配置里的 DEEPSEEK_API_KEY 原样保留（只读不写、不删除），没有就不新增。
if (-not $config.Contains('DEEPSEEK_API_KEY')) { $serverKeyState = 'missing' } else { $serverKeyState = 'existing-config' }

$client = Find-MysqlClient ([string]$config['MYSQL_CLIENT'])
if (-not $client) { $client = Find-MysqlClient $MysqlClient }
if ($client) { $config['MYSQL_CLIENT'] = $client }
if ($ServerBaseUrl) { $config['DEEPSEEK_BASE_URL'] = $ServerBaseUrl }
if ($AgentModel) { $config['AGENT_DEEPSEEK_MODEL'] = $AgentModel }

# 参数与生效配置不一致时以配置文件为准（后端只认配置），并明确告知，避免「检测一个库、连另一个库」。
if ($config.Contains('DB_HOST') -and $config['DB_HOST'] -ne $DbHost) {
    Write-Host "  注意：配置文件里的 DB_HOST=$($config['DB_HOST']) 与本次参数 $DbHost 不同；后端连接以配置文件为准。"
}
if ($config.Contains('DB_PORT') -and [string]$config['DB_PORT'] -ne [string]$DbPort) {
    Write-Host "  注意：配置文件里的 DB_PORT=$($config['DB_PORT']) 与本次参数 $DbPort 不同；后端连接以配置文件为准。"
}
if ($config.Contains('DB_NAME') -and $config['DB_NAME'] -ne $Database) {
    Write-Host "  注意：配置文件里的 DB_NAME=$($config['DB_NAME']) 与本次参数 $Database 不同；后端连接以配置文件为准。"
}

# ---------- 内部密钥：令牌密钥与归档主密钥 ----------
$generated = $false
if ([string]::IsNullOrWhiteSpace([string]$config['JWT_SECRET'])) {
    $config['JWT_SECRET'] = New-RandomSecret
    $jwtKeyState = 'generated'
} else {
    $jwtKeyState = 'reused'
}
if ([string]::IsNullOrWhiteSpace([string]$config['AGENT_CREDENTIAL_MASTER_KEY'])) {
    # 只用于离线核对历史归档密文；应用路径不再解密账号 Key，因此这里不阻塞启动、也不做数据库探测。
    $config['AGENT_CREDENTIAL_MASTER_KEY'] = New-RandomSecret
    $masterKeyState = 'generated'
    $generated = $true
} else {
    $masterKeyState = 'reused'
}

try {
    Write-Config $ConfigPath $config
} catch {
    Write-Host ''
    Write-Host ('本机配置未写入（文件权限验证失败，已停止）：' + $ConfigPath)
    Write-Host ('  ' + $_.Exception.Message)
    Write-Outcome $config
    exit 2
}

Write-Host ("本机配置：{0}" -f $ConfigPath)
Write-Host ("  数据库：{0}:{1}/{2} 用户={3}" -f $config['DB_HOST'], $config['DB_PORT'], $config['DB_NAME'], $config['DB_USER'])
Write-Host ("  资料目录：{0}" -f $config['UPLOAD_DIR'])
Write-Host ("  令牌密钥：{0}" -f $(if ($jwtKeyState -eq 'generated') { '本次生成并写入本机配置' } else { '沿用已有值' }))
Write-Host ("  主密钥：{0}（归档用，已{1}）" -f (Get-Masked ([string]$config['AGENT_CREDENTIAL_MASTER_KEY'])), $(if ($generated) { '本次生成' } else { '沿用已有值' }))
Write-Host '  文件权限：已落实并验证（只允许当前用户访问）'
if ($serverKeyState -eq 'missing') {
    Write-Host '  服务端模型 Key：未写在本机配置（按 D12 口径只由部署方注入；留空时答疑/规划返回 40911，资料仍可用）'
} else {
    Write-Host '  服务端模型 Key：检测到 D11 旧配置里的值（保留不动；建议改用环境变量注入，旧值不会被删除）'
}
Write-Host ("  型号与引擎：{0} / {1}" -f $config['AGENT_DEEPSEEK_MODEL'], $config['AGENT_ENGINE'])
Write-Host '  提醒：数据库、资料目录与本文件里的内部密钥必须一起备份。'
Write-Outcome $config
