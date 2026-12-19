# GATE-01B 서비스 간 보안 격리 실행 계획

2026-11-23 · 비상승 사전 검증 완료 · 관리자 승인 준비 READY · 2~5단계 NOT TESTED

## 실행기 후보와 사전 검증

- [Gate01B-admin.ps1](Gate01B-admin.ps1)은 적용·실행·종료를 조율한다. 관리자 셸, 해시 일치, 고정된 루트, SCM 이름 충돌 검사와 보호된 저널을 요구한다. [Gate01BPaths.cs](Gate01BPaths.cs)는 원자적 디렉터리 생성, 재분석 지점·하드링크 거부, 볼륨·파일 ID 조회, 핸들 기반 삭제를 담당한다.
- [Gate01BProbe.cs](Gate01BProbe.cs)는 토큰, SCM 접근 마스크, 파일 작업, 로컬 파이프 SID와 모의 요청을 확인한다. [Gate01BDatabase.cs](Gate01BDatabase.cs)는 시스템 SQLite의 WAL, 동시 읽기 스냅숏, 커밋 및 재연결을 시험한다.
- [비상승 검증 로그](../target/verification/gate-01b/preapproval-verification.log)에 x64 경고 오류화 빌드, PowerShell 구문 검사, SQLite 3.53.4의 CRUD·WAL·재연결 대조, 대체 프로세스의 네이티브 인수 전달, 합성 경로의 파일 ID·핸들 삭제를 기록했다. 이 대조에서 Windows 서비스, 시험 ACL, 실제 서비스 파이프를 사용하지 않았다.
- 관리자 후보 명령은 RunAs를 사용하지 않는다. 승인 전에는 아래 관리자 호출을 실행하지 않는다. 비상승 대조는 첫 번째 라운드에서 실행기가 표시한 GUID를 사용하며 표준 셸 출력과 UTC를 따로 보존한다.

~~~powershell
# 프로젝트 루트, 일반 셸에서 비상승 대조
$out = 'target\verification\gate-01b'
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /platform:x64 /warn:4 /warnaserror+ /r:System.ServiceProcess.dll "/out:$out\Gate01BProbe.exe" 'tech-validation\Gate01BProbe.cs' 'tech-validation\Gate01BDatabase.cs'
if ($LASTEXITCODE) { throw 'Compile failed' }
& "$out\Gate01BProbe.exe" --self-test $out
# 실제 시험 승인 이후에만 수행할 별도 비상승 대조
# & "$out\Gate01BProbe.exe" --standard <실행 GUID>
~~~

~~~powershell
# 승인 후 프로젝트 루트의 상승된 x64 Windows PowerShell 콘솔에서 실행
.\tech-validation\Gate01B-admin.ps1 -ProbeHash 'A5CA979301E6DBF176D2166A10F885AE83D21DE5AA859E323D81CCD7EBA184C2' -PathHelperHash '180104926686FE77E486B0100DEA480C8169EFB7C7AD3BD17EF5D74A10D4B918' -StandardSid '<비상승 셸에서 whoami /user로 확인한 SID>'
# 강제 종료 후 원복 전용 실행은 같은 명령과 해시에 -StandardSid 대신 다음 두 인수를 사용
# -RecoveryRunId '<콘솔에 기록된 실행 GUID>' -RecoveryRootId '<콘솔에 기록된 볼륨:파일 ID>'
~~~

관리자 콘솔에 실행 GUID가 표시되면 비상승 콘솔에서 Gate01B-standard.ps1에 -RunId로 전달한다. 비상승 스크립트는 성공한 프로브의 G01B1 결과를 target/verification/gate-01b/standard-<GUID>.txt에 새 파일로만 기록한다. 관리자는 180초 동안 해당 파일을 기다린다. 고정된 로컬 NTFS 경로에서 상위 디렉터리를 고정하고, 링크를 거부하며, 쓰기·삭제 공유를 막은 하나의 핸들로 파일 소유 SID와 본문을 확인한다. GUID, SID, UTC 창, 23건의 접근 거부, 전체 서비스 시험, 원복까지 통과해야 후보 PASS가 나온다.

