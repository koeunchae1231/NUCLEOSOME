# NUCLEOSOME 로컬 REST API 명세 1.0

기본 주소는 `http://127.0.0.1:{실행별 포트}/api`다. Spring Boot가 사용 가능한 포트를 배정하고 LocalServer.Running이 같은 프로세스의 DesktopApi에 전달한다. 브라우저와 외부 연동을 지원하지 않는다.

모든 요청에 실행 시 생성한 256비트 난수의 64자리 hex 표현을 `X-Nucleosome` 헤더로 보낸다. Origin이 있는 요청, 다른 채널 및 다른 IP를 거부한다. 보호된 요청에는 `Authorization: Bearer <session>`도 필요하다. 채널과 세션은 URL, 디스크, 명령행에 넣지 않는다. 상태 조회를 제외한 정상 보호 작업이 유휴 시간을 갱신한다.

본문은 UTF-8 JSON이며 파일은 Base64 문자열이다. 최대 HTTP 본문은 7,100,000바이트이고 chunked 전송은 받지 않는다. 정상 응답은 HTTP 200이다. 빈 결과와 PNG 외에는 JSON을 반환한다. 응답에 Cache-Control no-store를 적용한다.

| 메서드와 경로 | 추가 인증 | 입력 | 응답 |
|---|---|---|---|
| GET /status | 세션 선택 | 없음 | initialized, active |
| POST /setup | 최초 1회 | password 문자열 10~128자 | token |
| POST /login | 없음 | password | token (이미 열려 있으면 이전 세션 폐기 후 새 token, 감사 SESSION_REPLACED) |
| POST /lock | 세션 | 없음 | 빈 본문 |
| GET /documents | 세션 | q 검색어, trash 기본 false | Item 배열 |
| POST /documents | 세션 | Input, expected 0 | 새 Item |
| GET /documents/{id} | 세션 | version 기본 0은 최신 | View |
| GET /documents/{id}/pages/{page} | 세션 | version 필수, 페이지 1부터 | image/png |
| POST /documents/{id}/versions | 세션 | 같은 형식의 Input, expected 필수 | 새 버전 Item |
| POST /documents/{id}/metadata | 세션 | expected, folder, tags | 수정된 Item |
| POST /documents/{id}/restore | 세션 | expected, version | 새 버전 Item |
| POST /documents/{id}/trash | 세션 | expected | 휴지통 Item |
| POST /documents/{id}/untrash | 세션 | expected | 복귀한 Item |
| DELETE /documents/{id} | 세션 | 쿼리 expected, 휴지통에 있어야 함 | 빈 본문 |
| GET /audit | 세션 | 없음 | 검증한 Entry 배열, 최신순 |

id는 UUID이고 expected는 클라이언트가 마지막으로 확인한 최신 버전 번호다. 버전 추가 시 기존 이름·분류를 유지한다. 폴더는 100자, 태그는 240자, 이름은 240자 이내다. 검색은 이름·폴더·태그의 대소문자를 무시한 부분 일치다. 시각은 Unix epoch 밀리초로 전달한다.

### 등록 예시

```json
{"name":"hello.txt","folder":"연습","tags":"예시, TXT","expected":0,"data":"SGVsbG8="}
```

### 열람 응답 예시

```json
{
  "item":{"id":"de6521dc-6494-4974-a112-e00a8bf16889","meta":{"name":"hello.txt","folder":"연습","tags":"예시, TXT","type":"txt"},"latest":1,"trash":false},
  "version":1,
  "report":{"text":"Hello","findings":{},"notice":"UTF-8 텍스트 패턴 검사 · 오탐과 누락 가능","pages":0},
  "versions":[{"version":1,"created":1797680000000}]
}
```

findings는 탐지 분류별 건수다. 해당 값이 비어 있어도 개인정보가 없다고 단정하지 않는다. 감사 Entry에는 seq, time, action, target, chain만 담는다.

### 오류

| 상태 | 의미 |
|---|---|
| 400 | 잘못된 요청 형식·인자 |
| 401 | 잘못된 비밀번호(열린 세션도 종료), 세션 없음·만료·교체됨 |
| 403 | 채널 불일치, Origin 또는 비로컬 요청 |
| 404 | 없는 문서 |
| 409 | 중복 설정, expected 버전 불일치, 범위 밖 버전, 잘못된 상태 전이(활성 문서 영구 삭제 등) |
| 413 | 전송 한도 초과 또는 지원하지 않는 전송 방식 |
| 415 | 입력값·파일 검증 실패(제어 문자, 경로 구분자, .txt/.pdf 외 확장자, 형식 위장, TXT 문서의 페이지 요청) |
| 422 | 저장 데이터 또는 감사 무결성 실패, 잠금 |
| 500 | 기타 저장소·처리 오류 |

컨트롤러의 오류 응답에는 예외나 원문을 넣지 않는다. 통신이 끊긴 뒤 쓰기 결과가 불분명하면 목록과 버전 이력을 먼저 확인한다. 등록 요청의 자동 재전송은 구현하지 않았다.

### 감사 action 코드

| 코드 | 화면 표시 | 코드 | 화면 표시 |
|---|---|---|---|
| SETUP | 저장소 생성 | IMPORT | 문서 등록 |
| LOGIN | 잠금 해제 | VERSION | 새 버전 |
| LOGIN_FAILURES_n | 로그인 실패 n회 기록 | RESTORE | 버전 복원 |
| SESSION_REPLACED | 세션 교체 | VIEW / VIEW_DLP_ALERT | 열람 / 열람 · 패턴 경고 |
| LOCK / AUTO_LOCK / EXIT | 수동 잠금 / 자동 잠금 / 앱 종료 잠금 | METADATA | 분류 변경 |
| TRASH / UNTRASH / PURGE | 휴지통 이동 / 휴지통 복원 / 영구 삭제 | | |

### 시험으로 확인한 대표 응답

DesktopIntegrationTest가 실제 내장 Tomcat에 HttpClient로 요청해 확인한다: 채널 없음·Origin 있음 403, 세션 없음 401, 짧은 비밀번호 415, 재설정 409, 오입력 401, 오래된 expected 409, 휴지통 문서 열람 409, 영구 삭제 후 404, 잘못된 UUID 400, 제어 문자 폴더·`../` 이름·`.exe` 415, 범위 밖 버전 409, TXT 페이지 요청 415, 암호문·감사 변조 422, 삽입 실패 트리거 500(롤백 확인).
