param(
    [string] $Package = '',
    [string] $SourceRoot = (Split-Path $PSScriptRoot -Parent),
    [switch] $SkipSourceBoundary
)

# Non-zero exit codes:
#   0 = package integrity passed and the source-boundary scan passed
#   1 = a check failed (the reason is printed)
#   2 = package integrity passed but the source-boundary scan could not run
#       (git unavailable / no tracked files). This is NOT treated as a pass.

$ErrorActionPreference = 'Stop'
if (-not ('System.IO.Compression.ZipFile' -as [type])) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
}

function Get-ZipEntryHash($entry) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $stream = $entry.Open()
    try {
        $bytes = $sha.ComputeHash($stream)
        return (($bytes | ForEach-Object { $_.ToString('x2') }) -join '')
    } finally {
        $stream.Dispose()
        $sha.Dispose()
    }
}

function Read-ZipEntryText($entry) {
    $reader = New-Object System.IO.StreamReader($entry.Open(), [System.Text.Encoding]::UTF8)
    try { return $reader.ReadToEnd() } finally { $reader.Dispose() }
}

function Resolve-PackagePath([string] $inputPath, [string] $root) {
    if ($inputPath) {
        if (-not (Test-Path -LiteralPath $inputPath)) { throw "Package not found: $inputPath" }
        return (Resolve-Path -LiteralPath $inputPath).Path
    }
    $deliverables = Join-Path $root 'deliverables'
    if (-not (Test-Path -LiteralPath $deliverables)) { throw "No -Package given and $deliverables does not exist." }
    $newest = Get-ChildItem -LiteralPath $deliverables -Filter 'software-cup-agent-candidate*.zip' -File |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $newest) { throw "No -Package given and no software-cup-agent-candidate*.zip under $deliverables." }
    return $newest.FullName
}

$packagePath = Resolve-PackagePath $Package $SourceRoot
$failures = New-Object System.Collections.Generic.List[string]

# Files the README-recommended startup path needs. Kept in sync with the
# package whitelist; a missed Maven Wrapper file fails here first.
$configDir = -join @([char]0x914D, [char]0x7F6E, [char]0x7C7B)
$requiredFiles = @(
    'README.md',
    # D10：README 的一条命令启动入口与它依赖的两个脚本必须在包里。
    #      D9 的候选包漏掉了 start-local.ps1，检查器却仍报「完整性通过」，这里补上必需项。
    'start-local.ps1',
    'scripts/bootstrap-local-config.ps1',
    'scripts/serve-local-h5.cjs',
    "$configDir/compose.yaml",
    "$configDir/compose.agent.yaml",
    "$configDir/.env.example",
    '.github/workflows/agent-ci.yml',
    'softwareCup_backend/multi-agent-backend/mvnw',
    'softwareCup_backend/multi-agent-backend/mvnw.cmd',
    'softwareCup_backend/multi-agent-backend/.mvn/wrapper/maven-wrapper.properties',
    'softwareCup_backend/multi-agent-backend/pom.xml',
    'softwareCup_backend/multi-agent-backend/.env.example',
    'softwareCup_backend/multi-agent-backend/src/main/resources/application-demo.yaml',
    'softwareCup_backend/multi-agent-backend/src/main/resources/application.yaml',
    'scripts/start-demo.ps1',
    'scripts/smoke-demo.ps1',
    'scripts/verify-native-agent.ps1',
    'scripts/package-agent-release.ps1',
    'scripts/verify-release-package.ps1',
    'scripts/check-release-sources.mjs',
    'evals/runners/verify-native-agent.mjs',
    "$configDir/deploy/backend.Dockerfile",
    "$configDir/deploy/h5.Dockerfile",
    "$configDir/deploy/nginx-agent.conf",
    'softwareCup_front/softwareCup_front/package.json',
    'softwareCup_front/softwareCup_front/package-lock.json',
    'softwareCup_front/softwareCup_front/pages.json',
    'softwareCup_front/softwareCup_front/main.js',
    'docs/deployment.md',
    'docs/release-checklist.md'
)

