# GATE-01 Windows Home 보안 격리 PoC

**확장 검증 판정 PARTIAL.** Windows 11 Home 25H2 빌드 26200.9974에서 SCM 조회와 접근 권한 검사, NTFS 시험 위치의 기본 파일 연산, Named Pipe의 허용·거부 및 연결과 작업 권한의 분리를 비관리자로 관측했습니다. 2026-11-22에 사용자가 보고한 기존 GATE-01 **PASS는 시험 서비스의 계정·SID, 합성 파일 읽기·쓰기, 두 시작 주기, 일반 사용자 거부 및 원복 범위**로 유지합니다. 이번 확장 범위에는 서비스 주체별 생성·삭제와 교차 SID IPC가 추가되므로 기존 PASS의 범위를 확장하지 않습니다. [기존 실측 요약](V01_WINDOWS_SERVICE_ISOLATION.md)

## 설계 기준

- v1.1 §3.1·3.2·9·13과 v0.5 G-03·O-10·S-02·S-03은 별도 원본·PDF 프로세스와 저장소 권한, 가상 서비스 계정/서비스 SID/NTFS ACL 검증, UI의 직접 저장소 접근 금지를 요구합니다. 별도 일반 Windows 계정 생성은 요구하지 않습니다.
- v1.1 §3.2·7.1·7.2와 v0.5 A-01·A-02·A-06·A-07·S-04·U-01은 인증된 로컬 IPC, OS가 제공한 상대 주체, 서비스별 요청 인가와 검증 불가 시 해당 작업 차단을 요구합니다. 동일 Windows SID를 공유하는 프로세스는 SID만으로 서로 구분할 수 없습니다.
- 확인한 범위에서 정책 충돌은 발견하지 않았습니다. v0.5의 별도 서비스 계정은 v1.1의 가상 서비스 계정으로 구체화됩니다. v1.1의 문서 작성 당시 실증 상태와 이후 사용자 요약의 범위 제한 PASS는 서로 다른 시점의 증거입니다. 현재 제품 Java 소스에는 UI만 있고, 서비스/IPC는 별도 검증 코드입니다. [v1.1 설계도](../docs/design/NUCLEOSOME_최종_시스템_설계도_v1.1_20261122.docx) · [v0.5 기준서](../docs/design/NUCLEOSOME_통합_요구사항_기준서_v0.5.docx)

## 요구사항별 시험 매트릭스

공통 사전 조건은 테스트용 NTFS 경로 및 비상승 Windows 사용자입니다. 서비스 주체가 필요한 항목에는 관리자 승인과 별도 합성 시험 서비스가 필요합니다.

| 검증 ID·목적 | 관련 요구사항 | 명령·코드 및 기대값 | 실제 결과·증거 | 판정 및 한계 |
|---|---|---|---|---|
| G01-01 서비스 SID와 격리 | G-03, S-01, S-02 | 기존 서비스 `sc.exe qsidtype` 조회. 후속 독립 서비스 토큰에서 계정 SID·서비스 SID·그룹·제한 SID 및 권한 확인. | EventLog와 Dnscache는 UNRESTRICTED로 조회됨. 별도 가상 계정·두 시작 주기 결과는 기존 사용자 보고. [현재 로그](../target/verification/gate-01/g01-observations.log) · [기존 실측 요약](V01_WINDOWS_SERVICE_ISOLATION.md) | **PARTIAL.** 기존 실측 콘솔 원본 제출 필요. NONE과 RESTRICTED를 포함한 변경·실제 토큰 검증은 **BLOCKED**. |
| G01-02 읽기·쓰기·생성·삭제 격리 | G-03, O-10, S-02, S-03, U-01 | 현행 프로브에서 자기 합성 파일의 네 연산 성공 및 삭제 후 부재 확인. 서비스별 행렬은 자기 허용, 교차 및 일반 사용자 거부가 기대값. | 이번 합성 파일에서 네 연산 성공. 부재 HRESULT `0x80070002`는 삭제 확인에만 사용. 기존 사용자 보고에서 양방향 서비스 및 표준 사용자 읽기·쓰기 거부. [현재 로그](../target/verification/gate-01/g01-observations.log) · [기존 사용자 요약](V01_WINDOWS_SERVICE_ISOLATION.md) | **PARTIAL.** 이번에 서로 다른 주체의 ACL을 적용하지 않았으며, 서비스별 생성·삭제 교차 거부와 실제 SQLite WAL/SHM은 **BLOCKED**. |
| G01-03 프로세스 권한과 SCM 제어 | G-03, S-02, S-03 | `OpenSCManager` 및 `OpenService`에 권한을 개별 요청하고 즉시 닫음. 현재 사용자에 대해 조회 허용과 변경 관련 권한 거부 기대. | EventLog 구성 조회 허용. 서비스 생성 및 EventLog 구성 변경·시작·중지·WRITE_DAC 권한은 Win32 5. 기존 서비스 구성의 LocalService, NetworkService는 읽기 전용 확인. [권한 로그](../target/verification/gate-01/g01-observations.log) · [환경·구성 로그](../target/verification/gate-01/g01-environment-details.log) | **PARTIAL.** 결과는 현재 사용자 및 조회한 서비스에만 적용. 시험 서비스 DACL과 최소 특권 토큰은 **BLOCKED**. 특권 주체의 실제 접근은 **NOT TESTED**. |
| G01-04 로컬 IPC 접속과 요청 권한 | A-01, A-02, A-06, A-07, S-04, U-01 | 두 기존 프로브 재컴파일·실행. 샘플 파이프에서 허용 왕복·OS 상대 SID·명시 거부, 허용된 연결의 중복 및 모의 철회·검증기 장애 거부를 각각 기대. | 왕복, OS 유래 SID 일치, 명시 거부에서 UnauthorizedAccess, 별도 서버 프로세스에서 모의 요청 정책 거부와 강제 종료 후 EOF 확인. [실행 로그](../target/verification/gate-01/g01-observations.log) · [PipeProbe](PipeProbe.cs) · [IpcPhase2](IpcPhase2.cs) | **PARTIAL.** 두 프로세스는 같은 OS 계정. 거부는 동일 SID에 적용한 별도 시험 DACL이며, 실제 교차 SID와 제품 인증·작업 인가의 검증은 **BLOCKED**. 원격 연결·서버 신원·재시작 경계는 **NOT TESTED**. |
| G01-05 Home 에디션의 지원·제약 | S-01~S-04 | 레지스트리 빌드, NTFS, SCM SID 구성, 로컬 IPC를 실제 조회·실행하고 가상 서비스 계정 이력과 대조. | Core 25H2 / 26200.9974, D: NTFS, SCM SID 조회 및 파이프 실행을 확인. 기존 사용자 보고에 Windows Home 가상 계정 실행이 있음. [현재 로그](../target/verification/gate-01/g01-observations.log) | **PARTIAL.** 검증 모델은 Pro·Enterprise 전용 기능에 의존하지 않음. 전체 목표 권한 모델을 이번 세션에서 재현하지 않았음. |

