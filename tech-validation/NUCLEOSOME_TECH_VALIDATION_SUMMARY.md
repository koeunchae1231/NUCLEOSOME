# NUCLEOSOME Windows 기술 검증 종합 보고서

**2026-11-22 GATE-01은 BLOCKED → PASS입니다.** 사용자 실측 요약 기준 SCM 계정·SID, 시험 NTFS ACL, 두 시작 주기, 일반 사용자 접근 차단과 원복만 해당합니다. 콘솔 원본 제출이 필요합니다. 최신 게이트 집계는 PASS 1, FAIL 0, PARTIAL 3, BLOCKED 1이며 58건 표는 기술 시험 이력입니다. [실측 결과](V01_WINDOWS_SERVICE_ISOLATION.md) · [GATE-02 계획](GATE02_CONVERTER_VALIDATION_PLAN.md)

## 개발 착수 전 보안 게이트 — 초기 판정 이력

**개발 착수 보류.** v0.5·v1.0 기준과 이번 요청의 범위를 대조했습니다. 이번 게이트 5건은 PASS 0, FAIL 0, PARTIAL 3, BLOCKED 2입니다. 서비스 격리와 실제 변환기 격리는 BLOCKED, 복구 키 효력·장애 복구·PDF 검사 승인 결속은 PARTIAL입니다. 아래의 58건 기술 시험 집계는 유지합니다. [게이트 판정 및 증거](PRE_DEV_SECURITY_GATES.md)

비관리자 프로세스 강제 종료와 별도 재시작에서 DB 롤백 및 고아 파일 정리를 확인했습니다. PDF를 승인한 뒤 디스크 파일을 바꾸면 검사·승인이 무효화되고, 새 검사·승인 후에만 검증한 바이트를 게시했습니다. 과거 복구 봉투는 구 키로 여전히 복호화됐습니다. 관리자 변경 없이 시험 서비스를 등록하지 않은 상태와 전용 경로 부재를 확인했습니다. [장애·PDF](evidence/pre-dev-probe.log) · [복구 키](evidence/pre-dev-crypto.log) · [환경](evidence/pre-dev-environment.log)

이번 요청의 GATE-04·05 순서는 v1.0 §9의 번호와 다릅니다. v1.0 §9가 별도로 요구하는 서비스 간 IPC 인가와 온라인 공유 접근 통제 계획 승인도 남아 있습니다. [범위 대조](PRE_DEV_SECURITY_GATES.md) · [개발 착수 준비 상태](FINAL_DESIGN_READINESS.md)

## 2차 검증 최종 집계 — 2026-11-20

| 검증 범위 | 합계 | PASS | FAIL | PARTIAL | BLOCKED | NOT TESTED |
|---|---:|---:|---:|---:|---:|---:|
| V-01 | 8 | 0 | 0 | 4 | 4 | 0 |
| V-02 | 10 | 1 | 0 | 3 | 6 | 0 |
| V-03 | 10 | 2 | 0 | 6 | 1 | 1 |
| V-04 | 10 | 6 | 0 | 4 | 0 | 0 |
| V-05 | 10 | 4 | 0 | 5 | 1 | 0 |
| V-06 | 10 | 1 | 0 | 8 | 0 | 1 |
| **합계** | **58** | **14** | **0** | **30** | **12** | **2** |

1차 보고서의 58개 행과 파일 증거를 대조했습니다. 기존 PASS 14개는 개별 기술 시험 범위에서 유지했습니다. V-03.05 요청 검증, V-04.09 키 갱신 중단 복구, V-05.09 독립 DB 상태 불일치 시 완료 차단, V-05.10 잠금·명시 재시도 조건은 실행 증거를 추가해 NOT TESTED에서 PARTIAL로 변경했습니다. 기존 58개 시험의 합계와 v0.5 요구사항 81개는 집계 단위가 다릅니다. 출처 기준서에는 확정 73개, 검증 7개, 보류 1개가 있습니다. [요구사항 매트릭스](REQUIREMENTS_VALIDATION_MATRIX.md)

별도 Named Pipe 서버의 같은 SID 확인, 모의 철회·검증기 장애 거부 및 실제 강제 종료 후 EOF를 확인했습니다. 비밀번호 변경 후 기존 합성 백업 복원, SQLite 키 세대 롤백, DB 외부 파일 잔존·정리, PDF 변경·승인 누락·잔존·불확실 판정도 실행했습니다. 과거 봉투가 남으면 교체 전 복구 키가 당시 봉투를 열 수 있다는 제약을 다시 관측했습니다. [IPC 증거](evidence/phase2-ipc.log) · [합성 시험 증거](evidence/phase2.log)

