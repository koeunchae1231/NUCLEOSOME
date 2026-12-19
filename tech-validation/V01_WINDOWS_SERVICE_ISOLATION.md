# V-01 Windows 서비스 및 저장소 격리

## GATE-01 실환경 결과 — 2026-11-22

**BLOCKED → PASS.** 근거는 사용자가 전달한 Windows 11 Home 관리자 시험 결과 요약입니다. 시험 범위는 SCM의 분리된 서비스 계정과 SID, 시험 NTFS ACL, 각 서비스의 두 시작 주기, 표준 사용자 접근 거부 및 시험 원복입니다. 아래 1·2차 검증 표와 집계는 당시의 이력입니다.

| 실측 항목 | 사용자 보고 결과 |
|---|---|
| 원본 서비스, 시작 1·2 | 원본 파일 8종 읽기·쓰기 각각 ALLOWED, PDF 파일 8종 읽기·쓰기 각각 DENIED. 두 주기 동일. |
| PDF 서비스, 시작 1·2 | PDF 파일 8종 읽기·쓰기 각각 ALLOWED, 원본 파일 8종 읽기·쓰기 각각 DENIED. 두 주기 동일. |
| 표준 사용자 | 시험 EXE 및 양쪽 저장소 각 8종 파일의 읽기·쓰기 모두 DENIED. 대조 시각 UTC `2026-11-22T10:19:33.0814346Z`는 창 시작 UTC `2026-11-22T10:19:20.5643286Z`에서 약 12.517초 후로, 60초 안에 해당합니다. |
| 독립 원복 확인 | `NucGateOriginal_20261120`, `NucGatePdf_20261120` 모두 `sc.exe query exit=1060`. `C:\Program Files\NucTechGateValidation`은 `Test-Path=False`. |

검증 코드는 각 주기의 사용자 SID와 자기·교차 접근 행렬을 확인합니다. 파일 8종은 `store.txt`, `meta.db`, `meta.db-wal`, `meta.db-shm`, `audit.txt`, `temp.txt`, `backup.bin`, `key.bin`입니다. 표준 사용자 결과는 별도 프로세스 대조입니다. 실제 JavaFX, SQLite 엔진과 실사용 WAL/SHM, IPC 인증·인가, PDF 변환기 격리, 실제 암호화 키 운용은 이번 판정 범위 밖입니다. [관리자 시험 코드](Gate01-admin.ps1) · [서비스 측 대조 코드](GateServiceProbe.cs)

**증거 원본 제출 필요.** 저장소에서 당시 관리자 콘솔 원본(등록·SID/ACL·두 주기·시험 창), 표준 사용자 콘솔 원본, 독립 원복 콘솔 원본을 찾지 못했습니다. 위 표는 사용자 제공 요약이며 측정 로그를 재구성하지 않았습니다. 아래 링크의 기존 파일은 비관리자 사전 조회, 모의 SCM 삭제/행렬 대조 및 합성 파일 ACL 검증만 뒷받침합니다. [읽기 전용 사전 점검](evidence/gate01-policy-preflight.log) · [비관리자·모의 대조](evidence/gate01-review.log) · [합성 ACL 대조](evidence/gate01-append-final.log)

## 1·2차 검증 이력

검증일은 2026-11-19입니다. 이 표의 항목 번호와 목표는 첨부 요청의 동일 번호를 따릅니다.

**공통 실행 환경** Windows 11 Home 25H2 26200.9974, 일반 사용자 중간 무결성 토큰, D: NTFS.

**검증 방법** 읽기 전용 SCM/NTFS 조회와 .NET Framework 서비스 시험 코드 컴파일을 실행했습니다. 실제 서비스 토큰 및 저장소 검사는 관리자 명령 검토본에 준비했습니다.

**실행 명령 및 코드** `sc.exe qc EventLog`, `sc.exe qc Dnscache`, `sc.exe qsidtype EventLog`, `sc.exe qsidtype Dnscache`, `icacls .`, `[IO.DriveInfo]::new('D').DriveFormat`; [ServiceProbe.cs](ServiceProbe.cs)와 [관리자 명령](ADMIN_TEST_COMMANDS.md).

