# 인계 · 2026-12-19

## 재개 순서

1. [실행 절차](../README.md)로 검토 빌드와 시험을 재현한다. 루트는 Git 저장소가 아니다. target/verification/before-review-1219.zip에 이전 src, POM과 GATE-01B 주요 파일을, before-review-probe.exe에 이전 프로브를 보존했다. 원격 작업은 없다.
2. GATE-01B는 [기존 계획](../tech-validation/GATE01B_EXECUTION_PLAN.md)과 변경된 코드·[회귀 해시](gate-regression.log)를 대조한다. 승인 조건은 26H2의 기존 표준 사용자와 별도 상승 x64 콘솔이다. 현재 콘솔은 미충족이다. 표준 사용자 계정을 새로 만들지 않는다. 필요한 두 콘솔이 준비된 경우에만 아래 순서를 사용한다. GUID별 관리자 콘솔 출력은 관리자 전용 안전한 위치에 별도 보존한다. 현재 자동 원복이 루트 내부 로그를 지운다.
3. 서비스가 실제로 시작되면 표준 콘솔에서 안내된 GUID로 180초 내 대조를 실행한다. 관리자 출력에서 두 라운드의 소유 SID·ACL, WAL/SHM 존재와 Win32 코드, 파이프 상대 토큰, SCM, 서비스 부재·프로세스 종료·루트 부재를 모두 대조한다. Win32 2는 BLOCKED다. 불명확한 잔여물은 수동 삭제하지 말고 기존 RecoveryRunId 및 RecoveryRootId 대조 절차를 따른다.

```powershell
# 비상승 회귀
powershell.exe -NoProfile -ExecutionPolicy Bypass -File tech-validation/Gate01B-preapproval.ps1
# 별도 상승 콘솔에서 검토한 해시와 표준 계정 SID 사용
.\tech-validation\Gate01B-admin.ps1 -ProbeHash $reviewedProbeHash -PathHelperHash $reviewedPathsHash -StandardSid $standardSid
# 기존 표준 사용자 콘솔
.\tech-validation\Gate01B-standard.ps1 -RunId $runId
```

4. GATE-02는 [호환성 계획](../tech-validation/gate02-compat/README.md)의 프로필·ACL·격리 시험 승인과 원복 계획이 별도 필요하다. 실제 변환, IPv4·IPv6·루프백 차단 및 암호화 작업 공간을 함께 확인한다. GATE-03은 과거 백업 보존·재포장·폐기와 세대 기준점 정책 확정 전 실제 키 교체를 금지한다.
5. GATE-04는 실제 지원 형식별 외관·구조·OCR·픽셀과 최종 바이트 증거를 보강한다. GATE-05는 독립 승인자와 전송자 배치, 별도 키·SID·DB·서버 검증 및 통합 장애 시험 계획 승인이 필요하다. 승인된 서비스 개발로 전환할 때 review 클래스를 실사용 대체 어댑터로 두지 않는다.

## 변경 위치

- pom.xml과 scripts/review.ps1은 검토 의존성과 빌드 경로를 분리한다. SetupWizard는 기존 스타일 경로와 확장 진입점만 조정했다. Theme, CSS, 로고는 유지했다.
- src/review/java/com/nucleosome/review 아래 ReviewApp, Client, Worker가 UI·IPC를 연결한다. Vault, Jobs, Keys, Crypto, Recovery가 저장·인증과 복구를 처리한다. Publication, Loopback, Checks가 합성 승인·전송과 검증을 담당한다.
- tech-validation/Gate01BProbe.cs와 Gate01B-admin.ps1은 시험 전용이다. [검증 결과](validation-report.md)의 미완료 목록과 [추적표](implementation-matrix.md)를 함께 갱신한다.

## 면접용 핵심 한 페이지

- **Java 경계** — JavaFX 이벤트 스레드 밖에서 Client가 작업한다. Worker는 인증된 메시지마다 대상·목적·기한을 확인한다. 익명 파이프와 HMAC은 실제 서비스 SID 확인을 대신할 수 없다.
- **키 계층** — Argon2id로 비밀번호 보호 키를 유도한다. 상위 키가 각 버전의 무작위 데이터 키를 감싼다. GCM AAD에 문서·버전·유형을 결합한다. 원본 복구 키는 상위 키와 별도 백업 키를 복구한다. 비상 키는 인증 잠금만 해제한다.
- **Windows** — 서비스 SID는 접근 주체, NTFS DACL은 허용 작업을 결정한다. SQLite의 마지막 연결을 닫으면 WAL이 사라질 수 있다. 양쪽 연결이 살아 있을 때 자기 접근 성공과 상대 접근 거부를 한 쌍으로 확인한다.
- **SQLite와 장애** — 단일 DB 트랜잭션은 다른 DB와 외부 파일까지 되돌리지 않는다. Jobs는 중단된 작업을 결과 불명으로 남기고 명시적 재시도에서만 같은 작업 번호의 시도 횟수를 올린다.
- **DLP** — 화면 덮개는 원본 객체를 제거하지 않는다. 최종 PDF를 재검사하고 승인한 바이트와 제공하는 바이트를 결합해야 한다. 탐지 품질과 바이트 무결성은 각각 검증한다.
- **감사** — 체인만으로 끝 삭제를 검출하기 어렵다. 마지막 신뢰값은 별도 보호해야 한다. DB와 기준점을 함께 되돌리는 공격은 남는다.