이 방식은 신뢰하는 시험 운영자가 실행한 결과의 전달 절차다. 파일 소유자와 내용 검증은 동일 SID 사용자가 읽기 전에 증거 전체를 위조하는 것을 독립적으로 인증하지 못한다. 관리자는 이 파일을 읽기만 하며 실행하거나 삭제하지 않는다. 시험 종료 후 파일을 증거로 보존하거나, 보존이 필요 없으면 원래 비상승 콘솔에서 해당 GUID 파일 하나만 제거한다. [시험 결과](GATE01B_RESULTS.md) · [변경 후 해시 및 회귀 로그](../target/verification/gate-01b/file-evidence-retest.log)

원복 재진입은 보호 저널과 경로 ID, SCM 설정, 기록된 프로세스 신원을 대조한다. 확인되지 않은 서비스·프로세스나 잠긴 파일을 만나면 해당 상태를 보존하고 중단한다. 저널이 있는 control 디렉터리는 다른 데이터 뒤에 정리한다. [재검증 스크립트](Gate01B-preapproval.ps1)와 [실행 로그](../target/verification/gate-01b/preapproval-retest.log)에 표준 증거 결손·실패 대조와 합성 타임아웃·강제 종료 후의 저널 재조회, 잔여 파일 보존 및 확인된 재진입을 기록했다. 실제 SCM 질의는 모의 응답을 사용했고 합성 리소스의 ACL은 변경하지 않았다.

## 기준과 사전 조사

시스템 설계도 v1.1 §3.1, §3.2, §7.1, §7.2, §9, §13과 요구사항 v0.5 G-03, O-10, A-01, A-02, S-01~04, U-01을 대조했다. 서비스별 저장소와 SQLite DB, 인증된 로컬 IPC, 작업별 인가를 시험에 반영한다. 제품 정책 충돌은 확인되지 않았다. 가상 서비스 계정은 SCM의 실행 주체이며 일반 사용자 계정을 추가할 필요가 없다.

기존 [GATE-01 보고서](GATE01_WINDOWS_ISOLATION_POC.md), [프로브](G01ReadOnlyProbe.cs), [관측 로그](../target/verification/gate-01/g01-observations.log)를 검토했다. 종전 SCM 시작 2회와 읽기·쓰기 격리 PASS는 사용자 제공 결과이며 원본 출력은 별도 확보가 필요하다. 후속 GATE-01의 동일 SID 기반 IPC·모의 인가 관측과 파일 시험은 실제 교차 서비스 SID, 전체 CRUD, SQLite WAL/SHM의 증거로 사용하지 않는다.

[1단계 로그](../target/verification/gate-01b/stage-1-readonly.log)에 Windows 11 Home 25H2 빌드 26200.9974, 비상승 토큰, C/D NTFS, 두 신규 서비스에 대한 SCM 오류 1060, 전용 경로 부재와 Program Files ACL 조회를 기록했다. 시스템 winsqlite3.dll은 파일 버전 리소스 3.53.4와 해시만 확인했다. 실제 SQLite 런타임과 WAL 모드는 승인 후 별도로 확인한다.

## 변경 범위 및 실행 주체

| 대상 | 시험값 |
|---|---|
| 서비스 | NucGate01BOriginal_20261123, NucGate01BPdf_20261123 |
| 서비스 계정 | 각각 NT SERVICE\NucGate01BOriginal_20261123, NT SERVICE\NucGate01BPdf_20261123 |
| SCM | 수동 시작, 독립 프로세스, Service SID UNRESTRICTED, 복구 자동 동작 미설정 |
| 실행 루트 | C:\Program Files\NucTechGate01B_20261123 |
| 하위 경로 | bin\Gate01BProbe.exe, original\, pdf\, 관리자 전용 control\ |
| 증거 및 빌드 경로 | D:\Projects\NUCLEOSOME\target\verification\gate-01b\ |
| 로컬 파이프 | \\.\pipe\NUCLEOSOME.Gate01B.20261123.<실행 GUID> |

관리자 토큰은 전용 루트 생성·ACL 적용, SCM 등록·SID 설정·시작·중지·삭제, 보호된 실행 파일 배치와 원복에만 필요하다. 각 프로브는 자기 가상 계정으로 실행한다. 기존 비상승 사용자 시험은 별도 셸에서 수행하고 실제 SID와 상승 여부를 기록한다. 전역 설정, 기존 서비스, 제품 파일은 시험 대상에서 제외한다.

