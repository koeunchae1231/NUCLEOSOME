# 구현 추적표 · 2026-12-19

[기존 81행 및 증거](../tech-validation/REQUIREMENTS_VALIDATION_MATRIX.md)를 그대로 보존했다. 이전 판정은 기술 시험 결과다. 기존 제품 코드는 마법사·테마 시연뿐이었다. 이번 위치는 [합성 Java 소스](../src/review/java/com/nucleosome/review) 클래스 또는 tech-validation 하위 시험이다. 항목별 T 번호는 [검증 보고서](validation-report.md)와 [Checks 로그](checks.log)의 검색 키다. BLOCKED 및 NOT TESTED 행은 예정 케이스다.

| ID | 이전 판정 | 변경 또는 관련 위치 | 시험 | 이번 요건 | 범위·누락 |
|---|---|---|---|---|---|
| G-01 | 범위 밖 정책 | Worker Publication | T12 | PARTIAL | 한 JVM의 논리 구분, 원본 업로드 API 없음 |
| G-02 | BLOCKED | Worker Publication | T12 | PARTIAL | 한 JVM의 논리 구분, 원본 업로드 API 없음 |
| G-03 | PARTIAL | Gate01BProbe | T01 | BLOCKED | 실제 교차 SID 및 25H2 |
| G-04 | 범위 밖 정책 | ReviewApp | T12 | PARTIAL | 편집 없이 고정 자료만 새 버전 등록 |
| O-01 | PASS | Vault Crypto | T04 | PARTIAL | 버전 키와 태그, 배열 일부 초기화 |
| O-02 | PARTIAL | Keys | T05 | PARTIAL | 메모리 봉투만, 영속 교체와 분실 절차 미구현 |
| O-03 | NOT TESTED | Vault | T06 | PARTIAL | SQLite BLOB 트랜잭션, 외부 파일 단계 미구현 |
| O-04 | PARTIAL | Vault | T06 | PARTIAL | SQLite BLOB 트랜잭션, 외부 파일 단계 미구현 |
| O-05 | PARTIAL | Vault Crypto | T04 | PARTIAL | 버전 키와 태그, 배열 일부 초기화 |
| O-06 | NOT TESTED | Vault | T03 | PARTIAL | 후속 10분 및 30분·12시간, 선택 UI 없음 |
| O-07 | PARTIAL | Worker | T12 | PARTIAL | 잠금과 공유 철회 분리, 실행 중 취소 미구현 |
| O-08 | NOT TESTED | Worker | T12 | PARTIAL | 잠금과 공유 철회 분리, 실행 중 취소 미구현 |
| O-09 | NOT TESTED | Vault | T06 | NOT TESTED | 휴지통만, 영구 삭제 없음 |
| O-10 | PARTIAL | Client Worker | T02 | PARTIAL | 자식 JVM 익명 파이프, NT 토큰 검증 없음 |
| O-11 | PARTIAL | Vault Crypto | T04 | PARTIAL | 버전 키와 태그, 배열 일부 초기화 |
| O-12 | BLOCKED | ReviewApp | T12 | PARTIAL | 고정 TXT만 읽기 |
| O-13 | 범위 밖 정책 | ReviewApp | T12 | PARTIAL | 편집 없이 고정 자료만 새 버전 등록 |
| O-14 | BLOCKED | ReviewApp | T12 | PARTIAL | 고정 TXT만 읽기 |
| K-01 | PARTIAL | SetupWizard | T03 | NOT TESTED | 실제 1회 표시 미구현 |
| K-02 | PARTIAL | Keys | T05 | PARTIAL | 메모리 봉투만, 영속 교체와 분실 절차 미구현 |
| K-03 | PARTIAL | Keys | T05 | PARTIAL | 메모리 봉투만, 영속 교체와 분실 절차 미구현 |
| K-04 | PARTIAL | Keys | T05 | PARTIAL | 메모리 봉투만, 영속 교체와 분실 절차 미구현 |
| K-05 | NOT TESTED | Keys | T05 | PARTIAL | 메모리 봉투만, 영속 교체와 분실 절차 미구현 |
| K-06 | PARTIAL | Keys | T05 | BLOCKED | 전원 장애 및 세대 보호 |
| B-01 | PARTIAL | Recovery | T05 | PARTIAL | 단일 버전 메모리 백업, 예약 및 전체 복원 미구현 |
| B-02 | NOT TESTED | Recovery | T05 | PARTIAL | 단일 버전 메모리 백업, 예약 및 전체 복원 미구현 |
| B-03 | NOT TESTED | Recovery | T05 | PARTIAL | 단일 버전 메모리 백업, 예약 및 전체 복원 미구현 |
| B-04 | PARTIAL | Recovery | T05 | PARTIAL | 단일 버전 메모리 백업, 예약 및 전체 복원 미구현 |
| B-05 | PARTIAL | Recovery | T05 | PARTIAL | 단일 버전 메모리 백업, 예약 및 전체 복원 미구현 |
| P-01 | PARTIAL | Publication | T08 | PARTIAL | 고정 한 줄 재생성, 텍스트 분기만 |
| P-02 | PARTIAL | Publication | T08 | PARTIAL | 고정 한 줄 재생성, 텍스트 분기만 |
| P-03 | PARTIAL | Publication | T08 | PARTIAL | 고정 한 줄 재생성, 텍스트 분기만 |
| P-04 | PARTIAL | Publication | T08 | PARTIAL | 고정 한 줄 재생성, 텍스트 분기만 |
| P-05 | PARTIAL | Publication | T08 | PARTIAL | 고정 한 줄 재생성, 텍스트 분기만 |
| P-06 | PARTIAL | Publication | T08 | PARTIAL | 고정 한 줄 재생성, 텍스트 분기만 |
| P-07 | PARTIAL | Publication | T09 | PARTIAL | 승인 PDF 스냅샷, OS 키 보호 없음 |
| P-08 | PARTIAL | Publication | T09 | PARTIAL | 승인 PDF 스냅샷, OS 키 보호 없음 |
| P-09 | BLOCKED | gate02-compat | T07 | BLOCKED | 변환기 실행 안 함 |
| P-10 | BLOCKED | gate02-compat | T07 | BLOCKED | 변환기 실행 안 함 |
| P-11 | NOT TESTED | gate02-compat | T07 | BLOCKED | 변환기 실행 안 함 |
| P-12 | PARTIAL | Publication | T08 | BLOCKED | OCR 및 이미지 비식별화 없음 |
| P-13 | PARTIAL | Publication | T08 | BLOCKED | OCR 및 이미지 비식별화 없음 |
| I-01 | PARTIAL | Publication | T09 | PARTIAL | 승인 PDF 스냅샷, OS 키 보호 없음 |
| I-02 | PARTIAL | Publication | T09 | PARTIAL | 승인 PDF 스냅샷, OS 키 보호 없음 |
| W-01 | NOT TESTED | Publication Loopback | T10 | PARTIAL | 메모리 공유 및 HTTPS 열람, 업로드 없음 |
| W-02 | NOT TESTED | Publication Loopback | T10 | PARTIAL | 메모리 공유 및 HTTPS 열람, 업로드 없음 |
| W-03 | NOT TESTED | Publication Loopback | T10 | PARTIAL | 메모리 공유 및 HTTPS 열람, 업로드 없음 |
| W-04 | 범위 밖 정책 | ReviewApp | T12 | PARTIAL | 화면 안내 |
| W-05 | 범위 밖 정책 | Loopback | T10 | NOT TESTED | 접근 기록 보존 미구현 |
| A-01 | PARTIAL | Worker Vault | T02 | PARTIAL | 인증 채널 및 세션, 서비스별 분리와 중도 취소 없음 |
| A-02 | PARTIAL | Worker Vault | T02 | PARTIAL | 인증 채널 및 세션, 서비스별 분리와 중도 취소 없음 |
| A-03 | NOT TESTED | Vault | T03 | PARTIAL | 후속 10분 및 30분·12시간, 선택 UI 없음 |
| A-04 | NOT TESTED | Vault | T03 | PARTIAL | 후속 10분 및 30분·12시간, 선택 UI 없음 |
| A-05 | NOT TESTED | Worker Vault | T02 | PARTIAL | 인증 채널 및 세션, 서비스별 분리와 중도 취소 없음 |
| A-06 | PARTIAL | Worker Vault | T02 | PARTIAL | 인증 채널 및 세션, 서비스별 분리와 중도 취소 없음 |
| A-07 | PARTIAL | Worker Vault | T02 | PARTIAL | 인증 채널 및 세션, 서비스별 분리와 중도 취소 없음 |
| L-01 | NOT TESTED | Vault | T11 | PARTIAL | 단일 체인, 메모리 기준점, 보존 처리 없음 |
| L-02 | NOT TESTED | Vault | T11 | PARTIAL | 단일 체인, 메모리 기준점, 보존 처리 없음 |
| L-03 | NOT TESTED | Vault | T11 | PARTIAL | 단일 체인, 메모리 기준점, 보존 처리 없음 |
| L-04 | NOT TESTED | Vault | T11 | PARTIAL | 단일 체인, 메모리 기준점, 보존 처리 없음 |
| L-05 | 범위 밖 정책 | — | T11 | NOT TESTED | 보존 변경 미구현, 내보내기 보류 |
| L-06 | 보류 | — | T11 | NOT TESTED | 보존 변경 미구현, 내보내기 보류 |
| F-01 | PARTIAL | Worker Jobs | T02·06 | PARTIAL | SQLite 시도 전이와 메모리 중복 방지, 독립 DB 장애 복구 미구현 |
| F-02 | PARTIAL | Worker Jobs | T02·06 | PARTIAL | SQLite 시도 전이와 메모리 중복 방지, 독립 DB 장애 복구 미구현 |
| F-03 | PARTIAL | Worker Jobs | T02·06 | PARTIAL | SQLite 시도 전이와 메모리 중복 방지, 독립 DB 장애 복구 미구현 |
| S-01 | PASS | Gate01BProbe | T01 | BLOCKED | 실제 교차 SID 및 25H2 |
| S-02 | PASS | Gate01BProbe | T01 | BLOCKED | 실제 교차 SID 및 25H2 |
| S-03 | PARTIAL | Client Worker | T02 | PARTIAL | 자식 JVM 익명 파이프, NT 토큰 검증 없음 |
| S-04 | PARTIAL | Client Worker | T02 | PARTIAL | 자식 JVM 익명 파이프, NT 토큰 검증 없음 |
| S-05 | BLOCKED | gate02-compat | T07 | BLOCKED | 변환기 실행 안 함 |
| S-06 | PARTIAL | gate02-compat | T07 | BLOCKED | 변환기 실행 안 함 |
| S-07 | BLOCKED | Worker Jobs | T02·06 | PARTIAL | SQLite 시도 전이와 메모리 중복 방지, 독립 DB 장애 복구 미구현 |
| V-01 | PASS | Gate01BProbe | T01 | BLOCKED | 실제 교차 SID 및 25H2 |
| V-02 | PARTIAL | gate02-compat | T07 | BLOCKED | 변환기 실행 안 함 |
| V-03 | PARTIAL | Client Worker | T02 | PARTIAL | 자식 JVM 익명 파이프, NT 토큰 검증 없음 |
| U-01 | PARTIAL | Worker Jobs | T02·06 | PARTIAL | SQLite 시도 전이와 메모리 중복 방지, 독립 DB 장애 복구 미구현 |
| U-02 | PARTIAL | Publication | T08 | PARTIAL | 고정 한 줄 재생성, 텍스트 분기만 |
| U-03 | NOT TESTED | Publication Loopback | T10 | PARTIAL | 메모리 공유 및 HTTPS 열람, 업로드 없음 |
| C-01 | 범위 밖 정책 | handoff | — | NOT TESTED | 정책 유지, 게이트 미충족 |
| C-02 | 범위 밖 정책 | handoff | — | NOT TESTED | 정책 유지, 게이트 미충족 |
| C-03 | 범위 밖 정책 | handoff | — | NOT TESTED | 정책 유지, 게이트 미충족 |

## 후속 정책

- STEP02·03 일회성 요청 및 지문은 A-01, S-04, F-02와 T02에 연결한다. 채널 키 보유 클라이언트에 대한 독립 권한 발급은 없다.
- STEP02 제거 및 동일 바이트는 P-04~08, T08·09에 연결한다. STEP03 독립 전송자는 미구현이다.
- STEP03 메타데이터 AAD는 O-01, 메모리 정리는 O-11, 외부 체크포인트는 L-02에 연결한다. 전체 롤백은 막지 못한다.
- 12.1~12.2 잠금 카운터·TOTP·비상 파일은 Vault·Recovery T03 부분 검증이다. 12.3 휴지통·공유 철회는 T06·10·12, 12.4 감사는 T11이다. 미결 정책은 [인계](handoff.md)에 남겼다.