$blockedPaths = @(
    'node_modules/', '/target/', 'dist/', 'unpackage', 'uploads/', '.codex_tmp', 'deliverables/',
    'demo_assets', '/web/', '/.git/', 'private-backup/', 'uploads-local/'
)
$internalNotePattern = '^(?:AGENTS\.md$|agent[^/]+/|evals/reports/|scripts/d10-budget-relay\.mjs$|docs/(?:project-|team-|[^/]*handoff|practice-api-changes-for-workbuddy|practice-consistency-verification|frontend-acceptance|demo-script|showcase-evidence|release-conclusion|release-draft|unified-configuration-verification|updates-))'
$blockedExtensions = @('.key', '.pem', '.p12', '.pfx', '.jks', '.keystore', '.apk', '.log')
$secretPatterns = @(
    @{ Name = 'provider key'; Regex = 'sk-[A-Za-z0-9]{24,}' },
    @{ Name = 'private key marker'; Regex = '-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----' },
    @{ Name = 'cloud access key'; Regex = 'LTAI[A-Za-z0-9]{10,}' },
    @{ Name = 'managed database host'; Regex = 'rm-[a-z0-9]+\.mysql\.' }
)
$textExtensions = @('.md', '.yml', '.yaml', '.sh', '.ps1', '.cmd', '.properties', '.json', '.xml',
    '.java', '.js', '.mjs', '.vue', '.sql', '.txt', '.jsonl', '.html', '.scss', '.css')

$archive = [IO.Compression.ZipFile]::OpenRead($packagePath)
try {
    $entries = @($archive.Entries)
    $entryNames = @($entries | ForEach-Object { $_.FullName })
    Write-Output "Checking package: $packagePath ($($entries.Count) entries)"

    # 1) Manifest present and valid.
    $manifestEntry = $entries | Where-Object { $_.FullName -eq 'CANDIDATE-MANIFEST.json' }
    if (-not $manifestEntry) {
        $failures.Add('CANDIDATE-MANIFEST.json is missing.')
        $manifest = $null
    } else {
        $manifest = (Read-ZipEntryText $manifestEntry) | ConvertFrom-Json
        if (-not $manifest.files) { $failures.Add('CANDIDATE-MANIFEST.json has no "files" map.') }
    }

    # 2) Every manifest entry exists in the package and its hash matches.
    if ($manifest -and $manifest.files) {
        $manifestPaths = @($manifest.files.PSObject.Properties.Name)
        $entryByName = @{}
        foreach ($e in $entries) { $entryByName[$e.FullName] = $e }
        foreach ($rel in $manifestPaths) {
            if (-not $entryByName.ContainsKey($rel)) {
                $failures.Add("Manifest lists '$rel' but the package does not contain it.")
                continue
            }
            $actual = Get-ZipEntryHash $entryByName[$rel]
            $expected = ([string]$manifest.files.$rel).ToLowerInvariant()
            if ($actual -ne $expected) {
                $failures.Add("Hash mismatch for '$rel' (manifest $expected, package $actual).")
            }
        }
        # 3) Every package entry (except the manifest) is listed in the manifest.
        foreach ($e in $entries) {
            if ($e.FullName -eq 'CANDIDATE-MANIFEST.json') { continue }
            if ($manifestPaths -notcontains $e.FullName) {
                $failures.Add("Package entry '$($e.FullName)' is not listed in the manifest.")
            }
        }
    }

    # 4) Required startup / deploy / frontend / doc files are present.
    foreach ($rel in $requiredFiles) {
        if ($entryNames -notcontains $rel) { $failures.Add("Required file missing from package: '$rel'.") }
    }

    # 4b) D10：清单自报的「README 启动入口文件」必须真的在包里。
    $manifestStartup = @()
    if ($manifest -and $manifest.startupEntryFiles) {
        $manifestStartup = @($manifest.startupEntryFiles)
        foreach ($rel in $manifestStartup) {
            if ($entryNames -notcontains $rel) {
                $failures.Add("Manifest declares startup entry file '$rel' but the package does not contain it.")
            }
        }
        if ($manifest.startupEntry -and $entryNames -notcontains $manifest.startupEntry) {
            $failures.Add("Manifest declares startupEntry '$($manifest.startupEntry)' but the package does not contain it.")
        }
    } elseif ($manifest) {
        $failures.Add('CANDIDATE-MANIFEST.json does not declare startupEntry/startupEntryFiles; the README entry point cannot be cross-checked.')
    }

    # 4c) D10：README 里点名的脚本（根目录 *.ps1 与 scripts/* 下的 .ps1/.cjs/.mjs）必须都在包里。
    #      这样以后 README 新增入口却忘了加进打包清单时，检查器会直接失败。
    $readmeEntry = $entries | Where-Object { $_.FullName -eq 'README.md' } | Select-Object -First 1
    if ($readmeEntry) {
        $readmeText = Read-ZipEntryText $readmeEntry
        $scriptPattern = '[A-Za-z0-9_.\\/:-]*?[A-Za-z0-9_.-]+\.(?:ps1|cjs|mjs)'
        $mentioned = [System.Text.RegularExpressions.Regex]::Matches($readmeText, $scriptPattern) |
            ForEach-Object {
                (($_.Value -replace '\\', '/').TrimStart('.', '/')) -replace '^/+', ''
            } |
            Where-Object { $_ -match '^(?:scripts/)?[A-Za-z0-9_.-]+\.(?:ps1|cjs|mjs)$' } |
            Sort-Object -Unique
        foreach ($rel in $mentioned) {
            if ($entryNames -notcontains $rel) {
                $failures.Add("README references '$rel' but the package does not contain it (README entry point out of sync with the package whitelist).")
            }
        }
    }

    # 5) Forbidden paths and private-key material are excluded.
    foreach ($e in $entries) {
        $name = $e.FullName
        if ($name -match $internalNotePattern) { $failures.Add("Internal working note present in package: '$name'.") }
        foreach ($token in $blockedPaths) {
            if ($name -like "*$token*") { $failures.Add("Blocked path present in package: '$name' ($token)."); break }
        }
        foreach ($ext in $blockedExtensions) {
            if ($name.ToLowerInvariant().EndsWith($ext)) { $failures.Add("Blocked file type present in package: '$name' ($ext)."); break }
        }
        if ($e.Name -like '.env*' -and $e.Name -ne '.env.example') {
            $failures.Add("Real environment file present in package: '$name'.")
        }
    }

    # 6) Credential patterns are not embedded in text files.
    foreach ($e in $entries) {
        $ext = [IO.Path]::GetExtension($e.Name).ToLowerInvariant()
        if ($textExtensions -notcontains $ext) { continue }
        if ($e.Length -gt 2MB) { continue }
        $text = Read-ZipEntryText $e
        foreach ($pattern in $secretPatterns) {
            if ($text -match $pattern.Regex) {
                $failures.Add("Possible $($pattern.Name) in '$($e.FullName)'.")
            }
        }
    }
} finally { $archive.Dispose() }

