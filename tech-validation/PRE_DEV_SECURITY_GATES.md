# NUCLEOSOME 개발 착수 전 보안 게이트

**2026-11-22 GATE-01은 BLOCKED → PASS입니다.** 사용자 실측 요약 기준이며 콘솔 원본 제출이 필요합니다. [실측 결과](V01_WINDOWS_SERVICE_ISOLATION.md)

**개발 착수 보류.** 최신 게이트 5개는 PASS 1, FAIL 0, PARTIAL 3, BLOCKED 1입니다. 기존 58건은 별도의 과거 기술 시험 집계입니다.

## 기준 문서와 불일치

| 항목 | 대조 결과 |
|---|---|
| 게이트 번호 | 이번 요청의 GATE-04는 장애 복구로, v1.0 §7.3 및 §9 GATE-05의 작업·서비스 조건에 대응합니다. 이번 요청의 GATE-05는 PDF 검사·승인으로, v1.0 §6 및 §9 GATE-04에 대응합니다. 아래에서는 이번 요청의 번호를 사용합니다. |
| v1.0 GATE-05의 추가 범위 | 서비스 간 권한 검증과 온라인 공유 접근 통제 계획 승인도 포함합니다. 이번 요청의 다섯 게이트에서 해당 범위를 완료로 간주할 수 없으며 v0.5 A-01~A-07 및 U-03의 상태를 유지합니다. |
| 이전 복구 키 효력 | v0.5 K-04는 무효화를 요구하나 보존된 복제본의 범위를 명시하지 않습니다. v1.0 §4.2는 활성 저장소와 과거 복사본을 구분하고 보존·재포장·폐기 범위를 착수 전에 결정하도록 합니다. 과거 봉투가 이전 키로 열리는 현상을 재현했습니다. B-04/B-05 백업 복원 보장이 함께 적용되므로 범위는 승인 전제입니다. |
| ACL과 변환기 임시 공간 | v1.0 §3.2는 DB 파일 외에 WAL/SHM, 백업·키·로그·임시 경로를 명시하며, §6은 암호화 임시 공간을 사용하도록 명시합니다. v0.5 S-06의 호환성과 정리 시험을 포함해 적용했습니다. |

기준 DOCX의 SHA-256을 확인했습니다. 문서는 읽기 전용으로 대조했습니다.

| 기준 문서 | SHA-256 |
|---|---|
| [v0.5 통합 요구사항](../docs/design/NUCLEOSOME_통합_요구사항_기준서_v0.5.docx) | `B7A514DB0DAE83804C13BC04D87F8025D854C2DBEAB37DBA3EDB5C7881C02C8A` |
| [v1.0 최종 시스템 설계](../NUCLEOSOME_최종_시스템_설계도_v1.0.docx) | `6020D91F4656358898822892075D05FB3ED2A94D793DEB732BB06B33049C6D5A` |

## 판정 및 증거

