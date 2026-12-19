# NUCLEOSOME

## 1. 프로젝트 소개

**문서 암호화와 무결성 검증을 지원하는 Windows 기반 로컬 문서 관리 프로그램임.**

JavaFX 데스크톱 화면과 Spring Boot REST API, SQLite를 연동하여 문서 등록·검색·버전 관리·복원·감사 기록 기능을 구현했음.

외부 서버에 원본 문서를 전송하지 않는 단일 사용자 로컬 보관함을 대상으로 함.

![문서 보관함](docs/images/desktop-library.png)

| 버전 관리 | PDF 미리보기 | 감사 기록 |
|---|---|---|
| ![과거 버전 열람](docs/images/desktop-version.png) | ![PDF 미리보기](docs/images/desktop-pdf.png) | ![감사 기록](docs/images/desktop-audit.png) |

## 2. 주요 기능

| 기능 | 구현 범위 |
|---|---|
| 사용자 인증 | 최초 비밀번호 설정, Argon2id 기반 키 유도, 세션 인증, 수동·자동 잠금 |
| 문서 관리 | TXT·PDF 등록 및 미리보기, 파일명·폴더·태그 검색 및 분류 |
| 암호화 저장 | AES-256-GCM 기반 문서 본문 및 중요 메타데이터 암호화, 버전별 독립 데이터 키 |
| 버전 관리 | 과거 버전 열람, 새 버전 등록, 기존 이력을 보존하는 복원, 동시 수정 충돌 검사 |
| 휴지통 | 문서 이동·복원·영구 삭제 |
| 개인정보 탐지 | 이메일·전화번호·주민등록번호 형식·카드번호 후보 탐지 및 검사 한계 표시 |
| 데이터 무결성 | 암호문·키·메타데이터 변조 검증, 저장 전후 원본 바이트 대조 |
| 감사 및 접근 통제 | HMAC 기반 감사 체인, 감사 기록 변경·끝 행 삭제 탐지, 로컬 API 채널 키 및 Bearer 세션 검증 |

- UTF-8 TXT 및 암호가 설정되지 않은 PDF(100쪽 이하), 파일당 최대 5 MiB 지원.
- 무결성 검증 실패 시 요청을 중단하고 저장소를 잠그는 구조임.
- 문서 등록 시 암호화 사본을 저장하며 외부 원본은 변경하지 않음.

## 3. 시스템 구조

```text
JavaFX Desktop UI
        |
        v
Spring Boot REST API (127.0.0.1)
        |
        v
Controller / Service
        |
        +-- Crypto / Keys / Inspector
        |
        v
Repository / JDBC
        |
        v
SQLite
```

| 계층 | 역할 |
|---|---|
| UI | 사용자 입력, 문서 등록·열람, 버전 및 감사 기록 표시 |
| Controller | REST 요청 처리 및 오류 응답 |
| Service | 인증·세션 검증, 암복호화, 감사 검증, 트랜잭션 처리 |
| Repository | JDBC 기반 DB 접근 및 데이터 저장 |
| 보안 모듈 | 키 유도, 암호화·무결성 검증, 개인정보 패턴 탐지 |

화면과 API는 동일 JVM 내에서 동작하며, 모든 데이터베이스 접근은 백엔드 계층을 통해 수행함.

[시스템 아키텍처·데이터 흐름·ERD](docs/desktop-architecture.md), [REST API 명세](docs/desktop-api.md) 참고.

## 4. 기술 스택

| 구분 | 기술 |
|---|---|
| 언어 | Java 24 |
| 데스크톱 | JavaFX 24.0.2 |
| 백엔드 | Spring Boot 3.5.7, REST API |
| 데이터베이스 | SQLite, JDBC 3.45.3.0 |
| 보안 | AES-256-GCM, Argon2id, HMAC, Bouncy Castle 1.83 |
| 문서 처리 | Apache PDFBox 3.0.6 |
| 빌드·배포 | Maven 3.9.11, jpackage, PowerShell |
| 검증 | JUnit 5.10.2, JavaFX UiProbe, SHA-256 |

## 5. 정량 성과 및 검증

2026-12-19 Windows 11 x64, JDK 24.0.2 환경에서 최종 버전을 검증했음.

| 검증 항목 | 결과 |
|---|---|
| 자동화 테스트 | JUnit **15/15 통과** (통합 11개·단위 4개) |
| 요구사항 검증 | 로컬 보관함 요구사항 **16/16 PASS** |
| 문서 영속성 | JVM 재시작 후 이전 문서 내용·버전·태그 유지 확인 |
| 암호화·무결성 | 원본 바이트 일치 및 암호문·키 교체·감사 기록 변조 탐지 확인 |
| 접근 통제 | 인증 누락·잘못된 비밀번호·폐기된 세션 요청 차단 확인 |
| 데스크톱 실행 | 실제 JavaFX 2회 연속 실행 및 배포본 내장 런타임에서 동일 시나리오 재검증 |
| Windows 배포 | EXE 실행·SQLite 생성·정상 종료 확인 |
| 배포 무결성 | ZIP 내 **252/252개 파일 SHA-256 일치** |

동일 소스의 Linux 보조 검증에서도 JUnit 15개 통과를 확인했음.

검증 결과는 정해진 시험 환경과 축소된 1.0 구현 범위에 한정되며, 외부 보안 인증이나 모든 공격에 대한 방어를 의미하지 않음.

