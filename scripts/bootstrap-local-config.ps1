# D10 本机配置引导：数据库连接 + 凭据加密主密钥（UTF-8 with BOM）
<#
.SYNOPSIS
  创建/补全被 Git 忽略的本机配置文件 `config/.env.agent.local`，并在首次启动时用系统安全随机源生成
  凭据加密主密钥（AGENT_CREDENTIAL_MASTER_KEY）。

.DESCRIPTION
  行为：
    1. 配置文件不存在 → 用模板创建，并提示需要填写的数据库连接项；
    2. 配置文件存在但缺 AGENT_CREDENTIAL_MASTER_KEY：
        - 用**生效配置**（配置文件里的 DB_HOST/DB_PORT/DB_NAME/DB_USER/DB_PASSWORD，也就是后端真正
          会连的那份）探测库里是否已有加密凭据；
        - 有凭据 → **拒绝生成新主密钥**，打印恢复步骤并 exit 2；
        - 确认没有历史凭据（空库 / 没有 agent_model_credential 表）→ 用 CSPRNG 生成 32 字节、base64 后写入；
        - 无法确认（没有 mysql 客户端、连不上、查询失败、返回非数值）→ 同样**拒绝生成**并 exit 2：
          保留恢复状态，绝不在不确定时换新密钥；
    3. 已有主密钥 → 原样复用（重启、升级都不改动）。

  无论成功失败，最后都会打印一行机器可读结果（不含任何密钥值）：
    D10-CONFIG {"masterKeyState":"generated|reused|refused","probeState":"has-credentials|empty|unknown",
                "probeTarget":"host:port/db","probeReason":"...","rows":0}

  密钥只写入本机配置文件（默认 `config/.env.agent.local`，已被 `.gitignore` 的 `.env.*` 规则忽略），
  不写入源码、不进入候选包、不打印完整值、不出现在命令行参数里。

.EXAMPLE
  powershell -NoProfile -File ./scripts/bootstrap-local-config.ps1
  powershell -NoProfile -File ./scripts/bootstrap-local-config.ps1 -Database software_cup_local -DbUser root
#>
param(
    [string]$ConfigPath = '',
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 3306,
    [string]$Database = 'xingtu_local',
    [string]$DbUser = 'root',
    [string]$DbPassword = '',
    [int]$BackendPort = 19280,
    [int]$H5Port = 19292,
    [string]$MysqlClient = '',
    [switch]$ForceNewKey,
    [switch]$NoPrompt
)

$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$repo = (Resolve-Path (Join-Path $here '..')).Path
if (-not $ConfigPath) { $ConfigPath = Join-Path $repo 'config/.env.agent.local' }
$utf8 = New-Object System.Text.UTF8Encoding($false)

$probeState = 'not-run'
$probeReason = ''
$probeTarget = ''
$probeRows = $null
$masterKeyState = 'not-run'

