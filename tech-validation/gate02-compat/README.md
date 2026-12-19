# GATE-02 LibreOffice AppContainer 호환성 시험 검토본

**BLOCKED.** 대상은 Windows 11 Home 25H2 x64와 사용자 보고 LibreOffice 26.8.3.1입니다. 소스 검토와 x64 컴파일·링크만 수행했습니다. 실행기와 LibreOffice를 실행하지 않았으며 프로필·시험 ACL·시스템 설정을 변경하지 않았습니다. [기존 GATE-02 계획](../GATE02_CONVERTER_VALIDATION_PLAN.md)

## 승인 대상과 정확한 경로

- [Gate02Probe.cpp](Gate02Probe.cpp)와 이 문서가 검토 파일입니다. 실행기는 C:\Program Files\LibreOffice\program 아래 soffice.exe와 soffice.bin을 각각 SHA-256으로 고정합니다. EXE의 고정 해시는 사용자 보고와 로컬 정적 조회에서 일치했습니다. 아래 BIN 해시는 승인 전 대조값이며, 출처·서명과 실제 도우미 후보는 승인 범위에 별도로 기록합니다.
- 이미 존재하는 **표준 사용자**를 사용합니다. UAC로 필터링된 관리자 토큰은 비상승일 수 있지만 Administrators SID가 deny-only로 남을 수 있습니다. 실행기는 상승 여부와 별개로 그룹 속성에 관계없이 그 SID가 있는 토큰을 거부합니다. 일반 표준 사용자 대조에는 해당 SID가 없는 기존 별도 계정을 사용합니다. 표준 사용자에게 작업 권한이 거부되면 중단하며, 관리자 권한이나 관측 드라이버가 필요한 경우 별도 검토합니다. [Microsoft UAC 동작](https://learn.microsoft.com/en-us/windows/security/application-security/application-control/user-account-control/how-it-works)
- 실행마다 새 32자리 소문자 GUID를 사용합니다. 사용자별 프로필 이름은 **NUC.Gate02.\<GUID\>**, 시험 루트는 **%LOCALAPPDATA%\NUC.Gate02.\<GUID\>**입니다. AppContainer API는 지정 이름의 사용자별 스토리지와 레지스트리 상태를 만듭니다. 스토리지 경로는 실행기 출력에 기록됩니다. 시험 루트, 프로필 이름, 사용자 SID와 GUID별 뮤텍스로 충돌을 제한합니다. [프로필 생성](https://learn.microsoft.com/en-us/windows/win32/api/userenv/nf-userenv-createappcontainerprofile) · [스토리지 위치 조회](https://learn.microsoft.com/en-us/windows/win32/api/userenv/nf-userenv-getappcontainerfolderpath)
- 루트의 **owner**, **profile.pending / owned / deleting / cleared**, **launch.pending / drained**는 복구 표식입니다. 표식은 같은 디렉터리의 새 임시 파일에 기록·플러시한 뒤 덮어쓰기 없이 최종 이름으로 게시합니다. **.new** 파일은 복구 판단 근거가 아닙니다. 합성 입력 **work\input\fixture.txt**와 **work\output**, **work\profile**, **work\temp**를 분리합니다. 후보 증거는 루트의 **candidate.pdf**입니다. 실제 프로젝트 문서·저장소 키, 설치 트리 변경, 서비스·방화벽·네트워크 변경은 시험 범위 밖입니다.

## 실행 순서와 인스턴스 재사용

1. 표준 사용자, 설치 경로와 해시, 시험 루트 독점 생성을 확인합니다. 아래 마스크를 부여한 뒤 실제 소유자·DACL 보호 플래그·ACE의 종류, 순서, 플래그, 마스크와 SID를 읽어 대조합니다. 쓰기 디렉터리의 Low·no-write-up 레이블과 상속 플래그도 대조합니다. 최초 프로세스 생성 전과 중단 상태의 프로세스를 재개하기 직전에 반복하며 조회 실패나 불일치 시 중단합니다. [보안 정보 플래그](https://learn.microsoft.com/en-us/windows/win32/secauthz/security-information)
2. 사용자별 프로필 생성 성공을 기록합니다. 충돌 시 기존 프로필은 보존합니다. Windows가 생성하는 AppContainer 제한 토큰을 사용하고 capabilities는 0개로 요청합니다. 별도 CreateRestrictedToken 중첩이나 루프백 예외는 이 시험에 포함하지 않습니다.
3. 이탈 허용 플래그 없이 마지막 핸들 종료 시 프로세스를 종료하는 Job을 구성합니다. 생성 속성에 AppContainer와 Job을 함께 지정하고, 절대 경로의 EXE를 중단 상태로 생성하며 핸들을 상속하지 않습니다. 재개 전에 실제 토큰의 AppContainer 여부·SID·capability 수와 Job 소속을 확인합니다. 실패 시 일반 토큰으로 재실행하지 않습니다. [Win32 AppContainer 실행](https://learn.microsoft.com/en-us/windows/win32/secauthz/implementing-an-appcontainer) · [프로세스 생성 속성](https://learn.microsoft.com/en-us/windows/win32/api/processthreadsapi/nf-processthreadsapi-updateprocthreadattribute) · [Job Objects](https://learn.microsoft.com/en-us/windows/win32/procthread/job-objects)
4. 매번 새 LibreOffice 프로필을 file URI의 -env:UserInstallation으로 지정하고 TEMP/TMP와 출력 경로를 고정합니다. Quickstarter를 끄고 잠금 검사 우회나 UNO 수신 옵션을 쓰지 않습니다. 후속 시험 직전 실행 중인 LibreOffice 인스턴스가 있으면 첫 대조를 보류하고, 원래 프로세스는 종료하지 않습니다. 실행 후 실제 PDF 작성 PID를 새 Job 계보에 대응시킵니다. 고유 프로필과 Job 합계만으로 기존 인스턴스에 전달되지 않았음을 입증할 수 없습니다. [LibreOffice 명령줄 옵션](https://help.libreoffice.org/latest/en-GB/text/shared/guide/start_parameters.html?DbPAR=WRITER&System=WIN)

| AppContainer SID 적용 대상 | 마스크와 범위 |
|---|---|
| 루트·work·input 디렉터리 | 0x20, 대상 자체 탐색만. 입력 디렉터리의 나열·생성·쓰기 ACE는 부여하지 않음. |
| fixture.txt | 0x120089, 파일 읽기만 명시. 파일 쓰기·실행·삭제 미부여. |
| output 디렉터리 | 0x1200AB, 목록·읽기·탐색과 파일 생성. 디렉터리 자체 삭제, 하위 디렉터리 생성 미부여. |
| profile·temp 디렉터리 | 0x1201BF, 읽기·쓰기·탐색과 하위 폴더 생성. 루트 디렉터리 자체 삭제는 미부여. 하위 디렉터리에만 0x1301BF를 상속해 작업 중 정리를 허용. |
| output·profile·temp 아래 파일 | 파일에만 0x13019F 상속, 읽기·쓰기 및 임시 파일 이름 변경·정리에 필요한 DELETE. 파일 실행·DACL/소유자 변경 권한은 이 ACE에서 부여하지 않음. |

실행 사용자와 SYSTEM은 시험 트리 관리 권한을 보유합니다. AppContainer가 만든 개별 개체의 소유권과 실제 유효 권한, 선택한 LibreOffice 빌드가 이 최소 후보에서 동작하는지는 후속 시험에서 확인합니다. [파일 권한 상수](https://learn.microsoft.com/en-us/windows/win32/fileio/file-access-rights-constants)

### PDF 작성 프로세스의 독립 대조

1. 별도 승인된 Process Monitor 또는 동등한 프로세스·파일 I/O 추적을 실행 직전 시작합니다. 시험 경로로 표시를 좁히되, 시작·종료 이벤트와 파일 쓰기·이름 변경 원본을 보존할 수 있도록 수집합니다. 기존 LibreOffice 인스턴스의 이미지 경로·PID·프로세스 시작 시각도 기록합니다.
2. 실행기가 복사하기 전의 **work\output\fixture.pdf**를 대상으로 성공한 생성·쓰기와, 임시 파일에서 이름을 바꾼 경우 원본 쓰기·최종 이름 변경을 추적합니다. 실행기가 만드는 루트의 candidate.pdf는 작성자 대조에 사용하지 않습니다.
3. 실제 작성자와 최종 이름 변경 주체의 PID·시작 시각·이미지 경로를 독립 추적의 부모 계보와 대응합니다. 실행기 **job_member pid / start_filetime**의 양성 소속 표본과 작성자의 PID·시작 시각을 일치시킵니다. 동일 PID의 다른 생성 시각은 별도 프로세스입니다. 약 20ms 간격 표본에서 단명 작성자를 놓쳤거나 추적·Job 귀속이 불명확하면 호환성 PASS를 기록하지 않습니다. [Microsoft Process Monitor](https://learn.microsoft.com/sysinternals/downloads/procmon)

## 명령 — 런타임 호출은 별도 승인 후

로컬 파일에서 읽은 버전 리소스는 세 파일 모두 **26.8.3.1**입니다. 실행 관계와 파일별 서명 재검증은 이 조회 범위에 포함하지 않았습니다.

| 파일 | 정적 SHA-256 |
|---|---|
| soffice.com | BE068E2A4C5B1F33D8D1562E5B367938329548C13EC42AED89B916005D7B1768 |
| soffice.exe | B5C4D2AE9FB6F83813D8BFFAF0256FF232313431194487D87BD0169D526DB91F |
| soffice.bin | B96AA13D0BF7569A28FBA0E50350679E2D9C3632593FC04382390F0D0C41F7E4 |
| Gate02Probe.cpp | 4F381396F03CF67A06EC1AE8C3AACB59B52A7F2A455B66B440782317006B1AED |

변경 후 MSVC x64에서 /W4 /WX로 빌드·링크에 성공했습니다. 해당 빌드의 EXE 해시는 176F549FB836AF6478FA929A62EDCBD61F4A0B0253D8C00C83976AE514D0D929이며 EXE와 OBJ는 확인 뒤 삭제했습니다. 후속 승인에서는 실제 실행할 새 빌드 해시를 기록합니다.

설치 파일의 읽기 전용 식별은 [기존 계획의 조회 명령](../GATE02_CONVERTER_VALIDATION_PLAN.md)을 사용합니다. 아래 빌드는 기존 실행 파일을 덮어쓰지 않는 검토 디렉터리에서 수행합니다.

~~~powershell
Set-Location 'D:\Projects\NUCLEOSOME\tech-validation\gate02-compat'
cmd.exe /d /c 'call "C:\Program Files\Microsoft Visual Studio\2022\Community\VC\Auxiliary\Build\vcvars64.bat" && cl.exe /nologo /std:c++17 /EHsc /W4 /WX /guard:cf /DUNICODE /D_UNICODE Gate02Probe.cpp /link /guard:cf /out:Gate02Probe.exe userenv.lib advapi32.lib shell32.lib ole32.lib bcrypt.lib uuid.lib'
if ($LASTEXITCODE -ne 0) { throw 'Build failed' }
Get-FileHash -Algorithm SHA256 -LiteralPath '.\Gate02Probe.cpp','.\Gate02Probe.exe'
~~~

승인 범위에는 검토된 실행기 해시, BIN 해시, 합성 변환 1회, 시험 루트 생성·DACL·Low 레이블, 사용자별 AppContainer 생성·삭제, Job과 로그를 포함합니다. 동일한 기존 표준 사용자 셸에서 실행합니다.

~~~powershell
$runId = [guid]::NewGuid().ToString('N')
$workerHash = Read-Host 'Enter separately reviewed soffice.bin SHA-256'
$evidence = Join-Path (Get-Location).Path "gate02-$runId.log"
"run_id=$runId" | Set-Content -LiteralPath $evidence
& .\Gate02Probe.exe run $runId $workerHash 2>&1 | Tee-Object -FilePath $evidence -Append
$trialExit = $LASTEXITCODE
"exit=$trialExit" | Add-Content -LiteralPath $evidence
~~~

## 원복

| 상황 | 처리 및 확인 |
|---|---|
| 정상 후보 생성 | 루트 프로세스와 Job 종료 확인 후 프로필 삭제 API를 호출하고 work를 제거합니다. 후보 PDF와 표식을 남깁니다. PDF·로그를 시험 루트 밖에 보존한 다음 cleanup으로 나머지 루트를 제거합니다. |
| 시간 초과, 재개·출력 실패 | 실행기가 소유한 Job과 루트만 종료합니다. Job 활성 0과 루트 종료를 확인해 launch.drained를 기록할 수 있을 때 정리합니다. 검증 또는 표식 기록 실패 시 잔여 상태를 보존합니다. |
| 프로필 생성 성공 직후 소유 표식 실패 | S_OK를 직접 관측한 동일 프로세스가 아직 시작을 시도하지 않은 경우에만 한 번 원복합니다. 삭제나 완료 표식 기록 실패 또는 그 사이 강제 종료는 미결입니다. 새 프로세스는 profile.pending만 보고 프로필을 삭제할 수 없습니다. 기존 이름 충돌에도 삭제하지 않습니다. |
| 강제 종료·부분 생성·삭제 중단 | launch.pending만 있거나 profile.deleting 뒤 완료 기록이 없거나 소유가 불명확하면 자동 cleanup은 거부합니다. Job 핸들 폐쇄 후에도 독립 추적으로 루트·모든 자식·작성 프로세스의 종료와 현재 PID/생성 시각을 대조하고, 관련 열린 핸들·기존 인스턴스로의 전달 여부를 확인합니다. 확인 누락 시 보존합니다. 소유·종료가 독립적으로 확인된 잔여 리소스만 별도 승인 후 수동 원복합니다. 삭제 결과가 미결이면 같은 이름으로 자동 재삭제하지 않습니다. |
| 프로필 삭제 API가 성공 반환 | 로그의 스토리지 경로를 독립 조회해 잔여 여부를 확인합니다. API 반환만으로 내부 저장소의 완전 제거를 선언하지 않습니다. [프로필 삭제](https://learn.microsoft.com/windows/win32/api/userenv/nf-userenv-deleteappcontainerprofile) |

독립 추적의 종료 이벤트와 현재 프로세스의 PID·시작 시각을 먼저 대조합니다. 실행기 종료 및 관련 프로세스 종료가 확인되고, 시작 시도에 대응하는 launch.drained가 기록된 경우에만 아래 자동 원복을 사용합니다. 새 셸에서는 로그의 같은 GUID를 사용합니다.

~~~powershell
& .\Gate02Probe.exe cleanup $runId
$cleanupExit = $LASTEXITCODE
$trialRoot = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) "NUC.Gate02.$runId"
try { Get-Item -LiteralPath $trialRoot -Force -ErrorAction Stop }
catch [System.Management.Automation.ItemNotFoundException] { 'Trial root absent' }
"cleanup_exit=$cleanupExit"
~~~

## 성공·실패 및 증거

- 실행기 후보 조건은 SID·Job 검증, 루트 종료 코드 0, 전체 30초 이하, 활성 Job 프로세스 0, 입력 동일, 출력 크기 8바이트 이상·10 MiB 이하 및 PDF 헤더 일치입니다. 이 단계의 성공 출력은 CANDIDATE_ONLY입니다.
- 호환성 시험 판정에는 신뢰된 별도 도구로 PDF가 열리고 정확히 한 페이지와 기대 표식을 포함하는지 확인해야 합니다. 실제 작성 PID가 새 Job 계보에 속하고 작업 밖 쓰기·잔여물이 0건이어야 합니다. 추적 누락, 다른 인스턴스로의 전달, 토큰·SID 불일치, 출력 불량, 정리 미확인은 실패 또는 미확인 상태입니다.
- UTC, GUID, OS 빌드, EXE·BIN·도우미 해시, 루트와 자식 및 작성 PID, Job 누적·활성 개수, 토큰 SID·capability 수, 소요 ms·종료 코드, PDF 해시·바이트·페이지 수, ACL·레이블 대조, 잔류 파일 개수와 원복 결과를 보존합니다. 프로세스 추적과 툴의 독립 PDF 검증 기록을 실행기 콘솔과 구분합니다.
- OS 네트워크 차단, 암호화 임시 공간, 실제 저장소 키, 서비스 컨텍스트 및 나머지 입력 형식은 별도 시험입니다. 실행기는 디스크 쓰기 할당량을 적용하지 않으므로 후속 호환성 시험을 합성 파일 한 건으로 제한합니다.
