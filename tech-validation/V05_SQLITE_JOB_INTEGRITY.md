# V-05 SQLite 및 작업 무결성

검증일은 2026-11-19입니다. 이 표의 항목 번호와 목표는 첨부 요청의 동일 번호를 따릅니다.

**공통 실행 환경** Windows 11 Home 25H2 26200.9974, NTFS, Node.js 22.14.0 내장 SQLite 3.47.2, WAL 및 synchronous=FULL.

**검증 방법** 전용 DB와 합성 stage 파일에서 SQL 제약, 트랜잭션 롤백, 프로세스 종료 지점 및 고아 파일 식별을 검증했습니다.

**실행 명령 및 코드** [probe.mjs](probe.mjs), [재현 명령](REPRODUCE.md).

| 검증 ID | 대상과 목적 | 기대 결과 | 실제 결과 | 판정 | 증거 | 잔여 위험 및 후속 확인 |
|---|---|---|---|---|---|---|
| V-05.01 | 서비스별 SQLite DB 권한 분리 | 각 서비스가 자기 DB와 WAL·SHM만 접근. | SQLite 시험은 동일 사용자의 단일 DB. 서비스별 경로 ACL 미적용. | **BLOCKED** | [node.log](evidence/node.log), [environment.log](evidence/environment.log) | 관리자 승인 후 자리표시 파일과 실제 sidecar에 대한 교차 접근 확인. |
| V-05.02 | 트랜잭션 메타데이터 정합성 | 단일 DB 내 미커밋 변경이 남지 않음. | UPDATE 후 ROLLBACK에서 queued 유지. 재개방 integrity_check=ok. | **PASS** | [node.log](evidence/node.log) | 여러 독립 DB 및 파일시스템에는 동일 원자성 적용 불가. |
| V-05.03 | 암호화 파일과 DB 사이 장애 복구 | 실제 암호화 파일 저장과 DB 기록 중 중단을 안전히 재조정. | exit 81 후 미커밋 DB 행은 없고 합성 stage가 남았으며 식별·삭제 성공. | **PARTIAL** | [node.log](evidence/node.log) | 합성 파일과 한 중단 지점만 시험. 파일 flush·복구 중 재장애 별도. |
| V-05.04 | 작업 ID 중복 요청 방지 | 동일 ID가 두 번 등록되지 않음. | 같은 작업 ID INSERT 시 UNIQUE 오류. | **PASS** | [node.log](evidence/node.log) | 재전송 요청의 동일성 및 동시 사용자 시험 별도. |
| V-05.05 | 다섯 작업 상태 | 다섯 상태가 표현되고 불일치 상태 전이가 거부됨. | queued·running·completed·failed·cancelled 상태와 조건부 UPDATE 실행. | **PASS** | [node.log](evidence/node.log) | 서비스 간 상태 전달과 인가 검증 별도. |
| V-05.06 | 작업 중단 후 재시도 상태 검증 | 중단 후 조회한 지속 상태에 따라 재시도 여부 결정. | 두 번째 queued→running 변경은 0건. 종료 후 미커밋 행 없음 확인. | **PARTIAL** | [node.log](evidence/node.log) | running 상태로 커밋된 작업 재시도 및 동시성 미시험. |
| V-05.07 | 중복 PDF 사본 등록 방지 | 동일 사본 식별자는 두 번 등록되지 않음. | 같은 synthetic-a 식별자의 두 번째 등록이 UNIQUE 오류. | **PASS** | [node.log](evidence/node.log) | 실제 사본 식별 기준과 파일 쓰기·DB 사이 중복 방지 별도. |
| V-05.08 | 미승인 PDF 사본 등록 차단 | 서비스가 승인 진위와 산출물 매칭을 확인한 뒤 등록. | approved=0이 SQLite CHECK 제약으로 거부. | **PARTIAL** | [node.log](evidence/node.log) | 승인 플래그는 샘플 값. 실제 승인자·요청·PDF 해시 결합 검증. |
| V-05.09 | 상태 불일치 시 완료 금지 | 어느 서비스라도 불일치하면 완료 기록 차단. | 두 독립 합성 DB에서 PDF가 pending일 때 원본 완료 변경 0건, verified일 때 1건. | **PARTIAL** | [phase2.log](evidence/phase2.log) | NOT TESTED → PARTIAL. 실제 IPC·서비스 소유권과 상태 변경 경합 미검증. |
| V-05.10 | 잠금 이후 자동 재개 금지 | 원본 잠금 중 재개 금지 및 해제 후 명시 요청에만 재시도. | DB 재개방 후 잠금 상태 또는 명시 요청 부재를 입력하면 실행 행이 0건. | **PARTIAL** | [phase2.log](evidence/phase2.log) | NOT TESTED → PARTIAL. 실제 잠금 이벤트·재시작 스케줄러·승인 사본 독립 작업은 미검증. |

**기술 근거** [SQLite WAL](https://www2.sqlite.org/wal.html), [SQLite 임시 파일](https://sqlite.org/tempfiles.html).

## 2차 검증 — 고아 파일 및 재시도

2026-11-20. 독립 프로세스가 트랜잭션 도중 exit 82로 종료했습니다. 재개방한 DB에는 미커밋 행이 없었고 외부 stage는 별도로 남아 식별·삭제했습니다. 합성 재시도는 명시 요청·현재 권한·잠금 해제·무결성·실패 상태를 모두 충족할 때만 실행하고 같은 시도의 중복 갱신을 거부했습니다. v0.5는 원본·PDF·온라인 연계 DB의 직접 조회 및 공유 쓰기를 금지합니다. 실제 독립 DB·WAL/SHM 접근 및 서비스 간 완료 제어는 미검증입니다. [시험 코드](phase2.mjs) · [2차 로그](evidence/phase2.log)

[v0.5 요구사항 매트릭스](REQUIREMENTS_VALIDATION_MATRIX.md)