function Write-Outcome {
    $payload = [ordered]@{
        masterKeyState = $masterKeyState
        probeState = $probeState
        probeReason = $probeReason
        probeTarget = $probeTarget
        rows = $probeRows
    }
    Write-Host ('D10-CONFIG ' + ($payload | ConvertTo-Json -Compress))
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
    $parent = Split-Path -Parent $path
    if ($parent) { New-Item -ItemType Directory -Force -Path $parent | Out-Null }
    $lines = @(
        '# D10 本机配置（被 .gitignore 的 .env.* 规则忽略；不要提交，也不要写进源码）',
        '# 备份：数据库 + 资料目录 + 本文件里的 AGENT_CREDENTIAL_MASTER_KEY 必须一起备份。',
        ''
    )
    foreach ($key in $map.Keys) {
        $value = $map[$key]
        if ($null -eq $value) { $value = '' }
        $lines += "$key=$value"
    }
    [System.IO.File]::WriteAllText($path, (($lines -join "`r`n") + "`r`n"), $utf8)
    # 尽力收紧文件权限：去掉继承、只给当前用户完全控制（含删除，否则以后连自己都删不掉该文件）。
    try {
        $acl = & icacls $path /inheritance:r /grant:r "$($env:USERNAME):(F)" 2>&1
        if ($LASTEXITCODE -ne 0) { Write-Host "  提示：未能收紧 $path 的 ACL（$acl）；请自行确认该文件不对其他用户可读。" }
    } catch {
        Write-Host "  提示：未能收紧 $path 的 ACL；请自行确认该文件不对其他用户可读。"
    }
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

function New-MasterKey {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [Convert]::ToBase64String($bytes)
}

# 用「生效配置」探测库里是否已有加密凭据。三态：has-credentials / empty / unknown。
# 调用方必须传入配置文件里的 DB_* 值（也就是后端真正会连的那一份），不能用命令行参数顶替。
function Get-CredentialProbe {
    param([string]$client, [string]$host_, [string]$port, [string]$name, [string]$user, [string]$password)
    $result = [ordered]@{ state = 'unknown'; rows = $null; reason = ''; target = "${host_}:${port}/${name}" }
    if (-not $client) { $result.reason = 'mysql-client-missing'; return [pscustomobject]$result }
    $saved = $env:MYSQL_PWD
    try {
        $env:MYSQL_PWD = $password
        $tableQuery = "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA='$name' AND TABLE_NAME='agent_model_credential';"
        $tableOut = & $client "--host=$host_" "--port=$port" "--user=$user" -B -N -e $tableQuery 2>&1
        $tableExit = $LASTEXITCODE
        $tableText = ($tableOut | Out-String).Trim()
        if ($tableExit -ne 0 -or $tableText -notmatch '^\d+$') {
            # 连不上 / 没有权限 / 查询报错：都算「无法确认」，不生成新主密钥。
            $result.reason = "schema-query-failed(exit=$tableExit):" + ($tableText -replace '\s+', ' ').Substring(0, [Math]::Min(120, ($tableText -replace '\s+', ' ').Length))
            return [pscustomobject]$result
        }
        if ([int]$tableText -eq 0) {
            # 没有凭据表：确认没有历史密文（新空库或尚未建表）。
            $result.state = 'empty'
            $result.rows = 0
            $result.reason = 'credential-table-absent'
            return [pscustomobject]$result
        }
        $rowsOut = & $client "--host=$host_" "--port=$port" "--user=$user" -B -N $name -e 'SELECT COUNT(*) FROM agent_model_credential;' 2>&1
        $rowsExit = $LASTEXITCODE
        $rowsText = ($rowsOut | Out-String).Trim()
        if ($rowsExit -ne 0 -or $rowsText -notmatch '^\d+$') {
            $result.reason = "credential-count-failed(exit=$rowsExit):" + ($rowsText -replace '\s+', ' ').Substring(0, [Math]::Min(120, ($rowsText -replace '\s+', ' ').Length))
            return [pscustomobject]$result
        }
        $rows = [int]$rowsText
        $result.rows = $rows
        if ($rows -gt 0) {
            $result.state = 'has-credentials'
            $result.reason = 'credential-rows-present'
        } else {
            $result.state = 'empty'
            $result.reason = 'credential-table-empty'
        }
        return [pscustomobject]$result
    } catch {
        $result.reason = 'probe-exception:' + ($_.Exception.Message -replace '\s+', ' ').Substring(0, [Math]::Min(120, ($_.Exception.Message -replace '\s+', ' ').Length))
        return [pscustomobject]$result
    } finally {
        $env:MYSQL_PWD = $saved
    }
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
$serviceDefaults = [ordered]@{
    AGENT_ENGINE = 'native'
    DEEPSEEK_API_KEY = ''
    DEEPSEEK_BASE_URL = 'https://api.deepseek.com'
    AGENT_DEEPSEEK_MODEL = 'deepseek-flash'
    STAR_AGENT_VISION = 'auto'
    MATERIAL_AGENT_API_KEY = ''
    MATERIAL_AGENT_BASE_URL = 'https://api.deepseek.com'
    MATERIAL_AGENT_MODEL = 'deepseek-flash'
    MATERIAL_AGENT_VISION = 'auto'
    OSS_ENABLED = 'false'
    OSS_BUCKET_NAME = ''
    OSS_ENDPOINT = ''
    OSS_PUBLIC_DOMAIN = ''
    OSS_ACCESS_KEY_ID = ''
    OSS_ACCESS_KEY_SECRET = ''
}
foreach ($name in $serviceDefaults.Keys) {
    if (-not $config.Contains($name)) { $config[$name] = $serviceDefaults[$name] }
}

if ($MysqlClient) { $config['MYSQL_CLIENT'] = $MysqlClient }
if ([string]::IsNullOrWhiteSpace([string]$config['JWT_SECRET'])) {
    # 登录令牌签名密钥：同样用系统安全随机源生成，写进本地配置后重启沿用。
    $config['JWT_SECRET'] = New-MasterKey
    $jwtGenerated = $true
}

# 参数与生效配置不一致时以配置文件为准（后端只认配置），并明确告知，避免「检测一个库、连另一个库」。
if ($config.Contains('DB_HOST') -and $config['DB_HOST'] -ne $DbHost) {
    Write-Host "  注意：配置文件里的 DB_HOST=$($config['DB_HOST']) 与本次参数 $DbHost 不同；检测与后端连接都以配置文件为准。"
}
if ($config.Contains('DB_PORT') -and [string]$config['DB_PORT'] -ne [string]$DbPort) {
    Write-Host "  注意：配置文件里的 DB_PORT=$($config['DB_PORT']) 与本次参数 $DbPort 不同；检测与后端连接都以配置文件为准。"
}
if ($config.Contains('DB_NAME') -and $config['DB_NAME'] -ne $Database) {
    Write-Host "  注意：配置文件里的 DB_NAME=$($config['DB_NAME']) 与本次参数 $Database 不同；检测与后端连接都以配置文件为准。"
}

$masterKey = [string]$config['AGENT_CREDENTIAL_MASTER_KEY']
$generated = $false
if ([string]::IsNullOrWhiteSpace($masterKey)) {
    $client = Find-MysqlClient ([string]$config['MYSQL_CLIENT'])
    if (-not $client) { $client = Find-MysqlClient $MysqlClient }
    $probe = Get-CredentialProbe -client $client -host_ ([string]$config['DB_HOST']) -port ([string]$config['DB_PORT']) `
        -name ([string]$config['DB_NAME']) -user ([string]$config['DB_USER']) -password ([string]$config['DB_PASSWORD'])
    $probeState = $probe.state
    $probeReason = $probe.reason
    $probeTarget = $probe.target
    $probeRows = $probe.rows
    if ($ForceNewKey) {
        Write-Host '  注意：-ForceNewKey 明确要求生成新主密钥；已保存的账号 Key 将无法解密。'
        $masterKeyState = 'forced-new'
    } elseif ($probeState -eq 'has-credentials') {
        $masterKeyState = 'refused'
        Write-Host "MASTER KEY REQUIRED: 数据库中已有 $($probe.rows) 条加密保存的账号 Key，但本机配置没有主密钥。"
        Write-Host ("  检测用的连接（与后端一致）：{0}" -f $probeTarget)
        Write-Host '  请用备份恢复原来的 AGENT_CREDENTIAL_MASTER_KEY 并写入本机配置，然后重试：'
        Write-Host "    $ConfigPath  ->  AGENT_CREDENTIAL_MASTER_KEY=<备份值>"
        Write-Host '  不要重新生成主密钥：新密钥解不开历史密文，会让已绑定的账号 Key 永久失效。'
        Write-Host '  如果确实不再需要这些账号 Key，请先在库里明确删除 agent_model_credential 记录（或整库重置）后重试。'
        Write-Outcome
        exit 2
    } elseif ($probeState -eq 'unknown') {
        $masterKeyState = 'refused'
        Write-Host 'MASTER KEY CHECK INCONCLUSIVE: 无法确认库里是否已有加密凭据，因此不会生成新主密钥。'
        Write-Host ("  检测用的连接（与后端一致）：{0}" -f $probeTarget)
        Write-Host ("  原因：{0}" -f $probeReason)
        Write-Host '  请先确认数据库可用（客户端、地址、端口、账号权限），再重跑本脚本。'
        Write-Host "  如果你确认这是全新数据库（确定没有任何历史密文），可显式加 -ForceNewKey 生成。"
        Write-Host "  否则请用备份恢复原来的 AGENT_CREDENTIAL_MASTER_KEY 写入：$ConfigPath"
        Write-Outcome
        exit 2
    }
    $masterKey = New-MasterKey
    $config['AGENT_CREDENTIAL_MASTER_KEY'] = $masterKey
    $generated = $true
    if ($masterKeyState -eq 'not-run') { $masterKeyState = 'generated' }
} else {
    $masterKeyState = 'reused'
}

Write-Config $ConfigPath $config
$masked = if ($masterKey.Length -ge 8) { $masterKey.Substring(0, 4) + '…' + $masterKey.Substring($masterKey.Length - 4) } else { '…' }
Write-Host ("本机配置：{0}" -f $ConfigPath)
Write-Host ("  数据库：{0}:{1}/{2} 用户={3}" -f $config['DB_HOST'], $config['DB_PORT'], $config['DB_NAME'], $config['DB_USER'])
Write-Host ("  主密钥：{0}（{1} 字节 base64，已{2}）" -f $masked, 32, $(if ($generated) { '本次生成' } else { '沿用已有值' }))
Write-Host ("  令牌密钥：{0}" -f $(if ($jwtGenerated) { '本次生成并写入本机配置' } else { '沿用已有值' }))
Write-Host '  提醒：数据库、资料目录与该主密钥必须一起备份；主密钥丢失后已保存的账号 Key 无法解密。'
Write-Outcome
