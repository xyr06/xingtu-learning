param(
    [string] $SourceRoot = (Split-Path $PSScriptRoot -Parent)
)

# Regression test for scripts/start-demo.ps1.
# It copies the real script into an isolated temp repo, replaces the Maven Wrapper and
# the port/process/HTTP probes with controlled doubles, and asserts each branch's exit
# behavior and guidance message. It never stops other processes or touches real databases.

$ErrorActionPreference = 'Stop'

$work = Join-Path $SourceRoot 'tmp/start-demo-tests'
if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force }
New-Item -ItemType Directory -Path $work -Force | Out-Null

$tempScripts = Join-Path $work 'scripts'
$tempBackend = Join-Path $work 'softwareCup_backend/multi-agent-backend'
New-Item -ItemType Directory -Path $tempScripts -Force | Out-Null
New-Item -ItemType Directory -Path (Join-Path $tempBackend '.mvn/wrapper') -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'start-demo.ps1') -Destination (Join-Path $tempScripts 'start-demo.ps1') -Force
$scriptPath = Join-Path $tempScripts 'start-demo.ps1'

$wrapperScript = Join-Path $tempBackend 'mvnw.cmd'
$wrapperProps = Join-Path $tempBackend '.mvn/wrapper/maven-wrapper.properties'
$wrapperContent = @'
@echo off
echo MOCK_WRAPPER_STARTED %*
exit /b %MOCK_WRAPPER_EXIT%
'@
Set-Content -LiteralPath $wrapperScript -Value $wrapperContent -Encoding ASCII
Set-Content -LiteralPath $wrapperProps -Value 'distributionUrl=https://example.invalid/maven.zip' -Encoding ASCII

# Command doubles. The sandbox does not report real listeners through Get-NetTCPConnection,
# so the port/process/HTTP probes are replaced with controlled doubles.
$global:MockListeners = @()
$global:MockOwnerProcess = $null
$global:MockHealth = $null
function global:Get-NetTCPConnection {
    [CmdletBinding()]
    param([string] $State, [int] $LocalPort)
    return @($global:MockListeners)
}
function global:Get-CimInstance {
    [CmdletBinding()]
    param([string] $ClassName, [string] $Filter)
    return $global:MockOwnerProcess
}
function global:Invoke-RestMethod {
    [CmdletBinding()]
    param([string] $Uri, [int] $TimeoutSec)
    return $global:MockHealth
}

$failures = New-Object System.Collections.Generic.List[string]
$results = New-Object System.Collections.Generic.List[string]

function Reset-Mocks {
    $global:MockListeners = @()
    $global:MockOwnerProcess = $null
    $global:MockHealth = $null
}

function Run-StartDemo([string] $script, [int] $port, [hashtable] $environment) {
    $saved = @{}
    foreach ($key in $environment.Keys) {
        $saved[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $environment[$key], 'Process')
    }
    $outFile = Join-Path $work ('out-' + [guid]::NewGuid().ToString('N') + '.log')
    $thrown = $null
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $script -Port $port *> $outFile
    } catch {
        $thrown = $_.Exception.Message
    } finally {
        $ErrorActionPreference = $previous
        foreach ($key in $saved.Keys) {
            [Environment]::SetEnvironmentVariable($key, $saved[$key], 'Process')
        }
    }
    $output = ''
    if (Test-Path -LiteralPath $outFile) {
        $output = Get-Content -LiteralPath $outFile -Raw
        Remove-Item -LiteralPath $outFile -Force
    }
    return [pscustomobject]@{ Thrown = $thrown; Output = $output }
}

function Assert-Test([bool] $condition, [string] $message) {
    if (-not $condition) { $failures.Add($message) }
}

function Assert-Contains([string] $haystack, [string] $needle, [string] $message) {
    Assert-Test ($haystack -and $haystack.Contains($needle)) $message
}

$baseEnv = @{ 'MOCK_WRAPPER_EXIT' = '0' }

function Test-PortFree([int] $Port) {
    $probe = $null
    try {
        $probe = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $Port)
        $probe.Start()
        return $true
    } catch {
        return $false
    } finally {
        if ($probe) { $probe.Stop() }
    }
}

# --- Scenario 1: no DEMO_DB_URL, default database port unreachable ---
Reset-Mocks
$portFree = Test-PortFree 3307
if (-not $portFree) {
    $results.Add('scenario 1 SKIPPED: 127.0.0.1:3307 is already in use on this machine')
} else {
    $env1 = $baseEnv.Clone(); $env1['DEMO_DB_URL'] = $null
    $result = Run-StartDemo $scriptPath 18080 $env1
    $results.Add("scenario 1 (default DB unreachable): thrown=$([bool]$result.Thrown)")
    Assert-Test ($result.Thrown -and $result.Thrown.Contains('127.0.0.1:3307')) 'scenario 1 did not name the unreachable default database'
    Assert-Test ($result.Thrown -and $result.Thrown.Contains('not reachable')) 'scenario 1 did not say the database is unreachable'
}