| 게이트 | 판정 | 실제 확인 | 착수 전 필요한 조치 |
|---|---|---|---|
| GATE-01 Windows 서비스 격리 | **PASS** | 사용자 보고의 SCM 계정·SID, 시험 ACL, 두 시작 주기, 일반 사용자 접근 차단, 독립 원복. | 콘솔 원본 제출 필요. 실제 SQLite, IPC, 변환기 및 키 운용은 별도. [실측 결과](V01_WINDOWS_SERVICE_ISOLATION.md) |
| GATE-02 변환기 격리 | **BLOCKED** | 사용자 보고에서 LibreOffice 26.8.3.1 버전 실행 및 soffice.exe의 SHA-256·서명 확인. 콘솔 원본 제출 필요. 기존 Job 종료는 합성 시험. | 실제 이미지·도우미 식별, AppContainer 호환성과 PDF 출력, OS 네트워크 및 암호화 임시 경로 시험이 남음. [후속 계획](GATE02_CONVERTER_VALIDATION_PLAN.md) |
| GATE-03 복구 키 무효화 | **PARTIAL** | 합성 시험에서 난수로 새 키를 발급한 뒤 새 키의 현행 봉투 복호화 성공, 구 키는 인증 실패. 보존된 과거 원본 봉투와 백업 봉투는 구 키로 열렸음. 새 비밀번호로 기존 암호화 백업을 복원. 단일 SQLite 갱신 중 종료 후 이전 유효 세대 유지. | v0.5 K-04와 B-04/B-05를 함께 충족할 활성·과거 세대의 효력 범위 및 보존 정책 확정. 복구 키 한 번만 표시, 현행 세대로 과거 봉투가 재주입되는 경우, 전원 단절, 보존된 복사본 접근 권한을 검증. 소급 무효화가 충족됐다는 근거는 없으며 시험 과거 봉투에서는 구 키가 유효했음. [키·백업 로그](evidence/pre-dev-crypto.log) · [V-04](V04_CRYPTO_KEY_RECOVERY.md) |
| GATE-04 장애 복구 | **PARTIAL** | 별도 비관리자 작업 프로세스를 트랜잭션 도중 강제 종료. 재시작한 시험 프로세스가 롤백과 DB 밖 임시 파일 잔존을 확인하고 정리. 정리 실패를 모의한 경우 상태는 failed, 이전 정상 산출물 유지. 잠금과 명시 요청 조건으로 자동 재개를 억제하고 한 번만 재시도. 2차 IPC는 연결 내 중복을 거부. | 실제 SCM 서비스 강제 종료·재시작, 윈도우/저장소 잠금 이벤트, 동시 서비스·독립 DB, 단계별 파일·DB 장애, 실패 시 실제 정리 경로 및 재생 검증. [새 시험 로그](evidence/pre-dev-probe.log) · [2차 IPC](evidence/phase2-ipc.log) · [SQLite 원자성](https://www.sqlite.org/atomiccommit.html) |
| GATE-05 PDF 검사·승인 결속 | **PARTIAL** | 합성 PDF 제거 전후 OCR 재실행. 검사 SHA-256·HMAC과 승인 상태를 SQLite에 기록. 잘못된 승인 해시, 승인 없는 게시, 잔존 표식, 승인 뒤 디스크 변조를 거부. 변경 시 승인 무효화가 저장되고 파일을 되돌려도 해당 승인으로는 게시되지 않음. 새 검사·승인 뒤 게시된 바이트는 해시·원본 스냅샷과 일치. | 실제 DLP 엔진의 구조·텍스트·이미지·OCR, 복합 형식, 실제 사용자 승인 증빙 및 보호된 사본 저장소에서 검증. 동시 변경·승인 경쟁, 중단 중 부분 파일 공개, SQLite와 파일 게시 사이 장애, 읽기 전용 ACL을 추가 시험. [승인·게시 로그](evidence/pre-dev-probe.log) · [OCR](evidence/pre-dev-render.log) · [게시 PDF](evidence/pre-dev-fixtures/verified-copy.pdf) |

GATE-01 원복은 사용자 보고 기준 완료했습니다. GATE-02는 계획만 작성했습니다. [GATE-02 계획](GATE02_CONVERTER_VALIDATION_PLAN.md)

## 비관리자 시험 재현

```powershell
Set-Location 'D:\Projects\NUCLEOSOME\tech-validation'
$id = [guid]::NewGuid().ToString('N')
node --disable-warning=ExperimentalWarning .\pre-dev-probe.mjs ".\evidence\pre-dev-repeat-$id"
if ($LASTEXITCODE -ne 0) { throw 'Process recovery or PDF approval probe failed' }
node --disable-warning=ExperimentalWarning .\phase2.mjs ".\evidence\pre-dev-crypto-repeat-$id"
if ($LASTEXITCODE -ne 0) { throw 'Key and backup probe failed' }
& .\evidence\JobProbe-final.exe
if ($LASTEXITCODE -ne 0) { throw 'Job Object probe failed' }
```

시험 코드는 [pre-dev-probe.mjs](pre-dev-probe.mjs), [phase2.mjs](phase2.mjs), [GateServiceProbe.cs](GateServiceProbe.cs)입니다. OCR 재현은 [기존 렌더링 절차](REPRODUCE.md)에 따라 합성 PDF를 새 경로에 복사한 뒤 실행합니다. 이 시험은 고정된 합성 문서와 전용 경로를 사용합니다.