[요구사항별 검증 보고서](docs/desktop-validation.md) · [실행 요약](docs/evidence/final-summary.log) · [JUnit 결과](docs/evidence/final-junit.txt) · [산출물 해시](docs/evidence/desktop-hashes.sha256)

## 6. 문제 해결 및 개선

| 문제 | 개선 내용 |
|---|---|
| 통신 오류 이후 화면만 잠겨 재로그인이 어려운 문제 | 올바른 비밀번호로 로그인 시 기존 세션을 폐기하고 새 세션을 발급하는 복구 구조 구현 |
| 문서 갱신 충돌이 서버 오류로 반환되는 문제 | 갱신 불일치를 HTTP 409로 처리하여 충돌과 내부 오류 구분 |
| 검색·복원 이후 문서 선택이 사라지는 문제 | 작업 완료 후 대상 문서를 다시 선택하도록 화면 상태 관리 개선 |
| ZIP 경로 구분자로 인한 일부 압축 도구의 호환성 문제 | 표준 경로 구분자 적용 및 모든 배포 항목의 해시 검증 |

## 7. 설치 및 실행

### Windows 배포본

[NUCLEOSOME v1.0.0 Release](https://github.com/koeunchae1231/NUCLEOSOME/releases/tag/v1.0.0)에서 `NUCLEOSOME-Windows-x64-1.0.0.zip` 다운로드 가능.

1. ZIP 전체 압축 해제.
2. `NUCLEOSOME\NUCLEOSOME.exe` 실행.
3. 최초 저장소 비밀번호 설정(10~128자).
4. 문서 등록 및 보관함 사용.

JDK 별도 설치나 관리자 권한 없이 실행 가능하며, `app`과 `runtime` 폴더는 함께 유지해야 함.

저장 위치: `%USERPROFILE%\.nucleosome\portfolio\vault.sqlite`

**비밀번호 분실 시 문서 복구가 불가능함.**

### 개발 환경 및 검증

Windows x64, JDK 24, Maven 3.9 환경에서 저장소 루트 기준 명령임.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 build
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 run
```

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 smoke
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 package
powershell -NoProfile -ExecutionPolicy Bypass -File verify-windows.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File desktop.ps1 release
```

최초 빌드에는 Maven 의존성 다운로드가 필요할 수 있음. 전체 검증은 `scripts\final-run.cmd`를 통해 실행 가능.

## 8. 보안 범위 및 한계

- 단일 사용자 로컬 앱이며 UI와 API는 동일 JVM·OS 권한을 사용함. 로컬 HTTP에는 TLS를 적용하지 않음.
- SQLite 전체 파일 암호화가 아닌 문서 본문 및 중요 메타데이터 단위 암호화 방식임.
- 관리자·동일 사용자 권한의 악성 프로세스·메모리 덤프·DB 전체 롤백에 대한 방어는 보장하지 않음.
- 개인정보 탐지는 추출 가능한 텍스트의 패턴 후보를 표시하는 기능이며, OCR·이미지·첨부파일 검사는 지원하지 않음. 탐지 정확도에 대한 정량 평가는 수행하지 않았음.
- 영구 삭제는 논리 삭제이며 저장 장치 수준의 완전 소거를 의미하지 않음.
- 서비스 권한 격리, 외부 문서 변환, 비식별화, 온라인 공유, TOTP, 복구 키, 자동 백업은 현재 구현 범위에서 제외함.
- 실제 파일 선택 창의 수동 조작, 다른 PC·DPI, 장시간 부하는 별도 검증이 필요함. 배포본에는 코드 서명 및 설치 프로그램이 없음.

## 9. 프로젝트 구조 및 문서

```text
src/main/java/com/nucleosome/
|-- ui/          JavaFX 화면 및 로컬 API 클라이언트
`-- local/       REST API, 서비스, 암호화, JDBC 저장소
src/test/java/com/nucleosome/
|-- local/       통합·단위 테스트
`-- ui/          JavaFX 실행 검증
scripts/         전체 빌드 및 배포 검증
docs/            설계·API·검증 문서
|-- design/      요구사항 기준서, 시스템 설계도(docx)
|-- images/      화면 캡처
`-- evidence/    실행 로그, JUnit 결과, 해시
tech-validation/ 초기 기술 검증 자료
```

| 문서 | 내용 |
|---|---|
| [시스템 설계](docs/desktop-architecture.md) | 아키텍처, 데이터 흐름, ERD, 보안 설계 |
| [API 명세](docs/desktop-api.md) | REST API 요청·응답 및 오류 처리 |
| [검증 보고서](docs/desktop-validation.md) | 요구사항별 판정, 시험 환경, 검증 근거 및 한계 |
| [핵심 기술 설명](docs/desktop-interview.md) | 주요 구현 기술과 설계 근거 |
| [요구사항 기준서](docs/design/NUCLEOSOME_통합_요구사항_기준서_v0.5.docx) · [시스템 설계도](docs/design/NUCLEOSOME_최종_시스템_설계도_v1.1_20261122.docx) · [추적표](docs/implementation-matrix.md) | 초기 설계 범위 및 개발 이력 |
| [이전 기술 검증](tech-validation/) · [합성 데모](docs/review-readme.md) · [인계 기록](docs/handoff.md) | 이전 단계 자료(현재 1.0 검증과 별도) |

로컬 DB·키·시험 저장소·빌드 산출물·개발 환경 정보는 공개 저장소에서 제외했음. 이전 기술 검증의 `evidence/` 참조는 로컬 보존본 기준임.