# 7) Source-boundary scan. Git unavailable or an empty scan range means the check
#    did not run; it must not be reported as passed.
$sourceIncomplete = $false
if (-not $SkipSourceBoundary) {
    $checker = Join-Path $PSScriptRoot 'check-release-sources.mjs'
    $node = Get-Command node -ErrorAction SilentlyContinue
    if (-not $node) {
        Write-Output 'INCOMPLETE: node is not available, so the source-boundary scan did not run.'
        $sourceIncomplete = $true
    } elseif (-not (Test-Path -LiteralPath $checker)) {
        Write-Output "INCOMPLETE: $checker is missing, so the source-boundary scan did not run."
        $sourceIncomplete = $true
    } else {
        $boundaryLog = Join-Path ([IO.Path]::GetTempPath()) ('boundary-' + [guid]::NewGuid().ToString('N') + '.log')
        $previous = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        Push-Location $SourceRoot
        try { & node $checker *> $boundaryLog; $sourceExit = $LASTEXITCODE } finally {
            Pop-Location
            $ErrorActionPreference = $previous
        }
        if (Test-Path -LiteralPath $boundaryLog) {
            Get-Content -LiteralPath $boundaryLog -Raw | Write-Output
            Remove-Item -LiteralPath $boundaryLog -Force -ErrorAction SilentlyContinue
        }
        if ($sourceExit -eq 2) {
            Write-Output 'INCOMPLETE: the source-boundary scan could not run (git unavailable or no tracked files).'
            $sourceIncomplete = $true
        } elseif ($sourceExit -ne 0) {
            $failures.Add('Source-boundary scan reported problems (see check-release-sources.mjs output above).')
        }
    }
} else {
    Write-Output 'Source-boundary scan skipped (-SkipSourceBoundary); package integrity was checked only.'
}

if ($failures.Count -gt 0) {
    Write-Output ''
    Write-Output "FAILED with $($failures.Count) problem(s):"
    foreach ($failure in $failures) { Write-Output "  - $failure" }
    exit 1
}

Write-Output ''
if ($sourceIncomplete) {
    Write-Output 'Package integrity PASSED; the source-boundary scan is INCOMPLETE (not a pass).'
    exit 2
}
if ($SkipSourceBoundary) {
    Write-Output 'PASSED: package integrity passed. Source-boundary scan was skipped on request and is not claimed as passed.'
    exit 0
}
Write-Output 'PASSED: package integrity and source-boundary scan both passed.'
exit 0
