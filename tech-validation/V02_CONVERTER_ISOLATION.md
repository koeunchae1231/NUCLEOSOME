# V-02 외부 문서 변환 프로그램 격리

## LibreOffice 후보 확인 — 사용자 제공 콘솔 결과

Windows 11 Home 25H2에서 `soffice.com --version` 출력은 26.8.3.1이며, 사용자 보고의 `soffice.exe` Authenticode 결과는 Valid입니다. 해시·인증서 지문과 원본 콘솔 제출 필요 상태를 시험 계획에 기록했습니다. 이 확인은 이전 시점의 미발견 기록과 구분하며, PDF 변환이나 격리를 수행한 결과가 아닙니다. 개별 시험 판정과 GATE-02 BLOCKED는 유지합니다. [실측 요약 및 AppContainer 후속 계획](GATE02_CONVERTER_VALIDATION_PLAN.md)

검증일은 2026-11-19입니다. 이 표의 항목 번호와 목표는 첨부 요청의 동일 번호를 따릅니다.

**공통 실행 환경** Windows 11 Home 25H2 26200.9974, 일반 사용자, .NET Framework, Node.js 22.14.0.

**검증 방법** 일반 권한 Job Object 시험 및 합성 스테이징 파일 시험을 실행했습니다. LibreOffice는 PATH와 기본 설치 위치에서 확인되지 않았습니다. 아래 프로세스와 파일 시험은 실제 변환기 실행과 독립입니다.

**실행 명령 및 코드** [JobProbe.cs](JobProbe.cs), [probe.mjs](probe.mjs); [재현 명령](REPRODUCE.md).

| 검증 ID | 대상과 목적 | 기대 결과 | 실제 결과 | 판정 | 증거 | 잔여 위험 및 후속 확인 |
|---|---|---|---|---|---|---|
| V-02.01 | 제한된 권한의 별도 프로세스 | 변환기가 제한 토큰에서 구동되고 필요한 파일만 접근. | 별도 자식 프로세스와 Job 할당 성공. 동일 사용자 토큰 사용. | **PARTIAL** | [job-final.log](evidence/job-final.log) | Job만으로 토큰 권한이나 네트워크를 제한할 수 없음. |
| V-02.02 | 원본 저장소와 키 접근 차단 | 변환기 토큰으로 원본과 키 파일 열기 거부. | 변환기 및 격리된 서비스 저장소 미구성. | **BLOCKED** | [environment.log](evidence/environment.log) | 실제 제한 토큰과 ACL을 함께 시험. |
| V-02.03 | OS 수준 네트워크 전면 차단 | 승인된 사설 수신점과 로컬 경로의 대조군은 성공하고 차단군은 실패. | 방화벽 변경과 연결 시험 미실행. | **BLOCKED** | 실행 로그 없음 | 실행 파일·자식·위임 경로·루프백·양 주소 체계·UDP 검증. |
| V-02.04 | 문서 외부 리소스 자동 조회 방지 | 변환 중 외부 리소스 요청과 다운로드가 발생하지 않음. | 리소스 참조 입력으로 실제 변환 미실행. | **BLOCKED** | [environment.log](evidence/environment.log) | 변환기 옵션과 OS 차단을 개별 계측. |
| V-02.05 | 작업별 임시 공간 ACL | 작업별 경로에 할당된 토큰만 접근. | 합성 파일은 일반 사용자 디렉터리에서 동작. ACL 변경 미실행. | **BLOCKED** | [node.log](evidence/node.log) | 다른 작업 토큰·서비스 토큰의 교차 접근 시험. |
| V-02.06 | 암호화 임시 공간과 변환기 호환성 | 권한 제한과 암호화 임시 공간을 결합해 PDF 생성. | 암호화 공간에서 변환기 실행 미실행. | **BLOCKED** | [environment.log](evidence/environment.log) | 실제 임시 공간 유형과 입력·프로필·출력 경로 확인. |
| V-02.07 | 정상 종료 시 임시 데이터 정리 | 정상 변환 종료 후 모든 작업별 임시 자료 정리. | 합성 정상 경로에서 임시 파일 삭제와 부재 확인. | **PARTIAL** | [node.log](evidence/node.log) | 프로필·캐시·자동복구 파일과 열린 핸들 포함. |
| V-02.08 | 비정상 종료 후 잔여 데이터 정리 | 실제 변환 종료 또는 강제 종료 후 잔류물 식별 및 정리. | 자식 프로세스가 exit 81로 종료 후, 미커밋 DB 행을 확인하고 고아 스테이지 파일을 삭제. | **PARTIAL** | [node.log](evidence/node.log) | 갑작스러운 종료와 변환기 고유 출력 경로는 미시험. |
| V-02.09 | 강제 종료 시 자식 프로세스 정리 | 동일 Job의 자식과 후손이 강제 종료됨. | TerminateJobObject 이후 시험 자식과 손자 모두 종료 코드 77 확인. | **PASS** | [job-final.log](evidence/job-final.log) | 실제 변환기와 감독 프로세스 장애 시 핸들 종료는 추가 검증. |
| V-02.10 | 변환 결과 PDF 생성 | 변환기 출력 PDF가 열리고 기대 페이지를 포함. | 합성 PDF는 자체 생성. 실제 외부 변환기 실행 미실행. | **BLOCKED** | [environment.log](evidence/environment.log), [render.log](evidence/render.log) | 실제 변환기 및 형식별 입력 필요. |

**기술 근거** [Job Objects](https://learn.microsoft.com/en-us/windows/win32/procthread/job-objects), [AppContainer 격리](https://learn.microsoft.com/en-us/windows/win32/secauthz/appcontainer-isolation), [Windows 방화벽](https://learn.microsoft.com/en-us/windows/security/operating-system-security/network-security/windows-firewall/configure), [LibreOffice 명령줄 옵션](https://help.libreoffice.org/latest/en-US/text/shared/guide/start_parameters.html).

## 2차 검증 — 판정 유지

2026-11-20. PATH, 기본 디렉터리 및 설치 앱 레지스트리 조회에서 승인된 실제 변환기를 확인하지 못했습니다. 별도 시작한 시험 자식과 손자가 Job 강제 종료로 종료 코드 77을 반환했습니다. 암호화 공간과 실제 제한 토큰 조합, 네트워크 접속 전후 대조 및 외부 리소스 다운로드는 미검증입니다. 방화벽 변경은 요청 범위 확정 전입니다. [환경](evidence/phase2-environment.log) · [Job 재실행](evidence/phase2-baseline.log)

[v0.5 요구사항 매트릭스](REQUIREMENTS_VALIDATION_MATRIX.md)