루트는 Program Files의 실제 보안 설명자와 reparse 상태를 재확인한 뒤 관리자 소유의 보호된 DACL로 생성한다. SYSTEM과 Administrators에 관리 권한, 두 서비스 SID에 루트 통과와 bin 읽기·실행을 부여한다. original/pdf에는 각각 해당 서비스 SID의 Modify 상속과 SYSTEM/Administrators의 관리 권한만 부여한다. control과 소유 증거는 관리자만 쓴다. 일반 사용자용 접근 프로브는 D:의 별도 빌드 산출물을 사용한다. 각 보안 설명자를 조회해 소유자, 보호 플래그, ACE SID·권한·상속을 대조하고, 전용 경로의 reparse 항목 또는 예상 밖 ACE 발견 시 서비스를 시작하기 전에 중단한다.

## 실행 명령 범위

### 정적 검토에서 수정한 실행 순서

기존 Gate01-admin.ps1에서 네이티브 인수 구성과 SCM 조회 방식을 대조했다. 이전 계획은 서비스 SID 확인 시점보다 ACL 적용 시점을 앞세웠고, 원복 예시에는 소유권 및 상태 검사가 주석으로만 있었다. 아래 발췌는 구현 계약이다. 승인용 실행기는 모든 선행 조건을 코드로 강제해야 한다.

1. 실행 GUID, 승인된 바이너리 SHA-256과 경로, 서비스 이름을 관리자 전용 control 저널에 기록한다. 루트와 control을 생성할 때는 보호 DACL을 포함한 보안 설명자를 CreateDirectoryW에 넘기고, 새 디렉터리 직접 생성 성공만 소유 근거로 채택한다. 기존 경로 발견, 경로·파일 종류 불명, 재분석 지점, 상위 디렉터리의 비관리자 삭제·대체 권한은 중단 조건이다. 커밋 전에 작업이 끊겨 소유권을 입증할 수 없는 경우 수동 확인 대상으로 남긴다.
2. 두 서비스는 먼저 시작 금지 상태로 각각 등록한다. 각 등록 전에 의도를 남기고, 실제 등록 성공 시 즉시 저널을 갱신한다. 실행 GUID를 ImagePath에 포함시킨다. 계정 조회와 서비스별 SID 확인은 등록 후 진행하며, 이름→SID 왕복 매핑, 두 SID의 고유성, 서비스별 계정 대응을 확인한다. 이름 충돌이나 계정 확인 실패 시 시작하지 않는다.
3. UNRESTRICTED는 서비스 SID를 토큰에 포함시키는 설정이다. 계정과 SID 값이 일치하면 단일 신원으로 해석한다. 실제 토큰의 공용 그룹과 권한을 기록하고 관리자 그룹 활성 또는 백업·복구·소유권 취득 권한 보유 시 시험을 중단한다. 파이프 서버의 impersonation에 필요한 권한과 실제 토큰의 나머지 권한은 정적 검토 및 실측 대상으로 둔다. 서비스 로그온 실패 시 전역 권한을 변경하지 않는다.
4. ACL 적용 및 재조회, 실행 파일 해시 확인, SCM ImagePath·ObjectName·SID 유형·서비스 DACL 검사를 모두 통과한 후 수동 시작을 허용한다. SCM DACL은 표준 사용자와 두 서비스 토큰에서 상대 서비스의 시작·정지·구성 변경·삭제·DACL 변경 권한이 없는지 확인한다. 위반 시 기존 SCM DACL을 임의 수정하지 말고 중단한다.

### ACL 적용 코드 계약

아래 PowerShell은 ACL 문자열만 구성한다. 두 SID는 검증된 SecurityIdentifier 값이며, 입력을 이름 문자열로 대체하지 않는다. D:P는 각 경계의 상위 상속을 차단한다. 관리자·SYSTEM ACE만 관리 권한을 가진다. 시험 서비스는 볼륨이나 Program Files에 추가 권한을 받지 않는다.

