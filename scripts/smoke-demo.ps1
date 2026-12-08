param([string]$BaseUrl = 'http://127.0.0.1:8080')
$ErrorActionPreference = 'Stop'

function Call-Api($Method, $Path, $Body = $null, $Token = '') {
    $options = @{ Method=$Method; Uri="$BaseUrl$Path"; Headers=@{} }
    if ($Token) { $options.Headers.Token=$Token }
    if ($null -ne $Body) {
        $options.ContentType='application/json; charset=utf-8'
        $options.Body=[System.Text.Encoding]::UTF8.GetBytes(($Body | ConvertTo-Json -Depth 30 -Compress))
    }
    Invoke-RestMethod @options
}
function Require-Success($Result, $Action) {
    if ($Result.code -ne 200) { throw "$Action failed: $($Result.message) (code=$($Result.code))" }
    Write-Output "PASS: $Action"
}
function New-DemoUser {
    $phone='139' + (Get-Random -Minimum 10000000 -Maximum 99999999)
    $password=[guid]::NewGuid().ToString('N')
    $result=Call-Api POST '/user/register' @{mobile=$phone;password=$password;confirmPassword=$password}
    Require-Success $result 'register'
    $result=Call-Api POST '/user/login' @{mobile=$phone;password=$password}
    Require-Success $result 'login'
    return $result.data.token
}
# Capturing output keeps tokens private; progress is emitted separately.
$first=@(New-DemoUser); $owner=$first[-1]; $first[0..($first.Count-2)] | Write-Output
$second=@(New-DemoUser); $other=$second[-1]; $second[0..($second.Count-2)] | Write-Output
$samplePath=Join-Path $PSScriptRoot '../softwareCup_front/softwareCup_front/static/demo-question-set.json'
$sample=Get-Content -LiteralPath $samplePath -Raw -Encoding utf8 | ConvertFrom-Json
$result=Call-Api POST '/question-platform/personal-sets/import' $sample $owner
Require-Success $result 'import private sample'
$setId=$result.data.setId
$result=Call-Api GET '/question-platform/sets?scope=mine' $null $owner
Require-Success $result 'list private sets'
if ($setId -notin @($result.data.setId)) { throw 'Imported set is missing' }
$denied=Call-Api GET "/question-platform/sets/$setId" $null $other
if ($denied.code -ne 403) { throw 'Another user can access private set' }
Write-Output 'PASS: private set isolation'
$result=Call-Api POST '/question-platform/practice' @{setId=$setId} $owner
Require-Success $result 'create practice'
$sessionId=$result.data.sessionId
$answers=@{}
foreach ($question in $result.data.questions) { $answers[$question.questionItemId]=$question.answer }
# Deliberately answer one question incorrectly to exercise the mistake flow.
$answers[$result.data.questions[0].questionItemId]='Z'
$result=Call-Api POST "/question-platform/practice/$sessionId/submit" @{answers=$answers} $owner
Require-Success $result 'submit and grade without AI'
if ($result.data.totalScore -le 0 -or $result.data.totalScore -ge 100) { throw 'Unexpected score' }
$answer=@($result.data.answers | Where-Object { -not $_.isCorrect })[0]
$result=Call-Api POST "/question-platform/practice/answers/$($answer.answerId)/mistake" @{} $owner
Require-Success $result 'save mistake'
$result=Call-Api GET '/learning-records/mistakes' $null $owner
Require-Success $result 'read mistakes'
if (@($result.data).Count -eq 0) { throw 'No mistake was saved' }
$invalid=Call-Api POST '/question-platform/personal-sets/import' @{questions=@()} $owner
if ($invalid.code -ne 400) { throw 'Empty question set was accepted' }
Write-Output 'PASS: reject empty import'
foreach ($path in @('/admin/question-platform/materials','/admin/articles','/admin/learning-resources')) {
    # -SkipHttpErrorCheck requires PowerShell 7; read the status through the exception
    # so the script also runs on Windows PowerShell 5.1.
    try {
        $response=Invoke-WebRequest "$BaseUrl$path" -Headers @{Token=$owner} -UseBasicParsing
        $statusCode=[int]$response.StatusCode
    } catch {
        $statusCode=[int]$_.Exception.Response.StatusCode
    }
    if ($statusCode -ne 404) { throw "Admin route remains available: $path ($statusCode)" }
}
Write-Output 'PASS: admin routes disabled'
Write-Output 'All demo smoke checks passed. Test accounts and records remain in the demo database.'
