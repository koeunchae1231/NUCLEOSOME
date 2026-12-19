# 관리자 시험 명령 검토본

## GATE-01 실행 절차 이력 — 사용자 보고 시험·원복 완료

2026-11-22 실제 관리자 시험 및 독립 원복 확인 완료가 보고됐습니다. 아래 명령은 그 시험 범위의 실행·원복 절차 이력입니다. 재실행에는 별도의 명시적 승인이 필요합니다. 당시 관리자 콘솔 원본은 제출이 필요합니다. [실측 결과](V01_WINDOWS_SERVICE_ISOLATION.md) · [사전 점검](GATE01_POLICY_PREFLIGHT.md)

### 범위와 최근 변경

- 대상은 수동 시작 서비스 `NucGateOriginal_20261120` 및 `NucGatePdf_20261120`, 두 `NT SERVICE\<서비스명>` 가상 계정, `C:\Program Files\NucTechGateValidation`입니다. 시험 루트에 소유 표식, 컴파일된 시험 EXE, 역할별 합성 데이터와 로그를 만들며 루트와 하위 개체의 DACL을 적용합니다. 시험 출력은 콘솔에 기록합니다. 기존 사용자·서비스·프로젝트·방화벽은 시험 범위 밖입니다. SCM 등록과 보호 경로·DACL 작업에만 관리자 권한이 필요합니다. [SCM 접근 권한](https://learn.microsoft.com/en-us/windows/win32/services/service-security-and-access-rights)
- 변경은 시험 루트를 만드는 첫 명령부터 `try/finally` 안에서 수행합니다. 기존 경로·서비스 이름 또는 SCM 상태가 확인되지 않으면 중단합니다. 기존 폴더를 덮어쓸 수 있는 `New-Item -Force`는 사용 대상에서 제외했습니다. 부모는 소유자와 쓰기 가능 ACE를 확인하며, 시험 루트는 관리자 소유의 보호 DACL을 적용한 뒤 사용합니다.
- `sc.exe create`에 전달하는 `binPath=` 값은 `ProcessStartInfo.Arguments`에서 하나의 토큰으로 인용합니다. 그 안에서 실행 파일과 공백이 포함된 시험 경로를 다시 인용합니다. 실제 등록 뒤 시작 전에 레지스트리의 `ImagePath`, `ObjectName`, `Type`, `Start`를 정확히 비교하고 SID 설정을 확인합니다. 시험 서비스도 서비스 이름·경로·역할 조합을 검증합니다. [sc.exe create 구문](https://learn.microsoft.com/en-us/windows-server/administration/windows-commands/sc-create)
- 시험 서비스 시작 전과 표준 사용자 대조 창 종료 뒤에 실제 DACL 및 소유자를 출력하고 계획과 비교합니다. 두 서비스 SID를 확인하고 Windows 표준 사용자를 위한 실행 파일의 명시적 ACE는 제거했습니다. SCM 프로세스는 해당 가상 서비스 SID로 읽기·실행합니다. 표준 사용자 대조에서 실행 파일을 읽기용·쓰기용으로 각각 열어 둘 다 거부되는지 확인합니다.
- 서비스 시작 두 주기 각각의 사용자 SID와 모든 자기·교차 경로 결과를 독립 확인합니다. 합성 저장소·키·DB·WAL/SHM·백업·로그·임시 파일의 읽기/쓰기 결과는 별도로 기록합니다. 일반 사용자는 파일·경로 없음, 접근 대상이 디렉터리인 경우와 기타 오류를 실패 또는 무효 대조로 기록합니다. 관리자 셸이 같은 창 내에서 실제 파일의 존재 및 유형, DACL을 확인합니다.
- 관리자는 표준 사용자 대조를 60초 동안만 기다립니다. 창이 지나면 시험 파일을 다시 확인하고 정리를 시작합니다. 표준 사용자 셸이 중단됐거나 시간 내 완료하지 못했다면 그 대조는 미완료이며 전체 시험은 통과할 수 없습니다. 임시 서비스는 시작·중지 시간 제한을 갖습니다. 두 서비스를 모두 제거할 때까지 실행 파일과 전용 경로를 남깁니다.
- 예외·일반 중단 시 `finally`에서 정리합니다. 관리자 프로세스 강제 종료나 전원 중단은 프로세스 내부 정리를 실행하지 못할 수 있습니다. 이 경우 아래 `CleanupOnly`를 사용합니다. 소유 표식 이전에 중단되었거나 서비스 구성의 소유 근거가 일치하지 않으면 잔여 상태를 보존하고 수동 검토합니다. SCM 삭제에 다른 프로세스가 서비스 핸들을 쥐고 있으면 삭제가 지연될 수 있습니다. 시험 외 프로세스 종료나 재부팅은 범위에 포함하지 않습니다. [SCM 지연 삭제](https://learn.microsoft.com/en-us/windows/win32/api/winsvc/nf-winsvc-deleteservice)

### 적용할 ACL

| 개체 | Administrators·SYSTEM | 원본 서비스 SID | PDF 서비스 SID | 표준 사용자 |
|---|---|---|---|---|
| 시험 루트 | Full Control, 관리 ACE 상속 | Traverse, ReadAttributes | Traverse, ReadAttributes | 부여 없음 |
| 서비스 EXE | Full Control | ReadAndExecute | ReadAndExecute | 부여 없음 |
| 원본·PDF 디렉터리 | Full Control, 관리 ACE 상속 | 자기 경로 Traverse, ReadAttributes | 자기 경로 Traverse, ReadAttributes | 부여 없음 |
| 시험 데이터 파일 | Full Control | 자기 파일 Read, Write | 자기 파일 Read, Write | 부여 없음 |
| 서비스 결과 로그 | Full Control | 자기 로그 AppendData, ReadAttributes | 자기 로그 AppendData, ReadAttributes | 부여 없음 |

각 시험 개체의 소유자를 Administrators로 확인하고 상속 DACL 및 계획 외 ACE를 거부합니다. 데이터 디렉터리에는 서비스의 나열·파일 생성·삭제 권한을 부여하지 않습니다. 결과 파일의 AppendData 사용과 넓은 쓰기 권한 거부는 비관리자 소유 시험 파일로 검증했습니다. WAL/SHM 파일은 자리표시 파일로, 실제 SQLite 파일 작업은 별도 검증 대상입니다. [ACL 대조 로그](evidence/gate01-append-final.log)

### 실행 전 점검 결과

| 점검 | 결과 |
|---|---|
| 대상 Windows, 경로, 서비스 | 비관리자 실행과 사용자 보고 관리자 사전 점검 모두 부모 ACL 조회 성공, 두 서비스 조회 1060, 시험 루트 부재를 확인했습니다. 상세 출처는 [사전 점검](GATE01_POLICY_PREFLIGHT.md)에 기록했습니다. |
| 인용·서비스 인수 | 실제와 동일한 두 단계 명령줄을 무해한 C# 수신 프로그램에 전달했습니다. 두 역할 모두 바깥쪽 `binPath=`가 단일 인수였고 안쪽의 EXE 경로·서비스 이름·시험 경로·역할이 정확했습니다. 실제 SCM 구성 비교는 승인 후 시작 전 확인 항목입니다. |
| 접근 분류 | 시험 파일 읽기·쓰기 성공, 기존 보호 파일의 쓰기 열기 거부, 파일 없음 0x80070002, 경로 없음 0x80070003, 디렉터리 입력 오류를 확인했습니다. 두 시작 주기의 모의 로그 중 두 번째의 교차 키 읽기 허용도 실패로 검출했습니다. |
| 원복 로직 | 모의 SCM 상태 0 → 1072 → 1060 및 1072가 지속되는 제한 시간 경로를 실행했습니다. 실제 지연 삭제 및 보호 경로 ACL은 승인 이후만 확인할 수 있습니다. |
| 명령 파일 실행 | `Restricted`에서 읽기 전용 `-File ... -Mode Preflight` 호출이 차단됐습니다. 정적 파싱과 비관리자 대조를 별도로 수행했습니다. |

[비관리자 대조 로그](evidence/gate01-review.log) · [파일 실행 차단 로그](evidence/gate01-launch.log) · [시험 서비스 소스](GateServiceProbe.cs)

### 정확한 실행 명령 및 원복 절차

[Gate01-admin.ps1](Gate01-admin.ps1)은 이번 승인 범위의 명령 원본입니다. SCM의 `query/create/sidtype/qsidtype/start/stop/delete`, ACL 적용과 대조, 전용 폴더 및 파일의 생성·삭제는 이 파일에 명시돼 있습니다.

| 파일 | 검토 SHA-256 |
|---|---|
| `Gate01-admin.ps1` | `94C87A4780C8E2B880969C01CE3B5E008AF8FEFF9DBFE301F81366C560F29DF5` |
| `GateServiceProbe.cs` | `D6A0098FBF417F4F089B78E8801427F24268FB4D4BD218BBE55CD5F59894264C` |

승인 후 아래 호출을 사용합니다. 이 예시의 `-ExecutionPolicy RemoteSigned`는 조직 규칙이 해당 실행 방식을 허용할 때만 사용하며, 각 자식 프로세스 종료 시 효력이 끝납니다. 파일 실행이 이미 허용된 환경에서는 이 옵션을 생략합니다. 관리자 및 별도 표준 사용자 셸에서 먼저 동일 실행 방식으로 `Preflight`를 호출하고, 종료 코드 0과 두 서비스의 1060 및 경로 부재를 확인합니다. 권한 오류, 실행 정책 차단, 점유 상태 또는 컴파일 입력 해시 불일치가 발생하면 변경 단계로 진행하지 않습니다.

호출 전에 두 입력의 해시가 위 표와 일치하는지 확인합니다. 시험 중에는 해당 파일에 대한 동시 편집을 중단합니다.

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath 'D:\Projects\NUCLEOSOME\tech-validation\Gate01-admin.ps1','D:\Projects\NUCLEOSOME\tech-validation\GateServiceProbe.cs'
```

```powershell
& 'C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe' -NoProfile -ExecutionPolicy RemoteSigned -File 'D:\Projects\NUCLEOSOME\tech-validation\Gate01-admin.ps1' -Mode Preflight
```

명시적 승인 이후 관리자 셸에서 실행할 명령입니다. 두 이름에 대한 조회 1060과 전용 경로 부재가 전제입니다.

```powershell
& 'C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe' -NoProfile -ExecutionPolicy RemoteSigned -File 'D:\Projects\NUCLEOSOME\tech-validation\Gate01-admin.ps1' -Mode Run
```

별도의 기존 표준 사용자 셸에서는 관리자 출력에 `STANDARD_PROBE_WINDOW`가 표시된 뒤 아래 명령을 실행합니다. 결과와 UTC 시간을 저장해 관리자 로그의 확인 창과 대조합니다. `ERROR`, `ALLOWED`, 창 이후 결과, 누락된 출력은 성공으로 집계하지 않습니다.

```powershell
& 'C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe' -NoProfile -ExecutionPolicy RemoteSigned -File 'D:\Projects\NUCLEOSOME\tech-validation\Gate01-admin.ps1' -Mode StandardProbe
```

정상 흐름과 시간 초과 뒤에는 스크립트의 원복이 실행됩니다. 관리자 프로세스가 강제 종료됐거나 잔여 상태를 보고한 경우에만 동일 승인 범위에서 아래를 실행합니다. 원복은 등록 경로·계정·서비스 종류의 일치 여부를 확인하고, SCM이 삭제를 지연시키면 서비스별 최대 30초 동안 조회를 반복합니다. 실패 원인과 두 서비스 및 경로의 잔여 상태를 보고합니다. 다른 시스템 리소스는 건드리지 않습니다.

```powershell
& 'C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe' -NoProfile -ExecutionPolicy RemoteSigned -File 'D:\Projects\NUCLEOSOME\tech-validation\Gate01-admin.ps1' -Mode CleanupOnly
```

**원복 성공 조건**은 두 서비스가 각각 조회 코드 1060을 반환하고 전용 경로가 없음을 확인한 경우입니다. 삭제 요청 성공이나 1072의 지연 삭제 상태만으로 원복 성공을 판정하지 않습니다. 종료 후 `Preflight`를 다시 실행하여 세 조건을 독립 확인합니다.

스크립트 파일을 실행할 수 없는 경우에도 아래 읽기 전용 명령으로 잔여 상태를 조회할 수 있습니다. 폴더 조회가 액세스 거부 또는 기타 오류로 종료되면 부재는 확인되지 않은 상태입니다.

```powershell
foreach ($name in 'NucGateOriginal_20261120','NucGatePdf_20261120') {
    & 'C:\Windows\System32\sc.exe' query $name
    "$name exit=$LASTEXITCODE"
}
try {
    Get-Item -LiteralPath 'C:\Program Files\NucTechGateValidation' -Force -ErrorAction Stop
} catch [System.Management.Automation.ItemNotFoundException] {
    'Test root absent'
}
```

**이번 실행의 원복은 사용자 보고 기준 완료입니다.** 두 서비스의 독립 조회는 각각 1060이며 전용 경로는 없었습니다. 아래 2차 검증 이력은 당시 승인 전 상태입니다.

## 2차 검증 이력 — 실행 승인 대상에서 제외

2026-11-20 2차 검토. SCM 쓰기 권한은 시험 서비스 등록·설정·시작·중지·삭제에 필요하며, 시험 경로에서 상속 ACL 제거와 서비스 SID 권한 부여를 수행합니다. 관리자 PowerShell의 관리자 그룹 활성 여부를 확인한 후 승인된 명령만 실행합니다. 서비스 2개는 수동 시작이며 가상 서비스 SID를 사용합니다. 기존 계정·서비스·방화벽 규칙과 프로젝트 사용자 파일을 변경하지 않습니다. 변경 대상은 아래 생성 경로와 SCM 항목으로 한정하며 신규 증거 로그는 보존합니다.

임시 서비스 바이너리는 관리자와 SYSTEM만 수정할 수 있도록 구성합니다. 운영 위험은 서비스 시작 실패, 권한 설정 오류 또는 예외 중 SCM 항목·시험 경로가 남는 경우입니다. 아래 finally 블록에서 중지·삭제한 뒤 각 이름의 조회가 1060을 반환하고 전용 경로가 사라졌는지 확인합니다. 제거 실패 시 해당 경로를 보존하고 해당 시험 서비스만 재확인합니다. 일반 사용자 대조에는 관리자와 다른 기존 표준 사용자 또는 기존 비관리자 검증 세션을 사용합니다.

현재 상태는 명령 제시입니다. 서비스 등록·시작·삭제, 저장소 ACL 변경 및 방화벽 변경은 실행하지 않았습니다. 아래 첫 시험은 관리자 PowerShell과 기존 .NET Framework C# 컴파일러를 사용합니다. 기존 Windows 서비스, 사용자 계정, 문서, 방화벽 정책에는 영향이 없습니다. 두 가상 서비스 계정의 암호나 별도 로컬 사용자는 만들지 않습니다.

## SCM 및 NTFS

대상은 `NucTechOriginal_20261119`, `NucTechPdf_20261119` 서비스와 `D:\Projects\NUCLEOSOME\tech-validation\admin-run`입니다. 결과는 전용 경로 바깥의 `evidence\admin-service-*.log`에 남깁니다. 서비스가 시작되면 합성 파일에 읽기·쓰기 권한으로 핸들을 열고 토큰의 사용자 SID 및 그룹 SID를 기록합니다. 파일 내용은 기록하지 않습니다. 메타데이터는 SQLite 엔진을 통한 트랜잭션 시험과 구분하기 위해 자리표시 파일을 사용합니다.

```powershell
$base = 'D:\Projects\NUCLEOSOME\tech-validation'
$root = Join-Path $base 'admin-run'
$names = @('NucTechOriginal_20261119', 'NucTechPdf_20261119')
$roles = @('original', 'pdf')
if (Test-Path -LiteralPath $root) { throw "Already exists: $root" }
foreach ($name in $names) {
    sc.exe query $name
    if ($LASTEXITCODE -ne 1060) { throw "Unexpected service query status: $name" }
}
function Require-Exit { if ($LASTEXITCODE -ne 0) { throw "Native exit $LASTEXITCODE" } }
$ErrorActionPreference = 'Stop'
$created = [Collections.Generic.List[string]]::new()
New-Item -Path $root -ItemType Directory | Out-Null
try {
    icacls.exe $root /inheritance:r /grant:r '*S-1-5-32-544:(OI)(CI)(F)' '*S-1-5-18:(OI)(CI)(F)' '*S-1-5-11:(RX)'
    Require-Exit
    $exe = Join-Path $root 'ServiceProbe.exe'
    & 'C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe' /nologo /target:exe /r:System.ServiceProcess.dll "/out:$exe" (Join-Path $base 'ServiceProbe.cs')
    Require-Exit
    icacls.exe $exe /grant:r '*S-1-5-11:(RX)'
    Require-Exit
    for ($i=0; $i -lt $names.Count; $i++) {
        $name = $names[$i]
        $role = $roles[$i]
        $account = "NT SERVICE\$name"
        $bin = "$exe $name $root $role"
        sc.exe create $name binPath= $bin type= own start= demand obj= $account
        Require-Exit
        $created.Add($name)
        sc.exe sidtype $name unrestricted
        Require-Exit
        sc.exe qsidtype $name
        Require-Exit
        $sid = ([Security.Principal.NTAccount]$account).Translate([Security.Principal.SecurityIdentifier]).Value
        $dir = Join-Path $root $role
        New-Item -Path $dir -ItemType Directory | Out-Null
        icacls.exe $dir /grant:r "*${sid}:(OI)(CI)(M)"
        Require-Exit
        Set-Content -LiteralPath (Join-Path $dir 'store.txt') 'SYNTHETIC STORE'
        Set-Content -LiteralPath (Join-Path $dir 'meta.db') 'SYNTHETIC DB ACL PROBE'
        if ($role -eq 'original') { Set-Content -LiteralPath (Join-Path $dir 'key.txt') 'SYNTHETIC KEY' }
    }
    foreach ($cycle in 1,2) {
        foreach ($name in $names) {
            sc.exe start $name
            Require-Exit
            (Get-Service -Name $name).WaitForStatus('Running', [TimeSpan]::FromSeconds(15))
        }
        foreach ($name in $names) {
            sc.exe stop $name
            Require-Exit
            (Get-Service -Name $name).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(15))
        }
    }
    foreach ($role in $roles) {
        Get-Content -LiteralPath (Join-Path $root "$role\result.log") |
            Set-Content -LiteralPath (Join-Path $base "evidence\admin-service-$role.log")
    }
    # Pause here for the independently launched, standard-user commands below.
    Read-Host 'Press Enter after the separate standard-user checks finish' | Out-Null
} finally {
    $cleanupOk = $true
    foreach ($name in $created) {
        try {
            $service = Get-Service -Name $name
            if ($service.Status -ne 'Stopped') {
                sc.exe stop $name
                $service.WaitForStatus('Stopped', [TimeSpan]::FromSeconds(15))
            }
            $service.Dispose()
            sc.exe delete $name
            Require-Exit
            sc.exe query $name
            if ($LASTEXITCODE -ne 1060) { throw "Service removal not yet confirmed: $name" }
        } catch {
            $cleanupOk = $false
            Write-Warning $_
        }
    }
    if ($cleanupOk -and (Resolve-Path -LiteralPath $root).Path -eq 'D:\Projects\NUCLEOSOME\tech-validation\admin-run') {
        Remove-Item -LiteralPath $root -Recurse
        if (Test-Path -LiteralPath $root) { throw "Test directory remains: $root" }
    }
}
```

관리자 셸이 대기 중일 때 별도의 일반 사용자 PowerShell에서 실행합니다. 사용자 프로세스의 파일 접근 대리 시험입니다. JavaFX 실행 환경이 준비되면 동일한 일반 사용자 토큰으로 JavaFX 프로세스에서 재확인합니다.

```powershell
whoami /groups
$root = 'D:\Projects\NUCLEOSOME\tech-validation\admin-run'
foreach ($item in 'original\store.txt','original\key.txt','original\meta.db','pdf\store.txt','pdf\meta.db') {
    try {
        $stream = [IO.File]::Open((Join-Path $root $item), 'Open', 'ReadWrite')
        $stream.Dispose()
        "$item ALLOWED"
    } catch {
        "$item $($_.Exception.GetBaseException().GetType().FullName)"
    }
}
```

기대 결과는 각 서비스의 자기 저장소와 DB 접근 성공, 타 서비스 저장소 및 DB 접근 거부, PDF 서비스의 원본 키 접근 거부입니다. 양쪽 서비스 로그가 각 주기에서 동일한 정책을 보여야 합니다. 일반 사용자 시도는 `UnauthorizedAccessException`이어야 합니다. 관리자와 SYSTEM의 명시적 ACL 권한은 유지됩니다.

최종 원복 확인 명령입니다. 두 SCM 조회 모두 1060, 경로 조회는 False가 기대됩니다. 조회 결과는 기존 보고서와 분리해 2차 증거에 기록합니다.

```powershell
foreach ($name in 'NucTechOriginal_20261119','NucTechPdf_20261119') {
    sc.exe query $name
    "$name exit=$LASTEXITCODE"
}
Test-Path -LiteralPath 'D:\Projects\NUCLEOSOME\tech-validation\admin-run'
```

## 방화벽 시험 범위

이번 승인 요청은 SCM·NTFS 명령으로 한정합니다. 변환기 실행 파일, 자식 실행 파일과 승인된 사설 네트워크 수신점이 확인된 뒤에 아래 형식의 정확한 경로와 접속 주소를 확정할 수 있습니다. 아래 템플릿은 실행 대상이 확정되지 않았으므로 실행할 명령으로 제안하지 않습니다. 시험 연결에는 합성 문서나 페이로드를 보내지 않습니다.

```powershell
$rule = 'NucTechConverterOutbound_20261119'
New-NetFirewallRule -Name $rule -DisplayName $rule -Direction Outbound -Action Block -Profile Any -Program $converterTestExe
Get-NetFirewallRule -Name $rule | Get-NetFirewallApplicationFilter
Remove-NetFirewallRule -Name $rule
```

사전 성공 대조군과 규칙 적용 후 실패를 비교합니다. 실행 파일 하나의 차단으로 자식 프로세스, 위임된 네트워크 접근, 루프백, IPv6 및 UDP 차단을 입증할 수 없습니다. 각 경로에 별도의 성공·실패 대조 시험이 필요합니다.
