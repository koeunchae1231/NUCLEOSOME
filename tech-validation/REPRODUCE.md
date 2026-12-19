# 비관리자 재현 절차

Windows PowerShell에서 프로젝트 루트의 `tech-validation`으로 이동합니다. 다음 명령은 합성 입력과 새 작업 디렉터리를 사용합니다. 기존 시험 결과를 보존하려면 로그에 다른 파일명을 사용합니다. 출력의 PASS 근거는 각 보고서에 명시된 관측과 비교합니다.

```powershell
Set-Location 'D:\Projects\NUCLEOSOME\tech-validation'
Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion' |
    Select-Object EditionID,DisplayVersion,CurrentBuild,UBR
whoami /groups
[IO.DriveInfo]::new('D').DriveFormat
sc.exe qc EventLog
sc.exe qsidtype EventLog
sc.exe qc Dnscache
sc.exe qsidtype Dnscache
icacls.exe .
javac -version
node --version
Get-Command soffice,winword,excel,powerpnt,pdftotext,tesseract -ErrorAction SilentlyContinue
Test-Path 'C:\Program Files\LibreOffice\program\soffice.exe'
Test-Path 'C:\Program Files (x86)\LibreOffice\program\soffice.exe'

java Probe.java
if ($LASTEXITCODE -ne 0) { throw 'JCA probe failed' }
$openssl = 'C:\Program Files\Git\usr\bin\openssl.exe'
& $openssl version
$value = & $openssl kdf -keylen 32 -kdfopt ('hexpass:' + ('01'*32)) -kdfopt ('hexsalt:' + ('02'*16)) -kdfopt ('hexsecret:' + ('03'*8)) -kdfopt ('hexad:' + ('04'*12)) -kdfopt memcost:32 -kdfopt iter:3 -kdfopt lanes:4 ARGON2ID
if ($LASTEXITCODE -ne 0 -or ($value -replace ':','').Trim() -ine '0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659') {
    throw 'RFC 9106 §5.3 Argon2id vector mismatch'
}
$value

$run = Join-Path (Resolve-Path .\evidence).Path ('repeat-' + [guid]::NewGuid().ToString('N'))
node --disable-warning=ExperimentalWarning .\probe.mjs $run
if ($LASTEXITCODE -ne 0) { throw 'SQLite / PDF fixture probe failed' }
$csc = 'C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe'
foreach ($name in 'Pipe','Job') {
    $binary = Join-Path $run "$name.exe"
    & $csc /nologo "/out:$binary" "${name}Probe.cs"
    if ($LASTEXITCODE -ne 0) { throw "Compile failed: $name" }
    & $binary
    if ($LASTEXITCODE -ne 0) { throw "Probe failed: $name" }
}
```

PDF 렌더링은 [RenderProbe.ps1](RenderProbe.ps1)의 명령 본문을 같은 대화형 PowerShell에 입력하고 첫 줄의 매개변수 선언 대신 `$SampleDirectory = $run`을 지정합니다. 이번 세션은 파일 실행이 실행 정책에 의해 거부되어 PowerShell 명령 입력 방식으로 실행했습니다. 실행 정책은 변경하지 않았습니다. 스크립트 내 positive control과 공개 영역 픽셀 비교를 모두 확인합니다. `before.png`와 `after.png`가 작업 경로에 생성됩니다.

| 증거 | 내용 |
|---|---|
| [environment.log](evidence/environment.log) | OS, 토큰, D:, SCM, 도구 |
| [service-build.log](evidence/service-build.log) | 서비스 테스트 코드 컴파일만 수행 |
| [job-final.log](evidence/job-final.log) | Job 종료 시 두 프로세스 종료 |
| [pipe-final.log](evidence/pipe-final.log) | IPC 왕복, SID 일치, EOF, 거부 DACL |
| [java.log](evidence/java.log) | AES-GCM와 봉투 시험 |
| [argon2.log](evidence/argon2.log) | RFC 테스트 벡터 출력 |
| [node.log](evidence/node.log) | SQLite, 정리 및 PDF 표식 검사 |
| [render.log](evidence/render.log) | Windows PDF 렌더링과 OCR |
| [합성 PDF 및 DB](evidence/sample-final/) | 최종 검증 입력과 출력 |

관리자 단계는 [검토용 명령](ADMIN_TEST_COMMANDS.md)에 있으며 실행하지 않았습니다.

## 2차 비관리자 시험

```powershell
Set-Location 'D:\Projects\NUCLEOSOME\tech-validation'
$run = Join-Path (Resolve-Path .\evidence).Path ('phase2-repeat-' + [guid]::NewGuid().ToString('N'))
node --disable-warning=ExperimentalWarning .\phase2.mjs $run
if ($LASTEXITCODE -ne 0) { throw 'Phase 2 fixture probe failed' }
$csc = 'C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe'
$exe = Join-Path $run 'IpcPhase2.exe'
& $csc /nologo "/out:$exe" IpcPhase2.cs
if ($LASTEXITCODE -ne 0) { throw 'Compile failed' }
& $exe
if ($LASTEXITCODE -ne 0) { throw 'Phase 2 IPC probe failed' }
& .\evidence\PipeProbe-final.exe
& .\evidence\JobProbe-final.exe
java Probe.java
```

- `phase2.mjs`는 1차 합성 PDF 두 파일을 읽고 새 폴더에 합성 SQLite DB를 만듭니다. Git OpenSSL 3.5.4의 Argon2id에 공개 시험용 문자열만 전달합니다. 자식 exit 81은 키 세대 시험, exit 82는 외부 stage 잔존 시험의 중단 지점입니다. 사용 중인 제품 데이터에 적용하지 않습니다. [실행 로그](evidence/phase2.log)
- IPC는 같은 SID의 두 프로세스, 임시 Named Pipe DACL, 모의 권한 공급자와 실제 시험 서버 강제 종료를 사용합니다. [IPC 로그](evidence/phase2-ipc.log) · [기초 시험 재실행](evidence/phase2-baseline.log)
- 1차 절차의 RFC 9106 Argon2id 표준 벡터도 재실행했습니다. [표준 벡터 재실행](evidence/phase2-argon2.log)
- 관리자 항목의 읽기 전용 사전 상태는 두 이름에 대한 `sc.exe query`, 전용 경로 `Test-Path`로 확인합니다. [환경 로그](evidence/phase2-environment.log) · [정확한 명령](ADMIN_TEST_COMMANDS.md)
