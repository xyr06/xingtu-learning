param(
    [string] $BaseUrl = 'http://127.0.0.1:8090/api',
    [switch] $UseConfiguredModel,
    [switch] $ExpectUnauthorizedModel
)
$ErrorActionPreference = 'Stop'
$runner = Join-Path $PSScriptRoot '../evals/runners/verify-native-agent.mjs'
$modelFlag = @()
if ($UseConfiguredModel -and $ExpectUnauthorizedModel) { throw 'Choose one model expectation.' }
if ($UseConfiguredModel) { $modelFlag += '--model' }
if ($ExpectUnauthorizedModel) { $modelFlag += '--unauthorized' }
& node $runner $BaseUrl @modelFlag
if ($LASTEXITCODE -ne 0) { throw "Native Agent smoke test failed with exit code $LASTEXITCODE." }
