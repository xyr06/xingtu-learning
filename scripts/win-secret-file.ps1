# D12 密钥文件权限（UTF-8 with BOM）：只给当前用户读写，并在写入密钥前验证。
<#
  为什么单独一个文件：
    * `start-local.ps1`（写运行期配置）与 `scripts/bootstrap-local-config.ps1`（写本机配置）
      都需要「先落实并验证 Windows 文件权限，再写密钥」；
    * 权限落实（icacls）与权限验证（Get-Acl）放在同一处，口径只有一份。

  行为：
    1. `Protect-SecretFile -Path <文件>`：
       - 文件不存在时先建空文件（目录不存在则先建目录）；
       - 先验证现有 ACL；已满足「只有当前用户可访问」就直接通过（避免每次启动都改 ACL）；
       - 不满足则执行 `icacls <文件> /inheritance:r /grant:r "<当前用户>:(F)"`，再验证一次；
       - 任何一步失败都抛出**可读错误**（含目标路径、icacls 退出码与输出、处理建议），
         调用方据此停止，绝不把密钥写进权限不合格的文件。
    2. `Test-SecretFileAcl -Path <文件>`：返回 ACL 事实（是否受保护、规则列表、是否通过）。

  可读错误（示例）：
    无法收紧并验证文件权限：<路径>
    icacls 退出码 5：Access is denied.
    为避免把密钥写到其他账号可读的位置，已停止。请用拥有该文件的账号（或管理员）运行，
    或先手工执行：icacls "<路径>" /inheritance:r /grant:r "<用户>:(F)" 后重试。

  验证口径（宁严勿宽）：
    * DACL 必须已受保护（不继承父目录）；
    * 至少有一条 Allow 规则；
    * 所有规则的身份必须是当前用户本身（按 SID 比较，避免「Administrators 组」等宽授权）；
    * 出现 Everyone / Users / Authenticated Users / INTERACTIVE 等宽身份一律判失败。
#>

$script:SecretFileAllowedBroadSids = @(
    'S-1-1-0',   # Everyone
    'S-1-5-4',   # INTERACTIVE
    'S-1-5-11',  # Authenticated Users
    'S-1-5-32-545' # BUILTIN\Users
)

function Get-D12CurrentUserSid {
    $identity = [System.Security.Principal.WindowsIdentity]::GetCurrent()
    return [string]$identity.User.Value
}

function Get-D12AclFacts {
    param([string]$Path)
    $acl = Get-Acl -LiteralPath $Path
    $currentSid = Get-D12CurrentUserSid
    $rules = @()
    foreach ($rule in @($acl.Access)) {
        $sid = $null
        try { $sid = [string]($rule.IdentityReference.Translate([System.Security.Principal.SecurityIdentifier])).Value } catch { $sid = $null }
        $rules += [pscustomobject]@{
            identity = [string]$rule.IdentityReference
            sid = $sid
            rights = [string]$rule.FileSystemRights
            accessType = [string]$rule.AccessControlType
            inherited = [bool]$rule.IsInherited
        }
    }
    return [pscustomobject]@{
        path = $Path
        protected = [bool]$acl.AreAccessRulesProtected
        currentUserSid = $currentSid
        rules = $rules
    }
}

function Test-SecretFileAcl {
    param([string]$Path, [switch]$PassThru)
    $facts = Get-D12AclFacts $Path
    $problems = New-Object System.Collections.Generic.List[string]
    if (-not $facts.protected) { $problems.Add('DACL 仍从父目录继承') }
    $allowRules = @($facts.rules | Where-Object { $_.accessType -eq 'Allow' })
    if ($allowRules.Count -eq 0) { $problems.Add('没有任何 Allow 规则') }
    foreach ($rule in $facts.rules) {
        if ($rule.sid -and ($script:SecretFileAllowedBroadSids -contains $rule.sid)) {
            $problems.Add(("存在宽身份授权：" + $rule.identity))
            continue
        }
        if ($rule.accessType -eq 'Allow' -and $rule.sid -and ($rule.sid -ne $facts.currentUserSid)) {
            $problems.Add(("Allow 规则不是当前用户：" + $rule.identity))
        }
    }
    $ok = ($problems.Count -eq 0)
    $result = [pscustomobject]@{
        ok = $ok
        path = $Path
        protected = $facts.protected
        currentUserSid = $facts.currentUserSid
        rules = $facts.rules
        problems = $problems.ToArray()
    }
    if ($PassThru) { return $result }
    return $ok
}

function Set-SecretFileAcl {
    param([string]$Path)
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $output = & icacls $Path /inheritance:r /grant:r "$($env:USERNAME):(F)" 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    if ($code -ne 0) {
        $detail = (($output | ForEach-Object { [string]$_ }) -join ' ').Trim()
        if (-not $detail) { $detail = '(无输出)' }
        throw ("无法收紧并验证文件权限：" + $Path + "`r`nicacls 退出码 " + $code + "：" + $detail + "`r`n" +
            "为避免把密钥写到其他账号可读的位置，已停止。请用拥有该文件的账号（或管理员）运行，" +
            "或先手工执行：icacls `"" + $Path + "`" /inheritance:r /grant:r `"" + $env:USERNAME + ":(F)`" 后重试。")
    }
    return $true
}

function Protect-SecretFile {
    param([string]$Path)
    $created = $false
    if (-not (Test-Path -LiteralPath $Path)) {
        $parent = Split-Path -Parent $Path
        if ($parent -and -not (Test-Path -LiteralPath $parent)) { New-Item -ItemType Directory -Force -Path $parent | Out-Null }
        New-Item -ItemType File -Path $Path -Force | Out-Null
        $created = $true
    }
    $verdict = Test-SecretFileAcl -Path $Path -PassThru
    if (-not $verdict.ok) {
        try {
            Set-SecretFileAcl -Path $Path
        } catch {
            if ($created) { Remove-Item -LiteralPath $Path -Force -ErrorAction SilentlyContinue }
            throw
        }
        $verdict = Test-SecretFileAcl -Path $Path -PassThru
        if (-not $verdict.ok) {
            if ($created) { Remove-Item -LiteralPath $Path -Force -ErrorAction SilentlyContinue }
            throw ("文件权限验证未通过：" + $Path + "（" + (($verdict.problems) -join '；') + "）`r`n" +
                "为避免把密钥写到其他账号可读的位置，已停止。请检查该文件 ACL 后重试。")
        }
    }
    return $verdict
}

function Get-SecretFileAclSummary {
    param([string]$Path)
    if (-not (Test-Path -LiteralPath $Path)) {
        return [pscustomobject]@{ path = $Path; exists = $false; ok = $false; protected = $false; currentUserSid = (Get-D12CurrentUserSid); rules = @(); problems = @('文件不存在') }
    }
    $verdict = Test-SecretFileAcl -Path $Path -PassThru
    return [pscustomobject]@{
        path = $Path
        exists = $true
        ok = $verdict.ok
        protected = $verdict.protected
        currentUserSid = $verdict.currentUserSid
        rules = @($verdict.rules | ForEach-Object { [ordered]@{ identity = $_.identity; sid = $_.sid; rights = $_.rights; accessType = $_.accessType; inherited = $_.inherited } })
        problems = @($verdict.problems)
    }
}
