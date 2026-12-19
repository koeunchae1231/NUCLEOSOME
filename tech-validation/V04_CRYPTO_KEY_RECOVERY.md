# V-04 암호화 및 키 복구

검증일은 2026-11-19입니다. 이 표의 항목 번호와 목표는 첨부 요청의 동일 번호를 따릅니다.

**공통 실행 환경** Windows 11 Home 25H2 26200.9974, Java/JCA 24.0.2, Git 동봉 OpenSSL 3.5.4.

**검증 방법** Java 메모리 내 봉투 시험과 RFC 9106 §5.3 Argon2id 벡터를 각각 실행했습니다. 샘플의 AES-GCM은 256비트 키, 96비트 난수 nonce, 128비트 태그 및 용도별 AAD를 사용합니다.

**실행 명령 및 코드** [Probe.java](Probe.java), [재현 명령](REPRODUCE.md).

| 검증 ID | 대상과 목적 | 기대 결과 | 실제 결과 | 판정 | 증거 | 잔여 위험 및 후속 확인 |
|---|---|---|---|---|---|---|
| V-04.01 | AES-256-GCM 및 인증 태그 | 정상 태그만 복호화 성공. | 평문 왕복 일치, 변조 태그가 AEADBadTagException으로 거부. | **PASS** | [java.log](evidence/java.log) | 저장 포맷·nonce 수명·대형 데이터 오류 시 평문 공개 방식은 미검증. |
| V-04.02 | 문서별 독립 키 | 문서 키가 분리되고 다른 문서 키로 열리지 않음. | 서로 독립 호출로 32바이트 키 두 개 생성, 교차 복호화 거부. | **PASS** | [java.log](evidence/java.log) | 생성기 장애 및 대규모 키 수명 미검증. |
| V-04.03 | Argon2id 비밀번호 유도 | 공개 표준 벡터와 32바이트 결과 일치. | OpenSSL 출력 0d640df5…01e659가 RFC 벡터와 일치. | **PASS** | [argon2.log](evidence/argon2.log) | 시험 벡터 비용은 검증용. Java 서비스 통합과 실사용 비용 별도. |
| V-04.04 | 상위·문서 키 분리 | 상위 키가 문서 키를 보호하며 문서 키로 데이터 인증·복호화. | 상위 키로 감싼 문서 키를 복구하고 문서 키로 본문을 열었음. | **PASS** | [java.log](evidence/java.log) | 운영 키 봉투 저장 및 정책 검증은 별도. |
| V-04.05 | 복구 키로 복구 및 비밀번호 재설정 | 실제 새 비밀번호 KDF와 지속 저장 후 재로그인 가능. | 복구 키로 상위 키 복원 후 임의의 새 비밀번호 키로 재포장 및 확인. | **PARTIAL** | [java.log](evidence/java.log), [argon2.log](evidence/argon2.log) | 복구 키 원문은 시험에서 파일에 저장하지 않음. 저장소 재시작 및 KDF 결합 검증 필요. |
| V-04.06 | 기존 복구 키 무효화 | 현행 포장에서 구 키 거부 및 과거 복사본에 대한 효력 범위 명확화. | 구 키는 새 봉투에 실패하고 보존된 구 봉투에는 성공. | **PARTIAL** | [java.log](evidence/java.log) | 구 봉투 또는 백업 보존 시 구 키로 과거 상태 접근 가능. 현재 세대 적용과 롤백 방지 별도. |
| V-04.07 | 원본 복구 키로 백업 키 복구 | 독립 백업 상위 키가 승인된 원본 복구 자료로 복구됨. | 같은 시험 복구 키로 별도 백업 상위 키 봉투 열기 성공. | **PASS** | [java.log](evidence/java.log) | 운영 백업 저장·복구 및 구 복구 키 수명 확인. |
| V-04.08 | 원본과 백업 키 계층 분리 | 백업 상위 키로 원본 문서 키 복구 불가. | 두 상위 키는 서로 다르며 백업 상위 키로 원본 문서 키 개봉 실패. | **PASS** | [java.log](evidence/java.log) | 공통 복구 권한과 개별 상위 키 분리를 각각 관리. |
| V-04.09 | 키 보호 정보 갱신 중 장애 복구 | 중단 뒤 이전 또는 새 유효 세대로 복구. | SQLite 커밋된 세대 2를 저장한 후 세대 3 갱신 중 자식 exit 81. 재개방에서 세대 2·인증 봉투 및 DB 무결성 확인. | **PARTIAL** | [phase2.log](evidence/phase2.log) | NOT TESTED → PARTIAL. 재실행한 한 지점의 프로세스 종료만 해당. 전원 단절과 DB 밖 봉투는 미검증. |
| V-04.10 | 복호화 평문 메모리 잔존 최소화 | 평문 복사·수명 최소화와 소유 버퍼 정리. | 호출자가 소유한 복호화 byte[]를 0으로 덮고 값 확인. | **PARTIAL** | [java.log](evidence/java.log) | JVM GC, JCA 내부 버퍼, 페이지 파일 및 크래시 덤프의 완전 삭제는 입증 불가. |

**기술 근거** [Oracle JCA AES-GCM 가이드](https://docs.oracle.com/en/java/javase/11/security/security-developer-guide.pdf), [RFC 9106](https://www.rfc-editor.org/rfc/rfc9106.html), [OpenSSL Argon2 KDF](https://docs.openssl.org/master/man7/EVP_KDF-ARGON2/).

## 2차 검증 — 비밀번호 변경·봉투 세대·백업

2026-11-20. Java AES-GCM 재실행과 OpenSSL Argon2id 유도 키를 활용한 추가 합성 시험을 완료했습니다. 비밀번호 변경 후 기존 백업 봉투 및 암호문의 바이트를 유지한 채 복원했습니다. 원본 복구 키 경로도 재현했습니다. 현행 봉투는 이전 키를 거부하지만 보존된 과거 원본·백업 봉투는 이전 복구 키를 받아들입니다. K-04 무효화와 B-04/B-05 장기 백업 복원은 유효 세대 및 보존 범위를 함께 검증해야 합니다. 복구 키 원문은 합성 시험 저장소에 기록하지 않았습니다. [시험 코드](phase2.mjs) · [2차 로그](evidence/phase2.log) · [Java 재실행](evidence/phase2-baseline.log)

[v0.5 요구사항 매트릭스](REQUIREMENTS_VALIDATION_MATRIX.md)
