param([ValidateRange(1024, 65535)] [int] $Port = 18090)

$ErrorActionPreference = 'Stop'
if (!(Get-Command docker -ErrorAction SilentlyContinue)) { throw 'Docker Engine and the Compose plugin are required.' }
$project = 'agent-smoke-' + [guid]::NewGuid().ToString('N').Substring(0, 12)
$root = Split-Path $PSScriptRoot -Parent
$options = @('compose', '--project-name', $project, '--env-file', (Join-Path $root '.env.example'),
    '-f', (Join-Path $root 'compose.agent.yaml'))
$settings = @{
    AGENT_DB_PASSWORD = [guid]::NewGuid().ToString('N')
    AGENT_DB_ROOT_PASSWORD = [guid]::NewGuid().ToString('N')
    AGENT_JWT_SECRET = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
    AGENT_H5_PORT = $Port.ToString()
    AGENT_ENGINE = 'native'
    DEEPSEEK_API_KEY = ''
}
foreach ($credential in Get-ChildItem Env:XFYUN_*) { $settings[$credential.Name] = '' }
$prior = @{}
foreach ($name in $settings.Keys) {
    $prior[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    [Environment]::SetEnvironmentVariable($name, $settings[$name], 'Process')
}
try {
    $started = [System.Diagnostics.Stopwatch]::StartNew()
    & docker @options up -d --build --wait --wait-timeout 180
    if ($LASTEXITCODE -ne 0) { throw "Compose startup failed ($LASTEXITCODE)." }
    $base = "http://127.0.0.1:$Port"
    $page = Invoke-WebRequest -Uri $base -TimeoutSec 10
    if ($page.StatusCode -ne 200 -or $page.Content -notmatch '<script') { throw 'H5 build was not served.' }
    & (Join-Path $PSScriptRoot 'smoke-demo.ps1') -BaseUrl "$base/api"
    & (Join-Path $PSScriptRoot 'verify-native-agent.ps1') -BaseUrl "$base/api"
    Write-Output "Clean Compose smoke completed in $([math]::Round($started.Elapsed.TotalSeconds, 1)) seconds."
} finally {
    try {
        & docker @options down --volumes --remove-orphans
        if ($LASTEXITCODE -ne 0) { Write-Warning "Cleanup failed for disposable project $project." }
    } finally {
        foreach ($name in $prior.Keys) { [Environment]::SetEnvironmentVariable($name, $prior[$name], 'Process') }
    }
}