관리자 SCM·NTFS 시험은 승인 대기이며 방화벽 변경은 승인 대상에 포함하지 않았습니다. 각 시험 서비스 이름은 SCM 조회 1060, 시험 경로 조회는 False였습니다. 시스템 변경이 없었으므로 원복 작업이 필요한 항목은 없었습니다. 상세 설계 기록은 조건부 진행 가능하고, 개발 착수에 필요한 서비스·변환기 실효성 검증은 열려 있습니다. [환경·원복 상태](evidence/phase2-environment.log) · [관리자 명령](ADMIN_TEST_COMMANDS.md) · [최종 설계 준비 상태](FINAL_DESIGN_READINESS.md)

## 1차 검증 이력 — 2026-11-19

2026-11-19 기준으로 58개 항목을 검토했습니다. Windows 11 Home에서 로컬 IPC와 파이프 DACL, Job Object 프로세스 종료, Java 암호화, SQLite 트랜잭션 및 Windows PDF 렌더링·OCR을 확인했습니다. 서비스별 저장소·키 접근 차단과 실제 변환기의 네트워크 격리는 개발 착수 판단에 필요한 증거가 남아 있습니다.

| 검증 범위 | 합계 | PASS | FAIL | PARTIAL | BLOCKED | NOT TESTED |
|---|---:|---:|---:|---:|---:|---:|
| [V-01 Windows 서비스 및 저장소 격리](V01_WINDOWS_SERVICE_ISOLATION.md) | 8 | 0 | 0 | 4 | 4 | 0 |
| [V-02 외부 문서 변환 프로그램 격리](V02_CONVERTER_ISOLATION.md) | 10 | 1 | 0 | 3 | 6 | 0 |
| [V-03 서비스 간 IPC 보안](V03_IPC_SECURITY.md) | 10 | 2 | 0 | 5 | 1 | 2 |
| [V-04 암호화 및 키 복구](V04_CRYPTO_KEY_RECOVERY.md) | 10 | 6 | 0 | 3 | 0 | 1 |
| [V-05 SQLite 및 작업 무결성](V05_SQLITE_JOB_INTEGRITY.md) | 10 | 4 | 0 | 3 | 1 | 2 |
| [V-06 PDF 변환 및 DLP 실현 가능성](V06_PDF_DLP_FEASIBILITY.md) | 10 | 1 | 0 | 8 | 0 | 1 |
| **합계** | **58** | 14 | 0 | 26 | 12 | 6 |

PASS는 보고서 각 행이 명시한 기대 결과와 실제 시험 범위에 적용합니다. PARTIAL은 하위 조건 또는 합성 시험에 한정됩니다. BLOCKED는 권한 또는 도구 제약이며 NOT TESTED는 해당 동작을 실행하지 않았음을 뜻합니다.

## 기준 및 환경

- 프로젝트 경로는 최초 확인 시 파일과 하위 디렉터리가 없었으며 Git 저장소도 확인되지 않았습니다. 첨부 요청의 V-01~V-06을 기준선으로 삼았고, 각 보고서의 소항목 번호를 첨부 번호에 맞췄습니다. 별도 확정 기준서와의 비교는 자료가 필요합니다.
- Windows 11 Home 25H2 빌드 26200.9974, 중간 무결성 일반 사용자 토큰, D: NTFS를 확인했습니다. Java 24.0.2, Node.js 22.14.0 내장 SQLite 3.47.2, .NET Framework C# 컴파일러, Git OpenSSL 3.5.4 및 Windows PDF/OCR을 사용했습니다. JavaFX와 LibreOffice 실행 경로를 확인하지 못했습니다. [환경 로그](evidence/environment.log)
- 전용 경로와 합성 데이터만 사용했습니다. 패키지 설치, 외부 서버 전송, 서비스 등록, 파일시스템 ACL 및 방화벽 정책 변경은 없었습니다. Named Pipe 시험은 일시적 커널 객체 생성 시 DACL을 지정했습니다.

## 실제로 확인한 보안 경계

- Windows 커널은 시험 Named Pipe DACL의 허용·거부를 적용했습니다. 서버가 OS에서 얻은 클라이언트 이름을 SID로 정규화하여 현재 사용자 SID와 동일함을 확인했습니다. 초기 문자열 비교는 계정 이름 표현 차이로 일치하지 않았습니다. [IPC 로그](evidence/pipe-final.log)
- Job에 할당한 시험 자식과 손자 프로세스가 TerminateJobObject 호출 후 동일한 종료 코드로 중단했습니다. 시험 프로세스들은 동일 사용자 토큰을 사용했습니다. [Job 로그](evidence/job-final.log)
- Java AES-GCM은 변조 태그 및 다른 문서 키를 거부했습니다. 구 복구 키는 새 봉투를 열지 못했고 보존된 기존 봉투는 열었습니다. 백업 상위 키는 원본 문서 키를 열지 못했으며 공통 복구 자료로 별도 백업 상위 키를 복구했습니다. [Java 로그](evidence/java.log) [Argon2id 표준 벡터 로그](evidence/argon2.log)
- SQLite는 자식 프로세스 종료 후 미커밋 행을 되돌렸고 DB 밖의 stage 파일은 남았습니다. 합성 경로에서 고아 파일을 식별해 삭제했습니다. [SQLite 로그](evidence/node.log)
- 한 페이지 합성 PDF의 공개 영역 픽셀을 보존하면서 민감 텍스트, 이미지 픽셀 및 메타데이터 표식을 제거한 새 PDF를 렌더링했습니다. OCR에서 민감 표식은 원본에 인식됐고 최종 PDF에는 나타나지 않았습니다. [렌더링 로그](evidence/render.log) [시험 PDF 및 PNG](evidence/sample-final/)

