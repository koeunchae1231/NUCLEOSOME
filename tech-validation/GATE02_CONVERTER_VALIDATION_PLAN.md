# GATE-02 외부 PDF 변환기 격리 시험 계획

**BLOCKED.** Windows 11 Home 25H2에서 LibreOffice 후보의 버전 출력과 진입점 서명이 사용자 보고로 확인됐습니다. 실제 변환 이미지·자식 계보, AppContainer 호환성, PDF 출력, 작업 공간 암호화 및 OS 네트워크 차단은 미검증입니다. 이전 환경 조회와 합성 Job 결과는 해당 시점의 별도 증거입니다. [기존 환경 및 Job 로그](evidence/pre-dev-environment.log) · [V-02](V02_CONVERTER_ISOLATION.md)

## 사용자 제공 콘솔 결과

| 항목 | 보고값 |
|---|---|
| 운영체제 | Windows 11 Home 25H2 |
| 실행·버전 | `C:\Program Files\LibreOffice\program\soffice.com --version` 정상 출력, `26.8.3.1` |
| 해시·서명 확인 대상 | `C:\Program Files\LibreOffice\program\soffice.exe` |
| SHA-256 | `B5C4D2AE9FB6F83813D8BFFAF0256FF232313431194487D87BD0169D526DB91F` |
| Authenticode | `Valid`, 서명 주체 `The Document Foundation` |
| 인증서 지문 | `6B5DA216489DE6C1D7DB498ED672B7ED0F599513` |

**증거 원본 제출 필요.** 프로젝트에서 위 값을 담은 원본 콘솔 출력이나 실행 추적 파일을 찾지 못했습니다. 위 표는 사용자 제공 결과를 요약했으며 새 콘솔 로그를 만들지 않았습니다. 버전 명령 대상은 `soffice.com`이고 해시·서명 대상은 `soffice.exe`입니다. 해당 서명·해시를 `soffice.com`, `soffice.bin` 또는 도우미에 적용하지 않습니다.

## 실행 파일 관계의 읽기 전용 점검 절차

