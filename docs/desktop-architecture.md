# NUCLEOSOME 1.0 시스템 아키텍처

## 실행 경계

단일 Windows 사용자용 데스크톱 앱이다. Launcher가 JavaFX를 실행하고 SetupWizard.init에서 Spring Boot 내장 Tomcat을 시작한다. 두 계층은 같은 JVM과 사용자 권한을 사용한다. 자식 서비스나 외부 서버는 없다. Spring 컴포넌트 검색 범위는 com.nucleosome.local이다.

```mermaid
flowchart LR
    File["사용자가 선택한 TXT / PDF"] -->|제한된 읽기| UI["JavaFX · SetupWizard"]
    UI --> Client["DesktopApi · HttpClient"]
    Client -->|"127.0.0.1 임시 포트 · HTTP"| Filter["LocalServer · 채널 검사"]
    Filter --> Controller["VaultController"]
    Controller --> Service["VaultService · 세션과 트랜잭션"]
    Service --> Crypto["Keys · Crypto"]
    Service --> Inspector["Inspector · PDFBox와 DLP"]
    Service --> Repo["VaultRepository · JDBC"]
    Repo --> DB[("vault.sqlite")]
    Controller -->|"JSON / PNG"| UI
```

## 계층별 책임

| 계층 | 클래스 | 책임 |
|---|---|---|
| 화면 | SetupWizard | 화면 구성, 사용자 입력 검증, 작업 스레드 실행과 `Platform.runLater` 갱신, epoch로 늦게 도착한 응답 무시, 상태 표시줄(정상·안내·오류) |
| 클라이언트 | DesktopApi | 파일을 최대 5 MiB+1바이트만 읽기, 채널·Bearer 헤더 부착, HTTP 오류를 `Failure(code)`로 변환 |
| 경계 | LocalServer 필터 | 127.0.0.1 원격 주소, Origin 없음, 채널 키 상수 시간 비교, 본문 7.1 MB·chunked 거부, no-store |
| API | VaultController | DTO 바인딩, 예외 → 상태 코드 매핑(원문 노출 없음) |
| 정책 | VaultService | 세션·만료, 모든 보호 작업을 `run()` 한곳에서 인증 → 트랜잭션 → 감사 체인 검증 순으로 실행, 암호화·복호화 |
| 저장 | VaultRepository | 단일 JDBC 연결, PRAGMA(foreign_keys, secure_delete, synchronous=FULL), 트랜잭션, 파일 잠금 |
| 보조 | Crypto · Keys · Inspector | AES-GCM·HMAC·난수, Argon2id, TXT·PDF 검증과 패턴 탐지·페이지 렌더링 |

```mermaid
stateDiagram-v2
    [*] --> 초기설정: 계정 없음
    [*] --> 잠김: 계정 있음
    초기설정 --> 열림: POST /setup
    잠김 --> 열림: POST /login (비밀번호 일치)
    열림 --> 열림: 올바른 비밀번호 재로그인 → SESSION_REPLACED
    열림 --> 잠김: 수동 잠금 · 10분 무활동 · 앱 종료
    열림 --> 잠김: 무결성 실패(422) · 잘못된 비밀번호 재시도
```

## 등록과 열람

1. 앱별 임의 채널 키를 메모리로 전달한다. REST로 초기 비밀번호를 등록하거나 로그인한다. 앱이 생성한 16바이트 salt와 Argon2id(64 MiB, 3회, 병렬도 1)로 보호 키를 유도한다. AES-GCM으로 감싼 64바이트 묶음은 32바이트 상위 키와 독립 32바이트 감사 키다. 로그인은 이 봉투를 해제해야 성공한다. 비밀번호 원문은 DB에 넣지 않는다.
2. JavaFX는 선택한 파일을 작업 스레드에서 최대 5 MiB + 1바이트만 읽는다. 경로를 서버에 전달하지 않는다. JSON의 Base64는 전송 표현이다. 서버는 인증 후 크기와 형식을 검사한다. TXT는 UTF-8 디코딩, PDF는 헤더와 PDFBox 파싱 및 페이지 수 검사를 거친다.
3. 문서 UUID와 버전을 결정하고 256비트 데이터 키를 새로 만든다. 12바이트 무작위 nonce와 128비트 인증 태그를 사용하는 AES-GCM으로 본문을 암호화한다. AAD는 문서 ID, 버전, 형식, 저장 시각이다. 데이터 키를 상위 키로 감쌀 때는 key 접두어로 용도를 분리한다. 파일명·폴더·태그·형식은 별도 JSON으로 암호화하고 최신 버전 및 휴지통 상태를 AAD에 포함한다.
4. SQLite 트랜잭션에서 메타데이터, 버전 BLOB, 감사 행, 체인 끝 값을 반영한다. 본문을 다시 읽어 원래 바이트와 일치해야 커밋한다. 저장 도중 실패하면 이전 버전이 유지된다. 복원은 과거 내용을 새 키와 새 번호로 저장한다.
5. 열람은 잠금과 감사 체인을 확인하고 버전 키 및 본문 태그를 검증한다. 텍스트 패턴별 건수와 한계를 표시한다. PDF는 페이지별 PNG를 반환한다. PDFBox가 추출하지 못한 텍스트, 이미지와 스캔, 첨부, 메타데이터는 검사하지 못한다.
6. 잠금 시 세션을 폐기하고 키 배열을 덮어쓴다. 서버는 System.nanoTime 기준 600초 동안 인가된 작업이 없으면 잠근다. 상태 조회는 시간을 연장하지 않는다. 화면은 2초마다, 포커스 복귀 시에 상태를 다시 확인한다. 읽기만 하거나 입력 중이어도 API 작업이 없으면 만료된다.