~~~powershell
# $originalSid, $pdfSid = 확인된 SecurityIdentifier의 Value
$adminTree = '(A;OICI;FA;;;SY)(A;OICI;FA;;;BA)'
$adminLeaf = '(A;;FA;;;SY)(A;;FA;;;BA)'
$acl = @{
    RootBeforeRegistration = "O:BAD:P$adminTree"
    Root = "O:BAD:P$adminTree(A;;0x20;;;$originalSid)(A;;0x20;;;$pdfSid)"
    Control = "O:BAD:P$adminTree"
    Bin = "O:BAD:P$adminTree(A;;0x20;;;$originalSid)(A;;0x20;;;$pdfSid)"
    Executable = "O:BAD:P$adminLeaf(A;;0x1200A9;;;$originalSid)(A;;0x1200A9;;;$pdfSid)"
    Original = "O:BAD:P$adminTree(A;;0x1201BF;;;$originalSid)(A;OICIIO;0x1301BF;;;$originalSid)(A;OICIIO;RC;;;OW)"
    Pdf = "O:BAD:P$adminTree(A;;0x1201BF;;;$pdfSid)(A;OICIIO;0x1301BF;;;$pdfSid)(A;OICIIO;RC;;;OW)"
}
~~~

루트와 bin의 서비스 ACE는 트래버스 전용이며 상속되지 않는다. 실행 파일은 직접 읽기·실행 ACE만 갖는다. 저장소 디렉터리 자체의 서비스 마스크 0x1201BF에는 DELETE, WRITE_DAC, WRITE_OWNER, FILE_DELETE_CHILD가 없다. 하위 객체의 0x1301BF는 자기 파일 삭제를 포함한다. OWNER RIGHTS 상속 ACE는 서비스 소유 파일에서 소유자의 암묵적 WRITE_DAC를 제어한다. 이는 프로브가 기본 상속으로 파일을 생성하는 경우의 시험 경계다. 서비스가 임의 보안 설명자를 지정하는 경우와 모든 공유·특권 경계는 별도 검증 범위다.

실제 적용은 새 디렉터리·파일 생성 시 해당 설명자를 지정하고, 기존 시험 루트의 DACL만 확인된 핸들에 적용한다. 실행 파일은 관리자 전용 상태에서 검증된 소스로부터 새 파일로 배치한 뒤 확인된 핸들에 최종 ACL을 적용한다. 실행기에는 보안 설명자 변환·적용 및 GetSecurityInfo 재조회가 필요하다. 소유자, DACL 보호 비트, SID·ACE 종류·마스크·상속 플래그를 비교한다. DB/WAL/SHM은 생성 후 상속 상태를 각각 확인한다. 비상승 사용자의 실행 파일 읽기·쓰기·삭제·교체도 부정 대조로 추가한다.

아래는 SCM 명령 참조다. 후보 프로브 및 ACL 코드는 위 파일에 있다. 강제 종료 후 원복 재진입까지 확정하고 명시적 승인을 받으면 실행할 수 있다.

~~~powershell
$original = 'NucGate01BOriginal_20261123'
$pdf = 'NucGate01BPdf_20261123'
$runRoot = 'C:\Program Files\NucTechGate01B_20261123'
sc.exe query $original
sc.exe query $pdf
Test-Path -LiteralPath $runRoot
# 사전 조건은 두 쿼리 1060 및 경로 False
# 관리자 전용 루트와 저널 생성 및 실행 GUID 기록 후에만 실행
foreach ($name in @($original, $pdf)) {
    $role = if ($name -eq $original) { 'original' } else { 'pdf' }
    $imagePath = '"{0}\bin\Gate01BProbe.exe" --service {1} --role {2} --root "{0}" --run-id {3}' -f $runRoot,$name,$role,$runId
    $sc = New-Object System.Diagnostics.ProcessStartInfo
    $sc.FileName = Join-Path ([Environment]::SystemDirectory) 'sc.exe'
    $sc.UseShellExecute = $false
    $escaped = $imagePath.Replace('"','\"')
    $sc.Arguments = 'create {0} type= own start= disabled obj= "NT SERVICE\{0}" binPath= "{1}"' -f $name,$escaped
    $process = [System.Diagnostics.Process]::Start($sc)
    if (-not $process.WaitForExit(10000)) {
        throw "SCM create outcome unknown for $name"
    }
    if ($process.ExitCode -ne 0) { throw "SCM create failed for $name" }
    sc.exe sidtype $name unrestricted
    if ($LASTEXITCODE -ne 0) { throw "SCM sidtype failed for $name" }
    sc.exe qc $name
    sc.exe qsidtype $name
    sc.exe sdshow $name
}
# 저장된 ImagePath·계정·SID 유형·서비스 DACL과 파일 ACL 대조 후에만 실행
sc.exe config $original start= demand
# 실제 시작 유형과 종료 코드 확인
sc.exe config $pdf start= demand
# 실제 시작 유형과 종료 코드 확인
sc.exe start $original
sc.exe start $pdf
# 준비 신호, 토큰, PID 및 시험 로그로 확인
# SQLite 재시작 시험은 각 서비스를 stop → STOPPED 확인 → start
~~~