| 검증 ID | 대상과 목적 | 기대 결과 | 실제 결과 | 판정 | 증거 | 잔여 위험 및 후속 확인 |
|---|---|---|---|---|---|---|
| V-01.01 | SCM 서비스 생성 및 관리 | 임시 서비스 생성·시작·중지·삭제 확인. | 기존 서비스의 구성과 SID 유형 조회 성공. 시험 서비스 코드 컴파일 성공. | **PARTIAL** | [environment.log](evidence/environment.log), [service-build.log](evidence/service-build.log) | 관리자 명령 승인 필요. |
| V-01.02 | 실행 계정 분리 | 두 시험 서비스가 별도 계정 토큰으로 실행. | EventLog는 LocalService, Dnscache는 NetworkService로 구성됨. | **PARTIAL** | [environment.log](evidence/environment.log) | 가상 서비스 계정 두 개의 실제 토큰 비교. |
| V-01.03 | 서비스 SID 설정 및 실제 적용 | 임시 서비스 SID 설정과 토큰의 SID 확인. | 기존 두 서비스의 설정은 UNRESTRICTED. | **PARTIAL** | [environment.log](evidence/environment.log) | 시험 서비스 SID 설정 후 토큰 덤프 필요. |
| V-01.04 | NTFS ACL 접근 제한 | 격리 경로에서 허용 및 거부를 실제 파일 열기로 확인. | D:는 NTFS이며 기존 상속 ACL 조회 성공. | **PARTIAL** | [environment.log](evidence/environment.log) | 저장소의 시험 ACL 변경은 승인 대기. |
| V-01.05 | 원본 서비스 전용 원본 저장소 | 원본 서비스만 원본 파일 읽기·쓰기 가능. | 원본 서비스 토큰 및 전용 ACL 시험 미실행. | **BLOCKED** | 실행 로그 없음 | 가상 계정별 파일 열기 및 기존 상속 제거 확인. |
| V-01.06 | PDF 서비스의 원본·키 접근 차단 | PDF 서비스의 두 핸들 요청 모두 거부. | PDF 토큰으로 원본 및 키 접근을 시도할 환경 미구성. | **BLOCKED** | 실행 로그 없음 | 임시 서비스와 전용 ACL 승인 필요. |
| V-01.07 | JavaFX 프로세스 직접 접근 차단 | 일반 사용자 JavaFX 프로세스에서 두 저장소 파일 열기 거부. | Java 24 확인. JavaFX 실행 경로 및 서비스용 시험 ACL 미구성. | **BLOCKED** | [environment.log](evidence/environment.log) | 일반 사용자 대리 시험 후 실제 JavaFX 토큰 확인. |
| V-01.08 | 서비스 재시작 후 격리 유지 | 두 주기에서 양쪽 접근 행렬이 일치. | 임시 서비스 시작·정지 및 재시작 미실행. | **BLOCKED** | 실행 로그 없음 | 재시작 뒤 토큰·파일 권한을 각각 재측정. |

**기술 근거** [SCM 보안과 접근 권한](https://learn.microsoft.com/en-us/windows/win32/services/service-security-and-access-rights), [서비스 계정](https://learn.microsoft.com/en-us/windows/win32/services/service-user-accounts), [서비스 SID](https://learn.microsoft.com/en-us/windows/desktop/api/winsvc/ns-winsvc-service_sid_info).

## 2차 검증 — 승인 대기

2026-11-20. 2차에는 OS/NTFS와 임시 서비스 두 이름의 SCM 조회(1060), 전용 경로 부재(False)를 확인했습니다. 서비스 생성·시작·SID·ACL 및 저장소 음성 대조는 승인 전이므로 판정을 유지했습니다. V-01.07에는 실제 JavaFX 토큰이 여전히 필요합니다. [2차 환경 로그](evidence/phase2-environment.log) · [관리자 시험](ADMIN_TEST_COMMANDS.md)

[v0.5 요구사항 매트릭스](REQUIREMENTS_VALIDATION_MATRIX.md)