## ERD

```mermaid
erDiagram
    ACCOUNT {
        INTEGER id PK "항상 1"
        BLOB salt
        BLOB envelope
        TEXT head
        INTEGER failures
    }
    DOCUMENTS ||--|{ VERSIONS : "ON DELETE CASCADE"
    DOCUMENTS {
        TEXT id PK
        BLOB metadata
        INTEGER latest
        INTEGER trash
    }
    VERSIONS {
        TEXT doc PK,FK
        INTEGER version PK
        INTEGER created
        BLOB wrapped
        BLOB body
    }
    AUDIT {
        INTEGER seq PK
        INTEGER time
        TEXT action
        TEXT target
        TEXT chain
    }
```

계정은 단일 행이다. head는 마지막 audit.chain에 대한 논리 참조다. target에는 UUID 또는 하이픈을 기록한다. 영구 삭제 후에도 감사 행을 유지하기 위해 문서 외래 키를 두지 않았다. 잠금 중 로그인 실패 횟수는 서명되지 않은 누적 카운터에 저장한 뒤 다음 성공 로그인에서 합계만 감사 체인에 추가한다.

## 화면 흐름과 상태 표시

- 문서 등록·분류 저장·복원·검색 후에는 해당 문서를 다시 선택해 열람 화면을 유지한다. 목록 위에 건수와 검색어를 표시하고, 상세 영역에 형식 배지·최신/과거 버전·버전 수·저장 시각을 표시한다. 과거 버전을 열면 경고색으로 "복원 시 vN 생성"을 알린다.
- 분류 저장 버튼은 값이 바뀌었을 때만 활성화된다. TXT는 읽기 전용 미리보기와 줄·글자 수, PDF는 그림자 처리된 페이지와 이전/다음·쪽 번호를 보여 준다. 최소 창(1050×680)에서는 버전 조작 줄이 줄바꿈된다.
- 감사 기록은 이벤트 코드를 한국어(문서 등록, 열람 · 패턴 경고, 세션 교체 등)로, 대상 UUID를 문서 이름으로 바꿔 보여 준다. 이름 해석에는 목록 API만 쓰며 서버 감사 데이터는 바꾸지 않는다.
- 사이드바는 마지막 성공 작업 기준 자동 잠금까지 남은 분을 표시한다. 단축키는 Ctrl+O(등록), Ctrl+F(검색), Ctrl+L(잠금).
- 통신 오류나 403으로 화면을 잠금 상태로 돌릴 때는 서버 세션도 잠그도록 요청한다. 그 요청까지 실패해도 같은 비밀번호로 다시 로그인하면 서버가 이전 세션을 폐기하고 새 세션을 발급한다(아래 1.0 최종 수정 참고).

## 설계 선택과 한계

- 단일 연결과 synchronized 서비스가 쓰기를 직렬화한다. vault.lock 파일의 OS 잠금으로 동일 앱 중복 실행을 막는다. 한 PC에서 소량의 문서를 관리하는 구조다. 검색은 메타데이터를 메모리에서 복호화하고 전체 순회한다. 폴더는 문서별 논리 분류 문자열이고 태그는 쉼표로 구분하는 문자열이다. 빈 디렉터리 트리, 독립 태그 테이블, 본문 색인은 없다.
- 체인은 이전 HMAC, 순번, 발생 시각, 이벤트 종류, 대상의 조합을 인증한다. 로그인과 보호된 작업 전 전체 체인을 검증한다. 변경·끝 삭제는 감지하지만 같은 DB에 끝 값을 저장하므로 DB 전체를 과거 정상 상태로 되돌리는 경우는 보장하지 않는다. 사용량이 늘면 검증 비용도 증가한다.
- SQLite 파일 전체가 암호화되는 구조는 아니다. 문서 수, UUID, 버전 번호, 크기, 시각, 휴지통 상태, 감사 이벤트 등은 노출될 수 있다. 영구 삭제는 DB 내 논리 삭제다. 외부 원본·백업·저장 장치 잔존까지 지우지 않는다.
- 채널 키와 세션은 실행 중 메모리에 있다. 로컬 HTTP에는 TLS가 없다. 동일 계정 메모리 접근, 관리자, 덤프, 악성 PDF의 자원 고갈, Java 문자열·메모리 완전 소거에 대한 보장은 없다. 전용 변환기 격리나 OCR은 제공하지 않는다.

## 1.0 최종 수정 (2026-12-19)

- **세션 복구 결함 수정**: 이전에는 서버가 열린 상태에서 로그인 요청을 항상 409로 거부했다. 화면만 잠김 상태로 돌아가면(통신 시간 초과 등) 사용자가 최대 10분간 다시 들어갈 수 없었다. 이제 비밀번호가 맞으면 체인 검증 후 `SESSION_REPLACED`를 기록하고 이전 토큰을 무효화한다. 비밀번호가 틀리면 실패 횟수를 올리고 열린 세션도 닫는다(보안 정책은 약화되지 않음). `reloginWhileUnlockedReplacesSession` 시험으로 고정했다.
- 저장소 갱신 행 수 불일치(`IllegalStateException`)를 500 대신 409로 응답한다.
- Theme v1.0의 theme.css·로고·Malgun Gothic은 그대로 두고, 화면 전용 setup-wizard.css에 배치·상태 역할만 추가했다.