등록 명령은 자식 프로세스에 전달할 한 개의 binPath 인수 안에서 EXE와 루트에 각각 따옴표를 보존한다. 승인 후 등록 직후 레지스트리 ImagePath 원문과 SCM 설정을 대조하고, 시험 시작 시 프로브가 인수·경로·역할의 정확한 파싱을 확인하도록 한다. 위 발췌의 독립 실행은 예정되어 있지 않다.

## 시험 코드 계약과 판정

| ID | 코드 동작 및 기대 결과 | 현재 판정 |
|---|---|---|
| 01B-FS | CreateFileW/WriteFile/ReadFile/DeleteFileW/FindFirstFileW로 owner와 상대 역할의 생성·읽기·쓰기·삭제·열거 대조. owner 성공, 상대와 표준 사용자 ERROR_ACCESS_DENIED(5). 읽기·쓰기·삭제 대조용 파일은 owner가 먼저 생성하고 각 시험 직전 존재를 확인. 생성은 별도 신규 파일명과 CREATE_NEW 사용 | NOT TESTED |
| 01B-PIPE | 원본 서비스가 PIPE_REJECT_REMOTE_CLIENTS와 명시적 DACL로 서버 생성. PDF SID에 필요한 개별 권한만 부여하며 GENERIC_WRITE와 FILE_CREATE_PIPE_INSTANCE를 피함. PDF 연결 성공, 비허용 표준 사용자 및 별도 역방향 부정 시험에서 원본 서비스 연결 오류 5. 역방향 대조는 PDF 서버 소유의 별도 파이프와 원본 SID를 제외한 DACL 사용. 서버는 메시지를 읽은 뒤 ImpersonateNamedPipeClient/OpenThreadToken/GetTokenInformation으로 신원 확인, RevertToSelf 보장. 동일 연결에서 허용된 모의 요청과 금지된 모의 요청을 각각 확인 | NOT TESTED |
| 01B-SQL | 실제 winsqlite3을 시스템 디렉터리에서 로드하고 sqlite3_libversion 기록. 두 서비스가 독립 DB에 PRAGMA journal_mode=WAL, 트랜잭션·커밋을 실행. 열린 연결과 대기 중인 읽기 트랜잭션을 유지하면서 DB/WAL/SHM 존재와 각각의 ACL, 상대의 직접 읽기·쓰기·삭제 및 디렉터리 내 교체 차단을 확인. 정상 정지 후 재시작하여 커밋된 행 확인, 새 거래로 WAL/SHM 재생성을 확인 | NOT TESTED |
| 01B-ROLLBACK | 소유한 SCM 등록·PID·전용 경로만 원복. 두 서비스 1060, 시험 PID 종료, 전용 경로 부재 확인. 기존 설정 읽기 전용 스냅숏과 사후 대조 | NOT TESTED |

시험 코드는 GetTokenInformation으로 TokenUser, 그룹 SID·속성, privileges, integrity level, 상승 상태, restricted SID 여부를 기록한다. 서비스 계정 SID와 Service SID가 같은 값으로 나타나는 경우 그 사실을 기록하며 두 경계를 독립 검증했다고 판정하지 않는다. 두 계정에 공통으로 부여된 그룹과 권한을 ACL 비교에 포함한다. 관리자·SYSTEM 및 백업·복구 권한 보유자 차단은 별도 경계다. 모의 요청 인가는 제품의 사용자 인증 결과로 사용하지 않는다.

모든 케이스에 UTC, 역할/PID/SID, 객체, 접근 마스크, API 결과, 원시 Win32 오류와 대조 결과를 남긴다. 파일 없음, 공유 위반, 타임아웃, 파이프 부재·포화는 접근 거부로 집계하지 않는다. WAL/SHM 삭제·교체 시험에서 열린 핸들이 만드는 공유 위반이 관측되면 서비스 소유의 폐쇄 가능한 대조 파일과 실제 ACL로 구별하고, 실제 파일 거부 근거가 불충분하면 PARTIAL을 유지한다. 로그에는 합성 값만 사용하고 관리자 측에서 승인된 증거 사본을 작업 경로에 보존한다.

