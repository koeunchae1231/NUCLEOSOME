# NUCLEOSOME

Windows용 **로컬 문서 보안 보관함**입니다. JavaFX 화면에서 TXT·PDF를 등록하면, 같은 프로세스 안의 Spring Boot REST API가 문서마다 새 키로 암호화해 SQLite에 저장합니다. 버전 관리·복원, 휴지통, 개인정보 패턴 탐지, HMAC 감사 체인, 변조 탐지와 자동 잠금을 제공합니다.

Java 24 · JavaFX 24.0.2 · Spring Boot 3.5.7 · SQLite JDBC 3.45.3.0 · Bouncy Castle 1.83(Argon2id) · PDFBox 3.0.6 · Maven 3.9.11 · JUnit 5.10.2

![문서 보관함](docs/desktop-library.png)

| 과거 버전 열람 | PDF 미리보기(최소 창 1050×680) | 감사 기록 |
|---|---|---|
| ![버전](docs/desktop-version.png) | ![PDF](docs/desktop-pdf.png) | ![감사](docs/desktop-audit.png) |

## 핵심 기능

| 영역 | 내용 |
|---|---|
| 인증 | 최초 1회 비밀번호 설정(10~128자), Argon2id(64 MiB·3회)로 키 유도, 실패 횟수 감사 기록, 10분 무활동 자동 잠금, 수동 잠금 |
| 암호화 | 파일 본문, 파일명·폴더·태그 모두 AES-256-GCM. 버전마다 새 데이터 키, AAD에 문서 ID·버전·형식·시각 결합 |
| 문서 | UTF-8 TXT·암호 없는 PDF(100쪽, 5 MiB 이하) 등록, 폴더·태그 분류, 이름·폴더·태그 검색 |
| 버전 | 새 버전 추가, 과거 버전 열람, 과거 내용을 새 버전으로 복원(이력 보존), 낙관적 동시성(expected) |
| 휴지통 | 이동·복원·영구 삭제(확인 대화상자) |
| 탐지 | 이메일·전화번호·주민번호 형식·카드번호 후보 건수와 검사 한계 표시 |
| 무결성 | 암호문·키 교체·메타데이터·감사 행 변경·끝 행 삭제를 탐지하면 422 응답 후 즉시 잠금 |
| 로컬 API | 127.0.0.1 임의 포트, 실행별 채널 키 헤더, Origin 거부, Bearer 세션 |

## 실행