# --- Scenario 2: no DEMO_DB_URL, default database port reachable ---
Reset-Mocks
$listener = $null
try {
    try {
        $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 3307)
        $listener.Start()
    } catch {
        $listener = $null
    }
    if (-not $listener) {
        $results.Add('scenario 2 SKIPPED: could not bind a temporary listener on 127.0.0.1:3307')
    } else {
        $env2 = $baseEnv.Clone(); $env2['DEMO_DB_URL'] = $null
        $result = Run-StartDemo $scriptPath 18081 $env2
        $results.Add("scenario 2 (default DB reachable): thrown=$([bool]$result.Thrown)")
        Assert-Test (-not $result.Thrown) "scenario 2 threw unexpectedly: $($result.Thrown)"
        Assert-Contains $result.Output 'TCP port 127.0.0.1:3307 is reachable' 'scenario 2 did not report the reachable default database'
        Assert-Contains $result.Output 'MOCK_WRAPPER_STARTED' 'scenario 2 did not continue to the Maven Wrapper'
    }
} finally {
    if ($listener) { $listener.Stop() }
}

# --- Scenario 3: DEMO_DB_URL set, default database check skipped ---
Reset-Mocks
$env3 = $baseEnv.Clone(); $env3['DEMO_DB_URL'] = 'jdbc:mysql://127.0.0.1:1/not-used'
$result = Run-StartDemo $scriptPath 18082 $env3
$results.Add("scenario 3 (custom DEMO_DB_URL): thrown=$([bool]$result.Thrown)")
Assert-Test (-not $result.Thrown) "scenario 3 threw unexpectedly: $($result.Thrown)"
Assert-Test (-not ($result.Output -match 'TCP port 127\.0\.0\.1:3307')) 'scenario 3 ran the default database check even though DEMO_DB_URL was set'
Assert-Contains $result.Output 'MOCK_WRAPPER_STARTED' 'scenario 3 did not continue to the Maven Wrapper'

# --- Scenario 4: Java missing ---
Reset-Mocks
$env4 = $baseEnv.Clone()
$env4['JAVA_HOME'] = $null
$env4['PATH'] = (Join-Path $work 'no-java-on-path')
New-Item -ItemType Directory -Path $env4['PATH'] -Force | Out-Null
$result = Run-StartDemo $scriptPath 18083 $env4
$results.Add("scenario 4 (missing Java): thrown=$([bool]$result.Thrown)")
Assert-Test ($result.Thrown -and $result.Thrown.Contains('Java not found')) 'scenario 4 did not report the missing Java runtime'

# --- Scenario 5: Maven Wrapper missing ---
Reset-Mocks
Remove-Item -LiteralPath $wrapperScript -Force
try {
    $env5 = $baseEnv.Clone(); $env5['DEMO_DB_URL'] = $null
    $result = Run-StartDemo $scriptPath 18084 $env5
    $results.Add("scenario 5 (missing mvnw.cmd): thrown=$([bool]$result.Thrown)")
    Assert-Test ($result.Thrown -and $result.Thrown.Contains('Maven Wrapper is missing')) 'scenario 5 did not report the missing Maven Wrapper'
} finally {
    Set-Content -LiteralPath $wrapperScript -Value $wrapperContent -Encoding ASCII
}

# --- Scenario 6: target port occupied by another program ---
Reset-Mocks
$global:MockListeners = @([pscustomobject]@{ OwningProcess = 4242 })
$global:MockOwnerProcess = [pscustomobject]@{ Name = 'notepad.exe'; CommandLine = 'notepad.exe' }
$env6 = $baseEnv.Clone(); $env6['DEMO_DB_URL'] = $null
$result = Run-StartDemo $scriptPath 18085 $env6
$results.Add("scenario 6 (port occupied): thrown=$([bool]$result.Thrown)")
Assert-Test ($result.Thrown -and $result.Thrown.Contains('occupied')) 'scenario 6 did not report the occupied port'

# --- Scenario 7: an already healthy demo backend is running ---
Reset-Mocks
$global:MockListeners = @([pscustomobject]@{ OwningProcess = 2424 })
$global:MockOwnerProcess = [pscustomobject]@{ Name = 'java.exe'; CommandLine = 'java -jar agent.jar MultiAgentBackendApplication --spring.profiles.active=demo' }
$global:MockHealth = [pscustomobject]@{ code = 200 }
$env7 = $baseEnv.Clone(); $env7['DEMO_DB_URL'] = $null
$result = Run-StartDemo $scriptPath 18086 $env7
$results.Add("scenario 7 (healthy demo backend running): thrown=$([bool]$result.Thrown)")
Assert-Test (-not $result.Thrown) "scenario 7 threw unexpectedly: $($result.Thrown)"
Assert-Contains $result.Output 'already running' 'scenario 7 did not report the already running demo backend'

# --- Scenario 8: Maven Wrapper startup fails and the error propagates ---
Reset-Mocks
$env8 = $baseEnv.Clone(); $env8['DEMO_DB_URL'] = 'jdbc:mysql://127.0.0.1:1/not-used'; $env8['MOCK_WRAPPER_EXIT'] = '1'
$result = Run-StartDemo $scriptPath 18087 $env8
$results.Add("scenario 8 (wrapper startup failure): thrown=$([bool]$result.Thrown)")
Assert-Test ($result.Thrown -and $result.Thrown.Contains('Backend exited with code 1')) 'scenario 8 did not propagate the wrapper failure exit code'

Remove-Item -LiteralPath $work -Recurse -Force
$results | ForEach-Object { Write-Output "  $_" }
if ($failures.Count -gt 0) {
    Write-Output ''
    Write-Output "Start-demo regression FAILED with $($failures.Count) problem(s):"
    foreach ($failure in $failures) { Write-Output "  - $failure" }
    exit 1
}
Write-Output ''
Write-Output 'Start-demo regression PASSED: every branch returned the expected result and guidance message.'
exit 0
