param(
    [string] $Dataset = 'evals/datasets/m6-qa-pilot.jsonl',
    [string] $Report,
    [string] $Selection,
    [string] $Variants = 'direct,keyword_without_verifier,bm25_with_verifier',
    [ValidateRange(1, 2000)] [int] $MaxCalls = 60,
    [ValidatePattern('^[0-9]+(\.[0-9]+)?$')] [string] $MaxUsd = '0.08',
    [ValidatePattern('^[0-9]+(\.[0-9]+)?$')] [string] $InputUsdPerMillion = '0.30',
    [ValidatePattern('^[0-9]+(\.[0-9]+)?$')] [string] $OutputUsdPerMillion = '1.20'
)

$ErrorActionPreference = 'Stop'
if (!$env:DEMO_DB_URL -or !$env:DEEPSEEK_API_KEY) {
    throw 'Set DEMO_DB_URL for an isolated evaluation database and supply DEEPSEEK_API_KEY via the environment.'
}
$project = Split-Path $PSScriptRoot -Parent
$datasetPath = (Resolve-Path -LiteralPath (Join-Path $project $Dataset)).Path
if (!$Report) {
    $stamp = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')
    $tag = [Guid]::NewGuid().ToString('N').Substring(0, 8)
    $Report = "evals/reports/m6-qa-run-$stamp-$tag.json"
}
$reportPath = [IO.Path]::GetFullPath((Join-Path $project $Report))
if (Test-Path -LiteralPath $reportPath) { throw 'The report already exists. Choose a new output file.' }
$selectionPath = if ($Selection) { (Resolve-Path -LiteralPath (Join-Path $project $Selection)).Path } else { '' }
$previousLive = $env:AGENT_EVAL_LIVE
Push-Location (Join-Path $project 'softwareCup_backend/multi-agent-backend')
try {
    $env:AGENT_EVAL_LIVE = '1'
    & mvn -ntp '-Dtest=CourseQaEvaluationLiveTest' "-Dagent.eval.dataset=$datasetPath" `
        "-Dagent.eval.selection=$selectionPath" `
        "-Dagent.eval.report=$reportPath" "-Dagent.eval.variants=$Variants" "-Dagent.eval.maxCalls=$MaxCalls" `
        "-Dagent.eval.maxUsd=$MaxUsd" "-Dagent.eval.inputUsdPerMillion=$InputUsdPerMillion" `
        "-Dagent.eval.outputUsdPerMillion=$OutputUsdPerMillion" test
    if ($LASTEXITCODE -ne 0) { throw "Evaluation failed with Maven exit code $LASTEXITCODE." }
    Write-Output "Saved evaluation report to $reportPath"
} finally {
    $env:AGENT_EVAL_LIVE = $previousLive
    Pop-Location
}
