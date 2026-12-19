# V-03 서비스 간 IPC 보안

검증일은 2026-11-19입니다. 이 표의 항목 번호와 목표는 첨부 요청의 동일 번호를 따릅니다.

**공통 실행 환경** Windows 11 Home 25H2 26200.9974, 일반 사용자, .NET Framework. 서버와 클라이언트는 동일 시험 프로세스·계정입니다.

**검증 방법** Named Pipe 시도와 DACL 허용·거부 비교, OS가 반환한 이름을 SID로 정규화하여 비교했습니다. SQLite 중복 키 검사는 별도 시험입니다.

**실행 명령 및 코드** [PipeProbe.cs](PipeProbe.cs), [probe.mjs](probe.mjs); [재현 명령](REPRODUCE.md).

| 검증 ID | 대상과 목적 | 기대 결과 | 실제 결과 | 판정 | 증거 | 잔여 위험 및 후속 확인 |
|---|---|---|---|---|---|---|
| V-03.01 | Windows Named Pipe | Windows 로컬 파이프로 요청과 응답을 전송. | 요청 바이트 42와 응답 바이트 43 교환 성공. | **PASS** | [pipe-final.log](evidence/pipe-final.log) | 실제 서비스 통합은 별도. |
| V-03.02 | Named Pipe ACL | 서버 DACL이 클라이언트 열기 결과를 통제. | 명시적 허용으로 통신 성공, 거부 DACL에서 UnauthorizedAccessException 관측. | **PASS** | [pipe-final.log](evidence/pipe-final.log) | 운영 DACL의 권한 비트 및 원격 연결 차단 확인. |
| V-03.03 | 통신 상대 OS 보안 주체 확인 | 서로 다른 서비스와 사용자에서 연결 상대의 OS 주체 검증. | 서버가 OS에서 얻은 클라이언트 이름을 SID로 변환하여 현재 사용자 SID와 일치 확인. | **PARTIAL** | [pipe-final.log](evidence/pipe-final.log) | 클라이언트 측 서버 주체 확인 및 교차 토큰 실측 필요. |
| V-03.04 | 사용자와 서비스 인증 정보 구분 | 사용자 SID와 서비스 계정·서비스 SID를 구분하고 역할을 제한. | 동일 사용자 시험만 실행. 별도 서비스 토큰 미구성. | **BLOCKED** | [pipe-final.log](evidence/pipe-final.log) | JavaFX가 제공한 사용자 ID는 주장 데이터로만 취급. |
| V-03.05 | 요청별 인증·인가 | 서비스가 매 요청마다 OS 주체와 업무 권한을 독립 확인. | 별도 프로세스의 같은 SID 확인 및 모의 권한 철회 후 신규 요청 거부. | **PARTIAL** | [phase2-ipc.log](evidence/phase2-ipc.log) | NOT TESTED → PARTIAL. 실제 권한 증명, 서비스별 권한과 진행 작업 안전 중단 미검증. |
| V-03.06 | 권한 없는 서비스 및 사용자 연결 차단 | 다른 사용자와 타 서비스 SID의 접근 거부. | 현재 SID를 DACL에서 거부하면 연결 거부. | **PARTIAL** | [pipe-final.log](evidence/pipe-final.log) | 별도 계정과 원격 연결 대조군 필요. |
| V-03.07 | 재사용 요청 및 중복 작업 식별 | IPC에서 재전송과 중복 작업이 식별되고 부작용이 반복되지 않음. | SQLite에서 같은 작업 ID 재삽입 거부. | **PARTIAL** | [node.log](evidence/node.log) | 재시작 후 재생, 요청 인증과 ID 결합 시험. |
| V-03.08 | 통신 실패 시 Fail-Closed | 통신 실패 후 승인이나 완료가 기록되지 않음. | 클라이언트 닫힘 후 서버 EOF 확인. | **PARTIAL** | [pipe-final.log](evidence/pipe-final.log) | 서비스 업무 상태 변경 전후 단절 주입 필요. |
| V-03.09 | 원본 잠금 시 진행 작업 취소 | 잠금이 진행 중 복호화·변환과 결과 승인·저장을 중단. | 잠금 신호·작업 취소 연동 미실행. | **NOT TESTED** | 실행 로그 없음 | 서비스 간 취소와 완료 경합 테스트. |
| V-03.10 | 서비스 비정상 종료 후 IPC 자원 정리 | 서버 비정상 종료 후 핸들과 작업 정리, 재연결 시 중복 없음. | 정상 클라이언트 닫힘 후 EOF 확인. | **PARTIAL** | [pipe-final.log](evidence/pipe-final.log) | 실서비스 강제 종료 및 복구 시험. |

**기술 근거** [Named Pipe 보안과 접근 권한](https://learn.microsoft.com/en-us/windows/win32/ipc/named-pipe-security-and-access-rights), [클라이언트 계정 조회](https://learn.microsoft.com/en-us/dotnet/api/system.io.pipes.namedpipeserverstream.getimpersonationusername).

## 2차 검증 — 요청별 검증 샘플 추가

2026-11-20. 별도 프로세스의 파이프 서버는 호출자 SID를 매 요청에서 확인했습니다. 두 프로세스는 같은 OS 계정을 사용했습니다. 중복, 모의 철회 후 신규 요청, 모의 검증기 중단을 차단했습니다. 서버 프로세스를 실제로 종료한 뒤 클라이언트 EOF를 확인했습니다. 시험 제어 메시지는 승인 상태의 대리 입력입니다. 실제 권한 공급자, 위조·만료 권한, 재시작을 넘는 재생, 교차 SID, 원본 잠금의 업무 취소 및 리소스 정리는 남았습니다. [코드](IpcPhase2.cs) · [IPC 로그](evidence/phase2-ipc.log)

[v0.5 요구사항 매트릭스](REQUIREMENTS_VALIDATION_MATRIX.md)
