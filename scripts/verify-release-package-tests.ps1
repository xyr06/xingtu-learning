param(
    [string] $SourceRoot = (Split-Path $PSScriptRoot -Parent)
)

# Regression test for scripts/verify-release-package.ps1.
# It builds one valid candidate package, then makes tampered copies that mimic the
# Maven Wrapper miss and other packaging mistakes. The checker must pass the valid
# package and fail each tampered copy with a useful reason.

$ErrorActionPreference = 'Stop'
if (-not ('System.IO.Compression.ZipFile' -as [type])) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
}

# The checker calls exit; run it in a child PowerShell so its exit code can be asserted.
$psExe = @(
    (Join-Path $PSHOME 'pwsh'),
    (Join-Path $PSHOME 'pwsh.exe'),
    (Join-Path $PSHOME 'powershell.exe')
) | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
if (-not $psExe) { $psExe = 'pwsh' }

$work = Join-Path $SourceRoot 'tmp/verify-pkg-tests'
if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force }
New-Item -ItemType Directory -Path $work -Force | Out-Null

$checker = Join-Path $PSScriptRoot 'verify-release-package.ps1'
$packager = Join-Path $PSScriptRoot 'package-agent-release.ps1'
$valid = 'tmp/verify-pkg-tests/valid.zip'

$failures = New-Object System.Collections.Generic.List[string]
$results = New-Object System.Collections.Generic.List[string]

function Invoke-Checker([string] $package, [bool] $skipSourceBoundary) {
    $arguments = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $checker, '-Package', $package, '-SourceRoot', $SourceRoot)
    if ($skipSourceBoundary) { $arguments += '-SkipSourceBoundary' }
    $log = Join-Path $work ('check-' + [guid]::NewGuid().ToString('N') + '.log')
    # A child PowerShell may write to stderr; keep that as captured output instead of
    # letting Windows PowerShell 5.1 turn it into a terminating NativeCommandError.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $psExe @arguments *> $log
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    $output = ''
    if (Test-Path -LiteralPath $log) { $output = Get-Content -LiteralPath $log -Raw }
    return [pscustomobject]@{ Exit = $exitCode; Output = $output }
}

function New-TamperedCopy([string] $sourceZip, [string] $destinationZip, [string] $removeEntry, [string] $corruptEntry, [string] $corruptContent) {
    $source = [IO.Compression.ZipFile]::OpenRead($sourceZip)
    try {
        $target = [IO.Compression.ZipFile]::Open($destinationZip, [IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($entry in $source.Entries) {
                if ($removeEntry -and $entry.FullName -eq $removeEntry) { continue }
                $newEntry = $target.CreateEntry($entry.FullName)
                $out = $newEntry.Open()
                try {
                    if ($corruptEntry -and $entry.FullName -eq $corruptEntry) {
                        $bytes = [Text.Encoding]::UTF8.GetBytes($corruptContent)
                        $out.Write($bytes, 0, $bytes.Length)
                    } else {
                        $in = $entry.Open()
                        try { $in.CopyTo($out) } finally { $in.Dispose() }
                    }
                } finally { $out.Dispose() }
            }
        } finally { $target.Dispose() }
    } finally { $source.Dispose() }
}

# 1) Build a valid package from the current tree.
try {
    & $packager -Output $valid *> (Join-Path $work 'package.log')
} catch {
    throw "Could not build the baseline package for the regression test: $($_.Exception.Message)"
}
$validPath = Join-Path $SourceRoot $valid
if (-not (Test-Path -LiteralPath $validPath)) { throw 'The baseline package was not created.' }

# 2) The valid package must pass the package-integrity checks.
$result = Invoke-Checker $validPath $true
$results.Add("valid package (package-only): exit $($result.Exit)")
if ($result.Exit -ne 0) {
    $failures.Add("Expected the valid package to pass, got exit $($result.Exit).`n$($result.Output)")
}

# 3) A missed Maven Wrapper file must be reported (this is the regression under test).
$noWrapper = Join-Path $work 'missing-wrapper.zip'
New-TamperedCopy $validPath $noWrapper 'softwareCup_backend/multi-agent-backend/mvnw.cmd' $null $null
$result = Invoke-Checker $noWrapper $true
$results.Add("missing mvnw.cmd: exit $($result.Exit)")
if ($result.Exit -ne 1) {
    $failures.Add("Expected the missing-wrapper package to fail with exit 1, got $($result.Exit).`n$($result.Output)")
} elseif ($result.Output -notmatch 'mvnw\.cmd') {
    $failures.Add("Missing-wrapper failure did not name mvnw.cmd.`n$($result.Output)")
}

# 4) A corrupted file must be reported as a hash mismatch.
$corrupt = Join-Path $work 'corrupt-readme.zip'
New-TamperedCopy $validPath $corrupt $null 'README.md' '# corrupted by the regression test'
$result = Invoke-Checker $corrupt $true
$results.Add("corrupt README.md: exit $($result.Exit)")
if ($result.Exit -ne 1) {
    $failures.Add("Expected the corrupted package to fail with exit 1, got $($result.Exit).`n$($result.Output)")
} elseif ($result.Output -notmatch 'Hash mismatch') {
    $failures.Add("Corrupted package failure did not report a hash mismatch.`n$($result.Output)")
}

# 5) A missing required configuration file must be reported.
$noConfig = Join-Path $work 'missing-config.zip'
New-TamperedCopy $validPath $noConfig 'softwareCup_backend/multi-agent-backend/src/main/resources/application-demo.yaml' $null $null
$result = Invoke-Checker $noConfig $true
$results.Add("missing application-demo.yaml: exit $($result.Exit)")
if ($result.Exit -ne 1) {
    $failures.Add("Expected the missing-config package to fail with exit 1, got $($result.Exit).`n$($result.Output)")
} elseif ($result.Output -notmatch 'application-demo\.yaml') {
    $failures.Add("Missing-config failure did not name application-demo.yaml.`n$($result.Output)")
}

# 6) When git is unavailable, the source-boundary scan is reported as incomplete,
#    not as a pass (the full check must not exit 0).
$gitOk = $false
try {
    & git -C $SourceRoot rev-parse --is-inside-work-tree *> $null
    $gitOk = ($LASTEXITCODE -eq 0)
} catch { $gitOk = $false }
if (-not $gitOk) {
    $result = Invoke-Checker $validPath $false
    $results.Add("valid package (full, git unavailable): exit $($result.Exit)")
    if ($result.Exit -ne 2) {
        $failures.Add("Expected an incomplete source-boundary scan (exit 2) when git is unavailable, got $($result.Exit).`n$($result.Output)")
    } elseif ($result.Output -notmatch 'INCOMPLETE') {
        $failures.Add("Incomplete source-boundary scan was not labelled INCOMPLETE.`n$($result.Output)")
    }
} else {
    $results.Add('git is available; skipped the git-unavailable assertion.')
}

Remove-Item -LiteralPath $work -Recurse -Force
$results | ForEach-Object { Write-Output "  $_" }
if ($failures.Count -gt 0) {
    Write-Output ''
    Write-Output "Regression test FAILED with $($failures.Count) problem(s):"
    foreach ($failure in $failures) { Write-Output "  - $failure" }
    exit 1
}
Write-Output ''
Write-Output 'Regression test PASSED: valid package passes and each tampered package fails with a clear reason.'
exit 0
