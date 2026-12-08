param([ValidateRange(1, 65535)][int]$Port = 8080)

$ErrorActionPreference = 'Stop'

function Test-TcpPort([string] $TargetHost, [int] $TargetPort, [int] $TimeoutMs = 2000) {
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect($TargetHost, $TargetPort, $null, $null)
        if (-not $async.AsyncWaitHandle.WaitOne($TimeoutMs)) { return $false }
        $client.EndConnect($async)
        return $true
    } catch { return $false }
    finally { $client.Close() }
}

# 1. An already-running demo backend is reported instead of being stopped or duplicated.
$listeners = @(Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue)
if ($listeners.Count -gt 0) {
    $ownerProcessId = $listeners[0].OwningProcess
    $ownerProcess = Get-CimInstance Win32_Process -Filter "ProcessId = $ownerProcessId"
    $isDemoBackend = $ownerProcess.Name -eq 'java.exe' -and
        $ownerProcess.CommandLine -like '*MultiAgentBackendApplication*' -and
        $ownerProcess.CommandLine -like '*spring.profiles.active=demo*'
    if ($isDemoBackend) {
        try {
            $health = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/health" -TimeoutSec 5
            if ($health.code -eq 200) {
                Write-Output "Demo backend is already running (PID $ownerProcessId)."
                Write-Output "Health: http://127.0.0.1:$Port/health"
                Write-Output 'Open the frontend: http://127.0.0.1:5173'
                return
            }
        } catch { Write-Warning 'The existing demo backend did not pass its health check.' }
    }
    throw "Port $Port is occupied by $($ownerProcess.Name) (PID $ownerProcessId). Stop that process yourself, or run this script with -Port 8081 and set the backend address to http://127.0.0.1:8081 in the frontend settings."
}

$backendPath = Join-Path $PSScriptRoot '../softwareCup_backend/multi-agent-backend'

# 2. Java is required by the Maven Wrapper; fail with install guidance instead of a raw wrapper error.
$javaOnPath = Get-Command java -ErrorAction SilentlyContinue
$javaHomeOk = $env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/java.exe'))
if (-not $javaOnPath -and -not $javaHomeOk) {
    throw 'Java not found. Install Java 17 or 21 (Temurin/OpenJDK) and make sure `java` is on PATH or JAVA_HOME is set, then run this script again.'
}

# 3. The Maven Wrapper files must be present in this checkout / candidate package.
$wrapperScript = Join-Path $backendPath 'mvnw.cmd'
$wrapperProps = Join-Path $backendPath '.mvn/wrapper/maven-wrapper.properties'
if (-not (Test-Path -LiteralPath $wrapperScript)) {
    throw "Maven Wrapper is missing: $wrapperScript. Re-extract the candidate package, or use the manual Maven command printed in README (see 'From an empty database startup')."
}
if (-not (Test-Path -LiteralPath $wrapperProps)) {
    throw "Maven Wrapper properties are missing: $wrapperProps. Re-extract the candidate package, or use the manual Maven command printed in README."
}

# 4. The demo database defaults to 127.0.0.1:3307; point to another one with DEMO_DB_URL.
#    This is only a TCP port check: it does not verify credentials or schema readiness.
if (-not $env:DEMO_DB_URL) {
    if (-not (Test-TcpPort '127.0.0.1' 3307)) {
        throw 'Demo database TCP port 127.0.0.1:3307 is not reachable. Start the demo database with `docker compose up -d --wait`, or set DEMO_DB_URL (and DEMO_DB_USERNAME / DEMO_DB_PASSWORD) to an existing empty MySQL database, then run this script again. This check only tests the TCP port; the backend validates database credentials and schema when it starts.'
    }
    Write-Output 'Demo database TCP port 127.0.0.1:3307 is reachable; continuing (credentials and schema are validated by the backend at startup).'
}

Push-Location $backendPath
try {
    Write-Output "Starting the demo backend on port $Port ..."
    Write-Output 'Press Ctrl+C to stop it. This script never stops or modifies existing processes or databases.'
    & $wrapperScript spring-boot:run "-Dspring-boot.run.arguments=--spring.profiles.active=demo --app.env-imports=optional:file:./.env.demo[.properties] --server.port=$Port"
    if ($LASTEXITCODE -ne 0) { throw "Backend exited with code $LASTEXITCODE" }
} finally { Pop-Location }
