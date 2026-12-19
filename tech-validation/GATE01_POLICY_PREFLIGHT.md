# GATE-01 실행 정책 및 읽기 전용 사전 점검

**읽기 전용 사전 점검 PASS.** 이후 실제 Windows 11 Home 관리자 시험 및 원복 완료가 사용자로부터 보고됐으며, 해당 범위의 GATE-01은 PASS입니다. 본 문서의 사전 점검 로그는 실제 관리자 시험의 콘솔 증거와 구분합니다. 실제 시험 콘솔 원본은 제출이 필요합니다. [실측 요약·원복 및 증거 상태](V01_WINDOWS_SERVICE_ISOLATION.md) · [실행 절차 이력](ADMIN_TEST_COMMANDS.md)

## 관리자 읽기 전용 사전 점검 — 2026-11-22

출처는 사용자가 제공한 실제 Windows 11 Home 관리자 셸 확인 결과입니다. 아래 기록은 사용자 보고이며 원본 콘솔 로그는 첨부되지 않았습니다.

| 확인 대상 | 사용자 보고 |
|---|---|
| 관리자 권한 활성화 | `True` |
| `C:\Program Files` ACL 조회 | 성공, 오류 0건 |
| `NucGateOriginal_20261120` | `1060` (미설치) |
| `NucGatePdf_20261120` | `1060` (미설치) |
| `C:\Program Files\NucTechGateValidation` 존재 | `False` |

ACL 조회 성공과 별도로, 관리자 시험 진입 시 스크립트가 부모의 종류·소유자·쓰기 가능 ACE 및 SCM/경로 상태를 다시 검사합니다. 사용자 보고만으로 관리자 셸의 `-File` 호출 방식이나 실행 정책 범위를 확인할 수는 없습니다.

## 관측과 코드 검토

- `Get-ExecutionPolicy -List`의 `MachinePolicy`, `UserPolicy`, `Process`, `CurrentUser`, `LocalMachine` 모두 `Undefined`였습니다. 두 Windows PowerShell 정책 레지스트리 키도 없었습니다. 관측한 셸에서 Group Policy에 의해 실행 정책이 강제됐다는 증거는 없으며, 유효 정책 `Restricted`는 Windows 클라이언트 기본 동작과 일치합니다. [Microsoft 실행 정책 문서](https://learn.microsoft.com/en-us/powershell/module/microsoft.powershell.core/about/about_execution_policies/)
- `Preflight`는 `Program Files`의 종류·재분석 지점·소유자·쓰기 가능 ACE, 두 서비스에 대한 `sc.exe query`, 전용 경로 존재 여부를 확인한 뒤 `return`합니다. ACL 적용, 서비스 생성·삭제, 시험 파일 생성, 관리자 실행 및 원복 분기는 그 반환 뒤에 있습니다. 서비스 조회의 원래 실행기는 제한 시간을 넘긴 자체 조회 자식만 종료할 수 있습니다. [스크립트](Gate01-admin.ps1)
- 부모의 ACL 검사를 통과했고 두 서비스 조회가 각각 `1060`, 전용 경로 조회가 부재였습니다. 실행 전후 유효 정책은 `Restricted`였습니다. 저장한 증거 로그 외에는 시스템 상태에 변경이 없습니다. [실행 로그](evidence/gate01-policy-preflight.log)

## 권장 명령

기존 일반 Windows PowerShell 콘솔에 아래 개별 명령을 직접 입력합니다. `.ps1` 파일을 로드하지 않습니다. 아래 명령은 실제 적용된 ACL과 SCM 등록 상태를 읽고, 권한 오류를 리소스 부재로 집계하지 않습니다.

```powershell
$ErrorActionPreference = 'Stop'
Get-ExecutionPolicy -List | Out-String
"Effective policy: $(Get-ExecutionPolicy)"
foreach ($key in 'HKLM:\SOFTWARE\Policies\Microsoft\Windows\PowerShell','HKCU:\SOFTWARE\Policies\Microsoft\Windows\PowerShell') {
    try { Get-ItemProperty -LiteralPath $key | Select-Object PSPath,EnableScripts,ExecutionPolicy | Out-String }
    catch [System.Management.Automation.ItemNotFoundException] { "Policy key absent: $key" }
}
$parent = 'C:\Program Files'
$item = Get-Item -LiteralPath $parent -Force
if (-not $item.PSIsContainer -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Unexpected parent type' }
$acl = Get-Acl -LiteralPath $parent
$trusted = @('S-1-5-32-544','S-1-5-18','S-1-5-80-956008885-3418522649-1831038044-1853292631-2271478464')
$owner = $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value
if ($owner -notin $trusted) { throw 'Unexpected Program Files owner' }
foreach ($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
    if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin $trusted -and
        -not ($rule.IdentityReference.Value -eq 'S-1-3-0' -and ($rule.PropagationFlags -band 2)) -and
        (([int]$rule.FileSystemRights) -band 0x500D0156)) {
        throw "Unexpected write-capable ACE: $($rule.IdentityReference)"
    }
}
"Program Files owner SID: $owner"
"Program Files ACL: $($acl.Sddl)"
$clear = $true
foreach ($name in 'NucGateOriginal_20261120','NucGatePdf_20261120') {
    & 'C:\Windows\System32\sc.exe' query $name
    $code = $LASTEXITCODE
    "$name exit=$code"
    if ($code -ne 1060) { $clear = $false }
}
try {
    $null = Get-Item -LiteralPath 'C:\Program Files\NucTechGateValidation' -Force
    'Test root present'
    $clear = $false
} catch [System.Management.Automation.ItemNotFoundException] { 'Test root absent' }
if (-not $clear) { throw 'Existing or unverified test resources' }
'READ-ONLY PREFLIGHT PASSED'
"Effective policy after: $(Get-ExecutionPolicy)"
```

## 파일 실행이 별도로 필요한 경우

조직의 실행 규칙이 허용하고 원본과 해시를 확인한 경우에만 다음 명령을 별도 표준 사용자 자식 프로세스에서 사용할 수 있습니다. 이 방법은 이번 작업에서 실행하지 않았습니다.

```powershell
& 'C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe' -NoProfile -ExecutionPolicy RemoteSigned -File 'D:\Projects\NUCLEOSOME\tech-validation\Gate01-admin.ps1' -Mode Preflight
```

`-ExecutionPolicy RemoteSigned`는 자식 프로세스의 `Process` 범위에만 적용됩니다. 그 프로세스에서 서명 없는 로컬 스크립트 실행이 허용될 수 있고, 인터넷에서 가져온 것으로 표시된 스크립트에는 서명 요건이 적용됩니다. 자식 프로세스가 종료되면 해제되므로 별도 원복 명령은 없습니다. 부모 정책과 레지스트리는 유지됩니다. 실행 셸의 `MachinePolicy`나 `UserPolicy`가 설정돼 있으면 해당 정책이 우선합니다. [Microsoft 실행 정책 문서](https://learn.microsoft.com/en-us/powershell/module/microsoft.powershell.core/about/about_execution_policies/)

위 명령은 사전 점검 당시의 절차입니다. 이후 관리자 시험은 사용자 보고로 별도 기록했으며 여기의 실행 정책 관측을 실제 시험 세션에 소급 적용하지 않습니다. [관리자 시험 결과](V01_WINDOWS_SERVICE_ISOLATION.md)