## 원복 명령과 실패 대응

사전 충돌 검사와 함께 보호된 소유 기록에 실행 GUID, 정확한 경로, 두 서비스 이름, 실행 파일 해시 및 단계별 생성 확인을 남긴다. 매 변경 직후 실제 상태를 기록하고 전체 구간을 try/finally로 감싼다. 강제 종료에 대비해 별도 관리자 셸에서도 같은 소유 확인과 원복 절차를 수행할 수 있게 한다. 생성 경계에서 중단되어 소유권을 확정할 수 없으면 해당 리소스를 보존하고 상태를 보고한다.

~~~powershell
# 소유 기록과 SCM ImagePath 및 서비스 계정 일치 확인 후, 생성된 서비스별 실행
sc.exe stop $pdf
sc.exe stop $original
# STOPPED 및 기록된 시험 PID의 종료를 확인하고 삭제
sc.exe delete $pdf
sc.exe delete $original
# 닫힌 SCM 핸들 기준으로 최대 60초간 폴링, 각각 1060 확인
sc.exe query $pdf
sc.exe query $original
# 두 서비스 모두 1060을 확인한 다음에만 관리자 실행기의 경로 원복 단계로 이동
~~~

위 명령은 순서 참조용이다. 실행기는 모든 SCM 호출에 제한 시간을 적용한다. 시간 초과 시 시작·정리 명령을 연달아 발행하지 않고 요청의 실제 결과와 자식 프로세스 종료부터 확인한다. 삭제 전에는 저널과 일치하는 서비스 설정, STOPPED, 캡처한 시험 프로세스 핸들의 종료를 확인한다. PID 재사용 가능성이 있으므로 PID만으로 프로세스를 종료하지 않는다. 삭제 후 모든 조회 핸들을 닫고 60초 이내에 1060을 재확인한다. 1072 및 조회 오류는 완료로 계산하지 않는다.

파일 원복은 두 서비스의 부재와 프로세스 종료 후에만 수행한다. 루트와 상위 경로를 핸들 기준으로 재검증하고 루트의 볼륨·파일 ID를 저널과 대조한다. 일반 항목을 리프부터 열어 고정된 루트 범위와 재분석 여부를 확인하고, 확인한 핸들에 삭제를 표시한다. 재분석 지점, 공유 위반, 경로 불일치, 확인 실패가 발생하면 재귀 삭제나 권한 변경으로 우회하지 않는다. 마지막에는 루트의 정확한 경로 조회에서 파일 부재만 성공으로 인정한다. 보호된 저널은 경로 삭제 직전까지 유지하며, 증거를 보존하지 못하면 잔여 상태로 보고한다.

삭제 지연, 열린 핸들, 잠긴 파일, 서비스 시작 실패 또는 ACL 적용 일부 실패가 예상 위험이다. 대기 한도를 넘기거나 소유 증거가 불일치하면 관련 상태·오류·PID·잔여 경로를 기록하고 중단한다. 임의 권한 변경, 관련 없는 프로세스 종료 또는 다른 리소스 삭제는 하지 않는다. 성공 조건은 두 서비스 모두 1060, 소유 시험 프로세스 종료, 전용 경로 제거다.

## 승인 범위

두 테스트 서비스 등록과 서비스 SID 설정, 전용 루트 및 ACL 생성, 프로브 시작·정지·재시작, 합성 파일·파이프·SQLite 시험, 증거 보존과 전용 리소스 원복에 명시적 승인이 필요하다. 위 변경 명령은 실행하지 않았다.

## 공식 자료

- [Microsoft Service SID 설정](https://learn.microsoft.com/en-us/windows/win32/api/winsvc/ns-winsvc-service_sid_info)
- [Microsoft 서비스 보안 및 접근 권한](https://learn.microsoft.com/en-us/windows/win32/services/service-security-and-access-rights)
- [Microsoft Named Pipe DACL과 접근 마스크](https://learn.microsoft.com/en-us/windows/win32/ipc/named-pipe-security-and-access-rights)
- [Microsoft CreateNamedPipeW](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-createnamedpipew)
- [SQLite WAL 동작과 부속 파일](https://sqlite.org/wal.html)