## 지원 모델과 안전 경계

| 기술 | 문서 근거와 적용 판단 |
|---|---|
| SCM·서비스 계정·SID | SCM과 SID 조회는 Home에서 실제 성공했습니다. `NONE`은 별도 서비스 SID 추가 없이 실행하고, `UNRESTRICTED`는 서비스 SID를 활성 그룹에 추가하며, `RESTRICTED`는 제한 SID 목록에도 넣습니다. RESTRICTED의 쓰기 접근과 필요한 시스템 리소스 호환성은 별도 시험입니다. 서비스 계정, 토큰 권한, 서비스 개체의 DACL을 독립적으로 점검해야 합니다. [서비스 SID](https://learn.microsoft.com/en-us/windows/desktop/api/winsvc/ns-winsvc-service_sid_info) · [SCM 권한](https://learn.microsoft.com/en-us/windows/win32/services/service-security-and-access-rights) |
| NTFS 파일과 디렉터리 | 파일 읽기·쓰기 ACE와 부모의 FILE_ADD_FILE 및 FILE_DELETE_CHILD를 구분합니다. 파일 DELETE를 제거해도 부모의 FILE_DELETE_CHILD가 남으면 삭제 경계가 달라질 수 있습니다. 현재 토큰의 SeChangeNotifyPrivilege 때문에 상위 폴더 탐색 제한만으로 파일을 보호할 수 없습니다. 객체 ACL과 상속을 확인해야 합니다. [파일 권한 상수](https://learn.microsoft.com/en-us/windows/win32/fileio/file-access-rights-constants) · [파일 보안](https://learn.microsoft.com/en-us/windows/win32/fileio/file-security-and-access-rights) |
| 관리자·SYSTEM·백업 | 관리자와 SYSTEM은 별도 신뢰 경계입니다. 권한이 부여·활성화된 백업·복원 작업 및 소유권·DACL 변경을 일반 사용자 접근 시험과 구분합니다. 이번 검증은 해당 권한을 활성화하거나 적용하지 않았습니다. [파일 보안](https://learn.microsoft.com/en-us/windows/win32/fileio/file-security-and-access-rights) |
| Named Pipe | 커널 DACL로 연결을 제한할 수 있습니다. 제품 후보는 명시적 최소 권한의 ACE, 원격 연결 거부, OS 제공 SID 검증을 함께 사용해야 합니다. 클라이언트의 광범위한 GENERIC_WRITE는 FILE_CREATE_PIPE_INSTANCE와 겹치는 권한을 포함하므로 기존 프로브의 DACL을 제품 정책으로 사용하지 않습니다. OS 신원과 개별 작업 인가·세션 검증은 별도입니다. [Pipe 보안](https://learn.microsoft.com/en-us/windows/win32/ipc/named-pipe-security-and-access-rights) · [로컬 파이프 생성](https://learn.microsoft.com/en-us/windows/win32/api/namedpipeapi/nf-namedpipeapi-createnamedpipew) |
| 에디션 전제 | 현재 검사한 Win32 보안 기능에 Pro 업그레이드·가상화·새 일반 사용자 계정은 필요하지 않았습니다. 예를 들어 수동 BitLocker 드라이브 관리 기능은 Home의 기본 전제로 사용할 수 없으며 이 PoC에서 사용하지 않았습니다. [Microsoft BitLocker 에디션 제한](https://support.microsoft.com/en-us/windows/security/encryption/bitlocker-drive-encryption) |

## 재현 명령과 원복 증거

프로젝트 루트의 비관리자 PowerShell에서 실행했습니다. 프로브는 파일 생성·수정·삭제를 전용 테스트 경로에서만 수행합니다. Named Pipe DACL은 실행 중 생성한 일회성 파이프 개체에만 적용됩니다.

```powershell
$out = 'D:\Projects\NUCLEOSOME\target\verification\gate-01'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$csc = 'C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe'
foreach ($name in 'G01ReadOnlyProbe','PipeProbe','IpcPhase2') {
    & $csc /nologo "/out:$out\$name.exe" "tech-validation\$name.cs"
    if ($LASTEXITCODE -ne 0) { throw "Build failed: $name" }
}
& "$out\G01ReadOnlyProbe.exe" $out
if ($LASTEXITCODE -ne 0) { throw 'SCM/fixture probe failed' }
foreach ($name in 'PipeProbe','IpcPhase2') {
    & "$out\$name.exe"
    if ($LASTEXITCODE -ne 0) { throw "IPC probe failed: $name" }
}
foreach ($name in 'NucGateOriginal_20261120','NucGatePdf_20261120') {
    sc.exe query $name
    "$name exit=$LASTEXITCODE"
}
Test-Path -LiteralPath 'C:\Program Files\NucTechGateValidation'
```

두 기존 시험 서비스는 각각 1060, 기존 시험 폴더는 False였습니다. 새 합성 파일은 삭제 후 다시 열 수 없었고 잔여 `g01-*.txt` 조회 결과는 비어 있었습니다. 파이프 종료 후 EOF를 관측했습니다. 이번 세션에서 서비스 설치·ACL 변경·관리자 권한 사용은 없었으며 빌드 및 관측 로그만 전용 폴더에 남겼습니다. [실행 로그](../target/verification/gate-01/g01-observations.log) · [환경·잔류 조회](../target/verification/gate-01/g01-environment-details.log)

## 관리자 승인 대상과 후속 시험 계획

1. **전용 리소스만 사용.** 기존 [관리자 실행 절차](ADMIN_TEST_COMMANDS.md)의 두 시험 서비스 이름과 보호 루트 `C:\Program Files\NucTechGateValidation`을 재사용 후보로 둡니다. 둘 다 미설치이고 루트가 없을 때만 시작합니다. 실행 바이너리는 보호 루트에 두고, 비관리자 자료 및 증거는 D:의 전용 폴더에 둡니다. 별도 사용자 생성은 포함하지 않습니다.
2. **필요한 변경과 부정 대조.** 임시 SCM 서비스 등록·SID 유형 설정, 시험 파일 및 폴더의 DACL, 양방향 시험 Named Pipe 한정 DACL을 승인 대상으로 합니다. 각 주체별로 기존 파일 읽기/쓰기, 고유 경로 생성, 미리 준비된 삭제 대상 파일 삭제를 독립 실행합니다. 거부는 실제 Win32 5와 사후 바이트·파일 부재/존재 대조로 입증하며, 파일 없음·경로 오류는 별도 분류합니다. 토큰과 서비스의 제어·변경 권한을 수집하고, 가상 서비스 계정 간 접속·거부 및 허용 접속의 잘못된 작업 권한 대조를 추가합니다. 현재 관리자 명령 원본은 과거 읽기·쓰기 시험만 지원하므로 확장 프로브와 변경 명령은 별도 검토가 필요합니다.
3. **원복.** 시험 파이프·소유 프로세스의 종료를 확인한 뒤 시험 두 서비스만 중지·삭제하고 삭제 지연을 제한 시간 동안 조회합니다. 두 조회 모두 1060이고 시험 루트가 소유 경로임을 확인한 뒤 그 루트만 제거합니다. 경로 부재 확인까지 성공해야 원복 완료입니다. 소유권이 불명확하거나 제거에 실패하면 잔여물을 기록하고 기존 리소스를 보존합니다.

## 개발 판단

시험 파일의 OS 수준 읽기·쓰기 분리와 표준 사용자 거부는 기존 실측 요약이 뒷받침합니다. SCM·SID와 Named Pipe는 현재 Home에서 동작했고, OS 주체와 요청 인가를 결합할 기술 경로는 확인했습니다. 서비스 SID에는 서비스 계정·토큰 최소 권한, 객체 DACL, 독립 IPC 인증·인가를 함께 적용해야 합니다. 확정 설계 변경 없이 격리 검증 준비를 진행할 수 있으나 **확장 GATE-01 통과 또는 후속 서비스 구현의 보안 승인으로 판단할 수 없습니다.** 원본 실측 로그 제출과 교차 주체의 생성·삭제 및 IPC를 포함한 승인 시험이 남았습니다.