**배포본**: [Releases](https://github.com/koeunchae1231/NUCLEOSOME/releases)에서 `NUCLEOSOME-Windows-x64-1.0.0.zip`을 받아 모두 풀고 `NUCLEOSOME\NUCLEOSOME.exe`를 실행합니다. JDK 설치, 관리자 권한, 서비스 설치가 필요 없습니다(`app`, `runtime` 폴더를 함께 유지).

1. 처음 실행하면 비밀번호를 두 번 입력해 저장소를 만듭니다. **비밀번호를 잃으면 문서를 복구할 수 없습니다.**
2. **＋ 문서 등록**(Ctrl+O)으로 파일을 고르면 암호화 사본이 저장되고 자동으로 선택됩니다. 원본 파일은 그대로 남습니다.
3. 오른쪽에서 폴더·태그를 고친 뒤 **분류 저장**. 검색창(Ctrl+F)은 이름·폴더·태그를 찾습니다.
4. **새 버전 추가**로 같은 형식 파일을 올리고, 버전 목록에서 과거 버전을 고른 뒤 **이 버전으로 복원**하면 새 번호로 저장됩니다.
5. **휴지통으로** → 휴지통 메뉴에서 **복원** 또는 **영구 삭제**.
6. **감사 기록**에서 체인 검증 결과와 이벤트를 확인합니다. **지금 잠그기**(Ctrl+L) 또는 10분 무활동 시 잠깁니다. 사이드바에 남은 시간이 표시됩니다.

데이터 위치: `%USERPROFILE%\.nucleosome\portfolio\vault.sqlite` (같은 저장소의 중복 실행은 파일 잠금으로 막습니다).

## 개발 · 시험

필요 환경: Windows x64, JDK 24(`C:\Program Files\Java\jdk-24` 또는 `JAVA_HOME`), Maven 3.9(PATH). 개발 PC에 `target/verification`의 오프라인 Maven이 있으면 그것을, 없으면 PATH의 `mvn`을 사용합니다(첫 빌드에 Maven Central 필요). 프로젝트 루트에서:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 build     # mvn clean package + JUnit 15개
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 smoke     # 실제 JavaFX 2회 실행(UiProbe)
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 package   # jpackage 앱 이미지
powershell -NoProfile -ExecutionPolicy Bypass -File verify-windows.ps1    # EXE 기동·종료 + 번들 런타임 UI 재시험
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 release   # ZIP 생성 + 항목별 SHA-256 대조
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 run       # 개발용 실행
```

`scripts\final-run.cmd`는 위 다섯 단계를 순서대로 실행하고 `docs\final-*.log`, `docs\final-summary.log`에 결과를 남깁니다. build는 `target/desktop`만 정리하며, 실행 중인 앱을 먼저 닫아야 합니다. 직접 실행: `mvn clean package` 후 `java --enable-native-access=ALL-UNNAMED -jar target/desktop/app/nucleosome-1.0.0.jar`.

## 구조

```
src/main/java/com/nucleosome/
  ui/     Launcher · SetupWizard(JavaFX 화면) · DesktopApi(HttpClient) · Theme
  local/  LocalServer(Spring Boot·채널 필터) · VaultController(REST) · VaultService(세션·정책·트랜잭션)
          VaultRepository(JDBC·SQLite) · Crypto(AES-GCM·HMAC) · Keys(Argon2id) · Inspector(PDFBox·탐지)
src/test/java/com/nucleosome/
  local/  DesktopIntegrationTest(11) · InspectorTest(4)     ui/ UiProbe(실제 JavaFX 시나리오)
scripts/  final-run.cmd · final-run.ps1 (빌드→JavaFX→패키지→EXE→ZIP 연속 검증)
docs/     아키텍처 · API · 검증 보고서 · 면접 설명서 · 실행 로그 · 스크린샷
```

## 보안 범위와 한계

포트폴리오용 단일 사용자 로컬 앱입니다. 앱과 API는 같은 사용자 권한·JVM을 쓰며, 운영체제 침해·관리자·메모리 덤프·DB 전체 롤백 공격은 막지 못합니다. 탐지는 추출된 텍스트의 패턴 후보이며 PDF 이미지·스캔·첨부는 검사하지 않습니다. OCR, 비식별화, 외부 변환, 온라인 공유, TOTP, 복구 키, 자동 백업, Windows 서비스 격리·IPC는 **축소 범위에서 제외**했습니다. 자세한 내용은 아래 문서에 있습니다.

## 문서

- [시스템 아키텍처 · 데이터 흐름 · ERD](docs/desktop-architecture.md)
- [REST API 명세](docs/desktop-api.md)
- [요구사항별 검증 보고서](docs/desktop-validation.md) — 실행 로그: [요약](docs/final-summary.log) · [Maven](docs/final-build.log) · [JUnit](docs/final-junit.txt) · [JavaFX](docs/final-smoke.log) · [EXE](docs/final-exe.log) · [ZIP](docs/final-release.log) · [해시](docs/desktop-hashes.sha256)
- [면접 대비 핵심 기술 설명서](docs/desktop-interview.md)

설계·이력 자료: 초기 [설계](NUCLEOSOME_CODEX_ONE_SHOT.md), 요구사항 기준서·시스템 설계도(docx), [과거 합성 데모](docs/review-readme.md)(`src/review`, `review-pom.xml`), [기술 검증](tech-validation/), [기존 81개 요구사항 추적표](docs/implementation-matrix.md), [이전 인계](docs/handoff.md).

## 공개 저장소에서 제외한 것

로컬 DB·시험용 저장소, 빌드 산출물과 Maven 캐시(`target/`), 실행 ZIP(→ Releases), IDE 설정, `tech-validation/evidence`(시험 DB·키 파일·실행 파일·환경 로그), 이전 단계의 원시 로그. 업로드 전 키·토큰·비밀번호·이메일·사용자 경로·계정 SID 패턴을 검사했고, 시험 스크립트 예시의 실제 계정 SID 1건은 자리표시자로 바꿨습니다. 기술 검증 문서가 `evidence/` 파일을 가리키는 곳은 로컬 보존본 기준입니다.
