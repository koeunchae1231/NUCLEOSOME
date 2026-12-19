# NUCLEOSOME · DEMO / REVIEW

**합성 데이터 전용. 실제 문서, 비밀번호, 키를 입력하지 마세요.** 서비스 격리, 변환기, 과거 복구 자료 정책, 실제 DLP와 독립 전송 권한 검증이 남아 있습니다. 설치·배포용 빌드가 아닙니다.

## 실행

Windows x64, JDK 24.0.2, 기존 target/verification의 Maven 3.9.11과 m2 캐시를 사용합니다. scripts/review.ps1은 현재 PC의 JDK 경로를 사용합니다. 루트에서 실행하세요. Bypass는 해당 PowerShell 프로세스에만 적용됩니다.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/review.ps1 test
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/review.ps1 smoke
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/review.ps1 ui
```

- test는 target/review-build만 정리하고 Maven 패키징, 별도 검토 소스 컴파일, Checks 실행까지 수행합니다. Maven 단독 package는 검토 시험을 실행하지 않습니다. test는 임시 SQLite, keytool 시험 인증서와 127.0.0.1 임시 HTTPS 포트를 사용합니다.
- smoke는 빌드된 JavaFX 창에서 버튼을 자동 실행하고 docs/images/review-6.png 및 review-15.png를 갱신한 뒤 종료합니다. ui는 대화형입니다. build는 패키징만 수행합니다.
- 마법사 첫 화면에서 **별도 합성 시험 시작**을 누릅니다. 시험 설정 → 시험 로그인 → 버전 등록 → 열람 → 그대로 검사(차단) → 이메일 제거 후 재검사 → 합성 사본 승인 → 공유 생성 → 열람 확인 → 철회 순으로 진행합니다. 수동 백업 후 복원하면 새 버전이 생깁니다. 잠금 후 원본 열람은 거부됩니다. 세션을 새로 시작하려면 창을 닫고 다시 실행합니다.
- 산출물은 target/review-build/nucleosome-theme-preview-0.1.0-SNAPSHOT.jar 및 review.jar입니다. 의존성을 포함하지 않으므로 위 실행기를 사용합니다. 기존 target/verification을 지우지 마세요.

## 구조와 한계

기본 앱은 기존 마법사 시연입니다. src/review/java에서만 ReviewApp이 마법사를 확장합니다. 마법사 입력은 폐기하며 시험 로그인은 생성된 시험 자격으로만 동작합니다. Client는 자식 JVM의 Worker에 익명 파이프와 메시지 HMAC으로 요청합니다. UI는 저장소에 직접 접근하지 않습니다. Vault는 SQLite와 암호화, Publication은 승인 사본, Share는 공유 상태를 담당합니다. 셋은 같은 시험 JVM에 있습니다. Loopback은 테스트에서만 실행합니다.

PDFBox가 생성한 고정 한 줄 PDF와 내장 TXT만 다룹니다. 임의 파일 가져오기, 실제 OCR·변환·업로드는 제공하지 않습니다. 메모리 공유의 다운로드 금지는 화면 캡처나 복사를 차단하지 않습니다. 이미 전달된 데이터는 회수할 수 없습니다.

[검증 결과](validation-report.md) · [81개 요건](implementation-matrix.md) · [인계와 재개](handoff.md) · [의존성 해시](evidence/libraries.sha256)
