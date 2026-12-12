param([string] $Output = 'deliverables/xingtu-source.zip')

$ErrorActionPreference = 'Stop'
if (-not ('System.IO.Compression.ZipFile' -as [type])) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
}
if (-not ('System.IO.Compression.ZipArchiveMode' -as [type])) {
    Add-Type -AssemblyName System.IO.Compression
}
$root = Split-Path $PSScriptRoot -Parent
# 允许绝对路径输出：D10 要从干净快照工作目录直接产出候选包
# （Windows PowerShell 5.1 的 Join-Path 拒绝拼接已-rooted 的路径，会抛 NotSupportedException）。
$destination = if ([System.IO.Path]::IsPathRooted($Output)) { $Output } else { Join-Path $root $Output }
if (Test-Path -LiteralPath $destination) { throw 'Choose a new output path to preserve the existing candidate.' }
# Built from char codes so this script stays ASCII-only and parses in Windows PowerShell 5.1.
$configDir = -join @([char]0x914D, [char]0x7F6E, [char]0x7C7B)
$include = @(
    $configDir, '.github/workflows/agent-ci.yml', '.gitignore', 'README.md', 'CHANGELOG.md', 'LICENSE', 'THIRD-PARTY-NOTICES.md',
    # D10：README 的推荐启动入口必须在包里（D9 的 ZIP 漏了它，检查器却仍报完整性通过）。
    'start-local.ps1',
    'docs/deployment.md', 'docs/architecture.md', 'docs/agent-state-and-recovery.md',
    'docs/agent-tool-contracts.md', 'docs/security-and-data-boundaries.md',
    'docs/evaluation-methodology.md', 'docs/frontend-asset-sources.md', 'docs/release-checklist.md',
    'docs/adr', 'evals/datasets', 'evals/fixtures', 'evals/runners', 'scripts',
    'softwareCup_backend/multi-agent-backend/.env.example', 'softwareCup_backend/multi-agent-backend/pom.xml',
    'softwareCup_backend/multi-agent-backend/mvnw', 'softwareCup_backend/multi-agent-backend/mvnw.cmd',
    'softwareCup_backend/multi-agent-backend/.mvn',
    'softwareCup_backend/multi-agent-backend/src',
    'softwareCup_front/softwareCup_front/App.vue', 'softwareCup_front/softwareCup_front/index.html',
    'softwareCup_front/softwareCup_front/main.js', 'softwareCup_front/softwareCup_front/manifest.json',
    'softwareCup_front/softwareCup_front/package-lock.json', 'softwareCup_front/softwareCup_front/package.json',
    'softwareCup_front/softwareCup_front/pages.json', 'softwareCup_front/softwareCup_front/uni.promisify.adaptor.js',
    'softwareCup_front/softwareCup_front/uni.scss', 'softwareCup_front/softwareCup_front/vite.config.js',
    'softwareCup_front/softwareCup_front/api', 'softwareCup_front/softwareCup_front/components',
    'softwareCup_front/softwareCup_front/config', 'softwareCup_front/softwareCup_front/pages',
    'softwareCup_front/softwareCup_front/scripts', 'softwareCup_front/softwareCup_front/static',
    'softwareCup_front/softwareCup_front/store', 'softwareCup_front/softwareCup_front/uni_modules',
    'softwareCup_front/softwareCup_front/utils'
)
$omittedPaths = @('.git', '.agents', '.codex', '.codex_tmp', '.hbuilderx', 'node_modules', 'dist', 'target', 'unpackage', 'uploads', 'uploads-demo', 'private-backup')
$omittedExtensions = @('.key', '.pem', '.p12', '.pfx', '.jks', '.keystore', '.log', '.bak', '.apk', '.ipk', '.zip')

function Get-PackageFiles($Item) {
    if ($Item.Attributes -band [IO.FileAttributes]::ReparsePoint) { return }
    if ($Item.Name -in $omittedPaths -or $Item.Name -eq 'd10-budget-relay.mjs' -or $Item.Name -like 'target-*') { return }
    if ($Item.PSIsContainer) {
        Get-ChildItem -LiteralPath $Item.FullName -Force | ForEach-Object { Get-PackageFiles $_ }
        return
    }
    if ($Item.Extension -in $omittedExtensions) { return }
    if ($Item.Name -like '.env*' -and $Item.Name -ne '.env.example') { return }
    $Item
}

$files = foreach ($relative in $include) { Get-PackageFiles (Get-Item -LiteralPath (Join-Path $root $relative) -Force) }
$byPath = [ordered]@{}
foreach ($file in ($files | Sort-Object FullName)) {
    # [IO.Path]::GetRelativePath is .NET Core only; compute the relative path for both
    # Windows PowerShell 5.1 and PowerShell 7.
    $name = $file.FullName.Substring($root.Length + 1).Replace('\', '/')
    $byPath.Add($name, (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant())
}
$metadata = [ordered]@{
    formatVersion = 1
    # D10：README 推荐入口与它依赖的脚本；检查器会把这份清单当成「必需文件」逐条核对。
    startupEntry = 'start-local.ps1'
    startupEntryFiles = @(
        'start-local.ps1',
        'scripts/bootstrap-local-config.ps1',
        'scripts/serve-local-h5.cjs',
        'README.md',
        "$configDir/.env.example",
        "$configDir/compose.agent.yaml"
    )
    files = $byPath
}
$metadataJson = $metadata | ConvertTo-Json -Depth 5
$null = New-Item -ItemType Directory -Path (Split-Path $destination -Parent) -Force
$zip = [IO.Compression.ZipFile]::Open($destination, [IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($relative in $byPath.Keys) {
        $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Join-Path $root $relative), $relative,
            [IO.Compression.CompressionLevel]::Optimal)
    }
    $entry = $zip.CreateEntry('CANDIDATE-MANIFEST.json')
    $writer = [IO.StreamWriter]::new($entry.Open(), [Text.UTF8Encoding]::new($false))
    try { $writer.Write($metadataJson) } finally { $writer.Dispose() }
} finally { $zip.Dispose() }

Write-Output "Created $($byPath.Count) files in internal candidate $destination"
Write-Output "SHA256 $((Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant())"
