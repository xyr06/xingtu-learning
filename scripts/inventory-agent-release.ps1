param(
    [Parameter(Mandatory)] [string] $BackendJar,
    [Parameter(Mandatory)] [string] $Report,
    [string] $SourceRoot = (Split-Path $PSScriptRoot -Parent)
)
$ErrorActionPreference = 'Stop'
if (Test-Path -LiteralPath $Report) { throw 'Choose a new report path.' }

$root = (Resolve-Path -LiteralPath $SourceRoot).Path
$jarPath = (Resolve-Path -LiteralPath $BackendJar).Path
$frontend = Join-Path $root 'softwareCup_front/softwareCup_front'
$sourceAssets = @(
    (Join-Path $frontend 'static'),
    (Join-Path $root 'softwareCup_backend/multi-agent-backend/src/main/resources/demo')
)

function Read-ArchiveText($Entry) {
    $reader = [IO.StreamReader]::new($Entry.Open())
    try { $reader.ReadToEnd() } finally { $reader.Dispose() }
}

function File-Record($File) {
    [ordered]@{
        path = [IO.Path]::GetRelativePath($root, $File.FullName).Replace('\', '/')
        bytes = $File.Length
        sha256 = (Get-FileHash -LiteralPath $File.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    }
}

$bundled = [IO.Compression.ZipFile]::OpenRead($jarPath)
try {
    $java = @(foreach ($entry in ($bundled.Entries | Where-Object FullName -like 'BOOT-INF/lib/*.jar' | Sort-Object Name)) {
        $stream = $entry.Open()
        try {
            $dependency = [IO.Compression.ZipArchive]::new($stream)
            try {
                $coordinates = $null
                $declared = @()
                foreach ($metadata in ($dependency.Entries | Where-Object FullName -like 'META-INF/maven/*/*/pom.properties')) {
                    $properties = ConvertFrom-StringData (Read-ArchiveText $metadata)
                    if ("$($properties.artifactId)-$($properties.version).jar" -cne $entry.Name) { continue }
                    $coordinates = "$($properties.groupId):$($properties.artifactId):$($properties.version)"
                    $pom = $dependency.GetEntry($metadata.FullName.Replace('pom.properties', 'pom.xml'))
                    if ($pom) {
                        $document = [xml](Read-ArchiveText $pom)
                        $declared = @($document.SelectNodes("/*[local-name()='project']/*[local-name()='licenses']/*[local-name()='license']") |
                            ForEach-Object { [ordered]@{ name = [string]$_.name; url = [string]$_.url } })
                    }
                    break
                }
                $notices = @($dependency.Entries | Where-Object {
                    $_.Name -match '^(?:LICENSE|NOTICE|COPYING|COPYRIGHT)(?:$|[-_.])'
                } | ForEach-Object {
                    $noticeStream = $_.Open()
                    try {
                        [ordered]@{
                            path = $_.FullName
                            sha256 = (Get-FileHash -InputStream $noticeStream -Algorithm SHA256).Hash.ToLowerInvariant()
                        }
                    } finally { $noticeStream.Dispose() }
                })
                [ordered]@{ jar = $entry.Name; coordinates = $coordinates; declaredLicenses = $declared; embeddedNotices = $notices }
            } finally { $dependency.Dispose() }
        } finally { $stream.Dispose() }
    })
} finally { $bundled.Dispose() }
if (!$java.Count) { throw 'The input is not a packaged Spring Boot backend.' }

$lockPath = Join-Path $frontend 'package-lock.json'
$lock = Get-Content -LiteralPath $lockPath -Raw | ConvertFrom-Json -AsHashtable
$npm = @(foreach ($key in ($lock.packages.Keys | Where-Object { $_ } | Sort-Object)) {
    $dependency = $lock.packages[$key]
    [ordered]@{ path = $key; version = $dependency.version; declaredLicense = $dependency.license; development = [bool]$dependency.dev }
})
$assets = @(foreach ($directory in $sourceAssets) {
    Get-ChildItem -LiteralPath $directory -File -Recurse | Sort-Object FullName | ForEach-Object { File-Record $_ }
})
$uview = Join-Path $frontend 'uni_modules/uview-plus'
$uviewPackage = Get-Content -LiteralPath (Join-Path $uview 'package.json') -Raw | ConvertFrom-Json
[ordered]@{
    status = 'inventory_only'
    backendJarSha256 = (Get-FileHash -LiteralPath $jarPath -Algorithm SHA256).Hash.ToLowerInvariant()
    javaRuntime = $java
    h5Lockfile = (File-Record (Get-Item -LiteralPath $lockPath))
    h5LockedPackages = $npm
    vendoredComponents = @(
        [ordered]@{ name = 'uview-plus'; version = $uviewPackage.version; notice = (File-Record (Get-Item -LiteralPath (Join-Path $uview 'LICENSE')))}
    )
    assets = $assets
} | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath $Report -Encoding utf8
"Recorded $($java.Count) Java runtime jars, $($npm.Count) locked npm packages and $($assets.Count) assets."