## 구현 가능 범위와 기존 설계의 기술 제약

- Windows 11 Home에서 SCM 조회와 NTFS가 동작했고 기존 두 서비스의 서로 다른 계정 및 서비스 SID 설정이 관측됐습니다. 서비스 계정과 ACL을 이용한 설계는 기술적으로 실현 가능하지만 전용 서비스 토큰에서 교차 접근을 검증해야 합니다. 일반 사용자와 서로 다른 서비스 계정은 DACL로 분리할 대상입니다. 관리자와 SYSTEM은 서비스 설정·소유권·ACL을 관리하는 신뢰 경계에 속합니다. [Windows 서비스 보안](https://learn.microsoft.com/en-us/windows/win32/services/service-security-and-access-rights)
- Named Pipe와 OS 보안 주체 확인을 결합할 수 있습니다. 다른 사용자·서비스 계정 간 상호 인증, 매 요청의 권한 및 오류 시 승인·완료 차단은 별도 검증 대상입니다. 같은 Windows 사용자로 실행되는 코드에 대해 JavaFX 이름이나 자기 신고 사용자 ID는 독립 보안 주체를 제공하지 않습니다. [Named Pipe 보안](https://learn.microsoft.com/en-us/windows/win32/ipc/named-pipe-security-and-access-rights)
- Job Object로 프로세스 수명을 통제할 수 있습니다. 제한 토큰, 파일 접근, 암호화 공간 및 OS 네트워크 차단은 독립적으로 검증해야 합니다. 변환기 옵션으로 외부 조회를 끄는 동작과 OS의 접속 거부에는 각각 증거가 필요합니다. [Job Objects](https://learn.microsoft.com/en-us/windows/win32/procthread/job-objects) [Windows 방화벽](https://learn.microsoft.com/en-us/windows/security/operating-system-security/network-security/windows-firewall/configure)
- 구 복구 키 무효화의 효력은 접근 가능한 봉투 세대에 의존합니다. 구 봉투가 남으면 현행 봉투를 교체해도 과거 복사본은 여전히 구 키로 열립니다. Java 호출자 소유 배열은 덮을 수 있지만 JVM·JCA 내부 복사본과 페이징의 즉시 완전 삭제는 확인할 수 없습니다.
- 독립 서비스 DB와 파일을 단일 SQLite 트랜잭션으로 처리할 수 없습니다. 서비스 상태 불일치·잠금·중단에서 승인과 완료 기록을 차단하는지 별도로 검증해야 합니다. [SQLite WAL](https://www2.sqlite.org/wal.html)
- 외관 보존과 구조적 제거를 합성 PDF 한 건에서 함께 확인했습니다. 실제 PDF와 문서·이미지 형식에서 외관 및 숨겨진 객체가 같은 결과를 보이는지는 미확인입니다. 시험에서는 원본 값이 제거된 새 PDF를 만들었습니다. HWPX는 첨부 요청에 따라 후속 범위입니다.

## 개발 착수 전에 해결할 차단 요인

1. 전용 원본·PDF 서비스 및 독립 일반 사용자 토큰의 파일·키·DB 접근을 실제로 대조하고 재시작 뒤 확인해야 합니다. 관리자 명령과 원복 절차는 검토용으로 작성했습니다. [관리자 명령 검토본](ADMIN_TEST_COMMANDS.md)
2. 사용할 변환기와 자식 실행 파일, 사설 수신점 및 암호화 임시 공간을 확정해야 합니다. 동일한 시험 환경에서 OS 네트워크 차단, 외부 참조, 임시 파일 접근, PDF 출력 및 정상·강제 종료 후 잔여 데이터를 확인해야 합니다.
3. IPC 교차 주체, 승인·취소, 서비스 간 상태 불일치, 잠금 후 자동 재개 방지, 키 갱신 중 장애와 구 세대 복원을 지속 상태로 검증해야 합니다.
4. 지원 입력 형식별 출력과 글꼴·페이지 외관, 압축 객체·증분 개정·첨부·이미지·메타데이터 잔존 및 OCR 재검사를 수행해야 합니다.
5. 별도 확정 기준서가 제공되면 권한 주체, 암호화 임시 공간 유형, 구 복구 자료의 폐기 범위 및 완료 조건을 관측한 제약과 대조해야 합니다.

[재현 명령 및 증거 위치](REPRODUCE.md)
