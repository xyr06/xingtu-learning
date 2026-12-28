param([ValidateSet('all','retry','exhaust','review','race','browser','lessons','joint','projects','recover','r9','r10','export')] [string]$Mode='all',
      [string]$Config=(Join-Path $PSScriptRoot '../../配置类/.env.agent.local'))
# Run in a dedicated pwsh process. No project data or credentials are imported into MySQL.
$ErrorActionPreference='Stop'
Set-Location (Resolve-Path "$PSScriptRoot/../..")
$env:XINGTU_R3_LIVE='isolated'
if($Mode -notin @('retry','exhaust','review')) {
    $env:XINGTU_REVIEW_UI=$null
    Get-Content -LiteralPath $Config -Encoding UTF8 | ForEach-Object {
        if($_ -match '^(DEEPSEEK_[A-Z_]+|AGENT_DEEPSEEK_MODEL|QWEN_[A-Z_]+|MATERIAL_AGENT_[A-Z_]+|STAR_AGENT_VISION|AGENT_ENGINE)=(.+)$'){
            [Environment]::SetEnvironmentVariable($Matches[1],$Matches[2].Trim().Trim('"'),'Process')
        }
    }
    if(!$env:DEEPSEEK_API_KEY){throw 'Missing configured model'}
    if($env:DEEPSEEK_BASE_URL) {
        $proxy=[System.Net.WebRequest]::DefaultWebProxy.GetProxy([uri]$env:DEEPSEEK_BASE_URL)
        if($proxy.IsLoopback -and $proxy.Scheme -eq 'http') {
            $env:JAVA_TOOL_OPTIONS="-Dhttps.proxyHost=$($proxy.Host) -Dhttps.proxyPort=$($proxy.Port)"
        }
    }
} else {
    $env:XINGTU_REVIEW_UI=$Mode
    Write-Output 'When ready, local login and fixture identifiers are in backend/target/r6-h5-local.json for 15 minutes. Do not share this file.'
}
$bin='C:\Program Files\MySQL\MySQL Server 8.0\bin'
$work=New-Item -ItemType Directory -Path (Join-Path $env:TEMP ('xt-audit-'+[guid]::NewGuid()))
$port=39871
if(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue){throw 'port busy'}
$env:DEMO_DB_PASSWORD=[guid]::NewGuid().ToString('N')
$env:DEMO_DB_USERNAME='audit'
$env:DEMO_DB_URL="jdbc:mysql://127.0.0.1:39871/xingtu_be14?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"
$init=Join-Path $work 'init.sql'
@("ALTER USER 'root'@'localhost' IDENTIFIED BY '$([guid]::NewGuid().ToString('N'))';","CREATE DATABASE xingtu_be14 CHARACTER SET utf8mb4;","CREATE USER 'audit'@'localhost' IDENTIFIED BY '$env:DEMO_DB_PASSWORD';","GRANT ALL ON xingtu_be14.* TO 'audit'@'localhost';")|Set-Content $init -Encoding ascii
$args0=@('--no-defaults',"--datadir=$work/data",'--mysqlx=OFF','--bind-address=127.0.0.1','--port=39871')
& "$bin/mysqld.exe" @args0 --initialize-insecure
if($LASTEXITCODE){throw 'init failed'}
$p=Start-Process "$bin/mysqld.exe" -ArgumentList ($args0+"--init-file=$init") -PassThru -WindowStyle Hidden
try{
$env:MYSQL_PWD=$env:DEMO_DB_PASSWORD
$deadline=[DateTime]::UtcNow.AddSeconds(90)
do {
    if($p.HasExited){throw 'Temporary MySQL exited'}
    $row=& "$bin/mysql.exe" --no-defaults -N -B --connect-timeout=2 --host=127.0.0.1 "--port=$port" --user=audit --execute="SELECT DATABASE(),@@port,@@datadir,CURRENT_USER()" xingtu_be14 2>$null
    if(!$LASTEXITCODE -and $row) {
        $fields=$row.Split("`t")
        $data=[System.IO.Path]::GetFullPath($fields[2].Replace('\\','\')).TrimEnd('\')
        if($fields[0] -ne 'xingtu_be14' -or $fields[1] -ne "$port" -or $fields[3] -ne 'audit@localhost' -or $data -ne (Join-Path $work.FullName data)){throw 'Unexpected MySQL identity'}
        break
    }
    if([DateTime]::UtcNow -gt $deadline){throw 'Isolated MySQL readiness timeout'}
    Start-Sleep -Milliseconds 500
}while($true)
Remove-Item -LiteralPath $init
Write-Output 'Isolated database, account, port and data directory verified'
Set-Location backend
$tests=if($Mode -in @('all','joint')){'OcrFileRoutingTest,ReaderRaceTest,TransferLiveTest,LessonChecksTest,SourceCheckTest,LessonLiveTest,SelectionRaceLiveTest,ReviewHttpTest,EvidenceIndexTest,ControlAuthorizationTest,QuestionAuditTest,CalendarCompilerTest,ConfirmationRaceTest,UnitVariantTest,MasteryReplayTest,QueueRecoveryTest,RollbackTest,LongScopeTest,PathBudgetTest,ProjectLifecycleTest,RecordExportTest,AdjustmentsTest,RubricTest'}else{'ReviewHttpTest'}
if($Mode -eq 'all'){$tests+=',R9EvidenceTest,R10ExportTest'}
if($Mode -eq 'joint'){$tests+=',BrowserFixtureTest'}
if($Mode -eq 'r9'){$tests='R9EvidenceTest,LessonChecksTest,RubricTest,ReaderRaceTest'}
if($Mode -eq 'r10'){$tests='R9EvidenceTest,R10ExportTest,LessonChecksTest,RubricTest,ReaderRaceTest'}
if($Mode -eq 'export'){$tests='R10ExportTest'}
if($Mode -eq 'projects'){$tests='R8ProjectTest'}
if($Mode -eq 'recover'){$env:XINGTU_R8_RECOVER='1';$tests='BrowserFixtureTest,QueueRecoveryTest,TransferLiveTest,SourceCheckTest,ReaderRaceTest'}
if($Mode -eq 'race'){$tests='ReaderRaceTest,SelectionRaceLiveTest'}
if($Mode -eq 'browser'){$tests='BrowserFixtureTest,SourceCheckTest,ReaderRaceTest,SelectionRaceLiveTest'}
if($Mode -eq 'lessons'){$tests='LessonLiveTest,SourceCheckTest,LessonChecksTest,TransferLiveTest'}
mvn.cmd -o "-Dtest=$tests" package 2>&1 | Select-String 'Tests run:|BUILD SUCCESS|BUILD FAILURE|ERROR.*java:'
if($LASTEXITCODE){throw 'Maven failed. See backend/target/surefire-reports'}
}finally{$children=Get-CimInstance Win32_Process -Filter "Name='mysqld.exe'" | Where-Object {$_.ParentProcessId -eq $p.Id -and $_.CommandLine.Contains($work.Name)}
if(!$p.HasExited){$p.Kill();$p.WaitForExit()}
foreach($child in $children){if((Get-CimInstance Win32_Process -Filter "ProcessId=$($child.ProcessId)").CommandLine -like "*$($work.Name)*"){Stop-Process -Id $child.ProcessId -Force}}}