1. 선택 설치본의 `program` 디렉터리에서 `soffice.com`, `soffice.exe`, `soffice.bin`의 존재·파일 종류·버전 리소스·SHA-256을 각각 조회합니다. 설치 패키지나 공급자 파일 목록이 확보되면 후보 도우미를 그 목록과 대조합니다. 파일 목록·PE import는 정적 단서이며 실제 프로세스 생성이나 지연 로드를 증명하지 않습니다. [LibreOffice 공식 Windows 실행 옵션](https://help.libreoffice.org/latest/en-GB/text/shared/guide/start_parameters.html?DbPAR=WRITER&System=WIN) · [Microsoft PE 형식](https://learn.microsoft.com/en-gb/windows/win32/debug/pe-format)
2. 설치본의 같은 버전에 대응하는 공급자 소스 또는 배포 목록을 읽어 콘솔 진입점, GUI 진입점, `soffice.bin` 및 도우미 연결을 추적합니다. 공식 도움말에서도 `soffice.bin` PID를 별도로 언급하지만 실제 설치본의 부모·자식 관계는 미확정입니다. 서명 검증을 재실시할 경우 인증서 체인·폐기 조회에 따른 네트워크 동작을 사전에 확인합니다. 네트워크 사용이 허용되지 않는 점검에서는 아래 로컬 조회와 사용자 서명 기록을 사용합니다. [Authenticode 조회](https://learn.microsoft.com/en-us/powershell/module/microsoft.powershell.security/get-authenticodesignature)
3. 승인된 후속 실행에서만 시작·종료 이벤트와 파일·레지스트리 접근을 수집합니다. 전체 이미지 경로, PID·부모 PID·시작 UTC·토큰/Job 소속을 연계해 실제 변환 프로세스와 도우미를 확정합니다. 기존 인스턴스가 작업을 넘겨받거나 Job 밖에서 출력한 경우는 실패 또는 미확인으로 기록합니다. [Microsoft Process Monitor](https://learn.microsoft.com/en-us/sysinternals/downloads/procmon)

다음은 바이너리를 실행하지 않는 로컬 파일 조회 예시입니다. 이번 작업에서는 이 설치 경로를 재조회하지 않았습니다.

```powershell
$program = 'C:\Program Files\LibreOffice\program'
foreach ($name in 'soffice.com','soffice.exe','soffice.bin') {
    $path = Join-Path $program $name
    try { $file = Get-Item -LiteralPath $path -ErrorAction Stop }
    catch [System.Management.Automation.ItemNotFoundException] { Write-Output "MISSING $path"; continue }
    if ($file.PSIsContainer -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Unexpected file type: $path"
    }
    [pscustomobject]@{
        Path = $file.FullName
        Bytes = $file.Length
        FileVersion = $file.VersionInfo.FileVersion
        ProductVersion = $file.VersionInfo.ProductVersion
        SHA256 = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256 -ErrorAction Stop).Hash
    }
}
```

## AppContainer 호환성 단일 시험 — 별도 승인 후

**목표**는 실제 후보 버전이 제한된 Windows Home 일반 사용자 컨텍스트에서 한 페이지 합성 TXT를 PDF로 내보낼 수 있는지 확인하는 것입니다. 성공하더라도 전체 형식·네트워크 전면 차단·암호화 임시 공간·제품 서비스 컨텍스트의 검증은 남습니다.

| 준비 또는 변경 대상 | 최소 범위와 승인 조건 | 원복·종료 확인 |
|---|---|---|
| 시험 실행기와 입력 | 검토할 소형 Win32 시험 실행기 소스·빌드 결과·해시, 단일 무해 TXT, 합성 접근 대조 파일, 예상 한 페이지 PDF와 읽기 도구. 새 실행기 작성·컴파일·실행과 LibreOffice 1회 변환은 후속 승인 범위. | UTC·이미지 해시·토큰·계보·파일 접근·출력 검증 기록을 보존. 실패 산출물은 게시하지 않음. |
| 일반 사용자 AppContainer | 충돌하지 않는 사용자별 시험 프로필 이름과 SID. 기본 실행기는 일반 사용자로 실행하며 `CreateAppContainerProfile`은 사용자별 프로필·스토리지 상태를 생성합니다. 처음에는 capabilities 0개와 루프백 예외 추가 없음. 대상 Home 호스트에서 생성·실행 권한 부족 시 중단하고 별도 검토. [프로필 생성](https://learn.microsoft.com/en-us/windows/win32/api/userenv/nf-userenv-createappcontainerprofile) | 시험 프로세스와 핸들을 정리한 뒤 동일 사용자가 소유를 확인한 그 프로필만 삭제. 사전 부재와 종료 뒤 프로필 저장 위치 및 잔류 여부를 비교. [프로필 삭제](https://learn.microsoft.com/windows/win32/api/userenv/nf-userenv-deleteappcontainerprofile) |
| 시험 경로·DACL | 새 전용 경로 아래 `input`, `output`, `profile`, `temp` 분리. AppContainer SID에 입력 읽기, 출력·프로필·임시에 필요한 쓰기만 부여. 후보 설치 파일 실행이 기존 권한으로 되지 않으면 중단하고 무결성 확인된 작업용 복제본 및 그 DACL을 별도로 검토. 설치 트리와 실제 저장소 ACL은 그대로 둡니다. | 시험 전용 경로만 삭제하고 작업 외 경로·기존 ACL의 변화 여부 및 잔류 확인. 최소 호환성 시험이 암호화 볼륨 없이 진행되면 합성 입력만 사용하고 암호화 항목은 미검증으로 기록. |
| 관측 도구·시스템 설정 | 프로세스 시작·종료 계보, PID별 토큰/Job, 파일 접근, UTC 수집 방법을 확정. 관측 도구의 드라이버 로드·관리자 권한이 필요하면 실행과 분리해 승인. 서비스, 방화벽, 네트워크, 루프백 설정 변경은 이 최소 시험 범위에서 제외. | 시험 도구가 만든 진단 세션·전용 리소스만 종료·정리하고 원복 여부 기록. |

실행기는 `STARTUPINFOEX`에 `PROC_THREAD_ATTRIBUTE_SECURITY_CAPABILITIES`를 설정하고, 승인된 절대 경로의 진입점을 중단 상태에서 생성하는 방식으로 설계합니다. 문서 처리를 시작하기 전에 예상 AppContainer SID와 Job 편입을 확인합니다. 불필요한 핸들을 상속하지 않으며 작업 종료 시 Job의 프로세스 및 핸들을 정리합니다. 확인 실패 시 프로세스를 재개하지 않습니다. 프로필과 `TEMP`/`TMP` 및 출력 경로는 해당 작업으로 고정합니다. 재사용 인스턴스, Job 이탈 또는 작업 경로 밖의 예상치 못한 쓰기는 중단 조건입니다. 정상 여부는 종료 코드와 실제 PDF 열기·페이지·합성 표식·원본 해시·프로세스 잔류를 함께 확인합니다. [Win32 AppContainer 실행](https://learn.microsoft.com/en-us/windows/win32/secauthz/implementing-an-appcontainer) · [Windows 프로세스 생성](https://learn.microsoft.com/en-us/windows/win32/procthread/creating-processes) · [Job Object](https://learn.microsoft.com/en-us/windows/win32/procthread/job-objects)

**승인 전 상태.** 이번에는 변환기·시험 실행기·관측 프로그램을 실행하지 않았고, 프로필 생성, 관리자 작업, ACL·서비스·방화벽·네트워크 설정 변경도 수행하지 않았습니다. 다음 시험 전에는 실행기·대상 경로와 해시, 정확한 파일·프로필·DACL 변경과 원복 명령을 제시해 승인받습니다. OS 차단 시험의 수신점과 네트워크 관측, 암호화 공간의 제공자·권한·마운트 작업은 별도 범위입니다.

## 필요한 환경 및 사전 점검

- 기존 Windows 11 Home 호스트에서 사용할 변환기 버전·출처·파일 해시, 실제 실행 파일과 자식·도우미 경로, 프로필 및 임시 경로를 확정합니다. Pro·가상화·컨테이너 설치를 전제로 하지 않습니다.
- 예정된 실행 주체의 SID·권한과 최소 파일 허용 범위, 암호화 임시 볼륨 후보와 변환기 호환성, 별도 작업의 접근 차단, 쓰기 가능한 프로필·캐시·임시 경로를 검토합니다. 원본·키 대조는 합성 보호 파일을 사용합니다.
- 승인된 사설 수신점과 로컬 수신점, IPv4/IPv6·TCP/UDP·DNS별 도달성 대조와 OS 또는 수신점 기록의 시간 동기화를 준비합니다. 수신점은 요청 발생 여부만 기록하며 실제 문서나 외부 주소는 사용하지 않습니다.
- 로컬 문서와 외부 참조가 있는 합성 문서, 기대 PDF 및 원본 해시를 준비합니다. 설치 또는 시스템 변경이 필요한 후속 시험은 정확한 대상·명령·원복 검증을 별도 승인받은 후에만 진행합니다.

## 승인 후 최소 시험

| 순서 | 시험 | 통과 관측 및 보존 증거 |
|---|---|---|
| 1 | 기준선과 격리 실행 | 동일 변환기 버전으로 로컬 합성 문서 기준선 확보. 제한 실행의 토큰·프로세스 계보 기록. 작업 입력·출력은 허용되며 합성 보호 저장소·키의 실제 파일 읽기와 쓰기, 다른 작업 폴더 접근은 거부. 파일/경로 없음은 거부 증거에서 제외. |
| 2 | OS 연결 차단과 외부 참조 | 동일 승인 경로에서 사전 연결 성공을 입증하고 격리 뒤 IPv4/IPv6, TCP/UDP·DNS와 루프백에서 예상 접속을 실제 대조. 본체·자식·위임 경로 및 수신점/OS 증거를 대응. 외부 이미지·링크를 넣은 문서는 별도로 자동 요청 발생 여부와 미수집 결과를 확인. 설정 또는 수신 기록 부재만으로 OS 차단 판정 불가. |
| 3 | 암호화 공간에서 PDF 생성 | 같은 제한·차단 상태에서 암호화된 작업 공간에만 입력·프로필·출력이 남으며, PDF가 열리고 예상 페이지와 공개 표식을 포함하고 원본 해시가 일치. 외부 리소스 누락은 기록. |
| 4 | 정상·강제 종료 및 복구 | 정상과 중단 경로에서 PID·Job 소속과 후손 종료, 열린 핸들, 작업별 임시 파일 및 프로필 잔여물의 식별·정리를 확인. 다른 작업과 기존 프로세스는 비교 대조로 보존. [Windows Job Objects](https://learn.microsoft.com/en-us/windows/win32/procthread/job-objects) |

승인 후 실행 증거에는 변환기 버전·해시, 합성 입력 식별자, UTC, 주체와 프로세스 계보, 성공/거부 결과, 출력 해시, 정리 및 시험 구성 원복을 포함합니다. 위 네 묶음이 동일한 실제 변환기 구성에서 충족돼야 게이트를 PASS로 변경합니다. 제품 요구사항은 v0.5 P-09~P-11 및 S-05~S-06, v1.0 §3.1·§6·§9를 따릅니다.
